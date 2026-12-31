package com.bankati.switching.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.Test;

import com.bankati.switching.core.FaultInjector.Mode;
import com.bankati.switching.core.IssuerException.Kind;
import com.bankati.switching.core.Types.AuthCommand;
import com.bankati.switching.core.Types.AuthResult;
import com.bankati.switching.core.Types.Channel;
import com.bankati.switching.core.Types.Decline;
import com.bankati.switching.core.Types.Status;

class SwitchEngineTest {

    static final class MovingClock extends Clock {
        Instant now = Instant.parse("2026-12-22T09:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        void advance(int seconds) {
            now = now.plusSeconds(seconds);
        }
    }

    final InMemoryStore store = new InMemoryStore();
    final FakeIssuer bank = new FakeIssuer();
    final FaultInjector faults = new FaultInjector(bank, Duration.ofMillis(100));
    final MovingClock clock = new MovingClock();
    final SwitchEngine engine = new SwitchEngine(store, faults,
            bin -> bin.equals("400000") ? Optional.of("http://issuer") : Optional.empty(),
            new FraudRules(5, Duration.ofSeconds(60), 5_000_000, Duration.ofMinutes(10)),
            new SwitchEngine.Settings(Duration.ofSeconds(10), Duration.ofMinutes(10), Duration.ofSeconds(2),
                    "test-key-test-key-test-key-test-key".getBytes()),
            clock);

    static AuthCommand command(UUID id, long amount, Channel channel, String card, String country) {
        return new AuthCommand(id, UUID.fromString("9c1d5e7a-2b3f-4a68-b0d1-7e4f5a6b8c90"), country, amount, "MAD",
                channel, card, 12, 2029, "123", Instant.parse("2026-12-22T09:00:00Z"));
    }

    static AuthCommand terminal(UUID id, long amount) {
        return command(id, amount, Channel.TERMINAL, "4000000000000002", "MA");
    }

    AuthResult authorized() {
        return engine.authorize(terminal(UUID.randomUUID(), 1000));
    }

    static int httpStatus(Runnable action) {
        return assertThrows(SwitchException.class, action::run).httpStatus();
    }

    @Test
    void acceptedAndCardNeverStored() {
        AuthResult r = authorized();
        assertEquals(Status.AUTORISEE, r.status());
        SwitchTx saved = store.find(r.transactionId()).orElseThrow();
        assertEquals("400000******0002", saved.cardMasked);
        assertFalse(saved.cardHash.contains("4000000000000002"));
        assertTrue(store.journal.stream().noneMatch(j -> j.detail().contains("4000000000000002")));
    }

    @Test
    void eachIssuerDeclineCodeIsRelayed() {
        for (Decline code : Decline.values()) {
            bank.decline = code;
            clock.advance(120);
            AuthResult r = authorized();
            assertEquals(Status.REFUSEE, r.status());
            assertEquals(code, r.declineCode());
        }
    }

    @Test
    void sameRequestTwiceReachesTheBankOnce() {
        UUID id = UUID.randomUUID();
        AuthResult first = engine.authorize(terminal(id, 1000));
        AuthResult second = engine.authorize(terminal(id, 1000));
        assertEquals(first, second);
        assertEquals(1L, bank.count("authorize"));
        assertEquals(409, httpStatus(() -> engine.authorize(terminal(id, 2000))));
    }

    @Test
    void sixParallelCopiesReachTheBankOnce() throws InterruptedException {
        UUID id = UUID.randomUUID();
        CountDownLatch go = new CountDownLatch(1);
        List<AuthResult> results = new ArrayList<>();
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Thread t = new Thread(() -> {
                try {
                    go.await();
                } catch (InterruptedException e) {
                    return;
                }
                AuthResult r = engine.authorize(terminal(id, 1000));
                synchronized (results) {
                    results.add(r);
                }
            });
            threads.add(t);
            t.start();
        }
        go.countDown();
        for (Thread t : threads) {
            t.join();
        }
        assertEquals(1L, bank.count("authorize"));
        assertEquals(6, results.size());
        assertTrue(results.stream().allMatch(r -> r.status() == Status.AUTORISEE));
    }

    @Test
    void timeoutCancelsThenReversesWithoutSecondDebit() {
        bank.failAuthorize = Kind.UNKNOWN_OUTCOME;
        bank.failReverse = Kind.UNKNOWN_OUTCOME;
        AuthResult r = authorized();
        assertEquals(Status.ANNULEE, r.status());
        assertEquals(Decline.BANQUE_INDISPONIBLE, r.declineCode());
        engine.recover();
        assertTrue(store.find(r.transactionId()).orElseThrow().reversalPending);
        bank.failReverse = null;
        clock.advance(2);
        engine.recover();
        assertFalse(store.find(r.transactionId()).orElseThrow().reversalPending);
        assertEquals(2L, bank.count("reverse"));
        assertEquals(1L, bank.count("authorize"));
    }

    @Test
    void bankNeverReachedIsARefusalWithoutReversal() {
        bank.failAuthorize = Kind.NOT_SENT;
        AuthResult r = authorized();
        assertEquals(Status.REFUSEE, r.status());
        assertEquals(Decline.BANQUE_INDISPONIBLE, r.declineCode());
        engine.recover();
        assertEquals(0L, bank.count("reverse"));
    }

    @Test
    void unknownBinNeverCallsABank() {
        AuthResult r = engine.authorize(command(UUID.randomUUID(), 1000, Channel.TERMINAL, "5111110000000000", "MA"));
        assertEquals(Decline.BANQUE_INDISPONIBLE, r.declineCode());
        assertEquals(0L, bank.count("authorize"));
    }

    @Test
    void lateAnswerDoesNotReviveACancelledPayment() {
        UUID id = UUID.randomUUID();
        bank.duringAuthorize = () -> engine.cancel(id, "MERCHANT_REQUEST");
        AuthResult r = engine.authorize(terminal(id, 1000));
        assertEquals(Status.ANNULEE, r.status());
    }

    @Test
    void cancellationBeforeTheRequestDiscardsIt() {
        UUID id = UUID.randomUUID();
        engine.cancel(id, "MERCHANT_REQUEST");
        assertEquals(Status.ANNULEE, engine.authorize(terminal(id, 1000)).status());
        assertEquals(0L, bank.count("authorize"));
    }

    @Test
    void stoppedInTheMiddleOfACallIsReversedLater() {
        SwitchTx stuck = new SwitchTx();
        stuck.transactionId = UUID.randomUUID();
        stuck.status = Status.EN_ATTENTE;
        stuck.issuerUrl = "http://issuer";
        stuck.createdAt = clock.instant();
        stuck.updatedAt = clock.instant();
        store.insert(stuck);
        clock.advance(11);
        engine.recover();
        engine.recover();
        assertEquals(Status.ANNULEE, store.find(stuck.transactionId).orElseThrow().status);
        assertEquals(1L, bank.count("reverse"));
    }

    @Test
    void otpRightWrongAndTimedOut() {
        AuthCommand online = command(UUID.randomUUID(), 1000, Channel.ONLINE, "4000000000000002", "MA");
        assertTrue(engine.authorize(online).otpRequired());
        assertEquals(Status.AUTORISEE, engine.otp(online.transactionId(), "123456").status());
        engine.otp(online.transactionId(), "123456");
        assertEquals(1L, bank.count("otp"));

        AuthCommand wrong = command(UUID.randomUUID(), 1000, Channel.ONLINE, "4000000000000002", "MA");
        engine.authorize(wrong);
        assertEquals(Decline.OTP_INVALIDE, engine.otp(wrong.transactionId(), "000000").declineCode());

        AuthCommand slow = command(UUID.randomUUID(), 1000, Channel.ONLINE, "4000000000000002", "MA");
        engine.authorize(slow);
        bank.failOtp = Kind.UNKNOWN_OUTCOME;
        assertEquals(Status.ANNULEE, engine.otp(slow.transactionId(), "123456").status());
    }

    @Test
    void forgottenOtpExpires() {
        AuthCommand online = command(UUID.randomUUID(), 1000, Channel.ONLINE, "4000000000000002", "MA");
        engine.authorize(online);
        clock.advance(601);
        engine.recover();
        assertEquals(Status.ANNULEE, engine.status(online.transactionId()).status());
    }

    @Test
    void captureIsSentOnceAndRetriedAfterAFailure() {
        UUID id = authorized().transactionId();
        bank.failCapture = Kind.UNKNOWN_OUTCOME;
        assertEquals(503, httpStatus(() -> engine.capture(id, 1000)));
        assertEquals(409, httpStatus(() -> engine.cancel(id, "MERCHANT_REQUEST")));
        bank.failCapture = null;
        clock.advance(11);
        engine.recover();
        assertEquals(Status.CAPTUREE, engine.status(id).status());
        engine.capture(id, 1000);
        assertEquals(2L, bank.count("capture"));
        assertEquals(1, store.operations.size());
    }

    @Test
    void partialThenTotalRefundNeverAboveCapture() {
        UUID id = authorized().transactionId();
        engine.capture(id, 1000);
        UUID first = UUID.randomUUID();
        engine.refund(first, id, 400);
        engine.refund(first, id, 400);
        assertEquals(1L, bank.count("refund"));
        assertEquals(409, httpStatus(() -> engine.refund(UUID.randomUUID(), id, 601)));
        engine.refund(UUID.randomUUID(), id, 600);
        assertEquals(409, httpStatus(() -> engine.refund(UUID.randomUUID(), id, 1)));
        assertEquals(Status.REMBOURSEE, engine.status(id).status());
        assertEquals(3, store.operations.size());
    }

    @Test
    void pendingRefundReservesItsAmountAndIsRetried() {
        UUID id = authorized().transactionId();
        engine.capture(id, 1000);
        bank.failRefund = Kind.UNKNOWN_OUTCOME;
        assertEquals(503, httpStatus(() -> engine.refund(UUID.randomUUID(), id, 700)));
        assertEquals(409, httpStatus(() -> engine.refund(UUID.randomUUID(), id, 400)));
        bank.failRefund = null;
        clock.advance(11);
        engine.recover();
        assertEquals(Status.REMBOURSEE, engine.status(id).status());
        assertEquals(2, store.operations.size());
    }

    @Test
    void fraudFrequencyAmountAndCountry() {
        for (int i = 0; i < 5; i++) {
            assertEquals(Status.AUTORISEE, authorized().status());
        }
        assertEquals(Decline.SUSPICION_FRAUDE, authorized().declineCode());
        clock.advance(61);
        assertEquals(Decline.SUSPICION_FRAUDE,
                engine.authorize(terminal(UUID.randomUUID(), 5_000_001)).declineCode());
        clock.advance(61);
        assertEquals(Decline.SUSPICION_FRAUDE, engine
                .authorize(command(UUID.randomUUID(), 1000, Channel.TERMINAL, "4000000000000002", "FR"))
                .declineCode());
    }

    @Test
    void faultUnavailable() {
        faults.set(Mode.UNAVAILABLE, 0);
        assertEquals(Decline.BANQUE_INDISPONIBLE, authorized().declineCode());
        assertEquals(0L, bank.count("authorize"));
    }

    @Test
    void faultLostResponseAndSlowBankAreReversed() {
        faults.set(Mode.LOST_RESPONSE, 0);
        UUID lost = authorized().transactionId();
        faults.set(Mode.SLOW, 500);
        UUID slow = authorized().transactionId();
        faults.set(Mode.NONE, 0);
        engine.recover();
        assertEquals(Status.ANNULEE, engine.status(lost).status());
        assertEquals(Status.ANNULEE, engine.status(slow).status());
        assertEquals(2L, bank.count("authorize"));
        assertEquals(2L, bank.count("reverse"));
    }

    @Test
    void faultDuplicateSendsTwiceAndKeepsOneResult() {
        faults.set(Mode.DUPLICATE, 0);
        assertEquals(Status.AUTORISEE, authorized().status());
        assertEquals(2L, bank.count("authorize"));
    }
}

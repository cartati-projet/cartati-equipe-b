package com.bankati.switching.web;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.bankati.switching.core.FaultInjector;
import com.bankati.switching.core.Types.JournalEntry;
import com.bankati.switching.persistence.JournalRow;
import com.bankati.switching.persistence.Repositories;
import com.bankati.switching.security.AdminAccess;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/switch/admin")
public class AdminController {

    private static final Logger log = LoggerFactory.getLogger(AdminController.class);

    private final FaultInjector faults;
    private final Repositories.Journal journal;
    private final AdminAccess access;

    public AdminController(FaultInjector faults, Repositories.Journal journal, AdminAccess access) {
        this.faults = faults;
        this.journal = journal;
        this.access = access;
    }

    /** Réservé à l'enseignant (rôle ADMIN). */
    @PutMapping("/fault-mode")
    public FaultInjector.Setting set(@RequestHeader(value = "Authorization", required = false) String auth,
                                     @Valid @RequestBody Requests.Fault body) {
        access.require(auth, "ADMIN");
        faults.set(body.mode(), body.delayMs());
        log.warn("MODE PANNE : {} ({} ms)", body.mode(), body.delayMs());
        return faults.setting();
    }

    @GetMapping("/fault-mode")
    public FaultInjector.Setting get(@RequestHeader(value = "Authorization", required = false) String auth) {
        access.require(auth, "ADMIN");
        return faults.setting();
    }

    @GetMapping("/journal/{id}")
    public List<JournalEntry> journal(@RequestHeader(value = "Authorization", required = false) String auth,
                                      @PathVariable UUID id) {
        access.require(auth, "ADMIN", "AGENT");
        return journal.findByTransactionIdOrderById(id).stream().map(JournalRow::toDomain).toList();
    }
}

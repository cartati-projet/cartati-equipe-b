# CARTATI, équipe B : switch interbancaire

Dépôt de l'équipe B : `switch-service` et `clearing-service`. `discovery-service` est une copie du socle,
pour le développement local seulement. La gateway commune doit recevoir les routes de `integration/gateway-routes.yml`.

`switch-service` : port 8083, base `switch_db`. `clearing-service` : port 8086, base `clearing_db`.
Le paquet Java s'appelle `com.bankati.switching` car `switch` est un mot réservé.

## État de vérification (à lire avant tout)
| Élément | Vérifié ? |
|---|---|
| Cœur du switch (`core/`, Java pur), 19 tests | exécutés (avec un substitut minimal de JUnit, pas via Maven) |
| Fichier CSV (`ClearingFile`), 2 tests, et lecture par le parseur de l'équipe C | exécutés |
| Couche Spring, JPA, Flyway, HTTP, RabbitMQ, Docker, passerelle, CI | **jamais compilés ni exécutés** (Maven Central bloqué) |
| `SwitchApiTest`, `ClearingFlowTest` | écrits, **jamais exécutés** |

Première commande à lancer : `mvn -B -pl switch-service,clearing-service -am verify`.

## Lancer
`cp .env.example .env`, remplir, puis `docker compose up -d --build`. `JWT_SECRET` et `INTERNAL_API_TOKEN` doivent être
les mêmes que ceux des autres équipes sur l'environnement commun.
Si le volume PostgreSQL existe déjà, les bases `switch_db` et `clearing_db` ne sont pas créées toutes seules :
`docker compose exec postgres createdb -U <DB_USERNAME> switch_db` (idem `clearing_db`).

## Contrat proposé à l'équipe A (à valider ; version OpenAPI : `contrats/switch-internal.openapi.yaml` du dépôt des contrats)
En-tête `X-Internal-Token` partout.

| Appel | Corps / remarques |
|---|---|
| `POST /internal/authorizations` | même corps que vers l'émetteur ; `X-Transaction-Id` et `Idempotency-Key` = transactionId |
| `POST /internal/authorizations/{id}/otp` | `{"otp":"123456"}` |
| `GET /internal/authorizations/{id}` | état courant |
| `POST /internal/captures/{id}` | `{"amountCents":1000}` |
| `POST /internal/cancellations/{id}` | `{"reason":"MERCHANT_REQUEST"}` |
| `POST /internal/refunds` | `{"refundId":"…","transactionId":"…","amountCents":400}` |

Un `503 SERVICE_UNAVAILABLE` (capture, remboursement, OTP) : renvoyer **la même demande**, avec le même `refundId`.
Délai côté acquéreur : 8 s.

## Comportement en cas de panne
| Situation | Résultat |
|---|---|
| Banque jamais atteinte | `REFUSEE` / `BANQUE_INDISPONIBLE`, pas de reversal |
| Demande partie, pas de réponse (> 3 s, 5xx) | `ANNULEE` / `BANQUE_INDISPONIBLE`, reversal relancé jusqu'au succès |
| Service arrêté pendant un appel | au redémarrage, après 10 s : `ANNULEE` + reversal |
| RabbitMQ arrêté | les événements attendent dans la table `outbox` |

## Mode panne (rôle ADMIN)
`PUT /api/switch/admin/fault-mode` avec `{"mode":"SLOW","delayMs":5000}` ; modes `NONE`, `SLOW`, `UNAVAILABLE`,
`LOST_RESPONSE`, `DUPLICATE`. Parcours d'un paiement : `GET /api/switch/admin/journal/{transactionId}`.

## Compensation
Lot automatique à 00:15 UTC pour la veille ; manuel : `POST /api/clearing/batches` `{"date":"2026-12-22"}` (ADMIN).
La date d'une ligne est celle de l'émetteur, et un lot contient toute la journée (la réconciliation compare au journal complet).

## Tokenisation du portefeuille
Le switch tient le **coffre des jetons** (`core/WalletVault`, table `wallet_tokens`) :
* `POST /internal/wallet-tokens` `{cardRef, number, expiryMonth, expiryYear}` (appelé par l'émetteur) rend `{token}` une seule fois ;
  le numéro est chiffré (AES-256-GCM, clé `SWITCH_VAULT_KEY`), le jeton n'est pas stocké (empreinte HMAC), le CVV jamais.
* `DELETE /internal/wallet-tokens/{cardRef}` révoque les jetons de la carte.
* `POST /internal/authorizations` accepte `walletToken` à la place de `card` (canal WALLET uniquement) : le switch retrouve la carte
  et appelle l'émetteur sans CVV. Jeton inconnu, révoqué ou expiré : `REFUSEE` / `SUSPICION_FRAUDE` sans appel à la banque.
* `SWITCH_VAULT_KEY` : `openssl rand -base64 32` (exactement 32 octets). La perdre rend les jetons inutilisables.

## Ce qui manque
* **Cryptogramme à usage unique** : la tokenisation est faite (voir plus bas) mais un jeton est réutilisable jusqu'à son expiration
  ou sa révocation ; un vrai réseau ajoute un cryptogramme différent à chaque paiement.
* **Traçage Zipkin** (« fortement recommandé ») et serveurs Prometheus/Grafana : non ajoutés.
* Tests de contrat contre l'émetteur réel ; Testcontainers (les tests utilisent H2).
* Le mode panne est en mémoire : une seule instance de `switch-service`.

## CI/CD
Voir `CICD.md` : `ci.yml` (tests et construction des images à chaque pull request) et `cd.yml` (publication des images et déploiement quand la CI est verte). Un `Dockerfile` par service, dans son dossier.

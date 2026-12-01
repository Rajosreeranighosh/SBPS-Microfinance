# UOMS Serverless Architecture

## Product boundary
UOMS is an offline-first Android microfinance application for 2–3 Android phones. There is no central server, hosted database, cloud dependency or internet requirement for routine work. Each phone stores its own data in Room/SQLite and remains usable while disconnected.

## Runtime topology
```
Phone A: Compose UI -> domain/use cases -> Room + durable outbox
                       |                         |
                       +---- peer sync engine ---+
                                  |
                   local Wi-Fi OR Wi-Fi Direct
                                  |
                       peer sync engine
                                  |
Phone B: Compose UI -> domain/use cases -> Room + durable inbox/outbox

Phone C may join the same enrolled peer group.
No server or cloud coordinator is present.
```

## Layers
- Presentation: Jetpack Compose; Bengali and English.
- Domain: member, savings, loan, repayment and accounting invariants.
- Persistence: Room/SQLite is the source of truth for each device's local UI.
- Event journal: immutable local events and a durable outbox are committed in the same Room transaction as each business mutation.
- Peer transport: Wi-Fi local sockets and Wi-Fi Direct sockets carry the same bounded, versioned protocol. Discovery and connection establishment are transport adapters, not business logic.
- Security: one-time pairing, device identity keys held by Android Keystore, mutual peer authentication, authenticated encryption, replay protection and per-device revocation by the organization administrator.
- Reconciliation: durable inbox, event deduplication, dependency ordering, conflict queue and operator review.

## Device group and ownership
- One organization/group ID is provisioned when the first device is initialized.
- Each device has a random stable device UUID and its own non-exportable signing key.
- A device joins only after an administrator approves its pairing request on an already trusted device.
- The group supports 2–3 active phones in the first release. A device may be offline for days; reconnecting performs catch-up from event IDs/vector cursors.
- A device is not a central authority. Each event records its originating device, actor, local sequence, event UUID, schema version and occurrence time.
- Device clocks are informational only; ordering uses per-device monotonic sequence numbers and explicit domain dependencies.

## Synchronization protocol
1. Discover peers over Android Network Service Discovery on the same Wi-Fi LAN, or discover/connect using Wi-Fi Direct.
2. Verify the peer's device identity and pairing trust before exchanging application data.
3. Establish an authenticated encrypted channel. Never send KYC or financial data over an unauthenticated socket.
4. Exchange protocol version, organization/group ID, device ID and per-device high-water marks.
5. Send bounded event batches with stable event UUIDs and canonical payload hashes.
6. Receiver validates signature, group membership, schema, event ID and payload hash; inbox insertion and acknowledgement cursor update are atomic.
7. Apply events only when dependencies are satisfied. Repeated delivery is idempotent.
8. Return acknowledgements and missing ranges; sender marks an event delivered only after durable receiver acknowledgement.
9. Persist conflicts for explicit review. Interrupted sessions resume from durable cursors.

Wi-Fi and Wi-Fi Direct are alternate carriers for the same protocol. A router or internet connection is not required for Wi-Fi Direct. Android may require nearby-device, Wi-Fi and location-related runtime permissions depending on OS version and discovery API.

## Financial consistency rules
- Never synchronize mutable balances as source data. Synchronize immutable business events and derive balances from validated ledger entries.
- Event UUIDs are unique within the organization. A duplicate UUID with the same canonical hash is acknowledged without reapplying; the same UUID with a different hash is a security conflict.
- Financial postings, receipts, repayments, savings movements, disbursements and transfer state transitions are append-only.
- Corrections are linked reversal/adjustment events; no event is silently edited or deleted.
- A collection captured offline on two devices against the same installment is retained as two distinct events. Reconciliation checks outstanding principal/interest and business receipt identity; any over-collection or duplicate business action is held for review rather than silently dropped.
- Journal debits must equal credits. Money remains exact integer poisha internally; UI formats BDT/Taka (100 poisha = ৳1.00).
- Member profile conflicts use field-level version checks and review. Financial conflicts never use last-write-wins.
- Transfer events use one transfer UUID and explicit commands. A receiver cannot manufacture a sender event or bypass an allowed state transition.

## Local data and recovery
- Room database remains the UI source of truth.
- Outbox insertion and business mutation occur in one Room transaction.
- Inbox event storage and cursor advancement occur in one Room transaction.
- Local database and backups must be encrypted with keys protected by Android Keystore.
- Manual export and scheduled local backup must be authenticated, encrypted and restore-tested. Never include device private keys in portable backups.
- If a device is lost, an administrator removes its trust on the remaining trusted devices. Previously accepted events remain in the group history; the lost device must not rejoin without fresh pairing.
- Backup/restore and peer replication are separate: synchronization is not a substitute for a recoverable backup.

## Threat model and limitations
A nearby attacker may advertise a fake peer, replay an old batch, tamper with frames, or attempt to join the group. Pairing, mutual authentication, signed events, authenticated encryption, replay protection and strict organization checks are mandatory before production. SHA-256 frame checksums detect accidental corruption only; they do not authenticate or encrypt traffic.

There is no automatic global consensus while devices are disconnected. Two phones can independently record actions that later conflict. UOMS must preserve both records and require reconciliation; it must not promise real-time shared balances while offline.

## Delivery milestones
1. Architecture transition and bounded peer frame codec.
2. Device identity, one-time pairing and mutual authenticated encryption.
3. Wi-Fi LAN discovery/listener/client and Wi-Fi Direct connection adapter.
4. Durable peer handshake, event batch exchange, acknowledgements and resume cursors.
5. Room inbox/outbox integration and idempotent event application.
6. Financial conflict review, duplicate receipt protection and transfer reconciliation.
7. Encrypted backup/restore, device removal and recovery tests.
8. Three-device integration tests, Android version/permission tests, security review and pilot.

## Production gate
This repository is a development system, not certified production financial software. Do not process live customer funds until the peer channel is authenticated and encrypted, all financial event handlers are reconciled, backup/restore drills pass, audit and access controls are reviewed, and Bangladesh regulatory/accounting obligations are validated by qualified professionals.

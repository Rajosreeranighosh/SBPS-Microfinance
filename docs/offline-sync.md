# UOMS Serverless Peer Synchronization

## Scope
This design replaces the earlier central-server synchronization plan for routine operation. UOMS targets 2–3 Android phones, each with a local Room/SQLite database. Phones exchange events directly over local Wi-Fi or Wi-Fi Direct. No backend server, hosted database, cloud service or internet access is required.

The old HTTP API, PostgreSQL and WorkManager server worker code may remain temporarily during migration, but must not be presented as the selected runtime architecture. They will be removed or isolated after peer sync parity and migration tests are complete.

## Transport-independent protocol
Wi-Fi and Wi-Fi Direct are carriers only. Both use the same protocol:
- protocol name/version and organization/group UUID
- stable device UUID and public-key fingerprint
- authenticated session and negotiated capabilities
- per-device event sequence/high-water marks
- bounded event batches and canonical payload hashes
- durable per-event acknowledgements and missing-range requests
- explicit conflict records

The initial frame codec uses a 4-byte big-endian length, payload and SHA-256 checksum. Maximum payload is 1 MiB. The checksum is only corruption detection; it is not authentication or encryption. Never exchange personal or financial data until the socket is protected by mutually authenticated TLS (or an equivalently reviewed authenticated-encryption channel).

## Pairing and identity
1. First device creates an organization sync-group UUID and device identity key in Android Keystore.
2. New device generates its own key and presents a short-lived pairing request/QR or numeric verification code.
3. An administrator approves the request on a trusted device after comparing the verification code.
4. Devices exchange group metadata and signed public-key certificates/fingerprints.
5. A device not in the trusted group is rejected before event exchange.
6. Removing a lost device adds its key fingerprint to the local group revocation list, which is replicated to remaining trusted peers.
7. Private keys never leave Android Keystore and are never included in backups.

Pairing must be designed so an attacker cannot silently replace a peer or downgrade the protocol.

## Event envelope
Every event includes:
- event UUID (created once and retained across retries)
- organization/group UUID
- originating device UUID
- per-device monotonic sequence
- actor/user UUID and branch UUID
- aggregate type and aggregate UUID
- event type and schema version
- occurred-at timestamp (informational; not trusted for ordering)
- dependency event IDs
- canonical payload and SHA-256 payload hash
- device signature over the canonical envelope

Never include passwords, authentication secrets, full NID, raw KYC document bytes or unmasked identity values in synchronization metadata. Sensitive KYC content requires a separately encrypted, access-controlled transfer.

## Idempotency and conflict policy
- Inbox uniqueness: (group_id, event_id).
- Same event ID + same canonical hash: acknowledge as already received; never apply twice.
- Same event ID + different hash: retain an integrity/security conflict and quarantine the peer/event.
- Event application and durable inbox state changes occur in a Room transaction.
- Acknowledgement is sent only after the inbox record is durably committed.
- Outbox delivery state advances only after a durable peer acknowledgement.
- Dependency gaps remain pending; request missing event ranges instead of applying out of order.
- Profile edits use field-level versions and a review queue.
- Financial events are append-only. Never last-write-wins merge balances, repayment allocations, receipts, journals or transfer states.
- Corrections are new linked reversal/adjustment events.

## Financial reconciliation
- Every receipt and business operation has a domain-level idempotency key in addition to the event UUID.
- Two devices may both collect while disconnected. Preserve both source events, then check receipt identity, installment outstanding balance and repayment allocation rules. Flag overpayment/duplicate business operations for authorized reconciliation; never discard a payment silently.
- Derive balances from accepted ledger events; do not copy a peer's mutable balance as authoritative.
- Journal debits equal credits exactly. Money is stored as integer poisha and displayed as Taka (100 poisha = ৳1.00).
- Transfer lifecycle commands are validated against the source/destination roles and current state. Competing receive/cancel commands become a conflict requiring explicit resolution.
- All accepted, rejected and reversed events retain actor, device, event UUID, local sequence and audit timestamps.

## Retry and recovery
1. Persist each business event and its outbox row in the same Room transaction.
2. Connect and authenticate a trusted peer.
3. Exchange high-water marks and request missing ranges.
4. Send bounded batches in stable device-sequence order.
5. Receiver validates signature, group, schema, payload hash and dependencies.
6. Receiver commits inbox rows and cursor atomically.
7. Receiver acknowledges only after commit.
8. Sender marks only acknowledged events delivered; failed or interrupted batches remain retryable with the same event IDs.
9. On reconnect, repeat handshake and resume from durable cursors. Duplicate delivery is expected and safe.
10. Conflict events remain quarantined until an authorized user resolves them with a new adjustment/reversal event.

## Android transport adapters
- Local Wi-Fi: NSD discovery advertises the UOMS peer service; TCP sockets connect to the discovered host on the local subnet.
- Wi-Fi Direct: WifiP2pManager discovers/negotiates a group; the group owner hosts the same peer protocol socket and the client connects to its group-owner address.
- Both adapters call one transport-independent session engine. Do not duplicate event logic between transports.
- Use bounded socket timeouts, cancellation, lifecycle-safe foreground UI for user-initiated sessions, and no open listener when sync is disabled.
- Android runtime permissions and behavior vary by OS release; test Android 10 through current supported versions on physical devices.

## Current implementation status
- Existing Room outbox/inbox and financial modules are present from the former server-oriented design.
- A new peer frame codec provides length validation, a 1 MiB cap, truncation detection and SHA-256 corruption detection.
- Discovery, pairing, authenticated encryption, socket sessions, peer inbox/outbox exchange and financial reconciliation are not yet complete.
- Do not interpret frame checksums as security. Do not use this milestone for live customer funds.

## Delivery sequence
1. Peer protocol and frame codec.
2. Keystore device identity, signed pairing and mutual authentication.
3. Wi-Fi LAN discovery and socket adapter.
4. Wi-Fi Direct group negotiation and socket adapter.
5. Durable handshake, batch transfer, ack/retry and resume.
6. Room inbox/outbox event application and three-device integration tests.
7. Conflict resolution, financial reconciliation, encrypted backup/restore and lost-device recovery.


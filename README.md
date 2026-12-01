# Universal Organization Management System (UOMS)

Offline-first Android platform for microfinance institutions in Bangladesh.

## Product decisions
- Android: Kotlin + Jetpack Compose
- Local-first persistence: Room / SQLite; each phone remains usable without a network
- Multi-device operation: direct peer-to-peer synchronization between 2–3 enrolled Android phones
- Transport: local Wi-Fi and Wi-Fi Direct, with one shared authenticated/encrypted sync protocol
- No central server, cloud account or internet connection is required for routine operations
- Languages: Bengali and English
- Money: exact integer minor units (poisha) in the Android domain; display amounts in Bangladeshi Taka
- Financial history: append-only events, idempotent delivery, explicit conflict review and linked reversals

## Repository layout
- `android/`: Android application
- `database/`: retained reference material from the earlier server-oriented design; not required at runtime
- `docs/`: architecture, security, peer synchronization and delivery plan

## Serverless synchronization design
Each device owns a local Room database and a durable event outbox. Devices pair using a one-time verification code and exchange signed, encrypted event batches directly. Wi-Fi and Wi-Fi Direct provide network connectivity only; the same application protocol, identity checks, idempotency rules and conflict handling apply to both.

A network connection does not make either phone globally authoritative. Financial events are immutable. Duplicate event IDs are ignored only when their canonical payload hashes match. Conflicting financial events are retained and flagged for reconciliation; balances are never merged with last-write-wins.

## Current status
The existing app contains substantial local microfinance workflows and an earlier server-sync implementation. The serverless peer-sync transition is in progress. The peer frame codec introduced in this milestone detects truncated, oversized and corrupted frames, but it is not encryption or authentication. Do not use this development build for live customer funds until peer identity, authenticated encryption, conflict handling, backup/restore and financial reconciliation are implemented and tested.

## Build
Open `android/` in Android Studio (JDK 17, Android SDK 35) and run the app configuration.

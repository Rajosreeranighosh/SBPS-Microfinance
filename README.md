# Universal Organization Management System (UOMS)

Offline-first Android platform for microfinance institutions in Bangladesh.

## Product decisions
- Android: Kotlin + Jetpack Compose
- Local-first persistence: Room / SQLite
- Background sync: WorkManager; API synchronization is designed to be retry-safe
- Backend target: Java Spring Boot + PostgreSQL
- Languages: Bengali and English
- Money: integer minor units (poisha) in the Android domain; PostgreSQL NUMERIC(19,2) for BDT
- Multi-tenant: every business record is scoped to an organization and, where applicable, a branch

## Repository layout
- `android/`: Android application
- `database/`: PostgreSQL reference schema and migrations
- `docs/`: architecture, security, offline sync and delivery plan

## Current status
This is the initial development foundation, not a production-ready financial system. Authentication, server APIs, tested accounting workflows, backup/restore, regulatory review and security testing are still required before live financial use.

## Build
Open `android/` in Android Studio (JDK 17, Android SDK 35) and run the app configuration. The first milestone is a bilingual dashboard shell with offline-first local storage foundations.

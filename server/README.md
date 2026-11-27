# UOMS synchronization server

This directory is reserved for the Spring Boot + PostgreSQL API. The initial server database contract is in `../database/migrations/V001__offline_sync_foundation.sql`; protocol and security decisions are in `../docs/offline-sync.md`.

No production API or authentication service is deployed by this commit. The next implementation step is a Spring Boot JWT resource server with administrator-approved device enrollment, organization/branch bootstrap, idempotent batch ingest, cursor-based download and integration tests. Configure TLS termination, signing keys, PostgreSQL credentials and secret management before deployment.

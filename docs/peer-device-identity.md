# Peer device identity and pairing

## Implemented in this milestone
- Every app installation receives a stable random device UUID.
- An EC P-256 signing key pair is generated in Android Keystore. The private key is non-exportable.
- Public-key SHA-256 fingerprints identify the device key.
- The device can sign protocol messages with SHA256withECDSA; peers can verify signatures using the exchanged X.509 public key.
- A 32-byte cryptographically random nonce and the sorted pair of device fingerprints produce a six-digit comparison code. Both operators must compare the code on the physical devices before approving pairing.
- Unit tests cover signature verification, tampered-message rejection, order-independent comparison codes and nonce sensitivity.

## Security boundary
This is the device identity primitive and comparison-code building block, not a complete pairing state machine or secure channel. The next milestone must bind both identities, nonce, protocol version, organization/group ID and capabilities into a signed transcript; implement mutual challenge-response; persist an administrator-approved trust list; reject replay/downgrade; and then establish authenticated encryption before transferring events.

A six-digit code is for human comparison, not a secret password and not sufficient by itself to authorize a device. Never send KYC or financial data before mutual authentication and an authenticated encrypted session are in place.

## Key lifecycle
- Private key stays in Android Keystore and is never exported.
- Clearing app data or uninstalling the app may make the key unavailable; the installation must be enrolled again.
- Device UUID is local metadata, not proof of identity. Trust decisions bind to the public-key fingerprint.
- Lost-device revocation and group trust-list replication are still pending.

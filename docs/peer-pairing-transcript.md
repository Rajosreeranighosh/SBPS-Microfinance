# Signed peer-pairing transcript

## Implemented
- A canonical binary transcript binds protocol version, organization/group UUID, initiator and responder device UUIDs, both SHA-256 public-key fingerprints, a 32-byte cryptographically random challenge, and negotiated capability identifiers.
- Fields use length-prefixed UTF-8 encoding; UUIDs and fingerprints are normalized and capability identifiers are sorted, so peers produce identical bytes independent of capability input order.
- The transcript rejects unsupported versions, malformed UUIDs/fingerprints, self-pairing, duplicate capabilities, invalid capability names, and challenges that are not exactly 32 bytes.
- Both devices sign these exact canonical bytes. Verification checks both signatures and confirms that each public key hashes to the fingerprint embedded in the transcript.
- The handshake gate checks the expected organization/group, verifies both signatures, and records an accepted challenge before returning success.
- Challenge records are retained in app-private storage on that installation to reject reuse of a previously accepted challenge.

## Trust approval
The separate local trust registry stores organization-scoped peer device IDs, public keys, fingerprints, the approving administrator device ID, and revocation state. A peer must still be explicitly approved after the out-of-band device comparison. Revocation disables the local trust check.

## Security boundary
The replay cache and trust registry are local to one installation and use app-private SharedPreferences. They are not tamper-proof on a rooted or compromised device and are not replicated between phones. The replay cache does not provide a group-wide replay guarantee if app data is cleared or a new device installation is used. There is not yet an authenticated encrypted peer transport, pairing UI/QR flow, Wi-Fi discovery, Wi-Fi Direct negotiation, or integration with Room inbox/outbox. Do not transfer KYC or financial events over an unauthenticated socket.

## Next
Implement authenticated encrypted peer transport and integrate the handshake/trust decisions into the actual Wi-Fi and Wi-Fi Direct session lifecycle. Follow with Room inbox/outbox delivery and financial conflict handling.

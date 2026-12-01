# Signed peer-pairing transcript

## Implemented
- A canonical binary transcript binds protocol version, organization/group UUID, initiator and responder device UUIDs, both SHA-256 public-key fingerprints, a 32-byte fresh challenge, and negotiated capability identifiers.
- Fields use length-prefixed UTF-8 encoding; capability identifiers are sorted before encoding, so peers produce identical bytes independent of input list order.
- The transcript rejects unsupported versions, malformed UUIDs/fingerprints, self-pairing, duplicate capabilities, invalid capability names, and challenges that are not exactly 32 bytes.
- Both devices must sign these exact canonical bytes with their own Android Keystore identity keys. Each signature must verify against the public key whose fingerprint is present in the transcript.

## Security boundary
This commit supplies the canonical signed payload and tests; it does not yet implement network handshake orchestration, challenge freshness tracking, durable trust approval/revocation, replay caches, or an authenticated encrypted transport. A caller must generate a new cryptographically random challenge for every pairing attempt and must not accept a transcript until both signatures and both public-key fingerprints have been checked. Do not transfer KYC or financial events over an unauthenticated socket.

## Next
Implement a durable organization-scoped trust registry with explicit administrator approval and revocation, then connect it to the handshake state machine and encrypted peer channel.

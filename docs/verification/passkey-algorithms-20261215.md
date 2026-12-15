# Desktop software Passkeys, 2026-12-15

The browser's software target is the local encrypted vault. The Windows physical adapter only requests ES256 and is unavailable for a creation request without it. There is no direct browser registration into a live Bitwarden, KeePass or MDBX session. No new CXF or nearby-sync transport is enabled.

| COSE alg | Signature | Public key in attested data |
| --- | --- | --- |
| -7 | ES256 | EC2, P-256 |
| -35, -51 | ES384, ESP384 | EC2, P-384; preserve the requested label |
| -257 | RS256 | RSA modulus and exponent |
| -48, -49, -50 | pure ML-DSA-44, 65, 87 | AKP, 1312 / 1952 / 2592 bytes |

Software keys use the encrypted snapshot with the original PKCS#8 DER. An explicitly specified algorithm is required; a P-384 private key alone cannot distinguish ES384 from ESP384. The public value is checked against the derived SPKI or canonical COSE_Key. The verifier checks each assertion before publication. Registration and assertion flags preserve BE/BS independently of the storage provider. A positive historical counter is advanced under the vault operation lock and checked against the committed snapshot. Stale competing confirmations fail. This is local serialization, not global coordination between copies.

Android archive exchange uses authenticated input. MDBX stores standard Base64 in the encrypted payload, and keeps the original item identity and revision through the provider's remote-state map. The KDBX path uses Monica's protected entry payload, not a generic KeePass Passkey schema. Bitwarden JSON and encrypted native login edits require ECDSA with P-256 or P-384, check the PKCS#8 key against the declared curve, and decline unsupported extensions. Native login edits retain the original encrypted credential fields.

## Interoperability scope

Local JVM probe against [Android ecee96d](https://github.com/Monica-Pass/Monica/commit/ecee96d66f38baac16b0e5e001bed04605a894ca), using the exact PasskeyAlgorithms.kt and CxfPasskeyMaterial.kt sources and a constants-only stand-in for the Room entity:

1. Generate fresh KMP keys for every row. Android decodes the PKCS#8 with the original algorithm; compare its COSE_Key byte for byte with KMP.
2. Generate fresh Android keys. KMP signs synthetic authenticator data and the client data hash with both SPKI and Android-derived COSE inputs. Verify each signature with the Android reference provider.
3. Both directions passed for all seven identifiers. No real account, website, installed Android client, system provider, physical authenticator or official Bitwarden client was exercised in this check.

References: [RFC 9964](https://www.rfc-editor.org/rfc/rfc9964.html), [RFC 9881](https://www.rfc-editor.org/rfc/rfc9881.html), [WebAuthn counters](https://www.w3.org/TR/webauthn-3/#sctn-sign-counter).

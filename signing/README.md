# Release signing (persistent keystore)

This directory holds the **one reusable release keystore** for IBISRUST NOIR.
It is generated **once** and reused for every future release build. Nothing in
the normal build process ever regenerates, overwrites, or rotates it.

## Files

| File | Committed? | Purpose |
|---|---|---|
| `README.md` | yes | This document: procedure, backup rules, verification. |
| `release.keystore` | **no** (gitignored) | The private keystore. Exactly one exists for this app. |
| `keystore.properties` | **no** (gitignored) | Local credentials: `storeFile`, `storePassword`, `keyAlias`, `keyPassword`. |

Never move the keystore into a tracked path, never commit either file, and
never print their passwords in issues, pull requests, logs, or chat.

## Baseline certificate (verify every release against this)

```
Alias:      ibisrust-release
Owner:      CN=IBISRUST NOIR, OU=Release Signing, O=IBISRUST, C=PE
Valid:      2026-12-19 → 2054-05-06 (10 000 days)
SHA-256:    C6:53:F9:A5:B8:60:9F:B3:BB:2D:AD:68:72:BA:89:01:7C:1E:DB:7E:CA:E0:03:96:C1:22:D3:C3:28:96:E8:66
```

Any APK whose signer digest differs from the SHA-256 above is **not** signed
with this app's release key and must be rejected.

## How builds consume it

- **Local:** place `keystore.properties` and `release.keystore` in this
  directory (paths relative to the repository root). `app/build.gradle.kts`
  reads the properties file only when it exists; if any key is missing the
  release build falls back to unsigned instead of failing or inventing a key.
- **CI:** the workflow materializes both files from repository secrets
  (`RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`,
  `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`) only when they are set, then
  runs `assembleRelease` and verifies the produced APK with
  `apksigner verify --print-certs`, asserting the digest matches the
  baseline above. Without secrets the release steps are skipped silently —
  a missing configuration is never reported as configured.

## Backup (do this once, then after any rotation that never happens here)

1. Copy `release.keystore` and `keystore.properties` **together** to at least
   two offline locations (encrypted archive, password manager attachment,
   offline drive). The keystore is useless without its passwords, and the
   passwords are useless without the keystore.
2. Record the baseline SHA-256 above somewhere off this repository so a
   rebuilt machine can still verify future APKs.
3. Losing the keystore means no future update can be installed over existing
   releases (the signature would change) — treat it as irreplaceable.

## Re-creating credentials on a new machine

1. Restore `release.keystore` + `keystore.properties` from backup into this
   directory — **do not run `keytool -genkeypair` again**. A new keystore
   would produce a different certificate and break update installs.
2. For CI, refresh the four repository secrets from the restored files
   (`base64 -w0 release.keystore` for `RELEASE_KEYSTORE_BASE64`).

## Verifying an APK by hand

```sh
keytool -list -v -keystore release.keystore -storepass "$STOREPASS" -alias ibisrust-release | grep SHA256
apksigner verify --print-certs path/to/app-release.apk
```

Both SHA-256 digests must be identical and equal to the baseline above.

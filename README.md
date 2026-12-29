# Paise Ledger

A fresh, offline-first Android personal-finance app. Stage 1 contains the ledger,
INR/paise money handling, categories, monthly budgets, dashboard, and Room
migrations. CSV/PDF import, local AI, backup, and app lock are later stages.

## Privacy and data rules

- No `INTERNET` permission, analytics, ads, accounts, or network calls.
- Android cloud backup is disabled in the manifest and backup rules.
- Transaction and statement contents are never logged.
- Money is stored as integer paise (`Long`) with the fixed currency `INR`.
- Dates are displayed and entered as `DD/MM/YYYY`.

## CI and APKs

GitHub Actions runs unit tests (including a Room migration test), builds APKs,
checks the merged manifest, and uploads the APK files as a workflow artifact.
Open the Actions run on GitHub and download **Artifacts** →
`paise-ledger-apks-*`.

The release build uses a PKCS12 signing key only when these repository Actions
secrets are present:

- `KEYSTORE_BASE64` — base64-encoded PKCS12 keystore
- `KEYSTORE_PASSWORD` — keystore password
- `KEY_PASSWORD` — key password
- `KEY_ALIAS` — key alias

No key or password is committed. If the secrets are absent, CI deliberately
builds only the debug APK and prints a warning; it does not claim a signed
release was produced.

### Phone-friendly signing setup

The current Arena GitHub connection may not have Actions-secrets permission.
If GitHub returns `403 Resource not accessible by integration`, reconnect
GitHub in Arena with that permission, or use the phone browser steps below.
Do not paste a private key or password into chat.

1. On your phone, open this repository in GitHub → **Settings** →
   **Secrets and variables** → **Actions** → **New repository secret**.
2. Generate a PKCS12 keystore on the phone with a trusted local tool. In
   Termux, for example, install `openjdk-17` and use `keytool` with
   `-storetype PKCS12`, a strong password, and alias `paiseledger`.
   Keep the keystore on the phone; never upload it to a public paste service.
3. Base64-encode the `.p12` file with `base64 paise-ledger.p12` (Termux) and
   copy only that output into `KEYSTORE_BASE64`. Enter the passwords and alias
   in the other three secrets. Use the same password for store and key to keep
   PKCS12 tooling consistent.
4. Re-run the Android CI workflow. A signed `app-release.apk` will be uploaded
   alongside the debug APK. Keep this same keystore and secrets for every
   later stage so updates can replace earlier installs.

## Stage status

Stage 1 is implemented in source, but it is not described as working until the
GitHub Actions test/build result is shown in the stage report. Later stages
will add the remaining features and their own APK/test reports.

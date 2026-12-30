# Paise Ledger

A fresh, offline-first Android personal-finance app. The ledger contains INR/paise
money handling, categories, monthly budgets, dashboard, and non-destructive Room
migrations. The current stage adds reviewed CSV statement import. PDF import,
optional local AI category suggestions, encrypted backup, and app lock remain
separate later stages.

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

## CSV import

Open **CSV** in the app and choose a bank CSV through Android's file picker.
The parser supports common Indian bank layouts with date, description/narration,
amount, separate debit/credit columns, and Dr/Cr markers. It handles quoted
Indian-grouped amounts and preserves UPI, IMPS, and NEFT narration text. Amounts
remain integer paise and dates are displayed as `DD/MM/YYYY`.

Every parsed row is shown for review. Possible duplicates are flagged, and rows
can be excluded or removed before saving. The user chooses a category and must
explicitly save the selected rows; no row is saved merely by opening a file.
Invalid or ambiguous rows produce a row-number error instead of a guessed value.
The Room schema is unchanged for this stage.

### CSV phone test list (not yet run)

1. Import a fake CSV containing Indian-grouped debit and credit amounts.
2. Import separate Dr/Cr and UPI/IMPS/NEFT narration examples.
3. Confirm duplicate warnings and exclude a row before saving.
4. Save only the reviewed rows and check the ledger totals and category.
5. Try an invalid row and confirm that no financial contents are logged.
6. Install the CI-produced APK and repeat the import/review/save flow on a phone.

## Stage status and verification

CSV source and fake-data unit tests are present. CI runs the unit/Room tests,
debug and signed-release APK builds, merged-manifest privacy checks, and
`apksigner` verification when the four signing secrets are configured. The
latest CI result and downloadable APK artifact are tracked in PR #3. Phone tests
have not yet been run; no phone-test result or merge is claimed. Later stages
will have their own PRs, tests, APK reports, and phone-test lists.

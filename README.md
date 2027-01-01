# Paise Ledger

A fresh, offline-first Android personal-finance app. The ledger contains INR/paise
money handling, categories, monthly budgets, dashboard, and non-destructive Room
migrations. Reviewed CSV and positioned-text PDF statement import, offline
local-AI category suggestions, and explicitly reviewed category-name suggestions
are implemented; phone verification and PR review are still pending. Encrypted
backup and app lock remain separate later stages.

## Roadmap (later stages, not in PR #5)

These items are planned separately and are not implemented in PR #5:

1. **QR pay:** Scan a UPI QR offline, enter amount, remark and category, then open
   GPay, PhonePe or another UPI app. Save the entry as **Pending**; mark it **Paid**
   only if the user confirms. Never store the UPI PIN. Match the entry with later
   statement imports to avoid duplicates. Test early whether payment apps accept
   this handoff.
2. **Accounts and cards:** Support several bank accounts, cards and cash, each
   shown as a card with its own transactions. Imports choose an account. Transfers
   between my accounts don't count as income or expense. Existing entries move to
   a default account without data loss.
3. **Privacy:** PIN or fingerprint lock, auto-lock, hide amounts and details with
   one tap, and block screenshots and recent-app previews.
4. **Home screen widget:** One tap opens the QR scanner after unlock. It shows no
   balances or transactions.

Encrypted backup/restore remains in the goal. All roadmap work must use only
libraries with permissive licences that need no `INTERNET` permission.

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

## Statement import

Open **Import** in the app and choose a bank CSV or PDF through Android's file picker.
The parser supports common Indian bank layouts with date, description/narration,
amount, separate debit/credit columns, and Dr/Cr markers. It handles quoted
Indian-grouped amounts and preserves UPI, IMPS, and NEFT narration text. Amounts
remain integer paise and dates are displayed as `DD/MM/YYYY`.

Every parsed row is shown for review. Possible duplicates are flagged, and rows
can be edited, excluded, or removed before saving. Amount, Income/Expense, date,
description, category (including **Unsure**), and inclusion are all reviewed in
memory. The user chooses a real category and must explicitly save the selected
rows; no row is saved merely by opening a file. Invalid or ambiguous rows produce
a row-number error instead of a guessed value. Duplicate warnings are recalculated
after edits without silently changing inclusion. The Room schema is unchanged.

### Reviewed category names

**Suggest category names** builds a separate draft from included, uncategorized
rows. Deterministic keyword rules run first, followed by saved/review history and
existing-category matching; only leftover rows use the local model. Defaults include
`fuel` and `petrol` → **Fuel**, and `salary` → **Salary** only for credit/income rows.
Existing equivalent categories are reused, and near-duplicates such as Bill/Bills
are grouped or rejected for review rather than inserted twice. The exact old default
rule text is upgraded once; custom edited rules are preserved.

The review dialog shows each name's actual row count. You can tick, rename, merge,
or remove names before anything is created. **Create names & match rows** is the
only action that creates categories; it returns updated in-memory review assignments,
while CSV transactions still require the separate explicit Save action. Unclear
rows remain **Unsure**, and AI-origin row matches remain exactly **AI - check** until
accepted or edited. Cancelling the draft or an inference request creates no categories
and saves no rows. Suggestion messages count the actual selected rows covered,
including categories chosen before the current run.

The phone checklist is in
[docs/category-name-suggestions-phone-tests.md](docs/category-name-suggestions-phone-tests.md).

### CSV phone test list (not yet run)

1. Import a fake CSV containing Indian-grouped debit and credit amounts.
2. Import separate Dr/Cr and UPI/IMPS/NEFT narration examples.
3. Confirm duplicate warnings and exclude a row before saving.
4. Save only the reviewed rows and check the ledger totals and category.
5. Try an invalid row and confirm that no financial contents are logged.
6. Install the CI-produced APK and repeat the import/review/save flow on a phone.

### PDF import (Canara, Axis, PhonePe)

PDF import is offline and INR-only. It uses PDFBox positioned glyphs and the app's
own line/column parser; it does not send statement text to a network service or to
AI. Canara supports multiline particulars and `Chq:` rows, Axis supports debit and
credit columns, and PhonePe supports month-name dates, names, DEBIT/CREDIT, ₹
amounts, Transaction ID, and UTR. Multiple pages, Indian comma grouping, opening
balance rows, negative balances, and unreadable rows are handled explicitly.
Running-balance mismatches and possible duplicate UTRs are review warnings, not
automatic deletions. Google Pay is not enabled yet; its row layout is still needed.

The optional PDF password is used only for the current load. PDF bytes and the
password are not written to preferences, Room, logs, or the review model, and
PDFBox uses main-memory-only loading. Unreadable rows appear in the existing
review list as excluded rows and require a validated edit before inclusion. AI
never receives PDF dates or amounts. Opening, reviewing, or cancelling an import
saves nothing; the existing category, **Unsure**, **AI - check**, duplicate, and
explicit Save safeguards apply to PDF rows too.

The fake-data phone checklist is in
[docs/pdf-import-phone-tests.md](docs/pdf-import-phone-tests.md). It has not been
run yet. The unit fixtures use invented names and references only.

## Local AI

The bottom navigation is **Dashboard, Txns, Budgets, AI, Import**. Category management
is available from **Manage categories** on **Budgets**.

The AI tab uses `dev.ffmpegkit-maintained:llama-android:0.1.1` for on-device GGUF
inference. Its repository `LICENSE` is MIT (Jokobee, 2026), and its publishing
configuration declares MIT; GitHub's API license metadata is `other`/`NOASSERTION`.
The earlier rejected 0.5.3 candidate had conflicting Apache-2.0 publishing metadata
and is not used. The pinned AAR submodule commit
`2da668617612d2df773f966e3b0ee22dc2beef7b` contains both Qwen2 and Qwen3.5
architecture implementations; CI also checks their markers in `libllama.so`.
The pinned AAR and its merged app manifest are audited in CI.
The audited merged permissions contain only the app-specific
`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`; there is no `INTERNET`, account,
analytics, advertising, or network-state permission.

Choose a GGUF with Android's document picker. The app takes persistable read
access, revalidates a saved selection after process restart, and keeps the document
at its original URI. The native bridge duplicates the already-open descriptor with
`dup`/`fdopen` and calls the pinned `llama_model_load_from_file_ptr` loader; it does
not reopen a model path or copy the model. The inference context is limited to 2048
tokens. Diagnostic, raw-reply, and elapsed-time lines are not shown. Before loading,
the app installs a no-op callback for llama.cpp/GGML logging and fails closed if that
public hook is unavailable. The limit is 1 GiB.
Load, Unload, Remove, and cooperative Cancel are available; cancellation cannot
forcibly stop a native call in this wrapper. Missing, invalid, oversized, and
cancelled selections are handled without disabling the rest of the app.

The AI tab includes a display-only fake-transaction test with an existing-category
or **Unsure** result. CSV **Suggest categories** uses saved and current-review choices
plus deterministic keyword rules first, even without a loaded model; only unresolved
rows need local AI. Matching ignores capitalization and treats conservative English
singular/plural forms as equivalent in keywords, saved-narration comparisons, and
ledger search. Unresolved or unusable AI outcomes remain explicit **Unsure** drafts
for review rather than guessed categories. Each unresolved row is asked twice with
reversed category order; disagreement or an unusable reply becomes **AI - check**.
The model is told whether each transaction is Income (money in) or Expense (money
out). Suggestions use existing categories, one draft assignment per included row,
and strict response validation. A real AI category proposal requires one Accept tap
or an explicit edit before saving, and is never learned as unconfirmed history.
Users can override every draft; only the explicit Save button persists reviewed
statement rows. **Suggest category names** is a separate review flow for new/existing names;
it does not bypass the existing-category AI protocol or its **AI - check** safeguards.
Prompt and raw-reply text are never logged or displayed; transaction contents are
never logged.

The fake 20-narration rules report is in
[docs/category-rules-report.md](docs/category-rules-report.md). It reports 16 rules
resolutions and 4 rows needing AI in the rules-only run; it is not an AI accuracy
benchmark. See [the phone test list](docs/local-ai-phone-tests.md). Phone tests have
not yet been run, and this stage has not been merged.

## Stage status and verification

CSV and PDF source plus fake-data unit tests are present, along with strict
local-AI suggestion parser tests. CI runs unit/Room tests, the published-AAR
privacy audit, debug and signed-release APK builds, merged-manifest privacy
checks, and `apksigner` verification when the four signing secrets are configured.
The latest result and downloadable APK artifact are on this branch's pull request.
The stage-4 category-name checklist and the PDF phone checklist remain separate
and pending. Phone tests are pending; no phone-test result or merge is claimed.
Encrypted backup and app lock remain separate later stages.

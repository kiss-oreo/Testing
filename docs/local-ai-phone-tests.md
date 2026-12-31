# Local AI phone test list

Check boxes record supplied results; unchecked items remain pending. Use the signed
`app-release.apk` from the latest successful Android CI artifact for this PR (the
artifact name is `paise-ledger-apks-<run-id>`). CI verifies the APK signature before
upload. Do not merge the PR until the results are reviewed and the user explicitly
requests it.

The previous path-based load of **qwen2.5-0.5b Q8 (676 MB)** passed file checks but
failed to load. VersionCode 8 adds a native descriptor-load fallback and an on-screen
numeric diagnostic for that failure. The supplied version-8 phone result was `errno 13`
for the direct path probe, successful descriptor fallback, and a loaded model; the
fake-transaction category reply was still rejected. VersionCode 9 addresses that reply
protocol without changing descriptor loading.

## Setup

- [x] Install the signed release APK on an arm64 Android phone (app min SDK 26).
- [x] Confirm the app opens with no model selected and all existing ledger/CSV
  functions still work.
- [x] Confirm the bottom tabs are exactly **Dashboard, Txns, Budgets, AI, CSV**.
- [x] On **Budgets**, open **Manage categories**, add/rename/delete a test category,
  and return to Budgets.

## Descriptor load diagnostic (versionCode 8)

- [ ] Install the new signed release APK and select **qwen2.5-0.5b Q8 (676 MB)** on
  **AI**, then press **Load**.
- [ ] Record only the on-screen **Native diagnostic** fields: `stage`, `errno`,
  `fallback_stage`, `fallback_errno`, `total_ram_bytes`, and `free_ram_bytes`.
  Do not include a URI, model path, file contents, prompt, or transaction text.
- [ ] Confirm the descriptor fallback loads and unloads with context size **2048**,
  without copying the model or requesting all-files access.

## Model selection and lifecycle

- [ ] On **AI**, confirm the initial status is `not selected`; CSV **Suggest
  categories** and the fake-transaction test are disabled.
- [ ] Choose a valid GGUF through Android's document picker. Confirm filename,
  size, and status are shown. Confirm the selection is revalidated after an app
  process restart and is not loaded automatically.
- [ ] Press **Load** and confirm `loading` changes to `ready`. Press **Unload**,
  then **Load** again. Press **Remove** and confirm `not selected` returns.
- [ ] Cancel the document picker and confirm the previous state is unchanged.
- [ ] Start a load or inference and press **Cancel**. Confirm **Cancelling…** is
  shown, no CSV rows change, and the app remains usable after the native call
  returns. (The wrapper does not provide a hard native stop.)
- [ ] Choose a non-GGUF file, a missing/revoked document, and a file larger than
  1 GiB in separate tests. Confirm a useful `error` state, no crash, and no model
  copy in app-private storage.
- [ ] Repeat with **Qwen3.5-0.8B-Instruct Q4_K_M** or another model within the
  1 GiB limit. Record the actual filename, size, load time, and any device-specific
  limitation without including financial text in bug reports.

## Category reply protocol (versionCode 9)

- [ ] Install the new signed release APK. With the loaded model and existing
  categories, run the fake-transaction test and confirm **Raw model reply (AI test
  only)** appears in the AI test card, including when validation fails. Do not copy
  that reply into logs or a public bug report.
- [ ] Confirm the category request succeeds through the model's chat template. The
  native category path has no plain-text fallback; a missing template is an error.
  CI checks that the chat-template and GBNF sampler symbols are packaged.
- [ ] Confirm replies are bounded to 24 tokens and only existing category names are
  suggested. Unit tests cover quotes, full stops, spaces, capitalization, unknown
  categories, and ambiguous categories.
- [ ] Confirm CSV requests are made one row at a time. If one reply is unusable,
  valid suggestions for other rows remain as reviewed drafts and the failed row is
  not guessed. Nothing is saved automatically.

## Fake transaction and CSV review

- [ ] With a model loaded and existing categories present, enter a fake transaction
  description on **AI**. Confirm the result shows an existing **Suggested category**,
  the raw reply in the AI test card, and **Elapsed time**, and that no transaction was
  saved.
- [ ] Import a fake CSV with at least two included rows and one excluded row.
  Confirm **Suggest categories** is enabled only while the model is ready/loaded.
- [ ] Run **Suggest categories**. Confirm one draft category per included row, only
  existing categories are offered, and the excluded row is unchanged.
- [ ] Override a suggested category on an individual row. Confirm the override is
  retained and that nothing is saved until **Save reviewed rows** is pressed.
- [ ] Clear the review and confirm no transaction was inserted. Repeat Save only
  after explicit review and verify the ledger's integer-paise INR totals.
- [ ] If every model reply is unusable, confirm the error is shown and the review rows
  remain unchanged. If only some replies are unusable, confirm valid row drafts are
  retained and the partial result is reported.

## Offline and privacy checks

- [ ] Enable airplane mode and repeat model loading, fake test, CSV suggestion, and
  manual CSV review/save. Confirm no network is required.
- [ ] Use a unique fake transaction marker. With `adb logcat` running on a
  development machine, confirm the marker does not appear in app or native logs.
  Do not paste real financial text or logs into a public issue.
- [ ] Confirm the merged manifest has no `android.permission.INTERNET`, account,
  analytics, advertising, or network-state permission. CI also audits the published
  AAR and merged manifests.

Record pass/fail and device/Android version for each item. Unchecked version-9 items
remain pending until the user supplies those results. No phone or emulator test of
the new category protocol has been run by the agent.

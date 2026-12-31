# Local AI phone test list — stages 1–2

VersionCode **11** (`0.1.10-stage-2-rules`) is the stage-2 review build. Use the
signed `app-release.apk` from the latest successful Android CI artifact for PR #4
(the artifact name is `paise-ledger-apks-<run-id>`). CI verifies the APK signature
before upload. Check boxes record supplied results; unchecked items remain pending.
Do not merge the PR until the results are reviewed and the user explicitly requests
it. Stages 3–5 have not started.

## Setup and review editing

- [ ] Install the signed release APK on an arm64 Android phone (minimum SDK 26).
  Confirm the app opens, the bottom tabs are **Dashboard, Txns, Budgets, AI, CSV**,
  and existing ledger data is still present after the update.
- [ ] Import a fake CSV containing income and expense rows, Indian-formatted amounts,
  and at least one possible duplicate. Confirm nothing is inserted before review.
- [ ] On every review card, use **Edit row** to change the amount, Income/Expense,
  date, description, category, and Included/Excluded choice. Confirm the card updates
  only in memory and **Save reviewed rows** is still required.
- [ ] Enter an Indian grouped amount and confirm the saved ledger total uses exact
  integer paise. Enter an invalid amount, an impossible date such as `31/02/2026`,
  a zero/negative amount, and a blank description; confirm safe errors and no save.
- [ ] Edit a row to match an existing transaction or another review row. Confirm the
  duplicate warning is recalculated, while the reviewed Included/Excluded choice is
  not silently changed. Exclude the duplicate explicitly if it should not be saved.
- [ ] Choose **Unsure** on a row. Confirm it is visible and **Save reviewed rows** is
  disabled until a real category is selected. Confirm excluded rows do not block save.

## Rules, history, and local AI

- [ ] Create fake categories and save fake transactions with known narrations. Import
  a new row with the same normalized narration and run **Suggest categories**. Confirm
  the past choice is drafted before any model reply is needed.
- [ ] Import a related narration and a keyword narration (for example an existing
  Groceries category and a fake grocery description). Confirm deterministic drafts
  are offered before AI. Conflicting past choices must become **Unsure**, not a guess.
- [ ] Confirm an existing manual category override is retained when suggestions run.
  Excluded rows remain unchanged. Nothing is saved automatically.
- [ ] With a valid model loaded, run the fake-transaction test. Confirm the request
  includes the transaction's Income (money in) or Expense (money out) type and that
  an existing category or exactly **Unsure** is accepted. Unknown prose remains unsafe.
- [ ] Confirm the AI and CSV screens show no native diagnostic, raw model reply, or
  elapsed-time lines. Do not copy prompts, replies, or financial text into bug reports.
- [ ] Confirm one unresolved row is requested at a time; a bad reply does not discard
  valid drafts for other rows. Cancel leaves review rows unchanged.

## Stage 2: deterministic matching and fake corpus

- [ ] Search the ledger for `bill` and `bills` with different capitalization.
  Confirm matching description, note, and category rows use the same singular/plural
  behavior and that keyword rules do not match `billing` as `bill`.
- [ ] Import the fake narrations in [the rules report](category-rules-report.md).
  Confirm the rules-only suggestion run reports 14 deterministic category drafts,
  6 rows needing AI, 6 explicit `Unsure` drafts, and no AI calls.
- [ ] With no Recharge category, confirm `TNEB payment`, `Airtel recharge`, and
  `Airtel recharges` are not guessed by deterministic rules and remain reviewable.
- [ ] With a fake/stub AI response of `Unsure`, confirm no category ID is assigned.
  Do not treat the fake corpus as a real-model accuracy test.

## Offline and privacy checks

- [ ] Enable airplane mode and repeat model loading, fake test, CSV suggestions, manual
  review editing, and manual CSV save. Confirm no network is required.
- [ ] Use a unique fake transaction marker. With `adb logcat` on a development machine,
  confirm the marker does not appear in app or native logs. Do not paste real financial
  text or logs into a public issue.
- [ ] Confirm the merged manifest has no `android.permission.INTERNET`, SMS, account,
  analytics, advertising, or network-state permission. CI audits the published AAR and
  merged manifests.

Record pass/fail and device/Android version for each item. No phone or emulator test
of versionCode 11 has been run by the agent; all items above remain pending until the
user supplies results.

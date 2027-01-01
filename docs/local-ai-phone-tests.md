# Local AI phone test list — stages 1–2

VersionCode **13** (`0.1.12-stage-4-category-names`) is the current review build. Use the
signed `app-release.apk` from the latest successful Android CI artifact for PR #4
(the artifact name is `paise-ledger-apks-<run-id>`). CI verifies the APK signature
before upload. Check boxes record supplied results; unchecked items remain pending.
Do not merge the PR until the results are reviewed and the user explicitly requests
it. No phone/emulator validation of this build has been completed.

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
  Confirm the rules-only suggestion run reports 16 deterministic category drafts,
  4 rows needing AI, 4 explicit `Unsure` drafts, and no AI calls.
- [ ] In the planner test that deliberately disables keyword rules and omits Recharge,
  confirm `TNEB payment`, `Airtel recharge`, and `Airtel recharges` are not guessed
  by deterministic rules and remain reviewable.
- [ ] With a fake/stub AI response of `Unsure`, confirm no category ID is assigned.
  Do not treat the fake corpus as a real-model accuracy test.

## Stage 3: editable rules and conservative AI review

- [ ] Open **AI → Keyword rules → Edit rules**. Confirm the requested TNEB/Airtel/
  recharge → Bills, medical/pharmacy → Health, and biryani/tea/restaurant/hotel →
  Food rules are visible. Edit one rule, save it, leave the app, and reopen it to
  confirm offline persistence. Restore defaults and confirm the requested rules return.
- [ ] Import the requested fake rows: TNEB, Airtel, medicals, biryani, tea stall,
  restaurant, hotel, pharmacy, and every listed keyword. Confirm deterministic rules
  resolve them without an AI call and that an edited rule changes the result.
- [ ] Import `UPI payment to Ravi Kumar` without matching history. Confirm it stays
  **Unsure** and is not sent to AI for a guessed category. Add matching saved history
  and confirm that history resolves it before AI.
- [ ] Import a refund row and confirm it does not inherit a merchant category without
  matching history. Confirm explicit rules and saved history bypass AI.
- [ ] With a stub/model that changes its answer when category order is reversed,
  confirm the row becomes **Unsure**. Confirm invalid replies also remain reviewable.
- [ ] Confirm every AI result in the CSV review list carries the exact label
  **AI - check**. A real proposed category has one **Accept AI - check** action;
  AI **Unsure** has no fake Accept action and requires a manual category or edit.
- [ ] Before accepting an AI guess, confirm **Save reviewed rows** is blocked and the
  proposal does not enter future history. Accept once and confirm saving still
  requires the explicit Save button. Edit a pending row instead and confirm the edit
  clears the AI proposal and is the only confirmed choice.
- [ ] Confirm rules/history overrides, CSV editing, strict validation, duplicate
  warnings, offline operation, and privacy safeguards still work.

## Stage 4: reviewed category names

- [ ] Complete the dedicated [category-name suggestion checklist](category-name-suggestions-phone-tests.md),
  including tick/rename/merge/remove, cancellation, Fuel and credit-only Salary rules,
  AI - check, Unsure, corrected row counts, and the separate explicit CSV save.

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
of versionCode 13 has been run by the agent; all items above remain pending until the
user supplies results.

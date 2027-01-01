# Category-name suggestion phone test list — stage 4

VersionCode **13** (`0.1.12-stage-4-category-names`) is the review build. Use the
signed `app-release.apk` from the latest successful Android CI artifact for PR #4
(`paise-ledger-apks-<run-id>`). CI must pass unit/Room tests and `apksigner` before
this build is called verified. No phone, emulator, tiny-GGUF, or real-model result
is claimed yet. Do not merge PR #4 until the user reviews results and explicitly
asks for it.

Use only fake CSV narrations and fake ledger data. Check boxes are pending until
the tester supplies a result.

## Draft review and cancellation

- [ ] Install the signed arm64 APK (minimum SDK 26), open **CSV**, and import fake
  rows for restaurant, petrol, TNEB, pharmacy, salary credit, and an unclear
  narration. Confirm nothing is inserted into the ledger before review.
- [ ] Tap **Suggest category names**. Confirm short names such as Food, Fuel, Bills,
  Health, and Salary are proposed with their actual row counts. Existing equivalent
  categories are labelled as reused; Bill/Bills-like names are not inserted twice.
- [ ] Before confirming, tick and untick a name, rename it, merge two names, and
  remove another. Confirm row counts and row numbers update correctly and no category
  or transaction has been created.
- [ ] Tap **Cancel** on the draft. Confirm the dialog closes, every review row is
  unchanged, the category list is unchanged, and no CSV rows are saved.
- [ ] Start **Suggest category names** with a loaded model and cancel the inference.
  Confirm cancellation is cooperative, creates no categories, changes no review rows,
  and saves nothing.

## Rules, AI, and confirmation

- [ ] Confirm `fuel` and `petrol` resolve to **Fuel** without an AI call. Confirm
  `salary` resolves to **Salary** only for a credit/income row; a debit narration
  containing salary does not inherit Salary or get sent to AI as a guess.
- [ ] With a model loaded, confirm deterministic rows do not call AI and only leftover
  rows are requested. An invalid or disagreeing AI reply remains reviewable rather
  than becoming a confirmed name.
- [ ] Confirm an AI-origin name/row is labelled exactly **AI - check** after name
  confirmation. Its category may exist, but the row still needs **Accept AI - check**
  or an explicit edit before saving. Unclear rows remain **Unsure**.
- [ ] Tick the proposed names and tap **Create names & match rows**. Confirm only the
  reviewed names are created/reused, all selected rule rows receive the intended
  category, and AI/unclear rows retain their review state. No CSV transaction is
  inserted by this action.
- [ ] Confirm the confirmation message reports the actual number of covered rows,
  created/reused names, AI - check rows, and Unsure rows. Repeat with several rows
  that already had categories before running the older **Suggest categories** action;
  the displayed total must include all of them, not just one new suggestion.
- [ ] Try to save while an AI proposal or Unsure included row remains. Confirm saving
  is blocked. Accept/edit the AI row, choose categories for unclear rows, then use the
  separate **Save reviewed rows** action and verify only the intended rows are inserted.

## Regression and privacy checks

- [ ] Repeat manual category assignment, row editing, duplicate warnings, Unsure,
  exclusion, and existing **Suggest categories** flows. Confirm their safeguards and
  the corrected counts still work.
- [ ] Enable airplane mode and repeat deterministic name suggestions, draft editing,
  cancellation, and manual save. Confirm no network is required.
- [ ] Use a unique fake narration marker and confirm it is not written to app or native
  logs. Do not paste real financial text, prompts, replies, or logs into a public issue.
- [ ] Confirm the merged manifest still has no Internet, account, analytics, advertising,
  SMS, or network-state permission.

Record pass/fail, device, Android version, CI run ID, and APK signature-verification
result for each item. All items remain pending until supplied by the tester.

# PDF import phone test list (fake data only; not yet run)

Use only invented statements, names, account numbers, transaction IDs, UTRs, and
passwords. Do not use a real bank statement or a real password. The CI unit tests
use synthetic positioned glyphs; this checklist is for the APK and has not been
run yet.

1. Install the CI-produced debug APK. Confirm the app still has no INTERNET
   permission and that airplane mode does not prevent PDF review.
2. Canara: import a fake two-page statement with the columns
   `Date | Particulars | Deposits | Withdrawals | Balance`. Include an opening
   balance row, a deposit before a withdrawal, Indian-grouped amounts, a
   multiline `Chq:` narration, and a negative running balance. Confirm the
   opening row is absent and the running balances reconcile.
3. Axis: import a fake statement with
   `Tran Date | Chq No | Particulars | Debit | Credit | Balance | Init. Br.`.
   Include numeric cheque numbers and both debit and credit rows. Confirm the
   cheque number is not mistaken for an amount and directions are correct.
4. PhonePe: import fake blocks dated like `Jan 16, 2026`, with `Paid to` and
   `Received from`, `DEBIT`/`CREDIT`, ₹ amounts, Transaction ID, and UTR. Confirm
   names and references are reviewable.
5. Repeat a fake UTR in two rows, including a bank/PhonePe pair where supported
   by the test fixture. Confirm possible duplicates are flagged, not deleted.
6. Add a deliberately unreadable fake row. Confirm it appears in the existing
   review list, starts excluded, and cannot be saved or sent to AI until edited.
7. Change a running balance so it does not reconcile. Confirm a warning appears
   and the row remains available for explicit review.
8. Open a password-protected fake PDF, enter a wrong password, then cancel. Confirm
   there is no saved password, log entry, or automatic import. Re-select the PDF
   and use the fake password; confirm it works only for that import.
9. Open and cancel the review editor without applying an edit. Confirm no
   transaction or category is saved. Use **Unsure** and **AI - check** as usual;
   accept an AI proposal explicitly or edit it before saving.
10. Confirm AI prompts never receive PDF dates or amounts. Save only selected,
    categorized rows with the explicit Save button and verify the source note.
11. Repeat the flow on the signed release APK when CI signing secrets are
    available. Record the APK versionCode and signature verification result.

Google Pay is intentionally not included; its row layout is still needed.

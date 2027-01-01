# PDF import phone test list (fake data only; device checklist not yet run)

Use only invented statements, names, account numbers, transaction IDs, UTRs, and
passwords. Do not use a real bank statement or a real password. The CI unit tests
use synthetic positioned glyphs; this checklist is for the APK and has not been
run on a device yet. The current PDF-fix build is versionCode 18. See the
[synthetic layout report](pdf-import-synthetic-tests.md) for measured fake-data
row counts and reconciliation results.

1. Install the CI-produced debug APK. Confirm the app still has no INTERNET
   permission and that airplane mode does not prevent PDF review.
2. Canara: import a fake two-page statement with the columns
   `Date | Particulars | Deposits | Withdrawals | Balance`. Include an opening
   balance row, a deposit before a withdrawal, Indian-grouped amounts, a
   multiline `Chq:` narration, and a negative running balance. Include client,
   phone/IFSC, opening, and closing balance rows; confirm they are not counted
   as transactions or unreadable rows and are used only for reconciliation.
   Confirm the opening row is absent and opening + credits - debits = closing.
3. Axis: import a fake statement with
   `Tran Date | Chq No | Particulars | Debit | Credit | Balance | Init. Br.`.
   Include numeric cheque numbers and both debit and credit rows. Confirm the
   cheque number is not mistaken for an amount and directions are correct.
   Include a merged `10.19 10.19 1595` credit/balance/branch cell and a merged
   debit/balance/branch cell, right-aligned numbers, a two-line description with
   the date on the LAST line, and an opening `.00`. Confirm all rows are read,
   the description stays together, branch text is not an amount, and the review
   shows rows found/read/unreadable plus the opening + credits - debits = closing
   result.
4. PhonePe: import fake blocks dated like `Jan 16, 2026`, with `Paid to` and
   `Received from`, `DEBIT`/`CREDIT`, ₹ amounts, Transaction ID, and UTR. Use
   `Transaction ID T000123`, `Transaction ID. T000456`, `Transaction ID: T000789`,
   and equivalent UTR labels with a space, dot, and colon. Confirm names are the
   only description text, both references remain available as references, and
   a row with either reference present has no missing-reference warning.
5. Import a fake PhonePe statement with one row missing Transaction ID, one
   missing UTR, and one missing both. Confirm only the last row warns that both
   are missing. Confirm descriptions never contain Transaction ID or UTR values.
6. Import fake readable and deliberately unreadable rows on separate pages.
   Confirm the review summary reports rows found and unreadable rows across all
   pages, every candidate appears in review, and unreadable rows start excluded.
   An unreadable row cannot be saved or sent to AI until edited.
7. Repeat a fake UTR in two rows, including a bank/PhonePe pair where supported
   by the test fixture. Confirm possible duplicates are flagged, not deleted.
8. Change a running balance so it does not reconcile. Confirm a warning appears
   and the row remains available for explicit review.
9. Open a password-protected fake PDF, enter a wrong password, then cancel. Confirm
   there is no saved password, log entry, or automatic import. Re-select the PDF
   and use the fake password; confirm it works only for that import.
10. For an unknown fake shop payment, make both local AI answers return `Bills`.
    Confirm the row becomes AI-originated `Unsure`, with no accept proposal. A
    matching fake history entry or editable keyword rule remains deterministic.
11. Choose a category for one fake shop row. Confirm an offer appears for other
    included rows with the same shop name but different Transaction IDs/UTRs.
    Confirm only the confirmed targets change; unrelated, excluded, and unreadable
    rows stay unchanged.
12. Open and cancel the review editor without applying an edit. Confirm no
    transaction or category is saved. Use **Unsure** and **AI - check** as usual;
    accept an AI proposal explicitly or edit it before saving.
13. Confirm AI prompts never receive PDF dates, amounts, Transaction IDs, or UTRs.
    Save only selected, categorized rows with the explicit Save button and verify
    that both references are retained in the source note, not the description.
14. Repeat the flow on the signed release APK when CI signing secrets are
    available. Record the APK versionCode and signature verification result.

Google Pay is intentionally not included; its row layout is still needed. No AI
on/off switch is needed: an unloaded model is sufficient.

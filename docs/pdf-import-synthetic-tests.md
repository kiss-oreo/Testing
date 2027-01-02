# Synthetic PDF layout report

These fixtures use invented names, account details, references, and amounts only.
The Android unit/PDFBox suite verifies the results below; this is not a claim that
the phone checklist has been run. The 162-row credit fixture is generated as real
PDF bytes and imported through PDFBox as well as exercised with positioned glyphs.

| Made-up fixture | Rows found | Read | Unreadable | Opening + credits - debits = closing |
| --- | ---: | ---: | ---: | --- |
| Axis merged `10.19 10.19 1595` cell, right-aligned numbers, multiline particulars with date on the last line, opening `.00` | 1 | 1 | 0 | ₹0.00 + ₹10.19 - ₹0.00 = ₹10.19; closing ₹10.19 — **YES** |
| Axis merged debit/balance/branch cell with opening ₹10.00 | 1 | 1 | 0 | ₹10.00 + ₹0.00 - ₹2.00 = ₹8.00; closing ₹8.00 — **YES** |
| Axis 162 multiline rows with merged credit numeric cells (positioned text and generated PDF) | 162 | 162 | 0 | ₹0.00 + ₹1,650.78 - ₹0.00 = ₹1,650.78; closing ₹1,650.78 — **YES** |
| Axis 162 multiline rows with merged debit/balance/branch cells | 162 | 162 | 0 | ₹2,000.00 + ₹0.00 - ₹1,650.78 = ₹349.22; closing ₹349.22 — **YES** |
| Canara client/phone/IFSC metadata, opening/closing rows, one credit and one debit | 2 | 2 | 0 | ₹0.00 + ₹10.00 - ₹2.00 = ₹8.00; closing ₹8.00 — **YES** |
| Same Canara fixture with a deliberately wrong closing balance | 2 | 2 | 0 | ₹0.00 + ₹10.00 - ₹2.00 = ₹8.00; closing ₹9.00 — **NO**; both rows remain available for review |

Additional assertions:

- Axis branch text (`1595`) and numeric amounts are not included in the narration.
- Merged debit/balance/branch cells recover one expense and one running balance;
  separate conflicting debit/credit cells remain unreadable for explicit review.
- A PDF UPI row retains payee `Fake Payee` and remark `restaurant`, while its
  transaction ID, UTR, and timestamp stay out of the category-matching description.
- Canara client details, phone/IFSC, opening balance, and closing balance do not
  become transactions or unreadable rows; balances are used only for checking.
- The review UI shows rows found, read, and unreadable, plus the reconciliation
  result. Missing anchors or unreadable transaction rows make the check not
  verifiable rather than producing a false match.

The device checklist is in [pdf-import-phone-tests.md](pdf-import-phone-tests.md).
It remains separate and pending. CI also builds and verifies the signed release
APK when the repository signing secrets are configured; the current app version
is versionCode 18.

# Deterministic category rules — fake narration report

This is a fake-data rules test, not a real-model evaluation. The test uses the
following existing fake categories: Food, Transport, Fuel, Groceries, Bills,
Recharge, Salary, Rent, Health, Shopping, and Entertainment. It runs with no saved history
and `modelAvailable = false`, so no model is called.

The editable defaults include the requested mappings: `TNEB`, `Airtel`, and
`recharge` to **Bills**; `medical` and `pharmacy` to **Health**; and `biryani`,
`tea`, `restaurant`, and `hotel` to **Food**. Existing deterministic defaults for
salary, rent, groceries, transport, shopping, and related bill/food keywords are
retained. New defaults map `fuel` and `petrol` to **Fuel**, and restrict `salary` to
**Salary** for credit/income transactions only (`salary (credit only) > Salary` in
editable rule text). A debit containing `salary` does not inherit that rule.

| # | Fake Indian narration | Expected category / review target | Rules-only outcome |
|---:|---|---|---|
| 1 | TNEB bill payment | Bills | Rules — Bills |
| 2 | TNEB bills payment | Bills | Rules — Bills (plural) |
| 3 | Airtel recharge | Bills | Rules — Bills (explicit Airtel/recharge rule) |
| 4 | Airtel recharges | Bills | Rules — Bills (plural) |
| 5 | Monthly electricity bill | Bills | Rules — Bills |
| 6 | Grocery store | Groceries | Rules — Groceries |
| 7 | Supermarket groceries | Groceries | Rules — Groceries |
| 8 | Uber ride | Transport | Rules — Transport |
| 9 | Petrol pump | Fuel | Rules — Fuel |
| 10 | Salary credit | Salary | Rules — Salary |
| 11 | House rent | Rent | Rules — Rent |
| 12 | Pharmacy medicine | Health | Rules — Health |
| 13 | Online shopping | Shopping | Rules — Shopping |
| 14 | Restaurant dinner | Food | Rules — Food |
| 15 | TNEB payment | Bills | Rules — Bills |
| 16 | Airtel payment | Bills | Rules — Bills |
| 17 | Cafe coffee | Food (AI review target) | AI needed — Unsure in this run |
| 18 | Book store | Shopping (AI review target) | AI needed — Unsure in this run |
| 19 | Cab ride | Transport (AI review target) | AI needed — Unsure in this run |
| 20 | Movie tickets | Entertainment (AI review target) | AI needed — Unsure in this run |

## Counts from the rules-only test

- **Rules resolved:** 16 rows (rows 1–16).
- **Need AI because rules/history did not resolve them:** 4 rows (rows 17–20).
- **Explicit `Unsure` drafts in this rules-only run:** 4 rows.
- **AI calls:** 0.

The expected category for an AI-needed row is only a review target. It is not an
assertion that a model will choose that category, and no AI accuracy is claimed.
Separate planner tests intentionally pass `keywordRules = emptyList()` and use
categories without Recharge to verify that disabling rules does not invent a
category for `TNEB payment`, `Airtel recharge`, or `Airtel recharges`.

## Matching and safety checks

- `bill`, `BILLS`, and `Bills` are equivalent for deterministic keyword matching.
- `category`/`categories` and `knife`/`knives` are equivalent.
- Matching ignores capitalization and punctuation between words.
- Keyword rules use complete words, so `bill` does not match `billing`.
- Ledger search retains its useful partial-word behavior and uses the same
  case-insensitive singular/plural matcher for description, note, and category.
- Conflicting saved choices become `Unsure`; they are not sent to AI as a guess.
- Unrecognized UPI/person narrations and refund-like narrations remain `Unsure`
  without matching history; explicit merchant keyword rules can identify known
  UPI merchants, but refunds do not inherit a merchant category.
- Each unresolved row is requested twice with reversed category order. Disagreement,
  an invalid reply, or an AI `Unsure` result remains reviewable as **AI - check**.
- A non-null AI category is only a proposal until one Accept tap or an explicit
  edit. Pending AI proposals do not enter confirmed history or pass save validation.

The executable fixture and assertions are in
`app/src/test/java/io/github/kissoreo/paiseledger/domain/CategorySuggestionCorpusTest.kt`.
Additional requested-row and safeguard tests are in
`app/src/test/java/io/github/kissoreo/paiseledger/domain/CategorySuggestionSafetyTest.kt`.

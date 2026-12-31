# Deterministic category rules — fake narration report

This is a fake-data rules test, not a real-model evaluation. The test uses the
following existing fake categories: Food, Transport, Groceries, Bills, Recharge,
Salary, Rent, Medical, Shopping, and Entertainment. It runs with no saved history
and `modelAvailable = false`, so no model is called.

| # | Fake Indian narration | Expected category / review target | Rules-only outcome |
|---:|---|---|---|
| 1 | TNEB bill payment | Bills | Rules — Bills |
| 2 | TNEB bills payment | Bills | Rules — Bills (plural) |
| 3 | Airtel recharge | Recharge | Rules — Recharge (existing category name) |
| 4 | Airtel recharges | Recharge | Rules — Recharge (plural) |
| 5 | Monthly electricity bill | Bills | Rules — Bills |
| 6 | Grocery store | Groceries | Rules — Groceries |
| 7 | Supermarket groceries | Groceries | Rules — Groceries |
| 8 | Uber ride | Transport | Rules — Transport |
| 9 | Petrol pump | Transport | Rules — Transport |
| 10 | Salary credit | Salary | Rules — Salary |
| 11 | House rent | Rent | Rules — Rent |
| 12 | Pharmacy medicine | Medical | Rules — Medical |
| 13 | Online shopping | Shopping | Rules — Shopping |
| 14 | Restaurant dinner | Food | Rules — Food |
| 15 | TNEB payment | Bills (AI review target) | AI needed — Unsure in this run |
| 16 | Airtel payment | Recharge (AI review target) | AI needed — Unsure in this run |
| 17 | Cafe coffee | Food (AI review target) | AI needed — Unsure in this run |
| 18 | Book store | Shopping (AI review target) | AI needed — Unsure in this run |
| 19 | Cab ride | Transport (AI review target) | AI needed — Unsure in this run |
| 20 | Movie tickets | Entertainment (AI review target) | AI needed — Unsure in this run |

## Counts from the rules-only test

- **Rules resolved:** 14 rows (rows 1–14).
- **Need AI because rules/history did not resolve them:** 6 rows (rows 15–20).
- **Explicit `Unsure` drafts in this rules-only run:** 6 rows.
- **AI calls:** 0.

The expected category for an AI-needed row is only a review target. It is not an
assertion that a model will choose that category, and no AI accuracy is claimed.
Separate planner/inference tests use categories without Recharge and verify that
`TNEB payment`, `Airtel recharge`, and `Airtel recharges` remain unresolved by
rules; a fake `Unsure` AI response is retained without a category ID.

## Matching checks

- `bill`, `BILLS`, and `Bills` are equivalent for deterministic keyword matching.
- `category`/`categories` and `knife`/`knives` are equivalent.
- Matching ignores capitalization and punctuation between words.
- Keyword rules use complete words, so `bill` does not match `billing`.
- Ledger search retains its useful partial-word behavior and uses the same
  case-insensitive singular/plural matcher for description, note, and category.
- Conflicting saved choices become `Unsure`; they are not sent to AI as a guess.

The executable fixture and assertions are in
`app/src/test/java/io/github/kissoreo/paiseledger/domain/CategorySuggestionCorpusTest.kt`.

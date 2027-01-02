# Best-match synthetic test report

Status: implementation and synthetic regressions added; CI and phone verification are
separate checks. No real customer statement, real shop, or real password is used.

## Offline catalog

The built-in catalog is original app data, works without a network, and requires no
per-shop rule maintenance. It includes hardware, traders, stores, medicals, cinemas,
travels, bhavan, and common everyday merchant words/brands.

## Synthetic domain cases

- `Paid to Zqx Shop` with different invented Transaction ID/UTR values: exact
  same-shop `history`, with no AI call.
- `Zqx Shop` history followed by the invented typo `Zqx Shpo`: `similar`, an
  unconfirmed proposal, and one-tap acceptance before learning.
- `Havells`, `IndiaMART`, `DMart`, `Medplus`, `PVR`, `IRCTC`, and
  `society maintenance`: deterministic `word` matches for Hardware, Traders,
  Stores, Medicals, Cinemas, Travels, and Bhavan respectively.
- `Havells` with no Hardware category: a `word` creation offer for Hardware,
  not a Bills or Food fallback.
- An automatic `word` assignment is saved with `categoryConfirmed=false` and does
  not create a shop correction.
- `Accept all` lists both a `similar` and an `AI - check` proposal before either
  is accepted.
- An unsupported invented shop payment for which both AI replies say `Food`
  remains AI-originated Unsure with no accept proposal.

## Unsure count

The synthetic four-row case contains two invented shops with no evidence
(`Zqx Shop One`, `Vbn Shop Two`) and two catalog rows (`Havells`, `Medplus`).
With no model available, the expected result is **2 Unsure rows**; the two catalog
rows are filled with `word` and are not counted as Unsure.

The executable regression is
`app/src/test/java/io/github/kissoreo/paiseledger/domain/BestMatchSyntheticShopTest.kt`.
Record the CI result here after the run; do not treat this expected count as a
phone-test result.

## APK / phone follow-up

1. Run the new unit and Room migration tests in CI.
2. Install the newly built signed release APK and verify its signature.
3. On a phone, import only invented CSV/PDF rows and confirm the row-level reason
   labels, one-tap similar/AI acceptance, Accept-all confirmation list, and
   missing-category creation offer.
4. Confirm a manual correction survives relaunch for the same shop with a new
   invented UTR, while an automatic `word` fill does not become history.
5. Confirm unreadable/excluded rows, reference separation, PDF password wiping,
   and unsupported-shop AI Unsure behavior remain unchanged.

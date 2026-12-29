# Account registration tooltip: data and limits

The 100Gram calendar first uses the official registration month, when Telegram already provided a valid month for the peer. When absent, a local estimate is possible only within a supported statistical band. Opening a profile and tapping a calendar with an official or local date do not initiate an external lookup. If neither source has a date, a deliberate tap on the icon-only calendar can request an external estimate. The accessible action description states that the selected profile ID is sent to the third-party @ayugrambot through the current Telegram account; there is no added visible caption. The enabled, attached calendar icon must be fully visible and the external action must apply both before and after the eligibility refresh. There is no automatic profile-open query or follow-up confirmation modal. The bot result is an approximate month/year, not an official or exact date; failures remain unavailable and are not retried automatically. See [manual lookup](../Tools/hundredgram/registration-date/manual_lookup.md).

## Public source and license

* [Jobians/telegram-id-age, pinned revision b7fd87456c1f76a026cd5c71fe7a9e7b2cf4d014](https://github.com/jobians/telegram-id-age/tree/b7fd87456c1f76a026cd5c71fe7a9e7b2cf4d014). The package manifest and README declare MIT, copyright 2025 JOBIANSTECHIE.
* The source documents collecting Telegram `MessageActionContactSignUp` events. These are signup notifications, not a guaranteed account creation date. ID allocation is not strictly chronological, particularly for later accounts. The sample is small and biased; it is not representative of all accounts.

Only anonymous, aggregated bands rounded to multiples of one million IDs and calendar months are bundled. The bundled local aggregate contains no original ID/date pairs, identities, names, sessions or raw source dataset. We do not execute the upstream collector. The separate disclosed external lookup is not part of this aggregate; its results are not bundled, persisted or used to train the local model.

## Conservative calibration

Run locally with an authorized local copy of the pinned MIT dataset:

```sh
python3 Tools/hundredgram/registration-date/build_aggregate.py LOCAL_DATASET_JSON \
  > TMessagesProj/src/main/java/org/telegram/messenger/hundredgram/RegistrationDateBands.java
```

The script groups each three neighboring positive observations in ID order only when the entire span is at most 100 million IDs and dates are at most three months apart. It rounds inward to full million-ID bands. For a band covered by multiple windows, all their observations must still fit within three months. The estimate is the lower median month, not an interpolation of individual account timestamps. A 50-million-ID block is excluded when any leave-one-out prediction in that block erred by more than four months. No extrapolation across gaps or beyond rounded observed bounds.

Calibration output at the pinned revision:

| Measure | Result |
| --- | ---: |
| Valid positive observations (one non-account sentinel omitted) | 234 |
| Leave-one-out predictions before rejecting outlier blocks | 109 |
| Within 3 months before rejection | 94 |
| Worst observed holdout error before rejection | 6 months |
| Coarse blocks rejected | 9 |
| Retained holdout predictions | 92 |
| Retained within 3 months | 86 |
| Retained mean absolute error | 1.49 months |
| Worst retained holdout error | 4 months |
| Bundled coarse bands | 87 |

The post-filter holdout figures reuse the calibration set to identify bad blocks, so they are not independent validation or a promised error bound. An unseen account may differ by more than these observed errors. We show an approximate month with a visible caveat; sparse and contradictory ranges remain unavailable. In particular, supported bands are only a subset of the full ID range.

## Coverage gaps and independent-source check (2026-12-28)

The current 87 disjoint aggregate bands cover 1,957 million possible numeric ID values, not an estimated count or proportion of actual Telegram accounts. A particularly large unsupported interval is **369 million (inclusive) to 5,023 million (exclusive)**. The nearby reliable model bins correspond to February 2017 and December 2021; this does not establish a registration date for any account in the interval, including spring 2017. Accounts in gaps elsewhere are likewise unsupported. The app deliberately refuses to extrapolate over these gaps.

The [official Telegram action-bar documentation](https://core.telegram.org/api/action-bar#account-information) describes registration-month metadata for first-contact information. The [TDLib account-info reference](https://core.telegram.org/tdlib/docs/classtd_1_1td__api_1_1account_info.html) also permits unknown month/year values. Its absence is normal; 100Gram never initiates a contact or automatic lookup to obtain it. The optional external estimate is a separate, deliberately activated action only when the official and local results are both unavailable.

A further public-source review found no new independent, suitably licensed user-account calibration covering the missing years:

* [AmanoTeam/python-getids](https://github.com/AmanoTeam/python-getids) and [SantiiRepair/tdage](https://github.com/SantiiRepair/tdage) are MIT utilities based on the small historical anchor table. Their observations within the large gap were already represented in the pinned source; adopting them would not provide independent validation or fill the gap.
* [dizzycoder1112/telegram-user-creation-date-estimate](https://github.com/dizzycoder1112/telegram-user-creation-date-estimate) uses the same inherited table. [lastochkin-group/telegram-account-age-estimator](https://github.com/lastochkin-group/telegram-account-age-estimator) supplied no independent gap observations or explicit reusable dataset license.
* [TGScope's channel-ID research](https://tgscope.io/rnd/telegram-channel-id-clock) concerns a different identifier namespace, not user registration. Message archives provide evidence that an account existed by a given date, not the month it was created.
* Public descriptions of remote registration-date services and bot interfaces do not provide a compatible independently verifiable aggregate calibration artifact. Such services are not independent calibration datasets and their responses are not imported into the local aggregate. An explicitly activated external estimate is a separate runtime feature.

A future expansion requires genuinely independent, permissively licensed calibration aggregates with documented provenance, enough observations per interval, and holdout error checks. Raw personal account data and guesses from private profiles are not inputs. Until then, the local aggregate continues to return only a supported estimate or unavailable; any separately requested external value is labelled approximate.

## MIT attribution and notice

MIT License

Copyright (c) 2025 JOBIANSTECHIE

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

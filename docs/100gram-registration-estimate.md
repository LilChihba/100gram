# Account registration tooltip: data and limits

The calendar first displays the official registration month, when Telegram already provided a valid month for the peer. No query or separate service is initiated. When absent, a local estimate is possible only for a supported statistical band; all other IDs show unavailable. The date is never presented as exact when inferred.

## Public source and license

* [Jobians/telegram-id-age, pinned revision b7fd87456c1f76a026cd5c71fe7a9e7b2cf4d014](https://github.com/jobians/telegram-id-age/tree/b7fd87456c1f76a026cd5c71fe7a9e7b2cf4d014). The package manifest and README declare MIT, copyright 2025 JOBIANSTECHIE.
* The source documents collecting Telegram `MessageActionContactSignUp` events. These are signup notifications, not a guaranteed account creation date. ID allocation is not strictly chronological, particularly for later accounts. The sample is small and biased; it is not representative of all accounts.

Only anonymous, aggregated bands rounded to multiples of one million IDs and calendar months are bundled. The app contains no original ID/date pairs, identities, names, sessions, bot integrations, remote queries or raw source dataset. We do not execute the upstream collector.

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

#!/usr/bin/env python3
"""Generate only coarse anonymous ID-band statistics from a local public MIT input.

Pass a local copy of jobians/telegram-id-age/dataset.json at the pinned revision
documented in docs/100gram-registration-estimate.md. No network or account access,
and no raw source rows are emitted by this program.
"""
import datetime
import json
from pathlib import Path
import sys

STEP = 1_000_000
SPAN = 100_000_000
OUTLIER_BLOCK = 50  # million-ID blocks
MONTH_SPREAD = 3
MAX_HOLDOUT_ERROR = 4

def load_points(rows):
    points = {}
    for row in rows:
        try:
            identifier = int(row["id"])
            date = datetime.date.fromisoformat(row["date"])
        except (ValueError, KeyError, TypeError):
            raise ValueError("Invalid source record") from None
        if identifier <= 0:
            # The pinned data contains one non-account sentinel. Never calibrate from it.
            continue
        if identifier > 2**63 - 1 or date.year < 2013:
            raise ValueError("Out-of-range source record")
        month = date.year * 12 + date.month - 1
        if identifier in points and points[identifier] != month:
            raise ValueError("Conflicting source records")
        points[identifier] = month
    return sorted(points.items())

def candidates(points):
    out = []
    for i in range(len(points) - 2):
        sample = points[i:i+3]
        a, b = sample[0][0], sample[-1][0]
        months = [x[1] for x in sample]
        lo, hi = (a + STEP - 1) // STEP, b // STEP
        if hi > lo and b - a <= SPAN and max(months) - min(months) <= MONTH_SPREAD:
            out.append((lo, hi, i))
    return out

def predict(points, windows, band):
    selected = {i + j for lo, hi, i in windows if lo <= band < hi for j in range(3)}
    months = sorted(points[i][1] for i in selected)
    if not months or months[-1] - months[0] > MONTH_SPREAD:
        return None
    return months[(len(months) - 1) // 2]

def build(points):
    # Out-of-sample prediction for each held-out record. Exclude every
    # 50M-ID block having a held-out error over four calendar months.
    holdout = []
    rejected = set()
    for i, (identifier, month) in enumerate(points):
        train = points[:i] + points[i+1:]
        band = identifier // STEP
        guess = predict(train, candidates(train), band)
        if guess is not None:
            error = abs(guess - month)
            holdout.append((band // OUTLIER_BLOCK, error))
            if error > MAX_HOLDOUT_ERROR:
                rejected.add(band // OUTLIER_BLOCK)
    windows = candidates(points)
    cells = sorted({x for lo, hi, _ in windows for x in range(lo, hi)})
    ranges = []
    for x in cells:
        if x // OUTLIER_BLOCK in rejected:
            continue
        guess = predict(points, windows, x)
        if guess is None:
            continue
        if ranges and ranges[-1][1] == x and ranges[-1][2] == guess:
            ranges[-1][1] = x + 1
        else:
            ranges.append([x, x + 1, guess])
    # Only aggregate counts/errors; never print any held-out identifier.
    before = [e for _, e in holdout]
    after = [e for block, e in holdout if block not in rejected]
    stats = {
        "observations": len(points),
        "holdout_predictions": len(before),
        "holdout_within_3_months": sum(e <= 3 for e in before),
        "holdout_max_month_error": max(before, default=0),
        "excluded_coarse_blocks": len(rejected),
        "retained_holdout_predictions": len(after),
        "retained_within_3_months": sum(e <= 3 for e in after),
        "retained_max_month_error": max(after, default=0),
        "retained_mean_absolute_month_error": round(sum(after) / max(len(after), 1), 2),
        "rounded_bands": len(ranges),
        "covered_millions": sum(hi - lo for lo, hi, _ in ranges),
    }
    return ranges, stats

def render(ranges):
    rows = "".join(f"        {{ {lo}, {hi}, {m} }},\n" for lo, hi, m in ranges)
    return (
        "package org.telegram.messenger.hundredgram;\n\n"
        "/** Generated anonymous statistics; see docs/100gram-registration-estimate.md.\n"
        " * Source: Jobians/telegram-id-age, MIT, copyright 2025 JOBIANSTECHIE.\n"
        " * Bounds are million-ID multiples, [inclusive, exclusive]; months are year*12+month-1. */\n"
        "final class RegistrationDateBands {\n"
        "    static final int[][] RANGES = {\n" + rows +
        "    };\n"
        "    private RegistrationDateBands() {}\n"
        "}\n"
    )

if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("usage: build_aggregate.py LOCAL_LICENSED_DATASET_JSON")
    points = load_points(json.loads(Path(sys.argv[1]).read_text(encoding="utf-8")))
    ranges, stats = build(points)
    print(json.dumps(stats, sort_keys=True), file=sys.stderr)
    print(render(ranges), end="")

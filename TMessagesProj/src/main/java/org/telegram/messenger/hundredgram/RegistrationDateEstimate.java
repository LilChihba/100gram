package org.telegram.messenger.hundredgram;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure local lookup of disclosed registration months or coarse aggregate bands. */
public final class RegistrationDateEstimate {
    private static final Pattern EXACT = Pattern.compile("(0?[1-9]|1[0-2])\\.([0-9]{4})");
    private static final int FIRST_MONTH = 2013 * 12;
    private static final long BAND_SIZE = 1_000_000L;

    private RegistrationDateEstimate() {}

    public static final class Result {
        public final String month;
        public final boolean official;
        private Result(int month, boolean official) {
            this.month = String.format(Locale.ROOT, "%02d.%04d", month % 12 + 1, month / 12);
            this.official = official;
        }
    }

    public static Result resolve(long userId, String primaryMonth, String fallbackMonth) {
        Calendar now = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        return resolveAt(userId, primaryMonth, fallbackMonth, now.get(Calendar.YEAR) * 12 + now.get(Calendar.MONTH));
    }

    static Result resolveAt(long userId, String primaryMonth, String fallbackMonth, int latestMonth) {
        if (userId <= 0) return null;
        int exact = parseExact(primaryMonth, latestMonth);
        if (exact < 0) exact = parseExact(fallbackMonth, latestMonth);
        if (exact >= 0) return new Result(exact, true);

        // Every band is interior to observed intervals and passes the conservative model filter.
        // Never extrapolate, interpolate across a gap, or treat a matching ID as an exact date.
        long band = userId / BAND_SIZE;
        int lo = 0, hi = RegistrationDateBands.RANGES.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int[] range = RegistrationDateBands.RANGES[mid];
            if (band < range[0]) hi = mid - 1;
            else if (band >= range[1]) lo = mid + 1;
            else return range[2] >= FIRST_MONTH && range[2] <= latestMonth ? new Result(range[2], false) : null;
        }
        return null;
    }

    private static int parseExact(String value, int latestMonth) {
        if (value == null) return -1;
        Matcher match = EXACT.matcher(value.trim());
        if (!match.matches()) return -1;
        int month = Integer.parseInt(match.group(2)) * 12 + Integer.parseInt(match.group(1)) - 1;
        return month >= FIRST_MONTH && month <= latestMonth ? month : -1;
    }
}

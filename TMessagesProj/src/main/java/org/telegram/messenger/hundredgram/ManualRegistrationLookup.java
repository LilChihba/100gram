package org.telegram.messenger.hundredgram;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A single, explicitly authorized lookup. No persistence, retry or alternative provider. UI thread only. */
public final class ManualRegistrationLookup<B> {
    // Public ordinary-service identity documented by AyuGramDesktop. Never use its supporter route.
    public static final String BOT_USERNAME = "ayugrambot";
    public static final long BOT_ID = 6247153446L;
    public static final String QUERY_PREFIX = "regdate ";
    public static final int MAX_RESULTS = 16;
    public static final int MAX_TEXT = 256;
    private static final String FLAG = "\"flag\"[ \\t\\r\\n]*:[ \\t\\r\\n]*\"(EXACT|INTERPOLATED)\"";
    private static final String DATE = "\"date\"[ \\t\\r\\n]*:[ \\t\\r\\n]*\"([0-9]{2})\\.([0-9]{2})\\.([0-9]{4})\"";
    private static final Pattern FLAG_FIRST = Pattern.compile("[ \\t\\r\\n]*\\{[ \\t\\r\\n]*" + FLAG + "[ \\t\\r\\n]*,[ \\t\\r\\n]*" + DATE + "[ \\t\\r\\n]*\\}[ \\t\\r\\n]*");
    private static final Pattern DATE_FIRST = Pattern.compile("[ \\t\\r\\n]*\\{[ \\t\\r\\n]*" + DATE + "[ \\t\\r\\n]*,[ \\t\\r\\n]*" + FLAG + "[ \\t\\r\\n]*\\}[ \\t\\r\\n]*");

    public interface Transport<B> {
        void resolve(Consumer<B> complete);
        void query(B bot, String text, Consumer<List<String>> complete);
        void cancel();
    }

    private final Transport<B> transport;
    private final BooleanSupplier ownerStillActive;
    private final Consumer<String> result;
    private int phase; // 0=not started, 1=resolve, 2=query, 3=finished

    public ManualRegistrationLookup(Transport<B> transport, BooleanSupplier ownerStillActive, Consumer<String> result) {
        this.transport = transport;
        this.ownerStillActive = ownerStillActive;
        this.result = result;
    }

    public void start(long id) {
        if (phase != 0) return;
        if (id <= 0 || !ownerStillActive.getAsBoolean()) {
            cancel();
            return;
        }
        phase = 1;
        transport.resolve(bot -> {
            if (phase != 1) return;
            if (!ownerStillActive.getAsBoolean()) { cancel(); return; }
            if (bot == null) { finish(null); return; }
            phase = 2;
            transport.query(bot, QUERY_PREFIX + Long.toString(id), texts -> {
                if (phase != 2) return;
                if (!ownerStillActive.getAsBoolean()) { cancel(); return; }
                finish(parseResults(texts, new GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.ROOT)));
            });
        });
    }

    public void timeout() {
        if (phase == 1 || phase == 2) finish(null);
    }

    public void cancel() {
        if (phase == 3) return;
        phase = 3;
        transport.cancel();
    }

    private void finish(String month) {
        phase = 3;
        transport.cancel();
        if (ownerStillActive.getAsBoolean()) result.accept(month);
    }

    /** Accept only an unambiguous bounded JSON object containing two known fields.
     * Other flags, extra fields/commands, invalid/future dates and conflicting answers are unavailable.
     * Even a bot flag EXACT is only an external estimate; return a month without day precision.
     */
    static String parseResults(List<String> texts, Calendar now) {
        if (texts == null || texts.size() > MAX_RESULTS) return null;
        String found = null;
        for (String text : texts) {
            String month = parse(text, now);
            if (month == null) continue;
            if (found != null && !found.equals(month)) return null;
            found = month;
        }
        return found;
    }

    private static String parse(String text, Calendar now) {
        if (text == null || text.length() > MAX_TEXT) return null;
        Matcher m = FLAG_FIRST.matcher(text);
        int start;
        if (m.matches()) {
            start = 2;
        } else {
            m = DATE_FIRST.matcher(text);
            if (!m.matches()) return null;
            start = 1;
        }
        int day = Integer.parseInt(m.group(start));
        int month = Integer.parseInt(m.group(start + 1));
        int year = Integer.parseInt(m.group(start + 2));
        if (year < 2013 || (year == 2013 && month < 8)) return null;
        Calendar date = new GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.ROOT);
        date.clear();
        date.setLenient(false);
        date.set(year, month - 1, day);
        try {
            // Compare calendar dates, not a local clock or a bot-supplied timestamp.
            if (date.getTimeInMillis() > now.getTimeInMillis()) return null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        return String.format(Locale.ROOT, "%02d.%04d", month, year);
    }
}

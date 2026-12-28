package org.telegram.messenger.hundredgram;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.HashSet;
import java.util.Set;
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
    private static final Pattern DATE = Pattern.compile("([0-9]{2})\\.([0-9]{2})\\.([0-9]{4})");
    private static final Pattern NUMBER = Pattern.compile("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?");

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

    /** Deliberate calendar tap only. A newly advertised external action never authorizes an earlier local tap. */
    public static void dispatchCalendarTap(boolean externalActionWasAdvertised, boolean externalActionStillAdvertised,
                                           boolean lookupRunning, Runnable external, Runnable local) {
        if (lookupRunning) return;
        if (externalActionWasAdvertised && externalActionStillAdvertised) {
            external.run();
        } else {
            local.run();
        }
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

    /** Read only the two known string values from a bounded, well-formed JSON object.
     * Other flags, invalid/future dates and conflicting answers are unavailable. Unknown metadata
     * is syntax-checked and ignored; never interpreted or included in UI.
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
        Json json = new Json(text);
        try {
            json.object(0, true);
            json.ws();
            if (json.pos != text.length() ||
                    !("EXACT".equals(json.flag) || "INTERPOLATED".equals(json.flag)) ||
                    json.date == null) return null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
        Matcher m = DATE.matcher(json.date);
        if (!m.matches()) return null;
        int day = Integer.parseInt(m.group(1));
        int month = Integer.parseInt(m.group(2));
        int year = Integer.parseInt(m.group(3));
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
    /** Minimal strict reader for a tiny bounded JSON reply; no external parser or dynamic actions. */
    private static final class Json {
        final String text;
        int pos;
        String flag, date;
        Json(String text) { this.text = text; }

        void ws() {
            while (pos < text.length()) {
                char c = text.charAt(pos);
                if (c != ' ' && c != '\t' && c != '\r' && c != '\n') break;
                pos++;
            }
        }

        boolean take(char c) {
            ws();
            if (pos == text.length() || text.charAt(pos) != c) return false;
            pos++;
            return true;
        }

        void require(char c) {
            if (!take(c)) throw new IllegalArgumentException();
        }

        String string() {
            require('"');
            StringBuilder out = new StringBuilder();
            while (pos < text.length()) {
                char c = text.charAt(pos++);
                if (c == '"') return out.toString();
                if (c < 0x20) throw new IllegalArgumentException();
                if (c == '\\') {
                    if (pos == text.length()) throw new IllegalArgumentException();
                    c = text.charAt(pos++);
                    switch (c) {
                        case '"': case '\\': case '/': break;
                        case 'b': c = '\b'; break;
                        case 'f': c = '\f'; break;
                        case 'n': c = '\n'; break;
                        case 'r': c = '\r'; break;
                        case 't': c = '\t'; break;
                        case 'u':
                            int value = 0;
                            for (int j = 0; j < 4; j++) {
                                if (pos == text.length()) throw new IllegalArgumentException();
                                int digit = "0123456789abcdef".indexOf(Character.toLowerCase(text.charAt(pos++)));
                                if (digit < 0) throw new IllegalArgumentException();
                                value = value * 16 + digit;
                            }
                            c = (char) value;
                            break;
                        default: throw new IllegalArgumentException();
                    }
                }
                out.append(c);
            }
            throw new IllegalArgumentException();
        }

        void object(int depth, boolean top) {
            if (depth > 4) throw new IllegalArgumentException();
            require('{');
            if (take('}')) return;
            Set<String> keys = new HashSet<>();
            do {
                String key = string();
                if (!keys.add(key)) throw new IllegalArgumentException();
                require(':');
                String value = value(depth + 1);
                if (top && "flag".equals(key)) {
                    if (value == null) throw new IllegalArgumentException();
                    flag = value;
                } else if (top && "date".equals(key)) {
                    if (value == null) throw new IllegalArgumentException();
                    date = value;
                }
            } while (take(','));
            require('}');
        }

        String value(int depth) {
            if (depth > 4) throw new IllegalArgumentException();
            ws();
            if (pos == text.length()) throw new IllegalArgumentException();
            char c = text.charAt(pos);
            if (c == '"') return string();
            if (c == '{') {
                object(depth, false);
            } else if (c == '[') {
                require('[');
                if (!take(']')) {
                    do { value(depth + 1); } while (take(','));
                    require(']');
                }
            } else if (text.startsWith("true", pos)) {
                pos += 4;
            } else if (text.startsWith("false", pos)) {
                pos += 5;
            } else if (text.startsWith("null", pos)) {
                pos += 4;
            } else {
                Matcher number = NUMBER.matcher(text);
                number.region(pos, text.length());
                if (!number.lookingAt()) throw new IllegalArgumentException();
                pos = number.end();
            }
            return null;
        }
    }
}

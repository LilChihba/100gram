package org.telegram.messenger.hundredgram;

import java.io.IOException;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** v2 contracts, independent of Android. Only capabilities implemented by this build are accepted. */
public final class PluginExtensions {
    private PluginExtensions() {}
    public static final String BLUR = "ui.tabBlur", MOTION = "ui.motion",
            THEME = "ui.theme", TOOL = "chat.tool";
    public static final int MAX_BLUR_DP = 12;
    private static final Pattern VARIABLE = Pattern.compile("\\{(input|upper|lower|length|date|time)\\}");

    /** Only these native controls can be exposed by a document. Style 0 omits the optional field. */
    public enum Setting {
        STYLE(BLUR, "style", 0, 1),
        RADIUS(BLUR, "radiusDp", 1, MAX_BLUR_DP),
        DURATION(MOTION, "durationMs", 100, 800);

        public final String path;
        public final int min, max;
        private final String capability, key;

        Setting(String capability, String key, int min, int max) {
            this.capability = capability;
            this.key = key;
            this.path = capability + "." + key;
            this.min = min;
            this.max = max;
        }

        public int value(Map<String,Map<String,String>> extensions) {
            String raw = extensions.get(capability).get(key);
            if (this == STYLE) return raw == null ? 0 : 1;
            return Integer.parseInt(raw);
        }

        void apply(Map<String,Map<String,String>> extensions, Integer value) throws IOException {
            require(value != null && value >= min && value <= max);
            Map<String,String> options = new LinkedHashMap<>(extensions.get(capability));
            if (this != STYLE) options.put(key, value.toString());
            else if (value == 0) options.remove(key);
            else options.put(key, "frosted");
            validate(capability, options);
            extensions.put(capability, Collections.unmodifiableMap(options));
        }

        static Setting resolve(String path, Map<String,Map<String,String>> extensions) throws IOException {
            for (Setting setting : values()) {
                if (setting.path.equals(path) && extensions.containsKey(setting.capability)) return setting;
            }
            throw new IOException("Unknown or unavailable plugin setting");
        }
    }

    public static boolean known(String id) {
        return BLUR.equals(id) || MOTION.equals(id) || THEME.equals(id) || TOOL.equals(id);
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("Invalid extension configuration");
    }

    static void validate(String id, Map<String,String> values) throws IOException {
        switch (id) {
            case BLUR: case MOTION:
                boolean blur = BLUR.equals(id);
                String number = values.get(blur ? "radiusDp" : "durationMs");
                boolean glass = blur && "frosted".equals(values.get("style"));
                require(values.size() == (glass ? 2 : 1) && number != null && number.matches("[1-9][0-9]{0,2}"));
                int n = Integer.parseInt(number);
                require(blur ? n <= MAX_BLUR_DP : n >= Setting.DURATION.min && n <= Setting.DURATION.max);
                break;
            case THEME:
                for (Map.Entry<String,String> color : values.entrySet()) {
                    require(color.getKey().matches("[a-zA-Z][a-zA-Z0-9_]{0,79}")
                            && !color.getKey().equals("wallpaperFileOffset")
                            && color.getValue().matches("#[a-fA-F0-9]{6}"));
                }
                break;
            case TOOL:
                String title = values.get("title"), format = values.get("format");
                require(values.size() == 2 && title != null && title.length() <= 60
                        && title.indexOf('\n') < 0 && title.indexOf('\t') < 0 && format != null);
                String rest = VARIABLE.matcher(format).replaceAll("");
                require(!rest.contains("{") && !rest.contains("}"));
                break;
            default: throw new IOException("Unsupported extension");
        }
    }

    /** Single-pass literal substitution. Input is typed explicitly in a separate dialog. */
    public static String render(String format, String input, String date, String time) {
        StringBuilder out = new StringBuilder();
        Matcher matcher = VARIABLE.matcher(format);
        int start = 0;
        while (matcher.find()) {
            out.append(format, start, matcher.start());
            switch (matcher.group(1)) {
                case "date": out.append(date); break;
                case "time": out.append(time); break;
                case "upper": out.append(input.toUpperCase(Locale.ROOT)); break;
                case "lower": out.append(input.toLowerCase(Locale.ROOT)); break;
                case "length": out.append(input.codePointCount(0, input.length())); break;
                default: out.append(input);
            }
            if (out.length() > 4096) return null;
            start = matcher.end();
        }
        out.append(format, start, format.length());
        return out.length() > 4096 ? null : out.toString();
    }
}

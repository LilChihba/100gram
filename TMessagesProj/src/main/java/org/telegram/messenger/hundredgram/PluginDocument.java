package org.telegram.messenger.hundredgram;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.regex.Pattern;

/** Strict v1/v2 reader. It only parses the declared shape; never traverses unknown objects. */
final class PluginDocument {
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9._-]{2,63}");
    private final String json;
    private int pos;
    private PluginDocument(String json) { this.json = json; }

    static PluginStore.Spec parse(byte[] bytes, String hash, boolean enabled) throws IOException {
        String json = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
        return new PluginDocument(json).document(hash, enabled);
    }

    private PluginStore.Spec document(String hash, boolean enabled) throws IOException {
        HashSet<String> keys = new HashSet<>();
        String id = null, name = null, description = null;
        int version = 0, schema = 0;
        Map<String,Map<String,String>> extensions = new LinkedHashMap<>();
        List<PluginStore.Card> cards = Collections.emptyList(), snippets = Collections.emptyList();
        List<String> capabilities = Collections.emptyList();
        expect('{');
        do {
            String key = key(keys);
            switch (key) {
                case "schemaVersion":
                    schema = positiveInteger();
                    if (schema > 2) throw error("Unsupported schema");
                    break;
                case "id":
                    id = string(64, false);
                    if (!ID.matcher(id).matches()) throw error("Invalid plug-in id");
                    break;
                case "name": name = string(80, false); break;
                case "description": description = string(512, true); break;
                case "version": version = positiveInteger(); break;
                case "capabilities":
                    capabilities = capabilities();
                    break;
                case "cards": cards = cardList(); break;
                case "snippets": snippets = cardList(); break;
                default:
                    if (!PluginExtensions.known(key)) throw error("Unknown plug-in field");
                    extensions.put(key, options(key));
            }
        } while (take(','));
        expect('}');
        ws();
        if (pos != json.length()) throw error("Trailing content");
        if (schema == 0 || (schema == 2) != !extensions.isEmpty()
                || !capabilities.containsAll(extensions.keySet())
                || keys.size() != 6 + capabilities.size() || capabilities.isEmpty()
                || capabilities.contains("ui.card") != keys.contains("cards")
                || capabilities.contains("draft.snippet") != keys.contains("snippets")) {
            throw error("Required field missing or capability does not match content");
        }
        if (cards.size() + snippets.size() > 8) throw error("Too many combined items");
        return new PluginStore.Spec(id, name, version, description, hash, enabled, cards, snippets, capabilities, Collections.unmodifiableMap(extensions));
    }

    private Map<String,String> options(String id) throws IOException {
        Map<String,String> options = new LinkedHashMap<>();
        expect('{');
        do {
            if (options.size() >= 128) throw error("Too many options");
            String key = string(80, false);
            expect(':');
            if (options.put(key, string(2048, true)) != null) throw error("Duplicate option");
        } while (take(','));
        expect('}');
        PluginExtensions.validate(id, options);
        return Collections.unmodifiableMap(options);
    }

    private List<String> capabilities() throws IOException {
        ArrayList<String> result = new ArrayList<>();
        expect('[');
        do {
            String value = string(24, false);
            if ((!PluginExtensions.known(value) && !value.equals("ui.card") && !value.equals("draft.snippet")) || result.contains(value)) {
                throw error("Unsupported or duplicate capability");
            }
            result.add(value);
        } while (take(','));
        expect(']');
        return Collections.unmodifiableList(result);
    }

    private List<PluginStore.Card> cardList() throws IOException {
        ArrayList<PluginStore.Card> cards = new ArrayList<>();
        expect('[');
        do {
            if (cards.size() == 8) throw error("More than eight cards");
            expect('{');
            HashSet<String> keys = new HashSet<>();
            String title = null, text = null;
            do {
                String key = key(keys);
                switch (key) {
                    case "title": title = string(80, false); break;
                    case "text": text = string(2048, true); break;
                    default: throw error("Unknown card field");
                }
            } while (take(','));
            expect('}');
            if (keys.size() != 2) throw error("Incomplete card");
            cards.add(new PluginStore.Card(title, text));
        } while (take(','));
        expect(']');
        return Collections.unmodifiableList(cards);
    }

    private String key(HashSet<String> keys) throws IOException {
        String key = string(24, false);
        if (!keys.add(key)) throw error("Duplicate field");
        expect(':');
        return key;
    }

    private int positiveInteger() throws IOException {
        ws();
        if (pos >= json.length() || json.charAt(pos) < '1' || json.charAt(pos) > '9') {
            throw error("Expected a positive integer");
        }
        long value = 0;
        while (pos < json.length()) {
            char c = json.charAt(pos);
            if (c < '0' || c > '9') break;
            pos++;
            value = value * 10 + c - '0';
            if (value > Integer.MAX_VALUE) throw error("Integer overflow");
        }
        return (int)value;
    }

    private String string(int max, boolean multiline) throws IOException {
        expect('"');
        StringBuilder builder = new StringBuilder();
        while (pos < json.length()) {
            char c = json.charAt(pos++);
            if (c == '"') {
                String value = builder.toString();
                if (value.trim().isEmpty()) throw error("Empty string");
                validateText(value, multiline);
                return value;
            }
            if (c < 0x20) throw error("Unescaped control character");
            if (c == '\\') {
                if (pos >= json.length()) throw error("Unterminated escape");
                switch (c = json.charAt(pos++)) {
                    case '"': case '\\': case '/': break;
                    case 'n': c = '\n'; break;
                    case 'r': c = '\r'; break;
                    case 't': c = '\t'; break;
                    case 'b': c = '\b'; break;
                    case 'f': c = '\f'; break;
                    case 'u':
                        if (json.length() - pos < 4) throw error("Incomplete Unicode escape");
                        int code = 0;
                        for (int i = 0; i < 4; i++) {
                            int d = hexDigit(json.charAt(pos++));
                            if (d == -1) throw error("Bad Unicode escape");
                            code = (code << 4) | d;
                        }
                        c = (char)code;
                        break;
                    default: throw error("Bad string escape");
                }
            }
            if (builder.length() >= max) throw error("String too long");
            builder.append(c);
        }
        throw error("Unclosed string");
    }

    private void validateText(String value, boolean multiline) throws IOException {
        boolean visible = false;
        for (int i = 0; i < value.length();) {
            int cp = value.codePointAt(i);
            i += Character.charCount(cp);
            if (cp >= 0xd800 && cp <= 0xdfff) throw error("Unpaired surrogate");
            if (Character.isISOControl(cp) && !(multiline && (cp == '\n' || cp == '\t'))) {
                throw error("Control characters not allowed");
            }
            int type = Character.getType(cp);
            if (type == Character.FORMAT && cp != 0x200d && cp != 0x200c) {
                throw error("Invisible formatting controls not allowed");
            }
            if (type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR) {
                throw error("Use a newline for line breaks");
            }
            if (!Character.isWhitespace(cp) && !Character.isSpaceChar(cp) && type != Character.FORMAT) visible = true;
        }
        if (!visible) throw error("Empty string");
    }

    private static int hexDigit(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }

    private void ws() {
        while (pos < json.length()) {
            char c = json.charAt(pos);
            if (c != ' ' && c != '\n' && c != '\r' && c != '\t') break;
            pos++;
        }
    }

    private boolean take(char c) {
        ws();
        if (pos >= json.length() || json.charAt(pos) != c) return false;
        pos++;
        return true;
    }

    private void expect(char c) throws IOException {
        if (!take(c)) throw error("Unexpected JSON token");
    }

    // Do not echo untrusted input or user data into errors/logs.
    private IOException error(String reason) { return new IOException(reason + " at offset " + pos); }
}

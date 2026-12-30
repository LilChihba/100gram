package org.telegram.messenger.hundredgram;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.EnumMap;
import org.telegram.messenger.hundredgram.PluginExtensions.Setting;

public final class ExtensionsTest {
    private static int checks;
    private static void check(boolean value) {
        if (!value) throw new AssertionError("extension check " + (checks + 1));
        checks++;
    }
    private static byte[] utf8(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private static void reject(PluginStore store, String json) throws Exception {
        try { store.preview(utf8(json)); throw new AssertionError("Accepted invalid extension"); }
        catch (IOException expected) { checks++; }
    }

    // Exercise the document contract without bundling or downloading third-party plugins.
    private static String fixture(String capabilities, String options) {
        return "{\"schemaVersion\": 2, \"id\": \"test.fixture\", \"version\": 2, " +
                "\"name\": \"Test\", \"description\": \"Fixture\", \"capabilities\": [" +
                capabilities + "], " + options + "}";
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        PluginStore store = new PluginStore(dir);
        String json = fixture("\"ui.tabBlur\", \"ui.motion\"",
                "\"ui.tabBlur\": {\"radiusDp\": \"12\", \"style\": \"frosted\"}, " +
                "\"ui.motion\": {\"durationMs\": \"380\"}");
        PluginStore.Spec blur = store.preview(utf8(json));
        check(!blur.enabled && blur.extensions.get("ui.tabBlur").get("radiusDp").equals("12"));
        reject(store, json.replace("Version\": 2", "Version\": 1"));
        check("frosted".equals(blur.extensions.get("ui.tabBlur").get("style")));
        reject(store, json.replace("frosted", "unknown"));
        reject(store, json.replace("\"frosted\"", "\"frosted\", \"amount\":\"8\""));
        String classic = json.replace(", \"style\": \"frosted\"", "").replace("\"version\": 2","\"version\": 1");
        check(store.preview(utf8(classic)).extensions.get("ui.tabBlur").size() == 1);
        reject(store, json.replace("ui.motion", "ui.unsafe"));
        reject(store, json.replace("\"ui.tabBlur\", ", ""));
        reject(store, json.replace("\"12\"", "\"13\""));
        reject(store, json.replace("\"12\"", "\"0\""));
        reject(store, json.replace("\"380\"", "\"801\""));
        reject(store, json.replace("\"12\"", "\"12\", \"radiusDp\":\"3\""));
        reject(store, json.replace("\"radiusDp\"", "\"radius\""));
        String theme = fixture("\"ui.theme\"", "\"ui.theme\": {\"glass_tabSelected\": \"#123456\"}");
        check(!store.preview(utf8(theme)).enabled);
        reject(store, theme.replace("#123456", "#FFFFFF00"));
        String tool = fixture("\"chat.tool\"", "\"chat.tool\": {\"title\": \"Test\", \"format\": \"{input}\"}");
        check(!store.preview(utf8(tool)).enabled);
        reject(store, tool.replace("{input}", "{draft}"));
        for (String file : Arrays.asList("welcome", "quick-replies")) {
            check(!store.preview(Files.readAllBytes(new File(args[1], file+".100gram").toPath())).enabled);
        }
        check(PluginExtensions.render("{input} {time} {upper} {lower} {length} {date}", "ПрИвЕт", "01", "12")
                .equals("ПрИвЕт 12 ПРИВЕТ привет 6 01"));
        check(PluginExtensions.render("{input}", "{upper}", "", "").equals("{upper}"));
        check(PluginExtensions.render("{input}{input}{input}", new String(new char[2048]), "", "") == null);
        check(TabBlurCurve.radius(50,100,10) == 10 && TabBlurCurve.radius(-50,100,10) == 10);
        check(TabBlurCurve.radius(0,100,10) == 0 && TabBlurCurve.radius(100,100,10) == 0);
        check(TabBlurCurve.radius(-200,100,10) == 0 && TabBlurCurve.radius(1,0,10) == 0);
        for (int p = 0; p <= 1000; p++) {
            int r = TabBlurCurve.radius(p,1000,10);
            check(r >= 0 && r <= 10 && r == TabBlurCurve.radius(-p,1000,10));
        }
        check(TabBlurCurve.frostLevel(0,0) == 0 && TabBlurCurve.frostLevel(-100,100) == 0);
        check(TabBlurCurve.frostLevel(50,100) == TabBlurCurve.LEVELS);
        float previous = 0;
        for (int p = 0; p <= 1000; p++) {
            float eased = TabBlurCurve.ease(p / 1000f);
            check(eased >= previous && eased <= 1f);
            previous = eased;
            check(TabBlurCurve.frostLevel(p,1000) == TabBlurCurve.frostLevel(p - 1000,1000));
        }
        System.out.println("Extension schema, actions and motion: " + checks + " checks passed");
        store.install(utf8(classic));
        store.setEnabled(blur.id, true);
        store.install(utf8(json));
        check(store.activeExtensions().isEmpty());
        store.setEnabled(blur.id,true);
        check(new PluginStore(dir).activeExtensions().size() == 1);
        store.setSafeMode(true);
        check(store.activeExtensions().isEmpty());
        store.setSafeMode(false);
        check(store.activeExtensions().size() == 1);
        byte[] v3 = utf8(classic.replace("\"version\": 1", "\"version\": 3")
                .replace("\"12\"", "\"10\"").replace("\"380\"", "\"320\""));
        store.install(v3);
        check(store.activeExtensions().isEmpty());
        check(store.list().size() == 1 && store.list().get(0).version.toString().equals("3.0.0"));
        store.setEnabled(blur.id,true);
        PluginStore.Spec active = new PluginStore(dir).activeExtensions().get(0);
        check(active.id.equals(blur.id) && active.extensions.get("ui.tabBlur").size() == 1);
        check("10".equals(active.extensions.get("ui.tabBlur").get("radiusDp")));
        check("320".equals(active.extensions.get("ui.motion").get("durationMs")));
        try {
            store.install(utf8(json));
            throw new AssertionError("Downgrade to frosted glass allowed");
        } catch (IOException expected) { checks++; }
        check(store.activeExtensions().get(0).version.toString().equals("3.0.0"));
        check(active.settings.isEmpty());
        String editable = classic.replace("\"version\": 1", "\"version\": 4")
                .replace("\"capabilities\":", "\"settings\":[\"ui.tabBlur.style\",\"ui.motion.durationMs\","
                        + "\"ui.tabBlur.radiusDp\"],\"capabilities\":");
        reject(store, editable.replace("ui.tabBlur.style", "ui.theme.style"));
        reject(store, editable.replace("ui.tabBlur.style", "ui.tabBlur.radiusDp"));
        reject(store, theme.replace("\"id\":", "\"settings\":[\"ui.motion.durationMs\"],\"id\":"));
        reject(store, theme.replace("\"id\":", "\"settings\":[],\"id\":"));
        EnumMap<Setting,Integer> values = new EnumMap<>(Setting.class);
        values.put(Setting.STYLE, 1);
        values.put(Setting.RADIUS, 7);
        values.put(Setting.DURATION, 250);
        try {
            store.configure(active, false, values);
            throw new AssertionError("Undeclared settings allowed");
        } catch (IOException expected) { checks++; }
        // A legacy entry on either side of a configurable one must survive both registry formats.
        store.install(Files.readAllBytes(new File(args[1], "quick-replies.100gram").toPath()));
        store.install(utf8(editable));
        PluginStore.Spec configurable = store.list().get(0);
        check(!configurable.enabled && configurable.settings.equals(Arrays.asList(Setting.STYLE, Setting.DURATION, Setting.RADIUS)));
        check(Setting.STYLE.value(configurable.extensions) == 0);
        store.configure(configurable, true, values);
        PluginStore.Spec saved = new PluginStore(dir).activeExtensions().get(0);
        check(saved.digest.equals(configurable.digest));
        check(Setting.RADIUS.value(saved.extensions) == 7 && Setting.DURATION.value(saved.extensions) == 250);
        check("frosted".equals(saved.extensions.get("ui.tabBlur").get("style")));
        values.put(Setting.DURATION, 801);
        try {
            store.configure(saved, false, values);
            throw new AssertionError("Invalid override accepted");
        } catch (IOException expected) { checks++; }
        check(Setting.DURATION.value(store.activeExtensions().get(0).extensions) == 250);
        store.setSafeMode(true);
        values.put(Setting.DURATION, 100);
        values.put(Setting.STYLE, 0);
        store.configure(saved, true, values);
        check(store.activeExtensions().isEmpty());
        store.setSafeMode(false);
        check(Setting.STYLE.value(store.activeExtensions().get(0).extensions) == 0);
        store.setEnabled(blur.id, false);
        check(Setting.DURATION.value(store.list().get(0).extensions) == 100);
        store.install(utf8(editable.replace("\"version\": 4", "\"version\": 5")));
        check(!store.list().get(0).enabled && Setting.DURATION.value(store.list().get(0).extensions) == 380);
        try {
            store.configure(saved, true, values);
            throw new AssertionError("Stale settings applied to an updated plugin");
        } catch (IOException expected) { checks++; }
        store.remove(blur.id);
        check(store.activeExtensions().isEmpty());
        check(new PluginStore(dir).list().size() == 1 && !store.list().get(0).snippets.isEmpty());
        String partial = editable.replace("\"ui.tabBlur.style\",\"ui.motion.durationMs\",", "");
        store.install(utf8(partial));
        PluginStore.Spec radiusOnly = store.list().get(1);
        check(radiusOnly.settings.equals(Arrays.asList(Setting.RADIUS)));
        values.clear();
        values.put(Setting.RADIUS, 4);
        store.configure(radiusOnly, false, values);
        check(store.activeExtensions().isEmpty());
        store.setEnabled(blur.id, true);
        PluginStore.Spec configured = new PluginStore(dir).activeExtensions().get(0);
        check(Setting.RADIUS.value(configured.extensions) == 4);
        check(Setting.DURATION.value(configured.extensions) == 380);
        check(Setting.STYLE.value(configured.extensions) == 0);
        store.remove(blur.id);
        check(!store.list().get(0).snippets.isEmpty());
        System.out.println("Extensions including lifecycle: " + checks + " checks passed");
    }
}

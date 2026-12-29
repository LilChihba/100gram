package org.telegram.messenger.hundredgram;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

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
        check(store.list().size() == 1 && store.list().get(0).version == 3);
        store.setEnabled(blur.id,true);
        PluginStore.Spec active = new PluginStore(dir).activeExtensions().get(0);
        check(active.id.equals(blur.id) && active.extensions.get("ui.tabBlur").size() == 1);
        check("10".equals(active.extensions.get("ui.tabBlur").get("radiusDp")));
        check("320".equals(active.extensions.get("ui.motion").get("durationMs")));
        try {
            store.install(utf8(json));
            throw new AssertionError("Downgrade to frosted glass allowed");
        } catch (IOException expected) { checks++; }
        check(store.activeExtensions().get(0).version == 3);
        store.remove(blur.id);
        check(store.activeExtensions().isEmpty());
        System.out.println("Extensions including lifecycle: " + checks + " checks passed");
    }
}

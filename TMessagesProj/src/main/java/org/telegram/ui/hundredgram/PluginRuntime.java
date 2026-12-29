package org.telegram.ui.hundredgram;

import android.content.Context;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.hundredgram.PluginExtensions;
import org.telegram.messenger.hundredgram.PluginStore;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeColors;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** One immutable publication for the UI. No plugin files are opened from a view callback. */
public final class PluginRuntime {
    private PluginRuntime() {}
    private static volatile int[] colors = new int[0];
    private static int durationMs;
    static List<PluginStore.Spec> tools = Collections.emptyList();
    private static final Set<BaseFragment> visible = Collections.newSetFromMap(new WeakHashMap<>());
    private static final List<NativeModule> active = new ArrayList<>();
    private static final NativeModule[] modules = {new PluginTabBlur.Controller()};

    public static void reload(Context context) {
        final Context app = context.getApplicationContext();
        Utilities.globalQueue.postRunnable(() -> {
            List<PluginStore.Spec> next;
            try {
                next = new PluginStore(app).activeExtensions();
            } catch (RuntimeException unavailable) {
                next = Collections.emptyList();
            }
            final List<PluginStore.Spec> snapshot = next;
            AndroidUtilities.runOnUIThread(() -> apply(snapshot));
        });
    }

    private static void apply(List<PluginStore.Spec> specs) {
        int duration = 0;
        int[] palette = new int[0];
        List<PluginStore.Spec> actions = new ArrayList<>();
        for (PluginStore.Spec spec : specs) {
            Map<String,String> motion = spec.extensions.get(PluginExtensions.MOTION);
            if (motion != null) duration = Integer.parseInt(motion.get("durationMs"));
            if (spec.extensions.containsKey(PluginExtensions.TOOL)) actions.add(spec);
            Map<String,String> theme = spec.extensions.get(PluginExtensions.THEME);
            if (theme != null) {
                if (palette.length == 0) palette = new int[Theme.colorsCount];
                for (Map.Entry<String,String> e : theme.entrySet()) {
                    int key = ThemeColors.stringKeyToInt(e.getKey());
                    if (key > 0 && key < palette.length) {
                        palette[key] = android.graphics.Color.parseColor(e.getValue());
                    }
                }
            }
        }
        durationMs = duration;
        tools = Collections.unmodifiableList(actions);
        for (NativeModule module : active) stop(module);
        active.clear();
        for (NativeModule module : modules) {
            for (int i = specs.size() - 1; i >= 0; i--) {
                Map<String,String> options = specs.get(i).extensions.get(module.capability());
                if (options == null) continue;
                try {
                    module.enable(options);
                    for (BaseFragment screen : new ArrayList<>(visible)) module.resume(screen);
                    active.add(module);
                } catch (RuntimeException failed) {
                    stop(module);
                }
                break;
            }
        }
        if (!Arrays.equals(colors, palette)) {
            colors = palette;
            Theme.refreshThemeColors(false, true);
        }
    }

    private static void stop(NativeModule module) {
        for (BaseFragment screen : new ArrayList<>(visible)) {
            try { module.pause(screen); } catch (RuntimeException ignored) {}
        }
        try { module.disable(); } catch (RuntimeException ignored) {}
    }

    public static int color(int key) {
        int[] palette = colors;
        return key >= 0 && key < palette.length ? palette[key] : 0;
    }

    public static long duration(long fallback) {
        return durationMs == 0 ? fallback : durationMs;
    }

    public static boolean hasTools() { return !tools.isEmpty(); }

    public static void resume(BaseFragment screen) {
        if (visible.add(screen)) dispatch(screen, true);
    }

    public static void pause(BaseFragment screen) {
        if (visible.remove(screen)) dispatch(screen, false);
    }

    private static void dispatch(BaseFragment screen, boolean resume) {
        if (active.isEmpty()) return;
        for (NativeModule module : new ArrayList<>(active)) {
            if (!active.contains(module)) continue;
            try {
                if (resume) module.resume(screen); else module.pause(screen);
            } catch (RuntimeException failed) {
                active.remove(module);
                stop(module);
            }
        }
    }
}

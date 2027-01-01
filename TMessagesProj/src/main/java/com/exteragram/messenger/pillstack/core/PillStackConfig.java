package com.exteragram.messenger.pillstack.core;

import android.content.SharedPreferences;
import android.text.TextUtils;
import java.util.ArrayList;
import java.util.HashSet;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.NotificationCenter;
import com.exteragram.messenger.pillstack.custom.CustomPillStore;

public final class PillStackConfig {
    private static final ArrayList<Integer> active = new ArrayList<>(), hidden = new ArrayList<>();
    private static final HashSet<Integer> pending = new HashSet<>();
    private static boolean loaded;
    public static SharedPreferences getPreferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences("pillstackconfig",0);
    }
    public static SharedPreferences.Editor getEditor() { return getPreferences().edit(); }
    public static boolean getConfigLoaded() { return loaded; }
    public static ArrayList<Integer> getActivePills() { return active; }
    public static ArrayList<Integer> getHiddenPills() { return hidden; }
    public static boolean getInfiniteScrolling() { return getPreferences().getBoolean("infiniteScrolling",true); }
    public static boolean getUseCurrentLocation() { return getPreferences().getBoolean("location",true); }
    public static String getBtcTargetCurrency() { return currency(3); }
    public static String getGramTargetCurrency() { return currency(2); }
    public static String getUsdTargetCurrency() { return currency(4); }
    public static void setBtcTargetCurrency(String currency) { setCurrency(3,currency); }
    public static void setGramTargetCurrency(String currency) { setCurrency(2,currency); }
    public static void setUsdTargetCurrency(String currency) { setCurrency(4,currency); }
    public static String currency(int id) { return getPreferences().getString("currency"+id,"AUTO"); }
    public static void setCurrency(int id,String value) {
        getEditor().putString("currency"+id,value).apply();
        refresh(id);
    }
    public static void refresh(int id) {
        pending.add(id);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.pillStackSettingsChanged,id);
    }
    public static boolean checkAndClearPendingUpdate(int id) { return pending.remove(id); }
    public static boolean shouldUpdatePill(Object[] args,int... ids) {
        if(args==null || args.length==0) return true;
        for(int id:ids) for(Object arg:args) if(Integer.valueOf(id).equals(arg)) return true;
        return false;
    }
    public static void saveLastActivePillId(int id) { getEditor().putInt("last",id).apply(); }
    private static void parse(String key,ArrayList<Integer> list) {
        for(String text:getPreferences().getString(key,"").split(",")) {
            try {
                int id=Integer.parseInt(text);
                if(!active.contains(id) && !hidden.contains(id)) list.add(id);
            } catch(NumberFormatException ignored) {}
        }
    }
    public static void loadConfig() {
        if(loaded) return;
        parse("active",active);
        parse("hidden",hidden);
        PillRegistry.beginTransaction();
        CustomPillStore.registerAll();
        PillRegistry.endTransaction();
        loaded=true;
        sanitizePills();
    }
    public static void sanitizePills() {
        active.removeIf(id -> !PillRegistry.isRegistered(id));
        hidden.removeIf(id -> !PillRegistry.isRegistered(id));
        for(PillRegistry.PillInfo item:PillRegistry.getRegisteredPills()) {
            if(!active.contains(item.id()) && !hidden.contains(item.id())) hidden.add(item.id());
        }
        savePillsLayout();
    }
    public static void savePillsLayout() {
        getEditor().putString("active",TextUtils.join(",",active)).putString("hidden",TextUtils.join(",",hidden)).apply();
    }
}

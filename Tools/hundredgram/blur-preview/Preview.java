package org.lilchihba.tabblur.preview;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.messenger.hundredgram.TabBlurCurve;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.telegram.messenger.hundredgram.PluginExtensions;
import org.telegram.messenger.hundredgram.PluginStore;
import org.telegram.ui.hundredgram.PluginTabBlur;

public class Preview extends Activity {
    private static final String[] TABS = {"Чаты","Контакты","Настройки","Профиль"};
    private static final String[][] ROWS = {
        {"Избранное","Наброски интерфейса","Дизайн","Мятный акцент","Команда","Последняя сборка","Разработка","Проверка переходов"},
        {"Анна","в сети","Виктор","был недавно","Ирина","была вчера","Михаил","в сети"},
        {"Оформление","Графит","Уведомления","Включены","Папки с чатами","Работа и личное","100Gram","Плагины"},
        {"Имя","Тестовый профиль","О себе","Локальный пример","Фото","12 элементов","Файлы","3 документа"}
    };
    private static final String[] FOLDERS = {"Все", "Работа", "Личные"};
    private static final String[][] CHATS = {
        ROWS[0],
        {"Проект","Демо готово","Обсуждения","Обновили макет","Дизайнеры","Новая палитра","Встречи","Сегодня в 16:00"},
        {"Анна","Уже в пути","Семья","Фотографии","Михаил","Созвонимся вечером","Друзья","Планы на выходные"}
    };
    private final TextView[] folders = new TextView[3];
    private LinearLayout folderBar, root, bar;
    private int folder;
    private boolean folderMove;
    private PluginTabBlur outgoing, incoming;
    private CheckBox slow, light;
    private int background, panel, ink, muted, accent, tint;
    private final TextView[] tabs = new TextView[4];
    private final PluginTabBlur.Controller controller = new PluginTabBlur.Controller();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private FrameLayout stage;
    private LinearLayout current, other;
    private PluginTabBlur effect;
    private int index, next = -1;
    private float down, delta;
    private ValueAnimator animator;
    private long duration = 320;
    private Switch toggle;
    private TextView status;

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    private TextView label(String text, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private GradientDrawable box(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(22));
        return g;
    }
    private void palette() {
        boolean night = Theme.dark;
        background=night?0xff15171c:0xffeaf0f6;
        panel=night?0xff22262f:0xffffffff;
        ink=night?0xfff3f5f8:0xff171c26;
        muted=night?0xffaeb9ca:0xff546478;
        accent=night?0xffa7d6ff:0xff164c8d;
        tint=night?0xff324963:0xffd5e8ff;
        root.setBackgroundColor(background);
        toggle.setTextColor(ink);
        status.setTextColor(muted);
        slow.setTextColor(ink);
        light.setTextColor(ink);
        slow.setButtonTintList(android.content.res.ColorStateList.valueOf(accent));
        light.setButtonTintList(android.content.res.ColorStateList.valueOf(accent));
        bar.setBackground(box(panel));
        folderBar.setBackground(box(panel));
        int flags = night ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().getDecorView().setSystemUiVisibility(flags);
        stage.removeAllViews();
        current = page(index,folder);
        stage.addView(current);
        select();
    }

    private LinearLayout page(int tab, int section) {
        String[] data = tab == 0 ? CHATS[section] : ROWS[tab];
        LinearLayout p = column();
        p.setPadding(dp(16),dp(8),dp(16),0);
        p.setBackgroundColor(background);
        p.addView(label(tab == 0 && section != 0 ? FOLDERS[section] : TABS[tab],28,ink,true),-1,dp(50));
        LinearLayout items = column();
        items.setBackground(box(panel));
        for (int i=0;i<8;i+=2) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16),0,dp(10),0);
            TextView avatar = label(data[i].substring(0,1),18,0xff101719,true);
            avatar.setBackground(box(new int[]{0xffa3ccff,0xff76dcc7,0xffffbf90,0xffceacff}[(tab+section+i/2)%4]));
            avatar.setGravity(Gravity.CENTER);
            row.addView(avatar,dp(44),dp(44));
            LinearLayout words = column();
            words.setPadding(dp(14),0,0,0);
            words.addView(label(data[i],17,ink,true));
            words.addView(label(data[i+1],14,muted,false));
            row.addView(words);
            items.addView(row,-1,dp(72));
        }
        p.addView(items);
        return p;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        root = column();
        root.setBackgroundColor(0xff151517);
        root.setOnApplyWindowInsetsListener((v, w) -> {
            android.graphics.Insets in = w.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
            v.setPadding(in.left,in.top,in.right,in.bottom);
            return w;
        });
        toggle = new Switch(this);
        toggle.setText("Переходы"); toggle.setTextSize(17);
        toggle.setEnabled(false); toggle.setPadding(dp(20),0,dp(20),0);
        root.addView(toggle,-1,dp(56));
        status = label("Загрузка плагина…",14,0xffadbbc9,false);
        status.setPadding(dp(20),0,dp(20),0);
        LinearLayout controls = new LinearLayout(this);
        controls.setPadding(dp(14),0,dp(14),0);
        slow = new CheckBox(this);
        slow.setText("Замедлить ×3");
        light = new CheckBox(this);
        light.setText("Светлая тема");
        for (CheckBox c : new CheckBox[]{slow,light}) controls.addView(c,new LinearLayout.LayoutParams(0,dp(44),1));
        root.addView(controls,-1,dp(46));
        root.addView(status,-1,dp(38));
        folderBar = new LinearLayout(this);
        folderBar.setPadding(dp(4),dp(4),dp(4),dp(4));
        for (int i=0;i<folders.length;i++) {
            final int t=i;
            folders[i]=label(FOLDERS[i],14,0xffeeeeee,true);
            folders[i].setGravity(Gravity.CENTER);
            folders[i].setOnClickListener(v -> {
                if (animator==null && next<0 && t!=folder) { prepare(t,true); settle(true); }
            });
            folderBar.addView(folders[i],new LinearLayout.LayoutParams(0,dp(40),1));
        }
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1,-2);
        fp.setMargins(dp(14),0,dp(14),dp(4));
        root.addView(folderBar,fp);
        stage = new FrameLayout(this);
        effect = new PluginTabBlur(stage);
        root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
        bar = new LinearLayout(this);
        bar.setBackground(box(0xff242426));
        bar.setPadding(dp(4),dp(4),dp(4),dp(4));
        for (int i=0;i<4;i++) {
            final int t = i;
            tabs[i] = label(TABS[i],13,0xffeeeeee,true);
            tabs[i].setGravity(Gravity.CENTER);
            tabs[i].setOnClickListener(v -> {
                if (animator == null && next < 0 && t != index) { prepare(t,false); settle(true); }
            });
            bar.addView(tabs[i],new LinearLayout.LayoutParams(0,dp(48),1));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
        lp.setMargins(dp(10),dp(8),dp(10),dp(12)); root.addView(bar,lp);
        palette(); setContentView(root);
        light.setOnCheckedChangeListener((button, checked) -> {
            if (animator != null) animator.end();
            if (next >= 0) finishMove(false);
            Theme.dark = !checked;
            palette();
        });
        stage.setOnTouchListener((v,e) -> touch(e));
        load(true);
        toggle.setOnClickListener(v -> load(toggle.isChecked()));
    }
    private void load(boolean enabled) {
        toggle.setEnabled(false);
        io.execute(() -> {
            try (java.io.InputStream stream = getAssets().open("transition.100gram")) {
                PluginStore store = new PluginStore(this);
                java.io.ByteArrayOutputStream data = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[1024];
                for (int n; (n = stream.read(buffer)) != -1; ) data.write(buffer,0,n);
                byte[] bytes = data.toByteArray();
                PluginStore.Spec spec = store.preview(bytes);
                java.util.Map<String, String> blur = spec.extensions.get(PluginExtensions.BLUR);
                java.util.Map<String, String> motion = spec.extensions.get(PluginExtensions.MOTION);
                if (blur == null) throw new java.io.IOException("Expected ui.tabBlur");
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    controller.disable();
                    if (enabled) controller.enable(blur);
                    duration = enabled && motion != null ? Long.parseLong(motion.get("durationMs")) : 320;
                    toggle.setText(spec.name);
                    toggle.setChecked(enabled);
                    toggle.setEnabled(true);
                    String summary = blur.get("radiusDp") + " dp  ·  " + duration + " мс";
                    status.setText(!ValueAnimator.areAnimatorsEnabled() ? "Системные анимации отключены" :
                            (enabled ? summary : "Эффект выключен") + "   /   Потяни и удерживай");
                });
            } catch (Exception failed) { runOnUiThread(() -> status.setText("Не удалось загрузить TabBlur")); }
        });
    }
    private void select() {
        folderBar.setVisibility(index==0 ? View.VISIBLE : View.INVISIBLE);
        for (int i=0;i<folders.length;i++) {
            folders[i].setBackground(i==folder ? box(tint) : null);
            folders[i].setTextColor(i==folder ? accent : muted);
            folders[i].setSelected(i==folder);
        }
        for (int i=0;i<4;i++) {
            tabs[i].setBackground(i==index ? box(tint) : null);
            tabs[i].setTextColor(i==index ? accent : muted);
            tabs[i].setSelected(i==index);
        }
    }
    private int source() { return folderMove ? folder : index; }
    private void prepare(int t, boolean isFolder) {
        folderMove=isFolder;
        next=t;
        other=page(isFolder ? 0 : t, isFolder ? t : folder);
        stage.addView(other);
        if (isFolder) {
            outgoing=new PluginTabBlur(current);
            incoming=new PluginTabBlur(other);
        }
        move(0);
    }
    private void move(float dx) {
        int w = stage.getWidth();
        delta=dx;
        current.setTranslationX(dx);
        float otherX=dx+(next>source()?w:-w);
        other.setTranslationX(otherX);
        if (folderMove) {
            outgoing.update(dx,w);
            incoming.update(otherX,w);
        } else effect.update(dx,w);
    }
    private boolean touch(MotionEvent e) {
        if (animator!=null) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: down=e.getX(); break;
            case MotionEvent.ACTION_MOVE:
                float dx=e.getX()-down;
                if (next<0 && Math.abs(dx)>dp(6)) {
                    int step=dx<0?1:-1;
                    if (index==0 && folder+step>=0 && folder+step<folders.length) prepare(folder+step,true);
                    else if (index+step>=0 && index+step<TABS.length) prepare(index+step,false);
                }
                if (next>=0) move((next>source()?-1:1)*Math.min(stage.getWidth(),Math.max(0,next>source()?-dx:dx)));
                break;
            case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                if (next>=0) settle(e.getActionMasked()==MotionEvent.ACTION_UP && Math.abs(delta)>stage.getWidth()*.30f);
        }
        return true;
    }
    private void settle(boolean commit) {
        float end = commit ? (next>source()?-1:1)*stage.getWidth() : 0;
        animator=ValueAnimator.ofFloat(delta,end);
        animator.setDuration((slow.isChecked()?3:1)*Math.max(80, (long)(duration*Math.abs(end-delta)/Math.max(1,stage.getWidth()))));
        animator.setInterpolator(TabBlurCurve::ease);
        animator.addUpdateListener(a -> move((float)a.getAnimatedValue()));
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                finishMove(commit);
            }
        });
        animator.start();
    }
    private void finishMove(boolean commit) {
        if (folderMove) {
            outgoing.update(0,0);
            incoming.update(0,0);
            current.removeOnAttachStateChangeListener(outgoing);
            other.removeOnAttachStateChangeListener(incoming);
            outgoing=incoming=null;
        }
        stage.removeView(commit ? current : other);
        if (commit) {
            current=other;
            if (folderMove) folder=next; else index=next;
        }
        current.setTranslationX(0); effect.update(0,0);
        other=null; next=-1; animator=null; delta=0; folderMove=false; select();
    }
    @Override protected void onDestroy() {
        if (animator!=null) animator.cancel();
        controller.disable(); io.shutdown(); super.onDestroy();
    }
}

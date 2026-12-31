package org.telegram.ui;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.LauncherIconController.LauncherIcon;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

final class HgLauncherPicker extends BaseFragment {
    private static final int[] LABEL = {R.string.hg_icon_main,R.string.hg_icon_1,R.string.hg_icon_2,
        R.string.hg_icon_3,R.string.hg_icon_4,R.string.hg_icon_5,R.string.hg_icon_6,R.string.hg_icon_7,
        R.string.hg_icon_8,R.string.hg_icon_9};
    private static final int[] ICON = {R.mipmap.hundredgram_launcher,R.drawable.hg_badge_1,R.drawable.hg_badge_2,
        R.drawable.hg_badge_3,R.drawable.hg_badge_4,R.drawable.hg_badge_5,R.drawable.hg_badge_6,R.drawable.hg_badge_7,
        R.drawable.hg_badge_8,R.drawable.hg_badge_9};
    private static final int[] GLOW = {0xff6742a3,0xff656273,0xff956df2,0xff5562da,0xff128852,
        0xffee4343,0xff9a9a9a,0xff298aba,0xffd23e83,0xff8664e3};
    private static final int TELEGRAM=10;
    private static Context app(){return ApplicationLoader.applicationContext;}
    private static ComponentName alias(int n){
        return new ComponentName(app().getPackageName(),"org.telegram.messenger.HgBadge"+n);
    }
    static int activeBadge(){
        for(int i=1;i<ICON.length;i++)
            if(app().getPackageManager().getComponentEnabledSetting(alias(i))==PackageManager.COMPONENT_ENABLED_STATE_ENABLED)return i;
        return 0;
    }
    static void disableOtherBadges(int except){
        PackageManager pm=app().getPackageManager();
        for(int i=1;i<ICON.length;i++) if(i!=except && pm.getComponentEnabledSetting(alias(i))==PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            pm.setComponentEnabledSetting(alias(i),PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP);
    }
    private static int current(){
        int n=activeBadge();
        if(n!=0)return n;
        for(LauncherIcon item:LauncherIcon.values())if(item!=LauncherIcon.DEFAULT && LauncherIconController.isEnabled(item))return TELEGRAM+item.ordinal();
        return 0;
    }
    private static int label(int n){return n<TELEGRAM?LABEL[n]:LauncherIcon.values()[n-TELEGRAM].title;}
    static int currentTitle(){return label(current());}
    static ImageView currentPreview(Context c){return preview(c,current());}
    private static ImageView preview(Context c,int n){
        ImageView image=new ImageView(c);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if(n<TELEGRAM) image.setImageResource(ICON[n]);
        else try{
            image.setImageDrawable(c.getPackageManager().getActivityIcon(LauncherIcon.values()[n-TELEGRAM].getComponentName(c)));
        }catch(PackageManager.NameNotFoundException e){
            LauncherIcon icon=LauncherIcon.values()[n-TELEGRAM];
            image.setBackgroundResource(icon.background);
            image.setImageResource(icon.foreground);
        }
        image.setOutlineProvider(org.telegram.messenger.utils.ViewOutlineProviderImpl.boundsWithPaddingRoundRect(0,dp(16)));
        image.setClipToOutline(true);
        return image;
    }
    private final Runnable changed;
    private final int original=current();
    private int selected=original;
    private boolean telegram=selected>=TELEGRAM;
    private LinearLayout grid,hero;
    private TextView apply,first,second;
    private int ink,card,background,accent;
    HgLauncherPicker(Runnable changed){this.changed=changed;}
    private static GradientDrawable shape(int color,int r){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(r));return d;
    }
    private TextView text(String title,int size){
        TextView t=new TextView(getContext());
        t.setGravity(Gravity.CENTER);t.setText(title);t.setTextSize(size);t.setTextColor(ink);
        t.setMaxLines(1);t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }
    @Override public View createView(Context c){
        actionBar.setVisibility(View.GONE);
        ink=HundredGramGraphitePalette.color(null,Theme.key_windowBackgroundWhiteBlackText);
        card=HundredGramGraphitePalette.color(null,Theme.key_windowBackgroundWhite);
        background=HundredGramGraphitePalette.color(null,Theme.key_windowBackgroundGray);
        accent=getThemedColor(Theme.key_featuredStickers_addButton);
        FrameLayout root=new FrameLayout(c);
        root.setBackgroundColor(background);
        LinearLayout body=new LinearLayout(c);body.setOrientation(LinearLayout.VERTICAL);
        root.addView(body,-1,-1);
        ScrollView scroll=new ScrollView(c);
        scroll.setFillViewport(true);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout content=new LinearLayout(c);content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content,-1,-2);
        hero=new LinearLayout(c);hero.setOrientation(LinearLayout.VERTICAL);hero.setGravity(Gravity.CENTER);
        hero.setPadding(0,dp(30),0,0);
        content.addView(hero,-1,dp(275));
        grid=new LinearLayout(c);grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(8),dp(10),dp(8),dp(10));grid.setBackground(shape(card,22));
        content.addView(grid,new LinearLayout.LayoutParams(-1,-2,1));
        LinearLayout controls=new LinearLayout(c);controls.setOrientation(LinearLayout.VERTICAL);
        controls.setGravity(Gravity.CENTER);controls.setBackgroundColor(card);
        controls.setPadding(dp(16),dp(10),dp(16),dp(20));
        body.addView(controls,-1,-2);
        LinearLayout tabs=new LinearLayout(c);tabs.setPadding(dp(3),dp(3),dp(3),dp(3));
        tabs.setBackground(shape(androidx.core.graphics.ColorUtils.blendARGB(card,ink,.07f),24));
        first=text("100Gram",14);second=text("Telegram",14);
        tabs.addView(first,dp(96),dp(33));tabs.addView(second,dp(96),dp(33));
        first.setOnClickListener(v->{telegram=false;render();});
        second.setOnClickListener(v->{telegram=true;render();});
        controls.addView(tabs,-2,-2);
        apply=text("",16);apply.setTypeface(org.telegram.messenger.AndroidUtilities.bold());
        apply.setTextColor(Color.WHITE);apply.setBackground(shape(accent,26));
        LinearLayout.LayoutParams button=new LinearLayout.LayoutParams(-1,dp(50));button.topMargin=dp(16);
        controls.addView(apply,button);apply.setOnClickListener(v->commit());
        ImageButton back=new ImageButton(c);back.setImageResource(R.drawable.hg_hub_back);
        back.setBackground(shape(card,24));back.setColorFilter(ink);
        back.setContentDescription(getString(R.string.AccDescrGoBack));back.setOnClickListener(v->finishFragment());
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(46),dp(46),Gravity.TOP|Gravity.START);
        lp.setMarginStart(dp(12));lp.topMargin=dp(38);root.addView(back,lp);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            lp.topMargin=insets.getSystemWindowInsetTop()+dp(8);back.setLayoutParams(lp);
            controls.setPadding(dp(16),dp(10),dp(16),dp(14)+insets.getSystemWindowInsetBottom());
            return insets;
        });
        render();
        return fragmentView=root;
    }
    private void render(){
        Context c=getContext();
        hero.removeAllViews();grid.removeAllViews();
        int glow=selected<TELEGRAM?GLOW[selected]:0xff3698dd;
        GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{androidx.core.graphics.ColorUtils.blendARGB(background,glow,.47f),background});
        gradient.setGradientType(GradientDrawable.RADIAL_GRADIENT);gradient.setGradientRadius(dp(235));
        hero.setBackground(gradient);
        ImageView big=preview(c,selected);
        big.setOutlineProvider(org.telegram.messenger.utils.ViewOutlineProviderImpl.boundsWithPaddingRoundRect(0,dp(40)));
        hero.addView(big,dp(118),dp(118));
        TextView title=text(getString(label(selected)),23);title.setTypeface(org.telegram.messenger.AndroidUtilities.bold());
        title.setPadding(0,dp(18),0,0);hero.addView(title,-1,-2);
        first.setBackground(telegram?null:shape(androidx.core.graphics.ColorUtils.blendARGB(card,ink,.16f),22));
        second.setBackground(telegram?shape(androidx.core.graphics.ColorUtils.blendARGB(card,ink,.16f),22):null);
        LinearLayout row=null;
        int count=0;
        for(int i=telegram?TELEGRAM+1:0;i<(telegram?TELEGRAM+LauncherIcon.values().length:ICON.length);i++){
            if(telegram && LauncherIcon.values()[i-TELEGRAM].premium && !getUserConfig().isPremium())continue;
            if(count%4==0){row=new LinearLayout(c);grid.addView(row,-1,dp(111));}
            int n=i;
            FrameLayout box=new FrameLayout(c);
            if(i==selected)box.setBackground(shape(androidx.core.graphics.ColorUtils.blendARGB(card,accent,.13f),17));
            FrameLayout.LayoutParams icon=new FrameLayout.LayoutParams(dp(58),dp(58),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            icon.topMargin=dp(13);
            box.addView(preview(c,i),icon);
            if(i==original){
                TextView check=text("✓",15);check.setTextColor(Color.WHITE);check.setBackground(shape(accent,12));
                FrameLayout.LayoutParams marker=new FrameLayout.LayoutParams(dp(22),dp(22),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
                marker.topMargin=dp(51);check.setTranslationX(dp(21));box.addView(check,marker);
            }
            box.addView(text(getString(label(i)),13),new FrameLayout.LayoutParams(-1,dp(38),Gravity.BOTTOM));
            box.setSelected(n==selected);box.setOnClickListener(v->{selected=n;render();});
            row.addView(box,new LinearLayout.LayoutParams(0,-1,1));count++;
        }
        while(count%4!=0){row.addView(new View(c),new LinearLayout.LayoutParams(0,-1,1));count++;}
        apply.setText(getString(selected==original?R.string.hg_icon_keep:R.string.hg_icon_apply));
    }
    private void commit(){
        if(selected!=original){
            try{
                if(selected==0 || selected>=TELEGRAM)
                    LauncherIconController.setIcon(selected==0?LauncherIcon.DEFAULT:LauncherIcon.values()[selected-TELEGRAM]);
                else{
                    PackageManager pm=app().getPackageManager();
                    pm.setComponentEnabledSetting(alias(selected),PackageManager.COMPONENT_ENABLED_STATE_ENABLED,PackageManager.DONT_KILL_APP);
                    for(LauncherIcon icon:LauncherIcon.values())if(LauncherIconController.isEnabled(icon))
                        pm.setComponentEnabledSetting(icon.getComponentName(app()),PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP);
                    disableOtherBadges(selected);
                }
                changed.run();
                Toast.makeText(getContext(),getString(R.string.hg_icon_info),Toast.LENGTH_LONG).show();
            }catch(RuntimeException e){
                org.telegram.messenger.FileLog.e(e);
                Toast.makeText(getContext(),getString(R.string.ErrorOccurred),Toast.LENGTH_SHORT).show();
                return;
            }
        }
        finishFragment();
    }
}

package org.telegram.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.Arrays;
import org.telegram.messenger.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.*;
import org.telegram.ui.hundredgram.drawer.*;
import org.telegram.ui.Cells.AccountSelectCell;
import org.telegram.ui.Wallet.WalletActivity;
import org.telegram.ui.hundredgram.PluginManagerActivity;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.messenger.AndroidUtilities.dp;

public final class HgNavigation extends UniversalFragment {
    public static int mode, tablet, appliedTablet, transition, intensity=100;
    static boolean drawer, immersive;
    public static boolean noLabels;
    static final ArrayList<Integer> menu=new ArrayList<>(),hidden=new ArrayList<>();
    static final int SETTINGS=9, BOTS=3, WALLET=4;
    private static final int[] LABEL={R.string.ArticleCommandDivider,R.string.MyProfile,R.string.ArchivedChats,
        R.string.FilterBots,R.string.WalletTitle,R.string.NewGroup,R.string.Contacts,R.string.NewChannel,
        R.string.Calls,R.string.Settings,R.string.SavedMessages,R.string.Feed,R.string.Plugins,
        R.string.BrowserSettingsTitle,R.string.AuthAnotherClient};
    private static final int[] ICON={R.drawable.msg_block,R.drawable.msg_contacts,R.drawable.msg_archive,
        R.drawable.msg_bot,R.drawable.ic_gram,R.drawable.msg_groups,R.drawable.msg_contacts,R.drawable.msg_channel,
        R.drawable.msg_calls,R.drawable.msg_settings,R.drawable.msg_saved,R.drawable.msg_discussion,
        R.drawable.hg_plugin_mark,R.drawable.msg_language,R.drawable.msg_qrcode};
    private static final int[] TABLET={R.string.DistanceUnitsAutomatic,R.string.PasswordOn,R.string.PasswordOff};
    private static final int[] BOTTOM={R.string.BottomNavigationModeShow,R.string.BottomNavigationModeHide,R.string.BottomNavigationModeFloating};
    private static final int[] TRANSITIONS={R.string.Default,R.string.TransitionAnimationAosp,R.string.TransitionAnimationSpring};
    private static SharedPreferences prefs;
    private int primary;
    private boolean dirty;
    public static void load(SharedPreferences p){
        prefs=p;
        mode=p.getInt("hg.nav.mode",0);
        appliedTablet=tablet=p.getInt("hg.nav.tablet",0);
        transition=p.getInt("hg.nav.transition",0);
        intensity=p.getInt("hg.nav.back",100);
        noLabels=p.getBoolean("hg.nav.labels",false);
        drawer=p.getBoolean("hg.nav.drawer",false);
        immersive=p.getBoolean("hg.nav.immersive",true);
        menu.clear();hidden.clear();
        parse(menu,p.getString("hg.nav.items","2,5,10,11,4,3"));
        parse(hidden,p.getString("hg.nav.hidden",""));
        for(int i=1;i<LABEL.length;i++)if(!menu.contains(i)&&!hidden.contains(i))hidden.add(i);
        ensureSettings();
    }
    private static void parse(ArrayList<Integer> to,String data){
        for(String s:data.split(","))try{
            int id=Integer.parseInt(s);
            if(id<0 && to==menu && id<=-2000 || id>0 && id<LABEL.length && !hidden.contains(id)&&!menu.contains(id))to.add(id);
        }catch(NumberFormatException ignored){}
    }
    private static void ensureSettings(){
        if(mode==1&&!menu.contains(SETTINGS)){
            hidden.remove(Integer.valueOf(SETTINGS));menu.add(SETTINGS);
        }
    }
    private void save(boolean refresh){
        ensureSettings();
        prefs.edit().putInt("hg.nav.mode",mode).putInt("hg.nav.tablet",tablet)
            .putInt("hg.nav.transition",transition).putInt("hg.nav.back",intensity)
            .putBoolean("hg.nav.labels",noLabels).putBoolean("hg.nav.drawer",drawer)
            .putBoolean("hg.nav.immersive",immersive)
            .putString("hg.nav.items",android.text.TextUtils.join(",",menu))
            .putString("hg.nav.hidden",android.text.TextUtils.join(",",hidden)).apply();
        dirty=true;
        if(refresh)listView.adapter.update(true);
    }
    @Override public Theme.ResourcesProvider getResourceProvider(){
        return HundredGramGraphitePalette.settings(super.getResourceProvider());
    }
    protected String getTitle(){return getString(R.string.AppNavigation);}
    public View createView(Context context){
        View view=super.createView(context);
        if(HundredGramGraphitePalette.applies(super.getResourceProvider())){
            contentView.setBackgroundColor(HundredGramGraphitePalette.SURFACE);
            actionBar.setBackgroundColor(HundredGramGraphitePalette.SURFACE);
            listView.setBackgroundColor(HundredGramGraphitePalette.SURFACE);
        }
        listView.allowReorder(true);
        listView.listenReorder((section,items)->{
            ArrayList<Integer> list=section==primary?menu:hidden;
            list.clear();
            for(UItem i:items)list.add(i.id);
            save(false);
        });
        return view;
    }
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter){
        items.add(UItem.asHeader(getString(R.string.General)));
        items.add(UItem.asButton(101,getString(R.string.TabletMode),getString(TABLET[tablet])));
        items.add(UItem.asButton(102,getString(R.string.BottomNavigationBarMode),getString(BOTTOM[mode])));
        if(mode!=1)items.add(UItem.asCheck(103,getString(R.string.HideNavigationBarLabels)).setChecked(noLabels));
        items.add(UItem.asButton(104,getString(R.string.TransitionAnimation),getString(TRANSITIONS[transition])));
        items.add(UItem.asShadow(getString(R.string.TransitionAnimationInfo)));
        if(android.os.Build.VERSION.SDK_INT>=34){
            items.add(UItem.asHeader(getString(R.string.PredictiveBackIntensity)));
            LinearLayout panel=new LinearLayout(getContext());
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setPadding(dp(20),0,dp(20),dp(8));
            LinearLayout labels=new LinearLayout(getContext());
            panel.addView(labels,-1,-2);
            TextView value=new TextView(getContext());
            for(int index=0;index<3;index++){
                TextView label=index==1?value:new TextView(getContext());
                label.setTextSize(13);
                label.setTextColor(getThemedColor(index==1?Theme.key_windowBackgroundWhiteBlueText:Theme.key_windowBackgroundWhiteGrayText));
                label.setGravity(index==0?Gravity.START:index==1?Gravity.CENTER:Gravity.END);
                label.setText(index==0?getString(R.string.BlurOff):index==1?Float.toString(intensity/100f):getString(R.string.PredictiveBackMax));
                labels.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            }
            SeekBarView slider=new SeekBarView(getContext(),getResourceProvider());
            slider.setProgress(intensity/200f);
            slider.setReportChanges(true);
            slider.setDelegate((stop,progress)->{
                intensity=Math.round(progress*20)*10;
                value.setText(Float.toString(intensity/100f));
                if(stop)save(false);
            });
            panel.addView(slider,-1,dp(38));
            items.add(UItem.asCustom(110,panel));
            items.add(UItem.asShadow(getString(R.string.PredictiveBackInfo)));
        }
        items.add(UItem.asHeader(getTitle()));
        items.add(UItem.asCheck(105,getString(R.string.NavigationDrawer)).setChecked(drawer));
        if(drawer)items.add(UItem.asCheck(106,getString(R.string.NavigationDrawerImmersiveAnimation)).setChecked(immersive));
        items.add(UItem.asShadow(getString(R.string.NavigationDrawerInfo)));
        for(boolean active:new boolean[]{true,false}){
            if(!active&&hidden.isEmpty())continue;
            items.add(UItem.asHeader(getString(active?R.string.MainMenuItems:R.string.MainMenuHiddenItems)));
            int id=adapter.reorderSectionStart();
            if(active)primary=id;
            for(int key:active?menu:hidden){
                int index=Math.max(0,key);
                items.add(UItem.asButton(key,ICON[index],getString(LABEL[index])).setReordering(true));
            }
            adapter.reorderSectionEnd();
            if(active)items.add(UItem.asButton(107,R.drawable.msg_add,getString(R.string.MainMenuAddDivider)).accent());
            items.add(UItem.asShadow(active?getString(R.string.MainMenuItemsInfo):null));
        }
        items.add(UItem.asButton(108,getString(R.string.Reset)).red());
    }
    private void choose(int label,int[] values,int selected,Utilities.Callback<Integer> callback){
        String[] options=new String[values.length];
        for(int n=0;n<values.length;n++)options[n]=(n==selected?"✓  ":"")+getString(values[n]);
        showDialog(new AlertDialog.Builder(getContext()).setTitle(getString(label)).setItems(options,(dialog,i)->{
            callback.run(i);save(true);
        }).create());
    }
    protected boolean onLongClick(UItem i,View v,int pos,float x,float y){return false;}
    protected void onClick(UItem item,View v,int pos,float x,float y){
        int id=item.id;
        switch(id){
            case 101:choose(R.string.TabletMode,TABLET,tablet,n->{tablet=n;
                Toast.makeText(getContext(),getString(R.string.hg_nav_restart),Toast.LENGTH_LONG).show();});return;
            case 102:choose(R.string.BottomNavigationBarMode,BOTTOM,mode,n->{
                mode=n;
                if(mode==1)for(int k:new int[]{1,6,9})if(hidden.remove(Integer.valueOf(k)))menu.add(k);
            });return;
            case 103:noLabels=!noLabels;break;
            case 104:choose(R.string.TransitionAnimation,TRANSITIONS,transition,n->transition=n);return;
            case 105:drawer=!drawer;break;
            case 106:immersive=!immersive;break;
            case 107:int divider=-2000;while(menu.contains(divider))divider--;menu.add(divider);break;
            case 108:
                showDialog(new AlertDialog.Builder(getContext()).setTitle(getString(R.string.Reset)).setMessage(getTitle())
                    .setPositiveButton(getString(R.string.Reset),(d,n)->{
                        mode=tablet=transition=0;intensity=100;drawer=noLabels=false;immersive=true;
                        menu.clear();menu.addAll(Arrays.asList(2,5,10,11,4,3));hidden.clear();
                        for(int k=1;k<LABEL.length;k++)if(!menu.contains(k))hidden.add(k);
                        save(true);
                    }).setNegativeButton(getString(R.string.Cancel),null).create());return;
            default:
                if(id==SETTINGS&&mode==1){
                    Toast.makeText(getContext(),getString(R.string.MainMenuRemoveSettingsInfo),Toast.LENGTH_LONG).show();return;
                }
                if(menu.remove(Integer.valueOf(id))){if(id>0)hidden.add(id);}
                else if(hidden.remove(Integer.valueOf(id)))menu.add(id);
                else return;
        }
        save(true);
    }
    public void onFragmentDestroy(){
        super.onFragmentDestroy();
        if(dirty)AndroidUtilities.runOnUIThread(()->{
            if(LaunchActivity.instance!=null)LaunchActivity.instance.rebuildAllFragments(true);
        });
    }

    interface Entries {void add(int icon,CharSequence title,Runnable run);void gap();
        default void bot(org.telegram.tgnet.TLRPC.TL_attachMenuBot bot, Runnable click, Runnable remove){
            add(R.drawable.msg_bot,bot.short_name,click);
        }
    }
    static void populate(DialogsActivity host, Entries out){
        for(int id:menu){
            if(id<0){out.gap();continue;}
            if(id==WALLET&&!host.getMessagesController().config.walletAvailable.get())continue;
            if(id==BOTS){host.addMenuBots(out);continue;}
            out.add(ICON[id],getString(LABEL[id]),()->open(host,id));
        }
    }
    private static void open(DialogsActivity host,int id){
        Bundle args=new Bundle();
        switch(id){
            case 1:args.putLong("user_id",host.getUserConfig().getClientUserId());args.putBoolean("my_profile",true);host.presentFragment(new ProfileActivity(args));break;
            case 2:args.putInt("folderId",1);host.presentFragment(new DialogsActivity(args));break;
            case 4:host.presentFragment(new WalletActivity());break;
            case 5:host.presentFragment(new GroupCreateActivity(args));break;
            case 6:host.presentFragment(new ContactsActivity(null));break;
            case 7:args.putInt("step",0);host.presentFragment(new ChannelCreateActivity(args));break;
            case 8:host.presentFragment(new CallLogActivity());break;
            case 9:host.presentFragment(new SettingsActivity());break;
            case 10:args.putLong("user_id",host.getUserConfig().getClientUserId());host.presentFragment(new ChatActivity(args));break;
            case 11:host.presentFragment(new NewsActivity());break;
            case 12:PluginManagerActivity.open(host.getParentActivity());break;
            case 13:host.presentFragment(new org.telegram.ui.web.WebBrowserSettings(null));break;
            case 14:host.presentFragment(new SessionsActivity(SessionsActivity.TYPE_DEVICES){
                public void onTransitionAnimationEnd(boolean open,boolean backward){
                    super.onTransitionAnimationEnd(open,backward);
                    if(open&&!backward)openCameraScanActivity();
                }
            });break;
        }
    }

    static void showDrawer(DialogsActivity host){
        Context c=host.getContext();
        if(c==null)return;
        Dialog d=new Dialog(c,android.R.style.Theme_Material_Dialog_NoActionBar);
        Window window=d.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.START);
        window.setDimAmount(.35f);
        window.setWindowAnimations(0);
        int width=Math.min(dp(322),(int)(AndroidUtilities.displaySize.x*.84f));
        ScrollView scroll=new ScrollView(c);
        scroll.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        LinearLayout rows=new LinearLayout(c);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0,dp(26),0,dp(24));
        scroll.addView(rows);
        Entries out=new Entries(){
            public void bot(org.telegram.tgnet.TLRPC.TL_attachMenuBot bot, Runnable click, Runnable remove){
                add(R.drawable.msg_bot,bot.short_name,click);
                rows.getChildAt(rows.getChildCount()-1).setOnLongClickListener(v->{d.dismiss();remove.run();return true;});
            }
            public void gap(){
                View line=new View(c);line.setBackgroundColor(Theme.getColor(Theme.key_divider));
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,1);lp.setMargins(dp(18),dp(8),dp(18),dp(8));rows.addView(line,lp);
            }
            public void add(int icon,CharSequence label,Runnable click){
                DrawerMenuItemView row=new DrawerMenuItemView(c);
                row.setMenuItem(icon,host.getCurrentAccount(),icon,label);
                row.setOnClickListener(v->{d.dismiss();click.run();});
                rows.addView(row,-1,dp(48));
            }
        };
        DrawerHeaderView header=new DrawerHeaderView(c){
            private final SnowflakesEffect flakes=HundredAppearance.snow?new SnowflakesEffect(1):null;
            @Override protected void dispatchDraw(android.graphics.Canvas canvas){
                super.dispatchDraw(canvas);
                if(flakes!=null)flakes.onDraw(this,canvas);
            }
        };
        header.updateUserInfo();
        header.updateColors();
        header.setOnNavigateToProfile(()->{d.dismiss();open(host,1);});
        header.setOnStatusClick(()->{d.dismiss();open(host,1);});
        header.setOnProxyClick(()->{d.dismiss();host.presentFragment(new ProxyListActivity());});
        header.setOnThemeToggle(()->{d.dismiss();host.toggleMenuTheme();});
        header.setOnThemeToggleLongClick(()->{d.dismiss();host.presentFragment(new ThemeActivity(ThemeActivity.THEME_TYPE_NIGHT));});
        rows.addView(header,-1,-2);
        LinearLayout accounts=new LinearLayout(c);
        accounts.setOrientation(LinearLayout.VERTICAL);
        accounts.setVisibility(View.GONE);
        rows.addView(accounts,-1,-2);
        for(int i=0;i<UserConfig.MAX_ACCOUNT_COUNT;i++){
            int account=i;
            UserConfig config=UserConfig.getInstance(account);
            if(!config.isClientActivated())continue;
            AccountSelectCell cell=new AccountSelectCell(c,false);
            cell.setAccount(account,true);
            cell.setOnClickListener(v->{
                d.dismiss();
                if(account!=UserConfig.selectedAccount && host.getParentActivity() instanceof LaunchActivity launch)
                    launch.switchToAccount(account,true);
            });
            accounts.addView(cell,-1,-2);
        }
        header.setOnChevronClick(()->{
            boolean expand=accounts.getVisibility()!=View.VISIBLE;
            header.setChevronExpanded(expand);
            android.transition.TransitionManager.beginDelayedTransition(rows,new android.transition.AutoTransition().setDuration(175));
            accounts.setVisibility(expand?View.VISIBLE:View.GONE);
        });
        out.gap();
        populate(host,out);
        out.gap();
        out.add(R.drawable.msg_settings,getString(R.string.hg_hub_name),()->host.presentFragment(new HundredGramSettingsActivity()));
        out.add(R.drawable.drawer_proxy_on,getString(R.string.Proxy),()->host.presentFragment(new ProxyListActivity()));
        d.setContentView(scroll);
        d.setCanceledOnTouchOutside(true);
        View content=host.getFragmentView();
        if(host.showDialog(d,dialog->{
            if(content!=null)content.animate().translationX(0).scaleX(1).scaleY(1).setDuration(200).start();
        })==null)return;
        window.setLayout(width,-1);
        float side=LocaleController.isRTL?-1:1;
        if(immersive&&content!=null)content.animate().translationX(side*width*.35f).scaleX(.93f).scaleY(.93f).setDuration(240).start();
        scroll.setTranslationX(-side*width);
        scroll.animate().translationX(0).setDuration(240).start();
        scroll.setOnTouchListener(new View.OnTouchListener(){
            float start;
            public boolean onTouch(View v,MotionEvent ev){
                if(ev.getActionMasked()==MotionEvent.ACTION_DOWN)start=ev.getRawX();
                if(ev.getActionMasked()==MotionEvent.ACTION_MOVE && (start-ev.getRawX())*side>dp(64)){d.dismiss();return true;}
                return false;
            }
        });
    }
}

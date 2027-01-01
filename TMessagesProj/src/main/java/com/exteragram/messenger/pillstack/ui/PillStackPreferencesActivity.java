package com.exteragram.messenger.pillstack.ui;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import java.util.ArrayList;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.*;
import com.exteragram.messenger.pillstack.core.*;
import com.exteragram.messenger.pillstack.custom.*;
import com.exteragram.messenger.pillstack.custom.ui.*;
import com.exteragram.messenger.pillstack.ui.pills.weather.WeatherSettingsActivity;
import static com.exteragram.messenger.pillstack.core.PillStackConfig.*;
import static org.telegram.messenger.LocaleController.getString;

public class PillStackPreferencesActivity extends UniversalFragment {
    private int activeSection;
    public String getTitle(){return getString(R.string.PillStackPills);}
    public View createView(Context context) {
        loadConfig();
        View view=super.createView(context);
        listView.allowReorder(true);
        listView.listenReorder((id,items)->{
            ArrayList<Integer> ids=id==activeSection?getActivePills():getHiddenPills();
            ids.clear();
            for(UItem i:items)ids.add(i.id);
            changed(false);
        });
        return view;
    }
    private void changed(boolean rebuild) {
        savePillsLayout();
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.pillStackLayoutChanged);
        if(rebuild && listView!=null) listView.adapter.update(true);
    }
    public void onResume(){super.onResume();if(listView!=null)listView.adapter.update(false);}
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.Settings)));
        items.add(UItem.asCheck(-1,getString(R.string.PillStackInfiniteScrolling)).setChecked(getInfiniteScrolling()));
        items.add(UItem.asShadow(null));
        for(boolean active:new boolean[]{true,false}) {
            if(!active && getHiddenPills().isEmpty())continue;
            items.add(UItem.asHeader(getString(active?R.string.PillStackActivePills:R.string.PillStackHiddenPills)));
            int section=adapter.reorderSectionStart();
            if(active)activeSection=section;
            for(int id:active?getActivePills():getHiddenPills()) {
                PillRegistry.PillInfo info=PillRegistry.getPillInfo(id);
                if(info==null) continue;
                CustomPillSpec spec=CustomPillStore.get(id);
                String sub=spec==null?null:spec.http?PillImportSheet.getHost(spec):getString(R.string.CustomPillSourceNone);
                items.add(PillStackPillCell.Factory.of(id,new PillStackPillCell.Row(info.name(),sub,info.iconRes(),spec==null?null:spec.icon,info.iconColorTop(),info.iconColorBottom())));
            }
            adapter.reorderSectionEnd();
            if(active)items.add(UItem.asButton(-2,R.drawable.msg_add,getString(R.string.CustomPillCreate)).accent());
            if(active)items.add(UItem.asButton(-4,R.drawable.msg_openin,getString(R.string.Import)+" .pill"));
            items.add(UItem.asShadow(active?getString(R.string.PillStackPillsSettingsInfo):null));
        }
        items.add(UItem.asButton(-3,getString(R.string.Reset)).red());
        items.add(UItem.asShadow(org.telegram.messenger.AndroidUtilities.replaceSingleTag(
                getString(R.string.PillStackAttribution),
                () -> org.telegram.messenger.browser.Browser.openUrl(getContext(), "https://github.com/exteraSquad/exteraGram"))));
    }
    @Override public void onActivityResultFragment(int code,int result,Intent data){
        super.onActivityResultFragment(code,result,data);
        if(code==8127 && result==android.app.Activity.RESULT_OK && data!=null && data.getData()!=null
                && "content".equals(data.getData().getScheme())) CustomPillIO.pickFile(this,data.getData());
    }
    protected boolean onLongClick(UItem i,View v,int p,float x,float y){return false;}
    protected void onClick(UItem i,View v,int p,float x,float y) {
        if(i.id==-4){
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),8127);
        } else if(i.id==-1){
            getEditor().putBoolean("infiniteScrolling",!getInfiniteScrolling()).apply();
            changed(true);
        } else if(i.id==-2){
            showDialog(new PillTemplatesSheet(this,t->presentFragment(new CustomPillEditorActivity(CustomPillTemplates.create(t.id()))),
                spec->CustomPillIO.showImport(this,spec)));
        } else if(i.id==-3){
            showDialog(new AlertDialog.Builder(getContext()).setTitle(getString(R.string.Reset))
                .setMessage(getString(R.string.PillStackPillsSettingsInfo)).setPositiveButton(getString(R.string.Reset),(d,n)->{
                    getActivePills().clear(); getHiddenPills().clear(); sanitizePills();
                    getEditor().remove("last").remove("infiniteScrolling").apply(); changed(true);
                }).setNegativeButton(getString(R.string.Cancel),null).create());
        } else if(PillRegistry.isRegistered(i.id)) {
            boolean active=getActivePills().contains(i.id);
            ItemOptions menu=ItemOptions.makeOptions(this,v);
            menu.add(active?R.drawable.msg_delete:R.drawable.msg_add,getString(active?R.string.Hide:R.string.Show),()->{
                (active?getActivePills():getHiddenPills()).remove(Integer.valueOf(i.id));
                (active?getHiddenPills():getActivePills()).add(i.id);
                changed(true);
            });
            if(i.id==1)menu.add(R.drawable.msg_settings,getString(R.string.Settings),()->presentFragment(new WeatherSettingsActivity()));
            CustomPillSpec spec=CustomPillStore.get(i.id);
            if(spec!=null) {
                menu.add(R.drawable.msg_edit,getString(R.string.Edit),()->presentFragment(new CustomPillEditorActivity(i.id)));
                menu.add(R.drawable.msg_link,getString(R.string.CustomPillDuplicate),()->{
                    CustomPillSpec copy=spec.copy();
                    copy.id=CustomPillStore.allocateId();
                    if(copy.id==0) {BulletinFactory.of(this).createErrorBulletin(org.telegram.messenger.LocaleController.formatString(R.string.CustomPillLimitReached,CustomPillStore.MAX_PILLS)).show();return;}
                    String suffix=" "+getString(R.string.CustomPillCopySuffix);
                    if(copy.name.length()+suffix.length()<=CustomPillSpec.MAX_NAME)copy.name+=suffix;
                    CustomPillStore.save(copy,false,CustomPillStore.getSecrets(i.id),CustomPillStore.getResponse(i.id));changed(true);
                });
                menu.add(R.drawable.msg_share,getString(R.string.ShareFile),()->CustomPillIO.share(this,spec));
                menu.add(R.drawable.msg_copy,getString(R.string.Copy),()->CustomPillIO.copy(this,spec));
                menu.add(R.drawable.msg_delete,getString(R.string.Delete),true,()->showDialog(new AlertDialog.Builder(getContext())
                    .setTitle(getString(R.string.CustomPillDeleteTitle)).setMessage(spec.name)
                    .setPositiveButton(getString(R.string.Delete),(d,n)->{CustomPillStore.delete(i.id);changed(true);})
                    .setNegativeButton(getString(R.string.Cancel),null).create()));
            }
            menu.show();
        }
    }
}

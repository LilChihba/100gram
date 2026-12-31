package org.telegram.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.view.View;
import android.widget.*;
import org.json.JSONObject;
import org.telegram.messenger.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.*;
import java.io.*;
import java.util.*;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

public class HgIconPacksActivity extends UniversalFragment {
    private static final int IMPORT=521, EXPORT=522, REPLACE=523;
    private static final int[] FILTER={R.string.IconPickerAllIcons,R.string.IconPickerReplacedIcons,R.string.IconPickerNotReplacedIcons};
    private final ArrayList<String> keys=new ArrayList<>();
    private String pack, selected, query="";
    private int filter;
    private boolean changed;
    private final String[] titles={getString(R.string.Default),"Solar Icon Set","Remix Icon"};
    private final String[] authors={"Telegram","@Design480","Remix-Design"};
    private JSONObject metadata(){ return HgIcons.installed.get(pack); }
    private JSONObject icons(){return metadata().optJSONObject("icons");}
    protected String getTitle(){return pack==null?getString(R.string.IconPacks):metadata().optString("packName");}

    public View createView(Context context) {
        HgIcons.initialize();
        View view=super.createView(context);
        if(pack==null) {
            listView.allowReorder(true);
            listView.setReorderLongPressEnabled(false);
            listView.listenReorder((section,items)->{
                HgIcons.enabled.clear();
                for(UItem i:items)HgIcons.enabled.add(keys.get(i.id-100));
                HgIcons.apply(HgIcons.base());
                changed=true;
            });
        }
        return view;
    }
    public void onResume(){super.onResume();if(listView!=null)listView.adapter.update(false);}
    private void update(){
        changed=true;
        if(listView!=null)listView.adapter.update(false);
    }
    public void onFragmentDestroy(){
        super.onFragmentDestroy();
        if(changed) AndroidUtilities.runOnUIThread(()->{
            if(LaunchActivity.instance!=null)LaunchActivity.instance.rebuildAllFragments(true);
        });
    }
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        keys.clear();
        if(pack!=null) {
            items.add(UItem.asButton(-8,R.drawable.msg_palette,getString(R.string.hg_picker_live)).accent());
            items.add(UItem.asButton(-5,R.drawable.msg_search,getString(R.string.Search),query));
            items.add(UItem.asButton(-6,getString(R.string.IconPickerFilter),getString(FILTER[filter])));
            items.add(UItem.asButton(-7,R.drawable.msg_edit,getString(R.string.PackName),getTitle()));
            items.add(UItem.asShadow(null));
            for(String name:HgIcons.names()){
                if(!name.contains(query))continue;
                boolean replaced=icons().has(name);
                if(filter==1&&!replaced || filter==2&&replaced)continue;
                int res=HgIcons.id(name);
                if(res==0)continue;
                keys.add(name);
                items.add(UItem.asButton(99+keys.size(),res,name,replaced?"✓":""));
            }
            return;
        }
        items.add(UItem.asHeader(getString(R.string.BasePacks)));
        for(int i=0;i<3;i++) {
            LinearLayout preview=new LinearLayout(getContext());
            preview.setGravity(android.view.Gravity.CENTER);
            preview.setPadding(0,dp(8),0,dp(4));
            android.content.res.Resources original=getContext().getResources();
            if(original instanceof HgIcons)original=((HgIcons)original).source;
            for(int res:new int[]{R.drawable.msg_contacts,R.drawable.msg_settings,R.drawable.msg_saved,R.drawable.msg_calls,R.drawable.msg_search,R.drawable.msg_archive}){
                ImageView icon=new ImageView(getContext());
                icon.setImageDrawable(original.getDrawable(HgIcons.mapped(res,i),getContext().getTheme()));
                icon.setColorFilter(getThemedColor(i==HgIcons.base()?Theme.key_windowBackgroundWhiteBlueText:Theme.key_windowBackgroundWhiteBlackText),PorterDuff.Mode.SRC_IN);
                icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                preview.addView(icon,dp(43),dp(34));
            }
            items.add(UItem.asCustom(10+i,preview));
            items.add(UItem.asRadio(20+i,titles[i],authors[i]).setChecked(HgIcons.base()==i));
        }
        items.add(UItem.asShadow(getString(R.string.BaseIconPackInfo)));
        for(boolean active:new boolean[]{true,false}){
            items.add(UItem.asHeader(getString(active?R.string.EnabledPacks:R.string.AllPacks)));
            if(active)adapter.reorderSectionStart();
            for(String id:active?HgIcons.enabled:HgIcons.installed.keySet()) {
                if(!active&&HgIcons.enabled.contains(id))continue;
                keys.add(id);
                JSONObject meta=HgIcons.installed.get(id);
                UItem item=UItem.asButton(99+keys.size(),R.drawable.msg_customize,meta.optString("packName"),meta.optString("author"));
                if(active) item.setReordering(true).onBind(v->{
                    v.setOnLongClickListener(b->{openActions(id,b);return true;});
                    v.setOnTouchListener((b,event)->{
                        if(event.getAction()==0 && event.getX()>b.getWidth()-dp(48)) {
                            listView.itemTouchHelper.startDrag(listView.getChildViewHolder(b));
                        }
                        return false;
                    });
                });
                else item.onBind(v->{v.setOnLongClickListener(null);v.setOnTouchListener(null);v.setLongClickable(false);});
                items.add(item);
            }
            if(active)adapter.reorderSectionEnd();
            items.add(UItem.asShadow(active?null:getString(R.string.IconPacksHint)));
        }
        items.add(UItem.asButton(-2,R.drawable.msg_add,getString(R.string.NewIconPack)).accent());
        items.add(UItem.asButton(-3,R.drawable.msg_folders,getString(R.string.Import)+" .icons").accent());
    }
    private EditText field(String hint,String value) {
        EditText input=new EditText(getContext());
        input.setHint(hint);input.setSingleLine();input.setText(value);
        input.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        input.setHintTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        input.setPadding(dp(20),dp(12),dp(20),dp(12));
        return input;
    }
    private void editInfo(){
        boolean create=pack==null;
        EditText name=field(getString(R.string.PackName),create?"":metadata().optString("packName"));
        EditText author=field(getString(R.string.AuthorNameOptional),create?"":metadata().optString("author"));
        LinearLayout form=new LinearLayout(getContext());form.setOrientation(LinearLayout.VERTICAL);
        form.addView(name);form.addView(author);
        showDialog(new AlertDialog.Builder(getContext()).setTitle(getString(create?R.string.NewIconPack:R.string.Edit))
            .setView(form).setPositiveButton(getString(R.string.Save),(d,i)->{
                try{
                    String label=name.getText().toString().trim();
                    if(label.isEmpty())throw new IOException();
                    String id=create?UUID.randomUUID().toString():pack;
                    JSONObject meta=create?new JSONObject().put("schemaVersion",1).put("version","1.0").put("packId",id).put("icons",new JSONObject()):metadata();
                    meta.put("packName",label).put("author",author.getText().toString().trim());
                    HgIcons.store(id,meta);
                    if(create){HgIcons.enabled.add(0,id);HgIcons.apply(HgIcons.base());edit(id);}
                    else actionBar.setTitle(label);
                    update();
                }catch(Exception e){error();}
            }).setNegativeButton(getString(R.string.Cancel),null).create());
    }
    static HgIconPacksActivity editor(String id){
        HgIconPacksActivity editor=new HgIconPacksActivity();editor.pack=id;return editor;
    }
    private void edit(String id){
        presentFragment(editor(id));
    }
    private void openActions(String id,View v){
        JSONObject meta=HgIcons.installed.get(id);
        ItemOptions.makeOptions(this,v).add(R.drawable.msg_edit,getString(R.string.Edit),()->edit(id))
            .add(R.drawable.msg_share,getString(R.string.ShareFile),()->{
                selected=id;
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip")
                    .putExtra(Intent.EXTRA_TITLE,meta.optString("packName")+".icons"),EXPORT);
            }).add(R.drawable.msg_delete,getString(R.string.Delete),true,()->showDialog(new AlertDialog.Builder(getContext())
                .setTitle(getString(R.string.DeletePack)).setMessage(meta.optString("packName"))
                .setPositiveButton(getString(R.string.Delete),(d,n)->{HgIcons.remove(id);update();})
                .setNegativeButton(getString(R.string.Cancel),null).create())).show();
    }
    protected boolean onLongClick(UItem i,View v,int pos,float x,float y) {
        if(i.id<100||pack!=null)return false;
        openActions(keys.get(i.id-100),v);return true;
    }
    private void pick(int code){startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),code);}
    protected void onClick(UItem i,View v,int p,float x,float y) {
        if(i.id==-8 && getParentActivity() instanceof LaunchActivity launch){
            HgIcons.editing=pack;
            IconPickerController.setActive(launch,true);
            finishFragment();
        } else if(i.id==-2||i.id==-7)editInfo();
        else if(i.id==-3)pick(IMPORT);
        else if(i.id==-5){
            EditText input=field(getString(R.string.Search),query);
            showDialog(new AlertDialog.Builder(getContext()).setTitle(getString(R.string.Search)).setView(input)
                .setPositiveButton(getString(R.string.Search),(d,n)->{query=input.getText().toString().trim().toLowerCase(Locale.ROOT);listView.adapter.update(false);}).create());
        } else if(i.id==-6){
            showDialog(new AlertDialog.Builder(getContext()).setTitle(getString(R.string.IconPickerFilter))
                .setItems(new String[]{getString(FILTER[0]),getString(FILTER[1]),getString(FILTER[2])},(d,n)->{filter=n;listView.adapter.update(false);}).create());
        } else if(i.id>=10&&i.id<=22){HgIcons.apply(i.id%10);update();}
        else if(i.id>=100){
            String key=keys.get(i.id-100);
            if(pack==null){
                if(!HgIcons.enabled.remove(key))HgIcons.enabled.add(0,key);
                HgIcons.apply(HgIcons.base());update();
            }else{
                ItemOptions menu=ItemOptions.makeOptions(this,v);
                menu.add(R.drawable.msg_edit,getString(R.string.Replace)+" · SVG / PNG / WebP",()->{selected=key;pick(REPLACE);});
                if(icons().has(key))menu.add(R.drawable.msg_delete,getString(R.string.Reset),()->{
                    icons().remove(key);
                    try{HgIcons.store(pack,metadata());update();}catch(Exception e){error();}
                });
                menu.show();
            }
        }
    }
    private void error(){if(getContext()!=null)Toast.makeText(getContext(),getString(R.string.IconPackErrorInvalidArchive),Toast.LENGTH_LONG).show();}
    @Override public void onActivityResultFragment(int code,int result,Intent data){
        super.onActivityResultFragment(code,result,data);
        if(result!=Activity.RESULT_OK||data==null||data.getData()==null||code<IMPORT||code>REPLACE)return;
        Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())){error();return;}
        android.content.ContentResolver resolver=getContext().getContentResolver();
        String key=selected;
        Utilities.globalQueue.postRunnable(()->{
            try {
                if(code==EXPORT){
                    try(OutputStream out=resolver.openOutputStream(uri)){HgIcons.export(key,out);}
                    return;
                }
                String id=code==IMPORT?UUID.randomUUID().toString():pack;
                try(InputStream in=resolver.openInputStream(uri)){
                    JSONObject imported=code==IMPORT?HgIcons.unpack(in,id):null;
                    String path=code==REPLACE?HgIcons.replace(HgIcons.dir(id),key,HgIcons.read(in,1024*1024)):null;
                    AndroidUtilities.runOnUIThread(()->{
                        try{
                            if(imported!=null)HgIcons.store(id,imported);
                            else {icons().put(key,path);HgIcons.store(id,metadata());}
                            update();
                        }catch(Exception e){error();}
                    });
                }
            }catch(Exception|StackOverflowError e){AndroidUtilities.runOnUIThread(this::error);}
        });
    }
}

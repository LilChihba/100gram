package org.telegram.ui;

import android.content.Context;
import android.content.Intent;
import org.telegram.messenger.R;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Utilities;

import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.LruCache;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.SvgHelper;
import org.telegram.messenger.FileLog;
import java.io.*;
import java.util.*;
import java.util.zip.*;

public final class HgIcons extends Resources {
    final Resources source;
    static volatile String editing;
    private static String pendingPack,pendingName;
    private static final int REQUEST_ICON=8149;
    private static final WeakHashMap<org.telegram.ui.ActionBar.BaseFragment,Set<Integer>> seen=new WeakHashMap<>();
    static void endEditing(){
        editing=null;
        seen.clear();
    }
    static Set<Integer> usedIcons(){
        Set<Integer> ids=seen.get(LaunchActivity.getLastFragment());
        return ids==null ? Collections.emptySet() : new HashSet<>(ids);
    }
    static void showActions(LaunchActivity activity,String name){
        String key=editing;
        JSONObject pack=installed.get(key);
        if(pack==null)return;
        boolean replaced=pack.optJSONObject("icons").has(name);
        String change=org.telegram.messenger.LocaleController.getString(R.string.Replace)+" · SVG / PNG / WebP";
        new org.telegram.ui.ActionBar.AlertDialog.Builder(activity).setTitle(name)
            .setItems(replaced?new String[]{change,org.telegram.messenger.LocaleController.getString(R.string.Reset)}:new String[]{change},(d,n)->{
                if(n==1){commitIcon(activity,key,name,null);return;}
                pendingPack=key;
                pendingName=name;
                activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE),REQUEST_ICON);
            }).show();
    }
    private static void commitIcon(LaunchActivity activity,String key,String name,String path){
        if(!installed.containsKey(key))return;
        try{
            JSONObject pack=new JSONObject(installed.get(key).toString());
            pack.getJSONObject("icons").put(name,path);
            store(key,pack);
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.iconPackUpdated);
            if(!activity.isDestroyed())activity.rebuildAllFragments(true);
        }catch(Exception e){FileLog.e(e);}
    }
    static boolean onResult(LaunchActivity activity,int code,int result,Intent data){
        if(code!=REQUEST_ICON || pendingPack==null)return false;
        String key=pendingPack,name=pendingName;
        pendingPack=pendingName=null;
        if(result!=android.app.Activity.RESULT_OK || data==null || data.getData()==null ||
            !"content".equals(data.getData().getScheme()) || !installed.containsKey(key))return true;
        Utilities.globalQueue.postRunnable(()->{
            try(InputStream in=activity.getContentResolver().openInputStream(data.getData())){
                String path=replace(dir(key),name,read(in,1024*1024));
                AndroidUtilities.runOnUIThread(()->commitIcon(activity,key,name,path));
            }catch(Exception|StackOverflowError e){
                AndroidUtilities.runOnUIThread(()->android.widget.Toast.makeText(activity,
                    org.telegram.messenger.LocaleController.getString(R.string.IconPackErrorStorage),android.widget.Toast.LENGTH_LONG).show());
            }
        });
        return true;
    }
    static final List<String> enabled = new ArrayList<>();
    static final Map<String,JSONObject> installed = new LinkedHashMap<>();
    private static volatile Map<Integer,File> replacements = Collections.emptyMap();
    private static volatile int base;
    private static final LruCache<String,Bitmap> cache = new LruCache<>(12*1024*1024) {
        protected int sizeOf(String key,Bitmap image){return image.getByteCount();}
    };
    private static final TreeSet<String> catalog = new TreeSet<>();
    private static boolean initialized;
    private static SharedPreferences prefs(){return ApplicationLoader.applicationContext.getSharedPreferences("hg_icons",0);}
    static File root(){return new File(ApplicationLoader.applicationContext.getFilesDir(),"hg_icons");}
    static File dir(String id){return new File(root(),id);}
    public static boolean useStaticTabs(){return base!=0 || !replacements.isEmpty();}
    static int base(){return base;}
    static int id(String name){
        Context c=ApplicationLoader.applicationContext;
        return c.getResources().getIdentifier(name,"drawable",c.getPackageName());
    }
    public static synchronized Set<String> names(){
        if(catalog.isEmpty()){
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(ApplicationLoader.applicationContext.getAssets().open("hg-icons.txt")))) {
                String s;
                while((s=reader.readLine())!=null)catalog.add(s);
            }catch(IOException ex){FileLog.e(ex);}
        }
        return catalog;
    }
    public static synchronized void initialize(){
        if(initialized || ApplicationLoader.applicationContext==null)return;
        initialized=true;
        File[] list=root().listFiles();
        if(list!=null)for(File folder:list) {
            if(!folder.isDirectory() || !folder.getName().matches("[a-f0-9-]{36}"))continue;
            try(FileInputStream in=new FileInputStream(new File(folder,"metadata.json"))){
                installed.put(folder.getName(),new JSONObject(new String(read(in,1024*1024),"UTF-8")));
            } catch(Exception e){FileLog.e(e);}
        }
        for(String key:prefs().getString("order","").split(","))if(installed.containsKey(key))enabled.add(key);
        apply(prefs().getInt("base",0));
    }
    static void apply(int selected) {
        HashMap<Integer,File> map=new HashMap<>();
        for(String key:enabled){
            JSONObject icons=installed.get(key).optJSONObject("icons");
            if(icons==null) continue;
            for(Iterator<String> it=icons.keys();it.hasNext();){
                String name=it.next();
                int res=id(name);
                if(res!=0 && !map.containsKey(res))map.put(res,new File(dir(key),icons.optString(name)));
            }
        }
        replacements=map;
        base=selected;
        cache.evictAll();
        prefs().edit().putString("order",android.text.TextUtils.join(",",enabled)).putInt("base",base).apply();
    }
    static void store(String key,JSONObject meta)throws Exception {
        File folder=dir(key);
        if(!folder.isDirectory() && !folder.mkdirs())throw new IOException();
        File tmp=new File(folder,"metadata.tmp");
        try(FileOutputStream out=new FileOutputStream(tmp)){out.write(meta.toString().getBytes("UTF-8"));}
        if(!tmp.renameTo(new File(folder,"metadata.json")))throw new IOException();
        installed.put(key,meta);
        apply(base);
    }
    static void remove(String key) {
        if(installed.remove(key)==null)return;
        if(key.equals(editing))IconPickerController.setActive(LaunchActivity.instance,false);
        enabled.remove(key);
        apply(base);
        File[] entries=dir(key).listFiles();
        if(entries!=null)for(File f:entries)f.delete();
        dir(key).delete();
    }
    static byte[] read(InputStream in,int max)throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[8192];
        for(int n;(n=in.read(buf))!=-1;) {
            if(n+out.size()>max)throw new IOException("Size limit");
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }
    static Bitmap decode(byte[] bytes,int px){
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
        if(opts.outWidth>0 && opts.outHeight>0) {
            if(opts.outWidth>4096 || opts.outHeight>4096)return null;
            opts.inJustDecodeBounds=false;
            opts.inSampleSize=Math.max(1,Math.max(opts.outWidth,opts.outHeight)/px);
            Bitmap original=BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
            return original==null?null:Bitmap.createScaledBitmap(original,px,px,true);
        }
        String svg=new String(bytes,java.nio.charset.StandardCharsets.UTF_8);
        if(!svg.contains("<svg") || svg.contains("<!DOCTYPE") || svg.contains("<!ENTITY"))return null;
        return SvgHelper.getBitmap(svg,px,px,false);
    }
    static String replace(File dir,String name,byte[] data)throws Exception {
        if(!name.matches("[a-zA-Z0-9_]{1,160}")||decode(data,72)==null)throw new IOException("Invalid icon");
        String path=name+(new String(data,0,Math.min(4096,data.length),java.nio.charset.StandardCharsets.UTF_8).contains("<svg")?".svg":".png");
        File temp=new File(dir,"replace.tmp");
        try(FileOutputStream out=new FileOutputStream(temp)){out.write(data);}
        if(!temp.renameTo(new File(dir,path)))throw new IOException();
        return path;
    }
    static JSONObject unpack(InputStream in,String key)throws Exception {
        HashMap<String,byte[]> files=new HashMap<>();
        int remaining=32*1024*1024;
        try(ZipInputStream zip=new ZipInputStream(in)){
            for(ZipEntry entry;(entry=zip.getNextEntry())!=null;){
                if(entry.isDirectory())continue;
                if(files.size()>=3000 || files.containsKey(entry.getName()))throw new IOException();
                byte[] data=read(zip,Math.min(remaining,1024*1024));
                remaining-=data.length;
                files.put(entry.getName(),data);
            }
        }
        JSONObject meta=new JSONObject(new String(files.get("metadata.json"),"UTF-8"));
        if(meta.getString("packName").trim().isEmpty() || meta.optInt("schemaVersion",1)!=1)throw new IOException();
        JSONObject icons=meta.getJSONObject("icons"), local=new JSONObject();
        File folder=dir(key);
        if(!folder.mkdirs())throw new IOException();
        try {
            for(Iterator<String> it=icons.keys();it.hasNext();){
                String name=it.next();
                byte[] data=files.get(icons.getString(name));
                if(data==null)throw new IOException();
                if(!names().contains(name))continue;
                local.put(name,replace(folder,name,data));
            }
            if(local.length()==0 && icons.length()!=0)throw new IOException();
            return meta.put("icons",local);
        } catch(Exception|StackOverflowError e) {
            File[] filesInPack=folder.listFiles();
            if(filesInPack!=null)for(File f:filesInPack)f.delete();
            folder.delete();
            throw e;
        }
    }
    static void export(String key,OutputStream out)throws Exception {
        JSONObject meta=installed.get(key),icons=meta.getJSONObject("icons");
        try(ZipOutputStream zip=new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("metadata.json"));
            zip.write(meta.toString().getBytes("UTF-8"));
            for(Iterator<String> it=icons.keys();it.hasNext();){
                String name=icons.getString(it.next());
                zip.putNextEntry(new ZipEntry(name));
                try(FileInputStream in=new FileInputStream(new File(dir(key),name))){zip.write(read(in,1024*1024));}
            }
        }
    }
    public HgIcons(Resources res){super(res.getAssets(),res.getDisplayMetrics(),res.getConfiguration());source=res;}
    public static Resources wrap(Resources res,HgIcons[] slot){
        if(slot==null || res==null || res instanceof HgIcons)return res;
        if(slot[0]==null || slot[0].source!=res)slot[0]=new HgIcons(res);
        else if(!slot[0].getConfiguration().equals(res.getConfiguration()))
            slot[0].updateConfiguration(res.getConfiguration(),res.getDisplayMetrics());
        return slot[0];
    }
    static int mapped(int id,int selected){
        return selected==1?HgIconMap.solar.get(id,id):selected==2?HgIconMap.remix.get(id,id):id;
    }
    public Drawable getDrawableForDensity(int id,int density,Theme theme){
        if(editing!=null && android.os.Looper.myLooper()==android.os.Looper.getMainLooper()){
            org.telegram.ui.ActionBar.BaseFragment owner=LaunchActivity.getLastFragment();
            if(owner!=null)seen.computeIfAbsent(owner,k->new HashSet<>()).add(id);
        }
        File file=replacements.get(id);
        if(file!=null)try{
            int dpi=density>0?density:getDisplayMetrics().densityDpi;
            String k=file.getPath()+"#"+dpi;
            Bitmap image=cache.get(k);
            if(image==null){
                try(FileInputStream in=new FileInputStream(file)){
                    int size=source.getDrawableForDensity(id,density,theme).getIntrinsicWidth();
                    image=decode(read(in,1024*1024),size>0?Math.min(256,size):24*dpi/160);
                }
                if(image!=null){image.setDensity(dpi);cache.put(k,image);}
            }
            if(image!=null)return new BitmapDrawable(this,image);
        }catch(Exception ignored){}
        return source.getDrawableForDensity(mapped(id,base),density,theme);
    }
}

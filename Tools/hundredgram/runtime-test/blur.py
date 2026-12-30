"""Exercise the real blur controller with a host View that records RenderEffect changes."""
from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[3]
src=root/'TMessagesProj/src/main/java/org/telegram'
stubs={
'TargetApi':'package android.annotation; public @interface TargetApi { int value(); }',
'ValueAnimator':'package android.animation; public class ValueAnimator { public static boolean enabled=true; public static boolean areAnimatorsEnabled(){return enabled;} }',
'Build':'package android.os; public class Build { public static class VERSION { public static int SDK_INT=31; } }',
'Shader':'package android.graphics; public class Shader {public enum TileMode { CLAMP, REPEAT }}',
'BlendMode':'package android.graphics; public enum BlendMode { SRC_OVER }',
'PorterDuff':'package android.graphics; public class PorterDuff {public enum Mode { SRC_OVER }}',
'LinearGradient':'''package android.graphics; public class LinearGradient extends Shader {
    public final int[] colors;
    public LinearGradient(float x, float y, float xx, float yy, int[] c, float[] stops, TileMode mode) {
        if (mode!=TileMode.REPEAT || c.length!=stops.length || c[0]!=c[c.length-1]) throw new AssertionError();
        colors=c;
    }
}''',
'ComposeShader':'''package android.graphics; public class ComposeShader extends Shader {
    public final LinearGradient gradient;
    public ComposeShader(Shader a, Shader b, PorterDuff.Mode mode) {
        if (!(b instanceof BitmapShader) || mode!=PorterDuff.Mode.SRC_OVER) throw new AssertionError();
        gradient=(LinearGradient)a;
    }
}''',
'Bitmap':'''package android.graphics; public class Bitmap {
    public enum Config { ARGB_8888 }
    public static Bitmap createBitmap(int[] pixels,int w,int h,Config config) {
        if (pixels.length!=w*h || w>128 || h>128) throw new AssertionError();
        return new Bitmap();
    }
}''',
'BitmapShader':'''package android.graphics; public class BitmapShader extends Shader {
    public BitmapShader(Bitmap b, TileMode x, TileMode y) {}
}''',
'LruCache':'''package android.util; public class LruCache<K,V> extends java.util.HashMap<K,V> {
    public LruCache(int size) {}
    public void evictAll(){clear();}
}''',
'Theme':'''package org.telegram.ui.ActionBar; public class Theme {
    public static boolean dark=true;
    public static boolean isCurrentThemeDark(){return dark;}
}''',
'RenderEffect':'''package android.graphics; public class RenderEffect {
    public float radius;
    public ComposeShader film;
    public static RenderEffect createShaderEffect(Shader s) {
        RenderEffect r=new RenderEffect(); r.film=(ComposeShader)s; return r;
    }
    public static RenderEffect createBlendModeEffect(RenderEffect dst,RenderEffect src,BlendMode mode) {
        if (mode!=BlendMode.SRC_OVER || src.film==null || dst.radius<=0) throw new AssertionError();
        RenderEffect r=new RenderEffect(); r.film=src.film; r.radius=dst.radius; return r;
    }
    public static RenderEffect createBlurEffect(float x,float y,Shader.TileMode mode){
        if (x != y || x <= 0 || mode != Shader.TileMode.CLAMP) throw new AssertionError();
        RenderEffect r=new RenderEffect(); r.radius=x; return r;
    }}''',
'View':'''package android.view; import android.graphics.RenderEffect;
public class View {
    public interface OnAttachStateChangeListener {
        void onViewAttachedToWindow(View v);
        void onViewDetachedFromWindow(View v);
    }
    public OnAttachStateChangeListener listener;
    public RenderEffect effect;
    public boolean shown=true, accelerated=true;
    public float density=3;
    public int writes;
    public void addOnAttachStateChangeListener(OnAttachStateChangeListener l) { listener=l; }
    public void setRenderEffect(RenderEffect e){ effect=e; writes++; }
    public boolean isShown(){return shown;}
    public boolean isHardwareAccelerated(){return accelerated;}
    public View getResources(){return this;}
    public View getDisplayMetrics(){return this;}
}''',
'LiteMode':'''package org.telegram.messenger; public class LiteMode {
    public static final int FLAG_CHAT_BLUR=256; public static boolean on=true;
    public static boolean isEnabled(int flag){return on && flag==FLAG_CHAT_BLUR;} }''',
'MessagesController':'''package org.telegram.messenger; public class MessagesController {
    public static boolean on=true;
    public static MessagesController getGlobalMainSettings(){return new MessagesController();}
    public boolean getBoolean(String key,boolean fallback){return on && key.equals("view_animations");}}''',
'BaseFragment':'package org.telegram.ui.ActionBar; public class BaseFragment {}',
'BlurProbe':'''import org.telegram.ui.hundredgram.PluginTabBlur;
import org.telegram.messenger.*;
import android.view.View;
import android.animation.ValueAnimator;
public class BlurProbe {
    static int checks;
    static void check(boolean b){if(!b)throw new AssertionError(++checks); checks++;}
    public static void main(String[] args) {
        View v=new View();
        PluginTabBlur b=new PluginTabBlur(v);
        PluginTabBlur.Controller plugin=new PluginTabBlur.Controller();
        b.update(50,100); check(v.writes==0);
        plugin.enable(java.util.Collections.singletonMap("radiusDp","10"));
        b.update(50,100); check(v.effect.radius==30);
        Object cached=v.effect;
        b.update(-50,100); check(v.writes==1);
        b.update(0,100); check(v.effect==null);
        b.update(-50,100); check(v.effect==cached);
        b.update(-100,100); check(v.effect==null);
        v.accelerated=false; b.update(50,100); check(v.effect==null);
        v.accelerated=true; ValueAnimator.enabled=false; b.update(50,100); check(v.effect==null);
        ValueAnimator.enabled=true; LiteMode.on=false; b.update(50,100); check(v.effect==null);
        LiteMode.on=true; MessagesController.on=false; b.update(50,100); check(v.effect==null);
        MessagesController.on=true; v.shown=false; b.update(50,100); check(v.effect==null);
        v.shown=true; v.density=2; b.update(50,100); check(v.effect.radius==20);
        v.listener.onViewDetachedFromWindow(v); check(v.effect==null);
        b.update(50,100); plugin.disable(); check(v.effect==null);
        java.util.Map<String,String> opts = new java.util.HashMap<>();
        opts.put("style","frosted"); opts.put("radiusDp","12");
        plugin.enable(opts);
        check(PluginTabBlur.frosted());
        b.update(50,100);
        check(v.effect.radius==24 && v.effect.film!=null);
        Object night=v.effect;
        int nightTint=v.effect.film.gradient.colors[3];
        b.update(-50,100); check(v.effect==night);
        b.update(100,200); check(v.effect!=night);
        b.update(0,200); check(v.effect==null);
        org.telegram.ui.ActionBar.Theme.dark=false;
        b.update(50,100); check(v.effect.film.gradient.colors[3]!=nightTint);
        View other=new View(); other.density=v.density;
        PluginTabBlur second=new PluginTabBlur(other);
        for(int p=1;p<100;p++) {
            b.update(-p,100); second.update(100-p,100);
            check(v.effect!=null && v.effect==other.effect);
        }
        b.update(-100,100); second.update(0,100);
        check(v.effect==null && other.effect==null);
        b.update(50,100); second.update(-50,100);
        plugin.disable(); check(v.effect==null && other.effect==null && !PluginTabBlur.frosted());
        android.os.Build.VERSION.SDK_INT=30;
        View legacy=new View(); new PluginTabBlur(legacy).update(50,100);
        check(legacy.listener==null && legacy.writes==0);
        System.out.println("Blur controller: "+checks+" checks passed");
    }
}'''
}
with tempfile.TemporaryDirectory() as td:
    out=Path(td)
    for name,code in stubs.items(): (out/(name+'.java')).write_text(code, encoding='utf-8')
    sources=[src/'messenger/hundredgram'/f for f in ('PluginExtensions.java','TabBlurCurve.java')]
    sources+=[src/'ui/hundredgram'/f for f in ('NativeModule.java','PluginTabBlur.java','FrostedGlass.java')]
    subprocess.run(['javac','-encoding','UTF-8','-d',td,*out.glob('*.java'),*sources],check=True)
    subprocess.run(['java','-cp',td,'BlurProbe'],check=True)

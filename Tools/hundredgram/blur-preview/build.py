"""Build a standalone Android 12+ transition test. No network permission, no Telegram account."""
from pathlib import Path
import tempfile, os, shutil, subprocess as sp, zipfile, secrets, sys
here = Path(__file__).resolve().parent
src = here.parents[2]/'TMessagesProj/src/main'
java = src/'java/org/telegram'
if len(sys.argv) != 3:
    raise SystemExit('Usage: python build.py output.apk transition.100gram')
plugin = Path(sys.argv[2]).resolve()
if plugin.suffix != '.100gram' or not plugin.is_file() or not 0 < plugin.stat().st_size <= 65536:
    raise SystemExit('Choose a .100gram transition document up to 64 KiB')
sdk = Path(os.environ['ANDROID_HOME'])
bt = sdk/'build-tools/36.0.0'
jar = sdk/'platforms/android-36/android.jar'
exe = '.exe' if os.name == 'nt' else ''
def run(*cmd):
    sp.run([str(x) for x in cmd],check=True)
out=Path(sys.argv[1]).resolve()
out.parent.mkdir(parents=True,exist_ok=True)
if out.exists(): raise SystemExit('Choose a fresh APK filename')
with tempfile.TemporaryDirectory() as td:
    tmp=Path(td)
    classes=tmp/'classes'
    classes.mkdir()
    dex=tmp/'dex'
    dex.mkdir()
    # The preview replaces only Telegram-specific host services. Android graphics and
    # storage, document parsing, radius calculation and the renderer are production code.
    adapters={
        'Theme': 'package org.telegram.ui.ActionBar; public class Theme { public static boolean dark=true; public static boolean isCurrentThemeDark(){return dark;} }',
        'BaseFragment': 'package org.telegram.ui.ActionBar; public class BaseFragment {}',
        'LiteMode': 'package org.telegram.messenger; public class LiteMode { public static final int FLAG_CHAT_BLUR=256; public static boolean isEnabled(int flag){return true;} }',
        'MessagesController': '''package org.telegram.messenger; public class MessagesController {
          private static final MessagesController INSTANCE=new MessagesController();
          public static MessagesController getGlobalMainSettings(){return INSTANCE;}
          public boolean getBoolean(String key,boolean fallback){return fallback;} }'''
    }
    for name,code in adapters.items(): (tmp/(name+'.java')).write_text(code)
    sources=[java/'messenger/hundredgram'/(n+'.java') for n in ('PluginStore','PluginDocument','PluginExtensions','TabBlurCurve')]
    sources += [java/'ui/hundredgram'/(n+'.java') for n in ('NativeModule','PluginTabBlur','FrostedGlass')]
    run('javac','--release','11','-encoding','UTF-8','-classpath',jar,'-d',classes,*sources,here/'Preview.java',*tmp.glob('*.java'))
    run('java','-cp',bt/'lib/d8.jar','com.android.tools.r8.D8','--min-api','31','--lib',jar,'--output',dex,*classes.rglob('*.class'))
    run(bt/('aapt2'+exe),'link','-I',jar,'--manifest',here/'AndroidManifest.xml','-o',tmp/'base.apk')
    with zipfile.ZipFile(tmp/'base.apk','a') as z:
        z.write(dex/'classes.dex','classes.dex')
        z.write(plugin, 'assets/transition.100gram')
    run(bt/('zipalign'+exe),'-f','4',tmp/'base.apk',tmp/'aligned.apk')
    os.environ['PREVIEW_PASS']=secrets.token_urlsafe(24)
    run('keytool','-genkeypair','-keystore',tmp/'test.p12','-alias','preview','-storepass:env','PREVIEW_PASS','-keyalg','RSA','-validity','365','-dname','CN=TabBlur Preview')
    run('java','-jar',bt/'lib/apksigner.jar','sign','--v4-signing-enabled','false','--ks',tmp/'test.p12','--ks-pass','env:PREVIEW_PASS','--out',out,tmp/'aligned.apk')
    run('java','-jar',bt/'lib/apksigner.jar','verify','--verbose',out)
    run(bt/('aapt'+exe),'dump','permissions',out)

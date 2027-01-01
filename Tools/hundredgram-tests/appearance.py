"""Exercise the actual preference model without an Android account or device."""
from pathlib import Path
import subprocess
import tempfile

ui = Path(__file__).resolve().parents[2] / "TMessagesProj/src/main/java/org/telegram/ui"
sources = {
    "SharedPreferences": """
package android.content;
public interface SharedPreferences {
    boolean getBoolean(String k, boolean d);
    int getInt(String k, int d);
    String getString(String k, String d);
    Editor edit();
    interface Editor {
        Editor putBoolean(String k, boolean v);
        Editor putInt(String k, int v);
        Editor putString(String k, String v);
        void apply();
    }
}""",
    "AndroidUtilities": """
package org.telegram.messenger;
public class AndroidUtilities {
    public static Object mediumTypeface;
    public static int dp(float v) { return Math.round(v * 2); }
}""",
    "SharedConfig": """
package org.telegram.messenger;
public class SharedConfig { public static boolean useSystemBoldFont, useSystemEmoji; }
""",
    "Probe": """
package org.telegram.ui;
import static org.telegram.ui.HundredAppearance.*;
import android.content.SharedPreferences;
import java.util.HashMap;
public class Probe implements SharedPreferences, SharedPreferences.Editor {
    HashMap<String,Object> data = new HashMap<>();
    public boolean getBoolean(String k, boolean d){return (boolean)data.getOrDefault(k,d);}
    public int getInt(String k, int d){return (int)data.getOrDefault(k,d);}
    public String getString(String k, String d){return (String)data.getOrDefault(k,d);}
    public Editor edit(){return this;}
    public Editor putBoolean(String k, boolean v){data.put(k,v);return this;}
    public Editor putInt(String k, int v){data.put(k,v);return this;}
    public Editor putString(String k, String v){data.put(k,v);return this;}
    public void apply(){}
    public static void main(String[] args) {
        Probe prefs = new Probe();
        load(prefs);
        assert graphite && themes && sticky && !hideAll && messageMenuBlur;
        save("messageMenuBlur",false);
        save("blur",true);
        assert !messageMenuBlur && forceBlur && glass;
        load(new Probe());
        assert messageMenuBlur;
        load(prefs);
        assert !messageMenuBlur;
        save("messageMenuBlur",true);
        assert prefs.getBoolean("hg.messageMenuBlur",false);
        assert round(28,56,false)==56;
        save("avatar",0);
        assert round(28,56,false)==0 && round(28,32,true)==32;
        save("unified",true);
        save("avatar",12);
        assert round(28,32,true)==24 && round(21,42,false)==18;
        save("material",true);
        for (int bit=0;bit<8;bit++) {
            save("mask",1<<bit);
            for (int i=0;i<8;i++) assert md(i)==(i==bit);
        }
        save("material",false);
        assert !md(7) && mask==128;
        assert titleMode==0;
        save("title","Тест");
        assert titleMode==4;
        save("titleMode",2);
        assert titleMode==2;
        save("title","Мои чаты");
        save("useSystemEmoji",true);
        save("graphite",false);
        load(new Probe());
        assert graphite && title.isEmpty();
        load(prefs);
        assert !graphite && title.equals("Мои чаты") && prefs.getBoolean("useSystemEmoji",false);
    }
}"""
}

with tempfile.TemporaryDirectory() as tmp:
    files = []
    for name, body in sources.items():
        path = Path(tmp) / (name + ".java")
        path.write_text(body, encoding="utf-8")
        files.append(str(path))
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", tmp, *files,
                    str(ui / "HundredAppearance.java")], check=True)
    subprocess.run(["java", "-ea", "-cp", tmp, "org.telegram.ui.Probe"], check=True)
print("Appearance model passed")

"""Offline synthetic UI test of the exact production diagnostic method.

Extract only the small private dialog method; the Activity and strings are host shims, not an
Android emulator. No Telegram requests, credentials, or phone input are involved.
"""
from pathlib import Path
import tempfile, subprocess, shutil, xml.etree.ElementTree as ET, json
root=Path(__file__).resolve().parents[3]
src=root/'TMessagesProj/src/main'
activity=(src/'java/org/telegram/ui/LoginActivity.java').read_text(encoding='utf-8')
marker='        private void showSendCodeDiagnostic(Integer code, LoginCodeDiagnostic.Kind kind) {'
start=activity.index(marker)
end=activity.index('        private boolean numberFilled;',start)
method=activity[start:end]
key=('hundred_login_no_error_code','hundred_login_send_code_title','hundred_login_send_code_message')
def resources(locale):
    values={s.get('name'):s.text for s in ET.parse(src/'res'/locale/'hundredgram_login_diagnostic.xml').getroot()}
    return [values[k].replace(r'\n','\n') for k in key]
def literal(name,locale):
    return 'static final String[] '+name+'={""'+''.join(','+json.dumps(v,ensure_ascii=True) for v in resources(locale))+'};\n'
header=r"""
package org.telegram.messenger.hundredgram;
public class DialogHarness {
 static class R { static class string {static final int hundred_login_no_error_code=1, hundred_login_send_code_title=2, hundred_login_send_code_message=3;}}
 static class Activity {boolean finishing, ru; boolean isFinishing(){return finishing;}
   String getString(int id,Object... a){return String.format(java.util.Locale.ROOT,(ru?RU:EN)[id],a);}
 }
 static class ConnectionsManager {
  static ConnectionsManager current=new ConnectionsManager(); int state=3;
  static ConnectionsManager getInstance(int index){return current;}
  int getConnectionState(){return state;}
 }
 int currentAccount=0; Activity activity=new Activity(); Activity getParentActivity(){return activity;}
 String title, message; void needShowAlert(String a,String b){title=a;message=b;}
 static void ck(boolean ok){if(!ok)throw new AssertionError();}
"""
cases=r"""
 public static void main(String[] args) {
    DialogHarness h=new DialogHarness();
    h.showSendCodeDiagnostic(400,LoginCodeDiagnostic.classify(400,"API_ID_PUBLISHED_FLOOD"));
    ck(h.title.equals(EN[2])&&h.message.contains("API_ID_PUBLISHED_FLOOD")&&h.message.contains("400")&&h.message.contains("CONNECTED"));
    h.activity.ru=true; ConnectionsManager.current.state=2;
    h.showSendCodeDiagnostic(-1000,LoginCodeDiagnostic.classify(-1000,null));
    ck(h.title.equals(RU[2])&&h.message.contains("LOCAL_NO_RESULT")&&h.message.contains("-1000")&&h.message.contains("WAITING_FOR_NETWORK"));
    h.showSendCodeDiagnostic(406,LoginCodeDiagnostic.classify(406,"private synthetic +19999999999 token"));
    ck(h.message.contains("RPC_REJECTED_406")&&!h.message.contains("19999999999")&&!h.message.contains("token"));
    h.showSendCodeDiagnostic(null,LoginCodeDiagnostic.Kind.NO_RESPONSE);
    ck(h.message.contains(RU[1])&&h.message.contains("NO_RESPONSE"));
    String previous=h.message; h.activity.finishing=true;
    h.showSendCodeDiagnostic(500,LoginCodeDiagnostic.Kind.OTHER_RPC_ERROR);ck(h.message.equals(previous));
    h.activity=null;
    h.showSendCodeDiagnostic(500,LoginCodeDiagnostic.Kind.OTHER_RPC_ERROR);ck(h.message.equals(previous));
    System.out.println("PASS production dialog method: exact EN/RU resource formatting, allowed status, redaction, unavailable code, destroyed/finishing activity");
 }
}
"""
with tempfile.TemporaryDirectory() as td:
    d=Path(td)
    p=d/'DialogHarness.java'
    p.write_text(header+literal('EN','values')+literal('RU','values-ru')+method+cases,encoding='utf-8')
    javac=['javac'] if shutil.which('javac') else ['java','-m','jdk.compiler/com.sun.tools.javac.Main']
    subprocess.run(javac+['-encoding','UTF-8','-d',str(d),str(src/'java/org/telegram/messenger/hundredgram/LoginCodeDiagnostic.java'),str(p)],check=True)
    subprocess.run(['java','-cp',str(d),'org.telegram.messenger.hundredgram.DialogHarness'],check=True,timeout=10)

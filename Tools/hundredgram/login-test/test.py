"""Offline initial-login diagnostic tests. No Android device, account, network or auth request."""
from pathlib import Path
import tempfile, subprocess, shutil, xml.etree.ElementTree as ET, re
root=Path(__file__).resolve().parents[3]
src=root/'TMessagesProj/src/main'
production=src/'java/org/telegram/messenger/hundredgram/LoginCodeDiagnostic.java'
activity=(src/'java/org/telegram/ui/LoginActivity.java').read_text(encoding='utf-8')
cm=(src/'java/org/telegram/tgnet/ConnectionsManager.java').read_text(encoding='utf-8')
phone=activity.split('public class PhoneView extends SlideView',1)[1]
callback=phone.split('final boolean loginCode = req instanceof TLRPC.TL_auth_sendCode;',1)[1].split('needShowProgress(reqId);',1)[0]
assert 'sendCodeAttempt.isCurrent(attempt)' in callback and callback.index('sendCodeAttempt.isCurrent(attempt)') < callback.index('nextPressed = false;')
assert 'sendCodeAttempt.cancel();' in phone.split('public void onCancelPressed()',1)[1].split('}',1)[0]
assert 'sendCodeAttempt.cancel();' in phone.split('public void onDestroyActivity()',1)[1].split('}',1)[0]
assert 'error == null && !(response instanceof TLRPC.auth_SentCode)' in callback
assert 'LoginCodeDiagnostic.Kind.NO_RESPONSE' in callback and 'LoginCodeDiagnostic.Kind.UNEXPECTED_RESPONSE' in callback
assert 'currentViewNum == VIEW_PHONE_INPUT && !isRequestingFirebaseSms' in callback
assert 'else if (loginCode)' in callback and 'LoginCodeDiagnostic.classify(error.code, error.text)' in callback
assert 'LoginCodeDiagnostic.classify(error.code, null)' in callback and 'showSendCodeDiagnostic(error.code' in callback
assert 'else if (error.code != -1000)' in callback # unchanged for other requests
for branch in ['SESSION_PASSWORD_NEEDED','PHONE_NUMBER_INVALID','PHONE_PASSWORD_FLOOD','PHONE_NUMBER_FLOOD','PHONE_NUMBER_BANNED','PHONE_CODE_EMPTY','PHONE_CODE_INVALID','PHONE_CODE_EXPIRED','FLOOD_WAIT']:
    assert branch in callback and callback.index(branch) < callback.index('showSendCodeDiagnostic(error.code')
assert 'RequestFlagWithoutLogin | ConnectionsManager.RequestFlagTryDifferentDc | ConnectionsManager.RequestFlagEnableUnauthorized' in callback
assert 'errorText != null || (errorCode != 0 && object instanceof TLRPC.TL_auth_sendCode)' in cm
transport=cm.split('private void sendRequestInternal(',1)[1].split('private final ConcurrentHashMap<Integer, RequestCallbacks>',1)[0]
assert 'sensitiveLogin = object instanceof TLRPC.TL_auth_sendCode' in transport
assert 'sensitiveRegistration = object instanceof TLRPC.TL_messages_getInlineBotResults' in transport
assert '.query.startsWith("regdate ")' in transport
assert 'sensitiveRequest = sensitiveLogin || sensitiveRegistration' in transport
assert transport.count('BuildVars.LOGS_ENABLED && !sensitiveRequest') == 3
assert 'BuildVars.LOGS_ENABLED && !sensitiveLogin' not in transport
msg=phone.split('private void showSendCodeDiagnostic(Integer code, LoginCodeDiagnostic.Kind kind)',1)[1].split('private boolean numberFilled;',1)[0]
assert all(x in msg for x in ('kind.name()', 'Integer.toString(code)', 'LoginCodeDiagnostic.connection(', 'needShowAlert'))
assert not any(x in msg for x in ('error.text','phoneField','FileLog.','sendRequest(', 'getSmsHash'))
for state,i in [('Connecting',1),('WaitingForNetwork',2),('Connected',3),('ConnectingToProxy',4),('Updating',5)]:
    assert re.search(r'ConnectionState'+state+r'\s*=\s*'+str(i)+r'\s*;',cm)
for locale in ['values','values-ru']:
    resources={s.get('name'):s.text for s in ET.parse(src/'res'/locale/'hundredgram_login_diagnostic.xml').getroot()}
    assert resources['hundred_login_send_code_title'] and resources['hundred_login_no_error_code']
    assert all(x in resources['hundred_login_send_code_message'] for x in ['auth.sendCode','%1$s','%2$s','%3$s'])

cases=r"""
package org.telegram.messenger.hundredgram;
import static org.telegram.messenger.hundredgram.LoginCodeDiagnostic.*;
public class Cases {
    static int n;
    static void check(boolean yes) { if(!yes) throw new AssertionError("case "+(n+1)); n++; }
    static void k(int code,String input,Kind expect) { check(classify(code,input)==expect); }
    public static void main(String[] args) {
        k(400,"API_ID_INVALID",Kind.API_ID_INVALID);
        k(400,"API_ID_PUBLISHED_FLOOD",Kind.API_ID_PUBLISHED_FLOOD);
        k(400,"APP_VERSION_OUTDATED",Kind.APP_VERSION_OUTDATED);
        k(400,"UPDATE_APP_TO_LOGIN",Kind.UPDATE_APP_TO_LOGIN);
        k(400,"CONNECTION_NOT_INITED",Kind.CONNECTION_NOT_INITED);
        k(400,"CONNECTION_LAYER_INVALID",Kind.CONNECTION_LAYER_INVALID);
        k(500,"AUTH_RESTART",Kind.AUTH_RESTART);
        k(406,"AUTH_KEY_DUPLICATED",Kind.AUTH_KEY_DUPLICATED);
        k(403,"RECAPTCHA_CHECK_FAILED",Kind.RECAPTCHA_CHECK_FAILED);
        k(403,"RECAPTCHA_CHECK_synthetic_action_and_token",Kind.RECAPTCHA_CHECK_REQUIRED);
        k(403,"INTEGRITY_CHECK_CLASSIC_synthetic_token",Kind.INTEGRITY_CHECK_REQUIRED);
        k(403,"INTEGRITY_CHECK_FAILED",Kind.INTEGRITY_CHECK_FAILED);
        k(420,"FLOOD_WAIT_123",Kind.FLOOD_WAIT);
        k(-1000,null,Kind.LOCAL_NO_RESULT);
        k(-1000,"",Kind.LOCAL_NO_RESULT);
        k(-2000,null,Kind.CANCELLED_REQUEST);
        k(-2000,"CANCELLED_REQUEST",Kind.CANCELLED_REQUEST);
        k(406,null,Kind.RPC_REJECTED_406);
        k(406,"unrecognized payload",Kind.RPC_REJECTED_406);
        k(500,null,Kind.OTHER_RPC_ERROR);
        k(400,"",Kind.OTHER_RPC_ERROR);
        k(400,"API_ID_INVALID +19999999999 synthetic token",Kind.OTHER_RPC_ERROR);
        k(403,"synthetic arbitrary user data",Kind.OTHER_RPC_ERROR);
        check(connection(1)==Connection.CONNECTING);
        check(connection(2)==Connection.WAITING_FOR_NETWORK);
        check(connection(3)==Connection.CONNECTED);
        check(connection(4)==Connection.CONNECTING_TO_PROXY);
        check(connection(5)==Connection.UPDATING);
        check(connection(999)==Connection.UNKNOWN);
        Attempt a=new Attempt(); check(!a.isCurrent(0)); long first=a.begin(); check(a.isCurrent(first));
        a.cancel(); check(!a.isCurrent(first)); long second=a.begin(); check(a.isCurrent(second));
        long third=a.begin(); check(!a.isCurrent(second) && a.isCurrent(third));
        a.cancel(); check(!a.isCurrent(third));
        System.out.println("PASS "+n+" synthetic classifications and request-lifetime cases");
    }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    t=Path(tmp)
    f=t/'Cases.java'
    f.write_text(cases,encoding='utf-8')
    javac=['javac'] if shutil.which('javac') else ['java','-m','jdk.compiler/com.sun.tools.javac.Main']
    subprocess.run(javac+['-encoding','UTF-8','-d',str(t),str(production),str(f)],check=True)
    subprocess.run(['java','-cp',str(t),'org.telegram.messenger.hundredgram.Cases'],check=True,timeout=10)
print('PASS initial login callback, preserved handlers, flags, localization and JNI numeric fallback wiring')

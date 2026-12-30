"""Runs the production draft chooser with a headless Android UI adapter (not an emulator)."""
from pathlib import Path
import tempfile, subprocess, shutil, xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[3]
src=root/'TMessagesProj/src/main'
production=src/'java/org/telegram/messenger/hundredgram/DraftPicker.java'
chat=(src/'java/org/telegram/ui/ChatActivity.java').read_text()
assert 'headerItem.lazilyAddSubItem(hundredgram_draft_templates' in chat
block=chat.split('} else if (id == hundredgram_draft_templates || id == hundredgram_tools) {',1)[1].split('} else if (id == view_as_topics)',1)[0]
assert 'DraftPicker.show(' in block and 'DraftPicker.insertAtCursor(editor, text)' in block
assert not any(x in block for x in ('sendMessage','sendRequest','getDialogId','getFieldText','getChatInfo'))
assert all('HundredDraftTitle' in {x.get('name') for x in ET.parse(src/'res'/v/'hundredgram_drafts.xml').getroot()} for v in ['values','values-ru'])
S={
'android/content/Context.java':'package android.content; public class Context { public Context getApplicationContext(){return this;} }',
'android/app/Activity.java':'package android.app; public class Activity extends android.content.Context { public boolean dead; public boolean isFinishing(){return dead;} public boolean isDestroyed(){return dead;} public void runOnUiThread(Runnable r){r.run();} }',
'android/content/DialogInterface.java':'package android.content; public interface DialogInterface { interface OnClickListener {void onClick(DialogInterface d, int index);} }',
'android/app/AlertDialog.java':"""package android.app; import java.util.concurrent.*; import android.content.*; public class AlertDialog {public static final BlockingQueue<Builder> pending=new LinkedBlockingQueue<>(); public static class Builder {public String msg;public int resource;public CharSequence[] labels;public DialogInterface.OnClickListener select,okay;
public Builder(Activity a){} public Builder setTitle(int t){return this;} public Builder setTitle(String t){return this;} public Builder setMessage(int id){resource=id;return this;} public Builder setMessage(String text){msg=text;return this;} public Builder setPositiveButton(int id,DialogInterface.OnClickListener c){okay=c;return this;} public Builder setNegativeButton(int id,DialogInterface.OnClickListener c){return this;} public Builder setItems(CharSequence[] items, DialogInterface.OnClickListener c){labels=items;select=c;return this;} public void show(){pending.add(this);}} }""",
'android/text/Editable.java':"""package android.text; public class Editable {StringBuilder b; public int max=999; public Editable(String s){b=new StringBuilder(s);} public int length(){return b.length();} public void insert(int at,String s){b.insert(at,s.substring(0,Math.min(s.length(),Math.max(0,max-b.length()))));} public String toString(){return b.toString();}}""",
'android/widget/EditText.java':"""package android.widget; public class EditText {android.text.Editable e; int start, end;public EditText(String s,int a,int b){e=new android.text.Editable(s);start=a;end=b;}public android.text.Editable getText(){return e;}public int getSelectionStart(){return start;}public int getSelectionEnd(){return end;}public void setSelection(int p){if(p<0||p>e.length())throw new AssertionError();start=end=p;}}""",
'android/widget/Toast.java':"""package android.widget; import android.content.Context; public class Toast {public static final int LENGTH_SHORT=0;public static final java.util.concurrent.BlockingQueue<Integer> shown=new java.util.concurrent.LinkedBlockingQueue<>(); int id;public static Toast makeText(Context c,int id,int t){Toast toast=new Toast();toast.id=id;return toast;}public void show(){shown.add(id);}}""",
'android/R.java':'package android; public final class R{public static class string{public static final int cancel=1,ok=2;}}',
'org/telegram/messenger/R.java':'package org.telegram.messenger; public final class R{public static class string{public static final int HundredDraftTitle=3,HundredDraftEmpty=4,HundredDraftInsert=5,HundredDraftUnavailable=6;}}',
'org/telegram/messenger/hundredgram/PluginStore.java':"""package org.telegram.messenger.hundredgram; import java.util.*; public class PluginStore {public static volatile List<Card> now=Collections.emptyList(); public PluginStore(android.content.Context c){} public static final class Card{public final String title,text;public Card(String a,String b){title=a;text=b;}}public List<Card> activeSnippets(){return now;}}""",
'org/telegram/messenger/hundredgram/PickerCases.java':"""package org.telegram.messenger.hundredgram; import java.util.*;import java.util.concurrent.*;import android.app.*;import android.widget.*; public class PickerCases {static int checks;static void check(boolean b){if(!b)throw new AssertionError("case "+checks);checks++;}static AlertDialog.Builder take() throws Exception{AlertDialog.Builder b=AlertDialog.pending.poll(2,TimeUnit.SECONDS);check(b!=null);return b;} public static void main(String[] args){try{run();System.out.println(checks+" production draft-picker assertions passed");System.exit(0);}catch(Throwable e){e.printStackTrace();System.exit(1);}}
static void run() throws Exception{
 EditText e=new EditText("AB",1,1);DraftPicker.insertAtCursor(e,"x");check(e.getText().toString().equals("AxB"));check(e.getSelectionEnd()==2);
 e=new EditText("ABCD",3,1);DraftPicker.insertAtCursor(e,"x");check(e.getText().toString().equals("ABCxD"));e=new EditText("AB",-1,-1);DraftPicker.insertAtCursor(e,"C");check(e.getText().toString().equals("ABC"));e.getText().max=4;DraftPicker.insertAtCursor(e,"DEF");check(e.getText().toString().equals("ABCD"));check(e.getSelectionEnd()==4);DraftPicker.insertAtCursor(null,"x");DraftPicker.insertAtCursor(e,null);check(e.getSelectionEnd()==4);
 Activity a=new Activity();boolean[] on={true};BlockingQueue<String> inserts=new LinkedBlockingQueue<>();DraftPicker.Host h=new DraftPicker.Host(){public boolean active(){return on[0];}public void insert(String s){inserts.add(s);}};
 DraftPicker.show(a,h);check(take().resource==4);check(inserts.isEmpty());PluginStore.Card card=new PluginStore.Card("Greeting","test template");PluginStore.now=Collections.singletonList(card);
 DraftPicker.show(a,h);AlertDialog.Builder chooser=take();check(chooser.labels.length==1&&chooser.labels[0].equals("Greeting"));chooser.select.onClick(null,0);AlertDialog.Builder preview=take();check(preview.msg.equals("test template"));check(inserts.isEmpty());PluginStore.now=Collections.emptyList();preview.okay.onClick(null,0);check(Toast.shown.poll(2,TimeUnit.SECONDS)==6);check(inserts.isEmpty());
 PluginStore.now=Collections.singletonList(card);DraftPicker.show(a,h);take().select.onClick(null,0);take().okay.onClick(null,0);check("test template".equals(inserts.poll(2,TimeUnit.SECONDS)));check(inserts.isEmpty());a.dead=true;DraftPicker.show(a,h);check(AlertDialog.pending.isEmpty());a.dead=false;on[0]=false;DraftPicker.show(a,h);check(AlertDialog.pending.isEmpty()); }
}"""
}
with tempfile.TemporaryDirectory() as tmp:
 t=Path(tmp); files=[]
 for p,s in S.items():
  f=t/p;f.parent.mkdir(parents=True,exist_ok=True);f.write_text(s);files.append(str(f))
 javac=['javac'] if shutil.which('javac') else ['java','-m','jdk.compiler/com.sun.tools.javac.Main']
 subprocess.run(javac+['-source','8','-target','8','-d',str(t),str(production),*files],check=True)
 subprocess.run(['java','-cp',str(t),'org.telegram.messenger.hundredgram.PickerCases'],timeout=20,check=True)

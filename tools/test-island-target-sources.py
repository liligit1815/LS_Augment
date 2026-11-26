"""Exercise the phone's reply editor, typed source fields and playback timeline with Android doubles."""
from pathlib import Path
import os
import subprocess
import tempfile

ROOT=Path(__file__).resolve().parents[1]
SRC=ROOT/'android/app/src/main/java/ls/augment/com'
JDK=Path(os.environ.get('JAVA_HOME','C:/Program Files/Android/openjdk/jdk-21.0.8'))/'bin'
ANDROID=ROOT/'audit-output/android-sdk/platforms/android-36/android.jar'

files={
'android.content.Context':'''public class Context { public <T>T getSystemService(Class<T> c){return null;} }''',
'android.app.PendingIntent':'''public class PendingIntent {public int uid=123,count;public boolean immutable,fail;public String pkg="chat";public android.content.Intent fill;
public boolean isImmutable(){return immutable;}public int getCreatorUid(){return uid;}public String getCreatorPackage(){return pkg;}
public void send(android.content.Context c,int code,android.content.Intent i)throws CanceledException{if(fail)throw new CanceledException();count++;fill=i;}
public static class CanceledException extends Exception{}}''',
'android.app.Notification':'''public class Notification{public static final String CATEGORY_MESSAGE="msg",EXTRA_MESSAGES="messages",EXTRA_CONVERSATION_TITLE="conversation",EXTRA_PROGRESS="progress",EXTRA_PROGRESS_MAX="max",EXTRA_PROGRESS_INDETERMINATE="indeterminate",EXTRA_TITLE="title",EXTRA_TITLE_BIG="bigTitle",EXTRA_TEXT="text",EXTRA_BIG_TEXT="bigText",EXTRA_INFO_TEXT="info",EXTRA_SUB_TEXT="sub",EXTRA_TEXT_LINES="lines",EXTRA_TEMPLATE="template",EXTRA_MEDIA_SESSION="session";public static final int FLAG_ONGOING_EVENT=2,FLAG_GROUP_SUMMARY=512;
public String category="msg",shortcut="thread";public android.os.Bundle extras=new android.os.Bundle();public Action[] actions;public int flags;public String getShortcutId(){return shortcut;}public String getChannelId(){return "messages";}
public static class MessagingStyle{public static class Message{public static java.util.List<Message> getMessagesFromBundleArray(android.os.Parcelable[] raw){return java.util.List.of();} public long getTimestamp(){return 0;}}}
public static class Action{public static final int SEMANTIC_ACTION_REPLY=1;public PendingIntent actionIntent=new PendingIntent();public RemoteInput[] inputs={new RemoteInput()};public boolean auth;public int semantics=1;
public int getSemanticAction(){return semantics;}public boolean isAuthenticationRequired(){return auth;}public RemoteInput[] getRemoteInputs(){return inputs;}}
}''',
'android.app.RemoteInput':'''public class RemoteInput{public static final int SOURCE_FREE_FORM_INPUT=0;public boolean free=true;public String key="text";public boolean getAllowFreeFormInput(){return free;}public String getResultKey(){return key;}
public static void addResultsToIntent(RemoteInput[] r,android.content.Intent i,android.os.Bundle b){i.result=b;}public static void setResultsSource(android.content.Intent i,int s){} }''',
'android.content.Intent':'public class Intent { public android.os.Bundle result; }',
'android.os.Bundle':'''public class Bundle extends java.util.HashMap<String,Object>{public android.os.Parcelable[] getParcelableArray(String k){return null;} public CharSequence getCharSequence(String k){return (CharSequence)get(k);}public void putCharSequence(String k,CharSequence v){put(k,v);}public CharSequence[] getCharSequenceArray(String k){return null;}public String getString(String k,String d){return (String)getOrDefault(k,d);}public int getInt(String k){return (int)getOrDefault(k,0);}public Bundle getBundle(String k){return (Bundle)get(k);}}''',
'android.service.notification.StatusBarNotification':'''public class StatusBarNotification{public String pkg="chat",key="one";public int user=0;public long at=System.currentTimeMillis();public android.app.Notification n=new android.app.Notification();
public int getUserId(){return user;}public int getUid(){return user*100000+123;}public String getKey(){return key;} public long getPostTime(){return at;}public String getPackageName(){return pkg;}public android.app.Notification getNotification(){return n;}}''',
'android.provider.Telephony':'public class Telephony{public static class Sms{public static String getDefaultSmsPackage(android.content.Context c){return "sms";}}}',
'android.graphics.Typeface':'public class Typeface{public static final int BOLD=1;public static final Typeface MONOSPACE=new Typeface();}',
'android.graphics.drawable.GradientDrawable':'public class GradientDrawable extends Drawable{public void setColor(int c){}public void setCornerRadius(float r){} public void setAlpha(int a){}public void setColorFilter(android.graphics.ColorFilter f){}public int getOpacity(){return 0;}public void draw(android.graphics.Canvas c){}}',
'android.graphics.drawable.Drawable':'public class Drawable{}',
'android.view.ViewParent':'public interface ViewParent{}',
'android.view.View':'''public class View implements ViewParent{public interface OnLayoutChangeListener{void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob);}public void addOnLayoutChangeListener(OnLayoutChangeListener l){}public void removeOnLayoutChangeListener(OnLayoutChangeListener l){}public void measure(int w,int h){}public int getMeasuredHeight(){return 96;}public static class MeasureSpec{public static final int EXACTLY=1,UNSPECIFIED=0;public static int makeMeasureSpec(int s,int mode){return s;}}public final android.content.Context ctx;public ViewParent parent;int visible;OnClickListener click;public View(android.content.Context c){ctx=c;}public android.content.Context getContext(){return ctx;}public void setVisibility(int v){visible=v;}public int getVisibility(){return visible;}public int getWidth(){return 230;}public int getHeight(){return 48;}public boolean isShown(){return true;}public void setPadding(int a,int b,int c,int d){}public void setBackground(android.graphics.drawable.Drawable d){}public void setEnabled(boolean b){}public ViewParent getParent(){return parent;}public boolean requestFocus(){return true;}public boolean post(Runnable r){r.run();return true;}public boolean postDelayed(Runnable r,long ms){return true;}public boolean removeCallbacks(Runnable r){return true;}public void setOnClickListener(OnClickListener c){click=c;}public boolean performClick(){if(click!=null)click.onClick(this);return click!=null;}
public interface OnClickListener{void onClick(View v);}public interface OnAttachStateChangeListener{void onViewAttachedToWindow(View v);void onViewDetachedFromWindow(View v);}public void addOnAttachStateChangeListener(OnAttachStateChangeListener l){}public static final int GONE=8,VISIBLE=0;}''',
'android.view.ViewGroup':'''public class ViewGroup extends View{public java.util.List<View> children=new java.util.ArrayList<>();public ViewGroup(android.content.Context c){super(c);}public void addView(View v){children.add(v);v.parent=this;}public void addView(View v,LayoutParams p){addView(v);}public static class LayoutParams{public static final int WRAP_CONTENT=-2;public LayoutParams(int w,int h){}}}''',
'android.widget.LinearLayout':'''public class LinearLayout extends android.view.ViewGroup{public static final int VERTICAL=1;public LinearLayout(android.content.Context c){super(c);}public void setOrientation(int n){} public static class LayoutParams extends android.view.ViewGroup.LayoutParams{public LayoutParams(int w,int h){super(w,h);}public LayoutParams(int w,int h,float weight){super(w,h);}}}''',
'android.widget.TextView':'''public class TextView extends android.view.View{public String text="";public TextView(android.content.Context c){super(c);}public void setText(CharSequence v){text=v.toString();}public CharSequence getText(){return text;}public void setTextSize(float v){}public void setTextColor(int c){}public void setTypeface(android.graphics.Typeface t,int s){}public void setMinHeight(int n){}public int length(){return text.length();}public void setMaxLines(int n){}public void setHintTextColor(int c){} public void setHint(CharSequence s){}public void setFilters(android.text.InputFilter[] f){}}''',
'android.widget.EditText':'''public class EditText extends TextView{public EditText(android.content.Context c){super(c);} public void setImeOptions(int n){}public void addTextChangedListener(android.text.TextWatcher w){}public void setSelection(int n){} }''',
'android.text.InputFilter':'public interface InputFilter{public static class LengthFilter implements InputFilter{public LengthFilter(int n){}}}',
'android.widget.Button':'public class Button extends TextView{public Button(android.content.Context c){super(c);}public void setAllCaps(boolean b){}}',
'android.widget.PopupWindow':'''public class PopupWindow{public android.view.View content;OnDismissListener end;public PopupWindow(android.view.View c,int w,int h,boolean focus){content=c;}public void setBackgroundDrawable(android.graphics.drawable.Drawable d){}public boolean isShowing(){return true;}public void update(android.view.View v,int x,int y,int w,int h){}public void setOutsideTouchable(boolean b){}public void setInputMethodMode(int m){}public void setSoftInputMode(int m){}public void showAsDropDown(android.view.View v,int x,int y,int g){}public void setOnDismissListener(OnDismissListener l){end=l;}public void dismiss(){end.onDismiss();}public interface OnDismissListener{void onDismiss();}public static final int INPUT_METHOD_NEEDED=1;}''',
'android.media.MediaMetadata':'''public class MediaMetadata{public java.util.Map<String,String> values=new java.util.LinkedHashMap<>();public java.util.Set<String> keySet(){return values.keySet();}public CharSequence getText(String key){return values.get(key);} }''',
'ls.augment.com.hook.DuoCompactText':'''class DuoCompactText{static String senderOrTitle(android.app.Notification n,String d){return "sender";}static String messageBody(android.app.Notification n){return "";}}''',
'ls.augment.com.hook.Native12IslandStyle':'class Native12IslandStyle{static int dp(android.content.Context c,int v){return v;}static void action(android.widget.Button b){}}',
'ls.augment.com.hook.DynamicIslandHook':'''class DynamicIslandHook{static android.service.notification.StatusBarNotification live;static android.service.notification.StatusBarNotification actionSource(android.service.notification.StatusBarNotification n){return n==live?live:null;}static void editorLayoutChanged(){}static void editorClosed(){}}''',
'ls.augment.com.step.PlayerLyrics':'class PlayerLyrics{static int source(String p){return -1;}}',
'ls.augment.com.step.LyricSources':'class LyricSources{static LyricLookup.Result lookup(int n,String a,String b,long c,String p,String i){return null;}}',
'ls.augment.com.hook.TargetCases':'''import android.app.*;import android.service.notification.*;import android.widget.*;import android.content.Context;import ls.augment.com.*;import ls.augment.com.step.*;
public class TargetCases{
 static int tests;static void check(boolean v,String msg){tests++;if(!v)throw new AssertionError(msg);}
 static Object field(Object target,String n)throws Exception{var f=target.getClass().getDeclaredField(n);f.setAccessible(true);return f.get(target);}
 static Button open(IslandMessageControls controls)throws Exception{return (Button)field(controls,"action");}
 static Button send(IslandMessageControls controls)throws Exception{PopupWindow popup=(PopupWindow)field(controls,"popup");return (Button)((LinearLayout)((LinearLayout)popup.content).children.get(1)).children.get(1);}
 public static void main(String[] a)throws Exception{
  StatusBarNotification n=new StatusBarNotification();Notification.Action reply=new Notification.Action();n.n.actions=new Notification.Action[]{reply};
  check(IslandMessageControls.reply(n)==reply,"one mutable owner action");
  reply.inputs[0].free=false;check(IslandMessageControls.reply(n)==null,"choice only");reply.inputs[0].free=true;
  reply.actionIntent.uid++;check(IslandMessageControls.reply(n)==null,"foreign creator uid");reply.actionIntent.uid--;
  reply.actionIntent.immutable=true;check(IslandMessageControls.reply(n)==null,"immutable token");reply.actionIntent.immutable=false;
  reply.auth=true;check(IslandMessageControls.reply(n)==null,"auth gate");reply.auth=false;
  n.n.actions=new Notification.Action[]{reply,reply};check(IslandMessageControls.reply(n)==null,"ambiguous targets");n.n.actions=new Notification.Action[]{reply};
  Context c=new Context();LinearLayout parent=new LinearLayout(c);IslandMessageControls controls=new IslandMessageControls(parent,new TextView(c),new LinearLayout(c));
  DynamicIslandHook.live=n;controls.bind(n);open(controls).performClick();EditText input=(EditText)field(controls,"input");input.setText("draft");
  check(IslandMessageControls.holds(n)&&IslandMessageControls.inside(parent),"editing owns original card");
  StatusBarNotification peer=new StatusBarNotification();peer.key="two";peer.n.actions=new Notification.Action[]{new Notification.Action()};check(!IslandMessageControls.holds(peer),"peer cannot own edit");
  ((PopupWindow)field(controls,"popup")).dismiss();DynamicIslandHook.live=peer;controls.bind(peer);open(controls).performClick();
  check(((EditText)field(controls,"input")).length()==0,"no peer draft");((PopupWindow)field(controls,"popup")).dismiss();
  DynamicIslandHook.live=n;controls.bind(n);open(controls).performClick();check(((EditText)field(controls,"input")).getText().equals("draft"),"resume original draft");
  reply.actionIntent.fail=true;Button send=send(controls);send.performClick();check(reply.actionIntent.count==0&&IslandMessageControls.holds(n)&&((EditText)field(controls,"input")).length()==5,"failure keeps draft");
  DynamicIslandHook.live=null;reply.actionIntent.fail=false;send.performClick();check(reply.actionIntent.count==0,"revoked source");DynamicIslandHook.live=n;
  send.performClick();send.performClick();check(reply.actionIntent.count==1&&"draft".equals(reply.actionIntent.fill.result.getCharSequence("text")),"single delivery and correct result key");
  check(open(controls).getText().equals("已交给应用"),"submission status");IslandMessageControls.privacyReset();
  check(IslandMessageCode.read(true,"验证码：321987").value.equals("321987"),"labelled SMS");
  check(IslandMessageCode.read(false,"验证码：321987")==null,"other app OTP excluded");
  check(IslandMessageCode.read(false,"取件码 2-39-1234").kind.equals("取件码"),"parcel code");
  check(IslandMessageCode.read(false,"取餐码：A12").value.equals("A12"),"meal code");
  check(IslandMessageCode.read(true,"验证码 1234；取件码 5432")==null,"ambiguous type");
  check(IslandMessageCode.deadline(9000,5000,0,10000)==305000&&IslandMessageCode.deadline(10000,0,5000,10000)==305000,"original receipt and repost");
  check(IslandMessageCode.deadline(20000,0,0,10000)==0,"future receipt");
  android.media.MediaMetadata m=new android.media.MediaMetadata();m.values.put("tlyric","[00:01.00]English\\n[00:02.00]Unmatched");m.values.put("lyrics","[00:01.00]原文\\n[00:03.00]下一句");
  SongLines lines=IslandLyricsSource.session(m);check(lines.current(999)==null&&"原文\\nEnglish".equals(lines.at(1000))&&lines.at(2000).equals(lines.at(1000))&&"下一句".equals(lines.at(3000)),"seek and bilingual timestamps");
  m.values.clear();m.values.put("lyrics","https://invalid.example/song.lrc");check(IslandLyricsSource.session(m).empty(),"URL cannot supply a timed lyric");
  System.out.println("PASS island source and reply editor: "+tests+" checks");
 }}
'''
}

with tempfile.TemporaryDirectory(prefix='duo-target-cards-') as temp:
    dest=Path(temp)
    for name,body in files.items():
        package,cls=name.rsplit('.',1)
        (dest/(cls+'.java')).write_text('package '+package+';\n'+body,encoding='utf-8')
    production=['IslandVisualSpec','SmsVerificationCode','IslandMessageCode','IslandNotificationContent','IslandNotificationProgress','hook/IslandNotificationText','hook/IslandMessageControls','step/SongLines','step/LyricLookup','step/IslandLyricsSource']
    subprocess.run([str(JDK/'javac'),'-encoding','UTF-8','-cp',str(ANDROID),'-d',str(dest),*map(str,dest.glob('*.java')),*[str(SRC/(n+'.java')) for n in production]],check=True)
    subprocess.run([str(JDK/'java'),'-cp',str(dest)+os.pathsep+str(ANDROID),'ls.augment.com.hook.TargetCases'],check=True)

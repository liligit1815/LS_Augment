package ls.augment.regression.island;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.AudioManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.view.WindowManager;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Independent, no-sound event source. Never reads or writes Duo configuration. */
public final class IslandFixtureRunner extends Instrumentation {
    public static final String PACKAGE="ls.augment.regression.island";
    public static final String ACTION=PACKAGE+".COMMAND";
    private static volatile IslandFixtureRunner active;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final JSONArray events=new JSONArray();
    private Bundle arguments;private Context context;private NotificationManager notifications;
    private AudioManager audio;private MediaSession session;private Bitmap cover;private AtomicFile progress;
    private AudioTrack track;private boolean audioPlayback;private int trackNumber=1;private long seekPosition=-1,audioPositionBase,audioFramesBase;
    private static final int SAMPLE_RATE=16000,AUDIO_SECONDS=180;
    private final java.util.List<android.widget.Toast> toasts=new java.util.ArrayList<>();
    private String runId,secret,channel,tag,phase="starting",error="";
    private long started,deadline;private int sequence,playback=PlaybackState.STATE_PAUSED,clicks;
    private volatile boolean finished;private boolean closed,receiverRegistered,released=true,channelCreated;
    private BackgroundActivity background;private ContentActivity content;
    private boolean replyRegistered,notificationsOnly;
    private final BroadcastReceiver replies=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent intent){
            if(!valid(intent)||android.app.RemoteInput.getResultsFromIntent(intent)==null)return;
            int id=intent.getIntExtra("conversation",5);
            if(id!=5&&id!=10)return;
            CharSequence result=android.app.RemoteInput.getResultsFromIntent(intent).getCharSequence("reply");
            if(result==null||result.length()==0)return;
            notifications.cancel(tag,id);phase="replied";event(id==5?"native_reply_received":"peer_reply_received");
        }
    };
    private final BroadcastReceiver commands=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(!ACTION.equals(i.getAction()))return;
            int next=i.getIntExtra("sequence",-1);String command=i.getStringExtra("command");
            int admission=IslandFixtureProtocol.admit(runId,secret,sequence,deadline,closed,i.getStringExtra("runId"),i.getStringExtra("secret"),next,command,SystemClock.elapsedRealtime());
            if(admission==IslandFixtureProtocol.REJECT)return;
            try{if(admission==IslandFixtureProtocol.EXPIRED){cleanup("timeout");return;}
                if(!IslandFixtureProtocol.allowedInMode(notificationsOnly,command)){error="Media commands disabled in notifications-only mode";cleanup("invalid_mode_command");return;}
                if(!notificationsOnly&&audio.isMusicActive()&&!ownAudioPlaying()){error="External audible media became active";cleanup("external_audio");return;}
                sequence=next;execute(command);
            }catch(Throwable failure){error=failure.toString();cleanup("command_error");}
        }
    };
    @Override public void onCreate(Bundle args){super.onCreate(args);arguments=args==null?new Bundle():args;start();}
    @Override public void onStart(){
        Bundle result=new Bundle();int status=0;
        try{
            runId=arguments.getString("runId","");secret=arguments.getString("secret","");
            if(!IslandFixtureProtocol.identity(runId)||!IslandFixtureProtocol.identity(secret))throw new IllegalArgumentException("Invalid run identity");
            context=getTargetContext();started=SystemClock.elapsedRealtime();deadline=started+175000;
            channel="island-"+runId;tag="island-"+runId;
            progress=new AtomicFile(new File(context.getCacheDir(),"island-"+runId+".json"));
            onMain(this::initialize);
            while(!finished&&SystemClock.elapsedRealtime()<deadline+1000)SystemClock.sleep(100);
            if(!finished)onMain(()->cleanup("deadline"));
            result.putString("status",error.isEmpty()?"pass":"fail");result.putString("error",error);
            result.putString("runId",runId);status=error.isEmpty()?-1:0;
        }catch(Throwable failure){error=failure.toString();try{onMain(()->cleanup("runner_error"));}catch(Throwable ignored){}
            result.putString("status","fail");result.putString("error",error);
        }finally{active=null;finish(status,result);}
    }
    private void onMain(Runnable task){final Throwable[] failure={null};runOnMainSync(()->{try{task.run();}catch(Throwable t){failure[0]=t;}});
        if(failure[0]!=null)throw new IllegalStateException(failure[0]);}
    private void initialize(){
        if(!PACKAGE.equals(context.getPackageName()))throw new IllegalStateException("Wrong fixture target");
        notifications=context.getSystemService(NotificationManager.class);audio=context.getSystemService(AudioManager.class);
        if(notifications==null||!notifications.areNotificationsEnabled())throw new IllegalStateException("Fixture notification permission unavailable");
        notificationsOnly=Boolean.parseBoolean(arguments.getString("notificationsOnly","false"));
        audioPlayback=Boolean.parseBoolean(arguments.getString("audioPlayback","false"));
        if(notificationsOnly&&audioPlayback)throw new IllegalArgumentException("Notifications-only mode cannot create audio output");
        if(notificationsOnly&&Boolean.parseBoolean(arguments.getString("mediaNotification","false")))throw new IllegalArgumentException("Notifications-only mode cannot create a media notification");
        if(audio==null||!notificationsOnly&&audio.isMusicActive())throw new IllegalStateException("User audio must be idle before fixture starts");
        KeyguardManager keyguard=context.getSystemService(KeyguardManager.class);
        if(keyguard==null||keyguard.isKeyguardLocked())throw new IllegalStateException("Unlocked foreground required; never unlock user credentials");
        int importance=Integer.parseInt(arguments.getString("importance",Integer.toString(NotificationManager.IMPORTANCE_DEFAULT)));
        if(importance!=NotificationManager.IMPORTANCE_MIN&&importance!=NotificationManager.IMPORTANCE_LOW&&importance!=NotificationManager.IMPORTANCE_DEFAULT&&importance!=NotificationManager.IMPORTANCE_HIGH)throw new IllegalArgumentException("Invalid test importance");
        NotificationChannel nc=new NotificationChannel(channel,"Duo 灵动岛临时事件",importance);
        nc.setSound(null,null);nc.enableVibration(false);nc.enableLights(false);nc.setShowBadge(false);
        notifications.createNotificationChannel(nc);channelCreated=true;
        // Only shell/system with DUMP may drive this private, nonce-scoped test receiver.
        context.registerReceiver(commands,new IntentFilter(ACTION),"android.permission.DUMP",main,Context.RECEIVER_EXPORTED);receiverRegistered=true;
        context.registerReceiver(replies,new IntentFilter(PACKAGE+".REPLY"),Context.RECEIVER_NOT_EXPORTED);replyRegistered=true;
        // Notification coexistence checks never create or control a media session.
        // The default media fixture retains its idle-audio admission requirement.
        if(!notificationsOnly){
        if(audioPlayback){
            // Explicit test mode: actual local PCM playback, every sample is zero. No microphone,
            // network, volume changes or audio focus requests; all transport actions stay in this session.
            byte[] silence=new byte[SAMPLE_RATE*AUDIO_SECONDS*2];
            track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(silence.length)
                    .setTransferMode(AudioTrack.MODE_STATIC).build();
            if(track.write(silence,0,silence.length)!=silence.length)throw new IllegalStateException("Incomplete zero PCM buffer");
        }
        cover=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(cover);canvas.drawColor(0xff007f75);
        Paint p=new Paint(3);p.setColor(Color.WHITE);p.setTextSize(55);canvas.drawText("D",27,68,p);
        session=new MediaSession(context,"DuoIsland-"+runId);released=false;
        session.setCallback(new MediaSession.Callback(){
            @Override public void onPlay(){if(!closed&&!released){playback(PlaybackState.STATE_PLAYING);phase="playing";event("transport_play");}}
            @Override public void onPause(){if(!closed&&!released){playback(PlaybackState.STATE_PAUSED);phase="paused";event("transport_pause");}}
            @Override public void onSkipToNext(){if(!closed&&!released){trackNumber++;metadata();seek(0);event("transport_next");}}
            @Override public void onSkipToPrevious(){if(!closed&&!released){trackNumber=Math.max(1,trackNumber-1);metadata();seek(0);event("transport_previous");}}
            @Override public void onSeekTo(long position){if(!closed&&!released&&audioPlayback){seek(position);event("transport_seek");}}
        },main);
        session.setSessionActivity(sourceIntent("media"));
        if(!Boolean.parseBoolean(arguments.getString("lateMetadata","false")))metadata();
        playback(PlaybackState.STATE_PAUSED);session.setActive(true);
        }
        active=this;
        context.startActivity(new Intent(context,BackgroundActivity.class).putExtra("runId",runId).putExtra("secret",secret).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        phase=notificationsOnly?"notifications-only":"initial-paused";event("ready");
        main.postDelayed(()->cleanup("timeout"),Math.max(1,deadline-SystemClock.elapsedRealtime()));
    }
    private void execute(String command){
        switch(command){
            case "play":requireSession();playback(PlaybackState.STATE_PLAYING);phase="playing";break;
            case "pause":requireSession();playback(PlaybackState.STATE_PAUSED);phase="paused";break;
            case "stop":requireSession();playback(PlaybackState.STATE_STOPPED);phase="stopped";break;
            case "release":releaseAudio();if(session!=null){session.setActive(false);session.release();session=null;}notifications.cancel(tag,3);released=true;phase="released";break;
            case "metadata":requireSession();metadata();phase="metadata";break;
            case "notice-expiry":requireReleased();post(1,"EXPIRY");phase="notice-expiry";break;
            case "notice-click":requireReleased();post(2,"CLICK");phase="notice-click";break;
            case "notice-reply":requireReleased();postReply(5);phase=command;break;
            case "notice-reply-peer":requireReleased();postReply(10);phase=command;break;
            case "published-start":case "published-update":postPublished("published-update".equals(command));phase=command;break;
            case "published-end":notifications.cancel(tag,11);phase=command;break;
            case "notice-remove":notifications.cancel(tag,1);notifications.cancel(tag,2);notifications.cancel(tag,5);notifications.cancel(tag,6);notifications.cancel(tag,10);phase="notice-removed";break;
            case "notice-short":requireReleased();postMessage(false);phase=command;break;
            case "notice-long":requireReleased();postMessage(true);phase=command;break;
            case "call-incoming":requireReleased();postCall(false);phase=command;break;
            case "call-active":requireReleased();postCall(true);phase=command;break;
            case "call-end":notifications.cancel(tag,7);phase=command;break;
            case "order-start":requireReleased();postOrder(false);phase=command;break;
            case "order-update":requireReleased();postOrder(true);phase=command;break;
            case "order-end":notifications.cancel(tag,8);phase=command;break;
            case "layout-progress":requireReleased();postLayout(0);phase=command;break;
            case "layout-update":requireReleased();postLayout(1);phase=command;break;
            case "layout-unknown":requireReleased();postLayout(2);phase=command;break;
            case "layout-clear":requireReleased();postLayout(3);phase=command;break;
            case "layout-fractional":requireReleased();postLayout(4);phase=command;break;
            case "download":requireReleased();postDownload(35);phase="download";break;
            case "download-update":requireReleased();postDownload(78);phase="download-update";break;
            case "download-remove":notifications.cancel(tag,4);phase="download-removed";break;
            case "ongoing-start":postOngoing(0);phase=command;break;
            case "ongoing-update":postOngoing(1);phase=command;break;
            case "ongoing-static":postOngoing(2);phase=command;break;
            case "ongoing-remove":notifications.cancel(tag,9);phase=command;break;
            case "toast-show":postToast("DuoToast 原始文字与长段落验证，展开后保留完整内容：这是标准系统文字提示，不含业务按钮。");phase=command;break;
            case "toast-update":postToast("DuoToast 更新内容：同一应用新提示，原始文字完整保留。");phase=command;break;
            case "toast-filter":postToast("DuoToast FILTER 此条用于关键词过滤验证。");phase=command;break;
            case "toast-repeat":postToast("DuoToast 更新内容：同一应用新提示，原始文字完整保留。");phase=command;break;
            case "toast-cancel":for(android.widget.Toast toast:toasts)toast.cancel();toasts.clear();phase=command;break;
            case "finish":cleanup("command_finish");return;
            case "observe":break;
            default:throw new IllegalArgumentException("Unknown command");
        }
        event(command);
    }
    private void requireSession(){if(session==null||released)throw new IllegalStateException("Session released");}
    private void requireReleased(){if(!released)throw new IllegalStateException("Notification proof requires released fixture media");}
    private boolean ownAudioPlaying(){return track!=null&&track.getPlayState()==AudioTrack.PLAYSTATE_PLAYING;}
    // AudioTrack's getter counts rendered frames, whereas its setter selects an offset within
    // the static buffer. Keep their bases separate when a successful native seek occurs.
    private long audioPosition(){return track==null?0:Math.min(AUDIO_SECONDS*1000L,audioPositionBase+
            Math.max(0,Integer.toUnsignedLong(track.getPlaybackHeadPosition())-audioFramesBase)*1000/SAMPLE_RATE);}
    private void releaseAudio(){if(track!=null){track.release();track=null;}}
    private String mediaTitle(){
        if(!audioPlayback)return "DuoIsland "+runId;
        boolean peerLyrics=PACKAGE.endsWith(".peer") && Boolean.parseBoolean(arguments.getString("lyricInfo","false"));
        return (peerLyrics?"Duo 第二播放器 · 第 ":"Duo 音频验证 · 第 ")+trackNumber+" 段";
    }
    private void metadata(){MediaMetadata.Builder builder=new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_MEDIA_ID,runId+"-"+trackNumber)
            .putString(MediaMetadata.METADATA_KEY_TITLE,mediaTitle()).putString(MediaMetadata.METADATA_KEY_ARTIST,audioPlayback?"本机零采样音频":"自有无声测试事件")
            .putString(MediaMetadata.METADATA_KEY_ALBUM,"Duo 本机媒体验证")
            .putString("lyrics",trackNumber%2==1?"[00:01.00]第一句\n[00:04.00]第二句\n[00:04.00]Second line":"")
            .putLong(MediaMetadata.METADATA_KEY_DURATION,audioPlayback?AUDIO_SECONDS*1000L:0).putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART,cover);
        if (Boolean.parseBoolean(arguments.getString("lyricInfo","false")) && trackNumber%2==1) {
            StringBuilder words=new StringBuilder(), roma=new StringBuilder();
            for(int s=0;s<180;s+=4){
                String first=String.format(java.util.Locale.ROOT,"%02d:%02d.00",s/60,s%60);
                String mid=String.format(java.util.Locale.ROOT,"%02d:%02d.00",(s+2)/60,(s+2)%60);
                String end=String.format(java.util.Locale.ROOT,"%02d:%02d.00",(s+4)/60,(s+4)%60);
                words.append('[').append(first).append("]<").append(first).append(PACKAGE.endsWith(".peer")?">星河越过云层<":">晨光沿着山坡<")
                        .append(mid).append(">走向远方第").append(s/4+1).append("句<").append(end).append(">\n");
                roma.append('[').append(first).append(PACKAGE.endsWith(".peer")?"]xing he ":"]chen guang ").append(s/4+1).append('\n');
            }
            try {builder.putString("lyricInfo",new JSONObject().put("songId",runId+"-"+trackNumber)
                    .put("songName",mediaTitle()).put("rawLyric",words.toString()).put("roma",roma.toString()).toString());}
            catch(org.json.JSONException malformed){throw new IllegalStateException(malformed);}
        }
        session.setMetadata(builder.build());}
    private void seek(long requested){
        if(track!=null){boolean playing=ownAudioPlaying();if(playing)track.pause();
            long position=Math.max(0,Math.min(AUDIO_SECONDS*1000L-1,requested));
            if(track.setPlaybackHeadPosition((int)(position*SAMPLE_RATE/1000))!=AudioTrack.SUCCESS)throw new IllegalStateException("PCM seek rejected");
            seekPosition=position;audioPositionBase=position;audioFramesBase=Integer.toUnsignedLong(track.getPlaybackHeadPosition());if(playing)track.play();
        }playback(playback);
    }
    private void playback(int state){
        if(track!=null){if(state==PlaybackState.STATE_PLAYING)track.play();else if(state==PlaybackState.STATE_STOPPED){track.stop();track.reloadStaticData();audioPositionBase=audioFramesBase=0;}else track.pause();}
        playback=state;session.setPlaybackState(new PlaybackState.Builder().setActions(
            PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    |(audioPlayback?PlaybackState.ACTION_SEEK_TO:0))
            .setState(state,audioPosition(),state==PlaybackState.STATE_PLAYING?1:0,SystemClock.elapsedRealtime()).build());
        // Opt-in real MediaStyle payload: SystemUI requires a notification matching the token
        // before the OEM media card can consume a third-party session. PCM output is separately opt-in.
        if(Boolean.parseBoolean(arguments.getString("mediaNotification","false")))notifications.notify(tag,3,new Notification.Builder(context,channel)
                .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(mediaTitle())
                .setContentText(audioPlayback?"本机零采样音频":"自有无声测试事件").setLargeIcon(cover).setContentIntent(sourceIntent("media"))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()))
                .setOngoing(state==PlaybackState.STATE_PLAYING).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setTimeoutAfter(IslandFixtureProtocol.notificationTimeout(deadline,SystemClock.elapsedRealtime())).build());}
    private PendingIntent sourceIntent(String kind){
        Intent i=new Intent(context,ContentActivity.class).setData(Uri.parse("duo-island://"+runId+"/"+kind))
                .putExtra("runId",runId).putExtra("secret",secret).putExtra("kind",kind).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(context,kind.hashCode(),i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    }
    private void post(int id,String kind){notifications.notify(tag,id,new Notification.Builder(context,channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("DuoIsland "+runId+" "+kind)
            .setContentText("自有普通通知：到期只收起灵动岛，不撤回此通知。")
            .setContentIntent(sourceIntent(kind)).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setAutoCancel(false).setTimeoutAfter(IslandFixtureProtocol.notificationTimeout(deadline,SystemClock.elapsedRealtime())).build());}
    private void postDownload(int percent){notifications.notify(tag,4,new Notification.Builder(context,channel)
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Duo 验证文件.zip")
            .setContentText("临时下载进度验证 · 不下载实际文件").setProgress(100,percent,false)
            .setStyle(new Notification.InboxStyle().addLine("验证条目甲.zip").addLine("验证条目乙.zip"))
            .setContentIntent(sourceIntent("download")).setOngoing(true).setOnlyAlertOnce(true)
            .setTimeoutAfter(IslandFixtureProtocol.notificationTimeout(deadline,SystemClock.elapsedRealtime())).build());}
    private Notification.Builder controlled(int icon,String title,String text,String kind){
        return new Notification.Builder(context,channel).setSmallIcon(icon).setContentTitle(title).setContentText(text)
                .setContentIntent(sourceIntent(kind)).setVisibility(Notification.VISIBILITY_PUBLIC)
                .setTimeoutAfter(IslandFixtureProtocol.notificationTimeout(deadline,SystemClock.elapsedRealtime()));
    }
    private void postOngoing(int step){
        String text=step==2?"服务运行中 · 自有测试状态":step==0?"↑ 2 KiB/s  ↓ 1.5 MiB/s":"↑ 0 Bytes/s  ↓ 0 Bytes/s";
        Notification.Builder b=controlled(android.R.drawable.stat_sys_upload,"持续状态验证",text,"ongoing")
                .setOngoing(true).setOnlyAlertOnce(true);
        if(step!=2)b.setSubText(step==0?"↑ 10 MiB  ↓ 2 GiB":"↑ 11 MiB  ↓ 3 GiB");
        notifications.notify(tag,9,b.build());
    }
    private void postMessage(boolean longText){
        String body=longText?"在送货，稍等。我会先把这批货送到仓库，再联系你确认收货地址，请留意后续消息。":"收到";
        notifications.notify(tag,6,controlled(android.R.drawable.ic_dialog_email,longText?"没烦恼":"消息",body,"message")
                .setStyle(new Notification.BigTextStyle().bigText(body)).build());
    }
    // Controlled notification presentations, never a Telecom call or a merchant order.
    private void postCall(boolean activeCall){
        Notification.Builder b=controlled(android.R.drawable.sym_action_call,"模拟通话 · 测试联系人",
                activeCall?"通话中 · 00:15（可控事件）":"来电等待接听（可控事件）","call-open").setCategory(Notification.CATEGORY_CALL);
        if(!activeCall)b.addAction(new Notification.Action.Builder(null,"模拟接听",sourceIntent("call-answer")).build());
        b.addAction(new Notification.Action.Builder(null,activeCall?"模拟挂断":"模拟拒接",sourceIntent("call-end")).build());
        notifications.notify(tag,7,b.build());
    }
    private void postOrder(boolean arriving){
        notifications.notify(tag,8,controlled(android.R.drawable.ic_menu_send,"模拟订单 · 配送中",
                arriving?"骑手即将到达 · 距离 200 米":"预计 12 分钟送达 · 骑手正在配送","order-open")
                .addAction(new Notification.Action.Builder(null,"查看模拟订单",sourceIntent("order-open")).build())
                .addAction(new Notification.Action.Builder(null,"模拟完成",sourceIntent("order-end")).build()).build());
    }
    private void postReply(int conversation){
        Intent reply=new Intent(PACKAGE+".REPLY").setPackage(PACKAGE).setData(Uri.parse("duo-island://"+runId+"/reply/"+conversation))
                .putExtra("runId",runId).putExtra("secret",secret);
        reply.putExtra("conversation",conversation);
        PendingIntent action=PendingIntent.getBroadcast(context,conversation,reply,PendingIntent.FLAG_MUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        notifications.notify(tag,conversation,new Notification.Builder(context,channel).setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("DuoIsland 快捷回复").setCategory(Notification.CATEGORY_MESSAGE)
                .setShortcutId("fixture-thread-"+conversation)
                .setStyle(new Notification.MessagingStyle(new android.app.Person.Builder().setName("测试用户").build())
                        .addMessage("自有回复验证，仅在临时验证应用内接收。",System.currentTimeMillis(),
                                new android.app.Person.Builder().setName(conversation==5?"会话甲":"会话乙").build()))
                .setContentIntent(sourceIntent("reply")).setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(new Notification.Action.Builder(null,"回复",action).setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).addRemoteInput(new android.app.RemoteInput.Builder("reply").setLabel("测试回复").build()).build())
                .setTimeoutAfter(IslandFixtureProtocol.notificationTimeout(deadline,SystemClock.elapsedRealtime())).build());
    }
    private void postPublished(boolean arriving){
        Bundle activity=new Bundle();activity.putInt("version",1);activity.putString("template","delivery");
        activity.putString("stage",arriving?"即将送达":"配送中");activity.putString("eta",arriving?"2 分钟":"12 分钟");
        Bundle extras=new Bundle();extras.putBundle("ls.augment.island.ACTIVITY",activity);
        notifications.notify(tag,11,controlled(android.R.drawable.ic_menu_send,"自有配送任务","同一来源更新","published-open")
                .setOngoing(true).setOnlyAlertOnce(true).addExtras(extras)
                .addAction(new Notification.Action.Builder(null,"完成任务",sourceIntent("published-done")).build()).build());
    }
    private void postLayout(int step){
        if(cover==null){
            cover=Bitmap.createBitmap(144,72,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(cover);canvas.drawColor(0xff007f75);
            Paint paint=new Paint(3);paint.setColor(Color.WHITE);paint.setTextSize(38);canvas.drawText("Duo",30,50,paint);
        }
        String text="这是来源完整正文，用于核对图文与分行排列。进度只来自此通知提供的数值，两个按钮继续操作同一自有任务。";
        Notification.Builder b=controlled(android.R.drawable.ic_menu_send,"任务进度验证",text,"order-open")
                .setLargeIcon(cover).setStyle(new Notification.BigTextStyle().bigText(text))
                .setOngoing(Boolean.parseBoolean(arguments.getString("layoutOngoing","false"))).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null,"查看模拟任务",sourceIntent("order-open")).build())
                .addAction(new Notification.Action.Builder(null,"模拟完成",sourceIntent("order-end")).build());
        if(step<3)b.setProgress(100,step==1?75:25,step==2);
        if(step==4)b.setProgress(1000,259,false);
        notifications.notify(tag,8,b.build());
    }
    private boolean valid(Intent i){return runId!=null&&runId.equals(i.getStringExtra("runId"))&&secret.equals(i.getStringExtra("secret"))&&!closed;}
    private void sourceOpened(ContentActivity activity){
        if(!valid(activity.getIntent())){activity.finish();return;}
        content=activity;clicks++;String kind=activity.getIntent().getStringExtra("kind");
        if("call-answer".equals(kind)){postCall(true);phase="call-active";}
        if("call-end".equals(kind)){notifications.cancel(tag,7);phase="call-end";}
        if("published-done".equals(kind)){notifications.cancel(tag,11);phase="published-end";}
        if("order-end".equals(kind)){notifications.cancel(tag,8);phase="order-end";}
        event("content_opened");
    }
    private void postToast(String text){
        if(toasts.size()>=12)throw new IllegalStateException("Toast fixture bound reached");
        android.widget.Toast toast=android.widget.Toast.makeText(context,text,android.widget.Toast.LENGTH_LONG);
        toast.addCallback(new android.widget.Toast.Callback(){
            @Override public void onToastShown(){if(!closed)event("toast_shown");}
            @Override public void onToastHidden(){if(!closed)event("toast_hidden");}
        });toasts.add(toast);toast.show();
    }
    private void event(String name){
        try{events.put(new JSONObject().put("event",name).put("sequence",sequence).put("atElapsed",SystemClock.elapsedRealtime()).put("phase",phase));persist();}
        catch(Exception e){error="Evidence write failed: "+e;}
    }
    private void persist()throws Exception{
        if(progress==null)return;JSONArray ids=new JSONArray();
        if(notifications!=null)for(android.service.notification.StatusBarNotification n:notifications.getActiveNotifications())if(tag.equals(n.getTag()))ids.put(n.getId());
        JSONObject report=new JSONObject().put("schema",1).put("fixtureRevision","island-lifecycle-r8-layout").put("package",PACKAGE)
                .put("runId",runId).put("pid",android.os.Process.myPid()).put("startedElapsed",started).put("deadlineElapsed",deadline)
                .put("observedElapsed",SystemClock.elapsedRealtime()).put("phase",phase).put("sequence",sequence)
                .put("playbackState",playback).put("sessionReleased",released).put("sessionToken",session==null?JSONObject.NULL:session.getSessionToken().toString())
                .put("channel",channel).put("notificationTag",tag).put("ownNotificationIds",ids).put("contentCallbacks",clicks)
                .put("contentKind",content==null?JSONObject.NULL:content.getIntent().getStringExtra("kind"))
                .put("receiverRegistered",receiverRegistered).put("channelPresent",notifications!=null&&channel!=null&&notifications.getNotificationChannel(channel)!=null)
                .put("activitiesFinishing",(background==null||background.isFinishing())&&(content==null||content.isFinishing()))
                .put("closed",closed).put("error",error).put("audioOutput",ownAudioPlaying()).put("audioFocusRequested",false)
                .put("audioPlayback",audioPlayback).put("audioTrackReleased",track==null).put("trackNumber",trackNumber).put("seekPosition",seekPosition)
                .put("audioPositionMs",track==null?JSONObject.NULL:audioPosition()).put("audioFramesPlayed",track==null?JSONObject.NULL:Integer.toUnsignedLong(track.getPlaybackHeadPosition()))
                .put("musicActive",audio!=null&&audio.isMusicActive()).put("notificationsOnly",notificationsOnly).put("events",events);
        FileOutputStream stream=null;try{stream=progress.startWrite();stream.write(report.toString().getBytes(StandardCharsets.UTF_8));progress.finishWrite(stream);}
        catch(Throwable failure){progress.failWrite(stream);throw failure;}
    }
    private void cleanup(String reason){
        if(closed)return;closed=true;phase="closed";
        try{releaseAudio();}catch(Throwable t){error+=";audio:"+t;}
        for(android.widget.Toast toast:toasts)toast.cancel();toasts.clear();
        try{if(session!=null){session.setActive(false);session.release();session=null;}released=true;}catch(Throwable t){error+=";release:"+t;}
        try{if(notifications!=null&&tag!=null){for(int id=1;id<=11;id++)notifications.cancel(tag,id);if(channelCreated)notifications.deleteNotificationChannel(channel);}}catch(Throwable t){error+=";notifications:"+t;}
        try{if(receiverRegistered){context.unregisterReceiver(commands);receiverRegistered=false;}}catch(Throwable t){error+=";receiver:"+t;}
        try{if(replyRegistered){context.unregisterReceiver(replies);replyRegistered=false;}}catch(Throwable t){error+=";reply_receiver:"+t;}
        if(background!=null)background.finish();if(content!=null)content.finish();if(cover!=null){cover.recycle();cover=null;}
        event(reason);finished=true;
    }
    public static final class BackgroundActivity extends Activity {
        @Override public void onCreate(Bundle state){super.onCreate(state);IslandFixtureRunner r=active;
            if(r==null||!r.valid(getIntent())){finish();return;}r.background=this;
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            TextView v=new TextView(this);v.setTextSize(20);v.setTextColor(Color.DKGRAY);v.setBackgroundColor(0xffeeeeee);v.setPadding(24,160,24,24);
            v.setText("Duo 灵动岛事件验证\n"+r.runId+"\n\n无声媒体与自有通知；最长175秒后自动结束。");setContentView(v);}
    }
    public static final class ContentActivity extends Activity {
        @Override public void onCreate(Bundle state){super.onCreate(state);IslandFixtureRunner r=active;
            if(r==null||!r.valid(getIntent())){finish();return;}r.sourceOpened(this);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            TextView v=new TextView(this);v.setTextSize(20);v.setTextColor(Color.DKGRAY);v.setBackgroundColor(Color.WHITE);v.setPadding(24,160,24,24);
            v.setText("Duo 已打开自有来源\n"+r.runId+"\n"+getIntent().getStringExtra("kind"));setContentView(v);}
    }
}

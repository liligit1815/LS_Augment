package ls.augment.com.hook;

import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.concurrent.TimeUnit;
import ls.augment.com.step.LyricLookup;
import org.json.JSONObject;

public final class IslandLyricBindingCases {
    private static int checks;
    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        checks++;
    }
    public static class Panel extends FrameLayout {
        public boolean reflow = true;
        public LinearLayout mDisplayContainer = new LinearLayout(null);
        public MediaController mMediaController;
    }
    public static class Card extends FrameLayout { public Panel getPanelIsland; }
    public static class Ordinary extends Panel {
        public TextView mDisplayTitle = new TextView(null), mDisplayText = new TextView(null);
        public FrameLayout progress = new FrameLayout();
        public SeekBar mMediaProgress = new SeekBar();
        Ordinary() {
            reflow = false;
            addView(mDisplayContainer, new FrameLayout.LayoutParams(-2,-2));
            mDisplayContainer.addView(mDisplayTitle, null);
            mDisplayContainer.addView(mDisplayText, null);
            addView(progress, null);
            progress.addView(mMediaProgress, null);
            layout(0,0,336,169);
            mDisplayContainer.layout(70,29,250,69);
            progress.layout(0,65,336,110);
            mMediaProgress.layout(0,4,336,28);
        }
    }

    private static void ordinaryBinding(IslandMediaLyrics binding, Card card, MediaController player) {
        class Inherited extends Ordinary {}
        Ordinary panel = new Inherited();
        player.data.put("album","sample album");
        FeatureSettings.scroll = FeatureSettings.secondary = FeatureSettings.highlight = true;
        FeatureSettings.info = false;
        FeatureSettings.choice = 4;
        binding.bind(null,card,panel,player,11);
        IslandLyricPanel rows=(IslandLyricPanel)panel.children.get(2);
        IslandLyricLabel small=(IslandLyricLabel)card.children.get(0);
        IslandLyricLabel large=(IslandLyricLabel)rows.children.get(1);
        check(rows.mode==IslandLyricPanel.Mode.ORDINARY && panel.mDisplayContainer.children.size()==2,
                "no injected header rows on fixed native panel");
        check(rows.children.size()==2 && rows.children.get(0).getVisibility()==View.GONE
                && large.getMaxLines()==1 && large.getText().toString().equals("first"),
                "one cue replaces extra album and supplementary rows");
        check(small.getVisibility()==View.VISIBLE && rows.getAlpha()==0,"collapsed before measure");
        rows.onVisibilityAggregated(true);
        check(small.getVisibility()==View.INVISIBLE,"opening hides compact before first frame");
        rows.layout(70,0,297,20);
        check(rows.getAlpha()==1 && panel.mDisplayContainer.getY()>=2
                && rows.getY()>=panel.mDisplayContainer.getY()+panel.mDisplayContainer.getHeight()+2
                && rows.getY()+rows.getHeight()<=panel.progress.getY()+panel.mMediaProgress.getY()-2,
                "measured boundaries protect both header and seek touch area");
        player.cb.onPlaybackStateChanged(new PlaybackState(2,3000,100,1));
        check(large.getText().toString().equals("following") && small.getVisibility()==View.INVISIBLE,
                "cue change cannot re-show compact in expanded panel");
        rows.onVisibilityAggregated(false);
        check(small.getVisibility()==View.VISIBLE && text(card).equals("following"),"closing restores current cue");
        rows.onVisibilityAggregated(true);
        rows.layout(70,0,297,42);
        check(rows.getAlpha()==0 && panel.mDisplayContainer.getTranslationY()==0
                && small.getVisibility()==View.INVISIBLE,"large font keeps original controls usable");
        rows.layout(70,0,297,20);
        check(rows.getAlpha()==1,"restores single safe row after resize");
        panel.progress.layout(0,35,336,80);
        check(rows.getAlpha()==0 && panel.mDisplayContainer.getTranslationY()==0,"seek movement rechecked");
        panel.progress.layout(0,65,336,110);
        check(rows.getAlpha()==1 && panel.mDisplayContainer.getTranslationY()<0,"normal geometry restored");
        panel.attachments.get(0).onViewDetachedFromWindow(panel);
        check(small.getVisibility()==View.VISIBLE,"detach restores compact on interrupted close");
        binding.clear();
        check(panel.children.size()==2 && panel.mDisplayContainer.getTranslationY()==0 && card.children.isEmpty()
                && panel.progress.bounds.isEmpty() && panel.mMediaProgress.bounds.isEmpty()
                && panel.mDisplayContainer.bounds.isEmpty() && ((View)rows).bounds.isEmpty()
                && panel.attachments.isEmpty() && card.attachments.isEmpty(),"release positions and listeners");
        panel.mMediaProgress=null;
        panel.shown=true;
        binding.bind(null,card,panel,player,11);
        IslandLyricPanel watch=(IslandLyricPanel)panel.children.get(2);
        check(watch.mode==IslandLyricPanel.Mode.COMPACT_ONLY && watch.children.isEmpty()
                && card.children.get(0).getVisibility()==View.INVISIBLE,"missing seek keeps expanded native");
        rows.onVisibilityAggregated(false);
        check(card.children.get(0).getVisibility()==View.INVISIBLE,"released panel cannot affect new binding");
        watch.onVisibilityAggregated(false);
        check(card.children.get(0).getVisibility()==View.VISIBLE,"missing seek retains compact support");
        binding.clear();
        Ordinary direct = new Ordinary();
        direct.progress.removeView(direct.mMediaProgress);
        direct.removeView(direct.progress);
        direct.addView(direct.mMediaProgress, null);
        direct.mMediaProgress.layout(0,69,336,93);
        binding.bind(null,card,direct,player,11);
        IslandLyricPanel directRows=(IslandLyricPanel)direct.children.get(2);
        directRows.layout(70,0,297,20);
        check(directRows.getAlpha()==1 && directRows.getY()+directRows.getHeight()<=67,
                "direct seek uses panel coordinates");
        direct.mDisplayContainer.setTranslationY(8);
        directRows.layout(70,0,297,24);
        check(directRows.getAlpha()==0 && direct.mDisplayContainer.getTranslationY()==8,
                "unowned native motion takes precedence");
        binding.clear();
        check(direct.bounds.isEmpty() && direct.mDisplayContainer.getTranslationY()==8,
                "clear preserves foreign transforms");
    }

    private static Runnable result() throws Exception {
        Runnable callback = Handler.ready.poll(4, TimeUnit.SECONDS);
        if (callback == null) throw new AssertionError("worker result timed out");
        return callback;
    }

    private static MediaController session(String id) {
        MediaController c = new MediaController();
        c.data.put("id", id);
        c.data.put("name", "Track " + id);
        c.data.put("artist", "Artist");
        c.state = new PlaybackState(3, 1000, 100, 1);
        return c;
    }
    private static String text(FrameLayout parent) {
        return ((TextView) parent.children.get(0)).getText().toString();
    }

    public static void main(String[] args) throws Exception {
        String raw = new JSONObject().put("rawLyric", "[00:01]<00:01>天<00:01.50>空<00:02>\n[00:04]第二行")
                .put("translation", "[00:01]Sky\n[00:03]orphan").put("roma", "[00:01]sora").toString();
        IslandLyricTimeline t = IslandLyricInfo.parse(raw, "", "", "");
        var first = t.at(1000);
        check(t.at(999) == null && t.nextBoundary(999) == 1000, "first boundary");
        check(first.text().equals("天空") && first.translation().equals("Sky") && first.romanization().equals("sora"), "aligned lanes");
        check(first.words().size() == 2 && first.words().get(1).textStart() == 1 && first.words().get(1).endMs() == 2000, "real word timestamps");
        check(t.nextBoundary(1200) == 2000 && t.at(2000) == null && t.at(3000) == null, "explicit end and orphan");
        check(t.at(4000).words().isEmpty() && t.nextBoundary(4000) == -1, "no fake timing or final tick");
        var offsetCue = IslandLyricInfo.parse(new JSONObject().put("rawLyric",
                "[offset:+100]\n[00:01]<00:01>字<00:02>").toString(),"","","").at(1100);
        check(offsetCue.startMs()==1100 && offsetCue.wordAt(1150).endMs()==2100,"ELRC offset applied to line and word");
        String badOrder = new JSONObject().put("rawLyric", "[00:01]<00:02>a<00:01>b").toString();
        check(IslandLyricInfo.parse(badOrder,"","","").at(1000).words().isEmpty(), "invalid word order degrades");
        String plain = new JSONObject().put("lyric", "[offset:100]\n[00:01][00:02]row").put("songName","correct").toString();
        check(IslandLyricInfo.parse(plain,"correct","","").at(2100).startMs() == 2100, "legacy offset and repeat");
        for (String invalid : new String[]{"oops",raw+"z"," ".repeat(120001),"{\"a\":"+"[".repeat(100)+"0"+"]".repeat(100)+"}",plain})
            check(IslandLyricInfo.parse(invalid,"different","","").isEmpty(), "invalid payload or track");
        String identified = new JSONObject(raw).put("songId",123).put("songMid","ABC").toString();
        check(!IslandLyricInfo.parse(identified,"","","123").isEmpty() && !IslandLyricInfo.parse(identified,"","","ABC").isEmpty()
                && IslandLyricInfo.parse(identified,"","","other").isEmpty(),"reject late payload with conflicting declared track ID");
        IslandLyricClock twice = new IslandLyricClock(1000,100,2,true);
        check(twice.positionAt(350,10000)==1500 && twice.delayUntil(1500,2000,10000)==250, "2x media clock");
        check(twice.positionAt(20000,10000)==10000 && twice.delayUntil(1000,20000,10000)<0, "duration clamp");
        check(IslandLyricClock.UNKNOWN.positionAt(100,1)==-1 && !new IslandLyricClock(1,0,1,true).advancing(), "missing sample");
        check(new IslandLyricClock(20,50,1,false).positionAt(8000,0)==20, "pause holds position");

        Card card=new Card(); Panel panel=new Panel(); card.getPanelIsland=panel;
        MediaController a=session("A");panel.mMediaController=a;
        a.data.put("original_lrc","[00:01]original\n[00:03]next");a.data.put("translated_lyric","[00:01]译文");
        a.data.description.extras.put("lyricinfo",raw);
        IslandMediaLyrics binding=new IslandMediaLyrics();
        IslandMediaLyrics.bindFullscreen(binding,null,card,a,10);
        check(text(card).equals("original") && Handler.delay==2000,"defaults keep session lyrics");
        LinearLayout block=(LinearLayout)panel.children.get(0);
        check(((TextView)block.children.get(2)).text.equals("译文"),"legacy translation");
        FeatureSettings.info=true;FeatureSettings.listener.run();
        result().run();
        check(text(card).equals("天空") && Handler.delay==1000,"description extras and exact end scheduling");
        IslandLyricLabel compact=(IslandLyricLabel)card.children.get(0);
        IslandLyricLabel expanded=(IslandLyricLabel)block.children.get(1);
        compact.onVisibilityAggregated(true);
        TextView sub=(TextView)block.children.get(2);
        block.onVisibilityAggregated(true);
        check(compact.getVisibility()==View.INVISIBLE && expanded.getVisibility()==View.VISIBLE,
                "fullscreen open suppresses compact even before a subsequent tick");
        block.onVisibilityAggregated(false);
        check(compact.getVisibility()==View.VISIBLE,"fullscreen close restores compact");
        FeatureSettings.highlight=true;FeatureSettings.scroll=true;FeatureSettings.secondary=true;
        FeatureSettings.listener.run();
        var spans=(android.text.SpannableString)compact.getText();
        check(spans.start==0 && spans.end==1 && Handler.delay==500,"current measured word and next word boundary");
        check(compact.selected && compact.ellipsize==android.text.TextUtils.TruncateAt.MARQUEE,"overlong playing cue scrolls");
        check(sub.text.toString().equals("Sky"),"real translation retained");
        FeatureSettings.highlight=false;FeatureSettings.listener.run();
        check(spans.start==-1 && compact.selected && sub.text.toString().equals("Sky"),"highlight toggles independently");
        FeatureSettings.highlight=true;FeatureSettings.scroll=false;FeatureSettings.listener.run();
        check(spans.start==0 && !compact.selected,"scroll toggles independently");
        FeatureSettings.scroll=true;FeatureSettings.listener.run();
        SystemClock.now=600;Handler.timer.run();
        check(compact.getText()==spans && spans.start==1 && spans.end==2,"move span without replacing text or restarting marquee");
        compact.resize(20);check(!compact.selected,"no scrolling when cue fits");
        compact.resize(1);compact.onVisibilityAggregated(false);expanded.onVisibilityAggregated(false);
        result().run();
        check(!compact.selected && spans.start==-1 && Handler.delay==500,"invisible host clears effects");
        compact.onVisibilityAggregated(true);result().run();
        check(compact.selected && spans.start==1,"return to visible host at current word");
        SystemClock.now=100;
        a.state=new PlaybackState(2,1100,100,1);a.cb.onPlaybackStateChanged(a.state);
        check(!compact.selected && Handler.timer==null && spans.start==0,"paused word remains static");
        a.data.description.extras.put("lyricinfo",new JSONObject(raw).put("translation","").toString());
        a.cb.onMetadataChanged(a.data);result().run();
        check(sub.text.toString().equals("sora") && sub.getMaxLines()==1,"one-line romanization fallback");
        a.data.description.extras.put("lyricinfo",new JSONObject(raw).put("translation","").put("roma","").toString());
        a.cb.onMetadataChanged(a.data);result().run();
        check(sub.text.toString().equals("第二行"),"next real line fallback");
        FeatureSettings.secondary=false;FeatureSettings.listener.run();
        check(sub.length()==0 && ((android.text.SpannableString)compact.getText()).start==0,"secondary toggles independently");
        FeatureSettings.highlight=false;FeatureSettings.scroll=false;FeatureSettings.secondary=false;
        FeatureSettings.listener.run();
        check(sub.text.toString().isEmpty() && sub.getMaxLines()==3 && ((android.text.SpannableString)compact.getText()).start==-1 && !compact.selected,"independent settings restore stock states");
        a.state=new PlaybackState(2,4000,100,1);a.cb.onPlaybackStateChanged(a.state);
        check(text(card).equals("第二行") && Handler.timer==null,"paused seek");
        FeatureSettings.info=false;FeatureSettings.listener.run();
        check(text(card).equals("next"),"disable restores embedded text immediately");
        a.state=new PlaybackState(3,1000,100,2);a.cb.onPlaybackStateChanged(a.state);
        check(text(card).equals("original") && Handler.delay==1000,"backward seek and new speed");
        a.cb.onPlaybackStateChanged(new PlaybackState(3,2999,Long.MAX_VALUE,1));
        check(text(card).equals("original") && Handler.timer==null,"invalid future anchor cannot create a tight timer");
        a.data.remove("original_lrc");a.data.remove("translated_lyric");a.data.description.extras.clear();
        a.cb.onMetadataChanged(a.data);
        check(text(card).equals("Track A") && Handler.timer==null,"session loss fallback");
        for(int option=1;option<=5;option++){
            FeatureSettings.choice=option;FeatureSettings.listener.run();result().run();
            check(text(card).equals("online A") && LyricLookup.provider == (option==1?-1:option-2)
                    && LyricLookup.owner.startsWith("10\nsame.player\nA\n"),"existing provider selection "+option);
        }
        FeatureSettings.choice=0;FeatureSettings.info=true;a.data.put("lyricInfo",raw);
        FeatureSettings.listener.run();Runnable oldTrack=result();
        a.data.put("id","B");a.data.put("name","Track B");a.cb.onMetadataChanged(a.data);oldTrack.run();
        check(text(card).equals("Track B"),"repeated payload and late old track result dropped");
        a.data.put("lyricInfo",new JSONObject().put("lyric","[00:00]bundle B").toString());
        a.cb.onMetadataChanged(a.data);Runnable oldSession=result();
        MediaController.Callback late=a.cb;
        MediaController b=session("C");panel.mMediaController=b;
        IslandMediaLyrics.bindFullscreen(binding,null,card,b,11);oldSession.run();late.onSessionDestroyed();
        check(text(card).equals("Track C") && a.cb==null && b.cb!=null,"same package dual session and user switch");
        b.data.put("lyricInfo",raw);b.cb.onMetadataChanged(b.data);Runnable pending=result();
        IslandMediaLyrics.bindFullscreen(binding,null,card,a,10);pending.run();
        check(card.children.isEmpty() && panel.children.isEmpty() && b.cb==null && FeatureSettings.listener==null,
                "wrong panel token releases views, callbacks, and work");
        // Legacy/OEM subclass with only a vertical display header: preserve embedded lyrics and
        // skip the optional supplementary row without a verified dedicated lyrics block.
        class OldPanel extends LinearLayout {public LinearLayout mDisplayContainer=this;OldPanel(){super(null);}}
        OldPanel old=new OldPanel();
        FeatureSettings.secondary=true;b.data.clear();b.data.put("lrc","[00:00]first\n[00:03]following");
        binding.bind(null,card,old,b,11);
        IslandLyricPanel legacy=(IslandLyricPanel)old.children.get(0);
        check(legacy.children.size()==3 && ((TextView)legacy.children.get(2)).length()==0,"legacy header fallback");
        binding.clear();
        check(old.children.isEmpty(),"legacy rows released");
        class Nested extends LinearLayout {
            public LinearLayout mDisplayContainer=new LinearLayout(null);
            Nested(int height){super(null);addView(mDisplayContainer,new LinearLayout.LayoutParams(-1,height));}
        }
        Nested wrapped = new Nested(-2);
        binding.bind(null,card,wrapped,b,11);
        check(wrapped.mDisplayContainer.children.size()==1,"wrapping legacy header remains available");
        binding.clear();
        Nested fixed = new Nested(32);
        binding.bind(null,card,fixed,b,11);
        check(fixed.mDisplayContainer.children.isEmpty() && text(card).equals("first"),
                "unknown fixed header keeps native geometry");
        binding.clear();
        binding.bind(null,card,new FrameLayout(),b,11);
        check(text(card).equals("first"),"missing header leaves compact label operational");
        binding.clear();
        ordinaryBinding(binding,card,b);
        check(HookTelemetry.events.containsAll(java.util.List.of("panel_ordinary","panel_vertical",
            "panel_fullscreen","panel_header_missing","panel_seek_missing","panel_space_insufficient","panel_layout_missing")),
            "fixed diagnostics for each layout and fallback");
        System.out.println("PASS " + checks + " island timeline, source routing, clock and binding checks");
    }
}

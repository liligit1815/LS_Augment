package ls.augment.com.hook;

import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.*;
import ls.augment.com.IslandVisualSpec;
import ls.augment.com.step.IslandLyricsSource;
import ls.augment.com.IslandSceneRegistry;
import static ls.augment.com.hook.SystemUiAdapter.field;

final class IslandMediaLyrics {
    private final Handler main=new Handler(Looper.getMainLooper());
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"DuoIslandLyrics");t.setDaemon(true);return t;});
    private View card,panel;
    private TextView album, translation;
    private IslandLyricLabel compact, line;
    private boolean highlight, scroll, secondary;
    private LinearLayout block;
    private final View.OnAttachStateChangeListener attachments=new View.OnAttachStateChangeListener(){
        public void onViewAttachedToWindow(View v){render();}
        public void onViewDetachedFromWindow(View v){if(card!=null&&!card.isAttachedToWindow()&&!panel.isAttachedToWindow())main.removeCallbacks(tick);}
    };
    static void bindFullscreen(IslandMediaLyrics lyrics,Object manager,Object card,MediaController selected,int user){
        try{
            Object panel=card==null?null:SystemUiAdapter.call(card,"getPanelIsland");
            Object bound=SystemUiAdapter.field(panel,"mMediaController");
            lyrics.bind(manager,card,panel,bound instanceof MediaController&&selected.getSessionToken().equals(((MediaController)bound).getSessionToken())?selected:null,user);
        }catch(Exception unavailable){lyrics.clear();}
    }
    private IslandCompactWidth width;
    private MediaController source;
    private MediaController.Callback callback;
    private Future<?> lookup;
    private IslandLyricTimeline embedded = IslandLyricTimeline.EMPTY;
    private IslandLyricTimeline resolved = IslandLyricTimeline.EMPTY;
    private IslandLyricClock clock = IslandLyricClock.UNKNOWN;
    private record Track(String id, String name, String artist, String album, long duration) {}
    private Track track;
    private long generation;
    private String payload = "", rejectedPayload = "";
    private int user, choice;
    private boolean readInfo;
    private final FeatureSettings.IslandLyricListener settingsChanged = this::refreshSettings;
    private final Runnable tick=this::render;

    void bind(Object manager,Object small,Object large,MediaController controller,int userId){
        if(!(small instanceof View)||!(large instanceof View)||controller==null||userId<0){clear();return;}
        if(source!=null&&card==small&&panel==large&&user==userId&&source.getSessionToken().equals(controller.getSessionToken())){
            refreshSettings();return;
        }
        clear();card=(View)small;panel=(View)large;source=controller;user=userId;
        try{
            card.addOnAttachStateChangeListener(attachments);panel.addOnAttachStateChangeListener(attachments);
            Object header=field(panel,"mDisplayContainer");
            if(!(header instanceof LinearLayout)){Object heading=field(panel,"mDisplayTitle");if(heading instanceof TextView)header=((TextView)heading).getParent();}
            if(header instanceof LinearLayout&&((LinearLayout)header).getOrientation()==LinearLayout.VERTICAL){
                LinearLayout labels=(LinearLayout)header;album=label(labels,new TextView(labels.getContext()),11,IslandVisualSpec.SECONDARY);
                LinearLayout target=labels;
                if(panel instanceof FrameLayout&&IslandMediaLayout.supportsLyrics(panel)){
                    block=new LinearLayout(panel.getContext());block.setOrientation(LinearLayout.VERTICAL);
                    block.setTag("duo_media_lyrics");block.setVisibility(View.GONE);
                    ((FrameLayout)panel).addView(block,new FrameLayout.LayoutParams(-1,-2));target=block;
                }
                line=label(target,new IslandLyricLabel(target.getContext()),16,IslandVisualSpec.PRIMARY);
                translation=label(target,new TextView(target.getContext()),12,IslandVisualSpec.SECONDARY);
            }
            if(card instanceof FrameLayout){
                try{width=new IslandCompactWidth(card.getContext(),manager,card);}catch(Exception unverified){width=null;}
                FrameLayout host=(FrameLayout)card;compact=new IslandLyricLabel(host.getContext());compact.setSingleLine(true);
                compact.setTextSize(12);compact.setTextColor(IslandVisualSpec.PRIMARY);compact.setEllipsize(TextUtils.TruncateAt.END);
                FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER_VERTICAL);
                params.setMarginStart(dp(30));params.setMarginEnd(dp(31));host.addView(compact,params);
            }
            Runnable invalidateEffects = this::visibilityChanged;
            if (compact != null) compact.visibilityChanged = invalidateEffects;
            if (line != null) line.visibilityChanged = invalidateEffects;
            MediaController bound=source;
            callback=new MediaController.Callback(){
                @Override public void onMetadataChanged(MediaMetadata metadata){if(source==bound && callback==this)update();}
                @Override public void onPlaybackStateChanged(PlaybackState next){if(source==bound && callback==this){sample(next);render();}}
                @Override public void onSessionDestroyed(){if(source==bound && callback==this)clear();}
            };
            source.registerCallback(callback,main);
            FeatureSettings.watchIslandLyrics(settingsChanged);
            readDisplaySettings();sample(source.getPlaybackState());update();
        }catch(RuntimeException unavailable){clear();FeatureRuntimeLog.state("ISLAND_LYRICS","native","view_or_session_unavailable");}
    }
    private int setting(){return FeatureSettings.integer(card.getContext(),IslandSceneRegistry.LYRIC_SOURCE,0,0,5);}
    private int dp(int n){return Native12IslandStyle.dp(card.getContext(),n);}
    private <T extends TextView> T label(LinearLayout parent,T text,int size,int color){
        text.setTextSize(size);text.setTextColor(color);
        text.setTag("duo_island_lyric_"+(color==IslandVisualSpec.SECONDARY?"secondary":"primary"));
        text.setMaxLines(3);text.setEllipsize(TextUtils.TruncateAt.END);text.setVisibility(View.GONE);
        parent.addView(text,new LinearLayout.LayoutParams(-1,-2));return text;
    }
    private static String text(MediaMetadata m,String key){CharSequence v=m==null?null:m.getText(key);return v==null?"":v.toString().trim();}
    private boolean infoEnabled() {
        return FeatureSettings.enabled(card.getContext(), IslandSceneRegistry.LYRIC_INFO);
    }

    private void refreshSettings() {
        if (source == null) return;
        boolean displayChanged = readDisplaySettings();
        if (choice != setting() || readInfo != infoEnabled()) update();
        else if (displayChanged) render();
    }

    private boolean readDisplaySettings() {
        var context = card.getContext();
        boolean h = FeatureSettings.enabled(context, IslandSceneRegistry.LYRIC_HIGHLIGHT);
        boolean s = FeatureSettings.enabled(context, IslandSceneRegistry.LYRIC_SCROLL);
        boolean secondaryLine = FeatureSettings.enabled(context, IslandSceneRegistry.LYRIC_SECONDARY);
        boolean changed = highlight != h || scroll != s || secondary != secondaryLine;
        highlight = h;
        scroll = s;
        secondary = secondaryLine;
        return changed;
    }

    private void visibilityChanged() {
        if (source == null || callback == null) return;
        main.removeCallbacks(tick);
        main.post(tick);
    }

    private void sample(PlaybackState state) {
        long sampleTime = state == null ? 0 : state.getLastPositionUpdateTime();
        if (sampleTime > SystemClock.elapsedRealtime()) sampleTime = 0;
        clock = state == null ? IslandLyricClock.UNKNOWN : new IslandLyricClock(
                state.getPosition(), sampleTime, state.getPlaybackSpeed(),
                state.getState() == PlaybackState.STATE_PLAYING);
    }

    private static String payload(MediaMetadata metadata) {
        if (metadata == null) return "";
        for (String key : new String[]{"lyricInfo", "lyricinfo"}) {
            CharSequence value = metadata.getText(key);
            if (value != null && value.length() > 0 && value.length() <= IslandLyricInfo.MAX_CHARS)
                return value.toString();
        }
        try {
            android.os.Bundle extras = metadata.getDescription().getExtras();
            if (extras != null) for (String key : new String[]{"lyricInfo", "lyricinfo"}) {
                String value = extras.getString(key);
                if (value != null && !value.isEmpty() && value.length() <= IslandLyricInfo.MAX_CHARS) return value;
            }
        } catch (RuntimeException unsupported) { /* Optional description extras. */ }
        return "";
    }

    private void invalidateRequest() {
        generation++;
        if (lookup != null) lookup.cancel(true);
        lookup = null;
        resolved = IslandLyricTimeline.EMPTY;
    }

    private void update() {
        try {
            MediaMetadata metadata = source.getMetadata();
            String title = text(metadata, MediaMetadata.METADATA_KEY_TITLE);
            if (title.isEmpty()) title = text(metadata, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            Track next = new Track(text(metadata, MediaMetadata.METADATA_KEY_MEDIA_ID), title,
                    text(metadata, MediaMetadata.METADATA_KEY_ARTIST), text(metadata, MediaMetadata.METADATA_KEY_ALBUM),
                    metadata == null ? 0 : metadata.getLong(MediaMetadata.METADATA_KEY_DURATION));
            int selected = setting();
            boolean enabled = infoEnabled();
            String raw = enabled ? payload(metadata) : "";
            IslandLyricTimeline local = IslandLyricTimeline.fromLegacy(IslandLyricsSource.session(metadata));
            if (!raw.equals(payload)) rejectedPayload = "";
            else if (track != null && (!track.id.equals(next.id) || !track.name.equals(next.name)
                    || !track.artist.equals(next.artist)) && !raw.isEmpty()) rejectedPayload = raw;
            boolean newTrack = !next.equals(track);
            boolean changed = newTrack || selected != choice || enabled != readInfo
                    || !raw.equals(payload) || embedded.isEmpty() != local.isEmpty();
            embedded = local;
            track = next;
            readInfo = enabled;
            choice = selected;
            payload = raw;
            if (changed) {
                invalidateRequest();
                if (newTrack) sample(source.getPlaybackState());
                String candidate = raw.equals(rejectedPayload) ? "" : raw;
                boolean match = local.isEmpty() && selected > 0 && !next.name.isEmpty()
                        && !next.artist.isEmpty() && next.duration > 0;
                if (!candidate.isEmpty() || match)
                    resolve(next, candidate, match, selected, user, source.getPackageName(), generation);
            }
            render();
        } catch (RuntimeException malformed) {
            invalidateRequest();
            track = null;
            embedded = IslandLyricTimeline.EMPTY;
            render();
        }
    }

    private void resolve(Track song, String raw, boolean match, int selected, int owner, String pkg, long epoch) {
        lookup = IO.submit(() -> {
            IslandLyricTimeline result = IslandLyricInfo.parse(raw, song.name, song.artist, song.id);
            if (result.isEmpty() && match && !Thread.currentThread().isInterrupted()) {
                try {
                    result = IslandLyricTimeline.fromLegacy(IslandLyricsSource.lookup(
                            owner, pkg, song.id, song.name, song.artist, song.duration, selected));
                } catch (Exception unavailable) { /* Keep metadata and native controls. */ }
            }
            IslandLyricTimeline answer = result;
            main.post(() -> {
                if (generation == epoch && source != null) {
                    resolved = answer;
                    render();
                }
            });
        });
    }

    private void render() {
        main.removeCallbacks(tick);
        if (source == null) return;
        long duration = track == null ? 0 : track.duration;
        long position = clock.positionAt(SystemClock.elapsedRealtime(), duration);
        IslandLyricTimeline timeline = resolved.isEmpty() ? embedded : resolved;
        IslandLyricTimeline.Line cue = position < 0 ? null : timeline.at(position);
        String words = cue == null ? "" : cue.text();
        assign(album, track == null ? "" : track.album);
        assign(line, words);
        String second = cue == null ? "" : cue.translation();
        boolean supplement = secondary && block != null && cue != null && second.isEmpty();
        if (supplement)
            second = cue.romanization().isEmpty() ? timeline.followingText(cue) : cue.romanization();
        if (translation != null && translation.getMaxLines() != (supplement ? 1 : 3))
            translation.setMaxLines(supplement ? 1 : 3);
        assign(translation, second);
        if (block != null) block.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
        String shortText = words.isEmpty() && track != null ? track.name : words;
        if(compact!=null&&(!TextUtils.equals(compact.getText(),shortText)||compact.getVisibility()!=(shortText.isEmpty()?View.GONE:View.VISIBLE))){
            if(width!=null)try{if(shortText.isEmpty())width.restore();else width.apply(compact.getPaint().measureText(shortText)+dp(15),true);}
            catch(Exception unavailable){width.restore();width=null;}
            assign(compact,shortText);
        }
        boolean compactVisible = compact != null && compact.visibleToUser();
        boolean lineVisible = line != null && line.visibleToUser();
        boolean showWord = highlight && cue != null && (compactVisible || lineVisible);
        IslandLyricTimeline.Word word = showWord ? cue.wordAt(position) : null;
        if (line != null) line.highlight(lineVisible ? word : null);
        if (compact != null) {
            compact.highlight(compactVisible ? word : null);
            compact.marquee(scroll && cue != null && clock.advancing());
        }
        if (!timeline.isEmpty() && (card.isAttachedToWindow() || panel.isAttachedToWindow())) {
            long boundary = timeline.nextBoundary(position);
            long nextWord = showWord ? cue.nextWordBoundary(position) : -1;
            if (nextWord > position && (boundary < 0 || nextWord < boundary)) boundary = nextWord;
            long delay = clock.delayUntil(position, boundary, duration);
            if (delay > 0) main.postDelayed(tick, delay);
        }
    }
    private static void assign(TextView view,String value){
        if(view==null)return;
        if(!TextUtils.equals(view.getText(),value))view.setText(value);
        int visible=value.isEmpty()?View.GONE:View.VISIBLE;if(view.getVisibility()!=visible)view.setVisibility(visible);
    }
    void clear(){
        invalidateRequest();main.removeCallbacks(tick);
        FeatureSettings.removeSnapshotListener(settingsChanged);
        if(source!=null&&callback!=null)try{source.unregisterCallback(callback);}catch(RuntimeException ignored){}
        callback=null;
        if(card!=null)card.removeOnAttachStateChangeListener(attachments);if(panel!=null)panel.removeOnAttachStateChangeListener(attachments);
        if(block!=null&&block.getParent() instanceof ViewGroup)((ViewGroup)block.getParent()).removeView(block);block=null;
        if(width!=null)width.restore();width=null;
        for(TextView text:new TextView[]{compact,album,line,translation})if(text!=null&&text.getParent() instanceof ViewGroup)((ViewGroup)text.getParent()).removeView(text);
        compact=line=null;album=translation=null;source=null;card=panel=null;embedded=IslandLyricTimeline.EMPTY;track=null;
        clock=IslandLyricClock.UNKNOWN;payload=rejectedPayload="";
        highlight=scroll=secondary=false;
    }
}

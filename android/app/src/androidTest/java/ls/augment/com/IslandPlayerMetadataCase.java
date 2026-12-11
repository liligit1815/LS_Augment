package ls.augment.com;

import android.Manifest;
import android.app.Instrumentation;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.os.Bundle;
import java.util.Locale;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONObject;

/** Observe the selected player's public media contract without recording lyrics or artwork. */
final class IslandPlayerMetadataCase {
    static JSONObject observe(Instrumentation runner, String player) throws Exception {
        var automation = runner.getUiAutomation();
        automation.adoptShellPermissionIdentity(Manifest.permission.MEDIA_CONTENT_CONTROL);
        try {
            var sessions = runner.getTargetContext().getSystemService(MediaSessionManager.class);
            if (player.isEmpty() || !player.equals(sessions.getMediaKeyEventSessionPackageName()))
                throw new IllegalStateException("Requested player does not own media keys");
            var token = sessions.getMediaKeyEventSession();
            for (MediaController session : sessions.getActiveSessions(null)) {
                if (!player.equals(session.getPackageName()) || !session.getSessionToken().equals(token)) continue;
                MediaMetadata metadata = session.getMetadata();
                if (metadata == null) throw new IllegalStateException("Metadata unavailable");
                JSONObject lyrics = new JSONObject();
                for (String key : metadata.keySet()) {
                    String lower = key.toLowerCase(Locale.ROOT);
                    if (lower.contains("lyric") || lower.endsWith("lrc")) {
                        CharSequence value = metadata.getText(key);
                        lyrics.put(key, value == null ? 0 : value.length());
                    }
                }
                Bundle extras = metadata.getDescription().getExtras();
                String id = metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
                var playback = session.getPlaybackState();
                if (playback == null || !session.getSessionToken().equals(sessions.getMediaKeyEventSession()))
                    throw new IllegalStateException("Player changed during observation");
                return new JSONObject().put("package", player)
                        .put("keys", new JSONArray(new TreeSet<>(metadata.keySet())))
                        .put("lyricFields", lyrics)
                        .put("descriptionExtras", extras == null ? new JSONArray() : new JSONArray(new TreeSet<>(extras.keySet())))
                        .put("duration", metadata.getLong(MediaMetadata.METADATA_KEY_DURATION))
                        .put("numericId", id != null && id.matches("[0-9]{1,18}"))
                        .put("state", playback.getState());
            }
            throw new IllegalStateException("Selected token not found among active sessions");
        } finally {
            automation.dropShellPermissionIdentity();
        }
    }
}

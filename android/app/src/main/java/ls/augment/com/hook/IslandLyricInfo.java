package ls.augment.com.hook;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import ls.augment.com.step.SongLines;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Reads the optional lyricInfo metadata value on the worker, without SDK or network access. */
final class IslandLyricInfo {
    static final int MAX_CHARS = 120_000;
    private static final int MAX_LINES = 2048;
    private static final int MAX_WORDS_PER_LINE = 512;
    private static final Pattern OFFSET = Pattern.compile("(?im)^\\[offset:([+-]?\\d{1,7})\\]");
    private static final Pattern ROW = Pattern.compile("^\\[(\\d{1,3}):([0-5]\\d)(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern WORD = Pattern.compile("<(\\d{1,3}):([0-5]\\d)(?:[.:](\\d{1,3}))?>");

    static IslandLyricTimeline parse(String raw, String title, String artist, String mediaId) {
        if (raw == null || raw.length() > MAX_CHARS || !boundedObject(raw)) return IslandLyricTimeline.EMPTY;
        try {
            JSONTokener tokens = new JSONTokener(raw);
            Object value = tokens.nextValue();
            if (!(value instanceof JSONObject data) || tokens.nextClean() != 0
                    || conflictsWithId(data, mediaId) || conflicts(title, field(data, "songName")) || conflicts(artist, field(data, "artist")))
                return IslandLyricTimeline.EMPTY;

            Map<Long,String> translations = lane(field(data, "translation", "translationLyric",
                    "translatedLyric", "translateLyric", "transLyric", "lyricTranslation", "tlyric", "translationLrc", "transLrc"));
            Map<Long,String> romanization = lane(field(data, "roma"));
            TreeMap<Long,IslandLyricTimeline.Line> rows = new TreeMap<>();
            String enhanced = field(data, "rawLyric");
            if (!enhanced.isEmpty() && !WORD.matcher(enhanced).find()) {
                lane(enhanced).forEach((at, text) -> rows.put(at, new IslandLyricTimeline.Line(at, -1, text,
                        translations.getOrDefault(at, ""), romanization.getOrDefault(at, ""), List.of())));
            } else if (!enhanced.isEmpty()) {
                Matcher offset = OFFSET.matcher(enhanced);
                long shift = offset.find() ? Long.parseLong(offset.group(1)) : 0;
                String[] lines = enhanced.split("\\r?\\n", MAX_LINES + 1);
                if (lines.length <= MAX_LINES) for (String line : lines) {
                    IslandLyricTimeline.Line cue = enhancedLine(line, shift, translations, romanization);
                    if (cue != null) rows.putIfAbsent(cue.startMs(), cue);
                }
            }
            // Some players send both formats, or leave gaps in the enhanced lane.
            lane(field(data, "lyric")).forEach((at, text) -> {
                if (rows.size() < MAX_LINES) rows.putIfAbsent(at, new IslandLyricTimeline.Line(at, -1, text,
                        translations.getOrDefault(at, ""), romanization.getOrDefault(at, ""), List.of()));
            });
            return rows.isEmpty() ? IslandLyricTimeline.EMPTY : new IslandLyricTimeline(rows);
        } catch (JSONException | IllegalArgumentException malformed) {
            return IslandLyricTimeline.EMPTY;
        }
    }

    // Different players use different ID namespaces. If an explicit ID cannot be tied to
    // this session, use its existing lyrics path instead of guessing from a matching title.
    private static boolean conflictsWithId(JSONObject data, String mediaId) {
        if (mediaId.isEmpty()) return false;
        boolean declared = false;
        for (String key : new String[]{"songId", "songMid", "songmid", "media_mid"}) {
            Object raw = data.opt(key);
            if (!(raw instanceof Number || raw instanceof String)) continue;
            String candidate = raw.toString().trim();
            if (candidate.isEmpty()) continue;
            if (mediaId.equals(candidate)) return false;
            declared = true;
        }
        return declared;
    }

    private static boolean conflicts(String host, String reported) {
        return !host.isEmpty() && !reported.isEmpty() && !host.trim().equalsIgnoreCase(reported.trim());
    }

    private static String field(JSONObject data, String... names) {
        for (String name : names) {
            Object value = data.opt(name);
            if (value instanceof String text && !text.trim().isEmpty()) return text;
        }
        return "";
    }

    // Android's JSONTokener descends recursively. Only standard double-quoted JSON is accepted.
    private static boolean boundedObject(String raw) {
        boolean quoted = false, escaped = false;
        int depth = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (quoted) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') quoted = false;
            } else if (c == '"') quoted = true;
            else if (c == '{' || c == '[') { if (++depth > 16) return false; }
            else if (c == '}' || c == ']') { if (--depth < 0) return false; }
            else if (c == '\'' || c == '/' || c == '#' || c == 0) return false;
        }
        return depth == 0 && !quoted;
    }

    private static Map<Long,String> lane(String lrc) {
        TreeMap<Long,String> result = new TreeMap<>();
        if (!lrc.isEmpty()) new SongLines(lrc).forEachTimedLine((at, text) -> {
            if (result.size() < MAX_LINES) result.put(at, WORD.matcher(text).replaceAll(""));
        });
        return result;
    }

    private static long millis(Matcher stamp) {
        String fraction = stamp.group(3);
        int ms = fraction == null ? 0 : Integer.parseInt((fraction + "00").substring(0, 3));
        return (Long.parseLong(stamp.group(1)) * 60 + Integer.parseInt(stamp.group(2))) * 1000 + ms;
    }

    private static IslandLyricTimeline.Line enhancedLine(String raw, long shift, Map<Long,String> translations,
                                                        Map<Long,String> romanization) {
        String line = raw.trim();
        Matcher row = ROW.matcher(line);
        if (!row.find()) return null;
        long start = Math.max(0, millis(row) + shift);
        String body = line.substring(row.end());
        Matcher marker = WORD.matcher(body);
        StringBuilder text = new StringBuilder();
        List<IslandLyricTimeline.Word> words = new ArrayList<>();
        int cursor = 0;
        long previous = -1;
        boolean ordered = true;
        while (marker.find()) {
            int offset = text.length();
            text.append(body, cursor, marker.start());
            long next = Math.max(0, millis(marker) + shift);
            if (words.size() >= MAX_WORDS_PER_LINE) ordered = false;
            if (ordered && previous >= 0 && offset < text.length())
                words.add(new IslandLyricTimeline.Word(previous, next, offset, text.length()));
            if (next < start || previous >= next) ordered = false;
            cursor = marker.end();
            previous = next;
        }
        int offset = text.length();
        text.append(body, cursor, body.length());
        if (words.size() == MAX_WORDS_PER_LINE && offset < text.length()) ordered = false;
        if (ordered && previous >= 0 && offset < text.length())
            words.add(new IslandLyricTimeline.Word(previous, -1, offset, text.length()));
        if (text.toString().trim().isEmpty()) return null;
        long end = ordered && previous > start && cursor == body.length() ? previous : -1;
        return new IslandLyricTimeline.Line(start, end, text.toString(), translations.getOrDefault(start, ""),
                romanization.getOrDefault(start, ""), ordered ? words : List.of());
    }

    private IslandLyricInfo() {}
}

package ls.augment.com.hook;

import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import ls.augment.com.step.SongLines;

/** A track-local, immutable timeline. All times are media milliseconds. */
final class IslandLyricTimeline {
    static final IslandLyricTimeline EMPTY = new IslandLyricTimeline(new TreeMap<>());

    record Word(long startMs, long endMs, int textStart, int textEnd) {}
    record Line(long startMs, long endMs, String text, String translation, String romanization,
                List<Word> words) {
        Line {
            words = List.copyOf(words);
        }

        // First token that starts strictly after this media position.
        private int after(long position) {
            int low = 0, high = words.size();
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (words.get(mid).startMs() <= position) low = mid + 1;
                else high = mid;
            }
            return low;
        }

        Word wordAt(long position) {
            int index = after(position) - 1;
            if (index < 0) return null;
            Word current = words.get(index);
            return current.endMs() > position ? current : null;
        }

        long nextWordBoundary(long position) {
            int index = after(position);
            if (index > 0 && words.get(index - 1).endMs() > position) return words.get(index - 1).endMs();
            return index < words.size() ? words.get(index).startMs() : -1;
        }
    }

    private final NavigableMap<Long, Line> rows;

    IslandLyricTimeline(Map<Long, Line> rows) {
        this.rows = new TreeMap<>(rows);
    }

    static IslandLyricTimeline fromLegacy(SongLines source) {
        if (source.empty()) return EMPTY;
        TreeMap<Long, Line> rows = new TreeMap<>();
        source.forEachTimedLine((start, value) -> {
            int split = value.indexOf('\n');
            String text = split < 0 ? value : value.substring(0, split);
            String translation = split < 0 ? "" : value.substring(split + 1);
            rows.put(start, new Line(start, -1, text, translation, "", List.of()));
        });
        return rows.isEmpty() ? EMPTY : new IslandLyricTimeline(rows);
    }

    boolean isEmpty() { return rows.isEmpty(); }

    Line at(long positionMs) {
        Map.Entry<Long, Line> entry = rows.floorEntry(positionMs);
        if (entry == null) return null;
        Line line = entry.getValue();
        return line.endMs() < 0 || positionMs < line.endMs() ? line : null;
    }

    String followingText(Line current) {
        Map.Entry<Long, Line> next = rows.higherEntry(current.startMs());
        return next == null ? "" : next.getValue().text();
    }

    long nextBoundary(long positionMs) {
        Line line = at(positionMs);
        Long next = rows.higherKey(positionMs);
        if (line != null && line.endMs() > positionMs && (next == null || line.endMs() < next))
            return line.endMs();
        return next == null ? -1 : next;
    }
}

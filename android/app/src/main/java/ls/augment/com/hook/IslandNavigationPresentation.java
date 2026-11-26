package ls.augment.com.hook;

import android.app.Notification;
import android.os.Bundle;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import ls.augment.com.AtomicWorkbenchAmapData;
import ls.augment.com.AtomicWorkbenchNavigationCardData;

/** Consumes real route fields with the same units, maneuver map and freshness as Step. */
final class IslandNavigationPresentation {
    private static final Pattern ACTION = Pattern.compile("向左前方|向右前方|向左后方|向右后方|向左并线|向右并线|左转掉头|右转掉头|进入环岛|驶出环岛|左转|右转|直行|靠左行驶|靠右行驶");
    final String title, detail, compact, glyph, road, trip;
    final long expires;
    private IslandNavigationPresentation(String title,String detail,long expires){
        this(title, detail, title, "", "", "", expires);
    }
    private IslandNavigationPresentation(String title, String detail, String compact, String glyph,
            String road, String trip, long expires) {
        this.title = title;
        this.detail = detail;
        this.compact = compact;
        this.glyph = glyph;
        this.road = road;
        this.trip = trip;
        this.expires = expires;
    }
    static IslandNavigationPresentation read(String pkg,Notification n,long now){
        Bundle e=n.extras;
        String title=text(e.getCharSequence(Notification.EXTRA_TITLE,"导航中"));
        String detail=text(e.getCharSequence(Notification.EXTRA_BIG_TEXT,e.getCharSequence(Notification.EXTRA_TEXT,"")));
        if (!AtomicWorkbenchAmapData.PACKAGE.equals(pkg)) return new IslandNavigationPresentation(title,detail,0);
        if(e.getInt(AtomicWorkbenchAmapData.VERSION,0)==AtomicWorkbenchAmapData.CONTRACT){
            long updated=e.getLong(AtomicWorkbenchAmapData.UPDATED,0);
            String source=e.getString(AtomicWorkbenchAmapData.SOURCE,"");
            String status = e.getString(AtomicWorkbenchAmapData.STATUS,"");
            boolean session = e.getLong(AtomicWorkbenchAmapData.SESSION, 0) > 0;
            if ("active".equals(status) && updated > 0 && now >= updated) {
                Bundle metrics=AtomicWorkbenchAmapData.structured(e.getBundle(AtomicWorkbenchAmapData.NOTIFICATION_METRICS));
                long expires=updated+("spoken".equals(source)?45000:AtomicWorkbenchAmapData.MAX_AGE_MS)+1;
                String actualTitle=text(e.getString(AtomicWorkbenchAmapData.TITLE,""));
                String actualDetail=text(e.getString(AtomicWorkbenchAmapData.CONTENT,""));
                if (now < expires) {
                    if(metrics!=null) return fromMetrics(metrics,expires);
                    if(AtomicWorkbenchAmapData.guidance(actualTitle+" "+actualDetail))
                        return words(actualTitle, actualDetail, expires);
                } else if (session) {
                    IslandNavigationPresentation previous = previous(metrics, -1,
                            (actualTitle + " " + actualDetail).trim());
                    if (previous != null) return previous;
                }
            } else if (session && "stale".equals(status)) {
                IslandNavigationPresentation previous = previous(e.getBundle(AtomicWorkbenchAmapData.LAST_STEP),
                        e.getInt(AtomicWorkbenchAmapData.LAST_MANEUVER,-1),
                        text(e.getString(AtomicWorkbenchAmapData.LAST_GUIDANCE,"")));
                if (previous != null) return previous;
            }
        }
        if (AtomicWorkbenchAmapData.guidance(title+" "+detail)) return words(title,detail,0);
        return new IslandNavigationPresentation("等待高德导航指引", detail, 0);
    }

    private static IslandNavigationPresentation words(String title, String body, long expires) {
        if (title.isEmpty() || "高德地图".equals(title) || "导航中".equals(title)) {
            title = body.isEmpty() ? "导航中" : body;
            body = "";
        }
        String raw = (title + "，" + body).trim();
        Cue action = firstAction(raw);
        String glyph = action == null ? "navigation" : wordGlyph(action.action);
        String compact = action == null ? title : action.clause;
        return new IslandNavigationPresentation(title, body, compact, glyph, "", body, expires);
    }

    private record Cue(String action, String clause) {}

    private static Cue firstAction(String raw) {
        String immediate = raw.split("随后|然后|再向|接着", 2)[0];
        for (String clause : immediate.split("[，,。；;！!]")) {
            if (clause.matches(".*(?:禁止|请勿|不要|不能|不可|无需|不必|注意|小心|或者|或是|车辆|车道灯).*")) return null;
            Matcher candidate = ACTION.matcher(clause);
            if (candidate.find()) {
                String suffix = clause.substring(candidate.end());
                if (suffix.startsWith("车道") || suffix.startsWith("灯") || suffix.startsWith("路")
                        || suffix.startsWith("车辆") || suffix.startsWith("或")) return null;
                return new Cue(candidate.group(), clause.trim());
            }
            if (clause.contains("掉头") || clause.contains("转弯") || clause.contains("驶出")) return null;
        }
        return null;
    }

    private static String wordGlyph(String action) {
        switch (action) {
            case "左转": return "turn-left";
            case "右转": return "turn-right";
            case "直行": return "turn-straight";
            case "向左前方": case "向左并线": case "靠左行驶": return "turn-slight-left";
            case "向右前方": case "向右并线": case "靠右行驶": return "turn-slight-right";
            case "向左后方": return "turn-sharp-left";
            case "向右后方": return "turn-sharp-right";
            case "左转掉头": return "turn-uturn-left";
            case "右转掉头": return "turn-uturn-right";
            case "进入环岛": case "驶出环岛": return "turn-roundabout";
            default: return "navigation";
        }
    }

    private static IslandNavigationPresentation previous(Bundle metrics, int maneuver, String message) {
        Bundle step = AtomicWorkbenchAmapData.lastStep(metrics);
        if (step != null) maneuver = step.getInt("curManeuverID", -1);
        String action = AtomicWorkbenchNavigationCardData.maneuver(maneuver);
        String glyph = AtomicWorkbenchNavigationCardData.glyph(maneuver);
        if (step != null && !action.isEmpty()) {
            IslandNavigationPresentation last = fromMetrics(step, 0L);
            String title = "上次提示 · " + last.title;
            String compact = step.containsKey("segmentRemainDist") ? "上次 · " + last.compact : title;
            return new IslandNavigationPresentation(title, last.detail, compact, glyph, last.road, last.trip, 0L);
        }
        if (action.isEmpty()) {
            Cue match = firstAction(message);
            if (match == null) return null;
            action = match.action;
            glyph = wordGlyph(action);
        }
        String title = "上次提示 · " + action;
        String detail = message.isEmpty() ? "等待高德更新路口指引" : message;
        return new IslandNavigationPresentation(title, detail, title, glyph, "", detail, 0);
    }
    static IslandNavigationPresentation fromMetrics(Bundle metrics, long expires) {
        Bundle state=new Bundle();state.putBoolean("available",true);state.putBoolean("active",true);
        state.putString("package",AtomicWorkbenchAmapData.PACKAGE);state.putBundle(AtomicWorkbenchAmapData.METRICS,metrics);
        AtomicWorkbenchNavigationCardData data=AtomicWorkbenchNavigationCardData.from(state);
        String distance = metrics.containsKey("segmentRemainDist") ? data.title : "";
        String instruction = data.title;
        if (!distance.isEmpty() && !data.maneuver.isEmpty()) {
            instruction = "turn-straight".equals(data.glyph)
                    ? data.maneuver + " " + distance : distance + "后" + data.maneuver;
        }
        String current = metrics.getString("curRouteName", "");
        String next = metrics.getString("nextRouteName", "");
        String road = !next.isEmpty() && !next.equals(current) ? "进入 " + next
                : current.isEmpty() ? "" : "当前道路 " + current;
        String trip = data.remaining.isEmpty() ? "" : "剩余 " + data.remaining;
        if (!data.speed.isEmpty()) trip = join(trip, "当前速度 " + data.speed + " 公里/小时");
        if (!current.isEmpty() && !next.isEmpty() && !current.equals(next))
            trip = join("当前道路 " + current, trip);
        return new IslandNavigationPresentation(instruction, join(road, trip),
                instruction, data.glyph, road, trip, expires);
    }
    private static String text(CharSequence value){return AtomicWorkbenchAmapData.text(value==null?"":value.toString());}
    private static String join(String first,String second){return first.isEmpty()?second:second.isEmpty()?first:first+"\n"+second;}
}

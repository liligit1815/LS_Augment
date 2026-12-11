import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import ls.augment.com.ConfigSnapshot;
import ls.augment.com.IslandSceneRegistry;

/** Run against the app's compiled classes, including the real option catalog and signed format. */
final class IslandLyricSnapshotCases {
    static final String INFO = IslandSceneRegistry.LYRIC_INFO;
    static final String HIGH = IslandSceneRegistry.LYRIC_HIGHLIGHT;
    static final String SCROLL = IslandSceneRegistry.LYRIC_SCROLL;
    static final String SECOND = IslandSceneRegistry.LYRIC_SECONDARY;
    static final String SOURCE = "ls_augment_rm_island_lyrics_source";
    static String older(String signed, Set<String> without) throws Exception {
        String[] parts = signed.split("\\.", 3);
        String body = new String(Base64.getUrlDecoder().decode(parts[2]), StandardCharsets.UTF_8);
        String prior = Arrays.stream(body.split("\n", -1))
                .filter(line -> !without.contains(line.split("=",2)[0])).collect(Collectors.joining("\n"));
        byte[] bytes = prior.getBytes(StandardCharsets.UTF_8);
        return parts[0] + "." + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
                + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    public static void main(String[] args) throws Exception {
        String full = ConfigSnapshot.create(5, 10, Map.of(INFO,"1",HIGH,"1",SCROLL,"1",SECOND,"1",SOURCE,"5")).serialize();
        var now = ConfigSnapshot.parse(full);
        var previousAppearance = ConfigSnapshot.parse(older(full,Set.copyOf(IslandSceneRegistry.APPEARANCE)));
        if (previousAppearance == null || !"5".equals(previousAppearance.get(SOURCE))) throw new AssertionError("appearance migration");
        for (String key : IslandSceneRegistry.APPEARANCE)
            if (!now.get(key).equals(previousAppearance.get(key)) || ConfigSnapshot.parse(older(full,Set.of(key))) != null)
                throw new AssertionError("incomplete appearance family "+key);
        for (String key : Set.of(INFO,HIGH,SCROLL,SECOND,SOURCE))
            if (!IslandSceneRegistry.isLyricDisplayKey(key)) throw new AssertionError("island-local delivery "+key);
        if (IslandSceneRegistry.isLyricDisplayKey("ls_augment_rm_island_enabled"))
            throw new AssertionError("island master must notify normal listeners");
        for (String key : Set.of(INFO,HIGH,SCROLL,SECOND)) {
            if (!"1".equals(now.get(key)) || !"0".equals(ConfigSnapshot.safeDefaults().get(key)))
                throw new AssertionError("catalog/default "+key);
            if (ConfigSnapshot.parse(older(full,Set.of(key))) != null)
                throw new AssertionError("partial current family "+key);
        }
        for (Set<String> missing : java.util.List.of(Set.of(HIGH,SCROLL,SECOND), Set.of(INFO,HIGH,SCROLL,SECOND))) {
            String signed = older(full,missing);
            var old = ConfigSnapshot.parse(signed);
            if (old == null || !old.serialize().equals(signed) || !old.get(SOURCE).equals("5")
                    || !old.get(INFO).equals(missing.contains(INFO)?"0":"1")) throw new AssertionError("old config");
            for (String key : missing) if (!old.get(key).equals("0")) throw new AssertionError("legacy default "+key);
        }
        System.out.println("PASS production snapshot catalog, disabled defaults, both older signed schemas, partial-family rejection and provider retention");
    }
}

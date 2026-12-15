package ls.augment.com.hook;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import ls.augment.com.CollabPolicy;

/** Read the same XML package and native theme IDs that the ROM parser actually consumes. */
final class CollabThemeResources {
    static final String PACKAGE = "com.zte.mifavor.theme.resource";
    static final String CONFIG = "theme_wallpaper_config";
    static final String DIRECTORY = "/system/etc/custom_config/themes/";
    private static final Map<Integer, Selection> CACHE = new LinkedHashMap<>();

    static final class Selection {
        final String feature, property, status;
        final Set<String> localIds;
        Selection(String feature, String property, String status, Set<String> localIds) {
            this.feature = feature;
            this.property = property;
            this.status = status;
            this.localIds = localIds;
        }
        boolean verified() { return feature != null && !localIds.isEmpty(); }

        Object prioritize(Object original) {
            if (!verified() || !(original instanceof List<?>)) return original;
            List<?> input = (List<?>) original;
            String target = CONFIG + "_" + feature;
            if (input.isEmpty() || target.equals(input.get(0))) return original;
            for (Object item : input) if (!(item instanceof String)) return original;
            ArrayList<Object> output = new ArrayList<>(input.size() + 1);
            output.add(target);
            for (Object item : input) if (!target.equals(item)) output.add(item);
            return output;
        }

        String baseDirectory(String id, String original) {
            if (!verified() || !localIds.contains(id) || !DIRECTORY.equals(original)) return original;
            return DIRECTORY + property + "/";
        }
    }

    static synchronized Selection resolve(Context host, int variant) {
        Selection previous = CACHE.get(variant);
        if (previous != null) return previous;
        Resources resources;
        try {
            Context target = PACKAGE.equals(host.getPackageName()) ? host : host.createPackageContext(PACKAGE, 0);
            resources = target.getResources();
        } catch (Exception | LinkageError unavailable) {
            // Older theme apps can use their own catalog without the separate XML package.
            return legacy(variant);
        }
        Selection result = inspect(resources, variant, new File(DIRECTORY));
        CACHE.put(variant, result);
        return result;
    }

    private static Selection legacy(int variant) {
        String feature = CollabPolicy.themeFeature(variant);
        return new Selection(feature, CollabPolicy.themeProperty(variant),
                "native_variant_selected:" + feature + ";resource_availability_unconfirmed", Set.of());
    }

    static Selection inspect(Resources resources, int variant, File root) {
        String feature = CollabPolicy.themeFeature(variant);
        String property = CollabPolicy.themeProperty(variant);
        if (feature == null || property == null) return new Selection(null, null, "unsupported_variant", Set.of());
        String issue = "xml_missing";
        for (String candidate : features(variant, feature)) {
            try {
                int xml = resources.getIdentifier(CONFIG + "_" + candidate, "xml", PACKAGE);
                if (xml == 0 || !"xml".equals(resources.getResourceTypeName(xml))) continue;
                Set<String> ids = themeIds(resources, xml);
                // These two variants use different packages on every examined resource table.
                if (ids.isEmpty() || (variant == 0 && !ids.contains("default_theme_64"))
                        || (variant == 1 && !ids.contains("default_theme_63"))) {
                    issue = "xml_theme_id_missing";
                    continue;
                }
                String[] directories = variant == 0 ? new String[]{property, "IP_MC_CN"} : new String[]{property};
                for (String directory : directories) {
                    Set<String> found = new LinkedHashSet<>();
                    File folder = new File(root, directory);
                    for (String id : ids) {
                        if ((variant == 0 && !id.equals("default_theme_64"))
                                || (variant == 1 && !id.equals("default_theme_63"))) continue;
                        File file = new File(folder, id + ".zmtp");
                        if (file.isFile() && file.canRead() && file.length() > 0) found.add(id);
                    }
                    if (!found.isEmpty()) return new Selection(candidate, directory,
                            "verified_local:" + candidate + ";variant=" + directory + ";ids=" + String.join(",", found),
                            Set.copyOf(found));
                }
                // Other products may carry a bundled theme instead of a stand-alone zmtp.
                if (variant > 1 || !root.isDirectory() || !root.canRead()) {
                    return new Selection(candidate, property, "xml_selected:" + candidate
                            + ";resource_availability_unconfirmed", Set.of());
                }
                issue = "zmtp_missing";
            } catch (Exception | LinkageError invalid) {
                issue = "resource_check_" + invalid.getClass().getSimpleName();
            }
        }
        return new Selection(null, null, "native_preserved:" + feature + ";" + issue, Set.of());
    }

    private static String[] features(int index, String primary) {
        return switch (index) {
            case 0 -> new String[]{primary, "nx809j_c_ip_mc_cn"};
            case 1 -> new String[]{primary, "nx809j_c_saga"};
            case 2 -> new String[]{primary, "nx789s_w_ip_mc_cn", "nx789s_c_ip_mc_cn"};
            case 3 -> new String[]{primary, "nx789s_c_ip_mk_cn"};
            case 4 -> new String[]{primary, "nx789s_c_ip_pb_cn", "nx789j_ip_pb_cn"};
            default -> new String[]{primary};
        };
    }

    private static Set<String> themeIds(Resources resources, int xml) throws Exception {
        Set<String> ids = new LinkedHashSet<>();
        try (XmlResourceParser parser = resources.getXml(xml)) {
            for (int event = parser.next(); event != XmlResourceParser.END_DOCUMENT; event = parser.next()) {
                if (event != XmlResourceParser.START_TAG || !"theme".equals(parser.getName())) continue;
                for (int i = 0; i < parser.getAttributeCount(); i++) {
                    if (!"id".equals(parser.getAttributeName(i))) continue;
                    String id = parser.getAttributeValue(i);
                    if (id != null && id.matches("default_theme_[0-9]{1,6}")) ids.add(id);
                }
            }
        }
        return ids;
    }
}

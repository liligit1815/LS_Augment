package ls.augment.com;

import android.net.Uri;
import android.os.Build;

enum FeedbackForm {
    BUG("feedback_bug", "shrcnsqY1Bh7ybSH4x062dDkZGg"),
    IDEA("feedback_idea", "shrcnOsRoPldg4HP49g7FH372w4");

    private static final String HOST = "t14i3o06m5b.feishu.cn";
    final String route;
    private final String path;

    FeedbackForm(String route, String shareId) {
        this.route = route;
        this.path = "/share/base/form/" + shareId;
    }

    static FeedbackForm fromRoute(String route) {
        for (FeedbackForm form : values()) if (form.route.equals(route)) return form;
        return null;
    }

    Uri address() {
        Uri.Builder url = new Uri.Builder().scheme("https").authority(HOST).path(path);
        add(url, "所属产品/模块", "红魔Duo");
        if (this == BUG) {
            add(url, "设备型号", Build.MODEL);
            add(url, "Android 版本", androidVersion());
            add(url, "系统版本", Build.DISPLAY);
            add(url, "APP 版本", BuildConfig.VERSION_NAME);
        }
        return url.build();
    }

    static String androidVersion() {
        String release = Build.VERSION.RELEASE;
        return (available(release) ? "Android " + release.trim() + " " : "") + "(API " + Build.VERSION.SDK_INT + ")";
    }

    private static boolean available(String value) {
        return value != null && !value.isBlank() && !"unknown".equalsIgnoreCase(value.trim());
    }

    private static void add(Uri.Builder url, String question, String answer) {
        if (available(answer)) url.appendQueryParameter("prefill_" + question, answer.trim());
    }

    boolean accepts(Uri url) {
        return url != null && "https".equals(url.getScheme()) && HOST.equals(url.getEncodedAuthority())
                && path.equals(url.getEncodedPath());
    }

    // Public mobile forms negotiate a guest session through both exact Feishu account endpoints.
    // A guest hop can navigate, but it never acquires a native file chooser.
    boolean allowsNavigation(Uri url) {
        if (accepts(url)) return true;
        if (url == null || !"https".equals(url.getScheme())
                || !("accounts.feishu.cn".equals(url.getEncodedAuthority()) || "login.feishu.cn".equals(url.getEncodedAuthority()))
                || !"/accounts/page/login".equals(url.getEncodedPath())
                || !"1".equals(url.getQueryParameter("with_guest"))) return false;
        String destination = url.getQueryParameter("redirect_uri");
        return destination != null && accepts(Uri.parse(destination));
    }
}

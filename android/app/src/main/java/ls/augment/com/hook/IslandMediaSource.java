package ls.augment.com.hook;

import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.Context;
import android.os.Build;
import android.os.PowerManager;

/** The selected controller and the OEM card are rechecked by the calling host. */
final class IslandMediaSource {
    private IslandMediaSource() { }

    static boolean interactive(Context context) {
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        PowerManager power = context.getSystemService(PowerManager.class);
        return keyguard != null && !keyguard.isKeyguardLocked() && power != null && power.isInteractive();
    }

    static boolean trusted(Context context, PendingIntent intent, String pkg, int user) throws Exception {
        if (intent == null || !intent.isActivity() || pkg == null || !pkg.equals(intent.getCreatorPackage())) return false;
        int uid = context.getPackageManager().getApplicationInfo(pkg, 0).uid;
        return uid >= 0 && uid / 100000 == user && uid == intent.getCreatorUid();
    }

    static void submit(Context context, PendingIntent intent, boolean fromSession) throws PendingIntent.CanceledException {
        ActivityOptions options = ActivityOptions.makeBasic();
        options.setPendingIntentBackgroundActivityStartMode(Build.VERSION.SDK_INT >= 36
                ? ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                : ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
        intent.send(context, 0, null, null, null, null, options.toBundle());
        // Submission is observable here. The eventual foreground activity is not.
        HookTelemetry.event("ISLAND", fromSession ? "session_submitted" : "media_data_submitted");
    }
}

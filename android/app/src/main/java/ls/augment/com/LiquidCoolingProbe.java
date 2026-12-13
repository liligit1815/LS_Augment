package ls.augment.com;

import android.os.Bundle;

/** Read-only proof for the extra speed command. No paths or shell input from callers. */
final class LiquidCoolingProbe {
    private LiquidCoolingProbe() {}
    private static final String SCRIPT =
            "note=/sys/module/awp1921/notes/.note.gnu.build-id\n"
            + "test -r \"$note\" && test -r /proc/driver/micropump/enable && test -r /proc/driver/micropump/speed || exit 1\n"
            + "od -An -v -tx1 \"$note\" | tr -d ' \\n'; echo\n"
            + "for f in /vendor_dlkm/lib/modules/awp1921.ko /vendor_dlkm/lib/modules/16k-mode/awp1921.ko "
            + "/vendor/lib/modules/awp1921.ko /vendor/lib/modules/16k-mode/awp1921.ko; do\n"
            + "  if [ -f \"$f\" ]; then sha256sum \"$f\" | cut -d ' ' -f 1; fi\n"
            + "done";

    static Bundle read(){
        RootShell.Result result=RootShell.run(SCRIPT,null,5,1024);
        boolean verified=result.isSuccess() && LiquidCoolingPolicy.verifiedDriver(result.output);
        Bundle reply=new Bundle();
        reply.putBoolean("verified",verified);
        reply.putString("state",verified?"verified":result.isSuccess()?"unknown_driver":"proof_unavailable");
        return reply;
    }
}

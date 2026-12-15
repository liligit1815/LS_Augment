package ls.augment.com;

import android.os.Bundle;

/** Read-only proof for the extra speed command. No paths or shell input from callers. */
final class LiquidCoolingProbe {
    private LiquidCoolingProbe() {}
    private static final String SCRIPT =
            "note=/sys/module/awp1921/notes/.note.gnu.build-id\n"
            + "test -r /proc/driver/micropump/enable && test -r /proc/driver/micropump/speed || exit 21\n"
            + "test -r \"$note\" && id=$(od -An -v -tx1 \"$note\") || exit 22\n"
            + "printf '%s' \"$id\" | tr -d ' \\n' || exit 22; echo\n"
            + "found=0\n"
            + "for f in /vendor_dlkm/lib/modules/awp1921.ko /vendor_dlkm/lib/modules/16k-mode/awp1921.ko "
            + "/vendor/lib/modules/awp1921.ko /vendor/lib/modules/16k-mode/awp1921.ko "
            + "/lib/modules/awp1921.ko /lib/modules/$(uname -r)_16k/awp1921.ko; do\n"
            + "  if [ -f \"$f\" ] && [ -r \"$f\" ] && hash=$(sha256sum \"$f\" 2>/dev/null); then echo \"${hash%% *}\"; found=1; fi\n"
            + "done\n"
            + "test \"$found\" = 1 || exit 23";

    static Bundle read(boolean profiles){
        return classify(RootShell.run(SCRIPT,null,5,1024),profiles);
    }

    static Bundle classify(RootShell.Result result,boolean profiles){
        Bundle reply=new Bundle();
        reply.putBoolean("verified",false);
        reply.putString("state","proof_unavailable");
        if(!result.isSuccess()){
            reply.putString("reason",result.timedOut?"root_timeout":switch(result.exitCode){
                case 21 -> "pump_nodes_unreadable";
                case 22 -> "build_id_unreadable";
                case 23 -> "module_unreadable";
                default -> "root_probe_failed";
            });
            return reply;
        }
        // Never treat partial output, shell diagnostics or a missing hash as an unknown driver.
        if(result.capture==null||!result.capture.reliable()
                ||!LiquidCoolingPolicy.completeProof(result.output)){
            reply.putString("reason","incomplete_proof");
            return reply;
        }
        LiquidCoolingPolicy.Driver driver=LiquidCoolingPolicy.driver(result.output);
        // A still-running older controller only understands the 29-step readback rule.
        boolean verified=driver.verified()&&(profiles||driver==LiquidCoolingPolicy.Driver.STEPS_29);
        reply.putBoolean("verified",verified);
        reply.putString("state",verified?"verified":"unknown_driver");
        reply.putString("reason",verified?driver.name():driver.verified()?"old_controller":"unmatched_pair");
        if(profiles)reply.putString("evidence",result.output);
        return reply;
    }

    static String describe(){
        Bundle reply=read(true);
        return "state="+reply.getString("state")+";reason="+reply.getString("reason")
                +";note_and_hashes="+reply.getString("evidence","").replace("\r","").replace('\n',';');
    }
}

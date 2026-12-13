package ls.augment.com;

/** Flow speed only. Pump enable, frequency and temporary turbo belong to the OEM. */
public final class LiquidCoolingPolicy {
    public static final String CAPABILITY="ls_augment_liquid_capability";
    public static final String STATE="ls_augment_liquid_state";
    public static final String ENABLE="/proc/driver/micropump/enable";
    public static final String SPEED="/proc/driver/micropump/speed";
    public static final int EXTREME=4;

    private LiquidCoolingPolicy() {}

    public static String nativeSpeed(String mode) {
        if ("low".equals(mode)) return "60";
        if ("mid".equals(mode)) return "70";
        if ("fast".equals(mode)) return "80";
        return "";
    }

    public static String target(int level, boolean verifiedMaximum) {
        return switch (level) {
            case 1 -> nativeSpeed("low");
            case 2 -> nativeSpeed("mid");
            case 3 -> nativeSpeed("fast");
            case EXTREME -> verifiedMaximum ? "90" : "";
            default -> "";
        };
    }

    public static boolean matches(String command, String observed, boolean verifiedDriver) {
        // AWP1921 uses 29 steps for 0..90. Only 60 and 80 have special calibrated
        // profiles. The generic 70 command returns floor(floor(70*29/90)*90/29).
        return !command.isEmpty() && (command.equals(observed)
                || (verifiedDriver && "70".equals(command) && "68".equals(observed)));
    }

    public static String receipt(int version,int boot,String state) {
        return version+"/"+boot+"/"+state;
    }

    public static String capability(String receipt,int version,int boot) {
        String prefix=receipt(version,boot,"");
        return boot>=0 && receipt!=null && receipt.startsWith(prefix) ? receipt.substring(prefix.length()) : "";
    }

    /** Match the running GNU build ID and the corresponding on-disk module as a pair. */
    public static boolean verifiedDriver(String evidence) {
        if (evidence==null) return false;
        String[] lines=evidence.trim().split("\\r?\\n");
        if (lines.length<2) return false;
        String sha=switch (lines[0]) {
            case "040000001400000003000000474e55003e3e001fa61202be18ba3b7379dd0cd2ca77de69"
                    -> "1c9899c6c5ced65fa84fc6d81cadbcf53b68c5f96cfc48f03c3bb2c8cae6e940";
            case "040000001400000003000000474e55007b54f81e2f849488acd670b94056b4804d0955b0"
                    -> "d69c7064b850493998d0a203fc6f34c4455ae02e1d7939965dcb5e38aac92e2b";
            default -> "";
        };
        if (sha.isEmpty()) return false;
        for (int i=1;i<lines.length;i++) if (sha.equals(lines[i])) return true;
        return false;
    }
}

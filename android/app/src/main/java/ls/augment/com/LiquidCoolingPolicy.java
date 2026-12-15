package ls.augment.com;

/** Flow speed only. Pump enable, frequency and temporary turbo belong to the OEM. */
public final class LiquidCoolingPolicy {
    public static final String CAPABILITY="ls_augment_liquid_capability";
    public static final String STATE="ls_augment_liquid_state";
    public static final String PROOF="ls_augment_liquid_proof";
    public static final String PROFILE_REQUEST="flow_profiles_v1";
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

    // Numbers describe the driver's internal top code, not pump RPM.
    public enum Driver {
        UNKNOWN, STEPS_29, STEPS_27;

        public boolean verified(){return this!=UNKNOWN;}
    }

    public static String target(int level, Driver driver) {
        return switch (level) {
            case 1 -> nativeSpeed("low");
            case 2 -> nativeSpeed("mid");
            case 3 -> nativeSpeed("fast");
            case EXTREME -> driver.verified() ? "90" : "";
            default -> "";
        };
    }

    public static boolean matches(String command, String observed, Driver driver) {
        // 60 and 80 use the OEM's special profiles. For generic requests, 70
        // quantizes to 22 -> 68 on the 29-step driver and 21 -> 70 on 27-step.
        return !command.isEmpty() && (command.equals(observed)
                || (driver==Driver.STEPS_29 && "70".equals(command) && "68".equals(observed)));
    }

    public static String receipt(int version,int boot,String state) {
        return version+"/"+boot+"/"+state;
    }

    public static String capability(String receipt,int version,int boot) {
        String prefix=receipt(version,boot,"");
        return boot>=0 && receipt!=null && receipt.startsWith(prefix) ? receipt.substring(prefix.length()) : "";
    }

    static boolean completeProof(String evidence) {
        return evidence!=null && evidence.matches("[0-9a-f]{32,192}(\\r?\\n[0-9a-f]{64}){1,6}");
    }

    /** Match the running GNU build ID and the corresponding on-disk module as a pair. */
    public static Driver driver(String evidence) {
        if (!completeProof(evidence)) return Driver.UNKNOWN;
        String[] lines=evidence.split("\\r?\\n");
        String sha;
        Driver profile;
        switch(lines[0]) {
            case "040000001400000003000000474e55003e3e001fa61202be18ba3b7379dd0cd2ca77de69" -> {
                sha="1c9899c6c5ced65fa84fc6d81cadbcf53b68c5f96cfc48f03c3bb2c8cae6e940";
                profile=Driver.STEPS_29;
            }
            case "040000001400000003000000474e55007b54f81e2f849488acd670b94056b4804d0955b0" -> {
                sha="d69c7064b850493998d0a203fc6f34c4455ae02e1d7939965dcb5e38aac92e2b";
                profile=Driver.STEPS_29;
            }
            case "040000001400000003000000474e5500d99d5500dda8d94ef93884cb670a29555ca99b08" -> {
                sha="9c9ca020eee497fb7c238fb3fe07a2f93a49e1751a392d6a22b21b4b4de819c4";
                profile=Driver.STEPS_27;
            }
            default -> {return Driver.UNKNOWN;}
        }
        for(int i=1;i<lines.length;i++)if(sha.equals(lines[i]))return profile;
        return Driver.UNKNOWN;
    }
}

package ls.augment.com;

/** One-shot requests. No stored override, boot action, arbitrary threshold or driver command. */
public final class ChargeProtection {
    public static final String MODULE="ls.augment.com",HOST="com.zte.powersavemode";
    public static final String ACTION=MODULE+".action.CHARGE_PROTECTION",PERMISSION=MODULE+".CHARGE_CONTROL";
    public static final String EXPECTED="expected",AT="elapsed",MODE="mode",SEPARATION="separation",
            AUTO="automatic",THRESHOLD="threshold";
    public static final int READ=-1,OFF=0,SMART=1,LIMIT_80=2;
    public static final int UNAVAILABLE=0,OK=1,STALE=2,RESTORED=3,UNCERTAIN=4,UNSUPPORTED=5;
    public static final long VALID_MS=5000L;

    public static boolean editable(int mode){return mode==OFF||mode==LIMIT_80;}
    public static boolean fresh(long now,long at){return at>0&&at<=now&&now-at<VALID_MS;}
    private ChargeProtection(){}
}

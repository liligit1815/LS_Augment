package ls.augment.regression.island;

/** Command admission only; no I/O and no Android dependency. Used by the actual fixture. */
final class IslandFixtureProtocol {
    static final int REJECT=0,ACCEPT=1,EXPIRED=2;
    private IslandFixtureProtocol(){}
    static boolean identity(String value){return value!=null&&value.matches("[a-f0-9]{32}");}
    static boolean known(String c){return "play".equals(c)||"pause".equals(c)||"stop".equals(c)||"release".equals(c)||"metadata".equals(c)
            ||"notice-expiry".equals(c)||"notice-click".equals(c)||"download".equals(c)||"download-update".equals(c)
            ||"notice-short".equals(c)||"notice-long".equals(c)||"call-incoming".equals(c)||"call-active".equals(c)||"call-end".equals(c)
            ||"notice-reply-peer".equals(c)||"published-start".equals(c)||"published-update".equals(c)||"published-end".equals(c)
            ||"order-start".equals(c)||"order-update".equals(c)||"order-end".equals(c)
            ||"layout-progress".equals(c)||"layout-update".equals(c)||"layout-unknown".equals(c)||"layout-clear".equals(c)||"layout-fractional".equals(c)
            ||"ongoing-start".equals(c)||"ongoing-update".equals(c)||"ongoing-static".equals(c)||"ongoing-remove".equals(c)
            ||"toast-show".equals(c)||"toast-update".equals(c)||"toast-filter".equals(c)||"toast-repeat".equals(c)||"toast-cancel".equals(c)
            ||"download-remove".equals(c)||"notice-reply".equals(c)||"notice-remove".equals(c)||"finish".equals(c)||"observe".equals(c);}
    static int admit(String run,String secret,int sequence,long deadline,boolean closed,
            String receivedRun,String receivedSecret,int next,String command,long now){
        if(closed||!identity(run)||!identity(secret)||!run.equals(receivedRun)||!secret.equals(receivedSecret)
                ||sequence<0||sequence>=Integer.MAX_VALUE||next!=sequence+1||!known(command))return REJECT;
        return now>=deadline?EXPIRED:ACCEPT;
    }
    static long notificationTimeout(long deadline,long now){return Math.max(1,deadline-now);}
    static boolean allowedInMode(boolean notificationsOnly,String command){
        return known(command)&&(!notificationsOnly||!("play".equals(command)||"pause".equals(command)||"stop".equals(command)||"metadata".equals(command)));
    }
}

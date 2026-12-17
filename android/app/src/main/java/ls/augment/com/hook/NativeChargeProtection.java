package ls.augment.com.hook;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import ls.augment.com.ChargeProtection;

/** The same setting and ByUser methods used by the OEM's power settings screen. */
final class NativeChargeProtection {
    private final Method supported,instance,get,set,off,limit;
    private final Field manager,service;
    final Method send;
    private final ThreadLocal<Receipt> pending=new ThreadLocal<>();

    NativeChargeProtection(Class<?> tool,Class<?> features,Class<?> managerType,Class<?> serviceType)
            throws ReflectiveOperationException {
        supported=HookCompatibility.method(features,boolean.class,true,new String[]{"isSupportChargeProtection"});
        instance=HookCompatibility.method(tool,tool,true,new String[]{"getInstance"});
        get=method(tool,int.class,"getChargeProtection");
        set=method(tool,void.class,"setChargeProtection",int.class);
        off=method(tool,void.class,"sendChargeProtectionOffCmdByUser");
        limit=method(tool,void.class,"sendChargeProtectionThreshold80CmdByUser");
        manager=HookCompatibility.field(tool,managerType,false,"mZteLddCmdManager");
        service=HookCompatibility.field(managerType,serviceType,false,"mService");
        send=method(managerType,boolean.class,"sendCmd",int.class,int.class,int.class,String.class);
        if(!"charge_protection".equals(HookCompatibility.field(tool,String.class,true,"CHARGE_PROTECTION").get(null)))
            throw new NoSuchFieldException("CHARGE_PROTECTION key");
        constant(tool,"CHARGE_PROTECTION_OFF",ChargeProtection.OFF);
        constant(tool,"CHARGE_PROTECTION_THRESHOLD_80",ChargeProtection.LIMIT_80);
        constant(tool,"CHARGE_PROTECTION_SMART",ChargeProtection.SMART);
        constant(tool,"ZTE_LDD_CMD_USER_SET",103);
        constant(tool,"ZTE_LDD_CMD_TYPE_5",5);
        constant(tool,"ZTE_LDD_CMD_TYPE_6",6);
        constant(tool,"ZTE_LDD_CMD_CHARGE_PROTECTION_OFF",ChargeProtection.OFF);
        constant(tool,"ZTE_LDD_CMD_CHARGE_PROTECTION_80",ChargeProtection.LIMIT_80);
    }

    private static void constant(Class<?> type,String name,int expected)throws ReflectiveOperationException{
        if(HookCompatibility.field(type,int.class,true,name).getInt(null)!=expected)
            throw new NoSuchFieldException(name+" value");
    }
    private static Method method(Class<?> owner,Class<?> result,String name,Class<?>...args)throws NoSuchMethodException{
        return HookCompatibility.inheritedMethod(owner,result,false,new String[]{name},args);
    }

    int mode()throws ReflectiveOperationException{
        if(!Boolean.TRUE.equals(supported.invoke(null)))return ChargeProtection.READ;
        Object tool=instance.invoke(null);
        if(tool==null)return ChargeProtection.READ;
        Object target=manager.get(tool);
        if(target==null||service.get(target)==null)throw new IllegalStateException("LDD service unavailable");
        return (Integer)get.invoke(tool);
    }

    // The OEM wrappers swallow failures. Observe only the two synchronous calls
    // belonging to this request. Never modify an argument or a service result.
    private static final class Receipt {
        final Object target;
        final int mode;
        boolean first,second,failed;
        Receipt(Object target,int mode){this.target=target;this.mode=mode;}
    }
    void observe(Object target,Object type,Object command,Object value,Object success){
        Receipt receipt=pending.get();
        if(receipt==null||target!=receipt.target||!Integer.valueOf(103).equals(command)
                ||!Integer.valueOf(receipt.mode).equals(value))return;
        if(Integer.valueOf(5).equals(type))receipt.first=true;
        else if(Integer.valueOf(6).equals(type))receipt.second=true;
        else return;
        if(!Boolean.TRUE.equals(success))receipt.failed=true;
    }

    private boolean apply(Object tool,int desired)throws ReflectiveOperationException{
        set.invoke(tool,desired);
        if((Integer)get.invoke(tool)!=desired)return false;
        Receipt receipt=new Receipt(manager.get(tool),desired);
        pending.set(receipt);
        try{(desired==ChargeProtection.OFF?off:limit).invoke(tool);}
        finally{pending.remove();}
        return receipt.first&&receipt.second&&!receipt.failed&&(Integer)get.invoke(tool)==desired;
    }

    int change(int expected)throws ReflectiveOperationException{
        if(!ChargeProtection.editable(expected)||mode()!=expected)return ChargeProtection.STALE;
        Object tool=instance.invoke(null);
        int desired=expected==ChargeProtection.LIMIT_80?ChargeProtection.OFF:ChargeProtection.LIMIT_80;
        try{
            if(apply(tool,desired))return ChargeProtection.OK;
        }catch(ReflectiveOperationException|RuntimeException failed){
            // The setter may already have persisted its first step.
        }
        // Restore through both OEM paths only while our attempted value is still current.
        if((Integer)get.invoke(tool)==desired&&apply(tool,expected))return ChargeProtection.RESTORED;
        return ChargeProtection.UNCERTAIN;
    }
}

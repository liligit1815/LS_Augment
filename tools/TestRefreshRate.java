package ls.augment.com;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import ls.augment.com.ModuleSystemSettings.Address;
import ls.augment.com.ModuleSystemSettings.Engine;
import ls.augment.com.ModuleSystemSettings.Record;
import ls.augment.com.RefreshRateState.Selection;

/** Offline controller fixtures. No Android calls, Root access, or device mutations. */
public final class TestRefreshRate {
    private static final Address MODE = new Address(0, "system", RefreshRateState.MODE);
    private static final Address LOCK = new Address(0, "system", RefreshRateState.LOCK);
    private static final String ALL = "auto,60,90,120,144,165";
    private static final float[] MODES = {60.000004f, 165, 144.00002f, 120.00001f, 90};
    private static final String HEADER = "0\n0\nService ZteScreenRefreshRate: found\n";
    private static int checks;
    private static void check(boolean pass, String message) {
        checks++;
        if (!pass) throw new AssertionError(message);
    }

    private static class Device implements ModuleSystemSettings.Store, ModuleSystemSettings.Io {
        final Engine engine = new Engine(this, this, 0);
        final List<String> writes = new ArrayList<>();
        Map<String, String> disk = new LinkedHashMap<>();
        final Map<Address, String> nativeValues = new LinkedHashMap<>();
        String table = ALL;
        float[] rates = MODES;
        int fail = -1, ignored = -1, failCommit = -1, commits, throwAfter = -1;
        Device(String mode, String lock) {
            if (mode != null) nativeValues.put(MODE, mode);
            if (lock != null) nativeValues.put(LOCK, lock);
        }
        public Map<String, String> load() { return new LinkedHashMap<>(disk); }
        public boolean commit(Map<String, String> data) {
            if (++commits == failCommit) return false;
            disk = new LinkedHashMap<>(data);
            return true;
        }
        public ModuleSystemSettings.Read read(Address key) {
            return new ModuleSystemSettings.Read(true, nativeValues.get(key));
        }
        public boolean write(Address key, String value) {
            check(LOCK.equals(key) || MODE.equals(key), "unexpected write outside OEM pair");
            check(disk.containsKey(key.id()), "every native write must follow a durable record");
            writes.add(key.key + "=" + value);
            if (writes.size() == fail) return false;
            if (writes.size() == ignored) return true;
            if (value == null) nativeValues.remove(key); else nativeValues.put(key, value);
            if (writes.size() == throwAfter) throw new IllegalStateException("transport lost");
            return true;
        }
        Selection current() { return new Selection(nativeValues.get(MODE), nativeValues.get(LOCK)); }
        public RefreshRateState refresh() { return RefreshRateState.inspect(table, current(), 1216, 2688, rates); }
        boolean apply(Selection next) { return new RefreshRateTransaction(engine).apply(refresh(), next).success; }
        boolean set(int hz) { return apply(hz == 0 ? RefreshRateState.AUTO : refresh().lockAt(hz)); }
    }

    private static void capabilities() {
        String text = HEADER + "unrelated=1\nall_refresh_rate=" + ALL + "\nrefresh_rate_mode=5\nlock_refresh_rate=1\n";
        RefreshRateState actual = RefreshRateDevice.parse(text, 1216, 2688, MODES);
        check(actual.choices().equals(List.of(60, 90, 120, 144, 165)), "native list and physical modes intersect");
        check(actual.selection().hz() == 165 && actual.selection().locked(), "fixed OEM mode 5 despite shuffled mode IDs");
        for (String malformed : List.of(text.replace("0\n0\n","2000\n0\n"), text.replace("0\n0\n","0\n10\n"),
                text.replace("found","not found"),text.replace("5\nlock","9\nlock"), text.replace("=1\n","=null\n"),
                text+"refresh_rate_mode=5\n", text+"lock_refresh_rate=0\n", text+"all_refresh_rate="+ALL,
                "0\n0\n", HEADER, text.replace(ALL,"auto,60,60,165"),text.replace(ALL,"auto,120,90,165"),
                text.replace(ALL,"auto,60,165,"),text.replace(ALL,"auto,60,0165"), text.replace(ALL,"60,165"),
                text.replace(ALL,"auto,60,165.0"),text.replace(ALL,"auto,60,165;id"))) {
            check(!RefreshRateDevice.parse(malformed, 1216, 2688, MODES).available(),"reject ambiguous probe");
        }
        check(!RefreshRateDevice.parse(text, 0, 2688, MODES).available(),"missing resolution");
        check(!RefreshRateDevice.parse(text,1216,2688,new float[]{Float.NaN, Float.POSITIVE_INFINITY}).available(),"bad rates");
        Device sparse = new Device("0", null);
        sparse.table = "auto,60,120,144,165";
        check(sparse.refresh().lockAt(120).mode().equals("3") && sparse.refresh().lockAt(165).mode().equals("5"),
                "a missing 90 Hz must not renumber the OEM controller");
        sparse.rates = new float[]{59.94f, 120, 144, 164.5f};
        check(sparse.refresh().choices().equals(List.of(60,120,144)), "no 165 without matching physical mode");
        check(!sparse.apply(new Selection("5","1")) && sparse.writes.isEmpty(),"never trust a forged unsupported mode");
        sparse.rates = MODES;
        sparse.table = "auto,60,90,120,144";
        check(!sparse.apply(new Selection("5","1")) && sparse.writes.isEmpty(),"no 165 without OEM list");
        check(!sparse.apply(new Selection("3","0")) && !sparse.apply(new Selection("0","1")),"no arbitrary mode/flag pair");
        check(!sparse.apply(new Selection("5;id","1")) && !sparse.apply(new Selection("01","1")),"reject malformed requests");
        check(!sparse.engine.put(Map.of(MODE,"1")).success && !sparse.engine.put(Map.of(LOCK,"1")).success,
                "generic setting adapter cannot bypass the capability check");
        RefreshRateState expected = sparse.refresh();
        sparse.nativeValues.put(MODE,"3");
        check(!new RefreshRateTransaction(sparse.engine).apply(expected,expected.lockAt(144)).success
                && sparse.writes.isEmpty(),"stale dialog must not overwrite a later selection");
        check(!new RefreshRateTransaction(new Engine(sparse, sparse, 10)).apply(sparse.refresh(),expected.lockAt(144)).success,
                "work profile cannot use owner settings");
        Device old = new Device("3", "0");
        old.table = null;
        check(old.refresh().legacy() && old.apply(old.refresh().toggle(true)), "preserve the verified legacy switch");
        check(old.writes.equals(List.of("lock_refresh_rate=1")) && !old.apply(RefreshRateState.AUTO), "legacy never writes a mode");
        check(old.engine.restore().success && old.current().equals(new Selection("3","0")), "legacy single-key restore");
        check(!RefreshRateDevice.parse(HEADER+"refresh_rate_mode=3\n",1216,2688,MODES).available(),
                "no fabricated legacy switch when neither a lock nor a table exists");
        check(!RefreshRateDevice.parse(HEADER+"refresh_rate_mode=5\nlock_refresh_rate=0\n",1216,2688,MODES).available(),
                "no 165 through the legacy switch without a verified table");
        check(!RefreshRateDevice.parse(HEADER+"all_refresh_rate=\nlock_refresh_rate=1\n",1216,2688,MODES).available(),
                "an empty table is not a legacy capability");
        check(!RefreshRateState.validValue("not_an_oem_key", null) && !RefreshRateState.validValue("refresh_rate_mode","6")
                && !RefreshRateState.validValue("lock_refresh_rate","2"),"root and selection use the same closed value ranges");
    }

    private static void transactions() {
        for (String baseline : new String[]{null,"0","1","2","3","4","5"}) {
            for (String lock : new String[]{null,"0","1"}) {
                for (int hz : new int[]{0,60,90,120,144,165}) {
                    Device d = new Device(baseline,lock);
                    Selection original = d.current();
                    check(d.set(hz), "all verified modes, including smart");
                    check(d.current().hz()==hz && (hz==0 ? d.current().lock()==null : d.current().locked()),"paired output");
                    int count = d.writes.size();
                    check(d.set(hz) && count==d.writes.size(),"idempotent choice");
                    check(d.set(144) && d.set(165) && d.apply(d.refresh().toggle(false))
                            && d.current().equals(new Selection("5","0")), "unlock preserves the selected mode");
                    check(d.set(0) && d.set(120), "change choices multiple times");
                    check(d.engine.restore().success && d.current().equals(original) && d.disk.isEmpty(), "exact first-write restoration");
                    check(d.engine.restore().success && d.disk.isEmpty(),"repeat reset");
                }
            }
        }
        Device fromAuto = new Device("0",null);
        check(fromAuto.set(165) && fromAuto.writes.equals(List.of("refresh_rate_mode=5","lock_refresh_rate=1")),"mode before lock");
        check(fromAuto.set(0) && fromAuto.writes.subList(2,4).equals(List.of("lock_refresh_rate=null","refresh_rate_mode=0")),
                "disable lock before entering auto");
        Device noStore = new Device("0",null);
        noStore.failCommit = 1;
        check(!noStore.set(165) && noStore.writes.isEmpty(),"failure to journal must not modify anything");
        for (int step : new int[]{1,2}) for (int fault=0; fault<3; fault++) {
            Device d = new Device("0",null);
            if (fault==0) d.fail=step;
            else if(fault==1) d.ignored=step;
            else d.throwAfter=step;
            check(!d.set(165) && d.current().equals(RefreshRateState.AUTO) && d.disk.isEmpty(),
                    "first/second write failed, ignored or interrupted must roll back");
        }
        Device retry = new Device("0",null);
        retry.ignored=2; retry.fail=3;
        check(!retry.set(165) && retry.disk.size()==2 && retry.current().mode().equals("5"),"failed rollback keeps both records");
        check(retry.engine.restore().success && retry.current().equals(RefreshRateState.AUTO) && retry.disk.isEmpty(),"reset can finish a partial write");
        Device prior = new Device("4","0");
        check(prior.set(120),"prior setup");
        Map<String,String> journal = prior.load();
        prior.fail=prior.writes.size()+2;
        check(!prior.set(0) && prior.current().equals(new Selection("3","1")) && prior.disk.equals(journal),"restore previous journal after partial edit");
        Device changed = new Device("4","1");
        check(changed.set(120) && changed.set(0),"prepare later external edit");
        changed.nativeValues.put(MODE,"3");
        check(changed.engine.restore().reviewRequired && changed.current().equals(new Selection("3", null))
                && changed.disk.size()==2,"external mode prevents partial lock restore");
        Device ota = new Device("5","1");
        check(ota.set(0),"release lock before OTA");
        ota.rates=new float[]{60,90,120,144};
        check(ota.engine.restore().reviewRequired && ota.current().equals(RefreshRateState.AUTO),"never restore 165 after removal");
        check(!ota.engine.restoreOne(MODE).success && !ota.engine.restoreOne(LOCK).success,"no partial single-key reset");
        Device race = new Device("0",null) {
            @Override public boolean write(Address key, String value) {
                boolean result=super.write(key,value);
                if (writes.size()==2) nativeValues.put(MODE,"4");
                return result;
            }
        };
        check(!race.set(165) && race.current().equals(new Selection("4",null)),"rollback preserves unrelated concurrent edit");
        check(race.engine.restore().reviewRequired && race.current().mode().equals("4"),"later reset protects external edit");
        Device interrupted = new Device("0",null);
        interrupted.disk.put(MODE.id(),new Record(MODE,true,"0","0","5").encode());
        interrupted.disk.put(LOCK.id(),new Record(LOCK,true,null,null,"1").encode());
        interrupted.nativeValues.put(MODE,"5");
        check(interrupted.engine.restore().success && Objects.equals(interrupted.current(),RefreshRateState.AUTO),"restart after journal and first write");
        Device racedCommit = new Device("0",null) {
            @Override public boolean commit(Map<String,String> records) {
                boolean saved=super.commit(records);
                if (commits==1) nativeValues.put(MODE,"4");
                return saved;
            }
        };
        check(!racedCommit.set(165) && racedCommit.writes.isEmpty() && racedCommit.disk.isEmpty()
                && racedCommit.current().mode().equals("4"),"native change during commit cancels the stale request");
        Device resetCrash = new Device("0",null) {
            @Override public boolean write(Address key, String value) {
                boolean ok=super.write(key,value);
                if (writes.size()==3) throw new SimulatedProcessDeath();
                return ok;
            }
        };
        check(resetCrash.set(165),"prepare interrupted reset");
        try { resetCrash.engine.restore(); throw new AssertionError("expected process interruption"); }
        catch (SimulatedProcessDeath expected) { }
        check(resetCrash.current().equals(new Selection("5",null)) && resetCrash.disk.size()==2,"interrupted reset retains journal");
        check(resetCrash.engine.restore().success && resetCrash.current().equals(RefreshRateState.AUTO)
                && resetCrash.disk.isEmpty(),"reset can resume between native writes");
        Device noResetJournal = new Device("0",null);
        check(noResetJournal.set(165),"prepare reset write fence");
        noResetJournal.failCommit = noResetJournal.commits+1;
        check(!noResetJournal.engine.restore().success && noResetJournal.writes.size()==2
                && noResetJournal.disk.size()==2,"reset must journal before restoring either setting");
        long beforeReset = ResetWriteFence.generation();
        ResetWriteFence.begin();
        ResetWriteFence.end();
        check(!ModuleSystemSettings.setRefreshRate(null,beforeReset,noStore.refresh(),noStore.refresh().lockAt(144)).success,
                "pre-reset confirmation rejected before any context access");
    }

    private static final class SimulatedProcessDeath extends Error {}

    public static void main(String[] args) {
        capabilities();
        transactions();
        System.out.println("PASS RefreshRate: " + checks + " checks (offline OEM settings fixtures)");
    }
}

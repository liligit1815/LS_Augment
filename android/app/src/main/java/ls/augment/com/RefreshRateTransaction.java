package ls.augment.com;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import ls.augment.com.ModuleSystemSettings.Address;
import ls.augment.com.ModuleSystemSettings.Engine;
import ls.augment.com.ModuleSystemSettings.Record;
import ls.augment.com.ModuleSystemSettings.RestoreResult;
import ls.augment.com.ModuleSystemSettings.WriteResult;
import ls.augment.com.RefreshRateState.Selection;

/** A choice changes two native settings. Journal and recover them as a pair, even across process death. */
final class RefreshRateTransaction {
    // Journal-only tag. The same native pair (0,1) can point at a different maximum after
    // a panel/firmware update. Never send this tag to Settings, or guess the old maximum.
    private static final String ORIGINAL_MAX_200 = "0@200";
    private final Engine engine;
    private final Address mode, lock;

    RefreshRateTransaction(Engine engine) {
        this.engine = engine;
        mode = new Address(engine.ownerUser, "system", RefreshRateState.MODE);
        lock = new Address(engine.ownerUser, "system", RefreshRateState.LOCK);
    }

    WriteResult apply(RefreshRateState expected, Selection next) {
        if (engine.ownerUser != 0 || !expected.allows(next))
            return new WriteResult(false, "此设备不支持所选刷新率");
        Map<String, String> prior = engine.validatedRecords();
        RefreshRateState before = engine.io.refresh();
        if (!before.equals(expected)) return new WriteResult(false, "刷新率设置或可用档位已变化，请重新选择");
        if (next.equals(before.selection())) return new WriteResult(true, "设置未变");
        Map<String, String> pending = new LinkedHashMap<>(prior);
        if (before.legacy() && prior.containsKey(mode.id()))
            return new WriteResult(false, "原厂档位表已变化，未覆盖已有的恢复记录");
        if (!before.legacy()) {
            String initial = before.targetHz(before.selection()) == 200 ? ORIGINAL_MAX_200 : before.selection().mode();
            stage(pending, mode, before.selection().mode(), next.mode(), initial);
        }
        stage(pending, lock, before.selection().lock(), next.lock());
        if (!engine.store.commit(pending)) return new WriteResult(false, "无法保存原刷新率，未修改");
        if (!engine.io.refresh().equals(before)) {
            return new WriteResult(false, engine.store.commit(prior)
                    ? "系统设置已变化，未修改" : "系统设置已变化，恢复记录待核验");
        }

        WriteResult result = change(before, next);
        if (!result.success) {
            if (engine.io.refresh().equals(before) && engine.store.commit(prior)) return result;
            return new WriteResult(false, "刷新率未完全应用，请核对当前状态。恢复记录已保留");
        }
        // After both values were confirmed, a subsequent manual change back to the
        // previous pair is an external edit, not an unfinished Duo write.
        if (!before.legacy()) stage(pending, mode, next.mode(), next.mode());
        stage(pending, lock, next.lock(), next.lock());
        if (!engine.store.commit(pending))
            return new WriteResult(false, "设置已写入，恢复记录待核验");
        return result;
    }

    private void stage(Map<String, String> records, Address address, String current, String target) {
        stage(records, address, current, target, current);
    }

    private void stage(Map<String, String> records, Address address, String current, String target, String initial) {
        String previous = records.get(address.id());
        Record old = previous == null ? null : Record.parse(previous);
        if (old != null && !old.originalKnown) throw new IllegalArgumentException("Missing refresh baseline");
        records.put(address.id(), new Record(address, true, old == null ? initial : old.original, current, target).encode());
    }

    /** Standalone lock records from older Duo versions stay on the original reset path. */
    RestoreResult restore(Map<String, String> records) {
        if (!records.containsKey(lock.id()) || engine.ownerUser != 0)
            return new RestoreResult(false, true, 0, "刷新率恢复记录不完整");
        Record m = Record.parse(records.get(mode.id())), l = Record.parse(records.get(lock.id()));
        RefreshRateState current = engine.io.refresh();
        boolean was200 = ORIGINAL_MAX_200.equals(m.original);
        Selection original = new Selection(was200 ? "0" : m.original, l.original);
        if (!m.originalKnown || !l.originalKnown || !current.available())
            return new RestoreResult(false, true, 0, "无法核验原厂刷新率，恢复记录已保留");
        int count = 0;
        if (!current.selection().equals(original)) {
            if (was200 != (current.targetHz(original) == 200)
                    || original.locked() && "0".equals(original.mode()) && !was200 && current.highAutoUnverified())
                return new RestoreResult(false, true, 0, "原厂最高档已变化，未恢复原刷新率锁定");
            if (!current.canRestore(original) || !owned(m, current.selection().mode()) || !owned(l, current.selection().lock()))
                return new RestoreResult(false, true, 0, "刷新率已另行修改或原档位已不可用，未覆盖");
            // Reset itself can be interrupted between its two writes. Persist its exact
            // starting pair and destination before touching either setting.
            Map<String, String> restoring = new LinkedHashMap<>(records);
            stage(restoring, mode, current.selection().mode(), original.mode());
            stage(restoring, lock, current.selection().lock(), original.lock());
            if (!engine.store.commit(restoring)) return new RestoreResult(false, false, 0, "无法记录刷新率恢复操作");
            records.putAll(restoring);
            if (!engine.io.refresh().equals(current)) return new RestoreResult(false, true, 0, "刷新率已变化，未覆盖");
            WriteResult change = change(current, original);
            if (!change.success) return new RestoreResult(false, false, 0, change.message);
            count = (Objects.equals(m.original, current.selection().mode()) ? 0 : 1)
                    + (Objects.equals(l.original, current.selection().lock()) ? 0 : 1);
        }
        Map<String, String> remaining = new LinkedHashMap<>(records);
        remaining.remove(mode.id());
        remaining.remove(lock.id());
        if (!engine.store.commit(remaining)) return new RestoreResult(false, false, count, "原刷新率已恢复，记录待清理");
        records.remove(mode.id());
        records.remove(lock.id());
        return new RestoreResult(true, false, count, "");
    }

    private boolean owned(Record record, String value) {
        return Objects.equals(value, record.intended) || Objects.equals(value, record.previous);
    }

    private WriteResult change(RefreshRateState before, Selection next) {
        Selection step = before.selection();
        ArrayList<Address> attempted = new ArrayList<>();
        // Unlock first when returning to auto. Otherwise mode 0 with lock 1 can momentarily
        // select the panel maximum. When locking, set the precise mode before enabling it.
        Address[] order = next.locked() ? new Address[]{mode, lock} : new Address[]{lock, mode};
        try {
            for (Address key : order) {
                String wanted = value(next, key);
                if (Objects.equals(value(step, key), wanted)) continue;
                attempted.add(key);
                boolean written = engine.io.write(key, wanted);
                step = key.equals(mode) ? new Selection(wanted, step.lock()) : new Selection(step.mode(), wanted);
                if (!written || !engine.io.refresh().equals(before.withSelection(step)))
                    return rollback(before, next, attempted);
            }
            int target = before.targetHz(next);
            if (next.locked() && target >= 185) {
                RefreshRateState expected = before.withSelection(next);
                if (!engine.io.confirmActive(expected, target) || !engine.io.refresh().equals(expected))
                    return rollback(before, next, attempted);
            }
            return new WriteResult(true, "已应用");
        } catch (RuntimeException failure) {
            return rollback(before, next, attempted);
        }
    }

    private String value(Selection value, Address key) { return key.equals(mode) ? value.mode() : value.lock(); }

    private WriteResult rollback(RefreshRateState before, Selection next, ArrayList<Address> attempted) {
        Collections.reverse(attempted);
        for (Address key : attempted) {
            RefreshRateState current = engine.io.refresh();
            if (!current.equals(before.withSelection(current.selection()))) break;
            String actual = value(current.selection(), key);
            if (Objects.equals(actual, value(before.selection(), key))) continue;
            if (!Objects.equals(actual, value(next, key))) continue; // never erase a concurrent third value
            if (!engine.io.write(key, value(before.selection(), key))) break;
        }
        return new WriteResult(false, engine.io.refresh().equals(before)
                ? "未确认目标刷新率，已恢复操作前的设置" : "刷新率恢复未完成，已保留恢复记录");
    }
}

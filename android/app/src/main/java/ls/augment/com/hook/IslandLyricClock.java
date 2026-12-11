package ls.augment.com.hook;

/** The sample time and now must both come from elapsedRealtime, never wall time. */
record IslandLyricClock(long position, long sampledAt, float speed, boolean playing) {
    static final IslandLyricClock UNKNOWN = new IslandLyricClock(-1, 0, 0, false);

    long positionAt(long now, long duration) {
        if (position < 0) return -1;
        double media = position;
        if (advancing() && now > sampledAt)
            media += (now - sampledAt) * (double) speed;
        long result = Math.max(0L, (long) media);
        return duration > 0 ? Math.min(result, duration) : result;
    }

    boolean advancing() {
        return playing && position >= 0 && sampledAt > 0 && Float.isFinite(speed) && speed != 0;
    }

    long delayUntil(long current, long next, long duration) {
        if (!advancing() || current < 0) return -1;
        if (speed < 0) return current > 0 ? 100 : -1;
        if (next <= current || (duration > 0 && next > duration)) return -1;
        return Math.max(1L, (long) Math.ceil((next - current) / (double) speed));
    }
}

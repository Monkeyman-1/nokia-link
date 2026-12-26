package link;

/** Counts sets, work and rest. Has no screen in it, and is told the time, so it can be tested. */
final class Gym {
    static final int IDLE = 0, WORK = 1, REST = 2, DONE = 3;
    static final int NOTHING = 0, SOON = 1, CHANGED = 2;

    int sets = 5;
    int work;       // seconds, or 0 to press a key after each set
    int rest = 60;  // seconds

    private int phase = IDLE;
    private int finished;
    private long since;
    private long pausedAt;
    private int warned; // the last second that was counted down aloud

    synchronized int phase() { return phase; }

    synchronized int finished() { return finished; }

    synchronized boolean paused() { return pausedAt != 0; }

    synchronized boolean running() { return phase == WORK || phase == REST; }

    /** How long this phase takes in seconds, or 0 if it ends with a key. */
    private int length() { return phase == WORK ? work : phase == REST ? rest : 0; }

    synchronized void start(long now) {
        finished = 0;
        enter(WORK, now);
    }

    synchronized void reset() {
        phase = IDLE;
        pausedAt = 0;
    }

    private void enter(int p, long at) {
        phase = p;
        since = at;
        pausedAt = 0;
        warned = 0;
    }

    /** Ends the set or the rest now. */
    synchronized void next(long now) {
        if (phase == WORK) {
            finished++;
            enter(finished >= sets ? DONE : rest == 0 ? WORK : REST, now);
        } else if (phase == REST) {
            enter(WORK, now);
        }
    }

    synchronized void pause(long now) {
        if (!running()) return;
        if (pausedAt == 0) {
            pausedAt = now;
        } else {
            since += now - pausedAt;
            pausedAt = 0;
        }
    }

    /** Seconds left, or seconds so far in a set that ends with a key. */
    synchronized int seconds(long now) {
        long gone = Math.max(0, (pausedAt != 0 ? pausedAt : now) - since);
        return length() == 0 ? (int) (gone / 1000) : (int) Math.max(0, (length() * 1000L - gone + 999) / 1000);
    }

    /** Moves on when the time is up. Says whether to make a sound. */
    synchronized int tick(long now) {
        if (!running() || pausedAt != 0 || length() == 0) return NOTHING;
        boolean changed = false;
        // The phone may have been busy for longer than a whole phase.
        while (running() && length() > 0 && now - since >= length() * 1000L) {
            next(since + length() * 1000L);
            changed = true;
        }
        if (changed) return CHANGED;
        int left = seconds(now);
        if (left > 3 || left == warned) return NOTHING;
        warned = left;
        return SOON;
    }

    static String clock(int s) { return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60; }

    String plan() {
        return (sets == 1 ? "1 set, " : sets + " sets, ") + (work == 0 ? "" : clock(work) + " work, ")
            + (rest == 0 ? "no rest" : clock(rest) + " rest");
    }

    String save() { return sets + "," + work + "," + rest; }

    void load(String s) {
        int a = s.indexOf(','), b = s.indexOf(',', a + 1);
        if (a < 0 || b < 0) return;
        sets = Math.max(1, Math.min(20, Wire.number(s.substring(0, a), sets)));
        work = Math.max(0, Math.min(600, Wire.number(s.substring(a + 1, b), work)));
        rest = Math.max(0, Math.min(600, Wire.number(s.substring(b + 1), rest)));
    }
}

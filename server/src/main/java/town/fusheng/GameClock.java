package town.fusheng;

import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** Monotonic elapsed time only. Never catch up for time spent in a menu or away from the game. */
final class GameClock {
    private static final long STEP = TimeUnit.SECONDS.toNanos(5);
    private final LongSupplier now;
    private long last, elapsed;
    private boolean paused;
    private int speed = 1;

    GameClock(LongSupplier now) {
        this.now = now;
        reset();
    }

    void reset() { elapsed = 0; rebase(); }
    void rebase() { last = now.getAsLong(); }
    boolean paused() { return paused; }
    void pause(boolean pause) { paused = pause; rebase(); }
    void speed(int speed) {
        if (speed < 1 || speed > 10) throw new IllegalArgumentException("请输入 1 到 10 的整数倍速。");
        this.speed = speed;
        rebase();
    }

    boolean stepDue() {
        long time = now.getAsLong();
        long delta = time - last;
        last = time;
        if (paused) return false;
        // A laptop waking up should not silently simulate days of debt.
        elapsed += Math.clamp(delta, 0L, TimeUnit.SECONDS.toNanos(1)) * speed;
        if (elapsed < STEP) return false;
        elapsed -= STEP;
        return true;
    }

    String status(int pulse) {
        long remaining = (12 - pulse) * STEP - elapsed;
        return (paused ? "已暂停" : "实时") + " · " + speed + " 倍速 · 距下一段约 "
                + (long)Math.ceil(remaining / (speed * 1e9)) + " 秒";
    }
}

package town.fusheng;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import static java.util.concurrent.TimeUnit.*;
import static org.junit.jupiter.api.Assertions.*;
import static town.fusheng.Resident.*;
import static town.fusheng.World.Shift;

class LiveWorldTest {
    @TempDir Path dir;

    private static void tick(LiveWorld live, int count) {
        for (int i = 0; i < count; i++) live.pulse();
    }

    @Test void wallClockPauseResumeAndSpeed() {
        var time = new AtomicLong();
        var clock = new GameClock(time::get);
        for (int i=0; i<4; i++) {
            time.addAndGet(SECONDS.toNanos(1));
            assertFalse(clock.stepDue());
        }
        clock.pause(true);
        time.addAndGet(HOURS.toNanos(12));
        assertFalse(clock.stepDue());
        clock.speed(5);
        clock.pause(false);
        time.addAndGet(MILLISECONDS.toNanos(200));
        assertTrue(clock.stepDue());
        assertFalse(clock.stepDue());
        assertThrows(IllegalArgumentException.class, () -> clock.speed(0));
        assertThrows(IllegalArgumentException.class, () -> clock.speed(11));
    }

    @Test void noInputProducesConversationJobAndExactlyOnePaymentAcrossRestart() throws Exception {
        var w = World.start(42);
        var store = new Store(dir.resolve("game.json"));
        try (var live = new LiveWorld(new WorldEngine(w))) {
            tick(live, 17);
            assertEquals(1,w.phase);
            assertEquals(Shift.OFFERED,w.shift);
            assertTrue(w.diary.stream().anyMatch(s -> s.contains("老周 → 阿陈")));
            assertEquals(World.Promise.OFFERED, w.promise);
            store.save(w);
        }
        var saved = store.read();
        try (var live = new LiveWorld(new WorldEngine(saved))) {
            tick(live,4);
            assertEquals(Shift.PAID,saved.shift);
            assertEquals(10000,saved.people.get(CHEN).cashFen);
            assertEquals(24000,saved.people.get(HE).cashFen);
            assertEquals(4000,saved.cashFen);
            tick(live,15);
            assertEquals(2,saved.day);
            assertEquals(2500,saved.cashFen);
            assertEquals(1,saved.ledger.size());
            assertEquals(10000,saved.people.get(CHEN).cashFen);
        }
    }

    @Test void legacySaveDefaultsToStartOfPhase() {
        var legacy = Store.JSON.readValue("""
            {"format":1,"people":{"ZHOU":{"place":"公寓","memories":[
              {"id":"e1","day":1,"text":"私聊","shareable":false}]}}}
            """,World.class);
        assertEquals(0,legacy.pulse);
        assertEquals(Shift.NONE,legacy.shift);
        assertFalse(legacy.people.get(ZHOU).memories.getFirst().publicEvent());
    }

    @Test void thirtyDaysEndOnceEvenIfClockKeepsRunning() {
        var w = World.start(42);
        try (var live = new LiveWorld(new WorldEngine(w))) {
            tick(live,30 * 36);
            assertTrue(w.ended);
            assertEquals(30,w.day);
            var end = Store.JSON.writeValueAsString(w);
            tick(live, 100);
            assertEquals(end, Store.JSON.writeValueAsString(w));
        }
    }

    @Test void cloudDoesNotBlockTimeAndStaleResponseCannotChangeWorld() throws Exception {
        var w = World.start(42);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        DecisionPort delayed = o -> {
            started.countDown();
            release.await(5,SECONDS);
            return new DecisionPort.Decision("a2","", List.of());
        };
        try (var live = new LiveWorld(new WorldEngine(w,delayed,10))) {
            live.pulse();
            assertTrue(started.await(2,SECONDS));
            tick(live,11);
            release.countDown();
            assertFalse(live.collect());
            assertEquals(1,w.phase);
            assertEquals(1,w.calls);
            assertEquals("在广场按日程活动", w.people.get(ZHOU).activity);
        } finally { release.countDown(); }
    }

    @Test void cloudMovementAndDailyCap() throws Exception {
        var w = World.start(42);
        var requests = new CopyOnWriteArrayList<DecisionPort.Observation>();
        DecisionPort model = o -> {
            requests.add(o);
            return new DecisionPort.Decision("a2","",List.of());
        };
        var engine = new WorldEngine(w, model, 1);
        engine.remember(ZHOU, "玩家说过：秘密", false);
        try (var live = new LiveWorld(engine)) {
            live.pulse();
            assertTrue(waitForDecision(live));
            assertEquals("广场", w.people.get(ZHOU).place);
            assertTrue(requests.getFirst().memories().isEmpty());
            tick(live,35);
            assertEquals(1,requests.size());
            assertEquals(0,w.calls);
        }
    }

    @Test void playerChatFinishesOnOwnerThreadAndAdvancesOnce() throws Exception {
        var w = World.start(42);
        var engine = new WorldEngine(w, o -> new DecisionPort.Decision("a1","欢迎来小镇", List.of()),10);
        try (var live = new LiveWorld(engine)) {
            engine.execute("聊天 老周 你好");
            assertTrue(live.busy());
            assertEquals(0,w.phase);
            assertTrue(waitForDecision(live));
            assertFalse(live.busy());
            assertEquals(1,w.phase);
            assertTrue(w.diary.stream().anyMatch(s -> s.contains("欢迎来小镇")));
            assertFalse(live.collect());
        }
    }

    private boolean waitForDecision(LiveWorld live) throws InterruptedException {
        for (int i=0; i<200; i++) {
            if (live.collect()) return true;
            Thread.sleep(5);
        }
        return false;
    }

    @Test void pausedConsoleAllowsInspectionButRejectsActions() throws Exception {
        var w = World.start(42);
        var out = new StringWriter();
        var store = new Store(dir.resolve("world.json"));
        new Console(new StringReader("暂停\n等待\n倍速 5\n观察 老周\n日志\n继续\n等待\n退出\n"),
                out,store,new WorldEngine(w),new GameClock(() -> 0),null).run();
        assertTrue(out.toString().contains("请先输入「继续」"));
        assertTrue(out.toString().contains("5 倍速"));
        assertTrue(out.toString().contains("要修屋顶"));
        assertEquals(1,store.read().phase);
    }
}

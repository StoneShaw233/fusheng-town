package town.fusheng;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static town.fusheng.Resident.*;

class WorldEngineTest {
    @TempDir Path dir;

    static void play(WorldEngine e, String... commands) {
        for (var c : commands) e.execute(c);
    }

    static WorldEngine route(boolean keep) {
        var e = new WorldEngine(World.start(42));
        play(e,"借钱","确认借款","等待","接约","去 餐馆","打工","等待","等待");
        if (keep) play(e,"去 便利店","帮忙");
        else e.execute("打工");
        play(e,"等待","等待","等待");
        if (keep) e.execute("还款");
        play(e,"等待","去 公寓");
        assertEquals(4, e.w.day);
        assertEquals(0, e.w.phase);
        return e;
    }

    @Test void keptPromiseAndPaid() {
        var e = route(true);
        var w = e.w;
        assertEquals(4500, w.cashFen);
        assertEquals(30000, w.people.get(ZHOU).cashFen);
        assertEquals(65, w.people.get(ZHOU).trust);
        assertEquals(65, w.people.get(LAN).trust);
        assertEquals(World.Promise.KEPT, w.promise);
        assertThrows(IllegalArgumentException.class, () -> e.execute("还款"));
        e.execute("借钱");
        assertTrue(w.offer);
        assertEquals(4500, w.cashFen);
        e.execute("确认借款");
        assertThrows(IllegalArgumentException.class, () -> e.execute("确认借款"));
        assertEquals(10500, w.cashFen);
    }

    @Test void overdueOnlyOnceAndLateRepayment() {
        var e = route(false);
        var w = e.w;
        assertEquals(18500, w.cashFen);
        assertEquals(24000, w.people.get(ZHOU).cashFen);
        assertEquals(35, w.people.get(ZHOU).trust);
        assertEquals(35, w.people.get(LAN).trust);
        e.execute("借钱");
        assertFalse(w.offer);
        assertEquals(35, w.people.get(ZHOU).trust);
        e.execute("还款");
        assertEquals(12500, w.cashFen);
        assertEquals(40, w.people.get(ZHOU).trust);
        assertFalse(w.canBorrow());
        var unpaid = route(false);
        play(unpaid, "等待", "等待", "等待");
        assertEquals(35, unpaid.w.people.get(ZHOU).trust);
        assertEquals(17000, unpaid.w.cashFen);
    }

    @Test void rumorIsLocalAndNotRepeated() {
        var e = route(false);
        var listener = e.w.people.get(CHEN);
        assertTrue(listener.heard.isEmpty());
        for (int i=0; i<12; i++) e.execute("等待");
        assertEquals(1, listener.heard.size());
        assertEquals(47, listener.trust);
        assertTrue(listener.memories.stream().noneMatch(World.Memory::shareable));
        var qiao = e.w.people.get(QIAO);
        assertEquals(1, qiao.heard.size());
        assertTrue(qiao.memories.stream().anyMatch(m -> m.text().contains("看店")));
        assertTrue(qiao.memories.stream().noneMatch(m -> m.text().contains("借款")));
        assertTrue(Collections.disjoint(qiao.heard,listener.heard));
    }

    @Test void invalidActionsDoNotChangeWorld() {
        var e = new WorldEngine(World.start(42));
        play(e,"去 便利店","买饭");
        var before = Store.JSON.writeValueAsString(e.w);
        for (String cmd : List.of("打工","帮忙","买饭","去 餐馆","聊 老周","确认借款","还款","接约","取消")) {
            assertThrows(IllegalArgumentException.class, () -> e.execute(cmd));
            assertEquals(before, Store.JSON.writeValueAsString(e.w));
        }
    }

    @Test void cancellationSurvivesRestart() throws Exception {
        var e = new WorldEngine(World.start(42));
        play(e,"等待","接约","取消");
        var file = dir.resolve("game.json");
        var store = new Store(file);
        store.save(e.w);
        var resumed = new WorldEngine(store.read());
        play(resumed,"等待","等待","等待","等待");
        assertEquals(47,resumed.w.people.get(LAN).trust);
        assertEquals(World.Promise.CANCELLED,resumed.w.promise);
        assertThrows(IllegalArgumentException.class, () -> resumed.execute("取消"));
        Files.writeString(file,"{\"format\":9}");
        assertThrows(IOException.class, store::read);
        assertEquals("{\"format\":9}",Files.readString(file));
    }

    @Test void thirtyDaysAllEndingsAndConservation() {
        for (int i=0; i<100; i++) {
            var e = new WorldEngine(World.start(i));
            boolean paid = i%2 == 0, friend = i%4 < 2;
            var w = e.w;
            for (int day=1; day<=30; day++) {
                if (friend) {
                    if (!w.place.equals("公寓")) e.execute("去 公寓");
                    e.execute("聊 老周 今天天气真好");
                } else e.execute("等待");
                if (paid) {
                    if (!w.place.equals("餐馆")) e.execute("去 餐馆");
                    e.execute("打工");
                } else e.execute("等待");
                e.execute("等待");
                assertTrue(w.cashFen >= 0);
            }
            assertTrue(w.ended);
            assertEquals(paid, w.rentPaid);
            assertEquals(friend, w.friend(w.people.get(ZHOU)));
            assertEquals(4000 + w.ledger.stream().mapToInt(World.Entry::deltaFen).sum(),w.cashFen);
            assertThrows(IllegalArgumentException.class, () -> e.execute("等待"));
        }
    }

    @Test void fiveResidentsNeverSeeOthersPrivateMemories() {
        var seen = new HashSet<String>();
        var world = World.start(42);
        DecisionPort port = o -> {
            seen.add(o.actor());
            if (!o.actor().equals("老周")) assertTrue(o.memories().isEmpty());
            return new DecisionPort.Decision("a1","", List.of());
        };
        var e = new WorldEngine(world,port,10);
        play(e,"借钱","确认借款","等待","等待","等待","等待","等待","等待");
        assertEquals(5,seen.size());
    }

    @Test void consoleRoundTrip() throws Exception {
        var store = new Store(dir.resolve("game.json"));
        var out = new StringWriter();
        new Console(new StringReader("借钱\n确认借款\n等待\n接约\ny\n去 餐馆\n打工\n退出\n"),
                out, store, new WorldEngine(World.start(42))).run();
        assertTrue(out.toString().contains("餐馆帮厨"));
        var w = store.read();
        assertEquals(15000, w.cashFen);
        assertEquals(World.Promise.ACCEPTED,w.promise);
        assertEquals(2,w.phase);
    }
}

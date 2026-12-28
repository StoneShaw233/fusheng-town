package town.fusheng;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

import static town.fusheng.DecisionPort.*;
import static town.fusheng.Resident.*;
import static town.fusheng.World.Shift;

/** The console loop owns the world. Workers only see immutable observations. */
final class LiveWorld implements AutoCloseable {
    private record Pending(Resident actor, String place, boolean player, Future<Decision> result,
                           Consumer<Decision> apply) {}

    private final List<Pending> pending = new ArrayList<>();
    private final ExecutorService workers = Executors.newFixedThreadPool(2, Thread.ofVirtual().factory());
    private final WorldEngine engine;
    private final World w;

    LiveWorld(WorldEngine engine) {
        this.engine = engine;
        w = engine.w;
        engine.live = this;
    }

    boolean busy() { return pending.stream().anyMatch(Pending::player); }

    void request(Resident actor, String situation, String text, List<String> actions,
                 boolean player, Consumer<Decision> apply) {
        var o = engine.observe(actor, situation, text, actions, !player);
        if (o == null) {
            apply.accept(null);
            return;
        }
        var future = workers.submit(() -> engine.cloud.decide(o));
        pending.add(new Pending(actor, o.place(), player, future, apply));
        if (player) w.note(actor.name + "正在回应你，可以查看状态或暂停。");
    }

    boolean collect() {
        boolean changed = false;
        // Apply one result at a time. A player action can invalidate all remaining requests.
        for (var task : List.copyOf(pending)) {
            if (!pending.contains(task) || !task.result().isDone()) continue;
            pending.remove(task);
            changed = true;
            if (!w.people.get(task.actor()).place.equals(task.place())) {
                if (task.player()) w.note(task.actor().name + "已经离开，请重新交谈。");
                continue;
            }
            Decision decision = null;
            try {
                decision = task.result().get();
            } catch (ExecutionException | CancellationException ex) {
                w.note(task.actor().name + "的云端决策不可用，本次改用规则。");
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            task.apply().accept(decision);
        }
        return changed;
    }

    void cancelPending() {
        if (busy()) w.note("时段已结束，未完成的请求已取消。");
        pending.forEach(p -> p.result().cancel(true));
        pending.clear();
    }

    @Override public void close() {
        cancelPending();
        workers.shutdownNow();
        engine.live = null;
    }

    void pulse() {
        if (w.ended) return;
        if (++w.pulse == 12) {
            engine.advance();
            if (!w.ended) w.note(List.of("街坊们陆续出门了。","午市开张了。","街灯亮了，街坊们开始收工。").get(w.phase));
            return;
        }
        if (w.pulse != 1 && w.pulse != 5 && w.pulse != 9) return;
        // At high speeds a previous response may still be pending. Do not skip a negotiation step.
        if (!pending.isEmpty()) return;
        switch (w.phase) {
            case 0 -> morning();
            case 1 -> lunch();
            case 2 -> evening();
        }
    }

    private void morning() {
        if (w.pulse == 1) {
            social(ZHOU, CHEN, "屋顶的瓦松了，等会儿帮我扶一下梯子？", "检查屋顶漏水的地方", "广场");
        } else if (w.pulse == 5) {
            if (w.day == 1 && w.helpDay == 0) engine.invite();
            else if (w.day < 30 && w.day > w.helpDay) {
                choose(LAN, "明天午后店里缺人", List.of("邀请玩家来替班", "自己整理货架"), w.day % 5 == 0 ? 0 : 1,
                        (pick, line) -> {
                            if (pick == 0) engine.invite();
                            else activity(LAN, "把新到的便当摆上货架");
                        });
            } else activity(LAN,"核对今天的排班表");
        } else {
            social(QIAO, LAN, "今天的便当还是十块钱吗？", "在店门口看招工启事", "广场");
        }
    }

    private void lunch() {
        if (w.pulse == 1) {
            choose(CHEN, "在餐馆遇见何叔。手头有 " + cash(CHEN) + " 元，想找工作。",
                    List.of("向何叔询问临工","先看看别处的机会"), cash(CHEN) < 200 ? 0 : 1, (pick,line) -> {
                        if (pick == 0) {
                            w.shift = Shift.ASKED;
                            say(CHEN, HE, line, "何叔，今天还缺洗碗的人吗？");
                        } else activity(CHEN, "在餐馆门口翻看招聘消息");
                    });
        } else if (w.shift == Shift.ASKED) {
            if (cash(HE) < 20) {
                w.shift = Shift.DECLINED;
                say(HE, CHEN, "", "今天手头紧，暂时请不起人啦。");
                return;
            }
            choose(HE, "阿陈在问临工。你还有 " + cash(HE) + " 元。",
                    List.of("提供洗碗短工，工钱20元","今天不招人"), 0, (pick,line) -> {
                        w.shift = pick == 0 ? Shift.OFFERED : Shift.DECLINED;
                        say(HE, CHEN, line, pick == 0 ? "洗一轮碗给你二十，干吗？" : "今天先不用啦。");
                        if (pick == 0) w.note("餐馆短工 · 何叔开价 20 元，等阿陈答复。");
                    });
        } else if (w.shift == Shift.OFFERED) {
            choose(CHEN, "何叔提供20元洗碗短工", List.of("接活并完成","谢绝"), 0, (pick,line) -> {
                if (w.shift != Shift.OFFERED || cash(HE) < 20 || !together(CHEN,HE)) return;
                if (pick == 0) {
                    w.shift = Shift.PAID;
                    w.people.get(HE).cashFen -= 2000;
                    w.people.get(CHEN).cashFen += 2000;
                    say(CHEN, HE, line, "行，我这就去洗！");
                    w.note("餐馆 · 阿陈洗完碗，何叔支付了 20 元。");
                    recordActivity(CHEN, "替何叔洗碗赚了20元。");
                    recordActivity(HE, "支付阿陈20元洗碗工钱。");
                } else {
                    w.shift = Shift.DECLINED;
                    say(CHEN, HE, line, "我再考虑一下吧。");
                }
            });
        } else if (w.pulse == 5) {
            social(QIAO, ZHOU, "你家屋顶修好了吗？", "在广场喂鸽子", "便利店");
        } else activity(HE, "清点午市剩下的食材");
    }

    private void evening() {
        if (w.pulse == 1) social(QIAO, HE, "明天餐馆有什么新菜？", "在广场听街头乐队排练", "公寓");
        else if (w.pulse == 5) social(LAN, ZHOU, "店里还有几份便当，要给您留一份吗？", "整理明天的订货单", "便利店");
        else activity(CHEN, cash(CHEN) >= 100 ? "在屋里盘算下个月的房租" : "在门口记下明天要去的招工地点");
    }

    private int cash(Resident actor) { return w.people.get(actor).cashFen / 100; }
    private boolean together(Resident a, Resident b) { return w.people.get(a).place.equals(w.people.get(b).place); }

    private interface Outcome { void accept(int action, String line); }

    private void choose(Resident actor, String situation, List<String> options, int fallback, Outcome outcome) {
        request(actor, situation, "", options, false,
                d -> outcome.accept(d == null ? fallback : d.index(), d == null ? "" : d.line()));
    }

    private void social(Resident actor, Resident other, String topic, String personal, String destination) {
        var p = w.people.get(actor);
        var listener = w.people.get(other);
        var news = p.memories.reversed().stream().filter(World.Memory::shareable)
                .filter(m -> !listener.heard.contains(m.id())).findFirst();
        var choices = new ArrayList<>(List.of(personal, "去" + destination, "给玩家发问候短信"));
        if (together(actor, other)) {
            choices.add("与" + other.name + "交谈：" + topic);
            news.ifPresent(m -> choices.add("向" + other.name + "转述亲历的失约"));
        }
        int fallback = (w.day == 1 && together(actor, other)) ? 3
                : Math.floorMod(w.seed + w.day + actor.ordinal() + w.phase, choices.size());
        if (news.isPresent() && choices.size() == 5 && w.day >= 5) fallback = 4;
        choose(actor, "选择一项活动，按目标向相应对象说话。", choices, fallback, (pick,line) -> {
            switch (pick) {
                case 0 -> activity(actor, personal);
                case 1 -> {
                    p.place = destination;
                    activity(actor, "来到" + destination);
                }
                case 2 -> {
                    p.activity = "给你发短信";
                    w.note("短信 · " + actor.name + "：“" + (line.isBlank() ? actor.greeting : line) + "”");
                }
                case 3 -> say(actor, other, line, topic);
                case 4 -> {
                    var m = news.orElseThrow();
                    if (together(actor, other) && listener.heard.add(m.id())) {
                        listener.trust = Math.max(0, listener.trust - 3);
                        engine.remember(other, "听" + actor.name + "说，" + m.text(), false);
                        activity(actor, "和" + other.name + "说起一件失约的事");
                    }
                }
            }
        });
    }

    private void say(Resident actor, Resident other, String line, String fallback) {
        if (!together(actor, other)) return;
        var p = w.people.get(actor);
        p.activity = "与" + other.name + "交谈";
        w.people.get(other).activity = "与" + actor.name + "交谈";
        String text = actor.name + " → " + other.name + "：“" + (line.isBlank() ? fallback : line) + "”";
        w.note(p.place + " · " + text);
        recordActivity(actor, text);
        recordActivity(other, text);
    }

    private void recordActivity(Resident actor, String text) {
        w.people.get(actor).memories.add(new World.Memory("e" + ++w.eventId, w.day, text, false, true));
    }

    private void activity(Resident actor, String description) {
        w.people.get(actor).activity = description;
        w.note(actor.name + description + "。");
    }
}

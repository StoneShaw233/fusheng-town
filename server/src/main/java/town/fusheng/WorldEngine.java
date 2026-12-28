package town.fusheng;

import java.util.*;
import java.util.function.Consumer;

import static town.fusheng.Resident.*;
import static town.fusheng.World.*;

final class WorldEngine {
    static final List<String> PLACES = List.of("公寓", "便利店", "餐馆", "广场");
    final World w;
    final DecisionPort cloud;
    LiveWorld live;
    private final int maxCalls;
    private final Map<Resident,Person> people;

    WorldEngine(World world) { this(world, null, 0); }

    WorldEngine(World world, DecisionPort cloud, int maxCalls) {
        w = world;
        this.cloud = cloud;
        this.maxCalls = maxCalls;
        people = w.people;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    // Queries and confirmation prompts belong to the UI. Each accepted command is saved once.
    void execute(String input) {
        require(!w.ended, "本局已结束，可以翻阅日记或重新开局。");
        String[] parts = input.strip().split("\\s+", 3);
        String arg = parts.length > 1 ? parts[1] : "";
        switch (parts[0]) {
            case "去" -> {
                require(PLACES.contains(arg), "可去公寓、便利店、餐馆或广场。");
                require(!w.place.equals(arg), "你已经在这里了。");
                require(!w.moved, "这段时间已移动过，先完成一项主行动。");
                w.offer = false;
                w.place = arg;
                w.moved = true;
                w.note("来到" + arg + "。");
            }
            case "买饭" -> {
                require(w.place.equals("便利店") && !w.dinner, "每天可在便利店买一份晚餐。");
                money(-10, "买了一份晚餐");
                w.dinner = true;
            }
            case "借钱" -> askLoan();
            case "确认借款" -> {
                require(w.offer && w.canBorrow() && w.place.equals("公寓") && w.phase == 0,
                        "请在公寓早晨先找老周借钱。");
                w.offer = false;
                w.loan = Loan.OPEN;
                w.due = w.day + 2;
                people.get(ZHOU).cashFen -= 6000;
                money(60, "向老周借款，第 " + w.due + " 天晚段结束前还清");
                remember(ZHOU, "玩家向我借了 60 元。", false);
            }
            case "还款" -> {
                require(w.owes(), "没有待还借款。");
                money(-60, "归还老周的借款");
                people.get(ZHOU).cashFen += 6000;
                boolean late = w.loan == Loan.OVERDUE;
                w.loan = late ? Loan.PAID_LATE : Loan.PAID;
                relate(ZHOU, late ? 5 : 10, late ? "玩家补还了借款。" : "玩家按时还清借款。", false);
            }
            case "接约" -> {
                require(w.promise == Promise.OFFERED, "暂时没有待接的邀请。");
                w.promise = Promise.ACCEPTED;
                w.note("答应林澜第 " + w.helpDay + " 天午后去便利店看店。");
            }
            case "取消" -> {
                require(w.promise == Promise.ACCEPTED && (w.day < w.helpDay || w.phase == 0),
                        "没有可以提前取消的约定。");
                w.promise = Promise.CANCELLED;
                relate(LAN, -3, "玩家提前取消了看店约定。", false);
            }
            case "帮忙" -> {
                require(helpDue() && w.place.equals("便利店"), "请在约定当天下午来便利店。");
                w.promise = Promise.KEPT;
                relate(LAN, 15, "玩家如约帮忙看店。", false);
                advance();
            }
            case "打工" -> {
                require(w.phase == 1, "临工只在午后开放。");
                boolean trusted = people.get(HE).trust >= 30;
                require(w.place.equals(trusted ? "餐馆" : "广场"), trusted ? "先去餐馆找何叔。" : "广场还有搬运的活。");
                money(trusted ? (w.day == 2 ? 80 : 50) : 35, trusted ? "餐馆帮厨" : "广场搬运");
                advance();
            }
            case "聊", "聊天" -> {
                Resident actor = Arrays.stream(Resident.values()).filter(r -> r.name.equals(arg)).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("用法：聊 老周 最近怎么样？"));
                String text = parts.length > 2 ? parts[2] : "最近怎么样？";
                require(text.codePointCount(0, text.length()) <= 200, "每次最多输入 200 字。");
                require(people.get(actor).place.equals(w.place), "你们不在同一地点。");
                choose(actor, "玩家在和你说话", text, List.of("友好交谈", "礼貌告辞"), d -> {
                    talk(actor, text, d);
                    advance();
                });
            }
            case "等待" -> {
                w.note("在" + w.place + "歇了一会儿。");
                advance();
            }
            default -> throw new IllegalArgumentException("没认出这条指令，输入「帮助」查看玩法。");
        }
    }

    private void askLoan() {
        require(w.phase == 0 && w.place.equals("公寓"), "老周每天早晨在公寓谈借款。");
        require(w.asked != w.day, "今天已经申请过了。");
        var can = w.canBorrow();
        var actions = can ? List.of("愿意借款", "暂不借款") : List.of("提醒未结清或信用不足", "婉拒");
        if (w.day == 1) resolveLoan(null);
        else choose(ZHOU, "申请借款，旧账状态 " + w.loan, "", actions, this::resolveLoan);
    }

    private void resolveLoan(DecisionPort.Decision d) {
        w.asked = w.day;
        boolean agree = w.canBorrow() && (d == null ? (cloud == null || w.day == 1) : d.index() == 0);
        w.offer = agree;
        if (agree) {
            w.note("老周愿意借你 60 元，第 " + (w.day + 2) + " 天晚上到期。输入「确认借款」成交，离开本段作废。");
        } else {
            String reason = w.owes() ? "上次那笔还没结清，先把旧账理一理吧。"
                    : w.day > 28 ? "快月底了，来不及周转啦。"
                    : people.get(ZHOU).trust < 50 ? "上回没按时还，我得再想想。":"今天先缓一缓吧。";
            w.note("老周婉拒了申请。“" + reason + "”");
        }
    }

    private boolean helpDue() { return w.promise == Promise.ACCEPTED && w.day == w.helpDay && w.phase == 1; }

    private void money(int yuan, String reason) {
        int delta = yuan * 100;
        require(w.cashFen + delta >= 0, "钱不够，交易未执行。");
        w.cashFen += delta;
        w.ledger.add(new Entry(w.day, w.phaseName(), reason, delta, w.cashFen));
        w.note(reason + "，" + (yuan > 0 ? "+" : "") + yuan + " 元。");
    }

    void remember(Resident r, String text, boolean shareable) {
        people.get(r).memories.add(new Memory("e" + ++w.eventId, w.day, text, shareable));
    }

    private void relate(Resident r, int delta, String text, boolean shareable) {
        var p = people.get(r);
        int before = p.trust;
        p.trust = Math.clamp(before + delta, 0, 100);
        if (delta > 0) p.positiveDays.add(w.day);
        remember(r, text, shareable);
        w.note(text.replace("玩家", "你").replace("和我", "和" + r.name) + " " + r.name + "的信任 " + before + " → " + p.trust);
    }

    private void talk(Resident r, String text, DecisionPort.Decision d) {
        var p = people.get(r);
        boolean friendly = d == null ? cloud == null && p.trust >= 30 : d.index() == 0;
        String response = friendly ? r.greeting : r.busy;
        if (friendly && p.lastTalk > 0) {
            response = switch (r) {
                case ZHOU -> w.owes() ? "还款日是第 " + w.due + " 天，别忘了。" : "下雨前，我得把漏水的瓦换掉。";
                case LAN -> "今天的便当还有，提前买能省五块。";
                case HE -> "午市开灶就缺人，下午记得过来。";
                case QIAO -> "听来的故事总要问一问当事人，你说呢？";
                case CHEN -> "刚路过餐馆，看见何叔一个人忙得团团转。";
            };
        }
        if (r == ZHOU && w.loan == Loan.OVERDUE) response = "那笔钱已经过期了，什么时候方便还？";
        if (r == LAN && w.promise == Promise.MISSED) response = "那天等了你好久，我连午饭都没顾上吃。";
        if (r == LAN && w.promise == Promise.KEPT) response = "上回多亏你来帮忙，差点就忙不过来了。";
        if (d != null && !d.line().isBlank()) response = d.line();
        w.note("你问" + r.name + "：“" + text + "”");
        w.note(r.name + "：“" + response + "”");
        if (friendly && p.lastTalk != w.day) {
            p.lastTalk = w.day;
            relate(r, 2, "玩家来和我聊了会儿天。", false);
        }
        remember(r, "玩家说过：" + text.substring(0, text.offsetByCodePoints(0, Math.min(50, text.codePointCount(0, text.length())))), false);
    }

    private void choose(Resident actor, String situation, String text, List<String> actions,
                        Consumer<DecisionPort.Decision> apply) {
        if (live == null) apply.accept(decide(actor, situation, text, actions));
        else live.request(actor, situation, text, actions, true, apply);
    }

    DecisionPort.Observation observe(Resident actor, String situation, String text, List<String> actions, boolean publicEvent) {
        if (cloud == null || w.calls >= maxCalls) return null;
        var p = people.get(actor);
        var memories = p.memories.reversed().stream()
                .filter(m -> !publicEvent || m.publicEvent())
                .limit(20)
                .sorted(Comparator.comparing(m -> m.text().startsWith("玩家说过") || m.text().contains("聊了")))
                .limit(5).toList();
        w.calls++;
        return new DecisionPort.Observation(actor.name, actor.personality, p.trust,
                w.time(), p.place, memories, situation, text, List.copyOf(actions));
    }

    private DecisionPort.Decision decide(Resident actor, String situation, String text, List<String> actions) {
        var observation = observe(actor,situation,text,actions,false);
        if (observation == null) return null;
        try {
            return cloud.decide(observation);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // Provider errors can contain secrets or dialogue. Never log their raw bodies.
        }
        w.note(actor.name + "暂时没有回应，沿用日程。");
        return null;
    }

    void advance() {
        if (w.ended) return;
        w.pulse = 0;
        if (live != null) live.cancelPending();
        w.offer = false;
        if (helpDue()) {
            w.promise = Promise.MISSED;
            relate(LAN, -15, "玩家答应看店却没来。", true);
        }
        if (w.promise == Promise.OFFERED && w.day == w.helpDay && w.phase == 0) w.promise = Promise.EXPIRED;
        if (live == null) {
            for (var actor : Resident.values()) {
                if (actor.ordinal() / 2 == w.phase) plan(actor);
            }
        } else if (w.day == 1 && w.phase == 0 && w.helpDay == 0) {
            invite();
        }
        if (w.phase == 2) {
            if (w.loan == Loan.OPEN && w.day >= w.due) {
                w.loan = Loan.OVERDUE;
                relate(ZHOU, -20, "玩家的借款逾期了。", true);
            }
            if (!w.dinner && w.cashFen >= 1500) money(-15, "街角晚餐");
            else if (!w.dinner) {
                w.aidMeals++;
                w.note("街坊送来一份救济餐。");
            }
            w.dinner = false;
            if (w.day == 30) {
                if (w.cashFen >= 90000) {
                    money(-900, "缴纳房租");
                    w.rentPaid = true;
                }
                w.ended = true;
                w.note(w.ending());
                return;
            }
            w.day++;
            w.calls = 0;
        }
        w.phase = (w.phase + 1) % 3;
        w.moved = false;
        w.shift = Shift.NONE;
        people.forEach((r, p) -> {
            p.place = r.places.get(w.phase);
            p.activity = "在" + p.place + "按日程活动";
        });
    }

    private void plan(Resident r) {
        var p = people.get(r);
        boolean invite = r == LAN && w.day < 30 && w.day > w.helpDay;
        if (invite && w.day == 1) {
            invite();
            return;
        }
        var neighbor = people.keySet().stream().filter(other -> other != r && people.get(other).place.equals(p.place))
                .sorted().findFirst();
        var secret = p.memories.reversed().stream().filter(Memory::shareable).findFirst();
        boolean share = neighbor.isPresent() && secret.isPresent()
                && !people.get(neighbor.get()).heard.contains(secret.get().id());
        var actions = new ArrayList<>(List.of("照常生活", "给玩家发条问候"));
        if (invite) actions.add("邀请玩家明天看店");
        if (share) actions.add("向" + neighbor.get().name + "提起" + secret.get().text());
        var d = decide(r, "选择空闲时的活动", "", actions);
        int pick = d == null ? 0 : d.index();
        if (cloud == null) {
            if (invite && w.day % 5 == 0) pick = 2;
            else if (share && w.day >= 5) pick = actions.size() - 1;
            else if (Math.floorMod(w.seed + w.day * 3 + r.ordinal(), 11) == 0) pick = 1;
        }
        if (pick == 1) w.note("短信 · " + r.name + "：“" + (d == null || d.line().isBlank() ? r.greeting : d.line()) + "”");
        else if (invite && pick == 2) invite();
        else if (share && pick == actions.size() - 1) {
            var listener = neighbor.get();
            var target = people.get(listener);
            if (target.heard.add(secret.get().id())) {
                target.trust = Math.max(0, target.trust - 3);
                String rumor = "听" + r.name + "说，" + secret.get().text();
                remember(listener, rumor, false);
                if (w.place.equals(p.place)) w.note("你听见" + listener.name + "问：“" + rumor + "真的吗？”");
            }
        }
    }

    void invite() {
        w.promise = Promise.OFFERED;
        w.helpDay = w.day + 1;
        w.note("短信 · 林澜：“明天午后能替我看一会儿店吗？” 输入「接约」回应，会与打工冲突。");
    }
}

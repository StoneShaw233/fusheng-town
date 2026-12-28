package town.fusheng;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.jline.reader.*;
import org.jline.terminal.Terminal;

import static town.fusheng.Resident.*;
import static town.fusheng.World.Promise;

final class Console {
    private final BufferedReader in;
    private final PrintWriter out;
    private final Store store;
    private final WorldEngine engine;
    private final World w;
    private final GameClock clock;
    private final LineReader terminal;
    private LiveWorld live;

    Console(Reader reader, Writer writer, Store store, WorldEngine engine, GameClock clock, Terminal tty) {
        this.in = new BufferedReader(reader);
        this.out = new PrintWriter(writer, true);
        this.store = store;
        this.engine = engine;
        this.w = engine.w;
        this.clock = clock;
        terminal = tty == null ? null : LineReaderBuilder.builder().terminal(tty)
                .option(LineReader.Option.DISABLE_EVENT_EXPANSION, true)
                .variable(LineReader.DISABLE_HISTORY, true).build();
    }

    Console(Reader reader, Writer writer, Store store, WorldEngine engine) {
        this(reader, writer, store, engine, null, null);
    }

    private void scene() {
        out.printf("%n── %s　%s　现金 %d 元　房租 %s ──%n",
                w.time(), w.place, w.cashFen / 100, w.rentPaid ? "已缴" : "月底 900 元");
        if (w.ended) { out.println(w.ending()); return; }
        if (clock != null) out.println(clock.status(w.pulse));
        var here = new ArrayList<String>();
        w.people.forEach((r,p) -> { if (p.place.equals(w.place)) here.add(r.name); });
        out.println("身边　" + (here.isEmpty() ? "街上静悄悄的" : String.join("、", here)));
        if (w.owes()) out.println("借款　60 元 · 第 " + w.due + " 天晚上到期" + (w.loan == World.Loan.OVERDUE ? "（已逾期）" : "") + " · 还款");
        if (w.offer) out.println("借条　60 元 · 输入「确认借款」才会入账");
        if (w.promise == Promise.OFFERED || w.promise == Promise.ACCEPTED)
            out.println("日历　第 " + w.helpDay + " 天午后替林澜看店 · " + (w.promise == Promise.OFFERED ? "可接约" : "已答应"));
        if (w.phase == 1) {
            out.println("招工　" + (w.people.get(HE).trust < 30 ? "广场 35 元" : "餐馆 " + (w.day == 2 ? 80 : 50) + " 元")
                    + (w.promise == Promise.ACCEPTED && w.day == w.helpDay ? "　与看店冲突，只能选一项！" : ""));
        }
        if (w.phase == 2) out.println(w.dinner ? "晚餐已备好。" : "今晚未备餐，夜里自动花 15 元，便利店可提前买饭。");
        var quick = new ArrayList<String>();
        if (!w.moved) quick.add("去 <地点>");
        if (w.phase == 0 && w.place.equals("公寓") && w.asked != w.day) quick.add("借钱");
        if (w.place.equals("便利店") && !w.dinner) quick.add("买饭");
        if (w.phase == 1 && w.place.equals(w.people.get(HE).trust < 30 ? "广场" : "餐馆")) quick.add("打工");
        if (w.phase == 1 && w.place.equals("便利店") && w.promise == Promise.ACCEPTED && w.day == w.helpDay) quick.add("帮忙");
        if (!here.isEmpty()) quick.add("聊 " + here.getFirst() + " 你好");
        quick.add("等待");
        out.println("可用　" + String.join("  /  ", quick));
    }

    private void help() {
        if (clock != null) out.println("时钟　暂停　继续　倍速 1–10　观察 老周　日志　聊天 老周 你好");
        out.println("""
                目标　月底付清 900 元房租与欠款，救济餐不超过 3 次，结交一位朋友。
                地图　去 公寓　去 便利店　去 餐馆　去 广场　每段可移动一次。
                行动　等待　打工　帮忙　聊 老周 最近好吗？　任选一项推进时间。
                手机　借钱　确认借款　还款　接约　取消　买饭　均不推进时间。
                查看　状态　街坊　日记　账本　帮助　退出　每次操作后自动存档。
                提示　午后才能打工。接受看店邀请后按时赴约，或提前取消。
                      信任达到 70 且在至少两天有过正向互动，才能成为朋友。""");
    }

    private boolean confirm(String question) throws IOException {
        String answer = read(question + "（输入 y 或 是 确认） ");
        if (clock != null) clock.rebase();
        return "是".equals(answer) || "y".equalsIgnoreCase(answer);
    }

    private String read(String prompt) throws IOException {
        if (terminal != null) {
            try { return terminal.readLine(prompt); }
            catch (UserInterruptException | EndOfFileException ex) { return null; }
        }
        out.print(prompt);
        out.flush();
        return in.readLine();
    }

    private void observe(String name) {
        for (var actor : Resident.values()) {
            if (!actor.name.equals(name)) continue;
            var p = w.people.get(actor);
            out.printf("%s · %s · 现金 %d 元 · 信任 %d%n目标　%s%n正在　%s%n",
                    actor.name,p.place,p.cashFen/100,p.trust,actor.personality,p.activity);
            String next = switch (w.shift) {
                case ASKED -> actor == HE ? "回应阿陈的求职" : actor == CHEN ? "等何叔答复" : null;
                case OFFERED -> actor == CHEN ? "决定是否接受短工" : actor == HE ? "等待阿陈答复" : null;
                default -> null;
            };
            if (!w.ended) out.println("计划　" + (next != null ? next : "下个时段去" + actor.places.get((w.phase + 1) % 3)));
            p.memories.stream().skip(Math.max(0,p.memories.size()-3))
                    .forEach(m -> out.println("记忆　第 " + m.day() + " 天　" + m.text()));
            return;
        }
        out.println("用法：观察 老周。输入「街坊」查看姓名。");
    }

    void run() throws IOException {
        if (clock == null) { loop(); return; }
        try (var simulation = new LiveWorld(engine)) {
            live = simulation;
            out.println("实时模拟 · 每段 60 秒，约 5 秒后出现动态。输入「暂停」「继续」「倍速 5」「观察 阿陈」「日志」。");
            out.println("离开终端前请暂停或退出。自动结算会消耗晚餐，错过约定也会扣信任。");
            if (engine.cloud != null) out.println("云端已开启 · 即使不输入也会自动请求模型并产生费用。");
            clock.reset();
            loop();
        }
    }

    private void loop() throws IOException {
        out.println("\n浮 生 镇　·　三十天的街坊生活");
        out.println("输入「帮助」查看玩法，「街坊」查看位置，「退出」下次继续。");
        w.diary.stream().skip(Math.max(0,w.diary.size()-3)).forEach(out::println);
        scene();
        while (true) {
            String line = live == null || w.ended ? read("› ") : nextLine();
            if (line == null) return;
            String cmd = line.strip();
            if (cmd.equals("观察")) { out.println("用法：观察 老周"); continue; }
            if (cmd.startsWith("观察 ")) { observe(cmd.substring(3).strip()); continue; }
            if (cmd.equals("暂停") || cmd.equals("继续") || cmd.startsWith("倍速")) {
                if (clock == null || w.ended) { out.println("当前没有运行中的实时时钟。"); continue; }
                if (cmd.startsWith("倍速")) {
                    try { clock.speed(Integer.parseInt(cmd.substring(2).strip())); }
                    catch (IllegalArgumentException ex) { out.println("用法：倍速 5（1 到 10）"); continue; }
                } else clock.pause(cmd.equals("暂停"));
                out.println(clock.status(w.pulse));
                continue;
            }
            switch (cmd) {
                case "退出", "quit", "exit" -> { return; }
                case "帮助", "help", "?" -> help();
                case "状态", "" -> scene();
                case "街坊" -> w.people.forEach((r,p) ->
                        out.printf("%s　%s　信任 %d　%s%n", r.name, p.place, p.trust, w.friend(p) ? "朋友" : r.personality));
                case "日记" -> w.diary.forEach(out::println);
                case "日志" -> w.diary.stream().skip(Math.max(0,w.diary.size()-12)).forEach(out::println);
                case "账本" -> {
                    out.println("开局 40 元");
                    w.ledger.forEach(e -> out.printf("第%d天%s　%+d 元　余额 %d　%s%n",
                            e.day(), e.phase(), e.deltaFen()/100, e.balanceFen()/100, e.reason()));
                }
                default -> {
                    if (clock != null && clock.paused()) { out.println("已暂停，请先输入「继续」。"); continue; }
                    if (live != null && live.busy()) { out.println("正在等待居民回应，稍后再试。"); continue; }
                    if (cmd.codePoints().anyMatch(Character::isISOControl)) {
                        out.println("请输入单行普通文字。");
                        continue;
                    }
                    if (cmd.startsWith("还款") && w.owes() && !confirm("现在还 60 元？")) continue;
                    if (cmd.startsWith("接约") && w.promise == Promise.OFFERED && !confirm("愿意放弃那天午后的工资去帮忙？")) continue;
                    int last = w.diary.size();
                    int before = w.phase;
                    try { engine.execute(cmd); }
                    catch (IllegalArgumentException ex) {
                        out.println(ex.getMessage());
                        continue;
                    }
                    if (clock != null && before != w.phase) clock.reset();
                    store.save(w);
                    w.diary.subList(last, w.diary.size()).forEach(out::println);
                    scene();
                }
            }
        }
    }

    // Blocking terminal input never owns the clock or mutates the model.
    private String nextLine() throws IOException {
        var input = new FutureTask<>(() -> read("› "));
        Thread.startVirtualThread(input);
        try {
            while (true) {
                try { return input.get(100, TimeUnit.MILLISECONDS); }
                catch (TimeoutException stillTyping) { update(); }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException e) {
            throw new IOException("终端读取失败",e.getCause());
        } finally {
            input.cancel(true);
        }
    }

    private void update() throws IOException {
        if (w.ended || clock.paused()) return;
        int last = w.diary.size(), phase = w.phase;
        boolean changed = live.collect();
        if (phase != w.phase) clock.reset();
        else if (!w.ended && clock.stepDue()) {
            live.pulse();
            changed = true;
        }
        if (!changed) return;
        store.save(w);
        if (last == w.diary.size()) return;
        String message = String.join("\n",w.diary.subList(last,w.diary.size()));
        if (phase != w.phase && !w.ended) {
            message += "\n" + clock.status(0) + "　" + w.place + " · 现金 " + w.cashFen / 100 + " 元";
            if (w.phase == 1) message += "　午后可打工或赴约";
        }
        if (terminal != null) terminal.printAbove(message);
        else { out.println("\n" + message); out.print("› "); out.flush(); }
    }
}

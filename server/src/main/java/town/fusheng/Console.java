package town.fusheng;

import java.io.*;
import java.util.*;

import static town.fusheng.Resident.*;
import static town.fusheng.World.Promise;

final class Console {
    private final BufferedReader in;
    private final PrintWriter out;
    private final Store store;
    private final WorldEngine engine;
    private final World w;

    Console(Reader reader, Writer writer, Store store, WorldEngine engine) {
        this.in = new BufferedReader(reader);
        this.out = new PrintWriter(writer, true);
        this.store = store;
        this.engine = engine;
        this.w = engine.w;
    }

    private void scene() {
        out.printf("%n── %s　%s　现金 %d 元　房租 %s ──%n",
                w.time(), w.place, w.cashFen / 100, w.rentPaid ? "已缴" : "月底 900 元");
        if (w.ended) { out.println(w.ending()); return; }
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
        out.print(question + "（输入 y 或 是 确认） ");
        out.flush();
        String line = in.readLine();
        return "是".equals(line) || "y".equalsIgnoreCase(line);
    }

    void run() throws IOException {
        out.println("\n浮 生 镇　·　三十天的街坊生活");
        out.println("输入「帮助」查看玩法，「街坊」查看位置，「退出」下次继续。");
        w.diary.stream().skip(Math.max(0,w.diary.size()-3)).forEach(out::println);
        scene();
        while (true) {
            out.print("\n› ");
            out.flush();
            String line = in.readLine();
            if (line == null) return;
            String cmd = line.strip();
            switch (cmd) {
                case "退出", "quit", "exit" -> { return; }
                case "帮助", "help", "?" -> help();
                case "状态", "" -> scene();
                case "街坊" -> w.people.forEach((r,p) ->
                        out.printf("%s　%s　信任 %d　%s%n", r.name, p.place, p.trust, w.friend(p) ? "朋友" : r.personality));
                case "日记" -> w.diary.forEach(out::println);
                case "账本" -> {
                    out.println("开局 40 元");
                    w.ledger.forEach(e -> out.printf("第%d天%s　%+d 元　余额 %d　%s%n",
                            e.day(), e.phase(), e.deltaFen()/100, e.balanceFen()/100, e.reason()));
                }
                default -> {
                    if (cmd.codePoints().anyMatch(Character::isISOControl)) {
                        out.println("请输入单行普通文字。");
                        continue;
                    }
                    if (cmd.startsWith("还款") && w.owes() && !confirm("现在还 60 元？")) continue;
                    if (cmd.startsWith("接约") && w.promise == Promise.OFFERED && !confirm("愿意放弃那天午后的工资去帮忙？")) continue;
                    int last = w.diary.size();
                    try { engine.execute(cmd); }
                    catch (IllegalArgumentException ex) {
                        out.println(ex.getMessage());
                        continue;
                    }
                    store.save(w);
                    w.diary.subList(last, w.diary.size()).forEach(out::println);
                    scene();
                }
            }
        }
    }
}

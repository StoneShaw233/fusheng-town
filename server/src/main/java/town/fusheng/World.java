package town.fusheng;

import java.util.*;

import static town.fusheng.Resident.*;

final class World {
    enum Shift { NONE, ASKED, OFFERED, DECLINED, PAID }
    enum Loan { NONE, OPEN, OVERDUE, PAID, PAID_LATE }
    enum Promise { NONE, OFFERED, ACCEPTED, KEPT, MISSED, CANCELLED, EXPIRED }
    record Memory(String id, int day, String text, boolean shareable, Boolean publicEvent) {
        // Old saves lack this flag. Keep their memories private by default.
        Memory { publicEvent = Boolean.TRUE.equals(publicEvent); }
        Memory(String id, int day, String text, boolean shareable) { this(id,day,text,shareable,false); }
    }
    record Entry(int day, String phase, String reason, int deltaFen, int balanceFen) {}

    static class Person {
        public int trust, cashFen, lastTalk;
        public String place;
        public String activity = "按日程活动";
        public Set<Integer> positiveDays = new TreeSet<>();
        public List<Memory> memories = new ArrayList<>();
        public Set<String> heard = new HashSet<>();
    }

    public int format = 1, day = 1, phase, cashFen = 4000, aidMeals, due, asked, eventId, calls;
    public int pulse;
    public Shift shift = Shift.NONE;
    public long seed = 42;
    public boolean offer, moved, dinner, ended, rentPaid;
    public String place = "公寓";
    public Loan loan = Loan.NONE;
    public Promise promise = Promise.NONE;
    public int helpDay;
    public Map<Resident,Person> people = new EnumMap<>(Resident.class);
    public List<String> diary = new ArrayList<>();
    public List<Entry> ledger = new ArrayList<>();

    static World start(long seed) {
        var w = new World();
        w.seed = seed;
        for (var r : Resident.values()) {
            var p = new Person();
            p.trust = r.trust;
            p.cashFen = r.cash * 100;
            p.place = r.places.getFirst();
            w.people.put(r, p);
        }
        w.note("刚搬进公寓，手头有 40 元。老周递来一张名片：“周转不开，我可以先借你 60。”");
        return w;
    }

    String phaseName() { return List.of("早晨", "午后", "晚上").get(phase); }
    String time() { return "第 " + day + " 天 · " + phaseName(); }
    void note(String text) { diary.add(time() + "　" + text); }
    boolean owes() { return loan == Loan.OPEN || loan == Loan.OVERDUE; }
    boolean canBorrow() {
        return !owes() && day <= 28 && people.get(ZHOU).trust >= 50 && people.get(ZHOU).cashFen >= 6000;
    }
    boolean friend(Person p) { return p.trust >= 70 && p.positiveDays.size() >= 2; }
    String ending() {
        boolean stable = rentPaid && !owes() && aidMeals <= 3;
        var friends = people.keySet().stream().filter(r -> friend(people.get(r))).map(r -> r.name).toList();
        String title = stable ? (friends.isEmpty() ? "有家可归" : "在浮生镇扎了根")
                : (friends.isEmpty() ? "下一站再见" : "有人为你留灯");
        return "【" + title + "】经济目标" + (stable ? "达成" : "未达成")
                + " · 房租" + (rentPaid ? "已付" : "未付") + " · 欠款 " + (owes() ? 60 : 0)
                + " · 救济餐 " + aidMeals + " 次 · 朋友 " + (friends.isEmpty() ? "暂无" : String.join("、", friends));
    }
}

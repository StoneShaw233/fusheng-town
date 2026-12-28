package town.fusheng;

import java.util.List;

enum Resident {
    ZHOU("老周", "要修屋顶，愿意帮人，最看重信用", 55, 300, "公寓", "广场", "公寓",
            "楼道那盏灯我修好了。住得还习惯吗？", "我去看看屋顶，改天聊。"),
    LAN("林澜", "在便利店工作，想找到可靠的替班人", 50, 180, "便利店", "便利店", "公寓",
            "我泡了壶茶，等店里不忙了过来喝一杯吧。", "门口来客人了，回头聊。"),
    HE("何叔", "经营小餐馆，午市需要帮厨", 45, 260, "餐馆", "餐馆", "广场",
            "哪天中午有空，来搭把手？管你学会一道菜。", "先让我把这一锅面捞出来。"),
    QIAO("小乔", "爱在广场听街坊的故事，喜欢求证", 50, 100, "便利店", "广场", "广场",
            "昨晚广场上有人弹吉他，下回一起去听？", "我赶着去见朋友，回头找你。"),
    CHEN("阿陈", "想找稳定的工作，惦记着招工消息", 50, 80, "公寓", "餐馆", "公寓",
            "想攒钱的话，先去便利店买晚饭能省五块。", "我还得去看看招聘栏。");

    final String name, personality, greeting, busy;
    final int trust, cash;
    final List<String> places;

    Resident(String name, String personality, int trust, int cash, String am, String pm,
             String night, String greeting, String busy) {
        this.name = name;
        this.personality = personality;
        this.trust = trust;
        this.cash = cash;
        this.places = List.of(am, pm, night);
        this.greeting = greeting;
        this.busy = busy;
    }
}

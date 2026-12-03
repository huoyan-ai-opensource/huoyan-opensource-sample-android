package cc.huoyan.sample.domain;

/**
 * 新批次按设备本地时间推荐餐次，页面内人工选择仍优先。
 */
public final class MealPeriod {
    private MealPeriod() {
    }

    public static String atHour(int hour) {
        if (hour < 0 || hour > 23) throw new IllegalArgumentException("小时须为 0 到 23");
        if (hour >= 5 && hour < 10) return "早餐";
        if (hour >= 10 && hour < 16) return "午餐";
        if (hour >= 16 && hour < 21) return "晚餐";
        return "加餐";
    }
}

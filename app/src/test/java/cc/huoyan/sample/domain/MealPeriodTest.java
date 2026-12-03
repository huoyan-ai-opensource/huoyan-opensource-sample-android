package cc.huoyan.sample.domain;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class MealPeriodTest {
    @Test
    public void localHourMapsAcrossEveryMealBoundary() {
        for (int hour = 0; hour < 24; hour++) {
            String expected = hour < 5 || hour >= 21 ? "加餐"
                    : hour < 10 ? "早餐" : hour < 16 ? "午餐" : "晚餐";
            assertEquals("本地小时：" + hour, expected, MealPeriod.atHour(hour));
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNegativeHour() {
        MealPeriod.atHour(-1);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsHourOutsideOneDay() {
        MealPeriod.atHour(24);
    }
}

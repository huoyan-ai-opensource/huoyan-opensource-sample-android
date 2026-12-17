package cc.huoyan.sample.domain;

import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 已确认留样快照；打印始终使用保存后的记录。
 */
public final class SampleRecord {
    public String id, stall, meal, chef, dish, operator, grams, weightSource, clazz;
    public long createdAt;
    /**
     * 人工选择和人脸验证分别留痕，历史记录默认仍属于人工登记。
     */
    public long operatorId, operatorPersonId, operatorVerifiedAt;
    public String operatorEndpoint = "", operatorSource = "manual";
    /**
     * 本次识别原图的私有路径及摘要；历史无图记录保持空值，不使用其他留样图片补齐。
     */
    public String evidencePath = "", evidenceSha256 = "";
    /**
     * 本次确认留样人的识别整图；历史及手工选择人员记录为空。
     */
    public String faceEvidencePath = "", faceEvidenceSha256 = "";

    public void validate() {
        requireField(dish, "菜品");
        requireField(stall, "档口");
        requireField(meal, "餐次");
        requireField(chef, "厨师");
        requireField(operator, "留样人");
        BigDecimal value;
        try {
            value = new BigDecimal(grams);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("请输入有效的留样克数");
        }
        if (value.signum() <= 0 || value.compareTo(new BigDecimal("100000")) > 0)
            throw new IllegalArgumentException("留样克数须大于0且不超过100000g");
        grams = value.stripTrailingZeros().toPlainString();
    }

    private static void requireField(String value, String label) {
        if (value == null || value.trim().isEmpty())
            throw new IllegalArgumentException("请选择" + label);
        if (value.trim().length() > 40)
            throw new IllegalArgumentException(label + "最多40字");
    }

    /**
     * 保留秤精度，不先截断到两位 kg。
     */
    public static String grams(BigDecimal kg) {
        return kg.movePointRight(3).stripTrailingZeros().toPlainString();
    }

    public String time() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date(createdAt));
    }
}


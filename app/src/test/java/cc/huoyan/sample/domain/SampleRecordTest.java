package cc.huoyan.sample.domain;

import org.junit.Test;

import java.math.BigDecimal;

import static org.junit.Assert.*;

/**
 * 留样使用克单位时必须保留秤精度，并阻止空白或无效登记。
 */
public class SampleRecordTest {
    private SampleRecord valid() {
        SampleRecord r = new SampleRecord();
        r.stall = "热菜档";
        r.meal = "午餐";
        r.chef = "张师傅";
        r.operator = "李老师";
        r.dish = "红烧肉";
        r.grams = "143.0";
        return r;
    }

    @Test
    public void kilogramConversionPreservesSubGramPrecision() {
        assertEquals("143", SampleRecord.grams(new BigDecimal("0.143")));
        assertEquals("143.5", SampleRecord.grams(new BigDecimal("0.1435")));
        assertEquals("0.5", SampleRecord.grams(new BigDecimal("0.0005")));
    }

    @Test
    public void validationNormalizesWeight() {
        SampleRecord r = valid();
        r.validate();
        assertEquals("143", r.grams);
    }

    @Test
    public void rejectsInvalidWeight() {
        for (String value : new String[]{"0", "-1", "NaN", "", "100001"}) {
            SampleRecord r = valid();
            r.grams = value;
            try {
                r.validate();
                fail(value);
            } catch (IllegalArgumentException expected) {
            }
        }
    }

    @Test
    public void rejectsMissingLabelFields() {
        SampleRecord r = valid();
        r.operator = " ";
        try {
            r.validate();
            fail();
        } catch (IllegalArgumentException expected) {
        }
    }
}


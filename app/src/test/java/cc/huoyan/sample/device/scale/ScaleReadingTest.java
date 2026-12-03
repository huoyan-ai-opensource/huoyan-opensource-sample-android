package cc.huoyan.sample.device.scale;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;

import static org.junit.Assert.*;

/**
 * 实际协议转换与设备稳定标记测试，避免留样读数误用。
 */
public class ScaleReadingTest {
    @Test
    public void hengdingConverts143GramsAndReadsStable() {
        ScaleReading r = ScaleReading.parse("恒定", new byte[]{10, 13, '+', '0', '.', '1', '4', '3', ' ', 'S'}, 10);
        assertNotNull(r);
        assertEquals(0, new BigDecimal("0.143").compareTo(r.kg));
        assertTrue(r.deviceStable);
        assertTrue(r.stabilityReported);
    }

    @Test
    public void asciiRespectsUnstableAndUnits() {
        ScaleReading r = ScaleReading.parse("触为", "US,+143.5 g\r\n".getBytes(StandardCharsets.US_ASCII), 1);
        assertNotNull(r);
        assertFalse(r.deviceStable);
        assertTrue(r.stabilityReported);
        assertEquals(0, new BigDecimal("0.1435").compareTo(r.kg));
    }

    @Test
    public void malformedPacketDoesNotBecomeZero() {
        assertNull(ScaleReading.parse("恒定", new byte[]{10, 13}, 1));
        assertNull(ScaleReading.parse("触为", "no-weight".getBytes(StandardCharsets.US_ASCII), 1));
    }
}


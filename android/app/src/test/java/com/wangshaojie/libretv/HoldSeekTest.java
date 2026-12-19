package com.wangshaojie.libretv;

import org.junit.Test;
import static org.junit.Assert.*;

public class HoldSeekTest {
    @Test
    public void progressiveAccelerationReaches50MinQuickly() {
        long duration = 120L * 60L * 1000L; // 2 小时电影
        // 前慢：前 1.2 秒步长小，便于微调
        assertEquals(5000, PlayerActivity.holdStep(500, duration));
        assertTrue(PlayerActivity.holdStep(1500, duration) > PlayerActivity.holdStep(500, duration));
        assertTrue(PlayerActivity.holdStep(3000, duration) > PlayerActivity.holdStep(1500, duration));
        assertTrue(PlayerActivity.holdStep(4500, duration) > PlayerActivity.holdStep(3000, duration));
        assertTrue(PlayerActivity.holdStep(6500, duration) > PlayerActivity.holdStep(4500, duration));

        // 模拟按住 7 秒的总前进量应轻松超过 50 分钟（3,000,000 ms）
        long pos = 10000L; // 首次按下 10 秒
        long t = 260L;
        while (t <= 7000L) {
            pos += PlayerActivity.holdStep(t, duration);
            t += PlayerActivity.holdInterval(t);
        }
        assertTrue("Expected > 50 min after 7s hold, got " + (pos / 60000L) + " min", pos >= 50L * 60L * 1000L);
    }

    @Test
    public void shortVideoStepIsCappedToPreventOvershoot() {
        long shortVideo = 5L * 60L * 1000L; // 5 分钟短视频
        // 即使按住 7 秒，单跳也不超过总时长 1/20（15 秒）
        assertEquals(15000, PlayerActivity.holdStep(7000, shortVideo));
    }
}

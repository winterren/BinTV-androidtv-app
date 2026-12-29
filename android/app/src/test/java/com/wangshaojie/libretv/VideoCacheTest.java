package com.wangshaojie.libretv;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class VideoCacheTest {
    @Test
    public void pickBestVariantSelectsHighestBandwidth() {
        String master = "#EXTM3U\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360\n"
                + "low/index.m3u8\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1920x1080\n"
                + "1080p/index.m3u8\n";
        VideoCache.VariantPick pick = VideoCache.pickBestVariant(master, "https://cdn.example.com/v/master.m3u8");
        assertNotNull(pick);
        assertEquals("https://cdn.example.com/v/1080p/index.m3u8", pick.url);
        assertEquals(2400000L, pick.bandwidthBps);
    }

    @Test
    public void parseAndRewriteLocalHlsPlaylist() {
        String media = "#EXTM3U\n"
                + "#EXT-X-VERSION:3\n"
                + "#EXT-X-TARGETDURATION:10\n"
                + "#EXT-X-KEY:METHOD=AES-128,URI=\"enc.key\"\n"
                + "#EXTINF:9.5,\n"
                + "chunk0.ts\n"
                + "#EXTINF:10.0,\n"
                + "chunk1.ts\n"
                + "#EXT-X-ENDLIST\n";
        VideoCache.HlsMedia parsed = VideoCache.parseMediaPlaylist(media, "https://cdn.example.com/live/play.m3u8");
        assertEquals(2, parsed.segments.size());
        assertEquals("https://cdn.example.com/live/chunk0.ts", parsed.segments.get(0));
        assertEquals(19.5, parsed.durationSec, 0.01);
        assertTrue(parsed.keyUrls.contains("https://cdn.example.com/live/enc.key"));

        Map<String, String> keys = Collections.singletonMap("https://cdn.example.com/live/enc.key", "key_0.bin");
        String local = VideoCache.rewriteLocalPlaylist(parsed, keys, Collections.emptyMap());
        assertTrue(local.contains("URI=\"key_0.bin\""));
        assertTrue(local.contains("seg_00000.ts"));
        assertTrue(local.contains("seg_00001.ts"));
        assertFalse(local.contains("chunk0.ts"));
    }

    @Test
    public void estimateHlsBytesPrefersSamplesAndFallsBackToBandwidth() {
        long bySamples = VideoCache.estimateHlsBytes(100, Arrays.asList(1_000_000L, 1_200_000L, 1_400_000L), 0, 600);
        assertEquals(120_000_000L, bySamples);

        long byBw = VideoCache.estimateHlsBytes(100, Collections.emptyList(), 2_000_000L, 800);
        assertEquals(200_000_000L, byBw);
    }

    @Test
    public void quotaEnforcementRespectsDefaultTwoPointFiveGb() {
        long limit = (long) Store.DEFAULT_CACHE_LIMIT_MB * 1024L * 1024L;
        assertEquals(2_684_354_560L, limit);
        assertEquals("2.5 GB", VideoCache.formatLimitMb(Store.DEFAULT_CACHE_LIMIT_MB));
        assertTrue(VideoCache.withinQuota(1_000_000_000L, 1_500_000_000L, limit));
        assertFalse(VideoCache.withinQuota(2_000_000_000L, 700_000_000L, limit));
    }

    @Test
    public void formatBytesFormatsReadableUnits() {
        assertEquals("0 B", VideoCache.formatBytes(0));
        assertEquals("512 KB", VideoCache.formatBytes(512 * 1024L));
        assertEquals("348.5 MB", VideoCache.formatBytes((long) (348.5 * 1024 * 1024)));
        assertEquals("2.50 GB", VideoCache.formatBytes(2560L * 1024L * 1024L));
    }

    @Test
    public void parseCustomLimitGbSupportsDecimalsAndRejectsInvalid() {
        assertEquals(2560, VideoCache.parseLimitGbToMb("2.5"));
        assertEquals(3072, VideoCache.parseLimitGbToMb("3"));
        assertEquals(12800, VideoCache.parseLimitGbToMb("12.5 GB"));
        assertEquals(512, VideoCache.parseLimitGbToMb("0.5"));
        assertEquals("2.5 GB", VideoCache.formatLimitMb(2560));
        assertEquals("3 GB", VideoCache.formatLimitMb(3072));
        assertEquals("0.5 GB", VideoCache.formatLimitMb(512));
        assertEquals("256 MB", VideoCache.formatLimitMb(256));
        assertEquals(-1, VideoCache.parseLimitGbToMb("0"));
        assertEquals(-1, VideoCache.parseLimitGbToMb("-2"));
        assertEquals(-1, VideoCache.parseLimitGbToMb("9999"));
        assertEquals(-1, VideoCache.parseLimitGbToMb("abc"));
    }

    @Test
    public void deviceStorageAwareMaxAndRecommendedDefaults() {
        long gb = 1024L * 1024L * 1024L;
        // 低于 1 GB：不建议开启
        assertTrue(VideoCache.isStorageTooLowToEnable((long) (0.8 * gb)));
        assertFalse(VideoCache.isStorageTooLowToEnable(2 * gb));

        // 仅剩 2 GB：默认推荐 1.0 GB，允许最大上限 1.5 GB（严格小于设备剩余空间）
        assertEquals(1536, VideoCache.maxAllowedLimitMb(2 * gb, 0));
        assertEquals(1024, VideoCache.recommendedDefaultLimitMb(2 * gb, 0));

        // 空间充裕（10 GB）：默认推荐 2.5 GB，最大上限 9.5 GB
        assertEquals(9728, VideoCache.maxAllowedLimitMb(10 * gb, 0));
        assertEquals(2560, VideoCache.recommendedDefaultLimitMb(10 * gb, 0));

        // 极端低空间（400 MB）：允许上限为 0，禁止开启
        assertEquals(0, VideoCache.maxAllowedLimitMb(400L * 1024L * 1024L, 0));
        assertEquals(0, VideoCache.recommendedDefaultLimitMb(400L * 1024L * 1024L, 0));
    }
}

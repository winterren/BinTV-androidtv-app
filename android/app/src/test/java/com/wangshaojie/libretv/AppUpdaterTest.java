package com.wangshaojie.libretv;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class AppUpdaterTest {
    @Test public void parsesValidUpdateManifest() throws Exception {
        String json = "{"
                + "\"versionCode\": 42,"
                + "\"versionName\": \"2.3.1-tv\","
                + "\"tag\": \"v2.3.1\","
                + "\"apkName\": \"BinTV-v2.3.1-tv-universal.apk\","
                + "\"apkUrl\": \"https://github.com/winterren/BinTV-androidtv-app/releases/download/v2.3.1/BinTV-v2.3.1-tv-universal.apk\","
                + "\"sha256\": \"ABCDEF0123456789\","
                + "\"sizeBytes\": 4216481,"
                + "\"publishedAt\": \"2026-12-21\","
                + "\"notes\": [\"新增自动更新\", \"修复细节\"]"
                + "}";
        AppUpdater.ReleaseInfo info = AppUpdater.parse(json);
        assertEquals(42, info.versionCode);
        assertEquals("2.3.1-tv", info.versionName);
        assertEquals("v2.3.1", info.tag);
        assertEquals("BinTV-v2.3.1-tv-universal.apk", info.apkName);
        assertEquals("abcdef0123456789", info.sha256);
        assertEquals(4216481L, info.sizeBytes);
        assertEquals("2026-12-21", info.publishedAt);
        assertEquals(2, info.notes.size());
        assertEquals("新增自动更新", info.notes.get(0));
    }

    @Test public void detectsNewerVersionByVersionCode() throws Exception {
        String json = "{\"versionCode\": 41, \"versionName\": \"2.3.0-tv\", \"apkUrl\": \"https://example.com/app.apk\"}";
        AppUpdater.ReleaseInfo info = AppUpdater.parse(json);
        assertTrue(AppUpdater.isNewer(info, 40));
        assertFalse(AppUpdater.isNewer(info, 41));
        assertFalse(AppUpdater.isNewer(info, 42));
    }

    @Test(expected = org.json.JSONException.class)
    public void rejectsManifestWithInvalidApkUrl() throws Exception {
        AppUpdater.parse("{\"versionCode\": 41, \"versionName\": \"2.3.0-tv\", \"apkUrl\": \"file:///sdcard/evil.apk\"}");
    }

    @Test public void addsMirrorFallbackForGithubReleases() {
        String gh = "https://github.com/winterren/BinTV-androidtv-app/releases/download/v2.3.0/BinTV-v2.3.0-tv-universal.apk";
        List<String> mirrors = AppUpdater.downloadMirrors(gh);
        assertEquals(2, mirrors.size());
        assertEquals(gh, mirrors.get(0));
        assertEquals("https://gh-proxy.com/" + gh, mirrors.get(1));

        List<String> other = AppUpdater.downloadMirrors("https://cdn.example.com/app.apk");
        assertEquals(1, other.size());
    }
}

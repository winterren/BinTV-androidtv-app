package com.wangshaojie.libretv;

import android.net.Uri;
import org.json.*;
import java.util.*;

/**
 * 影视搜索联想引擎：
 * 支持中文拼音首字母（如 KB -> 狂飙，QYN -> 庆余年）、全拼、中文与英文片名联想。
 */
final class TvSearchHelper {
    static final class Suggestion {
        final String title;
        final String meta;
        Suggestion(String title, String meta) {
            this.title = title;
            this.meta = meta;
        }
    }

    private static final String[] NOISE_SUFFIX = {
        "免费", "全集", "在线观看", "完整版", "高清", "百度云", "迅雷", "下载", "大结局"
    };

    private TvSearchHelper() {}

    static List<Suggestion> suggest(String query) {
        List<Suggestion> out = new ArrayList<>();
        if (query == null) return out;
        String q = query.trim();
        if (q.isEmpty()) return out;
        try {
            String url = "https://suggest.video.iqiyi.com/?if=mobile&key=" + Uri.encode(q);
            Map<String, String> headers = new HashMap<>();
            headers.put("User-Agent", Net.BROWSER_UA);
            headers.put("Referer", "https://www.iqiyi.com/");
            String body = Net.get(url, headers);
            return parseIqiyi(body);
        } catch (Exception ignored) {
            return out;
        }
    }

    static List<Suggestion> parseIqiyi(String json) {
        List<Suggestion> out = new ArrayList<>();
        if (json == null || json.isEmpty()) return out;
        try {
            JSONObject root = new JSONObject(json);
            JSONArray data = root.optJSONArray("data");
            if (data == null) return out;
            Set<String> seen = new LinkedHashSet<>();
            for (int i = 0; i < data.length() && out.size() < 12; i++) {
                JSONObject item = data.optJSONObject(i);
                if (item == null) continue;
                String name = item.optString("name", "").trim();
                if (name.isEmpty() || isNoise(name)) continue;
                if (!seen.add(name.toLowerCase(Locale.ROOT))) continue;
                String cname = item.optString("cname", "").trim();
                int year = item.optInt("year", 0);
                StringBuilder meta = new StringBuilder();
                if (!cname.isEmpty()) meta.append(cname);
                if (year >= 1950 && year <= 2030 && item.optLong("aid", 0) > 0) {
                    if (meta.length() > 0) meta.append(" · ");
                    meta.append(year);
                }
                out.add(new Suggestion(name, meta.toString()));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static boolean isNoise(String name) {
        for (String bad : NOISE_SUFFIX) {
            if (name.contains(bad)) return true;
        }
        return false;
    }
}

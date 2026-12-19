package com.wangshaojie.libretv;

import android.net.Uri;
import java.util.*;
import java.io.IOException;
import org.json.*;

@androidx.media3.common.util.UnstableApi
final class Discover {
    static String key(String type, String tag) { return key(type, tag, "recommend"); }
    static String key(String type, String tag, String sort) {
        String s = (sort == null || sort.isEmpty()) ? "recommend" : sort;
        return "recommend".equals(s) ? ("discover:" + type + ":" + tag) : ("discover:" + type + ":" + tag + ":" + s);
    }

    static String filterKey(String type, String genre, String region, String sort) {
        String g = isAll(genre) ? "全部" : genre.trim();
        String r = isAll(region) ? "全部" : region.trim();
        String s = normalizeSort(sort);
        return "discover:v2:" + type + ":" + g + ":" + r + ":" + s;
    }

    static boolean isAll(String v) {
        return v == null || v.trim().isEmpty() || "全部".equals(v.trim());
    }

    static String normalizeSort(String sort) {
        if ("T".equals(sort) || "U".equals(sort) || "R".equals(sort) || "S".equals(sort)) return sort;
        if ("rank".equals(sort)) return "S";
        if ("time".equals(sort)) return "R";
        return "U";
    }

    static List<Catalog.Item> load(Store store, String type, String tag, int offset) throws Exception {
        return load(store, type, tag, "recommend", offset);
    }

    /**
     * 多维组合片单加载：支持「类型 × 地区 × 排序」独立组合筛选。
     * 优先走豆瓣 rexxar recommend 接口，异常时自动回退到 search_subjects / 本地片源。
     */
    static List<Catalog.Item> loadFiltered(Store store, String type, String genre, String region, String sort, int offset) throws Exception {
        String g = isAll(genre) ? "" : genre.trim();
        String r = isAll(region) ? "" : region.trim();
        String s = normalizeSort(sort);
        String cacheKey = filterKey(type, g, r, s);
        List<Catalog.Item> cached = store.cached(cacheKey);
        if (offset == 0 && !cached.isEmpty() && System.currentTimeMillis() - store.object(cacheKey).optLong("time") < 10 * 60 * 1000) {
            return cached;
        }
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", Net.BROWSER_UA);
        headers.put("Referer", "tv".equals(type) ? "https://movie.douban.com/tv/" : "https://movie.douban.com/explore");
        headers.put("Accept", "application/json");
        if (!store.object("preferences").optString("discover", "douban").equals("cms")) {
            try {
                JSONObject selected = new JSONObject();
                List<String> tags = new ArrayList<>();
                if ("tv".equals(type)) {
                    if ("综艺".equals(g)) {
                        selected.put("形式", "综艺");
                        tags.add("综艺");
                    } else if (!g.isEmpty() || !r.isEmpty()) {
                        selected.put("形式", "电视剧");
                        tags.add("电视剧");
                        if (!g.isEmpty()) { selected.put("类型", g); tags.add(g); }
                    }
                } else {
                    if (!g.isEmpty()) { selected.put("类型", g); tags.add(g); }
                }
                if (!r.isEmpty()) { selected.put("地区", r); tags.add(r); }

                StringBuilder tagJoin = new StringBuilder();
                for (int i = 0; i < tags.size(); i++) {
                    if (i > 0) tagJoin.append(',');
                    tagJoin.append(tags.get(i));
                }
                String endpoint = "tv".equals(type) ? "tv" : "movie";
                String url = "https://m.douban.com/rexxar/api/v2/" + endpoint + "/recommend?refresh=0"
                        + "&start=" + offset
                        + "&count=24"
                        + "&selected_categories=" + Uri.encode(selected.toString())
                        + "&uncollect=false"
                        + "&tags=" + Uri.encode(tagJoin.toString())
                        + "&sort=" + Uri.encode(s);
                List<Catalog.Item> result = Catalog.rexxarRecommendations(Net.get(url, headers), type);
                if (!result.isEmpty()) {
                    if (offset == 0) store.cache(cacheKey, result);
                    return result;
                }
            } catch (Exception e) {
                if (Thread.currentThread().isInterrupted()) throw e;
            }
        }
        // 自动回退到旧单标签接口或本地 CMS 片源
        String fallbackTag = !g.isEmpty() ? g : (!r.isEmpty() ? r : "热门");
        String fallbackSort = "S".equals(s) ? "rank" : ("R".equals(s) ? "time" : "recommend");
        return load(store, type, fallbackTag, fallbackSort, offset);
    }

    static List<Catalog.Item> load(Store store, String type, String tag, String sort, int offset) throws Exception {
        String s = (sort == null || sort.isEmpty()) ? "recommend" : sort;
        String cacheKey = key(type, tag, s);
        List<Catalog.Item> cached = store.cached(cacheKey);
        if (offset == 0 && !cached.isEmpty() && System.currentTimeMillis() - store.object(cacheKey).optLong("time") < 10 * 60 * 1000) {
            return cached;
        }
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", Net.BROWSER_UA);
        headers.put("Referer", "https://movie.douban.com/");
        headers.put("Accept", "application/json");
        if (!store.object("preferences").optString("discover", "douban").equals("cms")) {
            try {
                String url = "https://movie.douban.com/j/search_subjects?type=" + type
                        + "&tag=" + Uri.encode(tag)
                        + "&sort=" + Uri.encode(s)
                        + "&page_limit=24&page_start=" + offset;
                List<Catalog.Item> result = Catalog.recommendations(Net.get(url, headers), type);
                if (!result.isEmpty()) {
                    if (offset == 0) store.cache(cacheKey, result);
                    return result;
                }
            } catch (Exception e) {
                if (Thread.currentThread().isInterrupted()) throw e;
            }
        }
        if (offset > 0) return Collections.emptyList();
        JSONArray sources = store.array("sources");
        List<Catalog.Item> fallback = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int tried = 0;
        for (int n = 0; n < sources.length() && tried < 3 && fallback.size() < 16; n++) {
            JSONObject src = sources.optJSONObject(n);
            if (src == null || !src.optString("type").equals("vod") || !src.optBoolean("enabled", true)) continue;
            tried++;
            try {
                List<Catalog.Item> list = Catalog.search(
                        Net.get(MainActivity.cmsUrl(src.optString("url"), "videolist", null, null)),
                        src.optString("url"), src.optString("name"));
                for (Catalog.Item item : list) {
                    boolean tv = item.category.contains("剧") || item.remarks.contains("集");
                    if (type.equals("tv") != tv) continue;
                    if (seen.add(Catalog.titleKey(item.title))) fallback.add(item);
                }
            } catch (Exception e) {
                if (Thread.currentThread().isInterrupted()) throw e;
            }
        }
        if (fallback.isEmpty()) {
            if (!cached.isEmpty()) return cached;
            throw new IOException("推荐暂未加载成功，可重试或直接搜索片名");
        }
        store.cache(cacheKey, fallback);
        return fallback;
    }
}

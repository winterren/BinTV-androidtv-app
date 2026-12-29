package com.wangshaojie.libretv;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 离线视频缓存引擎（默认关闭，需在「我的 → 设置」中开启）。
 *
 * 设计要点：
 *   - 支持 Apple CMS 主流 HLS (.m3u8，含 Master 多码率选择、AES-128 Key、fMP4 EXT-X-MAP) 与直链 MP4/MKV。
 *   - 详情页「缓存剧集」前先做轻量容量探测：MP4 取精确 Content-Length，HLS 采样 3 个分片估算总大小。
 *   - 严格执行总容量上限（默认 2.5 GB），启动前与下载中双重校验，同时保留至少 200 MB 系统可用空间。
 *   - 下载完成后写入本地相对路径 index.m3u8（或 video.mp4）于 filesDir/video-cache，
 *     Media3 ExoPlayer 通过 file:// 原生离线播放，手机断网/飞行模式亦可流畅观看。
 */
final class VideoCache {
    static final int STATE_QUEUED = 0;
    static final int STATE_DOWNLOADING = 1;
    static final int STATE_DONE = 2;
    static final int STATE_ERROR = 3;

    private static final long MIN_FREE_HEADROOM_BYTES = 512L * 1024L * 1024L; // 至少预留 0.5 GB 系统安全空间
    static final long LOW_STORAGE_WARN_BYTES = 1024L * 1024L * 1024L;       // 设备剩余低于 1 GB 不建议开启离线缓存
    private static final Pattern URI_ATTR = Pattern.compile("URI=\"([^\"]+)\"");
    private static final Pattern BANDWIDTH_ATTR = Pattern.compile("BANDWIDTH=(\\d+)");

    interface Listener {
        void onCacheChanged();
    }

    static final class SizeEstimate {
        final long bytes;
        final boolean approximate;
        final boolean hls;
        final int segmentCount;
        final double durationSec;

        SizeEstimate(long bytes, boolean approximate, boolean hls, int segmentCount, double durationSec) {
            this.bytes = bytes;
            this.approximate = approximate;
            this.hls = hls;
            this.segmentCount = segmentCount;
            this.durationSec = durationSec;
        }

        String format() {
            if (bytes <= 0) return "大小未知";
            return (approximate ? "约 " : "") + formatBytes(bytes);
        }
    }

    static final class VariantPick {
        final String url;
        final long bandwidthBps;
        VariantPick(String url, long bandwidthBps) { this.url = url; this.bandwidthBps = bandwidthBps; }
    }

    static final class HlsMedia {
        final List<String> rawLines = new ArrayList<>();
        final List<String> segments = new ArrayList<>();
        final LinkedHashSet<String> keyUrls = new LinkedHashSet<>();
        final LinkedHashSet<String> mapUrls = new LinkedHashSet<>();
        double durationSec;
    }

    static final class Entry {
        String id = "";
        String url = "";
        String seriesTitle = "";
        String episodeTitle = "";
        String fullTitle = "";
        String poster = "";
        String source = "";
        String sourceName = "";
        String vodId = "";
        final Map<String, String> headers = new LinkedHashMap<>();
        boolean hls;
        int state = STATE_QUEUED;
        long bytesDownloaded;
        long totalBytes;
        int doneSegments;
        int totalSegments;
        String localPath = "";
        String error = "";
        long createdAt;

        int progressPercent() {
            if (state == STATE_DONE) return 100;
            if (hls && totalSegments > 0) return (int) Math.min(99, doneSegments * 100L / totalSegments);
            if (totalBytes > 0) return (int) Math.min(99, bytesDownloaded * 100L / totalBytes);
            return 0;
        }

        Catalog.Item toCatalogItem() {
            Catalog.Item i = new Catalog.Item();
            i.title = fullTitle.isEmpty() ? (seriesTitle + (episodeTitle.isEmpty() ? "" : " · " + episodeTitle)) : fullTitle;
            i.url = url;
            i.poster = poster;
            i.source = source;
            i.sourceName = sourceName.isEmpty() ? "离线缓存" : sourceName;
            i.vodId = vodId;
            i.live = false;
            i.headers.putAll(headers);
            return i;
        }

        JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("url", url);
                o.put("seriesTitle", seriesTitle);
                o.put("episodeTitle", episodeTitle);
                o.put("fullTitle", fullTitle);
                o.put("poster", poster);
                o.put("source", source);
                o.put("sourceName", sourceName);
                o.put("vodId", vodId);
                o.put("hls", hls);
                o.put("state", state);
                o.put("bytesDownloaded", bytesDownloaded);
                o.put("totalBytes", totalBytes);
                o.put("doneSegments", doneSegments);
                o.put("totalSegments", totalSegments);
                o.put("localPath", localPath);
                o.put("error", error);
                o.put("createdAt", createdAt);
                if (!headers.isEmpty()) {
                    JSONObject h = new JSONObject();
                    for (Map.Entry<String, String> kv : headers.entrySet()) h.put(kv.getKey(), kv.getValue());
                    o.put("headers", h);
                }
            } catch (Exception ignored) {}
            return o;
        }

        static Entry fromJson(JSONObject o) {
            Entry e = new Entry();
            e.id = o.optString("id", "");
            e.url = o.optString("url", "");
            e.seriesTitle = o.optString("seriesTitle", "");
            e.episodeTitle = o.optString("episodeTitle", "");
            e.fullTitle = o.optString("fullTitle", "");
            e.poster = o.optString("poster", "");
            e.source = o.optString("source", "");
            e.sourceName = o.optString("sourceName", "");
            e.vodId = o.optString("vodId", "");
            e.hls = o.optBoolean("hls", false);
            e.state = o.optInt("state", STATE_ERROR);
            e.bytesDownloaded = o.optLong("bytesDownloaded", 0);
            e.totalBytes = o.optLong("totalBytes", 0);
            e.doneSegments = o.optInt("doneSegments", 0);
            e.totalSegments = o.optInt("totalSegments", 0);
            e.localPath = o.optString("localPath", "");
            e.error = o.optString("error", "");
            e.createdAt = o.optLong("createdAt", 0);
            JSONObject h = o.optJSONObject("headers");
            if (h != null) {
                for (Iterator<String> it = h.keys(); it.hasNext(); ) {
                    String k = it.next();
                    e.headers.put(k, h.optString(k, ""));
                }
            }
            return e;
        }

        Entry copy() {
            return fromJson(toJson());
        }
    }

    private static volatile VideoCache instance;

    static VideoCache get(Context context) {
        if (instance == null) {
            synchronized (VideoCache.class) {
                if (instance == null) instance = new VideoCache(context.getApplicationContext());
            }
        }
        return instance;
    }

    private final Context appContext;
    private final File rootDir;
    private final File indexFile;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService queueExec = Executors.newSingleThreadExecutor();
    private final ExecutorService segPool = Executors.newFixedThreadPool(3);
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ConcurrentHashMap<String, SizeEstimate> probeCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicBoolean> cancelFlags = new ConcurrentHashMap<>();
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();

    private VideoCache(Context appContext) {
        this.appContext = appContext;
        this.rootDir = new File(appContext.getFilesDir(), "video-cache");
        if (!rootDir.exists()) rootDir.mkdirs();
        this.indexFile = new File(rootDir, "index.json");
        loadIndexAndCleanOrphans();
    }

    void addListener(Listener l) { if (l != null) listeners.addIfAbsent(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    private void notifyListeners() {
        mainHandler.post(() -> {
            for (Listener l : listeners) {
                try { l.onCacheChanged(); } catch (Exception ignored) {}
            }
        });
    }

    private synchronized void loadIndexAndCleanOrphans() {
        entries.clear();
        Set<String> validDirs = new HashSet<>();
        if (indexFile.isFile()) {
            try {
                byte[] data = readFileBytes(indexFile);
                JSONArray arr = new JSONArray(new String(data, StandardCharsets.UTF_8));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    Entry e = Entry.fromJson(o);
                    if (e.url.isEmpty() || e.id.isEmpty()) continue;
                    if (e.state == STATE_DONE && !e.localPath.isEmpty() && new File(e.localPath).isFile()) {
                        File dir = new File(rootDir, e.id);
                        long actual = dirSize(dir);
                        if (actual > 0) {
                            e.bytesDownloaded = actual;
                            e.totalBytes = actual;
                        }
                        entries.put(e.url, e);
                        validDirs.add(e.id);
                    } else {
                        // 上次未完成的任务在重启后自动清理临时分片，避免占用孤儿空间
                        deleteRecursive(new File(rootDir, e.id));
                    }
                }
            } catch (Exception ignored) {}
        }
        File[] children = rootDir.listFiles();
        if (children != null) {
            for (File f : children) {
                if (f.isDirectory() && !validDirs.contains(f.getName())) deleteRecursive(f);
            }
        }
        saveIndexLocked();
    }

    private void saveIndexLocked() {
        try {
            if (!rootDir.exists()) rootDir.mkdirs();
            JSONArray arr = new JSONArray();
            for (Entry e : entries.values()) arr.put(e.toJson());
            File tmp = new File(rootDir, "index.json.tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(indexFile)) {
                try (FileOutputStream fos = new FileOutputStream(indexFile)) {
                    fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
                }
                tmp.delete();
            }
        } catch (Exception ignored) {}
    }

    synchronized Entry entryForUrl(String url) {
        if (url == null || url.isEmpty()) return null;
        Entry e = entries.get(url);
        return e == null ? null : e.copy();
    }

    /** 供 PlayerActivity 直接检测并优先离线播放。 */
    static File localFileForUrl(Context context, String url) {
        if (context == null || url == null || url.isEmpty()) return null;
        Entry e = get(context).entryForUrl(url);
        if (e == null || e.state != STATE_DONE || e.localPath.isEmpty()) return null;
        File f = new File(e.localPath);
        return f.isFile() ? f : null;
    }

    synchronized List<Entry> listAll() {
        List<Entry> active = new ArrayList<>();
        List<Entry> done = new ArrayList<>();
        for (Entry e : entries.values()) {
            Entry c = e.copy();
            if (c.state == STATE_DOWNLOADING || c.state == STATE_QUEUED) active.add(c);
            else done.add(c);
        }
        Collections.sort(done, (a, b) -> Long.compare(b.createdAt, a.createdAt));
        active.addAll(done);
        return active;
    }

    synchronized List<Entry> listCompletedForSeries(String seriesTitle) {
        String key = Catalog.titleKey(seriesTitle);
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries.values()) {
            if (e.state != STATE_DONE || e.localPath.isEmpty() || !new File(e.localPath).isFile()) continue;
            if (Catalog.titleKey(e.seriesTitle).equals(key)) out.add(e.copy());
        }
        Collections.sort(out, (a, b) -> Long.compare(a.createdAt, b.createdAt));
        return out;
    }

    synchronized int completedCount() {
        int n = 0;
        for (Entry e : entries.values()) if (e.state == STATE_DONE) n++;
        return n;
    }

    synchronized int activeCount() {
        int n = 0;
        for (Entry e : entries.values()) if (e.state == STATE_DOWNLOADING || e.state == STATE_QUEUED) n++;
        return n;
    }

    synchronized long totalUsedBytes() {
        long sum = 0;
        for (Entry e : entries.values()) {
            if (e.state == STATE_DONE || e.state == STATE_DOWNLOADING) sum += Math.max(0, e.bytesDownloaded);
        }
        return sum;
    }

    long limitBytes() {
        long configured = new Store(appContext).cacheLimitBytes();
        int maxMb = maxAllowedLimitMb(deviceUsableBytes(), totalUsedBytes());
        if (maxMb <= 0) return 0L;
        return Math.min(configured, (long) maxMb * 1024L * 1024L);
    }

    int effectiveLimitMb() {
        int configured = new Store(appContext).cacheLimitMb();
        int maxMb = maxAllowedLimitMb(deviceUsableBytes(), totalUsedBytes());
        if (maxMb <= 0) return 0;
        return Math.min(configured, maxMb);
    }

    long deviceUsableBytes() {
        return rootDir.getUsableSpace();
    }

    SizeEstimate cachedProbe(String url) {
        return url == null ? null : probeCache.get(url);
    }

    /** 探测单集容量（MP4 精确 Content-Length；HLS 采样 3 分片估算总大小）。 */
    SizeEstimate probeSize(Catalog.Item episode) {
        if (episode == null || episode.url == null || episode.url.isEmpty()) {
            return new SizeEstimate(-1, true, false, 0, 0);
        }
        SizeEstimate cached = probeCache.get(episode.url);
        if (cached != null) return cached;

        SizeEstimate result;
        try {
            boolean looksHls = isLikelyHls(episode.url);
            if (!looksHls) {
                long len = headContentLength(episode.url, episode.headers);
                if (len > 0) {
                    result = new SizeEstimate(len, false, false, 1, 0);
                    probeCache.put(episode.url, result);
                    return result;
                }
            }
            // 按 HLS 列表解析（若非 m3u8 则回退未知）
            String text = Net.get(episode.url, episode.headers);
            if (text != null && text.contains("#EXTM3U")) {
                String mediaUrl = episode.url;
                String mediaText = text;
                long bandwidth = 0;
                if (text.contains("#EXT-X-STREAM-INF")) {
                    VariantPick pick = pickBestVariant(text, episode.url);
                    if (pick != null) {
                        mediaUrl = pick.url;
                        bandwidth = pick.bandwidthBps;
                        mediaText = Net.get(mediaUrl, episode.headers);
                    }
                }
                HlsMedia media = parseMediaPlaylist(mediaText, mediaUrl);
                List<Long> samples = new ArrayList<>();
                if (!media.segments.isEmpty()) {
                    int n = media.segments.size();
                    int[] idxs = n == 1 ? new int[]{0}
                            : (n == 2 ? new int[]{0, 1} : new int[]{n / 6, n / 2, (n * 5) / 6});
                    for (int idx : idxs) {
                        long segLen = headContentLength(media.segments.get(idx), episode.headers);
                        if (segLen > 0) samples.add(segLen);
                    }
                }
                long est = estimateHlsBytes(media.segments.size(), samples, bandwidth, media.durationSec);
                result = new SizeEstimate(est, true, true, media.segments.size(), media.durationSec);
            } else {
                long len = headContentLength(episode.url, episode.headers);
                result = new SizeEstimate(len, false, false, len > 0 ? 1 : 0, 0);
            }
        } catch (Exception e) {
            result = new SizeEstimate(-1, true, isLikelyHls(episode.url), 0, 0);
        }
        probeCache.put(episode.url, result);
        return result;
    }

    /** 将单集加入离线缓存队列；返回 null 表示入队成功，否则返回中文错误提示。 */
    synchronized String enqueue(Catalog.Item episode, String seriesTitle, String episodeTitle, long estimatedBytes) {
        if (episode == null || episode.url == null || episode.url.isEmpty()) return "剧集播放地址无效";
        if (Catalog.httpUrl(episode.url, null) == null) return "仅支持 HTTP/HTTPS 视频地址缓存";
        Entry existing = entries.get(episode.url);
        if (existing != null) {
            if (existing.state == STATE_DONE && !existing.localPath.isEmpty() && new File(existing.localPath).isFile()) {
                return "该集已完成离线缓存";
            }
            if (existing.state == STATE_DOWNLOADING || existing.state == STATE_QUEUED) {
                return "该集已在缓存队列中";
            }
        }
        long limit = limitBytes();
        long used = totalUsedBytes();
        if (estimatedBytes > 0 && !withinQuota(used, estimatedBytes, limit)) {
            long remain = Math.max(0, limit - used);
            return "缓存空间不足：预计需要 " + formatBytes(estimatedBytes)
                    + "，剩余额度仅 " + formatBytes(remain) + "（上限 " + formatBytes(limit) + "）。请先清理缓存或调高上限。";
        }
        if (used >= limit) {
            return "已达到缓存容量上限（" + formatBytes(limit) + "），请先清理部分缓存或调高上限。";
        }
        long usable = rootDir.getUsableSpace();
        if (usable < MIN_FREE_HEADROOM_BYTES + Math.max(0, estimatedBytes)) {
            return "设备剩余存储空间不足（当前设备仅剩 " + formatBytes(usable)
                    + (estimatedBytes > 0 ? ("，本集约需 " + formatBytes(estimatedBytes)) : "")
                    + "，需至少预留 0.5 GB 系统安全空间）。";
        }

        Entry e = new Entry();
        e.id = idForUrl(episode.url);
        e.url = episode.url;
        e.seriesTitle = seriesTitle == null || seriesTitle.isEmpty() ? Catalog.seriesTitle(episode) : seriesTitle;
        e.episodeTitle = episodeTitle == null || episodeTitle.isEmpty() ? Catalog.episodeTitle(episode) : episodeTitle;
        e.fullTitle = episode.title == null || episode.title.isEmpty()
                ? (e.seriesTitle + (e.episodeTitle.isEmpty() ? "" : " · " + e.episodeTitle))
                : episode.title;
        e.poster = episode.poster == null ? "" : episode.poster;
        e.source = episode.source == null ? "" : episode.source;
        e.sourceName = episode.sourceName == null ? "" : episode.sourceName;
        e.vodId = episode.vodId == null ? "" : episode.vodId;
        e.headers.putAll(episode.headers);
        e.hls = isLikelyHls(episode.url);
        e.state = STATE_QUEUED;
        e.totalBytes = Math.max(0, estimatedBytes);
        e.createdAt = System.currentTimeMillis();

        entries.put(e.url, e);
        AtomicBoolean cancelFlag = new AtomicBoolean(false);
        cancelFlags.put(e.url, cancelFlag);
        saveIndexLocked();
        notifyListeners();

        final String url = e.url;
        queueExec.submit(() -> runDownload(url, cancelFlag));
        return null;
    }

    synchronized void cancel(String url) {
        if (url == null) return;
        AtomicBoolean flag = cancelFlags.remove(url);
        if (flag != null) flag.set(true);
        Entry e = entries.get(url);
        if (e != null && e.state != STATE_DONE) {
            entries.remove(url);
            deleteRecursive(new File(rootDir, e.id));
            saveIndexLocked();
            notifyListeners();
        }
    }

    synchronized boolean delete(String url) {
        if (url == null) return false;
        AtomicBoolean flag = cancelFlags.remove(url);
        if (flag != null) flag.set(true);
        Entry e = entries.remove(url);
        if (e == null) return false;
        deleteRecursive(new File(rootDir, e.id));
        saveIndexLocked();
        notifyListeners();
        return true;
    }

    synchronized int clearAll() {
        int count = entries.size();
        for (AtomicBoolean flag : cancelFlags.values()) flag.set(true);
        cancelFlags.clear();
        for (Entry e : entries.values()) deleteRecursive(new File(rootDir, e.id));
        entries.clear();
        saveIndexLocked();
        notifyListeners();
        return count;
    }

    private void runDownload(String url, AtomicBoolean cancelled) {
        Entry entry;
        synchronized (this) {
            entry = entries.get(url);
            if (entry == null || cancelled.get()) return;
            entry.state = STATE_DOWNLOADING;
            entry.error = "";
            entry.bytesDownloaded = 0;
            entry.doneSegments = 0;
            saveIndexLocked();
        }
        notifyListeners();

        File taskDir = new File(rootDir, entry.id);
        deleteRecursive(taskDir);
        taskDir.mkdirs();

        try {
            long baseUsed;
            synchronized (this) {
                baseUsed = 0;
                for (Entry other : entries.values()) {
                    if (!other.url.equals(url) && other.state == STATE_DONE) baseUsed += Math.max(0, other.bytesDownloaded);
                }
            }
            long limit = limitBytes();

            // 判断是否 HLS
            boolean hls = entry.hls;
            String m3u8Text = null;
            if (!hls) {
                // 某些 CMS 地址不含 .m3u8 后缀但实际返回 HLS
                String path = url.toLowerCase(Locale.ROOT).split("\\?")[0];
                if (!path.endsWith(".mp4") && !path.endsWith(".mkv") && !path.endsWith(".webm")) {
                    try {
                        String probe = Net.get(url, entry.headers);
                        if (probe != null && probe.contains("#EXTM3U")) {
                            hls = true;
                            m3u8Text = probe;
                        }
                    } catch (Exception ignored) {}
                }
            }
            if (hls) {
                downloadHls(entry, taskDir, m3u8Text, baseUsed, limit, cancelled);
            } else {
                downloadDirect(entry, taskDir, baseUsed, limit, cancelled);
            }
        } catch (Exception e) {
            deleteRecursive(taskDir);
            synchronized (this) {
                if (cancelled.get()) {
                    entries.remove(url);
                } else {
                    Entry cur = entries.get(url);
                    if (cur != null) {
                        cur.state = STATE_ERROR;
                        cur.bytesDownloaded = 0;
                        cur.error = e.getMessage() == null ? "缓存失败" : e.getMessage();
                    }
                }
                cancelFlags.remove(url);
                saveIndexLocked();
            }
            notifyListeners();
        }
    }

    private void downloadDirect(Entry entry, File taskDir, long baseUsed, long limit, AtomicBoolean cancelled) throws IOException {
        File part = new File(taskDir, "video.mp4.part");
        File dest = new File(taskDir, "video.mp4");
        HttpURLConnection conn = openFollowingRedirects(entry.url, entry.headers, "GET");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("视频源返回 HTTP " + code);
            long contentLen = conn.getContentLengthLong();
            if (contentLen > 0) {
                if (!withinQuota(baseUsed, contentLen, limit)) {
                    throw new IOException("超过缓存容量上限（" + formatBytes(limit) + "）");
                }
                synchronized (this) { entry.totalBytes = contentLen; }
            }
            long written = 0;
            long lastNotify = 0;
            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancelled.get()) throw new IOException("已取消");
                    written += n;
                    if (!withinQuota(baseUsed, written, limit)) {
                        throw new IOException("已达到缓存容量上限（" + formatBytes(limit) + "）");
                    }
                    if (taskDir.getUsableSpace() < MIN_FREE_HEADROOM_BYTES) {
                        throw new IOException("设备存储空间不足");
                    }
                    out.write(buf, 0, n);
                    long now = System.currentTimeMillis();
                    if (now - lastNotify >= 450) {
                        lastNotify = now;
                        synchronized (this) { entry.bytesDownloaded = written; }
                        notifyListeners();
                    }
                }
            }
            if (!part.renameTo(dest)) throw new IOException("写入缓存文件失败");
            synchronized (this) {
                entry.hls = false;
                entry.state = STATE_DONE;
                entry.bytesDownloaded = written;
                entry.totalBytes = written;
                entry.localPath = dest.getAbsolutePath();
                entry.error = "";
                cancelFlags.remove(entry.url);
                saveIndexLocked();
            }
            notifyListeners();
        } finally {
            conn.disconnect();
        }
    }

    private void downloadHls(Entry entry, File taskDir, String initialM3u8, long baseUsed, long limit, AtomicBoolean cancelled) throws Exception {
        String text = initialM3u8 != null ? initialM3u8 : Net.get(entry.url, entry.headers);
        if (text == null || !text.contains("#EXTM3U")) {
            // 不是标准 m3u8，回退直链下载
            downloadDirect(entry, taskDir, baseUsed, limit, cancelled);
            return;
        }
        String mediaUrl = entry.url;
        String mediaText = text;
        if (text.contains("#EXT-X-STREAM-INF")) {
            VariantPick pick = pickBestVariant(text, entry.url);
            if (pick == null) throw new IOException("未找到可用的视频流清晰度");
            mediaUrl = pick.url;
            mediaText = Net.get(mediaUrl, entry.headers);
        }
        HlsMedia media = parseMediaPlaylist(mediaText, mediaUrl);
        if (media.segments.isEmpty()) throw new IOException("视频分片列表为空");

        synchronized (this) {
            entry.hls = true;
            entry.totalSegments = media.segments.size();
            entry.doneSegments = 0;
        }
        notifyListeners();

        // 1. 下载 AES 密钥（如有）
        Map<String, String> keyFiles = new LinkedHashMap<>();
        int keyIdx = 0;
        long totalWritten = 0;
        for (String keyUrl : media.keyUrls) {
            if (cancelled.get()) throw new IOException("已取消");
            String localName = "key_" + (keyIdx++) + ".bin";
            totalWritten += downloadToFileWithRetry(keyUrl, entry.headers, new File(taskDir, localName), cancelled);
            keyFiles.put(keyUrl, localName);
        }

        // 2. 下载 fMP4 init segment（如有）
        Map<String, String> mapFiles = new LinkedHashMap<>();
        int mapIdx = 0;
        for (String mapUrl : media.mapUrls) {
            if (cancelled.get()) throw new IOException("已取消");
            String localName = "init_" + (mapIdx++) + ".mp4";
            totalWritten += downloadToFileWithRetry(mapUrl, entry.headers, new File(taskDir, localName), cancelled);
            mapFiles.put(mapUrl, localName);
        }

        // 3. 并发下载分片（最多 3 路，实时校验配额与取消标志）
        final long[] downloadedAcc = {totalWritten};
        final int[] doneSegs = {0};
        final long[] lastNotify = {0};
        final Object lock = new Object();
        final int totalSeg = media.segments.size();
        final AtomicBoolean failed = new AtomicBoolean(false);
        final IOException[] firstErr = {null};

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < totalSeg; i++) {
            final int idx = i;
            final String segUrl = media.segments.get(i);
            final File segFile = new File(taskDir, String.format(Locale.US, "seg_%05d.ts", idx));
            futures.add(segPool.submit(() -> {
                if (cancelled.get() || failed.get()) return;
                try {
                    long bytes = downloadToFileWithRetry(segUrl, entry.headers, segFile, cancelled);
                    long nowWritten;
                    int nowDone;
                    boolean shouldNotify = false;
                    synchronized (lock) {
                        downloadedAcc[0] += bytes;
                        doneSegs[0]++;
                        nowWritten = downloadedAcc[0];
                        nowDone = doneSegs[0];
                        if (!withinQuota(baseUsed, nowWritten, limit)) {
                            failed.set(true);
                            if (firstErr[0] == null) firstErr[0] = new IOException("已达到缓存容量上限（" + formatBytes(limit) + "）");
                            return;
                        }
                        if (taskDir.getUsableSpace() < MIN_FREE_HEADROOM_BYTES) {
                            failed.set(true);
                            if (firstErr[0] == null) firstErr[0] = new IOException("设备存储空间不足");
                            return;
                        }
                        long now = System.currentTimeMillis();
                        if (now - lastNotify[0] >= 450 || nowDone == totalSeg) {
                            lastNotify[0] = now;
                            shouldNotify = true;
                        }
                    }
                    if (shouldNotify) {
                        synchronized (VideoCache.this) {
                            entry.bytesDownloaded = nowWritten;
                            entry.doneSegments = nowDone;
                            if (nowDone > 0 && entry.totalBytes <= nowWritten) {
                                entry.totalBytes = (nowWritten * totalSeg) / nowDone;
                            }
                        }
                        notifyListeners();
                    }
                } catch (IOException ex) {
                    failed.set(true);
                    synchronized (lock) {
                        if (firstErr[0] == null) firstErr[0] = ex;
                    }
                }
            }));
        }

        for (Future<?> f : futures) {
            try { f.get(); } catch (Exception ignored) {}
        }
        if (cancelled.get()) throw new IOException("已取消");
        if (failed.get()) throw (firstErr[0] != null ? firstErr[0] : new IOException("分片下载失败"));

        // 4. 写出本地相对路径 index.m3u8（纯离线播放）
        String localM3u8 = rewriteLocalPlaylist(media, keyFiles, mapFiles);
        File playlistFile = new File(taskDir, "index.m3u8");
        try (FileOutputStream fos = new FileOutputStream(playlistFile)) {
            fos.write(localM3u8.getBytes(StandardCharsets.UTF_8));
        }

        long finalBytes = dirSize(taskDir);
        synchronized (this) {
            entry.hls = true;
            entry.state = STATE_DONE;
            entry.doneSegments = totalSeg;
            entry.totalSegments = totalSeg;
            entry.bytesDownloaded = finalBytes;
            entry.totalBytes = finalBytes;
            entry.localPath = playlistFile.getAbsolutePath();
            entry.error = "";
            cancelFlags.remove(entry.url);
            saveIndexLocked();
        }
        notifyListeners();
    }

    private static long downloadToFileWithRetry(String url, Map<String, String> headers, File dest, AtomicBoolean cancelled) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            if (cancelled.get()) throw new IOException("已取消");
            try {
                HttpURLConnection conn = openFollowingRedirects(url, headers, "GET");
                try {
                    int code = conn.getResponseCode();
                    if (code < 200 || code >= 300) throw new IOException("分片 HTTP " + code);
                    long written = 0;
                    try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(dest)) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            if (cancelled.get()) throw new IOException("已取消");
                            out.write(buf, 0, n);
                            written += n;
                        }
                    }
                    return written;
                } finally {
                    conn.disconnect();
                }
            } catch (IOException e) {
                last = e;
                if (cancelled.get()) throw e;
                try { Thread.sleep(350L * (attempt + 1)); } catch (InterruptedException ie) { throw new IOException("已取消"); }
            }
        }
        throw last != null ? last : new IOException("分片下载失败");
    }

    private static long headContentLength(String url, Map<String, String> headers) {
        try {
            HttpURLConnection conn = openFollowingRedirects(url, headers, "HEAD");
            try {
                int code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    long len = conn.getContentLengthLong();
                    if (len > 0) return len;
                }
            } finally {
                conn.disconnect();
            }
        } catch (Exception ignored) {}
        // 部分站点拒绝 HEAD，尝试 1 字节 Range 探测 Content-Range
        try {
            Map<String, String> h = new LinkedHashMap<>(headers);
            h.put("Range", "bytes=0-0");
            HttpURLConnection conn = openFollowingRedirects(url, h, "GET");
            try {
                int code = conn.getResponseCode();
                if (code == 206) {
                    String cr = conn.getHeaderField("Content-Range");
                    if (cr != null) {
                        int slash = cr.lastIndexOf('/');
                        if (slash > 0) return Long.parseLong(cr.substring(slash + 1).trim());
                    }
                } else if (code >= 200 && code < 300) {
                    long len = conn.getContentLengthLong();
                    if (len > 0) return len;
                }
            } finally {
                conn.disconnect();
            }
        } catch (Exception ignored) {}
        return -1;
    }

    private static HttpURLConnection openFollowingRedirects(String address, Map<String, String> headers, String method) throws IOException {
        String current = address;
        for (int hop = 0; hop < 6; hop++) {
            URL target = new URL(current);
            Map<String, String> h = new LinkedHashMap<>();
            if (headers != null) h.putAll(headers);
            String ua = h.remove("User-Agent");
            HttpURLConnection conn = Net.open(target, h, ua == null ? "LibreTV-App/1.0 Android" : ua, 12000, 20000);
            conn.setRequestMethod(method);
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) throw new IOException("跳转地址缺失");
                current = new URL(target, loc).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("跳转次数过多");
    }

    // ================= 纯函数：HLS 解析、容量估算、本地重写与配额校验（便于单测） =================

    static boolean isLikelyHls(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase(Locale.ROOT).split("\\?")[0];
        return lower.endsWith(".m3u8") || lower.endsWith(".m3u");
    }

    static String idForUrl(String url) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest((url == null ? "" : url).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8; i++) sb.append(String.format(Locale.US, "%02x", hash[i] & 0xFF));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString((url == null ? "" : url).hashCode());
        }
    }

    static String resolveUrl(String baseUrl, String ref) {
        if (ref == null) return "";
        String r = ref.trim();
        if (r.isEmpty()) return "";
        try {
            return new URL(new URL(baseUrl), r).toString();
        } catch (Exception e) {
            return r;
        }
    }

    static String extractUriAttr(String line) {
        if (line == null) return null;
        Matcher m = URI_ATTR.matcher(line);
        return m.find() ? m.group(1) : null;
    }

    static String replaceUriAttr(String line, String newUri) {
        if (line == null) return "";
        Matcher m = URI_ATTR.matcher(line);
        if (!m.find()) return line;
        return line.substring(0, m.start(1)) + newUri + line.substring(m.end(1));
    }

    static VariantPick pickBestVariant(String masterM3u8, String baseUrl) {
        if (masterM3u8 == null) return null;
        String[] lines = masterM3u8.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        String bestUrl = null;
        long bestBw = -1;
        long pendingBw = -1;
        boolean expectUri = false;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                expectUri = true;
                Matcher m = BANDWIDTH_ATTR.matcher(line);
                pendingBw = m.find() ? Long.parseLong(m.group(1)) : 0;
            } else if (!line.startsWith("#") && expectUri) {
                expectUri = false;
                String abs = resolveUrl(baseUrl, line);
                if (bestUrl == null || pendingBw > bestBw) {
                    bestUrl = abs;
                    bestBw = pendingBw;
                }
            }
        }
        return bestUrl == null ? null : new VariantPick(bestUrl, Math.max(0, bestBw));
    }

    static HlsMedia parseMediaPlaylist(String m3u8, String baseUrl) {
        HlsMedia out = new HlsMedia();
        if (m3u8 == null) return out;
        String[] lines = m3u8.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            out.rawLines.add(line);
            if (line.startsWith("#EXTINF:")) {
                try {
                    String num = line.substring(8).split(",")[0].trim();
                    out.durationSec += Double.parseDouble(num);
                } catch (Exception ignored) {}
            } else if (line.startsWith("#EXT-X-KEY:")) {
                String uri = extractUriAttr(line);
                if (uri != null && !uri.isEmpty()) out.keyUrls.add(resolveUrl(baseUrl, uri));
            } else if (line.startsWith("#EXT-X-MAP:")) {
                String uri = extractUriAttr(line);
                if (uri != null && !uri.isEmpty()) out.mapUrls.add(resolveUrl(baseUrl, uri));
            } else if (!line.startsWith("#")) {
                out.segments.add(resolveUrl(baseUrl, line));
            }
        }
        return out;
    }

    static String rewriteLocalPlaylist(HlsMedia media, Map<String, String> keyFiles, Map<String, String> mapFiles) {
        StringBuilder sb = new StringBuilder();
        int segIdx = 0;
        // 反向用顺序匹配原 URI，保持完全一致的本地相对文件名
        Iterator<String> keyOrder = media.keyUrls.iterator();
        Iterator<String> mapOrder = media.mapUrls.iterator();
        Map<String, String> rawToLocalKey = new HashMap<>();
        Map<String, String> rawToLocalMap = new HashMap<>();
        for (Map.Entry<String, String> kv : keyFiles.entrySet()) rawToLocalKey.put(kv.getKey(), kv.getValue());
        for (Map.Entry<String, String> kv : mapFiles.entrySet()) rawToLocalMap.put(kv.getKey(), kv.getValue());

        String baseFallback = media.segments.isEmpty() ? "" : media.segments.get(0);
        for (String line : media.rawLines) {
            if (line.startsWith("#EXT-X-KEY:")) {
                String uri = extractUriAttr(line);
                String abs = uri == null ? null : resolveUrl(baseFallback, uri);
                String local = abs != null ? rawToLocalKey.get(abs) : null;
                if (local == null && !keyFiles.isEmpty()) {
                    // 按末尾文件名或唯一 key 回退
                    for (Map.Entry<String, String> kv : keyFiles.entrySet()) {
                        if (uri != null && kv.getKey().endsWith(uri)) { local = kv.getValue(); break; }
                    }
                    if (local == null && keyOrder.hasNext()) local = keyFiles.get(keyOrder.next());
                }
                sb.append(local != null ? replaceUriAttr(line, local) : line).append('\n');
            } else if (line.startsWith("#EXT-X-MAP:")) {
                String uri = extractUriAttr(line);
                String abs = uri == null ? null : resolveUrl(baseFallback, uri);
                String local = abs != null ? rawToLocalMap.get(abs) : null;
                if (local == null && mapOrder.hasNext()) local = mapFiles.get(mapOrder.next());
                sb.append(local != null ? replaceUriAttr(line, local) : line).append('\n');
            } else if (!line.startsWith("#")) {
                sb.append(String.format(Locale.US, "seg_%05d.ts", segIdx++)).append('\n');
            } else {
                sb.append(line).append('\n');
            }
        }
        if (!media.rawLines.contains("#EXT-X-ENDLIST")) sb.append("#EXT-X-ENDLIST\n");
        return sb.toString();
    }

    static long estimateHlsBytes(int segmentCount, List<Long> sampledSizes, long bandwidthBps, double durationSec) {
        if (segmentCount > 0 && sampledSizes != null && !sampledSizes.isEmpty()) {
            long sum = 0;
            int valid = 0;
            for (Long s : sampledSizes) {
                if (s != null && s > 0) { sum += s; valid++; }
            }
            if (valid > 0) return (sum / valid) * segmentCount;
        }
        if (bandwidthBps > 0 && durationSec > 0) {
            return (long) ((bandwidthBps / 8.0) * durationSec);
        }
        if (durationSec > 0) {
            // 常见 720p/1080p 采集站平均码率约 1.4 Mbps
            return (long) ((1_400_000.0 / 8.0) * durationSec);
        }
        return -1;
    }

    static boolean withinQuota(long usedBytes, long incomingBytes, long limitBytes) {
        return Math.max(0, usedBytes) + Math.max(0, incomingBytes) <= Math.max(0, limitBytes);
    }

    static String formatBytes(long bytes) {
        if (bytes <= 0) return "0 B";
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024L * 1024L) return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    /** 设备当前剩余空间是否过低（低于 1 GB 不建议开启离线缓存）。 */
    static boolean isStorageTooLowToEnable(long freeBytes) {
        return Math.max(0L, freeBytes) < LOW_STORAGE_WARN_BYTES;
    }

    /**
     * 计算当前设备允许设置的最大缓存上限（MB）：
     * 始终严格小于设备可用容量（至少预留 512 MB 系统安全空间）。
     */
    static int maxAllowedLimitMb(long freeBytes, long usedBytes) {
        long totalBudgetBytes = Math.max(0L, freeBytes) + Math.max(0L, usedBytes);
        long maxBytes = totalBudgetBytes - MIN_FREE_HEADROOM_BYTES;
        if (maxBytes <= 0) return 0;
        long mb = maxBytes / (1024L * 1024L);
        return (int) Math.min(mb, Store.MAX_CACHE_LIMIT_MB);
    }

    /**
     * 按设备剩余空间计算推荐的默认缓存上限（MB）：
     *   - 空间充裕（>= 5 GB 可用）：默认 2.5 GB
     *   - 空间偏紧（如仅 2 GB 可用）：默认不超过可用空间的一半（2 GB → 1.0 GB），且不超过最大允许上限
     */
    static int recommendedDefaultLimitMb(long freeBytes, long usedBytes) {
        int maxMb = maxAllowedLimitMb(freeBytes, usedBytes);
        if (maxMb < Store.MIN_CACHE_LIMIT_MB) return 0;
        long totalAvailMb = (Math.max(0L, freeBytes) + Math.max(0L, usedBytes)) / (1024L * 1024L);
        int halfMb = (int) Math.min(Integer.MAX_VALUE, totalAvailMb / 2L);
        int target = Math.min(Store.DEFAULT_CACHE_LIMIT_MB, Math.min(maxMb, halfMb));
        if (target >= 1024) {
            // 规整到 0.5 GB 步进（如 2 GB 剩余 → 1.0 GB，3 GB 剩余 → 1.5 GB，5 GB+ → 2.5 GB）
            target = (target / 512) * 512;
        }
        return Math.max(Store.MIN_CACHE_LIMIT_MB, Math.min(target, maxMb));
    }

    /** 解析用户输入的 GB 容量字符串（支持小数如 "2.5"、"0.5"、"10"、"3.2GB"），非法返回 -1。 */
    static int parseLimitGbToMb(String raw) {
        if (raw == null) return -1;
        String s = raw.trim().toUpperCase(Locale.ROOT);
        if (s.endsWith("GB")) s = s.substring(0, s.length() - 2).trim();
        else if (s.endsWith("G")) s = s.substring(0, s.length() - 1).trim();
        if (s.isEmpty()) return -1;
        try {
            double gb = Double.parseDouble(s);
            if (Double.isNaN(gb) || Double.isInfinite(gb)) return -1;
            if (gb < 0.1 || gb > 512.0) return -1;
            int mb = (int) Math.round(gb * 1024.0);
            return Math.max(Store.MIN_CACHE_LIMIT_MB, Math.min(mb, Store.MAX_CACHE_LIMIT_MB));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static String formatLimitGbInput(int mb) {
        double gb = mb / 1024.0;
        String s = String.format(Locale.US, "%.2f", gb);
        if (s.endsWith("00")) return s.substring(0, s.length() - 3);
        if (s.endsWith("0")) return s.substring(0, s.length() - 1);
        return s;
    }

    static String formatLimitMb(int mb) {
        if (mb >= 512) return formatLimitGbInput(mb) + " GB";
        return mb + " MB";
    }

    private static long dirSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long sum = 0;
        File[] list = f.listFiles();
        if (list != null) for (File c : list) sum += dirSize(c);
        return sum;
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] list = f.listFiles();
            if (list != null) for (File c : list) deleteRecursive(c);
        }
        f.delete();
    }

    private static byte[] readFileBytes(File f) throws IOException {
        try (FileInputStream fis = new FileInputStream(f); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = fis.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }
}

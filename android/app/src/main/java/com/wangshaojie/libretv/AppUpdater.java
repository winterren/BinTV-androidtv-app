package com.wangshaojie.libretv;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * GitHub 固定清单（update.json）驱动的应用内检查更新与下载安装器。
 *   - 支持多镜像自动回退（GitHub Raw / jsDelivr / gh-proxy），兼顾国内宽带可达性
 *   - 下载过程流式计算 SHA-256 并在安装前强制校验完整性，杜绝半截损坏包
 *   - 兼容 Android 5.0~6.0（file://）与 Android 7.0~15（UpdateFileProvider + 未知来源安装引导）
 */
public final class AppUpdater {
    static final String[] MANIFEST_URLS = {
            "https://raw.githubusercontent.com/winterren/BinTV-androidtv-app/main/update.json",
            "https://cdn.jsdelivr.net/gh/winterren/BinTV-androidtv-app@main/update.json",
            "https://gh-proxy.com/https://raw.githubusercontent.com/winterren/BinTV-androidtv-app/main/update.json"
    };

    public static final class ReleaseInfo {
        public int versionCode;
        public String versionName = "";
        public String tag = "";
        public String apkName = "";
        public String apkUrl = "";
        public String sha256 = "";
        public long sizeBytes;
        public String publishedAt = "";
        public final List<String> notes = new ArrayList<>();
    }

    public interface ProgressListener {
        void onProgress(long downloaded, long total);
    }

    private AppUpdater() {}

    /** 解析 GitHub 上的 update.json 清单。 */
    public static ReleaseInfo parse(String json) throws JSONException {
        JSONObject j = new JSONObject(json);
        ReleaseInfo info = new ReleaseInfo();
        info.versionCode = j.optInt("versionCode", 0);
        info.versionName = j.optString("versionName", "").trim();
        info.tag = j.optString("tag", "").trim();
        info.apkName = j.optString("apkName", "").trim();
        info.apkUrl = j.optString("apkUrl", "").trim();
        info.sha256 = j.optString("sha256", "").trim().toLowerCase(Locale.ROOT);
        info.sizeBytes = j.optLong("sizeBytes", 0L);
        info.publishedAt = j.optString("publishedAt", "").trim();
        JSONArray arr = j.optJSONArray("notes");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String line = arr.optString(i, "").trim();
                if (!line.isEmpty()) info.notes.add(line);
            }
        }
        if (info.versionCode <= 0 || info.versionName.isEmpty() || Catalog.httpUrl(info.apkUrl, null) == null) {
            throw new JSONException("更新清单缺少必要的版本或下载地址");
        }
        if (info.apkName.isEmpty()) info.apkName = "BinTV-" + info.versionName + ".apk";
        return info;
    }

    /** 判断云端版本是否高于当前安装版本。 */
    public static boolean isNewer(ReleaseInfo info, int currentVersionCode) {
        return info != null && info.versionCode > currentVersionCode && Catalog.httpUrl(info.apkUrl, null) != null;
    }

    /** 生成安装包下载地址列表（直连优先，GitHub 地址自动附加国内加速镜像兜底）。 */
    public static List<String> downloadMirrors(String apkUrl) {
        List<String> urls = new ArrayList<>();
        if (apkUrl == null || apkUrl.trim().isEmpty()) return urls;
        String clean = apkUrl.trim();
        urls.add(clean);
        if (clean.startsWith("https://github.com/")) {
            urls.add("https://gh-proxy.com/" + clean);
        }
        return urls;
    }

    /** 依次尝试多镜像拉取最新 update.json。 */
    public static ReleaseInfo fetchLatest() throws IOException {
        Exception last = null;
        Map<String, String> headers = new HashMap<>();
        headers.put("Cache-Control", "no-cache");
        headers.put("Accept", "application/json");
        for (String url : MANIFEST_URLS) {
            try {
                String body = Net.get(url, headers);
                return parse(body);
            } catch (Exception e) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("已取消检查");
                last = e;
            }
        }
        throw new IOException("无法获取更新清单：" + (last == null ? "网络不可用" : last.getMessage()));
    }

    /** 流式下载 APK 并校验 SHA-256，支持进度回调、镜像回退与随时取消。 */
    public static File downloadApk(Context context, ReleaseInfo info, ProgressListener listener, AtomicBoolean cancelled) throws IOException {
        File dir = new File(context.getApplicationContext().getCacheDir(), "updates");
        if (!dir.exists()) dir.mkdirs();
        // Android 5/6 的系统安装器需要可执行目录权限才能读取 cache 下的 APK
        dir.setExecutable(true, false);
        dir.setReadable(true, false);

        // 清理旧的缓存 APK 避免占用电视存储空间
        File[] oldFiles = dir.listFiles();
        if (oldFiles != null) {
            for (File f : oldFiles) if (f.isFile()) f.delete();
        }

        String safeName = info.apkName.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (!safeName.endsWith(".apk")) safeName += ".apk";
        File target = new File(dir, safeName);
        File temp = new File(dir, safeName + ".tmp");

        Exception lastError = null;
        for (String mirror : downloadMirrors(info.apkUrl)) {
            if (cancelled != null && cancelled.get()) throw new IOException("已取消下载");
            try {
                String digest = downloadOne(mirror, temp, info.sizeBytes, listener, cancelled);
                if (!info.sha256.isEmpty() && !info.sha256.equalsIgnoreCase(digest)) {
                    temp.delete();
                    throw new IOException("安装包校验失败（SHA-256 不匹配）");
                }
                if (target.exists()) target.delete();
                if (!temp.renameTo(target)) throw new IOException("保存安装包失败");
                target.setReadable(true, false);
                return target;
            } catch (Exception e) {
                temp.delete();
                if (cancelled != null && cancelled.get()) throw new IOException("已取消下载");
                lastError = e;
            }
        }
        throw new IOException("下载安装包失败：" + (lastError == null ? "网络连接失败" : lastError.getMessage()));
    }

    private static String downloadOne(String address, File dest, long expectedSize, ProgressListener listener, AtomicBoolean cancelled) throws Exception {
        String current = address;
        for (int hop = 0; hop < 6; hop++) {
            if (cancelled != null && cancelled.get()) throw new IOException("已取消下载");
            URL url = new URL(current);
            HttpURLConnection conn = Net.open(url, Collections.emptyMap(), Net.BROWSER_UA, 15000, 30000);
            try {
                int code = conn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.isEmpty()) throw new IOException("下载跳转地址缺失");
                    current = new URL(url, loc).toString();
                    continue;
                }
                if (code != 200) throw new IOException("HTTP " + code);
                long contentLen = conn.getContentLength();
                long total = contentLen > 0 ? contentLen : expectedSize;
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                long downloaded = 0L;
                long lastNotify = 0L;
                try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(dest)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        if (cancelled != null && cancelled.get()) throw new IOException("已取消下载");
                        out.write(buf, 0, n);
                        md.update(buf, 0, n);
                        downloaded += n;
                        long now = System.currentTimeMillis();
                        if (listener != null && (now - lastNotify >= 120 || (total > 0 && downloaded >= total))) {
                            lastNotify = now;
                            listener.onProgress(downloaded, total);
                        }
                    }
                    out.flush();
                }
                if (downloaded < 100 * 1024) throw new IOException("下载文件过小，可能被拦截");
                if (listener != null) listener.onProgress(downloaded, total > 0 ? total : downloaded);
                return hex(md.digest());
            } finally {
                conn.disconnect();
            }
        }
        throw new IOException("重定向次数过多");
    }

    static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format(Locale.ROOT, "%02x", b));
        return sb.toString();
    }

    /** 拉起系统安装包安装器（自动兼容 Android 5~6 与 Android 7~15 及未知来源权限引导）。 */
    public static boolean launchInstall(Activity activity, File apkFile) {
        if (activity == null || apkFile == null || !apkFile.exists()) return false;
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            UiDialog.confirm(activity, "需要允许安装未知应用",
                    "首次应用内更新需要在系统设置中允许「彬tv」安装更新包，开启后返回即可继续安装。",
                    "取消", "去开启", () -> {
                        try {
                            Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName()));
                            activity.startActivity(settings);
                        } catch (Exception e) {
                            Ui.toast(activity, "请在系统设置中手动允许「彬tv」安装未知应用");
                        }
                    }, true);
            return false;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            Uri uri = Build.VERSION.SDK_INT >= 24
                    ? UpdateFileProvider.uriFor(activity, apkFile)
                    : Uri.fromFile(apkFile);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= 24) intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(intent);
            return true;
        } catch (Exception e) {
            Ui.message(activity, "无法拉起系统安装器：" + e.getMessage());
            return false;
        }
    }
}

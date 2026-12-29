package com.wangshaojie.libretv;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.Html;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/**
 * 影片详情页 —— BT 暗夜影院紧凑大屏布局：
 *   - 顶栏极简返回/回首页 + 右上角实时时钟（无厚重占行栏）
 *   - 上半区：海报 + 片名/元数据徽章 + 两行内联简介 + 操作按钮同屏排布，零浪费空间
 *   - 自动从 CMS 补齐历史/收藏条目缺失的简介、年份、分类与剧集 ID
 *   - 主按钮精准展示续播集数与进度（如「继续观看 · 第 3 集 12:34」），从播放页返回时自动刷新
 *   - 下半区：打开无需下滑即可直见片源、线路与选集网格（1080p TV 首屏露出 24 集）
 */
@androidx.media3.common.util.UnstableApi
public final class DetailActivity extends Activity {
    private final ExecutorService worker = Executors.newFixedThreadPool(3);
    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private Catalog.Item item;
    private String hintEpisodeUrl = "", hintEpisodeTitle = "";
    private LinearLayout body, episodeBox, episodesGrid, sourceRow, titleMetaRow, actionsRow;
    private TextView state, titleView, sourceLine, synopsisView, clockView;
    private ImageView posterView;
    private Button playBtn, favoriteBtn, summaryBtn, cacheBtn;
    private ScrollView scroll;
    private int savedScroll;
    private final List<Catalog.Item> choices = new ArrayList<>();
    private int active = -1;
    private Store store;
    private List<Catalog.Item> selected = new ArrayList<>();
    private int resumeIndex = 0;
    private int generation = 0;
    private String fullSummary = "";
    private int lastEpisodeLimit = 80;
    private Runnable activeCacheDialogRefresh;
    private final VideoCache.Listener cacheListener = () -> {
        if (isFinishing() || isDestroyed()) return;
        if (activeCacheDialogRefresh != null) activeCacheDialogRefresh.run();
        if (store != null && store.cacheModeEnabled() && episodesGrid != null && !selected.isEmpty()) {
            updateEpisodeCacheLabels();
        }
    };

    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            if (clockView != null && !isFinishing() && !isDestroyed()) {
                clockView.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
                clockHandler.postDelayed(this, 20000);
            }
        }
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new Store(this);
        boolean tv = Ui.tv(this);
        if (tv) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        try {
            item = Catalog.Item.from(new JSONObject(getIntent().getStringExtra("item")));
        } catch (Exception e) {
            finish();
            return;
        }
        String hUrl = getIntent().getStringExtra("hintEpisodeUrl");
        String hTitle = getIntent().getStringExtra("hintEpisodeTitle");
        if (hUrl != null) hintEpisodeUrl = hUrl;
        if (hTitle != null) hintEpisodeTitle = hTitle;

        try {
            JSONArray array = new JSONArray(getIntent().getStringExtra("choices"));
            for (int n = 0; n < array.length(); n++)
                if (array.optJSONObject(n) != null) choices.add(Catalog.Item.from(array.optJSONObject(n)));
        } catch (Exception ignored) {}
        active = match(item);
        if (active >= 0) item = choices.get(active);
        item.title = Catalog.seriesTitle(item);
        item.url = "";

        LinearLayout root = Ui.column(this);
        Ui.inset(this, root);

        // ---- 极简顶栏（返回 + 回首页 + 右侧实时时钟） ----
        LinearLayout top = Ui.row(this);
        top.setPadding(Ui.dp(this, tv ? 28 : 12), Ui.dp(this, tv ? 10 : 8), Ui.dp(this, tv ? 28 : 12), Ui.dp(this, 4));
        top.addView(Ui.icon(this, "back", "返回上一页", this::finish));
        top.addView(Ui.icon(this, "home", "回首页", this::goHome));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        if (tv) {
            clockView = Ui.label(this, "", 17, 0xCCEDF1F7);
            clockView.setTypeface(null, Typeface.BOLD);
            top.addView(clockView);
        }
        root.addView(top);

        body = Ui.column(this);
        body.setPadding(Ui.dp(this, tv ? 28 : 14), Ui.dp(this, 4), Ui.dp(this, tv ? 28 : 14), Ui.dp(this, 20));
        scroll = Ui.scroll(this, body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        if (tv) clockTick.run();

        renderHero(item);
        if (choices.size() > 1) renderSources();

        // ---- 选集与线路主区域（无厚重外框，首屏直接可见） ----
        LinearLayout epSection = Ui.column(this);
        state = Ui.label(this, "正在加载线路与剧集…", 13, Ui.MUTED);
        state.setTypeface(null, Typeface.BOLD);
        state.setMaxLines(2);
        state.setEllipsize(TextUtils.TruncateAt.END);
        epSection.addView(state);
        epSection.addView(Ui.gap(this, 6));
        episodeBox = Ui.column(this);
        epSection.addView(episodeBox);
        body.addView(epSection);

        VideoCache.get(this).addListener(cacheListener);
        load();
    }

    private int match(Catalog.Item target) {
        for (int n = 0; n < choices.size(); n++) {
            Catalog.Item c = choices.get(n);
            if (c.source.equals(target.source) && !target.vodId.isEmpty() && c.vodId.equals(target.vodId)) return n;
        }
        return -1;
    }

    private void renderHero(Catalog.Item film) {
        boolean tv = Ui.tv(this);
        LinearLayout hero = Ui.row(this);
        GradientDrawable heroBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF171C24, 0xFF12161D});
        heroBg.setCornerRadius(Ui.dp(this, 14));
        hero.setBackground(heroBg);
        hero.setPadding(Ui.dp(this, tv ? 16 : 12), Ui.dp(this, tv ? 14 : 12), Ui.dp(this, tv ? 18 : 12), Ui.dp(this, tv ? 14 : 12));

        // 海报（带莫兰迪占位底）
        FrameLayout art = new FrameLayout(this);
        Ui.clipRound(art, 9);
        LinearLayout placeholderBox = Ui.column(this);
        placeholderBox.setGravity(Gravity.CENTER);
        TextView glyph = Ui.label(this, "", 36, 0xE6EDF1F7);
        glyph.setTypeface(null, Typeface.BOLD);
        glyph.setGravity(Gravity.CENTER);
        View line = new View(this);
        line.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 2));
        lineLp.setMargins(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        TextView kind = Ui.label(this, "", 11, 0xA6EDF1F7);
        kind.setGravity(Gravity.CENTER);
        placeholderBox.addView(glyph);
        placeholderBox.addView(line, lineLp);
        placeholderBox.addView(kind);
        art.addView(placeholderBox, new FrameLayout.LayoutParams(-1, -1));
        Ui.bindMorandiPlaceholder(this, art, placeholderBox, film);

        posterView = new ImageView(this);
        posterView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(posterView, new FrameLayout.LayoutParams(-1, -1));
        Images.load(this, film.poster, posterView);

        if (hasValidRating(film.rating)) {
            TextView badge = Ui.label(this, film.rating, 11, Ui.RATING);
            badge.setTypeface(null, Typeface.BOLD);
            badge.setBackground(Ui.rounded(this, 0xCC0D1016, 0, 0, 6));
            badge.setPadding(Ui.dp(this, 7), Ui.dp(this, 2), Ui.dp(this, 7), Ui.dp(this, 2));
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
            bp.setMargins(0, Ui.dp(this, 6), Ui.dp(this, 6), 0);
            art.addView(badge, bp);
        }
        int pw = tv ? 116 : 88;
        int ph = tv ? 164 : 126;
        hero.addView(art, new LinearLayout.LayoutParams(Ui.dp(this, pw), Ui.dp(this, ph)));

        // 右侧信息区
        LinearLayout right = Ui.column(this);
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, -2, 1);
        rightLp.setMargins(Ui.dp(this, tv ? 20 : 12), 0, 0, 0);

        // 第 1 行：片名 + 紧凑元数据胶囊（限制片名宽度，避免超长片名把评分/年份挤出屏幕）
        titleView = Ui.label(this, film.title, tv ? 22 : 18, Ui.TEXT);
        titleView.setTypeface(null, Typeface.BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleMetaRow = Ui.row(this);
        if (tv) {
            LinearLayout titleRow = Ui.row(this);
            titleView.setMaxWidth(Ui.dp(this, 460));
            titleRow.addView(titleView, new LinearLayout.LayoutParams(-2, -2));
            titleRow.addView(titleMetaRow);
            right.addView(titleRow);
        } else {
            right.addView(titleView, new LinearLayout.LayoutParams(-1, -2));
            right.addView(Ui.gap(this, 4));
            HorizontalScrollView metaScroll = Ui.hScroll(this, titleMetaRow);
            right.addView(metaScroll, new LinearLayout.LayoutParams(-1, -2));
        }
        right.addView(Ui.gap(this, 5));

        // 第 2 行：当前源与更新状态
        sourceLine = Ui.label(this, "", 12, Ui.ACCENT_LIGHT);
        sourceLine.setSingleLine(true);
        sourceLine.setEllipsize(TextUtils.TruncateAt.END);
        right.addView(sourceLine);
        right.addView(Ui.gap(this, 7));

        // 第 3 行：两行内联简介
        synopsisView = Ui.label(this, "", 13, Ui.MUTED);
        synopsisView.setMaxLines(2);
        synopsisView.setEllipsize(TextUtils.TruncateAt.END);
        synopsisView.setLineSpacing(Ui.dp(this, 3), 1);
        right.addView(synopsisView, new LinearLayout.LayoutParams(-1, -2));
        right.addView(Ui.gap(this, 12));

        // 第 4 行：主操作按钮条（横向可滚动 + 限制主按钮宽度，绝不因超长集名把右侧按钮挤出屏幕）
        actionsRow = Ui.row(this);
        playBtn = Ui.actionPrimary(this, "play", "立即播放", () -> {
            if (selected.isEmpty()) Ui.toast(this, "剧集正在加载，请稍候");
            else play(resumeIndex);
        });
        playBtn.setSingleLine(true);
        playBtn.setEllipsize(TextUtils.TruncateAt.END);
        playBtn.setMaxWidth(Ui.dp(this, tv ? 290 : 196));
        actionsRow.addView(playBtn);

        favoriteBtn = Ui.outlineIcon(this, "star", isFavorited() ? "已收藏" : "加入收藏", () -> {});
        favoriteBtn.setOnClickListener(v -> toggleFavorite());
        actionsRow.addView(favoriteBtn);

        cacheBtn = Ui.outlineIcon(this, "download", "缓存剧集", this::openCacheSheet);
        cacheBtn.setVisibility(store.cacheModeEnabled() ? View.VISIBLE : View.GONE);
        actionsRow.addView(cacheBtn);

        summaryBtn = Ui.outline(this, "完整简介", () -> showFullSummary(item.title, fullSummary));
        actionsRow.addView(summaryBtn);

        if (choices.size() <= 1) {
            actionsRow.addView(Ui.outline(this, "换源搜索", this::searchOtherSources));
        }
        right.addView(Ui.hScroll(this, actionsRow), new LinearLayout.LayoutParams(-1, -2));

        hero.addView(right, rightLp);
        body.addView(hero, new LinearLayout.LayoutParams(-1, -2));
        body.addView(Ui.gap(this, 12));

        updateHeroMeta(film);
        if (tv) playBtn.post(() -> { if (!isFinishing() && !isDestroyed()) playBtn.requestFocus(); });
    }

    /** 刷新头区元数据（打开历史/收藏条目后，CMS 返回完整详情即可实时补齐简介、年份、分类与封面） */
    private void updateHeroMeta(Catalog.Item film) {
        if (titleView != null && !film.title.isEmpty()) titleView.setText(film.title);
        if (titleMetaRow != null) {
            titleMetaRow.removeAllViews();
            if (hasValidRating(film.rating)) {
                TextView rPill = Ui.label(this, "★ " + film.rating, 12, Ui.RATING);
                rPill.setTypeface(null, Typeface.BOLD);
                rPill.setBackground(Ui.rounded(this, 0x26F5C451, 0, 0, 6));
                rPill.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2));
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
                rp.setMargins(Ui.tv(this) ? Ui.dp(this, 10) : 0, 0, 0, 0);
                titleMetaRow.addView(rPill, rp);
            }
            if (!film.year.isEmpty()) titleMetaRow.addView(metaPill(film.year));
            if (!film.category.isEmpty()) titleMetaRow.addView(metaPill(film.category));
        }
        if (sourceLine != null) {
            String subMeta = film.sourceName + (film.remarks.isEmpty() ? "" : "  ·  " + film.remarks);
            sourceLine.setText(subMeta);
        }
        fullSummary = film.summary == null ? "" : Html.fromHtml(film.summary).toString().replaceAll("\\s+", " ").trim();
        if (synopsisView != null) {
            synopsisView.setText(fullSummary.isEmpty() ? "正在获取影片简介与剧集…" : fullSummary);
        }
        if (summaryBtn != null) {
            summaryBtn.setVisibility(fullSummary.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (posterView != null && !film.poster.isEmpty()) {
            Images.load(this, film.poster, posterView);
        }
        if (favoriteBtn != null) {
            favoriteBtn.setText(isFavorited() ? "已收藏" : "加入收藏");
        }
    }

    private boolean isFavorited() {
        if (store.favorite(item)) return true;
        if (!hintEpisodeUrl.isEmpty()) {
            Catalog.Item probe = Catalog.Item.from(item.json());
            probe.url = hintEpisodeUrl;
            probe.vodId = "";
            return store.favorite(probe);
        }
        return false;
    }

    private void toggleFavorite() {
        // 兼容清理旧版按剧集 URL 保存的收藏条目，统一按剧集级 source:vodId 存储
        if (!hintEpisodeUrl.isEmpty()) {
            Catalog.Item legacy = Catalog.Item.from(item.json());
            legacy.url = hintEpisodeUrl;
            legacy.vodId = "";
            if (store.favorite(legacy) && !store.favorite(item)) {
                store.toggleFavorite(legacy);
                favoriteBtn.setText("加入收藏");
                Ui.toast(this, "已取消收藏");
                return;
            }
        }
        store.toggleFavorite(item);
        boolean fav = store.favorite(item);
        favoriteBtn.setText(fav ? "已收藏" : "加入收藏");
        Ui.toast(this, fav ? "已加入收藏" : "已取消收藏");
    }

    private static boolean hasValidRating(String r) {
        if (r == null || r.trim().isEmpty()) return false;
        try { return Float.parseFloat(r.trim()) > 0.05f; } catch (Exception e) { return false; }
    }

    private static String formatPos(long ms) {
        if (ms <= 0) return "";
        long sec = ms / 1000;
        long h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    private TextView metaPill(String text) {
        TextView t = Ui.label(this, text, 11, Ui.MUTED);
        t.setBackground(Ui.rounded(this, Ui.CHIP, 0, 0, 6));
        t.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2));
        t.setSingleLine(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(Ui.dp(this, 6), 0, 0, 0);
        t.setLayoutParams(lp);
        return t;
    }

    private void showFullSummary(String title, String summary) {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        TextView tv = Ui.label(this, summary, 14, Ui.TEXT);
        tv.setLineSpacing(Ui.dp(this, 5), 1);
        sv.addView(tv);
        UiDialog.custom(this, title + " · 简介", sv, null, null);
    }

    private void renderSources() {
        LinearLayout bar = Ui.row(this);
        TextView lbl = Ui.label(this, "片源 (" + choices.size() + ")", 13, Ui.MUTED);
        lbl.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(-2, -2);
        lblLp.setMargins(0, 0, Ui.dp(this, 10), 0);
        bar.addView(lbl, lblLp);

        LinearLayout row = Ui.row(this);
        sourceRow = row;
        for (int n = 0; n < choices.size(); n++) {
            final int index = n;
            Catalog.Item choice = choices.get(n);
            Button chip = Ui.chipOutline(this,
                    choice.sourceName.isEmpty() ? ("片源 " + (index + 1)) : choice.sourceName,
                    index == active, () -> select(index));
            row.addView(chip);
        }
        HorizontalScrollView hscroll = new HorizontalScrollView(this);
        hscroll.setHorizontalScrollBarEnabled(false);
        hscroll.addView(row);
        bar.addView(hscroll, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        body.addView(Ui.gap(this, 10));
    }

    private void select(int index) {
        if (index < 0 || index >= choices.size() || index == active) return;
        active = index;
        item = Catalog.Item.from(choices.get(index).json());
        item.title = Catalog.seriesTitle(item);
        item.url = "";
        updateHeroMeta(item);
        if (sourceRow != null) {
            for (int n = 0; n < sourceRow.getChildCount(); n++)
                if (sourceRow.getChildAt(n) instanceof Button) ((Button) sourceRow.getChildAt(n)).setSelected(n == active);
        }
        load();
    }

    private void load() {
        final int token = ++generation;
        final Catalog.Item target = item;
        episodeBox.removeAllViews();
        episodesGrid = null;
        selected = new ArrayList<>();
        resumeIndex = 0;
        if (playBtn != null) playBtn.setText("立即播放");
        state.setText("正在加载线路与剧集…");
        state.setTextColor(Ui.MUTED);
        worker.execute(() -> {
            try {
                String id = target.vodId;
                if (id.isEmpty()) {
                    List<Catalog.Item> found = Catalog.search(
                            Net.get(MainActivity.cmsUrl(target.source, "videolist", "wd", target.title)),
                            target.source, target.sourceName);
                    if (found.isEmpty()) throw new IOException("当前片源未找到「" + target.title + "」");
                    Catalog.Item best = found.get(0);
                    for (Catalog.Item cand : found) {
                        if (Catalog.titleKey(cand.title).equals(Catalog.titleKey(target.title))) { best = cand; break; }
                    }
                    id = best.vodId;
                }
                final String resolvedId = id;
                String json = Net.get(MainActivity.cmsUrl(target.source, "videolist", "ids", resolvedId));
                LinkedHashMap<String, List<Catalog.Item>> routes = Catalog.episodes(json, target.source, target.sourceName);
                List<Catalog.Item> metaList = null;
                try { metaList = Catalog.search(json, target.source, target.sourceName); } catch (Exception ignored) {}
                final Catalog.Item hydrated = (metaList != null && !metaList.isEmpty()) ? metaList.get(0) : null;

                runOnUiThread(() -> {
                    if (token != generation || isFinishing() || isDestroyed()) return;
                    if (item.vodId.isEmpty() && !resolvedId.isEmpty()) item.vodId = resolvedId;
                    if (hydrated != null) {
                        if (!hydrated.title.isEmpty()) item.title = hydrated.title;
                        if (item.poster.isEmpty() && !hydrated.poster.isEmpty()) item.poster = hydrated.poster;
                        if (item.summary.isEmpty() && !hydrated.summary.isEmpty()) item.summary = hydrated.summary;
                        if (item.year.isEmpty() && !hydrated.year.isEmpty()) item.year = hydrated.year;
                        if (item.category.isEmpty() && !hydrated.category.isEmpty()) item.category = hydrated.category;
                        if (!hasValidRating(item.rating) && hasValidRating(hydrated.rating)) item.rating = hydrated.rating;
                        if (!hydrated.remarks.isEmpty()) item.remarks = hydrated.remarks;
                        updateHeroMeta(item);
                    } else if (fullSummary.isEmpty() && synopsisView != null) {
                        synopsisView.setText("暂无剧情简介，可点击下方按钮立即开始播放。");
                    }

                    String[] names = routes.keySet().toArray(new String[0]);
                    if (names.length > 0) selected = routes.get(names[0]);
                    episodesGrid = Ui.column(this);

                    if (names.length > 1) {
                        LinearLayout routeBar = Ui.row(this);
                        TextView rLbl = Ui.label(this, "线路", 12, Ui.MUTED);
                        rLbl.setTypeface(null, Typeface.BOLD);
                        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-2, -2);
                        rLp.setMargins(0, 0, Ui.dp(this, 10), 0);
                        routeBar.addView(rLbl, rLp);

                        LinearLayout pickerRow = Ui.row(this);
                        for (int n = 0; n < names.length; n++) {
                            final int index = n;
                            String label = names[n] + (Catalog.directRoute(routes.get(names[n])) ? " · 直连" : "");
                            pickerRow.addView(Ui.chipOutline(this, label, n == 0, () -> {
                                for (int k = 0; k < pickerRow.getChildCount(); k++)
                                    if (pickerRow.getChildAt(k) instanceof Button) ((Button) pickerRow.getChildAt(k)).setSelected(k == index);
                                selected = routes.get(names[index]);
                                renderEpisodes(episodesGrid, 80);
                            }));
                        }
                        HorizontalScrollView picker = new HorizontalScrollView(this);
                        picker.setHorizontalScrollBarEnabled(false);
                        picker.addView(pickerRow);
                        routeBar.addView(picker, new LinearLayout.LayoutParams(0, -2, 1));
                        episodeBox.addView(routeBar);
                        episodeBox.addView(Ui.gap(this, 8));
                    }
                    episodeBox.addView(episodesGrid);
                    renderEpisodes(episodesGrid, 80);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (token != generation || isFinishing() || isDestroyed()) return;
                    if (fullSummary.isEmpty() && synopsisView != null) synopsisView.setText("暂未获取到剧情简介。");
                    state.setText("暂未获取到可播放线路：" + e.getMessage());
                    LinearLayout retryRow = Ui.row(this);
                    List<VideoCache.Entry> offlineList = VideoCache.get(this).listCompletedForSeries(item.title);
                    if (!offlineList.isEmpty()) {
                        retryRow.addView(Ui.actionPrimary(this, "play", "离线播放已缓存 (" + offlineList.size() + "集)", () -> {
                            List<Catalog.Item> offlineItems = new ArrayList<>();
                            for (VideoCache.Entry ce : offlineList) offlineItems.add(ce.toCatalogItem());
                            Playback.open(this, offlineItems, 0);
                        }));
                    }
                    retryRow.addView(Ui.outline(this, "重新加载", this::load));
                    if (!hintEpisodeUrl.isEmpty()) {
                        retryRow.addView(Ui.outline(this, "直接播放上次记录", () -> {
                            Catalog.Item direct = Catalog.Item.from(item.json());
                            direct.url = hintEpisodeUrl;
                            if (!hintEpisodeTitle.isEmpty()) direct.title = item.title + " · " + hintEpisodeTitle;
                            Playback.open(this, Collections.singletonList(direct), 0);
                        }));
                    }
                    retryRow.addView(Ui.outline(this, "换源搜索", this::searchOtherSources));
                    episodeBox.addView(Ui.hScroll(this, retryRow), new LinearLayout.LayoutParams(-1, -2));
                });
            }
        });
    }

    private void play(int at) {
        if (selected.isEmpty()) return;
        int safe = Math.max(0, Math.min(at, selected.size() - 1));
        for (Catalog.Item episode : selected) {
            episode.source = item.source;
            episode.sourceName = item.sourceName;
            episode.poster = item.poster;
            if (episode.vodId.isEmpty()) episode.vodId = item.vodId;
        }
        Playback.open(this, selected, safe);
    }

    private void renderEpisodes(LinearLayout episodes, int limit) {
        if (episodes == null) return;
        lastEpisodeLimit = limit;
        int keep = scroll != null ? scroll.getScrollY() : 0;
        episodes.removeAllViews();
        if (selected.isEmpty()) {
            state.setText("暂无可播放剧集");
            return;
        }

        // 查找历史观看记录（按最近播放优先）与传入的提示剧集，精确展示续播集数与分钟秒数
        int resumeAt = -1;
        long savedPos = 0;
        boolean hasHistory = false;
        outer:
        for (Catalog.Item recent : store.items("history")) {
            for (int n = 0; n < selected.size(); n++) {
                if (selected.get(n).url.equals(recent.url)) {
                    resumeAt = n;
                    savedPos = store.position(recent.url);
                    hasHistory = true;
                    break outer;
                }
            }
        }
        if (resumeAt < 0 && !hintEpisodeUrl.isEmpty()) {
            for (int n = 0; n < selected.size(); n++) {
                if (selected.get(n).url.equals(hintEpisodeUrl)) {
                    resumeAt = n;
                    savedPos = store.position(hintEpisodeUrl);
                    hasHistory = true;
                    break;
                }
            }
        }
        if (resumeAt < 0 && !hintEpisodeTitle.isEmpty()) {
            for (int n = 0; n < selected.size(); n++) {
                if (Catalog.episodeTitle(selected.get(n)).equals(hintEpisodeTitle)) {
                    resumeAt = n;
                    savedPos = store.position(selected.get(n).url);
                    hasHistory = true;
                    break;
                }
            }
        }
        if (resumeAt < 0) resumeAt = 0;
        resumeIndex = resumeAt;

        boolean tv = Ui.tv(this);
        String epLabel = Catalog.episodeTitle(selected.get(resumeAt));
        if (epLabel.isEmpty()) epLabel = "第 " + (resumeAt + 1) + " 集";
        String shortEpLabel = shortEpisodeLabel(epLabel, tv ? 16 : 10);
        String posLabel = formatPos(savedPos);

        if (playBtn != null) {
            if (hasHistory) {
                if (selected.size() <= 1) {
                    playBtn.setText(posLabel.isEmpty() ? "继续观看" : ("继续观看 · " + posLabel));
                } else {
                    playBtn.setText(posLabel.isEmpty()
                            ? ("继续观看 · " + shortEpLabel)
                            : ("继续观看 · " + shortEpLabel + " (" + posLabel + ")"));
                }
            } else {
                playBtn.setText("立即播放");
            }
        }

        StringBuilder st = new StringBuilder("选集 · 共 ").append(selected.size()).append(" 集");
        if (hasHistory) {
            st.append("（上次看到 ").append(shortEpLabel);
            if (!posLabel.isEmpty()) st.append(" ").append(posLabel);
            st.append("）");
        }
        state.setText(st.toString());
        state.setTextColor(Ui.TEXT);

        boolean cacheOn = store.cacheModeEnabled();
        VideoCache vc = cacheOn ? VideoCache.get(this) : null;
        int columns = episodeColumns(selected, tv);
        LinearLayout row = null;
        int shown = Math.min(limit, selected.size());
        for (int n = 0; n < shown; n++) {
            if (n % columns == 0) {
                row = Ui.row(this);
                row.setGravity(Gravity.START);
                episodes.addView(row);
            }
            final int index = n;
            Catalog.Item ep = selected.get(n);
            String label = episodeButtonLabel(ep, vc);
            Button b = Ui.chipSolid(this, label, n == resumeAt, () -> play(index));
            b.setTag(ep.url);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, tv ? 42 : 44), 1);
            lp.setMargins(Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3), Ui.dp(this, 3));
            row.addView(b, lp);
        }
        if (row != null && shown % columns != 0) {
            for (int n = shown % columns; n < columns; n++) {
                LinearLayout.LayoutParams pad = new LinearLayout.LayoutParams(0, 1, 1);
                pad.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
                row.addView(new View(this), pad);
            }
        }
        if (shown < selected.size()) {
            episodes.addView(Ui.gap(this, 6));
            episodes.addView(Ui.outline(this, "展开更多剧集（已显示 " + shown + " / " + selected.size() + "）",
                    () -> renderEpisodes(episodes, limit + 80)));
        }
        if (scroll != null && keep > 0) scroll.post(() -> scroll.scrollTo(0, keep));
    }

    private void searchOtherSources() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra("searchTitle", item.title);
        startActivity(intent);
        finish();
    }

    private void goHome() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    @Override protected void onPause() {
        if (scroll != null) savedScroll = scroll.getScrollY();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (favoriteBtn != null && item != null) favoriteBtn.setText(isFavorited() ? "已收藏" : "加入收藏");
        if (cacheBtn != null) cacheBtn.setVisibility(store.cacheModeEnabled() ? View.VISIBLE : View.GONE);
        // 从播放页按返回键回到详情页时，实时刷新刚看过的集数与续播进度
        if (episodesGrid != null && !selected.isEmpty()) {
            renderEpisodes(episodesGrid, lastEpisodeLimit);
        }
        restoreScroll();
    }

    // ================= 选集自适应列数与防撑爆工具（纯函数，含单测） =================

    static int visualWidthUnits(String text) {
        if (text == null || text.isEmpty()) return 0;
        int units = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            units += (ch > 0x7F) ? 2 : 1;
        }
        return units;
    }

    static String shortEpisodeLabel(String text, int maxUnits) {
        if (text == null) return "";
        String t = text.trim();
        if (visualWidthUnits(t) <= maxUnits) return t;
        StringBuilder sb = new StringBuilder();
        int u = 0;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            int w = ch > 0x7F ? 2 : 1;
            if (u + w > Math.max(2, maxUnits - 1)) break;
            sb.append(ch);
            u += w;
        }
        return sb.append('…').toString();
    }

    /**
     * 按剧集名称长度自动适配每行列数（取 85% 分位数）：
     *   - 短编号（如 第01集 / HD）：TV 8 列、手机 4 列；
     *   - 中等长度（如 20241201期）：TV 5 列、手机 3 列；
     *   - 较长中文副标题：TV 3 列、手机 2 列；
     *   - 超长描述标题：TV 2 列、手机 1 列。
     * 即使某单集极端超长，也绝不会把整行或右侧按钮撑出屏幕边界。
     */
    static int episodeColumns(List<Catalog.Item> episodes, boolean tv) {
        if (episodes == null || episodes.isEmpty()) return tv ? 8 : 4;
        int n = Math.min(episodes.size(), 80);
        int[] widths = new int[n];
        for (int i = 0; i < n; i++) {
            String name = Catalog.episodeTitle(episodes.get(i));
            if (name.isEmpty()) name = episodes.get(i).title;
            widths[i] = visualWidthUnits(name);
        }
        Arrays.sort(widths);
        int p85 = widths[Math.min(n - 1, (int) Math.floor((n - 1) * 0.85))];
        if (tv) {
            if (p85 <= 10) return 8;
            if (p85 <= 18) return 5;
            if (p85 <= 30) return 3;
            return 2;
        } else {
            if (p85 <= 10) return 4;
            if (p85 <= 16) return 3;
            if (p85 <= 28) return 2;
            return 1;
        }
    }

    private static String episodeButtonLabel(Catalog.Item ep, VideoCache vc) {
        String name = Catalog.episodeTitle(ep);
        if (name.isEmpty()) name = ep.title;
        if (vc == null) return name;
        VideoCache.Entry ce = vc.entryForUrl(ep.url);
        if (ce == null) return name;
        if (ce.state == VideoCache.STATE_DONE) return "✓ " + name;
        if (ce.state == VideoCache.STATE_DOWNLOADING) return "↓" + ce.progressPercent() + "% " + name;
        if (ce.state == VideoCache.STATE_QUEUED) return "… " + name;
        return name;
    }

    private void updateEpisodeCacheLabels() {
        if (episodesGrid == null || selected.isEmpty()) return;
        VideoCache vc = VideoCache.get(this);
        Map<String, Catalog.Item> byUrl = new HashMap<>();
        for (Catalog.Item ep : selected) byUrl.put(ep.url, ep);
        for (int r = 0; r < episodesGrid.getChildCount(); r++) {
            View row = episodesGrid.getChildAt(r);
            if (!(row instanceof LinearLayout)) continue;
            LinearLayout ll = (LinearLayout) row;
            for (int c = 0; c < ll.getChildCount(); c++) {
                View v = ll.getChildAt(c);
                if (v instanceof Button && v.getTag() instanceof String) {
                    Catalog.Item ep = byUrl.get((String) v.getTag());
                    if (ep != null) ((Button) v).setText(episodeButtonLabel(ep, vc));
                }
            }
        }
    }

    // ================= 详情页「缓存剧集」面板（列容量 + 一键离线缓存） =================

    private void openCacheSheet() {
        if (!store.cacheModeEnabled()) {
            Ui.toast(this, "请先在「我的 → 设置」中开启离线缓存模式");
            return;
        }
        if (selected.isEmpty()) {
            Ui.toast(this, "剧集正在加载，请稍候");
            return;
        }
        final VideoCache vc = VideoCache.get(this);
        final LinearLayout box = Ui.column(this);

        // 顶部容量进度提示 + 设备当前剩余存储
        final TextView quotaText = Ui.label(this, "", 13, Ui.ACCENT_LIGHT);
        quotaText.setTypeface(null, Typeface.BOLD);
        box.addView(quotaText);
        box.addView(Ui.gap(this, 3));

        final TextView deviceFreeView = Ui.label(this, "", 12, Ui.MUTED);
        box.addView(deviceFreeView);
        box.addView(Ui.gap(this, 6));

        final ProgressBar quotaBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        quotaBar.setMax(1000);
        quotaBar.setProgressDrawable(Ui.progressBar(Ui.CHIP, Ui.ACCENT, Ui.ACCENT_LIGHT, Ui.dp(this, 6)));
        box.addView(quotaBar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 6)));
        box.addView(Ui.gap(this, 10));

        final LinearLayout listCol = Ui.column(this);
        final ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(listCol);
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int maxH = Math.min(Ui.dp(this, Ui.tv(this) ? 330 : 380), Math.max(Ui.dp(this, 220), screenH * 50 / 100));
        box.addView(sv, new LinearLayout.LayoutParams(-1, maxH));

        final int showLimit = Math.min(selected.size(), 60);
        final int probeCount = Math.min(showLimit, 40);
        final TextView[] sizeViews = new TextView[showLimit];
        final Button[] actionBtns = new Button[showLimit];

        final Runnable refreshRows = () -> {
            long used = vc.totalUsedBytes();
            long limit = vc.limitBytes();
            int effMb = vc.effectiveLimitMb();
            long remain = Math.max(0, limit - used);
            long freeBytes = vc.deviceUsableBytes();
            quotaText.setText("缓存已用 " + VideoCache.formatBytes(used) + " / 上限 "
                    + VideoCache.formatLimitMb(effMb)
                    + "（额度剩余 " + VideoCache.formatBytes(remain) + "）");
            deviceFreeView.setText("设备剩余可用存储：" + VideoCache.formatBytes(freeBytes)
                    + (freeBytes < 1024L * 1024L * 1024L ? "（剩余空间较少）" : ""));
            deviceFreeView.setTextColor(freeBytes < 512L * 1024L * 1024L ? Ui.BAD
                    : (freeBytes < 1024L * 1024L * 1024L ? Ui.WARN : Ui.MUTED));
            quotaBar.setProgress(limit > 0 ? (int) Math.min(1000, used * 1000L / limit) : 0);

            for (int i = 0; i < showLimit; i++) {
                Catalog.Item ep = selected.get(i);
                VideoCache.Entry ce = vc.entryForUrl(ep.url);
                VideoCache.SizeEstimate est = vc.cachedProbe(ep.url);
                TextView svLabel = sizeViews[i];
                Button act = actionBtns[i];
                if (svLabel == null || act == null) continue;
                if (ce != null && ce.state == VideoCache.STATE_DONE) {
                    svLabel.setText("已缓存 · " + VideoCache.formatBytes(ce.bytesDownloaded));
                    svLabel.setTextColor(Ui.ACCENT_LIGHT);
                    act.setText("播放");
                } else if (ce != null && ce.state == VideoCache.STATE_DOWNLOADING) {
                    svLabel.setText("缓存中 " + ce.progressPercent() + "% · " + VideoCache.formatBytes(ce.bytesDownloaded));
                    svLabel.setTextColor(Ui.WARN);
                    act.setText("取消");
                } else if (ce != null && ce.state == VideoCache.STATE_QUEUED) {
                    svLabel.setText("等待缓存中…");
                    svLabel.setTextColor(Ui.MUTED);
                    act.setText("取消");
                } else if (ce != null && ce.state == VideoCache.STATE_ERROR) {
                    svLabel.setText("失败：" + ce.error);
                    svLabel.setTextColor(Ui.BAD);
                    act.setText("重试");
                } else {
                    svLabel.setText(est == null ? (i < probeCount ? "正在测算大小…" : "未测算（点缓存可直接下载）") : ("大小：" + est.format()));
                    svLabel.setTextColor(Ui.MUTED);
                    act.setText("缓存");
                }
            }
        };

        for (int i = 0; i < showLimit; i++) {
            final int epIndex = i;
            final Catalog.Item ep = selected.get(i);
            String epName = Catalog.episodeTitle(ep);
            if (epName.isEmpty()) epName = "第 " + (i + 1) + " 集";
            final String finalEpName = epName;

            LinearLayout row = Ui.row(this);
            row.setBackground(Ui.rounded(this, Ui.CARD, 0, 0, 10));
            row.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));

            LinearLayout info = Ui.column(this);
            TextView titleV = Ui.label(this, epName, 14, Ui.TEXT);
            titleV.setTypeface(null, Typeface.BOLD);
            titleV.setSingleLine(true);
            titleV.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(titleV);

            TextView sizeV = Ui.label(this, "正在测算大小…", 12, Ui.MUTED);
            sizeV.setSingleLine(true);
            sizeV.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(sizeV);
            sizeViews[i] = sizeV;
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));

            Button btn = Ui.outline(this, "缓存", () -> {
                VideoCache.Entry cur = vc.entryForUrl(ep.url);
                if (cur != null && cur.state == VideoCache.STATE_DONE) {
                    play(epIndex);
                    return;
                }
                if (cur != null && (cur.state == VideoCache.STATE_DOWNLOADING || cur.state == VideoCache.STATE_QUEUED)) {
                    vc.cancel(ep.url);
                    Ui.toast(this, "已取消缓存：" + finalEpName);
                    refreshRows.run();
                    return;
                }
                // 确保元数据完整后入队
                Catalog.Item copy = Catalog.Item.from(ep.json());
                copy.source = item.source;
                copy.sourceName = item.sourceName;
                copy.poster = item.poster;
                if (copy.vodId.isEmpty()) copy.vodId = item.vodId;
                VideoCache.SizeEstimate est = vc.cachedProbe(ep.url);
                long estBytes = est != null ? est.bytes : -1;
                String err = vc.enqueue(copy, item.title, finalEpName, estBytes);
                if (err != null) UiDialog.message(this, "无法开始缓存", err);
                else Ui.toast(this, "已加入离线缓存：" + finalEpName);
                refreshRows.run();
            });
            btn.setMinWidth(Ui.dp(this, 68));
            btn.setMinHeight(Ui.dp(this, 36));
            btn.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(-2, Ui.dp(this, 36));
            bLp.setMargins(Ui.dp(this, 8), 0, 0, 0);
            row.addView(btn, bLp);
            actionBtns[i] = btn;

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            rowLp.setMargins(0, 0, 0, Ui.dp(this, 8));
            listCol.addView(row, rowLp);
        }

        if (selected.size() > showLimit) {
            listCol.addView(Ui.label(this, "仅列出前 " + showLimit + " 集（共 " + selected.size() + " 集）", 12, Ui.FAINT));
        }

        refreshRows.run();
        activeCacheDialogRefresh = refreshRows;
        Dialog dlg = UiDialog.custom(this, "缓存剧集 · " + shortEpisodeLabel(item.title, 18), box, null, null);
        dlg.setOnDismissListener(d -> {
            if (activeCacheDialogRefresh == refreshRows) activeCacheDialogRefresh = null;
        });

        // 后台逐集异步探测容量大小（单集实时回填，不卡顿界面）
        worker.execute(() -> {
            for (int i = 0; i < probeCount; i++) {
                if (isFinishing() || isDestroyed() || activeCacheDialogRefresh != refreshRows) break;
                Catalog.Item ep = selected.get(i);
                if (vc.entryForUrl(ep.url) != null || vc.cachedProbe(ep.url) != null) continue;
                vc.probeSize(ep);
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && activeCacheDialogRefresh == refreshRows) refreshRows.run();
                });
            }
        });
    }

    private void restoreScroll() {
        if (scroll == null || savedScroll <= 0) return;
        final ViewTreeObserver observer = scroll.getViewTreeObserver();
        if (!observer.isAlive()) return;
        observer.addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() {
                ViewTreeObserver v = scroll.getViewTreeObserver();
                if (v.isAlive()) v.removeOnGlobalLayoutListener(this);
                if (scroll != null) scroll.scrollTo(0, savedScroll);
            }
        });
    }

    @Override protected void onDestroy() {
        activeCacheDialogRefresh = null;
        VideoCache.get(this).removeListener(cacheListener);
        clockHandler.removeCallbacks(clockTick);
        worker.shutdownNow();
        super.onDestroy();
    }
}

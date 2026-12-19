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
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/**
 * 影片详情页 —— BT 暗夜影院紧凑大屏布局：
 *   - 顶栏极简返回/回首页 + 右上角实时时钟（无厚重占行栏）
 *   - 上半区：海报 + 片名/元数据徽章 + 两行内联简介 + 操作按钮同屏排布，零浪费空间
 *   - 中间条：片源与线路紧凑内联切换条
 *   - 下半区：打开无需下滑即可直见选集网格（1080p TV 首屏露出 24~32 集）
 */
@androidx.media3.common.util.UnstableApi
public final class DetailActivity extends Activity {
    private final ExecutorService worker = Executors.newFixedThreadPool(3);
    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private Catalog.Item item;
    private LinearLayout body, episodeBox, sourceRow;
    private TextView state, sourceLine, clockView;
    private Button playBtn, favoriteBtn;
    private ScrollView scroll;
    private int savedScroll;
    private final List<Catalog.Item> choices = new ArrayList<>();
    private int active = -1;
    private Store store;
    private List<Catalog.Item> selected = new ArrayList<>();
    private int resumeIndex = 0;
    private int generation = 0;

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
        try {
            JSONArray array = new JSONArray(getIntent().getStringExtra("choices"));
            for (int n = 0; n < array.length(); n++)
                if (array.optJSONObject(n) != null) choices.add(Catalog.Item.from(array.optJSONObject(n)));
        } catch (Exception ignored) {}
        active = match(item);
        if (active >= 0) item = choices.get(active);

        LinearLayout root = Ui.column(this);
        Ui.inset(this, root);

        // ---- 极简顶栏（返回 + 回首页 + 右侧实时时钟，不占多余纵向高度） ----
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
        epSection.addView(state);
        epSection.addView(Ui.gap(this, 6));
        episodeBox = Ui.column(this);
        epSection.addView(episodeBox);
        body.addView(epSection);

        load();
    }

    private int match(Catalog.Item target) {
        for (int n = 0; n < choices.size(); n++) {
            Catalog.Item c = choices.get(n);
            if (c.source.equals(target.source) && c.vodId.equals(target.vodId)) return n;
        }
        return -1;
    }

    /**
     * 紧凑影院头区（BT 风格）：
     *   左侧 118×168 海报（无封面自动莫兰迪首字） + 右侧全宽标题/徽章/两行简介/操作按钮
     *   高度仅 ~184dp，为下方片源和选集留出充裕的首屏空间。
     */
    private void renderHero(Catalog.Item film) {
        boolean tv = Ui.tv(this);
        LinearLayout hero = Ui.row(this);
        GradientDrawable heroBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF171C24, 0xFF12161D});
        heroBg.setCornerRadius(Ui.dp(this, 14));
        hero.setBackground(heroBg);
        hero.setPadding(Ui.dp(this, tv ? 16 : 12), Ui.dp(this, tv ? 14 : 12), Ui.dp(this, tv ? 18 : 12), Ui.dp(this, tv ? 14 : 12));

        // 海报（带莫兰迪占位底与评分角标）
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

        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(poster, new FrameLayout.LayoutParams(-1, -1));
        Images.load(this, film.poster, poster);

        if (hasValidRating(film.rating)) {
            TextView badge = Ui.label(this, film.rating, 11, Ui.RATING);
            badge.setTypeface(null, Typeface.BOLD);
            badge.setBackground(Ui.rounded(this, 0xCC0D1016, 0, 0, 6));
            badge.setPadding(Ui.dp(this, 7), Ui.dp(this, 2), Ui.dp(this, 7), Ui.dp(this, 2));
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
            bp.setMargins(0, Ui.dp(this, 6), Ui.dp(this, 6), 0);
            art.addView(badge, bp);
        }
        int pw = tv ? 116 : 96;
        int ph = tv ? 164 : 138;
        hero.addView(art, new LinearLayout.LayoutParams(Ui.dp(this, pw), Ui.dp(this, ph)));

        // 右侧信息区：充分利用全宽，彻底告别空旷松散
        LinearLayout right = Ui.column(this);
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, -2, 1);
        rightLp.setMargins(Ui.dp(this, tv ? 20 : 12), 0, 0, 0);

        // 第 1 行：片名 + 紧凑元数据胶囊（同排呈现）
        LinearLayout titleRow = Ui.row(this);
        TextView title = Ui.label(this, film.title, tv ? 22 : 19, Ui.TEXT);
        title.setTypeface(null, Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(title, new LinearLayout.LayoutParams(-2, -2));
        if (hasValidRating(film.rating)) {
            TextView rPill = Ui.label(this, "★ " + film.rating, 12, Ui.RATING);
            rPill.setTypeface(null, Typeface.BOLD);
            rPill.setBackground(Ui.rounded(this, 0x26F5C451, 0, 0, 6));
            rPill.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
            rp.setMargins(Ui.dp(this, 10), 0, 0, 0);
            titleRow.addView(rPill, rp);
        }
        if (!film.year.isEmpty()) titleRow.addView(metaPill(film.year));
        if (!film.category.isEmpty()) titleRow.addView(metaPill(film.category));
        right.addView(titleRow);
        right.addView(Ui.gap(this, 5));

        // 第 2 行：当前源与更新状态
        String subMeta = film.sourceName + (film.remarks.isEmpty() ? "" : "  ·  " + film.remarks);
        sourceLine = Ui.label(this, subMeta, 12, Ui.ACCENT_LIGHT);
        sourceLine.setSingleLine(true);
        sourceLine.setEllipsize(TextUtils.TruncateAt.END);
        right.addView(sourceLine);
        right.addView(Ui.gap(this, 7));

        // 第 3 行：两行内联简介（不再单开巨大面板把选集挤出首屏）
        final String cleanSummary = film.summary == null ? "" : Html.fromHtml(film.summary).toString().replaceAll("\\s+", " ").trim();
        TextView synopsis = Ui.label(this,
                cleanSummary.isEmpty() ? "暂无剧情简介，可点击下方按钮立即开始播放。" : cleanSummary,
                13, Ui.MUTED);
        synopsis.setMaxLines(2);
        synopsis.setEllipsize(TextUtils.TruncateAt.END);
        synopsis.setLineSpacing(Ui.dp(this, 3), 1);
        right.addView(synopsis, new LinearLayout.LayoutParams(-1, -2));
        right.addView(Ui.gap(this, 12));

        // 第 4 行：主操作按钮条（单焦点高亮，无双绿干扰）
        LinearLayout actions = Ui.row(this);
        playBtn = Ui.actionPrimary(this, "play", "立即播放", () -> {
            if (selected.isEmpty()) Ui.toast(this, "剧集正在加载，请稍候");
            else play(resumeIndex);
        });
        actions.addView(playBtn);

        favoriteBtn = Ui.outlineIcon(this, "star", store.favorite(item) ? "已收藏" : "加入收藏", () -> {});
        favoriteBtn.setOnClickListener(v -> {
            store.toggleFavorite(item);
            favoriteBtn.setText(store.favorite(item) ? "已收藏" : "加入收藏");
            Ui.toast(this, store.favorite(item) ? "已加入收藏" : "已取消收藏");
        });
        actions.addView(favoriteBtn);

        if (!cleanSummary.isEmpty()) {
            Button moreSummary = Ui.outline(this, "完整简介", () -> showFullSummary(film.title, cleanSummary));
            actions.addView(moreSummary);
        }
        right.addView(actions);

        hero.addView(right, rightLp);
        body.addView(hero, new LinearLayout.LayoutParams(-1, -2));
        body.addView(Ui.gap(this, 12));

        if (tv) playBtn.post(() -> { if (!isFinishing() && !isDestroyed()) playBtn.requestFocus(); });
    }

    private static boolean hasValidRating(String r) {
        if (r == null || r.trim().isEmpty()) return false;
        try { return Float.parseFloat(r.trim()) > 0.05f; } catch (Exception e) { return false; }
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

    /** 紧凑内联片源切换条（单行 38dp，不再单独套厚重卡片） */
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
        item = choices.get(index);
        if (sourceLine != null) sourceLine.setText(item.sourceName + (item.remarks.isEmpty() ? "" : "  ·  " + item.remarks));
        if (favoriteBtn != null) favoriteBtn.setText(store.favorite(item) ? "已收藏" : "加入收藏");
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
        selected = new ArrayList<>();
        resumeIndex = 0;
        if (playBtn != null) playBtn.setText("立即播放");
        state.setText("正在加载线路与剧集…");
        state.setTextColor(Ui.MUTED);
        worker.execute(() -> {
            try {
                String json = Net.get(MainActivity.cmsUrl(target.source, "videolist", "ids", target.vodId));
                LinkedHashMap<String, List<Catalog.Item>> routes = Catalog.episodes(json, target.source, target.sourceName);
                runOnUiThread(() -> {
                    if (token != generation || isFinishing() || isDestroyed()) return;
                    String[] names = routes.keySet().toArray(new String[0]);
                    if (names.length > 0) selected = routes.get(names[0]);
                    final LinearLayout episodes = Ui.column(this);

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
                                renderEpisodes(episodes, 80);
                            }));
                        }
                        HorizontalScrollView picker = new HorizontalScrollView(this);
                        picker.setHorizontalScrollBarEnabled(false);
                        picker.addView(pickerRow);
                        routeBar.addView(picker, new LinearLayout.LayoutParams(0, -2, 1));
                        episodeBox.addView(routeBar);
                        episodeBox.addView(Ui.gap(this, 8));
                    }
                    episodeBox.addView(episodes);
                    renderEpisodes(episodes, 80);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (token != generation || isFinishing() || isDestroyed()) return;
                    state.setText("暂未获取到可播放线路：" + e.getMessage());
                    episodeBox.addView(Ui.outline(this, "重新加载", this::load));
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
        int keep = scroll != null ? scroll.getScrollY() : 0;
        episodes.removeAllViews();
        if (selected.isEmpty()) {
            state.setText("暂无可播放剧集");
            return;
        }

        // 查找历史续播集并直接同步到顶部主按钮（「继续观看 · 第N集」），避免下方重复主按钮浪费空间
        int resumeAt = 0;
        boolean resumed = false, matched = false;
        outer:
        for (Catalog.Item recent : store.items("history")) {
            for (int n = 0; n < selected.size(); n++) {
                if (selected.get(n).url.equals(recent.url)) {
                    if (!matched) { resumeAt = n; matched = true; }
                    if (store.position(recent.url) > 0) { resumeAt = n; resumed = true; break outer; }
                }
            }
        }
        resumeIndex = resumeAt;
        if (playBtn != null) {
            playBtn.setText(resumed ? ("继续观看 · 第 " + (resumeAt + 1) + " 集") : "立即播放");
        }
        state.setText("选集 · 共 " + selected.size() + " 集" + (resumed ? ("（上次看到第 " + (resumeAt + 1) + " 集）") : ""));
        state.setTextColor(Ui.TEXT);

        boolean tv = Ui.tv(this);
        int columns = tv ? 8 : 4;
        LinearLayout row = null;
        int shown = Math.min(limit, selected.size());
        for (int n = 0; n < shown; n++) {
            if (n % columns == 0) {
                row = Ui.row(this);
                row.setGravity(Gravity.START);
                episodes.addView(row);
            }
            final int index = n;
            String name = selected.get(n).title;
            int split = name.indexOf(" · ");
            if (split >= 0) name = name.substring(split + 3);
            Button b = Ui.chipSolid(this, name, n == resumeAt, () -> play(index));
            b.setSingleLine(true);
            b.setEllipsize(TextUtils.TruncateAt.END);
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
        restoreScroll();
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
        clockHandler.removeCallbacks(clockTick);
        worker.shutdownNow();
        super.onDestroy();
    }
}

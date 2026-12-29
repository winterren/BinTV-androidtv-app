package com.wangshaojie.libretv;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;

/**
 * 主界面 —— 参考 BT 暗夜影院 TV 交互升级版：
 *   - 极窄左侧深色图标栏（首页 / 电影 / 剧集 / 直播 / 搜索 / 我的）
 *   - 顶栏右上角常驻实时时钟
 *   - 独立常驻「搜索」工作台（26 键 / T9 九宫格 + 拼音首字母联想，绝不丢失输入）
 */
@androidx.media3.common.util.UnstableApi
public final class MainActivity extends Activity {
    private Store store;
    private LinearLayout content;
    private TextView status, emptyTitle, emptyHint, clockView;
    private AbsListView list;
    private boolean gridPressed, gridLongPressed;
    private Runnable gridLongPressTask;
    private LinearLayout sourceRow, groupRow;
    private int liveSourceIndex = 0;
    private final ExecutorService workers = Executors.newFixedThreadPool(5);
    private final List<Catalog.Item> items = new ArrayList<>(), shown = new ArrayList<>();
    private List<JSONObject> liveSources = new ArrayList<>();
    private int generation = 0;
    private String page = "home", group = "全部分组";
    private Button backButton;
    private LinearLayout headerView;
    private TextView pageTitle;
    private final Map<String, Button> navigation = new LinkedHashMap<>();
    // 手机端折叠汉堡抽屉导航（TV 端完全不启用，保证 TV 界面零变化）
    private FrameLayout phoneDrawerOverlay;
    private LinearLayout phoneDrawerPanel;
    private View phoneDrawerScrim;
    private Button phoneMenuBtn, phoneSearchBtn;
    private TextView phoneTopTitle;
    private final Map<String, LinearLayout> phoneDrawerRows = new LinkedHashMap<>();
    private final Map<String, NavIcon> phoneDrawerIcons = new LinkedHashMap<>();
    private final Map<String, TextView> phoneDrawerLabels = new LinkedHashMap<>();
    private TextView phoneDrawerCacheBadge;
    private boolean phoneDrawerOpen;
    private Button tvCacheNavBtn;
    private Runnable offlineRefreshHook;
    private final VideoCache.Listener cacheListener = () -> {
        if (isFinishing() || isDestroyed()) return;
        updateDrawerCacheBadge();
        if ("offline".equals(page) && offlineRefreshHook != null) offlineRefreshHook.run();
    };
    private final List<Future<?>> tasks = new ArrayList<>();
    private final Map<String, List<Catalog.Item>> grouped = new LinkedHashMap<>();
    private JSONObject channelHealth = new JSONObject();
    private boolean onlyAvailable;
    private String catalogType = "movie", catalogGenre = "全部", catalogRegion = "全部", catalogSort = "U";
    private float catalogMinRate = 0f;
    private int catalogOffset, restoreLiveIndex = -1;
    private boolean catalogLoading, catalogDone;
    private String restoreGroup = "";

    /** 常驻搜索工作台：切换页面或返回详情页时不销毁，输入文字与结果永不丢失 */
    private TvSearchView searchView;

    private final ArrayDeque<String> backStack = new ArrayDeque<>();
    private final Map<String, Snapshot> snapshots = new HashMap<>();
    private ScrollView mainScroll;
    private final Map<LinearLayout, TextView> sectionTitles = new IdentityHashMap<>();
    private boolean restoring;
    private boolean focusInitialized;
    private String lastMineTile = "favorites";
    private String sourceFilter = "all";
    private int lastSourceIndex = -1;
    private View lastContentFocus;
    private AppUpdater.ReleaseInfo latestRelease;
    private File pendingInstallApk;
    private boolean checkingUpdate;
    private int homeFavCount = -1, homeHistCount = -1;
    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            if (clockView != null && !isFinishing() && !isDestroyed()) {
                clockView.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
                clockHandler.postDelayed(this, 20000);
            }
        }
    };

    private static final class Snapshot {
        int scrollY, listPosition, listTop;
        String focusKey;
        final Map<String, Integer> hScroll = new HashMap<>();
    }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        if (Ui.tv(this)) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        else setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        boolean tv = Ui.tv(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(tv ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        Ui.inset(this, root);

        // ---- 极窄 BT 风格深色左侧图标栏（TV）/ 顶部汉堡折叠抽屉导航（手机，互不干扰） ----
        LinearLayout nav = tv ? Ui.column(this) : null;
        if (tv) {
            nav.setBackgroundColor(Ui.NAV_BG);
            nav.setGravity(Gravity.CENTER_HORIZONTAL);
            nav.setPadding(Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 14));
            // 顶部极简单色草帽品牌标 + 彬tv
            ImageView mark = new ImageView(this);
            NavIcon hat = new NavIcon("strawhat", Ui.dp(this, 28), Ui.TEXT);
            mark.setImageDrawable(hat);
            mark.setScaleType(ImageView.ScaleType.CENTER);
            LinearLayout.LayoutParams markLp = new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 32));
            nav.addView(mark, markLp);
            TextView brandName = Ui.label(this, "彬tv", 11, Ui.MUTED);
            brandName.setTypeface(null, android.graphics.Typeface.BOLD);
            brandName.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams bnLp = new LinearLayout.LayoutParams(-2, -2);
            bnLp.setMargins(0, 0, 0, Ui.dp(this, 18));
            nav.addView(brandName, bnLp);

            String[] names = {"首页", "电影", "剧集", "直播", "搜索", "缓存", "我的"};
            String[] keys = {"home", "movie", "tv", "live", "search", "offline", "my"};
            Runnable[] actions = {this::home, () -> browsePrimary("movie"), () -> browsePrimary("tv"), this::live, this::search, this::offlineCache, this::mine};

            for (int n = 0; n < names.length; n++) {
                final Runnable act = actions[n];
                Button button = Ui.navigation(this, names[n], keys[n], () -> {
                    backStack.clear(); // 一级栏目平级切换时清掉旧子页返回栈，防止跨栏目返回错乱
                    act.run();
                });
                button.setOnKeyListener((v, keyCode, event) -> {
                    if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && event.getAction() == KeyEvent.ACTION_DOWN) {
                        return enterContentFromNav();
                    }
                    return false;
                });
                navigation.put(keys[n], button);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 58), Ui.dp(this, 54));
                lp.setMargins(0, 0, 0, Ui.dp(this, 6));
                nav.addView(button, lp);
                if ("offline".equals(keys[n])) {
                    tvCacheNavBtn = button;
                    button.setVisibility(store.cacheModeEnabled() ? View.VISIBLE : View.GONE);
                }
            }
            nav.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
            TextView ver = Ui.label(this, "TV", 10, Ui.FAINT);
            ver.setGravity(Gravity.CENTER);
            nav.addView(ver);
            root.addView(nav, new LinearLayout.LayoutParams(Ui.dp(this, 78), -1));
            View divider = new View(this);
            divider.setBackgroundColor(Ui.LINE);
            root.addView(divider, new LinearLayout.LayoutParams(1, -1));
        } else {
            // 手机端：顶部紧凑导航栏（汉堡折叠键 / 返回键 + 当前标题 + 快捷搜索）
            LinearLayout topBar = Ui.row(this);
            topBar.setBackgroundColor(Ui.NAV_BG);
            topBar.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
            phoneMenuBtn = Ui.icon(this, "menu", "打开导航菜单", () -> {
                if (isPrimary(page)) openPhoneDrawer();
                else goBack();
            });
            topBar.addView(phoneMenuBtn);

            phoneTopTitle = Ui.label(this, "彬tv", 17, Ui.TEXT);
            phoneTopTitle.setTypeface(null, android.graphics.Typeface.BOLD);
            phoneTopTitle.setSingleLine(true);
            phoneTopTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, -2, 1);
            tLp.setMargins(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
            topBar.addView(phoneTopTitle, tLp);

            phoneSearchBtn = Ui.icon(this, "search", "全源搜索", () -> {
                backStack.clear();
                search();
            });
            topBar.addView(phoneSearchBtn);

            root.addView(topBar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 54)));
            View hDiv = new View(this);
            hDiv.setBackgroundColor(Ui.LINE);
            root.addView(hDiv, new LinearLayout.LayoutParams(-1, 1));
        }

        // ---- 右侧主内容区（无固定占行标题栏，右上角轻量悬浮实时时钟） ----
        FrameLayout mainWrap = new FrameLayout(this);
        mainWrap.setClipChildren(false);
        mainWrap.setClipToPadding(false);

        LinearLayout main = Ui.column(this);
        main.setClipChildren(false);
        main.setClipToPadding(false);
        main.setPadding(Ui.dp(this, tv ? 28 : 14), Ui.dp(this, tv ? 14 : 8), Ui.dp(this, tv ? 28 : 14), 0);

        // 二级页面紧凑返回顶栏（一级页面整条 GONE，绝不粘在左上角占位置）
        LinearLayout header = Ui.row(this);
        headerView = header;
        backButton = Ui.icon(this, "back", "返回上一页", this::goBack);
        header.addView(backButton);
        pageTitle = Ui.heading(this, "");
        pageTitle.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(pageTitle, new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1));
        headerView.setVisibility(View.GONE);
        main.addView(header);

        content = Ui.column(this);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.getViewTreeObserver().addOnGlobalFocusChangeListener((oldFocus, newFocus) -> {
            if (newFocus != null && isDescendant(newFocus, content)
                    && !(newFocus instanceof ScrollView) && !(newFocus instanceof HorizontalScrollView)) {
                lastContentFocus = newFocus;
            }
        });
        main.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        status = Ui.label(this, "", 12, Ui.FAINT);
        status.setBackgroundColor(Ui.BG);
        status.setMaxLines(1);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 8));
        main.addView(status);

        mainWrap.addView(main, new FrameLayout.LayoutParams(-1, -1));
        if (tv) {
            clockView = Ui.label(this, "", 17, 0xCCEDF1F7);
            clockView.setTypeface(null, android.graphics.Typeface.BOLD);
            FrameLayout.LayoutParams clkLp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
            clkLp.setMargins(0, Ui.dp(this, 16), Ui.dp(this, 28), 0);
            mainWrap.addView(clockView, clkLp);
        }

        root.addView(mainWrap, tv ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, 0, 1));
        if (tv) {
            setContentView(root);
        } else {
            FrameLayout phoneShell = new FrameLayout(this);
            phoneShell.setBackgroundColor(Ui.BG);
            phoneShell.addView(root, new FrameLayout.LayoutParams(-1, -1));
            buildPhoneDrawer(phoneShell);
            setContentView(phoneShell);
        }
        VideoCache.get(this).addListener(cacheListener);
        channelHealth = store.object("channel-health");
        syncCacheMenuVisibility();
        if (tv) clockTick.run();
        restorePage(b);
        if (!tv) { root.setFocusableInTouchMode(true); root.requestFocus(); }
        syncOfficialSources(false);
        checkUpdate(false);

        String crash = LibreTvApplication.pendingCrash(this);
        if (!crash.isEmpty()) root.post(() -> {
            try {
                LinearLayout box = Ui.column(this);
                box.addView(Ui.label(this, "上次启动时应用异常退出，以下是崩溃现场：", 14, Ui.TEXT));
                box.addView(Ui.gap(this, 10));
                box.addView(Ui.label(this, crash, 11, Ui.MUTED));
                UiDialog.custom(this, "异常记录", box, null, null);
            } catch (Exception ignored) {}
        });
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null) {
            String searchTitle = intent.getStringExtra("searchTitle");
            if (searchTitle != null && !searchTitle.trim().isEmpty()) {
                namedSearch(searchTitle.trim());
            }
        }
    }

    private boolean current(int token) { return generation == token && !isFinishing() && !isDestroyed(); }

    // ================= 页面栈与快照 =================

    private void saveSnapshot() {
        if (page == null || page.isEmpty() || "search".equals(page)) return;
        Snapshot s = snapshots.get(page);
        if (s == null) { s = new Snapshot(); snapshots.put(page, s); }
        s.scrollY = mainScroll == null ? 0 : mainScroll.getScrollY();
        s.listPosition = list == null ? -1 : list.getFirstVisiblePosition();
        s.listTop = list == null ? 0 : list.getTop();
        s.focusKey = focusedKey();
        s.hScroll.clear();
        collectScroll(content, s.hScroll);
    }

    private void restoreSnapshot() {
        if ("search".equals(page)) return;
        Snapshot s = snapshots.get(page);
        if (s == null) return;
        if (mainScroll != null && s.scrollY > 0) mainScroll.post(() -> mainScroll.scrollTo(0, s.scrollY));
        if (list != null && s.listPosition >= 0) list.post(() -> list.setSelectionFromTop(s.listPosition, s.listTop));
        for (Map.Entry<String, Integer> e : s.hScroll.entrySet()) {
            int x = e.getValue();
            if (x <= 0) continue;
            View target = findByTag(content, e.getKey());
            if (target instanceof HorizontalScrollView) ((HorizontalScrollView) target).post(() -> ((HorizontalScrollView) target).scrollTo(x, 0));
        }
        if (s.focusKey != null && s.focusKey.length() > 0) content.post(() -> {
            View v = findByDesc(content, s.focusKey);
            if (v != null) v.requestFocus();
        });
    }

    private String focusedKey() {
        View f = getWindow().getDecorView().findFocus();
        if (f == null || f.getContentDescription() == null) return null;
        String d = f.getContentDescription().toString();
        return d.length() == 0 ? null : d;
    }

    private void collectScroll(View v, Map<String, Integer> out) {
        if (v instanceof HorizontalScrollView && v.getTag() instanceof String) out.put((String) v.getTag(), ((HorizontalScrollView) v).getScrollX());
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int n = 0; n < g.getChildCount(); n++) collectScroll(g.getChildAt(n), out);
        }
    }

    private View findByTag(View v, String tag) {
        if (tag.equals(v.getTag())) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int n = 0; n < g.getChildCount(); n++) {
                View r = findByTag(g.getChildAt(n), tag);
                if (r != null) return r;
            }
        }
        return null;
    }

    private View findByDesc(View v, String desc) {
        if (desc.equals(v.getContentDescription()) && v.isFocusable()) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int n = 0; n < g.getChildCount(); n++) {
                View r = findByDesc(g.getChildAt(n), desc);
                if (r != null) return r;
            }
        }
        return null;
    }

    private void pushBack() {
        if (restoring || page == null || page.isEmpty()) return;
        if (!isPrimary(page)) return;
        backStack.push(page);
    }

    private static boolean isPrimary(String key) {
        return key.equals("home") || key.equals("catalog:movie") || key.equals("catalog:tv")
                || key.equals("live") || key.equals("search") || key.equals("offline") || key.equals("my");
    }

    private void goTo(String key) {
        restoring = true;
        try {
            if (key.equals("home")) home();
            else if (key.equals("search") || key.equals("vod")) search();
            else if (key.equals("live")) live();
            else if (key.equals("offline")) offlineCache();
            else if (key.equals("settings")) settings();
            else if (key.equals("my")) mine();
            else if (key.startsWith("catalog:")) {
                String rest = key.substring(8);
                int cut = rest.indexOf(':');
                String type = cut < 0 ? rest : rest.substring(0, cut);
                browsePrimary(type, catalogGenre, catalogRegion, catalogSort, catalogMinRate);
            } else if (key.equals("favorites")) saved("favorites");
            else if (key.equals("history")) saved("history");
            else if (key.equals("sources")) sources();
        } finally {
            restoring = false;
        }
    }

    private void goBack() {
        if (!backStack.isEmpty()) { String target = backStack.pop(); goTo(target); return; }
        // 二级子页即使返回栈为空也稳稳回到「我的」，绝不越级跳回首页主菜单
        if (page.equals("favorites") || page.equals("history") || page.equals("sources") || page.equals("settings")) {
            goTo("my");
            return;
        }
        if (!page.equals("home")) { goTo("home"); }
    }

    // ================= 首页（纯粹暗夜海报流：最近观看 + 我的收藏 + 推荐） =================

    private void home() {
        reset("home");
        LinearLayout body = Ui.column(this);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        mainScroll = Ui.scroll(this, body);
        content.addView(mainScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        List<Catalog.Item> history = store.items("history");
        List<Catalog.Item> favorites = store.items("favorites");
        homeHistCount = history.size();
        homeFavCount = favorites.size();
        boolean firstSection = true;

        if (!history.isEmpty()) {
            LinearLayout recent = section(body, "最近观看", () -> saved("history"), true);
            posterRow(recent, "recent", history.subList(0, Math.min(10, history.size())));
            firstSection = false;
        }
        if (!favorites.isEmpty()) {
            LinearLayout favBox = section(body, "我的收藏", () -> saved("favorites"), firstSection);
            posterRow(favBox, "favorites", favorites.subList(0, Math.min(10, favorites.size())));
            firstSection = false;
        }
        int token = generation;
        homeSection(body, "高分佳片推荐", "movie", "豆瓣高分", "rank", token, firstSection);
        homeSection(body, "热门电影", "movie", "热门", "recommend", token, false);
        homeSection(body, "热播剧集", "tv", "热门", "recommend", token, false);
        body.addView(Ui.gap(this, 24));
        status.setText("按左键切换栏目 · 长按最近观看 / 收藏卡片可单条删除");
    }

    private LinearLayout section(LinearLayout parent, String name, Runnable more, boolean first) {
        if (!first) parent.addView(Ui.gap(this, 14));
        LinearLayout head = Ui.row(this);
        head.setPadding(Ui.dp(this, 8), 0, first && Ui.tv(this) ? Ui.dp(this, 78) : 0, 0);
        head.addView(Ui.heading(this, name));
        Button moreBtn = Ui.link(this, "更多 ›", more);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-2, Ui.dp(this, 32));
        mp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        head.addView(moreBtn, mp);
        parent.addView(head);
        LinearLayout box = Ui.column(this);
        sectionTitles.put(box, (TextView) head.getChildAt(0));
        parent.addView(box);
        return box;
    }

    private void posterRow(LinearLayout box, String key, List<Catalog.Item> cards) {
        box.removeAllViews();
        box.setClipChildren(false);
        box.setClipToPadding(false);
        LinearLayout row = Ui.row(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 12));
        HorizontalScrollView scroll = Ui.hScroll(this, row);
        scroll.setClipToPadding(false);
        scroll.setClipChildren(false);
        scroll.setTag("h:" + key);
        int width = Ui.tv(this) ? 136 : 106;
        final boolean isRecent = "recent".equals(key);
        final boolean isFav = "favorites".equals(key);
        for (Catalog.Item item : cards) {
            View card = Ui.poster(this, item, width, () -> open(item));
            if (isRecent || isFav) {
                attachCardLongPress(card, () -> open(item), () -> homeItemMenu(item, isRecent));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, width), -2);
            lp.setMargins(0, 0, Ui.dp(this, 12), 0);
            row.addView(card, lp);
        }
        box.addView(scroll);
    }

    /**
     * 电视遥控器 + 触屏双保险长按检测：
     *   - 短按确定键正常触发 onClick
     *   - 长按确定键（支持系统 FLAG_LONG_PRESS 与 500ms 定时双触发）或按菜单键弹出 onLongPress 菜单
     */
    private static void attachCardLongPress(View card, Runnable onClick, Runnable onLongPress) {
        card.setLongClickable(true);
        card.setOnClickListener(v -> onClick.run());
        card.setOnLongClickListener(v -> { onLongPress.run(); return true; });
        final boolean[] fired = {false};
        final Runnable[] pending = {null};
        card.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                int action = event.getAction();
                if (action == KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) {
                        fired[0] = false;
                        if (pending[0] != null) v.removeCallbacks(pending[0]);
                        pending[0] = () -> { if (!fired[0]) { fired[0] = true; onLongPress.run(); } };
                        v.postDelayed(pending[0], 500);
                    } else if (event.isLongPress() && !fired[0]) {
                        if (pending[0] != null) { v.removeCallbacks(pending[0]); pending[0] = null; }
                        fired[0] = true;
                        onLongPress.run();
                    }
                    return true;
                }
                if (action == KeyEvent.ACTION_UP) {
                    if (pending[0] != null) { v.removeCallbacks(pending[0]); pending[0] = null; }
                    if (!fired[0] && !event.isCanceled()) onClick.run();
                    return true;
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_MENU && event.getAction() == KeyEvent.ACTION_UP) {
                onLongPress.run();
                return true;
            }
            return false;
        });
    }

    private void homeItemMenu(Catalog.Item item, boolean fromRecent) {
        if (fromRecent) {
            UiDialog.list(this, item.title, new String[]{"打开详情", store.favorite(item) ? "取消收藏" : "加入收藏", "删除此观看记录"}, -1, n -> {
                if (n == 0) open(item);
                else if (n == 1) { store.toggleFavorite(item); Ui.toast(this, store.favorite(item) ? "已加入收藏" : "已取消收藏"); home(); }
                else UiDialog.confirm(this, "删除这条观看记录？", "「" + item.title + "」将从观看记录中移除，此操作不可撤销。", "继续浏览", "删除", () -> {
                    store.removeHistory(item.url);
                    Ui.toast(this, "已删除该观看记录");
                    home();
                });
            });
        } else {
            UiDialog.list(this, item.title, new String[]{"打开详情", "移出我的收藏"}, -1, n -> {
                if (n == 0) open(item);
                else UiDialog.confirm(this, "移出我的收藏？", "将把「" + item.title + "」从我的收藏中移除。", "保留", "移出", () -> {
                    store.toggleFavorite(item);
                    Ui.toast(this, "已移出我的收藏");
                    home();
                });
            });
        }
    }

    private void homeSection(LinearLayout body, String name, String type, String tag, String sort, int token, boolean first) {
        LinearLayout box = section(body, name, () -> browsePrimary(type, "全部", "全部", "rank".equals(sort) ? "S" : "U", 0f), first);
        List<Catalog.Item> cached = store.cached(Discover.key(type, tag, sort));
        if (!cached.isEmpty()) {
            posterRow(box, name, cached.subList(0, Math.min(12, cached.size())));
        } else {
            LinearLayout skeleton = Ui.row(this);
            for (int n = 0; n < 5; n++) {
                View placeholder = new View(this);
                placeholder.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.LINE, 1, 10));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 186), 1);
                lp.setMargins(Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4), 0);
                skeleton.addView(placeholder, lp);
            }
            box.addView(skeleton);
        }
        tasks.add(workers.submit(() -> {
            try {
                List<Catalog.Item> cards = Discover.load(store, type, tag, sort, 0);
                runOnUiThread(() -> {
                    if (!current(token)) return;
                    View focused = getCurrentFocus();
                    boolean userInside = focused != null && isDescendant(focused, box);
                    if (!userInside || cached.isEmpty()) {
                        posterRow(box, name, cards.subList(0, Math.min(12, cards.size())));
                    }
                    TextView titleView = sectionTitles.get(box);
                    if (titleView != null && !cards.isEmpty() && !cards.get(0).source.isEmpty()) {
                        titleView.setText(type.equals("tv") ? "剧集 · 最近更新" : "电影 · 最近更新");
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (!current(token) || !cached.isEmpty()) return;
                    box.removeAllViews();
                    box.addView(Ui.label(this, "片单暂未加载成功，可直接到左侧「搜索」搜片", 14, Ui.MUTED));
                    box.addView(Ui.soft(this, "重新加载", this::home));
                });
            }
        }));
    }

    private static boolean isDescendant(View child, View parent) {
        ViewParent p = child.getParent();
        while (p != null) {
            if (p == parent) return true;
            p = p.getParent();
        }
        return false;
    }

    // ================= 电影 / 剧集一级海报墙 + 类型/地区/排序独立筛选 =================

    private void browsePrimary(String type) {
        browsePrimary(type, "全部", "全部", "U", 0f);
    }

    private void browsePrimary(String type, String genre, String region, String sort, float minRate) {
        reset("catalog:" + type);
        catalogType = type;
        catalogGenre = Discover.isAll(genre) ? "全部" : genre.trim();
        catalogRegion = Discover.isAll(region) ? "全部" : region.trim();
        catalogSort = Discover.normalizeSort(sort);
        catalogMinRate = minRate;
        catalogOffset = 0;

        LinearLayout topRow = Ui.row(this);
        if (Ui.tv(this)) topRow.setPadding(0, 0, Ui.dp(this, 80), 0);

        // 顶部快捷入口：{显示文案, 类型, 地区, 排序}
        String[][] presets = type.equals("movie")
                ? new String[][]{
                        {"热门", "全部", "全部", "U"},
                        {"最新", "全部", "全部", "R"},
                        {"高分", "全部", "全部", "S"},
                        {"华语", "全部", "华语", "U"},
                        {"欧美", "全部", "欧美", "U"},
                        {"科幻", "科幻", "全部", "U"},
                        {"悬疑", "悬疑", "全部", "U"}
                }
                : new String[][]{
                        {"热门", "全部", "全部", "U"},
                        {"国产剧", "全部", "中国大陆", "U"},
                        {"美剧", "全部", "美国", "U"},
                        {"韩剧", "全部", "韩国", "U"},
                        {"日剧", "全部", "日本", "U"},
                        {"综艺", "综艺", "全部", "U"},
                        {"纪录片", "纪录片", "全部", "U"}
                };

        LinearLayout tabs = Ui.row(this);
        boolean matchedPreset = false;
        for (String[] p : presets) {
            final String label = p[0], pg = p[1], pr = p[2], ps = p[3];
            boolean active = catalogGenre.equals(pg) && catalogRegion.equals(pr) && catalogSort.equals(ps) && catalogMinRate <= 0f;
            if (active) matchedPreset = true;
            tabs.addView(Ui.chipOutline(this, label, active, () -> browsePrimary(type, pg, pr, ps, 0f)));
        }
        if (!Ui.tv(this)) {
            tabs.addView(Ui.soft(this, type.equals("movie") ? "切到剧集" : "切到电影",
                    () -> browsePrimary(type.equals("movie") ? "tv" : "movie")));
        }
        HorizontalScrollView categories = Ui.hScroll(this, tabs);
        categories.setTag("h:catalog");
        topRow.addView(categories, new LinearLayout.LayoutParams(0, -2, 1));

        boolean customFiltered = !matchedPreset || (!"全部".equals(catalogGenre) && !"全部".equals(catalogRegion)) || catalogMinRate > 0f;
        Button filterBtn = Ui.filterIcon(this, customFiltered, this::openCatalogFilter);
        topRow.addView(filterBtn);

        content.addView(topRow);
        content.addView(Ui.gap(this, 6));
        createGrid();
        catalogDone = false;
        catalogLoading = false;
        loadCatalog(false);
    }

    private String filterBadge() {
        List<String> parts = new ArrayList<>();
        if (!"全部".equals(catalogGenre)) parts.add(catalogGenre);
        if (!"全部".equals(catalogRegion)) parts.add(catalogRegion);
        if ("S".equals(catalogSort)) parts.add("高分优先");
        else if ("R".equals(catalogSort)) parts.add(catalogType.equals("tv") ? "首播最新" : "首映最新");
        else if ("T".equals(catalogSort)) parts.add("综合排序");
        else if (parts.isEmpty()) parts.add("近期热度");
        if (catalogMinRate > 0f) parts.add(String.format(Locale.US, "%.1f+分", catalogMinRate));
        return android.text.TextUtils.join(" · ", parts);
    }

    private void openCatalogFilter() {
        final boolean isMovie = "movie".equals(catalogType);
        final String[] sortKeys = {"U", "T", "R", "S"};
        final String[] sortNames = {"近期热度", "综合排序", isMovie ? "首映最新" : "首播最新", "高分优先"};
        final String[] genres = isMovie
                ? new String[]{"全部", "动作", "喜剧", "爱情", "科幻", "悬疑", "犯罪", "动画", "惊悚", "奇幻", "恐怖", "纪录片"}
                : new String[]{"全部", "悬疑", "古装", "喜剧", "爱情", "犯罪", "科幻", "动画", "武侠", "家庭", "综艺", "纪录片"};
        final String[] regions = new String[]{"全部", "华语", "中国大陆", "中国香港", "中国台湾", "欧美", "美国", "英国", "韩国", "日本", "泰国", "法国"};
        final float[] rateVals = {0f, 7.0f, 8.0f, 8.5f};
        final String[] rateNames = {"不限", "7.0 分+", "8.0 分+", "8.5 分+"};

        final String[] pickedSort = {catalogSort};
        final String[] pickedGenre = {catalogGenre};
        final String[] pickedRegion = {catalogRegion};
        final float[] pickedRate = {catalogMinRate};

        LinearLayout form = Ui.column(this);
        int cols = Ui.tv(this) ? 6 : 4;

        // 1. 排序方式
        form.addView(Ui.sectionTag(this, "sort", "排序方式"));
        form.addView(Ui.gap(this, 6));
        LinearLayout sortRow = Ui.row(this);
        Button initialFocus = null;
        for (int i = 0; i < sortKeys.length; i++) {
            final int idx = i;
            boolean active = sortKeys[i].equals(pickedSort[0]);
            Button b = Ui.chipOutline(this, sortNames[i], active, () -> {
                pickedSort[0] = sortKeys[idx];
                markChip(sortRow, idx);
            });
            if (active || initialFocus == null) initialFocus = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 36), 1);
            lp.setMargins(Ui.dp(this, 3), Ui.dp(this, 2), Ui.dp(this, 3), Ui.dp(this, 2));
            sortRow.addView(b, lp);
        }
        form.addView(sortRow);
        form.addView(Ui.gap(this, 10));

        // 2. 影片 / 剧集类型（独立维度）
        form.addView(Ui.sectionTag(this, "tag", isMovie ? "影片类型" : "剧集类型"));
        form.addView(Ui.gap(this, 6));
        final List<Button> genreButtons = new ArrayList<>();
        addChipGrid(form, genres, cols, pickedGenre[0], genreButtons, val -> pickedGenre[0] = val);
        form.addView(Ui.gap(this, 10));

        // 3. 国家 / 地区（独立维度，可与类型自由组合）
        form.addView(Ui.sectionTag(this, "globe", "国家 / 地区"));
        form.addView(Ui.gap(this, 6));
        final List<Button> regionButtons = new ArrayList<>();
        addChipGrid(form, regions, cols, pickedRegion[0], regionButtons, val -> pickedRegion[0] = val);
        form.addView(Ui.gap(this, 10));

        // 4. 最低评分
        form.addView(Ui.sectionTag(this, "star", "最低评分"));
        form.addView(Ui.gap(this, 6));
        LinearLayout rateRow = Ui.row(this);
        for (int i = 0; i < rateVals.length; i++) {
            final int idx = i;
            boolean active = Math.abs(rateVals[i] - pickedRate[0]) < 0.05f;
            Button b = Ui.chipOutline(this, rateNames[i], active, () -> {
                pickedRate[0] = rateVals[idx];
                markChip(rateRow, idx);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 36), 1);
            lp.setMargins(Ui.dp(this, 3), Ui.dp(this, 2), Ui.dp(this, 3), Ui.dp(this, 2));
            rateRow.addView(b, lp);
        }
        form.addView(rateRow);

        ScrollView wrap = Ui.scroll(this, form);

        Runnable resetAll = () -> {
            pickedSort[0] = "U";
            pickedGenre[0] = "全部";
            pickedRegion[0] = "全部";
            pickedRate[0] = 0f;
            markChip(sortRow, 0);
            markChip(rateRow, 0);
            for (Button b : genreButtons) b.setSelected("全部".equals(b.getText().toString()));
            for (Button b : regionButtons) b.setSelected("全部".equals(b.getText().toString()));
        };

        UiDialog.form(this, (isMovie ? "电影" : "剧集") + "筛选", wrap,
                "重置", resetAll, "取消", "应用筛选", initialFocus, true, () -> {
                    browsePrimary(catalogType, pickedGenre[0], pickedRegion[0], pickedSort[0], pickedRate[0]);
                    return true;
                });
    }

    private interface StringPick { void pick(String value); }

    private void addChipGrid(LinearLayout parent, String[] options, int cols, String current, List<Button> outButtons, StringPick onPick) {
        LinearLayout row = null;
        for (int i = 0; i < options.length; i++) {
            if (i % cols == 0) {
                row = Ui.row(this);
                parent.addView(row);
            }
            final String val = options[i];
            Button b = Ui.chipOutline(this, val, val.equals(current), () -> {
                onPick.pick(val);
                for (Button other : outButtons) other.setSelected(val.equals(other.getText().toString()));
            });
            b.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
            outButtons.add(b);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 34), 1);
            lp.setMargins(Ui.dp(this, 3), Ui.dp(this, 2), Ui.dp(this, 3), Ui.dp(this, 2));
            row.addView(b, lp);
        }
        if (row != null && options.length % cols != 0) {
            for (int k = options.length % cols; k < cols; k++) {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            }
        }
    }

    private void loadCatalog(boolean more) {
        if (more && (catalogLoading || catalogDone)) return;
        if (more) catalogLoading = true;
        final int token = generation;
        final int offset = more ? catalogOffset + 24 : 0;
        status.setText(more ? "正在加载更多…" : "正在加载 " + filterBadge() + " 片单…");
        tasks.add(workers.submit(() -> {
            try {
                List<Catalog.Item> cards = Discover.loadFiltered(store, catalogType, catalogGenre, catalogRegion, catalogSort, offset);
                runOnUiThread(() -> {
                    if (!current(token)) { catalogLoading = false; return; }
                    if (!more) shown.clear();
                    Set<String> known = new HashSet<>();
                    for (Catalog.Item i : shown) known.add(Catalog.titleKey(i.title));
                    for (Catalog.Item i : cards) {
                        if (catalogMinRate > 0f && parseRate(i.rating) < catalogMinRate) continue;
                        if (known.add(Catalog.titleKey(i.title))) shown.add(i);
                    }
                    catalogOffset = offset;
                    catalogLoading = false;
                    if (cards.isEmpty()) catalogDone = true;
                    refresh();
                    if (!more) focusGrid();
                    if (!more && catalogMinRate > 0f && shown.size() < 8 && !catalogDone && offset < 48) {
                        loadCatalog(true);
                    }
                    status.setText(catalogDone ? "已经到底了 · 共 " + shown.size() + " 部" : filterBadge() + " · 共 " + shown.size() + " 部 · 到底自动续页");
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    catalogLoading = false;
                    if (current(token)) status.setText("片单暂不可用，可重试或使用左侧「搜索」");
                });
            }
        }));
    }

    private static float parseRate(String r) {
        if (r == null || r.trim().isEmpty()) return 0f;
        try { return Float.parseFloat(r.trim()); } catch (Exception e) { return 0f; }
    }

    // ================= 独立搜索一级栏目（常驻不丢失） =================

    private void search() {
        if ("search".equals(page) && searchView != null) {
            searchView.focusInitial();
            return;
        }
        reset("search");
        if (searchView == null) {
            searchView = new TvSearchView(this, store, new TvSearchView.Callbacks() {
                @Override public List<JSONObject> vodSources() { return sourcesOf("vod"); }
                @Override public void openResult(Catalog.Item item, List<Catalog.Item> choices) {
                    if (choices != null && choices.size() > 1) detail(choices.get(0), choices);
                    else detail(item, choices);
                }
                @Override public void openItemMenu(Catalog.Item item) { itemMenu(item); }
                @Override public void onStatus(String message) { if ("search".equals(page)) status.setText(message); }
            });
        } else if (searchView.getParent() instanceof ViewGroup) {
            ((ViewGroup) searchView.getParent()).removeView(searchView);
        }
        content.addView(searchView, new LinearLayout.LayoutParams(-1, 0, 1));
        int count = sourcesOf("vod").size();
        status.setText(count == 0 ? "请先在「我的 → 源管理」添加点播源" : "已启用 " + count + " 个点播源 · 左侧键盘支持首字母联想（如 KB → 狂飙）");
        searchView.focusInitial();
    }

    private void namedSearch(String name) {
        search();
        if (searchView != null) searchView.searchNamed(name);
    }

    // ================= 直播 =================

    private void live() {
        reset("live");
        onlyAvailable = false;
        liveSources = sourcesOf("live");
        sourceRow = Ui.row(this);
        for (int n = 0; n < liveSources.size(); n++) {
            final JSONObject source = liveSources.get(n);
            final int index = n;
            Button b = Ui.chipOutline(this, source.optString("name"), false, () -> {
                liveSourceIndex = index;
                markChip(sourceRow, index);
                loadLive(source);
            });
            sourceRow.addView(b);
        }
        if (liveSources.isEmpty()) sourceRow.addView(Ui.label(this, "请先在「我的 → 源管理」添加直播 M3U 源", 13, Ui.MUTED));
        HorizontalScrollView sourceScroll = Ui.hScroll(this, sourceRow);
        if (Ui.tv(this)) sourceScroll.setPadding(0, 0, Ui.dp(this, 80), 0);
        sourceScroll.setTag("h:liveSource");

        groupRow = Ui.row(this);
        HorizontalScrollView groupScroll = Ui.hScroll(this, groupRow);
        groupScroll.setTag("h:liveGroup");

        LinearLayout pickers = Ui.column(this);
        pickers.addView(sourceScroll);
        pickers.addView(groupScroll);
        content.addView(pickers);

        LinearLayout actions = Ui.row(this);
        actions.addView(Ui.soft(this, "当前列表测活", () -> {
            if (!shown.isEmpty()) ProbeActivity.channels(this, new ArrayList<>(shown));
            else Ui.toast(this, "请先载入频道");
        }));
        actions.addView(Ui.soft(this, "全部测活", () -> ProbeActivity.launch(this, "allChannels")));
        Button healthy = Ui.soft(this, "仅看可连接", () -> {});
        healthy.setOnClickListener(v -> {
            onlyAvailable = !onlyAvailable;
            healthy.setSelected(onlyAvailable);
            filter();
        });
        actions.addView(healthy);
        HorizontalScrollView tools = Ui.hScroll(this, actions);
        content.addView(tools);
        content.addView(Ui.gap(this, 6));
        createList();

        if (restoreLiveIndex >= 0) {
            liveSourceIndex = Math.min(restoreLiveIndex, Math.max(0, liveSources.size() - 1));
            restoreLiveIndex = -1;
        }
        if (liveSourceIndex >= 0 && liveSourceIndex < liveSources.size()) {
            markChip(sourceRow, liveSourceIndex);
            loadLive(liveSources.get(liveSourceIndex));
        }
        if (liveSources.isEmpty()) status.setText("源管理 → 添加 → 直播 M3U，支持遥控器频道键换台");
    }

    private void markChip(LinearLayout row, int index) {
        for (int n = 0; n < row.getChildCount(); n++)
            if (row.getChildAt(n) instanceof Button) ((Button) row.getChildAt(n)).setSelected(n == index);
    }

    private void loadLive(JSONObject source) {
        final int token = ++generation;
        group = "全部分组";
        items.clear();
        shown.clear();
        items.addAll(store.cached("playlist:" + source.optString("url")));
        filter();
        status.setText("正在更新 " + source.optString("name") + "…");
        tasks.add(workers.submit(() -> {
            try {
                List<Catalog.Item> channels = Catalog.m3u(Net.get(source.optString("url")), source.optString("url"));
                if (channels.isEmpty()) throw new IOException("列表没有 HTTP/HTTPS 节目，请检查 M3U 地址");
                for (Catalog.Item i : channels) {
                    i.sourceName = source.optString("name");
                    i.source = source.optString("url");
                }
                store.cache("playlist:" + source.optString("url"), channels);
                runOnUiThread(() -> {
                    if (!current(token)) return;
                    items.clear();
                    items.addAll(channels);
                    LinkedHashSet<String> gs = new LinkedHashSet<>();
                    gs.add("全部分组");
                    for (Catalog.Item i : items) if (!i.group.isEmpty()) gs.add(i.group);
                    List<String> groups = new ArrayList<>(gs);
                    group = "全部分组";
                    groupRow.removeAllViews();
                    for (String value : groups) {
                        final String name = value;
                        Button b = Ui.chipOutline(this, name, name.equals(group), () -> {
                            group = name;
                            markChip(groupRow, groups.indexOf(name));
                            filter();
                        });
                        groupRow.addView(b);
                    }
                    if (restoreGroup != null && !restoreGroup.isEmpty()) {
                        int at = groups.indexOf(restoreGroup);
                        if (at >= 0) { markChip(groupRow, at); group = restoreGroup; }
                    }
                    restoreGroup = "";
                    filter();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (current(token))
                        status.setText(items.isEmpty() ? "订阅读取失败：" + error(e) : "更新失败，正在展示上次缓存频道");
                });
            }
        }));
    }

    // ================= 我的（BT 极简无边框标题 + 3×3 对称大屏磁贴宫格） =================

    private void mine() {
        reset("my");
        boolean tv = Ui.tv(this);
        LinearLayout body = Ui.column(this);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 10));
        mainScroll = Ui.scroll(this, body);
        content.addView(mainScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        int favCount = store.array("favorites").length();
        int histCount = store.array("history").length();
        int srcCount = store.array("sources").length();
        boolean cmsOnly = store.object("preferences").optString("discover", "douban").equals("cms");

        // 顶部无框极简标题行（与 BT 风格一致：无多余边框与截断横条，自然留白给右上角实时时钟）
        LinearLayout headerRow = Ui.row(this);
        headerRow.setPadding(Ui.dp(this, 2), Ui.dp(this, 2), tv ? Ui.dp(this, 86) : 0, Ui.dp(this, 14));
        ImageView hatView = new ImageView(this);
        hatView.setImageDrawable(new NavIcon("strawhat", Ui.dp(this, 22), Ui.ACCENT_LIGHT));
        hatView.setScaleType(ImageView.ScaleType.CENTER);
        LinearLayout.LayoutParams hatLp = new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24));
        hatLp.setMargins(0, 0, Ui.dp(this, 8), 0);
        headerRow.addView(hatView, hatLp);

        TextView brand = Ui.heading(this, "我的");
        headerRow.addView(brand);

        TextView summary = Ui.label(this,
                "   ·   " + favCount + " 收藏   ·   " + histCount + " 记录   ·   " + srcCount + " 片源   ·   v" + BuildConfig.VERSION_NAME,
                13, Ui.MUTED);
        summary.setSingleLine(true);
        summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        headerRow.addView(summary, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(headerRow);

        // 3×3 完全对称大屏磁贴宫格（每张卡片尺寸、圆角、视觉完全统一，边缘齐平）
        boolean hasNewUpdate = AppUpdater.isNewer(latestRelease, BuildConfig.VERSION_CODE);
        String updateSub = hasNewUpdate
                ? ("发现新版本 v" + latestRelease.versionName + "，点击下载更新")
                : ("当前 v" + BuildConfig.VERSION_NAME + " · 检查 GitHub 新版");
        boolean cacheOn = store.cacheModeEnabled();
        VideoCache vc = VideoCache.get(this);
        int effLimitMb = vc.effectiveLimitMb();
        int cachedDone = vc.completedCount();
        int cachedActive = vc.activeCount();
        String cacheBadge = cachedActive > 0 ? ("下载中 " + cachedActive) : (cachedDone > 0 ? (cachedDone + " 集") : "");
        Object[][] tiles = {
                {"favorites", "star", "我的收藏", "收藏的影片与直播频道", favCount > 0 ? (favCount + " 项") : ""},
                {"history", "history", "观看记录", "点播自动保存续播进度", histCount > 0 ? (histCount + " 条") : ""},
                {"sources", "sources", "源管理", "添加片源、启用与健康检查", srcCount + " 个"},
                {"probe", "probe", "批量测活", "并发检测全部源或直播通道", ""},
                {"transfer", "transfer", "配置导入 / 导出", "备份或迁移源、收藏与记录", ""},
                cacheOn
                        ? new Object[]{"offline", "download", "离线缓存", "已用 " + VideoCache.formatBytes(vc.totalUsedBytes()) + " / 上限 " + VideoCache.formatLimitMb(effLimitMb > 0 ? effLimitMb : store.cacheLimitMb()), cacheBadge}
                        : new Object[]{"cache", "trash", "清理缓存", "清除片单推荐与封面缓存", ""},
                {"settings", "settings", "设置", "界面模式、播放偏好与离线缓存", cacheOn ? "缓存已开" : ""},
                {"update", "update", "检查更新", updateSub, hasNewUpdate ? "有新版" : ""},
                {"about", "strawhat", "关于与许可", "本地无广告 · 开源许可说明", ""}
        };

        int cols = tv ? 3 : 2;
        LinearLayout gridRow = null;
        final View[] restoreTarget = {null};
        final View[] firstTile = {null};

        int totalRows = (tiles.length + cols - 1) / cols;
        for (int i = 0; i < tiles.length; i++) {
            if (i % cols == 0) {
                gridRow = Ui.row(this);
                gridRow.setClipChildren(false);
                gridRow.setClipToPadding(false);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
                int rowIndex = i / cols;
                rowLp.setMargins(0, 0, 0, rowIndex == totalRows - 1 ? 0 : Ui.dp(this, 12));
                body.addView(gridRow, rowLp);
            }
            final String key = (String) tiles[i][0];
            String iconKey = (String) tiles[i][1];
            String title = (String) tiles[i][2];
            String subtitle = (String) tiles[i][3];
            String badge = (String) tiles[i][4];

            LinearLayout tile = Ui.tvTile(this, iconKey, title, subtitle, badge, "tile:" + key, () -> {
                lastMineTile = key;
                openMineTile(key);
            });
            if (firstTile[0] == null) {
                firstTile[0] = tile;
                tile.setId(View.generateViewId());
            }
            if (key.equals(lastMineTile)) restoreTarget[0] = tile;

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, tv ? 124 : 114), 1);
            int rightMargin = (i % cols == cols - 1) ? 0 : Ui.dp(this, 12);
            lp.setMargins(0, 0, rightMargin, 0);
            gridRow.addView(tile, lp);
        }
        if (gridRow != null && tiles.length % cols != 0) {
            for (int k = tiles.length % cols; k < cols; k++) {
                LinearLayout.LayoutParams padLp = new LinearLayout.LayoutParams(0, 1, 1);
                padLp.setMargins(0, 0, k == cols - 1 ? 0 : Ui.dp(this, 12), 0);
                gridRow.addView(new View(this), padLp);
            }
        }

        // 从左侧「我的」图标按右键时，直接进入首行首列「我的收藏」而不是跳到底部第三行
        Button myNav = navigation.get("my");
        if (tv && myNav != null && firstTile[0] != null) {
            myNav.setNextFocusRightId(firstTile[0].getId());
        }

        // 从子页返回「我的」时，把焦点精准还原回刚才点开的磁贴，不再丢回左侧主菜单
        if (tv && restoring) {
            final View target = restoreTarget[0] != null ? restoreTarget[0] : firstTile[0];
            if (target != null) content.post(() -> { if (!isFinishing() && !isDestroyed()) target.requestFocus(); });
        }
        status.setText("按方向键选择功能 · 从子页按返回键可回到此处");
    }

    private void openMineTile(String key) {
        if ("favorites".equals(key)) saved("favorites");
        else if ("history".equals(key)) saved("history");
        else if ("sources".equals(key)) sources();
        else if ("probe".equals(key)) UiDialog.list(this, "批量测活", new String[]{"所有源地址", "所有直播频道"}, -1, n -> ProbeActivity.launch(this, n == 0 ? "sources" : "allChannels"));
        else if ("discover".equals(key)) recommendSettings();
        else if ("transfer".equals(key)) transfer();
        else if ("cache".equals(key)) confirmClearCache();
        else if ("offline".equals(key)) offlineCache();
        else if ("settings".equals(key)) settings();
        else if ("about".equals(key)) about();
        else if ("update".equals(key)) checkUpdate(true);
    }

    // ================= 手机端折叠汉堡抽屉菜单（仅手机模式启用，零影响 TV） =================

    private void buildPhoneDrawer(FrameLayout shell) {
        phoneDrawerOverlay = new FrameLayout(this);
        phoneDrawerOverlay.setVisibility(View.GONE);
        phoneDrawerOverlay.setClickable(true);

        phoneDrawerScrim = new View(this);
        phoneDrawerScrim.setBackgroundColor(0xA8000000);
        phoneDrawerScrim.setOnClickListener(v -> closePhoneDrawer());
        phoneDrawerOverlay.addView(phoneDrawerScrim, new FrameLayout.LayoutParams(-1, -1));

        int drawerWidth = Ui.dp(this, 268);
        LinearLayout panelWrap = Ui.row(this);
        phoneDrawerPanel = Ui.column(this);
        phoneDrawerPanel.setBackgroundColor(0xFF11151B);
        phoneDrawerPanel.setClickable(true);
        phoneDrawerPanel.setPadding(Ui.dp(this, 14), Ui.dp(this, 28), Ui.dp(this, 14), Ui.dp(this, 20));

        // 抽屉顶部品牌标
        LinearLayout brandRow = Ui.row(this);
        brandRow.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 14));
        ImageView hat = new ImageView(this);
        hat.setImageDrawable(new NavIcon("strawhat", Ui.dp(this, 28), Ui.ACCENT_LIGHT));
        hat.setScaleType(ImageView.ScaleType.CENTER);
        brandRow.addView(hat, new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)));
        LinearLayout brandCol = Ui.column(this);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, -2, 1);
        bLp.setMargins(Ui.dp(this, 10), 0, 0, 0);
        TextView bt = Ui.label(this, "彬tv", 18, Ui.TEXT);
        bt.setTypeface(null, android.graphics.Typeface.BOLD);
        brandCol.addView(bt);
        brandCol.addView(Ui.label(this, "v" + BuildConfig.VERSION_NAME + " · 手机端", 11, Ui.MUTED));
        brandRow.addView(brandCol, bLp);
        phoneDrawerPanel.addView(brandRow);

        View topDiv = new View(this);
        topDiv.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams tdLp = new LinearLayout.LayoutParams(-1, 1);
        tdLp.setMargins(0, 0, 0, Ui.dp(this, 10));
        phoneDrawerPanel.addView(topDiv, tdLp);

        LinearLayout navList = Ui.column(this);
        addPhoneDrawerItem(navList, "home", "home", "首页推荐", () -> { backStack.clear(); home(); });
        addPhoneDrawerItem(navList, "movie", "movie", "电影片库", () -> { backStack.clear(); browsePrimary("movie"); });
        addPhoneDrawerItem(navList, "tv", "tv", "热播剧集", () -> { backStack.clear(); browsePrimary("tv"); });
        addPhoneDrawerItem(navList, "live", "live", "电视直播", () -> { backStack.clear(); live(); });
        addPhoneDrawerItem(navList, "search", "search", "全源搜索", () -> { backStack.clear(); search(); });
        addPhoneDrawerItem(navList, "offline", "download", "离线缓存", () -> { backStack.clear(); offlineCache(); });
        addPhoneDrawerItem(navList, "my", "my", "我的", () -> { backStack.clear(); mine(); });

        View midDiv = new View(this);
        midDiv.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams mdLp = new LinearLayout.LayoutParams(-1, 1);
        mdLp.setMargins(Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10));
        navList.addView(midDiv, mdLp);

        addPhoneDrawerItem(navList, "settings", "settings", "基础设置", () -> {
            backStack.clear();
            backStack.push("my");
            settings();
        });

        ScrollView sv = Ui.scroll(this, navList);
        phoneDrawerPanel.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));

        panelWrap.addView(phoneDrawerPanel, new LinearLayout.LayoutParams(drawerWidth, -1));
        View rightDiv = new View(this);
        rightDiv.setBackgroundColor(Ui.LINE);
        panelWrap.addView(rightDiv, new LinearLayout.LayoutParams(1, -1));

        phoneDrawerOverlay.addView(panelWrap, new FrameLayout.LayoutParams(-2, -1, Gravity.START));
        shell.addView(phoneDrawerOverlay, new FrameLayout.LayoutParams(-1, -1));
        syncCacheMenuVisibility();
    }

    private void addPhoneDrawerItem(LinearLayout parent, String key, String iconKey, String title, Runnable action) {
        LinearLayout row = Ui.row(this);
        row.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        row.setClickable(true);
        NavIcon ic = new NavIcon(iconKey, Ui.dp(this, 20), Ui.MUTED);
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(ic);
        iv.setScaleType(ImageView.ScaleType.CENTER);
        row.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)));

        TextView label = Ui.label(this, title, 15, Ui.TEXT);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, -2, 1);
        lLp.setMargins(Ui.dp(this, 14), 0, Ui.dp(this, 6), 0);
        row.addView(label, lLp);

        if ("offline".equals(key)) {
            phoneDrawerCacheBadge = Ui.label(this, "", 11, Ui.ACCENT_LIGHT);
            phoneDrawerCacheBadge.setBackground(Ui.rounded(this, Ui.ACCENT_SOFT, 0, 0, 999));
            phoneDrawerCacheBadge.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2));
            phoneDrawerCacheBadge.setVisibility(View.GONE);
            row.addView(phoneDrawerCacheBadge);
        }

        row.setOnClickListener(v -> {
            closePhoneDrawer();
            action.run();
        });
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-1, -2);
        rLp.setMargins(0, 0, 0, Ui.dp(this, 4));
        parent.addView(row, rLp);

        phoneDrawerRows.put(key, row);
        phoneDrawerIcons.put(key, ic);
        phoneDrawerLabels.put(key, label);
    }

    private void openPhoneDrawer() {
        if (phoneDrawerOverlay == null || phoneDrawerOpen) return;
        phoneDrawerOpen = true;
        updateDrawerCacheBadge();
        phoneDrawerOverlay.setVisibility(View.VISIBLE);
        int w = Ui.dp(this, 269);
        phoneDrawerPanel.setTranslationX(-w);
        phoneDrawerScrim.setAlpha(0f);
        phoneDrawerPanel.animate().translationX(0f).setDuration(190).start();
        phoneDrawerScrim.animate().alpha(1f).setDuration(190).start();
    }

    private void closePhoneDrawer() {
        if (phoneDrawerOverlay == null || !phoneDrawerOpen) return;
        phoneDrawerOpen = false;
        int w = Ui.dp(this, 269);
        phoneDrawerPanel.animate().translationX(-w).setDuration(160).withEndAction(() -> {
            if (!phoneDrawerOpen && phoneDrawerOverlay != null) phoneDrawerOverlay.setVisibility(View.GONE);
        }).start();
        phoneDrawerScrim.animate().alpha(0f).setDuration(160).start();
    }

    private void syncCacheMenuVisibility() {
        boolean on = store != null && store.cacheModeEnabled();
        if (tvCacheNavBtn != null) tvCacheNavBtn.setVisibility(on ? View.VISIBLE : View.GONE);
        LinearLayout drawerRow = phoneDrawerRows.get("offline");
        if (drawerRow != null) drawerRow.setVisibility(on ? View.VISIBLE : View.GONE);
        updateDrawerCacheBadge();
    }

    private void updateDrawerCacheBadge() {
        if (phoneDrawerCacheBadge == null) return;
        VideoCache vc = VideoCache.get(this);
        int done = vc.completedCount();
        int active = vc.activeCount();
        if (active > 0) {
            phoneDrawerCacheBadge.setText("下载中 " + active);
            phoneDrawerCacheBadge.setVisibility(View.VISIBLE);
        } else if (done > 0) {
            phoneDrawerCacheBadge.setText(done + " 集");
            phoneDrawerCacheBadge.setVisibility(View.VISIBLE);
        } else {
            phoneDrawerCacheBadge.setVisibility(View.GONE);
        }
    }

    /**
     * TV 端二级页面随内容自然滚走的紧凑标题行（放在 ScrollView 内部，绝不焊死在屏幕顶部遮挡或穿透内容）。
     */
    private LinearLayout tvSubHeader(String title) {
        LinearLayout row = Ui.row(this);
        row.setPadding(0, Ui.dp(this, 2), Ui.dp(this, 86), Ui.dp(this, 10));
        Button back = Ui.icon(this, "back", "返回上一页", this::goBack);
        row.addView(back);
        TextView heading = Ui.heading(this, title);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1);
        hLp.setMargins(Ui.dp(this, 4), 0, 0, 0);
        row.addView(heading, hLp);
        return row;
    }

    // ================= 基础设置页（界面模式 / 播放偏好 / 离线缓存模式与上限） =================

    private void settings() {
        pushBack();
        reset("settings");
        boolean tv = Ui.tv(this);
        LinearLayout body = Ui.column(this);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 18));
        mainScroll = Ui.scroll(this, body);
        content.addView(mainScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        if (tv) body.addView(tvSubHeader("基础设置"));

        String mode = Ui.uiMode(this);
        String modeLabel = "tv".equals(mode) ? "强制 TV 大屏模式"
                : ("phone".equals(mode) ? "强制手机模式" : ("自动检测（" + (tv ? "TV" : "手机") + "）"));
        boolean cmsOnly = store.object("preferences").optString("discover", "douban").equals("cms");
        boolean cacheOn = store.cacheModeEnabled();
        VideoCache vc = VideoCache.get(this);
        long usedBytes = vc.totalUsedBytes();
        long freeBytes = vc.deviceUsableBytes();
        int maxAllowedMb = VideoCache.maxAllowedLimitMb(freeBytes, usedBytes);
        int recDefaultMb = VideoCache.recommendedDefaultLimitMb(freeBytes, usedBytes);
        int displayLimitMb = cacheOn
                ? (vc.effectiveLimitMb() > 0 ? vc.effectiveLimitMb() : store.cacheLimitMb())
                : (store.hasCustomCacheLimit() ? Math.min(store.cacheLimitMb(), Math.max(Store.MIN_CACHE_LIMIT_MB, maxAllowedMb)) : (recDefaultMb > 0 ? recDefaultMb : store.cacheLimitMb()));
        boolean lowStorage = VideoCache.isStorageTooLowToEnable(freeBytes);
        final View[] firstRow = {null};

        // 1. 界面与浏览
        body.addView(Ui.sectionTag(this, "settings", "界面与播放"));
        body.addView(Ui.gap(this, 8));

        View r1 = settingRow("tv", "界面模式（TV / 手机）",
                "如手机魔改固件的电视盒子被识别为手机端，可在此强制切换为 TV 模式",
                modeLabel, 0, this::pickUiMode);
        firstRow[0] = r1;
        body.addView(r1);

        body.addView(settingRow("discover", "首页片单来源",
                "选择首页推荐片单来自豆瓣热门或仅从已启用片源拉取",
                cmsOnly ? "仅已启用片源" : "豆瓣热门优先", 0, this::recommendSettings));

        body.addView(settingRow("speed", "默认播放倍速",
                "进入点播播放器时自动使用的初始播放倍速",
                formatSpeedLabel(store.defaultPlaybackSpeed()), 0, this::pickDefaultSpeed));

        boolean autoNext = store.autoNextEpisode();
        body.addView(settingRow("next", "播完自动连播下一集",
                "剧集当前集播放结束时自动无缝切换下一集",
                autoNext ? "已开启" : "已关闭", autoNext ? 1 : -1, () -> {
                    store.setAutoNextEpisode(!store.autoNextEpisode());
                    restoring = true;
                    try { settings(); } finally { restoring = false; }
                }));

        // 2. 离线缓存（默认关闭，按设备剩余空间自适应上限）
        body.addView(Ui.gap(this, 10));
        body.addView(Ui.sectionTag(this, "download",
                "离线缓存（设备剩余可用 " + VideoCache.formatBytes(freeBytes) + (lowStorage ? " · 空间偏低不建议开启" : "") + "）"));
        body.addView(Ui.gap(this, 8));

        String cacheToggleSub = lowStorage
                ? ("当前设备剩余仅 " + VideoCache.formatBytes(freeBytes) + "（低于 1 GB），不建议开启离线缓存")
                : "开启后可在详情页查看剧集大小并下载到本地，断网也能离线观看";
        body.addView(settingRow("download", "开启离线缓存模式",
                cacheToggleSub,
                cacheOn ? "已开启" : "已关闭", cacheOn ? 1 : -1, this::toggleCacheMode));

        String limitSub = maxAllowedMb < Store.MIN_CACHE_LIMIT_MB
                ? ("设备剩余存储仅 " + VideoCache.formatBytes(freeBytes) + "，空间不足无法分配缓存额度")
                : ("缓存已用 " + VideoCache.formatBytes(usedBytes)
                        + " / 上限 " + VideoCache.formatLimitMb(displayLimitMb)
                        + "  ·  本设备最大可设 " + VideoCache.formatLimitMb(maxAllowedMb)
                        + "（已预留 0.5 GB 系统空间）");
        body.addView(settingRow("sources", "离线缓存容量上限",
                limitSub,
                maxAllowedMb < Store.MIN_CACHE_LIMIT_MB ? "空间不足" : VideoCache.formatLimitMb(displayLimitMb),
                maxAllowedMb < Store.MIN_CACHE_LIMIT_MB ? -1 : 0,
                this::pickCacheLimit));

        if (cacheOn || !vc.listAll().isEmpty()) {
            body.addView(settingRow("download", "管理离线缓存",
                    "查看下载进度、离线播放已缓存剧集或删除释放空间（设备剩余 " + VideoCache.formatBytes(freeBytes) + "）",
                    vc.completedCount() + " 集 · " + VideoCache.formatBytes(usedBytes), 0, () -> {
                        backStack.push("settings");
                        offlineCache();
                    }));
        }

        // 3. 临时缓存清理
        body.addView(Ui.gap(this, 10));
        body.addView(Ui.sectionTag(this, "trash", "临时数据"));
        body.addView(Ui.gap(this, 8));

        body.addView(settingRow("trash", "清理片单与封面临时缓存",
                "仅清理临时推荐缓存与海报缓存，不影响已下载的离线缓存视频",
                "清理", 0, this::confirmClearCache));

        if (tv && firstRow[0] != null) {
            final View target = firstRow[0];
            content.post(() -> { if (!isFinishing() && !isDestroyed()) target.requestFocus(); });
        }
        status.setText("设置保存在设备本地 · 离线缓存默认关闭，上限严格小于设备剩余空间");
    }

    private void toggleCacheMode() {
        if (store.cacheModeEnabled()) {
            store.setCacheModeEnabled(false);
            syncCacheMenuVisibility();
            Ui.toast(this, "已关闭离线缓存模式");
            restoring = true;
            try { settings(); } finally { restoring = false; }
            return;
        }
        VideoCache vc = VideoCache.get(this);
        long freeBytes = vc.deviceUsableBytes();
        long usedBytes = vc.totalUsedBytes();
        int maxAllowedMb = VideoCache.maxAllowedLimitMb(freeBytes, usedBytes);
        int recMb = VideoCache.recommendedDefaultLimitMb(freeBytes, usedBytes);

        if (maxAllowedMb < Store.MIN_CACHE_LIMIT_MB || recMb < Store.MIN_CACHE_LIMIT_MB) {
            UiDialog.message(this, "设备存储空间不足",
                    "当前设备剩余可用存储仅 " + VideoCache.formatBytes(freeBytes)
                            + "（低于 1 GB，需至少预留 0.5 GB 系统安全空间），无法开启离线缓存。请先清理设备空间后再试。");
            return;
        }
        if (VideoCache.isStorageTooLowToEnable(freeBytes)) {
            UiDialog.confirm(this, "不建议开启离线缓存",
                    "当前设备剩余可用存储仅 " + VideoCache.formatBytes(freeBytes)
                            + "（低于 1 GB），不建议开启离线缓存，以免导致设备存储告急或卡顿。\n\n若仍需开启，系统将自动把缓存上限设为 "
                            + VideoCache.formatLimitMb(recMb) + "。",
                    "保持关闭", "仍要开启", () -> enableCacheModeWithBudget(recMb, maxAllowedMb), false);
            return;
        }
        enableCacheModeWithBudget(recMb, maxAllowedMb);
    }

    private void enableCacheModeWithBudget(int recMb, int maxAllowedMb) {
        int chosenMb = store.hasCustomCacheLimit()
                ? Math.min(store.cacheLimitMb(), maxAllowedMb)
                : recMb;
        if (chosenMb < Store.MIN_CACHE_LIMIT_MB) chosenMb = recMb;
        store.setCacheLimitMb(chosenMb);
        store.setCacheModeEnabled(true);
        syncCacheMenuVisibility();
        Ui.toast(this, "已开启离线缓存模式（当前上限 " + VideoCache.formatLimitMb(chosenMb) + "）");
        restoring = true;
        try { settings(); } finally { restoring = false; }
    }

    /**
     * 设置行卡片。
     * @param toggleTone 1 = 启用绿，-1 = 禁用红，0 = 常规数值胶囊
     */
    private LinearLayout settingRow(String iconKey, String title, String subtitle, String value, int toggleTone, Runnable onClick) {
        LinearLayout card = Ui.row(this);
        card.setBackground(Ui.focus());
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        Ui.focusable(card, this);
        card.setClickable(true);
        card.setOnClickListener(v -> onClick.run());

        int iconRestColor = toggleTone < 0 ? Ui.BAD : Ui.ACCENT_LIGHT;
        int iconRestBg = toggleTone < 0 ? 0xFF331E21 : Ui.CHIP;
        FrameLayout iconBox = new FrameLayout(this);
        iconBox.setBackground(Ui.rounded(this, iconRestBg, 0, 0, 9));
        NavIcon ic = new NavIcon(iconKey, Ui.dp(this, 18), iconRestColor);
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(ic);
        iv.setScaleType(ImageView.ScaleType.CENTER);
        iconBox.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        card.addView(iconBox, new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)));

        LinearLayout textCol = Ui.column(this);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, -2, 1);
        tLp.setMargins(Ui.dp(this, 12), 0, Ui.dp(this, 10), 0);
        TextView tvTitle = Ui.label(this, title, 15, Ui.TEXT);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        textCol.addView(tvTitle);
        TextView tvSub = Ui.label(this, subtitle, 12, Ui.MUTED);
        tvSub.setMaxLines(2);
        tvSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        textCol.addView(tvSub);
        card.addView(textCol, tLp);

        int badgeTextColor = toggleTone > 0 ? Ui.ON_ACCENT : (toggleTone < 0 ? Ui.BAD : Ui.ACCENT_LIGHT);
        int badgeBgColor = toggleTone > 0 ? Ui.ACCENT : (toggleTone < 0 ? 0xFF3A1E22 : Ui.ACCENT_SOFT);
        TextView val = Ui.label(this, value, 12, badgeTextColor);
        val.setTypeface(null, android.graphics.Typeface.BOLD);
        val.setBackground(Ui.rounded(this, badgeBgColor, 0, 0, 999));
        val.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        val.setSingleLine(true);
        card.addView(val);

        card.setOnFocusChangeListener((v, focused) -> {
            iconBox.setBackground(Ui.rounded(this, focused ? (toggleTone < 0 ? Ui.BAD : Ui.ACCENT) : iconRestBg, 0, 0, 9));
            ic.setColor(focused ? Ui.ON_ACCENT : iconRestColor);
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, Ui.dp(this, 8));
        card.setLayoutParams(lp);
        return card;
    }

    private static String formatSpeedLabel(float s) {
        if (Math.abs(s - 0.75f) < 0.01f) return "0.75×";
        if (Math.abs(s - 1.25f) < 0.01f) return "1.25×";
        if (Math.abs(s - 1.5f) < 0.01f) return "1.5×";
        if (Math.abs(s - 2.0f) < 0.01f) return "2.0×";
        return "1.0×";
    }

    private void pickDefaultSpeed() {
        final float[] speeds = {0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
        final String[] labels = {"0.75×", "1.0×（默认）", "1.25×", "1.5×", "2.0×"};
        float cur = store.defaultPlaybackSpeed();
        int checked = 1;
        for (int i = 0; i < speeds.length; i++) if (Math.abs(cur - speeds[i]) < 0.01f) checked = i;
        UiDialog.list(this, "默认播放倍速", labels, checked, n -> {
            store.setDefaultPlaybackSpeed(speeds[n]);
            Ui.toast(this, "默认播放倍速已设为 " + formatSpeedLabel(speeds[n]));
            restoring = true;
            try { settings(); } finally { restoring = false; }
        });
    }

    private void pickCacheLimit() {
        VideoCache vc = VideoCache.get(this);
        long usedBytes = vc.totalUsedBytes();
        long freeBytes = vc.deviceUsableBytes();
        int maxAllowedMb = VideoCache.maxAllowedLimitMb(freeBytes, usedBytes);
        if (maxAllowedMb < Store.MIN_CACHE_LIMIT_MB) {
            UiDialog.message(this, "设备剩余空间不足",
                    "当前设备剩余可用存储仅 " + VideoCache.formatBytes(freeBytes)
                            + "（需至少预留 0.5 GB 系统安全空间），暂无法设置缓存上限。请先清理设备空间。");
            return;
        }
        int recDefaultMb = VideoCache.recommendedDefaultLimitMb(freeBytes, usedBytes);
        int curMb = store.hasCustomCacheLimit()
                ? Math.min(store.cacheLimitMb(), maxAllowedMb)
                : Math.min(recDefaultMb, maxAllowedMb);

        LinearLayout box = Ui.column(this);
        box.addView(Ui.label(this,
                "缓存已用 " + VideoCache.formatBytes(usedBytes) + "  ·  设备剩余可用 " + VideoCache.formatBytes(freeBytes),
                12, Ui.MUTED));
        box.addView(Ui.gap(this, 10));

        LinearLayout inputRow = Ui.row(this);
        final EditText input = Ui.input(this, "输入容量（如 " + VideoCache.formatLimitGbInput(recDefaultMb) + "）");
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setText(VideoCache.formatLimitGbInput(curMb));
        input.setSelection(input.getText().length());
        inputRow.addView(input, new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1));

        TextView unit = Ui.label(this, "GB", 15, Ui.TEXT);
        unit.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(-2, -2);
        uLp.setMargins(Ui.dp(this, 10), 0, Ui.dp(this, 4), 0);
        inputRow.addView(unit, uLp);
        box.addView(inputRow);
        box.addView(Ui.gap(this, 6));
        box.addView(Ui.label(this,
                "本设备可设上限：0.1 ~ " + VideoCache.formatLimitGbInput(maxAllowedMb)
                        + " GB（严格小于设备剩余空间，已预留 0.5 GB 系统安全空间）",
                12, Ui.FAINT));
        box.addView(Ui.gap(this, 10));

        // 仅展示不超过本设备最大允许上限的快捷填入胶囊
        LinearLayout quickRow = Ui.row(this);
        int[] presetMbs = {512, 1024, 2560, 5120, 10240};
        for (int pMb : presetMbs) {
            if (pMb > maxAllowedMb) continue;
            final String valStr = VideoCache.formatLimitGbInput(pMb);
            Button chip = Ui.chipOutline(this, valStr + " GB", false, () -> {
                input.setText(valStr);
                input.setSelection(input.getText().length());
            });
            quickRow.addView(chip);
        }
        if (quickRow.getChildCount() > 0) {
            box.addView(Ui.hScroll(this, quickRow), new LinearLayout.LayoutParams(-1, -2));
        }

        UiDialog.form(this, "设置离线缓存容量上限", box, null, null, "取消", "保存", input, false, () -> {
            String raw = input.getText().toString();
            int nextMb = VideoCache.parseLimitGbToMb(raw);
            if (nextMb <= 0) {
                Ui.toast(this, "请输入 0.1 ~ " + VideoCache.formatLimitGbInput(maxAllowedMb) + " 之间的有效数字（单位 GB）");
                return false;
            }
            if (nextMb > maxAllowedMb) {
                Ui.toast(this, "上限不能大于本设备最大可用额度 " + VideoCache.formatLimitMb(maxAllowedMb)
                        + "（设备剩余 " + VideoCache.formatBytes(freeBytes) + "，需预留 0.5 GB 系统空间）");
                return false;
            }
            store.setCacheLimitMb(nextMb);
            Ui.toast(this, "离线缓存上限已设为 " + VideoCache.formatLimitMb(nextMb));
            if ("settings".equals(page)) {
                restoring = true;
                try { settings(); } finally { restoring = false; }
            } else if ("offline".equals(page) && offlineRefreshHook != null) {
                offlineRefreshHook.run();
            }
            return true;
        });
    }

    // ================= 离线缓存管理页（断网可播 · 容量上限管理） =================

    private void offlineCache() {
        reset("offline");
        boolean tv = Ui.tv(this);
        final VideoCache vc = VideoCache.get(this);

        LinearLayout body = Ui.column(this);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 18));
        mainScroll = Ui.scroll(this, body);
        content.addView(mainScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        if (tv) {
            LinearLayout titleBar = Ui.row(this);
            titleBar.setPadding(Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 86), Ui.dp(this, 10));
            ImageView ic = new ImageView(this);
            ic.setImageDrawable(new NavIcon("download", Ui.dp(this, 22), Ui.ACCENT_LIGHT));
            ic.setScaleType(ImageView.ScaleType.CENTER);
            LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24));
            icLp.setMargins(0, 0, Ui.dp(this, 8), 0);
            titleBar.addView(ic, icLp);
            titleBar.addView(Ui.heading(this, "离线缓存"));
            body.addView(titleBar);
        }

        // 容量概览卡片
        LinearLayout quotaCard = Ui.column(this);
        quotaCard.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.LINE, 1, 12));
        quotaCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));

        final TextView quotaTitle = Ui.label(this, "", 14, Ui.TEXT);
        quotaTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        quotaCard.addView(quotaTitle);
        quotaCard.addView(Ui.gap(this, 3));

        final TextView deviceFreeText = Ui.label(this, "", 12, Ui.MUTED);
        quotaCard.addView(deviceFreeText);
        quotaCard.addView(Ui.gap(this, 8));

        final ProgressBar quotaBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        quotaBar.setMax(1000);
        quotaBar.setProgressDrawable(Ui.progressBar(Ui.CHIP, Ui.ACCENT, Ui.ACCENT_LIGHT, Ui.dp(this, 7)));
        quotaCard.addView(quotaBar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 7)));
        quotaCard.addView(Ui.gap(this, 10));

        LinearLayout quotaActions = Ui.row(this);
        quotaActions.addView(Ui.outlineIcon(this, "settings", "调整上限", this::pickCacheLimit));
        final Button clearAllBtn = Ui.outlineIcon(this, "trash", "全部清空", () -> {
            UiDialog.confirm(this, "清空全部离线缓存？", "将删除所有已下载与正在下载的离线视频文件以释放存储空间。", "取消", "全部清空", () -> {
                int removed = vc.clearAll();
                Ui.toast(this, "已清空 " + removed + " 项离线缓存");
            });
        });
        quotaActions.addView(clearAllBtn);
        quotaCard.addView(Ui.hScroll(this, quotaActions), new LinearLayout.LayoutParams(-1, -2));

        LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(-1, -2);
        qLp.setMargins(0, 0, 0, Ui.dp(this, 12));
        body.addView(quotaCard, qLp);

        final LinearLayout listContainer = Ui.column(this);
        body.addView(listContainer, new LinearLayout.LayoutParams(-1, -2));

        offlineRefreshHook = () -> {
            if (!"offline".equals(page) || isFinishing() || isDestroyed()) return;
            long used = vc.totalUsedBytes();
            long limit = vc.limitBytes();
            int effMb = vc.effectiveLimitMb();
            long remain = Math.max(0, limit - used);
            long freeBytes = vc.deviceUsableBytes();
            int doneCnt = vc.completedCount();
            int activeCnt = vc.activeCount();
            quotaTitle.setText("缓存已用 " + VideoCache.formatBytes(used)
                    + " / 上限 " + VideoCache.formatLimitMb(effMb)
                    + "（额度剩余 " + VideoCache.formatBytes(remain) + "）  ·  已缓存 " + doneCnt + " 集"
                    + (activeCnt > 0 ? (" · 下载中 " + activeCnt) : ""));
            deviceFreeText.setText("当前设备剩余可用存储：" + VideoCache.formatBytes(freeBytes)
                    + (freeBytes < 1024L * 1024L * 1024L ? "（空间紧张，建议及时清理）" : ""));
            deviceFreeText.setTextColor(freeBytes < 512L * 1024L * 1024L ? Ui.BAD
                    : (freeBytes < 1024L * 1024L * 1024L ? Ui.WARN : Ui.MUTED));
            quotaBar.setProgress(limit > 0 ? (int) Math.min(1000, used * 1000L / limit) : 0);

            List<VideoCache.Entry> all = vc.listAll();
            clearAllBtn.setVisibility(all.isEmpty() ? View.GONE : View.VISIBLE);
            listContainer.removeAllViews();

            if (all.isEmpty()) {
                LinearLayout emptyBox = Ui.column(this);
                emptyBox.setBackground(Ui.rounded(this, Ui.CARD, 0, 0, 12));
                emptyBox.setPadding(Ui.dp(this, 20), Ui.dp(this, 26), Ui.dp(this, 20), Ui.dp(this, 26));
                emptyBox.setGravity(Gravity.CENTER_HORIZONTAL);
                TextView t1 = Ui.label(this, "暂无离线缓存内容", 16, Ui.TEXT);
                t1.setTypeface(null, android.graphics.Typeface.BOLD);
                emptyBox.addView(t1);
                emptyBox.addView(Ui.gap(this, 6));
                TextView t2 = Ui.label(this, "进入任意影片详情页，点击「缓存剧集」查看大小并下载，断网也能离线播放。", 13, Ui.MUTED);
                t2.setGravity(Gravity.CENTER);
                emptyBox.addView(t2);
                listContainer.addView(emptyBox);
                status.setText("离线缓存支持无网络观看");
                return;
            }

            for (VideoCache.Entry e : all) {
                listContainer.addView(offlineEntryCard(e, vc));
            }
            status.setText("点击已缓存条目可直接离线播放 · 长按可删除");
        };
        offlineRefreshHook.run();
    }

    private LinearLayout offlineEntryCard(VideoCache.Entry entry, VideoCache vc) {
        LinearLayout card = Ui.row(this);
        card.setBackground(Ui.focus());
        card.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        Ui.focusable(card, this);
        card.setClickable(true);
        card.setLongClickable(true);

        // 迷你封面（离线优先读本地图缓存 / 莫兰迪首字兜底）
        FrameLayout thumb = new FrameLayout(this);
        Ui.clipRound(thumb, 6);
        Catalog.Item dummy = entry.toCatalogItem();
        LinearLayout ph = Ui.column(this);
        ph.setGravity(Gravity.CENTER);
        TextView g = Ui.label(this, "", 16, 0xE6EDF1F7);
        g.setTypeface(null, android.graphics.Typeface.BOLD);
        ph.addView(g);
        ph.addView(new View(this));
        ph.addView(Ui.label(this, "", 9, 0xA6EDF1F7));
        thumb.addView(ph, new FrameLayout.LayoutParams(-1, -1));
        Ui.bindMorandiPlaceholder(this, thumb, ph, dummy);
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        if (!entry.poster.isEmpty()) Images.load(this, entry.poster, iv);
        card.addView(thumb, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 60)));

        // 中部文字 + 进度
        LinearLayout info = Ui.column(this);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(0, -2, 1);
        iLp.setMargins(Ui.dp(this, 12), 0, Ui.dp(this, 10), 0);

        String titleText = entry.seriesTitle.isEmpty() ? entry.fullTitle
                : (entry.episodeTitle.isEmpty() ? entry.seriesTitle : (entry.seriesTitle + " · " + entry.episodeTitle));
        TextView tvTitle = Ui.label(this, titleText, 15, Ui.TEXT);
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(tvTitle);
        info.addView(Ui.gap(this, 3));

        if (entry.state == VideoCache.STATE_DONE) {
            TextView meta = Ui.label(this, "✓ 已缓存 · " + VideoCache.formatBytes(entry.bytesDownloaded) + " · 离线可播", 12, Ui.ACCENT_LIGHT);
            meta.setSingleLine(true);
            meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.addView(meta);
        } else if (entry.state == VideoCache.STATE_DOWNLOADING) {
            String segInfo = entry.totalSegments > 0 ? ("（" + entry.doneSegments + "/" + entry.totalSegments + "）") : "";
            TextView meta = Ui.label(this, "↓ 正在缓存 " + entry.progressPercent() + "% · " + VideoCache.formatBytes(entry.bytesDownloaded) + segInfo, 12, Ui.WARN);
            meta.setSingleLine(true);
            meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.addView(meta);
            info.addView(Ui.gap(this, 4));
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            pb.setProgress(entry.progressPercent());
            pb.setProgressDrawable(Ui.progressBar(Ui.CHIP, Ui.ACCENT, Ui.ACCENT_LIGHT, Ui.dp(this, 4)));
            info.addView(pb, new LinearLayout.LayoutParams(-1, Ui.dp(this, 4)));
        } else if (entry.state == VideoCache.STATE_QUEUED) {
            info.addView(Ui.label(this, "等待排队缓存中…", 12, Ui.MUTED));
        } else {
            TextView meta = Ui.label(this, "缓存失败：" + entry.error, 12, Ui.BAD);
            meta.setSingleLine(true);
            meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.addView(meta);
        }
        card.addView(info, iLp);

        // 右侧操作按钮
        Runnable playOffline = () -> {
            List<VideoCache.Entry> seriesList = vc.listCompletedForSeries(entry.seriesTitle);
            List<Catalog.Item> playlist = new ArrayList<>();
            int startIdx = 0;
            for (int i = 0; i < seriesList.size(); i++) {
                VideoCache.Entry se = seriesList.get(i);
                playlist.add(se.toCatalogItem());
                if (se.url.equals(entry.url)) startIdx = i;
            }
            if (playlist.isEmpty()) playlist.add(entry.toCatalogItem());
            Playback.open(this, playlist, startIdx);
        };

        Runnable confirmDelete = () -> UiDialog.confirm(this, "删除该离线缓存？",
                titleText + "\n删除后可释放 " + VideoCache.formatBytes(entry.bytesDownloaded) + " 空间。",
                "取消", "删除", () -> {
                    vc.delete(entry.url);
                    Ui.toast(this, "已删除缓存");
                });

        if (entry.state == VideoCache.STATE_DONE) {
            card.setOnClickListener(v -> playOffline.run());
            card.setOnLongClickListener(v -> { confirmDelete.run(); return true; });
            Button delBtn = Ui.outline(this, "删除", confirmDelete);
            delBtn.setMinWidth(Ui.dp(this, 58));
            delBtn.setMinHeight(Ui.dp(this, 34));
            delBtn.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
            card.addView(delBtn, new LinearLayout.LayoutParams(-2, Ui.dp(this, 34)));
        } else if (entry.state == VideoCache.STATE_DOWNLOADING || entry.state == VideoCache.STATE_QUEUED) {
            card.setOnClickListener(v -> {
                vc.cancel(entry.url);
                Ui.toast(this, "已取消缓存");
            });
            Button cancelBtn = Ui.outline(this, "取消", () -> {
                vc.cancel(entry.url);
                Ui.toast(this, "已取消缓存");
            });
            cancelBtn.setMinWidth(Ui.dp(this, 58));
            cancelBtn.setMinHeight(Ui.dp(this, 34));
            cancelBtn.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
            card.addView(cancelBtn, new LinearLayout.LayoutParams(-2, Ui.dp(this, 34)));
        } else {
            card.setOnClickListener(v -> confirmDelete.run());
            Button delBtn = Ui.outline(this, "移除", () -> vc.delete(entry.url));
            delBtn.setMinWidth(Ui.dp(this, 58));
            delBtn.setMinHeight(Ui.dp(this, 34));
            delBtn.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
            card.addView(delBtn, new LinearLayout.LayoutParams(-2, Ui.dp(this, 34)));
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, Ui.dp(this, 8));
        card.setLayoutParams(lp);
        return card;
    }

    // ================= 应用内检查更新与下载安装（GitHub update.json） =================

    private void checkUpdate(boolean manual) {
        if (checkingUpdate) {
            if (manual) Ui.toast(this, "正在检查更新，请稍候…");
            return;
        }
        checkingUpdate = true;
        if (manual) {
            Ui.toast(this, "正在检查 GitHub 最新版本…");
            if (status != null) status.setText("正在检查 GitHub 更新清单…");
        }
        workers.submit(() -> {
            AppUpdater.ReleaseInfo info = null;
            Exception err = null;
            try {
                info = AppUpdater.fetchLatest();
            } catch (Exception e) {
                err = e;
            }
            final AppUpdater.ReleaseInfo found = info;
            final Exception failure = err;
            runOnUiThread(() -> {
                checkingUpdate = false;
                if (isFinishing() || isDestroyed()) return;
                if (found != null) latestRelease = found;
                if (page.equals("my") && found != null && AppUpdater.isNewer(found, BuildConfig.VERSION_CODE)) {
                    restoring = true;
                    try { mine(); } finally { restoring = false; }
                }
                if (!manual) return;
                if (failure != null || found == null) {
                    if (status != null) status.setText("检查更新失败，请稍后重试");
                    UiDialog.message(this, "检查更新失败",
                            "暂时无法连接到 GitHub 更新清单：" + (failure == null ? "未知错误" : error(failure)) + "\n请检查网络后重试。");
                    return;
                }
                if (AppUpdater.isNewer(found, BuildConfig.VERSION_CODE)) {
                    if (status != null) status.setText("发现新版本 v" + found.versionName);
                    showUpdateDialog(found);
                } else {
                    if (status != null) status.setText("当前已是最新版本 v" + BuildConfig.VERSION_NAME);
                    StringBuilder msg = new StringBuilder();
                    msg.append("当前版本：彬tv v").append(BuildConfig.VERSION_NAME)
                            .append("（Build ").append(BuildConfig.VERSION_CODE).append("）\n")
                            .append("云端最新：v").append(found.versionName);
                    if (!found.publishedAt.isEmpty()) msg.append("（").append(found.publishedAt).append("）");
                    UiDialog.message(this, "已是最新版本", msg.toString());
                }
            });
        });
    }

    private void showUpdateDialog(AppUpdater.ReleaseInfo info) {
        LinearLayout box = Ui.column(this);
        String sizeStr = info.sizeBytes > 0
                ? String.format(Locale.US, " · %.2f MB", info.sizeBytes / (1024f * 1024f))
                : "";
        String dateStr = info.publishedAt.isEmpty() ? "" : (" · " + info.publishedAt);
        box.addView(Ui.label(this,
                "v" + BuildConfig.VERSION_NAME + "  →  v" + info.versionName + sizeStr + dateStr,
                14, Ui.ACCENT_LIGHT));
        box.addView(Ui.gap(this, 10));
        if (!info.notes.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < info.notes.size(); i++) {
                if (i > 0) sb.append("\n");
                sb.append("• ").append(info.notes.get(i));
            }
            TextView notesView = Ui.label(this, sb.toString(), 14, Ui.TEXT);
            notesView.setLineSpacing(Ui.dp(this, 4), 1);
            ScrollView sv = Ui.scroll(this, notesView);
            box.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        } else {
            box.addView(Ui.label(this, "包含功能优化与问题修复，建议更新。", 14, Ui.MUTED));
        }
        UiDialog.form(this, "发现新版本 v" + info.versionName, box, "稍后再说", "立即更新", () -> {
            downloadAndInstallUpdate(info);
            return true;
        });
    }

    private void downloadAndInstallUpdate(AppUpdater.ReleaseInfo info) {
        final java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean(false);
        LinearLayout body = Ui.column(this);
        TextView progText = Ui.label(this, "正在连接下载地址…", 14, Ui.TEXT);
        body.addView(progText);
        body.addView(Ui.gap(this, 12));

        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress(0);
        android.graphics.drawable.ClipDrawable clip = new android.graphics.drawable.ClipDrawable(
                new Ui.BarDrawable(Ui.ACCENT, Ui.ACCENT_LIGHT, Ui.dp(this, 6)),
                Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL);
        android.graphics.drawable.LayerDrawable layers = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{new Ui.TrackDrawable(Ui.CHIP, Ui.dp(this, 6)), clip});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        bar.setProgressDrawable(layers);
        body.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 10)));
        body.addView(Ui.gap(this, 8));
        TextView hint = Ui.label(this, "下载完成后将自动校验 SHA-256 并拉起系统安装器", 12, Ui.MUTED);
        body.addView(hint);

        Dialog dlg = UiDialog.custom(this, "正在下载 v" + info.versionName, body, null, null);
        dlg.setCancelable(false);
        dlg.setOnDismissListener(d -> cancelled.set(true));

        workers.submit(() -> {
            try {
                File apk = AppUpdater.downloadApk(this, info, (done, total) -> runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !dlg.isShowing()) return;
                    if (total > 0) {
                        int pct = (int) Math.min(100, done * 100L / total);
                        bar.setProgress((int) Math.min(1000, done * 1000L / total));
                        progText.setText(String.format(Locale.US, "正在下载 %d%%  ·  %.2f MB / %.2f MB",
                                pct, done / (1024f * 1024f), total / (1024f * 1024f)));
                    } else {
                        progText.setText(String.format(Locale.US, "正在下载 %.2f MB…", done / (1024f * 1024f)));
                    }
                }), cancelled);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    dlg.setOnDismissListener(null);
                    if (dlg.isShowing()) dlg.dismiss();
                    if (cancelled.get()) return;
                    pendingInstallApk = apk;
                    Ui.toast(this, "校验通过，正在拉起安装器…");
                    if (AppUpdater.launchInstall(this, apk)) {
                        pendingInstallApk = null;
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    dlg.setOnDismissListener(null);
                    if (dlg.isShowing()) dlg.dismiss();
                    if (cancelled.get()) {
                        Ui.toast(this, "已取消下载更新");
                        return;
                    }
                    UiDialog.message(this, "下载更新失败", error(e));
                });
            }
        });
    }

    private void confirmClearCache() {
        UiDialog.confirm(this, "清理片单与封面缓存？", "仅清理临时缓存数据，你的片源、收藏、观看记录与续播进度均会保留。", "取消", "清理", () -> {
            int keys = store.clearCaches();
            long bytes = Images.clearCache(this);
            String sizeText = bytes >= 1024 * 1024
                    ? String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
                    : (bytes / 1024) + " KB";
            Ui.toast(this, "已清理 " + keys + " 项片单缓存与 " + sizeText + " 封面缓存");
        });
    }

    private void recommendSettings() {
        UiDialog.list(this, "首页片单来源", new String[]{"豆瓣热门（失败时使用片源）", "仅使用已启用的片源"},
                store.object("preferences").optString("discover", "douban").equals("cms") ? 1 : 0, n -> {
                    try {
                        JSONObject preferences = store.object("preferences");
                        preferences.put("discover", n == 0 ? "douban" : "cms");
                        store.putObject("preferences", preferences);
                        for (String type : new String[]{"movie", "tv"})
                            for (String tag : new String[]{"热门", "最新", "经典", "豆瓣高分", "华语", "欧美", "动画", "国产剧", "美剧", "韩剧", "日剧", "综艺", "纪录片"})
                                store.remove(Discover.key(type, tag));
                        Ui.toast(this, "首页片单来源已更新");
                        if ("settings".equals(page)) {
                            restoring = true;
                            try { settings(); } finally { restoring = false; }
                        } else {
                            home();
                        }
                    } catch (Exception e) { Ui.message(this, error(e)); }
                });
    }

    private void privacy() {
        LinearLayout body = Ui.column(this);
        Ui.padding(body, 4);
        body.addView(Ui.label(this, "源配置、收藏、观看记录和搜索历史保存在设备本地。应用不设置账号，不收集遥测，也没有内置广告。搜索、推荐、封面和播放请求会直接发送到你配置的源及推荐服务。\n\n本项目基于 LibreSpark/LibreTV 与 wangshaojie/LibreTV-App，按 AGPL-3.0-or-later 提供源码。", 14, Ui.MUTED));
        UiDialog.custom(this, "隐私与开源", body, null, null);
    }

    // ================= 核心页面切换 =================

    private void reset(String next) {
        saveSnapshot();
        generation++;
        for (Future<?> task : tasks) task.cancel(true);
        tasks.clear();
        page = next;
        content.removeAllViews();
        items.clear();
        shown.clear();
        grouped.clear();
        list = null;
        lastContentFocus = null;
        emptyTitle = null;
        emptyHint = null;
        group = "全部分组";
        mainScroll = null;
        status.setText("");

        String selected;
        if (next.equals("live")) selected = "live";
        else if (next.equals("search")) selected = "search";
        else if (next.equals("offline")) selected = "offline";
        else if (next.equals("settings")) selected = Ui.tv(this) ? "my" : "settings";
        else if (next.equals("catalog:movie")) selected = "movie";
        else if (next.equals("catalog:tv")) selected = "tv";
        else if (next.equals("home")) selected = "home";
        else selected = "my";

        for (Map.Entry<String, Button> nav : navigation.entrySet()) {
            Ui.selectNav(nav.getValue(), nav.getKey().equals(selected));
            nav.getValue().setNextFocusRightId(View.NO_ID);
        }

        // 统一隐藏外部固定 headerView，杜绝任何页面下滑时标题文字「焊死在屏幕上」并穿透内容！
        // TV 端二级页面标题放在各自滚动内容内部随列表自然滚走；手机端统一由顶部不透明 AppBar 承担。
        boolean primary = isPrimary(next);
        if (headerView != null) headerView.setVisibility(View.GONE);
        if (!Ui.tv(this)) {
            if (phoneTopTitle != null) phoneTopTitle.setText(titleFor(next));
            if (phoneMenuBtn != null) {
                int sz = Ui.dp(this, 20);
                NavIcon ic = new NavIcon(primary ? "menu" : "back", sz, Ui.TEXT);
                ic.setBounds(0, 0, sz, sz);
                phoneMenuBtn.setCompoundDrawables(ic, null, null, null);
                phoneMenuBtn.setContentDescription(primary ? "打开导航菜单" : "返回上一页");
            }
            if (phoneSearchBtn != null) phoneSearchBtn.setVisibility("search".equals(next) ? View.GONE : View.VISIBLE);
            for (Map.Entry<String, LinearLayout> entry : phoneDrawerRows.entrySet()) {
                boolean active = entry.getKey().equals(selected);
                entry.getValue().setBackground(active ? Ui.rounded(this, Ui.ACCENT_SOFT, 0, 0, 10) : null);
                NavIcon ic = phoneDrawerIcons.get(entry.getKey());
                if (ic != null) ic.setColor(active ? Ui.ACCENT_LIGHT : Ui.MUTED);
                TextView lbl = phoneDrawerLabels.get(entry.getKey());
                if (lbl != null) {
                    lbl.setTextColor(active ? Ui.ACCENT_LIGHT : Ui.TEXT);
                    lbl.setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                }
            }
        }
        if (!"offline".equals(next)) offlineRefreshHook = null;
        content.post(this::restoreSnapshot);
    }

    private String titleFor(String key) {
        if (key.equals("home")) return "首页推荐";
        if (key.startsWith("catalog:tv")) return "热播剧集";
        if (key.startsWith("catalog:")) return "电影片库";
        if (key.equals("live")) return "电视直播";
        if (key.equals("search")) return "全源搜索";
        if (key.equals("offline")) return "离线缓存";
        if (key.equals("settings")) return "基础设置";
        if (key.equals("my")) return "我的";
        if (key.equals("favorites")) return "我的收藏";
        if (key.equals("history")) return "观看记录";
        if (key.equals("sources")) return "源管理";
        return "彬tv";
    }

    private void createList() {
        ListView rows = new ChannelList(this);
        rows.setDivider(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        rows.setDividerHeight(Ui.dp(this, 8));
        rows.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        rows.setFocusable(true);
        rows.setFocusableInTouchMode(false);
        list = rows;
        list.setAdapter(new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int p) { return shown.get(p); }
            public long getItemId(int p) { return p; }
            public View getView(int p, View old, ViewGroup parent) {
                TextView text = old instanceof TextView ? (TextView) old : Ui.text(MainActivity.this, "", Ui.tv(MainActivity.this) ? 18 : 16);
                Catalog.Item item = shown.get(p);
                String second = item.live ? item.group : item.sourceName;
                JSONObject health = channelHealth.optJSONObject(item.url);
                String badge = health == null ? "" : health.optBoolean("ok") ? "  ·  可连接 " + health.optLong("millis") + " ms" : "  ·  连接异常";
                text.setText((store.favorite(item) ? "★ " : "") + item.title + (second.isEmpty() ? "" : "\n" + second) + badge);
                text.setMinHeight(Ui.dp(MainActivity.this, 64));
                text.setPadding(Ui.dp(MainActivity.this, 16), Ui.dp(MainActivity.this, 10), Ui.dp(MainActivity.this, 16), Ui.dp(MainActivity.this, 10));
                text.setBackground(Ui.focus());
                text.setTextColor(Ui.TEXT);
                return text;
            }
        });
        list.setOnItemClickListener((parent, v, p, id) -> open(shown.get(p)));
        list.setOnItemLongClickListener((parent, v, p, id) -> { itemMenu(shown.get(p)); return true; });
        content.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void refresh() {
        if (list == null) return;
        int position = list.getFirstVisiblePosition(), offset = list.getTop();
        ((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
        if (position > 0) list.post(() -> list.setSelectionFromTop(position, offset));
    }

    private void createGrid() {
        PosterGrid grid = new PosterGrid(this);
        grid.setFocusable(true);
        grid.setFocusableInTouchMode(false);
        int width = (int) (getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density) - (Ui.tv(this) ? 160 : 32);
        int columns = Math.max(3, width / (Ui.tv(this) ? 156 : 112));
        grid.setNumColumns(columns);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        grid.setHorizontalSpacing(Ui.dp(this, 12));
        grid.setVerticalSpacing(Ui.dp(this, 14));
        grid.setClipToPadding(false);
        grid.setClipChildren(false);
        grid.setPadding(Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 18));
        int cardWidth = Math.max(96, (width - (columns - 1) * 12 - 16) / columns);
        grid.setAdapter(new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int p) { return shown.get(p); }
            public long getItemId(int p) { return p; }
            public View getView(int p, View old, ViewGroup parent) {
                Catalog.Item item = shown.get(p);
                View card = old instanceof LinearLayout ? old : Ui.poster(MainActivity.this, item, cardWidth, () -> open(item));
                Ui.rebindPoster(MainActivity.this, card, item, () -> open(item));
                card.setOnClickListener(null);
                card.setClickable(false);
                card.setFocusable(false);
                card.setTag(Integer.valueOf(p));
                card.setSelected(p == grid.getSelectedItemPosition());
                return card;
            }
        });
        grid.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScroll(AbsListView view, int first, int visible, int total) {
                if (visible > 0 && first + visible >= total - 3) maybeLoadMore(total - 1);
            }
            @Override public void onScrollStateChanged(AbsListView view, int state) {}
        });
        grid.setOnItemClickListener((parent, v, p, id) -> { if (p >= 0 && p < shown.size()) open(shown.get(p)); });
        grid.setOnItemLongClickListener((parent, v, p, id) -> { if (p >= 0 && p < shown.size()) itemMenu(shown.get(p)); return true; });
        grid.setOnKeyListener((v, key, event) -> {
            int p = grid.getSelectedItemPosition();
            if (p < 0 || p >= shown.size()) return false;
            if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                int action = event.getAction();
                if (action == KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) {
                        gridPressed = false;
                        gridLongPressed = false;
                        if (gridLongPressTask != null) grid.removeCallbacks(gridLongPressTask);
                        gridLongPressTask = () -> {
                            if (!gridLongPressed) {
                                gridLongPressed = true;
                                int cur = grid.getSelectedItemPosition();
                                if (cur >= 0 && cur < shown.size()) itemMenu(shown.get(cur));
                            }
                        };
                        grid.postDelayed(gridLongPressTask, 500);
                    } else if (event.isLongPress() && !gridLongPressed) {
                        if (gridLongPressTask != null) { grid.removeCallbacks(gridLongPressTask); gridLongPressTask = null; }
                        gridLongPressed = true;
                        int cur = grid.getSelectedItemPosition();
                        if (cur >= 0 && cur < shown.size()) itemMenu(shown.get(cur));
                    }
                    return true;
                }
                if (action == KeyEvent.ACTION_UP) {
                    if (gridLongPressTask != null) { grid.removeCallbacks(gridLongPressTask); gridLongPressTask = null; }
                    if (!event.isCanceled() && !gridPressed && !gridLongPressed) {
                        gridPressed = true;
                        grid.performItemClick(grid.getSelectedView(), p, grid.getAdapter().getItemId(p));
                    }
                    return true;
                }
                return true;
            }
            if (key == KeyEvent.KEYCODE_MENU) {
                if (event.getAction() == KeyEvent.ACTION_UP) itemMenu(shown.get(p));
                return true;
            }
            return false;
        });
        list = grid;
        content.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout empty = Ui.column(this);
        empty.setGravity(Gravity.CENTER);
        Ui.padding(empty, 24);
        emptyTitle = Ui.heading(this, page.equals("favorites") ? "还没有收藏" : page.equals("history") ? "最近观看会显示在这里" : "正在准备片单");
        emptyTitle.setGravity(Gravity.CENTER);
        empty.addView(emptyTitle);
        empty.addView(Ui.gap(this, 10));
        emptyHint = Ui.label(this, "发现喜欢的故事，随时回来继续看", 14, Ui.MUTED);
        emptyHint.setGravity(Gravity.CENTER);
        empty.addView(emptyHint);
        empty.addView(Ui.gap(this, 16));
        if (page.startsWith("catalog")) empty.addView(Ui.soft(this, "重新加载", () -> loadCatalog(false)));
        else empty.addView(Ui.soft(this, "去发现", this::home));
        content.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
        grid.setEmptyView(empty);
    }

    private final class ChannelList extends ListView {
        private int savedSel = 0;
        ChannelList(Context c) { super(c); }
        @Override protected void onFocusChanged(boolean gainFocus, int direction, android.graphics.Rect prev) {
            if (!gainFocus) {
                int cur = getSelectedItemPosition();
                if (cur >= 0) savedSel = cur;
            }
            super.onFocusChanged(gainFocus, direction, prev);
            if (gainFocus && getCount() > 0) {
                int sel = getSelectedItemPosition();
                if (sel < 0 || sel >= getCount()) {
                    int target = Math.max(0, Math.min(savedSel, getCount() - 1));
                    setSelection(target);
                }
                invalidate();
            }
        }
    }

    private final class PosterGrid extends GridView {
        private int savedSel = 0;
        PosterGrid(Context c) { super(c); }
        @Override protected void onFocusChanged(boolean gainFocus, int direction, android.graphics.Rect prev) {
            if (!gainFocus) {
                int cur = getSelectedItemPosition();
                if (cur >= 0) savedSel = cur;
            }
            super.onFocusChanged(gainFocus, direction, prev);
            if (gainFocus && getCount() > 0) {
                int sel = getSelectedItemPosition();
                if (sel < 0 || sel >= getCount()) {
                    int target = Math.max(0, Math.min(savedSel, getCount() - 1));
                    setSelection(target);
                }
                syncSelection();
                invalidate();
                post(() -> {
                    if (isFocused() && getCount() > 0 && getSelectedItemPosition() < 0) {
                        setSelection(Math.max(0, Math.min(savedSel, getCount() - 1)));
                    }
                    syncSelection();
                    invalidate();
                });
            } else {
                syncSelection();
                invalidate();
            }
        }
        @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
            super.dispatchDraw(canvas);
            int cur = getSelectedItemPosition();
            if (cur >= 0) savedSel = cur;
            syncSelection();
        }
    }

    /**
     * 左侧主菜单按右键进入右侧内容区：
     *   1. 优先把焦点精准还原到上次在内容区停留的卡片/列表（避免回到主菜单再按右丢失焦点）；
     *   2. 否则按当前栏目直接交给有效的内容控件（绝不落到空 ScrollView 或无选中项的 GridView 上）。
     */
    private boolean enterContentFromNav() {
        if ("search".equals(page) && searchView != null) {
            if (lastContentFocus != null && isDescendant(lastContentFocus, content)
                    && lastContentFocus.isShown() && lastContentFocus.isFocusable()) {
                if (focusContentTarget(lastContentFocus)) return true;
            }
            searchView.focusInitial();
            return true;
        }
        if (lastContentFocus != null && isDescendant(lastContentFocus, content)
                && lastContentFocus.isShown() && lastContentFocus.isFocusable()) {
            if (focusContentTarget(lastContentFocus)) return true;
        }
        if (list != null && list.isShown() && !shown.isEmpty()) {
            if (focusContentTarget(list)) return true;
        }
        View first = findFirstFocusable(content);
        return first != null && focusContentTarget(first);
    }

    private boolean focusContentTarget(View target) {
        if (target == null || !target.isShown()) return false;
        if (target instanceof AbsListView) {
            AbsListView lv = (AbsListView) target;
            if (lv.getCount() == 0) return false;
            int sel = lv.getSelectedItemPosition();
            if (sel < 0 || sel >= lv.getCount()) {
                lv.setSelection(Math.max(0, lv.getFirstVisiblePosition()));
            }
            boolean ok = lv.requestFocus();
            if (lv instanceof PosterGrid) syncSelection();
            lv.invalidate();
            return ok;
        }
        return target.requestFocus();
    }

    private static View findFirstFocusable(View root) {
        if (root == null || root.getVisibility() != View.VISIBLE) return null;
        if (!(root instanceof ViewGroup) || root instanceof AbsListView) {
            return root.isFocusable() ? root : null;
        }
        if (root.isFocusable() && !(root instanceof ScrollView) && !(root instanceof HorizontalScrollView)) {
            return root;
        }
        ViewGroup g = (ViewGroup) root;
        for (int i = 0; i < g.getChildCount(); i++) {
            View found = findFirstFocusable(g.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    private void syncSelection() {
        if (!(list instanceof PosterGrid)) return;
        PosterGrid grid = (PosterGrid) list;
        int selected = grid.getSelectedItemPosition();
        for (int n = 0; n < grid.getChildCount(); n++) {
            View child = grid.getChildAt(n);
            if (child == null) continue;
            Object tag = child.getTag();
            int position = tag instanceof Integer ? ((Integer) tag).intValue() : -1;
            boolean on = cardSelected(position, selected) && grid.isFocused();
            if (child.isSelected() != on) child.setSelected(on);
        }
        maybeLoadMore(selected);
    }

    static boolean cardSelected(int position, int selected) { return selected >= 0 && position == selected; }
    static boolean shouldLoadMore(boolean catalogPage, int selected, int total) { return catalogPage && selected >= 0 && total > 0 && selected >= total - 3; }
    private void maybeLoadMore(int selected) {
        if (!shouldLoadMore(page.startsWith("catalog"), selected, shown.size())) return;
        loadCatalog(true);
    }
    static boolean shouldFocusGrid(boolean tv, boolean hasItems, boolean gridHasFocus) { return tv && hasItems && !gridHasFocus; }

    private void focusGrid() {
        if (!Ui.tv(this) || !(list instanceof PosterGrid)) return;
        PosterGrid grid = (PosterGrid) list;
        if (shown.isEmpty()) return;
        grid.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            View current = getWindow().getDecorView().findFocus();
            boolean gridHasFocus = current == grid;
            if (grid.getSelectedItemPosition() < 0) grid.setSelection(0);
            if (!shouldFocusGrid(Ui.tv(this), !shown.isEmpty(), gridHasFocus)) return;
            grid.requestFocus();
        });
    }

    private void filter() {
        shown.clear();
        for (Catalog.Item item : items) {
            if ((group.equals("全部分组") || group.equals(item.group))
                    && (!onlyAvailable || channelHealth.optJSONObject(item.url) != null && channelHealth.optJSONObject(item.url).optBoolean("ok"))) {
                shown.add(item);
            }
        }
        refresh();
        status.setText(onlyAvailable && shown.isEmpty() ? "暂无可连接结果，请先测活或切换订阅" : "共 " + shown.size() + " 个频道 · 长按或按菜单键收藏");
    }

    private List<JSONObject> sourcesOf(String type) {
        List<JSONObject> out = new ArrayList<>();
        JSONArray array = store.array("sources");
        for (int n = 0; n < array.length(); n++) {
            JSONObject s = array.optJSONObject(n);
            if (s != null && type.equals(s.optString("type")) && s.optBoolean("enabled", true)) out.add(s);
        }
        return out;
    }

    static String cmsUrl(String base, String action, String key, String value) {
        Uri uri = Uri.parse(base);
        Uri.Builder builder = uri.buildUpon().clearQuery();
        for (String name : uri.getQueryParameterNames())
            if (!Arrays.asList("ac", "wd", "ids", "pg").contains(name))
                for (String v : uri.getQueryParameters(name)) builder.appendQueryParameter(name, v);
        builder.appendQueryParameter("ac", action);
        if (key != null) builder.appendQueryParameter(key, value);
        return builder.build().toString();
    }

    private void saved(String key) {
        pushBack();
        reset(key);
        LinearLayout head = Ui.row(this);
        head.setBackgroundColor(Ui.BG);
        if (Ui.tv(this)) {
            head.setPadding(0, 0, Ui.dp(this, 86), Ui.dp(this, 8));
            head.addView(Ui.icon(this, "back", "返回上一页", this::goBack));
            TextView titleV = Ui.heading(this, key.equals("history") ? "观看记录" : "我的收藏");
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(-2, -2);
            tLp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 14), 0);
            head.addView(titleV, tLp);
        }
        head.addView(Ui.label(this, key.equals("history") ? "长按确定键或按菜单键可单条删除记录" : "长按确定键或按菜单键可移出收藏", 13, Ui.MUTED), new LinearLayout.LayoutParams(0, -2, 1));
        items.addAll(store.items(key));
        if (key.equals("history") && !items.isEmpty()) head.addView(Ui.outline(this, "清空记录", this::confirmClearHistory));
        content.addView(head);
        createGrid();
        shown.addAll(items);
        refresh();
        focusGrid();
        status.setText((key.equals("history") ? "最近观看" : "我的收藏") + " · " + items.size() + " 项");
    }

    private void confirmClearHistory() {
        int count = store.array("history").length();
        if (count == 0) { Ui.toast(this, "没有可清空的观看记录"); return; }
        UiDialog.confirm(this, "清空全部观看记录？", "将删除 " + count + " 条观看记录及对应的续播进度，此操作不可撤销。", "继续浏览", "清空", () -> {
            store.clearHistory();
            reloadHistory();
            Ui.toast(this, "观看记录已清空");
        });
    }

    private void reloadHistory() {
        items.clear();
        shown.clear();
        items.addAll(store.items("history"));
        shown.addAll(items);
        refresh();
        status.setText("最近观看 · " + items.size() + " 项");
    }

    private void confirmDeleteHistory(Catalog.Item item) {
        UiDialog.confirm(this, "删除这条观看记录？", "「" + item.title + "」将从观看记录中移除，此操作不可撤销。", "继续浏览", "删除", () -> {
            store.removeHistory(item.url);
            dropByUrl(items, item.url);
            dropByUrl(shown, item.url);
            refresh();
            status.setText("最近观看 · " + items.size() + " 项");
            Ui.toast(this, "已删除该记录");
        });
    }

    private static void dropByUrl(List<Catalog.Item> list, String url) {
        for (int n = list.size() - 1; n >= 0; n--) if (list.get(n).url.equals(url)) list.remove(n);
    }

    private void open(Catalog.Item item) {
        // 直播频道没有详情/选集页，直接进入播放
        if (item.live) {
            if (!item.url.isEmpty() && page.equals("live")) { play(new ArrayList<>(shown), Math.max(0, shown.indexOf(item))); return; }
            if (!item.url.isEmpty()) { play(Collections.singletonList(item), 0); return; }
        }
        // 点播影片（含首页/最近观看/我的收藏）：只要有片源，统一进入紧凑详情页
        // 首屏默认聚焦「继续观看 · 第N集 MM:SS」，按一次确定即续播，返回也自然留在详情页
        if (!item.source.isEmpty()) {
            List<Catalog.Item> choices = grouped.get(Catalog.titleKey(Catalog.seriesTitle(item)));
            if (item.url.isEmpty()) {
                detail(item, choices, "", "");
            } else {
                Catalog.Item seriesItem = Catalog.Item.from(item.json());
                seriesItem.title = Catalog.seriesTitle(item);
                seriesItem.url = "";
                detail(seriesItem, choices, item.url, Catalog.episodeTitle(item));
            }
            return;
        }
        if (!item.url.isEmpty()) {
            play(Collections.singletonList(item), 0);
            return;
        }
        namedSearch(Catalog.seriesTitle(item));
    }

    private void detail(Catalog.Item item, List<Catalog.Item> choices) {
        detail(item, choices, "", "");
    }

    private void detail(Catalog.Item item, List<Catalog.Item> choices, String hintEpisodeUrl, String hintEpisodeTitle) {
        Intent intent = new Intent(this, DetailActivity.class).putExtra("item", item.json().toString());
        if (hintEpisodeUrl != null && !hintEpisodeUrl.isEmpty()) intent.putExtra("hintEpisodeUrl", hintEpisodeUrl);
        if (hintEpisodeTitle != null && !hintEpisodeTitle.isEmpty()) intent.putExtra("hintEpisodeTitle", hintEpisodeTitle);
        if (choices != null && choices.size() > 1) {
            JSONArray array = new JSONArray();
            for (Catalog.Item choice : choices) array.put(choice.json());
            intent.putExtra("choices", array.toString());
        }
        startActivity(intent);
    }

    private void play(List<Catalog.Item> media, int at) { Playback.open(this, media, at); }

    private void itemMenu(Catalog.Item item) {
        if (item.source.isEmpty() && item.url.isEmpty()) { open(item); return; }
        if (page.equals("history")) {
            UiDialog.list(this, item.title, new String[]{"打开详情", store.favorite(item) ? "取消收藏" : "加入收藏", "删除此记录"}, -1, n -> {
                if (n == 0) open(item);
                else if (n == 1) { store.toggleFavorite(item); Ui.toast(this, "收藏已更新"); refresh(); }
                else confirmDeleteHistory(item);
            });
            return;
        }
        if (page.equals("favorites")) {
            UiDialog.list(this, item.title, new String[]{"打开详情", "移出我的收藏"}, -1, n -> {
                if (n == 0) open(item);
                else UiDialog.confirm(this, "移出我的收藏？", "将把「" + item.title + "」从我的收藏中移除。", "保留", "移出", () -> {
                    store.toggleFavorite(item);
                    Ui.toast(this, "已移出我的收藏");
                    restoring = true;
                    try { saved("favorites"); } finally { restoring = false; }
                });
            });
            return;
        }
        UiDialog.list(this, item.title, new String[]{"打开", store.favorite(item) ? "取消收藏" : "加入收藏"}, -1, n -> {
            if (n == 0) open(item);
            else {
                store.toggleFavorite(item);
                Ui.toast(this, "收藏已更新");
                if (page.equals("favorites")) saved("favorites");
                else refresh();
            }
        });
    }

    @Override public boolean onKeyDown(int key, KeyEvent e) {
        if (key == KeyEvent.KEYCODE_MENU && list != null && list.getSelectedItemPosition() >= 0 && list.getSelectedItemPosition() < shown.size()) {
            itemMenu(shown.get(list.getSelectedItemPosition()));
            return true;
        }
        return super.onKeyDown(key, e);
    }

    // ================= 源管理与配置导入导出 =================

    private void syncOfficialSources(boolean manual) {
        if (!manual) return; // 默认已预置实测精选源，不静默混入不可用源；手动点击「官方清单」才同步
        Ui.toast(this, "正在获取官方源…");
        tasks.add(workers.submit(() -> {
            String failure = ""; int added = 0, updated = 0, total = 0;
            try {
                List<JSONObject> incoming = OfficialSources.parse(OfficialSources.fetch());
                JSONArray local = store.array("sources");
                OfficialSources.Result result = OfficialSources.merge(local, incoming, OfficialSources.readDismissed(store));
                store.put("sources", local);
                OfficialSources.markSynced(store, System.currentTimeMillis());
                added = result.added; updated = result.updated; total = result.total;
            } catch (Exception e) { failure = error(e); }
            final String issue = failure; final int fresh = added, changed = updated, count = total;
            runOnUiThread(() -> {
                if (issue != null && !issue.isEmpty()) {
                    Ui.message(this, "获取官方源失败：" + issue + "\n本地已配置的源不受影响。");
                    return;
                }
                Ui.message(this, count + " 个源可用" + (fresh > 0 ? "，新增 " + fresh + " 个" : "") + (changed > 0 ? "，更新 " + changed + " 个" : ""));
                if (page.equals("sources")) {
                    restoring = true;
                    try { sources(); } finally { restoring = false; }
                }
            });
        }));
    }

    private void sources() {
        pushBack();
        reset("sources");
        boolean tv = Ui.tv(this);
        JSONArray array = store.array("sources");
        JSONObject health = store.object("source-health");

        int vodTotal = 0, liveTotal = 0, enabledTotal = 0;
        for (int i = 0; i < array.length(); i++) {
            JSONObject s = array.optJSONObject(i);
            if (s == null) continue;
            if ("live".equals(s.optString("type"))) liveTotal++; else vodTotal++;
            if (s.optBoolean("enabled", true)) enabledTotal++;
        }

        // 顶部单行紧凑工具栏：左筛选胶囊（全部 / 点播 / 直播）+ 右操作按钮
        LinearLayout topBar = Ui.row(this);
        LinearLayout filters = Ui.row(this);
        String[][] filterDefs = {
                {"all", "全部 " + array.length()},
                {"vod", "点播 " + vodTotal},
                {"live", "直播 " + liveTotal}
        };
        for (String[] f : filterDefs) {
            final String key = f[0];
            filters.addView(Ui.chipOutline(this, f[1], key.equals(sourceFilter), () -> {
                sourceFilter = key;
                lastSourceIndex = -1;
                restoring = true;
                try { sources(); } finally { restoring = false; }
            }));
        }

        LinearLayout tools = Ui.row(this);
        tools.addView(Ui.soft(this, "全部测活", () -> ProbeActivity.launch(this, "sources")));
        tools.addView(Ui.soft(this, "添加源", () -> editSource(-1)));
        tools.addView(Ui.soft(this, "导入导出", this::transfer));
        tools.addView(Ui.soft(this, "官方清单", () -> syncOfficialSources(true)));

        // BT 风格 2 列紧凑大屏网格（标题与筛选工具栏放入滚动容器内，下滑自然滚走不焊死屏幕）
        LinearLayout body = Ui.column(this);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 12));
        mainScroll = Ui.scroll(this, body);
        content.addView(mainScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        if (tv) {
            body.addView(tvSubHeader("源管理"));
            topBar.addView(filters, new LinearLayout.LayoutParams(0, -2, 1));
            topBar.addView(tools);
            body.addView(topBar);
        } else {
            HorizontalScrollView fScroll = Ui.hScroll(this, filters);
            HorizontalScrollView tScroll = Ui.hScroll(this, tools);
            body.addView(fScroll);
            body.addView(tScroll);
        }
        body.addView(Ui.gap(this, 8));

        // 筛选出当前标签下可见的片源索引
        List<Integer> visibleIndices = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject s = array.optJSONObject(i);
            if (s == null) continue;
            boolean isLive = "live".equals(s.optString("type"));
            if ("vod".equals(sourceFilter) && isLive) continue;
            if ("live".equals(sourceFilter) && !isLive) continue;
            visibleIndices.add(i);
        }

        if (visibleIndices.isEmpty()) {
            LinearLayout empty = Ui.column(this);
            empty.setGravity(Gravity.CENTER);
            Ui.padding(empty, 36);
            empty.addView(Ui.label(this, "当前分类下还没有片源", 15, Ui.MUTED));
            empty.addView(Ui.gap(this, 12));
            empty.addView(Ui.soft(this, "添加源", () -> editSource(-1)));
            body.addView(empty);
        } else {
            int cols = tv ? 2 : 1;
            LinearLayout gridRow = null;
            final View[] focusTarget = {null};
            final View[] firstCard = {null};

            for (int n = 0; n < visibleIndices.size(); n++) {
                if (n % cols == 0) {
                    gridRow = Ui.row(this);
                    gridRow.setClipChildren(false);
                    gridRow.setClipToPadding(false);
                    LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
                    rowLp.setMargins(0, 0, 0, Ui.dp(this, 8));
                    body.addView(gridRow, rowLp);
                }
                final int at = visibleIndices.get(n);
                JSONObject source = array.optJSONObject(at);
                String name = source.optString("name", "未命名源");
                String url = source.optString("url");
                boolean isLive = "live".equals(source.optString("type"));
                boolean enabled = source.optBoolean("enabled", true);
                JSONObject result = health.optJSONObject(url);

                String stateText;
                int dotColor, stateColor;
                if (!enabled) {
                    stateText = "已停用";
                    dotColor = Ui.FAINT;
                    stateColor = Ui.FAINT;
                } else if (result == null) {
                    stateText = "已启用";
                    dotColor = Ui.ACCENT;
                    stateColor = Ui.MUTED;
                } else if (result.optBoolean("ok")) {
                    stateText = result.optLong("millis") + " ms";
                    dotColor = Ui.ACCENT;
                    stateColor = Ui.ACCENT_LIGHT;
                } else {
                    stateText = "异常";
                    dotColor = Ui.BAD;
                    stateColor = Ui.BAD;
                }

                LinearLayout card = Ui.sourceCard(this, name, url, isLive, enabled,
                        stateText, dotColor, stateColor, "src:" + at,
                        () -> { lastSourceIndex = at; sourceOptions(at); },
                        () -> toggleSourceEnabled(at));

                if (firstCard[0] == null) firstCard[0] = card;
                if (at == lastSourceIndex) focusTarget[0] = card;

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, tv ? 68 : 66), 1);
                int rightMargin = (n % cols == cols - 1) ? 0 : Ui.dp(this, 10);
                lp.setMargins(0, 0, rightMargin, 0);
                gridRow.addView(card, lp);
            }
            if (gridRow != null && visibleIndices.size() % cols != 0) {
                for (int k = visibleIndices.size() % cols; k < cols; k++) {
                    LinearLayout.LayoutParams padLp = new LinearLayout.LayoutParams(0, 1, 1);
                    padLp.setMargins(0, 0, k == cols - 1 ? 0 : Ui.dp(this, 10), 0);
                    gridRow.addView(new View(this), padLp);
                }
            }
            if (tv) {
                final View target = focusTarget[0] != null ? focusTarget[0] : firstCard[0];
                if (target != null) content.post(() -> { if (!isFinishing() && !isDestroyed()) target.requestFocus(); });
            }
        }
        status.setText("共 " + array.length() + " 个源（已启用 " + enabledTotal + " 个）· 确定键管理 · 菜单/长按快速启停");
    }

    private void toggleSourceEnabled(int at) {
        JSONArray array = store.array("sources");
        JSONObject source = array.optJSONObject(at);
        if (source == null) return;
        try {
            boolean next = !source.optBoolean("enabled", true);
            source.put("enabled", next);
            store.put("sources", array);
            lastSourceIndex = at;
            Ui.toast(this, (next ? "已启用「" : "已停用「") + source.optString("name") + "」");
            restoring = true;
            try { sources(); } finally { restoring = false; }
        } catch (Exception ignored) {}
    }

    private void sourceOptions(int at) {
        JSONObject source = store.array("sources").optJSONObject(at);
        if (source == null) return;
        boolean enabled = source.optBoolean("enabled", true);
        String kind = "live".equals(source.optString("type")) ? "直播源" : "点播源";
        String[] actions = {enabled ? "停用此源" : "启用此源", "测试可用性", "编辑源信息", "删除此源"};
        UiDialog.list(this, source.optString("name") + " · " + kind, actions, -1, n -> {
            if (n == 0) toggleSourceEnabled(at);
            else if (n == 1) testSource(source);
            else if (n == 2) editSource(at);
            else UiDialog.confirm(this, "删除这个源？", "删除后该源不再参与搜索与直播，可以随时重新添加。", "取消", "删除", () -> {
                JSONArray a = store.array("sources"), next = new JSONArray();
                for (int k = 0; k < a.length(); k++) if (k != at) next.put(a.optJSONObject(k));
                store.put("sources", next);
                if (source.optBoolean("official", false)) OfficialSources.dismiss(store, source.optString("type"), source.optString("url"));
                lastSourceIndex = Math.max(0, Math.min(at, next.length() - 1));
                restoring = true;
                try { sources(); } finally { restoring = false; }
            });
        });
    }

    private void editSource(int at) {
        JSONArray array = store.array("sources");
        JSONObject old = at >= 0 ? array.optJSONObject(at) : null;
        LinearLayout fields = Ui.column(this);
        int p = Ui.dp(this, 12);
        fields.setPadding(p, p, p, p);
        EditText name = Ui.input(this, "源名称"), url = Ui.input(this, "https://…（M3U 列表或 CMS API）");
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        final int[] typeIndex = {0};
        final LinearLayout typeRow = Ui.row(this);
        Button live = Ui.chipOutline(this, "直播 M3U / M3U8", true, () -> { typeIndex[0] = 0; markChip(typeRow, 0); });
        Button vod = Ui.chipOutline(this, "点播 Apple CMS JSON", false, () -> { typeIndex[0] = 1; markChip(typeRow, 1); });
        typeRow.addView(live);
        typeRow.addView(vod);
        fields.addView(Ui.label(this, "类型", 13, Ui.MUTED));
        fields.addView(Ui.gap(this, 8));
        fields.addView(typeRow);
        fields.addView(Ui.gap(this, 12));
        fields.addView(name);
        fields.addView(Ui.gap(this, 10));
        fields.addView(url);
        if (old != null) {
            name.setText(old.optString("name"));
            url.setText(old.optString("url"));
            if (old.optString("type").equals("vod")) { typeIndex[0] = 1; markChip(typeRow, 1); }
        }
        UiDialog.form(this, at < 0 ? "添加源" : "编辑源", fields, "取消", "保存", () -> {
            String address = Catalog.httpUrl(url.getText().toString(), null);
            if (address == null) { url.setError("请输入有效的 HTTP/HTTPS 地址"); return false; }
            try {
                JSONObject item = new JSONObject()
                        .put("name", name.getText().toString().trim().isEmpty() ? "自定义源" : name.getText().toString().trim())
                        .put("url", address)
                        .put("type", typeIndex[0] == 0 ? "live" : "vod")
                        .put("enabled", old == null || old.optBoolean("enabled", true));
                if (at >= 0) { array.put(at, item); lastSourceIndex = at; }
                else { array.put(item); lastSourceIndex = array.length() - 1; }
                store.put("sources", array);
                restoring = true;
                try { sources(); } finally { restoring = false; }
                return true;
            } catch (Exception e) { Ui.message(this, error(e)); return false; }
        });
    }

    private void testSource(JSONObject source) {
        Ui.toast(this, "正在检测…");
        int token = generation;
        tasks.add(workers.submit(() -> {
            Probe.Session session = new Probe.Session();
            Catalog.Item item = new Catalog.Item();
            item.title = source.optString("name");
            item.source = source.optString("url");
            item.live = source.optString("type").equals("live");
            item.url = item.live ? item.source : cmsUrl(item.source, "videolist", null, null);
            Probe.Result result = session.check(item, true);
            session.cancel();
            runOnUiThread(() -> {
                JSONObject health = store.object("source-health");
                try { health.put(item.source, result.json()); store.putObject("source-health", health); } catch (Exception ignored) {}
                if (!current(token)) return;
                if (page.equals("sources")) {
                    restoring = true;
                    try { sources(); } finally { restoring = false; }
                }
                Ui.message(this, result.ok ? "可连接 · " + result.count + " 项 · " + result.millis + " ms" : "检测失败：" + result.error);
            });
        }));
    }

    private void transfer() {
        UiDialog.list(this, "源配置迁移", new String[]{"导入 JSON 文件", "导出配置、收藏和记录"}, -1, n -> {
            Intent intent = n == 0
                    ? new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                    : new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "LibreTV-App-settings.json");
            startActivityForResult(intent, n == 0 ? 21 : 22);
        });
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        try {
            if (request == 22) {
                JSONObject json = new JSONObject()
                        .put("version", 1)
                        .put("sources", store.array("sources"))
                        .put("favorites", store.array("favorites"))
                        .put("history", store.array("history"))
                        .put("positions", store.exportPositions())
                        .put("preferences", store.object("preferences"));
                try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
                    out.write(json.toString(2).getBytes("UTF-8"));
                }
                Ui.toast(this, "已导出配置");
            } else if (request == 21) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = getContentResolver().openInputStream(data.getData())) {
                    byte[] b = new byte[4096]; int n;
                    while ((n = in.read(b)) != -1) {
                        if (out.size() + n > 2 * 1024 * 1024) throw new IOException("配置超过 2 MB");
                        out.write(b, 0, n);
                    }
                }
                JSONObject j = new JSONObject(out.toString("UTF-8"));
                JSONArray imported = new JSONArray();
                appendSources(imported, j.optJSONArray("sources"), "vod");
                appendSources(imported, j.optJSONArray("liveSources"), "live");
                JSONObject settings = j.optJSONObject("settings");
                JSONObject desktop = j.optJSONObject("data");
                if (desktop != null && desktop.optString("libretv-settings").length() > 0) {
                    JSONObject wrapped = new JSONObject(desktop.optString("libretv-settings"));
                    settings = wrapped.optJSONObject("state");
                }
                if (settings != null) {
                    appendSources(imported, settings.optJSONArray("customAPIs"), "vod");
                    appendSources(imported, settings.optJSONArray("liveSubscriptions"), "live");
                }
                if (imported.length() == 0) throw new IOException("配置中没有有效的源");
                UiDialog.confirm(this, "导入 " + imported.length() + " 个源？", "将替换当前源配置，本地收藏与记录不受影响。", "取消", "导入", () -> {
                    store.put("sources", imported);
                    if (j.optJSONArray("favorites") != null) store.put("favorites", j.optJSONArray("favorites"));
                    if (j.optJSONArray("history") != null) store.put("history", j.optJSONArray("history"));
                    store.importPositions(j.optJSONObject("positions"));
                    if (j.optJSONObject("preferences") != null) store.putObject("preferences", j.optJSONObject("preferences"));
                    sources();
                });
            }
        } catch (Exception e) { Ui.message(this, "操作失败：" + error(e)); }
    }

    private void appendSources(JSONArray out, JSONArray sources, String fallback) throws JSONException {
        if (sources == null) return;
        for (int n = 0; n < sources.length(); n++) {
            JSONObject s = sources.optJSONObject(n);
            if (s == null || Catalog.httpUrl(s.optString("url"), null) == null) continue;
            String type = s.optString("type", fallback);
            out.put(new JSONObject()
                    .put("name", s.optString("name", "导入的源"))
                    .put("url", s.optString("url"))
                    .put("type", type.equals("live") ? "live" : "vod")
                    .put("enabled", s.optBoolean("enabled", true)));
        }
    }

    private void about() {
        LinearLayout body = Ui.column(this);
        body.addView(Ui.label(this,
                "彬tv v" + BuildConfig.VERSION_NAME + "（Build " + BuildConfig.VERSION_CODE + "）\n"
                        + "面向 Android TV 原生体验的免费在线视频聚合搜索与观看平台\n\n"
                        + "隐私与本地存储：\n"
                        + "• 源配置、收藏、观看记录、续播进度与离线缓存全部保存在设备本地\n"
                        + "• 无账号、无广告、无遥测\n"
                        + "• 界面模式切换与离线缓存开关请前往「我的 → 设置」调整\n\n"
                        + "开源许可：\n"
                        + "基于 LibreSpark/LibreTV 与 wangshaojie/LibreTV-App 衍生开发，遵循 AGPL-3.0-or-later 协议。",
                14, Ui.MUTED));
        UiDialog.custom(this, "关于 彬tv 与开源许可", body, null, null);
    }

    private void pickUiMode() {
        final String[] keys = {"auto", "tv", "phone"};
        final String[] labels = {
                "自动检测（默认 · 按系统识别）",
                "强制 TV 大屏模式（适配手机魔改固件盒子）",
                "强制手机触控模式"
        };
        String cur = Ui.uiMode(this);
        int checked = "tv".equals(cur) ? 1 : ("phone".equals(cur) ? 2 : 0);
        UiDialog.list(this, "选择界面模式", labels, checked, idx -> {
            String next = keys[idx];
            if (next.equals(cur)) return;
            Ui.setUiMode(this, next);
            Ui.toast(this, "已切换为" + ("tv".equals(next) ? "强制 TV 模式" : ("phone".equals(next) ? "强制手机模式" : "自动检测")) + "，正在重新加载…");
            Intent restart = new Intent(this, MainActivity.class);
            restart.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(restart);
            finish();
        });
    }

    private String error(Exception e) { return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }

    @Override protected void onResume() {
        super.onResume();
        if (store == null) return;
        // 授权「安装未知应用」后返回时，自动继续拉起刚才下载好的更新包
        if (pendingInstallApk != null && pendingInstallApk.exists()
                && (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls())) {
            File apk = pendingInstallApk;
            pendingInstallApk = null;
            AppUpdater.launchInstall(this, apk);
        }
        channelHealth = store.object("channel-health");
        syncCacheMenuVisibility();
        // 注意：搜索页绝不在 onResume 重建，防止从详情页回来丢掉搜索词与结果！
        if (page.equals("favorites") || page.equals("history")) {
            restoring = true;
            try { saved(page); } finally { restoring = false; }
        } else if (page.equals("sources")) {
            restoring = true;
            try { sources(); } finally { restoring = false; }
        } else if (page.equals("my")) {
            restoring = true;
            try { mine(); } finally { restoring = false; }
        } else if (page.equals("settings")) {
            restoring = true;
            try { settings(); } finally { restoring = false; }
        } else if (page.equals("offline")) {
            if (offlineRefreshHook != null) offlineRefreshHook.run();
        } else if (page.equals("live")) filter();
        else if (page.equals("home")) {
            int f = store.array("favorites").length(), h = store.array("history").length();
            if (f != homeFavCount || h != homeHistCount) home();
        }
    }

    private void restorePage(Bundle saved) {
        if (saved == null) { home(); return; }
        String next = saved.getString("page", "home");
        String term = saved.getString("query", "");
        if (next.equals("search") || next.equals("vod")) {
            search();
            if (!term.isEmpty() && searchView != null) searchView.searchNamed(term);
        } else if (next.equals("live")) {
            restoreLiveIndex = saved.getInt("liveSource", 0);
            restoreGroup = saved.getString("group", "");
            live();
        } else if (next.equals("sources")) sources();
        else if (next.equals("offline")) offlineCache();
        else if (next.equals("settings")) settings();
        else if (next.equals("my")) mine();
        else if (next.equals("history") || next.equals("favorites")) saved(next);
        else if (next.startsWith("catalog")) browsePrimary(
                saved.getString("catalogType", "movie"),
                saved.getString("catalogGenre", "全部"),
                saved.getString("catalogRegion", "全部"),
                saved.getString("catalogSort", "U"),
                saved.getFloat("catalogMinRate", 0f));
        else home();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("page", page);
        out.putString("query", searchView == null ? "" : searchView.currentTerm());
        out.putString("group", group);
        out.putInt("liveSource", liveSourceIndex);
        out.putString("catalogType", catalogType);
        out.putString("catalogGenre", catalogGenre);
        out.putString("catalogRegion", catalogRegion);
        out.putString("catalogSort", catalogSort);
        out.putFloat("catalogMinRate", catalogMinRate);
        super.onSaveInstanceState(out);
    }

    @Override public void onBackPressed() {
        if (phoneDrawerOpen) {
            closePhoneDrawer();
            return;
        }
        // 1. 二级页面（我的收藏 / 观看记录 / 源管理 / 基础设置）：优先弹出真实来源页，保底回到「我的」，绝不越级退回首页
        if (!isPrimary(page)) {
            goBack();
            return;
        }
        // 2. 一级页面且焦点在右侧内容区（如「我的」磁贴、海报墙、直播列表）：
        //    按一次返回先将焦点柔和收回左侧当前栏目导航，避免直接大跨度退回首页或退出
        if (Ui.tv(this)) {
            View cur = getCurrentFocus();
            if (cur != null && isDescendant(cur, content)) {
                String navKey = page.equals("catalog:movie") ? "movie" : page.equals("catalog:tv") ? "tv" : page;
                Button navBtn = navigation.get(navKey);
                if (navBtn != null && navBtn.requestFocus()) return;
            }
        }
        if (!backStack.isEmpty()) { String target = backStack.pop(); goTo(target); return; }
        if (!page.equals("home")) { goTo("home"); return; }
        UiDialog.confirm(this, "退出 彬tv？", "退出后将停止记录播放进度，正在播放的内容会中断。", "继续浏览", "退出应用", this::finish, false);
    }

    @Override protected void onDestroy() {
        offlineRefreshHook = null;
        VideoCache.get(this).removeListener(cacheListener);
        clockHandler.removeCallbacks(clockTick);
        if (searchView != null) searchView.release();
        generation++;
        workers.shutdownNow();
        super.onDestroy();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus || !Ui.tv(this) || focusInitialized) return;
        focusInitialized = true;
        getWindow().getDecorView().postDelayed(() -> {
            Button home = navigation.get("home");
            if (home != null && getCurrentFocus() == null) home.requestFocus();
        }, 180);
    }
}

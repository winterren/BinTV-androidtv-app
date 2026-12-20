package com.wangshaojie.libretv;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 独立 TV 搜索工作台（参考 BT / 主流大屏影院搜索交互）：
 *
 *   左栏：常驻 26 键全键盘 / T9 九宫格虚拟键盘（永不因右侧刷新而重建或清空输入），
 *         支持拼音首字母输入（如 KB -> 狂飙）与系统输入法兜底。
 *   右栏：实时影视首字母联想 + 最近搜索 / 大家都在搜 + 全源聚合海报结果网格。
 *
 * 焦点铁律：
 *   1. 打字与联想刷新绝不抢走左侧键盘焦点。
 *   2. 仅当用户主动点击搜索或点选联想词、且第一批影片到达时，才将焦点交到第一张结果卡一次。
 */
@androidx.media3.common.util.UnstableApi
final class TvSearchView extends LinearLayout {
    interface Callbacks {
        List<JSONObject> vodSources();
        void openResult(Catalog.Item item, List<Catalog.Item> choices);
        void openItemMenu(Catalog.Item item);
        void onStatus(String message);
    }

    private static final String[] KEYS_26 = {
        "A","B","C","D","E","F",
        "G","H","I","J","K","L",
        "M","N","O","P","Q","R",
        "S","T","U","V","W","X",
        "Y","Z","0","1","2","3",
        "4","5","6","7","8","9"
    };

    private static final String[][] T9_GROUPS = {
        {"1", ""},
        {"2", "ABC"},
        {"3", "DEF"},
        {"4", "GHI"},
        {"5", "JKL"},
        {"6", "MNO"},
        {"7", "PQRS"},
        {"8", "TUV"},
        {"9", "WXYZ"},
        {"0", ""},
        {"空格", ""},
        {"⌫", ""}
    };

    private final Activity activity;
    private final Store store;
    private final Callbacks callbacks;
    private final ExecutorService suggestPool = Executors.newSingleThreadExecutor();
    private final ExecutorService searchPool = Executors.newFixedThreadPool(6);
    private final Handler ui = new Handler(Looper.getMainLooper());

    private String inputText = "";
    private boolean t9Mode = false;
    private boolean hasSearched = false;
    private boolean pendingFocusResults = false;
    private boolean gridPressed = false;
    private int suggestToken = 0;
    private int searchToken = 0;
    private Future<?> suggestTask;
    private final List<Future<?>> searchTasks = new ArrayList<>();
    private Runnable pendingSuggestRunnable;

    private TextView inputDisplay;
    private Button mode26Btn, modeT9Btn;
    private LinearLayout t9PickerRow;
    private LinearLayout keyboardContainer;
    private View lastT9Key;

    private LinearLayout suggestHeaderBox;
    private LinearLayout suggestBox;
    private LinearLayout idleBox;
    private LinearLayout resultsBox;
    private TextView resultsSummary;
    private ResultGrid grid;
    private BaseAdapter gridAdapter;
    private View firstKeyView;

    private final List<Catalog.Item> shown = new ArrayList<>();
    private final Map<String, List<Catalog.Item>> grouped = new LinkedHashMap<>();
    private final List<TvSearchHelper.Suggestion> suggestions = new ArrayList<>();

    TvSearchView(Activity activity, Store store, Callbacks callbacks) {
        super(activity);
        this.activity = activity;
        this.store = store;
        this.callbacks = callbacks;
        boolean tv = Ui.tv(activity);
        setOrientation(tv ? HORIZONTAL : VERTICAL);
        setLayoutParams(new LinearLayout.LayoutParams(-1, -1));
        if (tv) buildTvLayout();
        else buildPhoneLayout();
        renderIdle();
    }

    /** 外部跳入指定片名搜索（例如从首页推荐海报点进来找片源） */
    void searchNamed(String term) {
        if (term == null) return;
        String clean = term.trim();
        if (clean.isEmpty()) return;
        inputText = clean;
        updateInputDisplay();
        suggestions.clear();
        renderSuggestions();
        triggerSearch(clean);
    }

    void focusInitial() {
        post(() -> {
            if (hasSearched && !shown.isEmpty() && grid != null) {
                if (grid.getSelectedItemPosition() < 0) grid.setSelection(0);
                grid.requestFocus();
            } else if (firstKeyView != null) {
                firstKeyView.requestFocus();
            }
        });
    }

    String currentTerm() { return inputText; }

    void release() {
        if (pendingSuggestRunnable != null) ui.removeCallbacks(pendingSuggestRunnable);
        if (suggestTask != null) suggestTask.cancel(true);
        for (Future<?> f : searchTasks) f.cancel(true);
        searchTasks.clear();
        suggestPool.shutdownNow();
        searchPool.shutdownNow();
    }

    // ================= TV 左右分栏布局 =================

    private void buildTvLayout() {
        // ---- 左栏：常驻虚拟键盘工作区 ----
        LinearLayout left = Ui.column(activity);
        left.setBackground(Ui.rounded(activity, Ui.SURFACE, Ui.LINE, 1, 14));
        int p = Ui.dp(activity, 14);
        left.setPadding(p, p, p, p);

        // 顶部输入显示盒（极简纯粹，不再多放一个系统键盘按钮）
        LinearLayout inputBox = Ui.row(activity);
        inputBox.setBackground(Ui.rounded(activity, Ui.BG, Ui.LINE, 1, 10));
        inputBox.setPadding(Ui.dp(activity, 14), Ui.dp(activity, 12), Ui.dp(activity, 14), Ui.dp(activity, 12));
        inputDisplay = Ui.label(activity, "", 18, Ui.TEXT);
        inputDisplay.setTypeface(null, Typeface.BOLD);
        inputDisplay.setSingleLine(true);
        inputDisplay.setEllipsize(TextUtils.TruncateAt.START);
        inputBox.addView(inputDisplay, new LinearLayout.LayoutParams(0, -2, 1));
        left.addView(inputBox, new LinearLayout.LayoutParams(-1, -2));
        left.addView(Ui.gap(activity, 10));

        // 键盘模式切换 + 退格 / 清空
        LinearLayout toolbar = Ui.row(activity);
        mode26Btn = makeToolKey("26键", !t9Mode, () -> switchKeyboardMode(false));
        modeT9Btn = makeToolKey("九宫格", t9Mode, () -> switchKeyboardMode(true));
        Button backBtn = makeToolKey("退格", false, this::backspace);
        Button clearBtn = makeToolKey("清空", false, this::clearInput);
        toolbar.addView(mode26Btn, toolLp(1f));
        toolbar.addView(modeT9Btn, toolLp(1f));
        toolbar.addView(backBtn, toolLp(0.95f));
        toolbar.addView(clearBtn, toolLp(0.95f));
        left.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        left.addView(Ui.gap(activity, 8));

        // T9 弹出选字条（默认隐藏）
        t9PickerRow = Ui.row(activity);
        t9PickerRow.setGravity(Gravity.CENTER);
        t9PickerRow.setBackground(Ui.rounded(activity, Ui.ACCENT_SOFT, Ui.ACCENT, 1, 10));
        t9PickerRow.setPadding(Ui.dp(activity, 6), Ui.dp(activity, 4), Ui.dp(activity, 6), Ui.dp(activity, 4));
        t9PickerRow.setVisibility(GONE);
        left.addView(t9PickerRow, new LinearLayout.LayoutParams(-1, Ui.dp(activity, 46)));
        left.addView(Ui.gap(activity, 6));

        // 键盘网格容器
        keyboardContainer = Ui.column(activity);
        left.addView(keyboardContainer, new LinearLayout.LayoutParams(-1, 0, 1));
        rebuildKeyboard();

        left.addView(Ui.gap(activity, 8));
        Button go = Ui.primary(activity, "搜索影片", () -> triggerSearch(inputText));
        go.setTextSize(15);
        LinearLayout.LayoutParams goLp = new LinearLayout.LayoutParams(-1, Ui.dp(activity, 44));
        left.addView(go, goLp);

        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(Ui.dp(activity, 326), -1);
        leftLp.setMargins(0, 0, Ui.dp(activity, 18), 0);
        addView(left, leftLp);

        // ---- 右栏：智能联想 + 历史热搜 / 搜索结果 ----
        LinearLayout right = Ui.column(activity);
        right.setClipChildren(false);
        right.setClipToPadding(false);
        buildRightPanel(right, true);
        addView(right, new LinearLayout.LayoutParams(0, -1, 1));
        updateInputDisplay();
    }

    // ================= 手机端布局 =================

    private void buildPhoneLayout() {
        EditText phoneInput = Ui.input(activity, "输入片名或首字母（如 KB）");
        phoneInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        phoneInput.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                inputText = s.toString();
                scheduleSuggest();
            }
        });
        addView(Ui.searchField(activity, "输入片名或首字母", phoneInput, () -> triggerSearch(phoneInput.getText().toString())));
        addView(Ui.gap(activity, 10));
        LinearLayout right = Ui.column(activity);
        buildRightPanel(right, false);
        addView(right, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private void buildRightPanel(LinearLayout right, boolean tv) {
        // 实时联想词区
        suggestHeaderBox = Ui.column(activity);
        suggestHeaderBox.setVisibility(GONE);
        TextView sh = Ui.label(activity, "首字母 / 影视联想 · 按右键直达搜索", 12, Ui.ACCENT_LIGHT);
        sh.setTypeface(null, Typeface.BOLD);
        suggestHeaderBox.addView(sh);
        suggestHeaderBox.addView(Ui.gap(activity, 6));
        suggestBox = Ui.column(activity);
        suggestHeaderBox.addView(suggestBox);
        suggestHeaderBox.addView(Ui.gap(activity, 10));
        right.addView(suggestHeaderBox);

        // 未搜索时的历史 + 大家都在搜
        idleBox = Ui.column(activity);
        ScrollView idleScroll = Ui.scroll(activity, idleBox);
        idleScroll.setTag("idleScroll");
        right.addView(idleScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        // 搜索结果区
        resultsBox = Ui.column(activity);
        resultsBox.setClipChildren(false);
        resultsBox.setClipToPadding(false);
        resultsBox.setVisibility(GONE);
        LinearLayout resHead = Ui.row(activity);
        if (tv) resHead.setPadding(0, 0, Ui.dp(activity, 80), 0);
        resultsSummary = Ui.label(activity, "", 13, Ui.MUTED);
        resHead.addView(resultsSummary, new LinearLayout.LayoutParams(0, -2, 1));
        resHead.addView(Ui.soft(activity, "返回热搜", this::backToIdle));
        resultsBox.addView(resHead);
        resultsBox.addView(Ui.gap(activity, 6));

        int availableDp = (int) (activity.getResources().getDisplayMetrics().widthPixels / activity.getResources().getDisplayMetrics().density) - (tv ? 496 : 36);
        int cols = Math.max(3, availableDp / (tv ? 156 : 112));
        int cardWidth = Math.max(96, (availableDp - (cols - 1) * 10 - 16) / cols);
        grid = new ResultGrid(activity);
        grid.setNumColumns(cols);
        grid.setSelector(new ColorDrawable(0x00000000));
        grid.setHorizontalSpacing(Ui.dp(activity, 10));
        grid.setVerticalSpacing(Ui.dp(activity, 14));
        grid.setClipToPadding(false);
        grid.setClipChildren(false);
        grid.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 8), Ui.dp(activity, 10), Ui.dp(activity, 18));
        gridAdapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int p) { return shown.get(p); }
            public long getItemId(int p) { return p; }
            public View getView(int p, View old, ViewGroup parent) {
                Catalog.Item item = shown.get(p);
                View card = old instanceof LinearLayout ? old : Ui.poster(activity, item, cardWidth, () -> openCard(item));
                Ui.rebindPoster(activity, card, item, () -> openCard(item));
                card.setOnClickListener(null);
                card.setClickable(false);
                card.setFocusable(false);
                card.setTag(Integer.valueOf(p));
                card.setSelected(p == grid.getSelectedItemPosition());
                return card;
            }
        };
        grid.setAdapter(gridAdapter);
        grid.setOnItemClickListener((parent, v, p, id) -> {
            if (p >= 0 && p < shown.size()) openCard(shown.get(p));
        });
        grid.setOnItemLongClickListener((parent, v, p, id) -> {
            if (p >= 0 && p < shown.size()) callbacks.openItemMenu(shown.get(p));
            return true;
        });
        grid.setOnKeyListener((v, key, event) -> {
            int p = grid.getSelectedItemPosition();
            if (p < 0 || p >= shown.size()) return false;
            if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                int action = event.getAction();
                if (action == KeyEvent.ACTION_DOWN) { gridPressed = false; return true; }
                if (action == KeyEvent.ACTION_UP && !event.isCanceled() && !gridPressed) {
                    gridPressed = true;
                    openCard(shown.get(p));
                }
                return true;
            }
            if (key == KeyEvent.KEYCODE_MENU) {
                if (event.getAction() == KeyEvent.ACTION_UP) callbacks.openItemMenu(shown.get(p));
                return true;
            }
            return false;
        });
        resultsBox.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        right.addView(resultsBox, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    // ================= 虚拟键盘逻辑 =================

    private LinearLayout.LayoutParams toolLp(float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(activity, 34), weight);
        lp.setMargins(Ui.dp(activity, 2), 0, Ui.dp(activity, 2), 0);
        return lp;
    }

    private Button makeToolKey(String text, boolean selected, Runnable action) {
        Button b = new Button(activity);
        b.setText(text);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setPadding(0, 0, 0, 0);
        b.setSelected(selected);
        b.setBackground(Ui.keyBg(activity, false));
        b.setTextColor(Ui.TEXT);
        b.setOnClickListener(v -> action.run());
        Ui.focusable(b, activity);
        Ui.plain(b);
        return b;
    }

    private void switchKeyboardMode(boolean toT9) {
        if (t9Mode == toT9) return;
        t9Mode = toT9;
        mode26Btn.setSelected(!t9Mode);
        modeT9Btn.setSelected(t9Mode);
        hideT9Picker(false);
        rebuildKeyboard();
        if (firstKeyView != null) firstKeyView.requestFocus();
    }

    private void rebuildKeyboard() {
        if (keyboardContainer == null) return;
        keyboardContainer.removeAllViews();
        firstKeyView = null;
        if (!t9Mode) {
            // 26 键 + 0-9（6×6 网格）
            int cols = 6;
            LinearLayout row = null;
            for (int i = 0; i < KEYS_26.length; i++) {
                if (i % cols == 0) {
                    row = Ui.row(activity);
                    keyboardContainer.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
                }
                final String ch = KEYS_26[i];
                Button key = new Button(activity);
                key.setText(ch);
                key.setTextSize(15);
                key.setTypeface(null, Typeface.BOLD);
                key.setTextColor(Ui.TEXT);
                key.setAllCaps(false);
                key.setPadding(0, 0, 0, 0);
                key.setBackground(Ui.keyBg(activity, false));
                key.setOnClickListener(v -> appendChar(ch));
                Ui.focusable(key, activity);
                Ui.plain(key);
                if (firstKeyView == null) firstKeyView = key;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
                lp.setMargins(Ui.dp(activity, 2), Ui.dp(activity, 2), Ui.dp(activity, 2), Ui.dp(activity, 2));
                row.addView(key, lp);
            }
        } else {
            // T9 九宫格（3×4 大按键）
            int cols = 3;
            LinearLayout row = null;
            for (int i = 0; i < T9_GROUPS.length; i++) {
                if (i % cols == 0) {
                    row = Ui.row(activity);
                    keyboardContainer.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
                }
                final String main = T9_GROUPS[i][0];
                final String letters = T9_GROUPS[i][1];
                Button key = new Button(activity);
                key.setText(letters.isEmpty() ? main : (main + "\n" + letters));
                key.setTextSize(letters.isEmpty() ? 16 : 14);
                key.setTypeface(null, Typeface.BOLD);
                key.setTextColor(Ui.TEXT);
                key.setAllCaps(false);
                key.setPadding(0, 0, 0, 0);
                key.setLineSpacing(0, 0.95f);
                key.setBackground(Ui.keyBg(activity, false));
                key.setOnClickListener(v -> {
                    if ("⌫".equals(main)) { hideT9Picker(false); backspace(); }
                    else if ("空格".equals(main)) { hideT9Picker(false); appendChar(" "); }
                    else if (letters.isEmpty()) { hideT9Picker(false); appendChar(main); }
                    else { showT9Picker(v, main, letters); }
                });
                Ui.focusable(key, activity);
                Ui.plain(key);
                if (firstKeyView == null) firstKeyView = key;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
                lp.setMargins(Ui.dp(activity, 3), Ui.dp(activity, 3), Ui.dp(activity, 3), Ui.dp(activity, 3));
                row.addView(key, lp);
            }
        }
    }

    private void showT9Picker(View anchor, String digit, String letters) {
        if (t9PickerRow == null) return;
        lastT9Key = anchor;
        t9PickerRow.removeAllViews();
        String all = letters + digit;
        Button firstLetter = null;
        for (int i = 0; i < all.length(); i++) {
            final String ch = String.valueOf(all.charAt(i));
            Button b = new Button(activity);
            b.setText(ch);
            b.setTextSize(15);
            b.setTypeface(null, Typeface.BOLD);
            b.setTextColor(Ui.TEXT);
            b.setPadding(0, 0, 0, 0);
            b.setBackground(Ui.keyBg(activity, true));
            b.setOnClickListener(v -> {
                appendChar(ch);
                hideT9Picker(true);
            });
            Ui.focusable(b, activity);
            Ui.plain(b);
            if (firstLetter == null) firstLetter = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
            lp.setMargins(Ui.dp(activity, 2), 0, Ui.dp(activity, 2), 0);
            t9PickerRow.addView(b, lp);
        }
        Button close = new Button(activity);
        close.setText("×");
        close.setTextSize(15);
        close.setTextColor(Ui.MUTED);
        close.setPadding(0, 0, 0, 0);
        close.setBackground(Ui.keyBg(activity, false));
        close.setOnClickListener(v -> hideT9Picker(true));
        Ui.focusable(close, activity);
        Ui.plain(close);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.dp(activity, 38), -1);
        clp.setMargins(Ui.dp(activity, 2), 0, 0, 0);
        t9PickerRow.addView(close, clp);

        t9PickerRow.setVisibility(VISIBLE);
        if (firstLetter != null) firstLetter.requestFocus();
    }

    private void hideT9Picker(boolean restoreFocus) {
        if (t9PickerRow != null) t9PickerRow.setVisibility(GONE);
        if (restoreFocus && lastT9Key != null) lastT9Key.requestFocus();
    }

    private void appendChar(String ch) {
        if (inputText.length() >= 32) return;
        inputText += ch;
        updateInputDisplay();
        scheduleSuggest();
    }

    private void backspace() {
        if (inputText.isEmpty()) return;
        inputText = inputText.substring(0, inputText.length() - 1);
        updateInputDisplay();
        if (inputText.isEmpty()) {
            suggestions.clear();
            renderSuggestions();
            if (!hasSearched) renderIdle();
        } else {
            scheduleSuggest();
        }
    }

    private void clearInput() {
        inputText = "";
        hideT9Picker(false);
        updateInputDisplay();
        suggestions.clear();
        renderSuggestions();
        backToIdle();
    }

    private void updateInputDisplay() {
        if (inputDisplay == null) return;
        if (inputText.isEmpty()) {
            inputDisplay.setText("首字母搜索，如 KB → 狂飙");
            inputDisplay.setTextColor(Ui.FAINT);
        } else {
            inputDisplay.setText(inputText + " ▏");
            inputDisplay.setTextColor(Ui.TEXT);
        }
    }

    // ================= 实时拼音首字母联想 =================

    private void scheduleSuggest() {
        if (pendingSuggestRunnable != null) ui.removeCallbacks(pendingSuggestRunnable);
        final String q = inputText.trim();
        if (q.isEmpty()) {
            suggestions.clear();
            renderSuggestions();
            return;
        }
        final int token = ++suggestToken;
        pendingSuggestRunnable = () -> {
            if (suggestTask != null) suggestTask.cancel(true);
            suggestTask = suggestPool.submit(() -> {
                List<TvSearchHelper.Suggestion> list = TvSearchHelper.suggest(q);
                ui.post(() -> {
                    if (token != suggestToken) return;
                    suggestions.clear();
                    suggestions.addAll(list);
                    renderSuggestions();
                });
            });
        };
        ui.postDelayed(pendingSuggestRunnable, 220);
    }

    /** 局部更新联想区，绝不抢走左侧键盘焦点！ */
    private void renderSuggestions() {
        if (suggestHeaderBox == null || suggestBox == null) return;
        suggestBox.removeAllViews();
        if (suggestions.isEmpty()) {
            suggestHeaderBox.setVisibility(GONE);
            return;
        }
        suggestHeaderBox.setVisibility(VISIBLE);
        if (hasSearched) {
            // 已有搜索结果时，联想词收成紧凑单行横向胶囊，不占海报空间
            HorizontalScrollView h = new HorizontalScrollView(activity);
            h.setHorizontalScrollBarEnabled(false);
            LinearLayout row = Ui.row(activity);
            int max = Math.min(8, suggestions.size());
            for (int i = 0; i < max; i++) {
                final String title = suggestions.get(i).title;
                row.addView(Ui.chipOutline(activity, title, title.equals(inputText), () -> {
                    inputText = title;
                    updateInputDisplay();
                    triggerSearch(title);
                }));
            }
            h.addView(row);
            suggestBox.addView(h);
        } else {
            // 未搜时，两列大按钮呈现联想片名 + 分类/年份，遥控器按右键极速选择
            int cols = Ui.tv(activity) ? 2 : 1;
            LinearLayout row = null;
            int max = Math.min(8, suggestions.size());
            for (int i = 0; i < max; i++) {
                if (i % cols == 0) {
                    row = Ui.row(activity);
                    suggestBox.addView(row, new LinearLayout.LayoutParams(-1, -2));
                }
                TvSearchHelper.Suggestion s = suggestions.get(i);
                LinearLayout item = Ui.row(activity);
                item.setBackground(Ui.focus());
                item.setPadding(Ui.dp(activity, 14), Ui.dp(activity, 10), Ui.dp(activity, 14), Ui.dp(activity, 10));
                Ui.focusable(item, activity);
                item.setClickable(true);
                TextView title = Ui.label(activity, s.title, 15, Ui.TEXT);
                title.setTypeface(null, Typeface.BOLD);
                title.setSingleLine(true);
                title.setEllipsize(TextUtils.TruncateAt.END);
                item.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
                if (!s.meta.isEmpty()) {
                    TextView meta = Ui.label(activity, s.meta, 11, Ui.ACCENT_LIGHT);
                    meta.setSingleLine(true);
                    item.addView(meta);
                }
                item.setOnClickListener(v -> {
                    inputText = s.title;
                    updateInputDisplay();
                    triggerSearch(s.title);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                lp.setMargins(Ui.dp(activity, 3), Ui.dp(activity, 3), Ui.dp(activity, 3), Ui.dp(activity, 3));
                row.addView(item, lp);
            }
            if (row != null && max % cols != 0) {
                row.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1));
            }
        }
    }

    // ================= 历史与热搜 =================

    private void renderIdle() {
        if (idleBox == null) return;
        idleBox.removeAllViews();

        // 最近搜索
        JSONArray history = store.array("searches");
        if (history.length() > 0) {
            LinearLayout head = Ui.row(activity);
            if (Ui.tv(activity)) head.setPadding(0, 0, Ui.dp(activity, 80), 0);
            TextView ht = Ui.label(activity, "最近搜索", 15, Ui.TEXT);
            ht.setTypeface(null, Typeface.BOLD);
            head.addView(ht, new LinearLayout.LayoutParams(0, -2, 1));
            head.addView(Ui.link(activity, "清空记录", () -> UiDialog.confirm(
                    activity, "清空全部搜索记录？",
                    "将删除 " + history.length() + " 条最近搜索记录。",
                    "取消", "清空", () -> {
                        store.clearSearchHistory();
                        renderIdle();
                        Ui.toast(activity, "搜索记录已清空");
                    })));
            idleBox.addView(head);
            idleBox.addView(Ui.gap(activity, 6));
            addWrapChips(idleBox, jsonStrings(history, 10), true);
            idleBox.addView(Ui.gap(activity, 16));
        }

        // 大家都在搜（从热门片单缓存提取，零额外网络等待）
        List<String> hot = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String key : new String[]{Discover.key("movie", "热门"), Discover.key("tv", "热门")}) {
            for (Catalog.Item item : store.cached(key)) {
                if (item.title != null && !item.title.isEmpty() && seen.add(item.title)) {
                    hot.add(item.title);
                    if (hot.size() >= 12) break;
                }
            }
            if (hot.size() >= 12) break;
        }
        if (hot.isEmpty()) {
            hot.addAll(Arrays.asList("狂飙", "庆余年", "三体", "漫长的季节", "流浪地球", "繁花", "唐朝诡事录", "封神"));
        }
        TextView hHot = Ui.label(activity, "热门大家都在搜", 15, Ui.TEXT);
        hHot.setTypeface(null, Typeface.BOLD);
        idleBox.addView(hHot);
        idleBox.addView(Ui.gap(activity, 8));
        addWrapChips(idleBox, hot, false);
    }

    private void addWrapChips(LinearLayout parent, List<String> words, boolean deletable) {
        int perRow = Ui.tv(activity) ? 4 : 3;
        LinearLayout row = null;
        for (int i = 0; i < words.size(); i++) {
            if (i % perRow == 0) {
                row = Ui.row(activity);
                parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            final String word = words.get(i);
            Button chip = Ui.chipOutline(activity, word, false, () -> {
                inputText = word;
                updateInputDisplay();
                triggerSearch(word);
            });
            chip.setEllipsize(TextUtils.TruncateAt.END);
            if (deletable) {
                chip.setOnLongClickListener(v -> {
                    UiDialog.confirm(activity, "删除这条搜索记录？", "「" + word + "」将从最近搜索中移除。", "取消", "删除", () -> {
                        store.removeSearchHistory(word);
                        renderIdle();
                    });
                    return true;
                });
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(activity, 38), 1);
            lp.setMargins(Ui.dp(activity, 3), Ui.dp(activity, 3), Ui.dp(activity, 3), Ui.dp(activity, 3));
            row.addView(chip, lp);
        }
        if (row != null && words.size() % perRow != 0) {
            for (int k = words.size() % perRow; k < perRow; k++) {
                row.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1));
            }
        }
    }

    private static List<String> jsonStrings(JSONArray a, int max) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length() && out.size() < max; i++) {
            String s = a.optString(i, "").trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private void backToIdle() {
        hasSearched = false;
        pendingFocusResults = false;
        searchToken++;
        for (Future<?> f : searchTasks) f.cancel(true);
        searchTasks.clear();
        shown.clear();
        grouped.clear();
        if (gridAdapter != null) gridAdapter.notifyDataSetChanged();
        if (resultsBox != null) resultsBox.setVisibility(GONE);
        View idleScroll = findViewWithTag("idleScroll");
        if (idleScroll != null) idleScroll.setVisibility(VISIBLE);
        renderSuggestions();
        renderIdle();
        callbacks.onStatus("左侧输入首字母（如 KB → 狂飙）或直接点选热门词");
    }

    // ================= 全源并发搜索 =================

    private void triggerSearch(String raw) {
        String term = raw == null ? "" : raw.trim();
        if (term.isEmpty()) {
            Ui.toast(activity, "请先输入片名或首字母");
            return;
        }
        List<JSONObject> sources = callbacks.vodSources();
        if (sources.isEmpty()) {
            Ui.message(activity, "请先在「我的 → 源管理」中添加点播源");
            return;
        }
        hasSearched = true;
        pendingFocusResults = Ui.tv(activity);
        store.searchHistory(term);
        hideT9Picker(false);

        View idleScroll = findViewWithTag("idleScroll");
        if (idleScroll != null) idleScroll.setVisibility(GONE);
        if (resultsBox != null) resultsBox.setVisibility(VISIBLE);
        renderSuggestions();

        for (Future<?> f : searchTasks) f.cancel(true);
        searchTasks.clear();
        final int token = ++searchToken;
        shown.clear();
        grouped.clear();
        gridAdapter.notifyDataSetChanged();
        resultsSummary.setText("正在全源搜索「" + term + "」（0/" + sources.size() + "）…");
        callbacks.onStatus("正在并发搜索 " + sources.size() + " 个点播源…");

        AtomicInteger done = new AtomicInteger(), failed = new AtomicInteger();
        for (JSONObject source : sources) {
            searchTasks.add(searchPool.submit(() -> {
                List<Catalog.Item> found = new ArrayList<>();
                try {
                    String url = MainActivity.cmsUrl(source.optString("url"), "videolist", "wd", term);
                    found = Catalog.search(Net.get(url), source.optString("url"), source.optString("name"));
                } catch (Exception e) {
                    failed.incrementAndGet();
                }
                final List<Catalog.Item> batch = found;
                ui.post(() -> {
                    if (token != searchToken || activity.isFinishing() || activity.isDestroyed()) return;
                    for (Catalog.Item item : batch) {
                        String key = Catalog.titleKey(item.title);
                        List<Catalog.Item> choices = grouped.get(key);
                        if (choices == null) {
                            choices = new ArrayList<>();
                            grouped.put(key, choices);
                            choices.add(item);
                            Catalog.Item first = Catalog.Item.from(item.json());
                            first.remarks = "1 个来源 · " + first.remarks;
                            shown.add(first);
                        } else {
                            choices.add(item);
                            for (int n = 0; n < shown.size(); n++) {
                                if (key.equals(Catalog.titleKey(shown.get(n).title))) {
                                    Catalog.Item first = Catalog.Item.from(choices.get(0).json());
                                    first.remarks = choices.size() + " 个来源 · " + first.remarks;
                                    shown.set(n, first);
                                    break;
                                }
                            }
                        }
                    }
                    // 优先把精确匹配搜索词、以及多片源聚合的影片排在最前面
                    final String targetKey = Catalog.titleKey(term);
                    Collections.sort(shown, (a, b) -> {
                        String ka = Catalog.titleKey(a.title), kb = Catalog.titleKey(b.title);
                        int ea = ka.equals(targetKey) ? 2 : (ka.startsWith(targetKey) ? 1 : 0);
                        int eb = kb.equals(targetKey) ? 2 : (kb.startsWith(targetKey) ? 1 : 0);
                        if (ea != eb) return eb - ea;
                        List<Catalog.Item> ca = grouped.get(ka), cb = grouped.get(kb);
                        int sa = ca == null ? 0 : ca.size(), sb = cb == null ? 0 : cb.size();
                        return sb - sa;
                    });
                    int pos = grid.getFirstVisiblePosition(), top = grid.getTop();
                    gridAdapter.notifyDataSetChanged();
                    if (pos > 0) grid.post(() -> grid.setSelectionFromTop(pos, top));

                    // 仅首次第一批结果到达时交一次焦点，后续慢源回来绝不抢焦点
                    if (pendingFocusResults && !shown.isEmpty()) {
                        pendingFocusResults = false;
                        grid.post(() -> {
                            if (activity.isFinishing() || activity.isDestroyed()) return;
                            grid.setSelection(0);
                            grid.requestFocus();
                        });
                    }

                    int completed = done.incrementAndGet();
                    String msg = "「" + term + "」· 已搜 " + completed + "/" + sources.size() + " 源 · " + shown.size() + " 部影片"
                            + (failed.get() > 0 ? "（" + failed.get() + " 源超时）" : "");
                    if (completed == sources.size() && shown.isEmpty()) {
                        msg = "未找到「" + term + "」，试试用左侧首字母联想选择中文片名";
                    }
                    resultsSummary.setText(msg);
                    callbacks.onStatus(msg);
                });
            }));
        }
    }

    private void openCard(Catalog.Item item) {
        List<Catalog.Item> choices = grouped.get(Catalog.titleKey(item.title));
        callbacks.openResult(item, choices);
    }

    private final class ResultGrid extends GridView {
        private int savedSel = 0;
        ResultGrid(Context c) {
            super(c);
            setFocusable(true);
            setFocusableInTouchMode(false);
        }
        @Override protected void onFocusChanged(boolean gainFocus, int direction, android.graphics.Rect prev) {
            if (!gainFocus) {
                int cur = getSelectedItemPosition();
                if (cur >= 0) savedSel = cur;
            }
            super.onFocusChanged(gainFocus, direction, prev);
            if (gainFocus && getCount() > 0) {
                int sel = getSelectedItemPosition();
                if (sel < 0 || sel >= getCount()) setSelection(Math.max(0, Math.min(savedSel, getCount() - 1)));
                syncSelected();
                invalidate();
                post(() -> {
                    if (isFocused() && getCount() > 0 && getSelectedItemPosition() < 0) {
                        setSelection(Math.max(0, Math.min(savedSel, getCount() - 1)));
                    }
                    syncSelected();
                    invalidate();
                });
            } else {
                syncSelected();
                invalidate();
            }
        }
        private void syncSelected() {
            int sel = getSelectedItemPosition();
            if (sel >= 0) savedSel = sel;
            for (int n = 0; n < getChildCount(); n++) {
                View child = getChildAt(n);
                if (child == null) continue;
                Object tag = child.getTag();
                int pos = tag instanceof Integer ? ((Integer) tag).intValue() : -1;
                boolean on = sel >= 0 && pos == sel && isFocused();
                if (child.isSelected() != on) child.setSelected(on);
            }
        }
        @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
            super.dispatchDraw(canvas);
            syncSelected();
        }
    }
}

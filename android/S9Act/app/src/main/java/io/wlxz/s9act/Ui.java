package io.wlxz.s9act;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 零依赖 iOS 观感控件工厂。
 *
 * 对齐契约（全文件强制执行）：
 * 1. 所有 TextView 一律 includeFontPadding=false —— 字形光学基线由行高决定，不受字体留白干扰。
 * 2. 所有「图标/控件 + 文字」的行一律 Gravity.CENTER_VERTICAL，行高固定 minHeight。
 * 3. 所有按钮固定高度 46dp、文字垂直居中；文字按钮固定 32dp。
 * 4. 勾选圈用自绘 CheckView（矢量 ✓），不用字体字形。
 * 5. 分隔线左缩进 16dp，与卡片内文字左缘对齐。
 */
final class Ui {

    final Context c;

    Ui(Context c) {
        this.c = c;
    }

    int col(int id) {
        return c.getColor(id);
    }

    int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    // ------------------------------------------------------------ 文本 ---

    TextView text(String s, float sp, int colorRes) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(col(colorRes));
        t.setIncludeFontPadding(false);
        return t;
    }

    TextView largeTitle(String s) {
        TextView t = text(s, 30, R.color.text_primary);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(16), dp(10), dp(16), dp(2));
        return t;
    }

    TextView sectionTitle(String s) {
        TextView t = text(s, 13, R.color.text_tertiary);
        t.setPadding(dp(16), dp(22), dp(16), dp(6));
        return t;
    }

    TextView footnote(String s) {
        TextView t = text(s, 12, R.color.text_secondary);
        t.setPadding(dp(16), dp(6), dp(16), dp(6));
        t.setLineSpacing(dp(2), 1f);
        return t;
    }

    /** 卡片内的说明文字（左右 16dp 内边距）。 */
    TextView noteIn(LinearLayout card, String s) {
        TextView t = text(s, 12, R.color.text_secondary);
        t.setLineSpacing(dp(2), 1f);
        t.setPadding(dp(16), dp(12), dp(16), dp(6));
        card.addView(t);
        return t;
    }

    /** 右侧值的行：左标签 + 右值，返回值 TextView 便于刷新。行高固定 48dp。 */
    TextView valueRow(LinearLayout card, String label, String value) {
        return valueRow(card, label, value, 15, 1);
    }

    TextView valueRow(LinearLayout card, String label, String value, float sp, int maxLines) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(48));
        r.setPadding(dp(16), dp(10), dp(16), dp(10));
        TextView l = text(label, 15, R.color.text_primary);
        TextView v = text(value, sp, R.color.text_secondary);
        v.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        v.setMaxLines(maxLines);
        v.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        r.addView(l);
        r.addView(v, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(r);
        return v;
    }

    /** 带开关的行：左标题（+副标题）+ 右开关；整行可点。行高固定 56dp。 */
    void switchRow(LinearLayout card, String title, String sub, final IosSwitch sw) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(56));
        r.setPadding(dp(16), dp(10), dp(16), dp(10));
        r.setBackgroundResource(R.drawable.bg_row);
        LinearLayout left = new LinearLayout(c);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_VERTICAL);
        TextView tt = text(title, 15, R.color.text_primary);
        left.addView(tt);
        if (sub != null && !sub.isEmpty()) {
            TextView st = text(sub, 12, R.color.text_secondary);
            st.setPadding(0, dp(2), 0, 0);
            left.addView(st);
        }
        r.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(sw);
        r.setOnClickListener(v -> sw.toggle());
        card.addView(r);
    }

    View divider() {
        View v = new View(c);
        v.setBackgroundColor(col(R.color.divider));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.5f)));
        lp.leftMargin = dp(16);
        v.setLayoutParams(lp);
        return v;
    }

    LinearLayout card() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundResource(R.drawable.bg_card);
        return l;
    }

    // ------------------------------------------------------------ 按钮 ---

    Button primary(String label, View.OnClickListener l) {
        return button(label, R.drawable.bg_btn_primary, R.color.on_accent, l);
    }

    Button secondary(String label, View.OnClickListener l) {
        return button(label, R.drawable.bg_btn_secondary, R.color.accent, l);
    }

    Button danger(String label, View.OnClickListener l) {
        return button(label, R.drawable.bg_btn_danger, R.color.danger, l);
    }

    private Button button(String label, int bg, int textColor, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setTextColor(new ColorStateList(
                new int[][]{
                        new int[]{-android.R.attr.state_enabled},
                        new int[]{}
                },
                new int[]{col(R.color.btn_disabled_text), col(textColor)}));
        b.setBackgroundResource(bg);
        b.setBackgroundTintList(null);
        b.setStateListAnimator(null);
        b.setElevation(0f);
        b.setMinHeight(dp(46));
        b.setHeight(dp(46));
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        if (l != null) b.setOnClickListener(l);
        return b;
    }

    /** 卡片内的一排等宽按钮。 */
    LinearLayout buttonRow(LinearLayout card, Button... bs) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setPadding(dp(12), dp(10), dp(12), dp(12));
        for (Button b : bs) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(4);
            lp.rightMargin = dp(4);
            l.addView(b, lp);
        }
        card.addView(l);
        return l;
    }

    /** 无边框文字按钮（日志面板头部用）：固定 32dp 高，文字垂直居中。 */
    TextView textButton(String label, int colorRes, View.OnClickListener l) {
        TextView t = text(label, 14, colorRes);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), 0, dp(10), 0);
        t.setMinHeight(dp(32));
        t.setHeight(dp(32));
        t.setBackgroundResource(R.drawable.bg_row);
        t.setOnClickListener(l);
        return t;
    }

    void addTo(LinearLayout parent, View v, int marginH, int marginTop, int marginBottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(marginH);
        lp.rightMargin = dp(marginH);
        lp.topMargin = dp(marginTop);
        lp.bottomMargin = dp(marginBottom);
        parent.addView(v, lp);
    }

    // ------------------------------------------------------------ 勾选圈 ---

    CheckView check() {
        return new CheckView(c);
    }

    void setCheck(CheckView t, boolean on) {
        t.setChecked(on);
    }

    // ------------------------------------------------------------ 横幅 ---

    TextView banner(String s) {
        TextView t = text(s, 13, R.color.warn);
        t.setBackgroundResource(R.drawable.bg_banner_warn);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        t.setLineSpacing(dp(2), 1f);
        return t;
    }

    // ------------------------------------------------------------ 分段控件 ---

    interface OnSelect {
        void onSelect(int index, String tag);
    }

    static final class Segmented {
        final LinearLayout root;
        private final Ui ui;
        private final List<TextView> items = new ArrayList<>();
        private final String[] tags;
        private final OnSelect cb;
        private int selected;

        Segmented(Context c, Ui ui, String[] labels, String[] tags, int sel, OnSelect cb) {
            this.ui = ui;
            this.tags = tags;
            this.cb = cb;
            this.selected = sel;
            root = new LinearLayout(c);
            root.setOrientation(LinearLayout.HORIZONTAL);
            root.setBackgroundResource(R.drawable.bg_segmented);
            root.setPadding(ui.dp(2), ui.dp(2), ui.dp(2), ui.dp(2));
            for (int i = 0; i < labels.length; i++) {
                final int idx = i;
                TextView t = ui.text(labels[i], 13, R.color.text_secondary);
                t.setGravity(Gravity.CENTER);
                t.setPadding(0, ui.dp(7), 0, ui.dp(7));
                t.setMinHeight(ui.dp(30));
                t.setBackgroundResource(R.drawable.bg_segmented_item);
                root.addView(t, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                items.add(t);
                t.setOnClickListener(v -> select(idx, true));
            }
            select(sel, false);
        }

        void select(int i, boolean notify) {
            selected = i;
            for (int k = 0; k < items.size(); k++) {
                TextView t = items.get(k);
                boolean on = (k == i);
                t.setSelected(on);
                t.setTextColor(ui.col(on ? R.color.text_primary : R.color.text_secondary));
                t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
            if (notify && cb != null) cb.onSelect(i, tags[i]);
        }

        int selected() {
            return selected;
        }
    }

    Segmented segmented(String[] labels, String[] tags, int sel, OnSelect cb) {
        return new Segmented(c, this, labels, tags, sel, cb);
    }
}

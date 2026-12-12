package io.wlxz.s9act;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 三页共享的底部日志面板。
 * 对齐契约：头部一行固定 40dp，内部所有元素（标题/进度/按钮/箭头）统一 32dp 高 + CENTER_VERTICAL。
 */
final class LogPanel {

    private static final int MAX_LINES = 4000;

    final LinearLayout root;
    private final TextView prog;
    private final TextView logTv;
    private final TextView cancelBtn;
    private final ImageView chevron;
    private final ScrollView scroll;
    private final ProgressBar bar;
    private boolean autoScroll = true;
    private boolean collapsed;
    private int lines;

    LogPanel(Context c, Ui ui, View.OnClickListener onCancel,
             View.OnClickListener onClear, View.OnClickListener onCopy) {
        root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.col(R.color.log_bg));

        View top = new View(c);
        top.setBackgroundColor(ui.col(R.color.divider));
        root.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.dp(0.5f))));

        // 头部：固定 40dp 高，所有子元素 32dp + CENTER_VERTICAL
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setMinimumHeight(ui.dp(40));
        head.setPadding(ui.dp(12), ui.dp(4), ui.dp(6), ui.dp(4));

        TextView title = ui.text(L.s("日志"), 13, R.color.text_tertiary);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setHeight(ui.dp(32));
        head.addView(title);

        prog = ui.text("—", 12, R.color.text_secondary);
        prog.setGravity(Gravity.CENTER_VERTICAL);
        prog.setHeight(ui.dp(32));
        prog.setPadding(ui.dp(8), 0, 0, 0);
        head.addView(prog);

        View spacer = new View(c);
        head.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        cancelBtn = ui.textButton(L.s("取消"), R.color.danger, onCancel);
        head.addView(cancelBtn);
        head.addView(ui.textButton(L.s("清空"), R.color.accent, onClear));
        head.addView(ui.textButton(L.s("复制"), R.color.accent, onCopy));

        chevron = new ImageView(c);
        chevron.setImageResource(R.drawable.ic_chevron_down);
        chevron.setColorFilter(ui.col(R.color.text_secondary), PorterDuff.Mode.SRC_IN);
        chevron.setBackgroundResource(R.drawable.bg_row);
        chevron.setScaleType(ImageView.ScaleType.CENTER);
        chevron.setOnClickListener(v -> toggleCollapsed());
        head.addView(chevron, new LinearLayout.LayoutParams(ui.dp(40), ui.dp(32)));
        root.addView(head);

        bar = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);
        bar.setProgressTintList(ColorStateList.valueOf(ui.col(R.color.accent)));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(ui.col(R.color.segmented_bg)));
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(3)));

        logTv = new TextView(c);
        logTv.setTypeface(Typeface.MONOSPACE);
        logTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        logTv.setTextColor(ui.col(R.color.log_text));
        logTv.setTextIsSelectable(true);
        logTv.setIncludeFontPadding(false);
        logTv.setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(10));
        scroll = new ScrollView(c);
        scroll.addView(logTv, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(168)));

        setBusy(false);
    }

    void append(String line) {
        if (++lines > MAX_LINES) {
            lines = 0;
            logTv.setText(L.s("…（显示区已清空，完整内容见日志文件）\n"));
        }
        logTv.append(line);
        if (autoScroll && !collapsed) {
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    void clear() {
        lines = 0;
        logTv.setText("");
    }

    CharSequence text() {
        return logTv.getText();
    }

    void setProgress(int done, int total) {
        bar.setMax(Math.max(total, 1));
        bar.setProgress(done);
        prog.setText(done + " / " + total);
    }

    void setIdle() {
        bar.setMax(100);
        bar.setProgress(0);
        prog.setText("—");
    }

    void setBusy(boolean b) {
        cancelBtn.setEnabled(b);
        cancelBtn.setAlpha(b ? 1f : 0.35f);
    }

    void setAutoScroll(boolean on) {
        autoScroll = on;
    }

    private void toggleCollapsed() {
        collapsed = !collapsed;
        scroll.setVisibility(collapsed ? View.GONE : View.VISIBLE);
        bar.setVisibility(collapsed ? View.GONE : View.VISIBLE);
        chevron.setImageResource(collapsed ? R.drawable.ic_chevron_up : R.drawable.ic_chevron_down);
    }
}

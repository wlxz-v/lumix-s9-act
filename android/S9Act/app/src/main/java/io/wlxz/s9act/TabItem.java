package io.wlxz.s9act;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;

/**
 * 底部标签项：图标与文字共用同一条垂直中轴线，槽位尺寸固定。
 * 图标 24dp 画在上方固定槽，文字基线固定在下方槽——不靠 LinearLayout 堆叠，
 * 杜绝「图标偏左 / 文字偏右 / 行高不一」这类对齐问题。
 */
final class TabItem extends View {

    interface Listener {
        void onSelect(int index);
    }

    private final int index;
    private final Drawable icon;
    private final String label;
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Listener listener;
    private boolean selected;
    private boolean pressed;

    TabItem(Context c, int index, int iconRes, String label, Listener l) {
        super(c);
        this.index = index;
        this.label = label;
        this.listener = l;
        icon = c.getDrawable(iconRes).mutate();
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(sp(11));
        setClickable(true);
        setContentDescription(label);
    }

    @Override
    public void setSelected(boolean on) {
        if (selected != on) {
            selected = on;
            applyColor();
            invalidate();
        }
    }

    private void applyColor() {
        int color = getContext().getColor(selected ? R.color.accent : R.color.text_secondary);
        icon.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        textPaint.setColor(color);
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v,
                getResources().getDisplayMetrics());
    }

    @Override
    protected void onMeasure(int w, int h) {
        // 固定高度：上边距 6 + 图标槽 26 + 间隙 2 + 文字槽 14 + 下边距 8 = 56dp
        int height = Math.round(dp(56));
        setMeasuredDimension(resolveSize(Math.round(dp(80)), w), resolveSize(height, h));
    }

    @Override
    protected void onDraw(Canvas cv) {
        float cx = getWidth() / 2f;
        float iconSize = dp(24);
        float top = dp(6);
        // 图标槽：26dp 高，图标 24dp 居中 → 上下各留 1dp
        int left = Math.round(cx - iconSize / 2f);
        int t = Math.round(top + dp(1));
        icon.setBounds(left, t, left + Math.round(iconSize), t + Math.round(iconSize));
        icon.draw(cv);
        // 文字槽：图标槽底 + 2dp 间隙起，14dp 槽内按字体度量垂直居中
        float slotTop = top + dp(26) + dp(2);
        float slotH = dp(14);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float baseline = slotTop + (slotH - (fm.descent - fm.ascent)) / 2f - fm.ascent;
        cv.drawText(label, cx, baseline, textPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                pressed = true;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                pressed = false;
                invalidate();
                performClick();
                if (listener != null) listener.onSelect(index);
                return true;
            case MotionEvent.ACTION_CANCEL:
                pressed = false;
                invalidate();
                return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}

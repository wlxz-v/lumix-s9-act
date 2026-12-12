package io.wlxz.s9act;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.TypedValue;
import android.view.View;

/** iOS 风格勾选圈：24dp 圆 + 矢量 ✓（不依赖字体字形，任何设备都精确居中）。 */
final class CheckView extends View {

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path tick = new Path();
    private boolean checked;

    CheckView(Context c) {
        super(c);
        setClickable(true);
        setContentDescription(L.s("选择"));
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(dp(1.5f));
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
    }

    void setChecked(boolean on) {
        if (checked != on) {
            checked = on;
            invalidate();
        }
    }

    boolean isChecked() {
        return checked;
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    @Override
    protected void onMeasure(int w, int h) {
        int s = Math.round(dp(24));
        setMeasuredDimension(resolveSize(s, w), resolveSize(s, h));
    }

    @Override
    protected void onDraw(Canvas cv) {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float r = Math.min(cx, cy) - dp(0.75f);
        if (checked) {
            fill.setColor(getContext().getColor(R.color.check_on));
            cv.drawCircle(cx, cy, r, fill);
            // ✓ 折线：以圆心为基准的固定几何，左右对称、上下居中
            tick.reset();
            tick.moveTo(cx - dp(5.5f), cy + dp(0.5f));
            tick.lineTo(cx - dp(1.5f), cy + dp(4.5f));
            tick.lineTo(cx + dp(6f), cy - dp(4f));
            stroke.setColor(getContext().getColor(R.color.on_accent));
            stroke.setStrokeWidth(dp(2f));
            cv.drawPath(tick, stroke);
        } else {
            stroke.setColor(getContext().getColor(R.color.divider));
            stroke.setStrokeWidth(dp(1.5f));
            cv.drawCircle(cx, cy, r, stroke);
        }
    }
}

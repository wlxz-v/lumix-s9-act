package io.wlxz.s9act;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;

/** iOS 风格开关：51×31dp 轨道 + 白色圆钮，160ms 缓动。纯自绘，无第三方依赖。 */
final class IosSwitch extends View {

    interface Listener {
        void onChecked(IosSwitch v, boolean checked);
    }

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean checked;
    private float pos;
    private ValueAnimator anim;
    private Listener listener;

    IosSwitch(Context c) {
        super(c);
        setClickable(true);
        setFocusable(true);
        setContentDescription(L.s("开关"));
    }

    void setListener(Listener l) {
        listener = l;
    }

    boolean isChecked() {
        return checked;
    }

    void setChecked(boolean on, boolean notify) {
        checked = on;
        animateTo(on ? 1f : 0f);
        if (notify && listener != null) listener.onChecked(this, on);
    }

    void toggle() {
        setChecked(!checked, true);
    }

    private void animateTo(float target) {
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(pos, target);
        anim.setDuration(160);
        anim.addUpdateListener(a -> {
            pos = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    private int col(int id) {
        return getContext().getColor(id);
    }

    @Override
    protected void onMeasure(int w, int h) {
        int width = dp(51);
        int height = dp(31);
        setMeasuredDimension(resolveSize(width, w), resolveSize(height, h));
    }

    @Override
    protected void onDraw(Canvas cv) {
        int w = getWidth();
        int h = getHeight();
        float r = h / 2f;
        track.setColor(blend(col(R.color.switch_off), col(R.color.switch_on), pos));
        cv.drawRoundRect(0, 0, w, h, r, r, track);

        float inset = dp(2);
        float tr = (h - inset * 2) / 2f;
        float cx = inset + tr + pos * (w - inset * 2 - tr * 2);
        float cy = h / 2f;
        shadow.setColor(Color.argb(46, 0, 0, 0));
        cv.drawCircle(cx, cy + dp(1), tr, shadow);
        thumb.setColor(col(R.color.switch_thumb));
        cv.drawCircle(cx, cy, tr, thumb);
    }

    private static int blend(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int rr = Math.round(ar + (br - ar) * t);
        int rg = Math.round(ag + (bg - ag) * t);
        int rb = Math.round(ab + (bb - ab) * t);
        return Color.argb(0xFF, rr, rg, rb);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP) {
            toggle();
            performClick();
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}

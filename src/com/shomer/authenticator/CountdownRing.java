package com.shomer.authenticator;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.widget.TextView;

/**
 * The seconds left on a code, inside a ring: a grey track with a blue arc
 * that shrinks as the 30-second period runs out (red for the last 5 seconds).
 */
public class CountdownRing extends TextView {

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private int remaining = 30;
    private int period = 30;

    public CountdownRing(Context c) { this(c, null); }

    public CountdownRing(Context c, AttributeSet a) {
        super(c, a);
        float w = 3f * getResources().getDisplayMetrics().density;
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(w);
        track.setColor(c.getColor(R.color.ring_track));
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(w);
        arc.setStrokeCap(Paint.Cap.ROUND);
        arc.setColor(c.getColor(R.color.ring_progress));
    }

    /** Shows {@code remaining} of {@code period} seconds. */
    public void setRemaining(int remaining, int period) {
        this.period = period <= 0 ? 30 : period;
        this.remaining = Math.max(0, Math.min(remaining, this.period));
        arc.setColor(getContext().getColor(remaining <= 5 ? R.color.ring_warn : R.color.ring_progress));
        setText(String.valueOf(this.remaining));
        invalidate();
    }

    /** Fraction of the ring the arc covers (for tests). */
    public float fraction() {
        return remaining / (float) period;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float half = track.getStrokeWidth() / 2f;
        box.set(half, half, getWidth() - half, getHeight() - half);
        canvas.drawOval(box, track);
        canvas.drawArc(box, -90f, 360f * fraction(), false, arc);
        super.onDraw(canvas);
    }
}

package com.cjd.ziijhaypack;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Bo, the little box mascot, drawn with canvas shapes only.
 *
 * Moods follow the job: files going in while a pack is read,
 * pressing the lid down hard while it is squeezed smaller, a happy
 * sweat-wipe when it is done, and a dizzy wobble on problems.
 */
public class PackMascotView extends View {

    public enum Mood { IDLE, LOADING, PRESSING, PAUSED, DONE, ERROR }

    private static final int BODY = Color.rgb(0xF7, 0xC5, 0x6B);
    private static final int BODY_DARK = Color.rgb(0xE8, 0xA9, 0x3D);
    private static final int LID = Color.rgb(0x00, 0x7A, 0xFF);
    private static final int LID_DARK = Color.rgb(0x0A, 0x84, 0xFF);
    private static final int INK = Color.rgb(0x2B, 0x21, 0x18);
    private static final int PAPER = Color.rgb(0xFF, 0xFF, 0xFF);
    private static final int SWEAT = Color.rgb(0x64, 0xD2, 0xFF);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();

    private Mood mood = Mood.IDLE;
    private ValueAnimator animator;
    private float t = 0f; // 0..1 loop
    private boolean scrollPaused;
    private boolean lifecyclePaused;

    public PackMascotView(Context context) {
        super(context);
    }

    public PackMascotView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public void setMood(Mood mood) {
        if (this.mood == mood && animator != null) return;
        this.mood = mood;
        startAnimator();
        invalidate();
    }

    public Mood getMood() {
        return mood;
    }

    private void startAnimator() {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(mood == Mood.PAUSED ? 3200 : 1800);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            t = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
        updateAnimatorRunState();
    }

    /**
     * While the user is scrolling, Bo holds still: a constantly
     * redrawing view steals frames from the scroll on weak phones.
     */
    public void setScrollPaused(boolean paused) {
        if (scrollPaused == paused) return;
        scrollPaused = paused;
        updateAnimatorRunState();
    }

    /**
     * While the owning screen is stopped (the app is in the
     * background), Bo holds still: the animation loop must never
     * keep redrawing — or keep the choreographer waking — for a
     * window nobody can see.
     */
    public void setLifecyclePaused(boolean paused) {
        if (lifecyclePaused == paused) return;
        lifecyclePaused = paused;
        updateAnimatorRunState();
    }

    private void updateAnimatorRunState() {
        if (animator == null) return;
        if (scrollPaused || lifecyclePaused) {
            animator.pause();
        } else {
            animator.resume();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (animator == null) startAnimator();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    private float wave(float speed) {
        return (float) Math.sin(t * Math.PI * 2 * speed);
    }

    private float cycle(float speed) {
        float x = (t * speed) % 1f;
        return x;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float u = Math.min(w, h) / 100f; // unit: drawing is 100x100
        if (u <= 0) return;

        float cx = w / 2f;
        float baseY = h / 2f + 34 * u; // bottom of the box

        // Motion per mood.
        float squash = 1f;
        float stretchX = 1f;
        float jumpY = 0f;
        float tilt = 0f;
        switch (mood) {
            case IDLE:
                squash = 1f + 0.02f * wave(1);
                break;
            case LOADING:
                squash = 1f + 0.015f * wave(2);
                break;
            case PRESSING:
                float press = (float) Math.abs(Math.sin(t * Math.PI * 2));
                squash = 1f - 0.10f * press;
                stretchX = 1f + 0.05f * press;
                break;
            case PAUSED:
                tilt = 2f * wave(0.5f);
                break;
            case DONE:
                float jump = (float) Math.abs(Math.sin(t * Math.PI * 2));
                jumpY = -7f * u * jump;
                squash = 1f - 0.04f * jump;
                stretchX = 1f + 0.02f * jump;
                break;
            case ERROR:
                tilt = 5f * wave(3);
                break;
        }

        canvas.save();
        canvas.translate(cx, baseY + jumpY);
        canvas.rotate(tilt);
        canvas.scale(stretchX, squash);
        canvas.translate(-cx, -(baseY + jumpY));
        canvas.translate(0, jumpY);

        float boxW = 62 * u;
        float boxH = 44 * u;
        float boxX = cx - boxW / 2f;
        float boxY = baseY - boxH;

        // A file dropping in, while loading.
        if (mood == Mood.LOADING) {
            float drop = cycle(1); // 0..1
            float fw = 20 * u, fh = 26 * u;
            float fx = cx - fw / 2f;
            float fy = boxY - 34 * u + drop * 26 * u;
            float alpha = drop < 0.75f ? 1f : 1f - (drop - 0.75f) / 0.25f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(PAPER);
            paint.setAlpha((int) (255 * Math.max(0f, alpha)));
            rect.set(fx, fy, fx + fw, fy + fh);
            canvas.drawRoundRect(rect, 3 * u, 3 * u, paint);
            paint.setColor(LID);
            paint.setAlpha((int) (200 * Math.max(0f, alpha)));
            rect.set(fx + 4 * u, fy + 5 * u, fx + fw - 4 * u, fy + 8 * u);
            canvas.drawRoundRect(rect, 1.5f * u, 1.5f * u, paint);
            rect.set(fx + 4 * u, fy + 11 * u, fx + fw - 7 * u, fy + 14 * u);
            canvas.drawRoundRect(rect, 1.5f * u, 1.5f * u, paint);
            paint.setAlpha(255);
        }

        // Body.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(BODY);
        rect.set(boxX, boxY, boxX + boxW, baseY);
        canvas.drawRoundRect(rect, 9 * u, 9 * u, paint);
        // Shaded lower band, like a taped box seam.
        paint.setColor(BODY_DARK);
        rect.set(boxX, baseY - 10 * u, boxX + boxW, baseY);
        canvas.drawRoundRect(rect, 9 * u, 9 * u, paint);
        paint.setColor(BODY);
        rect.set(boxX, baseY - 14 * u, boxX + boxW, baseY - 9 * u);
        canvas.drawRect(rect, paint);

        // Lid: flaps while loading, pressed flat otherwise.
        float flap = 0f;
        if (mood == Mood.LOADING) {
            flap = (float) Math.abs(Math.sin(t * Math.PI * 2)) * 10 * u;
        }
        paint.setColor(LID);
        rect.set(boxX - 3 * u, boxY - 9 * u + (mood == Mood.LOADING ? -flap * 0.4f : 0),
                boxX + boxW + 3 * u, boxY + 3 * u);
        canvas.drawRoundRect(rect, 6 * u, 6 * u, paint);
        paint.setColor(LID_DARK);
        rect.set(cx - 5 * u, boxY - 9 * u + (mood == Mood.LOADING ? -flap * 0.4f : 0),
                cx + 5 * u, boxY + 3 * u);
        canvas.drawRect(rect, paint);

        // Face.
        float eyeY = boxY + 24 * u;
        float eyeDX = 13 * u;
        float eyeR = 3.2f * u;
        paint.setColor(INK);
        switch (mood) {
            case ERROR:
                drawXEye(canvas, cx - eyeDX, eyeY, u);
                drawXEye(canvas, cx + eyeDX, eyeY, u);
                break;
            case PRESSING:
                drawSqueezedEye(canvas, cx - eyeDX, eyeY, u, true);
                drawSqueezedEye(canvas, cx + eyeDX, eyeY, u, false);
                break;
            case DONE:
                drawHappyEye(canvas, cx - eyeDX, eyeY, u);
                drawHappyEye(canvas, cx + eyeDX, eyeY, u);
                break;
            case PAUSED:
                drawClosedEye(canvas, cx - eyeDX, eyeY, u);
                drawClosedEye(canvas, cx + eyeDX, eyeY, u);
                break;
            default:
                // Blink now and then while idle/loading.
                float blink = (t % 0.25f) < 0.03f ? 0.15f : 1f;
                paint.setStyle(Paint.Style.FILL);
                rect.set(cx - eyeDX - eyeR, eyeY - eyeR * blink,
                        cx - eyeDX + eyeR, eyeY + eyeR * blink);
                canvas.drawOval(rect, paint);
                rect.set(cx + eyeDX - eyeR, eyeY - eyeR * blink,
                        cx + eyeDX + eyeR, eyeY + eyeR * blink);
                canvas.drawOval(rect, paint);
                break;
        }

        // Mouth.
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(INK);
        paint.setStrokeWidth(2.4f * u);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float mouthY = boxY + 33 * u;
        path.reset();
        switch (mood) {
            case DONE:
                path.moveTo(cx - 7 * u, mouthY - 2 * u);
                path.quadTo(cx, mouthY + 6 * u, cx + 7 * u, mouthY - 2 * u);
                break;
            case ERROR:
                rect.set(cx - 3.5f * u, mouthY - 3.5f * u, cx + 3.5f * u, mouthY + 3.5f * u);
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawOval(rect, paint);
                path.reset();
                break;
            case PRESSING:
                path.moveTo(cx - 6 * u, mouthY);
                path.quadTo(cx - 3 * u, mouthY - 2.5f * u, cx, mouthY);
                path.quadTo(cx + 3 * u, mouthY + 2.5f * u, cx + 6 * u, mouthY);
                break;
            case PAUSED:
                path.moveTo(cx - 4 * u, mouthY);
                path.lineTo(cx + 4 * u, mouthY);
                break;
            default:
                path.moveTo(cx - 5 * u, mouthY - 1 * u);
                path.quadTo(cx, mouthY + 3.5f * u, cx + 5 * u, mouthY - 1 * u);
                break;
        }
        if (!path.isEmpty()) canvas.drawPath(path, paint);

        // Done: one arm up, wiping a sweat drop from the brow.
        if (mood == Mood.DONE) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(BODY_DARK);
            paint.setStrokeWidth(5 * u);
            paint.setStrokeCap(Paint.Cap.ROUND);
            float armSwing = wave(2) * 3 * u;
            canvas.drawLine(boxX + boxW - 2 * u, boxY + 16 * u,
                    boxX + boxW + 10 * u, boxY - 2 * u + armSwing, paint);
            // Sweat drop.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(SWEAT);
            float dx = boxX + boxW + 13 * u;
            float dy = boxY - 8 * u + armSwing;
            path.reset();
            path.moveTo(dx, dy - 6 * u);
            path.quadTo(dx + 4.5f * u, dy + 2 * u, dx, dy + 5 * u);
            path.quadTo(dx - 4.5f * u, dy + 2 * u, dx, dy - 6 * u);
            canvas.drawPath(path, paint);
        }

        // Pressing: little effort marks at the sides.
        if (mood == Mood.PRESSING) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(LID);
            paint.setStrokeWidth(2.2f * u);
            float off = (float) Math.abs(Math.sin(t * Math.PI * 2)) * 2 * u;
            canvas.drawLine(boxX - 8 * u - off, boxY + 10 * u, boxX - 13 * u - off, boxY + 6 * u, paint);
            canvas.drawLine(boxX + boxW + 8 * u + off, boxY + 10 * u, boxX + boxW + 13 * u + off, boxY + 6 * u, paint);
        }

        canvas.restore();
    }

    private void drawClosedEye(Canvas canvas, float x, float y, float u) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(INK);
        paint.setStrokeWidth(2.2f * u);
        paint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(x - 4 * u, y, x + 4 * u, y, paint);
    }

    private void drawHappyEye(Canvas canvas, float x, float y, float u) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(INK);
        paint.setStrokeWidth(2.4f * u);
        paint.setStrokeCap(Paint.Cap.ROUND);
        rect.set(x - 4.5f * u, y - 1 * u, x + 4.5f * u, y + 6 * u);
        canvas.drawArc(rect, 180, 180, false, paint);
    }

    private void drawSqueezedEye(Canvas canvas, float x, float y, float u, boolean left) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(INK);
        paint.setStrokeWidth(2.4f * u);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float d = left ? 1 : -1;
        canvas.drawLine(x - 4 * u * d, y - 3.5f * u, x + 4 * u * d, y, paint);
        canvas.drawLine(x - 4 * u * d, y + 3.5f * u, x + 4 * u * d, y, paint);
    }

    private void drawXEye(Canvas canvas, float x, float y, float u) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(INK);
        paint.setStrokeWidth(2.4f * u);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float r = 3.8f * u;
        canvas.drawLine(x - r, y - r, x + r, y + r, paint);
        canvas.drawLine(x - r, y + r, x + r, y - r, paint);
    }
}

package com.cjd.ziijhaypack;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * The family mini mascot in Pack by CJVFX, drawn from her bundled
 * portraits (base smile and proud) with canvas transforms only.
 *
 * She is CARRYING A PARCEL — a drawn family-style box held in
 * front of her, as if it were something precious. While a pack is
 * read, files drop into the open parcel; while it is squeezed,
 * the parcel bounces gently in her arms, she strains a little,
 * and the blue sealing tape draws itself across the lid; when
 * the job is done she jumps, proud, over the sealed parcel.
 *
 * Moods follow the job:
 *   IDLE     gentle bob, parcel held, small leg kicks
 *   LOADING  files dropping into the open parcel
 *   PRESSING parcel bounce, strain squash, tape sealing
 *   PAUSED   slow bob
 *   DONE     proud portrait, happy jump, sealed parcel
 *   ERROR    dizzy wobble, sweat drop
 */
public class PackMascotView extends View {

    public enum Mood { IDLE, LOADING, PRESSING, PAUSED, DONE, ERROR }

    private static final int BOX = Color.rgb(0xF7, 0xC5, 0x6B);
    private static final int BOX_DARK = Color.rgb(0xE8, 0xA9, 0x3D);
    private static final int TAPE = Color.rgb(0x00, 0x7A, 0xFF);
    private static final int TAPE_DARK = Color.rgb(0x0A, 0x84, 0xFF);
    private static final int INK = Color.rgb(0x2B, 0x21, 0x18);
    private static final int PAPER = Color.rgb(0xFF, 0xFF, 0xFF);
    private static final int SWEAT = Color.rgb(0x64, 0xD2, 0xFF);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();

    private Bitmap bmpBase;
    private Bitmap bmpProud;

    private Mood mood = Mood.IDLE;
    private ValueAnimator animator;
    private float t = 0f; // 0..1 loop
    private boolean scrollPaused;
    private boolean lifecyclePaused;

    public PackMascotView(Context context) {
        super(context);
        init();
    }

    public PackMascotView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        bmpBase = BitmapFactory.decodeResource(getResources(), R.drawable.mini_base);
        bmpProud = BitmapFactory.decodeResource(getResources(), R.drawable.mini_proud);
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
     * While the user is scrolling, she holds still: a constantly
     * redrawing view steals frames from the scroll on weak phones.
     */
    public void setScrollPaused(boolean paused) {
        if (scrollPaused == paused) return;
        scrollPaused = paused;
        updateAnimatorRunState();
    }

    /**
     * While the owning screen is stopped (the app is in the
     * background), she holds still: the animation loop must never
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
        return (t * speed) % 1f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0 || bmpBase == null) return;

        // Motion per mood.
        float bob = 0f;
        float squash = 1f;
        float jumpY = 0f;
        float tilt = 0f;
        switch (mood) {
            case IDLE:
                bob = wave(1) * h * 0.008f;
                break;
            case LOADING:
                bob = wave(2) * h * 0.006f;
                break;
            case PRESSING:
                float press = (float) Math.abs(Math.sin(t * Math.PI * 2));
                squash = 1f - 0.035f * press;
                tilt = 1.2f;
                break;
            case PAUSED:
                bob = wave(0.5f) * h * 0.006f;
                break;
            case DONE:
                float jump = (float) Math.abs(Math.sin(t * Math.PI * 2));
                jumpY = -h * 0.045f * jump;
                squash = 1f - 0.02f * jump;
                break;
            case ERROR:
                tilt = 4f * wave(3);
                break;
        }

        float baseY = h * 0.97f + bob + jumpY;

        // Soft ground shadow.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x1A000000);
        rect.set(w * 0.14f, h * 0.955f, w * 0.86f, h * 0.995f);
        canvas.drawOval(rect, paint);

        // Her portrait, feet on the baseline, strain squash and
        // all applied around the feet.
        float charH = h * 0.95f;
        float charW = charH * (bmpBase.getWidth() / (float) bmpBase.getHeight());
        if (charW > w * 0.96f) {
            charW = w * 0.96f;
            charH = charW * (bmpBase.getHeight() / (float) bmpBase.getWidth());
        }
        RectF dst = new RectF(w / 2f - charW / 2f, baseY - charH, w / 2f + charW / 2f, baseY);
        canvas.save();
        canvas.translate(dst.centerX(), baseY);
        canvas.rotate(tilt);
        canvas.scale(1f, squash);
        canvas.translate(-dst.centerX(), -baseY);
        Bitmap bmp = mood == Mood.DONE ? bmpProud : bmpBase;
        if (bmp == null) bmp = bmpBase;
        drawFigure(canvas, bmp, dst);
        canvas.restore();

        drawParcel(canvas, w, h, baseY, dst);
        if (mood == Mood.ERROR) drawSweat(canvas, dst);
    }

    /** Two clipped slices, as in the family mascot views: her
     *  legs kick a little while the upper slice hides the seam. */
    private void drawFigure(Canvas canvas, Bitmap bmp, RectF dst) {
        float seam = 0.745f;
        float seamY = dst.top + dst.height() * seam;
        float kick = 0f;
        if (mood == Mood.IDLE) kick = (float) Math.sin(t * Math.PI * 4) * 2.2f;
        else if (mood == Mood.DONE) kick = (float) Math.sin(t * Math.PI * 4) * 3.0f;
        else if (mood == Mood.PRESSING) kick = (float) Math.sin(t * Math.PI * 2) * 1.2f;
        Rect src = new Rect(0, 0, bmp.getWidth(), bmp.getHeight());
        if (kick == 0f) {
            canvas.drawBitmap(bmp, src, dst, bitmapPaint);
            return;
        }
        canvas.save();
        canvas.clipRect(dst.left - dst.width() * 0.1f, seamY,
                dst.right + dst.width() * 0.1f, dst.bottom + dst.height() * 0.05f);
        canvas.rotate(kick, dst.centerX(), seamY);
        canvas.drawBitmap(bmp, src, dst, bitmapPaint);
        canvas.restore();
        canvas.save();
        canvas.clipRect(dst.left - dst.width() * 0.1f, dst.top - dst.height() * 0.02f,
                dst.right + dst.width() * 0.1f, seamY + dst.height() * 0.02f);
        canvas.drawBitmap(bmp, src, dst, bitmapPaint);
        canvas.restore();
    }

    /** The parcel in her arms: a warm family-style box with a blue
     *  tape cross, held at her base. PRESSING bounces it and draws
     *  the sealing tape across; LOADING opens it for the files
     *  dropping in; DONE shows it sealed with a round stamp. */
    private void drawParcel(Canvas canvas, float w, float h, float baseY, RectF her) {
        float pw = her.width() * 0.54f;
        float ph = pw * 0.66f;
        float px = w / 2f - pw / 2f;
        float bounce = 0f;
        if (mood == Mood.PRESSING) {
            bounce = -(float) Math.abs(Math.sin(t * Math.PI * 2)) * ph * 0.10f;
        } else if (mood == Mood.DONE) {
            bounce = -(float) Math.abs(Math.sin(t * Math.PI * 2)) * ph * 0.05f;
        }
        float py = baseY - ph + bounce;

        // Files dropping in while loading.
        if (mood == Mood.LOADING) {
            float drop = cycle(1);
            float fw = pw * 0.30f, fh = fw * 1.28f;
            float fx = w / 2f - fw / 2f;
            float fy = py - ph * 1.15f + drop * ph * 0.95f;
            float alpha = drop < 0.75f ? 1f : 1f - (drop - 0.75f) / 0.25f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(PAPER);
            paint.setAlpha((int) (255 * Math.max(0f, alpha)));
            rect.set(fx, fy, fx + fw, fy + fh);
            canvas.drawRoundRect(rect, fw * 0.12f, fw * 0.12f, paint);
            paint.setColor(TAPE);
            paint.setAlpha((int) (200 * Math.max(0f, alpha)));
            rect.set(fx + fw * 0.16f, fy + fh * 0.16f, fx + fw * 0.84f, fy + fh * 0.28f);
            canvas.drawRoundRect(rect, fw * 0.05f, fw * 0.05f, paint);
            rect.set(fx + fw * 0.16f, fy + fh * 0.40f, fx + fw * 0.70f, fy + fh * 0.52f);
            canvas.drawRoundRect(rect, fw * 0.05f, fw * 0.05f, paint);
            paint.setAlpha(255);
        }

        // Parcel body.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(BOX);
        rect.set(px, py, px + pw, py + ph);
        canvas.drawRoundRect(rect, pw * 0.09f, pw * 0.09f, paint);
        paint.setColor(BOX_DARK);
        rect.set(px, py + ph * 0.72f, px + pw, py + ph);
        canvas.drawRoundRect(rect, pw * 0.09f, pw * 0.09f, paint);
        paint.setColor(BOX);
        rect.set(px, py + ph * 0.60f, px + pw, py + ph * 0.78f);
        canvas.drawRect(rect, paint);

        // Lid: open while loading, shut otherwise.
        float lidLift = mood == Mood.LOADING
                ? (0.35f + 0.10f * (float) Math.abs(Math.sin(t * Math.PI * 2))) : 0f;
        paint.setColor(TAPE);
        rect.set(px - pw * 0.03f, py - ph * 0.16f - lidLift * ph * 0.35f,
                px + pw * 1.03f, py + ph * 0.10f - lidLift * ph * 0.35f);
        canvas.drawRoundRect(rect, pw * 0.06f, pw * 0.06f, paint);

        // Sealing tape across the lid: drawn progressively while
        // PRESSING, complete when DONE, absent otherwise.
        float seal = mood == Mood.PRESSING ? cycle(1) : (mood == Mood.DONE ? 1f : 0f);
        if (seal > 0f) {
            paint.setColor(TAPE_DARK);
            float sx = px + pw * 0.08f;
            float ex = px + pw * 0.08f + (pw * 0.84f) * seal;
            rect.set(sx, py - ph * 0.055f, ex, py + ph * 0.045f);
            canvas.drawRoundRect(rect, ph * 0.05f, ph * 0.05f, paint);
            // The vertical tape strip once the cross is done.
            if (seal >= 1f) {
                rect.set(w / 2f - pw * 0.055f, py, w / 2f + pw * 0.055f, py + ph * 0.94f);
                canvas.drawRoundRect(rect, pw * 0.05f, pw * 0.05f, paint);
            }
        }

        // DONE: a round blue stamp on the parcel — sealed and checked.
        if (mood == Mood.DONE) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(TAPE_DARK);
            float sx = px + pw * 0.80f, sy = py + ph * 0.60f, sr = pw * 0.115f;
            canvas.drawCircle(sx, sy, sr, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(PAPER);
            paint.setStrokeWidth(sr * 0.34f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(sx - sr * 0.5f, sy, sx - sr * 0.12f, sy + sr * 0.42f, paint);
            canvas.drawLine(sx - sr * 0.12f, sy + sr * 0.42f, sx + sr * 0.55f, sy - sr * 0.42f, paint);
        }
    }

    /** A drawn sweat drop at her temple for the ERROR mood. */
    private void drawSweat(Canvas canvas, RectF her) {
        float u = her.width() / 100f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(SWEAT);
        float dx = her.right - 15 * u;
        float dy = her.top + 22 * u + wave(3) * 2 * u;
        path.reset();
        path.moveTo(dx, dy - 6 * u);
        path.quadTo(dx + 4.5f * u, dy + 2 * u, dx, dy + 5 * u);
        path.quadTo(dx - 4.5f * u, dy + 2 * u, dx, dy - 6 * u);
        canvas.drawPath(path, paint);
    }
}

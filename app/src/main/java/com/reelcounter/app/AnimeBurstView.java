package com.reelcounter.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.Random;

/**
 * A transparent, non-interactive overlay that paints a short manga/anime-style
 * "power-up" burst at a point: radial speed lines, a spiky impact star, an
 * expanding shockwave ring, and flying spark particles. Original artwork — no
 * third-party characters.
 */
public class AnimeBurstView extends View {

    private static final int[] PALETTE = {
            0xFFFFD60A, // energy yellow
            0xFFFF7A00, // orange
            0xFFFFFFFF, // white flash
            0xFFF72FA0, // brand pink
            0xFF7B2FF7, // brand purple
    };

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path star = new Path();
    private final Random rnd = new Random();

    private android.graphics.Bitmap hero;   // character art, drawn on top
    private android.graphics.Bitmap boom;   // impact star, drawn behind the hero
    private float cx, cy;
    private float progress = -1f;      // -1 == idle
    private int color = 0xFFFFD60A;
    private final float[] sparkAngle = new float[12];
    private final float[] sparkSpeed = new float[12];
    private ValueAnimator animator;

    public AnimeBurstView(Context c) {
        super(c);
        init();
    }

    public AnimeBurstView(Context c, AttributeSet a) {
        super(c, a);
        init();
    }

    private void init() {
        setClickable(false);
        setFocusable(false);
    }

    /** Optional: a character image that pops on top of the burst. */
    public void setHero(android.graphics.Bitmap bmp) {
        this.hero = bmp;
    }

    /** Optional: an impact-star image drawn as a backdrop behind the hero. */
    public void setBoom(android.graphics.Bitmap bmp) {
        this.boom = bmp;
    }

    /** Fire a burst centred at (x, y) in this view's coordinates. */
    public void burst(float x, float y) {
        cx = x;
        cy = y;
        color = PALETTE[rnd.nextInt(PALETTE.length)];
        for (int i = 0; i < sparkAngle.length; i++) {
            sparkAngle[i] = (float) (rnd.nextFloat() * Math.PI * 2);
            sparkSpeed[i] = 0.6f + rnd.nextFloat() * 0.8f;
        }
        if (animator != null) {
            animator.cancel();
        }
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(640);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (progress < 0f || progress > 1f) {
            return;
        }
        float p = progress;
        int alpha = (int) (255 * (1f - p));
        float maxR = Math.min(getWidth(), getHeight()) * 0.42f;

        // Impact-star backdrop (behind everything), spins and scales up
        if (boom != null) {
            float s = 0.35f + 0.95f * p;
            float half = maxR * 1.9f * s / 2f;
            canvas.save();
            canvas.rotate(p * 22f, cx, cy);
            paint.setStyle(Paint.Style.FILL);
            paint.setAlpha((int) (255 * (1f - p) * 0.95f));
            canvas.drawBitmap(boom, null,
                    new android.graphics.RectF(cx - half, cy - half, cx + half, cy + half), paint);
            paint.setAlpha(255);
            canvas.restore();
        }

        // Shockwave ring
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(3) * (1f - p) + dp(1));
        paint.setColor(withAlpha(0xFFFFFFFF, (int) (alpha * 0.9f)));
        canvas.drawCircle(cx, cy, maxR * (0.25f + 0.75f * p), paint);

        // Radial speed lines
        int lines = 18;
        float inner = maxR * (0.18f + 0.35f * p);
        float outer = maxR * (0.4f + 0.6f * p);
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < lines; i++) {
            double ang = (Math.PI * 2 / lines) * i + p * 0.3;
            float sx = cx + (float) Math.cos(ang) * inner;
            float sy = cy + (float) Math.sin(ang) * inner;
            float ex = cx + (float) Math.cos(ang) * outer;
            float ey = cy + (float) Math.sin(ang) * outer;
            paint.setStrokeWidth((i % 2 == 0 ? dp(4) : dp(2)) * (1f - p * 0.7f));
            paint.setColor(withAlpha(i % 2 == 0 ? color : 0xFFFFFFFF, alpha));
            canvas.drawLine(sx, sy, ex, ey, paint);
        }

        // Spiky impact star
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(color, (int) (alpha * 0.85f)));
        float starR = maxR * (0.1f + 0.28f * p);
        buildStar(cx, cy, starR, starR * 0.45f, 10, p * 40f);
        canvas.drawPath(star, paint);

        // Spark particles
        for (int i = 0; i < sparkAngle.length; i++) {
            float dist = maxR * 0.9f * p * sparkSpeed[i];
            float px = cx + (float) Math.cos(sparkAngle[i]) * dist;
            float py = cy + (float) Math.sin(sparkAngle[i]) * dist;
            paint.setColor(withAlpha(i % 2 == 0 ? color : 0xFFFFD60A, alpha));
            canvas.drawCircle(px, py, dp(3) * (1f - p), paint);
        }

        // Optional licensed hero image: pops up with an overshoot and fades.
        if (hero != null) {
            float scale = (p < 0.3f) ? (p / 0.3f) * 1.15f : 1.15f - 0.15f * ((p - 0.3f) / 0.7f);
            float size = Math.min(getWidth(), getHeight()) * 0.42f * scale;
            float half = size / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setAlpha((int) (255 * (1f - p * p)));
            android.graphics.RectF dst =
                    new android.graphics.RectF(cx - half, cy - half - dp(20), cx + half, cy + half - dp(20));
            canvas.drawBitmap(hero, null, dst, paint);
            paint.setAlpha(255);
        }
    }

    private void buildStar(float x, float y, float rOuter, float rInner, int points, float rotDeg) {
        star.reset();
        double rot = Math.toRadians(rotDeg);
        for (int i = 0; i < points * 2; i++) {
            float r = (i % 2 == 0) ? rOuter : rInner;
            double ang = rot + Math.PI * i / points;
            float px = x + (float) Math.cos(ang) * r;
            float py = y + (float) Math.sin(ang) * r;
            if (i == 0) {
                star.moveTo(px, py);
            } else {
                star.lineTo(px, py);
            }
        }
        star.close();
    }

    private int withAlpha(int argb, int alpha) {
        alpha = Math.max(0, Math.min(255, alpha));
        return (alpha << 24) | (argb & 0x00FFFFFF);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent event) {
        return false; // never intercept touches
    }
}

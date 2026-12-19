package io.github.sumyabazar1.weather;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.Choreographer;
import android.view.View;
import java.util.Random;

/**
 * Local: the weather now drawn over the backdrop (the same view as on the Home screens). Rain or drizzle falls, clouds drift,
 * fog hangs low, snow sways down, thunder flashes now and then; a clear sky draws nothing. Runs at about 30 frames a
 * second only while Home is in front (start/stop), with a few dozen shapes, so it costs little on a TV box.
 */
public final class WeatherEffects extends View implements Choreographer.FrameCallback {

    private static final int NONE = 0, CLOUDS_LIGHT = 1, CLOUDS = 2, FOG = 3, DRIZZLE = 4, RAIN = 5, HEAVY = 6, SNOW = 7, THUNDER = 8;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random();
    private int mode = NONE;
    private boolean running;
    private long last;
    private boolean odd;
    /** Drops or flakes: x, y, speed, length or size, sway phase. */
    private float[][] drops = new float[0][];
    private boolean seeded;
    private final float[][] clouds = new float[4][];
    private float fogShift;
    private long nextFlash;
    private float flash;
    /** One cloud shader per radius and one fog shader per height, moved rather than rebuilt every frame. */
    private final RadialGradient[] cloudShaders = new RadialGradient[4];
    private LinearGradient fogShader;
    private int fogHeight;
    private final android.graphics.Matrix move = new android.graphics.Matrix();

    public WeatherEffects(Context context, AttributeSet attrs) {
        super(context, attrs);
        setWillNotDraw(false);
    }

    /** A WMO weather code (Open-Meteo), or -1 for none. */
    void setWeather(int code) {
        int m = code < 0 || code <= 1 ? NONE
                : code == 2 ? CLOUDS_LIGHT
                : code == 3 ? CLOUDS
                : code == 45 || code == 48 ? FOG
                : code >= 51 && code <= 57 ? DRIZZLE
                : code == 65 || code == 67 || code == 82 ? HEAVY
                : (code >= 61 && code <= 66) || (code >= 80 && code <= 81) ? RAIN
                : (code >= 71 && code <= 77) || code == 85 || code == 86 ? SNOW
                : code >= 95 ? THUNDER : CLOUDS;
        if (m == mode) return;
        mode = m;
        drops = new float[0][];
        clouds[0] = null;
        cloudShaders[0] = null;
        seeded = false;
        invalidate();
        if (running && m != NONE) schedule();
    }

    void start() {
        if (running) return;
        running = true;
        last = 0;
        if (mode != NONE) schedule();
    }

    void stop() {
        running = false;
        Choreographer.getInstance().removeFrameCallback(this);
    }

    private void schedule() {
        Choreographer.getInstance().removeFrameCallback(this);
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        if (!running || mode == NONE) return;
        Choreographer.getInstance().postFrameCallback(this);
        odd = !odd;
        if (odd) return;   // about 30 frames a second is plenty for weather
        float dt = last == 0 ? 0.033f : Math.min(0.1f, (frameTimeNanos - last) / 1e9f);
        last = frameTimeNanos;
        step(dt);
        invalidate();
    }

    private void step(float dt) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        float s = h / 1080f;
        if (!seeded) {
            seeded = true;
            seed(w, h, s);
        }
        if (mode == SNOW) {
            for (float[] d : drops) {
                d[1] += d[2] * dt;
                d[4] += dt;
                d[0] += (float) Math.sin(d[4]) * 20 * s * dt;
                if (d[1] > h) reset(d, w, h, s, false);
            }
        } else if (mode >= DRIZZLE) {
            for (float[] d : drops) {
                d[1] += d[2] * dt;
                d[0] -= d[2] * 0.18f * dt;
                if (d[1] > h || d[0] < -20) reset(d, w, h, s, false);
            }
        }
        if (clouds[0] != null) for (float[] c : clouds) {
            c[0] += c[2] * dt;
            if (c[0] - c[3] > w) c[0] = -c[3];
        }
        fogShift += dt * 18 * s;
        if (mode == THUNDER) {
            long now = System.currentTimeMillis();
            if (nextFlash == 0) nextFlash = now + 4000 + random.nextInt(8000);
            if (now >= nextFlash) {
                flash = 1f;
                nextFlash = now + 6000 + random.nextInt(12000);
            }
            flash = Math.max(0f, flash - dt * 3.5f);
        }
    }

    private void seed(int w, int h, float s) {
        int n = mode == HEAVY || mode == THUNDER ? 150 : mode == RAIN ? 100 : mode == DRIZZLE ? 55 : mode == SNOW ? 70 : 0;
        drops = new float[n][];
        for (int i = 0; i < n; i++) {
            drops[i] = new float[5];
            reset(drops[i], w, h, s, true);
        }
        if (mode != NONE) {
            for (int i = 0; i < clouds.length; i++) {
                float r = (260 + random.nextInt(240)) * s;
                clouds[i] = new float[] {random.nextInt(w), (40 + random.nextInt(260)) * s, (8 + random.nextInt(14)) * s, r};
            }
        }
    }

    private void reset(float[] d, int w, int h, float s, boolean anywhere) {
        d[0] = random.nextInt(w + (int) (200 * s));
        d[1] = anywhere ? random.nextInt(h) : -random.nextInt((int) (120 * s) + 1);
        if (mode == SNOW) {
            d[2] = (40 + random.nextInt(50)) * s;
            d[3] = (2 + random.nextInt(4)) * s;
        } else {
            d[2] = (mode == DRIZZLE ? 700 : 1100 + random.nextInt(500)) * s;
            d[3] = (mode == DRIZZLE ? 14 : 24 + random.nextInt(18)) * s;
        }
        d[4] = random.nextFloat() * 6f;
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (mode == NONE) return;
        int w = getWidth(), h = getHeight();
        if (clouds[0] != null) {
            int a = mode == CLOUDS_LIGHT ? 34 : mode == FOG ? 20 : 58;
            for (int i = 0; i < clouds.length; i++) {
                float[] c = clouds[i];
                if (cloudShaders[i] == null) {
                    cloudShaders[i] = new RadialGradient(0, 0, c[3], (a << 24) | 0xE6EAF0, 0x00E6EAF0, Shader.TileMode.CLAMP);
                }
                move.setTranslate(c[0], c[1]);
                cloudShaders[i].setLocalMatrix(move);
                paint.setShader(cloudShaders[i]);
                canvas.drawOval(c[0] - c[3], c[1] - c[3] * 0.45f, c[0] + c[3], c[1] + c[3] * 0.45f, paint);
            }
            paint.setShader(null);
        }
        if (mode == FOG) {
            float y = h * 0.55f + (float) Math.sin(fogShift / 120f) * 20;
            if (fogShader == null || fogHeight != h) {
                fogHeight = h;
                fogShader = new LinearGradient(0, -h * 0.25f, 0, h * 0.3f,
                        new int[] {0x00D8DEE6, 0x40D8DEE6, 0x00D8DEE6}, null, Shader.TileMode.CLAMP);
            }
            move.setTranslate(0, y);
            fogShader.setLocalMatrix(move);
            paint.setShader(fogShader);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        }
        if (mode == SNOW) {
            paint.setColor(0xCCFFFFFF);
            for (float[] d : drops) canvas.drawCircle(d[0], d[1], d[3], paint);
        } else if (mode >= DRIZZLE) {
            paint.setColor(mode == DRIZZLE ? 0x55C8DCFF : 0x70C8DCFF);
            paint.setStrokeWidth(Math.max(1f, h / 900f));
            for (float[] d : drops) canvas.drawLine(d[0], d[1], d[0] - d[3] * 0.18f, d[1] + d[3], paint);
        }
        if (flash > 0f) {
            paint.setColor(((int) (flash * 70) << 24) | 0xFFFFFF);
            canvas.drawRect(0, 0, w, h, paint);
        }
    }
}

package app.campusconnect.wifi;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * The connect screen: a gold engraved medallion (the fine line pattern used on banknotes) that glows
 * and fills up while connecting, with the message under it.
 */
class Stage extends View {
    static final int IDLE = 0, WORKING = 1, DONE = 2, FAILED = 3;
    static final int TOP = Color.rgb(74, 14, 37), BOTTOM = Color.rgb(22, 4, 11);
    static final int GOLD = Color.rgb(232, 200, 146), PEARL = Color.rgb(250, 240, 232), MIST = Color.rgb(214, 186, 190);

    private final float dp;
    private final boolean still;        // the phone has animations turned off
    private final Typeface display, text;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint back = new Paint();
    private final Paint image = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF box = new RectF();
    private Bitmap outer, inner;

    private int state = IDLE;
    private String title = "", big = "", body = "";
    private float target, progress, light, radius;
    private long last, changed;
    private float spin;

    Stage(Context c, float density, Typeface display, Typeface text, boolean still) {
        super(c);
        this.dp = density;
        this.display = display;
        this.text = text;
        this.still = still;
        setClickable(true);
    }

    void set(int state, String title, String big, String body, float progress) {
        if (state != this.state) changed = SystemClock.uptimeMillis();
        this.state = state;
        this.title = title;
        this.big = big;
        this.body = body;
        this.target = progress;
        if (state != DONE && progress < this.progress) this.progress = progress;
        setContentDescription(title + ". " + big + " " + body);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (w == 0 || h == 0) return;
        back.setShader(new LinearGradient(0, 0, 0, h, TOP, BOTTOM, Shader.TileMode.CLAMP));
        int size = Math.round(w * 0.84f);
        // Drawn once into pictures, then only turned, so it stays smooth on budget phones
        outer = engrave(size, 0.845f, 0.085f, 22, 9);
        inner = engrave(size, 0.625f, 0.075f, 14, 8);
    }

    private Bitmap engrave(int size, float mid, float wave, int petals, int lines) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(0.75f * dp);
        float r = size / 2f;
        for (int k = 0; k < lines; k++) {
            Path path = new Path();
            double shift = 2 * Math.PI * k / lines;
            for (int i = 0; i <= 1080; i++) {
                double a = 2 * Math.PI * i / 1080;
                double d = r * (mid + wave * Math.sin(petals * a + shift) * (0.72 + 0.28 * Math.cos(petals / 2 * a)));
                float x = (float) (r + d * Math.cos(a)), y = (float) (r + d * Math.sin(a));
                if (i == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            path.close();
            p.setColor(k % 3 == 0 ? PEARL : GOLD);
            p.setAlpha(k % 3 == 0 ? 120 : 165);
            c.drawPath(path, p);
        }
        return b;
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (outer == null) return;
        long now = SystemClock.uptimeMillis();
        float dt = last == 0 ? 0.016f : Math.min(0.05f, (now - last) / 1000f);
        last = now;

        float lightTo = state == FAILED ? 0.25f : state == IDLE ? 0.62f : 1f;
        float ease = still ? 1f : 1 - (float) Math.exp(-dt * 4);
        progress += (target - progress) * ease;
        light += (lightTo - light) * ease;
        if (!still) spin += dt * (state == WORKING ? 26 : state == FAILED ? 0 : 5);
        float beat = still ? 0.5f : 0.5f + 0.5f * (float) Math.sin(now / (state == WORKING ? 420.0 : 1100.0));

        c.drawRect(0, 0, w, h, back);

        // Text is measured first, so the medallion takes the space that is left
        float side = 32 * dp;
        List<String> t = wrap(title, display, 34 * dp, w - 2 * side);
        List<String> m = wrap(body, text, 17 * dp, w - 2 * side);
        float textHeight = t.size() * 40 * dp + (big.isEmpty() ? 0 : 66 * dp) + m.size() * 25 * dp + 10 * dp;
        float fit = Math.min(w * 0.42f, (h - textHeight - 78 * dp) / 2);
        fit = Math.max(fit, 60 * dp);
        radius = radius == 0 ? fit : radius + (fit - radius) * ease;
        float r = radius, cx = w / 2f;
        float cy = (h - (2 * r + 34 * dp + textHeight)) / 2 + r;

        // Glow
        float reach = r * (1.45f + 0.12f * beat * light);
        glow.setShader(new RadialGradient(cx, cy, reach,
                new int[]{Color.argb(Math.round(170 * light), 236, 150, 120), Color.argb(Math.round(70 * light), 200, 70, 95), Color.argb(0, 120, 20, 50)},
                new float[]{0.25f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, reach, glow);

        // One wave of light spreads out on success
        float since = (now - changed) / 1400f;
        if (state == DONE && since < 1 && !still) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * dp);
            paint.setColor(GOLD);
            paint.setAlpha(Math.round(200 * (1 - since)));
            c.drawCircle(cx, cy, r * (1 + 0.6f * since), paint);
        }

        image.setAlpha(Math.round(70 + 185 * light));
        turn(c, outer, cx, cy, r, spin);
        turn(c, inner, cx, cy, r, -spin * 1.4f);

        // Progress ring
        float ring = r * 0.735f;
        box.set(cx - ring, cy - ring, cx + ring, cy + ring);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(1.2f * dp);
        paint.setColor(GOLD);
        paint.setAlpha(80);
        c.drawCircle(cx, cy, ring, paint);
        if (state == WORKING || state == DONE) {
            paint.setStrokeWidth(3.5f * dp);
            paint.setAlpha(255);
            c.drawArc(box, -90, 360 * progress, false, paint);
            if (state == WORKING && !still) {       // a spark running round the ring
                float head = now % 1800 / 1800f * 360;
                paint.setColor(PEARL);
                for (int i = 0; i < 20; i++) {
                    paint.setAlpha(Math.round(230 * (1 - i / 20f) * (1 - i / 20f)));
                    c.drawArc(box, head - i * 3, 3, false, paint);
                }
            }
        }

        // Centre
        float disc = r * 0.5f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(48, 8, 24));
        c.drawCircle(cx, cy, disc, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.4f * dp);
        paint.setColor(GOLD);
        c.drawCircle(cx, cy, disc, paint);
        mark(c, cx, cy, disc, now);

        // Words
        float y = cy + r + 34 * dp;
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        y = lines(c, t, display, 34 * dp, 40 * dp, PEARL, cx, y);
        if (!big.isEmpty()) {
            List<String> one = new ArrayList<String>();
            one.add(big);
            y = lines(c, one, display, 54 * dp, 66 * dp, GOLD, cx, y);
        }
        lines(c, m, text, 17 * dp, 25 * dp, MIST, cx, y + 10 * dp);

        if (!still) postInvalidateOnAnimation();
    }

    private void turn(Canvas c, Bitmap b, float cx, float cy, float r, float angle) {
        c.save();
        c.rotate(angle, cx, cy);
        box.set(cx - r, cy - r, cx + r, cy + r);
        c.drawBitmap(b, null, box, image);
        c.restore();
    }

    private void mark(Canvas c, float cx, float cy, float d, long now) {
        paint.setStrokeWidth(d * 0.1f);
        paint.setColor(GOLD);
        if (state == DONE) {
            Path p = new Path();
            p.moveTo(cx - d * 0.38f, cy + d * 0.03f);
            p.lineTo(cx - d * 0.1f, cy + d * 0.3f);
            p.lineTo(cx + d * 0.42f, cy - d * 0.27f);
            paint.setStrokeJoin(Paint.Join.ROUND);
            c.drawPath(p, paint);
            return;
        }
        float base = cy + d * 0.38f;
        for (int i = 0; i < 3; i++) {
            float a = d * (0.3f + i * 0.25f);
            boolean lit = state != WORKING || still || now % 1600 / 400 > i;
            paint.setAlpha(state == FAILED ? 110 : lit ? 255 : 70);
            box.set(cx - a, base - a, cx + a, base + a);
            c.drawArc(box, 225, 90, false, paint);
        }
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.FILL);
        c.drawCircle(cx, base, d * 0.08f, paint);
    }

    private float lines(Canvas c, List<String> list, Typeface f, float size, float step, int color, float cx, float y) {
        paint.setTypeface(f);
        paint.setTextSize(size);
        paint.setColor(color);
        for (String s : list) {
            y += step;
            c.drawText(s, cx, y - step * 0.25f, paint);
        }
        return y;
    }

    private List<String> wrap(String s, Typeface f, float size, float width) {
        List<String> out = new ArrayList<String>();
        paint.setTypeface(f);
        paint.setTextSize(size);
        String line = "";
        for (String word : s.split(" ")) {
            String next = line.isEmpty() ? word : line + " " + word;
            if (!line.isEmpty() && paint.measureText(next) > width) {
                out.add(line);
                line = word;
            } else {
                line = next;
            }
        }
        if (!line.isEmpty()) out.add(line);
        return out;
    }
}

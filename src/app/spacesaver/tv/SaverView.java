package app.spacesaver.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.text.format.DateFormat;
import android.app.ActivityManager;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Random NASA slideshow: slow zoom and pan, 3 s cross-fade, small caption bottom-left,
 * the time (no date) top-right. Dark scrims keep the text readable on bright pictures.
 */
class SaverView extends View {
    private static final long SLIDE_MS = 60_000, FADE_MS = 3_000;
    private static final int FRAME_MS = 50;                        // 20 fps is plenty for a slow zoom
    private static final double TAU = Math.PI * 2;

    private static final class Slide {
        Bitmap bmp; String title = "", body = "";
        long start; float z0, z1, px0, px1, py0, py1;
        StaticLayout bodyLayout, titleLayout;
    }

    private final Deck deck;
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final Random rnd = new Random();
    private final ArrayDeque<String> recent = new ArrayDeque<>();   // touched by the loader thread only
    private volatile Slide pending;
    private volatile boolean loading, ended;
    private long retryAt;
    private Slide cur, old;
    private StaticLayout waitLayout;
    private long fadeStart;

    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final Paint scrim = new Paint(), scrim2 = new Paint();
    private final TextPaint timeP = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final TextPaint titleP = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final TextPaint bodyP = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Calendar cal = Calendar.getInstance();
    private long lastMinute = -1;
    private String timeStr = "";
    private int sizedFor = -1;
    private boolean lowMemory, is24;                         // low-RAM TVs decode at half size

    SaverView(Context c, Deck deck) {
        super(c);
        this.deck = deck;
        timeP.setTypeface(font(c, "Manrope-ExtraLight.ttf", "sans-serif-thin"));
        titleP.setTypeface(font(c, "Manrope-Medium.ttf", "sans-serif-medium"));
        bodyP.setTypeface(font(c, "Manrope-Light.ttf", "sans-serif-light"));
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        lowMemory = am != null && (am.isLowRamDevice() || am.getMemoryClass() < 128);
        is24 = DateFormat.is24HourFormat(c);
    }

    private static Typeface font(Context c, String file, String fallback) {
        try { return Typeface.createFromAsset(c.getAssets(), "fonts/" + file); }
        catch (Exception e) { return Typeface.create(fallback, Typeface.NORMAL); }
    }

    void begin() { ended = false; deck.start(); }
    void end() {
        if (ended) return;
        ended = true; deck.stop(); loader.shutdownNow();
        Slide a = cur, b = old, p = pending; cur = old = null; pending = null;
        for (Slide s : new Slide[] {a, b, p}) if (s != null && s.bmp != null) s.bmp.recycle();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        // soft dark corners behind the caption (bottom-left) and the clock (top-right)
        scrim.setShader(new RadialGradient(0, h, h * 0.95f, Color.argb(190, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP));
        scrim2.setShader(new RadialGradient(w, 0, h * 0.60f, Color.argb(150, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP));
    }

    private void layoutText(int h) {
        if (sizedFor == h) return;
        sizedFor = h;
        timeP.setTextSize(h * 0.072f); timeP.setLetterSpacing(0.03f); timeP.setColor(Color.argb(235, 255, 255, 255));
        titleP.setTextSize(h * 0.0185f); titleP.setLetterSpacing(0.16f);
        bodyP.setTextSize(h * 0.0235f); bodyP.setLetterSpacing(0.005f);
        if (cur != null) cur.bodyLayout = cur.titleLayout = null; if (old != null) old.bodyLayout = old.titleLayout = null;
    }

    private static StaticLayout layout(String t, TextPaint p, int width, int maxLines, float mult) {
        if (Build.VERSION.SDK_INT >= 23)
            return StaticLayout.Builder.obtain(t, 0, t.length(), p, width).setMaxLines(maxLines)
                .setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0, mult).build();
        CharSequence cut = TextUtils.ellipsize(t, p, width * maxLines * 0.9f, TextUtils.TruncateAt.END);   // rough line cap for API < 23
        return new StaticLayout(cut, p, width, Layout.Alignment.ALIGN_NORMAL, mult, 0, false);
    }

    private void prepare(Slide s, int w) {
        if (s == null || s.bodyLayout != null) return;
        int width = (int) (w * 0.40f);
        s.titleLayout = layout(s.title.toUpperCase(Locale.ROOT), titleP, width, 2, 1.25f);
        s.bodyLayout = layout(s.body, bodyP, width, 2, 1.3f);
    }

    /* ---------- loading the next picture (never on the UI thread) ---------- */
    private void requestNext(long now) {
        if (loading || ended) return;
        loading = true;
        loader.execute(() -> {
            try {
                List<File> all = deck.available();
                if (all.isEmpty()) { retryAt = System.currentTimeMillis() + 3000; return; }
                List<File> fresh = new ArrayList<>();
                for (File f : all) if (!recent.contains(f.getName())) fresh.add(f);
                if (fresh.isEmpty()) { recent.clear(); fresh = all; }
                File f = fresh.get(rnd.nextInt(fresh.size()));
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = lowMemory ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888;
                o.inSampleSize = lowMemory ? 2 : 1;
                Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
                if (b == null) { f.delete(); return; }
                String[] t = Deck.text(f);
                Slide s = new Slide();
                s.bmp = b; s.title = t[0]; s.body = caption(t[1], t[2]);
                boolean zoomIn = rnd.nextBoolean();
                s.z0 = zoomIn ? 1.0f : 1.09f; s.z1 = zoomIn ? 1.09f : 1.0f;
                s.px0 = rnd.nextFloat() * 2 - 1; s.px1 = -s.px0 * 0.6f; s.py0 = rnd.nextFloat() * 2 - 1; s.py1 = -s.py0 * 0.6f;
                recent.add(f.getName());
                while (recent.size() > Math.min(12, Math.max(1, all.size() - 1))) recent.removeFirst();
                pending = s;
            } catch (Throwable ignored) {
                retryAt = System.currentTimeMillis() + 3000;
            } finally { loading = false; }
        });
    }

    /** "Credit  ·  22 december 2015" (the date in the TV's language). */
    private static String caption(String credit, String iso) {
        String date = "";
        try { date = new SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso)); }
        catch (Exception ignored) { }
        return credit.isEmpty() ? date : date.isEmpty() ? credit : credit + "   ·   " + date;
    }

    private void tick(long now) {
        if (ended) return;
        if (old != null && now - fadeStart >= FADE_MS) { if (old.bmp != null) old.bmp.recycle(); old = null; }
        if (cur == null) {
            Slide p = pending;
            if (p != null) { pending = null; cur = p; cur.start = now; fadeStart = now; }
            else if (now >= retryAt) requestNext(now);
        } else if (old == null) {
            Slide p = pending;
            if (p == null && now - cur.start > 4000 && now >= retryAt) requestNext(now);
            if (p != null && now - cur.start >= SLIDE_MS - FADE_MS) { pending = null; old = cur; cur = p; cur.start = now; fadeStart = now; }
        }
    }

    /* ---------- drawing ---------- */
    private void drawPicture(Canvas c, Slide s, int alpha, long now, int w, int h) {
        if (s == null || s.bmp == null || s.bmp.isRecycled() || alpha <= 0) return;
        float prog = Math.min(1f, Math.max(0f, (now - s.start) / (float) (SLIDE_MS + FADE_MS)));
        float z = s.z0 + (s.z1 - s.z0) * prog;
        float bw = s.bmp.getWidth(), bh = s.bmp.getHeight();
        float sc = Math.max(w / bw, h / bh) * z;
        float exX = bw * sc - w, exY = bh * sc - h;                       // spare pixels to pan within
        float px = s.px0 + (s.px1 - s.px0) * prog, py = s.py0 + (s.py1 - s.py0) * prog;
        c.save();
        c.translate(-exX / 2f + px * exX / 2f, -exY / 2f + py * exY / 2f);
        c.scale(sc, sc);
        img.setAlpha(alpha);
        c.drawBitmap(s.bmp, 0, 0, img);
        c.restore();
    }

    private void drawCaption(Canvas c, Slide s, int alpha, int w, int h) {
        if (s == null || alpha <= 0) return;
        prepare(s, w);
        float mx = w * 0.05f, my = h * 0.075f, gap = h * 0.014f;
        float top = h - my - s.bodyLayout.getHeight() - gap - s.titleLayout.getHeight();
        titleP.setColor(Color.argb(alpha * 235 / 255, 255, 255, 255));
        bodyP.setColor(Color.argb(alpha * 190 / 255, 255, 255, 255));
        c.save(); c.translate(mx, top); s.titleLayout.draw(c); c.restore();
        c.save(); c.translate(mx, top + s.titleLayout.getHeight() + gap); s.bodyLayout.draw(c); c.restore();
    }

    @Override protected void onDraw(Canvas canvas) {
        final long now = System.currentTimeMillis();
        final int w = getWidth(), h = getHeight();
        layoutText(h);
        tick(now);
        canvas.drawColor(Color.BLACK);

        float f = Math.min(1f, (now - fadeStart) / (float) FADE_MS);
        if (old != null) {
            drawPicture(canvas, old, 255, now, w, h);
            drawPicture(canvas, cur, Math.round(255 * f), now, w, h);
        } else drawPicture(canvas, cur, cur != null ? Math.round(255 * Math.min(1f, (now - fadeStart) / (float) FADE_MS)) : 0, now, w, h);

        if (cur != null) canvas.drawColor(Color.argb(40, 0, 0, 0));    // overall dimming, it sits in a living room
        canvas.drawRect(0, 0, w, h, scrim2);
        if (cur != null) canvas.drawRect(0, 0, w, h, scrim);

        // caption: bottom-left, crossfading with the previous one
        if (old != null) { drawCaption(canvas, old, Math.round(255 * (1 - f)), w, h); drawCaption(canvas, cur, Math.round(255 * f), w, h); }
        else if (cur != null) drawCaption(canvas, cur, Math.round(255 * f), w, h);

        if (cur == null) {                                              // nothing downloaded yet: say so quietly
            if (waitLayout == null) { waitLayout = layout("Loading NASA pictures…", bodyP, (int) (w * 0.4f), 2, 1.3f); }
            bodyP.setColor(Color.argb(150, 255, 255, 255));
            canvas.save(); canvas.translate(w * 0.05f, h - h * 0.075f - waitLayout.getHeight()); waitLayout.draw(canvas); canvas.restore();
        }

        // clock: top-right, drifts a few pixels over time against burn-in
        long minute = now / 60000;
        if (minute != lastMinute) { lastMinute = minute; cal.setTimeInMillis(now);
            int hour = is24 ? cal.get(Calendar.HOUR_OF_DAY) : (cal.get(Calendar.HOUR) == 0 ? 12 : cal.get(Calendar.HOUR));
            timeStr = String.format(Locale.US, is24 ? "%02d:%02d" : "%d:%02d", hour, cal.get(Calendar.MINUTE)); }
        float dx = (float) (Math.sin(now / 41000.0 * TAU) * w * 0.004), dy = (float) (Math.cos(now / 59000.0 * TAU) * h * 0.006);
        float tw = timeP.measureText(timeStr) - timeP.getLetterSpacing() * timeP.getTextSize();
        canvas.drawText(timeStr, w - w * 0.05f - tw + dx, h * 0.075f + timeP.getTextSize() * 0.72f + dy, timeP);

        postInvalidateDelayed(FRAME_MS);
    }
}

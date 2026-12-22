package app.spacesaver.tv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.regex.Pattern;

/**
 * The picture deck: NASA Image and Video Library (images-api.nasa.gov, no key needed).
 * Pictures are downscaled to 1920 px and cached in the app's cache dir, so the deck also works offline.
 * A background thread tops the cache up, but only while the screensaver is showing.
 */
final class Deck {
    static final int TARGET = 40, MAX = 60;
    static final long REFRESH_MS = 3L * 24 * 3600 * 1000;
    // Science imagery only: JPL, Goddard (Hubble/Webb), Ames, Marshall, Stennis, STScI, Chandra. No crew snapshots or press events.
    private static final java.util.Set<String> CENTERS = new java.util.HashSet<>(Arrays.asList("JPL", "GSFC", "ARC", "MSFC", "SSC", "STScI", "CXC"));
    private static final Pattern IDLIKE = Pattern.compile("^\\S*\\d\\S*$");           // one "word" that contains a digit: a file id
    private static final int MIN_WIDTH = 1600, OUT_WIDTH = 1920;
    private static final long MAX_DOWNLOAD = 40L << 20, MIN_DOWNLOAD = 350L << 10;
    private static final String[] TOPICS = {
        "hubble", "james webb", "galaxy", "nebula", "supernova remnant", "aurora", "jupiter", "saturn",
        "comet", "star cluster", "milky way", "sun solar", "spiral galaxy", "planetary nebula",
    };

    private final File dir;
    private final Random rnd = new Random();
    private volatile boolean stopped;
    private Thread thread;

    Deck(File cacheDir) { dir = new File(cacheDir, "deck3"); dir.mkdirs();
        for (String name : new String[] {"deck", "deck2"}) {          // earlier formats / unfiltered pictures
            File old = new File(cacheDir, name); File[] stale = old.listFiles();
            if (stale != null) { for (File f : stale) f.delete(); old.delete(); }
        }
    }

    /* ---------- reading ---------- */
    List<File> available() {
        File[] f = dir.listFiles((d, n) -> n.endsWith(".jpg"));
        return f == null ? new ArrayList<File>() : new ArrayList<>(Arrays.asList(f));
    }

    /** {title, credit, ISO date} stored next to the picture. */
    static String[] text(File jpg) {
        try (InputStream in = new FileInputStream(new File(jpg.getPath().replaceAll("\\.jpg$", ".meta")))) {
            byte[] b = new byte[in.available()]; in.read(b);
            String[] p = new String(b, "UTF-8").split("\n", -1);
            return new String[] {p[0], p.length > 1 ? p[1] : "", p.length > 2 ? p[2] : ""};
        } catch (Exception e) { return new String[] {"", "", ""}; }
    }

    /* ---------- fetching ---------- */
    void start() {
        stopped = false;
        thread = new Thread(this::run, "deck-fetch");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }
    void stop() { stopped = true; if (thread != null) thread.interrupt(); }

    private void run() {
        try {
            File stamp = new File(dir, ".refreshed");
            boolean stale = !stamp.exists() || System.currentTimeMillis() - stamp.lastModified() > REFRESH_MS;
            int have = available().size();
            if (have >= TARGET && !stale) return;
            int goal = have >= TARGET ? have + 10 : TARGET;       // stale: add ten fresh ones
            int failures = 0;
            while (!stopped && available().size() < goal && failures < 6) {
                try { fetchRound(goal); failures = 0; }
                catch (InterruptedException ie) { return; }
                catch (Exception e) { failures++; Thread.sleep(4000L * failures); }
            }
            trim();
            try { stamp.createNewFile(); } catch (java.io.IOException ignored) { }
            stamp.setLastModified(System.currentTimeMillis());
        } catch (InterruptedException ignored) { }
    }

    private void fetchRound(int goal) throws Exception {
        String topic = TOPICS[rnd.nextInt(TOPICS.length)];
        int hits = new JSONObject(get("https://images-api.nasa.gov/search?q=" + URLEncoder.encode(topic, "UTF-8")
            + "&media_type=image&page_size=1&year_start=2005")).getJSONObject("collection").getJSONObject("metadata").getInt("total_hits");
        int page = 1 + rnd.nextInt(Math.max(1, Math.min(10, hits / 100)));
        JSONArray items = new JSONObject(get("https://images-api.nasa.gov/search?q=" + URLEncoder.encode(topic, "UTF-8")
            + "&media_type=image&page_size=100&year_start=2005&page=" + page)).getJSONObject("collection").getJSONArray("items");
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) order.add(i);
        Collections.shuffle(order, rnd);
        for (int i : order) {
            if (stopped || available().size() >= goal) return;
            JSONObject d = items.getJSONObject(i).getJSONArray("data").getJSONObject(0);
            String id = d.getString("nasa_id"), title = clean(d.optString("title", ""));
            String credit = clean(d.optString("secondary_creator", ""));
            if (credit.isEmpty()) credit = clean(d.optString("photographer", ""));
            if (credit.isEmpty()) credit = d.optString("center", "").isEmpty() ? "NASA" : "NASA / " + d.optString("center");
            if (credit.length() > 70) credit = credit.substring(0, 69).trim() + "…";
            String date = d.optString("date_created", "");
            date = date.length() >= 10 ? date.substring(0, 10) : "";
            String key = id.replaceAll("[^A-Za-z0-9_-]", "_");
            if (!CENTERS.contains(d.optString("center", ""))) continue;
            String tl = title.toLowerCase(java.util.Locale.ROOT);
            if (title.length() < 5 || IDLIKE.matcher(title).matches() || tl.equals("earth observations") || tl.startsWith("untitled") || tl.equals("image")) continue;
            if (new File(dir, key + ".jpg").exists()) continue;
            try { download(id, key, title, credit, date); } catch (InterruptedException ie) { throw ie; } catch (Exception skip) { }
        }
    }

    private void download(String id, String key, String title, String credit, String date) throws Exception {
        String enc = URLEncoder.encode(id, "UTF-8").replace("+", "%20");
        String url = "https://images-assets.nasa.gov/image/" + enc + "/" + enc + "~orig.jpg";
        File tmp = new File(dir, ".download");
        long len = fetchToFile(url, tmp);
        if (len < MIN_DOWNLOAD) { tmp.delete(); return; }
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(tmp.getPath(), o);
        float ratio = o.outHeight > 0 ? (float) o.outWidth / o.outHeight : 0;
        if (o.outWidth < MIN_WIDTH || ratio < 1.3f || ratio > 2.2f) { tmp.delete(); return; }
        int sample = 1;
        while (o.outWidth / (sample * 2) >= OUT_WIDTH) sample *= 2;
        o.inJustDecodeBounds = false; o.inSampleSize = sample;
        Bitmap b = BitmapFactory.decodeFile(tmp.getPath(), o);
        tmp.delete();
        if (b == null) return;
        if (b.getWidth() > OUT_WIDTH) {
            Bitmap s = Bitmap.createScaledBitmap(b, OUT_WIDTH, Math.round(OUT_WIDTH * (float) b.getHeight() / b.getWidth()), true);
            b.recycle(); b = s;
        }
        File part = new File(dir, key + ".part");
        try (FileOutputStream out = new FileOutputStream(part)) { b.compress(Bitmap.CompressFormat.JPEG, 90, out); }
        b.recycle();
        try (FileOutputStream out = new FileOutputStream(new File(dir, key + ".meta"))) { out.write((title + "\n" + credit + "\n" + date).getBytes("UTF-8")); }
        part.renameTo(new File(dir, key + ".jpg"));                    // the .jpg appears last, so it is always complete
    }

    private void trim() {
        List<File> all = available();
        if (all.size() <= MAX) return;
        Collections.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (File f : all.subList(0, all.size() - MAX)) { f.delete(); new File(f.getPath().replaceAll("\\.jpg$", ".meta")).delete(); }
    }

    /* ---------- text ---------- */
    private static String clean(String s) {
        s = s.replaceAll("<[^>]+>", " ").replace("&amp;", "&").replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'")
             .replace("&lt;", "<").replace("&gt;", ">");
        return s.replaceAll("\\s+", " ").trim();
    }

    /* ---------- http ---------- */
    private HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(30000); c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "SpaceScreensaver/1.0");
        return c;
    }

    private String get(String url) throws Exception {
        HttpURLConnection c = open(url);
        if (c.getResponseCode() != 200) throw new java.io.IOException("HTTP " + c.getResponseCode());
        try (InputStream in = c.getInputStream()) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private long fetchToFile(String url, File dest) throws Exception {
        HttpURLConnection c = open(url);
        if (c.getResponseCode() != 200) throw new java.io.IOException("HTTP " + c.getResponseCode());
        long total = 0;
        try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[32768]; int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_DOWNLOAD || stopped) { out.close(); dest.delete(); return 0; }
                out.write(buf, 0, n);
            }
        }
        return total;
    }
}

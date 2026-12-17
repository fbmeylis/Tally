package app.tally.wallet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.RemoteViews;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowAppWidgetManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

/**
 * Renders every home screen widget with Android's own layout and drawing code (no phone needed)
 * and saves the pictures, so a change to the widgets can be looked at before it ships.
 * Pictures and a short report land in the folder named by the "shots.dir" property.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w411dp-h891dp-xhdpi")
public class WidgetShotsTest {

    private static final String[] KIND = {"dashboard", "mini", "quick", "total", "top", "spending"};
    /** Width and height in dp each kind is rendered at: a typical phone's 4x4, 2x2, 4x2, 4x1, 4x2, 4x2. */
    private static final int[][] SPACE = {{340, 380}, {164, 164}, {340, 164}, {340, 74}, {340, 190}, {340, 164}};

    private Context c;
    private File dir;
    private PrintWriter report;

    @Before
    public void setUp() throws Exception {
        c = RuntimeEnvironment.getApplication();
        dir = new File(System.getProperty("shots.dir", "build/widget-shots"));
        dir.mkdirs();
    }

    private static JSONObject entry(long amount, String cur, String cat, long date) throws Exception {
        return new JSONObject().put("id", "e" + Math.abs(amount) + cur + date).put("amount", amount).put("cur", cur)
                .put("cat", cat).put("note", "").put("date", date);
    }

    private static JSONObject person(String id, String name, boolean fam, boolean acc, JSONObject... entries) throws Exception {
        JSONArray es = new JSONArray();
        for (JSONObject e : entries) {
            es.put(e);
        }
        return new JSONObject().put("id", id).put("name", name).put("fam", fam).put("acc", acc).put("entries", es);
    }

    /** A wallet with people, family and accounts in several currencies. */
    private void wallet(String palette, String theme, String lang, boolean empty) throws Exception {
        long now = System.currentTimeMillis();
        long day = 86400000L;
        JSONArray people = new JSONArray();
        if (!empty) {
            people.put(person("p1", "Emre Yılmaz", false, false, entry(1200000, "zł", "", now - 9 * day), entry(238500, "zł", "", now - 2 * day)));
            people.put(person("p2", "Ayşe Kaya", false, false, entry(-124000, "zł", "", now - 5 * day)));
            people.put(person("p3", "Marek Nowak", false, false, entry(32000, "zł", "", now - 3 * day), entry(5000, "€", "", now - day)));
            people.put(person("p4", "Selin Demir", false, false, entry(-8550, "zł", "", now - 7 * day)));
            people.put(person("p5", "Kerim Annayev", false, false, entry(70000, "TMT", "", now - 4 * day)));
            people.put(person("p6", "Ola Wiśniewska", false, false, entry(4500, "zł", "", now - 20 * day), entry(-4500, "zł", "", now - 10 * day)));
            people.put(person("f1", "Mum", true, false, entry(-50000, "zł", "", now - 6 * day)));
            people.put(person("f2", "Brother", true, false, entry(150000, "₺", "", now - 8 * day)));
            people.put(person("a1", "Pekao", false, true, entry(950000, "zł", "", now), entry(-184050, "zł", "groc", now),
                    entry(-96000, "zł", "food", now), entry(-26000, "zł", "trans", now), entry(-250000, "zł", "rent", now)));
            people.put(person("a2", "Yapı Kredi", false, true, entry(4200000, "₺", "", now), entry(-380000, "₺", "shop", now)));
            people.put(person("a3", "Cash", false, true, entry(60000, "zł", "", now), entry(-4500, "zł", "fun", now)));
        }
        JSONObject w = new JSONObject().put("currency", "zł").put("palette", palette).put("theme", theme).put("people", people);
        if (lang != null) {
            w.put("lang", lang);
        }
        try (FileOutputStream out = new FileOutputStream(new File(c.getFilesDir(), Backup.DATA_FILE))) {
            out.write(w.toString().getBytes(StandardCharsets.UTF_8));
        }
        Backup.prefs(c).edit().clear()
                .putString("rates", "{\"rates\":{\"USD\":1,\"PLN\":4.05,\"EUR\":0.92,\"TRY\":34.5,\"TMT\":3.5,\"GBP\":0.79}}")
                .commit();
    }

    private static String describe(View v, String indent) {
        StringBuilder b = new StringBuilder();
        if (v.getVisibility() != View.VISIBLE) {
            return "";
        }
        String id = "";
        try {
            id = v.getId() > 0 ? v.getResources().getResourceEntryName(v.getId()) : "";
        } catch (Exception ignored) {
        }
        b.append(indent).append(v.getClass().getSimpleName()).append(' ').append(id).append(' ')
                .append(v.getWidth()).append('x').append(v.getHeight()).append(" @").append(v.getLeft()).append(',').append(v.getTop());
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            b.append(" \"").append(t.getText()).append('"');
            if (t.getLayout() != null && t.getLayout().getLineCount() > 0
                    && t.getLayout().getEllipsisCount(t.getLayout().getLineCount() - 1) > 0) {
                b.append(" CUT");
            }
        }
        if (v instanceof ImageView && ((ImageView) v).getDrawable() != null) {
            b.append(" picture ").append(((ImageView) v).getDrawable().getIntrinsicWidth()).append('x')
                    .append(((ImageView) v).getDrawable().getIntrinsicHeight()).append(" \"").append(v.getContentDescription()).append('"');
        }
        b.append('\n');
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                b.append(describe(g.getChildAt(i), indent + "  "));
            }
        }
        return b.toString();
    }

    /** Lays a widget out in a space of w x h dp, as a home screen would, and saves the picture. */
    private View shot(String name, RemoteViews views, int wDp, int hDp) throws Exception {
        float dp = c.getResources().getDisplayMetrics().density;
        int w = Math.round(wDp * dp);
        int h = Math.round(hDp * dp);
        // The same kind of parent a home screen gives a widget; the scrolling list refuses any other.
        FrameLayout host = new AppWidgetHostView(c);
        host.setPadding(0, 0, 0, 0);
        View v = views.apply(c, host);
        host.addView(v, new FrameLayout.LayoutParams(w, h));
        for (int pass = 0; pass < 2; pass++) {
            host.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            host.layout(0, 0, w, h);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        // Names starting with "preview" keep a clear background: they become the pictures in the widget list.
        if (!name.startsWith("preview")) {
            canvas.drawColor(0xFF93A4AD);
        }
        host.draw(canvas);
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        if (report != null) {
            report.println("== " + name + " (" + wDp + "x" + hDp + " dp)");
            report.print(describe(v, "  "));
            report.flush();
        }
        return v;
    }

    private View[] set(String prefix, int[][] space) throws Exception {
        String[] tabs = {null, null, "main", "main", null, "acc"};
        View[] out = new View[KIND.length];
        for (int k = 0; k < KIND.length; k++) {
            HasapWidget.Data d = HasapWidget.compute(c, tabs[k]);
            out[k] = shot(prefix + "-" + KIND[k], HasapWidget.view(c, k, d, space[k][0], space[k][1]), space[k][0], space[k][1]);
        }
        return out;
    }

    @Test
    public void pictures() throws Exception {
        report = new PrintWriter(new File(dir, "report.txt"), "UTF-8");
        try {
            wallet("phone", "system", "en", false);
            View[] light = set("1-light", SPACE);
            set("preview", new int[][]{{300, 300}, {150, 150}, {300, 150}, {300, 64}, {300, 190}, {300, 150}});

            // The list is filled and scrolls: six people, biggest balance first.
            ListView list = light[HasapWidget.DASHBOARD].findViewById(R.id.w_list);
            assertNotNull(list.getAdapter());
            assertEquals(6, list.getAdapter().getCount());
            assertTrue(list.getChildCount() >= 3);
            assertEquals("Emre Yılmaz", ((TextView) list.getChildAt(0).findViewById(R.id.w_name)).getText().toString());
            // Each row's share bar is as tall as the row, and the biggest balance fills it.
            View first = list.getChildAt(0);
            ProgressBar share = first.findViewById(R.id.w_fill_in);
            assertEquals(first.getHeight(), share.getHeight());
            assertEquals(1000, share.getProgress());
            // Every figure was drawn (not replaced by the plain-text fallback).
            for (View w : light) {
                assertEquals(View.VISIBLE, w.findViewById(R.id.w_fig) == null ? View.VISIBLE : w.findViewById(R.id.w_fig).getVisibility());
            }
            // Top shows what fits its height: three rows at the usual size, more when taller.
            assertEquals(3, ((ViewGroup) light[HasapWidget.TOP].findViewById(R.id.w_rows)).getChildCount());
            HasapWidget.Data people = HasapWidget.compute(c, null);
            View tall = shot("1-light-top-tall", HasapWidget.view(c, HasapWidget.TOP, people, 340, 290), 340, 290);
            assertEquals(5, ((ViewGroup) tall.findViewById(R.id.w_rows)).getChildCount());

            RuntimeEnvironment.setQualifiers("+night");
            wallet("phone", "system", "en", false);
            set("2-dark", SPACE);
            RuntimeEnvironment.setQualifiers("+notnight");

            wallet("sunset", "system", "tr", false);
            Backup.prefs(c).edit().putString("w_tab", "acc").putString("w_cur", "₺").commit();
            set("3-sunset-tr-accounts", SPACE);

            // A narrow phone, Turkmen (the longest section names), amounts in dollars.
            wallet("grape", "dark", "tk", false);
            Backup.prefs(c).edit().putString("w_cur", "$").commit();
            set("4-grape-tk-narrow", new int[][]{{296, 330}, {140, 140}, {296, 150}, {296, 60}, {296, 180}, {296, 150}});

            wallet("ocean", "system", "en", false);
            Backup.prefs(c).edit().putBoolean("w_hide", true).putString("w_tab", "fam").commit();
            set("5-ocean-hidden-family", SPACE);

            wallet("lime", "system", "en", true);
            set("6-lime-empty", SPACE);
        } finally {
            report.close();
        }
    }

    /**
     * Android 8 to 11 can't recolour shapes or carry the list inside the widget, so the widgets
     * take a different path there: built-in colours, and a list fed by a service.
     */
    @Test
    @Config(sdk = 30, qualifiers = "w411dp-h891dp-xhdpi")
    public void picturesOnAndroid11() throws Exception {
        wallet("sunset", "system", "en", false);
        String[] tabs = {null, null, "main", "main", null, "acc"};
        for (int k = 0; k < KIND.length; k++) {
            HasapWidget.Data d = HasapWidget.compute(c, tabs[k]);
            RemoteViews views = HasapWidget.view(c, k, d, SPACE[k][0], SPACE[k][1]);
            View v;
            try {
                v = shot("7-android11-" + KIND[k], views, SPACE[k][0], SPACE[k][1]);
            } catch (Exception e) {
                // The dashboard's list needs a running home screen to connect to its service.
                if (k != HasapWidget.DASHBOARD) {
                    throw e;
                }
                continue;
            }
            if (v.findViewById(R.id.w_fig) != null) {
                assertEquals(KIND[k], View.VISIBLE, v.findViewById(R.id.w_fig).getVisibility());
            }
        }
        assertEquals(3, ((ViewGroup) shot("7-android11-top-again", HasapWidget.view(c, HasapWidget.TOP,
                HasapWidget.compute(c, null), 340, 190), 340, 190).findViewById(R.id.w_rows)).getChildCount());
    }

    @Test
    public void figureIsStretchedToItsSpace() throws Exception {
        wallet("phone", "system", "en", false);
        float dp = c.getResources().getDisplayMetrics().density;
        Bitmap narrow = WidgetArt.figure(c, "+14,385.00 zł", 120, 40, 1, 0xFF000000);
        Bitmap wide = WidgetArt.figure(c, "+14,385.00 zł", 300, 40, 1, 0xFF000000);
        assertEquals(Math.round(120 * dp), narrow.getWidth());
        assertEquals(Math.round(300 * dp), wide.getWidth());
        // Same text size in both: the wide one fills its box by widening the letters, not by scaling.
        assertTrue("ink should reach the right edge of the wide box", inkRight(wide) > wide.getWidth() * 0.9f);
        assertTrue("ink should reach the right edge of the narrow box", inkRight(narrow) > narrow.getWidth() * 0.85f);
        assertTrue(inkRight(narrow) <= narrow.getWidth());
    }

    private static int inkRight(Bitmap b) {
        for (int x = b.getWidth() - 1; x >= 0; x--) {
            for (int y = 0; y < b.getHeight(); y++) {
                if ((b.getPixel(x, y) >>> 24) > 40) {
                    return x + 1;
                }
            }
        }
        return 0;
    }

    @Test
    public void placedWidgetsFollowACurrencyTap() throws Exception {
        wallet("phone", "system", "en", false);
        ShadowAppWidgetManager home = Shadows.shadowOf(AppWidgetManager.getInstance(c));
        int dashboard = home.createWidget(HasapWidget.class, R.layout.widget);
        int top = home.createWidget(HasapWidgetTop.class, R.layout.widget_top);
        int total = home.createWidget(HasapWidgetStrip.class, R.layout.widget_strip);
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        View d = home.getViewFor(dashboard);
        assertNotNull(d);
        assertEquals("zł", ((TextView) d.findViewById(R.id.w_cur)).getText().toString());
        String before = String.valueOf(d.findViewById(R.id.w_fig).getContentDescription());
        assertTrue(before, before.contains("14,385.00 zł") || before.contains("zł"));
        assertEquals(View.VISIBLE, d.findViewById(R.id.w_fig).getVisibility());

        // The tap on the currency chip arrives as this broadcast.
        new HasapWidget().onReceive(c, new Intent(c, HasapWidget.class).setAction("app.tally.wallet.WIDGET_CUR"));
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        String chip = ((TextView) home.getViewFor(dashboard).findViewById(R.id.w_cur)).getText().toString();
        assertNotEquals("zł", chip);
        String after = String.valueOf(home.getViewFor(dashboard).findViewById(R.id.w_fig).getContentDescription());
        assertNotEquals(before, after);
        assertTrue(after, after.contains(chip));
        // Every placed widget switched together: chip, figure and rows.
        assertEquals(chip, ((TextView) home.getViewFor(top).findViewById(R.id.w_cur)).getText().toString());
        assertEquals(chip, ((TextView) home.getViewFor(total).findViewById(R.id.w_cur)).getText().toString());
        assertTrue(String.valueOf(home.getViewFor(total).findViewById(R.id.w_fig).getContentDescription()).contains(chip));
        ViewGroup rows = home.getViewFor(top).findViewById(R.id.w_rows);
        assertTrue(rows.getChildCount() >= 3);
        assertTrue(((TextView) rows.getChildAt(0).findViewById(R.id.w_amt)).getText().toString().endsWith(chip));

        // The section switch reaches every widget that follows the section, and leaves "total" on People.
        new HasapWidget().onReceive(c, new Intent(c, HasapWidget.class).setAction("app.tally.wallet.WIDGET_TAB_fam"));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Family", ((TextView) home.getViewFor(top).findViewById(R.id.w_title)).getText().toString());
        assertEquals(2, ((ViewGroup) home.getViewFor(top).findViewById(R.id.w_rows)).getChildCount());
        assertEquals(View.VISIBLE, home.getViewFor(dashboard).findViewById(R.id.w_tab_fam_b).getVisibility());
        assertEquals(View.INVISIBLE, home.getViewFor(dashboard).findViewById(R.id.w_tab_main_b).getVisibility());
        String totalNow = String.valueOf(home.getViewFor(total).findViewById(R.id.w_fig).getContentDescription());
        assertTrue(totalNow, totalNow.contains("You are owed"));
    }
}

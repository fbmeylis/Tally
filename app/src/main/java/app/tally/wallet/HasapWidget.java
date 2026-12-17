package app.tally.wallet;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The home screen widgets. Six kinds, all drawn here:
 *
 *   dashboard  section tabs, the balance block, everyone in a scrolling list
 *   mini       one balance on a colour block
 *   quick add  the balance, the last three people and the last accounts
 *   total      the People balance across one row
 *   top        the biggest balances, ranked (as many as fit)
 *   spending   this month's expenses from the accounts and where they went
 *
 * The section, the currency, hidden amounts and the sort order are shared by all of them.
 * Debts in other currencies are converted with the last downloaded exchange rates.
 */
public class HasapWidget extends AppWidgetProvider {

    private static final String ACTION = "app.tally.wallet.WIDGET_";
    private static final String[] TABS = {"main", "fam", "acc"};
    private static final String[] COMMON = {"€", "$", "TMT", "zł", "₺"};
    static final String MASK = "••••";

    static final int DASHBOARD = 0;
    static final int MINI = 1;
    static final int QUICK = 2;
    static final int TOTAL = 3;
    static final int TOP = 4;
    static final int SPENDING = 5;
    private static final Class<?>[] KINDS = {HasapWidget.class, HasapWidgetSmall.class, HasapWidgetBar.class,
            HasapWidgetStrip.class, HasapWidgetTop.class, HasapWidgetSpend.class};
    /** Width and height in dp assumed when the home screen doesn't report a size. */
    private static final int[][] SIZE = {{320, 320}, {150, 150}, {320, 150}, {320, 64}, {320, 230}, {320, 150}};

    private static final String[] PAL_NAMES = {"ocean", "sunset", "candy", "lime", "grape"};
    /** Per colour set: light {background, accent, text on accent}, then the same three for dark. */
    private static final int[][] PAL = {
            {0xFFF2F7FB, 0xFF0B6BCB, 0xFFFFFFFF, 0xFF131C24, 0xFF7DB9FF, 0xFF04284F},   // ocean
            {0xFFFFF6F0, 0xFFD2431F, 0xFFFFFFFF, 0xFF211713, 0xFFFF9B7A, 0xFF4F1404},   // sunset
            {0xFFFFF4F9, 0xFFD6297B, 0xFFFFFFFF, 0xFF21131A, 0xFFFF8CC0, 0xFF4D0629},   // candy
            {0xFFF6FAEE, 0xFF447A0A, 0xFFFFFFFF, 0xFF181E11, 0xFFB4E36A, 0xFF1D3600},   // lime
            {0xFFF8F4FF, 0xFF6B3FD4, 0xFFFFFFFF, 0xFF1A1424, 0xFFB79CFF, 0xFF230A5E},   // grape
    };
    /** Badge colours, picked from the name (same list as in the app): background, text. */
    private static final int[][] AV = {{0xFFFFD6E0, 0xFF8A1538}, {0xFFFFE2B8, 0xFF7A4300}, {0xFFFFF3B0, 0xFF665200}, {0xFFD4F5C4, 0xFF1F5C12}, {0xFFC4F1F0, 0xFF0B5754}, {0xFFCFE3FF, 0xFF123E7A}, {0xFFE2D6FF, 0xFF42207E}, {0xFFFAD4F5, 0xFF751868}};

    /** Expense categories, as in the app: key, icon, then the name in English, Turkish and Turkmen. */
    private static final String[][] CATS = {
            {"food", "\ud83c\udf54", "Food", "Yemek", "Nahar"},
            {"groc", "\ud83d\uded2", "Groceries", "Market", "Azyk"},
            {"trans", "\ud83d\ude95", "Transport", "Ulaşım", "Ulag"},
            {"bills", "\ud83e\uddfe", "Bills", "Faturalar", "Kommunal"},
            {"rent", "\ud83c\udfe0", "Rent", "Kira", "Kärende"},
            {"shop", "\ud83d\udecd\ufe0f", "Shopping", "Alışveriş", "Söwda"},
            {"health", "\ud83d\udc8a", "Health", "Sağlık", "Saglyk"},
            {"fun", "\ud83c\udfac", "Fun", "Eğlence", "Güýmenje"},
            {"other", "\ud83d\udce6", "Other", "Diğer", "Beýleki"},
    };

    /** The widget of a kind (DASHBOARD ... SPENDING), for placing it from inside the app. */
    static Class<?> provider(int kind) {
        return KINDS[Math.max(0, Math.min(KINDS.length - 1, kind))];
    }

    static int[] badge(String name) {
        int h = 0;
        for (int i = 0; i < name.length(); i++) {
            h = (h + name.charAt(i)) % AV.length;
        }
        return AV[h];
    }

    /** Colours for the widgets: a colour set chosen in the app, or the phone's own colours. */
    private static void colours(Context c, Data out, String palette, String theme) {
        if (Build.VERSION.SDK_INT < 31) {
            // Shapes can't be recoloured here, so everything follows the built-in colours.
            out.base = c.getColor(R.color.w_base);
            out.ink = c.getColor(R.color.w_ink);
            out.muted = c.getColor(R.color.w_muted);
            out.accent = c.getColor(R.color.w_acc);
            out.onAccent = c.getColor(R.color.w_on_acc);
            out.inC = c.getColor(R.color.w_in);
            out.outC = c.getColor(R.color.w_out);
            return;
        }
        boolean night = "dark".equals(theme) || (!"light".equals(theme)
                && (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES);
        out.inC = night ? 0xFF56C7A6 : 0xFF0E6B55;
        out.outC = night ? 0xFFF08D73 : 0xFFB8452C;
        out.ink = night ? 0xFFECEFED : 0xFF151A1B;
        out.muted = night ? 0xFF929B9E : 0xFF646C6F;
        for (int i = 0; i < PAL_NAMES.length; i++) {
            if (PAL_NAMES[i].equals(palette)) {
                int o = night ? 3 : 0;
                out.base = PAL[i][o];
                out.accent = PAL[i][o + 1];
                out.onAccent = PAL[i][o + 2];
                return;
            }
        }
        out.base = c.getColor(night ? android.R.color.system_neutral1_900 : android.R.color.system_neutral1_50);
        out.ink = c.getColor(night ? android.R.color.system_neutral1_50 : android.R.color.system_neutral1_900);
        out.accent = c.getColor(night ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
        out.onAccent = c.getColor(night ? android.R.color.system_accent1_800 : android.R.color.system_accent1_0);
    }

    /** Recolours a shape. Needs Android 12; older phones keep the built-in colours. */
    private static void tint(RemoteViews v, int id, int color) {
        if (Build.VERSION.SDK_INT >= 31) {
            v.setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(color));
        }
    }

    /** An outlined chip: outline and text in one colour. */
    private static void chip(RemoteViews v, int id, String text, int color) {
        v.setTextViewText(id, text);
        v.setTextColor(id, color);
        tint(v, id, color);
    }

    private static String mood(Data d) {
        return "acc".equals(d.tab) ? "\ud83d\udcb0" : d.net > 0 ? "\ud83e\udd11" : d.net < 0 ? "\ud83d\ude05" : "\ud83d\ude0e";
    }

    static final class Row implements Comparable<Row> {
        String id;
        String name;
        long balance;

        @Override
        public int compareTo(Row o) {
            return Long.compare(Math.abs(o.balance), Math.abs(balance));
        }
    }

    /** One expense category's total for the month. */
    static final class Cat implements Comparable<Cat> {
        int index;
        long sum;

        @Override
        public int compareTo(Cat o) {
            return Long.compare(o.sum, sum);
        }
    }

    static final class Data {
        String cur = "zł";
        String def = "zł";
        String lang = "en";
        String tab = "main";
        Locale loc = Locale.UK;
        boolean hide;
        boolean asc;
        boolean converted;
        /** Whether the section has anybody in it at all. */
        boolean any;
        long in;
        long out;
        long net;
        /** The largest balance in the list, for the share drawn behind each row. */
        long max;
        final List<Row> rows = new ArrayList<>();
        final List<String> currencies = new ArrayList<>();
        JSONArray people;
        JSONObject rates;
        double tmt;
        int base;
        int ink;
        int muted;
        int accent;
        int onAccent;
        int inC;
        int outC;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String a = intent == null ? null : intent.getAction();
        if (a != null && a.startsWith(ACTION)) {
            String what = a.substring(ACTION.length());
            SharedPreferences sp = Backup.prefs(context);
            if (what.equals("CUR")) {
                Data d = compute(context);
                if (!d.currencies.isEmpty()) {
                    int i = d.currencies.indexOf(d.cur);
                    sp.edit().putString("w_cur", d.currencies.get((i + 1) % d.currencies.size())).commit();
                }
            } else if (what.equals("HIDE")) {
                sp.edit().putBoolean("w_hide", !sp.getBoolean("w_hide", false)).commit();
            } else if (what.equals("SORT")) {
                sp.edit().putBoolean("w_asc", !sp.getBoolean("w_asc", false)).commit();
            } else if (what.equals("TABNEXT")) {
                String now = sp.getString("w_tab", "main");
                sp.edit().putString("w_tab", "main".equals(now) ? "fam" : "fam".equals(now) ? "acc" : "main").commit();
            } else if (what.startsWith("TAB_")) {
                sp.edit().putString("w_tab", what.substring(4)).commit();
            }
            updateAll(context);
            return;
        }
        super.onReceive(context, intent);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        updateAll(context);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        updateAll(context);
    }

    /** Redraws every placed widget of every kind. Called whenever anything changes. */
    static void updateAll(Context c) {
        AppWidgetManager m;
        try {
            m = AppWidgetManager.getInstance(c);
        } catch (Exception e) {
            return;
        }
        if (m == null) {
            return;
        }
        Map<String, Data> cache = new HashMap<>();
        for (int k = 0; k < KINDS.length; k++) {
            // One kind failing must not stop the others from updating.
            try {
                int[] ids = m.getAppWidgetIds(new ComponentName(c, KINDS[k]));
                if (ids == null || ids.length == 0) {
                    continue;
                }
                // Quick add and total always show People; spending always reads the accounts.
                String tab = k == QUICK || k == TOTAL ? "main" : k == SPENDING ? "acc" : null;
                String key = tab == null ? "" : tab;
                Data d = cache.get(key);
                if (d == null) {
                    d = compute(c, tab);
                    cache.put(key, d);
                    cache.put(d.tab, d);
                }
                for (int id : ids) {
                    Bundle o = m.getAppWidgetOptions(id);
                    int w = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
                    int h = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
                    m.updateAppWidget(id, view(c, k, d, w > 0 ? w : SIZE[k][0], h > 0 ? h : SIZE[k][1]));
                }
                if (k == DASHBOARD && Build.VERSION.SDK_INT < 31) {
                    m.notifyAppWidgetViewDataChanged(ids, R.id.w_list);
                }
            } catch (Exception ignored) {
            }
        }
    }

    /** One widget of the given kind, for a space of w x h dp. */
    static RemoteViews view(Context c, int kind, Data d, int w, int h) {
        switch (kind) {
            case MINI: return buildSmall(c, d, w, h);
            case QUICK: return buildBar(c, d, w);
            case TOTAL: return buildStrip(c, d, w, h);
            case TOP: return buildTop(c, d, h);
            case SPENDING: return buildSpend(c, d, w, h);
            default: return build(c, d, w);
        }
    }

    private static String code(String cur) {
        switch (cur) {
            case "zł": return "PLN";
            case "€": return "EUR";
            case "$": return "USD";
            case "₺": return "TRY";
            case "TL": return "TRY";
            case "£": return "GBP";
            default:
                String u = cur.toUpperCase(Locale.ROOT);
                return u.matches("[A-Z]{3}") ? u : null;
        }
    }

    private static double rate(String cur, JSONObject rates, double tmt) {
        String k = code(cur);
        if (k == null || rates == null) {
            return 0;
        }
        if ("TMT".equals(k) && tmt > 0) {
            return tmt;
        }
        return rates.optDouble(k, 0);
    }

    /** An amount in another currency, expressed in the widget's currency. NaN when no rate is known. */
    private static double convert(double amount, String from, Data d) {
        if (from.equals(d.cur)) {
            return amount;
        }
        double rFrom = rate(from, d.rates, d.tmt);
        double rTo = rate(d.cur, d.rates, d.tmt);
        return rFrom <= 0 || rTo <= 0 ? Double.NaN : amount / rFrom * rTo;
    }

    static String money(long cents, String cur, Locale loc) {
        return String.format(loc, "%,.2f", Math.abs(cents) / 100.0) + " " + cur;
    }

    static String signed(long cents, String cur, Locale loc) {
        return (cents > 0 ? "+" : cents < 0 ? "−" : "") + money(cents, cur, loc);
    }

    /** A balance for a small space: no currency, and no cents from 100,000 up. */
    static String compact(long cents, Locale loc) {
        double v = Math.abs(cents) / 100.0;
        return (cents > 0 ? "+" : cents < 0 ? "−" : "") + String.format(loc, v >= 100000 ? "%,.0f" : "%,.2f", v);
    }

    private static String read(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void addOnce(List<String> list, String s) {
        if (s != null && !s.isEmpty() && !list.contains(s)) {
            list.add(s);
        }
    }

    private static boolean inTab(JSONObject p, String tab) {
        boolean acc = p.optBoolean("acc", false);
        if ("acc".equals(tab)) {
            return acc;
        }
        return !acc && p.optBoolean("fam", false) == "fam".equals(tab);
    }

    /** Reads the wallet and works out everything the widgets show. Never throws. */
    static Data compute(Context c) {
        return compute(c, null);
    }

    /** Same, for one fixed section (null = the section chosen on the widget). */
    static Data compute(Context c, String forcedTab) {
        Data out = new Data();
        SharedPreferences sp = Backup.prefs(c);
        String tab = forcedTab != null ? forcedTab : sp.getString("w_tab", "main");
        out.tab = "fam".equals(tab) || "acc".equals(tab) ? tab : "main";
        out.hide = sp.getBoolean("w_hide", false);
        out.asc = sp.getBoolean("w_asc", false);
        String lang = Locale.getDefault().getLanguage();
        String palette = "phone";
        String theme = "system";
        try {
            File f = new File(c.getFilesDir(), Backup.DATA_FILE);
            if (f.exists()) {
                JSONObject d = new JSONObject(read(f));
                palette = d.optString("palette", palette);
                theme = d.optString("theme", theme);
                String def = d.optString("currency", "zł");
                out.def = def;
                out.cur = def;
                String l = d.optString("lang", "");
                if ("tr".equals(l) || "en".equals(l) || "tk".equals(l)) {
                    lang = l;
                }
                double tmt = d.optDouble("tmt", 0);
                out.tmt = Double.isNaN(tmt) ? 0 : tmt;
                String raw = sp.getString("rates", "");
                if (!raw.isEmpty()) {
                    out.rates = new JSONObject(raw).optJSONObject("rates");
                }
                JSONArray people = d.optJSONArray("people");
                out.people = people;

                // Currencies the chip cycles through.
                addOnce(out.currencies, def);
                for (int i = 0; people != null && i < people.length(); i++) {
                    JSONObject p = people.getJSONObject(i);
                    if (!inTab(p, out.tab)) {
                        continue;
                    }
                    JSONArray es = p.optJSONArray("entries");
                    for (int j = 0; es != null && j < es.length(); j++) {
                        addOnce(out.currencies, es.getJSONObject(j).optString("cur", def));
                    }
                }
                if (out.rates != null) {
                    for (String s : COMMON) {
                        addOnce(out.currencies, s);
                    }
                }
                String chosen = sp.getString("w_cur", def);
                out.cur = out.currencies.contains(chosen) ? chosen : def;

                boolean acc = "acc".equals(out.tab);
                double income = 0;
                double expense = 0;
                for (int i = 0; people != null && i < people.length(); i++) {
                    JSONObject p = people.getJSONObject(i);
                    if (!inTab(p, out.tab)) {
                        continue;
                    }
                    out.any = true;
                    JSONArray es = p.optJSONArray("entries");
                    double sum = 0;
                    boolean counted = false;
                    for (int j = 0; es != null && j < es.length(); j++) {
                        JSONObject e = es.getJSONObject(j);
                        String ec = e.optString("cur", def);
                        double amount = convert(e.optDouble("amount", 0), ec, out);
                        if (Double.isNaN(amount)) {
                            continue;
                        }
                        if (!ec.equals(out.cur)) {
                            out.converted = true;
                        }
                        sum += amount;
                        counted = true;
                        if (amount > 0) {
                            income += amount;
                        } else {
                            expense -= amount;
                        }
                    }
                    if (!counted) {
                        continue;
                    }
                    Row r = new Row();
                    r.id = p.optString("id", "");
                    r.name = p.optString("name", "?");
                    r.balance = Math.round(sum);
                    out.net += r.balance;
                    out.max = Math.max(out.max, Math.abs(r.balance));
                    if (r.balance > 0) {
                        out.in += r.balance;
                    } else {
                        out.out -= r.balance;
                    }
                    out.rows.add(r);
                }
                if (acc) {
                    // For accounts the two small totals are income and expenses.
                    out.in = Math.round(income);
                    out.out = Math.round(expense);
                }
                Collections.sort(out.rows);
                if (out.asc) {
                    // Smallest first, but settled (zero) rows stay at the end.
                    List<Row> nonZero = new ArrayList<>();
                    List<Row> zero = new ArrayList<>();
                    for (Row r : out.rows) {
                        (r.balance == 0 ? zero : nonZero).add(r);
                    }
                    Collections.reverse(nonZero);
                    out.rows.clear();
                    out.rows.addAll(nonZero);
                    out.rows.addAll(zero);
                }
            }
        } catch (Exception ignored) {
        }
        colours(c, out, palette, theme);
        out.lang = "tr".equals(lang) || "tk".equals(lang) ? lang : "en";
        out.loc = "tr".equals(out.lang) ? new Locale("tr", "TR")
                : "tk".equals(out.lang) ? new Locale("tk", "TM") : Locale.UK;
        return out;
    }

    /**
     * This month's expenses across the accounts, in the widget's currency.
     * Fills {@code cats} with the categories that have any, biggest first.
     */
    static long spend(Data d, List<Cat> cats) {
        double[] sums = new double[CATS.length];
        double total = 0;
        Calendar month = Calendar.getInstance();
        month.set(Calendar.DAY_OF_MONTH, 1);
        month.set(Calendar.HOUR_OF_DAY, 0);
        month.set(Calendar.MINUTE, 0);
        month.set(Calendar.SECOND, 0);
        month.set(Calendar.MILLISECOND, 0);
        long from = month.getTimeInMillis();
        try {
            for (int i = 0; d.people != null && i < d.people.length(); i++) {
                JSONObject p = d.people.getJSONObject(i);
                if (!p.optBoolean("acc", false)) {
                    continue;
                }
                JSONArray es = p.optJSONArray("entries");
                for (int j = 0; es != null && j < es.length(); j++) {
                    JSONObject e = es.getJSONObject(j);
                    double amount = e.optDouble("amount", 0);
                    if (!(amount < 0) || e.optLong("date", 0) < from) {
                        continue;
                    }
                    double spent = convert(-amount, e.optString("cur", d.def), d);
                    if (Double.isNaN(spent)) {
                        continue;
                    }
                    int k = CATS.length - 1;
                    String cat = e.optString("cat", "");
                    for (int x = 0; x < CATS.length; x++) {
                        if (CATS[x][0].equals(cat)) {
                            k = x;
                        }
                    }
                    sums[k] += spent;
                    total += spent;
                }
            }
        } catch (Exception ignored) {
        }
        for (int k = 0; k < sums.length; k++) {
            if (Math.round(sums[k]) > 0) {
                Cat cat = new Cat();
                cat.index = k;
                cat.sum = Math.round(sums[k]);
                cats.add(cat);
            }
        }
        Collections.sort(cats);
        return Math.round(total);
    }

    private static String word(String lang, String en, String tr, String tk) {
        return "tr".equals(lang) ? tr : "tk".equals(lang) ? tk : en;
    }

    private static PendingIntent broadcast(Context c, int code, String what) {
        Intent i = new Intent(c, HasapWidget.class).setAction(ACTION + what);
        // Foreground priority: without it Android may hold the tap back while the app is asleep.
        i.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        return PendingIntent.getBroadcast(c, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static String initials(String name) {
        String[] w = name.trim().split("\\s+");
        StringBuilder b = new StringBuilder();
        if (w.length > 0 && !w[0].isEmpty()) {
            b.appendCodePoint(w[0].codePointAt(0));
        }
        if (w.length > 1 && !w[w.length - 1].isEmpty()) {
            b.appendCodePoint(w[w.length - 1].codePointAt(0));
        }
        return b.length() == 0 ? "?" : b.toString().toUpperCase();
    }

    /** One line: the share of the largest balance drawn behind, a colour badge, the name and the amount. */
    private static RemoteViews line(Context c, Data d, Row r) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_row);
        int[] badge = badge(r.name);
        v.setTextViewText(R.id.w_av, initials(r.name));
        v.setTextColor(R.id.w_av, Build.VERSION.SDK_INT >= 31 ? badge[1] : d.ink);
        tint(v, R.id.w_av, badge[0]);
        v.setTextViewText(R.id.w_name, r.name);
        v.setTextColor(R.id.w_name, d.ink);
        String amount = "acc".equals(d.tab)
                ? (r.balance < 0 ? "−" : "") + money(r.balance, d.cur, d.loc)
                : signed(r.balance, d.cur, d.loc);
        v.setTextViewText(R.id.w_amt, d.hide ? MASK : amount);
        v.setTextColor(R.id.w_amt, r.balance > 0 ? d.inC : r.balance < 0 ? d.outC : d.muted);

        // The share bar is a solid colour that the layout fades. Both bars stay in the layout
        // (one hidden) so that the visible one is given the row's height.
        boolean plus = r.balance >= 0;
        int shown = plus ? R.id.w_fill_in : R.id.w_fill_out;
        int share = d.hide || d.max <= 0 ? 0 : (int) Math.round(1000.0 * Math.abs(r.balance) / d.max);
        if (share < 40) {
            share = 0;                                  // a sliver that thin only looks like a smudge
        }
        v.setViewVisibility(R.id.w_fill_in, plus ? View.VISIBLE : View.INVISIBLE);
        v.setViewVisibility(R.id.w_fill_out, plus ? View.INVISIBLE : View.VISIBLE);
        v.setProgressBar(shown, 1000, share, false);
        if (Build.VERSION.SDK_INT >= 31) {
            v.setColorStateList(shown, "setProgressTintList", ColorStateList.valueOf(plus ? d.inC : d.outC));
        }
        return v;
    }

    /** A line of the scrolling list; a tap opens that person or account. */
    static RemoteViews row(Context c, Data d, Row r) {
        RemoteViews v = line(c, d, r);
        v.setOnClickFillInIntent(R.id.w_row, new Intent().putExtra("person", r.id));
        return v;
    }

    private static String tabLabel(String lang, String tab) {
        return "acc".equals(tab) ? word(lang, "Accounts", "Hesaplar", "Hasaplar")
                : "fam".equals(tab) ? word(lang, "Family", "Aile", "Maşgala")
                : word(lang, "People", "Kişiler", "Adamlar");
    }

    /** What the balance means, in a few words. */
    private static String label(Data d) {
        String s = "acc".equals(d.tab) ? word(d.lang, "Total funds", "Toplam varlık", "Jemi serişde")
                : d.net > 0 ? word(d.lang, "You are owed", "Alacaklısın", "Algyň bar")
                : d.net < 0 ? word(d.lang, "You owe", "Borçlusun", "Bergiň bar")
                : word(d.lang, "All settled", "Hesap kapandı", "Hasap ýapyldy");
        return (d.converted ? "≈ " : "") + s;
    }

    /** What the list area says when there is nothing to list. */
    private static String nothing(Data d) {
        boolean acc = "acc".equals(d.tab);
        if (!d.any) {
            return acc ? word(d.lang, "No accounts yet. Tap + to add one.", "Henüz hesap yok. Eklemek için + düğmesine dokun.", "Entek hasap ýok. Goşmak üçin + düwmesine bas.")
                    : word(d.lang, "Nobody here yet. Tap + to add a debt.", "Henüz kimse yok. Borç eklemek için + düğmesine dokun.", "Entek hiç kim ýok. Bergi goşmak üçin + düwmesine bas.");
        }
        return acc ? word(d.lang, "No accounts in this currency", "Bu para biriminde hesap yok", "Bu pul birliginde hasap ýok")
                : word(d.lang, "No debts in this currency", "Bu para biriminde borç yok", "Bu pul birliginde bergi ýok");
    }

    private static String netText(Data d) {
        return d.hide ? MASK : signed(d.net, d.cur, d.loc);
    }

    private static Intent app(Context c) {
        return new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    private static PendingIntent openApp(Context c) {
        return PendingIntent.getActivity(c, 1, app(c),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent openAdd(Context c, Data d) {
        Intent add = app(c).setAction("app.tally.wallet.ADD_" + d.tab).putExtra("add", d.tab);
        return PendingIntent.getActivity(c, 4, add,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent openAddFor(Context c, int slot, String kind, String id) {
        Intent add = app(c).setAction("app.tally.wallet.ADDFOR_" + slot).putExtra("add", kind + ":" + id);
        return PendingIntent.getActivity(c, 30 + slot, add,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent openPerson(Context c, int slot, String id) {
        Intent open = app(c).setAction("app.tally.wallet.OPEN_" + slot).putExtra("person", id);
        return PendingIntent.getActivity(c, 40 + slot, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Draws a figure, or returns null so the widget falls back to ordinary text. */
    private static Bitmap draw(Context c, String text, float boxDp, float sizeDp, float grow, int color) {
        try {
            return WidgetArt.figure(c, text, boxDp, sizeDp, grow, color);
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    /** Shows the drawn figure, or the same amount as ordinary text when it couldn't be drawn. */
    private static void figure(RemoteViews v, Bitmap art, String text, String spoken, int color) {
        v.setTextViewText(R.id.w_net, text);
        v.setTextColor(R.id.w_net, color);
        if (art != null) {
            v.setImageViewBitmap(R.id.w_fig, art);
            v.setContentDescription(R.id.w_fig, spoken);
        }
        v.setViewVisibility(R.id.w_fig, art != null ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.w_net, art != null ? View.GONE : View.VISIBLE);
    }

    private static void plusButton(Context c, RemoteViews v, Data d) {
        tint(v, R.id.w_add, d.accent);
        v.setTextColor(R.id.w_add, d.onAccent);
        v.setContentDescription(R.id.w_add, word(d.lang, "Add", "Ekle", "Goş"));
        v.setOnClickPendingIntent(R.id.w_add, openAdd(c, d));
    }

    /** Dashboard: section tabs, the balance block, everyone in a scrolling list. */
    static RemoteViews build(Context c, Data d, int w) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        boolean acc = "acc".equals(d.tab);
        tint(v, R.id.w_root, d.base);

        // Section names as tabs, with a bar under the open one. Sized so all three fit the row.
        int[][] tabs = {{R.id.w_tab_main, R.id.w_tab_main_t, R.id.w_tab_main_b},
                {R.id.w_tab_fam, R.id.w_tab_fam_t, R.id.w_tab_fam_b},
                {R.id.w_tab_acc, R.id.w_tab_acc_t, R.id.w_tab_acc_b}};
        float size = 17;
        try {
            float ems = 0;
            for (String tab : TABS) {
                ems += WidgetArt.headingWidth(c, tabLabel(d.lang, tab));
            }
            size = Math.max(11, Math.min(17, (w - 122) / ems));
        } catch (Exception ignored) {
        }
        for (int i = 0; i < TABS.length; i++) {
            boolean on = TABS[i].equals(d.tab);
            v.setTextViewText(tabs[i][1], tabLabel(d.lang, TABS[i]));
            v.setTextViewTextSize(tabs[i][1], TypedValue.COMPLEX_UNIT_DIP, size);
            v.setTextColor(tabs[i][1], on ? d.ink : d.muted);
            v.setViewVisibility(tabs[i][2], on ? View.VISIBLE : View.INVISIBLE);
            tint(v, tabs[i][2], d.accent);
            v.setOnClickPendingIntent(tabs[i][0], broadcast(c, 10 + i, "TAB_" + TABS[i]));
        }
        plusButton(c, v, d);

        // The balance block.
        tint(v, R.id.w_hero, d.accent);
        v.setTextViewText(R.id.w_label, label(d) + " " + mood(d));
        v.setTextColor(R.id.w_label, d.onAccent);
        chip(v, R.id.w_hide, d.hide ? MASK : "123", d.onAccent);
        chip(v, R.id.w_sort, d.asc ? "↑" : "↓", d.onAccent);
        chip(v, R.id.w_cur, d.cur, d.onAccent);
        v.setOnClickPendingIntent(R.id.w_hide, broadcast(c, 20, "HIDE"));
        v.setOnClickPendingIntent(R.id.w_sort, broadcast(c, 21, "SORT"));
        v.setOnClickPendingIntent(R.id.w_cur, broadcast(c, 22, "CUR"));
        String in = d.hide ? MASK : money(d.in, d.cur, d.loc);
        String out = d.hide ? MASK : money(d.out, d.cur, d.loc);
        String inWord = acc ? word(d.lang, "Income", "Gelir", "Girdeji") : word(d.lang, "Owed to you", "Alacağın", "Algyň");
        String outWord = acc ? word(d.lang, "Expenses", "Gider", "Çykdajy") : word(d.lang, "You owe", "Borcun", "Bergiň");
        Bitmap art = null;
        try {
            art = WidgetArt.hero(c, netText(d), w - 56, 42, 1.2f, d.onAccent, d.hide ? 0 : d.in, d.hide ? 0 : d.out,
                    inWord + " " + in, outWord + " " + out, "↑ " + in, "↓ " + out);
        } catch (Exception | OutOfMemoryError ignored) {
        }
        figure(v, art, netText(d), label(d) + " " + netText(d) + ". " + inWord + " " + in + ", " + outWord + " " + out,
                d.onAccent);
        v.setOnClickPendingIntent(R.id.w_hero, openApp(c));

        v.setTextColor(R.id.w_empty, d.muted);
        v.setTextViewText(R.id.w_empty, nothing(d));

        // Scrolling list. On Android 12+ the rows travel with the rest of the widget, so the
        // list always changes together with the totals. Older phones load them from a service.
        if (Build.VERSION.SDK_INT >= 31) {
            RemoteViews.RemoteCollectionItems.Builder items = new RemoteViews.RemoteCollectionItems.Builder();
            for (int i = 0; i < d.rows.size() && i < 80; i++) {
                items.addItem(i, row(c, d, d.rows.get(i)));
            }
            items.setViewTypeCount(1);
            v.setRemoteAdapter(R.id.w_list, items.build());
        } else {
            Intent svc = new Intent(c, HasapWidgetService.class);
            svc.setData(Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME)));
            v.setRemoteAdapter(R.id.w_list, svc);
        }
        v.setEmptyView(R.id.w_list, R.id.w_empty);
        v.setPendingIntentTemplate(R.id.w_list, PendingIntent.getActivity(c, 2, app(c),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE));
        return v;
    }

    /** Mini: one section's balance filling a colour block. */
    static RemoteViews buildSmall(Context c, Data d, int w, int h) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_small);
        tint(v, R.id.w_root, d.accent);
        chip(v, R.id.w_tab, tabLabel(d.lang, d.tab), d.onAccent);
        chip(v, R.id.w_cur, d.cur, d.onAccent);
        v.setTextViewText(R.id.w_label, label(d) + " " + mood(d));
        v.setTextColor(R.id.w_label, d.onAccent);
        String text = d.hide ? MASK : compact(d.net, d.loc);
        float size = Math.max(18, Math.min(72, (h - 82) / 0.98f));
        figure(v, draw(c, text, w - 28, size, 1, d.onAccent), text, label(d) + " " + netText(d), d.onAccent);
        v.setOnClickPendingIntent(R.id.w_tab, broadcast(c, 23, "TABNEXT"));
        v.setOnClickPendingIntent(R.id.w_cur, broadcast(c, 22, "CUR"));
        v.setOnClickPendingIntent(R.id.w_root, openApp(c));
        return v;
    }

    /** Who was touched last: people (Family included) and accounts, newest first. */
    private static List<List<Row>> recent(Data d) {
        List<Row> people = new ArrayList<>();
        List<Row> accounts = new ArrayList<>();
        try {
            for (int i = 0; d.people != null && i < d.people.length(); i++) {
                JSONObject p = d.people.getJSONObject(i);
                JSONArray es = p.optJSONArray("entries");
                long last = 0;
                for (int j = 0; es != null && j < es.length(); j++) {
                    last = Math.max(last, es.getJSONObject(j).optLong("date", 0));
                }
                Row r = new Row();
                r.id = p.optString("id", "");
                r.name = p.optString("name", "?");
                r.balance = last;                       // reused here as "last touched"
                (p.optBoolean("acc", false) ? accounts : people).add(r);
            }
        } catch (Exception ignored) {
        }
        Collections.sort(people);
        Collections.sort(accounts);
        List<List<Row>> out = new ArrayList<>();
        out.add(people);
        out.add(accounts);
        return out;
    }

    /**
     * Quick add: the People balance, the three people touched last (tap = add a debt for
     * them) and the accounts touched last (tap = add an expense).
     */
    static RemoteViews buildBar(Context c, Data d, int w) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_bar);
        tint(v, R.id.w_root, d.base);
        int color = d.net > 0 ? d.inC : d.net < 0 ? d.outC : d.ink;
        figure(v, draw(c, netText(d), w - 74, 34 / 0.98f, 1, color), netText(d), label(d) + " " + netText(d), color);
        v.setOnClickPendingIntent(R.id.w_fig, openApp(c));
        v.setOnClickPendingIntent(R.id.w_net, openApp(c));
        plusButton(c, v, d);

        List<List<Row>> last = recent(d);
        int[][] ids = {{R.id.w_p1, R.id.w_p2, R.id.w_p3}, {R.id.w_a1, R.id.w_a2, R.id.w_a3}};
        int[] rows = {R.id.w_rowp, R.id.w_rowa};
        String[] kinds = {"for", "exp"};
        for (int g = 0; g < 2; g++) {
            List<Row> list = last.get(g);
            v.setViewVisibility(rows[g], list.isEmpty() ? View.GONE : View.VISIBLE);
            for (int i = 0; i < 3; i++) {
                int id = ids[g][i];
                if (i >= list.size()) {
                    v.setViewVisibility(id, View.INVISIBLE);
                    continue;
                }
                Row r = list.get(i);
                v.setViewVisibility(id, View.VISIBLE);
                v.setTextViewText(id, (g == 0 ? "+ " : "− ") + r.name);
                if (g == 0) {
                    // People: a pill in that person's badge colours.
                    int[] badge = badge(r.name);
                    v.setTextColor(id, Build.VERSION.SDK_INT >= 31 ? badge[1] : d.onAccent);
                    tint(v, id, badge[0]);
                } else {
                    // Accounts: a quiet pill.
                    v.setTextColor(id, d.ink);
                    tint(v, id, (d.ink & 0x00FFFFFF) | 0x1F000000);
                }
                v.setOnClickPendingIntent(id, openAddFor(c, g * 3 + i, kinds[g], r.id));
            }
        }
        return v;
    }

    /** Total: the People balance stretched across one row of the home screen. */
    static RemoteViews buildStrip(Context c, Data d, int w, int h) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_strip);
        tint(v, R.id.w_root, d.accent);
        chip(v, R.id.w_cur, d.cur, d.onAccent);
        float size = Math.max(18, Math.min(46, (h - 14) / 0.98f));
        figure(v, draw(c, netText(d), w - 90, size, 1, d.onAccent), netText(d), label(d) + " " + netText(d), d.onAccent);
        v.setOnClickPendingIntent(R.id.w_cur, broadcast(c, 22, "CUR"));
        v.setOnClickPendingIntent(R.id.w_root, openApp(c));
        return v;
    }

    /** Top: the biggest balances in the chosen section, as many as the height has room for. */
    static RemoteViews buildTop(Context c, Data d, int h) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_top);
        tint(v, R.id.w_root, d.base);
        v.setTextViewText(R.id.w_title, tabLabel(d.lang, d.tab));
        v.setTextColor(R.id.w_title, d.ink);
        chip(v, R.id.w_cur, d.cur, d.ink);
        v.setOnClickPendingIntent(R.id.w_title, broadcast(c, 23, "TABNEXT"));
        v.setOnClickPendingIntent(R.id.w_cur, broadcast(c, 22, "CUR"));
        v.setOnClickPendingIntent(R.id.w_root, openApp(c));

        List<Row> top = new ArrayList<>();
        for (Row r : d.rows) {
            if (r.balance != 0) {
                top.add(r);
            }
        }
        Collections.sort(top);
        v.removeAllViews(R.id.w_rows);
        int room = Math.max(1, Math.min(6, (h - 58) / 40));
        for (int i = 0; i < top.size() && i < room; i++) {
            RemoteViews line = line(c, d, top.get(i));
            line.setOnClickPendingIntent(R.id.w_row, openPerson(c, i, top.get(i).id));
            v.addView(R.id.w_rows, line);
        }
        v.setViewVisibility(R.id.w_empty, top.isEmpty() ? View.VISIBLE : View.GONE);
        v.setTextColor(R.id.w_empty, d.muted);
        v.setTextViewText(R.id.w_empty, nothing(d));
        return v;
    }

    /** Spending: this month's expenses from the accounts, and the biggest categories that fit. */
    static RemoteViews buildSpend(Context c, Data d, int w, int h) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_spend);
        tint(v, R.id.w_root, d.base);
        tint(v, R.id.w_hero, d.accent);
        List<Cat> cats = new ArrayList<>();
        long total = spend(d, cats);
        String label = (d.converted ? "≈ " : "") + word(d.lang, "Spent this month", "Bu ay harcanan", "Şu aý harçlanan");
        v.setTextViewText(R.id.w_label, label);
        v.setTextColor(R.id.w_label, d.onAccent);
        chip(v, R.id.w_cur, d.cur, d.onAccent);
        String text = d.hide ? MASK : money(total, d.cur, d.loc);
        float size = Math.max(16, Math.min(44, (h - 92) / 0.98f));
        figure(v, draw(c, text, (w - 32) / 2f - 24, size, 1, d.onAccent), text, label + " " + text, d.onAccent);
        v.setOnClickPendingIntent(R.id.w_cur, broadcast(c, 22, "CUR"));
        v.setOnClickPendingIntent(R.id.w_root, openApp(c));

        int col = "tr".equals(d.lang) ? 3 : "tk".equals(d.lang) ? 4 : 2;
        v.removeAllViews(R.id.w_rows);
        int room = Math.max(1, Math.min(6, (h - 26) / 27));
        for (int i = 0; i < cats.size() && i < room; i++) {
            Cat cat = cats.get(i);
            RemoteViews line = new RemoteViews(c.getPackageName(), R.layout.widget_cat_row);
            line.setTextViewText(R.id.w_name, CATS[cat.index][1] + " " + CATS[cat.index][col]);
            line.setTextColor(R.id.w_name, d.ink);
            line.setTextViewText(R.id.w_amt, d.hide ? MASK : String.format(d.loc, "%,.0f", cat.sum / 100.0));
            line.setTextColor(R.id.w_amt, d.ink);
            v.addView(R.id.w_rows, line);
        }
        v.setViewVisibility(R.id.w_empty, cats.isEmpty() ? View.VISIBLE : View.GONE);
        v.setTextColor(R.id.w_empty, d.muted);
        v.setTextViewText(R.id.w_empty, d.any
                ? word(d.lang, "No expenses yet this month", "Bu ay henüz harcama yok", "Şu aý entek çykdajy ýok")
                : word(d.lang, "Add an account in the app to see your spending here", "Harcamalarını burada görmek için uygulamada hesap ekle", "Çykdajylaryňy şu ýerde görmek üçin programmada hasap goş"));
        return v;
    }
}

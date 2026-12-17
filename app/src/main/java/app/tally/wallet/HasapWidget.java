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
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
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
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Home screen widget.
 *
 * Sections: People, Family, Accounts (tap a tab). Options in the top row:
 * hide amounts, sort order, currency. "+" opens the add form in the app and a
 * row opens that person or account. Debts in other currencies are converted
 * into the chosen one with the last downloaded exchange rates.
 */
public class HasapWidget extends AppWidgetProvider {

    private static final String ACTION = "app.tally.wallet.WIDGET_";
    private static final String[] TABS = {"main", "fam", "acc"};
    private static final String[] COMMON = {"€", "$", "TMT", "zł", "₺"};
    static final String MASK = "••••";

    private static final String[] PAL_NAMES = {"ocean", "sunset", "candy", "lime", "grape"};
    /** Per colour set: light {background, text, accent, text on accent}, then the same four for dark. */
    private static final int[][] PAL_COLORS = {
            {0xFFCFE6FF, 0xFF06305E, 0xFF0B6BCB, 0xFFFFFFFF, 0xFF0F3D6E, 0xFFD3E8FF, 0xFF7DB9FF, 0xFF04284F},   // ocean
            {0xFFFFD9C7, 0xFF5C1A07, 0xFFD2431F, 0xFFFFFFFF, 0xFF6E2A14, 0xFFFFE0D4, 0xFFFF9B7A, 0xFF4F1404},   // sunset
            {0xFFFFD3E8, 0xFF5A0B32, 0xFFD6297B, 0xFFFFFFFF, 0xFF6B1741, 0xFFFFD9EA, 0xFFFF8CC0, 0xFF4D0629},   // candy
            {0xFFDDF3B5, 0xFF1F3A02, 0xFF447A0A, 0xFFFFFFFF, 0xFF35550F, 0xFFE4F6C4, 0xFFB4E36A, 0xFF1D3600},   // lime
            {0xFFE1D4FF, 0xFF260C66, 0xFF6B3FD4, 0xFFFFFFFF, 0xFF3D2385, 0xFFE6DBFF, 0xFFB79CFF, 0xFF230A5E},   // grape
    };
    /** Widget background per colour set: light, dark. */
    private static final int[][] PAL_BASE = {
            {0xFFF2F7FB, 0xFF131C24}, {0xFFFFF6F0, 0xFF211713}, {0xFFFFF4F9, 0xFF21131A},
            {0xFFF6FAEE, 0xFF181E11}, {0xFFF8F4FF, 0xFF1A1424}};
    /** Badge colours, picked from the name (same list as in the app): background, text. */
    private static final int[][] AV = {{0xFFFFD6E0, 0xFF8A1538}, {0xFFFFE2B8, 0xFF7A4300}, {0xFFFFF3B0, 0xFF665200}, {0xFFD4F5C4, 0xFF1F5C12}, {0xFFC4F1F0, 0xFF0B5754}, {0xFFCFE3FF, 0xFF123E7A}, {0xFFE2D6FF, 0xFF42207E}, {0xFFFAD4F5, 0xFF751868}};

    static int[] badge(String name) {
        int h = 0;
        for (int i = 0; i < name.length(); i++) {
            h = (h + name.charAt(i)) % AV.length;
        }
        return AV[h];
    }

    /**
     * Colours for the widget: a chosen colour set, or the phone's own colours.
     * base/ink = widget background and its text; bg/fg = the total panel and its text.
     */
    private static void colours(Context c, Data out, String palette, String theme) {
        boolean night = "dark".equals(theme) || (!"light".equals(theme)
                && (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES);
        if (Build.VERSION.SDK_INT < 31) {
            // Backgrounds can't be recoloured here, so the text must match the built-in ones.
            out.base = c.getColor(R.color.w_bg);
            out.ink = c.getColor(R.color.w_fg);
            out.bg = out.base;
            out.fg = out.ink;
            out.accent = out.ink;
            out.onAccent = out.base;
            out.inC = c.getColor(R.color.w_in);
            out.outC = c.getColor(R.color.w_out);
            return;
        }
        out.inC = night ? 0xFF56C7A6 : 0xFF0E6B55;
        out.outC = night ? 0xFFF08D73 : 0xFFB8452C;
        out.ink = night ? 0xFFECEFED : 0xFF151A1B;
        for (int i = 0; i < PAL_NAMES.length; i++) {
            if (PAL_NAMES[i].equals(palette)) {
                int o = night ? 4 : 0;
                out.base = PAL_BASE[i][night ? 1 : 0];
                out.bg = PAL_COLORS[i][o];
                out.fg = PAL_COLORS[i][o + 1];
                out.accent = PAL_COLORS[i][o + 2];
                out.onAccent = PAL_COLORS[i][o + 3];
                return;
            }
        }
        out.base = c.getColor(night ? android.R.color.system_neutral1_900 : android.R.color.system_neutral1_50);
        out.ink = c.getColor(night ? android.R.color.system_neutral1_50 : android.R.color.system_neutral1_900);
        out.bg = c.getColor(night ? android.R.color.system_accent1_700 : android.R.color.system_accent1_100);
        out.fg = c.getColor(night ? android.R.color.system_accent1_100 : android.R.color.system_accent1_900);
        out.accent = c.getColor(night ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
        out.onAccent = c.getColor(night ? android.R.color.system_accent1_800 : android.R.color.system_accent1_0);
    }

    /** Recolours a rounded background. Needs Android 12; older phones keep the built-in colours. */
    private static void tint(RemoteViews v, int id, int color) {
        if (Build.VERSION.SDK_INT >= 31) {
            v.setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(color));
        }
    }

    private static void chip(RemoteViews v, int id, Data d) {
        tint(v, id, d.ink);
        v.setTextColor(id, d.ink);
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

    static final class Data {
        String cur = "zł";
        String lang = "en";
        String tab = "main";
        Locale loc = Locale.UK;
        boolean hide;
        boolean asc;
        boolean converted;
        long in;
        long out;
        long net;
        final List<Row> rows = new ArrayList<>();
        final List<String> currencies = new ArrayList<>();
        int base;
        int ink;
        int inC;
        int outC;
        int bg;
        int fg;
        int accent;
        int onAccent;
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

    /** Redraws every placed widget of all three kinds. Called whenever anything changes. */
    static void updateAll(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            Class<?>[] kinds = {HasapWidget.class, HasapWidgetSmall.class, HasapWidgetBar.class};
            Data d = null;
            for (int k = 0; k < kinds.length; k++) {
                int[] ids = m.getAppWidgetIds(new ComponentName(c, kinds[k]));
                if (ids == null || ids.length == 0) {
                    continue;
                }
                if (d == null) {
                    d = compute(c);
                }
                m.updateAppWidget(ids, k == 0 ? build(c, d) : k == 1 ? buildSmall(c, d) : buildBar(c));
                if (k == 0 && Build.VERSION.SDK_INT < 31) {
                    m.notifyAppWidgetViewDataChanged(ids, R.id.w_list);
                }
            }
        } catch (Exception ignored) {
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

    static String money(long cents, String cur, Locale loc) {
        return String.format(loc, "%,.2f", Math.abs(cents) / 100.0) + " " + cur;
    }

    static String signed(long cents, String cur, Locale loc) {
        return (cents > 0 ? "+" : cents < 0 ? "−" : "") + money(cents, cur, loc);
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

    /** Reads the wallet and works out everything the widget shows. Never throws. */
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
                String l = d.optString("lang", "");
                if ("tr".equals(l) || "en".equals(l) || "tk".equals(l)) {
                    lang = l;
                }
                double tmt = d.optDouble("tmt", 0);
                if (Double.isNaN(tmt)) {
                    tmt = 0;
                }
                JSONObject rates = null;
                String raw = sp.getString("rates", "");
                if (!raw.isEmpty()) {
                    rates = new JSONObject(raw).optJSONObject("rates");
                }
                JSONArray people = d.optJSONArray("people");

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
                if (rates != null) {
                    for (String s : COMMON) {
                        addOnce(out.currencies, s);
                    }
                }
                String chosen = sp.getString("w_cur", def);
                out.cur = out.currencies.contains(chosen) ? chosen : def;

                boolean acc = "acc".equals(out.tab);
                double rTo = rate(out.cur, rates, tmt);
                double income = 0;
                double expense = 0;
                for (int i = 0; people != null && i < people.length(); i++) {
                    JSONObject p = people.getJSONObject(i);
                    if (!inTab(p, out.tab)) {
                        continue;
                    }
                    JSONArray es = p.optJSONArray("entries");
                    double sum = 0;
                    boolean counted = false;
                    for (int j = 0; es != null && j < es.length(); j++) {
                        JSONObject e = es.getJSONObject(j);
                        double amount = e.optDouble("amount", 0);
                        String ec = e.optString("cur", def);
                        if (!ec.equals(out.cur)) {
                            double rFrom = rate(ec, rates, tmt);
                            if (rFrom <= 0 || rTo <= 0) {
                                continue;
                            }
                            amount = amount / rFrom * rTo;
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

    /** One line of the list: coloured initials badge, name, amount. */
    static RemoteViews row(Context c, Data data, Row r) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_row);
        int[] badge = badge(r.name);
        v.setTextViewText(R.id.w_av, initials(r.name));
        v.setTextColor(R.id.w_av, Build.VERSION.SDK_INT >= 31 ? badge[1] : data.ink);
        tint(v, R.id.w_av, badge[0]);
        v.setTextViewText(R.id.w_name, r.name);
        v.setTextColor(R.id.w_name, data.ink);
        String amount = "acc".equals(data.tab)
                ? (r.balance < 0 ? "−" : "") + money(r.balance, data.cur, data.loc)
                : signed(r.balance, data.cur, data.loc);
        v.setTextViewText(R.id.w_amt, data.hide ? MASK : amount);
        v.setTextColor(R.id.w_amt, r.balance > 0 ? data.inC : r.balance < 0 ? data.outC : data.ink);
        v.setOnClickFillInIntent(R.id.w_row, new Intent().putExtra("person", r.id));
        return v;
    }

    private static String tabLabel(Data d) {
        return "acc".equals(d.tab) ? word(d.lang, "Accounts", "Hesaplar", "Hasaplar")
                : "fam".equals(d.tab) ? word(d.lang, "Family", "Aile", "Maşgala")
                : word(d.lang, "People", "Kişiler", "Adamlar");
    }

    private static PendingIntent openApp(Context c) {
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent openAdd(Context c, Data d) {
        Intent add = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .setAction("app.tally.wallet.ADD_" + d.tab).putExtra("add", d.tab);
        return PendingIntent.getActivity(c, 4, add,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static String netText(Data d) {
        return d.hide ? MASK : (d.converted ? "≈ " : "") + signed(d.net, d.cur, d.loc) + "  " + mood(d);
    }

    /** The coloured panel with the label, the total, the owed/owe bar and the two small totals. */
    private static void hero(RemoteViews v, Data d) {
        String label = "acc".equals(d.tab)
                ? word(d.lang, "Total funds", "Toplam varlık", "Jemi serişde")
                : word(d.lang, "Net balance", "Net bakiye", "Arassa galyndy");
        tint(v, R.id.w_hero, d.bg);
        v.setTextViewText(R.id.w_label, label.toUpperCase(d.loc));
        v.setTextColor(R.id.w_label, d.fg);
        v.setTextViewText(R.id.w_net, netText(d));
        v.setTextColor(R.id.w_net, d.fg);
        v.setTextViewText(R.id.w_in, "↑ " + (d.hide ? MASK : money(d.in, d.cur, d.loc)));
        v.setTextViewText(R.id.w_out, "↓ " + (d.hide ? MASK : money(d.out, d.cur, d.loc)));
        v.setTextColor(R.id.w_in, d.inC);
        v.setTextColor(R.id.w_out, d.outC);
        if (d.in + d.out > 0) {
            v.setViewVisibility(R.id.w_beam, View.VISIBLE);
            v.setProgressBar(R.id.w_beam, 1000, (int) Math.round(1000.0 * d.in / (d.in + d.out)), false);
        } else {
            v.setViewVisibility(R.id.w_beam, View.GONE);
        }
    }

    /** Compact square widget: one section's total. */
    static RemoteViews buildSmall(Context c, Data d) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_small);
        tint(v, R.id.w_root, d.base);
        v.setTextViewText(R.id.w_tab, tabLabel(d));
        tint(v, R.id.w_tab, d.accent);
        v.setTextColor(R.id.w_tab, d.onAccent);
        v.setTextViewText(R.id.w_cur, d.cur);
        chip(v, R.id.w_cur, d);
        hero(v, d);
        v.setOnClickPendingIntent(R.id.w_tab, broadcast(c, 23, "TABNEXT"));
        v.setOnClickPendingIntent(R.id.w_cur, broadcast(c, 22, "CUR"));
        v.setOnClickPendingIntent(R.id.w_hero, openApp(c));
        return v;
    }

    /** Who was touched last: up to three people (Family included) and up to three accounts. */
    private static List<List<Row>> recent(Context c) {
        List<Row> people = new ArrayList<>();
        List<Row> accounts = new ArrayList<>();
        try {
            File f = new File(c.getFilesDir(), Backup.DATA_FILE);
            if (f.exists()) {
                JSONArray all = new JSONObject(read(f)).optJSONArray("people");
                for (int i = 0; all != null && i < all.length(); i++) {
                    JSONObject p = all.getJSONObject(i);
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

    private static PendingIntent openAddFor(Context c, int slot, String kind, String id) {
        Intent add = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .setAction("app.tally.wallet.ADDFOR_" + slot).putExtra("add", kind + ":" + id);
        return PendingIntent.getActivity(c, 30 + slot, add,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /**
     * Quick-add widget: the People total, the three people touched last (tap = add a debt
     * for them) and the accounts touched last (tap = add an expense).
     */
    static RemoteViews buildBar(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_bar);
        Data d = compute(c, "main");
        tint(v, R.id.w_root, d.base);
        v.setTextViewText(R.id.w_label, tabLabel(d).toUpperCase(d.loc));
        v.setTextColor(R.id.w_label, d.ink);
        v.setTextViewText(R.id.w_net, netText(d));
        v.setTextColor(R.id.w_net, d.ink);
        tint(v, R.id.w_add, d.accent);
        v.setTextColor(R.id.w_add, d.onAccent);
        v.setOnClickPendingIntent(R.id.w_net, openApp(c));
        v.setOnClickPendingIntent(R.id.w_add, openAdd(c, d));

        List<List<Row>> last = recent(c);
        int[][] ids = {{R.id.w_p1, R.id.w_p2, R.id.w_p3}, {R.id.w_a1, R.id.w_a2, R.id.w_a3}};
        int[] rows = {R.id.w_rowp, R.id.w_rowa};
        String[] kinds = {"for", "exp"};
        for (int g = 0; g < 2; g++) {
            List<Row> list = last.get(g);
            v.setViewVisibility(rows[g], list.isEmpty() ? View.GONE : View.VISIBLE);
            for (int i = 0; i < 3; i++) {
                if (i < list.size()) {
                    Row r = list.get(i);
                    int[] badge = badge(r.name);
                    v.setViewVisibility(ids[g][i], View.VISIBLE);
                    v.setTextViewText(ids[g][i], (g == 0 ? "+ " : "− ") + r.name);
                    tint(v, ids[g][i], badge[0]);
                    v.setTextColor(ids[g][i], Build.VERSION.SDK_INT >= 31 ? badge[1] : d.onAccent);
                    v.setOnClickPendingIntent(ids[g][i], openAddFor(c, g * 3 + i, kinds[g], r.id));
                } else {
                    v.setViewVisibility(ids[g][i], View.INVISIBLE);
                }
            }
        }
        return v;
    }

    /** Dashboard widget. */
    static RemoteViews build(Context c, Data d) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        boolean acc = "acc".equals(d.tab);
        tint(v, R.id.w_root, d.base);
        v.setTextColor(R.id.w_title, d.ink);

        // Options row.
        v.setTextViewText(R.id.w_hide, d.hide ? MASK : "123");
        v.setTextViewText(R.id.w_sort, d.asc ? "↑" : "↓");
        v.setTextViewText(R.id.w_cur, d.currencies.size() > 1 ? d.cur + " ⇄" : d.cur);
        chip(v, R.id.w_hide, d);
        chip(v, R.id.w_sort, d);
        chip(v, R.id.w_cur, d);
        v.setOnClickPendingIntent(R.id.w_hide, broadcast(c, 20, "HIDE"));
        v.setOnClickPendingIntent(R.id.w_sort, broadcast(c, 21, "SORT"));
        v.setOnClickPendingIntent(R.id.w_cur, broadcast(c, 22, "CUR"));

        // Section tabs, drawn as one segmented control.
        tint(v, R.id.w_tabs, d.ink);
        int[] tabIds = {R.id.w_tab_main, R.id.w_tab_fam, R.id.w_tab_acc};
        String[] labels = {
                word(d.lang, "People", "Kişiler", "Adamlar"),
                word(d.lang, "Family", "Aile", "Maşgala"),
                word(d.lang, "Accounts", "Hesaplar", "Hasaplar")};
        for (int i = 0; i < TABS.length; i++) {
            boolean on = TABS[i].equals(d.tab);
            v.setTextViewText(tabIds[i], labels[i]);
            v.setInt(tabIds[i], "setBackgroundResource", on ? R.drawable.widget_tab_on : 0);
            if (on) {
                tint(v, tabIds[i], d.accent);
            }
            v.setTextColor(tabIds[i], on ? d.onAccent : d.ink);
            v.setOnClickPendingIntent(tabIds[i], broadcast(c, 10 + i, "TAB_" + TABS[i]));
        }
        tint(v, R.id.w_add, d.accent);
        v.setTextColor(R.id.w_add, d.onAccent);
        v.setOnClickPendingIntent(R.id.w_add, openAdd(c, d));

        hero(v, d);
        v.setOnClickPendingIntent(R.id.w_title, openApp(c));
        v.setOnClickPendingIntent(R.id.w_hero, openApp(c));

        v.setTextColor(R.id.w_empty, d.ink);
        v.setTextViewText(R.id.w_empty, acc
                ? word(d.lang, "No accounts in this currency", "Bu para biriminde hesap yok", "Bu pul birliginde hasap ýok")
                : word(d.lang, "No debts in this currency", "Bu para biriminde borç yok", "Bu pul birliginde bergi ýok"));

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
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        v.setPendingIntentTemplate(R.id.w_list, PendingIntent.getActivity(c, 2, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE));
        return v;
    }
}

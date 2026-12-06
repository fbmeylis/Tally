package app.tally.wallet;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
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
 * Home screen widget: net balance, owed against owe, and a scrolling list of
 * everyone on the People tab (Family and Accounts are left out). Tapping the currency chip
 * switches currency, and debts in other currencies are converted into it with
 * the last downloaded exchange rates.
 */
public class HasapWidget extends AppWidgetProvider {

    static final String ACTION_CUR = "app.tally.wallet.WIDGET_CUR";
    private static final String[] COMMON = {"€", "$", "TMT", "zł", "₺"};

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
        Locale loc = Locale.UK;
        String lang = "en";
        long in;
        boolean converted;
        long out;
        final List<Row> rows = new ArrayList<>();
        final List<String> currencies = new ArrayList<>();
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && ACTION_CUR.equals(intent.getAction())) {
            Data d = compute(context);
            if (!d.currencies.isEmpty()) {
                int i = d.currencies.indexOf(d.cur);
                String next = d.currencies.get((i + 1) % d.currencies.size());
                Backup.prefs(context).edit().putString("w_cur", next).commit();
            }
            updateAll(context);
            return;
        }
        super.onReceive(context, intent);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        try {
            manager.updateAppWidget(ids, build(context));
            manager.notifyAppWidgetViewDataChanged(ids, R.id.w_list);
        } catch (Exception ignored) {
        }
    }

    /** Redraws every placed widget. Called whenever the wallet changes. */
    static void updateAll(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            int[] ids = m.getAppWidgetIds(new ComponentName(c, HasapWidget.class));
            if (ids != null && ids.length > 0) {
                m.updateAppWidget(ids, build(c));
                m.notifyAppWidgetViewDataChanged(ids, R.id.w_list);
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

    /** Reads the wallet and works out everything the widget shows. Never throws. */
    static Data compute(Context c) {
        Data out = new Data();
        String lang = Locale.getDefault().getLanguage();
        try {
            File f = new File(c.getFilesDir(), Backup.DATA_FILE);
            if (f.exists()) {
                JSONObject d = new JSONObject(read(f));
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
                String raw = Backup.prefs(c).getString("rates", "");
                if (!raw.isEmpty()) {
                    rates = new JSONObject(raw).optJSONObject("rates");
                }
                JSONArray people = d.optJSONArray("people");

                // Currencies the chip cycles through.
                addOnce(out.currencies, def);
                for (int i = 0; people != null && i < people.length(); i++) {
                    JSONObject p = people.getJSONObject(i);
                    if (p.optBoolean("fam", false) || p.optBoolean("acc", false)) {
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
                String chosen = Backup.prefs(c).getString("w_cur", def);
                out.cur = out.currencies.contains(chosen) ? chosen : def;

                double rTo = rate(out.cur, rates, tmt);
                for (int i = 0; people != null && i < people.length(); i++) {
                    JSONObject p = people.getJSONObject(i);
                    if (p.optBoolean("fam", false) || p.optBoolean("acc", false)) {
                        continue;
                    }
                    JSONArray es = p.optJSONArray("entries");
                    double sum = 0;
                    boolean counted = false;
                    for (int j = 0; es != null && j < es.length(); j++) {
                        JSONObject e = es.getJSONObject(j);
                        double amount = e.optDouble("amount", 0);
                        String ec = e.optString("cur", def);
                        if (ec.equals(out.cur)) {
                            sum += amount;
                            counted = true;
                        } else if (rates != null) {
                            double rFrom = rate(ec, rates, tmt);
                            if (rFrom > 0 && rTo > 0) {
                                sum += amount / rFrom * rTo;
                                out.converted = true;
                                counted = true;
                            }
                        }
                    }
                    if (!counted) {
                        continue;
                    }
                    Row r = new Row();
                    r.id = p.optString("id", "");
                    r.name = p.optString("name", "?");
                    r.balance = Math.round(sum);
                    if (r.balance > 0) {
                        out.in += r.balance;
                    } else {
                        out.out -= r.balance;
                    }
                    out.rows.add(r);
                }
                Collections.sort(out.rows);
            }
        } catch (Exception ignored) {
        }
        out.lang = "tr".equals(lang) || "tk".equals(lang) ? lang : "en";
        out.loc = "tr".equals(out.lang) ? new Locale("tr", "TR")
                : "tk".equals(out.lang) ? new Locale("tk", "TM") : Locale.UK;
        return out;
    }

    static RemoteViews build(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        Data d = compute(c);

        v.setTextViewText(R.id.w_cur, d.currencies.size() > 1 ? d.cur + "  ⇄" : d.cur);
        v.setTextViewText(R.id.w_net, (d.converted ? "\u2248 " : "") + signed(d.in - d.out, d.cur, d.loc));
        v.setTextViewText(R.id.w_in, "↑ " + money(d.in, d.cur, d.loc));
        v.setTextViewText(R.id.w_out, "↓ " + money(d.out, d.cur, d.loc));
        if (d.in + d.out > 0) {
            v.setViewVisibility(R.id.w_beam, View.VISIBLE);
            v.setProgressBar(R.id.w_beam, 1000, (int) Math.round(1000.0 * d.in / (d.in + d.out)), false);
        } else {
            v.setViewVisibility(R.id.w_beam, View.GONE);
        }
        v.setTextViewText(R.id.w_empty, "tr".equals(d.lang) ? "Bu para biriminde borç yok"
                : "tk".equals(d.lang) ? "Bu pul birliginde bergi ýok" : "No debts in this currency");

        // Scrolling list of people.
        Intent svc = new Intent(c, HasapWidgetService.class);
        svc.setData(Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME)));
        v.setRemoteAdapter(R.id.w_list, svc);
        v.setEmptyView(R.id.w_list, R.id.w_empty);

        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(c, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        v.setPendingIntentTemplate(R.id.w_list, PendingIntent.getActivity(c, 2, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE));

        Intent cycle = new Intent(c, HasapWidget.class).setAction(ACTION_CUR);
        v.setOnClickPendingIntent(R.id.w_cur, PendingIntent.getBroadcast(c, 3, cycle,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return v;
    }
}

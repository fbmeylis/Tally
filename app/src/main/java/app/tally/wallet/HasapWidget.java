package app.tally.wallet;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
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
 * Home screen widget: net balance, owed against owe, and the three biggest
 * balances from the People tab (Family is left out). Shown in the default
 * currency; other currencies are converted when "All converted" is on.
 */
public class HasapWidget extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        try {
            manager.updateAppWidget(ids, build(context));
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
            }
        } catch (Exception ignored) {
        }
    }

    private static final class Row implements Comparable<Row> {
        String name;
        long balance;

        @Override
        public int compareTo(Row o) {
            return Long.compare(Math.abs(o.balance), Math.abs(balance));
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

    private static String money(long cents, String cur, Locale loc) {
        return String.format(loc, "%,.2f", Math.abs(cents) / 100.0) + " " + cur;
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

    static RemoteViews build(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);

        String cur = "zł";
        String lang = Locale.getDefault().getLanguage();
        long in = 0;
        long out = 0;
        List<Row> rows = new ArrayList<>();
        try {
            File f = new File(c.getFilesDir(), Backup.DATA_FILE);
            if (f.exists()) {
                JSONObject d = new JSONObject(read(f));
                cur = d.optString("currency", cur);
                String l = d.optString("lang", "");
                if ("tr".equals(l) || "en".equals(l)) {
                    lang = l;
                }
                boolean conv = d.optBoolean("conv", false);
                double tmt = d.optDouble("tmt", 0);
                if (Double.isNaN(tmt)) {
                    tmt = 0;
                }
                JSONObject rates = null;
                String raw = Backup.prefs(c).getString("rates", "");
                if (conv && !raw.isEmpty()) {
                    rates = new JSONObject(raw).optJSONObject("rates");
                }
                double rTo = rate(cur, rates, tmt);
                JSONArray people = d.optJSONArray("people");
                for (int i = 0; people != null && i < people.length(); i++) {
                    JSONObject p = people.getJSONObject(i);
                    if (p.optBoolean("fam", false)) {
                        continue;
                    }
                    JSONArray es = p.optJSONArray("entries");
                    double sum = 0;
                    for (int j = 0; es != null && j < es.length(); j++) {
                        JSONObject e = es.getJSONObject(j);
                        double amount = e.optDouble("amount", 0);
                        String ec = e.optString("cur", cur);
                        if (ec.equals(cur)) {
                            sum += amount;
                        } else if (rates != null) {
                            double rFrom = rate(ec, rates, tmt);
                            if (rFrom > 0 && rTo > 0) {
                                sum += amount / rFrom * rTo;
                            }
                        }
                    }
                    long b = Math.round(sum);
                    if (b > 0) {
                        in += b;
                    } else {
                        out -= b;
                    }
                    if (b != 0) {
                        Row r = new Row();
                        r.name = p.optString("name", "?");
                        r.balance = b;
                        rows.add(r);
                    }
                }
            }
        } catch (Exception ignored) {
        }

        boolean tr = "tr".equals(lang);
        Locale loc = tr ? new Locale("tr", "TR") : Locale.UK;
        long net = in - out;
        int green = c.getColor(R.color.w_in);
        int red = c.getColor(R.color.w_out);

        v.setTextViewText(R.id.w_label, tr ? "Net bakiye" : "Net balance");
        v.setTextViewText(R.id.w_net, (net > 0 ? "+" : net < 0 ? "−" : "") + money(net, cur, loc));
        v.setTextViewText(R.id.w_in, "↑ " + money(in, cur, loc));
        v.setTextViewText(R.id.w_out, "↓ " + money(out, cur, loc));
        if (in + out > 0) {
            v.setViewVisibility(R.id.w_beam, View.VISIBLE);
            v.setProgressBar(R.id.w_beam, 1000, (int) Math.round(1000.0 * in / (in + out)), false);
        } else {
            v.setViewVisibility(R.id.w_beam, View.GONE);
        }

        SpannableStringBuilder top = new SpannableStringBuilder();
        if (rows.isEmpty()) {
            top.append(tr ? "Henüz borç yok" : "No debts yet");
        } else {
            Collections.sort(rows);
            for (int i = 0; i < rows.size() && i < 3; i++) {
                Row r = rows.get(i);
                if (i > 0) {
                    top.append("\n");
                }
                String name = r.name.length() > 18 ? r.name.substring(0, 17) + "…" : r.name;
                top.append(name).append("  ");
                int start = top.length();
                top.append(r.balance > 0 ? "+" : "−").append(money(r.balance, cur, loc));
                top.setSpan(new ForegroundColorSpan(r.balance > 0 ? green : red), start, top.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        v.setTextViewText(R.id.w_top, top);

        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(c, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return v;
    }
}

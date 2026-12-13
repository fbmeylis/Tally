package app.tally.wallet;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Payment capture. Android shows a notification after a phone payment; this
 * service keeps the text of those notifications in a small file. The app reads
 * the file when it opens and turns each payment into an expense.
 *
 * It only looks at Google Wallet / Google Pay, Yapı Kredi and PeoPay (Bank
 * Pekao), and at other apps only when the user switched that on. Chat and mail apps are always ignored.
 * Nothing is sent anywhere.
 */
public class HasapNotifyService extends NotificationListenerService {

    static final String FILE = "captured.json";
    private static final Object LOCK = new Object();
    private static final int MAX_KEPT = 100;

    private static final Set<String> WALLETS = new HashSet<>(Arrays.asList(
            "com.google.android.apps.walletnfcrel",      // Google Wallet
            "com.google.android.apps.nbu.paisa.user",    // Google Pay
            "com.google.android.gms"));                  // tap-to-pay receipts on some phones
    /** Bank apps that are always read while capture is on. */
    private static final Set<String> BANKS = new HashSet<>(Arrays.asList(
            "com.ykb.android",            // Yapı Kredi Mobile
            "softax.pekao.powerpay"));    // PeoPay (Bank Pekao)
    private static final Set<String> NEVER = new HashSet<>(Arrays.asList(
            "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "com.facebook.orca",
            "com.facebook.katana", "com.instagram.android", "com.google.android.gm",
            "com.viber.voip", "com.discord", "com.snapchat.android", "com.google.android.apps.messaging",
            "com.samsung.android.messaging", "com.microsoft.office.outlook", "com.slack"));

    private String lastSeen = "";

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null) {
                return;
            }
            SharedPreferences sp = Backup.prefs(this);
            if (!sp.getBoolean("cap_on", false)) {
                return;
            }
            String pkg = sbn.getPackageName();
            if (pkg == null || pkg.equals(getPackageName()) || NEVER.contains(pkg)) {
                return;
            }
            boolean wallet = WALLETS.contains(pkg);
            boolean bank = BANKS.contains(pkg);
            if (!wallet && !bank && !sp.getBoolean("cap_others", false)) {
                return;
            }
            Notification n = sbn.getNotification();
            if (n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || sbn.isOngoing()) {
                return;
            }
            Bundle x = n.extras;
            if (x == null) {
                return;
            }
            String title = str(x.getCharSequence(Notification.EXTRA_TITLE));
            String text = str(x.getCharSequence(Notification.EXTRA_BIG_TEXT));
            if (text.isEmpty()) {
                text = str(x.getCharSequence(Notification.EXTRA_TEXT));
            }
            String all = title + " " + text;
            if (!all.matches("(?s).*\\d.*")) {
                return;                                   // no number, so no amount
            }
            String seen = pkg + "|" + all;
            if (seen.equals(lastSeen)) {
                return;                                   // the same notification, posted again
            }
            lastSeen = seen;

            String app = pkg;
            try {
                app = getPackageManager().getApplicationLabel(
                        getPackageManager().getApplicationInfo(pkg, 0)).toString();
            } catch (Exception ignored) {
            }
            JSONObject o = new JSONObject();
            o.put("time", sbn.getPostTime() > 0 ? sbn.getPostTime() : System.currentTimeMillis());
            o.put("pkg", pkg);
            o.put("app", app);
            o.put("wallet", wallet);
            o.put("title", title);
            o.put("text", text);
            add(this, o);
            MainActivity.notifyCaptured();
        } catch (Exception ignored) {
        }
    }

    private static String str(CharSequence s) {
        return s == null ? "" : s.toString().trim();
    }

    private static void add(Context c, JSONObject o) throws Exception {
        synchronized (LOCK) {
            File f = new File(c.getFilesDir(), FILE);
            JSONArray list = new JSONArray();
            if (f.exists()) {
                try {
                    list = new JSONArray(read(f));
                } catch (Exception broken) {
                    list = new JSONArray();
                }
            }
            list.put(o);
            while (list.length() > MAX_KEPT) {
                list.remove(0);
            }
            try (OutputStream out = new FileOutputStream(f)) {
                out.write(list.toString().getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    /** Hands the kept notifications to the app and empties the file. Returns a JSON array. */
    static String take(Context c) {
        synchronized (LOCK) {
            File f = new File(c.getFilesDir(), FILE);
            if (!f.exists()) {
                return "[]";
            }
            try {
                String s = read(f);
                f.delete();
                return s.isEmpty() ? "[]" : s;
            } catch (Exception e) {
                return "[]";
            }
        }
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
}

package app.tally.wallet;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Calendar;

/** Daily copy of the wallet file to a document the user chose (for example in Google Drive). */
final class Backup {

    static final String DATA_FILE = "wallet.json";
    static final String ACTION = "app.tally.wallet.BACKUP";

    private Backup() {
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("auto_backup", Context.MODE_PRIVATE);
    }

    /** Writes the wallet to the chosen document. Records when it ran and whether it worked. */
    static synchronized boolean run(Context c) {
        SharedPreferences sp = prefs(c);
        String target = sp.getString("uri", null);
        File src = new File(c.getFilesDir(), DATA_FILE);
        boolean ok = false;
        if (target != null && src.exists()) {
            Uri uri = Uri.parse(target);
            ok = copy(c, src, uri, "wt") || copy(c, src, uri, "w");
        }
        sp.edit().putLong("last", System.currentTimeMillis()).putBoolean("ok", ok).apply();
        return ok;
    }

    private static boolean copy(Context c, File src, Uri uri, String mode) {
        try (InputStream in = new FileInputStream(src);
             OutputStream out = c.getContentResolver().openOutputStream(uri, mode)) {
            if (out == null) {
                return false;
            }
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Sets (or clears) the next alarm from the saved settings. Safe to call any time. */
    static void schedule(Context c) {
        try {
            SharedPreferences sp = prefs(c);
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            Intent i = new Intent(c, BackupReceiver.class).setAction(ACTION);
            PendingIntent pi = PendingIntent.getBroadcast(c, 0, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.cancel(pi);
            if (!sp.getBoolean("enabled", false) || sp.getString("uri", null) == null) {
                return;
            }
            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, sp.getInt("hour", 21));
            cal.set(Calendar.MINUTE, sp.getInt("minute", 0));
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            if (cal.getTimeInMillis() <= System.currentTimeMillis() + 5000) {
                cal.add(Calendar.DAY_OF_YEAR, 1);
            }
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pi);
        } catch (Exception ignored) {
        }
    }
}

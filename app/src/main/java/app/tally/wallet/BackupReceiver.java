package app.tally.wallet;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Runs the daily backup, and puts the alarm back after the phone restarts. */
public class BackupReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context app = context.getApplicationContext();
        if (intent == null || !Backup.ACTION.equals(intent.getAction())) {
            Backup.schedule(app);
            HasapWidget.updateAll(app);   // after a restart or an app update
            return;
        }
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                if (Backup.prefs(app).getBoolean("enabled", false)) {
                    Backup.run(app);
                }
            } finally {
                Backup.schedule(app);
                pending.finish();
            }
        }).start();
    }
}

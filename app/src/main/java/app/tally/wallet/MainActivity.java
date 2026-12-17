package app.tally.wallet;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.view.Window;
import android.provider.ContactsContract;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * The whole interface lives in assets/index.html. This class only gives it
 * what a web page cannot do: keep a file, pick a contact, save or open a
 * backup through the system file picker (Google Drive included) and share
 * text to Google Keep.
 */
public class MainActivity extends Activity {

    private static final int REQ_CONTACT = 1;
    private static final int REQ_EXPORT = 2;
    private static final int REQ_IMPORT = 3;
    private static final int REQ_AUTOFILE = 4;
    private static final int REQ_CONTACTS_PERMISSION = 5;
    private static final String DATA_FILE = Backup.DATA_FILE;
    private static final String KEEP = "com.google.android.keep";

    private WebView web;
    private static volatile MainActivity current;
    private String pendingExport;
    private String pendingPerson;
    private String pendingProposal;
    private String pendingAdd;
    private final Object fileLock = new Object();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pendingPerson = takePerson(getIntent());
        pendingProposal = takeProposal(getIntent());
        pendingAdd = takeAdd(getIntent());
        HasapWidget.updateAll(getApplicationContext());
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        web.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/index.html");
        current = this;

        // Keep the daily alarm alive, and catch up if a day was missed.
        Backup.schedule(this);
        SharedPreferences sp = Backup.prefs(this);
        if (sp.getBoolean("enabled", false)
                && System.currentTimeMillis() - sp.getLong("last", 0) > 24L * 60 * 60 * 1000) {
            new Thread(() -> Backup.run(getApplicationContext())).start();
        }
    }

    /** A person id sent by the widget when one of its rows is tapped. */
    private static String takePerson(Intent intent) {
        if (intent == null) {
            return null;
        }
        String id = intent.getStringExtra("person");
        intent.removeExtra("person");
        return id;
    }

    /** The widget's "+" button: which section to open the add form in. */
    private static String takeAdd(Intent intent) {
        if (intent == null) {
            return null;
        }
        String tab = intent.getStringExtra("add");
        intent.removeExtra("add");
        return tab;
    }

    /** An entry sent back from a shared page, arriving as hasap://add?d=... */
    private static String takeProposal(Intent intent) {
        if (intent == null) {
            return null;
        }
        Uri u = intent.getData();
        if (u == null || !"hasap".equals(u.getScheme())) {
            return null;
        }
        String d = null;
        try {
            d = u.getQueryParameter("d");
        } catch (Exception ignored) {
        }
        intent.setData(null);
        return d;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String addTab = takeAdd(intent);
        if (addTab != null) {
            emit("add", addTab);
        }
        String proposal = takeProposal(intent);
        if (proposal != null) {
            emit("proposal", proposal);
        }
        String id = takePerson(intent);
        if (id != null) {
            emit("person", id);
        }
    }

    private static String hex(int color) {
        return String.format("#%06X", 0xFFFFFF & color);
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) {
                return c.getString(0);
            }
        } catch (Exception ignored) {
        }
        return "hasap-auto-backup.json";
    }

    /** Called by the notification listener when a payment notification was kept. */
    static void notifyCaptured() {
        MainActivity a = current;
        if (a != null) {
            a.emit("captured", "");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        emit("captured", "");          // pick up payments seen while the app was closed
    }

    @Override
    protected void onDestroy() {
        if (current == this) {
            current = null;
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(window.onBack ? window.onBack() : false)", value -> {
            if (!"true".equals(value)) {
                finish();
            }
        });
    }

    /** Sends an event to the page: window.onNative(event, payload). */
    private void emit(final String event, final String payload) {
        runOnUiThread(() -> web.evaluateJavascript(
                "window.onNative && window.onNative(" + JSONObject.quote(event) + ","
                        + JSONObject.quote(payload == null ? "" : payload) + ")", null));
    }

    private void launch(final Intent intent, final int request, final String failMessage) {
        runOnUiThread(() -> {
            try {
                startActivityForResult(intent, request);
            } catch (ActivityNotFoundException e) {
                emit("toast", failMessage);
            }
        });
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private final class Bridge {

        @JavascriptInterface
        public String load() {
            synchronized (fileLock) {
                File f = new File(getFilesDir(), DATA_FILE);
                if (!f.exists()) {
                    return "";
                }
                try (InputStream in = new FileInputStream(f)) {
                    return new String(readAll(in), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    return "";
                }
            }
        }

        @JavascriptInterface
        public boolean save(String json) {
            synchronized (fileLock) {
                File tmp = new File(getFilesDir(), DATA_FILE + ".tmp");
                File dst = new File(getFilesDir(), DATA_FILE);
                try {
                    try (OutputStream out = new FileOutputStream(tmp)) {
                        out.write(json.getBytes(StandardCharsets.UTF_8));
                    }
                    boolean ok = tmp.renameTo(dst);
                    HasapWidget.updateAll(getApplicationContext());
                    return ok;
                } catch (Exception e) {
                    return false;
                }
            }
        }

        @JavascriptInterface
        public boolean canReadContacts() {
            return checkSelfPermission(android.Manifest.permission.READ_CONTACTS)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        }

        /** Asks once for permission to read contacts, so numbers can be found by name. */
        @JavascriptInterface
        public void requestContacts() {
            runOnUiThread(() -> {
                try {
                    requestPermissions(new String[]{android.Manifest.permission.READ_CONTACTS},
                            REQ_CONTACTS_PERMISSION);
                } catch (Exception e) {
                    emit("contacts", "0");
                }
            });
        }

        /** The phone number of the contact with exactly this name ("" if none or not allowed). Mobile numbers win. */
        @JavascriptInterface
        public String findPhone(String name) {
            if (name == null || name.trim().isEmpty() || !canReadContacts()) {
                return "";
            }
            String first = "";
            try (Cursor c = getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER,
                            ContactsContract.CommonDataKinds.Phone.TYPE},
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " = ? COLLATE NOCASE",
                    new String[]{name.trim()}, null)) {
                while (c != null && c.moveToNext()) {
                    String number = c.getString(0);
                    if (number == null || number.trim().isEmpty()) {
                        continue;
                    }
                    if (c.getInt(1) == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE) {
                        return number.trim();
                    }
                    if (first.isEmpty()) {
                        first = number.trim();
                    }
                }
            } catch (Exception ignored) {
            }
            return first;
        }

        @JavascriptInterface
        public void pickContact() {
            // Picking from the phone-number list returns the name and the chosen number,
            // still without asking for the contacts permission.
            Intent i = new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI);
            launch(i, REQ_CONTACT, "no_contacts_app");
        }

        @JavascriptInterface
        public void exportBackup(String json, String fileName) {
            pendingExport = json;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, fileName);
            launch(i, REQ_EXPORT, "no_picker");
        }

        @JavascriptInterface
        public void importBackup() {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            launch(i, REQ_IMPORT, "no_picker");
        }

        /** Phone colours (Android 12+) and whether the system is in dark mode. */
        @JavascriptInterface
        public String getTheme() {
            try {
                JSONObject o = new JSONObject();
                int mode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
                o.put("night", mode == Configuration.UI_MODE_NIGHT_YES);
                if (Build.VERSION.SDK_INT >= 31) {
                    JSONObject d = new JSONObject();
                    d.put("a100", hex(getColor(android.R.color.system_accent1_100)));
                    d.put("a200", hex(getColor(android.R.color.system_accent1_200)));
                    d.put("a600", hex(getColor(android.R.color.system_accent1_600)));
                    d.put("a700", hex(getColor(android.R.color.system_accent1_700)));
                    d.put("a800", hex(getColor(android.R.color.system_accent1_800)));
                    d.put("a900", hex(getColor(android.R.color.system_accent1_900)));
                    d.put("n10", hex(getColor(android.R.color.system_neutral1_10)));
                    d.put("n50", hex(getColor(android.R.color.system_neutral1_50)));
                    d.put("n100", hex(getColor(android.R.color.system_neutral1_100)));
                    d.put("n700", hex(getColor(android.R.color.system_neutral1_700)));
                    d.put("n800", hex(getColor(android.R.color.system_neutral1_800)));
                    d.put("n900", hex(getColor(android.R.color.system_neutral1_900)));
                    o.put("dyn", d);
                }
                return o.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        /** Matches the status and navigation bars to the page background. */
        @JavascriptInterface
        public void setBars(final String background, final boolean lightBackground) {
            runOnUiThread(() -> {
                try {
                    int color = Color.parseColor(background);
                    Window w = getWindow();
                    w.setStatusBarColor(color);
                    w.setNavigationBarColor(color);
                    web.setBackgroundColor(color);
                    View decor = w.getDecorView();
                    int flags = decor.getSystemUiVisibility();
                    int light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    decor.setSystemUiVisibility(lightBackground ? (flags | light) : (flags & ~light));
                } catch (Exception ignored) {
                }
            });
        }

        @JavascriptInterface
        public String getAutoBackup() {
            try {
                SharedPreferences sp = Backup.prefs(MainActivity.this);
                JSONObject o = new JSONObject();
                o.put("enabled", sp.getBoolean("enabled", false));
                o.put("hour", sp.getInt("hour", 21));
                o.put("minute", sp.getInt("minute", 0));
                o.put("file", sp.getString("uri", null) == null ? "" : sp.getString("name", ""));
                o.put("last", sp.getLong("last", 0));
                o.put("ok", sp.getBoolean("ok", false));
                return o.toString();
            } catch (Exception e) {
                return "null";
            }
        }

        @JavascriptInterface
        public void setAutoBackup(boolean enabled, int hour, int minute) {
            Backup.prefs(MainActivity.this).edit()
                    .putBoolean("enabled", enabled)
                    .putInt("hour", Math.max(0, Math.min(23, hour)))
                    .putInt("minute", Math.max(0, Math.min(59, minute)))
                    .commit();
            Backup.schedule(MainActivity.this);
        }

        @JavascriptInterface
        public void chooseAutoBackupFile(String fileName) {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, fileName);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            launch(i, REQ_AUTOFILE, "no_picker");
        }

        @JavascriptInterface
        public void backupNow() {
            new Thread(() -> emit("toast",
                    Backup.run(getApplicationContext()) ? "backup_saved" : "backup_failed")).start();
        }

        /** Last downloaded exchange rates, or "" if there are none yet. */
        @JavascriptInterface
        public String getRates() {
            return Backup.prefs(MainActivity.this).getString("rates", "");
        }

        /** Downloads today's public exchange rates. Nothing about the wallet is sent. */
        @JavascriptInterface
        public void refreshRates() {
            new Thread(() -> {
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL("https://open.er-api.com/v6/latest/USD").openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    String body;
                    try (InputStream in = c.getInputStream()) {
                        body = new String(readAll(in), StandardCharsets.UTF_8);
                    }
                    JSONObject out = new JSONObject();
                    out.put("rates", new JSONObject(body).getJSONObject("rates"));
                    out.put("time", System.currentTimeMillis());
                    Backup.prefs(MainActivity.this).edit().putString("rates", out.toString()).apply();
                    emit("rates", out.toString());
                    HasapWidget.updateAll(getApplicationContext());
                } catch (Exception ignored) {
                } finally {
                    if (c != null) {
                        c.disconnect();
                    }
                }
            }).start();
        }

        /** The person to open at start, if the app was opened from a widget row. */
        @JavascriptInterface
        public String takePendingPerson() {
            String id = pendingPerson;
            pendingPerson = null;
            return id == null ? "" : id;
        }

        /** True once the user has allowed Hasap to read notifications in Android's settings. */
        @JavascriptInterface
        public boolean captureGranted() {
            try {
                String on = android.provider.Settings.Secure.getString(getContentResolver(),
                        "enabled_notification_listeners");
                return on != null && on.contains(getPackageName() + "/");
            } catch (Exception e) {
                return false;
            }
        }

        /** Opens Android's "Notification access" screen. */
        @JavascriptInterface
        public void openNotifyAccess() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
                } catch (Exception e) {
                    emit("toast", "failed");
                }
            });
        }

        /** Switches payment capture on or off, and whether apps other than Google Wallet are read. */
        @JavascriptInterface
        public void setCapture(boolean on, boolean others) {
            Backup.prefs(MainActivity.this).edit()
                    .putBoolean("cap_on", on).putBoolean("cap_others", others).commit();
        }

        /** Payment notifications kept since the last call, as a JSON array. */
        @JavascriptInterface
        public String takeCaptured() {
            return HasapNotifyService.take(getApplicationContext());
        }

        /** Section to open the add form in, if the widget's "+" started the app. */
        @JavascriptInterface
        public String takePendingAdd() {
            String tab = pendingAdd;
            pendingAdd = null;
            return tab == null ? "" : tab;
        }

        /** An entry link the app was opened with, if any. */
        @JavascriptInterface
        public String takePendingProposal() {
            String d = pendingProposal;
            pendingProposal = null;
            return d == null ? "" : d;
        }

        /** Asks the launcher to place the dashboard widget on the home screen. */
        @JavascriptInterface
        public void addWidget() {
            addWidgetKind(HasapWidget.DASHBOARD);
        }

        /** Asks the launcher to place one of the six widgets (numbered as in HasapWidget) on the home screen. */
        @JavascriptInterface
        public void addWidgetKind(final int kind) {
            runOnUiThread(() -> {
                try {
                    AppWidgetManager m = AppWidgetManager.getInstance(MainActivity.this);
                    if (m.isRequestPinAppWidgetSupported()) {
                        m.requestPinAppWidget(new ComponentName(MainActivity.this, HasapWidget.provider(kind)), null, null);
                    } else {
                        emit("toast", "widget_manual");
                    }
                } catch (Exception e) {
                    emit("toast", "widget_manual");
                }
            });
        }

        /** Opens this person's WhatsApp chat with the text ready to send. Falls back to the share sheet. */
        @JavascriptInterface
        public void shareWhatsApp(final String phone, final String title, final String text) {
            runOnUiThread(() -> {
                String digits = phone == null ? "" : phone.replaceAll("[^0-9]", "");
                if (digits.startsWith("00")) {
                    digits = digits.substring(2);
                }
                Uri uri = Uri.parse("https://wa.me/" + digits + "?text=" + Uri.encode(text));
                for (String pkg : new String[]{"com.whatsapp", "com.whatsapp.w4b"}) {
                    if (digits.isEmpty()) {
                        break;
                    }
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri).setPackage(pkg));
                        return;
                    } catch (Exception notInstalled) {
                        // try the next one
                    }
                }
                try {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_SUBJECT, title);
                    i.putExtra(Intent.EXTRA_TEXT, text);
                    startActivity(Intent.createChooser(i, title));
                } catch (Exception e) {
                    emit("toast", "nothing_to_share");
                }
            });
        }

        /** Opens the system share sheet with plain text (WhatsApp, SMS, email and so on). */
        @JavascriptInterface
        public void shareText(final String title, final String text) {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_SUBJECT, title);
                    i.putExtra(Intent.EXTRA_TEXT, text);
                    startActivity(Intent.createChooser(i, title));
                } catch (Exception e) {
                    emit("toast", "nothing_to_share");
                }
            });
        }

        @JavascriptInterface
        public void shareToKeep(final String title, final String text) {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_SUBJECT, title);
                i.putExtra(Intent.EXTRA_TITLE, title);
                i.putExtra(Intent.EXTRA_TEXT, text);
                try {
                    Intent keep = new Intent(i);
                    keep.setPackage(KEEP);
                    startActivity(keep);
                } catch (Exception noKeep) {
                    try {
                        startActivity(Intent.createChooser(i, "Send summary"));
                    } catch (Exception e) {
                        emit("toast", "nothing_to_share");
                    }
                }
            });
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CONTACTS_PERMISSION) {
            boolean granted = grantResults != null && grantResults.length > 0
                    && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            emit("contacts", granted ? "1" : "0");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Uri uri = data == null ? null : data.getData();
        if (resultCode != RESULT_OK || uri == null) {
            pendingExport = null;
            return;
        }
        try {
            if (requestCode == REQ_CONTACT) {
                String name = null;
                String phone = null;
                try (Cursor c = getContentResolver().query(uri,
                        new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                                ContactsContract.CommonDataKinds.Phone.NUMBER}, null, null, null)) {
                    if (c != null && c.moveToFirst()) {
                        name = c.getString(0);
                        phone = c.getString(1);
                    }
                }
                if (name != null && !name.trim().isEmpty()) {
                    JSONObject o = new JSONObject();
                    o.put("name", name.trim());
                    o.put("phone", phone == null ? "" : phone.trim());
                    emit("contact", o.toString());
                } else {
                    emit("toast", "no_name");
                }
            } else if (requestCode == REQ_EXPORT) {
                String json = pendingExport;
                pendingExport = null;
                if (json == null) {
                    emit("toast", "backup_failed");
                    return;
                }
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) {
                        throw new java.io.IOException("no stream");
                    }
                    out.write(json.getBytes(StandardCharsets.UTF_8));
                }
                emit("toast", "backup_saved");
            } else if (requestCode == REQ_AUTOFILE) {
                final Uri chosen = uri;
                try {
                    getContentResolver().takePersistableUriPermission(chosen,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                } catch (Exception both) {
                    getContentResolver().takePersistableUriPermission(chosen,
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                }
                Backup.prefs(this).edit()
                        .putString("uri", chosen.toString())
                        .putString("name", displayName(chosen))
                        .commit();
                Backup.schedule(this);
                new Thread(() -> emit("toast",
                        Backup.run(getApplicationContext()) ? "backup_saved" : "backup_failed")).start();
            } else if (requestCode == REQ_IMPORT) {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) {
                        throw new java.io.IOException("no stream");
                    }
                    emit("imported", new String(readAll(in), StandardCharsets.UTF_8));
                }
            }
        } catch (Exception e) {
            emit("toast", "failed");
        }
    }
}

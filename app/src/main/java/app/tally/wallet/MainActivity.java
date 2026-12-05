package app.tally.wallet;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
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
    private static final String DATA_FILE = "wallet.json";
    private static final String KEEP = "com.google.android.keep";

    private WebView web;
    private String pendingExport;
    private final Object fileLock = new Object();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        web.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/index.html");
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
                    return tmp.renameTo(dst);
                } catch (Exception e) {
                    return false;
                }
            }
        }

        @JavascriptInterface
        public void pickContact() {
            Intent i = new Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI);
            launch(i, REQ_CONTACT, "No contacts app found");
        }

        @JavascriptInterface
        public void exportBackup(String json, String fileName) {
            pendingExport = json;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, fileName);
            launch(i, REQ_EXPORT, "No file picker found");
        }

        @JavascriptInterface
        public void importBackup() {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            launch(i, REQ_IMPORT, "No file picker found");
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
                        emit("toast", "Nothing can receive the summary");
                    }
                }
            });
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
                try (Cursor c = getContentResolver().query(uri,
                        new String[]{ContactsContract.Contacts.DISPLAY_NAME}, null, null, null)) {
                    if (c != null && c.moveToFirst()) {
                        name = c.getString(0);
                    }
                }
                if (name != null && !name.trim().isEmpty()) {
                    emit("contact", name.trim());
                } else {
                    emit("toast", "That contact has no name");
                }
            } else if (requestCode == REQ_EXPORT) {
                String json = pendingExport;
                pendingExport = null;
                if (json == null) {
                    emit("toast", "Backup failed, try again");
                    return;
                }
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) {
                        throw new java.io.IOException("no stream");
                    }
                    out.write(json.getBytes(StandardCharsets.UTF_8));
                }
                emit("toast", "Backup saved");
            } else if (requestCode == REQ_IMPORT) {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) {
                        throw new java.io.IOException("no stream");
                    }
                    emit("imported", new String(readAll(in), StandardCharsets.UTF_8));
                }
            }
        } catch (Exception e) {
            emit("toast", "That didn't work, try again");
        }
    }
}

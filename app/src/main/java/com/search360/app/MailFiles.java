package com.search360.app;

import android.content.ContentValues;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;

/** Saves a received attachment to Downloads, using a short-lived signed link for private files. */
final class MailFiles {
    private static final String BUCKET = "mail-attachments-private";

    static void download(final Screen screen, final JSONObject file, String filename) {
        final String name = filename.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        screen.toast("Downloading " + name);
        screen.async(() -> {
            save(screen, name, J.s(file, "content_type", "application/octet-stream"), link(file));
            return true;
        }, (done, error) -> screen.toast(error == null ? "Saved " + name : Screen.msg(error)));
    }

    private static String link(JSONObject file) throws Exception {
        JSONArray paths = file.optJSONArray("storage_paths");
        if (BUCKET.equals(J.s(file, "storage_bucket")) && paths != null) {
            for (int i = 0; i < paths.length(); i++) {
                JSONObject entry = paths.optJSONObject(i);
                if (!Auth.userId.equals(J.s(entry, "owner_id"))) continue;
                Auth.refreshIfNeeded();
                String encoded = Uri.encode(J.s(entry, "path"), "/");
                Http.Resp response = Http.request("POST", Api.SB + "/storage/v1/object/sign/" + BUCKET + "/" + encoded, Api.headers(true), "{\"expiresIn\":900}");
                String signed = J.s(Api.parse(response.body), "signedURL");
                if (response.code >= 400 || signed.isEmpty()) throw new Exception("The attachment link could not be created.");
                return Api.SB + "/storage/v1" + signed;
            }
        }
        String direct = J.s(file, "download_url");
        if (!direct.startsWith("https://")) throw new Exception("This attachment has no download link.");
        return direct;
    }

    private static void save(Screen screen, String name, String type, String url) throws Exception {
        HttpURLConnection connection = Http.open("GET", url, null, null, 120000);
        try {
            if (connection.getResponseCode() >= 400) throw new Exception("The download failed (" + connection.getResponseCode() + ").");
            try (InputStream in = connection.getInputStream(); OutputStream out = target(screen, name, type)) {
                byte[] buffer = new byte[65536];
                for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static OutputStream target(Screen screen, String name, String type) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            values.put(MediaStore.MediaColumns.MIME_TYPE, type);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri uri = screen.c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new Exception("Could not create the file.");
            return screen.c.getContentResolver().openOutputStream(uri);
        }
        File folder = screen.c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (folder == null) throw new Exception("No storage available.");
        return new FileOutputStream(new File(folder, name));
    }
}

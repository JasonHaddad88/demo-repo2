package local.ror.android;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * "Install in Rigs Of Rods": receives a mod .zip (vehicle, terrain, skin, addon part, ...) from a
 * browser download or a file manager via "Open with" / "Share", and copies it into RoR's mods folder
 * (Android/data/local.ror.android/files/.rigsofrods/mods/). That folder is hard to reach with file
 * managers on Android 11+. RoR picks the mod up the next time it starts.
 */
public class ImportModActivity extends Activity {

    private static final byte[] ZIP_MAGIC = {'P', 'K', 3, 4};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final Uri uri = incomingUri(getIntent());
        if (uri == null) {
            done("Nothing to install.");
            return;
        }
        final String name = safeZipName(displayName(uri));
        final File modsDir = new File(getExternalFilesDir(null), ".rigsofrods/mods");
        new Thread(() -> {
            String message;
            try {
                message = install(uri, modsDir, name);
            } catch (IOException e) {
                message = "Could not install " + name + ": " + e.getMessage();
            }
            final String result = message;
            runOnUiThread(() -> done(result));
        }).start();
    }

    private String install(Uri uri, File modsDir, String name) throws IOException {
        if (!modsDir.isDirectory() && !modsDir.mkdirs()) throw new IOException("cannot create " + modsDir);
        File tmp = new File(modsDir, name + ".part");
        File dest = new File(modsDir, name);
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(tmp)) {
            if (in == null) throw new IOException("cannot open the file");
            byte[] buf = new byte[256 * 1024];
            int n = in.read(buf);
            if (n < 4 || !Arrays.equals(Arrays.copyOf(buf, 4), ZIP_MAGIC)) {
                throw new IOException("not a .zip mod");
            }
            while (n > 0) {
                out.write(buf, 0, n);
                n = in.read(buf);
            }
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw e;
        }
        if (dest.exists() && !dest.delete()) throw new IOException("cannot replace existing " + name);
        if (!tmp.renameTo(dest)) throw new IOException("cannot move into mods folder");
        return "Installed " + name + ". It appears in Rigs Of Rods after a restart.";
    }

    private void done(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        finish();
    }

    private static Uri incomingUri(Intent intent) {
        if (intent == null) return null;
        if (Intent.ACTION_SEND.equals(intent.getAction())) return intent.getParcelableExtra(Intent.EXTRA_STREAM);
        return intent.getData();
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
        } catch (RuntimeException ignored) {
            // Some providers don't support queries; fall back to the URI path.
        }
        String last = uri.getLastPathSegment();
        return last != null ? last : "mod.zip";
    }

    /** Keep only a plain file name (no folders) with harmless characters, ending in .zip. */
    static String safeZipName(String raw) {
        String base = raw.substring(Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\')) + 1);
        base = base.replaceAll("[^A-Za-z0-9._()\\- ]", "_").trim();
        while (base.startsWith(".")) base = base.substring(1);
        if (base.isEmpty()) base = "mod";
        if (!base.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) base += ".zip";
        return base;
    }
}

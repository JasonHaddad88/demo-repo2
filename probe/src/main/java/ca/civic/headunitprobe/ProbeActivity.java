package ca.civic.headunitprobe;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Environment;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Single screen: collects the report on launch, shows it, and saves a copy to every
 * writable USB/SD location it can find, so it can be brought back on the USB stick.
 */
public class ProbeActivity extends Activity {

    static final String REPORT_NAME = "civic_headunit_report.txt";

    private TextView status;
    private TextView output;
    private Button saveButton;
    private String report;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(buildLayout());
        // Android 6-9 need a runtime grant to write to the USB stick; older versions grant it at
        // install, and Android 10+ only lets apps write to their own folder.
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT <= 28
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        }
        collect();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (report != null) save();
    }

    private View buildLayout() {
        int pad = dp(12);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(pad, pad, pad, pad);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("Head Unit Probe");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        saveButton = new Button(this);
        saveButton.setText("Save to USB");
        saveButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        saveButton.setEnabled(false);
        saveButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { save(); }
        });
        bar.addView(saveButton);

        Button rescan = new Button(this);
        rescan.setText("Rescan");
        rescan.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        rescan.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { collect(); }
        });
        bar.addView(rescan);
        root.addView(bar);

        status = new TextView(this);
        status.setTextColor(Color.rgb(255, 210, 80));
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        status.setPadding(0, dp(6), 0, dp(6));
        root.addView(status);

        ScrollView scroll = new ScrollView(this);
        output = new TextView(this);
        output.setTextColor(Color.rgb(200, 255, 200));
        output.setTypeface(Typeface.MONOSPACE);
        output.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        scroll.addView(output);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        return root;
    }

    private void collect() {
        status.setText("Scanning the head unit... (read-only, changes nothing)");
        saveButton.setEnabled(false);
        new Thread(new Runnable() {
            @Override public void run() {
                final String result = new ReportBuilder(ProbeActivity.this).build();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        report = result;
                        // A TextView on these old units struggles with very long text; the file has everything.
                        output.setText(result.length() > 60000
                                ? result.substring(0, 60000) + "\n... (truncated on screen, full text in the saved file)"
                                : result);
                        saveButton.setEnabled(true);
                        save();
                    }
                });
            }
        }, "probe").start();
    }

    private void save() {
        if (report == null) return;
        List<String> saved = new ArrayList<String>();
        for (File dir : candidateDirs()) {
            File f = new File(dir, REPORT_NAME);
            Writer w = null;
            try {
                w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
                w.write(report);
                w.flush();
                saved.add(f.getAbsolutePath());
            } catch (Throwable ignored) {
                // Not writable (read-only mount, internal-only path, etc.): try the next one.
            } finally {
                if (w != null) try { w.close(); } catch (Throwable ignored) { }
            }
        }
        if (saved.isEmpty()) {
            status.setText("Could not save to any USB stick. Take photos of this screen instead, "
                    + "starting with the list at the top.");
        } else {
            StringBuilder b = new StringBuilder("Saved ").append(REPORT_NAME).append(" to:");
            for (String s : saved) b.append("\n  ").append(s);
            status.setText(b.toString());
        }
    }

    /**
     * USB sticks mount in vendor-specific places on head units (/mnt/udisk, /storage/usb0,
     * /mnt/media_rw/..., etc.), so look at every mount under /mnt or /storage plus the
     * standard external storage directory.
     */
    private Set<File> candidateDirs() {
        Set<File> dirs = new LinkedHashSet<File>();
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader("/proc/mounts"));
            String l;
            while ((l = r.readLine()) != null) {
                String[] parts = l.split(" ");
                if (parts.length < 3) continue;
                String path = parts[1].replace("\\040", " ");
                String fs = parts[2];
                boolean removableFs = fs.contains("vfat") || fs.contains("fat") || fs.contains("exfat")
                        || fs.contains("fuse") || fs.contains("ntfs") || fs.contains("sdcardfs");
                if (removableFs && (path.startsWith("/mnt/") || path.startsWith("/storage/"))
                        && !path.contains("/asec") && !path.contains("/obb") && !path.contains("/secure")) {
                    dirs.add(new File(path));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (r != null) try { r.close(); } catch (Throwable ignored) { }
        }
        dirs.add(Environment.getExternalStorageDirectory());
        File own = getExternalFilesDir(null);
        if (own != null) dirs.add(own);
        return dirs;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}

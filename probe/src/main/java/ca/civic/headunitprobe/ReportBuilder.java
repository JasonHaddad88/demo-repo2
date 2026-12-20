package ca.civic.headunitprobe;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.location.LocationManager;
import android.os.Build;
import android.util.DisplayMetrics;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Collects a read-only snapshot of what the head unit exposes to a normal app:
 * Android build, installed vendor packages (and the services, content providers
 * and permissions they publish), system services, sensors, storage and USB.
 *
 * Nothing here writes to the system or talks to any vehicle module. The goal is to
 * learn whether Honda's software exposes any vehicle data an app could read.
 */
final class ReportBuilder {

    /** Words that suggest a package or service deals with the car itself. */
    private static final String[] VEHICLE_HINTS = {
            "honda", "acura", "vehicle", "car", "can", "hvac", "climate", "obd",
            "telematics", "hondalink", "alpine", "panasonic", "mitsubishi", "denso",
            "bosch", "visteon", "harman", "clarion", "pioneer", "navi", "gauge",
            "mcu", "ivi", "tcu", "camera", "reverse", "steering", "door", "speed"
    };

    private final Context context;
    private final StringBuilder out = new StringBuilder(64 * 1024);
    private final List<String> highlights = new ArrayList<String>();

    ReportBuilder(Context context) {
        this.context = context.getApplicationContext();
    }

    String build() {
        header();
        section("DEVICE", new Runnable() { public void run() { device(); } });
        section("DISPLAY", new Runnable() { public void run() { display(); } });
        section("VENDOR / NON-STOCK PACKAGES (details)", new Runnable() { public void run() { vendorPackages(); } });
        section("ALL INSTALLED PACKAGES", new Runnable() { public void run() { allPackages(); } });
        section("SYSTEM SERVICES (ServiceManager)", new Runnable() { public void run() { systemServices(); } });
        section("SENSORS", new Runnable() { public void run() { sensors(); } });
        section("LOCATION PROVIDERS", new Runnable() { public void run() { location(); } });
        section("USB DEVICES", new Runnable() { public void run() { usb(); } });
        section("SYSTEM FEATURES", new Runnable() { public void run() { features(); } });
        section("MOUNTS (/proc/mounts)", new Runnable() { public void run() { file("/proc/mounts"); } });
        section("DEVICE NODES (/dev)", new Runnable() { public void run() { devNodes(); } });
        section("SYSTEM PROPERTIES (getprop)", new Runnable() { public void run() { command("getprop"); } });

        // Put the most useful findings at the very top of the report.
        StringBuilder top = new StringBuilder();
        top.append("==== POSSIBLE VEHICLE-RELATED ITEMS (").append(highlights.size()).append(") ====\n");
        if (highlights.isEmpty()) {
            top.append("(none matched the keyword list)\n");
        } else {
            for (String h : highlights) top.append("  * ").append(h).append('\n');
        }
        top.append('\n');
        return top.toString() + out.toString();
    }

    // ---------------------------------------------------------------- sections

    private void header() {
        line("Civic Head Unit Probe report v1.0");
        line("Generated: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
        line("");
    }

    private void device() {
        kv("Manufacturer", Build.MANUFACTURER);
        kv("Brand", Build.BRAND);
        kv("Model", Build.MODEL);
        kv("Device", Build.DEVICE);
        kv("Product", Build.PRODUCT);
        kv("Board", Build.BOARD);
        kv("Hardware", Build.HARDWARE);
        kv("Android version", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        kv("Build display", Build.DISPLAY);
        kv("Build incremental", Build.VERSION.INCREMENTAL);
        kv("Fingerprint", Build.FINGERPRINT);
        kv("Build time", new Date(Build.TIME).toString());
        kv("CPU ABI", Build.CPU_ABI + (Build.CPU_ABI2 != null ? " / " + Build.CPU_ABI2 : ""));
    }

    private void display() {
        DisplayMetrics m = context.getResources().getDisplayMetrics();
        kv("Pixels", m.widthPixels + " x " + m.heightPixels);
        kv("Density", m.densityDpi + " dpi (scale " + m.density + ")");
    }

    private void vendorPackages() {
        PackageManager pm = context.getPackageManager();
        List<PackageInfo> packages = pm.getInstalledPackages(0);
        List<String> names = new ArrayList<String>();
        for (PackageInfo p : packages) {
            if (!isStockAndroid(p.packageName)) names.add(p.packageName);
        }
        Collections.sort(names);
        line(names.size() + " packages are not stock Android/Google:");
        line("");

        int flags = PackageManager.GET_SERVICES | PackageManager.GET_PROVIDERS
                | PackageManager.GET_RECEIVERS | PackageManager.GET_ACTIVITIES
                | PackageManager.GET_PERMISSIONS;
        for (String name : names) {
            PackageInfo p;
            try {
                p = pm.getPackageInfo(name, flags);
            } catch (Throwable t) {
                // Some huge system packages exceed the binder limit with all flags; retry with fewer.
                try {
                    p = pm.getPackageInfo(name, PackageManager.GET_SERVICES
                            | PackageManager.GET_PROVIDERS | PackageManager.GET_PERMISSIONS);
                } catch (Throwable t2) {
                    line("## " + name + "  (could not read: " + t2 + ")");
                    continue;
                }
            }
            boolean system = p.applicationInfo != null
                    && (p.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            String label = "";
            try {
                label = String.valueOf(pm.getApplicationLabel(p.applicationInfo));
            } catch (Throwable ignored) { }
            line("## " + name + "  [" + label + "] v" + p.versionName
                    + (system ? "  (system)" : "  (user-installed)"));
            if (p.applicationInfo != null) {
                line("   apk: " + p.applicationInfo.sourceDir
                        + "  uid: " + p.applicationInfo.uid
                        + (p.sharedUserId != null ? "  sharedUser: " + p.sharedUserId : ""));
            }
            maybeHighlight("package", name);

            if (p.permissions != null) {
                for (PermissionInfo perm : p.permissions) {
                    line("   defines permission: " + perm.name + " (" + protection(perm.protectionLevel) + ")");
                    maybeHighlight("permission", perm.name + " (" + protection(perm.protectionLevel) + ")");
                }
            }
            if (p.requestedPermissions != null) {
                line("   requests: " + join(p.requestedPermissions));
            }
            if (p.services != null) {
                for (ServiceInfo s : p.services) {
                    line("   service: " + s.name + exported(s.exported, s.permission));
                    maybeHighlight("service", s.packageName + "/" + s.name + exported(s.exported, s.permission));
                }
            }
            if (p.providers != null) {
                for (ProviderInfo pr : p.providers) {
                    line("   provider: " + pr.name + "  authority=" + pr.authority
                            + exported(pr.exported, pr.readPermission));
                    // A content provider is the most likely way vehicle data could be readable.
                    highlights.add("content provider: content://" + pr.authority + "  ("
                            + pr.packageName + exported(pr.exported, pr.readPermission) + ")");
                }
            }
            if (p.receivers != null) {
                for (ActivityInfo r : p.receivers) {
                    line("   receiver: " + r.name + exported(r.exported, r.permission));
                }
            }
            if (p.activities != null) {
                for (ActivityInfo a : p.activities) {
                    line("   activity: " + a.name + exported(a.exported, a.permission));
                }
            }
            line("");
        }
    }

    private void allPackages() {
        PackageManager pm = context.getPackageManager();
        List<String> rows = new ArrayList<String>();
        for (PackageInfo p : pm.getInstalledPackages(0)) {
            boolean system = p.applicationInfo != null
                    && (p.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            rows.add(p.packageName + "  v" + p.versionName + (system ? "" : "  (user)"));
        }
        Collections.sort(rows);
        for (String r : rows) line(r);
    }

    private void systemServices() {
        // android.os.ServiceManager is hidden but reachable by reflection on these older builds.
        // Vendor services registered here (e.g. a vehicle or MCU service) are a strong lead.
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            Method list = sm.getMethod("listServices");
            String[] services = (String[]) list.invoke(null);
            if (services == null) {
                line("(listServices returned nothing)");
                return;
            }
            Arrays.sort(services);
            for (String s : services) {
                line(s);
                maybeHighlight("system service", s);
            }
        } catch (Throwable t) {
            line("(not readable: " + t + ")");
            line("Falling back to 'service list':");
            command("service list");
        }
    }

    private void sensors() {
        SensorManager sm = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) {
            line("(no sensor service)");
            return;
        }
        List<Sensor> list = sm.getSensorList(Sensor.TYPE_ALL);
        if (list.isEmpty()) line("(none)");
        for (Sensor s : list) {
            line("type " + s.getType() + ": " + s.getName() + " by " + s.getVendor());
        }
    }

    private void location() {
        LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) {
            line("(no location service)");
            return;
        }
        for (String p : lm.getAllProviders()) line(p);
    }

    private void usb() {
        UsbManager um = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        if (um == null) {
            line("(no USB service)");
            return;
        }
        if (um.getDeviceList().isEmpty()) line("(no USB host devices visible to apps)");
        for (UsbDevice d : um.getDeviceList().values()) {
            line(d.getDeviceName() + String.format(Locale.US, "  vid=%04x pid=%04x class=%d",
                    d.getVendorId(), d.getProductId(), d.getDeviceClass()));
        }
    }

    private void features() {
        FeatureInfo[] list = context.getPackageManager().getSystemAvailableFeatures();
        if (list == null) return;
        List<String> names = new ArrayList<String>();
        for (FeatureInfo f : list) names.add(f.name != null ? f.name : "OpenGL ES " + f.getGlEsVersion());
        Collections.sort(names);
        for (String n : names) line(n);
    }

    private void devNodes() {
        String[] names = new File("/dev").list();
        if (names == null) {
            line("(not readable)");
            return;
        }
        Arrays.sort(names);
        StringBuilder row = new StringBuilder();
        for (String n : names) {
            if (row.length() + n.length() > 100) {
                line(row.toString());
                row.setLength(0);
            }
            row.append(n).append("  ");
            String lower = n.toLowerCase(Locale.US);
            if (lower.startsWith("can") || lower.contains("mcu") || lower.contains("vehicle")) {
                highlights.add("device node: /dev/" + n);
            }
        }
        if (row.length() > 0) line(row.toString());
    }

    // ---------------------------------------------------------------- helpers

    private void section(String title, Runnable body) {
        line("==== " + title + " ====");
        try {
            body.run();
        } catch (Throwable t) {
            line("(section failed: " + t + ")");
        }
        line("");
    }

    private void file(String path) {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(path));
            String l;
            while ((l = r.readLine()) != null) line(l);
        } catch (Throwable t) {
            line("(not readable: " + t + ")");
        } finally {
            closeQuietly(r);
        }
    }

    private void command(String cmd) {
        BufferedReader r = null;
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(cmd);
            r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String l;
            while ((l = r.readLine()) != null) {
                line(l);
                String lower = l.toLowerCase(Locale.US);
                if (cmd.equals("getprop") && (lower.contains("honda") || lower.contains("vehicle")
                        || lower.contains("[ro.product.model]") || lower.contains("version]"))) {
                    highlights.add("property: " + l.trim());
                }
            }
        } catch (Throwable t) {
            line("(failed: " + t + ")");
        } finally {
            closeQuietly(r);
            if (p != null) p.destroy();
        }
    }

    private void maybeHighlight(String kind, String value) {
        String lower = value.toLowerCase(Locale.US);
        for (String hint : VEHICLE_HINTS) {
            if (containsWord(lower, hint)) {
                highlights.add(kind + ": " + value);
                return;
            }
        }
    }

    /** Matches whole-ish words so that "can" does not match "scanner". */
    private static boolean containsWord(String haystack, String word) {
        int from = 0;
        while (true) {
            int i = haystack.indexOf(word, from);
            if (i < 0) return false;
            boolean startOk = i == 0 || !Character.isLetter(haystack.charAt(i - 1));
            int end = i + word.length();
            boolean endOk = end == haystack.length() || !Character.isLetter(haystack.charAt(end));
            if (word.length() >= 5 ? (startOk || endOk) : (startOk && endOk)) return true;
            from = i + 1;
        }
    }

    private static boolean isStockAndroid(String pkg) {
        return pkg.equals("android")
                || pkg.startsWith("com.android.")
                || pkg.startsWith("com.google.")
                || pkg.startsWith("com.svox.")
                || pkg.startsWith("jp.co.omronsoft.openwnn");
    }

    private static String exported(boolean exported, String permission) {
        if (!exported) return "  (private)";
        return permission == null ? "  (EXPORTED, no permission)" : "  (exported, needs " + permission + ")";
    }

    private static String protection(int level) {
        switch (level & PermissionInfo.PROTECTION_MASK_BASE) {
            case PermissionInfo.PROTECTION_NORMAL: return "normal";
            case PermissionInfo.PROTECTION_DANGEROUS: return "dangerous";
            case PermissionInfo.PROTECTION_SIGNATURE: return "signature";
            case PermissionInfo.PROTECTION_SIGNATURE_OR_SYSTEM: return "signatureOrSystem";
            default: return "level " + level;
        }
    }

    private static String join(String[] items) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < items.length; i++) {
            if (i > 0) b.append(", ");
            b.append(items[i]);
        }
        return b.toString();
    }

    private void kv(String key, String value) {
        line(key + ": " + value);
    }

    private void line(String s) {
        out.append(s).append('\n');
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (Throwable ignored) { }
    }
}

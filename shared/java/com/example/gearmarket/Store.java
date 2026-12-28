package com.example.gearmarket;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/** The app list from your URL, plus download, verify and install. One shared instance. */
final class Store {

    static final class Game {
        String title, description, pkg, url, sha256;
    }

    private static Store instance;

    static synchronized Store get(Context c) {
        if (instance == null) instance = new Store(c.getApplicationContext());
        return instance;
    }

    volatile List<Game> games = new ArrayList<>();   // replaced whole, never edited
    volatile int listVersion;                        // bumps when a new list arrives
    volatile String status = "Enter the address of your list, then Load";
    volatile boolean busy;
    volatile int version;   // bumps whenever the screen should be redrawn

    private final Context context;
    private final ClipboardManager clipboard;
    private final Shizuku.UserServiceArgs serviceArgs;
    private volatile IInstallService service;
    private volatile CountDownLatch connected;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            service = IInstallService.Stub.asInterface(binder);
            CountDownLatch latch = connected;
            if (latch != null) latch.countDown();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            service = null;
        }
    };

    private Store(Context c) {
        context = c;
        serviceArgs = new Shizuku.UserServiceArgs(
                new ComponentName(c.getPackageName(), InstallService.class.getName()))
                .daemon(false)
                .processNameSuffix("installer")
                .version(1);   // raise this when InstallService changes
        // Looked up here, on the main thread, as old Android versions require.
        clipboard = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
    }

    String savedUrl() {
        return context.getSharedPreferences("store", 0).getString("url", "https://");
    }

    String clipboardText() {
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return "";
        CharSequence text = clip.getItemAt(0).getText();
        return text == null ? "" : text.toString().trim();
    }

    /** Downloads the JSON list: an array of apps, or {"apps": [...]}. */
    synchronized void load(final String url) {
        if (busy) return;
        busy = true;
        say("Loading the list...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    List<Game> found = parse(fetchText(url));
                    context.getSharedPreferences("store", 0).edit().putString("url", url).apply();
                    games = found;
                    listVersion++;
                    say("Point at an app and click");
                } catch (Exception e) {
                    say("Could not load the list: " + e.getMessage());
                } finally {
                    busy = false;
                    version++;
                }
            }
        }).start();
    }

    private static HttpURLConnection open(String url) throws IOException {
        if (!url.startsWith("https://")) throw new IOException("Only https links are allowed");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        if (c.getResponseCode() != 200) {
            int code = c.getResponseCode();
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        return c;
    }

    private static String fetchText(String url) throws IOException {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) != -1; ) {
                bytes.write(buf, 0, n);
                if (bytes.size() > 1024 * 1024) throw new IOException("List is over 1 MB");
            }
            return bytes.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private static List<Game> parse(String json) throws Exception {
        json = json.replace("\uFEFF", "").trim();
        JSONArray list = json.startsWith("[")
                ? new JSONArray(json) : new JSONObject(json).getJSONArray("apps");
        List<Game> found = new ArrayList<>();
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.getJSONObject(i);
            Game g = new Game();
            g.title = o.optString("name", o.optString("title"));
            g.description = o.optString("description");
            g.url = o.getString("url");
            g.pkg = o.optString("package");     // optional
            g.sha256 = o.optString("sha256");   // optional
            if (g.title.isEmpty()) throw new IOException("Entry " + (i + 1) + " has no name");
            found.add(g);
        }
        if (found.isEmpty()) throw new IOException("The list is empty");
        return found;
    }

    boolean isInstalled(Game g) {
        if (g.pkg.isEmpty()) return false;
        try {
            context.getPackageManager().getPackageInfo(g.pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static boolean shizukuReady() {
        return Shizuku.pingBinder()
                && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
    }

    synchronized void install(final Game g) {
        if (busy) return;
        if (!Shizuku.pingBinder()) {
            say("Shizuku is not running. Start it, then reopen this app");
            return;
        }
        if (!shizukuReady()) {
            say("Take the phone out, allow Shizuku, then try again");
            Shizuku.requestPermission(1);
            return;
        }
        busy = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                File apk = new File(context.getCacheDir(), "download.apk");
                try {
                    download(g, apk);
                    PackageInfo info = context.getPackageManager()
                            .getPackageArchiveInfo(apk.getPath(), 0);
                    if (info == null) throw new IOException("The link did not give an APK");
                    if (!g.pkg.isEmpty() && !g.pkg.equals(info.packageName)) {
                        throw new IOException("APK package does not match the list");
                    }
                    say("Installing " + g.title + "...");
                    String result;
                    try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(
                            apk, ParcelFileDescriptor.MODE_READ_ONLY)) {
                        result = installer().install(fd, apk.length());
                    }
                    say(result.contains("Success") ? g.title + " installed" : result);
                } catch (Exception e) {
                    say("Failed: " + e.getMessage());
                } finally {
                    apk.delete();
                    busy = false;
                    version++;
                }
            }
        }).start();
    }

    private IInstallService installer() throws Exception {
        if (service != null) return service;
        connected = new CountDownLatch(1);
        Shizuku.bindUserService(serviceArgs, connection);
        if (!connected.await(15, TimeUnit.SECONDS) || service == null) {
            throw new IOException("Shizuku service did not start");
        }
        return service;
    }

    private void download(Game g, File to) throws Exception {
        HttpURLConnection c = open(g.url);
        try {
            long total = c.getContentLength(), done = 0;
            int shown = -1;
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(to)) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) != -1; ) {
                    out.write(buf, 0, n);
                    digest.update(buf, 0, n);
                    done += n;
                    int percent = total > 0 ? (int) (done * 100 / total) : 0;
                    if (percent != shown) {
                        shown = percent;
                        say("Downloading " + g.title + " " + percent + "%");
                    }
                }
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format("%02x", b & 0xff));
            if (!g.sha256.isEmpty() && !hex.toString().equalsIgnoreCase(g.sha256)) {
                throw new IOException("Checksum does not match the list");
            }
        } finally {
            c.disconnect();
        }
    }

    void say(String message) {
        status = message;
        version++;
    }
}

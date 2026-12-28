package com.example.gearmarket;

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

/** The fixed game list, plus download, verify and install. One shared instance. */
final class Store {

    static final class Game {
        String title, description, pkg, url, sha256;
    }

    private static Store instance;

    static synchronized Store get(Context c) {
        if (instance == null) instance = new Store(c.getApplicationContext());
        return instance;
    }

    final List<Game> games = new ArrayList<>();
    volatile String status = "Point at a game and click";
    volatile boolean busy;
    volatile int version;   // bumps whenever the screen should be redrawn

    private final Context context;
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
        try (InputStream in = c.getAssets().open("catalog.json")) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            copy(in, bytes);
            JSONArray list = new JSONArray(bytes.toString("UTF-8"));
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.getJSONObject(i);
                Game g = new Game();
                g.title = o.getString("title");
                g.description = o.optString("description");
                g.pkg = o.getString("package");
                g.url = o.getString("url");
                g.sha256 = o.getString("sha256");
                games.add(g);
            }
        } catch (Exception e) {
            status = "Bad catalog.json: " + e.getMessage();
        }
    }

    boolean isInstalled(Game g) {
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
                    if (info == null || !g.pkg.equals(info.packageName)) {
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
        if (!g.url.startsWith("https://")) throw new IOException("Only https links are allowed");
        HttpURLConnection c = (HttpURLConnection) new URL(g.url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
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
            if (!hex.toString().equalsIgnoreCase(g.sha256)) {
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

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) != -1; ) out.write(buf, 0, n);
    }
}

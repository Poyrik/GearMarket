package com.example.gearmarket;

import android.os.ParcelFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** Runs inside a Shizuku process with shell (adb) rights. */
public class InstallService extends IInstallService.Stub {

    public InstallService() {}

    @Override
    public void destroy() {
        System.exit(0);
    }

    @Override
    public String install(ParcelFileDescriptor apk, long size) {
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(apk)) {
            // Stream the APK to pm: the shell user cannot read our private cache.
            Process p = new ProcessBuilder("pm", "install", "-r", "-S", Long.toString(size))
                    .redirectErrorStream(true)
                    .start();
            try (OutputStream out = p.getOutputStream()) {
                copy(in, out);
            }
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            copy(p.getInputStream(), result);
            p.waitFor();
            return result.toString("UTF-8").trim();
        } catch (Exception e) {
            return "Failure: " + e.getMessage();
        }
    }

    private static void copy(InputStream in, OutputStream out) throws java.io.IOException {
        byte[] buf = new byte[65536];
        for (int n; (n = in.read(buf)) != -1; ) out.write(buf, 0, n);
    }
}

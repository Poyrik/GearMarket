package com.example.gearmarket;

import android.app.Activity;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.WindowManager;

/** Hosts the VR render thread. All VrApi calls happen on that one thread. */
public class VrActivity extends Activity implements SurfaceHolder.Callback, Runnable {
    static {
        System.loadLibrary("vrapi");
        System.loadLibrary("gearmarket");
    }

    private final Object lock = new Object();
    private Surface window;
    private boolean resumed, quit, inVr, dead;
    private Thread thread;

    private native long nativeInit(Activity activity);
    private native boolean nativeEnter(long app, Surface window);
    private native void nativeLeave(long app);
    private native Surface nativePanelSurface(long app, int size);
    private native void nativeFrame(long app, float[] input);
    private native void nativeConfirmQuit(long app);
    private native void nativeShutdown(long app);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SurfaceView view = new SurfaceView(this);
        view.getHolder().addCallback(this);
        setContentView(view);
        Store.get(this);   // create it on the main thread
        thread = new Thread(this, "vr");
        thread.start();
    }

    @Override
    public void run() {
        long app = nativeInit(this);
        if (app == 0) {
            synchronized (lock) { dead = true; }
            finish();
            return;
        }
        Store store = Store.get(this);
        Panel panel = new Panel(store);
        Surface screen = nativePanelSurface(app, Panel.SIZE);
        float[] input = {-1, -1, 0, 0};   // u, v, clicked, back
        int drawn = -1;

        while (true) {
            Surface target;
            synchronized (lock) {
                if (quit) break;
                target = resumed ? window : null;
                if (target == null) {
                    if (inVr) {
                        nativeLeave(app);
                        inVr = false;
                        lock.notifyAll();
                    }
                    try { lock.wait(); } catch (InterruptedException e) { break; }
                    continue;
                }
                if (!inVr) {
                    inVr = nativeEnter(app, target);
                    drawn = -1;
                    if (!inVr) {
                        dead = true;
                        finish();
                        break;
                    }
                }
            }
            boolean changed = panel.point(input[0], input[1], input[2] > 0);
            if (input[3] > 0) nativeConfirmQuit(app);
            if (changed || drawn != store.version) {
                drawn = store.version;
                Canvas c = screen.lockCanvas(null);
                try {
                    panel.draw(c);
                } finally {
                    screen.unlockCanvasAndPost(c);
                }
            }
            nativeFrame(app, input);
        }
        synchronized (lock) {
            if (inVr) nativeLeave(app);
            inVr = false;
            dead = true;
            lock.notifyAll();
        }
        nativeShutdown(app);
    }

    // Must not return until the render thread has stopped using the window.
    private void waitForLeave() {
        lock.notifyAll();
        while (inVr && !dead) {
            try { lock.wait(); } catch (InterruptedException e) { return; }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        synchronized (lock) { resumed = true; lock.notifyAll(); }
    }

    @Override
    protected void onPause() {
        synchronized (lock) { resumed = false; waitForLeave(); }
        super.onPause();
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {}

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        synchronized (lock) { window = holder.getSurface(); lock.notifyAll(); }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        synchronized (lock) { window = null; waitForLeave(); }
    }

    @Override
    protected void onDestroy() {
        synchronized (lock) { quit = true; lock.notifyAll(); }
        try { thread.join(2000); } catch (InterruptedException ignored) {}
        super.onDestroy();
    }
}

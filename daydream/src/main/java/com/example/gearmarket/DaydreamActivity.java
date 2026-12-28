package com.example.gearmarket;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.os.Bundle;

import com.google.vr.sdk.base.AndroidCompat;
import com.google.vr.sdk.base.Eye;
import com.google.vr.sdk.base.GvrActivity;
import com.google.vr.sdk.base.GvrView;
import com.google.vr.sdk.base.HeadTransform;
import com.google.vr.sdk.base.Viewport;
import com.google.vr.sdk.controller.Controller;
import com.google.vr.sdk.controller.ControllerManager;
import com.google.vr.sdk.controller.Orientation;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGLConfig;

/** Daydream version of the floating screen, pointed at with the Daydream controller. */
public class DaydreamActivity extends GvrActivity implements GvrView.StereoRenderer {
    private static final float DISTANCE = 2.0f, HALF = 0.8f;

    private GvrView view;
    private ControllerManager controllers;
    private Controller controller;
    private Store store;
    private Panel panel;
    private Bitmap bitmap;
    private Canvas canvas;
    private int program, texture, matrixHandle, positionHandle, uvHandle, drawn;
    private boolean clickWasDown;
    private FloatBuffer corners;
    private final float[] model = new float[16], viewModel = new float[16], mvp = new float[16];

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = Store.get(this);
        panel = new Panel(store);

        view = new GvrView(this);
        view.setEGLConfigChooser(8, 8, 8, 8, 16, 8);
        view.setRenderer(this);
        if (view.setAsyncReprojectionEnabled(true)) {
            AndroidCompat.setSustainedPerformanceMode(this, true);
        }
        setContentView(view);
        setGvrView(view);

        controllers = new ControllerManager(this, new ControllerManager.EventListener() {
            @Override
            public void onApiStatusChanged(int status) {}

            @Override
            public void onRecentered() {
                view.recenterHeadTracker();
            }
        });
        controller = controllers.getController();
    }

    @Override
    protected void onStart() {
        super.onStart();
        controllers.start();
    }

    @Override
    protected void onStop() {
        controllers.stop();
        super.onStop();
    }

    @Override
    public void onSurfaceCreated(EGLConfig config) {
        program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER,
                "uniform mat4 m; attribute vec2 p; attribute vec2 uv; varying vec2 t;"
                        + "void main() { t = uv; gl_Position = m * vec4(p, 0.0, 1.0); }"));
        GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER,
                "precision mediump float; uniform sampler2D s; varying vec2 t;"
                        + "void main() { gl_FragColor = texture2D(s, t); }"));
        GLES20.glLinkProgram(program);
        matrixHandle = GLES20.glGetUniformLocation(program, "m");
        positionHandle = GLES20.glGetAttribLocation(program, "p");
        uvHandle = GLES20.glGetAttribLocation(program, "uv");

        // x, y, u, v for a triangle strip.
        float[] quad = {-1, -1, 0, 1, 1, -1, 1, 1, -1, 1, 0, 0, 1, 1, 1, 0};
        corners = ByteBuffer.allocateDirect(quad.length * 4).order(ByteOrder.nativeOrder())
                .asFloatBuffer().put(quad);

        bitmap = Bitmap.createBitmap(Panel.SIZE, Panel.SIZE, Bitmap.Config.ARGB_8888);
        canvas = new Canvas(bitmap);
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        texture = ids[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        panel.draw(canvas);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
        drawn = store.version;

        Matrix.setIdentityM(model, 0);
        Matrix.translateM(model, 0, 0, 0, -DISTANCE);
        Matrix.scaleM(model, 0, HALF, HALF, 1);
    }

    private static int shader(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        return shader;
    }

    @Override
    public void onNewFrame(HeadTransform head) {
        controller.update();
        float u = -1, v = -1;
        // Forward direction (0,0,-1) rotated by the controller's orientation.
        Orientation q = controller.orientation;
        float dx = -2 * (q.x * q.z + q.w * q.y);
        float dy = -2 * (q.y * q.z - q.w * q.x);
        float dz = -(1 - 2 * (q.x * q.x + q.y * q.y));
        if (dz < -0.1f) {
            float t = -DISTANCE / dz;
            float hitU = (dx * t + HALF) / (2 * HALF);
            float hitV = (HALF - dy * t) / (2 * HALF);
            if (hitU >= 0 && hitU <= 1 && hitV >= 0 && hitV <= 1) {
                u = hitU;
                v = hitV;
            }
        }
        boolean down = controller.clickButtonState;
        boolean changed = panel.point(u, v, down && !clickWasDown);
        clickWasDown = down;

        if (changed || drawn != store.version) {
            drawn = store.version;
            panel.draw(canvas);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap);
        }
    }

    @Override
    public void onDrawEye(Eye eye) {
        GLES20.glClearColor(0, 0, 0, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        Matrix.multiplyMM(viewModel, 0, eye.getEyeView(), 0, model, 0);
        Matrix.multiplyMM(mvp, 0, eye.getPerspective(0.1f, 100f), 0, viewModel, 0);

        GLES20.glUseProgram(program);
        GLES20.glUniformMatrix4fv(matrixHandle, 1, false, mvp, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        corners.position(0);
        GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 16, corners);
        GLES20.glEnableVertexAttribArray(positionHandle);
        corners.position(2);
        GLES20.glVertexAttribPointer(uvHandle, 2, GLES20.GL_FLOAT, false, 16, corners);
        GLES20.glEnableVertexAttribArray(uvHandle);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    @Override
    public void onSurfaceChanged(int width, int height) {}

    @Override
    public void onFinishFrame(Viewport viewport) {}

    @Override
    public void onRendererShutdown() {}
}

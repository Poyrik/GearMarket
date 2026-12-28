// VrApi side: one flat floating panel plus Gear VR controller pointing.
#include <jni.h>
#include <EGL/egl.h>
#include <android/native_window_jni.h>
#include <android/log.h>
#include <unistd.h>

#include "VrApi.h"
#include "VrApi_Helpers.h"
#include "VrApi_Input.h"
#include "VrApi_SystemUtils.h"

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "GearMarket", __VA_ARGS__)

static const float DISTANCE = 2.0f;  // metres in front of you
static const float HALF = 0.8f;      // half the panel's width and height
static const float FLIP_V = 1.0f;    // set to -1 if the panel shows upside down

struct App {
    ovrJava java;
    EGLDisplay display;
    EGLContext context;
    EGLSurface pbuffer;
    ANativeWindow* window;
    ovrMobile* ovr;
    ovrTextureSwapChain* panel;
    long long frame;
    bool triggerWasDown, backWasDown;
};

#define JNI(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_example_gearmarket_VrActivity_##name

JNI(jlong, nativeInit)(JNIEnv* env, jobject, jobject activity) {
    App* app = new App();
    env->GetJavaVM(&app->java.Vm);
    app->java.Env = env;
    app->java.ActivityObject = env->NewGlobalRef(activity);

    const ovrInitParms init = vrapi_DefaultInitParms(&app->java);
    if (vrapi_Initialize(&init) != VRAPI_INITIALIZE_SUCCESS) {
        LOG("vrapi_Initialize failed");
        env->DeleteGlobalRef(app->java.ActivityObject);
        delete app;
        return 0;
    }

    app->display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    eglInitialize(app->display, nullptr, nullptr);
    const EGLint configAttribs[] = {
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_RENDERABLE_TYPE, 0x0040 /* ES3 */,
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT | EGL_PBUFFER_BIT, EGL_NONE};
    EGLConfig config;
    EGLint count = 0;
    eglChooseConfig(app->display, configAttribs, &config, 1, &count);
    const EGLint contextAttribs[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    app->context = eglCreateContext(app->display, config, EGL_NO_CONTEXT, contextAttribs);
    const EGLint pbufferAttribs[] = {EGL_WIDTH, 16, EGL_HEIGHT, 16, EGL_NONE};
    app->pbuffer = eglCreatePbufferSurface(app->display, config, pbufferAttribs);
    eglMakeCurrent(app->display, app->pbuffer, app->pbuffer, app->context);
    return reinterpret_cast<jlong>(app);
}

JNI(jobject, nativePanelSurface)(JNIEnv*, jobject, jlong handle, jint size) {
    App* app = reinterpret_cast<App*>(handle);
    app->panel = vrapi_CreateAndroidSurfaceSwapChain(size, size);
    return vrapi_GetTextureSwapChainAndroidSurface(app->panel);
}

JNI(jboolean, nativeEnter)(JNIEnv* env, jobject, jlong handle, jobject surface) {
    App* app = reinterpret_cast<App*>(handle);
    app->window = ANativeWindow_fromSurface(env, surface);
    ovrModeParms parms = vrapi_DefaultModeParms(&app->java);
    parms.Flags |= VRAPI_MODE_FLAG_NATIVE_WINDOW;
    parms.Flags &= ~VRAPI_MODE_FLAG_RESET_WINDOW_FULLSCREEN;
    parms.Display = reinterpret_cast<size_t>(app->display);
    parms.WindowSurface = reinterpret_cast<size_t>(app->window);
    parms.ShareContext = reinterpret_cast<size_t>(app->context);
    app->ovr = vrapi_EnterVrMode(&parms);
    if (app->ovr == nullptr) {
        LOG("vrapi_EnterVrMode failed (is oculussig_* in assets?)");
        ANativeWindow_release(app->window);
    }
    return app->ovr != nullptr;
}

JNI(void, nativeLeave)(JNIEnv*, jobject, jlong handle) {
    App* app = reinterpret_cast<App*>(handle);
    vrapi_LeaveVrMode(app->ovr);
    app->ovr = nullptr;
    ANativeWindow_release(app->window);
}

// Fills out[] = {u, v, clicked, back}. u and v are -1 when not pointing at the panel.
static void readController(App* app, double time, float out[4]) {
    out[0] = out[1] = -1;
    out[2] = out[3] = 0;
    for (uint32_t i = 0;; i++) {
        ovrInputCapabilityHeader caps;
        if (vrapi_EnumerateInputDevices(app->ovr, i, &caps) < 0) break;
        if (caps.Type != ovrControllerType_TrackedRemote) continue;

        ovrInputStateTrackedRemote state;
        state.Header.ControllerType = ovrControllerType_TrackedRemote;
        if (vrapi_GetCurrentInputState(app->ovr, caps.DeviceID, &state.Header) != ovrSuccess) continue;
        const bool trigger = (state.Buttons & (ovrButton_Trigger | ovrButton_A)) != 0;
        const bool back = (state.Buttons & ovrButton_Back) != 0;
        out[2] = trigger && !app->triggerWasDown;
        out[3] = !back && app->backWasDown;  // short press, on release
        app->triggerWasDown = trigger;
        app->backWasDown = back;

        ovrTracking tracking;
        if (vrapi_GetInputTrackingState(app->ovr, caps.DeviceID, time, &tracking) != ovrSuccess) continue;
        // Forward direction (0,0,-1) rotated by the controller's orientation.
        const ovrQuatf q = tracking.HeadPose.Pose.Orientation;
        const float dx = -2.0f * (q.x * q.z + q.w * q.y);
        const float dy = -2.0f * (q.y * q.z - q.w * q.x);
        const float dz = -(1.0f - 2.0f * (q.x * q.x + q.y * q.y));
        if (dz < -0.1f) {
            const float t = -DISTANCE / dz;
            const float u = (dx * t + HALF) / (2 * HALF);
            const float v = (HALF - dy * t) / (2 * HALF);
            if (u >= 0 && u <= 1 && v >= 0 && v <= 1) {
                out[0] = u;
                out[1] = v;
            }
        }
        break;
    }
}

JNI(void, nativeFrame)(JNIEnv* env, jobject, jlong handle, jfloatArray input) {
    App* app = reinterpret_cast<App*>(handle);
    app->frame++;
    const double time = vrapi_GetPredictedDisplayTime(app->ovr, app->frame);
    const ovrTracking2 tracking = vrapi_GetPredictedTracking2(app->ovr, time);

    float out[4];
    readController(app, time, out);
    env->SetFloatArrayRegion(input, 0, 4, out);

    ovrLayerProjection2 background = vrapi_DefaultLayerBlackProjection2();

    ovrLayerProjection2 screen = vrapi_DefaultLayerProjection2();
    screen.HeadPose = tracking.HeadPose;
    screen.Header.Flags |= VRAPI_FRAME_LAYER_FLAG_CLIP_TO_TEXTURE_RECT;
    screen.Header.SrcBlend = VRAPI_FRAME_LAYER_BLEND_SRC_ALPHA;
    screen.Header.DstBlend = VRAPI_FRAME_LAYER_BLEND_ONE_MINUS_SRC_ALPHA;
    const ovrMatrix4f move = ovrMatrix4f_CreateTranslation(0.0f, 0.0f, -DISTANCE);
    const ovrMatrix4f scale = ovrMatrix4f_CreateScale(HALF, HALF * FLIP_V, 1.0f);
    const ovrMatrix4f model = ovrMatrix4f_Multiply(&move, &scale);
    for (int eye = 0; eye < VRAPI_FRAME_LAYER_EYE_MAX; eye++) {
        const ovrMatrix4f modelView = ovrMatrix4f_Multiply(&tracking.Eye[eye].ViewMatrix, &model);
        screen.Textures[eye].ColorSwapChain = app->panel;
        screen.Textures[eye].SwapChainIndex = 0;
        screen.Textures[eye].TexCoordsFromTanAngles = ovrMatrix4f_TanAngleMatrixFromUnitSquare(&modelView);
        screen.Textures[eye].TextureRect = {0.0f, 0.0f, 1.0f, 1.0f};
    }

    const ovrLayerHeader2* layers[] = {&background.Header, &screen.Header};
    ovrSubmitFrameDescription2 desc = {};
    desc.SwapInterval = 1;
    desc.FrameIndex = app->frame;
    desc.DisplayTime = time;
    desc.LayerCount = 2;
    desc.Layers = layers;
    vrapi_SubmitFrame2(app->ovr, &desc);
}

JNI(void, nativeConfirmQuit)(JNIEnv*, jobject, jlong handle) {
    vrapi_ShowSystemUI(&reinterpret_cast<App*>(handle)->java, VRAPI_SYS_UI_CONFIRM_QUIT_MENU);
}

JNI(void, nativeShutdown)(JNIEnv* env, jobject, jlong handle) {
    App* app = reinterpret_cast<App*>(handle);
    if (app->panel) vrapi_DestroyTextureSwapChain(app->panel);
    eglMakeCurrent(app->display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroySurface(app->display, app->pbuffer);
    eglDestroyContext(app->display, app->context);
    vrapi_Shutdown();
    env->DeleteGlobalRef(app->java.ActivityObject);
    delete app;
}

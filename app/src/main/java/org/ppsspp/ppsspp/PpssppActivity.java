package org.ppsspp.ppsspp;

import android.view.Surface;
import android.util.Log;
import android.os.Build;
import android.os.Bundle;
import android.media.AudioManager;
import android.content.Context;

import androidx.activity.ComponentActivity;
import androidx.annotation.Keep;
import android.widget.Toast;

import java.util.Locale;

public class PpssppActivity extends ComponentActivity {
    private static final String TAG = "VELAPpsspp";
    private static boolean libraryLoaded = false;

    static {
        try {
            System.loadLibrary("ppsspp_jni");
            libraryLoaded = true;
        } catch (UnsatisfiedLinkError e) {
            Log.e(TAG, "Could not load PPSSPP native library", e);
        }
    }

    protected NativeSurfaceView surfaceView;
    protected NativeSurfaceManager surfaceManager;

    private Surface currentSurface;
    private boolean initialized = false;
    private boolean activityResumed = false;
    private boolean renderLoopRunning = false;

    public native boolean runRenderLoop(Surface surface);
    public native void requestExitRenderLoop();
    private native void registerCallbacks();
    private native void unregisterCallbacks();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (!libraryLoaded) {
            throw new IllegalStateException("PPSSPP native library could not be loaded");
        }
    }

    private static int parseAudioProp(AudioManager audio, String key, int fallback) {
        if (audio == null) return fallback;
        try {
            String prop = audio.getProperty(key);
            return prop != null ? Integer.parseInt(prop) : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    protected void initializePpsspp() {
        if (initialized) return;

        registerCallbacks();

        AudioManager audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        int frames = parseAudioProp(audio, AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER, 256);
        int sampleRate = parseAudioProp(audio, AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE, 44100);

        String model = Build.MANUFACTURER + ":" + Build.MODEL;
        String languageRegion =
            Locale.getDefault().getLanguage() + "_" +
            Locale.getDefault().getCountry();

        String filesPath = getFilesDir().getAbsolutePath();
        String cachePath = getCacheDir().getAbsolutePath();
        java.io.File extFilesDir = getExternalFilesDir(null);
        String externalFilesPath = extFilesDir != null ? extFilesDir.getAbsolutePath() : "";
        String nativeLibraryPath = getApplicationInfo().nativeLibraryDir;
        String apkPath = getApplicationInfo().sourceDir;
        String externalStoragePath =
            android.os.Environment.getExternalStorageDirectory().getAbsolutePath();

        NativeApp.audioConfig(frames, sampleRate);

        NativeApp.init(
            model,
            0,
            languageRegion,
            apkPath,
            filesPath,
            externalStoragePath,
            externalFilesPath,
            nativeLibraryPath,
            "",
            cachePath,
            null,
            null,
            Build.VERSION.SDK_INT,
            Build.BOARD
        );

        ContentUri.manageUriGrants(this);
        ContentUri.flushShortcutUris(this);

        NativeApp.audioInit();
        initialized = true;

        if (activityResumed) {
            NativeApp.resume();
        }
    }

    protected void launchGameFromUri(String contentUri) {
        Log.i(TAG, "launchGameFromUri called: " + contentUri);

        if (contentUri == null || !contentUri.startsWith("content://")) {
            throw new IllegalArgumentException("A valid content URI is required");
        }

        try {
            getContentResolver().takePersistableUriPermission(
                android.net.Uri.parse(contentUri),
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            );
        } catch (Exception e) {
            Log.w(TAG, "Could not persist URI permission; trying existing grant", e);
        }

        ContentUri.queueShortcutUri(this, contentUri);
        initializePpsspp();

        Log.i(TAG, "Sending shortcutParam to native PPSSPP");
        NativeApp.sendMessageFromJava("shortcutParam", "\"" + contentUri + "\"");
        Log.i(TAG, "shortcutParam native call returned");
    }

    // Called by PPSSPP native code through JNI.
    @Keep
    @SuppressWarnings("unused")
    public void postCommand(String command, String parameter) {
        runOnUiThread(() -> {
            if (isDestroyed()) {
                Log.w(TAG, "Dropping command for destroyed activity: " + command);
                failRequestCommand(command, parameter);
                return;
            }

            boolean success = false;
            try {
                if ("toast".equals(command)) {
                    Toast.makeText(this, parameter, Toast.LENGTH_LONG).show();
                    success = true;
                } else if ("finish".equals(command)) {
                    finish();
                    success = true;
                } else {
                    Log.w(TAG, "PPSSPP command not yet supported by VELA: " + command);
                }
            } catch (Exception e) {
                Log.e(TAG, "Could not process PPSSPP command: " + command, e);
            }

            if (!success) {
                failRequestCommand(command, parameter);
            }
        });
    }

    private static void failRequestCommand(String command, String parameter) {
        if (!"inputbox".equals(command) &&
            !"browse_image".equals(command) &&
            !command.startsWith("browse_file") &&
            !"browse_folder".equals(command)) {
            return;
        }

        try {
            NativeApp.sendRequestResult(
                Integer.parseInt(parameter.split(":@:", 2)[0]),
                false,
                "",
                0
            );
        } catch (Exception e) {
            Log.e(TAG, "Could not fail PPSSPP request for command: " + command, e);
        }
    }

    public void attachPpssppSurface(NativeSurfaceView view) {
        surfaceView = view;
        if (surfaceManager == null) {
            surfaceManager = new NativeSurfaceManager(this);
        }
        surfaceManager.setSurfaceView(view);
    }

    public void notifySurface(Surface surface) {
        currentSurface = surface;
        if (!initialized) return;

        if (surface != null) {
            startRenderLoop();
        } else {
            stopRenderLoop();
        }
    }

    private void startRenderLoop() {
        if (!initialized || currentSurface == null || renderLoopRunning) return;
        renderLoopRunning = runRenderLoop(currentSurface);
    }

    private void stopRenderLoop() {
        if (!renderLoopRunning) return;
        requestExitRenderLoop();
        renderLoopRunning = false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (initialized) {
            NativeApp.resume();
            startRenderLoop();
        }
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        stopRenderLoop();
        if (initialized) NativeApp.pause();
        super.onPause();
    }

    protected void shutdownPpsspp() {
        stopRenderLoop();

        if (surfaceManager != null) {
            surfaceManager.setSurfaceView(null);
            surfaceManager = null;
        }

        if (initialized) {
            NativeApp.audioShutdown();
            NativeApp.shutdown();
            initialized = false;
        }

        unregisterCallbacks();
        surfaceView = null;
        currentSurface = null;
    }

    @Override
    protected void onDestroy() {
        shutdownPpsspp();
        super.onDestroy();
    }

    // JNI callback required by PPSSPP. VELA does not expose PPSSPP input-device diagnostics.
    @Keep
    @SuppressWarnings("unused")
    public String getDebugString(String str) {
        if ("InputDevice".equals(str)) {
            return "(input debugging unavailable)";
        }
        return "bad debug string: " + str;
    }


    // JNI compatibility callback. Native crash-history diagnostics are not integrated yet.
    @Keep
    @SuppressWarnings("unused")
    public java.util.ArrayList<String> getNativeCrashHistory(int max) {
        return new java.util.ArrayList<>();
    }

}

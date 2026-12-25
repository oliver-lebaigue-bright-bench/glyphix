package com.glyphix.app.service;

import com.glyphix.app.model.DeviceProfile;
import com.glyphix.app.model.HapticMode;
import com.glyphix.app.model.TorchMode;
import com.glyphix.app.model.AudioRouteInfo;
import com.glyphix.app.logic.AudioProcessor;
import com.glyphix.app.logic.GlyphRenderer;
import com.glyphix.app.logic.AudioDeviceManager;
import com.glyphix.app.logic.ContinuousHapticEngine;
import com.glyphix.app.logic.BeatDetectionHapticEngine;
import com.glyphix.app.logic.GlobalStatsRepository;
import com.glyphix.app.logic.FlashlightEngine;
import com.glyphix.app.logic.safety.TorchSessionConsent;
import com.glyphix.app.logic.safety.TorchFrameWatchdog;
import com.glyphix.app.logic.BeatDetector;
import com.glyphix.app.logic.AutoPresetEngine;
import com.glyphix.app.ui.MainActivity;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.MediaRecorder;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.audiofx.Visualizer;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Process;
import android.os.SystemClock;
import android.service.quicksettings.TileService;
import android.util.Log;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import android.view.Gravity;
import android.view.WindowManager;
import android.graphics.PixelFormat;

import java.util.ArrayList;
import java.net.DatagramSocket;
import java.net.DatagramPacket;
import java.net.NetworkInterface;
import java.net.InetAddress;
import java.net.Inet4Address;
import java.util.Enumeration;
import java.util.function.Consumer;

import com.glyphix.app.ui.VisualizerOverlayView;
import com.glyphix.app.ui.EdgeVisualizerView;
import com.glyphix.app.ui.LensVisualizerView;

import com.nothing.ketchum.Glyph;
import com.nothing.ketchum.GlyphException;
import com.nothing.ketchum.GlyphManager;
import com.nothing.ketchum.GlyphMatrixManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import kotlinx.coroutines.flow.MutableStateFlow;
import kotlinx.coroutines.flow.StateFlow;
import kotlinx.coroutines.flow.StateFlowKt;

public class AudioCaptureService extends Service {

    private static final String TAG = "GlyphViz:Service";
    private static final String CHANNEL_ID = "glyph_viz_channel";
    private static final int NOTIF_ID = 1;
    public enum CaptureSource { INTERNAL, MIC, VIZUALIZER, SPOTIFY, NETWORK, SMART, SIMPMUSIC }
    private com.glyphix.app.logic.smartcapture.SmartSourceSession mSmartSource;
    private boolean mRenderingSmartFrame;
    private long mLastSmartSetupMs;
    private volatile CaptureSource mCaptureSource = CaptureSource.INTERNAL;

    public static final String ACTION_STOP = "com.glyphix.app.action.STOP";
    public static final String ACTION_START = "com.glyphix.app.action.START";
    public static final String ACTION_TOGGLE_HAPTICS = "com.glyphix.app.action.TOGGLE_HAPTICS";
    public static final String ACTION_TOGGLE_TORCH = "com.glyphix.app.action.TOGGLE_TORCH";
    public static final String ACTION_TOGGLE_GLYPHS = "com.glyphix.app.action.TOGGLE_GLYPHS";
    public static final String ACTION_SET_SOURCE = "com.glyphix.app.action.SET_SOURCE";
    public static final String ACTION_PREV_PRESET = "com.glyphix.app.action.PREV_PRESET";
    public static final String ACTION_NEXT_PRESET = "com.glyphix.app.action.NEXT_PRESET";

    public static final String EXTRA_SOURCE = "extra_source";
    public static final String EXTRA_PRESET_KEY = "preset_key";
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_DATA = "data";
    public static final float DEFAULT_GAMMA = 2f;

    private static final String PREFS_NAME = "glyph_visualizer_prefs";
    private static final String APP_PREFS_NAME = "viz_prefs";
    private static final int MAX_GLYPH_BRIGHTNESS = 4095;

    private static final String DEFAULT_PRESET_KEY = "np3a";

    private static final int SAMPLE_RATE = 44100;
    private int mCurrentSampleRate = SAMPLE_RATE;
    private static final int FPS = 60;

    private static final long MIN_SEND_INTERVAL_MS = 16L;
    private static final long PROJECTION_SETTLE_DELAY_MS = 500L;

    private static volatile boolean sIsRunning = false;
    private static final MutableStateFlow<Boolean> sIsRunningFlow = StateFlowKt.MutableStateFlow(false);
    private static final MutableStateFlow<Integer> sNetworkPacketsReceived = StateFlowKt.MutableStateFlow(0);
    private static final MutableStateFlow<String> sSmartSourceStatus = StateFlowKt.MutableStateFlow("Ready");
    private static final MutableStateFlow<Boolean> sGlyphHardwareReady = StateFlowKt.MutableStateFlow(false);
    
    public StateFlow<Boolean> isRunningFlow() {
        return sIsRunningFlow;
    }

    public StateFlow<Integer> networkPacketsReceivedFlow() {
        return sNetworkPacketsReceived;
    }

    public static StateFlow<String> smartSourceStatusFlow() {
        return sSmartSourceStatus;
    }

    public static StateFlow<Boolean> glyphHardwareReadyFlow() {
        return sGlyphHardwareReady;
    }

    private void setRunning(boolean running) {
        boolean wasRunning = sIsRunning;
        sIsRunning = running;
        sIsRunningFlow.setValue(running);
        requestWidgetRefresh(this);
        if (running && !wasRunning) {
            mMainHandler.removeCallbacks(mIdlePulseRunnable);
            mMainHandler.post(mIdlePulseRunnable);
        }
    }
    public CaptureSource getCaptureSource() {
        return mCaptureSource;
    }

    public static volatile AudioCaptureService sInstance = null;

    private GlobalStatsRepository mGlobalStatsRepository;
    private long mUnsyncedTimeMs = 0;
    private long mUnsyncedActiveMs = 0;
    private long mUnsyncedIdleMs = 0;
    private long mUnsyncedGlyphMs = 0;
    private long mUnsyncedHapticMs = 0;
    private long mUnsyncedFlashlightMs = 0;
    private long mUnsyncedBeats = 0;
    private long mLastGlobalSyncMs = 0;

    // Session-wide counters (not reset until service stops)
    private long mSessionTimeMs = 0;
    private long mSessionActiveMs = 0;
    private long mSessionIdleMs = 0;
    private long mSessionGlyphMs = 0;
    private long mSessionHapticMs = 0;
    private long mSessionFlashlightMs = 0;

    public long getSessionTimeMs() { return mSessionTimeMs; }
    public long getSessionActiveMs() { return mSessionActiveMs; }
    public long getSessionIdleMs() { return mSessionIdleMs; }
    public long getSessionGlyphMs() { return mSessionGlyphMs; }
    public long getSessionHapticMs() { return mSessionHapticMs; }
    public long getSessionFlashlightMs() { return mSessionFlashlightMs; }

    public long getTotalVisualizedTimeMs() { return mUnsyncedTimeMs; }
    public long getTotalActiveTimeMs() { return mUnsyncedActiveMs; }
    public long getTotalIdleTimeMs() { return mUnsyncedIdleMs; }
    public long getTotalGlyphTimeMs() { return mUnsyncedGlyphMs; }
    public long getTotalHapticTimeMs() { return mUnsyncedHapticMs; }
    public long getTotalFlashlightTimeMs() { return mUnsyncedFlashlightMs; }

    private com.glyphix.app.util.AnalyticsHelper mAnalyticsHelper;
    private final IBinder mBinder = new LocalBinder();
    private final Object mCaptureLock = new Object();
    private final MediaProjection.Callback mProjectionCallback = new MediaProjection.Callback() {
        @Override
        public void onStop() {
            Log.d(TAG, "MediaProjection stopped externally");
            stopCapture();
            stopSelf();
        }
    };
    private final GlyphManager.Callback mGlyphCallback = new GlyphManager.Callback() {
        @Override
        public void onServiceConnected(ComponentName componentName) {
            if (mGM == null) return;
            Log.i(TAG, "Glyph service connected: " + componentName);
            mGlyphServiceConnected = true;
            mGlyphRegistered = registerGlyphManager();
            sGlyphHardwareReady.setValue(mGlyphRegistered);
            if (mGlyphRegistered && mMaxBrightness > 0) {
                openGlyphSessionLocked();
            }
        }
        @Override
        public void onServiceDisconnected(ComponentName componentName) {
            Log.w(TAG, "Glyph service disconnected");
            mGlyphServiceConnected = false;
            mGlyphRegistered = false;
            mSessionOpen = false;
            sGlyphHardwareReady.setValue(false);
        }
    };

    private final GlyphMatrixManager.Callback mGlyphMatrixCallback = new GlyphMatrixManager.Callback() {
        @Override
        public void onServiceConnected(ComponentName componentName) {
            if (mGMM == null) return;
            Log.i(TAG, "Glyph Matrix service connected: " + componentName);
            mMatrixServiceConnected = true;
            mMatrixRegistered = registerGlyphMatrixManager();
            sGlyphHardwareReady.setValue(mMatrixRegistered);
        }
        @Override
        public void onServiceDisconnected(ComponentName componentName) {
            Log.w(TAG, "Glyph Matrix service disconnected");
            mMatrixServiceConnected = false;
            mMatrixRegistered = false;
            sGlyphHardwareReady.setValue(false);
        }
    };

    private String resolveSdkDeviceString(int device) {
        String rawModel = Build.MODEL != null ? Build.MODEL.trim().toUpperCase(Locale.ROOT) : "";
        return switch (device) {
            case DeviceProfile.DEVICE_NP1 -> Glyph.DEVICE_20111;
            case DeviceProfile.DEVICE_NP2 -> "AIN065".equals(rawModel) ? Glyph.DEVICE_22111I : Glyph.DEVICE_22111;
            case DeviceProfile.DEVICE_NP2A -> "A142P".equals(rawModel) ? Glyph.DEVICE_23113 : Glyph.DEVICE_23111;
            case DeviceProfile.DEVICE_NP3A, DeviceProfile.DEVICE_NP3APRO -> Glyph.DEVICE_24111;
            case DeviceProfile.DEVICE_NP4A -> Glyph.DEVICE_25111;
            case DeviceProfile.DEVICE_NP4APRO -> Glyph.DEVICE_25111p;
            case DeviceProfile.DEVICE_NP3 -> Glyph.DEVICE_23112;
            case DeviceProfile.DEVICE_NP4B -> "26111";
            default -> Glyph.DEVICE_24111;
        };
    }

    private boolean registerGlyphManager() {
        if (DeviceProfile.isActualDevicePreviewOnlyLite()) return false;
        if (mGM == null || !mGlyphServiceConnected || mSelectedDevice == DeviceProfile.DEVICE_UNKNOWN) return false;
        String deviceStr = resolveSdkDeviceString(mSelectedDevice);
        boolean authorized = false;
        try {
            authorized = mGM.register(deviceStr);
            Log.i(TAG, "GlyphManager.register(" + deviceStr + ") -> " + authorized + " (Build.MODEL=" + Build.MODEL + ")");
            if (!authorized) {
                // Fallback to 0-arg register() which passes Build.MODEL directly to Nothing's IGlyphService
                authorized = mGM.register();
                Log.i(TAG, "GlyphManager.register() fallback -> " + authorized);
            }
            if (authorized) {
                try {
                    com.nothing.ketchum.GlyphFrame.Builder builder = mGM.getGlyphFrameBuilder();
                    if (builder != null) {
                        int[] probe = builder.build().getChannel();
                        if (probe != null && probe.length > 0) {
                            mGlyphHardwareChannelCount = probe.length;
                            Log.i(TAG, "Nothing SDK hardware channel count = " + mGlyphHardwareChannelCount);
                        }
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable error) {
            Log.e(TAG, "Glyph registration unavailable on this device", error);
        }
        return authorized;
    }

    private boolean registerGlyphMatrixManager() {
        if (DeviceProfile.isActualDevicePreviewOnlyLite()) return false;
        if (mGMM == null || !mMatrixServiceConnected || mSelectedDevice == DeviceProfile.DEVICE_UNKNOWN) return false;
        try {
            if (mSelectedDevice == DeviceProfile.DEVICE_NP3) {
                mGMM.register(Glyph.DEVICE_23112);
                return true;
            } else if (mSelectedDevice == DeviceProfile.DEVICE_NP4APRO) {
                mGMM.register(Glyph.DEVICE_25111p);
                return true;
            }
        } catch (Throwable error) {
            Log.e(TAG, "Glyph Matrix registration failed", error);
        }
        return false;
    }

    private HandlerThread mWorkerThread;
    private Handler mWorkerHandler;
    private AudioManager mAudioManager;

    private GlyphManager mGM;
    private GlyphMatrixManager mGMM;
    private final Object mGlyphLock = new Object();
    private volatile boolean mGlyphServiceConnected = false;
    private volatile boolean mGlyphRegistered = false;
    private volatile boolean mMatrixServiceConnected = false;
    private volatile boolean mMatrixRegistered = false;
    private volatile int mGlyphHardwareChannelCount = 0;
    private volatile boolean mSessionOpen = false;
    private volatile long mLastGlyphErrorLogMs = 0L;
    private Boolean mLastSmartDbPlayback = null;

    private MediaProjection mProjection;
    private AudioRecord mAudioRecord;
    private Visualizer mVisualizer;
    private final ArrayDeque<PendingFrame> mVisualizerPendingFrames = new ArrayDeque<>();
    private ExecutorService mCaptureExecutor;
    private volatile boolean mCapturing = false;

    private volatile AudioProcessor.VisualizerConfig mVisualizerConfig;
    private String mPresetKey = DEFAULT_PRESET_KEY;
    private List<String> mAvailablePresetKeys = Collections.emptyList();
    private int mSelectedDevice = DeviceProfile.DEVICE_UNKNOWN;
    private volatile int mLatencyCompensationMs = 0;
    private final AtomicInteger mPresetConfigVersion = new AtomicInteger(0);
    private final BeatDetector mStatsBeatDetector = new BeatDetector();
    private volatile float mGamma = DEFAULT_GAMMA;
    private volatile int mMaxBrightness = 4095;

    private boolean mIdleBreathingEnabled = false;
    private boolean mDisableGlyphsWhenSilent = false;

    private boolean mOverlayEnabled = false;
    private boolean mEdgeVisualizerEnabled = false;
    private boolean mLensVisualizerEnabled = false;
    public volatile float mLensVisualizerRadius = 40f;
    public volatile float mLensVisualizerX = 0.5f;
    public volatile float mLensVisualizerY = 0.05f;
    public volatile float mLensVisualizerBarWidth = 3f;
    public volatile float mLensVisualizerMaxHeight = 20f;
    public volatile int mLensVisualizerBarCount = 24;
    public volatile float mLensVisualizerSensitivity = 1.0f;

    public void setLensVisualizerEnabled(boolean enabled) {
        mLensVisualizerEnabled = enabled;
        updateOverlayVisibility();
    }
    public void setLensVisualizerRadius(float radius) { mLensVisualizerRadius = radius; if (mLensVisualizerView != null) mLensVisualizerView.setRadius(radius * 4); }
    public void setLensVisualizerX(float x) { mLensVisualizerX = x; if (mLensVisualizerView != null) mLensVisualizerView.setXPosition(x); }
    public void setLensVisualizerY(float y) { mLensVisualizerY = y; if (mLensVisualizerView != null) mLensVisualizerView.setYPosition(y); }
    public void setLensVisualizerBarWidth(float width) { mLensVisualizerBarWidth = width; if (mLensVisualizerView != null) mLensVisualizerView.setBarWidth(width * 4); }
    public void setLensVisualizerMaxHeight(float height) { mLensVisualizerMaxHeight = height; if (mLensVisualizerView != null) mLensVisualizerView.setMaxHeight(height * 4); }
    public void setLensVisualizerBarCount(int count) { mLensVisualizerBarCount = count; if (mLensVisualizerView != null) mLensVisualizerView.setBarCount(count); }
    public void setLensVisualizerSensitivity(float sensitivity) { mLensVisualizerSensitivity = sensitivity; if (mLensVisualizerView != null) mLensVisualizerView.setSensitivity(sensitivity); }
    
    private volatile int mOverlayOpacity = com.glyphix.app.util.OverlayAppearance.DEFAULT_OPACITY;
    private int mOverlayWidth = 120;
    private int mOverlayHeight = 12;
    private int mOverlayHeightBottom = 12;
    private int mOverlayYOffset = 2;
    private float mOverlaySensitivity = 1.0f;
    private float mOverlaySensitivityBottom = 1.0f;
    private boolean mOverlayTopEnabled = true;
    private boolean mOverlayBottomEnabled = false;
    private int mOverlayColor = android.graphics.Color.WHITE;

    private int mEdgeThickness = 12;
    private float mEdgeSensitivity = 1.0f;
    private int mEdgeBarCountHoriz = 20;
    private int mEdgeBarCountVert = 40;
    private float mEdgeCornerRadius = 2f;
    private boolean mEdgeTopEnabled = true;
    private boolean mEdgeBottomEnabled = true;
    private EdgeVisualizerView mEdgeVisualizerView;

    private WindowManager mWindowManager;
    private VisualizerOverlayView mOverlayView;
    private LensVisualizerView mLensVisualizerView;

    private volatile boolean mHapticEnabled = false;
    private volatile HapticMode mHapticMode = HapticMode.BASS_TO_AMPLITUDE;
    private volatile float mHapticMinHz = 60;
    private volatile float mHapticMaxHz = 250;
    private volatile AudioProcessor.FrequencyRange mHapticRange;

    private volatile float mHapticAudioGain = 1.0f;
    private volatile float mHapticBeatSensitivity = 1.0f;
    private volatile float mHapticBeatGamma = 8.0f;

    private volatile boolean mFlashlightEnabled = false;
    private final Object mTorchOutputLock = new Object();
    private final TorchFrameWatchdog mTorchWatchdog = new TorchFrameWatchdog();
    private final ScheduledExecutorService mTorchWatchdogExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "Glyphix-Torch-Watchdog");
        thread.setDaemon(true);
        return thread;
    });
    private ScheduledFuture<?> mTorchWatchdogTask;
    private volatile TorchMode mFlashlightMode = TorchMode.AMPLITUDE;
    private volatile float mFlashlightMinHz = 60;
    private volatile float mFlashlightMaxHz = 250;
    private volatile AudioProcessor.FrequencyRange mFlashlightRange;
    private volatile float mFlashlightThreshold = 0.15f;
    private volatile float mFlashlightBeatSensitivity = 1.0f;
    private volatile float mFlashlightSpeedMs = 90f;
    private volatile int mFlashlightIntensityLevels = 1;

    private ContinuousHapticEngine mContinuousHapticEngine;
    private BeatDetectionHapticEngine mBeatDetectionEngine;
    private FlashlightEngine mFlashlightEngine;

    private AudioProcessor mAudioProcessor;
    private GlyphRenderer mGlyphRenderer;
    private long mLastSendMs = 0L;
    private long mCaptureStartTimeMs = 0L;
    private volatile float[] mLatestMagnitudes = new float[512];
    private volatile int[] mLatestRawFFT = new int[512];
    private volatile int[] mLatestDecayedFFT = new int[512];
    private volatile float mLatestHapticPeak = 0f;
    private volatile float mLatestUiPeak = 0f;
    private volatile float mLatestFlashlightPeak = 0f;
    private final Object mFftLock = new Object();

    public float[] getLatestMagnitudes() {
        synchronized (mFftLock) { return mLatestMagnitudes; }
    }

    public int[] getLatestRawFFT() {
        synchronized (mFftLock) { return mLatestRawFFT; }
    }

    public int[] getLatestDecayedFFT() {
        synchronized (mFftLock) { return mLatestDecayedFFT; }
    }

    private float[] mCurrentLightState = new float[0];
    public float[] getCurrentLightState() {
        return mCurrentLightState;
    }

    public boolean isVisualizerRunning() {
        return sIsRunning;
    }

    public float getLatestHapticPeak() {
        return mLatestHapticPeak;
    }

    public float getLatestUiPeak() {
        return mLatestUiPeak;
    }

    public float getLatestFlashlightPeak() {
        return mLatestFlashlightPeak;
    }

    public long getCaptureDurationMs() {
        if (!sIsRunning || mCaptureStartTimeMs == 0) return 0;
        return SystemClock.elapsedRealtime() - mCaptureStartTimeMs;
    }
    private long mLastAudioActivityMs = 0L;
    private long mLastNotifUpdateMs = 0L;
    private final Handler mMainHandler = new Handler(android.os.Looper.getMainLooper());
    private final Runnable mIdlePulseRunnable = new Runnable() {
        @Override
        public void run() {
            if (sIsRunning) {
                long now = SystemClock.elapsedRealtime();
                
                // Track time deltas
                long delta = 16; // Approx pulse interval
                mUnsyncedTimeMs += delta;
                mSessionTimeMs += delta;
                
                boolean hasActivity = false;
                float gain = mGlyphRenderer != null ? mGlyphRenderer.getSpectrumGain() : 1.0f;
                synchronized (mFftLock) {
                    for (float mag : mLatestMagnitudes) {
                        if (mag * gain > 0.001f) {
                            hasActivity = true;
                            break;
                        }
                    }
                }
                
                if (hasActivity) {
                    mUnsyncedActiveMs += delta;
                    mSessionActiveMs += delta;
                    if (mHapticEnabled) { mUnsyncedHapticMs += delta; mSessionHapticMs += delta; }
                    if (mFlashlightEnabled) { mUnsyncedFlashlightMs += delta; mSessionFlashlightMs += delta; }
                    if (mMaxBrightness > 0) { mUnsyncedGlyphMs += delta; mSessionGlyphMs += delta; }

                    // Beat detection for stats (20Hz - 200Hz range)
                    synchronized (mFftLock) {
                        if (mStatsBeatDetector.detect(mLatestMagnitudes, 0, 155)) {
                            mUnsyncedBeats++;
                        }
                    }
                } else {
                    mUnsyncedIdleMs += delta;
                    mSessionIdleMs += delta;
                }

                // Sync to global stats every 3 minutes
                if (now - mLastGlobalSyncMs > 180000) {
                    syncStatsToGlobal();
                    mLastGlobalSyncMs = now;
                }

                if (now - mLastNotifUpdateMs >= 1000) { refreshNotification(); mLastNotifUpdateMs = now; }
                
                if (mCaptureSource == CaptureSource.SMART && mSmartSource != null && mVisualizerConfig != null) {
                    mSmartSource.tick(mVisualizerConfig, mSelectedDevice);
                    boolean isDbPlayback = mSmartSource.isDatabasePlayback();
                    boolean hasLiveAudio = (mVisualizer != null) || mSmartSource.isBuiltInTrackPlaying();
                    sSmartSourceStatus.setValue(mSmartSource.statusDescription(hasLiveAudio));
                    if (mVisualizer == null && !isDbPlayback && !mSmartSource.isBuiltInTrackPlaying()
                            && now - mLastSmartSetupMs > 5000
                            && ActivityCompat.checkSelfPermission(AudioCaptureService.this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        mLastSmartSetupMs = now;
                        final int generation = mMusicGeneration.get();
                        mWorkerHandler.post(() -> {
                            if (mCapturing && mCaptureSource == CaptureSource.SMART && generation == mMusicGeneration.get())
                                setupVisualizerCapture(generation);
                        });
                    }
                    // Only toggle Visualizer enabled state on actual mode transitions (never 60x/sec on UI thread!)
                    if (mVisualizer != null && (mLastSmartDbPlayback == null || mLastSmartDbPlayback != isDbPlayback)) {
                        mLastSmartDbPlayback = isDbPlayback;
                        final boolean shouldEnableViz = !isDbPlayback;
                        if (mWorkerHandler != null) {
                            mWorkerHandler.post(() -> {
                                Visualizer viz = mVisualizer;
                                if (viz != null) {
                                    try { viz.setEnabled(shouldEnableViz); } catch (RuntimeException ignored) {}
                                }
                            });
                        }
                    }
                }
                // Unconditionally dispatch due frames for ALL capture sources
                synchronized (mVisualizerPendingFrames) { 
                    dispatchDueFrames(mVisualizerPendingFrames); 
                }
                
                if (mCaptureSource == CaptureSource.VIZUALIZER || mCaptureSource == CaptureSource.SMART || mCaptureSource == CaptureSource.NETWORK || mCaptureSource == CaptureSource.SPOTIFY || mCaptureSource == CaptureSource.SIMPMUSIC) {
                    // Only send a silent frame if we haven't sent anything for a while (e.g. 150ms)
                    // This avoids flicker when Visualizer callbacks are slower than 60fps (e.g. 20Hz / 50ms)
                    if (now - mLastSendMs >= 150 && mVisualizerConfig != null) processFrame(new float[0], 0f, mVisualizerConfig, mPresetConfigVersion.get());
                } else if (mIdleBreathingEnabled && mSessionOpen && mVisualizerConfig != null) {
                    if (now - mLastAudioActivityMs > 100) processFrame(new float[0], 0f, mVisualizerConfig, mPresetConfigVersion.get());
                }
                mMainHandler.postDelayed(this, 16);
            }
        }
    };

    private final AudioDeviceCallback mAudioDeviceCallback = new AudioDeviceCallback() {
        @Override
        public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) { refreshLatencyForCurrentAudioRoute(); }
        @Override
        public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) { refreshLatencyForCurrentAudioRoute(); }
    };

    private void applyEffectiveMaxBrightness() { if (mGlyphRenderer != null) mGlyphRenderer.setMaxBrightness(mMaxBrightness); }

    private static final class PendingFrame {
        final float[] uniqueMagnitudes;
        final int[] rawFFT;
        final int[] decayedFFT;
        final float hapticPeak;
        final float uiPeak;
        final float flashlightPeak;
        final AudioProcessor.VisualizerConfig config;
        final int configVersion;
        final int captureGeneration;
        final long dueAtMs;

        PendingFrame(float[] uniqueMagnitudes, int[] rawFFT, int[] decayedFFT, float hapticPeak, float uiPeak, float flashlightPeak, AudioProcessor.VisualizerConfig config, int configVersion, int captureGeneration, long dueAtMs) {
            this.uniqueMagnitudes = uniqueMagnitudes;
            this.rawFFT = rawFFT;
            this.decayedFFT = decayedFFT;
            this.hapticPeak = hapticPeak;
            this.uiPeak = uiPeak;
            this.flashlightPeak = flashlightPeak;
            this.config = config;
            this.configVersion = configVersion;
            this.captureGeneration = captureGeneration;
            this.dueAtMs = dueAtMs;
        }
    }

    public static final class PresetInfo {
        public final String key;
        public final String description;
        public PresetInfo(String key, String description) { this.key = key; this.description = description; }
    }

    public class LocalBinder extends Binder { public AudioCaptureService getService() { return AudioCaptureService.this; } }

    private AudioDeviceManager mAudioDeviceManager;

    private boolean termsRuntimeInitialized;

    @Override
    public void onCreate() {
        super.onCreate();
        if (!com.glyphix.app.logic.terms.TermsStore.hasAccepted(this)) {
            stopSelf();
            return;
        }
        termsRuntimeInitialized = true;
        sInstance = this;
        mSmartSource = new com.glyphix.app.logic.smartcapture.SmartSourceSession(this, magnitudes -> {
            if (!mCapturing || mCaptureSource != CaptureSource.SMART) return kotlin.Unit.INSTANCE;
            mRenderingSmartFrame = true;
            try { processFrame(magnitudes, 0f, mVisualizerConfig, mPresetConfigVersion.get()); }
            finally { mRenderingSmartFrame = false; }
            return kotlin.Unit.INSTANCE;
        });
        mGlobalStatsRepository = new GlobalStatsRepository();
        mLastGlobalSyncMs = SystemClock.elapsedRealtime();
        mAnalyticsHelper = new com.glyphix.app.util.AnalyticsHelper(this);
        mWorkerThread = new HandlerThread("GlyphVizWorker", Process.THREAD_PRIORITY_BACKGROUND);
        mWorkerThread.start();
        mWorkerHandler = new Handler(mWorkerThread.getLooper());
        mAudioManager = getSystemService(AudioManager.class);
        if (mAudioManager != null) mAudioManager.registerAudioDeviceCallback(mAudioDeviceCallback, mWorkerHandler);
        mContinuousHapticEngine = new ContinuousHapticEngine(this);
        mBeatDetectionEngine = new BeatDetectionHapticEngine(this);
        mFlashlightEngine = new FlashlightEngine(this);
        mAudioProcessor = new AudioProcessor();
        mAudioDeviceManager = new AudioDeviceManager(this, this::refreshLatencyForCurrentAudioRoute);
        mSelectedDevice = DeviceProfile.detectDevice();
        // Unknown hardware remains unknown; haptics and flashlight still work.
        mLatencyCompensationMs = com.glyphix.app.logic.safety.CaptureFramePolicy.latency(loadLatencyCompensationMs(this, mSelectedDevice));
        mGamma = loadGamma(this);
        SharedPreferences appPrefs = getSharedPreferences(APP_PREFS_NAME, MODE_PRIVATE);
        mMaxBrightness = clampGlyphBrightness(appPrefs.getInt("max_brightness", MAX_GLYPH_BRIGHTNESS));
        mIdleBreathingEnabled = appPrefs.getBoolean("idle_breathing_enabled", false);
        mDisableGlyphsWhenSilent = appPrefs.getBoolean("disable_glyphs_when_silent", false);
        mOverlayEnabled = appPrefs.getBoolean("overlay_enabled", false);
        mOverlayWidth = appPrefs.getInt("overlay_width", 120);
        mOverlayOpacity = com.glyphix.app.util.OverlayAppearance.percent(appPrefs.getInt("overlay_opacity_percent", com.glyphix.app.util.OverlayAppearance.DEFAULT_OPACITY));
        mOverlayHeight = appPrefs.getInt("overlay_height", 12);
        mOverlayYOffset = appPrefs.getInt("overlay_y_offset", 2);
        mOverlaySensitivity = appPrefs.getFloat("overlay_sensitivity", 1.0f);

        AudioProcessor.ReadMethod readMethod = com.glyphix.app.util.PreferenceValues.enumOrDefault(AudioProcessor.ReadMethod.class, appPrefs.getString("fft_read_method", null), AudioProcessor.ReadMethod.MAX);
        mAudioProcessor.setReadMethod(readMethod);

        mGlyphRenderer = new GlyphRenderer(mGamma, mIdleBreathingEnabled, mSelectedDevice);
        mGlyphRenderer.setMaxBrightness(mMaxBrightness);
        mGlyphRenderer.setSpectrumGain(appPrefs.getFloat("spectrum_gain", 4.0f));
        mHapticEnabled = hasHapticMotor(this) && appPrefs.getBoolean("haptic_motor_enabled", false);
        mFlashlightEnabled = hasFlashlight(this) && TorchSessionConsent.isAllowed();
        if (!mFlashlightEnabled) TorchSessionConsent.revoke();
        mPcStreamEnabled = false;
        setPcStreamTargetIp(appPrefs.getString("pc_stream_target_ip", ""));
        refreshLatencyForCurrentAudioRoute();

        boolean autoPresetEnabled = appPrefs.getBoolean("auto_preset_enabled", false);
        AutoPresetEngine.getInstance().setEnabled(autoPresetEnabled);
        AutoPresetEngine.getInstance().addOnPresetAutoSelectedListener(key -> {
            Log.d(TAG, "AutoPreset selected by engine: " + key + ", applying to service");
            mMainHandler.post(() -> setSelectedPreset(key));
        });

        // Offload heavy file I/O and JSON parsing to background thread to prevent ANR on startup
        mWorkerHandler.post(() -> {
            try {
                refreshPresetCatalog();
                if (!mAvailablePresetKeys.isEmpty()) {
                    mPresetKey = chooseDefaultPresetKey(phoneModelForDevice(mSelectedDevice), mAvailablePresetKeys);
                    mVisualizerConfig = loadVisualizerConfig(mPresetKey, SAMPLE_RATE);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error loading preset catalog on startup", e);
            }
        });

        resetVisualizerState();
        if (mSelectedDevice != DeviceProfile.DEVICE_UNKNOWN && Build.VERSION.SDK_INT >= 31) ensureGlyphManagerInitialized();
        mMainHandler.post(mIdlePulseRunnable);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return termsRuntimeInitialized && com.glyphix.app.logic.terms.TermsStore.hasAccepted(this) ? mBinder : null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!termsRuntimeInitialized || !com.glyphix.app.logic.terms.TermsStore.hasAccepted(this)) {
            if (termsRuntimeInitialized) stopCapture();
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, buildNotification(), 0);
            } else {
                startForeground(NOTIF_ID, buildNotification());
            }
        } catch (RuntimeException error) {
            // A failed foreground promotion must not leave a running capture or sticky restart.
            Log.w(TAG, "Capture foreground service could not start", error);
            stopCapture();
            stopSelf(startId);
            showToast("Could not start the audio service. Check permissions and try again.");
            return START_NOT_STICKY;
        }

        if (intent != null) {
            String action = intent.getAction();
            if (ACTION_STOP.equals(action)) { stopCapture(); stopSelf(); return START_NOT_STICKY; }
            else if (ACTION_START.equals(action)) startVisualizer();
            else if (ACTION_SET_SOURCE.equals(action)) {
                String sourceName = intent.getStringExtra(EXTRA_SOURCE);
                if (sourceName != null) {
                    try {
                        CaptureSource source = CaptureSource.valueOf(sourceName);
                        mCaptureSource = source;
                        getSharedPreferences(APP_PREFS_NAME, MODE_PRIVATE).edit().putString("capture_source", source.name()).apply();
                        if (sIsRunning) restartCapture();
                    } catch (Exception ignored) {}
                }
            }
            else if (ACTION_TOGGLE_HAPTICS.equals(action)) {
                setHapticMotorEnabled(!mHapticEnabled);
                getSharedPreferences(APP_PREFS_NAME, MODE_PRIVATE).edit().putBoolean("haptic_motor_enabled", mHapticEnabled).apply();
                HapticsTileService.requestRefresh(this);
            }
            else if (ACTION_TOGGLE_TORCH.equals(action)) {
                // Legacy notification/widget action may stop, but cannot bypass consent.
                setFlashlightEnabled(false);
            }
            else if (ACTION_TOGGLE_GLYPHS.equals(action)) {
                if (mMaxBrightness > 0) setMaxBrightness(0);
                else setMaxBrightness(getSharedPreferences(APP_PREFS_NAME, MODE_PRIVATE).getInt("max_brightness", MAX_GLYPH_BRIGHTNESS));
            }
            else if (ACTION_NEXT_PRESET.equals(action)) {
                if (!mAvailablePresetKeys.isEmpty()) {
                    int idx = (mAvailablePresetKeys.indexOf(mPresetKey) + 1) % mAvailablePresetKeys.size();
                    setPreset(mAvailablePresetKeys.get(idx));
                }
            }
            else if (ACTION_PREV_PRESET.equals(action)) {
                if (!mAvailablePresetKeys.isEmpty()) {
                    int idx = (mAvailablePresetKeys.indexOf(mPresetKey) - 1 + mAvailablePresetKeys.size()) % mAvailablePresetKeys.size();
                    setPreset(mAvailablePresetKeys.get(idx));
                }
            }
        }
        if (intent != null && intent.hasExtra(EXTRA_RESULT_CODE) && intent.hasExtra(EXTRA_DATA)) {
            int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
            Intent data = intent.getParcelableExtra(EXTRA_DATA);
            if (data != null) startCapture(resultCode, data);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (!termsRuntimeInitialized) {
            mTorchWatchdogExecutor.shutdownNow();
            super.onDestroy();
            return;
        }
        sInstance = null; stopCapture(); clearGlyphSession();
        mTorchWatchdogExecutor.shutdownNow();
        if (mGM != null) mGM.unInit(); if (mGMM != null) mGMM.unInit();
        if (mAudioManager != null) mAudioManager.unregisterAudioDeviceCallback(mAudioDeviceCallback);
        if (mWorkerThread != null) mWorkerThread.quitSafely();
        if (mSmartSource != null) mSmartSource.close();
        super.onDestroy();
    }

    public static boolean isRunning() { return sIsRunning; }
    public void startVisualizer() {
        if (mCaptureSource == CaptureSource.SIMPMUSIC) startCaptureInternal(CaptureSource.SIMPMUSIC, 0, null);
        else if (mCaptureSource == CaptureSource.SMART) startCaptureInternal(CaptureSource.SMART, 0, null);
        else if (mCaptureSource == CaptureSource.MIC) startMicCapture();
        else if (mCaptureSource == CaptureSource.VIZUALIZER) startVizualizerCapture();
        else if (mCaptureSource == CaptureSource.SPOTIFY) startSpotifyCapture();
        else if (mCaptureSource == CaptureSource.NETWORK) startNetworkCapture();
    }
    public void stopVisualizer() { stopCapture(); }

    public void setCaptureSource(CaptureSource source) {
        if (mCaptureSource != source) { mCaptureSource = source; if (sIsRunning) restartCapture(); requestWidgetRefresh(); }
    }

    private void restartCapture() {
        if (mWorkerHandler != null) mWorkerHandler.post(() -> {
            stopCapture();
            if (mCaptureSource == CaptureSource.SIMPMUSIC) startCaptureInternal(CaptureSource.SIMPMUSIC, 0, null);
        else if (mCaptureSource == CaptureSource.SMART) startCaptureInternal(CaptureSource.SMART, 0, null);
            else if (mCaptureSource == CaptureSource.MIC) startMicCapture();
            else if (mCaptureSource == CaptureSource.VIZUALIZER) startVizualizerCapture();
            else if (mCaptureSource == CaptureSource.SPOTIFY) startSpotifyCapture();
            else if (mCaptureSource == CaptureSource.NETWORK) startNetworkCapture();
        });
    }

    public void setDevice(int device) {
        if (mSelectedDevice != device) {
            mSelectedDevice = device;
            mGlyphHardwareChannelCount = 0;
            if (mGlyphRenderer != null) mGlyphRenderer.setDeviceType(device);
            if (device != DeviceProfile.DEVICE_UNKNOWN && Build.VERSION.SDK_INT >= 31) {
                ensureGlyphManagerInitialized();
                if (mGlyphServiceConnected) {
                    mGlyphRegistered = registerGlyphManager();
                    sGlyphHardwareReady.setValue(mGlyphRegistered);
                    if (mGlyphRegistered && mMaxBrightness > 0) openGlyphSessionLocked();
                }
                if (mMatrixServiceConnected) {
                    mMatrixRegistered = registerGlyphMatrixManager();
                    sGlyphHardwareReady.setValue(mMatrixRegistered);
                }
            }
            setLatencyCompensationMs(loadLatencyCompensationMs(this, device));
            reloadConfig();
            if (sIsRunning) restartCapture();
        }
    }

    private void ensureGlyphManagerInitialized() {
        if (DeviceProfile.isActualDevicePreviewOnlyLite()) return;
        if (mGM == null && mSelectedDevice != DeviceProfile.DEVICE_UNKNOWN
                && DeviceProfile.getMatrixWidth(mSelectedDevice) == 0
                && Build.VERSION.SDK_INT >= 31) {
            try {
                mGM = GlyphManager.getInstance(getApplicationContext());
                if (mGM != null) {
                    mGM.init(mGlyphCallback);
                    Log.i(TAG, "GlyphManager.init() requested for device=" + DeviceProfile.deviceName(mSelectedDevice));
                }
            } catch (Throwable e) { Log.e(TAG, "Failed to initialize GlyphManager", e); }
        }
        if (mGMM == null && DeviceProfile.getMatrixWidth(mSelectedDevice) > 0 && Build.VERSION.SDK_INT >= 31) {
            try {
                mGMM = GlyphMatrixManager.getInstance(getApplicationContext());
                if (mGMM != null) {
                    mGMM.init(mGlyphMatrixCallback);
                    Log.i(TAG, "GlyphMatrixManager.init() requested for device=" + DeviceProfile.deviceName(mSelectedDevice));
                }
            } catch (Throwable e) { Log.e(TAG, "Failed to initialize GlyphMatrixManager", e); }
        }
    }

    /** Plays a short 1.2s wave sweep across every LED on the back of the phone and preview. */
    public void runGlyphTestSweep() {
        if (mWorkerHandler == null) return;
        mWorkerHandler.post(() -> {
            int count = resolveHardwareChannelCount();
            if (count <= 0) count = 36;
            ensureGlyphManagerInitialized();
            ensureGlyphSession();
            int steps = 40;
            float[] preview = new float[count];
            int[] hw = new int[count];
            int maxBr = Math.max(1200, Math.min(4095, mMaxBrightness > 0 ? mMaxBrightness : 4095));
            for (int step = 0; step <= steps; step++) {
                float head = (float) step / (float) steps;
                for (int i = 0; i < count; i++) {
                    float pos = count > 1 ? (float) i / (float) (count - 1) : 0.5f;
                    float dist = Math.abs(pos - head);
                    float val = (float) Math.exp(-dist * dist * 28.0);
                    preview[i] = val;
                    hw[i] = Math.max(0, Math.min(4095, (int) (val * maxBr)));
                }
                mCurrentLightState = preview.clone();
                pushGlyphFrameToHardware(hw);
                SystemClock.sleep(28);
            }
            Arrays.fill(preview, 0f);
            mCurrentLightState = preview;
            if (!mCapturing) {
                turnOffGlyphs();
            }
        });
    }

    public void setLatencyMs(int latencyMs) { setLatencyCompensationMs(latencyMs); }

    public void setReadMethod(AudioProcessor.ReadMethod method) { if (mAudioProcessor != null) mAudioProcessor.setReadMethod(method); }

    public void setLatencyCompensationMs(int latencyMs) {
        latencyMs = com.glyphix.app.logic.safety.CaptureFramePolicy.latency(latencyMs);
        if (mLatencyCompensationMs != latencyMs) {
            mLatencyCompensationMs = latencyMs;
            mPresetConfigVersion.incrementAndGet();
        }
    }

    public void setGamma(float gamma) {
        mGamma = gamma;
        if (mGlyphRenderer != null) mGlyphRenderer.setGamma(gamma);
    }

    public void setSpectrumGain(float gain) {
        if (mGlyphRenderer != null) mGlyphRenderer.setSpectrumGain(gain);
    }

    public void setSelectedPreset(String presetKey) { applyPresetSelection(presetKey); }

    public void setHapticMotorEnabled(boolean enabled) { mHapticEnabled = hasHapticMotor(this) && enabled; }

    public void setHapticMode(HapticMode mode) { mHapticMode = mode; }

    public void setMaxBrightness(int brightness) {
        int clamped = clampGlyphBrightness(brightness);
        final int targetBrightness = clamped;
        final boolean reopeningAfterEnable = mMaxBrightness <= 0 && targetBrightness > 0;
        mMaxBrightness = clamped;
        if (mWorkerHandler == null) return;
        mWorkerHandler.post(() -> {
            applyEffectiveMaxBrightness();
            if (targetBrightness <= 0) { clearGlyphSession(); return; }
            if (reopeningAfterEnable) { clearGlyphSession(); ensureGlyphSession(); mLastSendMs = 0; } else ensureGlyphSession();
        });
        requestWidgetRefresh();
    }

    public void setIdleBreathingEnabled(boolean enabled) {
        mIdleBreathingEnabled = enabled;
        if (mGlyphRenderer != null) mGlyphRenderer.setIdleBreathingEnabled(enabled);
    }

    public void setIdlePattern(String pattern) {
        if (mGlyphRenderer != null) mGlyphRenderer.setIdlePattern(pattern);
    }

    public void setStrobeEnabled(boolean enabled) {
        // Keep this compatibility endpoint fail-closed, even for an old persisted caller.
        if (mGlyphRenderer != null) mGlyphRenderer.setStrobeEnabled(false);
    }

    public void setDisableGlyphsWhenSilent(boolean enabled) {
        mDisableGlyphsWhenSilent = enabled;
        if (!enabled && !mSessionOpen && mGM != null) mWorkerHandler.post(this::ensureGlyphSession);
    }

    public void setOverlayEnabled(boolean enabled) {
        mOverlayEnabled = enabled;
        if (mWorkerHandler != null) mWorkerHandler.post(this::updateOverlayVisibility);
    }

    public void setOverlayTopEnabled(boolean enabled) {
        mOverlayTopEnabled = enabled;
        if (mWorkerHandler != null) mWorkerHandler.post(this::updateOverlayVisibility);
    }

    public void setOverlayBottomEnabled(boolean enabled) {
        mOverlayBottomEnabled = enabled;
        if (mWorkerHandler != null) mWorkerHandler.post(this::updateOverlayVisibility);
    }

    public void setOverlayOpacity(int percent) {
        mOverlayOpacity = com.glyphix.app.util.OverlayAppearance.percent(percent);
        mMainHandler.post(() -> { if (mOverlayView != null) mOverlayView.setOpacity(mOverlayOpacity); });
    }

    public void setOverlayWidth(int width) {
        mOverlayWidth = width;
        if (mWorkerHandler != null) mWorkerHandler.post(this::updateOverlayVisibility);
    }

    public void setOverlayHeight(int height) {
        mOverlayHeight = height;
        if (mWorkerHandler != null) mWorkerHandler.post(this::updateOverlayVisibility);
    }

    public void setOverlayHeightBottom(int height) {
        mOverlayHeightBottom = height;
        if (mWorkerHandler != null) mWorkerHandler.post(this::updateOverlayVisibility);
    }

    public void setOverlayYOffset(int offset) {
        mOverlayYOffset = offset;
        if (mWorkerHandler != null) mWorkerHandler.post(this::updateOverlayVisibility);
    }

    public void setOverlaySensitivity(float sensitivity) {
        mOverlaySensitivity = sensitivity;
        if (mOverlayView != null) mMainHandler.post(() -> mOverlayView.setTopSensitivity(sensitivity));
    }

    public void setOverlaySensitivityBottom(float sensitivity) {
        mOverlaySensitivityBottom = sensitivity;
        if (mOverlayView != null) mMainHandler.post(() -> mOverlayView.setBottomSensitivity(sensitivity));
    }

    public void setEdgeVisualizerEnabled(boolean enabled) {
        mEdgeVisualizerEnabled = enabled;
        if (mWorkerHandler != null) mWorkerHandler.post(this::updateOverlayVisibility);
    }

    public void setEdgeThickness(int thickness) {
        mEdgeThickness = thickness;
        if (mEdgeVisualizerView != null) mMainHandler.post(() -> mEdgeVisualizerView.setThickness(thickness));
    }

    public void setEdgeSensitivity(float sensitivity) {
        mEdgeSensitivity = sensitivity;
        if (mEdgeVisualizerView != null) mMainHandler.post(() -> mEdgeVisualizerView.setSensitivity(sensitivity));
    }

    public void setEdgeBarCounts(int horiz, int vert) {
        mEdgeBarCountHoriz = horiz;
        mEdgeBarCountVert = vert;
        if (mEdgeVisualizerView != null) mMainHandler.post(() -> mEdgeVisualizerView.setBarCounts(horiz, vert));
    }

    public void setEdgeCornerRadius(float radius) {
        mEdgeCornerRadius = radius;
        if (mEdgeVisualizerView != null) mMainHandler.post(() -> mEdgeVisualizerView.setScreenRadius(radius * 4));
    }

    public void setEdgeTopEnabled(boolean enabled) {
        mEdgeTopEnabled = enabled;
        if (mEdgeVisualizerView != null) mMainHandler.post(() -> mEdgeVisualizerView.setTopEnabled(enabled));
    }

    public void setEdgeBottomEnabled(boolean enabled) {
        mEdgeBottomEnabled = enabled;
        if (mEdgeVisualizerView != null) mMainHandler.post(() -> mEdgeVisualizerView.setBottomEnabled(enabled));
    }

    public void reloadConfig() {
        if (mWorkerHandler != null) {
            mWorkerHandler.post(() -> {
                try {
                    refreshPresetCatalog();
                    mVisualizerConfig = loadVisualizerConfig(mPresetKey, mCurrentSampleRate);
                    mPresetConfigVersion.incrementAndGet();
                    resetVisualizerState();
                } catch (Exception e) { Log.e(TAG, "Failed to reload config", e); }
            });
        }
    }

    public static List<PresetInfo> loadPresetInfos(Context context, int device) {
        try {
            JSONObject root = loadZonesConfigRoot(context);
            String phoneModel = phoneModelForDevice(device);
            List<String> keys = getPresetKeysForPhoneModel(root, phoneModel);
            if (keys.isEmpty()) keys = getAllPresetKeys(root);
            List<PresetInfo> infos = buildPresetInfos(root, keys);
            AutoPresetEngine.getInstance().setAvailablePresets(infos);
            return infos;
        } catch (Exception e) { return Collections.emptyList(); }
    }

    public void setOverlayColor(int color) {
        mOverlayColor = color;
        if (mOverlayView != null) mMainHandler.post(() -> mOverlayView.setColor(color));
    }

    private void updateVisualizerService() {
        Intent intent = new Intent(this, VisualizerService.class);
        if (mLensVisualizerEnabled && sIsRunning) startService(intent); else stopService(intent);
    }

    public void setHapticEnabled(boolean enabled) {
        mHapticEnabled = hasHapticMotor(this) && enabled;
        if (!mHapticEnabled) {
            if (mContinuousHapticEngine != null) mContinuousHapticEngine.stopHaptics();
            if (mBeatDetectionEngine != null) mBeatDetectionEngine.stopHaptics();
        }
        requestTileRefresh();
        requestWidgetRefresh();
    }

    public void setAudioRoute(com.glyphix.app.ui.AudioRoute route) {
        if (route != null) setLatencyCompensationMs(loadLatencyCompensationMs(this, mSelectedDevice, route.getStorageKey()));
    }

    public String getActiveAudioRouteKey() {
        AudioRouteInfo info = resolveCurrentAudioRoute();
        return info != null ? info.storageKey : null;
    }

    public String getActiveAudioRouteName() {
        AudioRouteInfo info = resolveCurrentAudioRoute();
        return info != null ? info.displayName : null;
    }

    public void setHapticFreqRange(float minHz, float maxHz) {
        mHapticMinHz = minHz; mHapticMaxHz = maxHz;
        if (mBeatDetectionEngine != null) mBeatDetectionEngine.resetDetectionState();
    }

    public void setHapticMultiplier(float multiplier) {
        if (mContinuousHapticEngine != null) mContinuousHapticEngine.setHapticMultiplier(multiplier);
        if (mBeatDetectionEngine != null) mBeatDetectionEngine.setHapticMultiplier(multiplier);
    }

    public void setHapticAudioGain(float gain) {
        mHapticAudioGain = gain;
        if (mContinuousHapticEngine != null) mContinuousHapticEngine.setHapticAudioGain(gain);
    }

    public void setHapticGamma(float gamma) {
        if (mContinuousHapticEngine != null) mContinuousHapticEngine.setHapticGamma(gamma);
    }

    public void setHapticBeatSensitivity(float sensitivity) {
        mHapticBeatSensitivity = sensitivity;
        if (mBeatDetectionEngine != null) mBeatDetectionEngine.setHapticSensitivity(sensitivity);
    }

    public void setHapticBeatGamma(float gamma) {
        mHapticBeatGamma = gamma;
        if (mBeatDetectionEngine != null) mBeatDetectionEngine.setHapticGamma(gamma);
    }

    public void setFlashlightEnabled(boolean enabled) {
        synchronized (mTorchOutputLock) {
            if (enabled && termsRuntimeInitialized && com.glyphix.app.logic.terms.TermsStore.hasAccepted(this)
                    && hasFlashlight(this) && TorchSessionConsent.isAllowed()) {
                mFlashlightEnabled = true;
                if (mCapturing) armTorchWatchdogLocked();
            } else {
                disableTorchLocked();
            }
        }
        publishTorchState();
    }

    private void publishTorchState() {
        requestWidgetRefresh();
        refreshNotification();
    }

    // Only call these Locked helpers while holding mTorchOutputLock; never acquire mCaptureLock here.
    private void cancelTorchWatchdogLocked() {
        mTorchWatchdog.reset();
        if (mTorchWatchdogTask != null) {
            mTorchWatchdogTask.cancel(false);
            mTorchWatchdogTask = null;
        }
    }

    private void disableTorchLocked() {
        mFlashlightEnabled = false;
        TorchSessionConsent.revoke();
        cancelTorchWatchdogLocked();
        if (mFlashlightEngine != null) mFlashlightEngine.stopFlashlight();
    }

    private void armTorchWatchdogLocked() {
        if (!mTorchWatchdog.armIfIdle(SystemClock.elapsedRealtime())) {
            disableTorchLocked();
            return;
        }
        if (mTorchWatchdogTask == null || mTorchWatchdogTask.isDone()) {
            try {
                mTorchWatchdogTask = mTorchWatchdogExecutor.scheduleWithFixedDelay(
                        this::checkTorchWatchdog, TorchFrameWatchdog.CHECK_INTERVAL_MS,
                        TorchFrameWatchdog.CHECK_INTERVAL_MS, TimeUnit.MILLISECONDS);
            } catch (RuntimeException error) {
                // Never arm hardware unless an independent expiry check is scheduled.
                disableTorchLocked();
            }
        }
    }

    private void checkTorchWatchdog() {
        boolean stopped = false;
        synchronized (mTorchOutputLock) {
            if (mFlashlightEnabled && (!mCapturing || !TorchSessionConsent.isAllowed()
                    || !mTorchWatchdog.isArmed() || mTorchWatchdog.shouldStop(SystemClock.elapsedRealtime()))) {
                disableTorchLocked();
                stopped = true;
            }
        }
        if (stopped) publishTorchState();
    }

    private void applyTorchFrame(PendingFrame frame) {
        boolean stopped = false;
        synchronized (mTorchOutputLock) {
            if (!mCapturing || !mFlashlightEnabled) return;
            if (!isCurrentFrame(frame)) return; // A retired session cannot extend a torch deadline.
            if (!TorchSessionConsent.isAllowed() || mFlashlightEngine == null
                    || !mTorchWatchdog.acceptFrame(frame.dueAtMs, SystemClock.elapsedRealtime())) {
                disableTorchLocked();
                stopped = true;
            } else {
                try {
                    mFlashlightEngine.performFlashlightFeedback(frame.flashlightPeak, frame.config, mLatestMagnitudes,
                            mFlashlightRange != null ? mFlashlightRange.logBinLo : 0,
                            mFlashlightRange != null ? mFlashlightRange.logBinHi : 0);
                } catch (RuntimeException error) {
                    Log.w(TAG, "Torch visual frame failed; stopping output", error);
                    TorchSessionConsent.revoke();
                }
                // Failed hardware requests revoke consent in the engine.
                if (!TorchSessionConsent.isAllowed()) {
                    disableTorchLocked();
                    stopped = true;
                }
            }
        }
        if (stopped) publishTorchState();
    }

    public void setFlashlightFreqRange(float minHz, float maxHz) {
        mFlashlightMinHz = minHz; mFlashlightMaxHz = maxHz;
    }

    public void setFlashlightThreshold(float threshold) {
        mFlashlightThreshold = threshold;
        if (mFlashlightEngine != null) mFlashlightEngine.setFlashlightThreshold(threshold);
    }

    public void setFlashlightMode(TorchMode mode) {
        mFlashlightMode = mode;
        if (mFlashlightEngine != null) mFlashlightEngine.setTorchMode(mode);
    }

    public void setFlashlightBeatSensitivity(float sensitivity) {
        mFlashlightBeatSensitivity = sensitivity;
        if (mFlashlightEngine != null) mFlashlightEngine.setFlashlightBeatSensitivity(sensitivity);
    }

    public void setFlashlightSpeedMs(float speedMs) {
        mFlashlightSpeedMs = speedMs;
        if (mFlashlightEngine != null) mFlashlightEngine.setFlashlightSpeedMs(speedMs);
    }

    public void setFlashlightMultiIntensityForced(boolean forced) {
        if (mFlashlightEngine != null) {
            mFlashlightEngine.setForceMultiIntensity(forced);
            mFlashlightIntensityLevels = mFlashlightEngine.getTorchIntensityLevels();
        }
    }

    public int getFlashlightIntensityLevels() {
        if (mFlashlightEngine != null) return mFlashlightEngine.getTorchIntensityLevels();
        return mFlashlightIntensityLevels > 0 ? mFlashlightIntensityLevels : 1;
    }

    public int getFlashlightCurrentLevel() {
        if (mFlashlightEngine != null) return mFlashlightEngine.getCurrentLevel();
        return 0;
    }

    public void startCapture(int resultCode, Intent data) { startCaptureInternal(CaptureSource.INTERNAL, resultCode, data); }

    public void startMicCapture() { startCaptureInternal(CaptureSource.MIC, 0, null); }

    public void startVizualizerCapture() { startCaptureInternal(CaptureSource.VIZUALIZER, 0, null); }

    public void startSpotifyCapture() { startCaptureInternal(CaptureSource.SPOTIFY, 0, null); }

    public void startNetworkCapture() { startCaptureInternal(CaptureSource.NETWORK, 0, null); }

    private void startCaptureInternal(CaptureSource source, int resultCode, Intent data) {
        if (!termsRuntimeInitialized || !com.glyphix.app.logic.terms.TermsStore.hasAccepted(this)) return;
        MediaProjectionManager projectionManager = null;
        if (source == CaptureSource.INTERNAL) projectionManager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        synchronized (mCaptureLock) {
            stopCaptureLocked();
            mCaptureSource = source;
            if ((source == CaptureSource.INTERNAL || source == CaptureSource.MIC)
                    && ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                abortCaptureStartLocked("Microphone/audio permission is required for this source.");
                return;
            }
            try {
                if (source == CaptureSource.INTERNAL) {
                    if (projectionManager == null || data == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        abortCaptureStartLocked("Playback capture requires a fresh system consent on Android 10 or later.");
                        return;
                    }
                    if (Build.VERSION.SDK_INT >= 29) {
                        startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
                    } else {
                        startForeground(NOTIF_ID, buildNotification());
                    }
                    mProjection = projectionManager.getMediaProjection(resultCode, data);
                    if (mProjection == null) {
                        abortCaptureStartLocked("Playback capture permission was not granted.");
                        return;
                    }
                    mProjection.registerCallback(mProjectionCallback, mWorkerHandler);
                } else if (source == CaptureSource.MIC) {
                    if (Build.VERSION.SDK_INT >= 30 && ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
                    } else if (Build.VERSION.SDK_INT >= 34) {
                        startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
                    } else if (Build.VERSION.SDK_INT >= 29) {
                        startForeground(NOTIF_ID, buildNotification(), 0);
                    } else {
                        startForeground(NOTIF_ID, buildNotification());
                    }
                } else {
                    if (Build.VERSION.SDK_INT >= 34) {
                        startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
                    } else if (Build.VERSION.SDK_INT >= 29) {
                        startForeground(NOTIF_ID, buildNotification(), 0);
                    } else {
                        startForeground(NOTIF_ID, buildNotification());
                    }
                }
            } catch (Throwable fgsError) {
                // Do not continue with capture after the required foreground service was rejected.
                Log.w(TAG, "Foreground capture could not start", fgsError);
                abortCaptureStartLocked("Android did not allow this foreground capture. Start it again from Glyphix.");
                return;
            }

            mCapturing = true; setRunning(true); updateOverlayVisibility(); mCaptureStartTimeMs = SystemClock.elapsedRealtime();
            synchronized (mTorchOutputLock) {
                if (mFlashlightEnabled && TorchSessionConsent.isAllowed()) armTorchWatchdogLocked();
            }
            final int captureGeneration = mMusicGeneration.get();
            ensureCaptureExecutor();
            mCaptureExecutor.execute(() -> {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
                SystemClock.sleep(PROJECTION_SETTLE_DELAY_MS);
                AudioRecord localRecord = null;
                boolean attachedRecord = false;
                try {
                    if (!mCapturing || captureGeneration != mMusicGeneration.get()) return;
                    mCurrentSampleRate = (source == CaptureSource.MIC) ? SAMPLE_RATE : 48000;
                    int captureSampleRate = mCurrentSampleRate;
                    ensureVisualizerConfigLoaded();
                    mAudioProcessor.updateFFTSize(captureSampleRate);
                    mHapticRange = new AudioProcessor.FrequencyRange(mHapticMinHz, mHapticMaxHz);
                    mFlashlightRange = new AudioProcessor.FrequencyRange(mFlashlightMinHz, mFlashlightMaxHz);
                    ensureGlyphManagerInitialized();
                    ensureGlyphSession();

                    int bufSize = Math.max(AudioRecord.getMinBufferSize(captureSampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 4096);
                    Log.d(TAG, "Starting capture for source: " + source + " @ " + captureSampleRate + "Hz, bufSize: " + bufSize);
                    
                    if (source == CaptureSource.INTERNAL) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mProjection != null) {
                            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                AudioPlaybackCaptureConfiguration config = new AudioPlaybackCaptureConfiguration.Builder(mProjection)
                                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                                        .addMatchingUsage(AudioAttributes.USAGE_GAME)
                                        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                                        .build();
                                Log.d(TAG, "AudioPlaybackCaptureConfiguration built with MediaProjection");
                                localRecord = new AudioRecord.Builder()
                                        .setAudioPlaybackCaptureConfig(config)
                                        .setAudioFormat(new AudioFormat.Builder()
                                                .setSampleRate(captureSampleRate)
                                                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                                .build())
                                        .setBufferSizeInBytes(bufSize)
                                        .build();
                            } else {
                                Log.e(TAG, "RECORD_AUDIO permission missing for internal capture");
                            }
                        } else {
                            Log.e(TAG, "MediaProjection is null or SDK < Q for internal capture");
                        }
                    } else if (source == CaptureSource.SIMPMUSIC) {
                        // Publish readiness on the same worker that drains decoded PCM.
                        final int generation = captureGeneration;
                        mWorkerHandler.post(() -> {
                            if (mCapturing && (mCaptureSource == CaptureSource.SIMPMUSIC || mCaptureSource == CaptureSource.SMART)
                                    && generation == mMusicGeneration.get()) mIntegratedMusicReady = true;
                        });
                        return;
                    } else if (source == CaptureSource.SMART) {
                        // Enable BOTH direct built-in music PCM AND system Visualizer fallback for Smart Source.
                        final int generation = captureGeneration;
                        mWorkerHandler.post(() -> {
                            if (mCapturing && mCaptureSource == CaptureSource.SMART
                                    && generation == mMusicGeneration.get()) mIntegratedMusicReady = true;
                        });
                        mLastSmartDbPlayback = null;
                        setupVisualizerCapture(captureGeneration);
                        return;
                    } else if (source == CaptureSource.VIZUALIZER || source == CaptureSource.SPOTIFY) {
                        if (!setupVisualizerCapture(captureGeneration)) failCapture(captureGeneration, "The selected visual capture could not start.");
                        return;
                    } else if (source == CaptureSource.NETWORK) {
                        setupNetworkCapture(captureGeneration);
                        failCapture(captureGeneration, "The network capture ended. Start a new session to reconnect.");
                        return;
                    } else if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        try {
                            localRecord = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                            if (localRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                                localRecord.release();
                                localRecord = new AudioRecord(MediaRecorder.AudioSource.UNPROCESSED, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                            }
                        } catch (Exception e) {
                            Log.e(TAG, "AudioRecord initialization error", e);
                        }
                    }
                    
                    if (localRecord != null) {
                        if (localRecord.getState() == AudioRecord.STATE_INITIALIZED) {
                            synchronized (mCaptureLock) {
                                if (!mCapturing || captureGeneration != mMusicGeneration.get()) {
                                    localRecord.release(); localRecord = null; return;
                                }
                                mAudioRecord = localRecord;
                                attachedRecord = true;
                            }
                            localRecord.startRecording();
                            if (localRecord.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                                Log.d(TAG, "AudioRecord started recording successfully");
                                runCaptureLoop(localRecord, captureGeneration);
                                failCapture(captureGeneration, "Audio capture ended. Start a new session.");
                            } else {
                                failCapture(captureGeneration, "Audio recording could not start.");
                            }
                        } else {
                            failCapture(captureGeneration, "The audio device could not be initialized.");
                        }
                    } else {
                        failCapture(captureGeneration, "The audio source could not be opened.");
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Capture failed", e);
                    failCapture(captureGeneration, "Capture failed. Check source and permissions.");
                } finally {
                    synchronized (mCaptureLock) {
                        // An old worker must never release the new capture's record/socket.
                        if (localRecord != null && mAudioRecord == localRecord) releaseAudioRecord();
                        else if (localRecord != null && !attachedRecord) {
                            try { localRecord.release(); } catch (RuntimeException ignored) {}
                        }
                    }
                }
            });
        }
        refreshNotification();
    }

    private void abortCaptureStartLocked(String message) {
        synchronized (mTorchOutputLock) { disableTorchLocked(); }
        stopCaptureLocked();
        showToast(message);
        requestWidgetRefresh();
    }

    private void failCapture(int generation, String message) {
        synchronized (mCaptureLock) {
            if (generation != mMusicGeneration.get() || !mCapturing) return;
            stopCaptureLocked(); // owner checked; never stop a newer generation
        }
        showToast(message);
        requestWidgetRefresh();
    }

    public void stopCapture() {
        synchronized (mCaptureLock) {
            synchronized (mTorchOutputLock) { disableTorchLocked(); }
            stopCaptureLocked();
        }
        requestWidgetRefresh();
    }
    private void stopCaptureLocked() {
        // A running session never carries its torch grant into a different capture or restart.
        // An explicit grant made while idle can still arm the initial capture.
        boolean wasCapturing = mCapturing;
        mCapturing = false;
        synchronized (mTorchOutputLock) {
            if (wasCapturing) disableTorchLocked();
            else {
                cancelTorchWatchdogLocked();
                if (mFlashlightEngine != null) mFlashlightEngine.stopFlashlight();
            }
        }
        mIntegratedMusicReady = false;
        mMusicGeneration.incrementAndGet();
        mMusicFrame.set(null);
        com.glyphix.app.logic.worlds.StereoVisualPreview.reset();
        if (mSmartSource != null) mSmartSource.stop();
        mCapturing = false; setRunning(false); updateOverlayVisibility();
        syncStatsToGlobal();
        
        // Reset sessions
        mSessionTimeMs = 0; mSessionActiveMs = 0; mSessionIdleMs = 0;
        mSessionGlyphMs = 0; mSessionHapticMs = 0; mSessionFlashlightMs = 0;

        shutdownCaptureExecutor(); releaseAudioRecord(); releaseVisualizer(); releaseProjection();
        synchronized (mFftLock) {
            mLatestMagnitudes = new float[512]; mLatestRawFFT = new int[512]; mLatestDecayedFFT = new int[512];
        }
        mLatestHapticPeak = 0; mLatestUiPeak = 0; mLatestFlashlightPeak = 0;
        turnOffGlyphs(); resetVisualizerState(); stopForeground(STOP_FOREGROUND_REMOVE);
    }
    private void releaseAudioRecord() {
        if (mAudioRecord != null) { try { mAudioRecord.stop(); } catch (Exception ignored) {} mAudioRecord.release(); mAudioRecord = null; }
        if (mNetworkSocket != null) { try { mNetworkSocket.close(); } catch (Exception ignored) {} mNetworkSocket = null; }
        if (mPcStreamSocket != null) { try { mPcStreamSocket.close(); } catch (Exception ignored) {} mPcStreamSocket = null; }
        stopDiscoveryResponder();
    }
    private void releaseProjection() {
        MediaProjection projection = mProjection;
        mProjection = null;
        if (projection == null) return;
        // A deliberate stop must not leave the old callback attached to a restarted session.
        try { projection.unregisterCallback(mProjectionCallback); } catch (RuntimeException ignored) {}
        try { projection.stop(); } catch (RuntimeException ignored) {}
    }
    private void releaseVisualizer() { if (mVisualizer != null) { try { mVisualizer.release(); } catch (Exception ignored) {} mVisualizer = null; } synchronized (mVisualizerPendingFrames) { mVisualizerPendingFrames.clear(); } }
    private void ensureCaptureExecutor() { if (mCaptureExecutor == null || mCaptureExecutor.isShutdown()) mCaptureExecutor = Executors.newSingleThreadExecutor(); }
    private void syncStatsToGlobal() {
        if (mUnsyncedTimeMs <= 0) return;
        
        final long t = mUnsyncedTimeMs;
        final long a = mUnsyncedActiveMs;
        final long i = mUnsyncedIdleMs;
        final long g = mUnsyncedGlyphMs;
        final long h = mUnsyncedHapticMs;
        final long f = mUnsyncedFlashlightMs;
        final long b = mUnsyncedBeats;

        // Persist locally
        SharedPreferences prefs = getSharedPreferences(APP_PREFS_NAME, MODE_PRIVATE);
        String todayKey = "usage_day_" + new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(new java.util.Date());
        prefs.edit()
            .putLong("total_visualized_time", prefs.getLong("total_visualized_time", 0L) + t)
            .putLong("total_active_time", prefs.getLong("total_active_time", 0L) + a)
            .putLong("total_idle_time", prefs.getLong("total_idle_time", 0L) + i)
            .putLong("total_glyph_time", prefs.getLong("total_glyph_time", 0L) + g)
            .putLong("total_haptic_time", prefs.getLong("total_haptic_time", 0L) + h)
            .putLong("total_flashlight_time", prefs.getLong("total_flashlight_time", 0L) + f)
            .putLong(todayKey, prefs.getLong(todayKey, 0L) + t)
            .apply();

        // Reset local counters for next sync block
        mUnsyncedTimeMs = 0;
        mUnsyncedActiveMs = 0;
        mUnsyncedIdleMs = 0;
        mUnsyncedGlyphMs = 0;
        mUnsyncedHapticMs = 0;
        mUnsyncedFlashlightMs = 0;
        mUnsyncedBeats = 0;

        if (mGlobalStatsRepository != null) {
            mGlobalStatsRepository.incrementStatsBlocking(t, a, i, g, h, f, 0, b);
        }
    }

    private void shutdownCaptureExecutor() { if (mCaptureExecutor != null) { mCaptureExecutor.shutdownNow(); mCaptureExecutor = null; } }
    private void showToast(String msg) { mMainHandler.post(() -> android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()); }

    private long lastFrameLogMs = 0;
    private float[] mBoostedBuffer = new float[0];
    private float[] mLightStateBuffer = new float[0];
    private int[] mFrameColorsBuffer = new int[0];

    private void processFrame(float[] uniqueMagnitudes, float hapticPeak, AudioProcessor.VisualizerConfig config, int configVersion) {
        if (config == null || configVersion != mPresetConfigVersion.get()) return;
        if (mCaptureSource == CaptureSource.SMART && mSmartSource != null && !mRenderingSmartFrame) {
            if (mSmartSource.isDatabasePlayback()) return;
            if (uniqueMagnitudes != null && uniqueMagnitudes.length > 0) mSmartSource.recordLiveFrame(uniqueMagnitudes);
        }
        try {
            long now = SystemClock.elapsedRealtime(); 
            float gain = mGlyphRenderer != null ? mGlyphRenderer.getSpectrumGain() : 1.0f; 
            boolean hasActivity = false;
            
            if (uniqueMagnitudes != null && uniqueMagnitudes.length > 0) { 
                for (float mag : uniqueMagnitudes) {
                    if (mag * gain > 0.0001f) { 
                        hasActivity = true; 
                        break; 
                    }
                }
            }
            if (!hasActivity && hapticPeak * gain > 0.0001f) hasActivity = true;
            
            if (hasActivity || (mIdleBreathingEnabled && (mMaxBrightness > 0))) { 
                mLastAudioActivityMs = now; 
                if (!mSessionOpen) ensureGlyphSession(); 
            } else if (mDisableGlyphsWhenSilent && mSessionOpen && (now - mLastAudioActivityMs > 3000)) {
                clearGlyphSession();
            }
            
            if (now - mLastSendMs < (mCaptureSource == CaptureSource.NETWORK ? 8L : MIN_SEND_INTERVAL_MS)) return;

            // Pass raw uniqueMagnitudes to GlyphRenderer (gain is applied ONCE inside GlyphRenderer).
            float[] inputMags = uniqueMagnitudes != null ? uniqueMagnitudes : new float[0];
            int[] frameColors = mGlyphRenderer != null ? mGlyphRenderer.processFrame(inputMags, config, now) : null;
            
            if (mGlyphRenderer != null) {
                float[] lightState = mGlyphRenderer.getCurrentLightState();
                if (lightState != null && lightState.length > 0) {
                    mCurrentLightState = lightState;
                }
            }

            mLastSendMs = now;

            if (frameColors == null) return;
            pushGlyphFrameToHardware(frameColors);
        } catch (Exception e) { 
            Log.e(TAG, "processFrame error", e); 
        }
    }

    private int resolveHardwareChannelCount() {
        // Never address the separate recording indicator on these devices.
        if (mSelectedDevice == DeviceProfile.DEVICE_NP4A || mSelectedDevice == DeviceProfile.DEVICE_NP4B) {
            return DeviceProfile.getLedCount(mSelectedDevice);
        }
        if (mGlyphHardwareChannelCount > 0 && DeviceProfile.getMatrixWidth(mSelectedDevice) == 0) {
            return mGlyphHardwareChannelCount;
        }
        return DeviceProfile.getLedCount(mSelectedDevice);
    }

    private int[] fitFrameToChannelCount(int[] src, int targetLen) {
        if (targetLen <= 0 || src.length == targetLen) return src;
        int[] out = new int[targetLen];
        if (src.length == 0) return out;
        for (int i = 0; i < targetLen; i++) {
            int idx = (i * src.length) / targetLen;
            out[i] = Math.max(0, Math.min(4095, src[Math.min(idx, src.length - 1)]));
        }
        return out;
    }

    private void pushGlyphFrameToHardware(int[] frameColors) {
        if (frameColors == null || frameColors.length == 0 || mMaxBrightness <= 0) return;
        if (!canPushGlyphFrames()) return;
        try {
            if (DeviceProfile.getMatrixWidth(mSelectedDevice) > 0) {
                if (mGMM != null) {
                    int matrixSize = DeviceProfile.getMatrixWidth(mSelectedDevice) * DeviceProfile.getMatrixHeight(mSelectedDevice);
                    mGMM.setAppMatrixFrame(fitFrameToChannelCount(frameColors, matrixSize));
                }
            } else if (mGM != null) {
                int hwCount = resolveHardwareChannelCount();
                int[] payload = fitFrameToChannelCount(frameColors, hwCount > 0 ? hwCount : frameColors.length);
                mGM.setFrameColors(payload);
            }
        } catch (Throwable error) {
            long now = SystemClock.elapsedRealtime();
            if (now - mLastGlyphErrorLogMs > 5000L) {
                mLastGlyphErrorLogMs = now;
                Log.w(TAG, "Glyph frame push failed (will reopen session): " + error.getMessage());
            }
            mSessionOpen = false;
        }
    }
    private boolean isCurrentFrame(PendingFrame frame) {
        return com.glyphix.app.logic.safety.CaptureFramePolicy.current(mCapturing, frame.captureGeneration,
                mMusicGeneration.get(), frame.configVersion, mPresetConfigVersion.get());
    }
    private void enqueuePendingFrame(PendingFrame frame) {
        synchronized (mVisualizerPendingFrames) {
            if (!isCurrentFrame(frame)) return;
            com.glyphix.app.logic.safety.CaptureFramePolicy.offerBounded(mVisualizerPendingFrames, frame);
            dispatchDueFrames(mVisualizerPendingFrames);
        }
    }
    private void dispatchDueFrames(ArrayDeque<PendingFrame> pendingFrames) {
        if (pendingFrames == null) return; long nowMs = SystemClock.elapsedRealtime(); PendingFrame latestDueFrame = null;
        while (!pendingFrames.isEmpty()) {
            PendingFrame frame = pendingFrames.peekFirst();
            if (!isCurrentFrame(frame)) { pendingFrames.removeFirst(); continue; }
            if (frame.dueAtMs > nowMs) break;
            latestDueFrame = pendingFrames.removeFirst();
        }
        if (latestDueFrame != null && isCurrentFrame(latestDueFrame)) {
            try {
                synchronized (mFftLock) {
                    if (latestDueFrame.rawFFT == null || latestDueFrame.rawFFT.length < 512
                            || latestDueFrame.decayedFFT == null || latestDueFrame.decayedFFT.length < 512) return;
                    mLatestRawFFT = latestDueFrame.rawFFT;
                    mLatestDecayedFFT = latestDueFrame.decayedFFT;
                    float[] mags = new float[512];
                    float invMax = 1.0f / 4095f;
                    for (int i = 0; i < 512; i++) {
                        mags[i] = mLatestDecayedFFT[i] * invMax;
                    }
                    mLatestMagnitudes = mags;
                }
                if (mCaptureSource == CaptureSource.SMART && mSmartSource != null && mSmartSource.isDatabasePlayback()) return;
                mLatestHapticPeak = latestDueFrame.hapticPeak;
                mLatestUiPeak = latestDueFrame.uiPeak;
                mLatestFlashlightPeak = latestDueFrame.flashlightPeak;

                AutoPresetEngine.getInstance().processFrame(latestDueFrame.rawFFT, latestDueFrame.uiPeak);

                if (mOverlayView != null) mOverlayView.updateMagnitudes(mLatestMagnitudes, mCurrentSampleRate);
                if (mEdgeVisualizerView != null) mEdgeVisualizerView.updateMagnitudes(mLatestMagnitudes, mCurrentSampleRate);
                if (mLensVisualizerView != null) mLensVisualizerView.updateMagnitudes(mLatestMagnitudes);
                
                if (mHapticEnabled) {
                    if (mHapticMode == HapticMode.BASS_TO_AMPLITUDE) {
                        if (mContinuousHapticEngine != null) mContinuousHapticEngine.performHapticFeedback(latestDueFrame.hapticPeak, latestDueFrame.config);
                    } else if (mBeatDetectionEngine != null) {
                        mBeatDetectionEngine.performHapticFeedback(mLatestMagnitudes, mHapticRange);
                    }
                }
                if (!isCurrentFrame(latestDueFrame)) return;
                applyTorchFrame(latestDueFrame);
                if (!isCurrentFrame(latestDueFrame)) return;
                processFrame(latestDueFrame.uniqueMagnitudes, latestDueFrame.hapticPeak, latestDueFrame.config, latestDueFrame.configVersion);
            } catch (Exception e) { Log.e(TAG, "Error dispatching frame", e); }
        }
    }
    private boolean setupVisualizerCapture(int generation) {
        SystemClock.sleep(250);
        synchronized (mCaptureLock) {
        if (!mCapturing || generation != mMusicGeneration.get()) return false;
        releaseVisualizer();
        try {
            mCurrentSampleRate = SAMPLE_RATE;
            ensureVisualizerConfigLoaded();
            mAudioProcessor.updateFFTSize(mCurrentSampleRate);
            mHapticRange = new AudioProcessor.FrequencyRange(mHapticMinHz, mHapticMaxHz);
            mFlashlightRange = new AudioProcessor.FrequencyRange(mFlashlightMinHz, mFlashlightMaxHz);
            ensureGlyphManagerInitialized();
            ensureGlyphSession();
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                mVisualizer = new Visualizer(0);
                int captureSize = Math.min(Visualizer.getCaptureSizeRange()[1], 1024);
                if (mVisualizer.setCaptureSize(captureSize) != Visualizer.SUCCESS)
                    throw new IllegalStateException("Visualizer rejected capture size");
                try {
                    mVisualizer.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);
                } catch (Throwable ignored) {}
                if (mVisualizer.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                    @Override public void onWaveFormDataCapture(Visualizer v, byte[] w, int sr) {
                        if (mCapturing && generation == mMusicGeneration.get()) processVisualizerWaveform(w, sr, generation);
                    }
                    @Override public void onFftDataCapture(Visualizer v, byte[] f, int sr) {}
                }, Visualizer.getMaxCaptureRate(), true, false) != Visualizer.SUCCESS)
                    throw new IllegalStateException("Visualizer rejected capture listener");
                if (mVisualizer.setEnabled(true) != Visualizer.SUCCESS)
                    throw new IllegalStateException("Visualizer rejected enable");
                mLastSmartDbPlayback = false;
                Log.i(TAG, "Visualizer capture initialized successfully (captureSize=" + captureSize + ")");
                return true;
            } else {
                Log.w(TAG, "RECORD_AUDIO not granted for Visualizer(0), waiting for permission or in-app sync");
                return false;
            }
        } catch (Throwable e) {
            Log.e(TAG, "Failed to start Visualizer capture safely handled", e);
            releaseVisualizer();
            return false;
        }
        }
    }

    public void pushSpotifyFrame(float[] magnitudes, float peak) {
        // A provider callback never starts a capture or fabricates spectrum bins.
        int generation = mMusicGeneration.get();
        if (!mCapturing || mCaptureSource != CaptureSource.SPOTIFY || mVisualizerConfig == null
                || magnitudes == null || magnitudes.length != 512 || !Float.isFinite(peak)) return;
        float[] visual = new float[512]; int[] spectrum = new int[512];
        for (int i=0;i<512;i++) {
            float value = magnitudes[i];
            if (!Float.isFinite(value)) return;
            visual[i] = Math.max(0, Math.min(1, value));
            spectrum[i] = Math.round(4095 * visual[i]);
        }
        float safePeak = Math.max(0, Math.min(1, peak));
        // Visual-only provider callback; existing output consent and watchdog gates still apply.
        enqueuePendingFrame(new PendingFrame(visual, spectrum.clone(), spectrum, safePeak, safePeak, 0,
                mVisualizerConfig, mPresetConfigVersion.get(), generation, SystemClock.elapsedRealtime()));
    }

    private java.net.DatagramSocket mNetworkSocket;
    private static final int UDP_PORT = 12347;
    private static final int DISCOVERY_PORT = 12348;

    public static String getLocalIpAddress() {
        try {
            ArrayList<String> addresses = new ArrayList<>();
            for (java.util.Enumeration<java.net.NetworkInterface> en = java.net.NetworkInterface.getNetworkInterfaces(); en.hasMoreElements(); ) {
                java.net.NetworkInterface intf = en.nextElement();
                for (java.util.Enumeration<java.net.InetAddress> enumIpAddr = intf.getInetAddresses(); enumIpAddr.hasMoreElements(); ) {
                    java.net.InetAddress inetAddress = enumIpAddr.nextElement();
                    if (!inetAddress.isLoopbackAddress() && inetAddress instanceof java.net.Inet4Address) {
                        String ip = inetAddress.getHostAddress();
                        if (ip != null) addresses.add(ip);
                    }
                }
            }
            
            // Prioritize standard home network ranges
            for (String addr : addresses) {
                if (addr.startsWith("192.168.") || addr.startsWith("10.0.") || addr.startsWith("172.")) {
                    return addr;
                }
            }
            
            if (!addresses.isEmpty()) return addresses.get(0);
        } catch (Exception ex) {
            Log.e(TAG, "IP Address error", ex);
        }
        return "Unknown";
    }

    private void setupNetworkCapture(int generation) {
        if (!mCapturing || generation != mMusicGeneration.get()) return;
        sNetworkPacketsReceived.setValue(0);
        showToast("Network Thread Started");
        Log.i(TAG, "Starting Network Capture. Local IP displayed: " + getLocalIpAddress());
        try {
            final java.net.DatagramSocket captureSocket;
            synchronized (mCaptureLock) {
                if (!mCapturing || generation != mMusicGeneration.get()) return;
                if (mNetworkSocket != null) mNetworkSocket.close();
                captureSocket = new java.net.DatagramSocket(UDP_PORT);
                mNetworkSocket = captureSocket;
                captureSocket.setReceiveBufferSize(256 * 1024);
                captureSocket.setSoTimeout(500); // 500ms timeout for responsiveness
            }
            Log.i(TAG, "Network socket opened on port " + UDP_PORT);
            mCurrentSampleRate = 48000;
            ensureVisualizerConfigLoaded();
            mAudioProcessor.updateFFTSize(mCurrentSampleRate);
            mHapticRange = new AudioProcessor.FrequencyRange(mHapticMinHz, mHapticMaxHz);
            mFlashlightRange = new AudioProcessor.FrequencyRange(mFlashlightMinHz, mFlashlightMaxHz);
            ensureGlyphManagerInitialized();
            ensureGlyphSession();
            
            byte[] buffer = new byte[8192];
            short[] pcm = new short[4096];
            int packetsReceived = 0;
            Log.i(TAG, "Network capture loop started. Listening for UDP packets on port " + UDP_PORT);
            
            startDiscoveryResponder();

            while (mCapturing && generation == mMusicGeneration.get() && !captureSocket.isClosed()) {
                try {
                    java.net.DatagramPacket packet = new java.net.DatagramPacket(buffer, buffer.length);
                    
                    // Blocking receive for the first packet in a burst
                    captureSocket.receive(packet);
                    
                    // Burst processing: catch up if multiple packets are waiting
                    int burstCount = 0;
                    while (mCapturing && generation == mMusicGeneration.get() && !captureSocket.isClosed()) {
                        packetsReceived++;
                        sNetworkPacketsReceived.setValue(packetsReceived);
                        
                        int len = packet.getLength();
                        if (packetsReceived == 1) {
                            showToast("Audio link established!");
                            Log.i(TAG, "Network Audio: First packet received from " + packet.getAddress().getHostAddress());
                        }
                        
                        int samples = len / 2;
                        for (int i = 0; i < samples; i++) {
                            pcm[i] = (short) ((buffer[i * 2] & 0xFF) | (buffer[i * 2 + 1] << 8));
                        }
                        
                        int frameConfigVersion = mPresetConfigVersion.get();
                        AudioProcessor.VisualizerConfig frameConfig = mVisualizerConfig;
                        AudioProcessor.AudioFrameResult result = mAudioProcessor.processAudioFrame(pcm, samples, frameConfig, mHapticEnabled ? mHapticRange : null, mFlashlightEnabled ? mFlashlightRange : null, true);
                        if (result != null && mCapturing && generation == mMusicGeneration.get()) {
                            PendingFrame frame = new PendingFrame(result.uniqueMagnitudes, result.rawFFT, result.decayedFFT, result.hapticPeak, result.uiPeak, result.flashlightPeak, frameConfig, frameConfigVersion, generation, SystemClock.elapsedRealtime() + mLatencyCompensationMs);
                            enqueuePendingFrame(frame);
                        }

                        // Try to get another packet immediately without blocking too much
                        if (burstCount++ < 10) { // Limit burst to prevent starvation
                            try {
                                captureSocket.setSoTimeout(1); // Near-instant check
                                captureSocket.receive(packet);
                                continue;
                            } catch (java.net.SocketTimeoutException ste) {
                                captureSocket.setSoTimeout(500); // Restore normal timeout
                                break;
                            }
                        } else {
                            break;
                        }
                    }
                } catch (java.net.SocketTimeoutException e) {
                    // Just check mCapturing and try again
                } catch (Exception e) {
                    if (mCapturing && generation == mMusicGeneration.get() && !captureSocket.isClosed()) {
                        Log.e(TAG, "Network capture loop error", e);
                        Thread.sleep(10); // Prevent tight error loop
                    } else {
                        break; // Socket closed or capturing stopped
                    }
                }
            }
            Log.i(TAG, "Network capture loop exiting. Total packets received: " + packetsReceived);
        } catch (Exception e) {
            Log.e(TAG, "Failed to setup network capture", e);
            showToast("Failed to open network port: " + e.getMessage());
        }
    }

    private void showNetworkDebugToast(int packetSize) {
         mMainHandler.post(() -> android.widget.Toast.makeText(this, "Received packet: " + packetSize + " bytes", android.widget.Toast.LENGTH_SHORT).show());
    }



    private void startForegroundSafe(int id, Notification notification, int type) {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                // On Android 14+, a type is MANDATORY. Fall back to SPECIAL_USE if needed.
                int effectiveType = (type == 0) ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE : type;
                startForeground(id, notification, effectiveType);
            } catch (Exception e) {
                Log.e(TAG, "Failed to start foreground with type " + type + ", trying SPECIAL_USE fallback", e);
                try {
                    startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
                } catch (Exception e2) {
                    Log.e(TAG, "Critical failure starting FGS", e2);
                    showToast("Error: Background service restricted by system");
                    stopSelf();
                }
            }
        } else if (Build.VERSION.SDK_INT >= 29) {
            if (type != 0) startForeground(id, notification, type);
            else startForeground(id, notification);
        } else {
            startForeground(id, notification);
        }
    }

    private Thread mDiscoveryThread;
    private void startDiscoveryResponder() {
        stopDiscoveryResponder();
        mDiscoveryThread = new Thread(() -> {
            byte[] responseData = "GLYPHIX_DISCOVERY_RESPONSE".getBytes();
            Log.d(TAG, "Discovery responder started on port " + DISCOVERY_PORT);
            
            try (java.net.DatagramSocket socket = new java.net.DatagramSocket(DISCOVERY_PORT)) {
                socket.setSoTimeout(5000);
                byte[] buffer = new byte[1024];
                
                while (mCapturing && mCaptureSource == CaptureSource.NETWORK) {
                    try {
                        java.net.DatagramPacket packet = new java.net.DatagramPacket(buffer, buffer.length);
                        socket.receive(packet);
                        
                        Log.d(TAG, "Discovery Port: Received " + packet.getLength() + " bytes from " + packet.getAddress().getHostAddress());
                        
                        String message = new String(packet.getData(), 0, packet.getLength());
                        if ("GLYPHIX_DISCOVERY_REQUEST".equals(message)) {
                            Log.d(TAG, "Discovery request received from " + packet.getAddress().getHostAddress());
                            java.net.DatagramPacket response = new java.net.DatagramPacket(
                                    responseData, responseData.length, packet.getAddress(), packet.getPort());
                            socket.send(response);
                        }
                    } catch (java.net.SocketTimeoutException e) {
                        // Just check mCapturing again
                    } catch (Exception e) {
                        if (mCapturing) {
                            Log.e(TAG, "Discovery responder error", e);
                            Thread.sleep(2000);
                        }
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Could not start discovery responder", e);
            }
            Log.d(TAG, "Discovery responder stopped");
        }, "DiscoveryResponder");
        mDiscoveryThread.start();
    }

    private void stopDiscoveryResponder() {
        if (mDiscoveryThread != null) {
            mDiscoveryThread.interrupt();
            mDiscoveryThread = null;
        }
    }

    private short[] mWaveformHopBuffer = new short[0];

    private void processVisualizerWaveform(byte[] waveform, int samplingRate, int generation) {
        if (!mCapturing || generation != mMusicGeneration.get() || mVisualizerConfig == null) return;
        int effectiveSampleRate = samplingRate > 100000 ? (samplingRate / 1000) : (samplingRate > 0 ? samplingRate : 44100);
        mAudioProcessor.updateFFTSize(effectiveSampleRate);
        
        if (mWaveformHopBuffer.length != waveform.length) {
            mWaveformHopBuffer = new short[waveform.length];
        }
        for (int i = 0; i < waveform.length; i++) {
            mWaveformHopBuffer[i] = (short) (((waveform[i] & 0xFF) - 128) << 8);
        }
        
        int frameConfigVersion = mPresetConfigVersion.get();
        AudioProcessor.VisualizerConfig frameConfig = mVisualizerConfig;
        AudioProcessor.AudioFrameResult result = mAudioProcessor.processAudioFrame(mWaveformHopBuffer, waveform.length, frameConfig, mHapticEnabled ? mHapticRange : null, mFlashlightEnabled ? mFlashlightRange : null, false);
        sendPcmToPc(mWaveformHopBuffer, waveform.length);
        if (result == null) return;
        PendingFrame frame = new PendingFrame(result.uniqueMagnitudes, result.rawFFT, result.decayedFFT, result.hapticPeak, result.uiPeak, result.flashlightPeak, frameConfig, frameConfigVersion, generation, SystemClock.elapsedRealtime() + mLatencyCompensationMs);
        enqueuePendingFrame(frame);
    }

    private volatile boolean mIntegratedMusicReady;
    private final java.util.concurrent.atomic.AtomicReference<IntegratedMusicFrame> mMusicFrame =
            new java.util.concurrent.atomic.AtomicReference<>();
    private final java.util.concurrent.atomic.AtomicBoolean mMusicDrainPosted =
            new java.util.concurrent.atomic.AtomicBoolean();
    private static final class IntegratedMusicFrame {
        final short[] samples, left, right;
        final int sampleRate;
        final int generation;
        IntegratedMusicFrame(short[] samples, int sampleRate, int generation, short[] left, short[] right) {
            this.samples = samples; this.sampleRate = sampleRate; this.generation = generation;
            this.left = left; this.right = right;
        }
    }
    private final java.util.concurrent.atomic.AtomicInteger mMusicGeneration =
            new java.util.concurrent.atomic.AtomicInteger();

    /** Feeds integrated music track metadata to Smart Source even without notification listener access. */
    public void updateIntegratedMusicMetadata(String artist, String title, long durationMs, long positionMs, boolean playing) {
        if (mSmartSource != null) {
            mSmartSource.updateIntegratedTrack(artist, title, durationMs, positionMs, playing);
        }
    }

    /** Bounded latest-frame mailbox; the player thread never runs FFT or hardware work. */
    public void submitIntegratedMusicPcm(short[] mono, int sampleRate) {
        submitIntegratedMusicPcm(mono, sampleRate, null, null);
    }
    public void submitIntegratedMusicPcm(short[] mono, int sampleRate, short[] left, short[] right) {
        int generation = mMusicGeneration.get();
        boolean acceptsMusicPcm = (mCaptureSource == CaptureSource.SIMPMUSIC)
                || (mCaptureSource == CaptureSource.SMART && (mSmartSource == null || !mSmartSource.isDatabasePlayback()));
        if (!mIntegratedMusicReady || !mCapturing || !acceptsMusicPcm || mono.length == 0
                || mono.length > 8192 || sampleRate < 8000 || sampleRate > 192000) return;
        boolean stereo = com.glyphix.app.logic.worlds.StereoVisualPreview.requested()
                && left != null && right != null && left.length == mono.length && right.length == mono.length;
        IntegratedMusicFrame next = new IntegratedMusicFrame(mono.clone(), sampleRate, generation,
                stereo ? left.clone() : null, stereo ? right.clone() : null);
        mMusicFrame.updateAndGet(current -> generation == mMusicGeneration.get() && mCapturing ? next : current);
        scheduleIntegratedMusicDrain();
    }
    private void scheduleIntegratedMusicDrain() {
        Handler handler = mWorkerHandler;
        if (handler != null && mMusicDrainPosted.compareAndSet(false, true)) {
            if (!handler.post(this::drainIntegratedMusic)) mMusicDrainPosted.set(false);
        }
    }
    private void drainIntegratedMusic() {
        try {
            IntegratedMusicFrame frame = mMusicFrame.getAndSet(null);
            boolean acceptsMusicPcm = (mCaptureSource == CaptureSource.SIMPMUSIC)
                    || (mCaptureSource == CaptureSource.SMART && (mSmartSource == null || !mSmartSource.isDatabasePlayback()));
            if (frame == null || frame.generation != mMusicGeneration.get() || !mCapturing
                    || !acceptsMusicPcm || mVisualizerConfig == null) return;
            if (mCurrentSampleRate != frame.sampleRate) {
                mCurrentSampleRate = frame.sampleRate;
                mAudioProcessor.updateFFTSize(frame.sampleRate);
                try {
                    mVisualizerConfig = loadVisualizerConfig(mPresetKey, frame.sampleRate);
                    mPresetConfigVersion.incrementAndGet();
                } catch (IOException | JSONException error) {
                    Log.w(TAG, "Cannot reload music frequency mapping", error);
                    return;
                }
            }
            // Stereo values are only consumed locally and never sent to PC or Live Mesh.
            com.glyphix.app.logic.worlds.StereoVisualPreview.offer(frame.left, frame.right, frame.sampleRate, SystemClock.elapsedRealtime());
            sendPcmToPc(frame.samples, frame.samples.length);
            int frameConfigVersion = mPresetConfigVersion.get();
            AudioProcessor.VisualizerConfig frameConfig = mVisualizerConfig;
            AudioProcessor.AudioFrameResult result = mAudioProcessor.processAudioFrame(
                    frame.samples, frame.samples.length, frameConfig,
                    mHapticEnabled ? mHapticRange : null,
                    mFlashlightEnabled ? mFlashlightRange : null, true);
            if (result != null) {
                PendingFrame pending = new PendingFrame(result.uniqueMagnitudes, result.rawFFT,
                        result.decayedFFT, result.hapticPeak, result.uiPeak, result.flashlightPeak,
                        frameConfig, frameConfigVersion, frame.generation,
                        SystemClock.elapsedRealtime() + mLatencyCompensationMs);
                enqueuePendingFrame(pending);
            }
        } finally {
            mMusicDrainPosted.set(false);
            if (mMusicFrame.get() != null) scheduleIntegratedMusicDrain();
        }
    }

    private void runCaptureLoop(AudioRecord record, int generation) {
        int hopSize = Math.round(record.getSampleRate() / (float) FPS); short[] hop = new short[hopSize];
        Log.d(TAG, "Entering capture loop with hopSize: " + hopSize);
        while (mCapturing && generation == mMusicGeneration.get()) {
            int read = record.read(hop, 0, hopSize, AudioRecord.READ_BLOCKING);
            if (read < 0) {
                Log.e(TAG, "AudioRecord.read() error: " + read);
                break; // Any terminal read failure leaves outputs off; restart explicitly.
            }
            if (read == 0) continue;
            if (!mCapturing || generation != mMusicGeneration.get()) break;
            
            sendPcmToPc(hop, read);
            int frameConfigVersion = mPresetConfigVersion.get();
            AudioProcessor.VisualizerConfig frameConfig = mVisualizerConfig;
            AudioProcessor.AudioFrameResult result = mAudioProcessor.processAudioFrame(hop, read, frameConfig, mHapticEnabled ? mHapticRange : null, mFlashlightEnabled ? mFlashlightRange : null, true);
            if (result == null) continue;
            if (!mCapturing || generation != mMusicGeneration.get()) break;
            PendingFrame frame = new PendingFrame(result.uniqueMagnitudes, result.rawFFT, result.decayedFFT, result.hapticPeak, result.uiPeak, result.flashlightPeak, frameConfig, frameConfigVersion, generation, SystemClock.elapsedRealtime() + mLatencyCompensationMs);
            enqueuePendingFrame(frame);
        }
        Log.d(TAG, "Exited capture loop");
    }

    private volatile boolean mPcStreamEnabled = false;
    private volatile String mPcStreamTargetIp = "";
    private volatile InetAddress mPcStreamTargetAddr = null;
    private volatile DatagramSocket mPcStreamSocket = null;
    private final Object mPcStreamLock = new Object();
    private static final int PC_STREAM_PORT = 12347;
    public static final kotlinx.coroutines.flow.MutableStateFlow<Integer> sPcPacketsSent = kotlinx.coroutines.flow.StateFlowKt.MutableStateFlow(0);
    public kotlinx.coroutines.flow.StateFlow<Integer> pcPacketsSentFlow() { return sPcPacketsSent; }

    public void setPcStreamEnabled(boolean enabled) {
        synchronized (mPcStreamLock) {
            mPcStreamEnabled = enabled && mPcStreamTargetAddr != null &&
                    com.glyphix.app.logic.terms.TermsStore.hasAccepted(this);
            // Do not restore an audio transmission automatically on the next launch.
            getSharedPreferences(APP_PREFS_NAME, MODE_PRIVATE).edit().remove("pc_stream_enabled").apply();
            if (!mPcStreamEnabled && mPcStreamSocket != null) {
                mPcStreamSocket.close();
                mPcStreamSocket = null;
            }
        }
    }

    public boolean getPcStreamEnabled() { return mPcStreamEnabled; }

    public static String sanitizeIpAddress(String input) {
        return com.glyphix.app.logic.network.LocalPcAddress.valid(input) ? input.trim() : "";
    }

    public void setPcStreamTargetIp(String ip) {
        final String cleanIp = sanitizeIpAddress(ip);
        synchronized (mPcStreamLock) {
            if (cleanIp.equals(mPcStreamTargetIp)) return;
            // Editing/discovering a new destination invalidates prior consent.
            setPcStreamEnabled(false);
            mPcStreamTargetIp = cleanIp;
            mPcStreamTargetAddr = null;
            byte[] raw = com.glyphix.app.logic.network.LocalPcAddress.parse(cleanIp);
            if (raw != null) {
                try { mPcStreamTargetAddr = InetAddress.getByAddress(raw); }
                catch (java.net.UnknownHostException ignored) {}
            }
            getSharedPreferences(APP_PREFS_NAME, MODE_PRIVATE).edit().putString("pc_stream_target_ip", cleanIp).apply();
        }
    }

    public String getPcStreamTargetIp() { return mPcStreamTargetIp; }

    private void sendPcmToPc(short[] pcm, int samples) {
        if (pcm == null || samples <= 0 || samples > pcm.length || samples > 32753) return;
        synchronized (mPcStreamLock) {
            if (!mPcStreamEnabled || mPcStreamTargetAddr == null || !mCapturing) return;
            try {
                if (mPcStreamSocket == null || mPcStreamSocket.isClosed()) {
                    mPcStreamSocket = new DatagramSocket();
                    mPcStreamSocket.setSendBufferSize(64 * 1024);
                }
                int byteCount = samples * 2;
                byte[] buf = new byte[byteCount];
                for (int i = 0; i < samples; i++) {
                    buf[i * 2] = (byte) (pcm[i] & 0xFF);
                    buf[i * 2 + 1] = (byte) ((pcm[i] >> 8) & 0xFF);
                }
                DatagramPacket packet = new DatagramPacket(buf, byteCount, mPcStreamTargetAddr, PC_STREAM_PORT);
                mPcStreamSocket.send(packet);
                sPcPacketsSent.setValue(sPcPacketsSent.getValue() + 1);
            } catch (Exception ignored) {}
        }
    }

    public void discoverPcCompanion(Consumer<String> onFound) {
        new Thread(() -> {
            DatagramSocket socket = null;
            try {
                socket = new DatagramSocket();
                socket.setBroadcast(true);
                socket.setSoTimeout(350);

                Set<String> localIps = new HashSet<>();
                localIps.add("127.0.0.1");
                localIps.add("0.0.0.0");
                try {
                    Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
                    while (interfaces.hasMoreElements()) {
                        NetworkInterface iface = interfaces.nextElement();
                        Enumeration<InetAddress> addresses = iface.getInetAddresses();
                        while (addresses.hasMoreElements()) {
                            InetAddress addr = addresses.nextElement();
                            localIps.add(addr.getHostAddress());
                        }
                    }
                } catch (Exception ignored) {}

                ArrayList<InetAddress> broadcastAddrs = new ArrayList<>();
                try {
                    broadcastAddrs.add(InetAddress.getByName("255.255.255.255"));
                } catch (Exception ignored) {}

                try {
                    Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
                    while (interfaces.hasMoreElements()) {
                        NetworkInterface iface = interfaces.nextElement();
                        if (iface.isLoopback() || !iface.isUp()) continue;
                        for (java.net.InterfaceAddress ifaceAddr : iface.getInterfaceAddresses()) {
                            InetAddress bcast = ifaceAddr.getBroadcast();
                            if (bcast != null && !broadcastAddrs.contains(bcast)) {
                                broadcastAddrs.add(bcast);
                            }
                        }
                    }
                } catch (Exception ignored) {}

                byte[] req = "GLYPHIX_PHONE_DISCOVERY_REQUEST".getBytes(StandardCharsets.UTF_8);
                byte[] buf = new byte[1024];
                DatagramPacket resp = new DatagramPacket(buf, buf.length);
                String foundPcIp = null;

                long startTime = SystemClock.elapsedRealtime();
                while (SystemClock.elapsedRealtime() - startTime < 4000 && foundPcIp == null) {
                    for (InetAddress bcast : broadcastAddrs) {
                        try {
                            DatagramPacket p = new DatagramPacket(req, req.length, bcast, DISCOVERY_PORT);
                            socket.send(p);
                        } catch (Exception ignored) {}
                    }

                    long listenUntil = SystemClock.elapsedRealtime() + 600;
                    while (SystemClock.elapsedRealtime() < listenUntil && foundPcIp == null) {
                        try {
                            resp.setLength(buf.length);
                            socket.receive(resp);
                            String senderIp = resp.getAddress().getHostAddress();
                            if (senderIp == null || localIps.contains(senderIp) || resp.getAddress().isLoopbackAddress()) {
                                continue;
                            }
                            String msg = new String(resp.getData(), 0, resp.getLength(), StandardCharsets.UTF_8).trim();
                            if (msg.contains("GLYPHIX_PC_DISCOVERY_RESPONSE") || msg.startsWith("GLYPHIX_PC")) {
                                if (msg.contains(":")) {
                                    String candidate = sanitizeIpAddress(msg.substring(msg.indexOf(":") + 1));
                                    if (!candidate.isEmpty() && !candidate.equalsIgnoreCase("Unknown") && !localIps.contains(candidate)) {
                                        foundPcIp = candidate;
                                    }
                                }
                                if (foundPcIp == null) {
                                    foundPcIp = senderIp;
                                }
                                break;
                            }
                        } catch (java.net.SocketTimeoutException e) {
                            break;
                        } catch (Exception e) {
                            break;
                        }
                    }
                    if (foundPcIp != null) break;
                    try { Thread.sleep(150); } catch (Exception ignored) {}
                }

                final String finalPcIp = foundPcIp;
                if (mMainHandler != null && onFound != null) {
                    mMainHandler.post(() -> onFound.accept(finalPcIp));
                }
            } catch (Exception e) {
                Log.e(TAG, "PC Discovery error", e);
                if (mMainHandler != null && onFound != null) {
                    mMainHandler.post(() -> onFound.accept(null));
                }
            } finally {
                if (socket != null && !socket.isClosed()) {
                    try { socket.close(); } catch (Exception ignored) {}
                }
            }
        }, "PcDiscoveryThread").start();
    }

    private void turnOffGlyphs() {
        if (mGM != null && mSessionOpen && mGlyphRegistered) {
            int count = resolveHardwareChannelCount();
            if (count <= 0) count = resolveGlyphCount();
            if (count > 0) try { mGM.setFrameColors(new int[count]); } catch (Throwable ignored) {}
            try { mGM.turnOff(); } catch (Throwable ignored) {}
        }
        if (mGMM != null && mMatrixRegistered) {
            int size = DeviceProfile.getMatrixWidth(mSelectedDevice) * DeviceProfile.getMatrixHeight(mSelectedDevice);
            if (size > 0) try { mGMM.setAppMatrixFrame(new int[size]); } catch (Throwable ignored) {}
        }
    }

    private void openGlyphSessionLocked() {
        synchronized (mGlyphLock) {
            if (mGM == null || !mGlyphServiceConnected || !mGlyphRegistered || mSessionOpen) return;
            try {
                mGM.openSession();
                mSessionOpen = true;
                Log.i(TAG, "Glyph hardware session opened cleanly");
            } catch (Throwable e) {
                mSessionOpen = false;
                Log.e(TAG, "Failed to open Glyph session", e);
            }
        }
    }

    private void ensureGlyphSession() {
        ensureGlyphManagerInitialized();
        if (mGM == null || mSessionOpen) return;
        if (!mGlyphServiceConnected) {
            // Wait for onServiceConnected() callback; NEVER prematurely mark mSessionOpen = true!
            return;
        }
        if (!mGlyphRegistered) {
            mGlyphRegistered = registerGlyphManager();
            sGlyphHardwareReady.setValue(mGlyphRegistered);
        }
        if (mGlyphRegistered) {
            openGlyphSessionLocked();
        }
    }

    private void clearGlyphSession() {
        synchronized (mGlyphLock) {
            try {
                turnOffGlyphs();
                if (mGM != null && mSessionOpen) {
                    try { mGM.closeSession(); } catch (Throwable ignored) {}
                    mSessionOpen = false;
                }
                if (mGMM != null && mMatrixRegistered) {
                    try { mGMM.closeAppMatrix(); } catch (Throwable ignored) {}
                }
            } catch (Throwable ignored) {}
        }
    }

    private boolean canPushGlyphFrames() {
        if (DeviceProfile.isActualDevicePreviewOnlyLite()) return false;
        if (mSelectedDevice == DeviceProfile.DEVICE_UNKNOWN) return false;
        if (DeviceProfile.getMatrixWidth(mSelectedDevice) > 0) return mGMM != null && mMatrixServiceConnected && mMatrixRegistered;
        if (mGM != null && mGlyphServiceConnected && !mSessionOpen) ensureGlyphSession();
        return mGM != null && mGlyphServiceConnected && mGlyphRegistered && mSessionOpen;
    }

    private void ensureVisualizerConfigLoaded() {
        if (mVisualizerConfig == null) {
            try {
                refreshPresetCatalog();
                if (!mAvailablePresetKeys.isEmpty()) {
                    if (mPresetKey == null || mPresetKey.isEmpty()) {
                        mPresetKey = chooseDefaultPresetKey(phoneModelForDevice(mSelectedDevice), mAvailablePresetKeys);
                    }
                    mVisualizerConfig = loadVisualizerConfig(mPresetKey, mCurrentSampleRate);
                    mPresetConfigVersion.incrementAndGet();
                    resetVisualizerState();
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to load visualizer config synchronously", e);
            }
        }
    }

    private int resolveGlyphCount() { return mVisualizerConfig != null ? mVisualizerConfig.zones.length : DeviceProfile.getLedCount(mSelectedDevice); }

    private Notification buildNotification() {
        ensureNotificationChannel(); SharedPreferences appPrefs = getSharedPreferences(APP_PREFS_NAME, MODE_PRIVATE); String buttonSet = appPrefs.getString("notification_button_set", "presets"); PendingIntent contentIntent = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT); String content = (mMaxBrightness > 0 && mVisualizerConfig != null ? mVisualizerConfig.description + " • " : "") + formatDuration(getCaptureDurationMs()); NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID).setContentTitle("Glyph Visualizer").setContentText(content).setSmallIcon(com.glyphix.app.R.drawable.ic_notif_monochrome).setContentIntent(contentIntent).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).setCategory(NotificationCompat.CATEGORY_SERVICE).setOnlyAlertOnce(true).setOngoing(true).setSilent(true);
        if ("controls".equals(buttonSet)) {
            builder.addAction(0, mMaxBrightness > 0 ? "GLYPHS" : "glyphs", PendingIntent.getService(this, 10, new Intent(this, AudioCaptureService.class).setAction(ACTION_TOGGLE_GLYPHS), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            builder.addAction(0, mHapticEnabled ? "HAPTICS" : "haptics", PendingIntent.getService(this, 11, new Intent(this, AudioCaptureService.class).setAction(ACTION_TOGGLE_HAPTICS), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            if (mFlashlightEnabled) {
                builder.addAction(0, "Stop torch", PendingIntent.getService(this, 12, new Intent(this, AudioCaptureService.class).setAction(ACTION_TOGGLE_TORCH), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            } else {
                builder.addAction(0, "Torch settings", contentIntent);
            }
        } else {
            builder.addAction(android.R.drawable.ic_media_previous, "Prev", PendingIntent.getService(this, 2, new Intent(this, AudioCaptureService.class).setAction(ACTION_PREV_PRESET), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            builder.addAction(android.R.drawable.ic_media_pause, "Stop", PendingIntent.getService(this, 1, createStopIntent(this), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            builder.addAction(android.R.drawable.ic_media_next, "Next", PendingIntent.getService(this, 3, new Intent(this, AudioCaptureService.class).setAction(ACTION_NEXT_PRESET), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        }
        return builder.build();
    }

    private String formatDuration(long ms) { long s = (ms / 1000) % 60; long m = (ms / 60000) % 60; long h = (ms / 3600000); return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, s) : String.format(Locale.US, "%02d:%02d", m, s); }

    private void ensureNotificationChannel() { NotificationManager nm = getSystemService(NotificationManager.class); if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) nm.createNotificationChannel(new NotificationChannel(CHANNEL_ID, "Glyph Visualizer", NotificationManager.IMPORTANCE_LOW)); }

    private void refreshNotification() { if (mCapturing) { NotificationManager nm = getSystemService(NotificationManager.class); if (nm != null) nm.notify(NOTIF_ID, buildNotification()); } }

    private void updateOverlayVisibility() {
        mMainHandler.post(() -> {
            if (mWindowManager == null) mWindowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
            float density = getResources().getDisplayMetrics().density;
            if (mEdgeVisualizerEnabled && mCapturing) {
                if (mEdgeVisualizerView == null) {
                    mEdgeVisualizerView = new EdgeVisualizerView(this);
                    WindowManager.LayoutParams params = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
                    params.gravity = Gravity.TOP | Gravity.START;
                    if (Build.VERSION.SDK_INT >= 30) params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                    else if (Build.VERSION.SDK_INT >= 28) params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                    try { mWindowManager.addView(mEdgeVisualizerView, params); } catch (Exception ignored) {}
                }
                int thicknessPx = Math.round(mEdgeThickness * density);
                float cornerRadiusPx = mEdgeCornerRadius * density;
                mEdgeVisualizerView.setThickness(thicknessPx); mEdgeVisualizerView.setSensitivity(mEdgeSensitivity); mEdgeVisualizerView.setBarCounts(mEdgeBarCountHoriz, mEdgeBarCountVert); mEdgeVisualizerView.setTopEnabled(mEdgeTopEnabled); mEdgeVisualizerView.setBottomEnabled(mEdgeBottomEnabled); mEdgeVisualizerView.setScreenRadius(cornerRadiusPx);
            } else if (mEdgeVisualizerView != null) { try { mWindowManager.removeView(mEdgeVisualizerView); } catch (Exception ignored) {} mEdgeVisualizerView = null; }
            if (mOverlayEnabled && mCapturing) {
                int overlayWidthPx = Math.round(mOverlayWidth * density);
                int overlayHeightPx = Math.round((mOverlayHeight + mOverlayHeightBottom) * density);
                int overlayYOffsetPx = Math.round(mOverlayYOffset * density);
                if (mOverlayView == null) {
                    mOverlayView = new VisualizerOverlayView(this);
                    WindowManager.LayoutParams params = new WindowManager.LayoutParams(overlayWidthPx, overlayHeightPx, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
                    params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL; params.y = overlayYOffsetPx;
                    try { mWindowManager.addView(mOverlayView, params); } catch (Exception ignored) {}
                } else {
                    WindowManager.LayoutParams params = (WindowManager.LayoutParams) mOverlayView.getLayoutParams();
                    params.width = overlayWidthPx; params.height = overlayHeightPx; params.y = overlayYOffsetPx;
                    try { mWindowManager.updateViewLayout(mOverlayView, params); } catch (Exception ignored) {}
                }
                mOverlayView.setOpacity(mOverlayOpacity); mOverlayView.setTopEnabled(mOverlayTopEnabled); mOverlayView.setBottomEnabled(mOverlayBottomEnabled); mOverlayView.setHeights(Math.round(mOverlayHeight * density), Math.round(mOverlayHeightBottom * density)); mOverlayView.setTopSensitivity(mOverlaySensitivity); mOverlayView.setBottomSensitivity(mOverlaySensitivityBottom);
            } else if (mOverlayView != null) { try { mWindowManager.removeView(mOverlayView); } catch (Exception ignored) {} mOverlayView = null; }
            if (mLensVisualizerEnabled && mCapturing) {
                if (mLensVisualizerView == null) {
                    mLensVisualizerView = new LensVisualizerView(this);
                    WindowManager.LayoutParams params = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
                    params.gravity = Gravity.TOP | Gravity.START;
                    if (Build.VERSION.SDK_INT >= 30) params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                    else if (Build.VERSION.SDK_INT >= 28) params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                    try { mWindowManager.addView(mLensVisualizerView, params); } catch (Exception ignored) {}
                }
                mLensVisualizerView.setRadius(mLensVisualizerRadius * density); mLensVisualizerView.setBarWidth(mLensVisualizerBarWidth * density); mLensVisualizerView.setMaxHeight(mLensVisualizerMaxHeight * density); mLensVisualizerView.setBarCount(mLensVisualizerBarCount); mLensVisualizerView.setSensitivity(mLensVisualizerSensitivity); mLensVisualizerView.setXPosition(mLensVisualizerX); mLensVisualizerView.setYPosition(mLensVisualizerY);
            } else if (mLensVisualizerView != null) { try { mWindowManager.removeView(mLensVisualizerView); } catch (Exception ignored) {} mLensVisualizerView = null; }
            updateVisualizerService();
        });
    }

    private void requestTileRefresh() { TileService.requestListeningState(this, new ComponentName(this, "com.glyphix.app.service.VisualizerTileService")); TileService.requestListeningState(this, new ComponentName(this, "com.glyphix.app.service.HapticsTileService")); }

    public static void requestWidgetRefresh(Context context) { Intent intent = new Intent("com.glyphix.app.REFRESH_WIDGET"); intent.setPackage(context.getPackageName()); context.sendBroadcast(intent); }

    private void requestWidgetRefresh() { requestWidgetRefresh(this); }

    public static int loadLatencyCompensationMs(Context context, int device) { return getPreferences(context).getInt("latency_device_" + device, 0); }
    public static int loadLatencyCompensationMs(Context context, int device, String routeKey) { if (routeKey == null || routeKey.isEmpty()) return loadLatencyCompensationMs(context, device); return getPreferences(context).getInt("latency_route_" + device + "_" + routeKey, loadLatencyCompensationMs(context, device)); }
    public static float loadGamma(Context context) { return getPreferences(context).getFloat("gamma", 2.2f); }
    private static SharedPreferences getPreferences(Context context) { return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE); }

    public static boolean isHapticEnabledGlobal(Context context) { return context.getSharedPreferences(APP_PREFS_NAME, MODE_PRIVATE).getBoolean("haptic_motor_enabled", false); }

    public static Intent createStopIntent(Context context) { Intent intent = new Intent(context, AudioCaptureService.class); intent.setAction(ACTION_STOP); return intent; }

    private void refreshPresetCatalog() throws IOException, JSONException {
        JSONObject root = loadZonesConfigRoot(this);
        mAvailablePresetKeys = getPresetKeysForPhoneModel(root, phoneModelForDevice(mSelectedDevice));
        if (mAvailablePresetKeys.isEmpty()) mAvailablePresetKeys = getAllPresetKeys(root);
        List<PresetInfo> infos = buildPresetInfos(root, mAvailablePresetKeys);
        AutoPresetEngine.getInstance().setAvailablePresets(infos);
    }

    private AudioProcessor.VisualizerConfig loadVisualizerConfig(String presetKey, int sampleRate) throws IOException, JSONException {
        JSONObject root = loadZonesConfigRoot(this);
        String effectiveKey = presetKey;
        JSONObject preset = (effectiveKey != null && !effectiveKey.isEmpty() && !"Default".equalsIgnoreCase(effectiveKey))
                ? root.optJSONObject(effectiveKey) : null;
        if (preset == null || preset.optJSONArray("zones") == null) {
            if (mAvailablePresetKeys.isEmpty()) refreshPresetCatalog();
            effectiveKey = chooseDefaultPresetKey(phoneModelForDevice(mSelectedDevice), mAvailablePresetKeys);
            preset = root.optJSONObject(effectiveKey);
            if (preset == null) {
                List<String> all = getAllPresetKeys(root);
                for (String candidate : all) {
                    JSONObject obj = root.optJSONObject(candidate);
                    if (obj != null && obj.optJSONArray("zones") != null) {
                        effectiveKey = candidate;
                        preset = obj;
                        break;
                    }
                }
            }
            if (preset == null) throw new JSONException("No valid presets in zones.config");
            mPresetKey = effectiveKey;
        }
        JSONArray zonesArray = preset.optJSONArray("zones");
        if (zonesArray == null || zonesArray.length() == 0) throw new JSONException("No zones");
        double decayAlpha = preset.has("decay-alpha") ? preset.optDouble("decay-alpha", 0.8) : root.optDouble("decay-alpha", 0.8);
        AudioProcessor.ZoneSpec[] zones = parseZoneSpecs(zonesArray);
        return buildVisualizerConfig(effectiveKey, preset.optString("description", effectiveKey), decayAlpha, zones);
    }

    private AudioProcessor.VisualizerConfig buildVisualizerConfig(String presetKey, String description, double decayAlpha, AudioProcessor.ZoneSpec[] zones) {
        float adjustedDecay = 0.86f + ((float) decayAlpha / 10f); List<float[]> uniquePairs = new ArrayList<>(); Set<String> seenPairs = new HashSet<>();
        for (AudioProcessor.ZoneSpec zone : zones) { String key = String.format(Locale.US, "%.4f|%.4f", zone.lowHz, zone.highHz); if (seenPairs.add(key)) uniquePairs.add(new float[]{zone.lowHz, zone.highHz}); }
        uniquePairs.sort((left, right) -> Float.compare(left[0], right[0])); AudioProcessor.FrequencyRange[] uniqueRanges = new AudioProcessor.FrequencyRange[uniquePairs.size()];
        for (int i = 0; i < uniquePairs.size(); i++) uniqueRanges[i] = new AudioProcessor.FrequencyRange(uniquePairs.get(i)[0], uniquePairs.get(i)[1]);
        int[][] zoneToRangeIndices = new int[zones.length][];
        for (int z = 0; z < zones.length; z++) { ArrayList<Integer> overlaps = new ArrayList<>(); for (int r = 0; r < uniqueRanges.length; r++) if (!(uniqueRanges[r].highHz < zones[z].lowHz || uniqueRanges[r].lowHz > zones[z].highHz)) overlaps.add(r); int[] mapping = new int[overlaps.size()]; for (int i = 0; i < overlaps.size(); i++) mapping[i] = overlaps.get(i); zoneToRangeIndices[z] = mapping; }
        return new AudioProcessor.VisualizerConfig(presetKey, description, adjustedDecay, zones, uniqueRanges, zoneToRangeIndices);
    }

    private AudioProcessor.ZoneSpec[] parseZoneSpecs(JSONArray zonesArray) throws JSONException {
        AudioProcessor.ZoneSpec[] zones = new AudioProcessor.ZoneSpec[zonesArray.length()];
        for (int i = 0; i < zonesArray.length(); i++) { JSONArray zoneArray = zonesArray.getJSONArray(i); float lowHz = (float) zoneArray.getDouble(0); float highHz = (float) zoneArray.getDouble(1); zones[i] = new AudioProcessor.ZoneSpec(Math.min(lowHz, highHz), Math.max(lowHz, highHz), parseOptionalPercent(zoneArray, 3), parseOptionalPercent(zoneArray, 4)); }
        return zones;
    }

    private static String chooseDefaultPresetKey(String phoneModel, List<String> presetKeys) {
        if (presetKeys == null || presetKeys.isEmpty()) return DEFAULT_PRESET_KEY;
        List<String> prefs = switch (phoneModel) {
            case "PHONE1" -> Arrays.asList("np1", "np1b", "np1s");
            case "PHONE2" -> Arrays.asList("np2", "np2b");
            case "PHONE2A" -> Arrays.asList("np2a", "np2a-bass");
            case "PHONE3A" -> Arrays.asList("np3a", "np3a-bars", "np3as");
            case "PHONE3" -> Collections.singletonList("np3test");
            case "PHONE4A" -> Arrays.asList("np4a", "np4a-bass");
            case "PHONE4A_PRO" -> Arrays.asList("np4ap-spectrum", "np4ap-test");
            case "PHONE4B" -> Collections.singletonList("np4b");
            default -> Collections.emptyList();
        };
        for (String p : prefs) if (presetKeys.contains(p)) return p;
        return presetKeys.get(0);
    }

    private static String phoneModelForDevice(int device) { return switch (device) { case DeviceProfile.DEVICE_NP1 -> "PHONE1"; case DeviceProfile.DEVICE_NP2 -> "PHONE2"; case DeviceProfile.DEVICE_NP2A -> "PHONE2A"; case DeviceProfile.DEVICE_NP3A, DeviceProfile.DEVICE_NP3APRO -> "PHONE3A"; case DeviceProfile.DEVICE_NP4A -> "PHONE4A"; case DeviceProfile.DEVICE_NP4APRO -> "PHONE4A_PRO"; case DeviceProfile.DEVICE_NP3 -> "PHONE3"; case DeviceProfile.DEVICE_NP4B -> "PHONE4B"; default -> "UNKNOWN"; }; }

    public static String loadZonesConfigVersion(Context context) { try { return loadZonesConfigRoot(context).optString("version", "Unknown"); } catch (Exception e) { return "Unknown"; } }
    private static JSONObject loadZonesConfigRoot(Context context) throws IOException, JSONException { return new JSONObject(loadZonesConfigText(context)); }
    public static String loadZonesConfigText(Context context) throws IOException {
        File file = new File(context.getFilesDir(), "zones.config");
        if (file.isFile()) {
            try (FileInputStream is = new FileInputStream(file)) {
                String cached = readFully(is);
                // Supersede legacy 1.0.0 3-zone stub automatically on upgrade
                try {
                    String ver = new JSONObject(cached).optString("version", "");
                    if (!"1.0.0".equals(ver) && !ver.contains(".simple")) {
                        return normalizeLegacyBarPresets(cached);
                    }
                    file.delete();
                } catch (Exception ignored) {
                    file.delete();
                }
            }
        }
        try (InputStream is = context.getAssets().open("zones.config")) { return normalizeLegacyBarPresets(readFully(is)); }
    }
    /** Migrate cached and remote bar presets that previously included the recording indicator. */
    private static String normalizeLegacyBarPresets(String text) {
        try {
            JSONObject root = new JSONObject(text);
            Iterator<String> keys = root.keys();
            boolean updated = false;
            while (keys.hasNext()) {
                String key = keys.next();
                JSONObject preset = root.optJSONObject(key);
                if (preset == null) continue;
                String model = preset.optString("phone_model");
                int count = "PHONE4A".equalsIgnoreCase(model) ? 6 : "PHONE4B".equalsIgnoreCase(model) ? 4 : 0;
                JSONArray previous = preset.optJSONArray("zones");
                if (count == 0 || previous == null || previous.length() <= count) continue;
                JSONArray supported = new JSONArray();
                for (int i = 0; i < count; i++) {
                    JSONArray z = previous.optJSONArray(i);
                    if (z == null) { supported.put(previous.get(i)); continue; }
                    JSONArray copy = new JSONArray(z.toString());
                    copy.put(2, "Zone " + (i + 1));
                    if (i == count - 1 && key.endsWith("-red")) {
                        copy = new JSONArray().put(60).put(120).put("Zone " + count + " (Bass)");
                    }
                    supported.put(copy);
                }
                preset.put("zones", supported);
                if (key.endsWith("-red")) preset.put("preset_name", "Bass light");
                preset.put("description", preset.optString("preset_name", "Spectrum") + " for the " + count + " supported Glyph Bar channels.");
                updated = true;
            }
            return updated ? root.toString() : text;
        } catch (JSONException ignored) { return text; }
    }

    private static String readFully(InputStream is) throws IOException { ByteArrayOutputStream os = new ByteArrayOutputStream(); byte[] buf = new byte[4096]; int r; while ((r = is.read(buf)) != -1) os.write(buf, 0, r); return os.toString("UTF-8"); }

    private static List<String> getAllPresetKeys(JSONObject root) {
        ArrayList<String> res = new ArrayList<>();
        JSONArray names = root.names();
        if (names != null) {
            for (int i = 0; i < names.length(); i++) {
                String key = names.optString(i, "");
                JSONObject p = root.optJSONObject(key);
                JSONArray zones = p != null ? p.optJSONArray("zones") : null;
                if (zones != null && zones.length() > 0) {
                    res.add(key);
                }
            }
        }
        Collections.sort(res);
        return res;
    }
    private static List<PresetInfo> buildPresetInfos(JSONObject root, List<String> keys) {
        ArrayList<PresetInfo> res = new ArrayList<>();
        for (String key : keys) {
            JSONObject p = root.optJSONObject(key);
            JSONArray zones = p != null ? p.optJSONArray("zones") : null;
            if (p != null && zones != null && zones.length() > 0) {
                res.add(new PresetInfo(key, p.optString("description", key)));
            }
        }
        return res;
    }
    private static boolean isPhoneModelMatching(String targetModel, String presetModel) {
        if (targetModel == null || presetModel == null) return false;
        if (targetModel.equalsIgnoreCase(presetModel)) return true;
        String t = targetModel.toUpperCase().replaceAll("[^A-Z0-9]", "");
        String p = presetModel.toUpperCase().replaceAll("[^A-Z0-9]", "");
        if (t.equals(p)) return true;
        if (t.replace("NOTHING", "").equals(p.replace("NOTHING", ""))) return true;
        return false;
    }
    private static List<String> getPresetKeysForPhoneModel(JSONObject root, String phoneModel) {
        ArrayList<String> res = new ArrayList<>();
        if ("UNKNOWN".equals(phoneModel)) return res;
        JSONArray names = root.names();
        if (names != null) {
            for (int i = 0; i < names.length(); i++) {
                String key = names.optString(i, "");
                JSONObject p = root.optJSONObject(key);
                JSONArray zones = p != null ? p.optJSONArray("zones") : null;
                if (p != null && zones != null && zones.length() > 0 && isPhoneModelMatching(phoneModel, p.optString("phone_model", ""))) {
                    res.add(key);
                }
            }
        }
        Collections.sort(res);
        return res;
    }
    private static float parseOptionalPercent(JSONArray arr, int idx) { if (idx >= arr.length()) return Float.NaN; Object r = arr.opt(idx); if (r == null || r == JSONObject.NULL) return Float.NaN; try { float v; if (r instanceof Number n) v = n.floatValue(); else { String t = String.valueOf(r).trim(); if (t.endsWith("%")) t = t.substring(0, t.length() - 1).trim(); v = Float.parseFloat(t); } if (v >= 0f && v <= 1f) v *= 100f; return v; } catch (Exception ignored) { return Float.NaN; } }
    private void refreshLatencyForCurrentAudioRoute() {}
    public static boolean hasHapticMotor(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) { VibratorManager vm = (VibratorManager) context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE); return vm != null && vm.getDefaultVibrator().hasVibrator(); }
        Vibrator v = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE); return v != null && v.hasVibrator();
    }
    public static boolean hasFlashlight(Context context) { return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH); }
    private AudioRouteInfo resolveCurrentAudioRoute() { return null; }
    private void applyPresetSelection(String presetKey) { mPresetKey = presetKey; reloadConfig(); }
    public void setPreset(String preset) { mPresetKey = preset; restartCapture(); }
    private int clampGlyphBrightness(int b) { return Math.max(0, Math.min(4095, b)); }
    private void resetVisualizerState() { if (mGlyphRenderer != null) mGlyphRenderer.resetState(mVisualizerConfig); }
}

package com.lumahome.launcher;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Global Liquid Glass Quick Settings overlay service.
 * Intercepts the physical remote Settings key (4077 / KEYCODE_SETTINGS / 312) across ANY running
 * application when the stock Google TV launcher dashboard (com.google.android.apps.tv.launcherx)
 * is disabled (e.g. via Launcher Manager), and displays a right-side Liquid Glass Quick Settings
 * dashboard overlay on top of the active app.
 */
public final class QuickSettingsOverlayService extends AccessibilityService {
    private static final String TAG = "LumaQuickSettings";
    public static final String EXTRA_OPEN_LUMA_SETTINGS = "luma.extra.OPEN_LUMA_SETTINGS";
    public static final String EXTRA_OPEN_SCREENSAVER = "luma.extra.OPEN_SCREENSAVER";
    public static final String EXTRA_OPEN_INPUTS = "luma.extra.OPEN_INPUTS";

    private static volatile QuickSettingsOverlayService sInstance;
    static volatile boolean sKeyCaptureActive = false;
    private static Dialog sFallbackDialog;
    private static int sLastNavDir = 1;
    private static long sLastNavMs = 0L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService screenshotExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private WindowManager windowManager;
    private AudioManager audioManager;
    private View overlayRoot;
    private View panelCard;
    private View dimmerOverlayRoot;
    private boolean dimmerAttached;
    private static java.lang.ref.WeakReference<android.graphics.Bitmap> sLastExtractedBackdropRef;
    private static int sCachedBackdropPrimary;
    private static int sCachedBackdropSecondary;
    private boolean overlayShowing;
    private boolean capturingSnapshot;
    private boolean dismissing;
    private long lastToggleMs;
    private int lastMappedKeyCode = -1;
    private long lastMappedKeyMs = 0L;
    private String currentForegroundPackage = "com.lumahome.launcher";
    private String lastSnapshotPackage = "";
    private UiSoundEngine sfx;
    private LauncherStore store;
    private Typeface regularFont = Typeface.create("sans-serif", Typeface.NORMAL);
    private Typeface mediumFont = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private View volumeHudRoot;
    private View volumeHudPill;
    private boolean volumeHudShowing;
    private boolean volumeHudDismissing;
    private final int[] currentVolPct = new int[1];
    private final boolean[] currentVolMuted = new boolean[1];
    private View volumeIconView;
    private View volumeBarView;
    private TextView volumeTextView;
    private final Runnable hideVolumeHudRunnable = () -> hideVolumeHud(true);

    private int volumeRepeatDirection = 0;
    private long volumeRepeatStartTime = 0L;
    private final Runnable volumeRepeatRunnable = new Runnable() {
        @Override
        public void run() {
            if (volumeRepeatDirection == 0) return;
            handleVolumeStep(volumeRepeatDirection);
            long heldMs = android.os.SystemClock.uptimeMillis() - volumeRepeatStartTime;
            long nextInterval = heldMs > 900 ? 50L : 75L;
            handler.postDelayed(this, nextInterval);
        }
    };

    private void startVolumeRepeat(int direction) {
        stopVolumeRepeat();
        volumeRepeatDirection = direction;
        volumeRepeatStartTime = android.os.SystemClock.uptimeMillis();
        handler.postDelayed(volumeRepeatRunnable, 320);
    }

    private void stopVolumeRepeat() {
        volumeRepeatDirection = 0;
        handler.removeCallbacks(volumeRepeatRunnable);
    }

    private final BroadcastReceiver tclKeyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if ("tcl.sys.intent.action.USERSTATE_KEYDOWN".equals(action)) {
                int code = intent.getIntExtra("keycode", -1);
                if (isSettingsKey(code)) {
                    if (code == 4077 && isStockDashboardAvailable(QuickSettingsOverlayService.this)) {
                        return;
                    }
                    android.util.Log.i(TAG, "Received global TCL key broadcast (code=" + code + ") over pkg=" + currentForegroundPackage);
                    toggleOverlay();
                } else if (!sKeyCaptureActive && !overlayShowing) {
                    if (store == null) store = new LauncherStore(QuickSettingsOverlayService.this);
                    if (RemoteKeyMapper.isGlobalEnabled(store)) {
                        String mapped = RemoteKeyMapper.getMapping(store, code);
                        if (!mapped.isEmpty()) {
                            android.util.Log.i(TAG, "Global TCL mapped key (code=" + code + ") -> " + mapped);
                            executeMappedAction(code, mapped);
                        }
                    }
                }
            } else if ("android.media.VOLUME_CHANGED_ACTION".equals(action)
                    || "luma.intent.action.SHOW_VOLUME_HUD".equals(action)) {
                android.util.Log.i(TAG, "Received volume broadcast: " + action);
                if (store == null) store = new LauncherStore(QuickSettingsOverlayService.this);
                if (intent.hasExtra("orientation")) {
                    store.set("vol_orientation", intent.getStringExtra("orientation"));
                }
                if (intent.hasExtra("pos")) {
                    store.set("vol_pos", intent.getStringExtra("pos"));
                }
                if (store.flag("vol_hud_enabled", true) || "luma.intent.action.SHOW_VOLUME_HUD".equals(action)) {
                    handler.post(QuickSettingsOverlayService.this::showVolumeHud);
                }
            }
        }
    };

    public static QuickSettingsOverlayService getInstance() {
        return sInstance;
    }

    public static boolean isAccessibilityServiceEnabled(Context context) {
        if (sInstance != null) return true;
        if (context == null) return false;
        try {
            String component = new ComponentName(context.getPackageName(),
                    QuickSettingsOverlayService.class.getName()).flattenToString();
            String enabledServices = Settings.Secure.getString(
                    context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabledServices != null && enabledServices.contains(component)) {
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    public static void openAccessibilitySettings(Context context) {
        if (context == null) return;
        try {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Exception e) {
            try {
                Intent fallback = new Intent(Settings.ACTION_SETTINGS);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(fallback);
            } catch (Exception ignored) {}
        }
    }

    public static void showVolumeHudPreview(Context host) {
        if (host == null) return;
        ensureServiceEnabled(host);
        QuickSettingsOverlayService svc = sInstance;
        if (svc != null) {
            svc.handler.post(svc::showVolumeHud);
        } else {
            try {
                Intent i = new Intent("luma.intent.action.SHOW_VOLUME_HUD");
                i.setPackage(host.getPackageName());
                host.sendBroadcast(i);
            } catch (Exception ignored) {}
        }
    }

    public static boolean isSettingsKey(int code) {
        return code == 4077 // TCL Quick Menu / Settings button
                || code == KeyEvent.KEYCODE_SETTINGS
                || code == 312; // KEYCODE_QUICK_SETTINGS
    }

    public static boolean isStockDashboardAvailable(Context context) {
        if (context == null) return false;
        try {
            PackageManager pm = context.getPackageManager();
            int state = pm.getApplicationEnabledSetting("com.google.android.apps.tv.launcherx");
            if (state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                    || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED) {
                return false;
            }
            Intent dash = new Intent("android.app.action.TOGGLE_NOTIFICATION_HANDLER_PANEL");
            dash.setPackage("com.google.android.apps.tv.launcherx");
            ResolveInfo info = pm.resolveActivity(dash, 0);
            return info != null && info.activityInfo != null
                    && info.activityInfo.enabled
                    && info.activityInfo.applicationInfo != null
                    && info.activityInfo.applicationInfo.enabled;
        } catch (Exception e) {
            return false;
        }
    }

    public static void ensureServiceEnabled(Context context) {
        if (context == null) return;
        try {
            String component = new ComponentName(context.getPackageName(),
                    QuickSettingsOverlayService.class.getName()).flattenToString();
            String current = Settings.Secure.getString(
                    context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (current == null || current.trim().isEmpty()) {
                Settings.Secure.putString(
                        context.getContentResolver(),
                        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                        component);
            } else if (!current.contains(component)) {
                Settings.Secure.putString(
                        context.getContentResolver(),
                        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                        current + ":" + component);
            }
            Settings.Secure.putInt(
                    context.getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    1);
        } catch (SecurityException ignored) {
            // Normal if WRITE_SECURE_SETTINGS was not granted via ADB; service can still be enabled in Settings.
        } catch (Exception ignored) {}
    }

    public static boolean showOrToggle(Activity fallbackHost) {
        ensureServiceEnabled(fallbackHost);
        QuickSettingsOverlayService svc = sInstance;
        if (svc != null) {
            svc.handler.post(svc::toggleOverlay);
            return true;
        }
        if (fallbackHost != null && !fallbackHost.isFinishing()) {
            toggleFallbackDialog(fallbackHost);
            return true;
        }
        return false;
    }

    private static void toggleFallbackDialog(Activity host) {
        if (sFallbackDialog != null && sFallbackDialog.isShowing()) {
            try {
                sFallbackDialog.dismiss();
            } catch (Exception ignored) {}
            sFallbackDialog = null;
            return;
        }
        Dialog dialog = new Dialog(host, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        }
        LauncherStore store = new LauncherStore(host);
        UiSoundEngine sfx = new UiSoundEngine(host, store);
        Typeface reg = Typeface.create("sans-serif", Typeface.NORMAL);
        Typeface med = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                reg = host.getResources().getFont(host.getResources().getIdentifier("outfit_regular", "font", host.getPackageName()));
                med = host.getResources().getFont(host.getResources().getIdentifier("outfit_medium", "font", host.getPackageName()));
            } catch (Exception ignored) {}
        }
        final java.util.concurrent.atomic.AtomicBoolean sfxClosed = new java.util.concurrent.atomic.AtomicBoolean(false);
        Runnable closeSfx = () -> {
            if (sfxClosed.compareAndSet(false, true)) {
                sfx.close();
            }
        };
        final Dialog[] ref = new Dialog[]{dialog};
        dialog.setOnDismissListener(d -> {
            if (sFallbackDialog == d) sFallbackDialog = null;
            closeSfx.run();
        });
        Runnable dismissAction = () -> {
            if (ref[0] != null && ref[0].isShowing()) {
                try {
                    ref[0].dismiss();
                } catch (Exception ignored) {}
            }
            sFallbackDialog = null;
            closeSfx.run();
        };
        View content = buildDashboardView(host, store, sfx, reg, med, dismissAction);
        applyViewSoundPolicy(content);
        dialog.setContentView(content);
        if (dialog.getWindow() != null && dialog.getWindow().getDecorView() != null) {
            dialog.getWindow().getDecorView().setSoundEffectsEnabled(false);
        }
        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                    || keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    int dir = (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) ? View.FOCUS_LEFT
                            : (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) ? View.FOCUS_RIGHT
                            : (keyCode == KeyEvent.KEYCODE_DPAD_UP) ? View.FOCUS_UP : View.FOCUS_DOWN;
                    sLastNavDir = (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) ? 1 : -1;
                    sLastNavMs = android.os.SystemClock.uptimeMillis();
                    View cur = dialog.getCurrentFocus();
                    if (cur != null) {
                        if ((keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
                                && cur.getTag() instanceof InlineHorizontalHandler) {
                            if (((InlineHorizontalHandler) cur.getTag()).onHorizontalStep(keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1)) {
                                return true;
                            }
                        }
                        View next = null;
                        int nextId = (dir == View.FOCUS_DOWN) ? cur.getNextFocusDownId()
                                : (dir == View.FOCUS_UP) ? cur.getNextFocusUpId()
                                : (dir == View.FOCUS_LEFT) ? cur.getNextFocusLeftId()
                                : (dir == View.FOCUS_RIGHT) ? cur.getNextFocusRightId()
                                : View.NO_ID;
                        if (nextId != View.NO_ID && nextId != cur.getId()) {
                            View root = dialog.getWindow() != null ? dialog.getWindow().getDecorView() : cur.getRootView();
                            if (root != null) {
                                next = root.findViewById(nextId);
                            }
                        }
                        if (next == null) {
                            next = cur.focusSearch(dir);
                        }
                        if (next != null && next != cur) {
                            next.requestFocus(dir);
                        } else if (sfx != null) {
                            sfx.playDetent(0.72f, 50);
                        }
                    }
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                    View cur = dialog.getCurrentFocus();
                    if (cur != null) {
                        cur.callOnClick();
                    }
                }
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_UP && (keyCode == KeyEvent.KEYCODE_BACK || isSettingsKey(keyCode))) {
                sfx.playBack();
                dismissAction.run();
                return true;
            }
            return isSettingsKey(keyCode);
        });
        sFallbackDialog = dialog;
        dialog.show();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        store = new LauncherStore(this);
        sfx = new UiSoundEngine(this, store);
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                regularFont = getResources().getFont(getResources().getIdentifier("outfit_regular", "font", getPackageName()));
                mediumFont = getResources().getFont(getResources().getIdentifier("outfit_medium", "font", getPackageName()));
            } catch (Exception ignored) {}
        }
        try {
            IntentFilter filter = new IntentFilter("tcl.sys.intent.action.USERSTATE_KEYDOWN");
            filter.addAction("android.media.VOLUME_CHANGED_ACTION");
            filter.addAction("luma.intent.action.SHOW_VOLUME_HUD");
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(tclKeyReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(tclKeyReceiver, filter);
            }
        } catch (Exception e) {
            android.util.Log.w(TAG, "Failed to register tclKeyReceiver", e);
        }
        android.util.Log.i(TAG, "QuickSettingsOverlayService created");
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        sInstance = this;
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info == null) info = new AccessibilityServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            info.flags &= ~AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
            setServiceInfo(info);
        } catch (Exception e) {
            android.util.Log.w(TAG, "Failed to update service info flags", e);
        }
        android.util.Log.i(TAG, "QuickSettingsOverlayService connected and filtering key events");
        handler.post(() -> {
            if (store == null) store = new LauncherStore(this);
            int brightness = store.number("qs_brightness", 100);
            if (brightness < 100) {
                ensureDimmerOverlayAttached();
                applyDimmerAlpha(brightness, false);
            }
        });
    }

    private void ensureDimmerOverlayAttached() {
        if (dimmerAttached && dimmerOverlayRoot != null) return;
        if (windowManager == null) return;
        View scrim = new View(this);
        scrim.setBackgroundColor(0xFF000000);
        scrim.setAlpha(0f);
        scrim.setVisibility(View.GONE);
        scrim.setClickable(false);
        scrim.setFocusable(false);
        scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.setTitle("LumaBrightnessDimmer");
        try {
            windowManager.addView(scrim, lp);
            dimmerOverlayRoot = scrim;
            dimmerAttached = true;
        } catch (Exception e) {
            android.util.Log.w(TAG, "Failed to attach brightness dimmer overlay: " + e.getMessage());
        }
    }

    private void removeDimmerOverlay() {
        if (dimmerOverlayRoot != null && windowManager != null) {
            try {
                windowManager.removeViewImmediate(dimmerOverlayRoot);
            } catch (Exception ignored) {}
        }
        dimmerOverlayRoot = null;
        dimmerAttached = false;
    }

    private void applyDimmerAlpha(int pct, boolean animate) {
        int clamped = Math.max(10, Math.min(100, pct));
        if (clamped >= 100) {
            if (dimmerOverlayRoot != null) {
                dimmerOverlayRoot.animate().cancel();
                if (animate && dimmerOverlayRoot.getVisibility() == View.VISIBLE) {
                    dimmerOverlayRoot.animate()
                            .alpha(0f)
                            .setDuration(130)
                            .setInterpolator(new DecelerateInterpolator(1.3f))
                            .withEndAction(() -> {
                                if (dimmerOverlayRoot != null && dimmerOverlayRoot.getAlpha() <= 0.005f) {
                                    removeDimmerOverlay();
                                }
                            })
                            .start();
                } else {
                    removeDimmerOverlay();
                }
            }
            return;
        }
        ensureDimmerOverlayAttached();
        if (dimmerOverlayRoot == null) return;
        float dimFraction = (100f - clamped) / 90f;
        float targetAlpha = Math.max(0f, Math.min(0.78f, 0.78f * (float) Math.pow(dimFraction, 1.15)));
        if (dimmerOverlayRoot.getVisibility() != View.VISIBLE) {
            dimmerOverlayRoot.setAlpha(0f);
            dimmerOverlayRoot.setVisibility(View.VISIBLE);
        }
        dimmerOverlayRoot.animate().cancel();
        if (animate) {
            dimmerOverlayRoot.animate()
                    .alpha(targetAlpha)
                    .setDuration(110)
                    .setInterpolator(new DecelerateInterpolator(1.2f))
                    .start();
        } else {
            dimmerOverlayRoot.setAlpha(targetAlpha);
        }
    }

    public static void applyScreenBrightness(Context context, LauncherStore store, int pct, boolean animate) {
        int clamped = Math.max(10, Math.min(100, pct));
        if (store != null) {
            store.setNumber("qs_brightness", clamped);
            if (clamped <= 65) {
                store.setNumber("qs_brightness_night", clamped);
            }
        }
        QuickSettingsOverlayService svc = sInstance;
        if (svc != null) {
            svc.handler.post(() -> svc.applyDimmerAlpha(clamped, animate));
        } else if (context instanceof Activity) {
            try {
                Window w = ((Activity) context).getWindow();
                if (w != null) {
                    WindowManager.LayoutParams wlp = w.getAttributes();
                    wlp.screenBrightness = clamped >= 100
                            ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                            : Math.max(0.08f, clamped / 100f);
                    w.setAttributes(wlp);
                }
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event != null && event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence pkg = event.getPackageName();
            if (pkg != null && pkg.length() > 0) {
                String p = pkg.toString();
                if (!overlayShowing || !"com.lumahome.launcher".equals(p)) {
                    currentForegroundPackage = p;
                }
            }
        }
    }

    @Override
    public void onInterrupt() {
        // Feedback interruption requested by framework; keep user overlay intact.
    }

    @Override
    public void onDestroy() {
        hideOverlay(false);
        stopVolumeRepeat();
        hideVolumeHud(false);
        removeDimmerOverlay();
        try {
            unregisterReceiver(tclKeyReceiver);
        } catch (Exception ignored) {}
        screenshotExecutor.shutdownNow();
        if (sfx != null) {
            sfx.close();
            sfx = null;
        }
        if (sInstance == this) {
            sInstance = null;
        }
        super.onDestroy();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event == null) return false;
        int code = event.getKeyCode();

        boolean isVol = (code == KeyEvent.KEYCODE_VOLUME_UP
                || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE);
        if (isVol) {
            android.util.Log.i(TAG, "onKeyEvent volume: code=" + code + ", action=" + event.getAction() + ", repeat=" + event.getRepeatCount());
            if (store == null) store = new LauncherStore(this);
            if (store.flag("vol_hud_enabled", true)) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) {
                        if (code == KeyEvent.KEYCODE_VOLUME_UP) {
                            handleVolumeStep(AudioManager.ADJUST_RAISE);
                            startVolumeRepeat(AudioManager.ADJUST_RAISE);
                        } else if (code == KeyEvent.KEYCODE_VOLUME_DOWN) {
                            handleVolumeStep(AudioManager.ADJUST_LOWER);
                            startVolumeRepeat(AudioManager.ADJUST_LOWER);
                        } else {
                            handleVolumeStep(AudioManager.ADJUST_TOGGLE_MUTE);
                        }
                    }
                } else if (event.getAction() == KeyEvent.ACTION_UP) {
                    stopVolumeRepeat();
                }
                return true;
            }
        }

        if (!isSettingsKey(code)) {
            if (overlayShowing && code == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                    if (sfx != null) sfx.playBack();
                    hideOverlay(true);
                }
                return true;
            }
            if (!overlayShowing && !sKeyCaptureActive) {
                if (store == null) store = new LauncherStore(this);
                if (RemoteKeyMapper.isGlobalEnabled(store)) {
                    String mapped = RemoteKeyMapper.getMapping(store, code);
                    if (!mapped.isEmpty()) {
                        if (event.getAction() == KeyEvent.ACTION_DOWN) return true;
                        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                            android.util.Log.i(TAG, "Global mapped key intercepted (code=" + code + ") -> " + mapped);
                            executeMappedAction(code, mapped);
                        }
                        return true;
                    }
                }
            }
            return false;
        }

        // If our overlay is currently visible, pressing the Settings key toggles it closed.
        if (overlayShowing) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                if (sfx != null) sfx.playBack();
                hideOverlay(true);
            }
            return true;
        }

        // When the stock Google TV launcher is enabled, let the system DashboardHandler handle 4077.
        if (code == 4077 && isStockDashboardAvailable(this)) {
            return false;
        }

        // Stock Google TV launcher is disabled (e.g. Luma Home is set as default in Launcher Manager)
        // or a dedicated Settings key was pressed: intercept globally over ANY running app.
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            android.util.Log.i(TAG, "Global Settings key intercepted (code=" + code + "), toggling Liquid Glass Quick Settings");
            toggleOverlay();
            return true;
        }
        return true;
    }

    private void executeMappedAction(int keyCode, String mapped) {
        if (mapped == null || mapped.isEmpty()) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (keyCode == lastMappedKeyCode && (now - lastMappedKeyMs) < 420L) {
            return;
        }
        lastMappedKeyCode = keyCode;
        lastMappedKeyMs = now;
        if (store == null) store = new LauncherStore(this);
        if (RemoteKeyMapper.ACTION_QUICK_SETTINGS.equals(mapped)) {
            toggleOverlay();
            return;
        }
        if (RemoteKeyMapper.ACTION_TOGGLE_DIM.equals(mapped)) {
            int cur = store.number("qs_brightness", 100);
            int night = Math.max(15, Math.min(65, store.number("qs_brightness_night", 45)));
            int target = cur > 55 ? night : 100;
            applyScreenBrightness(this, store, target, true);
            if (sfx != null) sfx.playSelectAtPan(0.5f);
            return;
        }
        if (RemoteKeyMapper.ACTION_TOGGLE_SOUNDS.equals(mapped)) {
            boolean cur = store.flag("ui_sounds_enabled", true);
            store.setFlag("ui_sounds_enabled", !cur);
            if (!cur && sfx != null) sfx.playSelectAtPan(0.5f);
            return;
        }
        if (mapped.startsWith(RemoteKeyMapper.ACTION_APP_PREFIX)) {
            String pkg = mapped.substring(RemoteKeyMapper.ACTION_APP_PREFIX.length());
            if (sfx != null) sfx.playSelectAtPan(0.5f);
            RemoteKeyMapper.launchMappedApp(this, pkg);
            return;
        }
        // Route Home / All Apps / Luma Settings / Screensaver / Inputs / Cycle Scene to MainActivity
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            i.putExtra(RemoteKeyMapper.EXTRA_RUN_MAPPED_ACTION, mapped);
            startActivity(i);
        } catch (Exception e) {
            android.util.Log.w(TAG, "Failed executing mapped action: " + mapped, e);
        }
    }

    public void toggleOverlay() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastToggleMs < 350L) return;
        lastToggleMs = now;
        if (overlayShowing) {
            if (sfx != null) sfx.playBack();
            hideOverlay(true);
        } else {
            showOverlay();
        }
    }

    public void showOverlay() {
        if (overlayShowing || capturingSnapshot || windowManager == null) return;
        dismissing = false;
        if (store == null) store = new LauncherStore(this);
        if (sfx == null) sfx = new UiSoundEngine(this, store);

        // Clear any stale snapshot from a different app before capturing the live screen
        if (!currentForegroundPackage.equals(lastSnapshotPackage)) {
            if ("com.lumahome.launcher".equals(currentForegroundPackage)) {
                LiquidGlassRenderer.setOverlayBackdrop(LiquidGlassRenderer.getActiveBackdrop());
            } else {
                LiquidGlassRenderer.setOverlayBackdrop(null);
            }
        }

        if (Build.VERSION.SDK_INT >= 30) {
            capturingSnapshot = true;
            final boolean[] presented = new boolean[]{false};
            final Runnable timeoutPresent = () -> {
                if (!presented[0]) {
                    presented[0] = true;
                    capturingSnapshot = false;
                    presentOverlayWindow();
                }
            };
            handler.postDelayed(timeoutPresent, 160);
            try {
                takeScreenshot(android.view.Display.DEFAULT_DISPLAY, screenshotExecutor, new TakeScreenshotCallback() {
                    @Override
                    public void onSuccess(ScreenshotResult result) {
                        android.graphics.Bitmap captured = null;
                        try {
                            android.hardware.HardwareBuffer hb = result.getHardwareBuffer();
                            if (hb != null) {
                                android.graphics.Bitmap hw = android.graphics.Bitmap.wrapHardwareBuffer(hb, result.getColorSpace());
                                hb.close();
                                if (hw != null) {
                                    android.graphics.Bitmap sw = hw.copy(android.graphics.Bitmap.Config.ARGB_8888, false);
                                    hw.recycle();
                                    if (sw != null) {
                                        captured = android.graphics.Bitmap.createScaledBitmap(sw, 960, 540, true);
                                        if (captured != sw) sw.recycle();
                                    }
                                }
                            }
                        } catch (Throwable t) {
                            android.util.Log.w(TAG, "Failed converting screenshot buffer", t);
                        }
                        final android.graphics.Bitmap finalCaptured = captured;
                        handler.post(() -> {
                            capturingSnapshot = false;
                            if (finalCaptured != null) {
                                lastSnapshotPackage = currentForegroundPackage;
                                LiquidGlassRenderer.setOverlayBackdrop(finalCaptured);
                                android.util.Log.i(TAG, "Captured live screen snapshot (960x540) for pkg=" + currentForegroundPackage);
                            }
                            if (!presented[0]) {
                                presented[0] = true;
                                handler.removeCallbacks(timeoutPresent);
                                presentOverlayWindow();
                            } else if (overlayShowing && overlayRoot != null) {
                                invalidateViewTree(overlayRoot);
                            }
                        });
                    }

                    @Override
                    public void onFailure(int errorCode) {
                        android.util.Log.w(TAG, "takeScreenshot failed with code=" + errorCode + " for pkg=" + currentForegroundPackage);
                        handler.post(() -> {
                            capturingSnapshot = false;
                            if (!presented[0]) {
                                presented[0] = true;
                                handler.removeCallbacks(timeoutPresent);
                                presentOverlayWindow();
                            }
                        });
                    }
                });
                return;
            } catch (Throwable t) {
                capturingSnapshot = false;
                handler.removeCallbacks(timeoutPresent);
            }
        }

        presentOverlayWindow();
    }

    private static void invalidateViewTree(View v) {
        if (v == null) return;
        v.invalidate();
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                invalidateViewTree(vg.getChildAt(i));
            }
        }
    }

    private static void applyViewSoundPolicy(View v) {
        if (v == null) return;
        v.setSoundEffectsEnabled(false);
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                applyViewSoundPolicy(vg.getChildAt(i));
            }
        }
    }

    private void presentOverlayWindow() {
        if (overlayShowing || windowManager == null) return;

        FrameLayout host = new FrameLayout(this) {
            @Override
            public void playSoundEffect(int soundConstant) {
                // Suppress Android TV default system sounds so only Luma's sound system plays
            }

            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                if (event != null) {
                    int code = event.getKeyCode();
                    if (code == KeyEvent.KEYCODE_BACK || isSettingsKey(code)) {
                        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                            if (sfx != null) sfx.playBack();
                            hideOverlay(true);
                        }
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_HOME) {
                        hideOverlay(false);
                        return false;
                    }
                    if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                            || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
                        if (event.getAction() == KeyEvent.ACTION_DOWN) {
                            int dir = (code == KeyEvent.KEYCODE_DPAD_LEFT) ? View.FOCUS_LEFT
                                    : (code == KeyEvent.KEYCODE_DPAD_RIGHT) ? View.FOCUS_RIGHT
                                    : (code == KeyEvent.KEYCODE_DPAD_UP) ? View.FOCUS_UP : View.FOCUS_DOWN;
                            sLastNavDir = (code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_DOWN) ? 1 : -1;
                            sLastNavMs = android.os.SystemClock.uptimeMillis();
                            View cur = findFocus();
                            if (cur != null) {
                                if ((code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)
                                        && cur.getTag() instanceof InlineHorizontalHandler) {
                                    if (((InlineHorizontalHandler) cur.getTag()).onHorizontalStep(code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1)) {
                                        return true;
                                    }
                                }
                                View next = null;
                                int nextId = (dir == View.FOCUS_DOWN) ? cur.getNextFocusDownId()
                                        : (dir == View.FOCUS_UP) ? cur.getNextFocusUpId()
                                        : (dir == View.FOCUS_LEFT) ? cur.getNextFocusLeftId()
                                        : (dir == View.FOCUS_RIGHT) ? cur.getNextFocusRightId()
                                        : View.NO_ID;
                                if (nextId != View.NO_ID && nextId != cur.getId()) {
                                    View root = getRootView();
                                    if (root != null) {
                                        next = root.findViewById(nextId);
                                    }
                                }
                                if (next == null) {
                                    next = cur.focusSearch(dir);
                                }
                                if (next != null && next != cur) {
                                    next.requestFocus(dir);
                                } else if (sfx != null) {
                                    sfx.playDetent(0.72f, 50);
                                }
                            }
                        }
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
                        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                            View cur = findFocus();
                            if (cur != null) {
                                cur.callOnClick();
                            }
                        }
                        return true;
                    }
                }
                return super.dispatchKeyEvent(event);
            }
        };
        host.setSoundEffectsEnabled(false);

        if (store == null) store = new LauncherStore(this);
        if (sfx == null) sfx = new UiSoundEngine(this, store);
        ensureDimmerOverlayAttached();
        View dashboard = buildDashboardView(this, store, sfx, regularFont, mediumFont, () -> hideOverlay(true));
        applyViewSoundPolicy(dashboard);
        applyViewSoundPolicy(host);
        host.addView(dashboard, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        boolean isLeftOverlay = store != null && "left".equals(store.value("qs_position", "right"));
        lp.gravity = (isLeftOverlay ? Gravity.START : Gravity.END) | Gravity.CENTER_VERTICAL;
        lp.setTitle("LumaQuickSettingsOverlay");

        try {
            windowManager.addView(host, lp);
            overlayRoot = host;
            overlayShowing = true;
            if (sfx != null) sfx.playBladeOpen();
        } catch (Exception e) {
            android.util.Log.e(TAG, "Failed to add TYPE_ACCESSIBILITY_OVERLAY view", e);
        }
    }

    public void hideOverlay(boolean animate) {
        if (!overlayShowing || overlayRoot == null || windowManager == null) return;
        if (dismissing) return;
        lastToggleMs = android.os.SystemClock.uptimeMillis();
        final View rootToRemove = overlayRoot;
        final View card = panelCard;
        if (!animate || card == null) {
            overlayShowing = false;
            dismissing = false;
            overlayRoot = null;
            panelCard = null;
            try {
                windowManager.removeViewImmediate(rootToRemove);
            } catch (Exception ignored) {}
            return;
        }
        dismissing = true;
        if (store == null) store = new LauncherStore(this);
        boolean isLeftOverlay = "left".equals(store.value("qs_position", "right"));
        float slidePx = isLeftOverlay ? -dp(this, 64) : dp(this, 64);
        card.animate().cancel();
        rootToRemove.animate().cancel();
        card.animate()
                .translationX(slidePx)
                .alpha(0f)
                .setDuration(170)
                .setInterpolator(new DecelerateInterpolator(1.5f))
                .start();
        rootToRemove.animate()
                .alpha(0f)
                .setDuration(180)
                .withEndAction(() -> {
                    overlayShowing = false;
                    dismissing = false;
                    if (overlayRoot == rootToRemove) {
                        overlayRoot = null;
                        panelCard = null;
                    }
                    try {
                        windowManager.removeViewImmediate(rootToRemove);
                    } catch (Exception ignored) {}
                })
                .start();
    }

    private void handleVolumeStep(int direction) {
        if (audioManager == null) {
            audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        }
        if (audioManager == null) return;
        try {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0);
        } catch (Exception e) {
            android.util.Log.w(TAG, "Failed to adjust volume: " + e.getMessage());
        }
        handler.post(this::showVolumeHud);
    }

    public void showVolumeHud() {
        if (audioManager == null) {
            audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        }
        int cur = 0;
        int max = 100;
        int min = 0;
        boolean isMuted = false;
        if (audioManager != null) {
            try {
                cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
                max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    min = audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC);
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    isMuted = audioManager.isStreamMute(AudioManager.STREAM_MUSIC);
                }
            } catch (Exception ignored) {}
        }
        if (cur <= min) isMuted = true;
        int range = Math.max(1, max - min);
        int pct = Math.max(0, Math.min(100, Math.round(((cur - min) * 100f) / range)));

        currentVolPct[0] = pct;
        currentVolMuted[0] = isMuted;
        android.util.Log.i(TAG, "showVolumeHud called: pct=" + pct + ", muted=" + isMuted + ", showing=" + volumeHudShowing);

        handler.removeCallbacks(hideVolumeHudRunnable);
        handler.postDelayed(hideVolumeHudRunnable, 2400);

        if (volumeHudShowing && volumeHudRoot != null && !volumeHudDismissing) {
            updateVolumeHudViews(cur, max, pct, isMuted);
            return;
        }

        presentVolumeHudWindow(cur, max, pct, isMuted);
    }

    private void updateVolumeHudViews(int cur, int max, int pct, boolean isMuted) {
        if (volumeIconView != null) volumeIconView.invalidate();
        if (volumeBarView != null) volumeBarView.invalidate();
        if (volumeTextView != null) {
            boolean isVert = store != null && !"horizontal".equals(store.value("vol_orientation", "vertical"));
            volumeTextView.setText(isMuted ? (isVert ? "MUTE" : "MUTED") : (pct + "%"));
            volumeTextView.setTextColor(isMuted ? 0xFFFFA07A : 0xFFFFFFFF);
        }
    }

    private void presentVolumeHudWindow(int cur, int max, int pct, boolean isMuted) {
        if (windowManager == null) {
            windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        }
        if (windowManager == null) return;

        if (volumeHudRoot != null) {
            try {
                windowManager.removeViewImmediate(volumeHudRoot);
            } catch (Exception ignored) {}
            volumeHudRoot = null;
            volumeHudPill = null;
        }

        if (store == null) store = new LauncherStore(this);
        String volStyle = store.value("vol_style", "frosted");
        int volFrost = store.number("vol_frost", 0);
        String volPos = store.value("vol_pos", "right_edge");
        final boolean isVertical = !"horizontal".equals(store.value("vol_orientation", "vertical"));

        int pillW = isVertical ? dp(this, 56) : dp(this, 310);
        int pillH = isVertical ? dp(this, 240) : dp(this, 54);
        float radiusDp = isVertical ? 28f : 27f;

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);

        if ("top_center".equals(volPos)) {
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = dp(this, 32);
        } else if ("top_right".equals(volPos)) {
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.x = dp(this, 36);
            lp.y = dp(this, 32);
        } else {
            // Default: right_edge
            lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            lp.x = dp(this, 36);
        }

        FrameLayout root = new FrameLayout(this);
        root.setClipChildren(false);
        root.setClipToPadding(false);

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(isVertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        pill.setGravity(isVertical ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER_VERTICAL);
        if (isVertical) {
            pill.setPadding(dp(this, 8), dp(this, 16), dp(this, 8), dp(this, 16));
        } else {
            pill.setPadding(dp(this, 16), dp(this, 8), dp(this, 18), dp(this, 8));
        }
        pill.setLayoutParams(new FrameLayout.LayoutParams(pillW, pillH));
        pill.setBackground(buildLiquidGlassPanelDrawable(this, pill, radiusDp, volStyle, volFrost));

        // Speaker Vector Icon View
        View iconView = new View(this) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override
            protected void onDraw(Canvas c) {
                super.onDraw(c);
                int w = getWidth();
                int h = getHeight();
                if (w <= 0 || h <= 0) return;
                int iconColor = currentVolMuted[0] ? 0xFFFFA07A : 0xFFFFFFFF;
                drawVolumeVectorIcon(c, w, h, iconColor, currentVolPct[0], currentVolMuted[0], p);
            }
        };
        volumeIconView = iconView;

        // Custom Progress Bar Track + Fill
        View barView = new View(this) {
            private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF trackRect = new RectF();
            private final RectF fillRect = new RectF();

            @Override
            protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                int w = getWidth();
                int h = getHeight();
                if (w <= 0 || h <= 0) return;

                int pct = currentVolPct[0];
                boolean muted = currentVolMuted[0];

                if (isVertical) {
                    float barW = dp(QuickSettingsOverlayService.this, 8f);
                    float left = (w - barW) / 2f;
                    float r = barW / 2f;

                    // Track groove
                    trackRect.set(left, 0, left + barW, h);
                    trackPaint.setColor(0x33FFFFFF);
                    canvas.drawRoundRect(trackRect, r, r, trackPaint);

                    // Progress Fill (rising from bottom to top)
                    float fillH = (h * pct) / 100f;
                    if (fillH > 0 && !muted) {
                        fillRect.set(left, h - Math.max(fillH, barW), left + barW, h);
                        fillPaint.setShader(new LinearGradient(0f, h, 0f, 0f,
                                new int[]{0xFF4FC3F7, 0xFF64FFDA},
                                null, Shader.TileMode.CLAMP));
                        canvas.drawRoundRect(fillRect, r, r, fillPaint);
                        fillPaint.setShader(null);
                    } else if (muted) {
                        fillRect.set(left, h - barW, left + barW, h);
                        fillPaint.setColor(0x88FFA07A);
                        canvas.drawRoundRect(fillRect, r, r, fillPaint);
                    }
                } else {
                    float barH = dp(QuickSettingsOverlayService.this, 8f);
                    float top = (h - barH) / 2f;
                    float r = barH / 2f;

                    // Track groove
                    trackRect.set(0, top, w, top + barH);
                    trackPaint.setColor(0x33FFFFFF);
                    canvas.drawRoundRect(trackRect, r, r, trackPaint);

                    // Progress Fill (left to right)
                    float fillW = (w * pct) / 100f;
                    if (fillW > 0 && !muted) {
                        fillRect.set(0, top, Math.max(fillW, barH), top + barH);
                        fillPaint.setShader(new LinearGradient(0f, 0f, w, 0f,
                                new int[]{0xFF4FC3F7, 0xFF64FFDA},
                                null, Shader.TileMode.CLAMP));
                        canvas.drawRoundRect(fillRect, r, r, fillPaint);
                        fillPaint.setShader(null);
                    } else if (muted) {
                        fillRect.set(0, top, barH, top + barH);
                        fillPaint.setColor(0x88FFA07A);
                        canvas.drawRoundRect(fillRect, r, r, fillPaint);
                    }
                }
            }
        };
        volumeBarView = barView;

        // Percentage Text View
        TextView tv = new TextView(this);
        tv.setTypeface(mediumFont != null ? mediumFont : Typeface.DEFAULT_BOLD);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, isVertical ? dp(this, 11) : dp(this, 14));
        tv.setTextColor(isMuted ? 0xFFFFA07A : 0xFFFFFFFF);
        tv.setText(isMuted ? (isVertical ? "MUTE" : "MUTED") : (pct + "%"));
        tv.setIncludeFontPadding(false);
        tv.setGravity(Gravity.CENTER);
        volumeTextView = tv;

        if (isVertical) {
            // Vertical order: Percentage at top, vertical bar in middle, speaker icon at bottom
            LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tvLp.bottomMargin = dp(this, 10);
            pill.addView(tv, tvLp);

            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    dp(this, 12), 0, 1f);
            barLp.bottomMargin = dp(this, 12);
            pill.addView(barView, barLp);

            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                    dp(this, 22), dp(this, 22));
            pill.addView(iconView, iconLp);
        } else {
            // Horizontal order: Speaker icon at left, horizontal bar in center, percentage at right
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                    dp(this, 26), dp(this, 26));
            iconLp.setMarginEnd(dp(this, 14));
            pill.addView(iconView, iconLp);

            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            barLp.setMarginEnd(dp(this, 14));
            pill.addView(barView, barLp);

            pill.addView(tv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        root.addView(pill);
        volumeHudRoot = root;
        volumeHudPill = pill;
        volumeHudShowing = true;
        volumeHudDismissing = false;

        // Intro animation: soft spring scale & alpha
        pill.setAlpha(0f);
        pill.setScaleX(0.88f);
        pill.setScaleY(0.88f);
        if (isVertical || "right_edge".equals(volPos)) {
            pill.setTranslationX(dp(this, 30));
        } else {
            pill.setTranslationY(-dp(this, 18));
        }

        try {
            windowManager.addView(root, lp);
            android.util.Log.i(TAG, "Added volume HUD window to WindowManager, pos=" + volPos + ", style=" + volStyle + ", frost=" + volFrost);
            pill.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationX(0f)
                    .translationY(0f)
                    .setDuration(220)
                    .setInterpolator(new OvershootInterpolator(1.2f))
                    .start();
        } catch (Exception e) {
            android.util.Log.e(TAG, "Failed to present volume HUD: " + e.getMessage());
            volumeHudShowing = false;
        }
    }

    public void hideVolumeHud(boolean animate) {
        stopVolumeRepeat();
        if (!volumeHudShowing || volumeHudRoot == null || windowManager == null) {
            volumeHudShowing = false;
            return;
        }
        if (volumeHudDismissing && animate) return;

        final View rootToRemove = volumeHudRoot;
        final View pill = volumeHudPill;

        if (!animate || pill == null) {
            volumeHudShowing = false;
            volumeHudDismissing = false;
            volumeHudRoot = null;
            volumeHudPill = null;
            volumeIconView = null;
            volumeBarView = null;
            volumeTextView = null;
            try {
                windowManager.removeViewImmediate(rootToRemove);
            } catch (Exception ignored) {}
            return;
        }

        volumeHudDismissing = true;
        pill.animate().cancel();
        pill.animate()
                .alpha(0f)
                .scaleX(0.92f)
                .scaleY(0.92f)
                .setDuration(160)
                .setInterpolator(new DecelerateInterpolator(1.4f))
                .withEndAction(() -> {
                    volumeHudShowing = false;
                    volumeHudDismissing = false;
                    if (volumeHudRoot == rootToRemove) {
                        volumeHudRoot = null;
                        volumeHudPill = null;
                        volumeIconView = null;
                        volumeBarView = null;
                        volumeTextView = null;
                    }
                    try {
                        windowManager.removeViewImmediate(rootToRemove);
                    } catch (Exception ignored) {}
                })
                .start();
    }

    private static void drawVolumeVectorIcon(Canvas c, int w, int h, int color, int pct, boolean isMuted, Paint p) {
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);

        float cx = w * 0.38f;
        float cy = h * 0.5f;

        // Speaker body path
        Path speaker = new Path();
        float left = cx - w * 0.24f;
        float bodyW = w * 0.16f;
        float coneW = w * 0.22f;
        float bodyH = h * 0.30f;
        float coneH = h * 0.60f;

        speaker.moveTo(left, cy - bodyH * 0.5f);
        speaker.lineTo(left + bodyW, cy - bodyH * 0.5f);
        speaker.lineTo(left + bodyW + coneW, cy - coneH * 0.5f);
        speaker.lineTo(left + bodyW + coneW, cy + coneH * 0.5f);
        speaker.lineTo(left + bodyW, cy + bodyH * 0.5f);
        speaker.lineTo(left, cy + bodyH * 0.5f);
        speaker.close();
        c.drawPath(speaker, p);

        if (isMuted) {
            // Draw an X beside the speaker
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2.2f, w * 0.08f));
            p.setStrokeCap(Paint.Cap.ROUND);
            float xCenter = cx + w * 0.36f;
            float xSize = w * 0.13f;
            c.drawLine(xCenter - xSize, cy - xSize, xCenter + xSize, cy + xSize, p);
            c.drawLine(xCenter - xSize, cy + xSize, xCenter + xSize, cy - xSize, p);
        } else {
            // Sound waves
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2.2f, w * 0.08f));
            p.setStrokeCap(Paint.Cap.ROUND);

            if (pct > 0) {
                RectF wave1 = new RectF(cx - w * 0.02f, cy - h * 0.25f, cx + w * 0.36f, cy + h * 0.25f);
                c.drawArc(wave1, -45f, 90f, false, p);
            }
            if (pct >= 40) {
                RectF wave2 = new RectF(cx + w * 0.14f, cy - h * 0.42f, cx + w * 0.58f, cy + h * 0.42f);
                c.drawArc(wave2, -50f, 100f, false, p);
            }
        }
    }

    public static View buildDashboardView(
            Context context,
            LauncherStore store,
            UiSoundEngine sfx,
            Typeface regular,
            Typeface medium,
            Runnable closeOverlay) {
        return buildDashboardWidget(context, store, sfx, regular, medium, false, closeOverlay);
    }

    private interface InlineHorizontalHandler {
        boolean onHorizontalStep(int delta);
    }

    private interface IntStepCallback {
        void onValue(int value);
    }

    public static void ensureQuickSettingsRedesignDefaults(LauncherStore store) {
        if (store == null || store.flag("qs_redesign_v2", false)) return;
        store.set("qs_layout", "control_center");
        store.setFlag("qs_floating", true);
        store.setFlag("qs_borderless", true);
        store.setFlag("qs_theme_icons", true);
        store.setFlag("qs_live_brightness", true);
        store.setFlag("qs_status_pills", true);
        store.setFlag("qs_scrim", true);
        if (store.number("qs_frost", 0) <= 0) {
            store.setNumber("qs_frost", 45);
        }
        store.setFlag("qs_redesign_v2", true);
    }

    public static void applyControlCenterPreset(LauncherStore store) {
        if (store == null) return;
        store.set("qs_layout", "control_center");
        store.set("qs_style", "frosted");
        store.setNumber("qs_frost", 45);
        store.setFlag("qs_floating", true);
        store.setFlag("qs_borderless", true);
        store.setFlag("qs_theme_icons", true);
        store.setFlag("qs_live_brightness", true);
        store.setFlag("qs_status_pills", true);
        store.setFlag("qs_scrim", true);
        store.setFlag("qs_redesign_v2", true);
    }

    private static synchronized void extractBackdropSeeds(android.graphics.Bitmap wp) {
        if (wp == null || wp.isRecycled() || (sLastExtractedBackdropRef != null && sLastExtractedBackdropRef.get() == wp)) return;
        try {
            float ratio = Math.min(1f, 48f / Math.max(1, Math.max(wp.getWidth(), wp.getHeight())));
            int sw = Math.max(1, Math.round(wp.getWidth() * ratio));
            int sh = Math.max(1, Math.round(wp.getHeight() * ratio));
            android.graphics.Bitmap sample = android.graphics.Bitmap.createScaledBitmap(wp, sw, sh, true);
            int[] pixels = new int[sw * sh];
            sample.getPixels(pixels, 0, sw, 0, 0, sw, sh);
            int primary = ThemePalette.seed(pixels);
            int botStart = Math.min(sh - 1, Math.round(sh * 0.65f));
            int botH = sh - botStart;
            int secondary = primary;
            if (botH > 0) {
                int[] botPixels = new int[sw * botH];
                sample.getPixels(botPixels, 0, sw, 0, botStart, sw, botH);
                secondary = ThemePalette.seed(botPixels);
            }
            if (sample != wp) sample.recycle();
            sCachedBackdropPrimary = primary;
            sCachedBackdropSecondary = secondary;
            sLastExtractedBackdropRef = new java.lang.ref.WeakReference<>(wp);
        } catch (Throwable ignored) {}
    }

    private static int[] resolveWallpaperBrightnessRamp(LauncherStore store) {
        int primary = 0;
        int secondary = 0;
        String bg = store != null ? store.value("background", "app_glow") : "app_glow";
        if ("photo".equals(bg)) {
            if (store != null) {
                primary = store.number("palette_seed", 0);
                secondary = store.number("palette_secondary", 0);
            }
            if (primary == 0 || secondary == 0) {
                android.graphics.Bitmap wp = LiquidGlassRenderer.getActiveBackdrop();
                if (wp != null && !wp.isRecycled()) {
                    extractBackdropSeeds(wp);
                    if (primary == 0) primary = sCachedBackdropPrimary;
                    if (secondary == 0) secondary = sCachedBackdropSecondary;
                }
            }
        } else if ("forest".equals(bg)) {
            primary = 0xFF10B981;
            secondary = 0xFF34D399;
        } else if ("ocean".equals(bg)) {
            primary = 0xFF0284C7;
            secondary = 0xFF38BDF8;
        } else if ("midnight".equals(bg)) {
            primary = 0xFF6366F1;
            secondary = 0xFF818CF8;
        } else if ("ember".equals(bg)) {
            primary = 0xFFFF5722;
            secondary = 0xFFFFB300;
        } else if ("sky".equals(bg)) {
            int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
            if (hour >= 5 && hour < 9) {
                primary = 0xFFC8744B;
                secondary = 0xFFF59E0B;
            } else if (hour >= 9 && hour < 17) {
                primary = 0xFF2A6FA8;
                secondary = 0xFF38BDF8;
            } else if (hour >= 17 && hour < 21) {
                primary = 0xFFB85C4E;
                secondary = 0xFFF59E0B;
            } else {
                primary = 0xFF34477A;
                secondary = 0xFF60A5FA;
            }
        } else if ("solid_slate".equals(bg)) {
            primary = 0xFF38BDF8;
            secondary = 0xFF7DD3FC;
        } else if ("solid_black".equals(bg)) {
            primary = 0xFF3B82F6;
            secondary = 0xFF60A5FA;
        } else {
            if (store != null) {
                primary = store.number("palette_seed", 0);
                secondary = store.number("palette_secondary", 0);
            }
            if (primary == 0) {
                android.graphics.Bitmap wp = LiquidGlassRenderer.getActiveBackdrop();
                if (wp != null && !wp.isRecycled()) {
                    extractBackdropSeeds(wp);
                    primary = sCachedBackdropPrimary;
                    secondary = sCachedBackdropSecondary;
                }
            }
            if (primary == 0) {
                primary = LiquidGlassRenderer.getExtractedOverlayColor();
            }
        }
        if (primary == 0) primary = 0xFF38BDF8;
        return ThemePalette.luminousRamp(primary, secondary);
    }

    private static int resolveThemeAccent(LauncherStore store, String qsStyle) {
        if ("adaptive".equals(qsStyle)) {
            int ext = LiquidGlassRenderer.getExtractedOverlayColor();
            float[] hsv = new float[3];
            Color.colorToHSV(ext, hsv);
            hsv[1] = Math.min(0.70f, Math.max(0.32f, hsv[1]));
            hsv[2] = 0.96f;
            return Color.HSVToColor(hsv);
        }
        if (store != null) {
            int seed = store.number("palette_seed", 0);
            if (seed != 0) {
                int intensity = store.number("color_intensity", 55);
                return ThemePalette.accent(seed, intensity);
            }
        }
        return 0xFF7DD3FC;
    }

    private static int resolvePanelBaseColor(LauncherStore store, String qsStyle) {
        if ("adaptive".equals(qsStyle)) {
            return LiquidGlassRenderer.getExtractedOverlayColor();
        }
        if (store != null) {
            int seed = store.number("palette_seed", 0);
            if (seed != 0) {
                int intensity = store.number("color_intensity", 55);
                return ThemePalette.tint(seed, 0xFF141821, intensity);
            }
        }
        return 0xFF111824;
    }

    private static String getCachedWeatherChip(LauncherStore store) {
        if (store == null) return "";
        String raw = store.value("weather_cached_data", "");
        if (raw == null || raw.isEmpty()) return "";
        try {
            org.json.JSONObject obj = new org.json.JSONObject(raw);
            if (!obj.has("current_temp")) return "";
            int temp = Math.round((float) obj.optDouble("current_temp", Double.NaN));
            String unit = obj.optString("unit", "°C");
            return temp + unit;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static final class QsSpringLens implements Choreographer.FrameCallback {
        final View lens;
        final ViewGroup host;
        final float radiusPx;
        float x, y, w, h, rx;
        float vx, vy, vw, vh;
        float targetX, targetY, targetW, targetH, targetRx;
        boolean shown, running;
        long lastNanos;
        int accentColor;
        boolean active;

        QsSpringLens(Context context, ViewGroup host, int accentColor, boolean active) {
            this.host = host;
            this.accentColor = accentColor;
            this.active = active;
            this.radiusPx = dp(context, 14);
            this.rx = this.radiusPx;
            this.targetRx = this.radiusPx;
            this.lens = new View(context) {
                private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF r = new RectF();
                private final float sw = Math.max(1.5f, dp(context, 1.35f));
                private int cachedW = -1, cachedH = -1, cachedAcc = 0;
                private Shader fillShader, glossShader, strokeShader;
                @Override
                protected void onDraw(Canvas canvas) {
                    int vwPx = getWidth();
                    int vhPx = getHeight();
                    if (vwPx <= 0 || vhPx <= 0) return;
                    if (vwPx != cachedW || vhPx != cachedH || accentColor != cachedAcc || fillShader == null) {
                        cachedW = vwPx;
                        cachedH = vhPx;
                        cachedAcc = accentColor;
                        int accRgb = accentColor & 0x00FFFFFF;
                        fillShader = new LinearGradient(
                                0f, 0f, vwPx, vhPx,
                                new int[]{(0x2A << 24) | accRgb, 0x22FFFFFF, (0x18 << 24) | accRgb},
                                new float[]{0f, 0.52f, 1f},
                                Shader.TileMode.CLAMP);
                        glossShader = new LinearGradient(
                                0f, 0f, 0f, Math.max(1f, vhPx * 0.45f),
                                0x1EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
                        strokeShader = new LinearGradient(
                                0f, 0f, vwPx, vhPx,
                                new int[]{0xD8FFFFFF, (0x88 << 24) | accRgb, 0x98FFFFFF},
                                new float[]{0f, 0.55f, 1f},
                                Shader.TileMode.CLAMP);
                    }
                    r.set(0, 0, vwPx, vhPx);
                    float rad = Math.min(rx, Math.min(vwPx, vhPx) * 0.5f);

                    p.setStyle(Paint.Style.FILL);
                    p.setShader(fillShader);
                    canvas.drawRoundRect(r, rad, rad, p);

                    p.setShader(glossShader);
                    canvas.drawRoundRect(r, rad, rad, p);

                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(sw);
                    p.setShader(strokeShader);
                    float inset = sw * 0.5f;
                    r.inset(inset, inset);
                    canvas.drawRoundRect(r, Math.max(0f, rad - inset), Math.max(0f, rad - inset), p);
                    p.setShader(null);
                }
            };
            this.lens.setClickable(false);
            this.lens.setFocusable(false);
            this.lens.setAlpha(0f);
            this.lens.setVisibility(active ? View.VISIBLE : View.GONE);
            this.lens.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void moveTo(View target, float cornerRadPx, int tileAccent, boolean immediate) {
            if (!active || target == null) return;
            if (target.getWidth() <= 0 || target.getHeight() <= 0) {
                target.post(() -> {
                    if (target.isAttachedToWindow() && (immediate || target.isFocused())) {
                        moveTo(target, cornerRadPx, tileAccent, immediate);
                    }
                });
                return;
            }
            int lx = 0, ly = 0;
            View cur = target;
            while (cur != null && cur != host) {
                lx += cur.getLeft();
                ly += cur.getTop();
                android.view.ViewParent vp = cur.getParent();
                cur = (vp instanceof View) ? (View) vp : null;
            }
            accentColor = tileAccent;
            targetX = lx;
            targetY = ly;
            targetW = target.getWidth();
            targetH = target.getHeight();
            targetRx = cornerRadPx;
            if (!shown || immediate) {
                stop();
                x = targetX; y = targetY; w = targetW; h = targetH; rx = targetRx;
                vx = 0f; vy = 0f; vw = 0f; vh = 0f;
                apply();
                lens.animate().cancel();
                lens.setAlpha(1f);
                shown = true;
            } else {
                lens.animate().cancel();
                lens.setAlpha(1f);
                if (!running) {
                    running = true;
                    lastNanos = 0L;
                    Choreographer.getInstance().postFrameCallback(this);
                }
            }
        }

        private void apply() {
            int iw = Math.max(1, Math.round(w));
            int ih = Math.max(1, Math.round(h));
            ViewGroup.LayoutParams lp = lens.getLayoutParams();
            if (lp == null) {
                lens.setLayoutParams(new FrameLayout.LayoutParams(iw, ih));
            } else if (lp.width != iw || lp.height != ih) {
                lp.width = iw;
                lp.height = ih;
                lens.requestLayout();
            }
            lens.setTranslationX(x);
            lens.setTranslationY(y);
            lens.invalidate();
        }

        void stop() {
            if (running) {
                running = false;
                Choreographer.getInstance().removeFrameCallback(this);
            }
        }

        @Override
        public void doFrame(long nanos) {
            if (!running) return;
            float dt = lastNanos == 0L ? 0.016f : Math.min(0.032f, Math.max(0.001f, (nanos - lastNanos) * 1e-9f));
            lastNanos = nanos;
            float k = 420f;
            float c = 2f * 0.88f * (float) Math.sqrt(k);
            int steps = Math.max(1, (int) Math.ceil(dt / 0.008f));
            float step = dt / steps;
            for (int i = 0; i < steps; i++) {
                vx += (-k * (x - targetX) - c * vx) * step;
                vy += (-k * (y - targetY) - c * vy) * step;
                vw += (-k * (w - targetW) - c * vw) * step;
                vh += (-k * (h - targetH) - c * vh) * step;
                x += vx * step;
                y += vy * step;
                w += vw * step;
                h += vh * step;
            }
            rx += (targetRx - rx) * Math.min(1f, dt * 16f);
            apply();
            if (Math.abs(x - targetX) < 0.4f && Math.abs(y - targetY) < 0.4f
                    && Math.abs(w - targetW) < 0.5f && Math.abs(h - targetH) < 0.5f
                    && Math.abs(vx) < 2.5f && Math.abs(vy) < 2.5f) {
                x = targetX; y = targetY; w = targetW; h = targetH; rx = targetRx;
                vx = 0f; vy = 0f; vw = 0f; vh = 0f;
                apply();
                running = false;
            } else {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    }

    public static View buildDashboardWidget(
            Context context,
            LauncherStore store,
            UiSoundEngine sfx,
            Typeface regular,
            Typeface medium,
            boolean previewMode,
            Runnable closeOverlay) {

        ensureQuickSettingsRedesignDefaults(store);

        String qsStyle = store != null ? store.value("qs_style", "frosted") : "frosted";
        int qsFrost = store != null ? store.number("qs_frost", 45) : 45;
        boolean qsScrim = store == null || store.flag("qs_scrim", true);
        String qsLayout = store != null ? store.value("qs_layout", "control_center") : "control_center";
        boolean isControlCenter = "control_center".equals(qsLayout);
        boolean isCompact = "compact".equals(qsLayout);
        boolean isExpanded = "expanded".equals(qsLayout);
        boolean isBlade = "blade".equals(qsLayout);
        String qsPosition = store != null ? store.value("qs_position", "right") : "right";
        boolean isLeft = "left".equals(qsPosition);

        boolean qsFloating = store == null || store.flag("qs_floating", true);
        boolean qsBorderless = store == null || store.flag("qs_borderless", true);
        boolean qsThemeIcons = store == null || store.flag("qs_theme_icons", true);
        boolean qsLiveBrightness = store == null || store.flag("qs_live_brightness", true);
        boolean qsStatusPills = store == null || store.flag("qs_status_pills", true);

        final int themeAccent = resolveThemeAccent(store, qsStyle);
        final int themeBaseRgb = resolvePanelBaseColor(store, qsStyle);

        FrameLayout scrim = new FrameLayout(context) {
            @Override
            public void playSoundEffect(int soundConstant) {}
        };
        scrim.setSoundEffectsEnabled(false);
        if (previewMode) {
            scrim.setClickable(false);
            scrim.setFocusable(false);
            scrim.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        } else {
            scrim.setClickable(true);
            scrim.setFocusable(false);
            scrim.setOnClickListener(v -> {
                if (closeOverlay != null) closeOverlay.run();
            });
        }
        if (qsScrim) {
            scrim.setBackground(new Drawable() {
                private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override
                public void draw(Canvas canvas) {
                    int w = getBounds().width();
                    int h = getBounds().height();
                    if (w <= 0 || h <= 0) return;
                    if (isLeft) {
                        p.setShader(new LinearGradient(0f, 0f, w, 0f,
                                new int[]{0x9604060A, 0x3604060A, 0x00000000},
                                new float[]{0f, 0.52f, 1f},
                                Shader.TileMode.CLAMP));
                    } else {
                        p.setShader(new LinearGradient(0f, 0f, w, 0f,
                                new int[]{0x00000000, 0x3604060A, 0x9604060A},
                                new float[]{0f, 0.48f, 1f},
                                Shader.TileMode.CLAMP));
                    }
                    canvas.drawRect(0, 0, w, h, p);
                    p.setShader(null);
                }
                @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
                @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            });
        } else {
            scrim.setBackgroundColor(Color.TRANSPARENT);
        }

        final boolean effectiveFloating = qsFloating || previewMode;
        final float radiusDp = effectiveFloating ? 26f : 0f;
        final int screenW = context.getResources().getDisplayMetrics().widthPixels;
        final int screenH = context.getResources().getDisplayMetrics().heightPixels;

        int panelW;
        if (isExpanded) {
            panelW = Math.min(Math.round(screenW * 0.46f), dp(context, 468));
        } else if (isCompact) {
            panelW = Math.min(Math.round(screenW * 0.28f), dp(context, 278));
        } else if (isBlade) {
            panelW = Math.min(Math.round(screenW * 0.30f), dp(context, 304));
        } else if (isControlCenter) {
            panelW = Math.min(Math.round(screenW * 0.35f), dp(context, 344));
        } else {
            panelW = Math.min(Math.round(screenW * 0.37f), dp(context, 368));
        }

        LinearLayout card = new LinearLayout(context) {
            @Override
            public void playSoundEffect(int soundConstant) {}

            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int maxH = effectiveFloating ? (screenH - dp(getContext(), 40)) : screenH;
                int mode = MeasureSpec.getMode(heightMeasureSpec);
                int size = MeasureSpec.getSize(heightMeasureSpec);
                if (mode == MeasureSpec.UNSPECIFIED || size > maxH) {
                    heightMeasureSpec = MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST);
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
        };
        card.setSoundEffectsEnabled(false);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        if (previewMode) {
            card.setClickable(false);
            card.setFocusable(false);
            card.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        } else {
            card.setClickable(true);
        }

        final float cardCornerRad = dp(context, radiusDp);
        if (cardCornerRad > 0f) {
            card.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cardCornerRad);
                }
            });
            card.setClipToOutline(true);
            card.setElevation(dp(context, 22));
        }

        FrameLayout.LayoutParams cardLp;
        int vertGravity = (effectiveFloating && !isBlade) ? Gravity.CENTER_VERTICAL : Gravity.FILL_VERTICAL;
        int heightMode = (!effectiveFloating || isBlade)
                ? ViewGroup.LayoutParams.MATCH_PARENT
                : ViewGroup.LayoutParams.WRAP_CONTENT;

        if (previewMode) {
            int bladePanelW = Math.min(Math.round(screenW * 0.27f), dp(context, 395));
            int stageWidth = screenW - (bladePanelW + dp(context, 28));
            int leftMargin = isLeft
                    ? dp(context, 28)
                    : Math.max(dp(context, 28), stageWidth - panelW - dp(context, 22));
            cardLp = new FrameLayout.LayoutParams(
                    panelW,
                    isBlade ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.START | Gravity.CENTER_VERTICAL);
            cardLp.leftMargin = leftMargin;
            cardLp.topMargin = dp(context, 20);
            cardLp.bottomMargin = dp(context, 20);
        } else {
            cardLp = new FrameLayout.LayoutParams(
                    panelW,
                    heightMode,
                    (isLeft ? Gravity.START : Gravity.END) | vertGravity);
            if (effectiveFloating) {
                if (isLeft) cardLp.leftMargin = dp(context, 22);
                else cardLp.rightMargin = dp(context, 22);
                cardLp.topMargin = dp(context, 20);
                cardLp.bottomMargin = dp(context, 20);
            }
        }
        card.setBackground(buildLiquidGlassPanelDrawable(
                context, card, radiusDp, qsStyle, qsFrost, themeBaseRgb, themeAccent, effectiveFloating, isLeft));
        card.setPadding(dp(context, 16), dp(context, 13), dp(context, 16), dp(context, 13));

        // Header (Clock + Date + optional live status pills)
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(context, 2), 0, dp(context, 2), 0);

        LinearLayout clockCol = new LinearLayout(context);
        clockCol.setOrientation(LinearLayout.VERTICAL);

        TextClock clock = new TextClock(context);
        clock.setFormat12Hour("h:mm a");
        clock.setFormat24Hour("HH:mm");
        clock.setTypeface(medium);
        clock.setTextColor(0xFFFFFFFF);
        clock.setIncludeFontPadding(false);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(context, isCompact ? 21 : 27));
        clockCol.addView(clock);

        TextView dateView = new TextView(context);
        String dateText = new SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(new Date());
        dateView.setText(dateText);
        dateView.setTypeface(regular);
        dateView.setTextColor(0xA6E2E8F0);
        dateView.setIncludeFontPadding(false);
        dateView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(context, 11.5f));
        LinearLayout.LayoutParams dateLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dateLp.topMargin = dp(context, 3);
        clockCol.addView(dateView, dateLp);

        header.addView(clockCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (qsStatusPills) {
            LinearLayout pillsRow = new LinearLayout(context);
            pillsRow.setOrientation(LinearLayout.HORIZONTAL);
            pillsRow.setGravity(Gravity.CENTER_VERTICAL);

            String weatherChip = getCachedWeatherChip(store);
            if (!weatherChip.isEmpty() && !isCompact) {
                pillsRow.addView(buildStatusChip(context, weatherChip, 0, regular, medium));
            }
            boolean netConnected = isNetworkConnected(context);
            String netLabel = getNetworkChipLabel(context);
            View netChip = buildStatusChip(context, netLabel, netConnected ? 0xFF34D399 : 0xFFFBBF24, regular, medium);
            LinearLayout.LayoutParams netLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (pillsRow.getChildCount() > 0) netLp.leftMargin = dp(context, 6);
            pillsRow.addView(netChip, netLp);

            header.addView(pillsRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        // Delicate crystal hairline divider
        View divider = new View(context);
        divider.setBackgroundColor(0x22FFFFFF);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(context, 0.8f)));
        divLp.topMargin = dp(context, 10);
        divLp.bottomMargin = dp(context, 10);

        final Runnable safeClose = closeOverlay != null ? closeOverlay : () -> {};
        String wifiSubtitle = getWifiStatusSummary(context);

        TileSpec specSettings = new TileSpec("settings", "All Settings", "System & device", 0xFF38BDF8, () -> {
            safeClose.run();
            launchSystemSettings(context, Settings.ACTION_SETTINGS);
        });
        TileSpec specPicture = new TileSpec("sliders", "Picture & Sound", "TV Quick Menu", 0xFFA78BFA, () -> {
            safeClose.run();
            new Handler(Looper.getMainLooper()).postDelayed(() -> launchTclQuickMenuOrDisplay(context), 80);
        });
        TileSpec specWifi = new TileSpec("wifi", "Wi-Fi & Network", wifiSubtitle, 0xFF34D399, () -> {
            safeClose.run();
            launchSystemSettings(context, Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS);
        });
        TileSpec specBluetooth = new TileSpec("bluetooth", "Bluetooth & Remote", "Accessories", 0xFF60A5FA, () -> {
            safeClose.run();
            launchSystemSettings(context,
                    Settings.ACTION_BLUETOOTH_SETTINGS,
                    "com.google.android.tv.settings.ACCESSORIES",
                    Settings.ACTION_SETTINGS);
        });
        TileSpec specDisplay = new TileSpec("display", "Display & Audio", "Screen & sound", 0xFFFBBF24, () -> {
            safeClose.run();
            launchSystemSettings(context,
                    Settings.ACTION_DISPLAY_SETTINGS,
                    "android.settings.PICTURE_SETTINGS",
                    Settings.ACTION_SOUND_SETTINGS,
                    Settings.ACTION_SETTINGS);
        });
        TileSpec specHdmi = new TileSpec("hdmi", "TV Inputs", "HDMI & sources", 0xFFF472B6, () -> {
            safeClose.run();
            launchTvInputs(context);
        });
        TileSpec specLuma = new TileSpec("luma", "Luma Settings", "Themes & glass", 0xFF2DD4BF, () -> {
            safeClose.run();
            launchLumaAction(context, EXTRA_OPEN_LUMA_SETTINGS);
        });
        TileSpec specScreensaver = new TileSpec("moon", "Screensaver", "Ambient clock", 0xFF818CF8, () -> {
            safeClose.run();
            launchLumaAction(context, EXTRA_OPEN_SCREENSAVER);
        });
        TileSpec specPower = new TileSpec("power", "Sleep & Power", "Standby & timer", 0xFFF87171, () -> {
            safeClose.run();
            launchSystemSettings(context, "android.settings.DATE_SETTINGS", Settings.ACTION_SETTINGS);
        });

        List<TileSpec> specs = new ArrayList<>();
        specs.add(specSettings);
        specs.add(specPicture);
        specs.add(specWifi);
        specs.add(specBluetooth);
        specs.add(specDisplay);
        specs.add(specHdmi);
        specs.add(specLuma);
        specs.add(specScreensaver);
        if (isExpanded) specs.add(specPower);

        ScrollView scroll = new ScrollView(context) {
            @Override
            public void playSoundEffect(int soundConstant) {}

            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int mode = MeasureSpec.getMode(heightMeasureSpec);
                if (mode != MeasureSpec.EXACTLY) {
                    int maxAllowedH = effectiveFloating ? (screenH - dp(getContext(), 40)) : screenH;
                    int maxScrollH = Math.max(dp(getContext(), 220), maxAllowedH - dp(getContext(), 28));
                    int size = MeasureSpec.getSize(heightMeasureSpec);
                    if (mode == MeasureSpec.UNSPECIFIED || size > maxScrollH) {
                        heightMeasureSpec = MeasureSpec.makeMeasureSpec(maxScrollH, MeasureSpec.AT_MOST);
                    }
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }

            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                if (getChildCount() == 0 || rect == null) return 0;
                int padding = dp(getContext(), 14);
                Rect padded = new Rect(rect);
                padded.top = Math.max(0, padded.top - padding);
                padded.bottom = Math.min(getChildAt(0).getHeight(), padded.bottom + padding);
                return super.computeScrollDeltaToGetChildRectOnScreen(padded);
            }
        };
        scroll.setSoundEffectsEnabled(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);

        FrameLayout lensStage = new FrameLayout(context) {
            @Override
            protected void onDetachedFromWindow() {
                Object tag = getTag();
                if (tag instanceof QsSpringLens) ((QsSpringLens) tag).stop();
                super.onDetachedFromWindow();
            }
        };
        lensStage.setClipChildren(false);
        lensStage.setClipToPadding(false);

        final QsSpringLens springLens = new QsSpringLens(context, lensStage, themeAccent, qsBorderless);
        lensStage.setTag(springLens);

        LinearLayout contentBox = new LinearLayout(context);
        contentBox.setOrientation(LinearLayout.VERTICAL);
        contentBox.setClipChildren(false);
        contentBox.setClipToPadding(false);
        contentBox.setPadding(dp(context, 2), 0, dp(context, 2), dp(context, 2));

        contentBox.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        contentBox.addView(divider, divLp);

        List<View> focusOrder = new ArrayList<>();
        List<List<View>> navRows = new ArrayList<>();

        View brightnessCard = null;
        if (qsLiveBrightness) {
            brightnessCard = buildBrightnessControlView(
                    context, store, sfx, regular, medium, qsStyle, qsFrost, qsBorderless, springLens, previewMode);
            brightnessCard.setId(View.generateViewId());
        }

        if (isControlCenter) {
            TileSpec[] heroSpecs = {specPicture, specHdmi, specWifi, specScreensaver};
            int gap = dp(context, 8);
            for (int r = 0; r < 2; r++) {
                LinearLayout rowLayout = new LinearLayout(context);
                rowLayout.setOrientation(LinearLayout.HORIZONTAL);
                rowLayout.setClipChildren(false);
                rowLayout.setClipToPadding(false);
                List<View> navRow = new ArrayList<>();
                for (int c = 0; c < 2; c++) {
                    TileSpec sp = heroSpecs[r * 2 + c];
                    int tileAcc = qsThemeIcons ? themeAccent : sp.accentColor;
                    View tile = buildTileView(
                            context, sp, sfx, regular, medium, qsStyle, qsFrost,
                            false, true, qsBorderless, qsThemeIcons, tileAcc, springLens, previewMode);
                    tile.setId(View.generateViewId());
                    focusOrder.add(tile);
                    navRow.add(tile);
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(context, 56), 1f);
                    if (c == 0) tlp.rightMargin = gap / 2;
                    else tlp.leftMargin = gap / 2;
                    rowLayout.addView(tile, tlp);
                }
                navRows.add(navRow);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (r > 0) rlp.topMargin = gap;
                contentBox.addView(rowLayout, rlp);
            }

            if (brightnessCard != null) {
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 56));
                blp.topMargin = dp(context, 9);
                contentBox.addView(brightnessCard, blp);
                focusOrder.add(brightnessCard);
                List<View> brightRow = new ArrayList<>();
                brightRow.add(brightnessCard);
                navRows.add(brightRow);
            }

            TextView secHdr = new TextView(context);
            secHdr.setText("SYSTEM & LUMA");
            secHdr.setTypeface(medium);
            secHdr.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(context, 9.5f));
            secHdr.setLetterSpacing(0.14f);
            secHdr.setTextColor(0x78E2E8F0);
            LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            shLp.leftMargin = dp(context, 6);
            shLp.topMargin = dp(context, 9);
            shLp.bottomMargin = dp(context, 4);
            contentBox.addView(secHdr, shLp);

            TileSpec[] listSpecs = {specSettings, specDisplay, specBluetooth, specLuma};
            for (int i = 0; i < listSpecs.length; i++) {
                TileSpec sp = listSpecs[i];
                int tileAcc = qsThemeIcons ? themeAccent : sp.accentColor;
                View row = buildTileView(
                        context, sp, sfx, regular, medium, qsStyle, qsFrost,
                        true, false, qsBorderless, qsThemeIcons, tileAcc, springLens, previewMode);
                row.setId(View.generateViewId());
                focusOrder.add(row);
                List<View> single = new ArrayList<>();
                single.add(row);
                navRows.add(single);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 44));
                if (i > 0) rlp.topMargin = dp(context, 2);
                contentBox.addView(row, rlp);
            }
        } else if (isCompact) {
            if (brightnessCard != null) {
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 54));
                blp.bottomMargin = dp(context, 6);
                contentBox.addView(brightnessCard, blp);
                focusOrder.add(brightnessCard);
                List<View> br = new ArrayList<>(); br.add(brightnessCard); navRows.add(br);
            }
            int[] compactIndices = {0, 1, 2, 5, 6, 7};
            for (int i = 0; i < compactIndices.length; i++) {
                TileSpec sp = specs.get(compactIndices[i]);
                int tileAcc = qsThemeIcons ? themeAccent : sp.accentColor;
                View tile = buildTileView(
                        context, sp, sfx, regular, medium, qsStyle, qsFrost,
                        true, false, qsBorderless, qsThemeIcons, tileAcc, springLens, previewMode);
                tile.setId(View.generateViewId());
                focusOrder.add(tile);
                List<View> single = new ArrayList<>(); single.add(tile); navRows.add(single);
                LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 44));
                if (i > 0) tileLp.topMargin = dp(context, 4);
                contentBox.addView(tile, tileLp);
            }
        } else if (isBlade) {
            if (brightnessCard != null) {
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 50));
                blp.bottomMargin = dp(context, 6);
                contentBox.addView(brightnessCard, blp);
                focusOrder.add(brightnessCard);
                List<View> br = new ArrayList<>(); br.add(brightnessCard); navRows.add(br);
            }
            int rowH = brightnessCard != null ? dp(context, 42) : dp(context, 45);
            int rowGap = brightnessCard != null ? dp(context, 2) : dp(context, 3);
            for (int i = 0; i < specs.size() && i < 8; i++) {
                TileSpec sp = specs.get(i);
                int tileAcc = qsThemeIcons ? themeAccent : sp.accentColor;
                View tile = buildTileView(
                        context, sp, sfx, regular, medium, qsStyle, qsFrost,
                        true, false, qsBorderless, qsThemeIcons, tileAcc, springLens, previewMode);
                tile.setId(View.generateViewId());
                focusOrder.add(tile);
                List<View> single = new ArrayList<>(); single.add(tile); navRows.add(single);
                LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, rowH);
                if (i > 0) tileLp.topMargin = rowGap;
                contentBox.addView(tile, tileLp);
            }
        } else if (isExpanded) {
            if (brightnessCard != null) {
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 54));
                blp.bottomMargin = dp(context, 8);
                contentBox.addView(brightnessCard, blp);
                focusOrder.add(brightnessCard);
                List<View> br = new ArrayList<>(); br.add(brightnessCard); navRows.add(br);
            }
            int gap = dp(context, 8);
            for (int row = 0; row < 3; row++) {
                LinearLayout rowLayout = new LinearLayout(context);
                rowLayout.setOrientation(LinearLayout.HORIZONTAL);
                rowLayout.setClipChildren(false);
                rowLayout.setClipToPadding(false);
                List<View> navRow = new ArrayList<>();
                for (int col = 0; col < 3; col++) {
                    TileSpec sp = specs.get(row * 3 + col);
                    int tileAcc = qsThemeIcons ? themeAccent : sp.accentColor;
                    View tile = buildTileView(
                            context, sp, sfx, regular, medium, qsStyle, qsFrost,
                            false, true, qsBorderless, qsThemeIcons, tileAcc, springLens, previewMode);
                    tile.setId(View.generateViewId());
                    focusOrder.add(tile);
                    navRow.add(tile);
                    LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(0, dp(context, 72), 1f);
                    if (col == 0) tileLp.rightMargin = gap / 2;
                    else if (col == 1) { tileLp.leftMargin = gap / 2; tileLp.rightMargin = gap / 2; }
                    else tileLp.leftMargin = gap / 2;
                    rowLayout.addView(tile, tileLp);
                }
                navRows.add(navRow);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (row > 0) rowLp.topMargin = gap;
                contentBox.addView(rowLayout, rowLp);
            }
        } else {
            if (brightnessCard != null) {
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 54));
                blp.bottomMargin = dp(context, 8);
                contentBox.addView(brightnessCard, blp);
                focusOrder.add(brightnessCard);
                List<View> br = new ArrayList<>(); br.add(brightnessCard); navRows.add(br);
            }
            int gap = dp(context, 9);
            int cardH = brightnessCard != null ? dp(context, 64) : dp(context, 76);
            for (int row = 0; row < 4; row++) {
                LinearLayout rowLayout = new LinearLayout(context);
                rowLayout.setOrientation(LinearLayout.HORIZONTAL);
                rowLayout.setClipChildren(false);
                rowLayout.setClipToPadding(false);
                List<View> navRow = new ArrayList<>();
                for (int col = 0; col < 2; col++) {
                    TileSpec sp = specs.get(row * 2 + col);
                    int tileAcc = qsThemeIcons ? themeAccent : sp.accentColor;
                    View tile = buildTileView(
                            context, sp, sfx, regular, medium, qsStyle, qsFrost,
                            false, true, qsBorderless, qsThemeIcons, tileAcc, springLens, previewMode);
                    tile.setId(View.generateViewId());
                    focusOrder.add(tile);
                    navRow.add(tile);
                    LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(0, cardH, 1f);
                    if (col == 0) tileLp.rightMargin = gap / 2;
                    else tileLp.leftMargin = gap / 2;
                    rowLayout.addView(tile, tileLp);
                }
                navRows.add(navRow);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (row > 0) rowLp.topMargin = gap;
                contentBox.addView(rowLayout, rowLp);
            }
        }

        for (int r = 0; r < navRows.size(); r++) {
            List<View> row = navRows.get(r);
            for (int c = 0; c < row.size(); c++) {
                View v = row.get(c);
                v.setNextFocusLeftId(c > 0 ? row.get(c - 1).getId() : v.getId());
                v.setNextFocusRightId(c + 1 < row.size() ? row.get(c + 1).getId() : v.getId());
                if (r > 0) {
                    List<View> upRow = navRows.get(r - 1);
                    int upIdx = Math.min(upRow.size() - 1, Math.round((float) c * Math.max(0, upRow.size() - 1) / Math.max(1, row.size() - 1)));
                    v.setNextFocusUpId(upRow.get(upIdx).getId());
                } else {
                    v.setNextFocusUpId(v.getId());
                }
                if (r + 1 < navRows.size()) {
                    List<View> dnRow = navRows.get(r + 1);
                    int dnIdx = Math.min(dnRow.size() - 1, Math.round((float) c * Math.max(0, dnRow.size() - 1) / Math.max(1, row.size() - 1)));
                    v.setNextFocusDownId(dnRow.get(dnIdx).getId());
                } else {
                    v.setNextFocusDownId(v.getId());
                }
            }
        }

        lensStage.addView(springLens.lens, new FrameLayout.LayoutParams(0, 0));
        lensStage.addView(contentBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.addView(lensStage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams scrollLp = (!effectiveFloating || isBlade)
                ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        card.addView(scroll, scrollLp);
        scrim.addView(card, cardLp);

        QuickSettingsOverlayService svc = sInstance;
        if (svc != null && !previewMode) {
            svc.panelCard = card;
        }

        if (previewMode) {
            if (!focusOrder.isEmpty()) {
                final View sample = focusOrder.get(0);
                final float sampleRad = dp(context, (isControlCenter || isExpanded || (!isBlade && !isCompact)) ? 15f : 13f);
                if (qsBorderless) {
                    sample.post(() -> springLens.moveTo(sample, sampleRad, themeAccent, true));
                } else if (sample.getBackground() instanceof TileGlassDrawable) {
                    ((TileGlassDrawable) sample.getBackground()).setFocused(true);
                }
            }
        } else {
            float slideDist = isLeft ? -dp(context, 48) : dp(context, 48);
            card.setTranslationX(slideDist);
            card.setAlpha(0f);
            card.animate()
                    .translationX(0f)
                    .alpha(1f)
                    .setDuration(220)
                    .setInterpolator(new DecelerateInterpolator(1.7f))
                    .withEndAction(() -> {
                        card.invalidate();
                        for (View tv : focusOrder) tv.invalidate();
                    })
                    .start();

            if (!focusOrder.isEmpty()) {
                final View firstTile = focusOrder.get(0);
                firstTile.post(firstTile::requestFocus);
            }
        }

        applyViewSoundPolicy(scrim);
        return scrim;
    }

    private static View buildStatusChip(Context context, String text, int dotColor, Typeface regular, Typeface medium) {
        LinearLayout chip = new LinearLayout(context);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(context, 8), dp(context, 4), dp(context, 8), dp(context, 4));
        chip.setBackground(new Drawable() {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF r = new RectF();
            @Override
            public void draw(Canvas canvas) {
                r.set(getBounds());
                float rad = r.height() * 0.5f;
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x1EFFFFFF);
                canvas.drawRoundRect(r, rad, rad, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, dp(context, 0.8f)));
                p.setColor(0x28FFFFFF);
                r.inset(0.5f, 0.5f);
                canvas.drawRoundRect(r, Math.max(0f, rad - 0.5f), Math.max(0f, rad - 0.5f), p);
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(ColorFilter cf) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        });
        if (dotColor != 0) {
            View dot = new View(context);
            dot.setBackground(new Drawable() {
                private final Paint dpPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override
                public void draw(Canvas c) {
                    dpPaint.setColor(dotColor);
                    float cx = getBounds().exactCenterX(), cy = getBounds().exactCenterY();
                    c.drawCircle(cx, cy, Math.min(cx, cy), dpPaint);
                }
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(ColorFilter cf) {}
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            });
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(context, 6), dp(context, 6));
            dlp.rightMargin = dp(context, 5);
            chip.addView(dot, dlp);
        }
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTypeface(medium);
        tv.setIncludeFontPadding(false);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(context, 10.5f));
        tv.setTextColor(0xE8F8FAFC);
        chip.addView(tv);
        return chip;
    }

    private static void drawSunVectorIcon(Canvas c, int w, int h, int color, Paint p) {
        p.reset();
        p.setAntiAlias(true);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        float size = Math.min(w, h);
        float sw = Math.max(1.8f, size * 0.088f);
        p.setStrokeWidth(sw);
        p.setStrokeCap(Paint.Cap.ROUND);
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        c.drawCircle(cx, cy, size * 0.205f, p);
        float rIn = size * 0.335f;
        float rOut = size * 0.445f;
        for (int i = 0; i < 8; i++) {
            double ang = i * (Math.PI / 4.0);
            float cos = (float) Math.cos(ang);
            float sin = (float) Math.sin(ang);
            c.drawLine(cx + cos * rIn, cy + sin * rIn, cx + cos * rOut, cy + sin * rOut, p);
        }
    }

    private static View buildBrightnessControlView(
            Context context,
            LauncherStore store,
            UiSoundEngine sfx,
            Typeface regular,
            Typeface medium,
            String qsStyle,
            int qsFrost,
            boolean borderless,
            QsSpringLens springLens,
            boolean previewMode) {

        final int[] ramp = resolveWallpaperBrightnessRamp(store);
        final int startCol = ramp[0];
        final int midCol = ramp[1];
        final int shoulderCol = ramp[2];
        final int tipCol = ramp[3];
        final int labelCol = ramp[4];

        final int savedPct = store != null ? Math.max(10, Math.min(100, store.number("qs_brightness", 100))) : 100;
        final int[] brightPct = new int[]{savedPct};
        final float[] animPct = new float[]{savedPct};
        final android.animation.ValueAnimator[] barAnimRef = new android.animation.ValueAnimator[1];
        final float cornerRad = dp(context, 15f);

        LinearLayout card = new LinearLayout(context) {
            @Override
            public void playSoundEffect(int soundConstant) {}

            @Override
            protected void onDetachedFromWindow() {
                if (barAnimRef[0] != null) {
                    barAnimRef[0].cancel();
                    barAnimRef[0] = null;
                }
                super.onDetachedFromWindow();
            }
        };
        card.setSoundEffectsEnabled(false);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        card.setPadding(dp(context, 13), dp(context, 7), dp(context, 13), dp(context, 6));
        if (previewMode) {
            card.setFocusable(false);
            card.setClickable(false);
        } else {
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            card.setClickable(true);
        }

        final TileGlassDrawable bg = new TileGlassDrawable(context, card, midCol, qsStyle, qsFrost, borderless, true, cornerRad);
        card.setBackground(bg);

        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setClipChildren(false);

        final View sunIcon = new View(context) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override
            protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                int iconCol = card.isFocused() ? blendRgb(labelCol, 0xFFFFFFFF, 0.22f) : labelCol;
                drawSunVectorIcon(canvas, getWidth(), getHeight(), iconCol, p);
            }
        };
        LinearLayout.LayoutParams sunLp = new LinearLayout.LayoutParams(dp(context, 17), dp(context, 17));
        sunLp.rightMargin = dp(context, 8);
        headerRow.addView(sunIcon, sunLp);

        TextView label = new TextView(context);
        label.setText("Ambient Dim");
        label.setTypeface(medium);
        label.setIncludeFontPadding(false);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(context, 12.5f));
        label.setTextColor(0xF2F8FAFC);
        headerRow.addView(label);

        final TextView hintView = new TextView(context);
        hintView.setText(brightPct[0] <= 55 ? "  ·  ◀ ▶ Adjust · OK Full" : "  ·  ◀ ▶ Adjust · OK Dim");
        hintView.setTypeface(regular);
        hintView.setIncludeFontPadding(false);
        hintView.setSingleLine(true);
        hintView.setEllipsize(TextUtils.TruncateAt.END);
        hintView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(context, 9.8f));
        hintView.setTextColor(0xB4E2E8F0);
        hintView.setAlpha(0f);
        headerRow.addView(hintView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView pctView = new TextView(context);
        pctView.setTypeface(medium);
        pctView.setIncludeFontPadding(false);
        pctView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(context, 12.5f));
        pctView.setText(brightPct[0] + "%");
        pctView.setTextColor(labelCol);
        headerRow.addView(pctView);

        card.addView(headerRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final View barView = new View(context) {
            private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF trackRect = new RectF();
            private final RectF fillRect = new RectF();
            private final Path clipPath = new Path();

            @Override
            protected void onDraw(Canvas canvas) {
                int w = getWidth(), h = getHeight();
                if (w <= 0 || h <= 0) return;

                float trackH = dp(context, 10f);
                float top = (h - trackH) * 0.5f;
                float cy = h * 0.5f;
                float rad = trackH * 0.5f;
                trackRect.set(0f, top, w, top + trackH);

                // 1. Recessed dark glass groove
                trackPaint.setStyle(Paint.Style.FILL);
                trackPaint.setShader(new LinearGradient(
                        0f, top, 0f, top + trackH,
                        0x6E070A12, 0x42182030, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(trackRect, rad, rad, trackPaint);
                trackPaint.setShader(null);

                // 2. Subtle groove inner rim
                float rimW = Math.max(1f, dp(context, 0.85f));
                rimPaint.setStyle(Paint.Style.STROKE);
                rimPaint.setStrokeWidth(rimW);
                rimPaint.setShader(new LinearGradient(
                        0f, top, 0f, top + trackH,
                        0x2CFFFFFF, 0x16FFFFFF, Shader.TileMode.CLAMP));
                RectF rimR = new RectF(trackRect);
                rimR.inset(rimW * 0.5f, rimW * 0.5f);
                canvas.drawRoundRect(rimR, Math.max(0f, rad - rimW * 0.5f), Math.max(0f, rad - rimW * 0.5f), rimPaint);
                rimPaint.setShader(null);

                float inset = Math.max(1f, dp(context, 1.0f));
                float innerH = Math.max(2f, trackH - inset * 2f);
                float innerRad = innerH * 0.5f;
                float maxFillW = Math.max(innerH, w - inset * 2f);
                float fraction = Math.max(0f, Math.min(1f, animPct[0] / 100f));
                float fillW = Math.max(innerH, maxFillW * fraction);
                float fillRight = Math.min(w - inset, inset + fillW);
                fillRect.set(inset, top + inset, fillRight, top + trackH - inset);

                // 3. Soft vertical ambient bloom around the white-hot leading tip
                float tipX = fillRight - innerRad;
                float auraR = Math.max(1f, trackH * 0.92f);
                glowPaint.setStyle(Paint.Style.FILL);
                glowPaint.setShader(new RadialGradient(
                        tipX, cy, auraR,
                        new int[]{(tipCol & 0x00FFFFFF) | 0x38000000, (midCol & 0x00FFFFFF) | 0x1C000000, 0x00000000},
                        new float[]{0f, 0.52f, 1f},
                        Shader.TileMode.CLAMP));
                canvas.drawCircle(tipX, cy, auraR, glowPaint);
                glowPaint.setShader(null);

                // 4. Optical light spill bleeding forward into the dark track past the glowing tip
                canvas.save();
                clipPath.reset();
                clipPath.addRoundRect(trackRect, rad, rad, Path.Direction.CW);
                canvas.clipPath(clipPath);
                float spillR = Math.max(1f, dp(context, 17f));
                glowPaint.setShader(new RadialGradient(
                        fillRight - innerRad * 0.35f, cy, spillR,
                        new int[]{(shoulderCol & 0x00FFFFFF) | 0x76000000, (midCol & 0x00FFFFFF) | 0x28000000, 0x00000000},
                        new float[]{0f, 0.44f, 1f},
                        Shader.TileMode.CLAMP));
                canvas.drawCircle(fillRight - innerRad * 0.35f, cy, spillR, glowPaint);
                glowPaint.setShader(null);
                canvas.restore();

                // 5. Main 4-stop luminous wallpaper-extracted filament gradient
                fillPaint.setStyle(Paint.Style.FILL);
                fillPaint.setShader(new LinearGradient(
                        inset, 0f, fillRight, 0f,
                        new int[]{startCol, midCol, shoulderCol, tipCol},
                        new float[]{0f, 0.46f, 0.84f, 1.0f},
                        Shader.TileMode.CLAMP));
                canvas.drawRoundRect(fillRect, innerRad, innerRad, fillPaint);

                // 6. Subtle cylindrical top sheen + incandescent tip core inside the filament
                canvas.save();
                clipPath.reset();
                clipPath.addRoundRect(fillRect, innerRad, innerRad, Path.Direction.CW);
                canvas.clipPath(clipPath);
                fillPaint.setShader(new LinearGradient(
                        0f, fillRect.top, 0f, fillRect.top + innerH * 0.48f,
                        0x2AFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawRect(fillRect.left, fillRect.top, fillRect.right, fillRect.top + innerH * 0.48f, fillPaint);
                float coreR = Math.max(1f, innerH * 0.95f);
                fillPaint.setShader(new RadialGradient(
                        fillRight - innerRad * 0.65f, cy, coreR,
                        new int[]{0x84FFFFFF, 0x00FFFFFF},
                        new float[]{0f, 1f},
                        Shader.TileMode.CLAMP));
                canvas.drawCircle(fillRight - innerRad * 0.65f, cy, coreR, fillPaint);
                fillPaint.setShader(null);
                canvas.restore();
            }
        };
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 18));
        barLp.topMargin = dp(context, 4);
        card.addView(barView, barLp);

        final IntStepCallback updateBrightness = nextPct -> {
            int clamped = Math.max(10, Math.min(100, nextPct));
            brightPct[0] = clamped;
            pctView.setText(clamped + "%");
            hintView.setText(clamped <= 55 ? "  ·  ◀ ▶ Adjust · OK Full" : "  ·  ◀ ▶ Adjust · OK Dim");
            sunIcon.invalidate();
            applyScreenBrightness(context, store, clamped, true);

            if (barAnimRef[0] != null) barAnimRef[0].cancel();
            android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(animPct[0], (float) clamped);
            va.setDuration(120);
            va.setInterpolator(new DecelerateInterpolator(1.35f));
            va.addUpdateListener(anim -> {
                animPct[0] = (Float) anim.getAnimatedValue();
                barView.invalidate();
            });
            barAnimRef[0] = va;
            va.start();
        };

        if (!previewMode) {
            card.setTag((InlineHorizontalHandler) delta -> {
                int step = delta > 0 ? 5 : -5;
                int target = Math.max(10, Math.min(100, brightPct[0] + step));
                if (target != brightPct[0]) {
                    updateBrightness.onValue(target);
                    if (sfx != null) {
                        int sw = context.getResources().getDisplayMetrics().widthPixels;
                        sfx.playFocus(card, sw, delta);
                    }
                } else if (sfx != null) {
                    sfx.playDetent(0.72f, 50);
                }
                return true;
            });

            card.setOnClickListener(v -> {
                int nightPreset = store != null ? Math.max(15, Math.min(65, store.number("qs_brightness_night", 45))) : 45;
                int target = brightPct[0] > 55 ? nightPreset : 100;
                updateBrightness.onValue(target);
                if (sfx != null) {
                    int sw = context.getResources().getDisplayMetrics().widthPixels;
                    sfx.playSelect(v, sw);
                }
            });

            card.setOnFocusChangeListener((v, hasFocus) -> {
                bg.setFocused(hasFocus);
                sunIcon.invalidate();
                label.setTextColor(hasFocus ? 0xFFFFFFFF : 0xF2F8FAFC);
                hintView.animate().cancel();
                hintView.animate().alpha(hasFocus ? 0.9f : 0f).setDuration(150).start();
                if (hasFocus && springLens != null && borderless) {
                    springLens.moveTo(card, cornerRad, midCol, false);
                }
                if (hasFocus && sfx != null) {
                    if (android.os.SystemClock.uptimeMillis() - sLastNavMs < 350L) {
                        int sw = context.getResources().getDisplayMetrics().widthPixels;
                        sfx.playFocus(v, sw, sLastNavDir);
                    }
                }
            });
        }

        return card;
    }

    private static int blendRgb(int c1, int c2, float t) {
        int r = Math.round(Color.red(c1) * (1f - t) + Color.red(c2) * t);
        int g = Math.round(Color.green(c1) * (1f - t) + Color.green(c2) * t);
        int b = Math.round(Color.blue(c1) * (1f - t) + Color.blue(c2) * t);
        return Color.rgb(Math.max(0, Math.min(255, r)), Math.max(0, Math.min(255, g)), Math.max(0, Math.min(255, b)));
    }

    private static View buildTileView(
            Context context,
            TileSpec spec,
            UiSoundEngine sfx,
            Typeface regular,
            Typeface medium,
            String qsStyle,
            int qsFrost,
            boolean horizontal,
            boolean heroTile,
            boolean borderless,
            boolean themeIcons,
            int accentColor,
            QsSpringLens springLens,
            boolean previewMode) {

        LinearLayout tile = new LinearLayout(context) {
            @Override
            public void playSoundEffect(int soundConstant) {}
        };
        tile.setSoundEffectsEnabled(false);
        tile.setClipChildren(false);
        tile.setClipToPadding(false);
        if (previewMode) {
            tile.setFocusable(false);
            tile.setFocusableInTouchMode(false);
            tile.setClickable(false);
        } else {
            tile.setFocusable(true);
            tile.setFocusableInTouchMode(true);
            tile.setClickable(true);
        }

        final float cornerRad = dp(context, heroTile ? 15f : 13f);
        final TileGlassDrawable bg = new TileGlassDrawable(context, tile, accentColor, qsStyle, qsFrost, borderless, heroTile, cornerRad);
        tile.setBackground(bg);

        final View iconView = new View(context) {
            private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override
            protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                int iconCol;
                if (themeIcons) {
                    iconCol = tile.isFocused() ? accentColor : 0xE6FFFFFF;
                } else {
                    iconCol = tile.isFocused() ? 0xFFFFFFFF : spec.accentColor;
                }
                drawTileVectorIcon(canvas, spec.iconType, getWidth(), getHeight(), iconCol, iconPaint);
            }
        };

        TextView titleView = new TextView(context);
        titleView.setText(spec.title);
        titleView.setTypeface(medium);
        titleView.setIncludeFontPadding(false);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setTextColor(0xF0F8FAFC);

        TextView subView = new TextView(context);
        subView.setText(spec.subtitle);
        subView.setTypeface(regular);
        subView.setIncludeFontPadding(false);
        subView.setSingleLine(true);
        subView.setEllipsize(TextUtils.TruncateAt.END);
        subView.setTextColor(0x88CBD5E1);

        final View[] chevronRef = new View[1];
        final View[] iconBadgeRef = new View[1];

        if (horizontal) {
            tile.setOrientation(LinearLayout.HORIZONTAL);
            tile.setGravity(Gravity.CENTER_VERTICAL);
            tile.setPadding(dp(context, 10), dp(context, 4), dp(context, 12), dp(context, 4));

            int badgeSz = dp(context, 28);
            int innerIconSz = dp(context, 16);
            FrameLayout iconBadge = new FrameLayout(context);
            iconBadge.setBackground(new Drawable() {
                private final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF br = new RectF();
                @Override
                public void draw(Canvas c) {
                    br.set(getBounds());
                    float rad = dp(context, 8f);
                    bp.setStyle(Paint.Style.FILL);
                    if (tile.isFocused()) {
                        bp.setColor((accentColor & 0x00FFFFFF) | 0x2C000000);
                    } else {
                        bp.setColor(borderless ? 0x14FFFFFF : 0x18FFFFFF);
                    }
                    c.drawRoundRect(br, rad, rad, bp);
                    if (!borderless) {
                        bp.setStyle(Paint.Style.STROKE);
                        bp.setStrokeWidth(Math.max(1f, dp(context, 0.8f)));
                        bp.setColor(tile.isFocused() ? ((accentColor & 0x00FFFFFF) | 0x66000000) : 0x22FFFFFF);
                        br.inset(0.5f, 0.5f);
                        c.drawRoundRect(br, Math.max(0f, rad - 0.5f), Math.max(0f, rad - 0.5f), bp);
                    }
                }
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(ColorFilter cf) {}
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            });
            iconBadge.addView(iconView, new FrameLayout.LayoutParams(innerIconSz, innerIconSz, Gravity.CENTER));
            iconBadgeRef[0] = iconBadge;
            tile.addView(iconBadge, new LinearLayout.LayoutParams(badgeSz, badgeSz));

            LinearLayout textCol = new LinearLayout(context);
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.setGravity(Gravity.CENTER_VERTICAL);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(context, 13.5f));
            textCol.addView(titleView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            subView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(context, 10.5f));
            subView.setPadding(0, 0, 0, dp(context, 1));
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(context, 2);
            textCol.addView(subView, subLp);

            LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            textLp.leftMargin = dp(context, 11);
            textLp.rightMargin = dp(context, 6);
            tile.addView(textCol, textLp);

            TextView chevron = new TextView(context);
            chevron.setText("›");
            chevron.setTypeface(medium);
            chevron.setIncludeFontPadding(false);
            chevron.setPadding(dp(context, 2), 0, dp(context, 4), 0);
            chevron.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(context, 17f));
            chevron.setTextColor(0x4AE2E8F0);
            chevronRef[0] = chevron;
            tile.addView(chevron, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER_VERTICAL);
            tile.setPadding(dp(context, 12), dp(context, 8), dp(context, 11), dp(context, 8));

            LinearLayout topRow = new LinearLayout(context);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);

            int iconSize = dp(context, 18);
            topRow.addView(iconView, new LinearLayout.LayoutParams(iconSize, iconSize));

            titleView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(context, 13f));
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            titleLp.leftMargin = dp(context, 8);
            topRow.addView(titleView, titleLp);

            tile.addView(topRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            subView.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(context, 10.5f));
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(context, 5);
            tile.addView(subView, subLp);
        }

        if (!previewMode) {
            tile.setOnFocusChangeListener((v, hasFocus) -> {
                bg.setFocused(hasFocus);
                iconView.invalidate();
                if (iconBadgeRef[0] != null) iconBadgeRef[0].invalidate();
                titleView.setTextColor(hasFocus ? 0xFFFFFFFF : 0xF0F8FAFC);
                subView.setTextColor(hasFocus ? 0xDCE2E8F0 : 0x88CBD5E1);
                if (chevronRef[0] instanceof TextView) {
                    TextView ch = (TextView) chevronRef[0];
                    ch.setTextColor(hasFocus ? 0xF2FFFFFF : 0x4AE2E8F0);
                    ch.animate().cancel();
                    ch.animate().translationX(hasFocus ? dp(context, 3f) : 0f).setDuration(150).start();
                }
                if (hasFocus && springLens != null && borderless) {
                    springLens.moveTo(tile, cornerRad, accentColor, false);
                }
                if (!borderless) {
                    v.setTranslationZ(hasFocus ? dp(context, 5) : 0f);
                    float targetScale = hasFocus ? (horizontal ? 1.014f : 1.022f) : 1.0f;
                    v.animate().cancel();
                    v.animate().scaleX(targetScale).scaleY(targetScale)
                            .setDuration(150).setInterpolator(new DecelerateInterpolator(1.5f)).start();
                }
                if (hasFocus && sfx != null) {
                    if (android.os.SystemClock.uptimeMillis() - sLastNavMs < 350L) {
                        int sw = context.getResources().getDisplayMetrics().widthPixels;
                        sfx.playFocus(v, sw, sLastNavDir);
                    }
                }
            });

            tile.setOnClickListener(v -> {
                if (sfx != null) {
                    int sw = context.getResources().getDisplayMetrics().widthPixels;
                    sfx.playSelect(v, sw);
                }
                if (spec.action != null) spec.action.run();
            });
        }

        return tile;
    }

    private static void drawTileVectorIcon(Canvas c, String type, int w, int h, int color, Paint p) {
        p.reset();
        p.setAntiAlias(true);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        float sw = Math.max(2f, w * 0.095f);
        p.setStrokeWidth(sw);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float r = Math.min(w, h) * 0.34f;

        if ("settings".equals(type)) {
            c.drawCircle(cx, cy, r * 0.52f, p);
            for (int i = 0; i < 8; i++) {
                double ang = i * Math.PI / 4.0;
                float x1 = cx + (float) Math.cos(ang) * (r * 0.72f);
                float y1 = cy + (float) Math.sin(ang) * (r * 0.72f);
                float x2 = cx + (float) Math.cos(ang) * (r * 1.05f);
                float y2 = cy + (float) Math.sin(ang) * (r * 1.05f);
                c.drawLine(x1, y1, x2, y2, p);
            }
        } else if ("sliders".equals(type)) {
            float y1 = h * 0.28f, y2 = h * 0.50f, y3 = h * 0.72f;
            float xL = w * 0.16f, xR = w * 0.84f;
            c.drawLine(xL, y1, xR, y1, p);
            c.drawLine(xL, y2, xR, y2, p);
            c.drawLine(xL, y3, xR, y3, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(w * 0.38f, y1, sw * 1.15f, p);
            c.drawCircle(w * 0.66f, y2, sw * 1.15f, p);
            c.drawCircle(w * 0.46f, y3, sw * 1.15f, p);
        } else if ("wifi".equals(type)) {
            RectF arc1 = new RectF(cx - r * 1.05f, cy - r * 0.65f, cx + r * 1.05f, cy + r * 1.45f);
            RectF arc2 = new RectF(cx - r * 0.68f, cy - r * 0.28f, cx + r * 0.68f, cy + r * 1.08f);
            c.drawArc(arc1, 220f, 100f, false, p);
            c.drawArc(arc2, 220f, 100f, false, p);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(cx, cy + r * 0.55f, sw * 0.9f, p);
        } else if ("bluetooth".equals(type)) {
            Path path = new Path();
            path.moveTo(cx - r * 0.45f, cy - r * 0.45f);
            path.lineTo(cx + r * 0.45f, cy + r * 0.45f);
            path.lineTo(cx, cy + r * 0.95f);
            path.lineTo(cx, cy - r * 0.95f);
            path.lineTo(cx + r * 0.45f, cy - r * 0.45f);
            path.lineTo(cx - r * 0.45f, cy + r * 0.45f);
            c.drawPath(path, p);
        } else if ("display".equals(type)) {
            RectF rect = new RectF(w * 0.14f, h * 0.20f, w * 0.86f, h * 0.68f);
            c.drawRoundRect(rect, sw, sw, p);
            c.drawLine(w * 0.34f, h * 0.82f, w * 0.66f, h * 0.82f, p);
            c.drawLine(cx, h * 0.68f, cx, h * 0.82f, p);
        } else if ("hdmi".equals(type)) {
            Path port = new Path();
            port.moveTo(w * 0.16f, h * 0.32f);
            port.lineTo(w * 0.84f, h * 0.32f);
            port.lineTo(w * 0.84f, h * 0.56f);
            port.lineTo(w * 0.70f, h * 0.70f);
            port.lineTo(w * 0.30f, h * 0.70f);
            port.lineTo(w * 0.16f, h * 0.56f);
            port.close();
            c.drawPath(port, p);
            c.drawLine(w * 0.34f, h * 0.48f, w * 0.66f, h * 0.48f, p);
        } else if ("luma".equals(type)) {
            Path star = new Path();
            star.moveTo(cx, cy - r);
            star.quadTo(cx, cy, cx + r, cy);
            star.quadTo(cx, cy, cx, cy + r);
            star.quadTo(cx, cy, cx - r, cy);
            star.quadTo(cx, cy, cx, cy - r);
            star.close();
            c.drawPath(star, p);
        } else if ("power".equals(type)) {
            RectF arc = new RectF(cx - r * 0.85f, cy - r * 0.85f, cx + r * 0.85f, cy + r * 0.85f);
            c.drawArc(arc, -60f, 300f, false, p);
            c.drawLine(cx, cy - r * 0.95f, cx, cy - r * 0.1f, p);
        } else {
            // Moon / Screensaver
            c.drawArc(new RectF(cx - r * 0.85f, cy - r * 0.85f, cx + r * 0.85f, cy + r * 0.85f),
                    35f, 270f, false, p);
        }
    }

    private static Drawable buildLiquidGlassPanelDrawable(
            Context context, View anchor, float radiusDp, String qsStyle, int qsFrost) {
        return buildLiquidGlassPanelDrawable(context, anchor, radiusDp, qsStyle, qsFrost, 0xFF111824, 0xFF7DD3FC, true, false);
    }

    private static Drawable buildLiquidGlassPanelDrawable(
            Context context, View anchor, float radiusDp, String qsStyle, int qsFrost,
            int themeBaseRgb, int themeAccent, boolean isFloating, boolean isLeft) {
        final float radius = dp(context, radiusDp);
        final float stroke = Math.max(1.25f, dp(context, 1.15f));
        final int screenW = context.getResources().getDisplayMetrics().widthPixels;
        final int screenH = context.getResources().getDisplayMetrics().heightPixels;
        final String style = qsStyle != null ? qsStyle : "frosted";
        final float frostScale = qsFrost <= 0 ? 0.35f : Math.max(0.35f, Math.min(2.0f, qsFrost / 42f));
        final int baseRgb = themeBaseRgb & 0x00FFFFFF;
        final int darkFloorRgb = blendRgb(themeBaseRgb, 0xFF07090F, 0.45f) & 0x00FFFFFF;
        return new Drawable() {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF rect = new RectF();
            private final int[] loc = new int[2];
            private final Matrix shaderMatrix = new Matrix();
            private final LiquidGlassRenderer.AsyncPatchBuffer asyncBuf = new LiquidGlassRenderer.AsyncPatchBuffer();
            private boolean hasRequested;
            private android.graphics.Bitmap lastBackdrop;
            private int lastX = Integer.MIN_VALUE, lastY = Integer.MIN_VALUE, lastW, lastH;

            @Override
            public void draw(Canvas canvas) {
                rect.set(getBounds());
                if (rect.width() <= 0 || rect.height() <= 0) return;

                if (anchor != null) {
                    anchor.getLocationOnScreen(loc);
                }

                int adaptiveCol = "adaptive".equals(style)
                        ? LiquidGlassRenderer.getExtractedOverlayColor()
                        : themeBaseRgb;

                // 0. Cohesive deep base so noisy video/wallpaper edges never cause muddy streaks behind text
                if (!"liquid_glass".equals(style)) {
                    p.setStyle(Paint.Style.FILL);
                    p.setShader(null);
                    p.setColor(("solid_dark".equals(style) ? 0xF5000000 : 0xB8000000) | darkFloorRgb);
                    canvas.drawRoundRect(rect, radius, radius, p);
                }

                // 1A. Frosted mode: blend blurred screen/wallpaper softly over the smoked base (no harsh streaks)
                if ("frosted".equals(style)) {
                    android.graphics.Bitmap blurred = LiquidGlassRenderer.getFrostedOverlayBackdrop();
                    if (blurred != null && !blurred.isRecycled() && screenW > 0 && screenH > 0) {
                        BitmapShader bs = new BitmapShader(blurred, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                        shaderMatrix.reset();
                        shaderMatrix.postScale(
                                (float) screenW / blurred.getWidth(),
                                (float) screenH / blurred.getHeight());
                        shaderMatrix.postTranslate(-loc[0], -loc[1]);
                        bs.setLocalMatrix(shaderMatrix);
                        p.setStyle(Paint.Style.FILL);
                        p.setAlpha(118);
                        p.setShader(bs);
                        canvas.drawRoundRect(rect, radius, radius, p);
                        p.setShader(null);
                        p.setAlpha(255);
                    }
                }

                // 1B. Subtle outer bevel-ring optical refraction
                if (!"solid_dark".equals(style) && isFloating) {
                    android.graphics.Bitmap backdrop = LiquidGlassRenderer.getOverlayBackdrop();
                    if (backdrop != null && anchor != null && screenW > 0 && screenH > 0) {
                        int iw = Math.round(rect.width()), ih = Math.round(rect.height());
                        if (!hasRequested || lastBackdrop != backdrop
                                || Math.abs(loc[0] - lastX) > 2 || Math.abs(loc[1] - lastY) > 2
                                || iw != lastW || ih != lastH) {
                            float bevelW = dp(context, "frosted".equals(style) ? 10f : 16f);
                            float refrH = dp(context, "frosted".equals(style) ? 20f : 36f);
                            float tintStr = "adaptive".equals(style) ? 0.42f : 0.28f;
                            asyncBuf.requestRender(
                                    anchor, backdrop, screenW, screenH, loc[0], loc[1],
                                    rect.width(), rect.height(), radius, bevelW, refrH,
                                    0.14f, 1.55f, 0.36f, adaptiveCol, tintStr, true);
                            hasRequested = true;
                            lastBackdrop = backdrop;
                            lastX = loc[0];
                            lastY = loc[1];
                            lastW = iw;
                            lastH = ih;
                        }
                        android.graphics.Bitmap frontPatch = asyncBuf.getFront();
                        if (frontPatch != null) {
                            p.setAlpha("frosted".equals(style) ? 140 : 220);
                            LiquidGlassRenderer.drawPatch(canvas, frontPatch, rect, p);
                            p.setAlpha(255);
                        }
                    }
                }

                // 2. Satin interior surface tint matched to Luma's wallpaper palette
                p.setStyle(Paint.Style.FILL);
                if ("solid_dark".equals(style)) {
                    p.setShader(new LinearGradient(
                            0f, rect.top, 0f, rect.bottom,
                            (0xF6 << 24) | baseRgb, (0xFA << 24) | darkFloorRgb,
                            Shader.TileMode.CLAMP));
                } else if ("adaptive".equals(style)) {
                    int aTop = Math.min(230, Math.max(120, Math.round(148 * frostScale)));
                    int aBot = Math.min(242, Math.max(150, Math.round(186 * frostScale)));
                    int cTop = (adaptiveCol & 0x00FFFFFF) | (aTop << 24);
                    int rB = Math.max(0, (int) (Color.red(adaptiveCol) * 0.45f));
                    int gB = Math.max(0, (int) (Color.green(adaptiveCol) * 0.45f));
                    int bB = Math.max(0, (int) (Color.blue(adaptiveCol) * 0.52f));
                    int cBot = Color.argb(aBot, rB, gB, bB);
                    p.setShader(new LinearGradient(
                            rect.left, rect.top, rect.right, rect.bottom,
                            cTop, cBot, Shader.TileMode.CLAMP));
                } else if ("frosted".equals(style)) {
                    int aTop = Math.min(226, Math.max(122, Math.round(148 * frostScale)));
                    int aBot = Math.min(240, Math.max(152, Math.round(184 * frostScale)));
                    p.setShader(new LinearGradient(
                            0f, rect.top, 0f, rect.bottom,
                            (aTop << 24) | baseRgb,
                            (aBot << 24) | darkFloorRgb,
                            Shader.TileMode.CLAMP));
                } else {
                    // Liquid glass
                    int aTop = Math.min(205, Math.max(76, Math.round(98 * frostScale)));
                    int aBot = Math.min(224, Math.max(102, Math.round(132 * frostScale)));
                    p.setShader(new LinearGradient(
                            0f, rect.top, 0f, rect.bottom,
                            (aTop << 24) | baseRgb,
                            (aBot << 24) | darkFloorRgb,
                            Shader.TileMode.CLAMP));
                }
                canvas.drawRoundRect(rect, radius, radius, p);
                p.setShader(null);

                // 3. Soft diagonal ambient sheen & subtle accent bounce
                int causticColor = (themeAccent & 0x00FFFFFF) | 0x1A000000;
                p.setShader(new LinearGradient(
                        rect.left, rect.top, rect.right, rect.bottom,
                        new int[]{0x16FFFFFF, 0x00FFFFFF, 0x00FFFFFF, causticColor},
                        new float[]{0f, 0.28f, 0.76f, 1f},
                        Shader.TileMode.CLAMP));
                canvas.drawRoundRect(rect, radius, radius, p);
                p.setShader(null);

                // 4. Delicate top crown catchlight
                float domeH = Math.min(dp(context, 46), rect.height() * 0.22f);
                canvas.save();
                canvas.clipRect(rect.left, rect.top, rect.right, rect.top + domeH);
                p.setShader(new LinearGradient(
                        0f, rect.top, 0f, rect.top + domeH,
                        0x18FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(rect, radius, radius, p);
                canvas.restore();
                p.setShader(null);

                // 5. Refined specular rim (full rounded rim when floating; ONLY inner vertical edge when docked)
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(stroke);
                int rimTint = (themeAccent & 0x00FFFFFF) | 0x48000000;
                if (isFloating && radius > 0f) {
                    p.setShader(new LinearGradient(
                            rect.left, rect.top, rect.right, rect.bottom,
                            new int[]{0x6CFFFFFF, 0x1EFFFFFF, 0x0D000000, rimTint, 0x4CFFFFFF},
                            new float[]{0f, 0.26f, 0.52f, 0.78f, 1f},
                            Shader.TileMode.CLAMP));
                    RectF strokeRect = new RectF(rect);
                    float inset = stroke * 0.5f;
                    strokeRect.inset(inset, inset);
                    canvas.drawRoundRect(strokeRect, Math.max(0f, radius - inset), Math.max(0f, radius - inset), p);
                } else {
                    // Edge-docked: crisp hairline only on the screen-facing inner edge
                    float edgeX = isLeft ? (rect.right - stroke * 0.5f) : (rect.left + stroke * 0.5f);
                    p.setShader(new LinearGradient(
                            edgeX, rect.top, edgeX, rect.bottom,
                            new int[]{0x18FFFFFF, 0x52FFFFFF, rimTint, 0x22FFFFFF},
                            new float[]{0f, 0.28f, 0.74f, 1f},
                            Shader.TileMode.CLAMP));
                    canvas.drawLine(edgeX, rect.top, edgeX, rect.bottom, p);
                }
                p.setShader(null);
            }

            @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }

    private static final class TileGlassDrawable extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Context context;
        private final float radius;
        private final float strokeWidth;
        private final int accentColor;
        private final String style;
        private final boolean borderless;
        private final boolean elevatedSurface;
        private boolean focused;

        TileGlassDrawable(Context context, View anchor, int accentColor, String qsStyle, int qsFrost,
                          boolean borderless, boolean elevatedSurface, float radiusPx) {
            this.context = context;
            this.radius = radiusPx;
            this.strokeWidth = Math.max(1.25f, dp(context, 1.25f));
            this.accentColor = accentColor;
            this.style = qsStyle != null ? qsStyle : "frosted";
            this.borderless = borderless;
            this.elevatedSurface = elevatedSurface;
        }

        void setFocused(boolean focused) {
            if (this.focused != focused) {
                this.focused = focused;
                invalidateSelf();
            }
        }

        @Override
        public void draw(Canvas canvas) {
            rect.set(getBounds());
            if (rect.width() <= 0 || rect.height() <= 0) return;

            // In borderless mode, the sliding QsSpringLens renders the active highlight behind this view.
            // Hero cards & the volume card keep a soft airy resting surface; list rows stay pure borderless.
            if (borderless) {
                if (elevatedSurface && !focused) {
                    p.setStyle(Paint.Style.FILL);
                    p.setShader(new LinearGradient(
                            0f, rect.top, 0f, rect.bottom,
                            0x14FFFFFF, 0x0BFFFFFF, Shader.TileMode.CLAMP));
                    canvas.drawRoundRect(rect, radius, radius, p);
                    p.setShader(null);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Math.max(1f, dp(context, 0.75f)));
                    p.setColor(0x16FFFFFF);
                    RectF sr = new RectF(rect);
                    sr.inset(0.5f, 0.5f);
                    canvas.drawRoundRect(sr, Math.max(0f, radius - 0.5f), Math.max(0f, radius - 0.5f), p);
                }
                return;
            }

            // Classic Outlined Pills mode (user-selectable alternative)
            p.setStyle(Paint.Style.FILL);
            if (focused) {
                int topTint = (accentColor & 0x00FFFFFF) | 0x38000000;
                int botTint = (accentColor & 0x00FFFFFF) | 0x1A000000;
                p.setShader(new LinearGradient(
                        rect.left, rect.top, rect.right, rect.bottom,
                        new int[]{topTint, 0x26FFFFFF, botTint},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            } else if ("solid_dark".equals(style)) {
                p.setShader(new LinearGradient(
                        0f, rect.top, 0f, rect.bottom,
                        0x99202938, 0xAA141B28, Shader.TileMode.CLAMP));
            } else {
                p.setShader(new LinearGradient(
                        0f, rect.top, 0f, rect.bottom,
                        0x1CFFFFFF, 0x0EFFFFFF, Shader.TileMode.CLAMP));
            }
            canvas.drawRoundRect(rect, radius, radius, p);
            p.setShader(null);

            p.setStyle(Paint.Style.STROKE);
            float sw = focused ? strokeWidth * 1.25f : Math.max(1f, dp(context, 0.9f));
            p.setStrokeWidth(sw);
            if (focused) {
                int chrom = (accentColor & 0x00FFFFFF) | 0x9C000000;
                p.setShader(new LinearGradient(
                        rect.left, rect.top, rect.right, rect.bottom,
                        new int[]{0xE8FFFFFF, chrom, 0xA8FFFFFF},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            } else {
                p.setShader(new LinearGradient(
                        rect.left, rect.top, rect.right, rect.bottom,
                        new int[]{0x38FFFFFF, 0x14FFFFFF, 0x26FFFFFF},
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            }
            RectF strokeRect = new RectF(rect);
            float inset = sw * 0.5f;
            strokeRect.inset(inset, inset);
            canvas.drawRoundRect(strokeRect, Math.max(0f, radius - inset), Math.max(0f, radius - inset), p);
            p.setShader(null);
        }

        @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static final class TileSpec {
        final String iconType;
        final String title;
        final String subtitle;
        final int accentColor;
        final Runnable action;

        TileSpec(String iconType, String title, String subtitle, int accentColor, Runnable action) {
            this.iconType = iconType;
            this.title = title;
            this.subtitle = subtitle;
            this.accentColor = accentColor;
            this.action = action;
        }
    }

    private static boolean isNetworkConnected(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                NetworkInfo info = cm.getActiveNetworkInfo();
                return info != null && info.isConnected();
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static String getNetworkChipLabel(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                NetworkInfo info = cm.getActiveNetworkInfo();
                if (info != null && info.isConnected()) {
                    if (info.getType() == ConnectivityManager.TYPE_ETHERNET) return "Ethernet";
                    if (info.getType() == ConnectivityManager.TYPE_WIFI) return "Wi-Fi";
                    return "Online";
                }
            }
        } catch (Exception ignored) {}
        return "Offline";
    }

    private static String getWifiStatusSummary(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                NetworkInfo info = cm.getActiveNetworkInfo();
                if (info != null && info.isConnected()) {
                    if (info.getType() == ConnectivityManager.TYPE_ETHERNET) return "Ethernet connected";
                    if (info.getType() == ConnectivityManager.TYPE_WIFI) return "Wi-Fi connected";
                    return "Connected";
                }
            }
        } catch (Exception ignored) {}
        return "Network settings";
    }

    private static void launchSystemSettings(Context context, String... actions) {
        PackageManager pm = context.getPackageManager();
        for (String action : actions) {
            try {
                Intent intent = new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (intent.resolveActivity(pm) != null) {
                    context.startActivity(intent);
                    return;
                }
            } catch (Exception ignored) {}
        }
        try {
            context.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) {}
    }

    private static void launchTclQuickMenuOrDisplay(Context context) {
        try {
            Intent svc = new Intent("com.tcl.settings.SHOW_WINDOW");
            svc.setClassName("com.tcl.settings", "com.tcl.settings.ShowWindowService");
            svc.putExtra("flag", 1);
            svc.putExtra("Type", "Settings");
            svc.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (context.startService(svc) != null) {
                return;
            }
        } catch (Exception ignored) {}
        try {
            Intent act = new Intent("com.tcl.settings.action.QUICKSETTINGS")
                    .setPackage("com.tcl.settings")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (act.resolveActivity(context.getPackageManager()) != null) {
                context.startActivity(act);
                return;
            }
        } catch (Exception ignored) {}
        launchSystemSettings(context, Settings.ACTION_DISPLAY_SETTINGS, "android.settings.PICTURE_SETTINGS", Settings.ACTION_SETTINGS);
    }

    private static void launchTvInputs(Context context) {
        String[][] candidates = new String[][]{
                {"com.tcl.tv", "com.tcl.sourcemenu.sourcemanager.EnableViewInputLauncher"},
                {"com.tcl.tvinput", "com.tcl.tvinput.TvInputActivity"}
        };
        PackageManager pm = context.getPackageManager();
        for (String[] c : candidates) {
            try {
                Intent i = new Intent().setClassName(c[0], c[1]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (i.resolveActivity(pm) != null) {
                    context.startActivity(i);
                    return;
                }
            } catch (Exception ignored) {}
        }
        launchLumaAction(context, EXTRA_OPEN_INPUTS);
    }

    private static void launchLumaAction(Context context, String extraKey) {
        try {
            Intent intent = new Intent(context, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            intent.putExtra(extraKey, true);
            context.startActivity(intent);
        } catch (Exception ignored) {}
    }

    private static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}

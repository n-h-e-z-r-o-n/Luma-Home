package com.lumahome.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.view.Display;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Remote-first launcher. Preferences affect Luma Home only; no system apps are modified. */
public final class MainActivity extends Activity {
    private static final String ALL="dock.all", SETTINGS="dock.settings";
    private static final int PICK_IMAGE=40, TV_LISTINGS=41, DEFAULT_HOME=42, MANAGE_LAUNCHER=43;
    private static final String TV_LISTINGS_PERMISSION="android.permission.READ_TV_LISTINGS";
    private LauncherStore store;
    private AppCatalog catalog;
    private ImageLoader images;
    private RecommendationRepository recommendations;
    private final Handler handler=new Handler();
    private List<AppCatalog.App> apps=new ArrayList<>();
    private final Map<String,AppCatalog.App> byPackage=new HashMap<>();
    private final Map<String,View> views=new HashMap<>();
    private final List<View> appViews=new ArrayList<>(), dockViews=new ArrayList<>(), contentViews=new ArrayList<>(), topPillViews=new ArrayList<>();
    private final List<List<View>> appRows=new ArrayList<>();
    private final List<List<View>> contentRows=new ArrayList<>();
    private final Map<String,Integer> appColorCache=new HashMap<>();
    private FrameLayout root, content, header, homeStage;
    private View homeStageBorder, homeStageShadow, homeStageAmbientGlow;
    private AmbientGlowDrawable ambientGlowDrawable;
    private LiquidAuraDrawable liquidAuraDrawable;
    private float currentAuraFocalX = 0.35f;
    private int currentAuraSecondary = 0xFF4A3430;
    private android.animation.ValueAnimator stageAmbientColorAnimator;
    private int currentAmbientPrimary = 0, currentAmbientSecondary = 0;
    private int photoAmbientPrimary = 0, photoAmbientSecondary = 0;
    private boolean isBladeActive = false;
    private LinearLayout contentRail, drawerPage, homePage, recentSection;
    private View homeTopSpacer;
    private int homeIconsFirstRowHeight;
    private ScrollView drawerScroll, homeScroll;
    private View clockPanel, focusedFavorite;
    private Dialog idleClockDialog;
    private final Runnable idleClockTrigger=this::showIdleClock;
    private FrameLayout heroPanel;
    private Button heroPrimary;
    private VideoView heroVideo;
    private ImageView heroImage;
    private List<RecommendationRepository.Item> heroItems=new ArrayList<>();
    private int heroIndex;
    private float heroArtworkRatio=16f/9f;
    private int wallpaperSeed;
    private String palettePending="";
    private final java.util.concurrent.ExecutorService paletteWorker=java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean heroWantsFocus;
    private final Runnable heroRotation=()->rotateHero();
    private boolean drawer, dirty=true, destroyed;
    private boolean suppressCenterUp;
    private boolean choosingLuma, disablingLaunchers;
    private Dialog activeBlade;
    private FrameLayout bladeHost;
    private Runnable bladeBack;
    private String lastBladeTitle="";
    private int lastBladeSelection=0, bladeGeneration=0;
    private SpringStage homeSpringStage, drawerSpringStage, recentSpringStage, previewSpringStage;
    private View bladePreviewTile;
    private final List<SpringStage> recommendationSpringStages=new ArrayList<>();
    private DockSpringLens dockSpringLens;
    private View dockBar, searchBar, activeBladeBox;
    private ListView activeBladeList;
    private ArrayAdapter<String> activeBladeAdapter;
    private List<String> activeBladeLabels;
    private List<Runnable> activeBladeActions;
    private final Map<String, int[]> menuScrollHistory = new HashMap<>();
    private FrameLayout screensaverPreviewStage;
    private View screensaverPreviewDimVeil;
    private Runnable screensaverPreviewBackTarget;
    private FrameLayout qsPreviewStage;
    private boolean isQsPreviewActive;
    private Runnable qsPreviewBackTarget;
    private Runnable screensaverPreviewAutoTick;
    private Runnable screensaverPreviewClockDrift;
    private boolean isScreensaverPreviewActive;
    private FrameLayout backgroundStage;
    private TextView drawerFocusTitle;
    private android.animation.ValueAnimator drawerSearchAnimator;
    private int drawerScrollTarget = -1;
    private android.animation.ValueAnimator drawerScrollAnimator;
    private int homeScrollTarget = -1;
    private android.animation.ValueAnimator homeScrollAnimator;
    private UiSoundEngine sfx;
    private List<String> soundProfileRowIds;
    private List<String> motionStyleRowIds;
    private List<String> treatmentStyleRowIds;
    private android.graphics.Bitmap cachedFeatheredBlur;
    private String cachedFeatheredBlurKey="";
    private String previewMotionStyleOverride;
    private boolean previewMotionScopeAllApps;
    private Runnable motionPreviewTick;
    private int motionPreviewStep;
    private View motionPreviewPrevTile;
    private long lastUserNavMs;
    private int lastUserNavDir=1;
    private PhoneDropServer phoneDrop;
    private PhoneDropServer.Listener phoneDropPanelListener;
    private Runnable phoneDropAddressUi;
    private boolean phoneDropActive;
    private final java.util.concurrent.ExecutorService perfBgExecutor=java.util.concurrent.Executors.newSingleThreadExecutor();
    private long lastIdleResetMs=0L;
    private Runnable drawerSearchDebounce;
    private final Runnable phoneDropNetworkTick=new Runnable(){
        @Override public void run(){
            if(!phoneDropActive || destroyed)return;
            final PhoneDropServer pd=phoneDrop;
            if(pd!=null){
                perfBgExecutor.execute(()->{
                    boolean changed=pd.refreshAddress();
                    if(changed && !destroyed){
                        handler.post(()->{
                            if(phoneDropActive && !destroyed && phoneDropAddressUi!=null) phoneDropAddressUi.run();
                        });
                    }
                });
            } else {
                ensurePhoneDrop();
            }
            handler.postDelayed(this,5000);
        }
    };
    private final Runnable wallpaperSlideshowTick=this::advanceWallpaperSlideshow;
    private android.graphics.Bitmap frostedBackdrop;
    private android.graphics.BitmapShader frostedShader;
    private android.graphics.Bitmap liquidBackdrop;
    private android.graphics.BitmapShader liquidShader;
    private android.graphics.Bitmap rawDockBackdrop;
    private android.graphics.Bitmap treatedLiquidBackdrop;
    private android.graphics.Bitmap treatedFrostedBackdrop;
    private android.graphics.BitmapShader treatedFrostedShader;
    private String treatedBackdropKey="";
    private long treatedBackdropGen=0L;
    private String frostedBackdropKey="";
    private String overrideTreatmentStyle;
    private int overrideTreatmentIntensity=-1;
    private ImageView treatmentBlurLayer, wallpaperImageView;
    private ImageView pendingWallpaperImage, outgoingWallpaperImage;
    private String displayedWallpaperPath="";
    private long wallpaperLoadGeneration;
    private View treatmentOverlayLayer;
    private android.graphics.Bitmap blurredWallpaperBackdrop;
    private String blurredWallpaperKey="";
    private int overrideFrostPct=-1;
    private int overrideColorIntensity=-1;
    private final OvershootInterpolator liquidOvershoot=new OvershootInterpolator(0.75f);
    private final DecelerateInterpolator crispDecel=new DecelerateInterpolator(1.6f);
    private final android.view.animation.PathInterpolator silkEase=new android.view.animation.PathInterpolator(0.22f,1f,0.36f,1f);
    private String lastFocus="", moving="", imageTarget="", search="";
    private List<String> moveOriginalOrder;
    private List<String> moveWorkingOrder;
    private HorizontalScrollView homeAppsScroll;
    private LinearLayout homeAppsRow;
    private TextView homeMoveHintView;
    private int homeRowIconSpacing;
    private long lastMoveRepeatMs=0L;
    private String homePageFocus="", allAppsPageFocus="";
    private int savedHomeScroll, savedAllAppsScroll;
    private boolean restoringPage;
    private View pageTransitionOverlay;
    private int recommendationRenderSerial=-1;
    private String recommendationRenderKey="";
    private int screenWidth, screenHeight, contentHeight, serial;
    private float scale;
    private Typeface regular=Typeface.create("sans-serif",Typeface.NORMAL);
    private Typeface medium=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private WeatherService weatherService;
    private View glanceWidget;
    private WeatherService.WeatherInfo latestWeather;
    private TextView glanceIconView, glanceTempView, glanceCondView, glanceCityView;
    private View ambientBackground;
    private android.graphics.drawable.BitmapDrawable ambientTexture;
    private android.animation.ValueAnimator ambientAnimator;
    private int ambientColor=0xFF604844;

    private final BroadcastReceiver packageChanges=new BroadcastReceiver() {
        @Override public void onReceive(Context context,Intent intent) {
            if(intent!=null && intent.getData()!=null) {
                String pkg=intent.getData().getSchemeSpecificPart();
                if(catalog!=null && pkg!=null) catalog.invalidate(pkg);
                if(pkg!=null) IconStylingEngine.invalidatePackage(pkg);
            }
            dirty=true;
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(Build.VERSION.SDK_INT>=26){
            regular=getResources().getFont(getResources().getIdentifier("outfit_regular","font",getPackageName()));
            medium=getResources().getFont(getResources().getIdentifier("outfit_medium","font",getPackageName()));
        }
        getWindow().setBackgroundDrawable(new ColorDrawable(0xFF000000));
        getWindow().setFormat(PixelFormat.OPAQUE);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        store=new LauncherStore(this); migrateSectionPrefs(); sfx=new UiSoundEngine(this,store); catalog=new AppCatalog(this); BillingManager.get(this,store);
        images=new ImageLoader(this); recommendations=new RecommendationRepository(this); weatherService=new WeatherService();
        if (state!=null) { imageTarget=state.getString("imageTarget",""); drawer=state.getBoolean("drawer"); }
        refreshApps(); applyIntent(getIntent()); initializeFavorites(); syncSystemSoundMuting();
        QuickSettingsOverlayService.ensureServiceEnabled(this);
        if (store.flag("override_system_screensaver", true)) {
            applySystemScreensaverOverride(this, true);
        }
        IntentFilter filter=new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED); filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_CHANGED); filter.addDataScheme("package");
        if (Build.VERSION.SDK_INT>=33) registerReceiver(packageChanges,filter,Context.RECEIVER_EXPORTED);
        else registerReceiver(packageChanges,filter);
    }
    @Override protected void onResume() {
        super.onResume();
        phoneDropActive=true;
        handler.removeCallbacks(phoneDropNetworkTick);
        handler.post(phoneDropNetworkTick);
        boolean sceneShifted=checkCircadianScene();
        if (dirty || root==null || sceneShifted) { refreshApps(); dirty=false; recommendations.clear(); render(); }
        else { recommendations.clear(); updateHeader(); updateRecommendationRows(); }
        if (!isQsPreviewActive && homeStage != null && homeStage.getAlpha() < 0.99f) {
            homeStage.animate().cancel();
            homeStage.setAlpha(1f);
        }
        resetIdleTimer();
        resetWallpaperSlideshowTimer();
        syncSystemSoundMuting();
        if (!store.flag("accessibility_disclosure_seen", false) && !QuickSettingsOverlayService.isAccessibilityServiceEnabled(this)) {
            handler.postDelayed(() -> showAccessibilityDisclosureBlade(this::closeBlade), 1200);
        }
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent); setIntent(intent);
        dismissIdleClock();
        closeBlade();
        stopQuickSettingsStagePreview();
        boolean needsRender = (root == null || dirty);
        if (drawer) {
            drawer = false;
            search = "";
            needsRender = true;
        }
        moving = "";
        if (needsRender) {
            refreshApps();
            dirty = false;
            render();
        } else {
            if (homeScroll != null) {
                homeScroll.scrollTo(0, 0);
            }
            View restore = views.get(lastFocus);
            boolean hasRow1 = showHomeIconsRow() && !appViews.isEmpty();
            boolean inFirstVisibleRow = restore != null && restore.isAttachedToWindow() && (
                    (hasRow1 && !appRows.isEmpty() && appRows.get(0).contains(restore))
                    || (!hasRow1 && !contentRows.isEmpty() && contentRows.get(0).contains(restore))
                    || (!hasRow1 && contentRows.isEmpty() && dockViews.contains(restore)));
            if (!inFirstVisibleRow) {
                restore = hasRow1 ? appViews.get(0)
                        : !contentViews.isEmpty() ? contentViews.get(0)
                        : !dockViews.isEmpty() ? dockViews.get(0)
                        : !topPillViews.isEmpty() ? topPillViews.get(0) : restore;
            }
            if (restore != null && restore.isAttachedToWindow()) {
                restore.requestFocus();
            }
        }
        applyIntent(intent);
    }
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_MODERATE && images != null) {
            images.trimMemory();
        }
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("imageTarget",imageTarget); state.putBoolean("drawer",drawer);
        super.onSaveInstanceState(state);
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        handler.removeCallbacks(heroRotation);
        if(focused&&heroPanel!=null&&store.flag("hero_rotate"))handler.postDelayed(heroRotation,10000);
        if(focused){resetIdleTimer();syncSystemSoundMuting();}
    }
    @Override protected void onPause() {
        if(ambientAnimator!=null)ambientAnimator.cancel();
        phoneDropActive=false;
        handler.removeCallbacks(phoneDropNetworkTick);
        stopPhoneDrop();
        stopMotionPreviewLoop();
        stopSpringStages();stopHeroVideo();handler.removeCallbacks(heroRotation);handler.removeCallbacks(idleClockTrigger);handler.removeCallbacks(wallpaperSlideshowTick);super.onPause();
    }
    @Override protected void onDestroy() {
        if(ambientAnimator!=null)ambientAnimator.cancel();
        if(blurredWallpaperBackdrop!=null) { blurredWallpaperBackdrop.recycle(); blurredWallpaperBackdrop=null; }
        if(rawDockBackdrop!=null) { rawDockBackdrop.recycle(); rawDockBackdrop=null; }
        if(treatedLiquidBackdrop!=null) { treatedLiquidBackdrop.recycle(); treatedLiquidBackdrop=null; }
        if(treatedFrostedBackdrop!=null) { treatedFrostedBackdrop.recycle(); treatedFrostedBackdrop=null; }
        if(cachedFeatheredBlur!=null) { cachedFeatheredBlur.recycle(); cachedFeatheredBlur=null; }
        cachedFeatheredBlurKey="";
        treatedFrostedShader=null;
        wallpaperImageView=null; if(weatherService!=null){weatherService.close();weatherService=null;}
        destroyed=true; stopPhoneDrop(); stopSpringStages(); dismissIdleClock(); closeBlade(); paletteWorker.shutdownNow(); perfBgExecutor.shutdownNow(); handler.removeCallbacksAndMessages(null);
        unregisterReceiver(packageChanges); if(sfx!=null)sfx.close(); images.close(); recommendations.close(); super.onDestroy();
    }
    private void noteNavKey(int key,KeyEvent event) {
        if(event!=null && event.getAction()==KeyEvent.ACTION_DOWN) {
            if(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT)restoringPage=false;
            if(key==KeyEvent.KEYCODE_DPAD_RIGHT || key==KeyEvent.KEYCODE_DPAD_DOWN) {
                lastUserNavMs=android.os.SystemClock.uptimeMillis();
                lastUserNavDir=1;
            } else if(key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_UP) {
                lastUserNavMs=android.os.SystemClock.uptimeMillis();
                lastUserNavDir=-1;
            }
        }
    }
    private boolean muteSystem() {
        // App-local policy: custom audio or silence; never change the TV's global sound setting.
        return true;
    }
    private void applyViewSoundPolicy(View v) {
        if(v==null) return;
        applyViewSoundPolicy(v, !muteSystem());
    }
    private void applyViewSoundPolicy(View v, boolean allowStock) {
        if(v==null) return;
        if(v.isSoundEffectsEnabled()!=allowStock) v.setSoundEffectsEnabled(allowStock);
        if(v instanceof ViewGroup) {
            ViewGroup vg=(ViewGroup)v;
            for(int i=0;i<vg.getChildCount();i++) applyViewSoundPolicy(vg.getChildAt(i), allowStock);
        }
    }
    private void syncSystemSoundMuting() {
        boolean allowStock=!muteSystem();
        boolean walkedDecor=false;
        if(getWindow()!=null && getWindow().getDecorView()!=null) {
            applyViewSoundPolicy(getWindow().getDecorView(), allowStock);
            walkedDecor=true;
        }
        if(activeBlade!=null && activeBlade.getWindow()!=null && activeBlade.getWindow().getDecorView()!=null) {
            applyViewSoundPolicy(activeBlade.getWindow().getDecorView(), allowStock);
        }
        if(idleClockDialog!=null && idleClockDialog.getWindow()!=null && idleClockDialog.getWindow().getDecorView()!=null) {
            applyViewSoundPolicy(idleClockDialog.getWindow().getDecorView(), allowStock);
        }
        if(!walkedDecor && root!=null) applyViewSoundPolicy(root, allowStock);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if(event!=null && handleRemoteSettingsKey(event))return true;
        if(event!=null && (activeBlade==null || !activeBlade.isShowing())
                && (idleClockDialog==null || !idleClockDialog.isShowing())
                && !QuickSettingsOverlayService.sKeyCaptureActive
                && handleMappedRemoteKey(event)) return true;
        if(event!=null) noteNavKey(event.getKeyCode(),event);
        resetIdleTimer();
        if(muteSystem()) {
            View decor=getWindow()!=null?getWindow().getDecorView():null;
            if(decor!=null && decor.isSoundEffectsEnabled()) decor.setSoundEffectsEnabled(false);
            if(activeBlade!=null && activeBlade.getWindow()!=null) {
                View bDecor=activeBlade.getWindow().getDecorView();
                if(bDecor!=null && bDecor.isSoundEffectsEnabled()) bDecor.setSoundEffectsEnabled(false);
            }
        }
        if(!moving.isEmpty()
                && (activeBlade==null || !activeBlade.isShowing())
                && (idleClockDialog==null || !idleClockDialog.isShowing())
                && handleMoveModeKey(event)) {
            return true;
        }
        if(idleClockDialog!=null && idleClockDialog.isShowing()) {
            if(event.getAction()==KeyEvent.ACTION_UP) dismissIdleClock();
            return true;
        }

        if(event!=null && (activeBlade==null || !activeBlade.isShowing())) {
            int code=event.getKeyCode();
            if(code==KeyEvent.KEYCODE_DPAD_LEFT || code==KeyEvent.KEYCODE_DPAD_RIGHT
                    || code==KeyEvent.KEYCODE_DPAD_UP || code==KeyEvent.KEYCODE_DPAD_DOWN) {
                if(getWindow()!=null && getWindow().superDispatchKeyEvent(event)) {
                    return true;
                }
                int direction=(code==KeyEvent.KEYCODE_DPAD_LEFT)?View.FOCUS_LEFT
                        :(code==KeyEvent.KEYCODE_DPAD_RIGHT)?View.FOCUS_RIGHT
                        :(code==KeyEvent.KEYCODE_DPAD_UP)?View.FOCUS_UP:View.FOCUS_DOWN;
                if(event.getAction()==KeyEvent.ACTION_DOWN) {
                    View current=getCurrentFocus();
                    if(current!=null) {
                        View next=current.focusSearch(direction);
                        if(next!=null && next!=current) {
                            next.requestFocus(direction);
                            return true;
                        } else if(sfx!=null) {
                            sfx.playDetent(0.5f,50);
                            return true;
                        }
                    } else if(root!=null) {
                        View next=root.focusSearch(direction);
                        if(next!=null) {
                            next.requestFocus(direction);
                            return true;
                        }
                    }
                } else if(event.getAction()==KeyEvent.ACTION_UP) {
                    return true;
                }
            }
        }

        return super.dispatchKeyEvent(event);
    }
    private boolean isSettingsKey(int code) {
        return code == KeyEvent.KEYCODE_SETTINGS
            || code == KeyEvent.KEYCODE_MENU
            || code == 312 // KEYCODE_QUICK_SETTINGS (API 31+)
            || code == 4077; // TCL Quick Menu / Settings key
    }
    private boolean launchDefaultSettingsDialog() {
        if (QuickSettingsOverlayService.showOrToggle(this)) {
            android.util.Log.i("LumaRemote", "Opened Luma Liquid Glass Quick Settings overlay");
            return true;
        }
        String[] dialogActions = new String[]{
            "com.tcl.settings.action.QUICKSETTINGS",
            "android.settings.QUICK_SETTINGS",
            "android.app.action.TOGGLE_NOTIFICATION_HANDLER_PANEL",
            "android.app.action.OPEN_NOTIFICATION_HANDLER_PANEL"
        };
        for (String action : dialogActions) {
            Intent intent = new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if ("com.tcl.settings.action.QUICKSETTINGS".equals(action)) intent.setPackage("com.tcl.settings");
            if (intent.resolveActivity(getPackageManager()) != null) {
                try {
                    startActivity(intent);
                    android.util.Log.i("LumaRemote", "Opened default settings dialog via: " + action);
                    return true;
                } catch (Exception ignored) {}
            }
        }
        return false;
    }
    private boolean handleRemoteSettingsKey(KeyEvent event) {
        int code = event.getKeyCode();
        if (!isSettingsKey(code)) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            dismissIdleClock();
            closeBlade();
        }
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            dismissIdleClock();
            closeBlade();
            if (code == 4077) {
                // On TCL Google TV (Amati), TclPhoneWindowManager.startSettingService() already launches
                // Google TV's DashboardHandler dialog on 4077 when launcherx is enabled. When launcherx
                // is disabled by Launcher Manager, open Luma Home's global Liquid Glass Quick Settings overlay.
                if (QuickSettingsOverlayService.isStockDashboardAvailable(this)) {
                    android.util.Log.i("LumaRemote", "Letting system DashboardHandler dialog stay open for 4077");
                    return true;
                }
                launchDefaultSettingsDialog();
                return true;
            }
            if (code == KeyEvent.KEYCODE_SETTINGS) {
                // TclPhoneWindowManager.startGoogleSetting() launches full-screen com.android.tv.settings/.MainSettings
                // on ACTION_DOWN of KEYCODE_SETTINGS (176). Open the global Quick Settings overlay on top.
                handler.postDelayed(this::launchDefaultSettingsDialog, 180);
                return true;
            }
            launchDefaultSettingsDialog();
        }
        return true;
    }
    private boolean handleMappedRemoteKey(KeyEvent event) {
        if (store == null || event == null) return false;
        int code = event.getKeyCode();
        if (RemoteKeyMapper.isProtectedKey(code)) return false;
        String mapped = RemoteKeyMapper.getMapping(store, code);
        if (mapped.isEmpty()) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            executeMappedRemoteAction(mapped);
            return true;
        }
        return true;
    }
    private void executeMappedRemoteAction(String mapped) {
        if (destroyed || mapped == null || mapped.isEmpty()) return;
        dismissIdleClock();
        closeBlade();
        if (RemoteKeyMapper.ACTION_HOME.equals(mapped)) {
            if (drawer) switchLauncherPage(false);
            toast("Luma Home");
            return;
        }
        if (RemoteKeyMapper.ACTION_ALL_APPS.equals(mapped)) {
            switchLauncherPage(!drawer);
            return;
        }
        if (RemoteKeyMapper.ACTION_QUICK_SETTINGS.equals(mapped)) {
            QuickSettingsOverlayService.showOrToggle(this);
            return;
        }
        if (RemoteKeyMapper.ACTION_LUMA_SETTINGS.equals(mapped)) {
            lumaSettingsMenu();
            return;
        }
        if (RemoteKeyMapper.ACTION_SCREENSAVER.equals(mapped)) {
            showIdleClock();
            return;
        }
        if (RemoteKeyMapper.ACTION_INPUTS.equals(mapped)) {
            inputMenu();
            return;
        }
        if (RemoteKeyMapper.ACTION_TOGGLE_DIM.equals(mapped)) {
            int cur = store.number("dimming", 0);
            int next = cur > 0 ? 0 : 45;
            store.setNumber("dimming", next);
            if (next > 0 && "none".equals(backgroundTreatment())) store.set("background_treatment", "dim");
            updateBackgroundInPlace();
            toast(next > 0 ? "Night dimmer On (" + next + "%)" : "Night dimmer Off");
            return;
        }
        if (RemoteKeyMapper.ACTION_TOGGLE_SOUNDS.equals(mapped)) {
            boolean next = !store.flag("ui_sounds_enabled", true);
            store.setFlag("ui_sounds_enabled", next);
            syncSystemSoundMuting();
            toast(next ? "UI sounds On" : "UI sounds Muted");
            return;
        }
        if (RemoteKeyMapper.ACTION_CYCLE_SCENE.equals(mapped)) {
            List<String> cycle = new ArrayList<>();
            cycle.add("daylight");
            cycle.add("cinema");
            cycle.add("study");
            cycle.add("cyber");
            for (BackupPresetManager.Preset p : BackupPresetManager.listPresets(store)) {
                cycle.add("preset:" + p.id);
            }
            String cur = store.value("active_scene", "");
            int idx = cycle.indexOf(cur);
            String nextId = cycle.get((idx + 1) % cycle.size());
            if (applyScene(nextId, true)) {
                toast("Scene: " + sceneDisplayName(nextId));
            }
            return;
        }
        if (mapped.startsWith(RemoteKeyMapper.ACTION_APP_PREFIX)) {
            String pkg = mapped.substring(RemoteKeyMapper.ACTION_APP_PREFIX.length());
            if (!RemoteKeyMapper.launchMappedApp(this, pkg)) {
                toast("App unavailable");
            }
        }
    }
    @Override public void onBackPressed() {
        if(heroVideo!=null){if(sfx!=null)sfx.playBack();stopHeroVideo();return;}
        if(!drawer&&header!=null&&header.hasFocus()&&!appViews.isEmpty()){if(sfx!=null)sfx.playBack();heroWantsFocus=false;appViews.get(0).requestFocus();return;}
        if (!moving.isEmpty()) { cancelMoveMode(); return; }
        if (drawer) { if(sfx!=null)sfx.playBack(); switchLauncherPage(false); }
    }
    private void sortAppsList(List<AppCatalog.App> list) {
        if (list == null || list.isEmpty()) return;
        String mode = store.value("drawer_sort", "alpha");
        Map<String, String> names = new HashMap<>(list.size() * 2);
        for (AppCatalog.App app : list) names.put(app.pkg, name(app.pkg));
        if ("frequent".equals(mode)) {
            Map<String, Integer> counts = new HashMap<>(list.size() * 2);
            for (AppCatalog.App app : list) counts.put(app.pkg, store.launchCount(app.pkg));
            Collections.sort(list, (a, b) -> {
                int ca = counts.get(a.pkg);
                int cb = counts.get(b.pkg);
                if (cb != ca) return Integer.compare(cb, ca);
                return names.get(a.pkg).compareToIgnoreCase(names.get(b.pkg));
            });
        } else if ("recent".equals(mode)) {
            List<String> recents = store.list("recent_apps");
            Map<String, Integer> order = new HashMap<>(recents.size() * 2);
            for (int i = 0; i < recents.size(); i++) order.putIfAbsent(recents.get(i), i);
            Collections.sort(list, (a, b) -> {
                Integer ia = order.get(a.pkg);
                Integer ib = order.get(b.pkg);
                if (ia != null && ib != null) return Integer.compare(ia, ib);
                if (ia != null) return -1;
                if (ib != null) return 1;
                return names.get(a.pkg).compareToIgnoreCase(names.get(b.pkg));
            });
        } else if ("custom".equals(mode)) {
            List<String> custom = store.list("custom_drawer_order");
            Map<String, Integer> order = new HashMap<>(custom.size() * 2);
            for (int i = 0; i < custom.size(); i++) order.putIfAbsent(custom.get(i), i);
            Collections.sort(list, (a, b) -> {
                Integer ia = order.get(a.pkg);
                Integer ib = order.get(b.pkg);
                if (ia != null && ib != null) return Integer.compare(ia, ib);
                if (ia != null) return -1;
                if (ib != null) return 1;
                return names.get(a.pkg).compareToIgnoreCase(names.get(b.pkg));
            });
        } else {
            Collections.sort(list, (a, b) -> names.get(a.pkg).compareToIgnoreCase(names.get(b.pkg)));
        }
    }
    private void refreshApps() {
        apps=catalog.all(); byPackage.clear();
        for (AppCatalog.App app:apps) byPackage.put(app.pkg,app);
        sortAppsList(apps);
        syncFavorites();
    }
    private void initializeFavorites() {
        if (!store.flag("favorites_initialized")) {
            List<String> favorites=new ArrayList<>();
            for (String pkg:Arrays.asList("com.google.android.youtube.tv","com.example.onyx",
                    "com.streamflixreborn.streamflix","flix.com.vision","com.esaba.downloader",
                    "com.alphainventor.filemanager")) if (byPackage.containsKey(pkg)) favorites.add(pkg);
            for (String pkg:Apps.LIST) if (byPackage.containsKey(pkg) && !favorites.contains(pkg)) favorites.add(pkg);
            for (AppCatalog.App app:apps) if (!utility(app.pkg) && !favorites.contains(app.pkg)) favorites.add(app.pkg);
            store.list("favorites",favorites); store.setFlag("favorites_initialized",true);
        }
        syncFavorites();
    }
    private void syncFavorites() {
        if (store==null || apps.isEmpty() || !store.flag("favorites_initialized") || store.flag("favorites_custom_only")) return;
        List<String> current=store.list("favorites"), removed=store.list("removed_favorites"), hidden=store.list("hidden_apps"), updated=new ArrayList<>();
        for (String pkg:current) if (byPackage.containsKey(pkg) && !removed.contains(pkg) && !hidden.contains(pkg) && !updated.contains(pkg)) updated.add(pkg);
        for (AppCatalog.App app:apps) if (!utility(app.pkg) && !removed.contains(app.pkg) && !hidden.contains(app.pkg) && !updated.contains(app.pkg)) updated.add(app.pkg);
        if (!updated.equals(current)) store.list("favorites",updated);
    }
    private void applyIntent(Intent intent) {
        if (intent==null) return;
        if (intent.getBooleanExtra(QuickSettingsOverlayService.EXTRA_OPEN_LUMA_SETTINGS, false)) {
            intent.removeExtra(QuickSettingsOverlayService.EXTRA_OPEN_LUMA_SETTINGS);
            handler.postDelayed(this::lumaSettingsMenu, 140);
        }
        if (intent.getBooleanExtra(QuickSettingsOverlayService.EXTRA_OPEN_SCREENSAVER, false)) {
            intent.removeExtra(QuickSettingsOverlayService.EXTRA_OPEN_SCREENSAVER);
            handler.postDelayed(this::showIdleClock, 140);
        }
        if (intent.getBooleanExtra(QuickSettingsOverlayService.EXTRA_OPEN_INPUTS, false)) {
            intent.removeExtra(QuickSettingsOverlayService.EXTRA_OPEN_INPUTS);
            handler.postDelayed(this::inputMenu, 140);
        }
        if (intent.getBooleanExtra("luma.extra.TOGGLE_QUICK_SETTINGS", false)) {
            intent.removeExtra("luma.extra.TOGGLE_QUICK_SETTINGS");
            handler.postDelayed(() -> QuickSettingsOverlayService.showOrToggle(this), 140);
        }
        if (intent.hasExtra(RemoteKeyMapper.EXTRA_RUN_MAPPED_ACTION)) {
            String mapped = intent.getStringExtra(RemoteKeyMapper.EXTRA_RUN_MAPPED_ACTION);
            intent.removeExtra(RemoteKeyMapper.EXTRA_RUN_MAPPED_ACTION);
            if (mapped != null && !mapped.isEmpty()) {
                handler.postDelayed(() -> executeMappedRemoteAction(mapped), 140);
            }
        }
        if (intent.hasExtra("open_page")) {
            String p = intent.getStringExtra("open_page");
            if ("all_apps".equals(p) || "drawer".equals(p)) {
                handler.postDelayed(() -> switchLauncherPage(true), 150);
            } else if ("home".equals(p)) {
                handler.postDelayed(() -> switchLauncherPage(false), 150);
            }
        }
        if (intent.hasExtra("open_blade")) {
            String b = intent.getStringExtra("open_blade");
            if ("icon_effects".equals(b)) {
                handler.postDelayed(() -> iconEffectsChoice(this::closeBlade), 350);
            } else if ("icon_background".equals(b)) {
                handler.postDelayed(() -> iconBackgroundChoice(this::closeBlade), 350);
            } else if ("app_icons".equals(b)) {
                handler.postDelayed(() -> appIconsMenu(this::closeBlade), 350);
            } else if ("accessibility".equals(b)) {
                handler.postDelayed(() -> showAccessibilityDisclosureBlade(this::closeBlade), 350);
            } else if ("key_mapping".equals(b)) {
                handler.postDelayed(() -> remoteKeyMappingMenu(this::closeBlade), 350);
            } else if ("backup".equals(b)) {
                handler.postDelayed(() -> backupRestoreMenu(this::closeBlade), 350);
            } else if ("screensaver".equals(b)) {
                handler.postDelayed(() -> screensaverMenu(this::closeBlade), 350);
            }
        }
        if (!intent.hasExtra("apps")) return;
        String stamp=intent.getStringExtra("stamp"), raw=intent.getStringExtra("apps");
        if (stamp!=null && stamp.equals(store.value("intent_stamp",""))) return;
        if (stamp!=null) store.set("intent_stamp",stamp);
        if (raw==null || raw.equals("auto")) {
            store.setFlag("favorites_custom_only",false); store.setFlag("favorites_initialized",false);
            store.list("removed_favorites",new ArrayList<>()); initializeFavorites(); return;
        }
        List<String> favorites=new ArrayList<>();
        for (String pkg:raw.split("[,\\s]+")) if (byPackage.containsKey(pkg) && !favorites.contains(pkg)) favorites.add(pkg);
        store.list("favorites",favorites); store.setFlag("favorites_initialized",true); store.setFlag("favorites_custom_only",true);
    }
    private List<String> favorites() {
        List<String> result=new ArrayList<>(), removed=store.list("removed_favorites"), hidden=store.list("hidden_apps");
        for (String pkg:store.list("favorites")) if (byPackage.containsKey(pkg) && !removed.contains(pkg) && !hidden.contains(pkg) && !result.contains(pkg)) result.add(pkg);
        return result;
    }
    private String getAppCategory(String pkg) {
        String custom = store.value("category." + pkg, "");
        if (!custom.isEmpty()) return custom;
        if (utility(pkg)) return "TV Utilities";
        String lower = pkg.toLowerCase(Locale.ROOT);
        if (lower.contains("youtube") || lower.contains("stream") || lower.contains("netflix") ||
            lower.contains("vision") || lower.contains("media") || lower.contains("video") ||
            lower.contains("plex") || lower.contains("kodi") || lower.contains("jellyfin")) {
            return "Streaming";
        }
        if (lower.contains("game") || lower.contains("retro") || lower.contains("play")) {
            return "Gaming";
        }
        return "Apps";
    }
    private String sk(boolean allApps, String key) { return allApps ? ("drawer_" + key) : key; }
    private void migrateSectionPrefs() {
        if (store == null || store.flag("section_prefs_v1", false)) return;
        String[] strKeys = {
                "icon_style", "icon_color", "icon_shape", "icon_background", "icon_effects",
                "focus_border_fit", "focus_motion_style", "focus_glass_style", "glow_color_mode"
        };
        for (String k : strKeys) {
            if (store.prefs.contains(k) && !store.prefs.contains("drawer_" + k)) {
                store.set("drawer_" + k, store.value(k, ""));
            }
        }
        String[] intKeys = {
                "icon_size_pct", "focus_zoom_mode", "focus_spring_speed",
                "glow_intensity", "glow_radius", "glow_custom_hue", "columns"
        };
        for (String k : intKeys) {
            if (store.prefs.contains(k) && !store.prefs.contains("drawer_" + k)) {
                store.setNumber("drawer_" + k, store.number(k, 0));
            }
        }
        String[] boolKeys = {
                "ambient_glow", "focus_kinetic_momentum", "focus_parallax", "focus_slide_labels", "labels"
        };
        for (String k : boolKeys) {
            if (store.prefs.contains(k) && !store.prefs.contains("drawer_" + k)) {
                store.setFlag("drawer_" + k, store.flag(k, false));
            }
        }
        store.setFlag("section_prefs_v1", true);
    }
    private void copyHomeIconsToAllApps() {
        store.set("drawer_icon_style", store.value("icon_style", "brand"));
        store.set("drawer_icon_color", store.value("icon_color", "original"));
        store.set("drawer_icon_shape", store.value("icon_shape", "squircle"));
        store.setNumber("drawer_icon_size_pct", store.number("icon_size_pct", 100));
        store.set("drawer_icon_background", store.value("icon_background", "auto"));
        store.set("drawer_icon_effects", store.value("icon_effects", "shadow"));
        store.set("drawer_focus_border_fit", store.value("focus_border_fit", "spaced"));
    }
    private void copyHomeFocusToAllApps() {
        store.set("drawer_focus_motion_style", store.value("focus_motion_style", "liquid"));
        store.setNumber("drawer_focus_spring_speed", store.number("focus_spring_speed", 100));
        store.set("drawer_focus_glass_style", store.value("focus_glass_style", "full"));
        store.set("drawer_focus_border_fit", store.value("focus_border_fit", "spaced"));
        store.setNumber("drawer_focus_zoom_mode", store.number("focus_zoom_mode", 1));
        store.setFlag("drawer_focus_kinetic_momentum", store.flag("focus_kinetic_momentum", true));
        store.setFlag("drawer_focus_parallax", store.flag("focus_parallax", true));
        store.setFlag("drawer_focus_slide_labels", store.flag("focus_slide_labels", true));
    }
    private void copyHomeGlowToAllApps() {
        store.setFlag("drawer_ambient_glow", store.flag("ambient_glow", false));
        store.setNumber("drawer_glow_intensity", store.number("glow_intensity", 10));
        store.setNumber("drawer_glow_radius", store.number("glow_radius", 20));
        store.set("drawer_glow_color_mode", store.value("glow_color_mode", "auto"));
        store.setNumber("drawer_glow_custom_hue", store.number("glow_custom_hue", 190));
    }
    private boolean isHomeGrid() {
        String layout = store.value("home_layout", "single");
        return "grid".equals(layout) || "two_rows".equals(layout);
    }
    private String homeLayoutSummary() {
        String base = !showHomeIconsRow() ? "Icons hidden"
                : isHomeGrid() ? ("Grid dock · " + columns(false) + " cols") : "Single-row dock";
        int activeRows = (showHomeIconsRow() ? 1 : 0) + (store.flag("recents", true) ? 1 : 0) + (store.flag("show_dock", true) ? 1 : 0);
        String rowsNote = activeRows < 3 ? (" · " + activeRows + "/3 rows") : "";
        return base + rowsNote + (store.flag("group_utilities", true) ? " · Utilities" : "");
    }
    private String drawerLayoutSummary() {
        String drawerSort = store.value("drawer_sort", "alpha");
        String sortLabel = "frequent".equals(drawerSort) ? "Most used" :
                           "recent".equals(drawerSort) ? "Recent" :
                           "custom".equals(drawerSort) ? "Custom" : "A–Z";
        int hidden = store.list("hidden_apps").size();
        return sortLabel + " · " + columns(true) + " cols" + (hidden > 0 ? " · " + hidden + " hidden" : "");
    }
    private String appLayoutSummary() {
        return homeLayoutSummary() + " | " + drawerLayoutSummary();
    }
    private String name(String pkg) {
        AppCatalog.App app=byPackage.get(pkg);
        return store.value("name."+pkg,app==null?pkg:app.originalName);
    }
    private int px(float value) { return Math.max(1,Math.round(value*scale)); }
    private int columns() { return columns(false); }
    private int columns(boolean allApps) { return store.number(sk(allApps, "columns"), 6); }
    private int innerWidth() { return screenWidth-px(192); }
    private int drawerWidth() { return screenWidth-px(192); }
    private int recommendationSize() {return Math.max(0,Math.min(3,store.number("recommendation_size",1)));}
    private int recommendationWidth(int size) {return new int[]{224,256,336,416}[size];}
    private int recommendationTitleHeight(int size) {return new int[]{44,48,56,64}[size];}
    private int recommendationTextSize(int size) {return new int[]{19,21,25,29}[size];}
    private String recommendationSizeName(int size) {return new String[]{"Small","Standard","Large","Extra large"}[size];}
    private boolean utility(String pkg) {
        AppCatalog.App app=byPackage.get(pkg);
        return store.flag("utility."+pkg,app!=null&&app.utility);
    }
    private int foreground() { return Color.WHITE; }
    private boolean wallpaperTheme(){return "wallpaper".equals(store.value("theme","wallpaper"))&&wallpaperSeed!=0;}
    private int colorIntensity(){return overrideColorIntensity>=0?overrideColorIntensity:Math.max(0,Math.min(100,store.number("color_intensity",45)));}
    private int themed(int warm,int cool) { return wallpaperTheme()?ThemePalette.tint(wallpaperSeed,warm,colorIntensity()):"cool".equals(store.value("theme","wallpaper"))?cool:warm; }
    private String themeName(){String theme=store.value("theme","wallpaper");return "wallpaper".equals(theme)?"Extract from wallpaper":"cool".equals(theme)?"Cool slate":"Warm glass";}
    private String paletteKey(){return "v1:"+store.value("background","app_glow")+":"+store.value("background_image","");}
    private int resolveAppGlowSeed() {
        if(ambientColor!=0 && ambientColor!=0xFF604844 && (ambientColor&0x00FFFFFF)!=0) {
            return ambientColor|0xFF000000;
        }
        if(focusedFavorite!=null && focusedFavorite.getTag() instanceof String) {
            String pkg=(String)focusedFavorite.getTag();
            if(pkg!=null && !pkg.isEmpty() && byPackage.containsKey(pkg)) {
                int col=resolveGlowColor(pkg);
                if(col!=0) return col|0xFF000000;
            }
        }
        if(lastFocus!=null && !lastFocus.isEmpty() && byPackage.containsKey(lastFocus)) {
            int col=resolveGlowColor(lastFocus);
            if(col!=0) return col|0xFF000000;
        }
        List<String> favs=favorites();
        if(favs!=null && !favs.isEmpty()) {
            int col=resolveGlowColor(favs.get(0));
            if(col!=0) return col|0xFF000000;
        }
        return 0xFF00E5FF;
    }
    private void refreshWallpaperPalette(){
        String style=store.value("background","app_glow");
        if("photo".equals(style)) {
            int seed=paletteKey().equals(store.value("palette_source",""))?store.number("palette_seed",0):0;
            wallpaperSeed = (seed!=0)?seed:resolveAppGlowSeed();
        } else if("sky".equals(style)) {
            wallpaperSeed=skyPaletteSeed();
        } else if("forest".equals(style)) {
            wallpaperSeed=0xFF10B981;
        } else if("ocean".equals(style)) {
            wallpaperSeed=0xFF0284C7;
        } else if("midnight".equals(style)) {
            wallpaperSeed=0xFF6366F1;
        } else if("ember".equals(style)) {
            wallpaperSeed=0xFFFF5722;
        } else if("solid_slate".equals(style)) {
            wallpaperSeed=0xFF38BDF8;
        } else if("solid_black".equals(style)) {
            wallpaperSeed=0xFF3B82F6;
        } else {
            wallpaperSeed=resolveAppGlowSeed();
        }
    }
    private int skyPaletteSeed() {
        int hour=java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        if(hour>=5&&hour<9)return 0xFFC8744B;
        if(hour>=9&&hour<17)return 0xFF2A6FA8;
        if(hour>=17&&hour<21)return 0xFFB85C4E;
        return 0xFF34477A;
    }
    private Drawable buildSkyBackground() {
        java.util.Calendar cal=java.util.Calendar.getInstance();
        float h=cal.get(java.util.Calendar.HOUR_OF_DAY)+cal.get(java.util.Calendar.MINUTE)/60f;
        int top, mid, bot, sun;
        if(h>=5.5f&&h<8.5f) {
            top=0xFF141E38; mid=0xFF3A355C; bot=0xFF8C4E42; sun=0x44FF9E5E;
        } else if(h>=8.5f&&h<16.5f) {
            top=0xFF0E294B; mid=0xFF1A4773; bot=0xFF2B6592; sun=0x2888D4FF;
        } else if(h>=16.5f&&h<20.5f) {
            top=0xFF121830; mid=0xFF3D2647; bot=0xFF823B35; sun=0x48FF6E48;
        } else {
            top=0xFF05070E; mid=0xFF0B1122; bot=0xFF151E36; sun=0x224A68B8;
        }
        GradientDrawable base=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{top,mid,bot});
        GradientDrawable glow=new GradientDrawable();
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setGradientCenter(0.75f,0.22f);
        glow.setGradientRadius(px(1150));
        glow.setColors(new int[]{sun,0x00000000});
        return new android.graphics.drawable.LayerDrawable(new Drawable[]{base,glow});
    }
    private void extractWallpaperColors(android.graphics.Bitmap bitmap,final String key){
        if(!key.equals(paletteKey())||!"photo".equals(store.value("background","app_glow")))return;
        if(key.equals(store.value("palette_source","")) && store.number("palette_seed",0)!=0 && store.number("palette_secondary",0)!=0) return;
        if(key.equals(palettePending))return;
        palettePending=key;
        paletteWorker.execute(()->{
            int seed=0;
            int botSeed=0;
            try{
                float ratio=Math.min(1f,64f/Math.max(bitmap.getWidth(),bitmap.getHeight()));
                android.graphics.Bitmap sample=android.graphics.Bitmap.createScaledBitmap(bitmap,Math.max(1,Math.round(bitmap.getWidth()*ratio)),Math.max(1,Math.round(bitmap.getHeight()*ratio)),true);
                int sw=sample.getWidth();
                int sh=sample.getHeight();
                int[] pixels=new int[sw*sh];sample.getPixels(pixels,0,sw,0,0,sw,sh);
                seed=ThemePalette.seed(pixels);
                int botStart=Math.min(sh-1,Math.round(sh*0.65f));
                int botH=sh-botStart;
                if(botH>0){
                    int[] botPixels=new int[sw*botH];
                    sample.getPixels(botPixels,0,sw,0,botStart,sw,botH);
                    botSeed=ThemePalette.seed(botPixels);
                }
                if(sample!=bitmap)sample.recycle();
            }catch(Exception|OutOfMemoryError ignored){}
            if(seed==0) seed=resolveAppGlowSeed();
            if(botSeed==0) botSeed=seed;
            final int extracted=seed;
            final int extractedBot=botSeed;
            if(!destroyed)handler.post(()->{
                if(destroyed)return;
                if(key.equals(palettePending))palettePending="";
                if(!key.equals(paletteKey()))return;
                store.prefs.edit().putString("palette_source",key).putInt("palette_seed",extracted).putInt("palette_secondary",extractedBot).apply();
                wallpaperSeed=extracted;
                photoAmbientPrimary = extracted;
                photoAmbientSecondary = extractedBot;
                updateStageAmbientColors(true);
                if("wallpaper".equals(store.value("theme","wallpaper"))) {
                    updateWorkspaceAndMenuSurfaces();
                    refreshGlassSurfaces();
                }
            });
        });
    }
    private int muted() { return store.flag("contrast")?0xFFF0F0F0:wallpaperTheme()?ThemePalette.muted(wallpaperSeed,colorIntensity()):themed(0xFFBDB2B4,0xFFB6BBC7); }
    private int accent() { return store.flag("contrast")?0xFFFFFF00:wallpaperTheme()?ThemePalette.accent(wallpaperSeed,colorIntensity()):themed(0xFFDCD2CC,0xFFB7D8FF); }

    private void stopSpringStages() {
        if(homeSpringStage!=null) homeSpringStage.stop();
        if(drawerSpringStage!=null) drawerSpringStage.stop();
        if(recentSpringStage!=null) recentSpringStage.stop();
        if(dockSpringLens!=null) dockSpringLens.stop();
        if(previewSpringStage!=null) { previewSpringStage.stop(); previewSpringStage=null; }
        for(SpringStage stage:recommendationSpringStages) if(stage!=null) stage.stop();
        recommendationSpringStages.clear();
    }

    private String uiSurfaceStyle() { return store.value("ui_surface_style","glass"); }
    private String uiSurfaceStyleName() {
        String st=uiSurfaceStyle();
        return "matte".equals(st)?"Frosted glass":"solid".equals(st)?"Solid dark":"Liquid glass";
    }
    private boolean glassRefractionEnabled() { return "glass".equals(uiSurfaceStyle()) || store.flag("glass_refraction",true); }
    private int glassFrostDepth() { return Math.max(0,Math.min(100,store.number("glass_frost",0))); }
    private String glassFrostName(int v) { return v==0?"Clear":v<45?"Crystal":v<=72?"Balanced":"Smoked"; }
    private int glassSheenMode() { return Math.max(0,Math.min(3,store.number("glass_sheen",0))); }
    private String glassSheenName() { int m=glassSheenMode(); return m==0?"None":m==1?"Subtle":m==3?"Bright":"Balanced"; }
    private float sheenMultiplier() { int m=glassSheenMode(); return m==0?0.0f:m==1?0.55f:m==3?1.48f:1.0f; }
    private boolean hasWallpaperPhoto() {
        return "photo".equals(store.value("background","app_glow"))
                && !store.value("background_image","").isEmpty()
                && wallpaperImageView != null;
    }
    private boolean liveGlassTransition() { return store.flag("live_glass_transition", false); }
    private String glassSurfacesSummary() {
        if("solid".equals(uiSurfaceStyle())) return "Solid dark";
        return uiSurfaceStyleName()+" · "+glassFrostDepth()+"%";
    }

    private static final ThreadLocal<int[][]> BLUR_SCRATCH = new ThreadLocal<>();
    private final java.util.concurrent.atomic.AtomicLong ambientBackdropGen = new java.util.concurrent.atomic.AtomicLong(0L);

    private static void blurBitmapInPlace(android.graphics.Bitmap bmp,int radius) {
        int w=bmp.getWidth(), h=bmp.getHeight();
        if(w<=2||h<=2||radius<1) return;
        int need=w*h;
        int[][] pair=BLUR_SCRATCH.get();
        if(pair==null || pair[0].length<need) {
            pair=new int[][]{new int[need], new int[need]};
            BLUR_SCRATCH.set(pair);
        }
        int[] src=pair[0], tmp=pair[1];
        bmp.getPixels(src,0,w,0,0,w,h);
        int div=radius*2+1;
        for(int pass=0;pass<2;pass++) {
            for(int y=0;y<h;y++) {
                int row=y*w, rSum=0, gSum=0, bSum=0;
                for(int i=-radius;i<=radius;i++) {
                    int c=src[row+Math.max(0,Math.min(w-1,i))];
                    rSum+=(c>>16)&0xFF; gSum+=(c>>8)&0xFF; bSum+=c&0xFF;
                }
                for(int x=0;x<w;x++) {
                    tmp[row+x]=0xFF000000|((rSum/div)<<16)|((gSum/div)<<8)|(bSum/div);
                    int cOut=src[row+Math.max(0,x-radius)];
                    int cIn=src[row+Math.min(w-1,x+radius+1)];
                    rSum+=((cIn>>16)&0xFF)-((cOut>>16)&0xFF);
                    gSum+=((cIn>>8)&0xFF)-((cOut>>8)&0xFF);
                    bSum+=(cIn&0xFF)-(cOut&0xFF);
                }
            }
            for(int x=0;x<w;x++) {
                int rSum=0, gSum=0, bSum=0;
                for(int i=-radius;i<=radius;i++) {
                    int c=tmp[Math.max(0,Math.min(h-1,i))*w+x];
                    rSum+=(c>>16)&0xFF; gSum+=(c>>8)&0xFF; bSum+=c&0xFF;
                }
                for(int y=0;y<h;y++) {
                    src[y*w+x]=0xFF000000|((rSum/div)<<16)|((gSum/div)<<8)|(bSum/div);
                    int cOut=tmp[Math.max(0,y-radius)*w+x];
                    int cIn=tmp[Math.min(h-1,y+radius+1)*w+x];
                    rSum+=((cIn>>16)&0xFF)-((cOut>>16)&0xFF);
                    gSum+=((cIn>>8)&0xFF)-((cOut>>8)&0xFF);
                    bSum+=(cIn&0xFF)-(cOut&0xFF);
                }
            }
        }
        bmp.setPixels(src,0,w,0,0,w,h);
    }

    private void drawAmbientGlowToCanvas(android.graphics.Canvas c, int w, int h, int primary, int secondary, float focalX) {
        if (w <= 0 || h <= 0) return;
        int pRgb = (primary != 0 ? primary : 0xFF1E3A5F) & 0x00FFFFFF;
        int sRgb = (secondary != 0 ? secondary : 0xFF2563EB) & 0x00FFFFFF;
        android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(android.graphics.Paint.Style.FILL);

        // 1. Base dark stage canvas
        c.drawColor(0xFF090D15);

        // 2. Atmospheric ambient aura bloom
        float cx = w * focalX;
        float cy = h * 0.44f;
        float radius = Math.max(w, h) * 0.65f;
        int[] bloomColors = new int[]{
            0x6A000000 | pRgb,
            0x44000000 | sRgb,
            0x22000000 | pRgb,
            0x08000000 | sRgb,
            0x00000000
        };
        float[] bloomStops = new float[]{0.0f, 0.26f, 0.54f, 0.78f, 1.0f};
        paint.setShader(new android.graphics.RadialGradient(cx, cy, radius, bloomColors, bloomStops, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);

        // 3. Dock floor ambient reflection pool
        float underCx = w * focalX;
        float underCy = h * 0.94f;
        float underRadius = h * 0.52f;
        int[] floorColors = new int[]{
            0x95000000 | sRgb,
            0x68000000 | pRgb,
            0x3A000000 | sRgb,
            0x14000000 | pRgb,
            0x00000000
        };
        float[] floorStops = new float[]{0.0f, 0.22f, 0.48f, 0.74f, 1.0f};
        c.save();
        c.scale(2.20f, 0.50f, underCx, underCy);
        paint.setShader(new android.graphics.RadialGradient(underCx, underCy, underRadius, floorColors, floorStops, android.graphics.Shader.TileMode.CLAMP));
        c.drawCircle(underCx, underCy, underRadius, paint);
        c.restore();
        paint.setShader(null);
    }

    private void updateFrostedFromDrawable(Drawable bg,int dimAlpha,String key) {
        if(bg==null || (key.equals(frostedBackdropKey) && frostedShader!=null)) return;
        final boolean isAppGlow="app_glow".equals(store.value("background","app_glow"));
        final boolean isPhoto="photo".equals(store.value("background","app_glow"));
        final int pColor = ambientColor != 0 ? ambientColor : 0xFF1E3A5F;
        final int sColor = currentAuraSecondary != 0 ? currentAuraSecondary : 0xFF2563EB;
        final float fx = currentAuraFocalX > 0f ? currentAuraFocalX : 0.45f;
        final long gen = ambientBackdropGen.incrementAndGet();
        final int bw=240, bh=135, lw=960, lh=540;
        if(isAppGlow) {
            paletteWorker.execute(() -> {
                if(destroyed || gen != ambientBackdropGen.get()) return;
                try {
                    android.graphics.Bitmap newFrosted=android.graphics.Bitmap.createBitmap(bw,bh,android.graphics.Bitmap.Config.ARGB_8888);
                    android.graphics.Bitmap newLiquid=android.graphics.Bitmap.createBitmap(lw,lh,android.graphics.Bitmap.Config.ARGB_8888);
                    android.graphics.Bitmap newRawDock=android.graphics.Bitmap.createBitmap(lw,lh,android.graphics.Bitmap.Config.ARGB_8888);
                    android.graphics.Canvas cv=new android.graphics.Canvas(newFrosted);
                    android.graphics.Canvas lcv=new android.graphics.Canvas(newLiquid);
                    android.graphics.Canvas rcv=new android.graphics.Canvas(newRawDock);
                    drawAmbientGlowToCanvas(cv, bw, bh, pColor, sColor, fx);
                    drawAmbientGlowToCanvas(lcv, lw, lh, pColor, sColor, fx);
                    drawAmbientGlowToCanvas(rcv, lw, lh, pColor, sColor, fx);
                    if(dimAlpha>0) {
                        cv.drawColor(Color.argb(dimAlpha,0,0,0));
                        lcv.drawColor(Color.argb(dimAlpha,0,0,0));
                    }
                    blurBitmapInPlace(newFrosted,6);
                    if(destroyed || gen != ambientBackdropGen.get()) return;
                    handler.post(() -> {
                        if(destroyed || gen != ambientBackdropGen.get()) return;
                        frostedBackdrop=newFrosted;
                        liquidBackdrop=newLiquid;
                        rawDockBackdrop=newRawDock;
                        liquidShader=new android.graphics.BitmapShader(newLiquid,
                                android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);
                        frostedShader=new android.graphics.BitmapShader(newFrosted,
                                android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);
                        frostedBackdropKey=key;
                        LiquidGlassRenderer.setActiveBackdrop(newLiquid);
                        rebuildTreatedDockBackdrops(true);
                        refreshGlassSurfaces();
                        if(treatmentBlurLayer!=null && !isPhoto) {
                            treatmentBlurLayer.setImageBitmap(newFrosted);
                            syncTreatmentLayers();
                        }
                    });
                } catch(Exception|OutOfMemoryError ignored) {}
            });
            return;
        }
        try {
            final android.graphics.Bitmap newFrosted=android.graphics.Bitmap.createBitmap(bw,bh,android.graphics.Bitmap.Config.ARGB_8888);
            final android.graphics.Bitmap newLiquid=android.graphics.Bitmap.createBitmap(lw,lh,android.graphics.Bitmap.Config.ARGB_8888);
            final android.graphics.Bitmap newRawDock=android.graphics.Bitmap.createBitmap(lw,lh,android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv=new android.graphics.Canvas(newFrosted);
            android.graphics.Canvas lcv=new android.graphics.Canvas(newLiquid);
            android.graphics.Canvas rcv=new android.graphics.Canvas(newRawDock);
            cv.drawColor(0xFF0B101A);
            android.graphics.Rect saved=new android.graphics.Rect(bg.getBounds());
            try { bg.setBounds(0,0,bw,bh); bg.draw(cv); } finally { bg.setBounds(saved); }
            lcv.drawColor(0xFF0B101A);
            android.graphics.Rect savedL=new android.graphics.Rect(bg.getBounds());
            try { bg.setBounds(0,0,lw,lh); bg.draw(lcv); } finally { bg.setBounds(savedL); }
            rcv.drawBitmap(newLiquid,0f,0f,null);
            if(dimAlpha>0) {
                cv.drawColor(Color.argb(dimAlpha,0,0,0));
                lcv.drawColor(Color.argb(dimAlpha,0,0,0));
            }
            paletteWorker.execute(() -> {
                if(destroyed || gen != ambientBackdropGen.get()) return;
                try {
                    blurBitmapInPlace(newFrosted,6);
                    if(destroyed || gen != ambientBackdropGen.get()) return;
                    handler.post(() -> {
                        if(destroyed || gen != ambientBackdropGen.get()) return;
                        frostedBackdrop=newFrosted;
                        liquidBackdrop=newLiquid;
                        rawDockBackdrop=newRawDock;
                        liquidShader=new android.graphics.BitmapShader(newLiquid,
                                android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);
                        frostedShader=new android.graphics.BitmapShader(newFrosted,
                                android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);
                        frostedBackdropKey=key;
                        LiquidGlassRenderer.setActiveBackdrop(newLiquid);
                        rebuildTreatedDockBackdrops(true);
                        refreshGlassSurfaces();
                        if(treatmentBlurLayer!=null && !isPhoto) {
                            treatmentBlurLayer.setImageBitmap(newFrosted);
                            syncTreatmentLayers();
                        }
                    });
                } catch(Exception|OutOfMemoryError ignored) {}
            });
        } catch(Exception|OutOfMemoryError ignored) {}
    }

    private long lastAmbientLiveUpdate = 0L;
    private void refreshAmbientBackdropLive() {
        if(destroyed) return;
        final long now = android.os.SystemClock.uptimeMillis();
        final int bw = frostedBackdrop != null ? frostedBackdrop.getWidth() : 240;
        final int bh = frostedBackdrop != null ? frostedBackdrop.getHeight() : 135;
        final int lw = liquidBackdrop != null ? liquidBackdrop.getWidth() : 960;
        final int lh = liquidBackdrop != null ? liquidBackdrop.getHeight() : 540;
        final int pColor = ambientColor != 0 ? ambientColor : 0xFF1E3A5F;
        final int sColor = currentAuraSecondary != 0 ? currentAuraSecondary : 0xFF2563EB;
        final float fx = currentAuraFocalX > 0f ? currentAuraFocalX : 0.45f;
        int dim = store.flag("contrast") ? Math.max(55, store.number("dimming", 0)) : store.number("dimming", 0);
        final int dimAlpha = Math.round(dim * 2.55f);
        final long gen = ambientBackdropGen.incrementAndGet();
        paletteWorker.execute(() -> {
            if(destroyed || gen != ambientBackdropGen.get()) return;
            try {
                android.graphics.Bitmap newFrosted = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Bitmap newLiquid = android.graphics.Bitmap.createBitmap(lw, lh, android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Bitmap newRawDock = android.graphics.Bitmap.createBitmap(lw, lh, android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Canvas cv = new android.graphics.Canvas(newFrosted);
                android.graphics.Canvas lcv = new android.graphics.Canvas(newLiquid);
                android.graphics.Canvas rcv = new android.graphics.Canvas(newRawDock);
                drawAmbientGlowToCanvas(cv, bw, bh, pColor, sColor, fx);
                drawAmbientGlowToCanvas(lcv, lw, lh, pColor, sColor, fx);
                drawAmbientGlowToCanvas(rcv, lw, lh, pColor, sColor, fx);
                if(dimAlpha > 0) {
                    cv.drawColor(Color.argb(dimAlpha, 0, 0, 0));
                    lcv.drawColor(Color.argb(dimAlpha, 0, 0, 0));
                }
                blurBitmapInPlace(newFrosted, 6);
                if(destroyed || gen != ambientBackdropGen.get()) return;
                handler.post(() -> {
                    if(destroyed || gen != ambientBackdropGen.get()) return;
                    frostedBackdrop = newFrosted;
                    liquidBackdrop = newLiquid;
                    rawDockBackdrop = newRawDock;
                    liquidShader = new android.graphics.BitmapShader(newLiquid,
                            android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
                    frostedShader = new android.graphics.BitmapShader(newFrosted,
                            android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
                    frostedBackdropKey = "app_glow:live=" + now;
                    LiquidGlassRenderer.setActiveBackdrop(newLiquid);
                    rebuildTreatedDockBackdrops(true);
                    refreshGlassSurfaces();
                });
            } catch(Exception|OutOfMemoryError ignored) {}
        });
    }

    private int[] targetWallpaperSize() {
        int targetW = screenWidth > 0 ? screenWidth : 1920;
        int targetH = screenHeight > 0 ? screenHeight : 1080;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Display display = getWindowManager().getDefaultDisplay();
                if (display != null) {
                    Display.Mode mode = display.getMode();
                    if (mode != null) {
                        if(mode.getPhysicalWidth()>0 && mode.getPhysicalHeight()>0){targetW=mode.getPhysicalWidth();targetH=mode.getPhysicalHeight();}
                    }
                }
            }
        } catch (Throwable ignored) {}
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        boolean isLowRam = am != null && am.isLowRamDevice();
        int maxW = isLowRam ? 1920 : 3840;
        int maxH = isLowRam ? 1080 : 2160;
        float scale=Math.min(1f,Math.min((float)maxW/targetW,(float)maxH/targetH));
        return new int[]{ Math.max(1,Math.round(targetW*scale)), Math.max(1,Math.round(targetH*scale)) };
    }

    private void updateBlurredWallpaper(android.graphics.Bitmap photo, String key) {
        if(photo==null || (key.equals(blurredWallpaperKey) && blurredWallpaperBackdrop!=null)) {
            if(treatmentBlurLayer!=null && blurredWallpaperBackdrop!=null) {
                treatmentBlurLayer.setImageBitmap(blurredWallpaperBackdrop);
                syncTreatmentLayers();
            }
            return;
        }
        final android.graphics.Bitmap src = photo;
        paletteWorker.execute(() -> {
            try {
                int bw = 384, bh = 216;
                android.graphics.Bitmap blurred = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.RGB_565);
                android.graphics.Canvas cv = new android.graphics.Canvas(blurred);
                int pw = Math.max(1, src.getWidth()), ph = Math.max(1, src.getHeight());
                float scale = Math.max((float) bw / pw, (float) bh / ph);
                float dw = pw * scale, dh = ph * scale;
                android.graphics.RectF dst = new android.graphics.RectF((bw - dw) / 2f, (bh - dh) / 2f, (bw + dw) / 2f, (bh + dh) / 2f);
                android.graphics.Paint bp = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
                cv.drawBitmap(src, null, dst, bp);
                blurBitmapInPlace(blurred, 12);
                blurBitmapInPlace(blurred, 8);
                handler.post(() -> {
                    if (destroyed) { blurred.recycle(); return; }
                    if (blurredWallpaperBackdrop != null && blurredWallpaperBackdrop != blurred) {
                        blurredWallpaperBackdrop.recycle();
                    }
                    blurredWallpaperBackdrop = blurred;
                    blurredWallpaperKey = key;
                    if (treatmentBlurLayer != null) {
                        treatmentBlurLayer.setImageBitmap(blurredWallpaperBackdrop);
                        syncTreatmentLayers();
                    }
                    rebuildTreatedDockBackdrops(true);
                });
            } catch (Throwable ignored) {}
        });
    }

    private void updateFrostedFromPhoto(android.graphics.Bitmap photo,int dimAlpha,String key) {
        if(photo==null || photo.isRecycled() || (key.equals(frostedBackdropKey) && frostedShader!=null)) return;
        final long gen = ambientBackdropGen.incrementAndGet();
        final int bw=240, bh=135, lw=960, lh=540;
        paletteWorker.execute(() -> {
            if(destroyed || gen != ambientBackdropGen.get() || photo.isRecycled()) return;
            try {
                android.graphics.Bitmap newFrosted=android.graphics.Bitmap.createBitmap(bw,bh,android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Bitmap newLiquid=android.graphics.Bitmap.createBitmap(lw,lh,android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Bitmap newRawDock=android.graphics.Bitmap.createBitmap(lw,lh,android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Canvas cv=new android.graphics.Canvas(newFrosted);
                cv.drawColor(0xFF0B101A);
                int pw=Math.max(1,photo.getWidth()), ph=Math.max(1,photo.getHeight());
                float scale=Math.max((float)bw/pw,(float)bh/ph);
                float dw=pw*scale, dh=ph*scale;
                android.graphics.RectF dst=new android.graphics.RectF((bw-dw)/2f,(bh-dh)/2f,(bw+dw)/2f,(bh+dh)/2f);
                android.graphics.Paint bp=new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
                cv.drawBitmap(photo,null,dst,bp);
                if(dimAlpha>0) cv.drawColor(Color.argb(dimAlpha,0,0,0));

                android.graphics.Canvas lcv=new android.graphics.Canvas(newLiquid);
                lcv.drawColor(0xFF0B101A);
                float lscale=Math.max((float)lw/pw,(float)lh/ph);
                float ldw=pw*lscale, ldh=ph*lscale;
                android.graphics.RectF ldst=new android.graphics.RectF((lw-ldw)/2f,(lh-ldh)/2f,(lw+ldw)/2f,(lh+ldh)/2f);
                lcv.drawBitmap(photo,null,ldst,bp);
                new android.graphics.Canvas(newRawDock).drawBitmap(newLiquid,0f,0f,null);
                if(dimAlpha>0) lcv.drawColor(Color.argb(dimAlpha,0,0,0));

                blurBitmapInPlace(newFrosted,6);
                if(destroyed || gen != ambientBackdropGen.get()) return;
                handler.post(() -> {
                    if(destroyed || gen != ambientBackdropGen.get()) return;
                    frostedBackdrop=newFrosted;
                    liquidBackdrop=newLiquid;
                    rawDockBackdrop=newRawDock;
                    liquidShader=new android.graphics.BitmapShader(newLiquid,
                            android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);
                    frostedShader=new android.graphics.BitmapShader(newFrosted,
                            android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);
                    frostedBackdropKey=key;
                    LiquidGlassRenderer.setActiveBackdrop(newLiquid);
                    rebuildTreatedDockBackdrops(true);
                    refreshGlassSurfaces();
                });
            } catch(Exception|OutOfMemoryError ignored) {}
        });
    }

    private void rebuildTreatedDockBackdrops(boolean force) {
        if(destroyed) return;
        final String tStyle = overrideTreatmentStyle != null ? overrideTreatmentStyle : backgroundTreatment();
        int tInt = overrideTreatmentIntensity >= 0 ? overrideTreatmentIntensity : treatmentIntensity();
        if(store.flag("contrast")) tInt = Math.max(55, tInt);
        final int effInt = tInt;
        final boolean isPhoto = "photo".equals(store.value("background", "app_glow"));
        final android.graphics.Bitmap sharpRef = rawDockBackdrop != null ? rawDockBackdrop : liquidBackdrop;
        final android.graphics.Bitmap blurRef = (isPhoto && blurredWallpaperBackdrop != null) ? blurredWallpaperBackdrop : frostedBackdrop;
        if(sharpRef == null && blurRef == null) return;
        final String key = frostedBackdropKey + "|t=" + tStyle + "|i=" + effInt
                + "|b=" + (blurRef != null ? blurRef.hashCode() : 0);
        if(!force && key.equals(treatedBackdropKey) && treatedLiquidBackdrop != null && treatedFrostedShader != null) {
            return;
        }
        final long gen = ++treatedBackdropGen;
        // Immutable snapshots published from background passes — no synchronous 2 MB UI-thread copy needed
        final android.graphics.Bitmap sharpSnap = (sharpRef != null && !sharpRef.isRecycled()) ? sharpRef : null;
        final android.graphics.Bitmap blurSnap = (blurRef != null && !blurRef.isRecycled()) ? blurRef : null;
        paletteWorker.execute(() -> {
            if(destroyed || gen != treatedBackdropGen) return;
            android.graphics.Bitmap outLiquid = null;
            android.graphics.Bitmap outFrosted = null;
            try {
                final int lw = 960, lh = 540;
                final int bw = 240, bh = 135;
                outLiquid = android.graphics.Bitmap.createBitmap(lw, lh, android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Canvas lcv = new android.graphics.Canvas(outLiquid);
                android.graphics.Paint bp = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
                lcv.drawColor(0xFF0B101A);
                boolean needsBlur = ("blur".equals(tStyle) || "studio".equals(tStyle)) && effInt > 0 && blurSnap != null;
                android.graphics.ColorMatrixColorFilter cf = buildTreatmentColorFilter(tStyle, effInt);
                bp.setColorFilter(cf);
                android.graphics.Rect dstL = new android.graphics.Rect(0, 0, lw, lh);
                if(needsBlur) {
                    lcv.drawBitmap(blurSnap, null, dstL, bp);
                    if(sharpSnap != null) {
                        float sharpAlpha = "studio".equals(tStyle)
                                ? Math.max(0f, 1f - (effInt * 0.75f / 100f))
                                : Math.max(0f, 1f - (effInt / 100f));
                        if(sharpAlpha > 0.01f) {
                            bp.setAlpha(Math.round(sharpAlpha * 255f));
                            lcv.drawBitmap(sharpSnap, null, dstL, bp);
                            bp.setAlpha(255);
                        }
                    }
                } else if(sharpSnap != null) {
                    lcv.drawBitmap(sharpSnap, null, dstL, bp);
                } else if(blurSnap != null) {
                    lcv.drawBitmap(blurSnap, null, dstL, bp);
                }
                bp.setColorFilter(null);
                if(!"none".equals(tStyle) && effInt > 0) {
                    Drawable trL = buildTreatmentDrawable(tStyle, effInt, lw, lh);
                    trL.setBounds(0, 0, lw, lh);
                    trL.draw(lcv);
                }

                outFrosted = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Canvas fcv = new android.graphics.Canvas(outFrosted);
                fcv.drawColor(0xFF0B101A);
                android.graphics.Rect dstF = new android.graphics.Rect(0, 0, bw, bh);
                fcv.drawBitmap(outLiquid, null, dstF, bp);
                blurBitmapInPlace(outFrosted, 6);

                final android.graphics.Bitmap finalLiquid = outLiquid;
                final android.graphics.Bitmap finalFrosted = outFrosted;
                handler.post(() -> {
                    if(destroyed || gen != treatedBackdropGen) {
                        finalLiquid.recycle();
                        finalFrosted.recycle();
                        return;
                    }
                    android.graphics.Bitmap oldL = treatedLiquidBackdrop;
                    android.graphics.Bitmap oldF = treatedFrostedBackdrop;
                    treatedLiquidBackdrop = finalLiquid;
                    treatedFrostedBackdrop = finalFrosted;
                    treatedFrostedShader = new android.graphics.BitmapShader(finalFrosted,
                            android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
                    treatedBackdropKey = key;
                    LiquidGlassRenderer.invalidateBackdropCache();
                    if(dockBar != null) dockBar.invalidate();
                    if(recentSection != null) recentSection.invalidate();
                    refreshIconGlassSurfaces();
                });
            } catch(Throwable ignored) {
                if(outLiquid != null) outLiquid.recycle();
                if(outFrosted != null) outFrosted.recycle();
            }
        });
    }

    private final List<View> iconGlassViews=new ArrayList<>();

    private void refreshIconGlassSurfaces() {
        for(View v:iconGlassViews) {
            if(v!=null) {
                if(v.getBackground()!=null) v.getBackground().invalidateSelf();
                v.invalidate();
            }
        }
    }

    private void refreshGlassSurfaces() {
        runOnUiThread(() -> {
            if(dockBar!=null) dockBar.invalidate();
            if(recentSection!=null) recentSection.invalidate();
            if(searchBar!=null) searchBar.invalidate();
            if(glanceWidget!=null) glanceWidget.invalidate();
            for(View pill:topPillViews) if(pill!=null) pill.invalidate();
            if(activeBladeBox!=null) activeBladeBox.invalidate();
            for(View v:dockViews) if(v!=null) v.invalidate();
            for(View v:appViews) if(v!=null) v.invalidate();
            refreshIconGlassSurfaces();
        });
    }

    private Drawable iconBevelRefractionDrawable(final View anchor) {
        return iconBevelRefractionDrawable(anchor, false);
    }
    private Drawable iconBevelRefractionDrawable(final View anchor, final boolean allApps) {
        return new Drawable() {
            private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF r=new android.graphics.RectF();
            private final int[] loc=new int[2];
            private final LiquidPatchState patchState=new LiquidPatchState();

            @Override public void draw(android.graphics.Canvas c) {
                r.set(getBounds());
                if(r.width()<=0 || r.height()<=0 || anchor==null || screenWidth<=0 || screenHeight<=0) return;
                android.graphics.Bitmap iconSrc=treatedLiquidBackdrop!=null?treatedLiquidBackdrop
                        :(rawDockBackdrop!=null?rawDockBackdrop:liquidBackdrop);
                String activeKey=treatedLiquidBackdrop!=null?treatedBackdropKey:frostedBackdropKey;
                if(!glassRefractionEnabled() || iconSrc==null) return;
                float rad=iconShapeRadius(r.width(),r.height(),allApps);
                anchor.getLocationOnScreen(loc);
                int iw=Math.round(r.width()), ih=Math.round(r.height());
                int frost=overrideFrostPct>=0?overrideFrostPct:glassFrostDepth();
                float sh=Math.max(0.85f,sheenMultiplier());
                int dx = Math.abs(patchState.locX - loc[0]);
                int dy = Math.abs(patchState.locY - loc[1]);
                boolean posChanged = !patchState.hasRequested || (dx > 12 || dy > 12);
                boolean sizeOrStyleChanged = !patchState.hasRequested || !activeKey.equals(patchState.key)
                        || patchState.w != iw || patchState.h != ih || Math.abs(patchState.rad - rad) > 0.5f
                        || patchState.frost != frost || Math.abs(patchState.sheen - sh) > 0.01f;
                boolean needRender = sizeOrStyleChanged || (posChanged && !isBladeActive);
                if(needRender) {
                    float bevelW=Math.max(px(7f),Math.min(r.width()*0.14f,px(16f)));
                    float refrH=Math.max(px(10f),Math.min(r.width()*0.18f,px(24f)));
                    int tintCol=themed(0xFF171114,0xFF0E1725);
                    float spec=Math.min(0.95f,0.44f*sh);
                    patchState.asyncBuf.requestRender(
                            anchor,iconSrc,screenWidth,screenHeight,loc[0],loc[1],
                            r.width(),r.height(),rad,bevelW,refrH,
                            0.11f,1.55f,spec,tintCol,0f,true);
                    patchState.hasRequested=true;
                    patchState.key=activeKey;
                    patchState.locX=loc[0]; patchState.locY=loc[1]; patchState.w=iw; patchState.h=ih; patchState.rad=rad;
                    patchState.frost=frost; patchState.sheen=sh;
                }
                android.graphics.Bitmap frontPatch=patchState.asyncBuf.getFront();
                if(frontPatch!=null) {
                    LiquidGlassRenderer.drawPatch(c,frontPatch,r,p);
                }
            }
            @Override public void setAlpha(int a) { p.setAlpha(a); }
            @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private static final float[] CAUSTIC_STOPS = {0f, 0.26f, 0.74f, 1f};
    private static final float[] RIM_STOPS_5 = {0f, 0.26f, 0.52f, 0.78f, 1f};
    private static final float[] BLADE_RIM_STOPS = {0f, 0.5f, 1f};
    private final int[] scratchCausticColors = new int[4];
    private final int[] scratchRimColors = new int[5];
    private final int[] scratchBladeColors = new int[3];
    private final android.graphics.RectF scratchStrokeRect = new android.graphics.RectF();

    private static final class LiquidPatchState {
        final LiquidGlassRenderer.AsyncPatchBuffer asyncBuf = new LiquidGlassRenderer.AsyncPatchBuffer();
        boolean hasRequested;
        String key="";
        int locX, locY, w, h, frost;
        float rad, sheen;

        // Cached shaders for drawing surfaces without GC allocations
        android.graphics.Shader bgShader;
        float bgTop = -1f, bgBottom = -1f;
        int bgTopCol, bgBotCol;

        android.graphics.Shader gleamShader;
        float gleamTop = -1f, gleamH = -1f;
        int gleamCol;

        android.graphics.Shader causticShader;
        float cLeft = -1f, cTop = -1f, cRight = -1f, cBottom = -1f;
        int cTopGlow, cBotCaustic;

        android.graphics.Shader domeShader;
        float domeTop = -1f, domeH = -1f;
        int domeCol;

        android.graphics.Shader rimShader;
        float rLeft = -1f, rTop = -1f, rRight = -1f, rBottom = -1f;
        int rTopCol, rMidCol, rDimCol, rChromCol, rBotCol;

        android.graphics.Shader frostVeilShader;
        float fvTop = -1f, fvBottom = -1f;
    }

    private void drawRefractedBackdrop(android.graphics.Canvas c,android.graphics.RectF r,float rad,
            boolean isBlade,boolean isGlass,View anchor,android.graphics.Paint p,android.graphics.Matrix mat,int[] loc,LiquidPatchState state) {
        if(anchor==null || screenWidth<=0 || screenHeight<=0) return;
        boolean hasPhoto = hasWallpaperPhoto();
        if(isGlass && liquidBackdrop!=null && state!=null) {
            anchor.getLocationOnScreen(loc);
            int iw=Math.round(r.width()), ih=Math.round(r.height());
            int frost=overrideFrostPct>=0?overrideFrostPct:glassFrostDepth();
            float sh=sheenMultiplier();
            int dx = Math.abs(state.locX - loc[0]);
            int dy = Math.abs(state.locY - loc[1]);
            boolean posChanged = !state.hasRequested || (dx > 12 || dy > 12);
            boolean sizeOrStyleChanged = !state.hasRequested || !frostedBackdropKey.equals(state.key)
                    || state.w != iw || state.h != ih || Math.abs(state.rad - rad) > 0.5f
                    || state.frost != frost || Math.abs(state.sheen - sh) > 0.01f;
            boolean needRender = sizeOrStyleChanged || (posChanged && !isBladeActive);
            if(needRender) {
                float bevelW=isBlade?px(12f):Math.min(r.width()*0.18f,px(26f));
                float refrH=isBlade?px(20f):Math.min(r.width()*0.32f,px(56f));
                float effRad=isBlade?0f:rad;
                int tintCol=themed(0xFF171114,0xFF0E1725);
                float tintA=Math.min(0.68f,frost/145f);
                float spec=Math.min(0.95f,0.42f*sh);
                state.asyncBuf.requestRender(
                        anchor,liquidBackdrop,screenWidth,screenHeight,loc[0],loc[1],
                        r.width(),r.height(),effRad,bevelW,refrH,
                        0.14f,1.65f,spec,tintCol,tintA,!hasPhoto);
                state.hasRequested=true;
                state.key=frostedBackdropKey;
                state.locX=loc[0]; state.locY=loc[1]; state.w=iw; state.h=ih; state.rad=rad;
                state.frost=frost; state.sheen=sh;
            }
            android.graphics.Bitmap frontPatch=state.asyncBuf.getFront();
            if(frontPatch!=null) {
                LiquidGlassRenderer.drawPatch(c,frontPatch,r,p);
            }
        } else if(!isGlass && frostedShader!=null && frostedBackdrop!=null) {
            anchor.getLocationOnScreen(loc);
            mat.reset();
            mat.setScale((float)screenWidth/frostedBackdrop.getWidth(),(float)screenHeight/frostedBackdrop.getHeight());
            mat.postTranslate(-loc[0],-loc[1]);
            frostedShader.setLocalMatrix(mat);
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setShader(frostedShader);
            if(isBlade) c.drawRect(r,p); else c.drawRoundRect(r,rad,rad,p);
            p.setShader(null);
        }
    }

    private void drawLiquidCausticsAndRim(android.graphics.Canvas c,android.graphics.RectF r,float rad,
            boolean isBlade,boolean focused,int tintCol,float rawSh,android.graphics.Paint p) {
        drawLiquidCausticsAndRim(c,r,rad,isBlade,focused,tintCol,rawSh,p,null);
    }

    private void drawLiquidCausticsAndRim(android.graphics.Canvas c,android.graphics.RectF r,float rad,
            boolean isBlade,boolean focused,int tintCol,float rawSh,android.graphics.Paint p,LiquidPatchState state) {
        float sh=rawSh;
        if(isBlade) {
            if(sh > 0.001f) {
                float gleamH=Math.min(r.height(),px(280));
                c.save();
                c.clipRect(r.left,r.top,r.right,r.top+gleamH);
                p.setStyle(android.graphics.Paint.Style.FILL);
                int gleamColor=Color.argb(Math.min(92,Math.round(34*sh)),255,255,255);
                if(state == null || state.gleamShader == null || state.gleamTop != r.top || state.gleamH != gleamH || state.gleamCol != gleamColor) {
                    android.graphics.Shader s = new android.graphics.LinearGradient(0,r.top,0,r.top+gleamH,
                            gleamColor,0x00FFFFFF,android.graphics.Shader.TileMode.CLAMP);
                    if(state != null) { state.gleamShader = s; state.gleamTop = r.top; state.gleamH = gleamH; state.gleamCol = gleamColor; }
                    p.setShader(s);
                } else {
                    p.setShader(state.gleamShader);
                }
                c.drawRect(r,p);
                c.restore();
                p.setShader(null);
            }
            return;
        }
        if(sh > 0.001f) {
            // Subtle diagonal Fresnel & internal caustic bounce without milky white wash
            p.setStyle(android.graphics.Paint.Style.FILL);
            int topGlow=Color.argb(Math.min(48,Math.round(20*sh)),255,255,255);
            int botCaustic=Color.argb(Math.min(56,Math.round((focused?28:18)*sh)),186,230,253);
            if(state == null || state.causticShader == null || state.cLeft != r.left || state.cTop != r.top
                    || state.cRight != r.right || state.cBottom != r.bottom || state.cTopGlow != topGlow || state.cBotCaustic != botCaustic) {
                scratchCausticColors[0] = topGlow;
                scratchCausticColors[1] = 0x00FFFFFF;
                scratchCausticColors[2] = 0x00FFFFFF;
                scratchCausticColors[3] = botCaustic;
                android.graphics.Shader s = new android.graphics.LinearGradient(r.left,r.top,r.right,r.bottom,
                        scratchCausticColors,CAUSTIC_STOPS,android.graphics.Shader.TileMode.CLAMP);
                if(state != null) {
                    state.causticShader = s; state.cLeft = r.left; state.cTop = r.top;
                    state.cRight = r.right; state.cBottom = r.bottom; state.cTopGlow = topGlow; state.cBotCaustic = botCaustic;
                }
                p.setShader(s);
            } else {
                p.setShader(state.causticShader);
            }
            c.drawRoundRect(r,rad,rad,p);
            p.setShader(null);

            // Capped top crown catchlight (never covers tall menu blades or washes out controls)
            float domeH=Math.min(px(52),r.height()*0.32f);
            c.save();
            c.clipRect(r.left,r.top,r.right,r.top+domeH);
            int domeColor=Color.argb(Math.min(42,Math.round(16*sh)),255,255,255);
            if(state == null || state.domeShader == null || state.domeTop != r.top || state.domeH != domeH || state.domeCol != domeColor) {
                android.graphics.Shader s = new android.graphics.LinearGradient(0,r.top,0,r.top+domeH,
                        domeColor,0x00FFFFFF,android.graphics.Shader.TileMode.CLAMP);
                if(state != null) { state.domeShader = s; state.domeTop = r.top; state.domeH = domeH; state.domeCol = domeColor; }
                p.setShader(s);
            } else {
                p.setShader(state.domeShader);
            }
            c.drawRoundRect(r,rad,rad,p);
            c.restore();
            p.setShader(null);
        }

        // Beveled 5-stop diagonal specular rim
        float sw=Math.max(1f,px(focused?(store.flag("contrast")?2.8f:2.1f):(store.flag("contrast")?2.0f:1.45f)));
        p.setStyle(android.graphics.Paint.Style.STROKE);
        p.setStrokeWidth(sw);
        if(store.flag("contrast")) {
            p.setColor(accent());
        } else if(sh <= 0.001f) {
            int rimTop=themed(0x55FFFFFF,0x68FFFFFF);
            int rimBot=themed(0x22FFFFFF,0x2AFFFFFF);
            if(state == null || state.rimShader == null || state.rLeft != r.left || state.rTop != r.top
                    || state.rRight != r.right || state.rBottom != r.bottom || state.rTopCol != rimTop || state.rBotCol != rimBot) {
                android.graphics.Shader s = new android.graphics.LinearGradient(r.left,r.top,r.right,r.bottom,
                        rimTop,rimBot,android.graphics.Shader.TileMode.CLAMP);
                if(state != null) {
                    state.rimShader = s; state.rLeft = r.left; state.rTop = r.top;
                    state.rRight = r.right; state.rBottom = r.bottom; state.rTopCol = rimTop; state.rBotCol = rimBot;
                }
                p.setShader(s);
            } else {
                p.setShader(state.rimShader);
            }
        } else {
            int rimTop=Color.argb(Math.min(242,Math.round((focused?218:165)*sh)),255,255,255);
            int rimMid=0x1CFFFFFF;
            int rimDim=0x10000000;
            int rimChromatic=focused
                    ?((tintCol!=0?tintCol:accent())&0x00FFFFFF)|0x88000000
                    :Color.argb(Math.min(115,Math.round(58*sh)),186,230,253);
            int rimBot=Color.argb(Math.min(195,Math.round((focused?160:110)*sh)),255,255,255);
            if(state == null || state.rimShader == null || state.rLeft != r.left || state.rTop != r.top
                    || state.rRight != r.right || state.rBottom != r.bottom || state.rTopCol != rimTop
                    || state.rMidCol != rimMid || state.rDimCol != rimDim || state.rChromCol != rimChromatic || state.rBotCol != rimBot) {
                scratchRimColors[0] = rimTop;
                scratchRimColors[1] = rimMid;
                scratchRimColors[2] = rimDim;
                scratchRimColors[3] = rimChromatic;
                scratchRimColors[4] = rimBot;
                android.graphics.Shader s = new android.graphics.LinearGradient(r.left,r.top,r.right,r.bottom,
                        scratchRimColors,RIM_STOPS_5,android.graphics.Shader.TileMode.CLAMP);
                if(state != null) {
                    state.rimShader = s; state.rLeft = r.left; state.rTop = r.top;
                    state.rRight = r.right; state.rBottom = r.bottom; state.rTopCol = rimTop;
                    state.rMidCol = rimMid; state.rDimCol = rimDim; state.rChromCol = rimChromatic; state.rBotCol = rimBot;
                }
                p.setShader(s);
            } else {
                p.setShader(state.rimShader);
            }
        }
        scratchStrokeRect.set(r);
        float inset=sw/2f;
        scratchStrokeRect.inset(inset,inset);
        c.drawRoundRect(scratchStrokeRect,Math.max(0f,rad-inset),Math.max(0f,rad-inset),p);
        p.setShader(null);
    }

    private Drawable glassPanelDrawable(final View anchor,final float cornerDp,final boolean isBlade) {
        return new Drawable() {
            private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF r=new android.graphics.RectF();
            private final android.graphics.Matrix mat=new android.graphics.Matrix();
            private final int[] loc=new int[2];
            private final LiquidPatchState patchState=new LiquidPatchState();

            @Override public void draw(android.graphics.Canvas c) {
                r.set(getBounds());
                if(r.width()<=0 || r.height()<=0) return;
                float rad=isBlade?0f:px(cornerDp);
                String style=uiSurfaceStyle();
                boolean isGlass="glass".equals(style);
                boolean isSolid="solid".equals(style);
                int frost=overrideFrostPct>=0?overrideFrostPct:glassFrostDepth();

                if(!isSolid && glassRefractionEnabled()) {
                    drawRefractedBackdrop(c,r,rad,isBlade,isGlass,anchor,p,mat,loc,patchState);
                }

                int baseRgb=themed(0xFF171114,0xFF0E1725)&0x00FFFFFF;
                int topAlpha, botAlpha;
                if(isSolid) {
                    topAlpha=248; botAlpha=252;
                } else if(isGlass) {
                    // Crystal-clear liquid glass body (low opacity so refracted backdrop shines through)
                    int eff=isBlade?Math.min(82,Math.round(frost*0.82f)):Math.min(54,Math.round(frost*0.58f));
                    topAlpha=Math.max(12,Math.min(180,Math.round(eff*1.15f)));
                    botAlpha=Math.max(18,Math.min(200,Math.round(eff*1.45f)));
                } else {
                    int eff=isBlade?Math.min(94,Math.max(48,frost+12)):frost;
                    topAlpha=Math.min(242,Math.round(eff*2.18f));
                    botAlpha=Math.min(248,Math.round(eff*2.44f));
                }
                p.setStyle(android.graphics.Paint.Style.FILL);
                if (patchState.bgShader == null || patchState.bgTop != r.top || patchState.bgBottom != r.bottom
                        || patchState.bgTopCol != topAlpha || patchState.bgBotCol != botAlpha) {
                    patchState.bgShader = new android.graphics.LinearGradient(0,r.top,0,r.bottom,
                            (topAlpha<<24)|baseRgb,(botAlpha<<24)|baseRgb,android.graphics.Shader.TileMode.CLAMP);
                    patchState.bgTop = r.top; patchState.bgBottom = r.bottom;
                    patchState.bgTopCol = topAlpha; patchState.bgBotCol = botAlpha;
                }
                p.setShader(patchState.bgShader);
                if(isBlade) c.drawRect(r,p); else c.drawRoundRect(r,rad,rad,p);
                p.setShader(null);

                // Luminous frosted diffusion veil (milky translucent light scattering)
                if(!isGlass && !isSolid) {
                    if (patchState.frostVeilShader == null || patchState.fvTop != r.top || patchState.fvBottom != r.bottom) {
                        patchState.frostVeilShader = new android.graphics.LinearGradient(0, r.top, 0, r.bottom,
                                0x36FFFFFF, 0x16DFE6EC, android.graphics.Shader.TileMode.CLAMP);
                        patchState.fvTop = r.top; patchState.fvBottom = r.bottom;
                    }
                    p.setStyle(android.graphics.Paint.Style.FILL);
                    p.setShader(patchState.frostVeilShader);
                    if(isBlade) c.drawRect(r,p); else c.drawRoundRect(r,rad,rad,p);
                    p.setShader(null);
                }

                float sh=sheenMultiplier();
                if(isGlass) {
                    drawLiquidCausticsAndRim(c,r,rad,isBlade,false,accent(),sh,p,patchState);
                }

                if(isBlade) {
                    float sw=Math.max(1f,px(1.6f));
                    p.setStyle(android.graphics.Paint.Style.STROKE);
                    p.setStrokeWidth(sw);
                    if(store.flag("contrast")) {
                        p.setColor(accent());
                    } else if(isGlass) {
                        scratchBladeColors[0] = Color.argb(Math.min(220,Math.round(140*sh)),255,255,255);
                        scratchBladeColors[1] = 0x30FFFFFF;
                        scratchBladeColors[2] = 0x55FFFFFF;
                        p.setShader(new android.graphics.LinearGradient(0,r.top,0,r.bottom,
                                scratchBladeColors,BLADE_RIM_STOPS,android.graphics.Shader.TileMode.CLAMP));
                    } else {
                        p.setColor(themed(0x38FFFFFF,0x55607D9E));
                    }
                    c.drawLine(r.left+sw/2f,r.top,r.left+sw/2f,r.bottom,p);
                    p.setShader(null);
                } else if(!isGlass) {
                    float sw=Math.max(1f,px(store.flag("contrast")?2f:1.35f));
                    p.setStyle(android.graphics.Paint.Style.STROKE);
                    p.setStrokeWidth(sw);
                    p.setColor(store.flag("contrast")?accent():themed(0x45FFFFFF,0x66CBD5E1));
                    float inset=sw/2f;
                    r.inset(inset,inset);
                    c.drawRoundRect(r,Math.max(0f,rad-inset),Math.max(0f,rad-inset),p);
                }
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    /**
     * Clock-grade Liquid Glass surface dedicated to the Control Dock and History Dock.
     * Matches the screensaver clock's crystal-clear optical glass pipeline (transparent full-res
     * interior + luminous specular caustics & 5-stop chromatic rim) combined with a treatment-synced
     * perimeter bevel refraction ring that automatically flushes when background treatment changes.
     */
    private Drawable dockLiquidGlassDrawable(final View anchor,final float cornerDp) {
        return new Drawable() {
            private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF r=new android.graphics.RectF();
            private final android.graphics.RectF innerGlintRect=new android.graphics.RectF();
            private final android.graphics.Matrix mat=new android.graphics.Matrix();
            private final int[] loc=new int[2];
            private final LiquidPatchState patchState=new LiquidPatchState();

            @Override public void draw(android.graphics.Canvas c) {
                r.set(getBounds());
                if(r.width()<=0 || r.height()<=0) return;
                float rad=px(cornerDp);
                String style=uiSurfaceStyle();
                boolean isGlass="glass".equals(style);
                boolean isSolid="solid".equals(style);
                int frost=overrideFrostPct>=0?overrideFrostPct:glassFrostDepth();
                float dockSh=isGlass?Math.max(1.15f,sheenMultiplier()):sheenMultiplier();

                // 1. Optical layer:
                // - Liquid Glass: interior remains 100% optically transparent so the live full-res
                //   treated wallpaper shines directly through with zero stale cutout; ONLY the
                //   refracted chromatic-dispersion bevel ring is layered around the glass rim using
                //   the treatment-synced dock backdrop buffer.
                // - Frosted / Matte: samples the treatment-synced frosted buffer aligned to screen.
                if(isGlass && glassRefractionEnabled() && anchor!=null && screenWidth>0 && screenHeight>0) {
                    android.graphics.Bitmap dockSrc=treatedLiquidBackdrop!=null?treatedLiquidBackdrop:liquidBackdrop;
                    String activeKey=treatedLiquidBackdrop!=null?treatedBackdropKey:frostedBackdropKey;
                    if(dockSrc!=null) {
                        anchor.getLocationOnScreen(loc);
                        int iw=Math.round(r.width()), ih=Math.round(r.height());
                        int dx=Math.abs(patchState.locX-loc[0]);
                        int dy=Math.abs(patchState.locY-loc[1]);
                        boolean posChanged=!patchState.hasRequested || (dx>8 || dy>8);
                        boolean styleChanged=!patchState.hasRequested || !activeKey.equals(patchState.key)
                                || patchState.w!=iw || patchState.h!=ih || Math.abs(patchState.rad-rad)>0.5f
                                || patchState.frost!=frost || Math.abs(patchState.sheen-dockSh)>0.01f;
                        if(styleChanged || (posChanged && !isBladeActive)) {
                            float bevelW=Math.max(px(10f),Math.min(r.height()*0.24f,px(22f)));
                            float refrH=Math.max(px(16f),Math.min(r.height()*0.34f,px(40f)));
                            int tintCol=themed(0xFF171114,0xFF0E1725);
                            float spec=Math.min(0.95f,0.46f*dockSh);
                            patchState.asyncBuf.requestRender(
                                    anchor,dockSrc,screenWidth,screenHeight,loc[0],loc[1],
                                    r.width(),r.height(),rad,bevelW,refrH,
                                    0.16f,1.55f,spec,tintCol,0f,true);
                            patchState.hasRequested=true;
                            patchState.key=activeKey;
                            patchState.locX=loc[0]; patchState.locY=loc[1];
                            patchState.w=iw; patchState.h=ih; patchState.rad=rad;
                            patchState.frost=frost; patchState.sheen=dockSh;
                        }
                        android.graphics.Bitmap frontPatch=patchState.asyncBuf.getFront();
                        if(frontPatch!=null) {
                            LiquidGlassRenderer.drawPatch(c,frontPatch,r,p);
                        }
                    }
                } else if(!isGlass && !isSolid && anchor!=null && screenWidth>0 && screenHeight>0) {
                    android.graphics.BitmapShader activeFrost=treatedFrostedShader!=null?treatedFrostedShader:frostedShader;
                    android.graphics.Bitmap activeBmp=treatedFrostedBackdrop!=null?treatedFrostedBackdrop:frostedBackdrop;
                    if(activeFrost!=null && activeBmp!=null) {
                        anchor.getLocationOnScreen(loc);
                        mat.reset();
                        mat.setScale((float)screenWidth/activeBmp.getWidth(),(float)screenHeight/activeBmp.getHeight());
                        mat.postTranslate(-loc[0],-loc[1]);
                        activeFrost.setLocalMatrix(mat);
                        p.setStyle(android.graphics.Paint.Style.FILL);
                        p.setShader(activeFrost);
                        c.drawRoundRect(r,rad,rad,p);
                        p.setShader(null);
                    }
                }

                // 2. Base optical tint (calibrated directly to the screensaver clock glass plaque)
                int baseRgb=themed(0xFF171114,0xFF0E1725)&0x00FFFFFF;
                int topAlpha, botAlpha;
                if(isSolid) {
                    topAlpha=250; botAlpha=255;
                } else if(isGlass) {
                    topAlpha=Math.min(135,28+Math.round(frost*0.95f));
                    botAlpha=Math.min(165,48+Math.round(frost*1.12f));
                } else {
                    topAlpha=Math.min(220,75+Math.round(frost*1.25f));
                    botAlpha=Math.min(238,115+Math.round(frost*1.15f));
                }
                p.setStyle(android.graphics.Paint.Style.FILL);
                if(patchState.bgShader==null || patchState.bgTop!=r.top || patchState.bgBottom!=r.bottom
                        || patchState.bgTopCol!=topAlpha || patchState.bgBotCol!=botAlpha) {
                    patchState.bgShader=new android.graphics.LinearGradient(0,r.top,0,r.bottom,
                            (topAlpha<<24)|baseRgb,(botAlpha<<24)|baseRgb,android.graphics.Shader.TileMode.CLAMP);
                    patchState.bgTop=r.top; patchState.bgBottom=r.bottom;
                    patchState.bgTopCol=topAlpha; patchState.bgBotCol=botAlpha;
                }
                p.setShader(patchState.bgShader);
                c.drawRoundRect(r,rad,rad,p);
                p.setShader(null);

                // 3. Frosted diffusion veil (Matte / Frosted mode only, matching screensaver clock)
                if(!isGlass && !isSolid) {
                    if(patchState.frostVeilShader==null || patchState.fvTop!=r.top || patchState.fvBottom!=r.bottom) {
                        patchState.frostVeilShader=new android.graphics.LinearGradient(0,r.top,0,r.bottom,
                                0x48FFFFFF,0x22CBD5E1,android.graphics.Shader.TileMode.CLAMP);
                        patchState.fvTop=r.top; patchState.fvBottom=r.bottom;
                    }
                    p.setStyle(android.graphics.Paint.Style.FILL);
                    p.setShader(patchState.frostVeilShader);
                    c.drawRoundRect(r,rad,rad,p);
                    p.setShader(null);
                }

                // 4. Specular caustics, inner glass depth glint & beveled rim
                if(isGlass) {
                    drawLiquidCausticsAndRim(c,r,rad,false,false,accent(),dockSh,p,patchState);
                    if(!store.flag("contrast")) {
                        // Subtle inner top-edge optical thickness glint
                        float glintInset=Math.max(1.5f,px(2.2f));
                        innerGlintRect.set(r.left+glintInset,r.top+glintInset,r.right-glintInset,r.bottom-glintInset);
                        c.save();
                        c.clipRect(r.left,r.top,r.right,r.top+Math.min(px(28),r.height()*0.34f));
                        p.setStyle(android.graphics.Paint.Style.STROKE);
                        p.setStrokeWidth(Math.max(1f,px(1.0f)));
                        p.setColor(0x34FFFFFF);
                        c.drawRoundRect(innerGlintRect,Math.max(0f,rad-glintInset),Math.max(0f,rad-glintInset),p);
                        c.restore();
                    }
                } else if(isSolid) {
                    float sw=Math.max(1f,px(store.flag("contrast")?2f:1.2f));
                    p.setStyle(android.graphics.Paint.Style.STROKE);
                    p.setStrokeWidth(sw);
                    p.setColor(store.flag("contrast")?accent():themed(0x28FFFFFF,0x3547556D));
                    float inset=sw/2f;
                    r.inset(inset,inset);
                    c.drawRoundRect(r,Math.max(0f,rad-inset),Math.max(0f,rad-inset),p);
                } else {
                    float sw=Math.max(1f,px(store.flag("contrast")?2f:1.4f));
                    p.setStyle(android.graphics.Paint.Style.STROKE);
                    p.setStrokeWidth(sw);
                    p.setColor(store.flag("contrast")?accent():themed(0x60FFFFFF,0x66CBD5E1));
                    float inset=sw/2f;
                    r.inset(inset,inset);
                    c.drawRoundRect(r,Math.max(0f,rad-inset),Math.max(0f,rad-inset),p);
                }
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private Drawable glassControlDrawable(final View anchor,final boolean focused,final float cornerDp,
            final int tintCol,final boolean refractBackdrop,final boolean transparentWhenIdle) {
        return new Drawable() {
            private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF r=new android.graphics.RectF();
            private final android.graphics.Matrix mat=new android.graphics.Matrix();
            private final int[] loc=new int[2];
            private final LiquidPatchState patchState=new LiquidPatchState();

            @Override public void draw(android.graphics.Canvas c) {
                if(!focused && transparentWhenIdle) return;
                r.set(getBounds());
                if(r.width()<=0 || r.height()<=0) return;
                float rad=cornerDp<0?r.height()/2f:px(cornerDp);
                String style=uiSurfaceStyle();
                boolean isGlass="glass".equals(style);
                boolean isSolid="solid".equals(style);
                float sh=sheenMultiplier();

                if(refractBackdrop && !isSolid && glassRefractionEnabled()) {
                    drawRefractedBackdrop(c,r,rad,false,isGlass,anchor,p,mat,loc,patchState);
                }

                p.setStyle(android.graphics.Paint.Style.FILL);
                if(focused) {
                    if(isGlass) {
                        int effTint=tintCol!=0?tintCol:accent();
                        int topTint=(effTint&0x00FFFFFF)|0x22000000;
                        int botTint=(effTint&0x00FFFFFF)|0x38000000;
                        if (patchState.bgShader == null || patchState.bgTop != r.top || patchState.bgBottom != r.bottom
                                || patchState.bgTopCol != topTint || patchState.bgBotCol != botTint) {
                            patchState.bgShader = new android.graphics.LinearGradient(0,r.top,0,r.bottom,
                                    topTint,botTint,android.graphics.Shader.TileMode.CLAMP);
                            patchState.bgTop = r.top; patchState.bgBottom = r.bottom;
                            patchState.bgTopCol = topTint; patchState.bgBotCol = botTint;
                        }
                        p.setShader(patchState.bgShader);
                        c.drawRoundRect(r,rad,rad,p);
                        p.setShader(null);
                    } else {
                        p.setColor(themed(0x38FFFFFF,0xFF2B4360));
                        c.drawRoundRect(r,rad,rad,p);
                    }
                } else {
                    if(refractBackdrop) {
                        int frost=overrideFrostPct>=0?overrideFrostPct:glassFrostDepth();
                        int baseRgb=themed(0xFF171114,0xFF0E1725)&0x00FFFFFF;
                        int a=isSolid?244:isGlass?Math.min(125,Math.round(frost*0.95f)):Math.min(220,Math.round(frost*1.9f));
                        p.setColor((a<<24)|baseRgb);
                        c.drawRoundRect(r,rad,rad,p);
                    } else {
                        int topTint = isGlass?0x1AFFFFFF:0x0AFFFFFF;
                        int botTint = isGlass?0x08FFFFFF:0x05FFFFFF;
                        if (patchState.bgShader == null || patchState.bgTop != r.top || patchState.bgBottom != r.bottom
                                || patchState.bgTopCol != topTint || patchState.bgBotCol != botTint) {
                            patchState.bgShader = new android.graphics.LinearGradient(0,r.top,0,r.bottom,
                                    topTint,botTint,android.graphics.Shader.TileMode.CLAMP);
                            patchState.bgTop = r.top; patchState.bgBottom = r.bottom;
                            patchState.bgTopCol = topTint; patchState.bgBotCol = botTint;
                        }
                        p.setShader(patchState.bgShader);
                        c.drawRoundRect(r,rad,rad,p);
                        p.setShader(null);
                    }
                }

                if(isGlass) {
                    float ctrlSh=focused?Math.max(1.05f,sh):sh;
                    drawLiquidCausticsAndRim(c,r,rad,false,focused,tintCol,ctrlSh,p,patchState);
                    return;
                }

                float sw=Math.max(1f,px(focused?(store.flag("contrast")?2.8f:2.0f):1.1f));
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(sw);
                if(focused) {
                    p.setColor(accent());
                } else {
                    p.setColor(0x1EFFFFFF);
                }
                float inset=sw/2f;
                r.inset(inset,inset);
                c.drawRoundRect(r,Math.max(0f,rad-inset),Math.max(0f,rad-inset),p);
                p.setShader(null);
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private static class AmbientGlowDrawable extends Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private int primaryColor;
        private int secondaryColor;
        private boolean initialized = false;
        private int lastW = 0, lastH = 0;

        private android.graphics.Shader backGlowShader;
        private android.graphics.Shader underGlowShader;

        AmbientGlowDrawable(int primary, int secondary) {
            this.primaryColor = primary;
            this.secondaryColor = secondary;
        }

        public void setColors(int primary, int secondary) {
            if(this.primaryColor == primary && this.secondaryColor == secondary) return;
            this.primaryColor = primary;
            this.secondaryColor = secondary;
            this.initialized = false;
            invalidateSelf();
        }

        private void init(int w, int h) {
            if(w <= 0 || h <= 0) return;
            lastW = w;
            lastH = h;

            int pRgb = primaryColor & 0x00FFFFFF;
            int sRgb = secondaryColor & 0x00FFFFFF;

            // 1. Stationary Atmospheric Room Bloom:
            // Sits stably in the room behind the left portion of the screen where the 3D home screen floats.
            // Falls off smoothly toward the right edge so the Settings panel remains pristine and dark.
            float backCx = w * 0.32f;
            float backCy = h * 0.48f;
            float backRadius = Math.max(w, h) * 0.58f;

            int[] backColors = new int[]{
                0x50000000 | pRgb,  // Core room atmosphere
                0x36000000 | sRgb,  // Harmonic mid-tone
                0x1A000000 | pRgb,  // Soft falloff
                0x06000000 | sRgb,  // Outer taper
                0x00000000          // Pure transparent
            };
            float[] backStops = new float[]{0.0f, 0.28f, 0.56f, 0.80f, 1.0f};
            backGlowShader = new android.graphics.RadialGradient(backCx, backCy, backRadius, backColors, backStops, android.graphics.Shader.TileMode.CLAMP);

            // 2. Stationary Floor Underglow Bloom:
            // Positioned in the lower region of the room space beneath the floating 3D screen.
            // Produces a rich, horizontal illuminated floor reflection across the room base.
            float underCx = w * 0.35f;
            float underCy = h * 0.94f;
            float underRadius = h * 0.48f;

            int[] underColors = new int[]{
                0x96000000 | sRgb,  // Vivid floor reflection
                0x70000000 | pRgb,  // Harmonic bounce
                0x40000000 | sRgb,  // Diffused spread
                0x18000000 | pRgb,  // Gentle fade
                0x00000000          // Pure transparent
            };
            float[] underStops = new float[]{0.0f, 0.22f, 0.48f, 0.74f, 1.0f};
            underGlowShader = new android.graphics.RadialGradient(underCx, underCy, underRadius, underColors, underStops, android.graphics.Shader.TileMode.CLAMP);

            initialized = true;
        }

        @Override
        public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if(w <= 0 || h <= 0) return;
            if(!initialized || w != lastW || h != lastH) init(w, h);

            paint.setStyle(android.graphics.Paint.Style.FILL);

            // A. Draw stationary atmospheric room bloom
            if(backGlowShader != null) {
                paint.setShader(backGlowShader);
                c.drawRect(0, 0, w, h, paint);
            }

            // B. Draw stationary floor underglow reflection horizontally elongated
            if(underGlowShader != null) {
                float underCx = w * 0.35f;
                float underCy = h * 0.94f;
                c.save();
                c.scale(2.20f, 0.52f, underCx, underCy);
                paint.setShader(underGlowShader);
                c.drawCircle(underCx, underCy, h * 0.48f, paint);
                c.restore();
            }

            paint.setShader(null);
        }

        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private final class LiquidAuraDrawable extends Drawable {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private int primaryColor = 0xFF604844;
        private int secondaryColor = 0xFF4A3430;
        private float focalX = 0.35f;
        private boolean initialized = false;
        private int lastW = 0, lastH = 0;
        private android.graphics.Shader bloomShader;
        private android.graphics.Shader floorShader;
        private android.graphics.Shader weatherShader;

        LiquidAuraDrawable(int primary, int secondary, float x) {
            this.primaryColor = primary;
            this.secondaryColor = secondary;
            this.focalX = x;
        }

        public void update(int primary, int secondary, float x) {
            if(this.primaryColor == primary && this.secondaryColor == secondary && Math.abs(this.focalX - x) < 0.005f) return;
            this.primaryColor = primary;
            this.secondaryColor = secondary;
            this.focalX = x;
            this.initialized = false;
            invalidateSelf();
        }

        private void init(int w, int h) {
            if(w <= 0 || h <= 0) return;
            lastW = w;
            lastH = h;
            boolean isLiquid = store.flag("liquid_ambient_glow", true);
            int pRgb = primaryColor & 0x00FFFFFF;

            if(!isLiquid) {
                float cx = w * (154f / 480f);
                float cy = h * (113f / 270f);
                float radius = Math.max(w, h) * (298f / 480f);
                int[] colors = new int[]{
                    0x70000000 | pRgb,
                    0x30000000 | pRgb,
                    0x00000000
                };
                float[] stops = new float[]{0f, 0.45f, 1f};
                bloomShader = new android.graphics.RadialGradient(cx, cy, radius, colors, stops, android.graphics.Shader.TileMode.CLAMP);
                floorShader = null;
                initialized = true;
                return;
            }

            int sRgb = secondaryColor & 0x00FFFFFF;
            if(store.flag("living_weather_ambient", true)) {
                WeatherService.WeatherInfo wInfo = latestWeather != null ? latestWeather : WeatherService.getCached(store);
                if(wInfo != null) {
                    int wCode = wInfo.weatherCode;
                    boolean isDay = wInfo.isDay;
                    int weatherTint;
                    if(wCode >= 95) {
                        weatherTint = 0x4338CA;
                    } else if(wCode >= 71 && wCode <= 77) {
                        weatherTint = 0x38BDF8;
                    } else if((wCode >= 51 && wCode <= 67) || (wCode >= 80 && wCode <= 82)) {
                        weatherTint = 0x0284C7;
                    } else if(wCode == 45 || wCode == 48) {
                        weatherTint = 0x475569;
                    } else if(wCode == 0 || wCode == 1) {
                        weatherTint = isDay ? 0xF59E0B : 0x1E1B4B;
                    } else {
                        weatherTint = 0x334155;
                    }
                    float wR = ((weatherTint >> 16) & 0xFF) / 255f;
                    float wG = ((weatherTint >> 8) & 0xFF) / 255f;
                    float wB = (weatherTint & 0xFF) / 255f;
                    float sR = ((sRgb >> 16) & 0xFF) / 255f;
                    float sG = ((sRgb >> 8) & 0xFF) / 255f;
                    float sB = (sRgb & 0xFF) / 255f;
                    int blendedS = (Math.round((sR * 0.65f + wR * 0.35f) * 255f) << 16)
                                 | (Math.round((sG * 0.65f + wG * 0.35f) * 255f) << 8)
                                 | Math.round((sB * 0.65f + wB * 0.35f) * 255f);
                    sRgb = blendedS;
                    int[] weatherColors = new int[]{
                        0x26000000 | (weatherTint & 0x00FFFFFF),
                        0x0F000000 | (weatherTint & 0x00FFFFFF),
                        0x00000000
                    };
                    weatherShader = new android.graphics.LinearGradient(0, 0, 0, h * 0.48f, weatherColors, new float[]{0f, 0.5f, 1f}, android.graphics.Shader.TileMode.CLAMP);
                } else {
                    weatherShader = null;
                }
            } else {
                weatherShader = null;
            }
            float cx = w * focalX;
            float cy = h * 0.44f;
            float radius = Math.max(w, h) * 0.62f;

            int[] bloomColors = new int[]{
                0x5A000000 | pRgb,
                0x3C000000 | sRgb,
                0x1E000000 | pRgb,
                0x08000000 | sRgb,
                0x00000000
            };
            float[] bloomStops = new float[]{0.0f, 0.26f, 0.54f, 0.78f, 1.0f};
            bloomShader = new android.graphics.RadialGradient(cx, cy, radius, bloomColors, bloomStops, android.graphics.Shader.TileMode.CLAMP);

            float underCx = w * focalX;
            float underCy = h * 0.94f;
            float underRadius = h * 0.48f;
            int[] floorColors = new int[]{
                0x88000000 | sRgb,
                0x60000000 | pRgb,
                0x34000000 | sRgb,
                0x12000000 | pRgb,
                0x00000000
            };
            float[] floorStops = new float[]{0.0f, 0.22f, 0.48f, 0.74f, 1.0f};
            floorShader = new android.graphics.RadialGradient(underCx, underCy, underRadius, floorColors, floorStops, android.graphics.Shader.TileMode.CLAMP);
            initialized = true;
        }

        @Override
        public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if(w <= 0 || h <= 0) return;
            if(!initialized || w != lastW || h != lastH) init(w, h);

            paint.setStyle(android.graphics.Paint.Style.FILL);
            if(bloomShader != null) {
                paint.setShader(bloomShader);
                c.drawRect(0, 0, w, h, paint);
            }
            if(weatherShader != null) {
                paint.setShader(weatherShader);
                c.drawRect(0, 0, w, h * 0.48f, paint);
            }
            if(floorShader != null) {
                float underCx = w * focalX;
                float underCy = h * 0.94f;
                c.save();
                c.scale(2.20f, 0.50f, underCx, underCy);
                paint.setShader(floorShader);
                c.drawCircle(underCx, underCy, h * 0.48f, paint);
                c.restore();
            }
            paint.setShader(null);
        }

        @Override public void setAlpha(int a) { paint.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private int[] getTargetAmbientPalette() {
        String style = store.value("background", "app_glow");
        int primary, secondary;

        switch (style) {
            case "ocean":
                primary = 0xFF0284C7;
                secondary = 0xFF00B4D8;
                break;
            case "forest":
                primary = 0xFF10B981;
                secondary = 0xFF059669;
                break;
            case "midnight":
                primary = 0xFF6366F1;
                secondary = 0xFF7C3AED;
                break;
            case "ember":
                primary = 0xFFFF5722;
                secondary = 0xFFE11D48;
                break;
            case "sky": {
                java.util.Calendar cal = java.util.Calendar.getInstance();
                float h = cal.get(java.util.Calendar.HOUR_OF_DAY) + cal.get(java.util.Calendar.MINUTE) / 60f;
                if (h >= 5.5f && h < 8.5f) {
                    primary = 0xFFFF9E5E;
                    secondary = 0xFFE05642;
                } else if (h >= 8.5f && h < 16.5f) {
                    primary = 0xFF38BDF8;
                    secondary = 0xFF0284C7;
                } else if (h >= 16.5f && h < 20.5f) {
                    primary = 0xFFFF6E48;
                    secondary = 0xFFC026D3;
                } else {
                    primary = 0xFF4F46E5;
                    secondary = 0xFF1E3A8A;
                }
                break;
            }
            case "solid_slate":
                primary = 0xFF38BDF8;
                secondary = 0xFF1E293B;
                break;
            case "solid_black":
                primary = 0xFF3B82F6;
                secondary = 0xFF0F172A;
                break;
            case "photo": {
                if (photoAmbientPrimary != 0 && photoAmbientSecondary != 0) {
                    primary = photoAmbientPrimary;
                    secondary = photoAmbientSecondary;
                } else if (wallpaperSeed != 0) {
                    primary = wallpaperSeed | 0xFF000000;
                    secondary = ThemePalette.accent(wallpaperSeed, 85);
                } else {
                    primary = accent();
                    secondary = 0xFF38BDF8;
                }
                break;
            }
            case "app_glow":
            default: {
                primary = ambientColor | 0xFF000000;
                if((primary == 0xFF604844 || (primary & 0x00FFFFFF) == 0) && !favorites().isEmpty()) {
                    primary = extractAppColor(favorites().get(0)) | 0xFF000000;
                }
                float[] hsv = new float[3];
                android.graphics.Color.colorToHSV(primary, hsv);
                float sat = Math.max(0.65f, hsv[1]);
                float val = Math.max(0.70f, hsv[2]);
                float h2 = (hsv[0] + 18f) % 360f;
                float s2 = Math.min(1.0f, sat * 0.96f);
                float v2 = Math.min(1.0f, val * 1.04f);
                secondary = android.graphics.Color.HSVToColor(new float[]{h2, s2, v2});
                primary = android.graphics.Color.HSVToColor(new float[]{hsv[0], sat, val});
                break;
            }
        }
        return new int[]{primary, secondary};
    }

    private void updateStageAmbientColors(boolean animate) {
        int[] target = getTargetAmbientPalette();
        final int targetP = target[0];
        final int targetS = target[1];

        if(stageAmbientColorAnimator != null) {
            stageAmbientColorAnimator.cancel();
            stageAmbientColorAnimator = null;
        }

        if(currentAmbientPrimary == 0 || currentAmbientSecondary == 0) {
            currentAmbientPrimary = targetP;
            currentAmbientSecondary = targetS;
            if(ambientGlowDrawable != null) {
                ambientGlowDrawable.setColors(targetP, targetS);
            }
            return;
        }

        if(currentAmbientPrimary == targetP && currentAmbientSecondary == targetS) {
            return;
        }

        if(!animate) {
            currentAmbientPrimary = targetP;
            currentAmbientSecondary = targetS;
            if(ambientGlowDrawable != null) {
                ambientGlowDrawable.setColors(targetP, targetS);
            }
            return;
        }

        final int startP = currentAmbientPrimary;
        final int startS = currentAmbientSecondary;
        final android.animation.ArgbEvaluator evaluator = new android.animation.ArgbEvaluator();

        stageAmbientColorAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f);
        stageAmbientColorAnimator.setDuration(focusDuration(360));
        stageAmbientColorAnimator.addUpdateListener(anim -> {
            float f = anim.getAnimatedFraction();
            currentAmbientPrimary = (Integer) evaluator.evaluate(f, startP, targetP);
            currentAmbientSecondary = (Integer) evaluator.evaluate(f, startS, targetS);
            if(ambientGlowDrawable != null) {
                ambientGlowDrawable.setColors(currentAmbientPrimary, currentAmbientSecondary);
            }
        });
        stageAmbientColorAnimator.start();
    }

    private Drawable buildWorkspaceBackground() {
        int[] palette = getTargetAmbientPalette();
        int tintRgb = palette[0] & 0x00FFFFFF;
        GradientDrawable base=new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF0E131C,0xFF080B10,0xFF05070A}
        );
        GradientDrawable glow=new GradientDrawable();
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setGradientCenter(0.32f,0.50f);
        glow.setGradientRadius(Math.max(screenWidth,screenHeight)*0.75f);
        glow.setColors(new int[]{
                (tintRgb|0x22000000),
                (tintRgb|0x0A000000),
                0x00000000
        });
        GradientDrawable vignette=new GradientDrawable();
        vignette.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        vignette.setGradientCenter(0.5f,0.5f);
        vignette.setGradientRadius(Math.max(screenWidth,screenHeight)*0.9f);
        vignette.setColors(new int[]{0x00000000,0x66000000});
        return new android.graphics.drawable.LayerDrawable(new Drawable[]{base,glow,vignette});
    }

    private Drawable buildStageShadowDrawable(final int spread, final int cornerRad) {
        return new android.graphics.drawable.Drawable() {
            private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF r = new android.graphics.RectF();
            private boolean initialized = false;

            private android.graphics.Shader topShader, bottomShader, leftShader, rightShader;
            private android.graphics.Shader tlShader, trShader, blShader, brShader;
            private final int coreColor = 0xB0000000;

            private void init(int w, int h) {
                if(w <= 0 || h <= 0) return;
                float S = spread;
                float R = cornerRad;
                float left = S;
                float top = S;
                float right = w - S;
                float bottom = h - S;

                int[] colors = new int[]{
                    coreColor,
                    0x80000000,
                    0x4C000000,
                    0x22000000,
                    0x09000000,
                    0x00000000
                };
                float[] stops = new float[]{0.0f, 0.18f, 0.40f, 0.65f, 0.85f, 1.0f};

                topShader = new android.graphics.LinearGradient(0, top, 0, 0, colors, stops, android.graphics.Shader.TileMode.CLAMP);
                bottomShader = new android.graphics.LinearGradient(0, bottom, 0, h, colors, stops, android.graphics.Shader.TileMode.CLAMP);
                leftShader = new android.graphics.LinearGradient(left, 0, 0, 0, colors, stops, android.graphics.Shader.TileMode.CLAMP);
                rightShader = new android.graphics.LinearGradient(right, 0, w, 0, colors, stops, android.graphics.Shader.TileMode.CLAMP);

                float rTotal = R + S;
                float stopR = R / rTotal;
                int[] cornerColors = new int[]{
                    coreColor,
                    coreColor,
                    0x80000000,
                    0x4C000000,
                    0x22000000,
                    0x09000000,
                    0x00000000
                };
                float[] cornerStops = new float[]{
                    0.0f,
                    stopR,
                    stopR + 0.18f * (1f - stopR),
                    stopR + 0.40f * (1f - stopR),
                    stopR + 0.65f * (1f - stopR),
                    stopR + 0.85f * (1f - stopR),
                    1.0f
                };

                tlShader = new android.graphics.RadialGradient(left + R, top + R, rTotal, cornerColors, cornerStops, android.graphics.Shader.TileMode.CLAMP);
                trShader = new android.graphics.RadialGradient(right - R, top + R, rTotal, cornerColors, cornerStops, android.graphics.Shader.TileMode.CLAMP);
                blShader = new android.graphics.RadialGradient(left + R, bottom - R, rTotal, cornerColors, cornerStops, android.graphics.Shader.TileMode.CLAMP);
                brShader = new android.graphics.RadialGradient(right - R, bottom - R, rTotal, cornerColors, cornerStops, android.graphics.Shader.TileMode.CLAMP);
                initialized = true;
            }

            @Override public void draw(android.graphics.Canvas c) {
                android.graphics.Rect b = getBounds();
                int w = b.width();
                int h = b.height();
                if(w <= 0 || h <= 0) return;
                if(!initialized) init(w, h);

                float S = spread;
                float R = cornerRad;
                float left = S;
                float top = S;
                float right = w - S;
                float bottom = h - S;

                p.setStyle(android.graphics.Paint.Style.FILL);

                // 1. Center core
                p.setShader(null);
                p.setColor(coreColor);
                r.set(left, top, right, bottom);
                c.drawRoundRect(r, R, R, p);

                // 2. Straight edges
                p.setShader(topShader);
                c.drawRect(left + R, 0, right - R, top, p);

                p.setShader(bottomShader);
                c.drawRect(left + R, bottom, right - R, h, p);

                p.setShader(leftShader);
                c.drawRect(0, top + R, left, bottom - R, p);

                p.setShader(rightShader);
                c.drawRect(right, top + R, w, bottom - R, p);

                // 3. Four corner quadrants
                p.setShader(tlShader);
                c.drawRect(0, 0, left + R, top + R, p);

                p.setShader(trShader);
                c.drawRect(right - R, 0, w, top + R, p);

                p.setShader(blShader);
                c.drawRect(0, bottom - R, left + R, h, p);

                p.setShader(brShader);
                c.drawRect(right - R, bottom - R, w, h, p);

                p.setShader(null);
            }

            @Override public void setAlpha(int a) { p.setAlpha(a); }
            @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private Drawable buildStageBezelDrawable() {
        return new Drawable() {
            private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF r=new android.graphics.RectF();

            @Override public void draw(android.graphics.Canvas c) {
                r.set(getBounds());
                if(r.width()<=0 || r.height()<=0) return;
                float rad=px(20);
                float sw=Math.max(1.2f,px(1.35f));
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(sw);
                p.setShader(new android.graphics.LinearGradient(
                        0,0,r.right,r.bottom,
                        new int[]{0x45FFFFFF,0x22FFFFFF,0x10FFFFFF},
                        new float[]{0f,0.45f,1f},
                        android.graphics.Shader.TileMode.CLAMP
                ));
                float inset=sw/2f;
                r.inset(inset,inset);
                c.drawRoundRect(r,Math.max(0f,rad-inset),Math.max(0f,rad-inset),p);
                p.setShader(null);
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private float getSettingsPerspectiveAngle() {
        int mode=store.number("settings_3d_angle",0);
        switch(mode) {
            case 1: return 10.0f;  // Balanced
            case 2: return 12.5f;  // Cinematic
            case 3: return 0.0f;   // Flat
            case 0:
            default: return 7.5f;  // Subtle (Default)
        }
    }

    private String getSettingsPerspectiveName() {
        int mode=store.number("settings_3d_angle",0);
        switch(mode) {
            case 1: return "Balanced · 10°";
            case 2: return "Cinematic · 12.5°";
            case 3: return "Flat · 0°";
            case 0:
            default: return "Subtle · 7.5° (Default)";
        }
    }

    private String getSettingsPerspectiveSummary() {
        int mode=store.number("settings_3d_angle",0);
        String angleName=mode==1?"Balanced":mode==2?"Cinematic":mode==3?"Flat":"Subtle";
        int pct=store.number("settings_3d_scale_pct",150);
        if(pct==150 && mode==0) return angleName+" · Default";
        return angleName+" · "+pct+"%";
    }

    private String getSettingsPreviewSizeSummary() {
        int pct=store.number("settings_3d_scale_pct",150);
        if(pct==150) return "150% · Default";
        return pct+"% · "+(pct<150?(pct<=70?"Compact":"Reduced"):"Expanded");
    }

    private void applyHomeStage3D(ViewGroup stage, boolean animate) {
        if(stage==null) return;
        float density=getResources().getDisplayMetrics().density;
        float rotY=getSettingsPerspectiveAngle();
        float cameraDistance=density*1800f;
        stage.setCameraDistance(cameraDistance);
        stage.setPivotX(0f);
        stage.setPivotY(screenHeight*0.5f);
        final int cornerRad=px(20);
        stage.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0,0,view.getWidth(),view.getHeight(),cornerRad);
            }
        });
        stage.setClipToOutline(true);
        stage.setElevation(0f);
        stage.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if(homeStageBorder!=null) {
            homeStageBorder.setVisibility(View.VISIBLE);
            homeStageBorder.setBackground(buildStageBezelDrawable());
            if(!isQsPreviewActive) {
                homeStageBorder.animate().cancel();
                homeStageBorder.setAlpha(1.0f);
            }
        }

        int panelWidth=Math.min(Math.round(screenWidth*0.27f),px(395));
        int panelRightMargin=px(28);
        int panelLeftEdge=screenWidth-panelRightMargin-panelWidth;
        int minGap=px(24);
        final int fixedLeftMargin=px(24);
        int minVerticalMargin=px(18);

        double theta=Math.toRadians(rotY);
        double cosT=Math.cos(theta);
        double sinT=Math.sin(theta);
        double z3=-screenWidth*sinT;
        double P=cameraDistance/(cameraDistance-z3);

        float baseScale=rotY<=0.1f?0.58f:rotY<=7.6f?0.60f:rotY<=10.1f?0.62f:0.64f;

        int userPct=store.number("settings_3d_scale_pct",150);
        float userMultiplier=userPct/100.0f;
        float targetScale=baseScale*userMultiplier;

        float minScale=baseScale*0.60f;
        float maxScale=baseScale*2.00f;
        if(targetScale<minScale) targetScale=minScale;
        if(targetScale>maxScale) targetScale=maxScale;

        // Fixed Left-Edge Anchoring:
        // The view's left edge is at x = 0 with pivotX = 0f. Under 3D Y-rotation and scaleX around pivotX = 0,
        // points along the left edge remain strictly at 0 in projected coordinates.
        // Setting translationX to fixedLeftMargin locks the visible left edge rigidly at 24dp from the TV's left edge,
        // so preview resizing expands or contracts exclusively from/to the right.
        float targetTx=fixedLeftMargin;

        // Stationary Ambient Environment:
        // Full-frame, stationary layer behind the 3D home screen.
        // It does NOT rotate, scale, or shift when the 3D preview transforms or resizes.
        if(homeStageAmbientGlow!=null) {
            updateStageAmbientColors(false);
            homeStageAmbientGlow.setVisibility(View.VISIBLE);
            homeStageAmbientGlow.setScaleX(1.0f);
            homeStageAmbientGlow.setScaleY(1.0f);
            homeStageAmbientGlow.setTranslationX(0f);
            homeStageAmbientGlow.setTranslationY(0f);
            homeStageAmbientGlow.setRotationY(0f);
            if(animate) {
                homeStageAmbientGlow.animate().cancel();
                homeStageAmbientGlow.animate()
                        .alpha(1.0f)
                        .setDuration(320)
                        .setInterpolator(new DecelerateInterpolator(1.7f))
                        .start();
            } else {
                homeStageAmbientGlow.animate().cancel();
                homeStageAmbientGlow.setAlpha(1.0f);
            }
        }

        final int shadowSpread = px(38);
        if(homeStageShadow!=null) {
            homeStageShadow.setVisibility(View.VISIBLE);
            homeStageShadow.setCameraDistance(cameraDistance);
            homeStageShadow.setPivotX(shadowSpread);
            homeStageShadow.setPivotY(shadowSpread + screenHeight * 0.5f);
            if(animate) {
                homeStageShadow.animate().cancel();
                homeStageShadow.animate()
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .translationX(targetTx)
                        .rotationY(rotY)
                        .alpha(1.0f)
                        .setDuration(320)
                        .setInterpolator(new DecelerateInterpolator(1.7f))
                        .start();
            } else {
                homeStageShadow.animate().cancel();
                homeStageShadow.setScaleX(targetScale);
                homeStageShadow.setScaleY(targetScale);
                homeStageShadow.setTranslationX(targetTx);
                homeStageShadow.setRotationY(rotY);
                homeStageShadow.setAlpha(1.0f);
            }
        }
        if(animate) {
            stage.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            stage.animate().cancel();
            android.view.ViewPropertyAnimator anim = stage.animate()
                    .scaleX(targetScale)
                    .scaleY(targetScale)
                    .translationX(targetTx)
                    .rotationY(rotY);
            if(!isQsPreviewActive) anim.alpha(1.0f);
            anim.setDuration(320)
                    .setInterpolator(new DecelerateInterpolator(1.7f))
                    .withEndAction(()->{
                        if(stage!=null) stage.setLayerType(View.LAYER_TYPE_NONE, null);
                    })
                    .start();
        } else {
            stage.animate().cancel();
            stage.setLayerType(View.LAYER_TYPE_NONE, null);
            stage.setScaleX(targetScale);
            stage.setScaleY(targetScale);
            stage.setTranslationX(targetTx);
            stage.setRotationY(rotY);
            if(!isQsPreviewActive) stage.setAlpha(1.0f);
        }
    }

    private void perspectiveMenu(Runnable back) {
        int curAngle=store.number("settings_3d_angle",0);
        String sizeSummary=getSettingsPreviewSizeSummary();
        menu("3D door perspective",Arrays.asList(
                "§PERSPECTIVE PRESET",
                (curAngle==0?"✓ ":"○ ")+"Subtle · 7.5° (Default) · Gentle slope & maximum legibility",
                (curAngle==1?"✓ ":"○ ")+"Balanced · 10° · Natural door perspective & high readability",
                (curAngle==2?"✓ ":"○ ")+"Cinematic · 12.5° · Pronounced depth",
                (curAngle==3?"✓ ":"○ ")+"Flat · 0° · Standard flat view",
                "§PREVIEW SIZE",
                "Home screen preview size: "+sizeSummary,
                "§RESET",
                "Restore perspective defaults"),
                Arrays.asList(
                        null,
                        ()->{ store.setNumber("settings_3d_angle",0); if(homeStage!=null) applyHomeStage3D(homeStage,true); perspectiveMenu(back); },
                        ()->{ store.setNumber("settings_3d_angle",1); if(homeStage!=null) applyHomeStage3D(homeStage,true); perspectiveMenu(back); },
                        ()->{ store.setNumber("settings_3d_angle",2); if(homeStage!=null) applyHomeStage3D(homeStage,true); perspectiveMenu(back); },
                        ()->{ store.setNumber("settings_3d_angle",3); if(homeStage!=null) applyHomeStage3D(homeStage,true); perspectiveMenu(back); },
                        null,
                        ()->homeScreenSizeSliderDialog(()->perspectiveMenu(back)),
                        null,
                        ()->{
                            store.setNumber("settings_3d_angle",0);
                            store.setNumber("settings_3d_scale_pct",150);
                            if(homeStage!=null) applyHomeStage3D(homeStage,true);
                            toast("3D perspective restored to defaults (Subtle · 150%)");
                            perspectiveMenu(back);
                        }),back);
    }

    private void homeScreenSizeSliderDialog(Runnable back) {
        float density=getResources().getDisplayMetrics().density;
        float rotY=getSettingsPerspectiveAngle();
        float cameraDistance=density*1800f;
        int panelWidth=Math.min(Math.round(screenWidth*0.27f),px(395));
        int panelRightMargin=px(28);
        int panelLeftEdge=screenWidth-panelRightMargin-panelWidth;
        int minGap=px(24);
        final int fixedLeftMargin=px(24);
        int minVerticalMargin=px(18);

        double theta=Math.toRadians(rotY);
        double cosT=Math.cos(theta);
        double sinT=Math.sin(theta);
        double z3=-screenWidth*sinT;
        double P=cameraDistance/(cameraDistance-z3);

        float baseScale=rotY<=0.1f?0.58f:rotY<=7.6f?0.60f:rotY<=10.1f?0.62f:0.64f;

        final int minPct=60;
        final int maxPct=200;
        final int origPct=Math.max(minPct,Math.min(maxPct,store.number("settings_3d_scale_pct",150)));

        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        TextView value=text("",22,foreground());value.setTypeface(medium);box.addView(value);
        TextView hint=text("Left / Right on D-pad adjusts the 3D home screen height live, anchored to the left guide at 24dp.",18,muted());
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.topMargin=px(4);box.addView(hint,hp);

        LinearLayout card=new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(20),px(16),px(20),px(16));
        card.setBackground(glassPanelDrawable(card,20f,false));
        TextView cardTitle=text("Live 3D Workspace",20,foreground());
        cardTitle.setTypeface(medium);
        card.addView(cardTitle);
        TextView cardMetrics=text("",16,muted());
        LinearLayout.LayoutParams cmp=new LinearLayout.LayoutParams(-1,-2);cmp.topMargin=px(4);card.addView(cardMetrics,cmp);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=px(16);cp.bottomMargin=px(16);
        box.addView(card,cp);

        SeekBar slider=new SeekBar(this);
        slider.setFocusableInTouchMode(true);
        slider.setMax(maxPct-minPct);
        slider.setProgress(origPct-minPct);
        slider.setKeyProgressIncrement(2);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(accent()));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(accent()));
        box.addView(slider,new LinearLayout.LayoutParams(-1,px(60)));

        final float finalBaseScale=baseScale;
        final float finalMinScale=baseScale*0.60f;
        final float finalMaxScale=baseScale*2.00f;
        Runnable update=()->{
            int pct=slider.getProgress()+minPct;
            float s=finalBaseScale*(pct/100.0f);
            if(s<finalMinScale) s=finalMinScale;
            if(s>finalMaxScale) s=finalMaxScale;
            int renderedH=Math.round(screenHeight*s);
            int pctOfScreen=Math.round((renderedH/(float)screenHeight)*100f);
            String desc=pct==150?"Default":pct<150?(pct<=70?"Compact":"Reduced"):pct>=maxPct?"Maximum size (200%)":"Expanded";
            value.setText("Preview size · "+pct+"% ("+desc+")");
            cardMetrics.setText("Display height: "+renderedH+"px ("+pctOfScreen+"% of screen)\nAspect ratio: 16:9 preserved · Fixed left-edge anchor (24dp)");
            store.setNumber("settings_3d_scale_pct",pct);
            if(homeStage!=null) applyHomeStage3D(homeStage,false);
        };
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){update.run();}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        update.run();
        showBladePanel("Preview size",box,"Save",()->{
            int finalPct=slider.getProgress()+minPct;
            store.setNumber("settings_3d_scale_pct",finalPct);
            if(homeStage!=null) applyHomeStage3D(homeStage,true);
            back.run();
        },()->{
            store.setNumber("settings_3d_scale_pct",origPct);
            if(homeStage!=null) applyHomeStage3D(homeStage,true);
            back.run();
        },slider);
    }

    private static final class PageSnapshot {
        FrameLayout contentRoot;
        View dockBar;
        Map<String, View> views;
        List<View> appViews;
        List<List<View>> appRows;
        List<View> dockViews;
        List<View> contentViews;
        List<List<View>> contentRows;
        List<View> topPillViews;
        List<View> iconGlassViews;
        ScrollView homeScroll, drawerScroll;
        LinearLayout homePage, drawerPage, homeAppsRow;
        HorizontalScrollView homeAppsScroll;
        TextView homeMoveHintView, drawerFocusTitle;
        View searchBar;
        FrameLayout header;
        View homeTopSpacer, focusedFavorite;
        LinearLayout recentSection;
        SpringStage homeSpringStage, drawerSpringStage, recentSpringStage;
        DockSpringLens dockSpringLens;
        int homeIconsFirstRowHeight, homeRowIconSpacing;
        long cacheEpoch;
    }
    private long pageCacheEpoch = 0L;
    private PageSnapshot cachedHomePage, cachedDrawerPage;

    private void invalidatePageCache() {
        pageCacheEpoch++;
        if (cachedHomePage != null && cachedHomePage.contentRoot != null && cachedHomePage.contentRoot != content
                && cachedHomePage.contentRoot.getParent() instanceof ViewGroup) {
            ((ViewGroup) cachedHomePage.contentRoot.getParent()).removeView(cachedHomePage.contentRoot);
        }
        if (cachedDrawerPage != null && cachedDrawerPage.contentRoot != null && cachedDrawerPage.contentRoot != content
                && cachedDrawerPage.contentRoot.getParent() instanceof ViewGroup) {
            ((ViewGroup) cachedDrawerPage.contentRoot.getParent()).removeView(cachedDrawerPage.contentRoot);
        }
        cachedHomePage = null;
        cachedDrawerPage = null;
    }

    private PageSnapshot captureCurrentPageSnapshot() {
        if (content == null) return null;
        PageSnapshot s = new PageSnapshot();
        s.contentRoot = content;
        s.dockBar = dockBar;
        s.views = new HashMap<>(views);
        s.appViews = new ArrayList<>(appViews);
        s.appRows = new ArrayList<>(appRows.size());
        for (List<View> r : appRows) s.appRows.add(new ArrayList<>(r));
        s.dockViews = new ArrayList<>(dockViews);
        s.contentViews = new ArrayList<>(contentViews);
        s.contentRows = new ArrayList<>(contentRows.size());
        for (List<View> r : contentRows) s.contentRows.add(new ArrayList<>(r));
        s.topPillViews = new ArrayList<>(topPillViews);
        s.iconGlassViews = new ArrayList<>(iconGlassViews);
        s.homeScroll = homeScroll;
        s.drawerScroll = drawerScroll;
        s.homePage = homePage;
        s.drawerPage = drawerPage;
        s.homeAppsRow = homeAppsRow;
        s.homeAppsScroll = homeAppsScroll;
        s.homeMoveHintView = homeMoveHintView;
        s.drawerFocusTitle = drawerFocusTitle;
        s.searchBar = searchBar;
        s.header = header;
        s.homeTopSpacer = homeTopSpacer;
        s.recentSection = recentSection;
        s.focusedFavorite = focusedFavorite;
        s.homeSpringStage = homeSpringStage;
        s.drawerSpringStage = drawerSpringStage;
        s.recentSpringStage = recentSpringStage;
        s.dockSpringLens = dockSpringLens;
        s.homeIconsFirstRowHeight = homeIconsFirstRowHeight;
        s.homeRowIconSpacing = homeRowIconSpacing;
        s.cacheEpoch = pageCacheEpoch;
        return s;
    }

    private void restorePageSnapshot(PageSnapshot s) {
        content = s.contentRoot;
        dockBar = s.dockBar;
        views.clear(); views.putAll(s.views);
        appViews.clear(); appViews.addAll(s.appViews);
        appRows.clear(); for (List<View> r : s.appRows) appRows.add(new ArrayList<>(r));
        dockViews.clear(); dockViews.addAll(s.dockViews);
        contentViews.clear(); contentViews.addAll(s.contentViews);
        contentRows.clear(); for (List<View> r : s.contentRows) contentRows.add(new ArrayList<>(r));
        topPillViews.clear(); topPillViews.addAll(s.topPillViews);
        iconGlassViews.clear(); iconGlassViews.addAll(s.iconGlassViews);
        homeScroll = s.homeScroll;
        drawerScroll = s.drawerScroll;
        homePage = s.homePage;
        drawerPage = s.drawerPage;
        homeAppsRow = s.homeAppsRow;
        homeAppsScroll = s.homeAppsScroll;
        homeMoveHintView = s.homeMoveHintView;
        drawerFocusTitle = s.drawerFocusTitle;
        searchBar = s.searchBar;
        header = s.header;
        homeTopSpacer = s.homeTopSpacer;
        recentSection = s.recentSection;
        focusedFavorite = s.focusedFavorite;
        homeSpringStage = s.homeSpringStage;
        drawerSpringStage = s.drawerSpringStage;
        recentSpringStage = s.recentSpringStage;
        dockSpringLens = s.dockSpringLens;
        homeIconsFirstRowHeight = s.homeIconsFirstRowHeight;
        homeRowIconSpacing = s.homeRowIconSpacing;
    }

    private void rebuildContentInPlace() {
        if(content==null || homeStage==null) {
            render();
            return;
        }
        invalidatePageCache();
        stopSpringStages();
        bladePreviewTile=null;
        homeSpringStage=null; drawerSpringStage=null; recentSpringStage=null; dockSpringLens=null;
        if(dockBar!=null && dockBar.getParent() instanceof ViewGroup) {
            ((ViewGroup)dockBar.getParent()).removeView(dockBar);
            dockBar=null;
        }
        content.removeAllViews();
        views.clear(); appViews.clear(); appRows.clear(); dockViews.clear(); contentViews.clear(); contentRows.clear(); topPillViews.clear();
        focusedFavorite=null;
        if(drawerScrollAnimator!=null) { drawerScrollAnimator.cancel(); drawerScrollAnimator=null; }
        if(homeScrollAnimator!=null) { homeScrollAnimator.cancel(); homeScrollAnimator=null; }
        drawerScrollTarget=-1; homeScrollTarget=-1; drawerScroll=null; homeScroll=null; homePage=null; drawerPage=null; recentSection=null; homeTopSpacer=null; homeIconsFirstRowHeight=0;
        recommendationRenderSerial=-1; recommendationRenderKey=""; lastRecentAppsLoaded.clear();

        if (drawer) renderDrawer(); else renderHome();
        if (drawer||store.flag("show_dock",true)) buildDock();
        wireNavigation();
    }

    private void updateBackgroundInPlace() {
        if(homeStage==null) return;
        applyBackground();
        updateStageAmbientColors(true);
        if(root!=null) root.setBackground(buildWorkspaceBackground());
        if(homeStageBorder!=null) homeStageBorder.setBackground(buildStageBezelDrawable());
        if(activeBladeBox!=null) activeBladeBox.setBackground(floatingPanelDrawable(activeBladeBox,24f));
        if(dockBar!=null) dockBar.setBackground(dockLiquidGlassDrawable(dockBar,26f));
        if(recentSection!=null) recentSection.setBackground(dockLiquidGlassDrawable(recentSection,26f));
        if(activeBladeAdapter!=null) activeBladeAdapter.notifyDataSetChanged();
    }

    private void updateWorkspaceAndMenuSurfaces() {
        refreshWallpaperPalette();
        if(root!=null) root.setBackground(buildWorkspaceBackground());
        if(homeStageBorder!=null) homeStageBorder.setBackground(buildStageBezelDrawable());
        if(activeBladeBox!=null) activeBladeBox.setBackground(floatingPanelDrawable(activeBladeBox,24f));
        if(dockBar!=null) dockBar.setBackground(dockLiquidGlassDrawable(dockBar,26f));
        if(recentSection!=null) recentSection.setBackground(dockLiquidGlassDrawable(recentSection,26f));
        if(activeBladeAdapter!=null) activeBladeAdapter.notifyDataSetChanged();
        if(activeBladeList!=null) activeBladeList.invalidateViews();
        // Baked glass icons (recents, all apps) carry the glass settings in their cache key: rebuild them
        // only when the glass look actually changed, so they keep matching the dock.
        String iconGlassSig=glassFrostDepth()+":"+glassSheenMode()+":"+Integer.toHexString(themed(0xFF171114,0xFF0E1725))+":"+store.flag("contrast");
        boolean iconGlassChanged=lastIconGlassSig!=null && !iconGlassSig.equals(lastIconGlassSig);
        lastIconGlassSig=iconGlassSig;
        if(iconGlassChanged && (IconStylingEngine.usesGlassPlate(iconConfig(false)) || IconStylingEngine.usesGlassPlate(iconConfig(true)))) rebuildContentInPlace();
    }
    private String lastIconGlassSig;

    private void resetHomeStage3D(ViewGroup stage, boolean animate) {
        if(stage==null) return;
        if(homeStageBorder!=null) {
            homeStageBorder.animate().cancel();
            homeStageBorder.setAlpha(1.0f);
            homeStageBorder.setVisibility(View.GONE);
        }
        if(homeStageAmbientGlow!=null) {
            if(animate) {
                homeStageAmbientGlow.animate().cancel();
                homeStageAmbientGlow.animate()
                        .alpha(0f)
                        .setDuration(280)
                        .setInterpolator(new DecelerateInterpolator(1.5f))
                        .withEndAction(()->{
                            if(!isBladeActive && homeStageAmbientGlow!=null) {
                                homeStageAmbientGlow.setVisibility(View.GONE);
                            }
                        })
                        .start();
            } else {
                homeStageAmbientGlow.animate().cancel();
                homeStageAmbientGlow.setAlpha(0f);
                homeStageAmbientGlow.setVisibility(View.GONE);
            }
        }
        if(homeStageShadow!=null) {
            if(animate) {
                homeStageShadow.animate().cancel();
                homeStageShadow.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .translationX(0f)
                        .rotationY(0f)
                        .alpha(0f)
                        .setDuration(280)
                        .setInterpolator(new DecelerateInterpolator(1.5f))
                        .withEndAction(()->{
                            if(!isBladeActive && homeStageShadow!=null) {
                                homeStageShadow.setVisibility(View.GONE);
                            }
                        })
                        .start();
            } else {
                homeStageShadow.animate().cancel();
                homeStageShadow.setScaleX(1.0f);
                homeStageShadow.setScaleY(1.0f);
                homeStageShadow.setTranslationX(0f);
                homeStageShadow.setRotationY(0f);
                homeStageShadow.setAlpha(0f);
                homeStageShadow.setVisibility(View.GONE);
            }
        }
        if(animate) {
            stage.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            stage.animate().cancel();
            stage.animate()
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .translationX(0f)
                    .rotationY(0f)
                    .alpha(1.0f)
                    .setDuration(280)
                    .setInterpolator(new DecelerateInterpolator(1.5f))
                    .withEndAction(()->{
                        if(stage!=null) stage.setLayerType(View.LAYER_TYPE_NONE, null);
                        if(!isBladeActive && stage!=null) {
                            stage.setClipToOutline(false);
                            stage.setElevation(0f);
                            stage.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                        }
                    })
                    .start();
        } else {
            stage.animate().cancel();
            stage.setLayerType(View.LAYER_TYPE_NONE, null);
            stage.setScaleX(1.0f);
            stage.setScaleY(1.0f);
            stage.setTranslationX(0f);
            stage.setRotationY(0f);
            stage.setAlpha(1.0f);
            stage.setClipToOutline(false);
            stage.setElevation(0f);
            stage.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }
    }

    private void switchLauncherPage(boolean allApps) {
        if(drawer==allApps) return;
        if(!moving.isEmpty()) cancelMoveMode();
        hideKeyboard();
        if(homeStage==null || content==null) {
            drawer=allApps; search=""; lastFocus=allApps?allAppsPageFocus:homePageFocus;
            render();
            return;
        }
        if(drawer){ savedAllAppsScroll=drawerScroll==null?0:drawerScroll.getScrollY(); allAppsPageFocus=lastFocus; }
        else { savedHomeScroll=homeScroll==null?0:homeScroll.getScrollY(); homePageFocus=lastFocus; }

        stopSpringStages();
        if(drawerSearchAnimator!=null) drawerSearchAnimator.cancel();
        if(drawerScrollAnimator!=null){ drawerScrollAnimator.cancel(); drawerScrollAnimator=null; }
        if(homeScrollAnimator!=null){ homeScrollAnimator.cancel(); homeScrollAnimator=null; }
        if(pageTransitionOverlay!=null){ pageTransitionOverlay.animate().cancel(); if(pageTransitionOverlay.getParent() instanceof ViewGroup)((ViewGroup)pageTransitionOverlay.getParent()).removeView(pageTransitionOverlay); pageTransitionOverlay=null; }

        final FrameLayout outgoing = content;
        PageSnapshot snap = captureCurrentPageSnapshot();
        if(drawer) cachedDrawerPage = snap; else cachedHomePage = snap;

        outgoing.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        outgoing.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);

        drawer = allApps;
        search = "";
        lastFocus = allApps ? allAppsPageFocus : homePageFocus;

        PageSnapshot target = allApps ? cachedDrawerPage : cachedHomePage;
        final FrameLayout incoming;
        if(target != null && target.cacheEpoch == pageCacheEpoch && target.contentRoot != null && target.contentRoot.getParent() == homeStage) {
            restorePageSnapshot(target);
            incoming = target.contentRoot;
            incoming.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            incoming.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            incoming.setVisibility(View.VISIBLE);
            if(drawer && searchBar instanceof EditText && ((EditText) searchBar).getText().length() > 0) {
                ((EditText) searchBar).setText("");
            }
            if(!drawer) updateHeader();
        } else {
            // First-time mount for this page inside existing homeStage (no wallpaper/root teardown)
            views.clear(); appViews.clear(); appRows.clear(); dockViews.clear();
            contentViews.clear(); contentRows.clear(); topPillViews.clear(); iconGlassViews.clear();
            homeSpringStage=null; drawerSpringStage=null; recentSpringStage=null; dockSpringLens=null;
            dockBar=null; searchBar=null; drawerFocusTitle=null;
            drawerScroll=null; homeScroll=null; homePage=null; drawerPage=null;
            recentSection=null; homeTopSpacer=null; focusedFavorite=null;
            homeAppsScroll=null; homeAppsRow=null; homeMoveHintView=null; homeIconsFirstRowHeight=0;

            FrameLayout fresh = new FrameLayout(this);
            fresh.setClipChildren(false);
            int borderIdx = homeStageBorder != null ? homeStage.indexOfChild(homeStageBorder) : -1;
            if(borderIdx >= 0) homeStage.addView(fresh, borderIdx, at(0, 0, screenWidth, screenHeight));
            else homeStage.addView(fresh, at(0, 0, screenWidth, screenHeight));
            content = fresh;
            incoming = fresh;

            if(drawer) renderDrawer(); else renderHome();
            if(drawer || store.flag("show_dock", true)) buildDock();
            wireNavigation();
            syncSystemSoundMuting();
        }

        // Cross-fade smoothly (instant if instantFocus)
        outgoing.animate().cancel();
        incoming.animate().cancel();
        if(instantFocus()) {
            outgoing.setVisibility(View.GONE);
            outgoing.setAlpha(1f);
            incoming.setAlpha(1f);
        } else {
            incoming.setAlpha(0f);
            incoming.animate().alpha(1f).setDuration(180).setInterpolator(crispDecel).start();
            outgoing.animate().alpha(0f).setDuration(150).setInterpolator(crispDecel).withEndAction(() -> {
                if(outgoing != content) {
                    outgoing.setVisibility(View.GONE);
                    outgoing.setAlpha(1f);
                }
            }).start();
        }

        View focusTarget = (lastFocus != null && !lastFocus.isEmpty()) ? views.get(lastFocus) : null;
        if(focusTarget == null && !appViews.isEmpty()) focusTarget = appViews.get(0);
        if(focusTarget == null && !dockViews.isEmpty()) focusTarget = dockViews.get(0);
        final View ft = focusTarget;
        if(ft != null) {
            ft.post(() -> {
                if(!destroyed && ft.isAttachedToWindow()) {
                    ft.requestFocus();
                    if(glassRefractionEnabled()) refreshIconGlassSurfaces();
                }
            });
        }
    }
    private void render() {
        if (destroyed) return;
        invalidatePageCache();
        stopSpringStages(); homeSpringStage=null; drawerSpringStage=null; recentSpringStage=null; dockSpringLens=null;
        if(drawerSearchAnimator!=null)drawerSearchAnimator.cancel();
        drawerFocusTitle=null;
        dockBar=null; searchBar=null;
        stopHeroVideo();handler.removeCallbacks(heroRotation);heroPanel=null;heroPrimary=null;
        refreshWallpaperPalette();
        final String desiredFocus=lastFocus;
        serial++; views.clear(); appViews.clear();appRows.clear(); dockViews.clear(); contentViews.clear();contentRows.clear(); topPillViews.clear(); iconGlassViews.clear();
        focusedFavorite=null; if(drawerScrollAnimator!=null){drawerScrollAnimator.cancel();drawerScrollAnimator=null;}if(homeScrollAnimator!=null){homeScrollAnimator.cancel();homeScrollAnimator=null;}drawerScrollTarget=-1;homeScrollTarget=-1;drawerScroll=null;homeScroll=null;homePage=null;drawerPage=null;recentSection=null;homeTopSpacer=null;homeIconsFirstRowHeight=0;homeAppsScroll=null;homeAppsRow=null;homeMoveHintView=null;
        screenWidth=getResources().getDisplayMetrics().widthPixels;
        screenHeight=getResources().getDisplayMetrics().heightPixels;
        scale=Math.min(screenWidth/1920f,screenHeight/1080f);
        if(ambientAnimator!=null){ambientAnimator.cancel();ambientAnimator=null;}
        ambientBackground=null;ambientTexture=null;liquidAuraDrawable=null;
        boolean firstRoot=(root==null);
        if(firstRoot) {
            root=new FrameLayout(this) {
                @Override public void playSoundEffect(int soundConstant) {
                    if(muteSystem()) return;
                    super.playSoundEffect(soundConstant);
                }
            };
            root.setSoundEffectsEnabled(!muteSystem());
            root.setClipChildren(false);
            setContentView(root);
        } else {
            root.removeAllViews();
        }
        root.setBackground(buildWorkspaceBackground());

        final int stageShadowSpread = px(38);

        int[] curPalette = getTargetAmbientPalette();
        currentAmbientPrimary = curPalette[0];
        currentAmbientSecondary = curPalette[1];
        ambientGlowDrawable = new AmbientGlowDrawable(currentAmbientPrimary, currentAmbientSecondary);

        // Stationary Ambient Environment:
        // Full-frame layer added directly behind the 3D home screen and contact shadow.
        homeStageAmbientGlow = new View(this);
        homeStageAmbientGlow.setFocusable(false);
        homeStageAmbientGlow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        homeStageAmbientGlow.setBackground(ambientGlowDrawable);
        homeStageAmbientGlow.setVisibility(isBladeActive ? View.VISIBLE : View.GONE);
        if(!isBladeActive) homeStageAmbientGlow.setAlpha(0f);
        root.addView(homeStageAmbientGlow, at(0, 0, screenWidth, screenHeight));

        homeStageShadow = new View(this);
        homeStageShadow.setFocusable(false);
        homeStageShadow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        homeStageShadow.setBackground(buildStageShadowDrawable(stageShadowSpread, px(20)));
        homeStageShadow.setVisibility(isBladeActive ? View.VISIBLE : View.GONE);
        if(!isBladeActive) homeStageShadow.setAlpha(0f);
        root.addView(homeStageShadow, at(-stageShadowSpread, -stageShadowSpread, screenWidth + 2 * stageShadowSpread, screenHeight + 2 * stageShadowSpread));

        homeStage=new FrameLayout(this);
        homeStage.setClipChildren(false);
        homeStage.setClipToPadding(false);
        root.addView(homeStage,at(0,0,screenWidth,screenHeight));

        backgroundStage=new FrameLayout(this);
        homeStage.addView(backgroundStage,new FrameLayout.LayoutParams(-1,-1));

        applyBackground();
        contentHeight=screenHeight;
        content=new FrameLayout(this);
        content.setClipChildren(false);
        homeStage.addView(content,at(0,0,screenWidth,screenHeight));

        homeStageBorder=new View(this);
        homeStageBorder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        homeStage.addView(homeStageBorder,new FrameLayout.LayoutParams(-1,-1));

        if (drawer) renderDrawer(); else renderHome();
        if (drawer||store.flag("show_dock",true)) buildDock();

        if (isBladeActive) {
            applyHomeStage3D(homeStage, false);
        } else {
            resetHomeStage3D(homeStage, false);
        }
        syncSystemSoundMuting();
        if(firstRoot)root.getViewTreeObserver().addOnGlobalFocusChangeListener((oldFocus,newFocus)->{
            if(destroyed || sfx==null || oldFocus==null || newFocus==null || oldFocus==newFocus) return;
            if(android.os.SystemClock.uptimeMillis()-lastUserNavMs<280L) {
                sfx.playFocus(newFocus,screenWidth,lastUserNavDir);
            }
        });
        wireNavigation();
        View restore=views.get(desiredFocus);
        if (restore==null) restore=!appViews.isEmpty()?appViews.get(0):!contentViews.isEmpty()?contentViews.get(0):!dockViews.isEmpty()?dockViews.get(0):!topPillViews.isEmpty()?topPillViews.get(0):null;
        if (restore!=null) {
            final View focus=restore;
            root.post(()->{ if (!destroyed && focus.isAttachedToWindow()) focus.requestFocus(); });
        }
    }
    private void applyBackground() {
        if(backgroundStage==null && homeStage!=null) {
            backgroundStage=new FrameLayout(this);
            homeStage.addView(backgroundStage,0,new FrameLayout.LayoutParams(-1,-1));
        }
        if(backgroundStage==null) return;
        String nextPhoto=store.value("background_image", "");
        if("photo".equals(store.value("background","app_glow")) && !nextPhoto.isEmpty()
                && wallpaperImageView!=null && wallpaperImageView.getDrawable()!=null
                && wallpaperImageView.getParent()==backgroundStage) {
            transitionWallpaperPhoto(nextPhoto);
            return;
        }
        wallpaperLoadGeneration++;
        if(pendingWallpaperImage!=null)pendingWallpaperImage.animate().cancel();
        pendingWallpaperImage=null;outgoingWallpaperImage=null;
        backgroundStage.removeAllViews();

        String style=store.value("background","app_glow");
        int[] colors;
        switch (style) {
            case "ocean": colors=new int[]{0xFF102D40,0xFF07121F}; break;
            case "forest": colors=new int[]{0xFF17382E,0xFF080F16}; break;
            case "midnight": colors=new int[]{0xFF202C49,0xFF090D18}; break;
            case "app_glow": colors=new int[]{0xFF050405,0xFF050405}; break;
            case "solid_black": colors=new int[]{0xFF000000,0xFF000000}; break;
            case "solid_slate": colors=new int[]{0xFF18202B,0xFF18202B}; break;
            default: colors=new int[]{0xFF33211D,0xFF140E16}; break;
        }
        backgroundStage.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,colors));
        if("sky".equals(style)) {
            backgroundStage.setBackground(buildSkyBackground());
        } else if("ember".equals(style)) {
            GradientDrawable base=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xFF15100F,0xFF0A0809,0xFF050405});
            GradientDrawable warm=new GradientDrawable();warm.setGradientType(GradientDrawable.RADIAL_GRADIENT);warm.setGradientCenter(.08f,-.12f);warm.setGradientRadius(px(1250));warm.setColors(new int[]{0x36FF8048,0x00FF8048});
            GradientDrawable plum=new GradientDrawable();plum.setGradientType(GradientDrawable.RADIAL_GRADIENT);plum.setGradientCenter(1f,1.1f);plum.setGradientRadius(px(1000));plum.setColors(new int[]{0x2EAA3C8C,0x00AA3C8C});
            backgroundStage.setBackground(new android.graphics.drawable.LayerDrawable(new Drawable[]{base,warm,plum}));
        }
        int dim=store.flag("contrast")?Math.max(55,store.number("dimming",0)):store.number("dimming",0);
        final int dimAlpha=Math.round(dim*2.55f);
        final String frostKey=paletteKey()+":dim="+dim;
        treatmentBlurLayer=new ImageView(this);
        treatmentBlurLayer.setScaleType(ImageView.ScaleType.FIT_XY);
        treatmentBlurLayer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if("photo".equals(style) && blurredWallpaperBackdrop!=null) {
            treatmentBlurLayer.setImageBitmap(blurredWallpaperBackdrop);
        } else if(frostedBackdrop!=null) {
            treatmentBlurLayer.setImageBitmap(frostedBackdrop);
        }
        backgroundStage.addView(treatmentBlurLayer,new FrameLayout.LayoutParams(-1,-1));

        if ("photo".equals(style)) {
            String path=store.value("background_image","");
            if (!path.isEmpty()) {
                final String backgroundPaletteKey=paletteKey();
                ImageView image=new ImageView(this){
                    @Override public void setImageBitmap(android.graphics.Bitmap bitmap){
                        super.setImageBitmap(bitmap);
                        if(bitmap!=null&&!destroyed && wallpaperImageView==this && getParent()==backgroundStage){
                            displayedWallpaperPath=path;
                            extractWallpaperColors(bitmap,backgroundPaletteKey);
                            updateFrostedFromPhoto(bitmap,dimAlpha,frostKey);
                            updateBlurredWallpaper(bitmap,path);
                        }
                    }
                };image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                wallpaperImageView=image;
                backgroundStage.addView(image,new FrameLayout.LayoutParams(-1,-1));
                int[] wpSize=targetWallpaperSize(); images.show(image,path,wpSize[0],wpSize[1]);
            } else {
                wallpaperImageView=null;
                updateFrostedFromDrawable(backgroundStage.getBackground(),dimAlpha,frostKey);
            }
        } else {
            wallpaperImageView=null;
            updateFrostedFromDrawable(backgroundStage.getBackground(),dimAlpha,frostKey);
        }
        if("app_glow".equals(style)) {
            ambientBackground=new View(this);
            if(currentAuraSecondary == 0) {
                float[] hsv = new float[3];
                android.graphics.Color.colorToHSV(ambientColor, hsv);
                float h2 = (hsv[0] + 20f) % 360f;
                currentAuraSecondary = android.graphics.Color.HSVToColor(new float[]{h2, Math.min(1f, hsv[1] * 0.95f), Math.min(1f, hsv[2] * 1.05f)});
            }
            liquidAuraDrawable = new LiquidAuraDrawable(ambientColor, currentAuraSecondary, currentAuraFocalX);
            ambientBackground.setBackground(liquidAuraDrawable);
            ambientBackground.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            backgroundStage.addView(ambientBackground,new FrameLayout.LayoutParams(-1,-1));
        }

        treatmentOverlayLayer=new View(this);
        treatmentOverlayLayer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        backgroundStage.addView(treatmentOverlayLayer,new FrameLayout.LayoutParams(-1,-1));

        syncTreatmentLayers();
    }
    private void transitionWallpaperPhoto(final String path) {
        if(pendingWallpaperImage!=null) {
            if(path.equals(pendingWallpaperImage.getContentDescription()))return;
            pendingWallpaperImage.animate().cancel();
            if(pendingWallpaperImage==wallpaperImageView) {
                pendingWallpaperImage.setAlpha(1f);syncTreatmentLayers();
                if(outgoingWallpaperImage!=null)backgroundStage.removeView(outgoingWallpaperImage);
            } else backgroundStage.removeView(pendingWallpaperImage);
            pendingWallpaperImage=null;outgoingWallpaperImage=null;
        }
        if(path.equals(displayedWallpaperPath)){syncTreatmentLayers();return;}
        final long generation=++wallpaperLoadGeneration;
        final FrameLayout stage=backgroundStage;
        final ImageView previous=wallpaperImageView;
        final String colorKey=paletteKey();
        ImageView incoming=new ImageView(this){
            @Override public void setImageBitmap(android.graphics.Bitmap bitmap){
                if(bitmap==null || destroyed || generation!=wallpaperLoadGeneration || stage!=backgroundStage)return;
                super.setImageBitmap(bitmap);
                wallpaperImageView=this;displayedWallpaperPath=path;
                outgoingWallpaperImage=previous;
                syncTreatmentLayers();
                float targetAlpha=getAlpha();setAlpha(0f);
                android.view.ViewPropertyAnimator vpa=animate().alpha(targetAlpha).setDuration(650).setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
                if(liveGlassTransition()) {
                    vpa.setUpdateListener(anim->{
                        long now=android.os.SystemClock.uptimeMillis();
                        if(now-lastAmbientLiveUpdate>=60) {
                            lastAmbientLiveUpdate=now;
                            int dim=store.flag("contrast")?Math.max(55,store.number("dimming",0)):store.number("dimming",0);
                            updateFrostedFromPhoto(bitmap,Math.round(dim*2.55f),colorKey+":live="+now);
                        }
                    });
                }
                vpa.withEndAction(()->{
                            if(generation!=wallpaperLoadGeneration || stage!=backgroundStage)return;
                            stage.removeView(previous);pendingWallpaperImage=null;outgoingWallpaperImage=null;
                            int dim=store.flag("contrast")?Math.max(55,store.number("dimming",0)):store.number("dimming",0);
                            extractWallpaperColors(bitmap,colorKey);
                            updateFrostedFromPhoto(bitmap,Math.round(dim*2.55f),colorKey+":dim="+dim);
                            updateBlurredWallpaper(bitmap,path);
                            syncTreatmentLayers();
                        }).start();
            }
        };
        incoming.setScaleType(ImageView.ScaleType.CENTER_CROP);
        incoming.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        incoming.setContentDescription(path);
        incoming.setAlpha(0f);pendingWallpaperImage=incoming;
        stage.addView(incoming,stage.indexOfChild(previous)+1,new FrameLayout.LayoutParams(-1,-1));
        int[] wpSizeTrans=targetWallpaperSize(); images.show(incoming,path,wpSizeTrans[0],wpSizeTrans[1]);
    }
    private static final String[][] TREATMENT_STYLE_CATALOG = {
            {"§OPTICAL & DEPTH", "", ""},
            {"none",         "None",            "Pure wallpaper without treatment (Default)"},
            {"dim",          "Classic Dim",     "Uniform dark veil behind text and tiles"},
            {"blur",         "Frosted Silk",    "Full optical blur, preserves wallpaper color"},
            {"depth_split",  "Depth Split",     "Sharp upper artwork, silky blurred app stage"},
            {"vignette",     "Cinema Vignette", "Clear center, soft perimeter & dock shadow"},
            {"scrim",        "Horizon Scrim",   "Open upper sky, grounded dark stage below"},
            {"studio",       "Studio Glass",    "Hybrid soft optical blur & cinema vignette"},
            {"§LIGHTING & STAGE", "", ""},
            {"letterbox",    "Letterbox Cinema","Untouched center, feathered top & bottom bars"},
            {"spotlight",    "Spotlight Focus", "Dramatic museum key-light with OLED edges"},
            {"ambient_wash", "Ambient Wash",    "Harmonic wallpaper-extracted color atmosphere"},
            {"aurora_veil",  "Aurora Veil",     "Soft dual-tone chromatic haze over stage"},
            {"radial_halo",  "Gallery Halo",    "Soft perimeter blur frame, razor-sharp center"},
            {"§FILM & COLOR GRADES", "", ""},
            {"noir",          "Monochrome Noir",      "High-contrast silver black-and-white cinema"},
            {"editorial",     "Muted Editorial",      "Calm matte film desaturation & soft contrast"},
            {"midnight",      "Midnight Indigo",      "Moonlit deep-slate blue-black evening grade"},
            {"amber",         "Warm Amber",           "Golden-hour tungsten warmth & cozy shadow"},
            {"emerald",       "Forest Emerald",       "Deep botanical teal-slate cinematic grade"},
            {"duotone",       "Obsidian Duotone",     "Wallpaper-tinted monochrome & velvet contrast"},
            {"teal_orange",   "Hollywood Blockbuster","Cinema teal shadows & warm golden highlights"},
            {"kodachrome",    "Vintage Slide",        "Rich Kodachrome reds & deep velvet shadows"},
            {"polaroid",      "Instant Matte",        "Creamy lifted blacks & soft pastel warmth"},
            {"sepia",         "Archival Sepia",       "Warm silver-halide heirloom bronze monochrome"},
            {"cyber_neon",    "Neo-Tokyo Neon",       "Electric magenta-cyan night-city contrast"},
            {"bleach_bypass", "Bleach Bypass",        "Gritty silver-retained high contrast cinema"},
            {"velvia",        "Chroma Vivid",         "Hyper-lush Velvia landscape slide punch"},
            {"vintage_fade",  "Sun-Faded 70s",        "Warm retro print haze & nostalgic shadow fade"},
            {"§NEGATIVE & ARTISTIC", "", ""},
            {"negative",      "Color Negative",       "Full inverted optical negative film emulation"},
            {"mono_negative", "Silver Negative",      "Inverted black-and-white darkroom contact sheet"},
            {"cyanotype",     "Prussian Cyanotype",   "Deep blueprint indigo darkroom sun-print"},
            {"infrared",      "Aerochrome Infrared",  "Surreal crimson-cobalt false-color film"}
    };
    private String backgroundTreatment() { return store.value("background_treatment","none"); }
    private String treatmentStyleName() { return treatmentStyleName(backgroundTreatment()); }
    private String treatmentStyleName(String t) {
        for(String[] row:TREATMENT_STYLE_CATALOG) {
            if(!row[0].startsWith("§") && row[0].equals(t)) return row[1];
        }
        return "Classic Dim";
    }
    private String treatmentStyleDesc(String t) {
        for(String[] row:TREATMENT_STYLE_CATALOG) {
            if(!row[0].startsWith("§") && row[0].equals(t)) return row[2];
        }
        return "Uniform darkness behind text and tiles";
    }
    private int treatmentIntensity() { return store.number("dimming",0); }
    private synchronized android.graphics.Bitmap getFeatheredBlurBitmap(String style, android.graphics.Bitmap blurSrc) {
        if(blurSrc==null || blurSrc.isRecycled()) return null;
        String key=style+"|"+blurSrc.hashCode()+"|"+blurSrc.getWidth()+"x"+blurSrc.getHeight();
        if(cachedFeatheredBlur!=null && !cachedFeatheredBlur.isRecycled() && key.equals(cachedFeatheredBlurKey)) {
            return cachedFeatheredBlur;
        }
        try {
            int w=384, h=216;
            android.graphics.Bitmap out=android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv=new android.graphics.Canvas(out);
            android.graphics.Paint bp=new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG|android.graphics.Paint.ANTI_ALIAS_FLAG);
            cv.drawBitmap(blurSrc,null,new android.graphics.Rect(0,0,w,h),bp);
            android.graphics.Paint mp=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            mp.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN));
            if("depth_split".equals(style)) {
                mp.setShader(new LinearGradient(0,h*0.32f,0,h*0.76f,
                        new int[]{0x00000000,0x6E000000,0xFF000000},
                        new float[]{0f,0.52f,1f},Shader.TileMode.CLAMP));
            } else {
                mp.setShader(new RadialGradient(w*0.50f,h*0.44f,Math.max(w,h)*0.56f,
                        new int[]{0x00000000,0x00000000,0xA2000000,0xFF000000},
                        new float[]{0f,0.42f,0.72f,1f},Shader.TileMode.CLAMP));
            }
            cv.drawRect(0,0,w,h,mp);
            if(cachedFeatheredBlur!=null && cachedFeatheredBlur!=out) cachedFeatheredBlur.recycle();
            cachedFeatheredBlur=out;
            cachedFeatheredBlurKey=key;
            return out;
        } catch(Throwable ignored) { return null; }
    }
    private android.graphics.ColorMatrixColorFilter buildTreatmentColorFilter(String style, int intensity) {
        return TreatmentColorFilters.build(style, intensity, accent());
    }
    private Drawable buildTreatmentDrawable(String style,int intensity,int width,int height) {
        if("none".equals(style) || intensity<=0) return new ColorDrawable(Color.TRANSPARENT);
        final int alpha=Math.round(intensity*2.55f);
        final float f=Math.max(0f,Math.min(1f,intensity/100f));
        if("dim".equals(style)) {
            return new ColorDrawable(Color.argb(alpha,0,0,0));
        }
        if("blur".equals(style)) {
            int veilAlpha=Math.round(alpha*0.35f);
            return new ColorDrawable(Color.argb(veilAlpha,0,0,0));
        }
        if("depth_split".equals(style)) {
            final android.graphics.Bitmap blurSrc="photo".equals(store.value("background","app_glow"))
                    ?(blurredWallpaperBackdrop!=null?blurredWallpaperBackdrop:frostedBackdrop):frostedBackdrop;
            final android.graphics.Bitmap feathered=getFeatheredBlurBitmap("depth_split",blurSrc);
            return new Drawable() {
                private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
                private final RectF rect=new RectF();
                @Override public void draw(Canvas c) {
                    rect.set(getBounds());
                    float w=rect.width(), h=rect.height();
                    if(w<=0||h<=0) return;
                    if(feathered!=null && !feathered.isRecycled()) {
                        paint.setShader(null);
                        paint.setAlpha(Math.min(255,Math.round(alpha*1.08f)));
                        c.drawBitmap(feathered,null,rect,paint);
                        paint.setAlpha(255);
                    }
                    LinearGradient floor=new LinearGradient(0,h*0.44f,0,h,
                            new int[]{0x00000000,Color.argb(Math.round(alpha*0.24f),6,10,18),Color.argb(Math.round(alpha*0.60f),5,8,15)},
                            new float[]{0f,0.52f,1f},Shader.TileMode.CLAMP);
                    paint.setShader(floor);
                    c.drawRect(0,h*0.44f,w,h,paint);
                    paint.setShader(null);
                }
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(ColorFilter cf) {}
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            };
        }
        if("radial_halo".equals(style)) {
            final android.graphics.Bitmap blurSrc="photo".equals(store.value("background","app_glow"))
                    ?(blurredWallpaperBackdrop!=null?blurredWallpaperBackdrop:frostedBackdrop):frostedBackdrop;
            final android.graphics.Bitmap feathered=getFeatheredBlurBitmap("radial_halo",blurSrc);
            return new Drawable() {
                private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
                private final RectF rect=new RectF();
                @Override public void draw(Canvas c) {
                    rect.set(getBounds());
                    float w=rect.width(), h=rect.height();
                    if(w<=0||h<=0) return;
                    if(feathered!=null && !feathered.isRecycled()) {
                        paint.setShader(null);
                        paint.setAlpha(Math.min(255,Math.round(alpha*1.08f)));
                        c.drawBitmap(feathered,null,rect,paint);
                        paint.setAlpha(255);
                    }
                    float cx=w*0.50f, cy=h*0.44f, radius=Math.max(w,h)*0.68f;
                    RadialGradient rim=new RadialGradient(cx,cy,radius,
                            new int[]{0x00000000,0x00000000,Color.argb(Math.round(alpha*0.32f),0,0,0),Color.argb(Math.round(alpha*0.64f),0,0,0)},
                            new float[]{0f,0.48f,0.78f,1f},Shader.TileMode.CLAMP);
                    paint.setShader(rim);
                    c.drawRect(rect,paint);
                    paint.setShader(null);
                }
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(ColorFilter cf) {}
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            };
        }
        if("vignette".equals(style)) {
            return new Drawable() {
                private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF rect=new RectF();
                @Override public void draw(Canvas c) {
                    rect.set(getBounds());
                    float w=rect.width(), h=rect.height();
                    if(w<=0||h<=0) return;
                    float cx=w*0.48f, cy=h*0.42f;
                    float radius=Math.max(w,h)*0.72f;
                    RadialGradient radial=new RadialGradient(cx,cy,radius,
                            new int[]{0x00000000, 0x00000000, Color.argb(Math.round(alpha*0.45f),0,0,0), Color.argb(alpha,0,0,0)},
                            new float[]{0f, 0.45f, 0.72f, 1f}, Shader.TileMode.CLAMP);
                    paint.setShader(radial);
                    c.drawRect(rect,paint);
                    LinearGradient shelf=new LinearGradient(0,h*0.62f,0,h,
                            0x00000000, Color.argb(Math.round(alpha*0.80f),0,0,0), Shader.TileMode.CLAMP);
                    paint.setShader(shelf);
                    c.drawRect(0,h*0.62f,w,h,paint);
                }
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(ColorFilter cf) {}
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            };
        }
        if("scrim".equals(style)) {
            return new Drawable() {
                private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF rect=new RectF();
                @Override public void draw(Canvas c) {
                    rect.set(getBounds());
                    float w=rect.width(), h=rect.height();
                    if(w<=0||h<=0) return;
                    LinearGradient grad=new LinearGradient(0,0,0,h,
                            new int[]{0x00000000, 0x00000000, Color.argb(Math.round(alpha*0.28f),0,0,0), Color.argb(Math.round(alpha*0.75f),0,0,0), Color.argb(alpha,0,0,0)},
                            new float[]{0f, 0.32f, 0.50f, 0.76f, 1f}, Shader.TileMode.CLAMP);
                    paint.setShader(grad);
                    c.drawRect(rect,paint);
                }
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(ColorFilter cf) {}
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            };
        }
        if("studio".equals(style)) {
            return new Drawable() {
                private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF rect=new RectF();
                @Override public void draw(Canvas c) {
                    rect.set(getBounds());
                    float w=rect.width(), h=rect.height();
                    if(w<=0||h<=0) return;
                    float cx=w*0.48f, cy=h*0.42f;
                    float radius=Math.max(w,h)*0.70f;
                    RadialGradient radial=new RadialGradient(cx,cy,radius,
                            new int[]{0x00000000, 0x00000000, Color.argb(Math.round(alpha*0.35f),0,0,0), Color.argb(Math.round(alpha*0.85f),0,0,0)},
                            new float[]{0f, 0.40f, 0.70f, 1f}, Shader.TileMode.CLAMP);
                    paint.setShader(radial);
                    c.drawRect(rect,paint);
                    LinearGradient shelf=new LinearGradient(0,h*0.65f,0,h,
                            0x00000000, Color.argb(Math.round(alpha*0.65f),0,0,0), Shader.TileMode.CLAMP);
                    paint.setShader(shelf);
                    c.drawRect(0,h*0.65f,w,h,paint);
                }
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(ColorFilter cf) {}
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            };
        }
        if("letterbox".equals(style)) {
            return new Drawable() {
                private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF rect=new RectF();
                @Override public void draw(Canvas c) {
                    rect.set(getBounds());
                    float w=rect.width(), h=rect.height();
                    if(w<=0||h<=0) return;
                    LinearGradient grad=new LinearGradient(0,0,0,h,
                            new int[]{
                                    Color.argb(Math.round(alpha*0.82f),4,6,11),
                                    Color.argb(Math.round(alpha*0.26f),4,6,11),
                                    0x00000000,
                                    0x00000000,
                                    Color.argb(Math.round(alpha*0.36f),4,6,11),
                                    Color.argb(Math.round(alpha*0.92f),4,6,11)
                            },
                            new float[]{0f,0.16f,0.30f,0.62f,0.78f,1f},Shader.TileMode.CLAMP);
                    paint.setShader(grad);
                    c.drawRect(rect,paint);
                }
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(ColorFilter cf) {}
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            };
        }
        if("spotlight".equals(style)) {
            return new Drawable() {
                private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF rect=new RectF();
                @Override public void draw(Canvas c) {
                    rect.set(getBounds());
                    float w=rect.width(), h=rect.height();
                    if(w<=0||h<=0) return;
                    float cx=w*0.48f, cy=h*0.38f;
                    float radius=Math.max(w,h)*0.60f;
                    int keyWarm=Color.argb(Math.round(24*f),255,244,224);
                    int midDark=Color.argb(Math.min(242,Math.round(alpha*0.62f)),2,4,8);
                    int edgeDark=Color.argb(Math.min(246,Math.round(alpha*1.12f)),2,3,6);
                    RadialGradient radial=new RadialGradient(cx,cy,radius,
                            new int[]{keyWarm,0x00000000,midDark,edgeDark},
                            new float[]{0f,0.34f,0.68f,1f},Shader.TileMode.CLAMP);
                    paint.setShader(radial);
                    c.drawRect(rect,paint);
                    LinearGradient shelf=new LinearGradient(0,h*0.60f,0,h,
                            0x00000000,Color.argb(Math.min(240,Math.round(alpha*0.86f)),2,3,6),Shader.TileMode.CLAMP);
                    paint.setShader(shelf);
                    c.drawRect(0,h*0.60f,w,h,paint);
                }
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(ColorFilter cf) {}
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            };
        }
        if("ambient_wash".equals(style)) {
            final int acc=accent();
            final int wr=((acc>>16)&0xFF), wg=((acc>>8)&0xFF), wb=(acc&0xFF);
            final int dr=Math.round(wr*0.26f+8f), dg=Math.round(wg*0.26f+10f), db=Math.round(wb*0.26f+18f);
            return new Drawable() {
                private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF rect=new RectF();
                @Override public void draw(Canvas c) {
                    rect.set(getBounds());
                    float w=rect.width(), h=rect.height();
                    if(w<=0||h<=0) return;
                    LinearGradient wash=new LinearGradient(0,0,w*0.25f,h,
                            new int[]{
                                    Color.argb(Math.round(alpha*0.42f),dr,dg,db),
                                    Color.argb(Math.round(alpha*0.56f),dr,dg,db),
                                    Color.argb(Math.round(alpha*0.84f),Math.max(4,dr/2),Math.max(5,dg/2),Math.max(8,db/2))
                            },
                            new float[]{0f,0.55f,1f},Shader.TileMode.CLAMP);
                    paint.setShader(wash);
                    c.drawRect(rect,paint);
                }
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(ColorFilter cf) {}
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            };
        }
        if("aurora_veil".equals(style)) {
            final int acc1=accent();
            final float[] hsv=new float[3];
            Color.colorToHSV(acc1,hsv);
            hsv[0]=(hsv[0]+52f)%360f;
            hsv[1]=Math.min(0.88f,Math.max(0.35f,hsv[1]));
            hsv[2]=Math.min(0.75f,Math.max(0.35f,hsv[2]));
            final int acc2=Color.HSVToColor(hsv);
            return new Drawable() {
                private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF rect=new RectF();
                @Override public void draw(Canvas c) {
                    rect.set(getBounds());
                    float w=rect.width(), h=rect.height();
                    if(w<=0||h<=0) return;
                    RadialGradient g1=new RadialGradient(w*0.18f,h*0.16f,Math.max(w,h)*0.64f,
                            Color.argb(Math.round(alpha*0.38f),(acc1>>16)&0xFF,(acc1>>8)&0xFF,acc1&0xFF),
                            0x00000000,Shader.TileMode.CLAMP);
                    paint.setShader(g1);
                    c.drawRect(rect,paint);
                    RadialGradient g2=new RadialGradient(w*0.86f,h*0.24f,Math.max(w,h)*0.58f,
                            Color.argb(Math.round(alpha*0.34f),(acc2>>16)&0xFF,(acc2>>8)&0xFF,acc2&0xFF),
                            0x00000000,Shader.TileMode.CLAMP);
                    paint.setShader(g2);
                    c.drawRect(rect,paint);
                    LinearGradient stage=new LinearGradient(0,h*0.48f,0,h,
                            new int[]{0x00000000,Color.argb(Math.round(alpha*0.74f),6,10,20)},
                            new float[]{0f,1f},Shader.TileMode.CLAMP);
                    paint.setShader(stage);
                    c.drawRect(0,h*0.48f,w,h,paint);
                }
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(ColorFilter cf) {}
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            };
        }
        if("noir".equals(style) || "editorial".equals(style) || "midnight".equals(style)
                || "amber".equals(style) || "emerald".equals(style) || "duotone".equals(style)
                || "teal_orange".equals(style) || "kodachrome".equals(style) || "polaroid".equals(style)
                || "sepia".equals(style) || "cyber_neon".equals(style) || "bleach_bypass".equals(style)
                || "velvia".equals(style) || "vintage_fade".equals(style) || "negative".equals(style)
                || "mono_negative".equals(style) || "cyanotype".equals(style) || "infrared".equals(style)) {
            final boolean isNeg="negative".equals(style)||"mono_negative".equals(style);
            final int tintR="midnight".equals(style)||"cyanotype".equals(style)?4
                    :"amber".equals(style)||"sepia".equals(style)||"vintage_fade".equals(style)?24
                    :"emerald".equals(style)||"teal_orange".equals(style)?4
                    :"cyber_neon".equals(style)||"infrared".equals(style)?22:6;
            final int tintG="midnight".equals(style)?14
                    :"cyanotype".equals(style)?18
                    :"amber".equals(style)||"sepia".equals(style)||"vintage_fade".equals(style)?12
                    :"emerald".equals(style)||"teal_orange".equals(style)?20
                    :"cyber_neon".equals(style)||"infrared".equals(style)?6:7;
            final int tintB="midnight".equals(style)?34
                    :"cyanotype".equals(style)?44
                    :"amber".equals(style)||"sepia".equals(style)?4
                    :"emerald".equals(style)?16
                    :"teal_orange".equals(style)?26
                    :"cyber_neon".equals(style)?34:10;
            final float rimScale=isNeg?0.58f:"editorial".equals(style)||"polaroid".equals(style)?0.40f
                    :"amber".equals(style)||"kodachrome".equals(style)?0.50f
                    :"midnight".equals(style)||"cyanotype".equals(style)||"cyber_neon".equals(style)?0.56f:0.46f;
            final float shelfScale=isNeg?0.68f:0.46f;
            final int topScrimA=isNeg?Math.round(alpha*0.42f):0;
            return new Drawable() {
                private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF rect=new RectF();
                @Override public void draw(Canvas c) {
                    rect.set(getBounds());
                    float w=rect.width(), h=rect.height();
                    if(w<=0||h<=0) return;
                    if(topScrimA>0) {
                        LinearGradient topG=new LinearGradient(0,0,0,h*0.30f,
                                Color.argb(topScrimA,4,6,12),0x00000000,Shader.TileMode.CLAMP);
                        paint.setShader(topG);
                        c.drawRect(0,0,w,h*0.30f,paint);
                    }
                    RadialGradient rim=new RadialGradient(w*0.50f,h*0.42f,Math.max(w,h)*0.74f,
                            new int[]{0x00000000,Color.argb(Math.round(alpha*rimScale*0.45f),tintR,tintG,tintB),Color.argb(Math.round(alpha*rimScale),tintR,tintG,tintB)},
                            new float[]{0f,0.58f,1f},Shader.TileMode.CLAMP);
                    paint.setShader(rim);
                    c.drawRect(rect,paint);
                    LinearGradient shelf=new LinearGradient(0,h*0.62f,0,h,
                            0x00000000,Color.argb(Math.round(alpha*shelfScale),tintR,tintG,tintB),Shader.TileMode.CLAMP);
                    paint.setShader(shelf);
                    c.drawRect(0,h*0.62f,w,h,paint);
                }
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(ColorFilter cf) {}
                @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            };
        }
        return new ColorDrawable(Color.argb(alpha,0,0,0));
    }
    private void syncTreatmentLayers() {
        if(treatmentOverlayLayer==null) return;
        String style=overrideTreatmentStyle!=null?overrideTreatmentStyle:backgroundTreatment();
        int intensity=overrideTreatmentIntensity>=0?overrideTreatmentIntensity:treatmentIntensity();
        if(store.flag("contrast")) intensity=Math.max(55,intensity);

        android.graphics.ColorMatrixColorFilter cf="none".equals(style)?null:buildTreatmentColorFilter(style,intensity);
        if(wallpaperImageView!=null) wallpaperImageView.setColorFilter(cf);
        if(treatmentBlurLayer!=null) treatmentBlurLayer.setColorFilter(cf);

        if("none".equals(style)) {
            if(treatmentBlurLayer!=null) treatmentBlurLayer.setVisibility(View.GONE);
            if(wallpaperImageView!=null) wallpaperImageView.setAlpha(1f);
            treatmentOverlayLayer.setVisibility(View.GONE);
            rebuildTreatedDockBackdrops(false);
            if(dockBar!=null) dockBar.invalidate();
            if(recentSection!=null) recentSection.invalidate();
            return;
        }

        boolean needsBlur="blur".equals(style)||"studio".equals(style);
        if(treatmentBlurLayer!=null) {
            android.graphics.Bitmap blurBmp="photo".equals(store.value("background","app_glow"))?blurredWallpaperBackdrop:frostedBackdrop;
            if(blurBmp!=null) treatmentBlurLayer.setImageBitmap(blurBmp);
            if(needsBlur && intensity>0 && blurBmp!=null) {
                treatmentBlurLayer.setVisibility(View.VISIBLE);
                if(wallpaperImageView!=null) {
                    treatmentBlurLayer.setAlpha(1f);
                    float sharpAlpha="studio".equals(style)?Math.max(0f,1f-(intensity*0.75f/100f)):Math.max(0f,1f-(intensity/100f));
                    wallpaperImageView.setAlpha(sharpAlpha);
                } else {
                    float blurAlpha="studio".equals(style)?(intensity*0.75f/100f):(intensity/100f);
                    treatmentBlurLayer.setAlpha(Math.min(1f,Math.max(0f,blurAlpha)));
                }
            } else {
                treatmentBlurLayer.setVisibility(View.GONE);
                if(wallpaperImageView!=null) wallpaperImageView.setAlpha(1f);
            }
        } else if(wallpaperImageView!=null) {
            wallpaperImageView.setAlpha(1f);
        }
        if(intensity>0) {
            treatmentOverlayLayer.setVisibility(View.VISIBLE);
            treatmentOverlayLayer.setBackground(buildTreatmentDrawable(style,intensity,screenWidth,screenHeight));
        } else {
            treatmentOverlayLayer.setVisibility(View.GONE);
        }
        rebuildTreatedDockBackdrops(false);
        if(dockBar!=null) dockBar.invalidate();
        if(recentSection!=null) recentSection.invalidate();
    }
    private boolean backgroundGlow(){return "app_glow".equals(store.value("background","app_glow"));}
    private void updateAmbientInPlace(){
        if(liquidAuraDrawable!=null){
            liquidAuraDrawable.update(ambientColor,currentAuraSecondary,currentAuraFocalX);
        }
    }
    private void updateAmbient(String pkg){ updateAmbient(pkg, null); }
    private void updateAmbient(String pkg, View focusedView){
        if(!backgroundGlow() || (liquidAuraDrawable==null && ambientTexture==null)) return;
        int color=extractAppColor(pkg)|0xFF000000;
        float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(color, hsv);
        float sat = Math.max(0.65f, hsv[1]);
        float val = Math.max(0.70f, hsv[2]);
        float h2 = (hsv[0] + 20f) % 360f;
        int targetSecondary = android.graphics.Color.HSVToColor(new float[]{h2, Math.min(1.0f, sat * 0.95f), Math.min(1.0f, val * 1.05f)});
        float targetX = currentAuraFocalX;
        View targetV = focusedView != null ? focusedView : focusedFavorite;
        if(targetV != null && screenWidth > 0) {
            int[] loc = new int[2];
            targetV.getLocationOnScreen(loc);
            float cx = loc[0] + targetV.getWidth() / 2f;
            targetX = Math.max(0.12f, Math.min(0.88f, cx / (float)screenWidth));
        }
        if(ambientAnimator!=null) ambientAnimator.cancel();
        if(color==ambientColor && targetSecondary==currentAuraSecondary && Math.abs(targetX - currentAuraFocalX) < 0.01f) return;
        final float startX = currentAuraFocalX;
        final float endX = targetX;
        final int startP = ambientColor;
        final int endP = color;
        final int startS = currentAuraSecondary;
        final int endS = targetSecondary;
        final android.animation.ArgbEvaluator evaluator = new android.animation.ArgbEvaluator();

        final boolean isWallpaperTheme = "wallpaper".equals(store.value("theme","wallpaper"));
        final boolean liveGlass = liveGlassTransition();
        ambientAnimator=android.animation.ValueAnimator.ofFloat(0f, 1f);
        ambientAnimator.setDuration(focusDuration(360));
        ambientAnimator.setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f));
        ambientAnimator.addUpdateListener(a->{
            float f = a.getAnimatedFraction();
            ambientColor=(Integer)evaluator.evaluate(f, startP, endP);
            currentAuraSecondary=(Integer)evaluator.evaluate(f, startS, endS);
            currentAuraFocalX=startX + (endX - startX) * f;
            if(liquidAuraDrawable != null) {
                liquidAuraDrawable.update(ambientColor, currentAuraSecondary, currentAuraFocalX);
            }
            if(ambientTexture != null) {
                ambientTexture.setTint(ambientColor);
            }
            if(isBladeActive) {
                updateStageAmbientColors(false);
            }
            if(isWallpaperTheme) {
                wallpaperSeed=ambientColor;
                if(dockBar!=null) dockBar.invalidate();
                if(isBladeActive && activeBladeBox!=null) activeBladeBox.invalidate();
            }
            if(liveGlass) {
                long now=android.os.SystemClock.uptimeMillis();
                if(now-lastAmbientLiveUpdate>=45) {
                    lastAmbientLiveUpdate=now;
                    refreshAmbientBackdropLive();
                }
            }
        });
        ambientAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator animation) {
                cancelled = true;
            }
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if(!cancelled && !liveGlass) {
                    refreshAmbientBackdropLive();
                }
                if(!cancelled && isWallpaperTheme && isBladeActive) {
                    if(activeBladeAdapter!=null) activeBladeAdapter.notifyDataSetChanged();
                    if(activeBladeList!=null) activeBladeList.invalidateViews();
                }
            }
        });
        ambientAnimator.start();
        if("wallpaper".equals(store.value("theme","wallpaper"))) {
            wallpaperSeed=color;
            if(dockBar!=null) dockBar.invalidate();
            if(activeBladeBox!=null) activeBladeBox.invalidate();
        }
    }
    private boolean topControlsVisible(){return !store.flag("show_dock",true);}
    private boolean showHomeIconsRow(){return store.flag("show_home_icons",true);}
    private void syncHomeBottomAnchor() {
        if (destroyed || drawer || homePage == null || homeTopSpacer == null || screenHeight <= 0) return;
        int headerH = (header != null && header.getLayoutParams() != null && header.getLayoutParams().height > 0)
                ? header.getLayoutParams().height
                : (header != null && header.getHeight() > 0 ? header.getHeight() : px(330));
        boolean hasRow1 = showHomeIconsRow() && homeIconsFirstRowHeight > 0;
        boolean hasRow2 = recentSection != null && recentSection.getParent() == homePage && recentSection.getVisibility() == View.VISIBLE;
        boolean hasRow3 = dockBar != null && dockBar.getParent() == homePage && dockBar.getVisibility() == View.VISIBLE;

        int firstRowH;
        int safeBottom;
        if (hasRow1) {
            firstRowH = homeIconsFirstRowHeight;
            safeBottom = px(28);
        } else if (hasRow2) {
            int mh = recentSection.getHeight();
            if (mh <= 0) {
                recentSection.measure(
                        View.MeasureSpec.makeMeasureSpec(Math.max(1, innerWidth()), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                mh = recentSection.getMeasuredHeight();
            }
            firstRowH = mh > 0 ? mh : px(252);
            safeBottom = px(34);
        } else if (hasRow3) {
            firstRowH = px(132);
            safeBottom = px(44);
        } else {
            firstRowH = 0;
            safeBottom = px(32);
        }

        if (hasRow2 && recentSection.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams rlp = (LinearLayout.LayoutParams) recentSection.getLayoutParams();
            int wantTop = hasRow1 ? px(20) : 0;
            int wantBot = px(88);
            if (rlp.topMargin != wantTop || rlp.bottomMargin != wantBot) {
                rlp.topMargin = wantTop;
                rlp.bottomMargin = wantBot;
                recentSection.setLayoutParams(rlp);
            }
        }
        if (hasRow3 && dockBar.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams dlp = (LinearLayout.LayoutParams) dockBar.getLayoutParams();
            int wantTop = (hasRow1 || hasRow2) ? px(20) : 0;
            int wantBot = px(44);
            if (dlp.topMargin != wantTop || dlp.bottomMargin != wantBot) {
                dlp.topMargin = wantTop;
                dlp.bottomMargin = wantBot;
                dockBar.setLayoutParams(dlp);
            }
        }

        int desiredTop = firstRowH > 0
                ? Math.max(headerH + px(24), screenHeight - safeBottom - firstRowH)
                : (headerH + px(24));
        int spacerH = Math.max(px(16), desiredTop - headerH);
        ViewGroup.LayoutParams sp = homeTopSpacer.getLayoutParams();
        if (sp != null && Math.abs(sp.height - spacerH) > 1) {
            sp.height = spacerH;
            homeTopSpacer.setLayoutParams(sp);
        }
    }
    private void renderHome() {
        homeScroll=scroll();content.addView(homeScroll,new FrameLayout.LayoutParams(-1,-1));
        homePage=new LinearLayout(this);homePage.setOrientation(LinearLayout.VERTICAL);
        homePage.setPadding(px(96),px(36),px(96),px(24));homePage.setClipChildren(false);homePage.setClipToPadding(false);
        homeScroll.addView(homePage,new ScrollView.LayoutParams(-1,-2));
        header=new FrameLayout(this);
        LinearLayout.LayoutParams headerParams=new LinearLayout.LayoutParams(screenWidth,px(330));headerParams.topMargin=-px(36);headerParams.leftMargin=-px(96);headerParams.rightMargin=-px(96);
        homePage.addView(header,headerParams);
        updateHeader();
        homeTopSpacer=new View(this);
        homeTopSpacer.setClickable(false);homeTopSpacer.setFocusable(false);
        homeTopSpacer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        homePage.addView(homeTopSpacer,new LinearLayout.LayoutParams(-1,px(184)));
        homeIconsFirstRowHeight=0;
        boolean showRow1=showHomeIconsRow();
        if(showRow1) {
            FrameLayout heading=new FrameLayout(this);
            TextView title=text("Home",38,foreground()); title.setTypeface(medium);
            heading.addView(title,at(0,0,px(500),px(52)));
            boolean isGrid=isHomeGrid();
            String moveHintText=isGrid?"◀ ▶ ▲ ▼  Move · OK to place · Back to cancel":"◀ ▶  Move · OK to place · Back to cancel";
            TextView hint=text(!moving.isEmpty()?moveHintText:"",21,!moving.isEmpty()?accent():muted());
            hint.setTypeface(medium);
            hint.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
            homeMoveHintView=hint;
            heading.addView(hint,at(px(480),px(5),innerWidth()-px(480),px(44)));
            int headingH=px(54);
            LinearLayout.LayoutParams headingParams=new LinearLayout.LayoutParams(-1,headingH);
            homePage.addView(heading,headingParams);
            List<String> favorite=favorites();
            if(!isGrid) {
                HorizontalScrollView appsScroll=new HorizontalScrollView(this) {
                    @Override public void playSoundEffect(int soundConstant) {
                        if(muteSystem()) return;
                        super.playSoundEffect(soundConstant);
                    }
                    @Override protected void onScrollChanged(int l,int t,int oldl,int oldt) {
                        super.onScrollChanged(l,t,oldl,oldt);
                        if(l!=oldl && glassRefractionEnabled()) refreshIconGlassSurfaces();
                    }
                };
                appsScroll.setSoundEffectsEnabled(!muteSystem());
                appsScroll.setHorizontalScrollBarEnabled(false);
                appsScroll.setClipChildren(false);appsScroll.setClipToPadding(false);appsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
                int rowTopPad=Math.max(px(82),px(glowRadiusSetting(false)+34));
                int rowBotPad=Math.max(px(44),px(glowRadiusSetting(false)-6));
                int baseIconSize=px(columns(false)==4?176:columns(false)==8?112:144);
                float sizeScale=iconSizeScale(false);
                int iconSize=Math.round(baseIconSize*sizeScale);
                int tileW=iconTileWidth(iconSize,false);
                int tileH=iconTileHeight(iconSize,false);
                int iconSpacing="landscape".equals(iconShapeKey(false))?px(38):px(52);
                homeRowIconSpacing=iconSpacing;
                LinearLayout appsRow=new LinearLayout(this);appsRow.setClipChildren(false);appsRow.setClipToPadding(false);
                appsRow.setPadding(px(88),rowTopPad,px(88),rowBotPad);
                homeAppsScroll=appsScroll;
                homeAppsRow=appsRow;
                List<View> navigationRow=new ArrayList<>();appRows.add(navigationRow);
                for(int i=0;i<favorite.size();i++) {
                    View tile=appTile(favorite.get(i),tileW,tileH,false);
                    LinearLayout.LayoutParams tileParams=new LinearLayout.LayoutParams(tileW,tileH+px(58));
                    if(i+1<favorite.size())tileParams.rightMargin=iconSpacing;
                    appsRow.addView(tile,tileParams);appViews.add(tile);navigationRow.add(tile);
                }
                homeSpringStage=new SpringStage(appsRow,true,false);
                appsScroll.addView(homeSpringStage.host);
                int gapAfterHeading=px(18);
                LinearLayout.LayoutParams appsParams=new LinearLayout.LayoutParams(screenWidth,-2);
                appsParams.leftMargin=-px(96);appsParams.rightMargin=-px(96);
                appsParams.topMargin=gapAfterHeading-rowTopPad;appsParams.bottomMargin=px(88)-rowBotPad;
                homePage.addView(appsScroll,appsParams);
                homeIconsFirstRowHeight=favorite.isEmpty()?(headingH+px(190)):(headingH+gapAfterHeading+tileH+px(58));
            } else {
                int count=columns(false);
                int width=innerWidth();
                int baseIconSize=px(count==4?168:count==8?104:136);
                float sizeScale=iconSizeScale(false);
                int iconSize=Math.round(baseIconSize*sizeScale);
                int tileW=iconTileWidth(iconSize,false);
                int tileH=iconTileHeight(iconSize,false);
                int minGap=px(16);
                int maxTileW=count>1?Math.max(px(72),(width-(count-1)*minGap)/count):width;
                if(tileW>maxTileW) {
                    float f=maxTileW/(float)tileW;
                    tileW=maxTileW;
                    tileH=Math.max(px(48),Math.round(tileH*f));
                }
                int totalTilesWidth=count*tileW;
                int gap=count>1?Math.max(minGap,(width-totalTilesWidth)/(count-1)):px(32);
                LinearLayout gridBox=new LinearLayout(this);
                gridBox.setOrientation(LinearLayout.VERTICAL);
                gridBox.setClipChildren(false);gridBox.setClipToPadding(false);
                int gridTopPad=Math.max(px(48),px(glowRadiusSetting(false)+20));
                int gridBotPad=Math.max(px(24),px(glowRadiusSetting(false)));
                gridBox.setPadding(0,gridTopPad,0,gridBotPad);
                LinearLayout currentRow=null;
                List<View> currentNav=null;
                for(int i=0;i<favorite.size();i++) {
                    if(i%count==0) {
                        currentRow=new LinearLayout(this);
                        currentRow.setOrientation(LinearLayout.HORIZONTAL);
                        currentRow.setClipChildren(false);currentRow.setClipToPadding(false);
                        LinearLayout.LayoutParams rlp=new LinearLayout.LayoutParams(-1,tileH+px(58));
                        if(i>0) rlp.topMargin=px(64);
                        gridBox.addView(currentRow,rlp);
                        currentNav=new ArrayList<>();
                        appRows.add(currentNav);
                    }
                    View tile=appTile(favorite.get(i),tileW,tileH,false);
                    LinearLayout.LayoutParams tileParams=new LinearLayout.LayoutParams(tileW,tileH+px(58));
                    if(i%count!=count-1) tileParams.rightMargin=gap;
                    currentRow.addView(tile,tileParams);
                    appViews.add(tile);
                    currentNav.add(tile);
                }
                homeSpringStage=new SpringStage(gridBox,true,false);
                int gapAfterHeading=px(16);
                LinearLayout.LayoutParams gridParams=new LinearLayout.LayoutParams(-1,-2);
                gridParams.topMargin=gapAfterHeading-gridTopPad;
                gridParams.bottomMargin=px(88)-gridBotPad;
                homePage.addView(homeSpringStage.host,gridParams);
                homeIconsFirstRowHeight=favorite.isEmpty()?(headingH+px(190)):(headingH+gapAfterHeading+tileH+px(58));
            }
            if (favorite.isEmpty()) {
                TextView empty=text("Your home, your choices.\nOpen All Apps and hold OK to add an app to Home.",28,muted());
                empty.setGravity(Gravity.CENTER);homePage.addView(empty,new LinearLayout.LayoutParams(-1,px(190)));
            }
        }
        contentRail=new LinearLayout(this); contentRail.setOrientation(LinearLayout.VERTICAL);
        contentRail.setClipChildren(false);contentRail.setClipToPadding(false);
        LinearLayout.LayoutParams railParams=new LinearLayout.LayoutParams(screenWidth,-2);
        railParams.leftMargin=-px(96);railParams.rightMargin=-px(96);railParams.topMargin=0;
        homePage.addView(contentRail,railParams);
        syncHomeBottomAnchor();
        root.post(()->{ updateRecommendationRows(); syncHomeBottomAnchor(); });
    }
    private String greetingText() {
        int h=java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        return h>=5&&h<12?"GOOD MORNING":h>=12&&h<17?"GOOD AFTERNOON":h>=17&&h<22?"GOOD EVENING":"GOOD NIGHT";
    }
    private View buildTopPillBar() {
        topPillViews.clear();
        LinearLayout bar=new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false);bar.setClipToPadding(false);
        addTopPill(bar,"pill.inputs","Inputs",LineIcon.HDMI,this::quickInputsMenu);
        addTopPill(bar,"pill.wifi","Wi-Fi",LineIcon.WIFI,()->openSystemIntent(Settings.ACTION_WIFI_SETTINGS,Settings.ACTION_WIRELESS_SETTINGS));
        addTopPill(bar,"pill.apps",drawer?"Home":"All Apps",drawer?LineIcon.HOME:LineIcon.SPARKLES,()->{ switchLauncherPage(!drawer); });
        addTopPill(bar,"pill.settings","Settings",LineIcon.SETTINGS,this::settingsMenu);
        return bar;
    }
    private void addTopPill(LinearLayout parent,String key,String label,int[] iconOps,Runnable action) {
        LinearLayout pill=new LinearLayout(this);
        pill.setSoundEffectsEnabled(!muteSystem());
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setId(View.generateViewId());
        pill.setFocusable(true);pill.setClickable(true);pill.setFocusableInTouchMode(true);
        pill.setPadding(px(18),px(10),px(20),px(10));
        pill.setBackground(glassControlDrawable(pill,false,-1f,accent(),true,false));
        ImageView icon=new ImageView(this);
        icon.setImageDrawable(new LineIcon(iconOps,0xEAFFFFFF));
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(px(20),px(20));
        ip.rightMargin=px(10);
        pill.addView(icon,ip);
        TextView tv=text(label,26,0xF2FFFFFF);
        tv.setTypeface(medium);
        tv.setSingleLine(true);
        pill.addView(tv);
        pill.setOnFocusChangeListener((v,has)->{
            pill.setBackground(glassControlDrawable(pill,has,-1f,accent(),true,false));
            icon.setImageDrawable(new LineIcon(iconOps,has?accent():0xEAFFFFFF));
            tv.setTextColor(has?foreground():0xEAFFFFFF);
            pill.animate().scaleX(has&&!instantFocus()?1.06f:1f).scaleY(has&&!instantFocus()?1.06f:1f).translationZ(has?px(14):0).setDuration(focusDuration(130)).start();
            if(has){lastFocus=key;if(!drawer&&homeScroll!=null)glideHomeScrollTo(0);}
        });
        pill.setOnClickListener(v->{
            if(sfx!=null && !"pill.settings".equals(key) && !"pill.inputs".equals(key)) sfx.playSelect(v,screenWidth);
            action.run();
        });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,px(64));
        if(parent.getChildCount()>0)lp.leftMargin=px(12);
        parent.addView(pill,lp);
        views.put(key,pill);
        topPillViews.add(pill);
    }
    private Drawable glassPillDrawable(boolean focused) {
        return new Drawable() {
            private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF r=new android.graphics.RectF();
            private android.graphics.Shader fillShader;
            private float lastTop = -1f, lastBottom = -1f;
            private int lastTopCol, lastBotCol;
            @Override public void draw(android.graphics.Canvas c) {
                r.set(getBounds());
                float rad=r.height()/2f;
                p.setStyle(android.graphics.Paint.Style.FILL);
                int topCol = focused?0x42FFFFFF:0x1EFFFFFF;
                int botCol = focused?0x18FFFFFF:0x0AFFFFFF;
                if (fillShader == null || lastTop != r.top || lastBottom != r.bottom
                        || lastTopCol != topCol || lastBotCol != botCol) {
                    fillShader = new android.graphics.LinearGradient(0,r.top,0,r.bottom,topCol,botCol,android.graphics.Shader.TileMode.CLAMP);
                    lastTop = r.top; lastBottom = r.bottom;
                    lastTopCol = topCol; lastBotCol = botCol;
                }
                p.setShader(fillShader);
                c.drawRoundRect(r,rad,rad,p);
                p.setShader(null);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f,px(focused?2f:1.2f)));
                p.setColor(focused?(store.flag("contrast")?accent():0xD8FFFFFF):0x32FFFFFF);
                float inset=p.getStrokeWidth()/2f;
                r.inset(inset,inset);
                c.drawRoundRect(r,rad,rad,p);
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }
    private void quickInputsMenu() {
        List<TvInputInfo> visible=hdmiInputs();
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        add(labels,actions,"§SWITCH INPUT",null);
        for(TvInputInfo input:visible) {
            add(labels,actions,"@hdmi|"+inputName(input),()->openInput(input.getId()));
        }
        if(visible.isEmpty()) {
            add(labels,actions,"No active HDMI inputs shown",this::inputMenu);
        }
        add(labels,actions,"§MANAGE",null);
        add(labels,actions,"@settings|Configure visible HDMI inputs",this::inputMenu);
        menu("TV Inputs",labels,actions,null);
    }
    private LinearLayout clockBlock(){
        LinearLayout block=new LinearLayout(this);block.setOrientation(LinearLayout.VERTICAL);
        if(store.flag("show_greeting",true)){
            TextView greeting=text(greetingText(),22,muted());greeting.setTypeface(medium);greeting.setLetterSpacing(.14f);
            LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(-2,-2);gp.bottomMargin=px(16);block.addView(greeting,gp);
        }
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.BOTTOM);row.setBaselineAligned(true);
        TextClock time=new TextClock(this);time.setFormat12Hour("h:mm");time.setFormat24Hour("H:mm");
        time.setTypeface(clockTypeface());time.setTextColor(foreground());time.setIncludeFontPadding(false);
        String cStyle=store.value("clock_style","modern");
        if("thin".equals(cStyle)) time.setLetterSpacing(0.04f);
        else if("mono".equals(cStyle)) time.setLetterSpacing(0.06f);
        time.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(store.number("clock_size",176)));
        row.addView(time,new LinearLayout.LayoutParams(-2,-2));
        View separator=new View(this);separator.setBackgroundColor(0x55FFFFFF);
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(px(1),px(52));sp.leftMargin=px(38);sp.rightMargin=px(32);sp.bottomMargin=px(32);row.addView(separator,sp);
        TextClock date=new TextClock(this);date.setFormat12Hour("EEEE, d MMMM");date.setFormat24Hour("EEEE, d MMMM");
        date.setTypeface("editorial".equals(cStyle)?Typeface.SERIF:medium);date.setTextColor(foreground());date.setIncludeFontPadding(false);
        date.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(28));date.setMaxLines(2);
        LinearLayout.LayoutParams dp=new LinearLayout.LayoutParams(0,-2,1f);row.addView(date,dp);
        block.addView(row,new LinearLayout.LayoutParams(-1,-2));return block;
    }
    private void updateHeader() {
        if (header==null || drawer) return;
        stopHeroVideo();handler.removeCallbacks(heroRotation);heroPanel=null;heroPrimary=null;
        header.removeAllViews();header.getLayoutParams().height=px(330);header.requestLayout();
        FrameLayout barHost=new FrameLayout(this);
        LinearLayout clock=clockBlock();clock.setPadding(px(96),px(32),px(96),0);
        barHost.addView(clock,new FrameLayout.LayoutParams(-1,-1));
        topPillViews.clear();
        if(topControlsVisible()) {
            View pills=buildTopPillBar();
            FrameLayout.LayoutParams pp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.RIGHT);
            pp.topMargin=px(250);pp.rightMargin=px(96);
            barHost.addView(pills,pp);
        }
        if(store.flag("show_glance",true)) {
            glanceWidget=buildGlanceWidget();
            FrameLayout.LayoutParams gp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.RIGHT);
            gp.topMargin=px(36);gp.rightMargin=px(96);
            barHost.addView(glanceWidget,gp);
            if(weatherService!=null) {
                weatherService.fetch(store,false,this::updateGlanceWeather);
            }
        } else {
            glanceWidget=null;
        }
        header.addView(barHost,new FrameLayout.LayoutParams(-1,-1)); clockPanel=barHost;
        String source=store.value("featured_source","");
        if (!store.flag("featured") || !store.flag("recommendations_master") || !store.recommendations(source) || !byPackage.containsKey(source)) return;
        final int current=serial;
        recommendations.load(source,feed->{
            if (destroyed || current!=serial || drawer) return;
            RecommendationRepository.Item item=feed.featured();
            if (!HomePolicy.banner(store.flag("featured"),source,store.flag("recommendations_master"),
                    store.recommendations(source),!feed.items.isEmpty(),item!=null)) return;
            heroItems=new ArrayList<>();for(RecommendationRepository.Item entry:feed.items)if(!entry.artwork.isEmpty())heroItems.add(entry);
            heroIndex=Math.min(heroIndex,heroItems.size()-1);showHero(false);
        });
    }
    private int heroHeight(boolean expanded) {
        int percent=expanded?store.number("hero_height",0):48;
        if(expanded&&percent==0)return Math.max(screenHeight*60/100,Math.min(screenHeight*85/100,Math.round(screenWidth/heroArtworkRatio)));
        return screenHeight*Math.max(40,Math.min(85,percent))/100;
    }
    private void stopHeroVideo() {
        if(heroVideo!=null){heroVideo.stopPlayback();if(heroVideo.getParent() instanceof ViewGroup)((ViewGroup)heroVideo.getParent()).removeView(heroVideo);heroVideo=null;}
        if(heroImage!=null)heroImage.setVisibility(View.VISIBLE);
    }
    private void resizeHero(boolean expanded) {
        if(header==null||heroPanel==null)return;
        header.getLayoutParams().height=heroHeight(expanded);header.requestLayout();
        syncHomeBottomAnchor();
        if(expanded&&homeScroll!=null)glideHomeScrollTo(0);
        if(!expanded)stopHeroVideo();
    }
    private void rotateHero() {
        if(destroyed||heroPanel==null||!hasWindowFocus()||!store.flag("hero_rotate"))return;
        if(!heroPanel.hasFocus()&&heroVideo==null)changeHero(1,false);
        else handler.postDelayed(heroRotation,10000);
    }
    private void changeHero(int delta,boolean focus) {
        if(heroItems.isEmpty())return;
        heroIndex=(heroIndex+delta+heroItems.size())%heroItems.size();showHero(focus);
    }
    private boolean usablePreview(RecommendationRepository.Item item) {
        if(item.preview.isEmpty())return false;
        String scheme=Uri.parse(item.preview).getScheme();
        return "https".equals(scheme)||"content".equals(scheme)||"android.resource".equals(scheme);
    }
    private void playHeroPreview(RecommendationRepository.Item item,FrameLayout hero) {
        if(!store.flag("hero_video",true)||!usablePreview(item))return;
        if(heroVideo!=null){stopHeroVideo();return;}
        VideoView video=new VideoView(this);heroVideo=video;
        FrameLayout.LayoutParams videoParams=new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER);
        hero.addView(video,1,videoParams);
        video.setOnPreparedListener(player->{
            if(heroVideo!=video){video.stopPlayback();return;}
            player.setVolume(store.flag("hero_sound")?1f:0f,store.flag("hero_sound")?1f:0f);
            video.start();
        });
        video.setOnCompletionListener(player->stopHeroVideo());
        video.setOnErrorListener((player,what,extra)->{stopHeroVideo();toast("Preview unavailable. Open the title in its app.");return true;});
        try{video.setVideoURI(Uri.parse(item.preview));}catch(Exception error){stopHeroVideo();toast("Preview unavailable. Open the title in its app.");}
    }
    private void showHero(boolean focus) {
        if(heroItems.isEmpty()||header==null||drawer)return;
        stopHeroVideo();handler.removeCallbacks(heroRotation);heroWantsFocus=focus;
        RecommendationRepository.Item item=heroItems.get(heroIndex);
        FrameLayout old=heroPanel;
        FrameLayout hero=new FrameLayout(this);heroPanel=hero;
        FrameLayout scenery=new FrameLayout(this) {
            private final android.graphics.Paint mask=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.PorterDuffXfermode xfer=new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN);
            private android.graphics.LinearGradient maskShader;
            private int lastMaskH=-1;
            { mask.setXfermode(xfer); }
            @Override public void draw(android.graphics.Canvas canvas) {
                int w=getWidth(), h=getHeight();
                if(w<=0 || h<=0) return;
                if(maskShader==null || lastMaskH!=h) {
                    lastMaskH=h;
                    maskShader=new android.graphics.LinearGradient(0,Math.max(0,h-px(320)),0,h,Color.BLACK,Color.TRANSPARENT,android.graphics.Shader.TileMode.CLAMP);
                    mask.setShader(maskShader);
                }
                int layer=canvas.saveLayer(0,0,w,h,null);
                super.draw(canvas);
                canvas.drawRect(0,0,w,h,mask);canvas.restoreToCount(layer);
            }
        };
        scenery.setBackgroundColor(0xFF090909);hero.addView(scenery,new FrameLayout.LayoutParams(-1,-1));
        ImageView image=new ImageView(this) {
            @Override public void setImageBitmap(android.graphics.Bitmap bitmap) {
                super.setImageBitmap(bitmap);
                if(bitmap!=null&&!destroyed&&heroPanel==hero&&hero.getParent()==header){
                    heroArtworkRatio=(float)bitmap.getWidth()/Math.max(1,bitmap.getHeight());
                    updateArtworkMatrix();
                    boolean takeFocus=heroWantsFocus;clockPanel.setVisibility(View.GONE);if(old!=null)header.removeView(old);hero.setVisibility(View.VISIBLE);resizeHero(takeFocus||hero.hasFocus());wireNavigation();
                    if(takeFocus&&heroPrimary!=null)heroPrimary.requestFocus();
                }
            }
            private void updateArtworkMatrix() {
                if(!(getDrawable() instanceof android.graphics.drawable.BitmapDrawable)||getWidth()==0)return;
                android.graphics.Bitmap bitmap=((android.graphics.drawable.BitmapDrawable)getDrawable()).getBitmap();
                float fit=(float)getWidth()/Math.max(1,bitmap.getWidth());
                android.graphics.Matrix matrix=new android.graphics.Matrix();matrix.setScale(fit,fit);setImageMatrix(matrix);
            }
            @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);updateArtworkMatrix();}
        };
        heroImage=image;image.setScaleType(ImageView.ScaleType.MATRIX);scenery.addView(image,new FrameLayout.LayoutParams(-1,-1));
        View scrim=new View(this);scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xF5090909,0xAA090909,0x00090909}));
        scenery.addView(scrim,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout words=new LinearLayout(this);words.setOrientation(LinearLayout.VERTICAL);words.setGravity(Gravity.CENTER_VERTICAL);words.setPadding(px(96),px(32),px(24),px(28));
        words.addView(text("FROM "+name(item.source).toUpperCase(Locale.ROOT),21,accent()));
        TextView title=text(item.title,54,foreground());title.setTypeface(medium);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);words.addView(title);
        TextView detail=text(item.description,24,muted());detail.setMaxLines(3);detail.setEllipsize(android.text.TextUtils.TruncateAt.END);words.addView(detail);
        LinearLayout controls=new LinearLayout(this);controls.setPadding(0,px(22),0,px(14));
        Button open=button("Play",()->openTitle(item));heroPrimary=open;open.setId(View.generateViewId());
        controls.addView(open,new LinearLayout.LayoutParams(px(280),px(64)));
        List<Button> buttons=new ArrayList<>();buttons.add(open);
        if(store.flag("hero_video",true)&&usablePreview(item)){
            Button preview=button("Watch preview",()->playHeroPreview(item,scenery));preview.setId(View.generateViewId());
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(px(230),px(64));params.leftMargin=px(16);controls.addView(preview,params);buttons.add(preview);
        }
        words.addView(controls);
        TextView pages=text((heroIndex+1)+" / "+heroItems.size(),21,muted());words.addView(pages);
        hero.addView(words,new FrameLayout.LayoutParams(px(960),-1));
        for(Button button:buttons){
            button.setOnFocusChangeListener((v,has)->{
                v.setBackground(shape(has?themed(0x66FFFFFF,0xFF365879):themed(0x26FFFFFF,0xDD1C2C40),has?accent():0,has?2:0));
                if(has)resizeHero(true);else hero.post(()->{if(heroPanel==hero&&!hero.hasFocus())resizeHero(false);});
            });
            button.setOnKeyListener((v,key,event)->{
                if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
                if(key==KeyEvent.KEYCODE_DPAD_DOWN){if(v==open&&buttons.size()>1){buttons.get(1).requestFocus();return true;}stopHeroVideo();if(!appViews.isEmpty())appViews.get(0).requestFocus();else if(!dockViews.isEmpty())dockViews.get(0).requestFocus();return true;}
                if(key==KeyEvent.KEYCODE_DPAD_UP){open.requestFocus();return true;}
                if(key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT){changeHero(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1,true);return true;}
                if(key==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE){playHeroPreview(item,scenery);return true;}
                if(key==KeyEvent.KEYCODE_BACK&&heroVideo!=null){stopHeroVideo();return true;}
                return false;
            });
        }
        // Left/Right browses titles; Down reaches the optional preview action, then Home.
        open.setOnLongClickListener(v->{if(buttons.size()>1)buttons.get(1).requestFocus();else toast("This title has no shared video preview.");return true;});
        hero.setVisibility(View.INVISIBLE);header.addView(hero,new FrameLayout.LayoutParams(-1,-1));
        images.show(image,item.artwork,Math.min(screenWidth,1920),heroHeight(true));
        if(focus)hero.post(()->{if(heroPanel==hero&&heroWantsFocus)open.requestFocus();});
        wireNavigation();if(store.flag("hero_rotate"))handler.postDelayed(heroRotation,10000);
    }
    private void updateDrawerFocusTitle(String newTitle){
        if(drawerFocusTitle==null||newTitle==null)return;
        CharSequence cur=drawerFocusTitle.getText();
        if(cur!=null&&cur.toString().equals(newTitle))return;
        drawerFocusTitle.animate().cancel();
        final float shift=px(18);
        drawerFocusTitle.animate().alpha(0f).translationX(-shift).setDuration(120).withEndAction(()->{
            if(drawerFocusTitle==null)return;
            drawerFocusTitle.setText(newTitle);
            drawerFocusTitle.setTranslationX(shift);
            drawerFocusTitle.animate().alpha(1f).translationX(0f).setDuration(200).start();
        }).start();
    }
    private void resizeDrawerSearch(EditText filter,boolean expanded){
        if(drawerSearchAnimator!=null)drawerSearchAnimator.cancel();
        int target=expanded?px(440):px(190);
        int from=filter.getWidth()>0?filter.getWidth():filter.getLayoutParams().width;
        if(from==target)return;
        drawerSearchAnimator=android.animation.ValueAnimator.ofInt(from,target);
        drawerSearchAnimator.setDuration(focusDuration(220));drawerSearchAnimator.setInterpolator(crispDecel);
        drawerSearchAnimator.addUpdateListener(anim->{
            ViewGroup.LayoutParams lp=filter.getLayoutParams();lp.width=(Integer)anim.getAnimatedValue();filter.setLayoutParams(lp);
        });drawerSearchAnimator.start();
    }
    private void renderDrawer() {
        ScrollView page=scroll();drawerScroll=page;page.setClipChildren(false);page.setClipToPadding(false);
        content.addView(page,new FrameLayout.LayoutParams(-1,-1));
        drawerPage=new LinearLayout(this);drawerPage.setOrientation(LinearLayout.VERTICAL);
        drawerPage.setPadding(px(96),px(36),px(96),px(180));drawerPage.setClipChildren(false);drawerPage.setClipToPadding(false);
        page.addView(drawerPage,new ScrollView.LayoutParams(-1,-2));
        topPillViews.clear();

        FrameLayout headerRow=new FrameLayout(this);
        headerRow.setClipChildren(false);headerRow.setClipToPadding(false);
        LinearLayout clock=clockBlock();
        headerRow.addView(clock,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP|Gravity.LEFT));

        LinearLayout actions=new LinearLayout(this);actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);actions.setClipChildren(false);actions.setClipToPadding(false);

        EditText filter=new EditText(this);filter.setId(View.generateViewId());filter.setSingleLine(true);
        filter.setSoundEffectsEnabled(!muteSystem());filter.setShowSoftInputOnFocus(false);searchBar=filter;
        filter.setTypeface(regular);filter.setTextColor(foreground());filter.setHintTextColor(muted());filter.setHint("Search");
        filter.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(24));filter.setPadding(px(22),0,px(22),0);
        Drawable searchIcon=getDrawable(android.R.drawable.ic_menu_search).mutate();searchIcon.setTint(foreground());searchIcon.setBounds(0,0,px(26),px(26));
        filter.setCompoundDrawables(searchIcon,null,null,null);filter.setCompoundDrawablePadding(px(12));
        filter.setBackground(glassControlDrawable(filter,false,28f,accent(),true,false));
        filter.setText(search);filter.setSelectAllOnFocus(true);filter.setContentDescription("Search");

        FrameLayout homeBtn=new FrameLayout(this);homeBtn.setId(View.generateViewId());
        homeBtn.setFocusable(true);homeBtn.setFocusableInTouchMode(true);homeBtn.setSoundEffectsEnabled(!muteSystem());
        homeBtn.setBackground(glassControlDrawable(homeBtn,false,28f,accent(),true,false));homeBtn.setContentDescription("Home");
        ImageView homeIcon=new ImageView(this);homeIcon.setImageDrawable(new LineIcon(LineIcon.HOME,0xEAFFFFFF));
        homeBtn.addView(homeIcon,new FrameLayout.LayoutParams(px(26),px(26),Gravity.CENTER));

        FrameLayout settingsBtn=new FrameLayout(this);settingsBtn.setId(View.generateViewId());
        settingsBtn.setFocusable(true);settingsBtn.setFocusableInTouchMode(true);settingsBtn.setSoundEffectsEnabled(!muteSystem());
        settingsBtn.setBackground(glassControlDrawable(settingsBtn,false,28f,accent(),true,false));settingsBtn.setContentDescription("Settings");
        ImageView settingsIcon=new ImageView(this);settingsIcon.setImageDrawable(new LineIcon(LineIcon.GEAR,0xEAFFFFFF));
        settingsBtn.addView(settingsIcon,new FrameLayout.LayoutParams(px(26),px(26),Gravity.CENTER));

        filter.setOnFocusChangeListener((v,has)->{
            filter.setBackground(glassControlDrawable(filter,has,28f,accent(),true,false));
            resizeDrawerSearch(filter,has||!filter.getText().toString().isEmpty());
            if(has){
                lastFocus="search";
                if(drawerScroll!=null)drawerScroll.smoothScrollTo(0,0);
                updateDrawerFocusTitle("Search");
            }else if(!has&&!appViews.isEmpty()&&lastFocus!=null&&byPackage.containsKey(lastFocus)){
                updateDrawerFocusTitle(name(lastFocus));
            }
            if(!has)hideKeyboard();
        });
        filter.setOnClickListener(v->((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(filter,InputMethodManager.SHOW_IMPLICIT));
        filter.setOnKeyListener((v,key,event)->{
            if(event.getAction()==KeyEvent.ACTION_DOWN){
                if(key==KeyEvent.KEYCODE_DPAD_DOWN&&!appViews.isEmpty()){appViews.get(0).requestFocus();return true;}
                if(key==KeyEvent.KEYCODE_DPAD_RIGHT&&(filter.getText().length()==0||filter.getSelectionEnd()>=filter.getText().length())){
                    homeBtn.requestFocus();return true;
                }
            }
            return false;
        });
        filter.setNextFocusUpId(filter.getId());
        filter.setNextFocusRightId(homeBtn.getId());

        homeBtn.setOnFocusChangeListener((v,has)->{
            homeBtn.setBackground(glassControlDrawable(homeBtn,has,28f,accent(),true,false));
            homeIcon.setImageDrawable(new LineIcon(LineIcon.HOME,has?accent():0xEAFFFFFF));
            homeBtn.animate().scaleX(has&&!instantFocus()?1.08f:1f).scaleY(has&&!instantFocus()?1.08f:1f).translationZ(has?px(14):0).setDuration(focusDuration(130)).start();
            if(has){
                lastFocus="drawer.home";
                if(drawerScroll!=null)drawerScroll.smoothScrollTo(0,0);
                updateDrawerFocusTitle("Home");
            }else if(!has&&!appViews.isEmpty()&&lastFocus!=null&&byPackage.containsKey(lastFocus)){
                updateDrawerFocusTitle(name(lastFocus));
            }
        });
        homeBtn.setOnClickListener(v->{
            if(sfx!=null)sfx.playBack();
            switchLauncherPage(false);
        });
        homeBtn.setOnKeyListener((v,key,event)->{
            if(event.getAction()==KeyEvent.ACTION_DOWN){
                if(key==KeyEvent.KEYCODE_DPAD_LEFT){filter.requestFocus();return true;}
                if(key==KeyEvent.KEYCODE_DPAD_RIGHT){settingsBtn.requestFocus();return true;}
                if(key==KeyEvent.KEYCODE_DPAD_DOWN&&!appViews.isEmpty()){
                    appViews.get(Math.min(2,appViews.size()-1)).requestFocus();return true;
                }
            }
            return false;
        });
        homeBtn.setNextFocusUpId(homeBtn.getId());
        homeBtn.setNextFocusLeftId(filter.getId());
        homeBtn.setNextFocusRightId(settingsBtn.getId());

        settingsBtn.setOnFocusChangeListener((v,has)->{
            settingsBtn.setBackground(glassControlDrawable(settingsBtn,has,28f,accent(),true,false));
            settingsIcon.setImageDrawable(new LineIcon(LineIcon.GEAR,has?accent():0xEAFFFFFF));
            settingsBtn.animate().scaleX(has&&!instantFocus()?1.08f:1f).scaleY(has&&!instantFocus()?1.08f:1f).translationZ(has?px(14):0).setDuration(focusDuration(130)).start();
            if(has){
                lastFocus="drawer.settings";
                if(drawerScroll!=null)drawerScroll.smoothScrollTo(0,0);
                updateDrawerFocusTitle("Settings");
            }else if(!has&&!appViews.isEmpty()&&lastFocus!=null&&byPackage.containsKey(lastFocus)){
                updateDrawerFocusTitle(name(lastFocus));
            }
        });
        settingsBtn.setOnClickListener(v->settingsMenu());
        settingsBtn.setOnKeyListener((v,key,event)->{
            if(event.getAction()==KeyEvent.ACTION_DOWN){
                if(key==KeyEvent.KEYCODE_DPAD_LEFT){homeBtn.requestFocus();return true;}
                if(key==KeyEvent.KEYCODE_DPAD_DOWN&&!appViews.isEmpty()){
                    appViews.get(Math.min(3,appViews.size()-1)).requestFocus();return true;
                }
            }
            return false;
        });
        settingsBtn.setNextFocusUpId(settingsBtn.getId());
        settingsBtn.setNextFocusLeftId(homeBtn.getId());
        settingsBtn.setNextFocusRightId(settingsBtn.getId());

        LinearLayout.LayoutParams filterLp=new LinearLayout.LayoutParams(search.isEmpty()?px(190):px(440),px(58));
        actions.addView(filter,filterLp);
        LinearLayout.LayoutParams homeLp=new LinearLayout.LayoutParams(px(58),px(58));
        homeLp.leftMargin=px(14);
        actions.addView(homeBtn,homeLp);
        LinearLayout.LayoutParams settingsLp=new LinearLayout.LayoutParams(px(58),px(58));
        settingsLp.leftMargin=px(12);
        actions.addView(settingsBtn,settingsLp);

        FrameLayout.LayoutParams actionsParams=new FrameLayout.LayoutParams(-2,px(58),Gravity.TOP|Gravity.RIGHT);
        actionsParams.topMargin=px(18);
        headerRow.addView(actions,actionsParams);
        drawerPage.addView(headerRow,new LinearLayout.LayoutParams(-1,-2));

        List<String> recentsForTitle=new ArrayList<>();
        if(store.flag("recents", true)) for(String pkg:store.list("recent_apps")) if(byPackage.containsKey(pkg)) recentsForTitle.add(pkg);
        String initialTitle=!recentsForTitle.isEmpty()?name(recentsForTitle.get(0)):apps.isEmpty()?"All Apps":name(apps.get(0).pkg);
        drawerFocusTitle=text(initialTitle,52,foreground());
        drawerFocusTitle.setTypeface(regular);drawerFocusTitle.setLetterSpacing(-0.02f);
        drawerFocusTitle.setSingleLine(true);drawerFocusTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams=new LinearLayout.LayoutParams(-1,px(76));
        boolean hasRecents=!recentsForTitle.isEmpty();
        titleParams.topMargin=hasRecents?px(70):px(140);titleParams.bottomMargin=px(12);
        drawerPage.addView(drawerFocusTitle,titleParams);

        FrameLayout grid=new FrameLayout(this);grid.setClipChildren(false);grid.setClipToPadding(false);drawerPage.addView(grid,new LinearLayout.LayoutParams(-1,-2));
        filter.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence value,int start,int before,int count){
                search=value.toString();
                if(drawerSearchDebounce!=null) handler.removeCallbacks(drawerSearchDebounce);
                drawerSearchDebounce=()->{
                    if(!destroyed && drawer && grid.isAttachedToWindow()) populateDrawer(grid,filter);
                };
                handler.postDelayed(drawerSearchDebounce, 140L);
            }
            public void afterTextChanged(Editable value){}
        });
        views.put("search",filter);views.put("drawer.home",homeBtn);views.put("drawer.settings",settingsBtn);filter.setNextFocusUpId(filter.getId());populateDrawer(grid,filter);
    }
    private View buildDrawerRecentDock() {
        if(!store.flag("recents", true)) return null;
        List<String> recent=new ArrayList<>();
        for(String pkg:store.list("recent_apps")) if(byPackage.containsKey(pkg)) recent.add(pkg);
        if(recent.isEmpty()) return null;

        if(recentSpringStage!=null){recentSpringStage.stop();recentSpringStage=null;}
        recentSection=new LinearLayout(this);
        recentSection.setOrientation(LinearLayout.VERTICAL);
        recentSection.setClipChildren(false);
        recentSection.setClipToPadding(false);
        recentSection.setPadding(px(12),px(12),px(12),px(12));
        recentSection.setBackground(dockLiquidGlassDrawable(recentSection,26f));
        iconGlassViews.add(recentSection);

        int width=Math.max(px(320),drawerWidth()-px(24));
        int gap=px(24), safeEdge=Math.max(px(24),px(glowRadiusSetting(true)+8));
        int maxCardHeight=px(220);
        int maxCardWidth=Math.round(maxCardHeight*16f/9f);
        RecentShortcutLayout.Plan plan=RecentShortcutLayout.fit(width,recent.size(),px(280),maxCardWidth,gap,safeEdge,Math.max(1f,focusZoomScale(true,true)));
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        int verticalPad=px(10);
        row.setPadding(plan.edge,verticalPad,plan.edge,verticalPad);

        List<View> navRow=new ArrayList<>();
        appRows.add(navRow);
        for(int i=0;i<plan.widths.length;i++) {
            int cardWidth=plan.widths[i];
            int cardHeight=Math.min(maxCardHeight,Math.max(1,Math.round(cardWidth*9f/16f)));
            String pkg=recent.get(i);
            View tile=appTile(pkg,cardWidth,cardHeight,true,true,true);
            LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(cardWidth,cardHeight);
            if(i+1<plan.widths.length) cell.rightMargin=gap;
            row.addView(tile,cell);
            appViews.add(tile);
            navRow.add(tile);
            views.put("recent."+pkg,tile);
        }
        recentSpringStage=new SpringStage(row,false,true);
        FrameLayout viewport=new FrameLayout(this);
        viewport.setClipChildren(false);
        viewport.setClipToPadding(false);
        viewport.addView(recentSpringStage.host,new FrameLayout.LayoutParams(-1,-2));
        recentSection.addView(viewport,new LinearLayout.LayoutParams(-1,-2));
        return recentSection;
    }
    private void populateDrawer(FrameLayout grid,EditText searchView) {
        List<String> visible=new ArrayList<>(); String query=search.toLowerCase(Locale.ROOT).trim();
        List<String> hidden=store.list("hidden_apps");
        for (AppCatalog.App app:apps) {
            if(hidden.contains(app.pkg)) continue;
            if (name(app.pkg).toLowerCase(Locale.ROOT).contains(query) || app.originalName.toLowerCase(Locale.ROOT).contains(query)) visible.add(app.pkg);
        }
        appViews.clear();appRows.clear();iconGlassViews.clear();grid.removeAllViews();
        if(drawerSpringStage!=null){drawerSpringStage.stop();drawerSpringStage=null;}
        if(recentSpringStage!=null){recentSpringStage.stop();recentSpringStage=null;}
        recentSection=null;
        if(!moving.isEmpty() && drawerFocusTitle!=null) {
            drawerFocusTitle.setText("Moving: "+name(moving)+" · D-Pad to move · OK to place");
            drawerFocusTitle.setTextColor(accent());
        }
        LinearLayout groups=new LinearLayout(this);groups.setOrientation(LinearLayout.VERTICAL);
        groups.setClipChildren(false);groups.setClipToPadding(false);
        if(query.isEmpty()) {
            View historyDock=buildDrawerRecentDock();
            if(historyDock!=null) {
                LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);
                hp.bottomMargin=px(64);
                groups.addView(historyDock,hp);
            }
        }
        if (store.flag("group_by_category", false)) {
            java.util.LinkedHashMap<String, List<String>> catMap = new java.util.LinkedHashMap<>();
            catMap.put("Streaming", new ArrayList<>());
            catMap.put("Gaming", new ArrayList<>());
            catMap.put("Apps", new ArrayList<>());
            catMap.put("TV Utilities", new ArrayList<>());
            for (String pkg : visible) {
                String cat = getAppCategory(pkg);
                if (!catMap.containsKey(cat)) catMap.put(cat, new ArrayList<>());
                catMap.get(cat).add(pkg);
            }
            boolean firstSection = true;
            for (java.util.Map.Entry<String, List<String>> entry : catMap.entrySet()) {
                if (entry.getValue().isEmpty()) continue;
                TextView label = text(entry.getKey(), 26, muted());
                LinearLayout.LayoutParams heading = new LinearLayout.LayoutParams(-1, px(46));
                heading.topMargin = firstSection ? 0 : px(56);
                heading.bottomMargin = px(20);
                groups.addView(label, heading);
                groups.addView(gridRows(entry.getValue(), true), new LinearLayout.LayoutParams(-1, -2));
                firstSection = false;
            }
        } else {
            List<String> regular=new ArrayList<>(),utilities=new ArrayList<>();
            for(String pkg:visible) {
                if(store.flag("group_utilities",true)&&utility(pkg))utilities.add(pkg);else regular.add(pkg);
            }
            if(!regular.isEmpty())groups.addView(gridRows(regular,true),new LinearLayout.LayoutParams(-1,-2));
            if(!utilities.isEmpty()) {
                TextView label=text("TV utilities",26,muted());
                LinearLayout.LayoutParams heading=new LinearLayout.LayoutParams(-1,px(46));heading.topMargin=regular.isEmpty()?0:px(56);heading.bottomMargin=px(20);
                groups.addView(label,heading);groups.addView(gridRows(utilities,true),new LinearLayout.LayoutParams(-1,-2));
            }
        }
        drawerSpringStage=new SpringStage(groups,false,true);
        grid.addView(drawerSpringStage.host,new FrameLayout.LayoutParams(-1,-2));
        List<View> firstRow=!appRows.isEmpty()?appRows.get(0):appViews;
        for (int i=0;i<firstRow.size();i++) {
            View upTarget=searchView;
            if(i==firstRow.size()-2&&views.get("drawer.home")!=null) upTarget=views.get("drawer.home");
            else if(i>=firstRow.size()-1&&views.get("drawer.settings")!=null) upTarget=views.get("drawer.settings");
            firstRow.get(i).setNextFocusUpId(upTarget.getId());
        }
        wireNavigation();
        applyViewSoundPolicy(grid);
        if (visible.isEmpty()) {
            TextView empty=text("No apps match your search.",28,muted()); empty.setGravity(Gravity.CENTER);
            grid.removeAllViews(); grid.addView(empty,new FrameLayout.LayoutParams(-1,px(150)));
        }
    }
    private LinearLayout gridRows(List<String> packages,boolean allApps) {
        LinearLayout rows=new LinearLayout(this); rows.setOrientation(LinearLayout.VERTICAL); rows.setClipChildren(false);rows.setClipToPadding(false);rows.setPadding(0,px(16),0,px(24));
        int width=allApps?drawerWidth():innerWidth(), count=columns(allApps);
        int gap=px(count==8?20:count==6?28:36);
        int tileWidth=Math.max(px(140),(width-gap*(count-1))/count);
        int tileHeight=Math.round(tileWidth*9f/16f);
        LinearLayout row=null;
        List<View> navigationRow=null;
        for (int i=0;i<packages.size();i++) {
            if (i%count==0) {
                row=new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL);row.setClipChildren(false);row.setClipToPadding(false);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,tileHeight+px(58)); lp.bottomMargin=px(count==8?36:count==6?46:56); rows.addView(row,lp);
                navigationRow=new ArrayList<>();appRows.add(navigationRow);
            }
            View tile=appTile(packages.get(i),tileWidth,tileHeight,allApps);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(tileWidth,tileHeight+px(58));
            if (i%count!=count-1) lp.rightMargin=gap;
            row.addView(tile,lp); appViews.add(tile);navigationRow.add(tile);
        }
        return rows;
    }
    private Drawable glassSurface(boolean oval,boolean bannerStyle,boolean focused,int glowColor) {
        return glassSurface(null,oval,bannerStyle,focused,glowColor);
    }
    private Drawable glassSurface(final View anchor,final boolean oval,final boolean bannerStyle,final boolean focused,final int glowColor) {
        return new Drawable() {
            private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF r=new android.graphics.RectF();
            private final android.graphics.Matrix mat=new android.graphics.Matrix();
            private final int[] loc=new int[2];
            private final LiquidPatchState patchState=new LiquidPatchState();

            @Override public void draw(android.graphics.Canvas c) {
                r.set(getBounds());
                if(r.width()<=0 || r.height()<=0) return;
                float rad=oval?iconShapeRadius(r.width(),r.height()):px(22);
                String style=uiSurfaceStyle();
                boolean isGlass="glass".equals(style);
                boolean isSolid="solid".equals(style);
                float sh=sheenMultiplier();

                p.setStyle(android.graphics.Paint.Style.FILL);
                if(bannerStyle) {
                    p.setShader(null);
                    p.setColor(0xFF1E1A1C);
                    c.drawRoundRect(r,rad,rad,p);
                } else if(isGlass) {
                    int frost=overrideFrostPct>=0?overrideFrostPct:glassFrostDepth();
                    int eff=Math.min(50,Math.round(frost*0.55f));
                    int topAlpha=Math.max(14,Math.min(180,Math.round(eff*1.15f)));
                    int botAlpha=Math.max(22,Math.min(200,Math.round(eff*1.45f)));
                    int baseRgb=themed(0xFF171114,0xFF0E1725)&0x00FFFFFF;
                    if (patchState.bgShader == null || patchState.bgTop != r.top || patchState.bgBottom != r.bottom
                            || patchState.bgTopCol != topAlpha || patchState.bgBotCol != botAlpha) {
                        patchState.bgShader = new android.graphics.LinearGradient(0,r.top,0,r.bottom,
                                (topAlpha<<24)|baseRgb,(botAlpha<<24)|baseRgb,android.graphics.Shader.TileMode.CLAMP);
                        patchState.bgTop = r.top; patchState.bgBottom = r.bottom;
                        patchState.bgTopCol = topAlpha; patchState.bgBotCol = botAlpha;
                    }
                    p.setShader(patchState.bgShader);
                    c.drawRoundRect(r,rad,rad,p);
                    p.setShader(null);
                    drawLiquidCausticsAndRim(c,r,rad,false,focused,focused?glowColor:0,sh,p,patchState);
                } else {
                    int tint=(glowColor&0x00FFFFFF)|(focused?0x38000000:0x14000000);
                    int topCol = focused?0x46FFFFFF:0x1EFFFFFF;
                    if (patchState.bgShader == null || patchState.bgTop != r.top || patchState.bgBottom != r.bottom
                            || patchState.bgTopCol != topCol || patchState.bgBotCol != tint) {
                        patchState.bgShader = new android.graphics.LinearGradient(0,r.top,0,r.bottom,
                                topCol,tint,android.graphics.Shader.TileMode.CLAMP);
                        patchState.bgTop = r.top; patchState.bgBottom = r.bottom;
                        patchState.bgTopCol = topCol; patchState.bgBotCol = tint;
                    }
                    p.setShader(patchState.bgShader);
                    c.drawRoundRect(r,rad,rad,p);
                    p.setShader(null);
                    if(focused || !bannerStyle) {
                        p.setStyle(android.graphics.Paint.Style.STROKE);
                        p.setStrokeWidth(Math.max(1f,px(focused?(store.flag("contrast")?3f:2.2f):1f)));
                        int rim=focused?(store.flag("contrast")?accent():0xE8FFFFFF):0x26FFFFFF;
                        p.setColor(rim);
                        float inset=p.getStrokeWidth()/2f;
                        r.inset(inset,inset);
                        float innerRad=Math.max(0f,rad-inset);
                        c.drawRoundRect(r,innerRad,innerRad,p);
                    }
                }
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }
    private int extractAppColor(String pkg) {
        Integer cached=appColorCache.get(pkg);
        if(cached!=null) return cached;
        int color=0xFF56B4FF;
        try {
            Drawable d=catalog.artwork(pkg,true).drawable;
            if(d==null) d=catalog.artwork(pkg,false).drawable;
            if(d!=null) {
                android.graphics.Bitmap bmp=android.graphics.Bitmap.createBitmap(32,32,android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Canvas cv=new android.graphics.Canvas(bmp);
                android.graphics.Rect saved=new android.graphics.Rect(d.getBounds());
                try { d.setBounds(0,0,32,32); d.draw(cv); } finally { d.setBounds(saved); }
                int[] px=new int[32*32]; bmp.getPixels(px,0,32,0,0,32,32);
                bmp.recycle();
                float[] wSum=new float[12], rSum=new float[12], gSum=new float[12], bSum=new float[12], hsv=new float[3];
                int bestBin=-1; float bestW=0f;
                for(int c:px) {
                    if((c>>>24)<96) continue;
                    Color.colorToHSV(c,hsv);
                    if(hsv[1]<0.20f || hsv[2]<0.18f) continue;
                    int bin=Math.min(11,(int)(hsv[0]/30f));
                    float w=hsv[1]*hsv[1]*(0.35f+0.65f*hsv[2]);
                    wSum[bin]+=w;
                    rSum[bin]+=((c>>16)&0xFF)*w;
                    gSum[bin]+=((c>>8)&0xFF)*w;
                    bSum[bin]+=(c&0xFF)*w;
                    if(wSum[bin]>bestW) { bestW=wSum[bin]; bestBin=bin; }
                }
                if(bestBin>=0 && bestW>0.2f) {
                    color=Color.rgb(Math.round(rSum[bestBin]/bestW),Math.round(gSum[bestBin]/bestW),Math.round(bSum[bestBin]/bestW));
                } else {
                    int seed=ThemePalette.seed(px);
                    if(seed!=0) color=seed;
                }
            }
        } catch(Exception|OutOfMemoryError ignored) {}
        appColorCache.put(pkg,color);
        return color;
    }
    private boolean ambientGlowEnabled() { return ambientGlowEnabled(false); }
    private boolean ambientGlowEnabled(boolean allApps) { return store.flag(sk(allApps,"ambient_glow"),false); }
    private int glowIntensity() { return glowIntensity(false); }
    private int glowIntensity(boolean allApps) { return Math.max(10,Math.min(100,store.number(sk(allApps,"glow_intensity"),10))); }
    private int glowRadiusSetting() { return glowRadiusSetting(false); }
    private int glowRadiusSetting(boolean allApps) { return Math.max(20,Math.min(96,store.number(sk(allApps,"glow_radius"),20))); }
    private String glowRadiusName(int r) { return r<=34?"Subtle":r<=62?"Balanced":r<=80?"Wide":"Expansive"; }
    private String glowHueName(int hue) {
        int h=((hue%360)+360)%360;
        return h<18||h>=345?"Crimson":h<45?"Amber":h<75?"Gold":h<155?"Emerald":h<205?"Cyan":h<255?"Royal blue":h<305?"Violet":"Magenta";
    }
    private String glowColorModeName() { return glowColorModeName(false); }
    private String glowColorModeName(boolean allApps) {
        String mode=store.value(sk(allApps,"glow_color_mode"),"auto");
        if("accent".equals(mode)) return "Theme";
        if("white".equals(mode)) return "Pure white";
        if("custom".equals(mode)) return glowHueName(store.number(sk(allApps,"glow_custom_hue"),190));
        return "App color";
    }
    private String glowSummary() { return glowSummary(false); }
    private String glowSummary(boolean allApps) {
        if(!ambientGlowEnabled(allApps)) return "Off";
        return glowColorModeName(allApps)+" · "+glowIntensity(allApps)+"%";
    }
    private String glowOverviewSummary() {
        return "Home: "+glowSummary(false)+" · All Apps: "+glowSummary(true);
    }
    private int resolveGlowColor(String pkg) { return resolveGlowColor(pkg,false); }
    private int resolveGlowColor(String pkg,boolean allApps) {
        if(pkg!=null && !pkg.isEmpty()) {
            String over=store.value("glow_app."+pkg,"default");
            if("off".equals(over)) return 0;
            if("white".equals(over)) return 0xFFFFFFFF;
            if(over.startsWith("hue:")) {
                try { return Color.HSVToColor(new float[]{Integer.parseInt(over.substring(4)),0.88f,1f}); } catch(Exception ignored){}
            }
        }
        String mode=store.value(sk(allApps,"glow_color_mode"),"auto");
        if("accent".equals(mode)) return accent();
        if("white".equals(mode)) return 0xFFFFFFFF;
        if("custom".equals(mode)) return Color.HSVToColor(new float[]{store.number(sk(allApps,"glow_custom_hue"),190),0.88f,1f});
        return pkg==null||pkg.isEmpty()?0xFF00E5FF:extractAppColor(pkg);
    }
    private String appGlowOverrideName(String pkg) {
        String over=store.value("glow_app."+pkg,"default");
        if("off".equals(over)) return "Off";
        if("white".equals(over)) return "Pure white";
        if(over.startsWith("hue:")) {
            try { return glowHueName(Integer.parseInt(over.substring(4))); } catch(Exception ignored){}
        }
        return "Default ("+glowColorModeName()+")";
    }
    private Drawable iconGlowDrawable(int color,boolean oval,float baseRadiusPx,float spreadPx,int intensityPct) {
        final android.graphics.RadialGradient cachedShader;
        if (color != 0) {
            float[] hsv=new float[3];
            Color.colorToHSV(color,hsv);
            boolean achromatic=hsv[1]<0.08f;
            hsv[1]=achromatic?0f:Math.min(1f,Math.max(0.75f,hsv[1]*1.3f));
            hsv[2]=1.0f;
            int vivid=Color.HSVToColor(hsv);
            int vr=(vivid>>16)&0xFF, vg=(vivid>>8)&0xFF, vb=vivid&0xFF;
            float k=Math.max(0.12f,Math.min(1.25f,intensityPct/80f));
            int aInner=Math.min(255,Math.round(245*k));
            int aRim=Math.min(255,Math.round(230*k));
            int aBloom=Math.min(255,Math.round(175*k));
            int aSoft=Math.min(255,Math.round(82*k));
            int cInner=Color.argb(aInner,Math.min(255,vr+65),Math.min(255,vg+65),Math.min(255,vb+65));
            int cRim=Color.argb(aRim,Math.min(255,vr+40),Math.min(255,vg+40),Math.min(255,vb+40));
            int cBloom=Color.argb(aBloom,vr,vg,vb);
            int cSoft=Color.argb(aSoft,vr,vg,vb);
            int cEdge=0x00000000;
            float denom=Math.max(1f,(baseRadiusPx+spreadPx)*1.15f);
            float rimStop=Math.max(0.25f,Math.min(0.80f,(baseRadiusPx*1.08f)/denom));
            float rem=1.0f-rimStop;
            cachedShader=new android.graphics.RadialGradient(0f,0f,1f,
                    new int[]{cInner,cRim,cBloom,cSoft,cEdge},
                    new float[]{0.0f,rimStop,rimStop+rem*0.30f,rimStop+rem*0.66f,1.0f},
                    android.graphics.Shader.TileMode.CLAMP);
        } else {
            cachedShader=null;
        }
        final float roundRad=px(34);
        return new Drawable() {
            private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.Matrix matrix=new android.graphics.Matrix();
            private final android.graphics.RectF rf=new android.graphics.RectF();
            @Override public void draw(android.graphics.Canvas canvas) {
                if(cachedShader==null) return;
                android.graphics.Rect bounds=getBounds();
                float cx=bounds.exactCenterX();
                float cy=bounds.exactCenterY();
                float rx=bounds.width()/2f;
                float ry=bounds.height()/2f;
                if(rx<=0||ry<=0) return;
                matrix.reset();
                matrix.setScale(rx,ry);
                matrix.postTranslate(cx,cy);
                cachedShader.setLocalMatrix(matrix);
                paint.setShader(cachedShader);

                if(oval) {
                    canvas.drawRect(bounds,paint);
                } else {
                    rf.set(bounds);
                    canvas.drawRoundRect(rf,roundRad,roundRad,paint);
                }
            }
            @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
            @Override public void setColorFilter(android.graphics.ColorFilter cf) { paint.setColorFilter(cf); }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }
    private static final String[][] MOTION_STYLE_CATALOG = {
            {"§TRAVELLING PHYSICS", "", ""},
            {"liquid",   "Liquid spring",        "CleanYourTV glide with subtle cushion"},
            {"tilt",     "Spatial tilt",         "Apple TV 3D perspective banking & parallax"},
            {"mercury",  "Liquid mercury",       "2D velocity surface-tension morph & seat"},
            {"silk",     "Silk drift",           "Velvet cinema slow-glide with soft bloom"},
            {"arc",      "Horizon arc",          "Parabolic lofted leap between icons"},
            {"detent",   "Tactile detent",       "Swiss mechanical snap with crisp lock-in"},
            {"levitate", "Breathing levitation", "Elevated glide with calm floating idle breath"},
            {"whip",     "Kinetic whip",         "High-speed console sweep with directional bank"},
            {"magnetic", "Magnetic",             "Stretching highlight that catches up"},
            {"crisp",    "Crisp glide",          "Travelling focus with zero bounce"},
            {"§STATIONARY & MINIMAL", "", ""},
            {"bloom",    "Aura bloom",           "Stationary optical rack-focus & inward halo"},
            {"soft",     "Soft lift",            "Gentle rise without bounce"},
            {"classic",  "Classic",              "Stationary per-tile fade"},
            {"instant",  "Instant",              "Immediate focus without movement"}
    };
    private String focusMotionStyle() { return focusMotionStyle(false); }
    private String focusMotionStyle(boolean allApps) {
        if(previewMotionStyleOverride!=null && isBladeActive && previewMotionScopeAllApps==allApps) {
            return previewMotionStyleOverride;
        }
        return store.value(sk(allApps,"focus_motion_style"),"liquid");
    }
    private boolean instantFocus(){return instantFocus(false);}
    private boolean instantFocus(boolean allApps){return "instant".equals(focusMotionStyle(allApps));}
    private boolean springFocusActive(){return springFocusActive(false);}
    private boolean springFocusActive(boolean allApps){
        String s=focusMotionStyle(allApps);
        return "liquid".equals(s)||"tilt".equals(s)||"mercury".equals(s)||"silk".equals(s)
                ||"arc".equals(s)||"detent".equals(s)||"levitate".equals(s)||"whip".equals(s)
                ||"magnetic".equals(s)||"crisp".equals(s);
    }
    private long focusDuration(int ms){return focusDuration(ms,false);}
    private long focusDuration(int ms,boolean allApps){return instantFocus(allApps)?0:Math.round(ms*100f/focusSpringSpeed(allApps));}
    private float focusLift(){return focusLift(false);}
    private float focusLift(boolean allApps){
        String s=focusMotionStyle(allApps);
        if("instant".equals(s) || "classic".equals(s)) return 0f;
        if("levitate".equals(s)) return -px(9);
        if("soft".equals(s)) return -px(8);
        if("tilt".equals(s) || "silk".equals(s) || "arc".equals(s)) return -px(6);
        if("mercury".equals(s) || "bloom".equals(s)) return -px(5);
        if("detent".equals(s)) return -px(3);
        return -px(4);
    }
    private float cameraDistPx() {
        return 12000f * getResources().getDisplayMetrics().density;
    }
    private android.view.animation.Interpolator motionTileInterpolator(String motion,boolean useSpring) {
        if("liquid".equals(motion) || "arc".equals(motion)) return liquidOvershoot;
        if("silk".equals(motion) || "tilt".equals(motion) || "mercury".equals(motion)
                || "levitate".equals(motion) || "bloom".equals(motion)) return silkEase;
        return crispDecel;
    }
    private int motionTileDurationMs(String motion,boolean has,boolean useSpring) {
        if("instant".equals(motion)) return 0;
        if("detent".equals(motion)) return has?115:100;
        if("whip".equals(motion)) return has?160:130;
        if("silk".equals(motion)) return has?310:235;
        if("levitate".equals(motion)) return has?260:195;
        if("bloom".equals(motion)) return has?245:175;
        if("tilt".equals(motion) || "mercury".equals(motion)) return has?235:175;
        return has?(useSpring?220:140):(useSpring?170:140);
    }
    private float[] springPhysicsParams(String motion,boolean kinetic,float speedFactor) {
        float k, zeta;
        if("tilt".equals(motion)) { k=355f; zeta=0.80f; }
        else if("mercury".equals(motion)) { k=275f; zeta=0.72f; }
        else if("silk".equals(motion)) { k=195f; zeta=1.06f; }
        else if("arc".equals(motion)) { k=330f; zeta=0.79f; }
        else if("detent".equals(motion)) { k=640f; zeta=0.84f; }
        else if("levitate".equals(motion)) { k=290f; zeta=0.86f; }
        else if("whip".equals(motion)) { k=520f; zeta=0.78f; }
        else if("magnetic".equals(motion)) { k=420f; zeta=0.88f; }
        else if("crisp".equals(motion)) { k=490f; zeta=1.00f; }
        else { k=kinetic?310f:340f; zeta=kinetic?0.70f:0.76f; }
        return new float[]{k*speedFactor, zeta};
    }
    private int motionStyleIndex(){return motionStyleIndex(false);}
    private int motionStyleIndex(boolean allApps){
        String cur=focusMotionStyle(allApps);
        int idx=0;
        for(String[] row:MOTION_STYLE_CATALOG){
            if(row[0].startsWith("§")) continue;
            if(row[0].equals(cur)) return idx;
            idx++;
        }
        return 0;
    }
    private int focusSpringSpeed() { return focusSpringSpeed(false); }
    private int focusSpringSpeed(boolean allApps) { return Math.max(50,Math.min(150,store.number(sk(allApps,"focus_spring_speed"),100))); }
    private String focusGlassStyle() { return focusGlassStyle(false); }
    private String focusGlassStyle(boolean allApps) { return store.value(sk(allApps,"focus_glass_style"),"full"); }
    private String focusBorderFit() { return focusBorderFit(false); }
    private String focusBorderFit(boolean allApps) { return store.value(sk(allApps,"focus_border_fit"),"spaced"); }
    private boolean spacedFocusBorder() { return spacedFocusBorder(false); }
    private boolean spacedFocusBorder(boolean allApps) { return !"flush".equals(focusBorderFit(allApps)); }
    private String focusBorderFitName() { return focusBorderFitName(false); }
    private String focusBorderFitName(boolean allApps) {
        String f=focusBorderFit(allApps);
        if("flush".equals(f)) return "Flush hairline";
        if("double".equals(f)) return "Double halo";
        if("frosted".equals(f)) return "Frosted glass";
        if("neon".equals(f)) return "Neon aura";
        if("corners".equals(f)) return "Corner brackets";
        if("dashed".equals(f)) return "Precision stitch";
        if("prism".equals(f)) return "Iridescent prism";
        if("pill".equals(f)) return "Minimal pill";
        return "Spaced concentric";
    }
    private int focusBorderViewPadding(boolean iconShape) { return focusBorderViewPadding(iconShape,false); }
    private int focusBorderViewPadding(boolean iconShape,boolean allApps) {
        String f=focusBorderFit(allApps);
        String sh=iconShape?iconShapeKey(allApps):"";
        int extra=("hexagon".equals(sh) || "shield".equals(sh))?px(2):0;
        if("flush".equals(f)) return Math.max(px(7),(int)Math.ceil(px(7.5f)))+extra;
        if("neon".equals(f) || "pill".equals(f)) return Math.max(px(14),(int)Math.ceil(px(15f)))+extra;
        if("corners".equals(f)) return Math.max(px(13),(int)Math.ceil(px(13.5f)))+extra;
        if("double".equals(f) || "frosted".equals(f) || "prism".equals(f)) return Math.max(px(12),(int)Math.ceil(px(12.5f)))+extra;
        return Math.max(px(11),(int)Math.ceil(px(11.5f)))+extra;
    }
    private int focusZoomMode() { return focusZoomMode(false); }
    private int focusZoomMode(boolean allApps) { return Math.max(0,Math.min(2,store.number(sk(allApps,"focus_zoom_mode"),1))); }
    private float focusZoomScale(boolean allApps) { return focusZoomScale(allApps,allApps); }
    private float focusZoomScale(boolean cardLayout,boolean scopeAllApps) {
        if(instantFocus(scopeAllApps))return 1f;
        int m=focusZoomMode(scopeAllApps);
        float homeScale=m==0?1.06f:m==2?1.17f:1.12f;
        String style=focusMotionStyle(scopeAllApps);
        if("soft".equals(style)) homeScale=Math.min(homeScale,1.08f);
        else if("silk".equals(style)) homeScale=Math.min(homeScale,1.11f);
        else if("levitate".equals(style)) homeScale=Math.min(1.18f,homeScale+0.015f);
        return cardLayout?Math.min(1.09f,1f+(homeScale-1f)*0.72f):homeScale;
    }
    private String focusZoomName() { return focusZoomName(false); }
    private String focusZoomName(boolean allApps) { int m=focusZoomMode(allApps); return m==0?"Subtle (1.06x)":m==2?"Bold (1.17x)":"Balanced (1.12x)"; }
    private String focusMotionStyleName() { return focusMotionStyleName(false); }
    private String focusMotionStyleName(boolean allApps) {
        String s=focusMotionStyle(allApps);
        for(String[] row:MOTION_STYLE_CATALOG) {
            if(!row[0].startsWith("§") && row[0].equals(s)) return row[1];
        }
        return "Liquid spring";
    }
    private String focusGlassStyleName() { return focusGlassStyleName(false); }
    private String focusGlassStyleName(boolean allApps) {
        String s=focusGlassStyle(allApps);
        return "rim".equals(s)?"Clean rim":"none".equals(s)?"Glow only":"Specular glass";
    }
    private String focusMotionSummary() { return focusMotionSummary(false); }
    private String focusMotionSummary(boolean allApps) {
        return focusMotionStyleName(allApps)+" · "+focusBorderFitName(allApps);
    }
    private static int lerpRgb(int c1,int c2,float t) {
        float u=Math.max(0f,Math.min(1f,t));
        u=1f-(1f-u)*(1f-u);
        int r1=(c1>>16)&0xFF, g1=(c1>>8)&0xFF, b1=c1&0xFF;
        int r2=(c2>>16)&0xFF, g2=(c2>>8)&0xFF, b2=c2&0xFF;
        return 0xFF000000
                |(Math.round(r1+(r2-r1)*u)<<16)
                |(Math.round(g1+(g2-g1)*u)<<8)
                |Math.round(b1+(b2-b1)*u);
    }

    private final class DynamicGlowView extends View {
        private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Matrix matrix=new android.graphics.Matrix();
        private final android.graphics.RectF rectF=new android.graphics.RectF();
        private final float[] hsv=new float[3];
        private int color;
        private boolean oval;
        private float zoomedRadiusPx=1f;
        private int intensityPct=80;
        private android.graphics.RadialGradient cachedShader;
        private int lastW, lastH, lastColor, lastIntensity;
        private float lastZoomR;

        DynamicGlowView(Context ctx,boolean isOval) {
            super(ctx);
            this.oval=isOval;
            setClickable(false); setFocusable(false);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            setLayerType(View.LAYER_TYPE_HARDWARE,null);
        }
        void configure(int col,float zoomedRadPx,int intensity) {
            if(this.color==col && Math.abs(this.zoomedRadiusPx-zoomedRadPx)<0.5f && this.intensityPct==intensity) return;
            this.color=col; this.zoomedRadiusPx=zoomedRadPx; this.intensityPct=intensity;
            cachedShader=null;
            invalidate();
        }
        @Override protected void onDraw(android.graphics.Canvas canvas) {
            if(color==0) return;
            int w=getWidth(), h=getHeight();
            if(w<=0||h<=0) return;
            if(cachedShader==null || w!=lastW || h!=lastH || color!=lastColor || intensityPct!=lastIntensity || Math.abs(zoomedRadiusPx-lastZoomR)>0.5f) {
                lastW=w; lastH=h; lastColor=color; lastIntensity=intensityPct; lastZoomR=zoomedRadiusPx;
                Color.colorToHSV(color,hsv);
                boolean achromatic=hsv[1]<0.08f;
                hsv[1]=achromatic?0f:Math.min(1f,Math.max(0.75f,hsv[1]*1.3f));
                hsv[2]=1.0f;
                int vivid=Color.HSVToColor(hsv);
                int vr=(vivid>>16)&0xFF, vg=(vivid>>8)&0xFF, vb=vivid&0xFF;
                float k=Math.max(0.12f,Math.min(1.25f,intensityPct/80f));
                int cInner=Color.argb(Math.min(255,Math.round(245*k)),Math.min(255,vr+65),Math.min(255,vg+65),Math.min(255,vb+65));
                int cRim=Color.argb(Math.min(255,Math.round(232*k)),Math.min(255,vr+40),Math.min(255,vg+40),Math.min(255,vb+40));
                int cBloom=Color.argb(Math.min(255,Math.round(176*k)),vr,vg,vb);
                int cSoft=Color.argb(Math.min(255,Math.round(84*k)),vr,vg,vb);
                float halfMin=Math.max(1f,Math.min(w,h)/2f);
                float rimStop=Math.max(0.22f,Math.min(0.82f,(zoomedRadiusPx*0.96f)/halfMin));
                float rem=1.0f-rimStop;
                cachedShader=new android.graphics.RadialGradient(0f,0f,1f,
                        new int[]{cInner,cRim,cBloom,cSoft,0x00000000},
                        new float[]{0.0f,rimStop,rimStop+rem*0.30f,rimStop+rem*0.66f,1.0f},
                        android.graphics.Shader.TileMode.CLAMP);
                matrix.reset();
                matrix.setScale(w/2f,h/2f);
                matrix.postTranslate(w/2f,h/2f);
                cachedShader.setLocalMatrix(matrix);
                paint.setShader(cachedShader);
            }
            if(oval) {
                canvas.drawRect(0,0,w,h,paint);
            } else {
                rectF.set(0,0,w,h);
                canvas.drawRoundRect(rectF,px(34),px(34),paint);
            }
        }
    }

    private final class FocusBorderPainter {
        private final android.graphics.Paint back=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint rim=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF baseRect=new android.graphics.RectF();
        private final android.graphics.RectF rect=new android.graphics.RectF();
        private final android.graphics.RectF auxRect=new android.graphics.RectF();
        private final android.graphics.RectF arcBox=new android.graphics.RectF();
        private final android.graphics.Path path=new android.graphics.Path();
        private final android.graphics.Path contourPath=new android.graphics.Path();
        private final android.graphics.PathMeasure pathMeasure=new android.graphics.PathMeasure();
        private final android.graphics.Matrix shaderMatrix=new android.graphics.Matrix();
        private final float[] hsv=new float[3];
        private android.graphics.Shader cachedRimShader;
        private android.graphics.Shader cachedFrostedShader;
        private android.graphics.Shader cachedPrismShader;
        private android.graphics.DashPathEffect cachedDash;
        private int lastW=-1, lastH=-1, lastPad=-1, lastTint, lastAccent;
        private boolean lastContrast;
        private String lastStyle="", lastFit="", lastShape="";
        private float lastDashPerim=-1f;

        FocusBorderPainter() {
            back.setStyle(android.graphics.Paint.Style.STROKE);
            rim.setStyle(android.graphics.Paint.Style.STROKE);
        }

        private void strokeShape(android.graphics.Canvas c,android.graphics.RectF r,float rad,boolean isCircle,android.graphics.Paint p) {
            if(isCircle) c.drawOval(r,p);
            else c.drawRoundRect(r,rad,rad,p);
        }

        private void strokeContour(android.graphics.Canvas c,android.graphics.RectF baseIconRect,float outset,String shape,float cardCornerRad,android.graphics.Paint p) {
            if(!"card".equals(shape) && IconStylingEngine.usesCustomPath(shape)) {
                IconStylingEngine.buildShapePath(shape,baseIconRect,outset,contourPath);
                p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                c.drawPath(contourPath,p);
                return;
            }
            auxRect.set(baseIconRect.left-outset,baseIconRect.top-outset,baseIconRect.right+outset,baseIconRect.bottom+outset);
            float baseMin=Math.min(baseIconRect.width(),baseIconRect.height());
            float baseRad="card".equals(shape)?cardCornerRad:IconStylingEngine.getShapeCornerRadius(shape,baseMin);
            float maxR=Math.min(auxRect.width(),auxRect.height())/2f;
            float rad=Math.min(maxR,Math.max(0f,baseRad+outset));
            boolean isCircle=rad>=maxR-0.5f && Math.abs(auxRect.width()-auxRect.height())<=1f;
            strokeShape(c,auxRect,rad,isCircle,p);
        }

        private float contourPerimeter(android.graphics.RectF baseIconRect,float outset,String shape,float cardCornerRad) {
            if(!"card".equals(shape) && IconStylingEngine.usesCustomPath(shape)) {
                IconStylingEngine.buildShapePath(shape,baseIconRect,outset,contourPath);
                pathMeasure.setPath(contourPath,true);
                return Math.max(1f,pathMeasure.getLength());
            }
            float w=baseIconRect.width()+outset*2f;
            float h=baseIconRect.height()+outset*2f;
            float baseMin=Math.min(baseIconRect.width(),baseIconRect.height());
            float baseRad="card".equals(shape)?cardCornerRad:IconStylingEngine.getShapeCornerRadius(shape,baseMin);
            float maxR=Math.min(w,h)/2f;
            float rad=Math.min(maxR,Math.max(0f,baseRad+outset));
            boolean isCircle=rad>=maxR-0.5f && Math.abs(w-h)<=1f;
            return (float)(isCircle?(Math.PI*(w+h)/2.0):(2.0*(w-2f*rad)+2.0*(h-2f*rad)+2.0*Math.PI*rad));
        }

        private void buildCustomCornerBracketsPath(android.graphics.RectF baseIconRect,float outset,String shape) {
            path.reset();
            IconStylingEngine.buildShapePath(shape,baseIconRect,outset,contourPath);
            pathMeasure.setPath(contourPath,true);
            float len=pathMeasure.getLength();
            if(len<=1f) return;
            int count="hexagon".equals(shape)?6:4;
            float segLen=len*(count==6?0.088f:0.118f);
            float phase="hexagon".equals(shape)?0.025f:"cushion".equals(shape)?0f:0.125f;
            for(int i=0;i<count;i++) {
                float center=((phase+(float)i/count)%1f)*len;
                float start=center-segLen*0.5f;
                float end=center+segLen*0.5f;
                if(start<0f) {
                    pathMeasure.getSegment(len+start,len,path,true);
                    path.rLineTo(0f,0f);
                    pathMeasure.getSegment(0f,end,path,false);
                    path.rLineTo(0f,0f);
                } else if(end>len) {
                    pathMeasure.getSegment(start,len,path,true);
                    path.rLineTo(0f,0f);
                    pathMeasure.getSegment(0f,end-len,path,false);
                    path.rLineTo(0f,0f);
                } else {
                    pathMeasure.getSegment(start,end,path,true);
                    path.rLineTo(0f,0f);
                }
            }
        }

        private void configureRimPaint(android.graphics.Paint p,android.graphics.RectF r,int tintColor,boolean isMoving,boolean contrast,String style,int viewW,int viewH,int pad,String fit) {
            if(isMoving || contrast) {
                p.setShader(null);
                p.setColor(accent());
            } else if("rim".equals(style)) {
                p.setShader(null);
                int rimCol;
                if(tintColor!=0) {
                    int rr=(((tintColor>>16)&0xFF)+510)/3;
                    int gg=(((tintColor>>8)&0xFF)+510)/3;
                    int bb=((tintColor&0xFF)+510)/3;
                    rimCol=0xF2000000|(Math.min(255,rr)<<16)|(Math.min(255,gg)<<8)|Math.min(255,bb);
                } else {
                    rimCol=0xF0FFFFFF;
                }
                p.setColor(rimCol);
            } else {
                int curAccent=accent();
                if(cachedRimShader==null || viewW!=lastW || viewH!=lastH || pad!=lastPad || tintColor!=lastTint
                        || curAccent!=lastAccent || contrast!=lastContrast || !style.equals(lastStyle) || !fit.equals(lastFit)) {
                    int baseBounce=tintColor!=0?tintColor:curAccent;
                    int bounceBright=lerpRgb(baseBounce,0xFFFFFFFF,0.35f);
                    int midSoft=lerpRgb(baseBounce,0xFFFFFFFF,0.72f);
                    cachedRimShader=new android.graphics.LinearGradient(
                            r.left,r.top,r.right,r.bottom,
                            new int[]{
                                    0xFCFFFFFF,
                                    (midSoft&0x00FFFFFF)|0xDE000000,
                                    (midSoft&0x00FFFFFF)|0xB8000000,
                                    (bounceBright&0x00FFFFFF)|0xEC000000,
                                    0xF2FFFFFF
                            },
                            RIM_STOPS_5,
                            android.graphics.Shader.TileMode.CLAMP);
                }
                p.setShader(cachedRimShader);
            }
        }

        private void buildCornerBracketsPath(android.graphics.RectF r,float rad) {
            path.reset();
            float L=r.left, T=r.top, R=r.right, B=r.bottom;
            float flatW=Math.max(0f,r.width()-2f*rad);
            float flatH=Math.max(0f,r.height()-2f*rad);
            float armX=Math.min(px(20f),flatW*0.23f);
            float armY=Math.min(px(18f),flatH*0.23f);
            float d=rad*2f;

            // Top-left
            path.moveTo(L,T+rad+armY);
            if(armY>0.5f) path.lineTo(L,T+rad);
            if(rad>0.5f) { arcBox.set(L,T,L+d,T+d); path.arcTo(arcBox,180f,90f,false); }
            if(armX>0.5f) path.lineTo(L+rad+armX,T);

            // Top-right
            path.moveTo(R-rad-armX,T);
            if(armX>0.5f) path.lineTo(R-rad,T);
            if(rad>0.5f) { arcBox.set(R-d,T,R,T+d); path.arcTo(arcBox,270f,90f,false); }
            if(armY>0.5f) path.lineTo(R,T+rad+armY);

            // Bottom-right
            path.moveTo(R,B-rad-armY);
            if(armY>0.5f) path.lineTo(R,B-rad);
            if(rad>0.5f) { arcBox.set(R-d,B-d,R,B); path.arcTo(arcBox,0f,90f,false); }
            if(armX>0.5f) path.lineTo(R-rad-armX,B);

            // Bottom-left
            path.moveTo(L+rad+armX,B);
            if(armX>0.5f) path.lineTo(L+rad,B);
            if(rad>0.5f) { arcBox.set(L,B-d,L+d,B); path.arcTo(arcBox,90f,90f,false); }
            if(armY>0.5f) path.lineTo(L,B-rad-armY);
        }

        void draw(android.graphics.Canvas c,int viewW,int viewH,int pad,boolean iconShape,float cardCornerRad,int tintColor,boolean isMoving) {
            draw(c,viewW,viewH,pad,iconShape,cardCornerRad,tintColor,isMoving,false);
        }

        void draw(android.graphics.Canvas c,int viewW,int viewH,int pad,boolean iconShape,float cardCornerRad,int tintColor,boolean isMoving,boolean scopeAllApps) {
            String style=focusGlassStyle(scopeAllApps);
            if(!isMoving && "none".equals(style)) return;
            if(viewW<=0 || viewH<=0) return;
            float iconW=viewW-pad*2f;
            float iconH=viewH-pad*2f;
            if(iconW<=0f || iconH<=0f) return;

            boolean contrast=store.flag("contrast");
            String fit=isMoving?"spaced":focusBorderFit(scopeAllApps);
            String shape=iconShape?iconShapeKey(scopeAllApps):"card";
            boolean customPath=!"card".equals(shape) && IconStylingEngine.usesCustomPath(shape);
            baseRect.set(pad,pad,viewW-pad,viewH-pad);
            float iconRad=iconShape?iconShapeRadius(iconW,iconH,scopeAllApps):cardCornerRad;
            int curAccent=accent();
            boolean cacheDirty=(viewW!=lastW || viewH!=lastH || pad!=lastPad || tintColor!=lastTint
                    || curAccent!=lastAccent || contrast!=lastContrast || !style.equals(lastStyle) || !fit.equals(lastFit) || !shape.equals(lastShape));

            back.setPathEffect(null);
            rim.setPathEffect(null);
            back.setStrokeCap(android.graphics.Paint.Cap.BUTT);
            back.setStrokeJoin(customPath?android.graphics.Paint.Join.ROUND:android.graphics.Paint.Join.MITER);
            rim.setStrokeCap(android.graphics.Paint.Cap.BUTT);
            rim.setStrokeJoin(customPath?android.graphics.Paint.Join.ROUND:android.graphics.Paint.Join.MITER);
            back.setStyle(android.graphics.Paint.Style.STROKE);
            rim.setStyle(android.graphics.Paint.Style.STROKE);
            back.setShader(null);
            rim.setShader(null);

            if("pill".equals(fit)) {
                float pillW=Math.min(px(64f),Math.max(px(28f),iconW*0.36f));
                float pillH=Math.max(3.5f,px(contrast?5f:4.4f));
                float cx=viewW/2f;
                float cy=viewH-pad+px(7.5f);
                float halfW=pillW/2f, halfH=pillH/2f;
                float darkPad=Math.max(1.2f,px(1.5f));
                back.setStyle(android.graphics.Paint.Style.FILL);
                back.setColor(0x78000000);
                auxRect.set(cx-halfW-darkPad,cy-halfH-darkPad,cx+halfW+darkPad,cy+halfH+darkPad);
                c.drawRoundRect(auxRect,halfH+darkPad,halfH+darkPad,back);

                rim.setStyle(android.graphics.Paint.Style.FILL);
                rect.set(cx-halfW,cy-halfH,cx+halfW,cy+halfH);
                configureRimPaint(rim,rect,tintColor,false,contrast,style,viewW,viewH,pad,fit);
                c.drawRoundRect(rect,halfH,halfH,rim);
                rim.setShader(null);
            } else if("double".equals(fit)) {
                // Inner tight contour right around icon edge
                float innerW=Math.max(1.2f,px(1.35f));
                float innerOutset=px(0.8f);
                back.setStrokeWidth(innerW+px(1.8f));
                back.setColor(0x64000000);
                strokeContour(c,baseRect,innerOutset,shape,cardCornerRad,back);
                rim.setStrokeWidth(innerW);
                rim.setColor(contrast?curAccent:0xCCFFFFFF);
                strokeContour(c,baseRect,innerOutset,shape,cardCornerRad,rim);

                // Outer spaced halo ring
                float outerW=Math.max(1.8f,px(contrast?2.8f:2.2f));
                float outerGap=iconShape?px(5.5f):px(4.5f);
                float outerOutset=outerGap+outerW/2f;
                float outerInset=pad-outerOutset;
                rect.set(outerInset,outerInset,viewW-outerInset,viewH-outerInset);

                back.setStrokeWidth(outerW+px(2.0f));
                back.setColor(0x5A000000);
                strokeContour(c,baseRect,outerOutset,shape,cardCornerRad,back);
                rim.setStrokeWidth(outerW);
                configureRimPaint(rim,rect,tintColor,false,contrast,style,viewW,viewH,pad,fit);
                strokeContour(c,baseRect,outerOutset,shape,cardCornerRad,rim);
                rim.setShader(null);
            } else if("frosted".equals(fit)) {
                float bandW=iconShape?px(6.5f):px(5.5f);
                float bandStart=px(0.6f);
                float bandCenter=bandStart+bandW/2f;
                float bandInset=pad-bandCenter;
                rect.set(bandInset,bandInset,viewW-bandInset,viewH-bandInset);

                // Soft dark outer contrast shadow beneath translucent glass mat
                back.setStrokeWidth(bandW+px(2.4f));
                back.setColor(0x4A000000);
                strokeContour(c,baseRect,bandCenter,shape,cardCornerRad,back);

                // Translucent liquid glass mat band
                if(cachedFrostedShader==null || cacheDirty) {
                    int baseTint=tintColor!=0?tintColor:curAccent;
                    int softTint=lerpRgb(baseTint,0xFFFFFFFF,0.62f);
                    cachedFrostedShader=new android.graphics.LinearGradient(
                            rect.left,rect.top,rect.right,rect.bottom,
                            new int[]{0x74FFFFFF,(softTint&0x00FFFFFF)|0x48000000,(softTint&0x00FFFFFF)|0x5E000000},
                            new float[]{0f,0.52f,1f},
                            android.graphics.Shader.TileMode.CLAMP);
                }
                rim.setStrokeWidth(bandW);
                rim.setShader(cachedFrostedShader);
                strokeContour(c,baseRect,bandCenter,shape,cardCornerRad,rim);
                rim.setShader(null);

                // Delicate inner glass lip
                rim.setStrokeWidth(Math.max(1f,px(1.0f)));
                rim.setColor(0x5AFFFFFF);
                strokeContour(c,baseRect,bandStart,shape,cardCornerRad,rim);

                // Crisp outer specular rim
                float outerEdge=bandStart+bandW;
                float outerInset=pad-outerEdge;
                rect.set(outerInset,outerInset,viewW-outerInset,viewH-outerInset);
                rim.setStrokeWidth(Math.max(1.4f,px(contrast?2.6f:1.6f)));
                configureRimPaint(rim,rect,tintColor,false,contrast,style,viewW,viewH,pad,fit);
                strokeContour(c,baseRect,outerEdge,shape,cardCornerRad,rim);
                rim.setShader(null);
            } else if("neon".equals(fit)) {
                int rawCol=contrast?curAccent:(tintColor!=0?tintColor:curAccent);
                Color.colorToHSV(rawCol,hsv);
                boolean achromatic=hsv[1]<0.10f;
                hsv[1]=achromatic?0f:Math.min(1f,Math.max(0.84f,hsv[1]*1.25f));
                hsv[2]=1f;
                int vivid=Color.HSVToColor(hsv);
                int vividRgb=vivid&0x00FFFFFF;

                float gap=iconShape?px(3.8f):px(3.0f);
                float centerOutset=gap+px(1.6f);

                if(achromatic) {
                    back.setStrokeWidth(px(5.2f));
                    back.setColor(0x48000000);
                    strokeContour(c,baseRect,centerOutset,shape,cardCornerRad,back);
                }
                // Multi-pass hardware-safe neon bloom
                rim.setStrokeWidth(px(11.5f));
                rim.setColor(0x2A000000|vividRgb);
                strokeContour(c,baseRect,centerOutset,shape,cardCornerRad,rim);

                rim.setStrokeWidth(px(7.0f));
                rim.setColor(0x5C000000|vividRgb);
                strokeContour(c,baseRect,centerOutset,shape,cardCornerRad,rim);

                rim.setStrokeWidth(px(3.8f));
                rim.setColor(0xCC000000|vividRgb);
                strokeContour(c,baseRect,centerOutset,shape,cardCornerRad,rim);

                int coreCol=lerpRgb(vivid,0xFFFFFFFF,0.78f);
                rim.setStrokeWidth(Math.max(1.4f,px(1.7f)));
                rim.setColor(0xFA000000|(coreCol&0x00FFFFFF));
                strokeContour(c,baseRect,centerOutset,shape,cardCornerRad,rim);
            } else if("corners".equals(fit)) {
                float rimW=Math.max(2.6f,px(contrast?3.6f:3.1f));
                float gap=iconShape?px(5.0f):px(4.0f);
                float centerOutset=gap+rimW/2f;
                float inset=pad-centerOutset;
                rect.set(inset,inset,viewW-inset,viewH-inset);

                back.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                back.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                rim.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                rim.setStrokeJoin(android.graphics.Paint.Join.ROUND);

                back.setStrokeWidth(rimW+Math.max(2.2f,px(2.4f)));
                back.setColor(0x6E000000);
                rim.setStrokeWidth(rimW);
                configureRimPaint(rim,rect,tintColor,false,contrast,style,viewW,viewH,pad,fit);

                if(customPath) {
                    buildCustomCornerBracketsPath(baseRect,centerOutset,shape);
                    c.drawPath(path,back);
                    c.drawPath(path,rim);
                } else {
                    float maxRad=Math.min(rect.width(),rect.height())/2f;
                    float rad=Math.min(maxRad,Math.max(0f,iconRad+centerOutset));
                    boolean isCircle=rad>=maxRad-0.5f && Math.abs(rect.width()-rect.height())<=1f;
                    if(isCircle) {
                        float[] starts={22f,112f,202f,292f};
                        for(float s:starts) c.drawArc(rect,s,46f,false,back);
                        for(float s:starts) c.drawArc(rect,s,46f,false,rim);
                    } else {
                        buildCornerBracketsPath(rect,rad);
                        c.drawPath(path,back);
                        c.drawPath(path,rim);
                    }
                }
                rim.setShader(null);
            } else if("dashed".equals(fit)) {
                float rimW=Math.max(2f,px(contrast?3.2f:2.6f));
                float gap=iconShape?px(4.5f):px(3.5f);
                float centerOutset=gap+rimW/2f;
                float inset=pad-centerOutset;
                rect.set(inset,inset,viewW-inset,viewH-inset);

                float perim=contourPerimeter(baseRect,centerOutset,shape,cardCornerRad);
                if(cachedDash==null || Math.abs(perim-lastDashPerim)>1f || !shape.equals(lastShape)) {
                    lastDashPerim=perim;
                    int div="hexagon".equals(shape)?6:4;
                    int count=Math.max(12,((int)Math.round(perim/Math.max(10f,px(18f)))/div)*div);
                    if(count<12) count=12;
                    float seg=perim/count;
                    float on=seg*0.54f;
                    float off=Math.max(2f,seg-on);
                    cachedDash=new android.graphics.DashPathEffect(new float[]{on,off},on*0.5f);
                }
                back.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                rim.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                back.setPathEffect(cachedDash);
                rim.setPathEffect(cachedDash);

                back.setStrokeWidth(rimW+Math.max(2f,px(2.2f)));
                back.setColor(0x68000000);
                strokeContour(c,baseRect,centerOutset,shape,cardCornerRad,back);

                rim.setStrokeWidth(rimW);
                configureRimPaint(rim,rect,tintColor,false,contrast,style,viewW,viewH,pad,fit);
                strokeContour(c,baseRect,centerOutset,shape,cardCornerRad,rim);
                rim.setShader(null);
                back.setPathEffect(null);
                rim.setPathEffect(null);
            } else if("prism".equals(fit)) {
                float rimW=Math.max(2.4f,px(contrast?3.4f:3.0f));
                float gap=iconShape?px(4.5f):px(3.5f);
                float centerOutset=gap+rimW/2f;
                float inset=pad-centerOutset;
                rect.set(inset,inset,viewW-inset,viewH-inset);

                back.setStrokeWidth(rimW+Math.max(2.2f,px(2.4f)));
                back.setColor(0x6E000000);
                strokeContour(c,baseRect,centerOutset,shape,cardCornerRad,back);

                rim.setStrokeWidth(rimW);
                if(contrast) {
                    rim.setColor(curAccent);
                } else {
                    if(cachedPrismShader==null || cacheDirty) {
                        android.graphics.SweepGradient sg=new android.graphics.SweepGradient(
                                rect.centerX(),rect.centerY(),
                                new int[]{0xFF9BE7FF,0xFFC5B4FF,0xFFFFB0D8,0xFFFFD89B,0xFFA4F5D8,0xFF9BE7FF},
                                null);
                        shaderMatrix.reset();
                        shaderMatrix.setRotate(-45f,rect.centerX(),rect.centerY());
                        sg.setLocalMatrix(shaderMatrix);
                        cachedPrismShader=sg;
                    }
                    rim.setShader(cachedPrismShader);
                }
                strokeContour(c,baseRect,centerOutset,shape,cardCornerRad,rim);
                rim.setShader(null);
            } else {
                // Default "spaced" concentric or "flush" hairline (and arrange/move mode)
                boolean spaced=!"flush".equals(fit);
                float rimW=isMoving?Math.max(4f,px(4.2f)):Math.max(2f,px(contrast?3.2f:2.6f));
                float gap=spaced?(iconShape?px(4.5f):px(3.5f)):0f;
                float centerOutset=spaced?(gap+rimW/2f):(rimW*0.4f);
                float inset=pad-centerOutset;
                rect.set(inset,inset,viewW-inset,viewH-inset);

                float backExtra=spaced?Math.max(2f,px(2.2f)):Math.max(2.2f,px(2.6f));
                back.setStrokeWidth(rimW+backExtra);
                back.setColor(spaced?0x62000000:0x86000000);
                strokeContour(c,baseRect,centerOutset,shape,cardCornerRad,back);

                rim.setStrokeWidth(rimW);
                configureRimPaint(rim,rect,tintColor,isMoving,contrast,style,viewW,viewH,pad,fit);
                strokeContour(c,baseRect,centerOutset,shape,cardCornerRad,rim);
                rim.setShader(null);
            }

            if(cacheDirty) {
                lastW=viewW; lastH=viewH; lastPad=pad; lastTint=tintColor;
                lastAccent=curAccent; lastContrast=contrast; lastStyle=style; lastFit=fit; lastShape=shape;
            }
        }
    }

    private final class TravellingGlassView extends View {
        private final FocusBorderPainter painter=new FocusBorderPainter();
        private final boolean oval;
        private final boolean scopeAllApps;
        private float cardCornerRadius;
        private int padPx;
        private int tintColor;

        TravellingGlassView(Context ctx,boolean isOval,boolean allApps) {
            super(ctx);
            this.oval=isOval;
            this.scopeAllApps=allApps;
            this.cardCornerRadius=px(24);
            this.padPx=px(6);
            setClickable(false); setFocusable(false);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            setLayerType(View.LAYER_TYPE_HARDWARE,null);
        }
        void configure(int color,int pad,float cardCornerPx) {
            if(this.tintColor==color && this.padPx==pad && Math.abs(this.cardCornerRadius-cardCornerPx)<0.5f) return;
            this.tintColor=color;
            this.padPx=pad;
            this.cardCornerRadius=cardCornerPx;
            invalidate();
        }
        @Override protected void onDraw(android.graphics.Canvas c) {
            painter.draw(c,getWidth(),getHeight(),padPx,oval,cardCornerRadius,tintColor,false,scopeAllApps);
        }
    }

    private final class SpringStage implements Choreographer.FrameCallback {
        final FrameLayout host;
        final View contentChild;
        final DynamicGlowView glowView;
        final TravellingGlassView glassView;
        final boolean oval;
        final boolean scopeAllApps;
        View activeSlot;
        View activePicture;
        float cx, cy, vx, vy, targetX, targetY;
        int startColor, targetColor, currentColor;
        float colorT=1f;
        int glowW, glowH, glassW, glassH, glassPad;
        float zoomedR=1f, glassCardCorner;
        boolean shown, running;
        boolean glowActiveNow;
        long lastFrameNanos;
        int overrideSpeedPct=-1;
        float idlePhase;
        boolean detentLocked;
        float detentTimer, detentScale=1f;

        SpringStage(View content,boolean isOval) {
            this(content,isOval,false);
        }
        SpringStage(View content,boolean isOval,boolean allApps) {
            this.contentChild=content;
            this.oval=isOval;
            this.scopeAllApps=allApps;
            this.glowView=new DynamicGlowView(MainActivity.this,isOval);
            this.glassView=new TravellingGlassView(MainActivity.this,isOval,allApps);
            this.glowView.setAlpha(0f);
            this.glassView.setAlpha(0f);
            this.glassView.setElevation(px(24));
            this.glassView.setCameraDistance(cameraDistPx());
            this.host=new FrameLayout(MainActivity.this) {
                @Override protected void onMeasure(int widthMeasureSpec,int heightMeasureSpec) {
                    contentChild.measure(widthMeasureSpec,heightMeasureSpec);
                    int cw=contentChild.getMeasuredWidth(), ch=contentChild.getMeasuredHeight();
                    ViewGroup.LayoutParams glp=glowView.getLayoutParams();
                    glowView.measure(MeasureSpec.makeMeasureSpec(Math.max(0,glp.width),MeasureSpec.EXACTLY),
                            MeasureSpec.makeMeasureSpec(Math.max(0,glp.height),MeasureSpec.EXACTLY));
                    ViewGroup.LayoutParams slp=glassView.getLayoutParams();
                    glassView.measure(MeasureSpec.makeMeasureSpec(Math.max(0,slp.width),MeasureSpec.EXACTLY),
                            MeasureSpec.makeMeasureSpec(Math.max(0,slp.height),MeasureSpec.EXACTLY));
                    setMeasuredDimension(cw,ch);
                }
                @Override protected void onDetachedFromWindow() {
                    stop();
                    super.onDetachedFromWindow();
                }
            };
            host.setClipChildren(false);
            host.setClipToPadding(false);
            host.addView(glowView,new FrameLayout.LayoutParams(0,0));
            host.addView(contentChild,new FrameLayout.LayoutParams(-1,-2));
            host.addView(glassView,new FrameLayout.LayoutParams(0,0));
        }

        void onTileFocused(View tile,View iconSlot,int tileW,int tileH,int glowCol) {
            activeSlot=iconSlot;
            if(!springFocusActive(scopeAllApps)) { hideImmediate(); return; }
            if(iconSlot.getWidth()<=0 || host.getWidth()<=0) {
                iconSlot.post(()->{ if(!destroyed && tile.isFocused() && activeSlot==iconSlot) commitTarget(iconSlot,tileW,tileH,glowCol); });
            } else {
                commitTarget(iconSlot,tileW,tileH,glowCol);
            }
        }

        void commitTarget(View iconSlot,int tileW,int tileH,int glowCol) {
            int lx=0, ly=0;
            View cur=iconSlot;
            while(cur!=null && cur!=host) {
                lx+=cur.getLeft();
                ly+=cur.getTop();
                ViewParent vp=cur.getParent();
                cur=(vp instanceof View)?(View)vp:null;
            }
            float zoom=focusZoomScale(!oval,scopeAllApps);
            float liftY=focusLift(scopeAllApps);
            float tx=lx+tileW/2f;
            float ty=ly+tileH/2f+liftY;

            int zw=Math.round(tileW*zoom), zh=Math.round(tileH*zoom);
            int pad=focusBorderViewPadding(oval,scopeAllApps);
            int newGlassW=zw+pad*2, newGlassH=zh+pad*2;
            int rawRad=glowRadiusSetting(scopeAllApps);
            int spread=px(!oval?Math.round(rawRad*0.68f):rawRad);
            int newGlowW=Math.round(zw+spread*2.3f), newGlowH=Math.round(zh+spread*2.3f);
            zoomedR=Math.min(zw,zh)/2f;
            glassPad=pad;
            glassCardCorner=px(22)*zoom;

            if(newGlassW!=glassW || newGlassH!=glassH || newGlowW!=glowW || newGlowH!=glowH) {
                glassW=newGlassW; glassH=newGlassH;
                glowW=newGlowW; glowH=newGlowH;
                glassView.setLayoutParams(new FrameLayout.LayoutParams(glassW,glassH));
                glowView.setLayoutParams(new FrameLayout.LayoutParams(glowW,glowH));
            }
            boolean glowEnabled=ambientGlowEnabled(scopeAllApps) && !backgroundGlow() && glowCol!=0;
            glowActiveNow=glowEnabled;

            View nextPic=null;
            if(iconSlot instanceof ViewGroup) {
                ViewGroup sg=(ViewGroup)iconSlot;
                for(int i=0;i<sg.getChildCount();i++) {
                    View ch=sg.getChildAt(i);
                    if("tile_picture".equals(ch.getTag())) { nextPic=ch; break; }
                }
            }
            if(activePicture!=null && activePicture!=nextPic) {
                activePicture=null;
            }
            activePicture=nextPic;
            idlePhase=0f;
            detentLocked=false;
            detentTimer=0f;
            detentScale=1f;

            targetX=tx; targetY=ty;
            String motionNow=focusMotionStyle(scopeAllApps);
            if(!shown || glassView.getAlpha()<0.08f) {
                stop();
                cx=tx; cy=ty; vx=0f; vy=0f;
                currentColor=targetColor=startColor=glowCol;
                colorT=1f;
                glowView.configure(glowCol,zoomedR,glowIntensity(scopeAllApps));
                glassView.configure(glowCol,glassPad,glassCardCorner);
                applyTranslations();
                glassView.animate().cancel();
                glassView.setScaleX(0.92f); glassView.setScaleY(0.92f);
                glassView.animate().alpha("none".equals(focusGlassStyle(scopeAllApps))?0f:1f).scaleX(1f).scaleY(1f).setDuration(175).start();
                glowView.animate().cancel();
                if(glowEnabled) {
                    glowView.setScaleX(0.90f); glowView.setScaleY(0.90f);
                    glowView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).start();
                } else {
                    glowView.setAlpha(0f);
                }
                shown=true;
                if("levitate".equals(motionNow)) startSpring();
            } else {
                glassView.animate().cancel();
                glassView.setScaleX(1f); glassView.setScaleY(1f);
                glassView.setAlpha("none".equals(focusGlassStyle(scopeAllApps))?0f:1f);
                glowView.animate().cancel();
                glowView.setScaleX(1f); glowView.setScaleY(1f);
                if(glowEnabled) {
                    if(glowView.getAlpha()<0.96f) glowView.animate().alpha(1f).setDuration(150).start();
                    else glowView.setAlpha(1f);
                } else {
                    glowView.animate().alpha(0f).setDuration(140).start();
                }
                if(glowCol!=0) {
                    startColor=(currentColor!=0)?currentColor:glowCol;
                    targetColor=glowCol;
                    if(startColor==targetColor) {
                        currentColor=glowCol; colorT=1f;
                        if(glowEnabled) glowView.configure(glowCol,zoomedR,glowIntensity(scopeAllApps));
                        glassView.configure(glowCol,glassPad,glassCardCorner);
                    } else {
                        colorT=0f;
                    }
                } else {
                    targetColor=0; currentColor=0; colorT=1f;
                    glassView.configure(0,glassPad,glassCardCorner);
                }
                if(store.flag(sk(scopeAllApps,"focus_kinetic_momentum"), true)) {
                    float distX = tx - cx;
                    float distY = ty - cy;
                    float mult = "whip".equals(motionNow)?2.25f:"silk".equals(motionNow)?0.70f:"detent".equals(motionNow)?1.45f:1.80f;
                    float cap = "whip".equals(motionNow)?780f:"silk".equals(motionNow)?240f:"detent".equals(motionNow)?540f:600f;
                    if(Math.abs(distX) > 1f) {
                        vx += Math.signum(distX) * Math.min(cap, Math.abs(distX) * mult);
                    }
                    if(Math.abs(distY) > 1f) {
                        vy += Math.signum(distY) * Math.min(cap * 0.75f, Math.abs(distY) * mult * 0.85f);
                    }
                }
                startSpring();
            }
        }

        void onTileUnfocused(View tile,View iconSlot) {
            host.post(()->{
                if(destroyed) return;
                if(activeSlot==iconSlot && !tile.isFocused()) {
                    stop();
                    activeSlot=null;
                    activePicture=null;
                    idlePhase=0f;
                    detentTimer=0f; detentScale=1f;
                    glassView.setRotation(0f); glassView.setRotationX(0f); glassView.setRotationY(0f);
                    glassView.animate().alpha(0f).scaleX(0.95f).scaleY(0.95f).setDuration(140)
                            .withEndAction(()->{ if(activeSlot==null) shown=false; }).start();
                    glowView.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(140).start();
                }
            });
        }

        void hideImmediate() {
            stop();
            shown=false; activeSlot=null; activePicture=null;
            idlePhase=0f; detentTimer=0f; detentScale=1f;
            glassView.animate().cancel(); glowView.animate().cancel();
            glassView.setScaleX(1f); glassView.setScaleY(1f);
            glassView.setRotation(0f); glassView.setRotationX(0f); glassView.setRotationY(0f);
            glowView.setScaleX(1f); glowView.setScaleY(1f);
            glassView.setAlpha(0f); glowView.setAlpha(0f);
        }

        private void applyTranslations() {
            String motion=focusMotionStyle(scopeAllApps);
            float gx=cx-glassW/2f, gy=cy-glassH/2f;
            float glx=cx-glowW/2f, gly=cy-glowH/2f;
            float sx=1f, sy=1f, rot=0f, rotX=0f, rotY=0f;
            float glowSc=1f, glowAl=-1f;

            if("tilt".equals(motion)) {
                rotY=Math.max(-7.5f,Math.min(7.5f,vx*0.0055f));
                rotX=Math.max(-6.5f,Math.min(6.5f,-vy*0.0055f));
            } else if("mercury".equals(motion)) {
                float nvx=Math.min(1f,Math.abs(vx)/2100f);
                float nvy=Math.min(1f,Math.abs(vy)/2100f);
                sx=1f+nvx*0.17f-nvy*0.07f;
                sy=1f+nvy*0.17f-nvx*0.07f;
            } else if("silk".equals(motion)) {
                float spd=Math.min(1f,(float)Math.hypot(vx,vy)/1800f);
                glowSc=1.06f+spd*0.06f;
            } else if("arc".equals(motion)) {
                float spd=(float)Math.hypot(vx,vy);
                float maxLoft=px(20);
                float loft=Math.min(maxLoft,spd*0.0105f);
                float frac=loft/Math.max(1f,maxLoft);
                gy-=loft;
                gly-=loft*0.70f;
                sx=1f+frac*0.048f;
                sy=1f+frac*0.048f;
            } else if("detent".equals(motion)) {
                sx=detentScale;
                sy=detentScale;
            } else if("levitate".equals(motion)) {
                float bob=(float)Math.sin(idlePhase)*px(2.4f);
                float breath=0.5f-0.5f*(float)Math.cos(idlePhase);
                gy+=bob;
                gly+=bob;
                glowSc=1.01f+breath*0.055f;
                glowAl=0.90f+breath*0.10f;
                if(activePicture!=null && Math.abs(vx)<2f && Math.abs(vy)<2f && idlePhase>0.01f) {
                    activePicture.setTranslationY(focusLift(scopeAllApps)+bob);
                }
            } else if("whip".equals(motion)) {
                rot=Math.max(-4.2f,Math.min(4.2f,vx*0.0022f));
                float wStretch=Math.min(0.085f,Math.abs(vx)/3000f);
                sx=1f+wStretch;
                sy=1f-wStretch*0.22f;
            } else if("magnetic".equals(motion)) {
                float stretch=Math.min(.16f,Math.abs(targetX-cx)/Math.max(1,glassW)*.14f);
                sx=1f+stretch; sy=1f-stretch*.3f;
            }

            glowView.setTranslationX(glx);
            glowView.setTranslationY(gly);
            glowView.setScaleX(glowSc);
            glowView.setScaleY(glowSc);
            if(glowAl>=0f && glowActiveNow && glowView.getAlpha()>0.25f) {
                glowView.setAlpha(glowAl);
            }
            glassView.setTranslationX(gx);
            glassView.setTranslationY(gy);
            glassView.setScaleX(sx);
            glassView.setScaleY(sy);
            glassView.setRotation(rot);
            glassView.setRotationX(rotX);
            glassView.setRotationY(rotY);
        }

        private void startSpring() {
            if(!running) {
                running=true;
                lastFrameNanos=0L;
                Choreographer.getInstance().postFrameCallback(this);
            }
        }

        void stop() {
            if(running) {
                running=false;
                Choreographer.getInstance().removeFrameCallback(this);
            }
        }

        @Override public void doFrame(long frameTimeNanos) {
            if(!running || destroyed) { running=false; return; }
            float dt=lastFrameNanos==0L?0.016f:Math.min(0.034f,Math.max(0.001f,(frameTimeNanos-lastFrameNanos)*1e-9f));
            lastFrameNanos=frameTimeNanos;

            String motion=focusMotionStyle(scopeAllApps);
            boolean kinetic=store.flag(sk(scopeAllApps,"focus_kinetic_momentum"), true);
            int speedPct=overrideSpeedPct>0?overrideSpeedPct:focusSpringSpeed(scopeAllApps);
            float speedFactor=(float)Math.pow(speedPct/100.0,1.45);
            float[] sp=springPhysicsParams(motion,kinetic,speedFactor);
            float stiffness=sp[0];
            float zeta=sp[1];
            float damping=2f*zeta*(float)Math.sqrt(stiffness);

            int steps=Math.max(1,(int)Math.ceil(dt/0.008f));
            float h=dt/steps;
            for(int i=0;i<steps;i++) {
                float ax=-stiffness*(cx-targetX)-damping*vx;
                float ay=-stiffness*(cy-targetY)-damping*vy;
                vx+=ax*h; vy+=ay*h;
                cx+=vx*h; cy+=vy*h;
            }

            if("detent".equals(motion)) {
                float dist=(float)Math.hypot(targetX-cx,targetY-cy);
                if(!detentLocked && dist<Math.max(px(14),glassW*0.14f)) {
                    detentLocked=true;
                    detentTimer=0.095f;
                }
                if(detentTimer>0f) {
                    detentTimer=Math.max(0f,detentTimer-dt);
                    float p=detentTimer/0.095f;
                    detentScale=1f-(float)Math.sin(p*Math.PI)*0.026f;
                } else {
                    detentScale=1f;
                }
            }

            if(colorT<1f && targetColor!=0) {
                colorT=Math.min(1f,colorT+dt/0.18f);
                currentColor=lerpRgb(startColor,targetColor,colorT);
                if(ambientGlowEnabled(scopeAllApps) && !backgroundGlow()) {
                    glowView.configure(currentColor,zoomedR,glowIntensity(scopeAllApps));
                }
                glassView.configure(currentColor,glassPad,glassCardCorner);
            }

            boolean posSettled=Math.abs(cx-targetX)<0.35f && Math.abs(cy-targetY)<0.35f
                    && Math.abs(vx)<3f && Math.abs(vy)<3f;
            if(posSettled && colorT>=1f) {
                cx=targetX; cy=targetY; vx=0f; vy=0f;
                if("levitate".equals(motion) && shown && activeSlot!=null) {
                    idlePhase+=dt*1.95f;
                    if(idlePhase>(float)(Math.PI*2.0)) idlePhase-=(float)(Math.PI*2.0);
                    applyTranslations();
                    Choreographer.getInstance().postFrameCallback(this);
                } else if("detent".equals(motion) && detentTimer>0f) {
                    applyTranslations();
                    Choreographer.getInstance().postFrameCallback(this);
                } else {
                    detentScale=1f;
                    applyTranslations();
                    running=false;
                }
            } else {
                applyTranslations();
                if(this==homeSpringStage && glassRefractionEnabled()) refreshIconGlassSurfaces();
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    }

    private View appTile(String pkg,int width,int height,boolean allApps) {
        return appTile(pkg,width,height,allApps,false,allApps);
    }
    private View appTile(String pkg,int width,int height,boolean allApps,boolean recent) {
        return appTile(pkg,width,height,allApps,recent,allApps);
    }
    private View appTile(String pkg,int width,int height,boolean allApps,boolean recent,boolean scopeAllApps) {
        LinearLayout tile=new LinearLayout(this); tile.setOrientation(LinearLayout.VERTICAL);
        tile.setSoundEffectsEnabled(!muteSystem());
        tile.setId(View.generateViewId()); tile.setTag(pkg); tile.setFocusable(true); tile.setClickable(true);
        tile.setFocusableInTouchMode(true);
        tile.setClipChildren(false);tile.setClipToPadding(false);
        final int appColor=extractAppColor(pkg);
        final int glowColor=resolveGlowColor(pkg,scopeAllApps);
        final int surfaceTint=glowColor!=0?glowColor:appColor;

        FrameLayout iconSlot=new FrameLayout(this);
        iconSlot.setClipChildren(false);iconSlot.setClipToPadding(false);

        int rawRad=glowRadiusSetting(scopeAllApps);
        int spread=px(allApps?Math.round(rawRad*0.68f):rawRad);
        float baseR=Math.min(width,height)/2f;
        View glow=new View(this);
        glow.setTag("tile_glow");
        glow.setBackground(iconGlowDrawable(glowColor,!allApps,baseR,spread,glowIntensity(scopeAllApps)));
        glow.setAlpha(0f);
        glow.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams glowLp=new FrameLayout.LayoutParams(width+spread*2,height+spread*2);
        glowLp.leftMargin=-spread; glowLp.topMargin=-spread;
        iconSlot.addView(glow,glowLp);

        String artwork=store.value("art."+pkg,"");
        final String tileShape=iconShapeKey(scopeAllApps);
        final boolean tileCustomPath=!allApps && IconStylingEngine.usesCustomPath(tileShape);
        final boolean tileFrameless=!allApps && IconStylingEngine.isFrameless(tileShape);
        final boolean tileLandscape=!allApps && "landscape".equals(tileShape);
        AppCatalog.Artwork appArt=catalog.artwork(pkg,recent?false:allApps?store.flag("icon."+pkg):tileLandscape?false:!store.flag("home_banner."+pkg));
        final boolean bannerStyle=!artwork.isEmpty()||appArt.banner;
        final boolean useLiveBevel=!allApps&&!tileFrameless&&artwork.isEmpty()&&IconStylingEngine.usesGlassPlate(iconConfig(scopeAllApps));

        FrameLayout picture=new FrameLayout(this) {
            private final Drawable liveBevel=useLiveBevel?iconBevelRefractionDrawable(this,scopeAllApps):null;
            private final android.graphics.Path clipPath=tileCustomPath?new android.graphics.Path():null;
            private final android.graphics.RectF clipRect=tileCustomPath?new android.graphics.RectF():null;
            @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
                boolean clipped=tileCustomPath && getWidth()>0 && getHeight()>0;
                if(clipped) {
                    canvas.save();
                    clipRect.set(0,0,getWidth(),getHeight());
                    IconStylingEngine.buildShapePath(tileShape,clipRect,0f,clipPath);
                    canvas.clipPath(clipPath);
                }
                if(liveBevel!=null) {
                    liveBevel.setBounds(0,0,getWidth(),getHeight());
                    liveBevel.draw(canvas);
                }
                super.dispatchDraw(canvas);
                if(clipped) canvas.restore();
            }
        };
        if(useLiveBevel || allApps) iconGlassViews.add(picture);
        picture.setTag("tile_picture");
        if(!tileCustomPath && !tileFrameless) {
            picture.setClipToOutline(true);
            picture.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View view,android.graphics.Outline outline) {
                    if(!allApps) applyIconShapeOutline(view,outline,scopeAllApps);
                    else outline.setRoundRect(0,0,view.getWidth(),view.getHeight(),px(22));
                }
            });
        } else {
            picture.setClipToOutline(false);
        }
        final boolean useInnerIconBevel=allApps && !bannerStyle && IconStylingEngine.usesGlassPlate(iconConfig(scopeAllApps));
        ImageView image=new ImageView(this) {
            private final Drawable innerBevel=useInnerIconBevel?iconBevelRefractionDrawable(this,scopeAllApps):null;
            private final android.graphics.Path innerClip=useInnerIconBevel && IconStylingEngine.usesCustomPath(tileShape)?new android.graphics.Path():null;
            private final android.graphics.RectF innerRect=innerClip!=null?new android.graphics.RectF():null;
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                if(innerBevel!=null) {
                    boolean clipBevel=innerClip!=null && getWidth()>0 && getHeight()>0;
                    if(clipBevel) {
                        canvas.save();
                        innerRect.set(0,0,getWidth(),getHeight());
                        IconStylingEngine.buildShapePath(tileShape,innerRect,0f,innerClip);
                        canvas.clipPath(innerClip);
                    }
                    innerBevel.setBounds(0,0,getWidth(),getHeight());
                    innerBevel.draw(canvas);
                    if(clipBevel) canvas.restore();
                }
                super.onDraw(canvas);
            }
        };
        if(useInnerIconBevel) iconGlassViews.add(image);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        picture.setBackground((!allApps&&(artwork.isEmpty()||tileFrameless))?new ColorDrawable(Color.TRANSPARENT):glassSurface(picture,!allApps,bannerStyle,false,surfaceTint));
        if(!allApps) {
            image.setScaleType(tileFrameless?ImageView.ScaleType.FIT_CENTER:ImageView.ScaleType.CENTER_CROP);
            if(artwork.isEmpty()) {
                image.setImageDrawable(styledIconDrawable(pkg,appArt.drawable,width,height,scopeAllApps));
            } else images.show(image,artwork,width,height);
            picture.addView(image,new FrameLayout.LayoutParams(-1,-1));
        } else if(bannerStyle) {
            if(!artwork.isEmpty())images.show(image,artwork,width,height);
            else if(appArt.drawable!=null)image.setImageDrawable(fitDrawable(appArt.drawable,width,height));
            picture.addView(image,new FrameLayout.LayoutParams(-1,-1));
        } else if(recent) {
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int baseRecentIcon=Math.max(1,Math.min(Math.round(width*0.36f),Math.round(height*0.65f)));
            int iconSize=Math.max(1,Math.min(Math.round(height*0.86f),Math.round(baseRecentIcon*iconSizeScale(scopeAllApps))));
            int iw=Math.min(Math.round(width*0.82f),IconStylingEngine.shapeTileWidth(tileShape,iconSize));
            int ih=Math.min(Math.round(height*0.86f),IconStylingEngine.shapeTileHeight(tileShape,iconSize));
            if(appArt.drawable!=null) {
                if("original".equals(store.value(sk(scopeAllApps,"icon_style"),"brand")) && !IconStylingEngine.usesGlassPlate(iconConfig(scopeAllApps)) && !IconStylingEngine.usesCustomPath(tileShape) && !IconStylingEngine.isFrameless(tileShape)) {
                    image.setImageDrawable(appArt.drawable);
                } else {
                    image.setImageDrawable(styledIconDrawable(pkg,appArt.drawable,iw,ih,scopeAllApps));
                }
            }
            picture.addView(image,new FrameLayout.LayoutParams(iw,ih,Gravity.CENTER));
        } else {
            LinearLayout plain=new LinearLayout(this);plain.setOrientation(LinearLayout.VERTICAL);plain.setGravity(Gravity.CENTER);
            int maxAllowedIcon=Math.max(px(32),height-px(54));
            int baseAllAppsIcon=allApps?Math.min(px(96),Math.round(height*0.48f)):px(64);
            int iconSize=Math.max(1,Math.min(maxAllowedIcon,Math.round(baseAllAppsIcon*iconSizeScale(scopeAllApps))));
            int iw=Math.min(Math.max(px(32),width-px(28)),IconStylingEngine.shapeTileWidth(tileShape,iconSize));
            int ih=Math.min(maxAllowedIcon,IconStylingEngine.shapeTileHeight(tileShape,iconSize));
            if(appArt.drawable!=null) {
                if("original".equals(store.value(sk(scopeAllApps,"icon_style"),"brand")) && !IconStylingEngine.usesGlassPlate(iconConfig(scopeAllApps)) && !IconStylingEngine.usesCustomPath(tileShape) && !IconStylingEngine.isFrameless(tileShape)) {
                    image.setImageDrawable(fitDrawable(appArt.drawable,iw,ih));
                } else {
                    image.setImageDrawable(styledIconDrawable(pkg,appArt.drawable,iw,ih,scopeAllApps));
                }
            }
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);plain.addView(image,new LinearLayout.LayoutParams(iw,ih));
            int labelPx=allApps?(height<px(140)?17:height<px(180)?21:25):24;
            TextView inside=text(name(pkg),labelPx,foreground());inside.setGravity(Gravity.CENTER);inside.setSingleLine(true);inside.setEllipsize(android.text.TextUtils.TruncateAt.END);inside.setPadding(px(12),0,px(12),0);
            LinearLayout.LayoutParams labelParams=new LinearLayout.LayoutParams(-1,px(labelPx+14));labelParams.topMargin=px(allApps?(height<px(140)?6:12):8);plain.addView(inside,labelParams);
            picture.addView(plain,new FrameLayout.LayoutParams(-1,-1));
        }
        if(isAppLocked(pkg)) {
            TextView lockBadge = new TextView(this);
            lockBadge.setText("🔒");
            lockBadge.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(11));
            lockBadge.setGravity(Gravity.CENTER);
            lockBadge.setBackground(shapeRadius(0xD00E1725, 0x60FFFFFF, 1, 99));
            int badgeSize = px(26);
            FrameLayout.LayoutParams lbp = new FrameLayout.LayoutParams(badgeSize, badgeSize, Gravity.TOP | Gravity.RIGHT);
            lbp.topMargin = px(8); lbp.rightMargin = px(8);
            picture.addView(lockBadge, lbp);
        }
        final boolean isMovingPkg=!moving.isEmpty() && moving.equals(pkg);
        final int staticRingPad=focusBorderViewPadding(!allApps,scopeAllApps)+(isMovingPkg?px(2):0);
        View focusRing=new View(this) {
            private FocusBorderPainter painter;
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                boolean movingNow=!moving.isEmpty() && moving.equals(pkg);
                if(!movingNow && !((tile.isFocused() || tile==bladePreviewTile) && !springFocusActive(scopeAllApps))) return;
                if(painter==null) painter=new FocusBorderPainter();
                painter.draw(canvas,getWidth(),getHeight(),staticRingPad,!allApps,px(22),surfaceTint,movingNow,scopeAllApps);
            }
        };
        focusRing.setTag("tile_focus_ring");
        focusRing.setClickable(false); focusRing.setFocusable(false);
        focusRing.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        focusRing.setElevation(px(isMovingPkg?26:20));
        focusRing.setVisibility(isMovingPkg?View.VISIBLE:View.GONE);
        FrameLayout.LayoutParams ringLp=new FrameLayout.LayoutParams(width+staticRingPad*2,height+staticRingPad*2);
        ringLp.leftMargin=-staticRingPad; ringLp.topMargin=-staticRingPad;

        iconSlot.addView(picture,new FrameLayout.LayoutParams(-1,-1));
        iconSlot.addView(focusRing,ringLp);
        tile.addView(iconSlot,new LinearLayout.LayoutParams(-1,height));
        String label=name(pkg);
        TextView caption=text(label,24,foreground()); caption.setSingleLine(true);
        caption.setEllipsize(android.text.TextUtils.TruncateAt.END); caption.setGravity(Gravity.CENTER);
        if(!recent)tile.addView(caption,new LinearLayout.LayoutParams(-1,px(48)));
        final boolean showCaptionRole=!recent&&(!allApps||bannerStyle);
        final boolean alwaysLabels=store.flag(sk(scopeAllApps,"labels"),false);
        final boolean slideLabels=store.flag(sk(scopeAllApps,"focus_slide_labels"),true);
        if(!showCaptionRole) {
            caption.setVisibility(View.INVISIBLE);
        } else if(alwaysLabels) {
            caption.setVisibility(View.VISIBLE);
            caption.setAlpha(0.84f);
        } else if(slideLabels) {
            caption.setVisibility(View.VISIBLE);
            caption.setAlpha(0f);
            caption.setTranslationY(-px(5));
        } else {
            caption.setVisibility(View.INVISIBLE);
        }
        tile.setContentDescription(name(pkg)+(recent?" recent app":allApps?"":" home app"));
        tile.setOnFocusChangeListener((v,has)->{
            boolean useSpring=springFocusActive(scopeAllApps);
            String motion=focusMotionStyle(scopeAllApps);
            float zoom=focusZoomScale(allApps,scopeAllApps);
            android.view.animation.Interpolator interp=motionTileInterpolator(motion,useSpring);
            int dur=motionTileDurationMs(motion,has,useSpring);
            boolean bloom="bloom".equals(motion);
            boolean tilt="tilt".equals(motion);
            boolean whip="whip".equals(motion);
            boolean levitate="levitate".equals(motion);

            tile.animate().translationZ(has?px(levitate?20:16):0).setDuration(focusDuration(dur,scopeAllApps)).start();
            picture.setBackground((!allApps&&(artwork.isEmpty()||tileFrameless))?new ColorDrawable(Color.TRANSPARENT):glassSurface(picture,!allApps,bannerStyle,has&&!useSpring,surfaceTint));
            picture.invalidate();
            picture.animate().cancel();
            if(has && tilt) {
                picture.setCameraDistance(cameraDistPx());
                picture.setRotationY(lastUserNavDir*5.2f);
            } else if(has && whip) {
                picture.setRotation(lastUserNavDir*2.2f);
            }
            picture.animate().scaleX(has?zoom:1f).scaleY(has?zoom:1f)
                    .translationY(has?focusLift(scopeAllApps):0f)
                    .translationZ(has?px(levitate?16:12):0)
                    .rotation(0f).rotationX(0f).rotationY(0f)
                    .setInterpolator(interp).setDuration(focusDuration(dur,scopeAllApps)).start();

            boolean movingNow=!moving.isEmpty() && moving.equals(pkg);
            boolean showStaticRing=movingNow || (has && !useSpring && !"none".equals(focusGlassStyle(scopeAllApps)));
            focusRing.setElevation(px(movingNow?26:20));
            focusRing.setVisibility(showStaticRing?View.VISIBLE:View.GONE);
            focusRing.animate().cancel();
            if(has && showStaticRing && bloom) {
                focusRing.setAlpha(0f);
                focusRing.setScaleX(zoom*1.065f); focusRing.setScaleY(zoom*1.065f);
                focusRing.setTranslationY(focusLift(scopeAllApps));
                focusRing.animate().alpha(1f).scaleX(zoom).scaleY(zoom)
                        .translationY(focusLift(scopeAllApps)).rotation(0f).rotationY(0f)
                        .setInterpolator(silkEase).setDuration(focusDuration(220,scopeAllApps)).start();
            } else {
                focusRing.setAlpha(1f);
                focusRing.animate().scaleX(has?zoom:1f).scaleY(has?zoom:1f)
                        .translationY(has?focusLift(scopeAllApps):0f).rotation(0f).rotationY(0f)
                        .setInterpolator(interp).setDuration(focusDuration(dur,scopeAllApps)).start();
            }
            if(showStaticRing) focusRing.invalidate();

            if(!instantFocus(scopeAllApps)&&store.flag(sk(scopeAllApps,"focus_parallax"),true) && (!allApps || bannerStyle)) {
                image.animate().cancel();
                if(has && tilt) image.setTranslationX(lastUserNavDir*px(4));
                float imgScale=has?(bloom||tilt?1.06f:1.045f):1f;
                image.animate().scaleX(imgScale).scaleY(imgScale).translationX(0f)
                        .setInterpolator(bloom||tilt?silkEase:crispDecel).setDuration(focusDuration(has?(bloom?300:280):180,scopeAllApps)).start();
            } else {
                image.setScaleX(1f); image.setScaleY(1f); image.setTranslationX(0f);
            }

            if(showCaptionRole) {
                caption.animate().cancel();
                float focusedCapShift=(!allApps && "pill".equals(focusBorderFit(scopeAllApps)))?px(13):(!allApps && spacedFocusBorder(scopeAllApps))?px(7):px(3);
                if(alwaysLabels) {
                    caption.setVisibility(View.VISIBLE);
                    caption.animate().alpha(has?1f:0.84f).translationY(has?focusedCapShift:0f).setDuration(focusDuration(180,scopeAllApps)).start();
                } else if(slideLabels) {
                    caption.setVisibility(View.VISIBLE);
                    caption.animate().alpha(has?1f:0f).translationY(instantFocus(scopeAllApps)?0f:has?focusedCapShift:-px(5))
                            .setInterpolator(crispDecel).setDuration(focusDuration(has?210:150,scopeAllApps)).start();
                } else {
                    caption.setAlpha(1f); caption.setTranslationY(0f);
                    caption.setVisibility(has?View.VISIBLE:View.INVISIBLE);
                }
            }

            SpringStage stage=(recent || (!drawer && allApps))?recentSpringStage:allApps?drawerSpringStage:homeSpringStage;
            if(useSpring && stage!=null) {
                glow.animate().cancel();
                glow.setAlpha(0f);
                glow.setVisibility(View.INVISIBLE);
                if(has) stage.onTileFocused(tile,iconSlot,width,height,glowColor);
                else stage.onTileUnfocused(tile,iconSlot);
            } else {
                if(stage!=null) stage.hideImmediate();
                boolean showGlow=has&&ambientGlowEnabled(scopeAllApps)&&!backgroundGlow()&&glowColor!=0;
                if(showGlow) {
                    glow.setVisibility(View.VISIBLE);
                    glow.animate().cancel();
                    if(bloom) {
                        glow.setAlpha(0f);
                        glow.setScaleX(1.28f); glow.setScaleY(1.28f);
                        glow.animate().alpha(1f).scaleX(1.14f).scaleY(1.14f).setInterpolator(silkEase).setDuration(focusDuration(260,scopeAllApps)).start();
                    } else {
                        glow.animate().alpha(1f).scaleX(1.15f).scaleY(1.15f).setDuration(focusDuration(180,scopeAllApps)).start();
                    }
                } else {
                    glow.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f).setDuration(focusDuration(130,scopeAllApps))
                        .withEndAction(()->{if(!tile.isFocused())glow.setVisibility(View.INVISIBLE);}).start();
                }
            }
            if (has) {
                updateAmbient(pkg, tile);
                if(drawer&&allApps)updateDrawerFocusTitle(name(pkg));
                if(!recent){lastFocus=pkg;if(drawer)allAppsPageFocus=pkg;else homePageFocus=pkg;}
                else{lastFocus="recent."+pkg;if(drawer)allAppsPageFocus="recent."+pkg;else homePageFocus="recent."+pkg;}
                if (!drawer) {
                    heroWantsFocus=false;
                    resizeHero(false);
                    if(!allApps) focusedFavorite=tile;
                    if(homeScroll!=null) {
                        if(homeScroll.getHeight()>0) positionHomeSection(tile);
                        else homeScroll.post(()->positionHomeSection(tile));
                    }
                    if(!isHomeGrid() && !allApps) {
                        revealHorizontalFocus(tile,0);
                    }
                }
                else if(allApps && drawerScroll!=null) {
                    if(drawerScroll.getHeight()>0) centerDrawerChild(tile);
                    else drawerScroll.post(()->centerDrawerChild(tile));
                }
            }
        });
        tile.setOnClickListener(v->launch(pkg));
        tile.setOnLongClickListener(v->{ appMenu(pkg); return true; });
        final boolean[] held={false};
        tile.setOnKeyListener((v,code,event)->{
            boolean down=event.getAction()==KeyEvent.ACTION_DOWN;
            boolean ok=code==KeyEvent.KEYCODE_DPAD_CENTER||code==KeyEvent.KEYCODE_ENTER;
            if (!moving.isEmpty() && moving.equals(pkg)) {
                return handleMoveModeKey(event);
            }
            if(down && code==KeyEvent.KEYCODE_DPAD_UP && !drawer && !recent && (heroPanel==null || heroPanel.getVisibility()!=View.VISIBLE)) {
                boolean isTopRow = appRows.isEmpty() || appRows.get(0).contains(v);
                if (isTopRow) {
                    if(glanceWidget!=null && glanceWidget.getVisibility()==View.VISIBLE) {
                        glanceWidget.requestFocus();
                        return true;
                    }
                    if(!topPillViews.isEmpty()) {
                        int col = 0;
                        if (!appRows.isEmpty() && appRows.get(0).contains(v)) {
                            col = appRows.get(0).indexOf(v);
                        }
                        int maxCol = Math.max(1, (!appRows.isEmpty() ? appRows.get(0).size() : 1) - 1);
                        int pillIdx = Math.min(topPillViews.size() - 1, Math.round((float) col / maxCol * (topPillViews.size() - 1)));
                        topPillViews.get(pillIdx).requestFocus();
                        return true;
                    }
                }
            }
            if(down && code==KeyEvent.KEYCODE_DPAD_DOWN && !drawer && recent) {
                if(!dockViews.isEmpty()) {
                    int c = 0;
                    for(List<View> r : contentRows) {
                        int idx = r.indexOf(v);
                        if(idx >= 0) { c = idx; break; }
                    }
                    int targetDock = Math.min(c, dockViews.size() - 1);
                    dockViews.get(targetDock).requestFocus();
                    return true;
                }
            }
            if(down && code==KeyEvent.KEYCODE_DPAD_UP && !drawer && recent) {
                if(!appRows.isEmpty()) {
                    List<View> lastRow = appRows.get(appRows.size() - 1);
                    int c = 0;
                    for(List<View> r : contentRows) {
                        int idx = r.indexOf(v);
                        if(idx >= 0) { c = idx; break; }
                    }
                    int targetCol = Math.min(c, lastRow.size() - 1);
                    lastRow.get(targetCol).requestFocus();
                    return true;
                } else if (heroPanel==null || heroPanel.getVisibility()!=View.VISIBLE) {
                    if(glanceWidget!=null && glanceWidget.getVisibility()==View.VISIBLE) {
                        glanceWidget.requestFocus();
                        return true;
                    }
                    if(!topPillViews.isEmpty()) {
                        int c = 0, rowSize = 1;
                        for(List<View> r : contentRows) {
                            int idx = r.indexOf(v);
                            if(idx >= 0) { c = idx; rowSize = r.size(); break; }
                        }
                        int pillIdx = Math.min(topPillViews.size() - 1, Math.round((float) c / Math.max(1, rowSize - 1) * (topPillViews.size() - 1)));
                        topPillViews.get(pillIdx).requestFocus();
                        return true;
                    }
                }
            }
            if (code==KeyEvent.KEYCODE_MENU) { if (!down) appMenu(pkg); return true; }
            if (!ok) return false;
            if (down) {
                if (event.getRepeatCount()==0) held[0]=false;
                else if (!held[0] && (event.isLongPress()||event.getEventTime()-event.getDownTime()>=ViewConfiguration.getLongPressTimeout())) {
                    held[0]=true; suppressCenterUp=true; appMenu(pkg);
                }
            } else if (!held[0]) launch(pkg);
            return true;
        });
        if(!recent)views.put(pkg,tile); else views.put("recent."+pkg,tile); return tile;
    }
    private final class DockSpringLens implements Choreographer.FrameCallback {
        final FrameLayout shell;
        final View lens;
        View activeItem;
        float x, vx, targetX, w, vw, targetW;
        boolean shown, running;
        long lastNanos;

        DockSpringLens(FrameLayout dockShell,View lensView) {
            this.shell=dockShell;
            this.lens=lensView;
        }
        boolean enabled() { return store.flag("dock_spring_lens",true) && springFocusActive(); }
        void onItemFocused(View item) {
            activeItem=item;
            if(!enabled()) { hideImmediate(); return; }
            if(item.getWidth()<=0 || shell.getWidth()<=0) {
                item.post(()->{ if(!destroyed && item.isFocused() && activeItem==item) commit(item); });
            } else commit(item);
        }
        private void commit(View item) {
            int lx=0, ly=0;
            View cur=item;
            while(cur!=null && cur!=shell) {
                lx+=cur.getLeft(); ly+=cur.getTop();
                ViewParent vp=cur.getParent();
                cur=(vp instanceof View)?(View)vp:null;
            }
            int ih=item.getHeight();
            if(lens.getHeight()!=ih) {
                FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.max(1,item.getWidth()),ih);
                lp.topMargin=ly;
                lens.setLayoutParams(lp);
            }
            targetX=lx;
            targetW=item.getWidth();
            lens.setBackground(glassControlDrawable(null,true,18f,accent(),false,false));
            if(!shown || lens.getAlpha()<0.08f) {
                stop();
                x=targetX; w=targetW; vx=0f; vw=0f;
                apply();
                lens.animate().cancel();
                lens.setScaleX(0.95f); lens.setScaleY(0.95f);
                lens.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(165).start();
                shown=true;
            } else {
                lens.animate().cancel();
                lens.setAlpha(1f); lens.setScaleX(1f); lens.setScaleY(1f);
                if(!running) { running=true; lastNanos=0L; Choreographer.getInstance().postFrameCallback(this); }
            }
        }
        void onItemUnfocused(View item) {
            shell.post(()->{
                if(destroyed) return;
                if(activeItem==item && !item.isFocused()) {
                    activeItem=null;
                    lens.animate().alpha(0f).scaleX(0.95f).scaleY(0.95f).setDuration(140)
                            .withEndAction(()->{ if(activeItem==null) shown=false; }).start();
                }
            });
        }
        void hideImmediate() {
            stop(); shown=false; activeItem=null;
            lens.animate().cancel();
            lens.setScaleX(1f); lens.setScaleY(1f); lens.setRotation(0f); lens.setRotationY(0f); lens.setTranslationY(0f);
            lens.setAlpha(0f);
        }
        private void apply() {
            int curW=Math.max(1,Math.round(w));
            if(lens.getLayoutParams()!=null && lens.getLayoutParams().width!=curW) {
                lens.getLayoutParams().width=curW;
                lens.requestLayout();
            }
            String motion=focusMotionStyle();
            float sx=1f, sy=1f, rot=0f, rotY=0f, ty=0f;
            if("magnetic".equals(motion)){
                float stretch=Math.min(.14f,Math.abs(targetX-x)/Math.max(1,w)*.12f);
                sx=1f+stretch; sy=1f-stretch*.25f;
            } else if("mercury".equals(motion)) {
                float stretch=Math.min(.16f,Math.abs(vx)/2400f);
                sx=1f+stretch; sy=1f-stretch*.28f;
            } else if("tilt".equals(motion)) {
                lens.setCameraDistance(cameraDistPx());
                rotY=Math.max(-6f,Math.min(6f,vx*0.0045f));
            } else if("whip".equals(motion)) {
                rot=Math.max(-2.6f,Math.min(2.6f,vx*0.0014f));
            } else if("arc".equals(motion)) {
                ty=-Math.min(px(10),Math.abs(vx)*0.0055f);
            }
            lens.setTranslationX(x);
            lens.setTranslationY(ty);
            lens.setScaleX(sx); lens.setScaleY(sy);
            lens.setRotation(rot); lens.setRotationY(rotY);
        }
        void stop() {
            if(running) { running=false; Choreographer.getInstance().removeFrameCallback(this); }
        }
        @Override public void doFrame(long nanos) {
            if(!running || destroyed) { running=false; return; }
            float dt=lastNanos==0L?0.016f:Math.min(0.034f,Math.max(0.001f,(nanos-lastNanos)*1e-9f));
            lastNanos=nanos;
            String motion=focusMotionStyle();
            float speedFactor=(float)Math.pow(focusSpringSpeed()/100.0,1.45);
            float[] sp=springPhysicsParams(motion,store.flag("focus_kinetic_momentum",true),speedFactor);
            float k=sp[0];
            float c=2f*sp[1]*(float)Math.sqrt(k);
            int steps=Math.max(1,(int)Math.ceil(dt/0.008f));
            float h=dt/steps;
            for(int i=0;i<steps;i++) {
                float ax=-k*(x-targetX)-c*vx;
                float aw=-k*(w-targetW)-c*vw;
                vx+=ax*h; vw+=aw*h;
                x+=vx*h; w+=vw*h;
            }
            apply();
            if(Math.abs(x-targetX)<0.4f && Math.abs(w-targetW)<0.5f && Math.abs(vx)<3f && Math.abs(vw)<3f) {
                x=targetX; w=targetW; vx=0f; vw=0f; apply(); running=false;
            } else {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    }

    private void buildDock() {
        FrameLayout shell=new FrameLayout(this);
        dockBar=shell;
        shell.setClipChildren(false); shell.setClipToPadding(false);
        shell.setBackground(dockLiquidGlassDrawable(shell,26f));
        View lens=new View(this);
        lens.setAlpha(0f);
        lens.setClickable(false); lens.setFocusable(false);
        lens.setLayerType(View.LAYER_TYPE_HARDWARE,null);
        shell.addView(lens,new FrameLayout.LayoutParams(0,0));
        dockSpringLens=new DockSpringLens(shell,lens);

        LinearLayout dock=new LinearLayout(this); dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setClipChildren(false); dock.setClipToPadding(false);
        dock.setPadding(px(12),px(12),px(12),px(12));
        shell.addView(dock,new FrameLayout.LayoutParams(-1,-1));

        LinearLayout.LayoutParams place=new LinearLayout.LayoutParams(-1,px(132));
        place.topMargin=drawer?px(48):px(20);
        place.bottomMargin=drawer?px(64):px(44);
        (drawer?drawerPage:homePage).addView(shell,place);
        if(!drawer) syncHomeBottomAnchor();
        List<TvInputInfo> inputs=hdmiInputs();
        addDock(dock,ALL,drawer?"Home":"All Apps",null,()->{ switchLauncherPage(!drawer); });
        for (TvInputInfo input:inputs) addDock(dock,input.getId(),inputName(input),LineIcon.HDMI,()->openInput(input.getId()));
        addDock(dock,SETTINGS,"Settings",LineIcon.SETTINGS,this::settingsMenu);
        for (View view:dockViews) {
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1); lp.leftMargin=px(5); lp.rightMargin=px(5); dock.addView(view,lp);
        }
    }
    private void addDock(LinearLayout parent,String key,String label,int[] symbol,Runnable action) {
        LinearLayout tile=new LinearLayout(this); tile.setOrientation(LinearLayout.VERTICAL); tile.setGravity(Gravity.CENTER);
        tile.setSoundEffectsEnabled(!muteSystem());
        tile.setId(View.generateViewId()); tile.setFocusable(true); tile.setClickable(true); tile.setContentDescription(label);
        tile.setFocusableInTouchMode(true);
        final ImageView iconView=symbol!=null?new ImageView(this):null;
        if (iconView!=null) { iconView.setImageDrawable(new LineIcon(symbol,0xE8FFFFFF)); tile.addView(iconView,new LinearLayout.LayoutParams(px(30),px(30))); }
        TextView text=text(label,24,0xECFFFFFF); text.setSingleLine(true); text.setEllipsize(android.text.TextUtils.TruncateAt.END); text.setGravity(Gravity.CENTER);
        tile.addView(text,new LinearLayout.LayoutParams(-1,px(44)));
        tile.setBackground(glassControlDrawable(tile,false,18f,accent(),false,true));
        tile.setOnFocusChangeListener((v,has)->{
            boolean useDockSpring=dockSpringLens!=null && dockSpringLens.enabled();
            tile.setBackground(glassControlDrawable(tile,has && !useDockSpring,18f,accent(),false,true));
            if(iconView!=null) iconView.setImageDrawable(new LineIcon(symbol,has?accent():0xE8FFFFFF));
            text.setTextColor(has?foreground():0xECFFFFFF);
            if(has) text.setTypeface(medium); else text.setTypeface(regular);
            tile.animate().scaleX(has&&!instantFocus()?1.045f:1f).scaleY(has&&!instantFocus()?1.045f:1f).setDuration(focusDuration(150)).start();
            if(dockSpringLens!=null) {
                if(has && useDockSpring) dockSpringLens.onItemFocused(tile);
                else dockSpringLens.onItemUnfocused(tile);
            }
            if(has) {
                lastFocus=key;
                if(drawer) centerDrawerChild(v);
                else positionHomeSection(v);
            }
        });
        tile.setOnKeyListener((v,code,event)->{
            if(code!=KeyEvent.KEYCODE_DPAD_LEFT && code!=KeyEvent.KEYCODE_DPAD_RIGHT)return false;
            if(event.getAction()==KeyEvent.ACTION_DOWN){
                // Own horizontal focus movement so the window's default D-pad handler
                // cannot add a stock focus click to Luma's custom sound.
                int index=dockViews.indexOf(v);
                int next=Math.max(0,Math.min(dockViews.size()-1,index+(code==KeyEvent.KEYCODE_DPAD_RIGHT?1:-1)));
                if(index>=0 && next!=index)dockViews.get(next).requestFocus();
            }
            return true;
        });
        tile.setOnClickListener(v->{
            if(sfx!=null && !SETTINGS.equals(key)) sfx.playSelect(v,screenWidth);
            action.run();
        }); views.put(key,tile); dockViews.add(tile);
    }
    private void wireNavigation() {
        List<List<View>> rows=new ArrayList<>();contentViews.clear();
        for(List<View> row:contentRows)if(!row.isEmpty()){rows.add(row);contentViews.addAll(row);}
        if(glanceWidget!=null) {
            glanceWidget.setNextFocusUpId(glanceWidget.getId());
            if(!topPillViews.isEmpty()) glanceWidget.setNextFocusDownId(topPillViews.get(0).getId());
            else if(!appRows.isEmpty() && !appRows.get(0).isEmpty()) glanceWidget.setNextFocusDownId(appRows.get(0).get(0).getId());
            else if(!rows.isEmpty()) glanceWidget.setNextFocusDownId(rows.get(0).get(0).getId());
            else if(!dockViews.isEmpty()) glanceWidget.setNextFocusDownId(dockViews.get(0).getId());
        }
        for(int i=0;i<topPillViews.size();i++) {
            View pill=topPillViews.get(i);
            pill.setNextFocusLeftId(topPillViews.get(Math.max(0,i-1)).getId());
            pill.setNextFocusRightId(topPillViews.get(Math.min(topPillViews.size()-1,i+1)).getId());
            pill.setNextFocusUpId(pill.getId());
            if(drawer && views.get("search")!=null) {
                pill.setNextFocusDownId(views.get("search").getId());
            } else if(!appRows.isEmpty() && !appRows.get(0).isEmpty()) {
                List<View> firstRow = appRows.get(0);
                int targetCol = Math.min(firstRow.size()-1, Math.round((float)i / Math.max(1, topPillViews.size()-1) * (firstRow.size()-1)));
                pill.setNextFocusDownId(firstRow.get(targetCol).getId());
            } else if(!rows.isEmpty()) {
                List<View> firstRow = rows.get(0);
                int targetCol = Math.min(firstRow.size()-1, Math.round((float)i / Math.max(1, topPillViews.size()-1) * (firstRow.size()-1)));
                pill.setNextFocusDownId(firstRow.get(targetCol).getId());
            } else if(!dockViews.isEmpty()) {
                pill.setNextFocusDownId(dockViews.get(Math.min(i, dockViews.size()-1)).getId());
            }
        }
        if(drawer && views.get("search")!=null && !topPillViews.isEmpty()) {
            views.get("search").setNextFocusUpId(topPillViews.get(topPillViews.size()-1).getId());
        }
        for(int r=0;r<appRows.size();r++) {
            List<View> row=appRows.get(r);
            for(int c=0;c<row.size();c++) {
                View v=row.get(c);
                v.setNextFocusLeftId(row.get(Math.max(0,c-1)).getId());
                v.setNextFocusRightId(row.get(Math.min(row.size()-1,c+1)).getId());
                if(r==0&&!drawer) {
                    if(heroPrimary!=null && heroPanel!=null && heroPanel.getVisibility()==View.VISIBLE) {
                        v.setNextFocusUpId(heroPrimary.getId());
                    } else if(glanceWidget!=null && glanceWidget.getVisibility()==View.VISIBLE) {
                        v.setNextFocusUpId(glanceWidget.getId());
                    } else if(!topPillViews.isEmpty()) {
                        int targetPill = Math.min(topPillViews.size()-1, Math.round((float)c / Math.max(1, row.size()-1) * (topPillViews.size()-1)));
                        v.setNextFocusUpId(topPillViews.get(targetPill).getId());
                    }
                }
                if(r==0&&drawer) {
                    View upTarget=views.get("search");
                    if(c==2&&views.get("drawer.home")!=null) upTarget=views.get("drawer.home");
                    else if(c>=3&&views.get("drawer.settings")!=null) upTarget=views.get("drawer.settings");
                    if(upTarget!=null) v.setNextFocusUpId(upTarget.getId());
                }
                if(r>0) {
                    List<View> above=appRows.get(r-1);
                    v.setNextFocusUpId(above.get(Math.min(c,above.size()-1)).getId());
                }
                if(r+1<appRows.size()) {
                    List<View> below=appRows.get(r+1);
                    v.setNextFocusDownId(below.get(Math.min(c,below.size()-1)).getId());
                } else if(!rows.isEmpty()) {
                    List<View> firstContentRow = rows.get(0);
                    v.setNextFocusDownId(firstContentRow.get(Math.min(c,firstContentRow.size()-1)).getId());
                } else if(!dockViews.isEmpty()) {
                    v.setNextFocusDownId(dockViews.get(Math.min(c,dockViews.size()-1)).getId());
                }
            }
        }
        for (int i=0;i<dockViews.size();i++) {
            View v=dockViews.get(i);
            v.setNextFocusLeftId(dockViews.get(Math.max(0,i-1)).getId());
            v.setNextFocusRightId(dockViews.get(Math.min(dockViews.size()-1,i+1)).getId());
            v.setNextFocusDownId(v.getId());
            if (!rows.isEmpty()) {
                List<View> last=rows.get(rows.size()-1);
                v.setNextFocusUpId(last.get(Math.min(i,last.size()-1)).getId());
            } else if (!appRows.isEmpty()) {
                List<View> last=appRows.get(appRows.size()-1);
                v.setNextFocusUpId(last.get(Math.min(i,last.size()-1)).getId());
            } else if (!topPillViews.isEmpty()) {
                v.setNextFocusUpId(topPillViews.get(Math.min(i, topPillViews.size()-1)).getId());
            }
        }
        for(int r=0;r<rows.size();r++) {
            List<View> row=rows.get(r);
            for(int c=0;c<row.size();c++) {
                View v=row.get(c);
                v.setNextFocusLeftId(row.get(Math.max(0,c-1)).getId());
                v.setNextFocusRightId(row.get(Math.min(c+1,row.size()-1)).getId());
                if(r>0) {
                    List<View> above=rows.get(r-1);
                    v.setNextFocusUpId(above.get(Math.min(c,above.size()-1)).getId());
                } else if(!appRows.isEmpty()) {
                    List<View> lastAppRow=appRows.get(appRows.size()-1);
                    v.setNextFocusUpId(lastAppRow.get(Math.min(c,lastAppRow.size()-1)).getId());
                } else if(heroPrimary!=null && heroPanel!=null && heroPanel.getVisibility()==View.VISIBLE) {
                    v.setNextFocusUpId(heroPrimary.getId());
                } else if(glanceWidget!=null && glanceWidget.getVisibility()==View.VISIBLE) {
                    v.setNextFocusUpId(glanceWidget.getId());
                } else if(!topPillViews.isEmpty()) {
                    int targetPill = Math.min(topPillViews.size()-1, Math.round((float)c / Math.max(1, row.size()-1) * (topPillViews.size()-1)));
                    v.setNextFocusUpId(topPillViews.get(targetPill).getId());
                }
                if(r+1<rows.size()) {
                    List<View> below=rows.get(r+1);
                    v.setNextFocusDownId(below.get(Math.min(c,below.size()-1)).getId());
                } else if(!dockViews.isEmpty()) {
                    v.setNextFocusDownId(dockViews.get(Math.min(c,dockViews.size()-1)).getId());
                }
            }
        }
    }
    private void updateRecommendationRows() {
        if (drawer || contentRail==null || destroyed) return;
        StringBuilder rowKey=new StringBuilder().append(store.flag("recommendations_master")).append(':').append(recommendationSize());
        for(AppCatalog.App app:apps)if(store.recommendations(app.pkg))rowKey.append(':').append(app.pkg);
        String feedKey=rowKey.toString();
        if(recommendationRenderSerial==serial && feedKey.equals(recommendationRenderKey))return;
        recommendationRenderSerial=serial;recommendationRenderKey=feedKey;
        contentRail.removeAllViews();contentRows.clear();contentViews.clear();
        for(SpringStage stage:recommendationSpringStages) if(stage!=null) stage.stop();
        recommendationSpringStages.clear();
        final int current=serial;
        final int size=recommendationSize(),cardWidth=recommendationWidth(size),artHeight=cardWidth*9/16;
        List<String> sources=new ArrayList<>(favorites());
        for(AppCatalog.App app:apps)if(!sources.contains(app.pkg))sources.add(app.pkg);
        if(store.flag("recommendations_master"))for(String pkg:sources) {
            if(!store.recommendations(pkg))continue;
            LinearLayout section=new LinearLayout(this);section.setOrientation(LinearLayout.VERTICAL);
            section.setClipChildren(false);section.setClipToPadding(false);
            section.setMinimumHeight(px(52+16+artHeight+recommendationTitleHeight(size)+2*Math.max(32,glowRadiusSetting()+14)));
            TextView loading=text(name(pkg),34,foreground());loading.setTypeface(medium);loading.setPadding(px(96),0,px(96),0);
            section.addView(loading,new LinearLayout.LayoutParams(-1,px(52)));
            LinearLayout.LayoutParams sectionParams=new LinearLayout.LayoutParams(-1,-2);
            sectionParams.topMargin=px(28);sectionParams.bottomMargin=px(44);
            contentRail.addView(section,sectionParams);
            List<View> rowViews=new ArrayList<>();contentRows.add(rowViews);
            recommendations.load(pkg,feed->{
                if(destroyed||drawer||current!=serial||section.getParent()!=contentRail)return;
                if(!HomePolicy.recommendations(store.flag("recommendations_master"),store.recommendations(pkg),!feed.items.isEmpty())){section.setVisibility(View.GONE);return;}
                section.removeAllViews();
                TextView label=text(name(pkg),34,foreground());label.setTypeface(medium);label.setPadding(px(96),0,px(96),0);
                LinearLayout.LayoutParams labelParams=new LinearLayout.LayoutParams(-1,px(52));
                labelParams.bottomMargin=px(16);section.addView(label,labelParams);
                HorizontalScrollView scroll=new HorizontalScrollView(this) {
                    @Override public void playSoundEffect(int soundConstant) {
                        if(muteSystem()) return;
                        super.playSoundEffect(soundConstant);
                    }
                };
                scroll.setSoundEffectsEnabled(!muteSystem());
                scroll.setHorizontalScrollBarEnabled(false);
                scroll.setClipChildren(false);scroll.setClipToPadding(false);scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
                LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);row.setClipToPadding(false);
                int edgePadding=px(96);
                int vertPad=Math.max(px(32),px(glowRadiusSetting()+14));
                row.setPadding(edgePadding,vertPad,edgePadding,vertPad);

                final SpringStage rowStage=new SpringStage(row,false);
                recommendationSpringStages.add(rowStage);
                final int appColor=extractAppColor(pkg);
                final int glowColor=resolveGlowColor(pkg);
                final int surfaceTint=glowColor!=0?glowColor:appColor;

                for (RecommendationRepository.Item item:feed.items) {
                    LinearLayout card=new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setId(View.generateViewId()); card.setTag(pkg); card.setFocusable(true); card.setClickable(true);
                    card.setFocusableInTouchMode(true);card.setClipChildren(false);card.setClipToPadding(false);
                    card.setSoundEffectsEnabled(!muteSystem());

                    FrameLayout iconSlot=new FrameLayout(this);
                    iconSlot.setClipChildren(false);iconSlot.setClipToPadding(false);

                    int rawRad=glowRadiusSetting();
                    int spread=px(Math.round(rawRad*0.68f));
                    View glow=new View(this);
                    glow.setBackground(iconGlowDrawable(glowColor,false,Math.min(cardWidth,artHeight)/2f,spread,glowIntensity()));
                    glow.setAlpha(0f);
                    glow.setVisibility(View.INVISIBLE);
                    FrameLayout.LayoutParams glowLp=new FrameLayout.LayoutParams(-1,-1);
                    glowLp.setMargins(-spread,-spread,-spread,-spread);
                    iconSlot.addView(glow,glowLp);

                    FrameLayout picture=new FrameLayout(this) {
                        private final android.graphics.Paint halo=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                        @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
                            super.dispatchDraw(canvas);
                            if(card.isFocused() && !springFocusActive()) {
                                float rad=px(22);
                                halo.setStyle(android.graphics.Paint.Style.STROKE);
                                halo.setStrokeWidth(Math.max(2f,px(2.4f)));
                                halo.setColor(store.flag("contrast")?accent():0xE8FFFFFF);
                                float inset=halo.getStrokeWidth()/2f;
                                android.graphics.RectF rect=new android.graphics.RectF(inset,inset,getWidth()-inset,getHeight()-inset);
                                float innerRad=Math.max(0f,rad-inset);
                                canvas.drawRoundRect(rect,innerRad,innerRad,halo);
                            }
                        }
                    };
                    picture.setClipToOutline(true);
                    picture.setOutlineProvider(new android.view.ViewOutlineProvider() {
                        @Override public void getOutline(View view,android.graphics.Outline outline) {
                            outline.setRoundRect(0,0,view.getWidth(),view.getHeight(),px(22));
                        }
                    });
                    picture.setBackground(glassSurface(picture,false,true,false,surfaceTint));
                    iconSlot.addView(picture,new FrameLayout.LayoutParams(-1,-1));
                    card.addView(iconSlot,new LinearLayout.LayoutParams(-1,px(artHeight)));

                    final int[] naturalWidth={px(cardWidth)};
                    final ImageView[] imgRef=new ImageView[1];
                    if (!item.artwork.isEmpty()) {
                        ImageView image=new ImageView(this) {
                            @Override public void setImageBitmap(android.graphics.Bitmap bitmap) {
                                super.setImageBitmap(bitmap);
                                if(bitmap==null||destroyed||current!=serial||drawer)return;
                                if(!instantFocus()){setAlpha(0f);animate().alpha(1f).setDuration(200).start();}
                                naturalWidth[0]=artworkWidth(bitmap.getWidth(),bitmap.getHeight(),px(artHeight),screenWidth-px(96));
                                android.view.ViewGroup.LayoutParams params=card.getLayoutParams();
                                if(params!=null && params.width!=naturalWidth[0]) {
                                    params.width=naturalWidth[0];
                                    card.setLayoutParams(params);
                                }
                            }
                        };
                        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        imgRef[0]=image;
                        picture.addView(image,new FrameLayout.LayoutParams(-1,-1));
                        images.show(image,item.artwork,screenWidth-px(96),px(artHeight));
                    }
                    TextView title=text(item.title,recommendationTextSize(size),foreground()); title.setMaxLines(1); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    title.setGravity(Gravity.CENTER_VERTICAL);title.setPadding(px(4),px(4),px(4),0);
                    card.addView(title,new LinearLayout.LayoutParams(-1,px(recommendationTitleHeight(size))));
                    card.setContentDescription(item.title+" · "+name(pkg)); card.setOnClickListener(v->openTitle(item));

                    card.setOnFocusChangeListener((v,has)->{
                        boolean useSpring=springFocusActive();
                        String motion=focusMotionStyle();
                        float zoom=focusZoomScale(true);
                        android.view.animation.Interpolator interp=motionTileInterpolator(motion,useSpring);
                        int dur=motionTileDurationMs(motion,has,useSpring);
                        boolean bloom="bloom".equals(motion);
                        boolean tilt="tilt".equals(motion);
                        boolean whip="whip".equals(motion);
                        boolean levitate="levitate".equals(motion);

                        card.animate().translationZ(has?px(levitate?20:16):0).setDuration(focusDuration(dur)).start();
                        picture.setBackground(glassSurface(picture,false,true,has&&!useSpring,surfaceTint));
                        picture.invalidate();
                        picture.animate().cancel();
                        if(has && tilt) {
                            picture.setCameraDistance(cameraDistPx());
                            picture.setRotationY(lastUserNavDir*4.5f);
                        } else if(has && whip) {
                            picture.setRotation(lastUserNavDir*1.9f);
                        }
                        picture.animate().scaleX(has?zoom:1f).scaleY(has?zoom:1f)
                                .translationY(has?focusLift():0f)
                                .translationZ(has?px(levitate?16:12):0)
                                .rotation(0f).rotationX(0f).rotationY(0f)
                                .setInterpolator(interp).setDuration(focusDuration(dur)).start();

                        if(imgRef[0]!=null) {
                            if(!instantFocus()&&store.flag("focus_parallax",true)) {
                                imgRef[0].animate().cancel();
                                if(has && tilt) imgRef[0].setTranslationX(lastUserNavDir*px(4));
                                float imgSc=has?(bloom||tilt?1.06f:1.045f):1f;
                                imgRef[0].animate().scaleX(imgSc).scaleY(imgSc).translationX(0f)
                                        .setInterpolator(bloom||tilt?silkEase:crispDecel).setDuration(focusDuration(has?(bloom?300:280):180)).start();
                            } else {
                                imgRef[0].setScaleX(1f); imgRef[0].setScaleY(1f); imgRef[0].setTranslationX(0f);
                            }
                        }

                        title.animate().cancel();
                        title.animate().alpha(has?1f:0.76f)
                                .translationY(has&&useSpring?px(3):0f)
                                .setInterpolator(crispDecel).setDuration(focusDuration(has?200:150)).start();
                        title.setTextColor(has?foreground():muted());

                        if(useSpring && rowStage!=null) {
                            glow.animate().cancel();
                            glow.setAlpha(0f);
                            glow.setVisibility(View.INVISIBLE);
                            if(has) {
                                int w=picture.getWidth()>0?picture.getWidth():naturalWidth[0];
                                int h=picture.getHeight()>0?picture.getHeight():px(artHeight);
                                rowStage.onTileFocused(card,picture,w,h,glowColor);
                            } else {
                                rowStage.onTileUnfocused(card,picture);
                            }
                        } else {
                            if(rowStage!=null) rowStage.hideImmediate();
                            boolean showGlow=has&&store.flag("ambient_glow",false)&&!backgroundGlow()&&glowColor!=0;
                            glow.setVisibility(showGlow?View.VISIBLE:View.INVISIBLE);
                            glow.animate().cancel();
                            if(showGlow) {
                                if(bloom) {
                                    glow.setAlpha(0f); glow.setScaleX(1.22f); glow.setScaleY(1.22f);
                                    glow.animate().alpha(1f).scaleX(1f).scaleY(1f).setInterpolator(silkEase).setDuration(focusDuration(250)).start();
                                } else {
                                    glow.setScaleX(0.88f); glow.setScaleY(0.88f);
                                    glow.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(focusDuration(180)).start();
                                }
                            } else {
                                glow.setAlpha(0f);
                            }
                        }

                        if(has){updateAmbient(pkg, card);revealHorizontalFocus(card,vertPad);}
                    });
                    card.addOnLayoutChangeListener((v,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
                        if(v.hasFocus()&&(left!=oldLeft||right!=oldRight||top!=oldTop||bottom!=oldBottom)){
                            if(springFocusActive() && rowStage!=null) {
                                int w=picture.getWidth()>0?picture.getWidth():naturalWidth[0];
                                int h=picture.getHeight()>0?picture.getHeight():px(artHeight);
                                rowStage.onTileFocused(card,picture,w,h,glowColor);
                            }
                            revealHorizontalFocus(v,vertPad);
                        }
                    });
                    card.setOnKeyListener((v,key,event)->{
                        if (key==KeyEvent.KEYCODE_BACK) { if(event.getAction()==KeyEvent.ACTION_UP){View source=views.get(pkg);if(source!=null)source.requestFocus();else if(focusedFavorite!=null)focusedFavorite.requestFocus();} return true; } return false;
                    });
                    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(naturalWidth[0],px(artHeight+recommendationTitleHeight(size)));
                    if(rowViews.size()+1<feed.items.size())lp.rightMargin=px(40);
                    row.addView(card,lp); rowViews.add(card);
                }
                scroll.addView(rowStage.host);section.addView(scroll);section.setVisibility(View.VISIBLE);applyViewSoundPolicy(section);wireNavigation();
            });
        }
        showRecentRow();
        if(recentSection!=null) applyViewSoundPolicy(recentSection);
        wireNavigation();
    }
    private int artworkWidth(int width,int height,int targetHeight,int limit) {
        if(width<=0||height<=0)return Math.min(limit,targetHeight*16/9);
        return Math.max(px(64),Math.min(limit,(int)Math.round((double)width*targetHeight/height)));
    }
    private void revealHorizontalFocus(View view) {
        revealHorizontalFocus(view,0);
    }
    private void glideHomeScrollTo(int target) {
        if(destroyed || homeScroll==null) return;
        final int currentY = homeScroll.getScrollY();
        if(Math.abs(currentY - target) <= 2) {
            homeScrollTarget = target;
            return;
        }
        if(homeScrollTarget == target && homeScrollAnimator != null && homeScrollAnimator.isRunning()) {
            return;
        }
        homeScrollTarget = target;
        if(homeScrollAnimator != null) homeScrollAnimator.cancel();

        int distance = Math.abs(target - currentY);
        int duration = (int)focusDuration(Math.min(480, Math.max(280, 240 + distance / 4)));
        homeScrollAnimator = android.animation.ValueAnimator.ofInt(currentY, target);
        homeScrollAnimator.setDuration(duration);
        homeScrollAnimator.setInterpolator(new android.view.animation.PathInterpolator(0.16f, 1f, 0.30f, 1f));
        homeScrollAnimator.addUpdateListener(anim -> {
            if(homeScroll != null) {
                homeScroll.scrollTo(0, (Integer) anim.getAnimatedValue());
            }
        });
        homeScrollAnimator.start();
    }
    private void positionHomeSection(View focused) {
        if(restoringPage||homeScroll==null||homePage==null||focused==null||!focused.hasFocus())return;
        if(topPillViews.contains(focused)||header.hasFocus()||(glanceWidget!=null && focused==glanceWidget)) {
            glideHomeScrollTo(0);
            return;
        }
        boolean hasRow1 = showHomeIconsRow() && !appViews.isEmpty();
        if(!isHomeGrid() && appViews.contains(focused)) {
            glideHomeScrollTo(0);
            return;
        }
        int viewH=homeScroll.getHeight()>0?homeScroll.getHeight():screenHeight;
        int currentY=homeScroll.getScrollY();
        int maxScroll=Math.max(0,homePage.getHeight()-viewH);

        if(dockViews.contains(focused)) {
            glideHomeScrollTo((!hasRow1 && contentRows.isEmpty()) ? 0 : maxScroll);
            return;
        }
        if(isHomeGrid() && appViews.contains(focused)) {
            if(!appRows.isEmpty() && appRows.get(0).contains(focused)) {
                glideHomeScrollTo(0);
                return;
            }
            android.graphics.Rect bounds=new android.graphics.Rect(0,0,focused.getWidth(),focused.getHeight());
            homePage.offsetDescendantRectToMyCoords(focused,bounds);

            int target=Math.max(0,Math.min(maxScroll,bounds.bottom+px(32)-viewH));
            glideHomeScrollTo(target);
            return;
        }
        View section=focused;
        // Include the section heading and row padding, rather than just the focused card.
        while(section.getParent() instanceof View && section.getParent()!=homePage
                && section.getParent()!=contentRail) section=(View)section.getParent();
        if(section.getParent()!=homePage && section.getParent()!=contentRail)return;
        if(!hasRow1 && !contentRows.isEmpty() && contentRows.get(0).contains(focused)) {
            glideHomeScrollTo(0);
            return;
        }
        android.graphics.Rect bounds=new android.graphics.Rect(0,0,section.getWidth(),section.getHeight());
        homePage.offsetDescendantRectToMyCoords(section,bounds);

        // Anchor each lower row cleanly near the bottom so the row beneath it stays below the fold.
        int target=Math.max(0,Math.min(maxScroll,bounds.bottom+px(36)-viewH));
        glideHomeScrollTo(target);
    }
    private void glideDrawerScrollTo(int target) {
        if(destroyed || drawerScroll==null) return;
        final int currentY = drawerScroll.getScrollY();
        if(currentY == target) {
            drawerScrollTarget = target;
            return;
        }
        if(drawerScrollTarget == target && drawerScrollAnimator != null && drawerScrollAnimator.isRunning()) {
            return;
        }
        drawerScrollTarget = target;
        if(drawerScrollAnimator != null) drawerScrollAnimator.cancel();

        int distance = Math.abs(target - currentY);
        int duration = (int)focusDuration(Math.min(460, Math.max(340, 300 + distance / 4)));
        drawerScrollAnimator = android.animation.ValueAnimator.ofInt(currentY, target);
        drawerScrollAnimator.setDuration(duration);
        drawerScrollAnimator.setInterpolator(new android.view.animation.PathInterpolator(0.18f, 1f, 0.32f, 1f));
        drawerScrollAnimator.addUpdateListener(anim -> {
            if(drawerScroll != null) {
                drawerScroll.scrollTo(0, (Integer) anim.getAnimatedValue());
            }
        });
        drawerScrollAnimator.start();
    }
    private void centerDrawerChild(View focused) {
        if(restoringPage || destroyed || !drawer || drawerScroll==null || drawerPage==null || focused==null || !focused.hasFocus()) return;
        if(focused==searchBar || (views.get("drawer.home")!=null&&focused==views.get("drawer.home")) || (views.get("drawer.settings")!=null&&focused==views.get("drawer.settings"))) {
            if(drawerFocusTitle!=null) drawerFocusTitle.animate().alpha(1f).setDuration(180).start();
            glideDrawerScrollTo(0);
            return;
        }
        if(dockViews.contains(focused)) {
            if(drawerFocusTitle!=null) drawerFocusTitle.animate().alpha(0f).setDuration(150).start();
            glideDrawerScrollTo(Math.max(0,drawerPage.getHeight()-drawerScroll.getHeight()));
            return;
        }
        if(!appRows.isEmpty() && appRows.get(0).contains(focused)) {
            if(drawerFocusTitle!=null) drawerFocusTitle.animate().alpha(1f).setDuration(180).start();
            glideDrawerScrollTo(0);
            return;
        }
        if(drawerFocusTitle!=null) drawerFocusTitle.animate().alpha(0f).setDuration(150).start();
        android.graphics.Rect bounds=new android.graphics.Rect(0,0,focused.getWidth(),focused.getHeight());
        drawerPage.offsetDescendantRectToMyCoords(focused,bounds);
        int viewH=drawerScroll.getHeight()>0?drawerScroll.getHeight():screenHeight;
        int room=Math.max(0,viewH-bounds.height());
        int target=Math.max(0,bounds.top-room/2);
        int maxScroll=Math.max(0,drawerPage.getHeight()-viewH);
        target=Math.min(target,maxScroll);
        glideDrawerScrollTo(target);
    }
    private void revealHorizontalFocus(View view,int verticalPad) {
        // Reveal room for the focus lift and full radial glow halo, not only the unscaled tile bounds.
        view.post(()->{
            if(!view.hasFocus()||!view.isAttachedToWindow())return;
            int pad=Math.max(px(72),px(glowRadiusSetting()+18));
            android.graphics.Rect area=new android.graphics.Rect(-pad,-verticalPad,view.getWidth()+pad,view.getHeight()+verticalPad);
            view.requestRectangleOnScreen(area,false);
        });
    }
    private List<String> lastRecentAppsLoaded=new ArrayList<>();
    private void showRecentRow() {
        if(homePage==null || drawer || !store.flag("recents", true)) {
            if(recentSpringStage!=null){recentSpringStage.stop();recentSpringStage=null;}
            if(recentSection!=null && recentSection.getParent()==homePage)homePage.removeView(recentSection);
            recentSection=null;
            lastRecentAppsLoaded.clear();
            syncHomeBottomAnchor();
            return;
        }
        List<String> recent=new ArrayList<>();
        for(String pkg:store.list("recent_apps"))if(byPackage.containsKey(pkg))recent.add(pkg);
        if(recent.isEmpty()) {
            if(recentSpringStage!=null){recentSpringStage.stop();recentSpringStage=null;}
            if(recentSection!=null && recentSection.getParent()==homePage)homePage.removeView(recentSection);
            recentSection=null;
            lastRecentAppsLoaded.clear();
            syncHomeBottomAnchor();
            return;
        }
        if(recentSection!=null && recentSection.getParent()==homePage && recent.equals(lastRecentAppsLoaded)) {
            syncHomeBottomAnchor();
            return;
        }
        lastRecentAppsLoaded=new ArrayList<>(recent);
        if(recentSpringStage!=null){recentSpringStage.stop();recentSpringStage=null;}
        if(recentSection!=null && recentSection.getParent()==homePage)homePage.removeView(recentSection);
        recentSection=null;
        recentSection=new LinearLayout(this);recentSection.setOrientation(LinearLayout.VERTICAL);
        recentSection.setClipChildren(false);recentSection.setClipToPadding(false);
        recentSection.setPadding(px(12),px(12),px(12),px(12));
        recentSection.setBackground(dockLiquidGlassDrawable(recentSection,26f));
        final LinearLayout section=recentSection;
        final FrameLayout viewport=new FrameLayout(this);
        viewport.setClipChildren(false);viewport.setClipToPadding(false);
        section.addView(viewport,new LinearLayout.LayoutParams(-1,-2));
        final List<View> rowViews=new ArrayList<>();contentRows.add(rowViews);
        final int[] laidOutWidth={-1};
        Runnable fitRow=()->{
            int width=section.getWidth()-section.getPaddingLeft()-section.getPaddingRight();
            if(width<=0 || width==laidOutWidth[0] || section!=recentSection)return;
            laidOutWidth[0]=width;
            View focused=getCurrentFocus();String focusedPkg=focused!=null&&rowViews.contains(focused)?String.valueOf(focused.getTag()):null;
            if(recentSpringStage!=null)recentSpringStage.stop();
            viewport.removeAllViews();rowViews.clear();
            int gap=px(24),safeEdge=Math.max(px(24),px(glowRadiusSetting()+8));
            int maxCardHeight=px(220);
            int maxCardWidth=Math.round(maxCardHeight*16f/9f);
            RecentShortcutLayout.Plan plan=RecentShortcutLayout.fit(width,recent.size(),px(280),maxCardWidth,gap,safeEdge,Math.max(1f,focusZoomScale(true,false)));
            LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setClipChildren(false);row.setClipToPadding(false);
            int verticalPad=px(10);
            row.setPadding(plan.edge,verticalPad,plan.edge,verticalPad);
            for(int i=0;i<plan.widths.length;i++){
                int cardWidth=plan.widths[i];
                int cardHeight=Math.min(maxCardHeight,Math.max(1,Math.round(cardWidth*9f/16f)));
                View tile=appTile(recent.get(i),cardWidth,cardHeight,true,true,false);
                LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(cardWidth,cardHeight);
                if(i+1<plan.widths.length)cell.rightMargin=gap;
                row.addView(tile,cell);rowViews.add(tile);
            }
            recentSpringStage=new SpringStage(row,false,false);
            viewport.addView(recentSpringStage.host,new FrameLayout.LayoutParams(-1,-2));
            applyViewSoundPolicy(viewport);wireNavigation();
            syncHomeBottomAnchor();
            if(focusedPkg!=null){
                View restore=null;for(View tile:rowViews)if(focusedPkg.equals(tile.getTag()))restore=tile;
                if(restore==null&&!rowViews.isEmpty())restore=rowViews.get(rowViews.size()-1);
                if(restore!=null)restore.requestFocus();
            } else if(appViews.isEmpty() && !isBladeActive && !rowViews.isEmpty() && (getCurrentFocus()==null || dockViews.contains(getCurrentFocus()))) {
                rowViews.get(0).requestFocus();
            }
        };
        section.addOnLayoutChangeListener((v,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{ fitRow.run(); if(bottom-top!=oldBottom-oldTop) syncHomeBottomAnchor(); });
        section.post(fitRow);
        LinearLayout.LayoutParams place=new LinearLayout.LayoutParams(-1,-2);place.topMargin=showHomeIconsRow()?px(20):0;place.bottomMargin=px(88);
        homePage.addView(recentSection,Math.max(0,homePage.getChildCount()-(dockBar!=null && dockBar.getParent()==homePage?1:0)),place);
        syncHomeBottomAnchor();
    }

    private void appMenu(String pkg) {
        if(isAppLocked(pkg)) {
            promptAppPin(pkg, ()->showAppMenu(pkg));
            return;
        }
        showAppMenu(pkg);
    }

    private void showAppMenu(String pkg) {
        List<String> labels=new ArrayList<>(); List<Runnable> actions=new ArrayList<>();
        List<String> favorite=favorites(); boolean pinned=favorite.contains(pkg);
        add(labels,actions,"Use original artwork: "+onOff(store.flag("icon_original."+pkg)),()->{
            store.setFlag("icon_original."+pkg,!store.flag("icon_original."+pkg));IconStylingEngine.clearCache();rebuildContentInPlace();showAppMenu(pkg);
        });
        add(labels,actions,"§HOME ROW",null);
        add(labels,actions,pinned?"Move on Home":"Add to Home",()->{
            if (pinned) { closeBlade(); enterMoveMode(pkg, false); }
            else {
                List<String> removed=store.list("removed_favorites"); removed.remove(pkg); store.list("removed_favorites",removed);
                if (!favorite.contains(pkg)) favorite.add(pkg);
                store.list("favorites",favorite); render(); toast("Added to Home");
            }
        });
        if (drawer) {
            add(labels,actions,"Reorder in All Apps",()->{
                closeBlade();
                enterMoveMode(pkg, true);
            });
        }
        if (pinned) {
            add(labels,actions,"Replace with another app",()->chooseApp("Replace "+name(pkg),true,chosen->{
                List<String> removed=store.list("removed_favorites"); removed.remove(chosen);
                if (!removed.contains(pkg)) removed.add(pkg);
                store.list("removed_favorites",removed);
                List<String> latest=store.list("favorites"); int index=latest.indexOf(pkg);
                if(index>=0) latest.set(index,chosen); else if(!latest.contains(chosen)) latest.add(chosen);
                store.list("favorites",latest); lastFocus=chosen; render();
            },()->showAppMenu(pkg)));
            add(labels,actions,"Remove from Home",()->{
                List<String> removed=store.list("removed_favorites");
                if (!removed.contains(pkg)) removed.add(pkg);
                store.list("removed_favorites",removed);
                favorite.remove(pkg); store.list("favorites",favorite); lastFocus=ALL; render();
                toast("Removed from Home. Still available in All Apps.");
            });
        }
        add(labels,actions,"§SECURITY",null);
        if(isAppLocked(pkg)) {
            add(labels,actions,"Change PIN",()->promptSetAppPin(pkg,false,()->showAppMenu(pkg)));
            add(labels,actions,"Unlock app",()->{
                setAppPin(pkg,"");
                toast(name(pkg)+" unlocked");
                if(sfx!=null) sfx.playDetent(0.5f,50);
                showAppMenu(pkg);
            });
        } else {
            add(labels,actions,"Lock app",()->promptSetAppPin(pkg,true,()->showAppMenu(pkg)));
        }
        add(labels,actions,"§CUSTOMIZE TILE",null);
        add(labels,actions,"Rename tile: "+name(pkg),()->rename(pkg));
        add(labels,actions,"Artwork: "+(store.flag("home_banner."+pkg)?"Banner":"Icon"),()->artworkMenu(pkg));
        add(labels,actions,"Tile glow: "+appGlowOverrideName(pkg),()->appGlowMenu(pkg));
        add(labels,actions,"Category: "+getAppCategory(pkg),()->chooseCategoryForApp(pkg,()->showAppMenu(pkg)));
        add(labels,actions,"Section: "+(utility(pkg)?"TV utilities":"Apps"),()->{
            store.setFlag("utility."+pkg,!utility(pkg));syncFavorites();render();showAppMenu(pkg);
        });
        add(labels,actions,"Hide app from launcher",()->{
            List<String> hidden=store.list("hidden_apps");
            if(!hidden.contains(pkg))hidden.add(pkg);
            store.list("hidden_apps",hidden);
            List<String> favs=store.list("favorites");
            favs.remove(pkg);
            store.list("favorites",favs);
            refreshApps();
            render();
            toast(name(pkg)+" hidden. Restore in App Layout settings.");
            closeBlade();
        });
        add(labels,actions,"§CONTENT",null);
        RecommendationRepository.Feed known=recommendations.cached(pkg);
        String status=store.recommendations(pkg)?"Recommendations: On":known!=null&&known.items.isEmpty()
                ?"Recommendations: Unavailable":"Recommendations: Off";
        if (!store.flag("recommendations_master") && store.recommendations(pkg)) status="Recommendations: On · paused";
        add(labels,actions,status,()->toggleAppRecommendations(pkg));
        add(labels,actions,"Featured banner source",()->{
            store.set("featured_source",pkg); store.setFlag("featured",true); render(); bannerMenu();
        });
        menu(name(pkg),labels,actions,null);
    }
    private void enterMoveMode(String pkg, boolean inDrawer) {
        if (pkg == null || pkg.isEmpty()) return;
        if (inDrawer) {
            store.set("drawer_sort", "custom");
            refreshApps();
        }
        List<String> baseOrder;
        if (!inDrawer) {
            baseOrder = new ArrayList<>(favorites());
        } else {
            baseOrder = new ArrayList<>();
            List<String> hidden = store.list("hidden_apps");
            for (AppCatalog.App a : apps) {
                if (!hidden.contains(a.pkg)) baseOrder.add(a.pkg);
            }
        }
        if (!baseOrder.contains(pkg)) return;
        moveOriginalOrder = new ArrayList<>(baseOrder);
        moveWorkingOrder = new ArrayList<>(baseOrder);
        moving = pkg;
        lastFocus = pkg;
        lastMoveRepeatMs = 0L;

        View existing = (drawer == inDrawer) ? views.get(pkg) : null;
        if (existing != null && appViews.contains(existing) && existing.isAttachedToWindow()) {
            applyMoveModeVisuals(true);
            existing.requestFocus();
            if (sfx != null) sfx.playSelect(existing, screenWidth);
            return;
        }
        drawer = inDrawer;
        render();
        if (root != null) {
            root.post(() -> {
                if (!moving.isEmpty()) {
                    applyMoveModeVisuals(true);
                    View t = views.get(moving);
                    if (t != null) t.requestFocus();
                }
            });
        }
    }

    private boolean handleMoveModeKey(KeyEvent event) {
        if (event == null || moving.isEmpty()) return false;
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        boolean up = event.getAction() == KeyEvent.ACTION_UP;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                || code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (!down) return true;
            long now = android.os.SystemClock.uptimeMillis();
            if (event.getRepeatCount() > 0 && now - lastMoveRepeatMs < 130L) return true;
            lastMoveRepeatMs = now;
            boolean isGrid = drawer || isHomeGrid();
            int cols = columns(drawer);
            int delta = code == KeyEvent.KEYCODE_DPAD_LEFT ? -1
                    : code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1
                    : (isGrid && code == KeyEvent.KEYCODE_DPAD_UP) ? -cols
                    : (isGrid && code == KeyEvent.KEYCODE_DPAD_DOWN) ? cols : 0;
            if (delta != 0) {
                stepMoveInPlace(delta, code);
            } else {
                bumpMoveBoundary(0, code == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) {
            if (up) commitMoveMode();
            return true;
        }
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            if (up) cancelMoveMode();
            return true;
        }
        return false;
    }

    private void bumpMoveBoundary(int dirX, int dirY) {
        View tile = views.get(moving);
        if (tile == null) return;
        if (sfx != null) sfx.playDetent(0.5f, 15);
        float bx = dirX * px(14);
        float by = dirY * px(10);
        tile.animate().cancel();
        tile.animate()
                .translationX(bx)
                .translationY(by)
                .setDuration(75)
                .setInterpolator(crispDecel)
                .withEndAction(() -> tile.animate()
                        .translationX(0f)
                        .translationY(0f)
                        .setDuration(140)
                        .setInterpolator(crispDecel)
                        .start())
                .start();
    }

    private void applyMoveModeVisuals(boolean active) {
        String hintStr = (drawer || isHomeGrid())
                ? "◀ ▶ ▲ ▼  Move · OK to place · Back to cancel"
                : "◀ ▶  Move · OK to place · Back to cancel";
        if (homeMoveHintView != null) {
            homeMoveHintView.setText(active ? hintStr : "");
            homeMoveHintView.setTextColor(active ? accent() : muted());
        }
        if (drawer && drawerFocusTitle != null) {
            if (active) {
                drawerFocusTitle.setText("Moving: " + name(moving) + " · OK to place · Back to cancel");
                drawerFocusTitle.setTextColor(accent());
            } else {
                drawerFocusTitle.setText(name(lastFocus));
                drawerFocusTitle.setTextColor(foreground());
            }
        }
        SpringStage activeStage = drawer ? drawerSpringStage : homeSpringStage;
        if (active && activeStage != null) {
            activeStage.hideImmediate();
        }
        View movingTile = views.get(moving);
        for (View v : appViews) {
            if (v == null) continue;
            boolean isHeld = active && v == movingTile;
            View pic = v.findViewWithTag("tile_picture");
            View ring = v.findViewWithTag("tile_focus_ring");
            if (active) {
                if (isHeld) {
                    v.animate().alpha(1f).translationZ(px(28)).setDuration(160).setInterpolator(crispDecel).start();
                    if (pic != null) {
                        pic.animate().scaleX(1.13f).scaleY(1.13f).translationY(-px(12)).translationZ(px(20))
                                .setDuration(180).setInterpolator(crispDecel).start();
                    }
                    if (ring != null) {
                        ring.setElevation(px(26));
                        ring.setVisibility(View.VISIBLE);
                        ring.setAlpha(1f);
                        ring.invalidate();
                    }
                } else {
                    v.animate().alpha(0.58f).translationZ(0f).setDuration(160).setInterpolator(crispDecel).start();
                    if (pic != null) {
                        pic.animate().scaleX(0.95f).scaleY(0.95f).translationY(0f).translationZ(0f)
                                .setDuration(160).setInterpolator(crispDecel).start();
                    }
                    if (ring != null) {
                        ring.setVisibility(View.GONE);
                    }
                }
            } else {
                boolean isFocused = v.isFocused() || v == movingTile;
                float zoom = focusZoomScale(drawer, drawer);
                v.animate().alpha(1f).translationZ(isFocused ? px(16) : 0f).setDuration(180).setInterpolator(crispDecel).start();
                if (pic != null) {
                    pic.animate().scaleX(isFocused ? zoom : 1f).scaleY(isFocused ? zoom : 1f)
                            .translationY(isFocused ? focusLift(drawer) : 0f)
                            .translationZ(isFocused ? px(12) : 0f)
                            .setDuration(190).setInterpolator(crispDecel).start();
                }
                if (ring != null) {
                    boolean showStatic = isFocused && !springFocusActive(drawer) && !"none".equals(focusGlassStyle(drawer));
                    ring.setVisibility(showStatic ? View.VISIBLE : View.GONE);
                    ring.invalidate();
                }
            }
        }
    }

    private void stepMoveInPlace(int delta, int keyCode) {
        if (moving.isEmpty() || appViews.isEmpty()) return;
        View tile = views.get(moving);
        int from = appViews.indexOf(tile);
        if (tile == null || from < 0) return;
        int to = Math.max(0, Math.min(appViews.size() - 1, from + delta));
        if (to == from) {
            int dx = keyCode == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
            int dy = keyCode == KeyEvent.KEYCODE_DPAD_UP ? -1 : keyCode == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0;
            bumpMoveBoundary(dx, dy);
            return;
        }
        if (sfx != null) sfx.playDetent(0.5f, Math.max(10, Math.min(90, to * 100 / Math.max(1, appViews.size() - 1))));
        reorderVisibleTilesInPlace(from, to);
        if (moveWorkingOrder != null && from < moveWorkingOrder.size()) {
            String movedPkg = moveWorkingOrder.remove(from);
            moveWorkingOrder.add(Math.min(to, moveWorkingOrder.size()), movedPkg);
        }
    }

    private void reorderVisibleTilesInPlace(int from, int to) {
        if (from == to || from < 0 || to < 0 || from >= appViews.size() || to >= appViews.size()) return;
        final View movedTile = appViews.get(from);

        // Single-row horizontal rail on Home
        if (!drawer && !isHomeGrid() && homeAppsRow != null && homeAppsRow.getChildCount() == appViews.size()) {
            final Map<View, Float> oldX = new HashMap<>(appViews.size() * 2);
            for (View v : appViews) {
                oldX.put(v, v.getLeft() + v.getTranslationX());
            }
            appViews.remove(from);
            appViews.add(to, movedTile);
            if (!appRows.isEmpty()) {
                appRows.get(0).clear();
                appRows.get(0).addAll(appViews);
            }
            homeAppsRow.removeViewAt(from);
            homeAppsRow.addView(movedTile, to);
            for (int i = 0; i < homeAppsRow.getChildCount(); i++) {
                View c = homeAppsRow.getChildAt(i);
                ViewGroup.LayoutParams lp = c.getLayoutParams();
                if (lp instanceof LinearLayout.LayoutParams) {
                    ((LinearLayout.LayoutParams) lp).rightMargin = (i + 1 < homeAppsRow.getChildCount()) ? homeRowIconSpacing : 0;
                }
            }
            homeAppsRow.requestLayout();
            movedTile.requestFocus();
            final android.view.ViewTreeObserver vto = homeAppsRow.getViewTreeObserver();
            vto.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    if (vto.isAlive()) vto.removeOnPreDrawListener(this);
                    for (View v : appViews) {
                        Float prev = oldX.get(v);
                        if (prev == null) continue;
                        float dx = prev - v.getLeft();
                        if (Math.abs(dx) > 0.5f) {
                            v.animate().cancel();
                            v.setTranslationX(dx);
                            v.animate()
                                    .translationX(0f)
                                    .setDuration(220)
                                    .setInterpolator(crispDecel)
                                    .withEndAction(v == movedTile ? () -> {
                                        if (glassRefractionEnabled()) refreshIconGlassSurfaces();
                                    } : null)
                                    .start();
                        }
                    }
                    revealHorizontalFocus(movedTile, 0);
                    return true;
                }
            });
            return;
        }

        // Grid layout (Home Grid or All Apps Drawer)
        final Map<View, int[]> oldLoc = new HashMap<>(appViews.size() * 2);
        for (View v : appViews) {
            int[] loc = new int[2];
            v.getLocationInWindow(loc);
            oldLoc.put(v, loc);
        }
        // Collect row containers in order
        List<LinearLayout> rowContainers = new ArrayList<>();
        List<Integer> rowCaps = new ArrayList<>();
        for (List<View> row : appRows) {
            if (row.isEmpty()) continue;
            android.view.ViewParent p = row.get(0).getParent();
            if (p instanceof LinearLayout) {
                rowContainers.add((LinearLayout) p);
                rowCaps.add(row.size());
            }
        }
        if (rowContainers.isEmpty()) return;

        appViews.remove(from);
        appViews.add(to, movedTile);

        // Detach all tiles from their rows and re-insert in new order preserving row capacities & margins
        List<ViewGroup.LayoutParams> slotLps = new ArrayList<>(appViews.size());
        for (LinearLayout rc : rowContainers) {
            for (int i = 0; i < rc.getChildCount(); i++) {
                slotLps.add(rc.getChildAt(i).getLayoutParams());
            }
            rc.removeAllViews();
        }
        int idx = 0;
        for (int r = 0; r < rowContainers.size(); r++) {
            LinearLayout rc = rowContainers.get(r);
            int cap = rowCaps.get(r);
            List<View> navRow = appRows.get(r);
            navRow.clear();
            for (int c = 0; c < cap && idx < appViews.size(); c++) {
                View tile = appViews.get(idx);
                ViewGroup.LayoutParams lp = idx < slotLps.size() ? slotLps.get(idx) : tile.getLayoutParams();
                rc.addView(tile, lp);
                navRow.add(tile);
                idx++;
            }
        }
        wireNavigation();
        movedTile.requestFocus();
        final View anchor = rowContainers.get(0);
        final android.view.ViewTreeObserver vto = anchor.getViewTreeObserver();
        vto.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (vto.isAlive()) vto.removeOnPreDrawListener(this);
                int[] cur = new int[2];
                for (View v : appViews) {
                    int[] prev = oldLoc.get(v);
                    if (prev == null) continue;
                    v.getLocationInWindow(cur);
                    float dx = prev[0] - cur[0];
                    float dy = prev[1] - cur[1];
                    if (Math.abs(dx) > 0.5f || Math.abs(dy) > 0.5f) {
                        v.animate().cancel();
                        v.setTranslationX(dx);
                        v.setTranslationY(dy);
                        v.animate()
                                .translationX(0f)
                                .translationY(0f)
                                .setDuration(220)
                                .setInterpolator(crispDecel)
                                .withEndAction(v == movedTile ? () -> {
                                    if (glassRefractionEnabled()) refreshIconGlassSurfaces();
                                } : null)
                                .start();
                    }
                }
                if (!drawer && homeScroll != null) positionHomeSection(movedTile);
                else if (drawer && drawerScroll != null) centerDrawerChild(movedTile);
                return true;
            }
        });
    }

    private void commitMoveMode() {
        if (moving.isEmpty()) return;
        String placedPkg = moving;
        if (moveWorkingOrder != null && !moveWorkingOrder.isEmpty()) {
            if (!drawer) {
                store.list("favorites", moveWorkingOrder);
            } else {
                List<String> fullCustom = new ArrayList<>(moveWorkingOrder);
                for (AppCatalog.App a : apps) {
                    if (!fullCustom.contains(a.pkg)) fullCustom.add(a.pkg);
                }
                store.list("custom_drawer_order", fullCustom);
                store.set("drawer_sort", "custom");
                refreshApps();
            }
        }
        moving = "";
        moveOriginalOrder = null;
        moveWorkingOrder = null;
        lastFocus = placedPkg;
        applyMoveModeVisuals(false);
        View tile = views.get(placedPkg);
        if (tile != null) {
            tile.requestFocus();
            if (sfx != null) sfx.playSelect(tile, screenWidth);
        }
        if (glassRefractionEnabled()) refreshIconGlassSurfaces();
    }

    private void cancelMoveMode() {
        if (moving.isEmpty()) return;
        String pkg = moving;
        if (sfx != null) sfx.playBack();
        if (moveOriginalOrder != null && moveWorkingOrder != null && !moveOriginalOrder.equals(moveWorkingOrder)) {
            int curIdx = moveWorkingOrder.indexOf(pkg);
            int origIdx = moveOriginalOrder.indexOf(pkg);
            if (curIdx >= 0 && origIdx >= 0 && curIdx < appViews.size() && origIdx < appViews.size()) {
                reorderVisibleTilesInPlace(curIdx, origIdx);
            }
        }
        moving = "";
        moveOriginalOrder = null;
        moveWorkingOrder = null;
        lastFocus = pkg;
        applyMoveModeVisuals(false);
        View tile = views.get(pkg);
        if (tile != null) tile.requestFocus();
        if (glassRefractionEnabled()) refreshIconGlassSurfaces();
    }

    private void moveFavorite(String pkg,int delta) {
        List<String> list=favorites(); int from=list.indexOf(pkg);
        if (from<0) return;
        int to=Math.max(0,Math.min(list.size()-1,from+delta));
        if (to==from) return;
        if(sfx!=null) sfx.playDetent(0.5f,Math.max(10,Math.min(90,to*100/Math.max(1,list.size()-1))));
        list.remove(from); list.add(to,pkg); store.list("favorites",list); lastFocus=pkg; render();
    }
    private void moveDrawerApp(String pkg,int delta) {
        List<String> custom=store.list("custom_drawer_order");
        if(custom.isEmpty()) {
            for(AppCatalog.App a:apps) custom.add(a.pkg);
        } else {
            for(AppCatalog.App a:apps) if(!custom.contains(a.pkg)) custom.add(a.pkg);
        }
        int from=custom.indexOf(pkg);
        if(from<0) return;
        int to=Math.max(0,Math.min(custom.size()-1,from+delta));
        if(to==from) return;
        if(sfx!=null) sfx.playDetent(0.5f,Math.max(10,Math.min(90,to*100/Math.max(1,custom.size()-1))));
        custom.remove(from); custom.add(to,pkg);
        store.list("custom_drawer_order",custom);
        store.set("drawer_sort","custom");
        lastFocus=pkg;
        refreshApps();
        render();
    }
    private void chooseCategoryForApp(String pkg,Runnable back) {
        String current=getAppCategory(pkg);
        String[] categories=new String[]{"Streaming","Gaming","News & Info","TV Utilities","Apps"};
        int selected=-1;
        for(int i=0;i<categories.length;i++){
            if(categories[i].equalsIgnoreCase(current)){selected=i;break;}
        }
        choice("Category for "+name(pkg),categories,selected,idx->{
            store.set("category."+pkg,categories[idx]);
            toast(name(pkg)+" set to "+categories[idx]);
            refreshApps();
            rebuildContentInPlace();
        },back);
    }
    private void rename(String pkg) {
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        TextView subtitle=text("Enter a custom label or leave blank to restore the original app name.",19,muted());
        LinearLayout.LayoutParams subParams=new LinearLayout.LayoutParams(-1,-2); subParams.bottomMargin=px(18);
        box.addView(subtitle,subParams);
        EditText edit=new EditText(this); edit.setText(name(pkg)); edit.setSingleLine(true);
        edit.setTextColor(foreground()); edit.setHintTextColor(muted());
        edit.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(22));
        edit.setPadding(px(18),px(14),px(18),px(14));
        edit.setBackground(shapeRadius(themed(0x1AFFFFFF,0xBB182435),accent(),2,12));
        edit.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
        edit.setSelectAllOnFocus(true);
        box.addView(edit,new LinearLayout.LayoutParams(-1,px(60)));
        Button restore=button("Restore original name",()->{
            store.set("name."+pkg,byPackage.get(pkg).originalName); refreshApps(); render(); showAppMenu(pkg);
        });
        LinearLayout.LayoutParams restoreParams=new LinearLayout.LayoutParams(-1,px(52)); restoreParams.topMargin=px(16);
        box.addView(restore,restoreParams);
        showBladePanel("Rename tile",box,"Save",()->{
            String value=edit.getText().toString().trim();
            store.set("name."+pkg,value.isEmpty()?byPackage.get(pkg).originalName:value);
            refreshApps(); render(); showAppMenu(pkg);
        },()->showAppMenu(pkg),edit);
    }
    private void artworkMenu(String pkg) {
        boolean custom=!store.value("art."+pkg,"").isEmpty();
        boolean banner=store.flag("home_banner."+pkg);
        menu(name(pkg)+" · Artwork",Arrays.asList(
                (!custom&&!banner?"✓ ":"○ ")+"App icon · Circular Home default",
                (!custom&&banner?"✓ ":"○ ")+"App banner · Widescreen artwork",
                (custom?"✓ ":"○ ")+"Choose custom photo"),
                Arrays.asList(
                        ()->{store.set("art."+pkg,"");store.setFlag("icon."+pkg,true);store.setFlag("home_banner."+pkg,false);render();showAppMenu(pkg);},
                        ()->{store.set("art."+pkg,"");store.setFlag("icon."+pkg,false);store.setFlag("home_banner."+pkg,true);render();showAppMenu(pkg);},
                        ()->pickImage("art."+pkg)),()->showAppMenu(pkg));
    }
    private void toggleAppRecommendations(String pkg) {
        if (store.recommendations(pkg)) {
            store.recommendations(pkg,false); render(); showAppMenu(pkg); return;
        }
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(TV_LISTINGS_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{TV_LISTINGS_PERMISSION}, TV_LISTINGS);
            return;
        }
        toast("Checking shared recommendations…");
        recommendations.load(pkg,feed->{
            if (feed.items.isEmpty()) {
                menu("Recommendations unavailable",Arrays.asList(feed.status,"Refresh availability","Recommendation settings"),
                        Arrays.asList(()->info("About shared content","Apps must publish accessible recommendations. An account or subscription alone does not provide this launcher with a feed.",()->showAppMenu(pkg)),
                                ()->{recommendations.clear();toggleAppRecommendations(pkg);},this::recommendationMenu),()->showAppMenu(pkg));
            } else {
                store.recommendations(pkg,true);
                if (!store.flag("recommendations_master")) store.setFlag("recommendations_master",true);
                render(); showAppMenu(pkg);
            }
        });
    }
    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(),0).versionName; }
        catch (Exception ignored) { return "0.5.5"; }
    }
    private void settingsMenu() {
        List<String> labels=new ArrayList<>(); List<Runnable> actions=new ArrayList<>();
        add(labels,actions,"@sparkles|Luma Settings",this::lumaSettingsMenu);
        add(labels,actions,"@settings|All TV Settings",()->openSystemIntent(Settings.ACTION_SETTINGS));
        add(labels,actions,"@heart|Support the Developer",this::supportDeveloperMenu);
        add(labels,actions,"@wifi|Customize from Phone\nScan QR · Live studio & wallpapers",()->phoneDropPanel(this::settingsMenu));
        menu("Settings",labels,actions,null);
    }
    private void appLayoutMenu(Runnable back) {
        List<String> labels=new ArrayList<>();
        List<Runnable> actions=new ArrayList<>();

        add(labels,actions,"@home|Home screen section\n"+homeLayoutSummary(),()->homeLayoutMenu(()->appLayoutMenu(back)));
        add(labels,actions,"@grid|All Apps section\n"+drawerLayoutSummary(),()->allAppsLayoutMenu(()->appLayoutMenu(back)));

        menu("App layout & arrangement",labels,actions,back);
    }

    private void homeLayoutMenu(Runnable back) {
        List<String> labels=new ArrayList<>();
        List<Runnable> actions=new ArrayList<>();
        boolean isGrid=isHomeGrid();
        String homeStyle=isGrid?"Grid dock":"Single-row dock";
        int homeCols=columns(false);
        String colsLabel=homeCols==4?"Large · 4 columns":homeCols==8?"Compact · 8 columns":"Comfortable · 6 columns";
        String source=store.value("featured_source","");
        String bannerState=!store.flag("featured")?"Off":source.isEmpty()?"Choose app":name(source);
        String recState=store.flag("recommendations_master")?recommendationSizeName(recommendationSize()):"Off";

        add(labels,actions,"§HOME ROWS",null);
        add(labels,actions,"Home icons row: "+onOff(showHomeIconsRow()),()->{
            store.setFlag("show_home_icons",!showHomeIconsRow());
            rebuildContentInPlace();
            homeLayoutMenu(back);
        });
        add(labels,actions,"Recent shortcuts row: "+onOff(store.flag("recents",true)),()->{
            store.setFlag("recents",!store.flag("recents",true));
            rebuildContentInPlace();
            homeLayoutMenu(back);
        });
        add(labels,actions,"Bottom dock row: "+onOff(store.flag("show_dock",true)),()->{
            boolean next=!store.flag("show_dock",true);
            store.setFlag("show_dock",next);
            if(!next) toast("Quick actions move to the top");
            rebuildContentInPlace();
            homeLayoutMenu(back);
        });

        add(labels,actions,"§LAYOUT & ORDER",null);
        add(labels,actions,"Home layout style: "+homeStyle,()->choice("Home layout style",
                new String[]{"Single-row dock · Classic horizontal scrolling dock","Grid dock · Fluid multi-row grid layout"},
                isGrid?1:0,
                idx->{
                    store.set("home_layout",idx==1?"grid":"single");
                    rebuildContentInPlace();
                },()->homeLayoutMenu(back)));

        add(labels,actions,"Home grid density: "+colsLabel,()->choice("Home grid density",
                new String[]{"Comfortable · 6 columns on Home","Compact · 8 columns on Home","Large · 4 columns on Home"},
                homeCols==8?1:homeCols==4?2:0,
                idx->{
                    store.setNumber("columns",new int[]{6,8,4}[idx]);
                    rebuildContentInPlace();
                },()->homeLayoutMenu(back)));

        add(labels,actions,"Arrange Home icons ↗",()->{
            if(!showHomeIconsRow()){toast("Turn on Home icons row first");return;}
            List<String> favs=favorites();
            if(favs.isEmpty()){toast("No apps on Home to arrange");return;}
            closeBlade();
            String startPkg=(focusedFavorite!=null && views.containsValue(focusedFavorite)) ? lastFocus : favs.get(0);
            if(!favs.contains(startPkg)) startPkg=favs.get(0);
            enterMoveMode(startPkg, false);
        });

        add(labels,actions,"Separate TV utilities on Home: "+onOff(store.flag("group_utilities",true)),()->{
            store.setFlag("group_utilities",!store.flag("group_utilities",true));
            syncFavorites();
            rebuildContentInPlace();
            homeLayoutMenu(back);
        });

        if(!store.list("removed_favorites").isEmpty()) {
            add(labels,actions,"Restore all removed Home icons",()->{
                store.list("removed_favorites",new ArrayList<>());
                store.setFlag("favorites_custom_only",false);
                syncFavorites();
                rebuildContentInPlace();
                toast("All regular apps restored to Home");
                homeLayoutMenu(back);
            });
        }

        add(labels,actions,"§HOME CONTENT",null);
        add(labels,actions,"@banner|Featured banner\n"+bannerState,this::bannerMenu);
        add(labels,actions,"@sparkles|Recommendations\n"+recState,this::recommendationMenu);

        add(labels,actions,"§HOME VISUALS",null);
        add(labels,actions,"@palette|Home app icons\n"+getIconStyleSummary(false),()->appIconsSectionMenu(false,()->homeLayoutMenu(back)));
        add(labels,actions,"@sparkles|Home focus & border\n"+focusMotionSummary(false),()->focusMotionSectionMenu(false,()->homeLayoutMenu(back)));
        add(labels,actions,"@sparkles|Home focus glow\n"+glowSummary(false),()->focusGlowSectionMenu(false,()->homeLayoutMenu(back)));

        menu("Home screen section",labels,actions,back);
    }

    private void allAppsLayoutMenu(Runnable back) {
        List<String> labels=new ArrayList<>();
        List<Runnable> actions=new ArrayList<>();
        String drawerSort=store.value("drawer_sort","alpha");
        String sortLabel="frequent".equals(drawerSort)?"Most frequently used":
                         "recent".equals(drawerSort)?"Recently launched":
                         "custom".equals(drawerSort)?"Custom manual order":"Alphabetical (A–Z)";
        String groupingLabel=store.flag("group_by_category",false)?"Category sections":
                             store.flag("group_utilities",true)?"Separate TV utilities":"Unified flat grid";
        int cols=columns(true);
        String colsLabel=cols==4?"Large · 4 columns":cols==8?"Compact · 8 columns":"Comfortable · 6 columns";
        List<String> hidden=store.list("hidden_apps");

        add(labels,actions,"§LAYOUT & ORDER",null);
        add(labels,actions,"App sort order: "+sortLabel,()->choice("App sort order",
                new String[]{
                        "Alphabetical (A–Z) · Traditional alphabetical order",
                        "Most frequently used · Smart order based on your launches",
                        "Recently launched · Apps you opened recently appear first",
                        "Custom manual order · Drag & drop arrange in any order"
                },
                "frequent".equals(drawerSort)?1:"recent".equals(drawerSort)?2:"custom".equals(drawerSort)?3:0,
                idx->{
                    String[] sorts=new String[]{"alpha","frequent","recent","custom"};
                    store.set("drawer_sort",sorts[idx]);
                    refreshApps();
                    rebuildContentInPlace();
                },()->allAppsLayoutMenu(back)));

        add(labels,actions,"Arrange All Apps drawer ↗",()->{
            if(apps.isEmpty()){toast("No apps to arrange");return;}
            closeBlade();
            enterMoveMode(apps.get(0).pkg, true);
        });

        add(labels,actions,"All Apps grid density: "+colsLabel,()->choice("All Apps grid density",
                new String[]{"Comfortable · 6 columns in All Apps","Compact · 8 columns in All Apps","Large · 4 columns in All Apps"},
                cols==8?1:cols==4?2:0,
                idx->{
                    store.setNumber("drawer_columns",new int[]{6,8,4}[idx]);
                    rebuildContentInPlace();
                },()->allAppsLayoutMenu(back)));

        add(labels,actions,"Drawer grouping: "+groupingLabel,()->choice("Drawer grouping",
                new String[]{
                        "Separate TV utilities · Keeps utilities in their own section",
                        "Category sections · Groups apps by Streaming, Gaming, Utilities, etc.",
                        "Unified flat grid · Shows all apps in a single continuous grid"
                },
                store.flag("group_by_category",false)?1:store.flag("group_utilities",true)?0:2,
                idx->{
                    if(idx==0){
                        store.setFlag("group_by_category",false);
                        store.setFlag("group_utilities",true);
                    } else if(idx==1){
                        store.setFlag("group_by_category",true);
                        store.setFlag("group_utilities",true);
                    } else {
                        store.setFlag("group_by_category",false);
                        store.setFlag("group_utilities",false);
                    }
                    rebuildContentInPlace();
                },()->allAppsLayoutMenu(back)));

        add(labels,actions,"Manage hidden apps: "+(hidden.isEmpty()?"None hidden":hidden.size()+" hidden"),()->manageHiddenAppsBlade(()->allAppsLayoutMenu(back)));

        add(labels,actions,"§ALL APPS VISUALS",null);
        add(labels,actions,"@palette|All Apps icons\n"+getIconStyleSummary(true),()->appIconsSectionMenu(true,()->allAppsLayoutMenu(back)));
        add(labels,actions,"@sparkles|All Apps focus & border\n"+focusMotionSummary(true),()->focusMotionSectionMenu(true,()->allAppsLayoutMenu(back)));
        add(labels,actions,"@sparkles|All Apps focus glow\n"+glowSummary(true),()->focusGlowSectionMenu(true,()->allAppsLayoutMenu(back)));

        menu("All Apps section",labels,actions,back);
    }

    private void manageHiddenAppsBlade(Runnable back) {
        List<String> labels=new ArrayList<>();
        List<Runnable> actions=new ArrayList<>();
        List<String> hidden=store.list("hidden_apps");
        List<AppCatalog.App> all=catalog.all();
        Collections.sort(all,(a,b)->name(a.pkg).compareToIgnoreCase(name(b.pkg)));
        for(AppCatalog.App app:all) {
            boolean isHidden=hidden.contains(app.pkg);
            String prefix=isHidden?"✕ Hidden: ":"✓ Visible: ";
            add(labels,actions,prefix+name(app.pkg),()->{
                List<String> current=store.list("hidden_apps");
                if(current.contains(app.pkg)) {
                    current.remove(app.pkg);
                    toast(name(app.pkg)+" unhidden");
                } else {
                    current.add(app.pkg);
                    List<String> favs=store.list("favorites");
                    favs.remove(app.pkg);
                    store.list("favorites",favs);
                    toast(name(app.pkg)+" hidden");
                }
                store.list("hidden_apps",current);
                refreshApps();
                rebuildContentInPlace();
                manageHiddenAppsBlade(back);
            });
        }
        if(all.isEmpty()) {
            add(labels,actions,"No apps installed",null);
        }
        menu("Manage hidden apps",labels,actions,back);
    }

    private void lumaSettingsMenu() {
        List<String> labels=new ArrayList<>(); List<Runnable> actions=new ArrayList<>();
        String source=store.value("featured_source","");
        String bannerState=!store.flag("featured")?"Off":source.isEmpty()?"Choose app":name(source);
        String recState=store.flag("recommendations_master")?recommendationSizeName(recommendationSize()):"Off";

        add(labels,actions,"§QUICK PRESETS",null);
        add(labels,actions,"@sparkles|Living-room scenes & presets\n"+sceneSummary(),()->scenesMenu(this::lumaSettingsMenu));
        add(labels,actions,"@settings|Backup & restore\n"+backupSummary(),()->backupRestoreMenu(this::lumaSettingsMenu));

        add(labels,actions,"§HOME SCREEN SECTION",null);
        add(labels,actions,"@home|Home layout & content\n"+homeLayoutSummary(),()->homeLayoutMenu(this::lumaSettingsMenu));
        add(labels,actions,"@palette|Home app icons\n"+getIconStyleSummary(false),()->appIconsSectionMenu(false,this::lumaSettingsMenu));
        add(labels,actions,"@sparkles|Home focus & border\n"+focusMotionSummary(false),()->focusMotionSectionMenu(false,this::lumaSettingsMenu));
        add(labels,actions,"@banner|Featured banner\n"+bannerState,this::bannerMenu);
        add(labels,actions,"@sparkles|Recommendations\n"+recState,this::recommendationMenu);

        add(labels,actions,"§ALL APPS SECTION",null);
        add(labels,actions,"@grid|All Apps layout & apps\n"+drawerLayoutSummary(),()->allAppsLayoutMenu(this::lumaSettingsMenu));
        add(labels,actions,"@palette|All Apps icons\n"+getIconStyleSummary(true),()->appIconsSectionMenu(true,this::lumaSettingsMenu));
        add(labels,actions,"@sparkles|All Apps focus & border\n"+focusMotionSummary(true),()->focusMotionSectionMenu(true,this::lumaSettingsMenu));

        add(labels,actions,"§SHARED APPEARANCE",null);
        add(labels,actions,"@palette|Appearance & clock\n"+themeName()+" · "+clockStyleName(),this::appearanceMenu);
        add(labels,actions,"@wifi|Wallpapers & QR studio\n"+backgroundSummary(),()->backgroundMenu(this::lumaSettingsMenu));
        add(labels,actions,"@sparkles|Glass & surfaces\n"+glassSurfacesSummary(),()->glassSurfacesMenu(this::lumaSettingsMenu));
        add(labels,actions,"@sparkles|Focus glow\n"+glowOverviewSummary(),()->focusGlowMenu(this::lumaSettingsMenu));
        add(labels,actions,"@clock|Recent shortcuts: "+onOff(store.flag("recents", true)),()->{
            store.setFlag("recents",!store.flag("recents", true));render();lumaSettingsMenu();
        });
        if (!store.list("recent_apps").isEmpty()) {
            add(labels,actions,"Clear recent history",()->{
                store.list("recent_apps",new ArrayList<>());render();toast("Local recent history cleared");lumaSettingsMenu();
            });
        }

        add(labels,actions,"§EXPERIENCE & OVERLAYS",null);
        add(labels,actions,"@settings|Quick Settings\n"+quickSettingsSummary(),()->quickSettingsMenu(this::lumaSettingsMenu));
        add(labels,actions,"@settings|Remote key mapping\n"+remoteKeyMapSummary(),()->remoteKeyMappingMenu(this::lumaSettingsMenu));
        add(labels,actions,"@sound|UI sounds\n"+(sfx!=null?sfx.summary():"On"),()->soundMenu(this::lumaSettingsMenu));
        add(labels,actions,"@clock|Idle screensaver\n"+screensaverSummary(),()->screensaverMenu(this::lumaSettingsMenu));

        add(labels,actions,"§TV & LAUNCHER",null);
        add(labels,actions,"@hdmi|HDMI inputs: "+hdmiInputs().size()+" shown",this::inputMenu);
        add(labels,actions,"@display|Screen mirroring",this::screenMirroringMenu);
        add(labels,actions,"@home|Default launcher: "+(isDefaultHome()?"Active":"Preview"),this::defaultLauncherMenu);
        String a11ySummary = QuickSettingsOverlayService.isAccessibilityServiceEnabled(this)
                ? "Active · TV remote overlay enabled"
                : "Prominent disclosure & setup";
        add(labels,actions,"@settings|Remote overlay & accessibility\n"+a11ySummary,()->showAccessibilityDisclosureBlade(this::lumaSettingsMenu));

        add(labels,actions,"§SYSTEM",null);
        add(labels,actions,"@display|Picture & display ↗",()->openSystemIntent(Settings.ACTION_DISPLAY_SETTINGS,"android.settings.PICTURE_SETTINGS"));
        add(labels,actions,"@sound|Sound & audio ↗",()->openSystemIntent(Settings.ACTION_SOUND_SETTINGS));
        add(labels,actions,"@wifi|Wi-Fi & network ↗",()->openSystemIntent(Settings.ACTION_WIFI_SETTINGS,Settings.ACTION_WIRELESS_SETTINGS));
        add(labels,actions,"@sparkles|Manage apps ↗",()->openSystemIntent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
        add(labels,actions,"@settings|All TV settings ↗",()->openSystemIntent(Settings.ACTION_SETTINGS));
        add(labels,actions,"@heart|Support the developer\nM-Pesa & tips",this::supportDeveloperMenu);
        add(labels,actions,"@info|About Luma Home: v"+versionName(),this::aboutMenu);
        menu("Luma Settings",labels,actions,this::settingsMenu);
    }
    private static final String[] SCENE_STR_KEYS={
            "background","background_treatment","theme","ui_surface_style",
            "icon_style","icon_color","icon_shape","icon_background","icon_effects",
            "glow_color_mode","focus_motion_style","focus_glass_style","focus_border_fit",
            "drawer_icon_style","drawer_icon_color","drawer_icon_shape","drawer_icon_background","drawer_icon_effects",
            "drawer_glow_color_mode","drawer_focus_motion_style","drawer_focus_glass_style","drawer_focus_border_fit",
            "clock_style","ui_sounds_pack"
    };
    private static final String[] SCENE_INT_KEYS={
            "dimming","color_intensity","glass_frost","glass_sheen",
            "icon_size_pct","glow_intensity","glow_radius","focus_spring_speed","focus_zoom_mode",
            "drawer_icon_size_pct","drawer_glow_intensity","drawer_glow_radius","drawer_focus_spring_speed","drawer_focus_zoom_mode",
            "clock_size"
    };
    private static final String[] SCENE_BOOL_KEYS={
            "glass_refraction","ambient_glow","drawer_ambient_glow","ui_sounds_enabled"
    };
    private String sceneDisplayName(String id) {
        if("daylight".equals(id)) return "Daylight Gallery";
        if("cinema".equals(id)) return "Cinema Night (OLED)";
        if("study".equals(id)) return "Warm Study";
        if("cyber".equals(id)) return "Liquid Cyber";
        if("custom".equals(id)) return "Saved Look";
        if(id!=null && id.startsWith("preset:")) return BackupPresetManager.presetNameForId(store, id.substring("preset:".length()));
        return "Custom";
    }
    private String sceneSummary() {
        String cur=store.value("active_scene","");
        String base=cur.isEmpty()?"Custom":sceneDisplayName(cur);
        int customCount=BackupPresetManager.listPresets(store).size();
        String suffix=customCount>0?(" · "+customCount+" preset"+(customCount==1?"":"s")):"";
        if(store.flag("scene_auto_day_night",false)) return base+suffix+" · Auto";
        return base+suffix;
    }
    private void saveCustomSceneSnapshot() {
        for(String k:SCENE_STR_KEYS) {
            if(store.prefs.contains(k)) store.set("scene_custom.s."+k,store.value(k,""));
        }
        for(String k:SCENE_INT_KEYS) {
            if(store.prefs.contains(k)) store.setNumber("scene_custom.i."+k,store.number(k,0));
        }
        for(String k:SCENE_BOOL_KEYS) {
            if(store.prefs.contains(k)) store.setFlag("scene_custom.b."+k,store.flag(k,false));
        }
        store.setFlag("scene_custom_saved",true);
        store.set("active_scene","custom");
    }
    private boolean applyScene(String id,boolean updateUi) {
        if(id==null || id.isEmpty()) return false;
        if("daylight".equals(id)) {
            store.set("background","sky");
            store.set("background_treatment","none");
            store.setNumber("dimming",0);
            store.set("theme","warm");
            store.setNumber("color_intensity",70);
            store.set("ui_surface_style","glass");
            store.setFlag("glass_refraction",false);
            store.setNumber("glass_frost",30);
            store.setNumber("glass_sheen",2);
            store.set("icon_style","brand");
            store.set("icon_color","original");
            store.set("icon_shape","squircle");
            store.setNumber("icon_size_pct",100);
            store.set("icon_background","auto");
            store.set("icon_effects","shadow");
            store.setFlag("ambient_glow",false);
            store.set("focus_motion_style","liquid");
            store.set("clock_style","modern");
            store.set("ui_sounds_pack","dew");
            store.setFlag("ui_sounds_enabled",true);
        } else if("cinema".equals(id)) {
            store.set("background","solid_black");
            store.set("background_treatment","vignette");
            store.setNumber("dimming",35);
            store.set("theme","cool");
            store.setNumber("color_intensity",45);
            store.set("ui_surface_style","matte");
            store.setFlag("glass_refraction",false);
            store.setNumber("glass_frost",75);
            store.setNumber("glass_sheen",1);
            store.set("icon_style","dark");
            store.set("icon_color","original");
            store.set("icon_shape","circle");
            store.setNumber("icon_size_pct",100);
            store.set("icon_background","solid_dark");
            store.set("icon_effects","border");
            store.setFlag("ambient_glow",true);
            store.setNumber("glow_intensity",32);
            store.setNumber("glow_radius",34);
            store.set("glow_color_mode","auto");
            store.set("focus_motion_style","crisp");
            store.set("clock_style","condensed");
            store.set("ui_sounds_pack","pulse");
            store.setFlag("ui_sounds_enabled",true);
        } else if("study".equals(id)) {
            store.set("background","ember");
            store.set("background_treatment","blur");
            store.setNumber("dimming",25);
            store.set("theme","warm");
            store.setNumber("color_intensity",85);
            store.set("ui_surface_style","glass");
            store.setFlag("glass_refraction",false);
            store.setNumber("glass_frost",45);
            store.setNumber("glass_sheen",1);
            store.set("icon_style","paper");
            store.set("icon_color","original");
            store.set("icon_shape","rounded");
            store.setNumber("icon_size_pct",100);
            store.set("icon_background","auto");
            store.set("icon_effects","depth");
            store.setFlag("ambient_glow",false);
            store.set("focus_motion_style","liquid");
            store.set("clock_style","editorial");
            store.set("ui_sounds_pack","wood");
            store.setFlag("ui_sounds_enabled",true);
        } else if("cyber".equals(id)) {
            store.set("background","app_glow");
            store.set("background_treatment","studio");
            store.setNumber("dimming",20);
            store.set("theme","wallpaper");
            store.setNumber("color_intensity",95);
            store.set("ui_surface_style","glass");
            store.setFlag("glass_refraction",true);
            store.setNumber("glass_frost",36);
            store.setNumber("glass_sheen",3);
            store.set("icon_style","glass");
            store.set("icon_color","original");
            store.set("icon_shape","squircle");
            store.setNumber("icon_size_pct",115);
            store.set("icon_background","glass");
            store.set("icon_effects","border");
            store.setFlag("ambient_glow",true);
            store.setNumber("glow_intensity",68);
            store.setNumber("glow_radius",52);
            store.set("glow_color_mode","auto");
            store.set("focus_motion_style","liquid");
            store.set("clock_style","mono");
            store.set("ui_sounds_pack","glass");
            store.setFlag("ui_sounds_enabled",true);
        } else if("custom".equals(id)) {
            if(!store.flag("scene_custom_saved",false)) return false;
            for(String k:SCENE_STR_KEYS) {
                if(store.prefs.contains("scene_custom.s."+k)) store.set(k,store.value("scene_custom.s."+k,""));
            }
            for(String k:SCENE_INT_KEYS) {
                if(store.prefs.contains("scene_custom.i."+k)) store.setNumber(k,store.number("scene_custom.i."+k,0));
            }
            for(String k:SCENE_BOOL_KEYS) {
                if(store.prefs.contains("scene_custom.b."+k)) store.setFlag(k,store.flag("scene_custom.b."+k,false));
            }
        } else if(id.startsWith("preset:")) {
            String applied=BackupPresetManager.applyPreset(store,id.substring("preset:".length()));
            if(applied==null) return false;
        } else {
            return false;
        }
        if(!"custom".equals(id) && !id.startsWith("preset:")) {
            copyHomeIconsToAllApps();
            copyHomeFocusToAllApps();
            copyHomeGlowToAllApps();
        }
        store.set("active_scene",id);
        IconStylingEngine.clearCache();
        resetWallpaperSlideshowTimer();
        resetIdleTimer();
        syncSystemSoundMuting();
        if(updateUi && root!=null) {
            refreshGlassSurfaces();
            refreshWallpaperPalette();
            updateBackgroundInPlace();
            rebuildContentInPlace();
            updateWorkspaceAndMenuSurfaces();
        }
        return true;
    }
    private boolean checkCircadianScene() {
        if(store==null || !store.flag("scene_auto_day_night",false)) return false;
        int hour=java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        int min=java.util.Calendar.getInstance().get(java.util.Calendar.MINUTE);
        boolean isDay=(hour>6 || (hour==6 && min>=0)) && (hour<19 || (hour==19 && min<30));
        String target=isDay?store.value("scene_day_id","daylight"):store.value("scene_night_id","cinema");
        if(!target.equals(store.value("active_scene",""))) {
            return applyScene(target,false);
        }
        return false;
    }
    private void applyFullUiRefresh() {
        IconStylingEngine.clearCache();
        refreshApps();
        resetWallpaperSlideshowTimer();
        resetIdleTimer();
        syncSystemSoundMuting();
        if(root!=null) {
            refreshGlassSurfaces();
            refreshWallpaperPalette();
            updateBackgroundInPlace();
            rebuildContentInPlace();
            updateWorkspaceAndMenuSurfaces();
        }
    }
    private void scenesMenu(Runnable back) {
        String cur=store.value("active_scene","");
        boolean hasCustom=store.flag("scene_custom_saved",false);
        boolean autoShift=store.flag("scene_auto_day_night",false);
        List<BackupPresetManager.Preset> savedPresets=BackupPresetManager.listPresets(store);
        List<String> labels=new ArrayList<>(); List<Runnable> actions=new ArrayList<>();
        add(labels,actions,"§ONE-TAP AMBIENCE PROFILES",null);
        String[][] presets={
                {"daylight","Daylight Gallery · Dynamic sky, warm glass, squircle brand icons & Dewdrop audio"},
                {"cinema","Cinema Night (OLED) · Pitch black, smoked slate, dark icons & Velvet Pulse audio"},
                {"study","Warm Study · Ember glow, paper-like icons, editorial serif clock & Warm Wood audio"},
                {"cyber","Liquid Cyber · App-color glow, refraction glass, neon halo & Liquid Glass audio"}
        };
        for(String[] p:presets) {
            final String id=p[0];
            boolean act=id.equals(cur);
            add(labels,actions,(act?"✓ ":"○ ")+p[1],()->{
                applyScene(id,true);
                if(sfx!=null) sfx.preview(store.value("ui_sounds_pack","wood"),UiSoundEngine.roleSelect(),-1);
                toast("Applied "+sceneDisplayName(id));
                scenesMenu(back);
            });
        }
        add(labels,actions,"§SAVED CUSTOM PRESETS",null);
        for(BackupPresetManager.Preset p:savedPresets) {
            final String pid="preset:"+p.id;
            boolean act=pid.equals(cur);
            add(labels,actions,(act?"✓ ":"○ ")+p.name+"\n"+p.summary,()->{
                if(applyScene(pid,true)) {
                    if(sfx!=null) sfx.preview(store.value("ui_sounds_pack","wood"),UiSoundEngine.roleSelect(),-1);
                    toast("Applied preset: "+p.name);
                    scenesMenu(back);
                }
            });
        }
        if(hasCustom) {
            boolean act="custom".equals(cur);
            add(labels,actions,(act?"✓ ":"○ ")+"Quick Snapshot · Restore your saved snapshot",()->{
                if(applyScene("custom",true)) {
                    toast("Restored your saved snapshot");
                    scenesMenu(back);
                }
            });
        }
        add(labels,actions,"@sparkles|Save current look as named preset…",()->saveNamedPresetDialog(back));
        if(!savedPresets.isEmpty()) {
            add(labels,actions,"Manage saved presets ("+savedPresets.size()+")",()->managePresetsMenu(back));
        }
        add(labels,actions,"§BACKUP & CIRCADIAN",null);
        add(labels,actions,"@settings|Backup & restore full config\n"+backupSummary(),()->backupRestoreMenu(()->scenesMenu(back)));
        add(labels,actions,"Day / Night auto-shift: "+onOff(autoShift),()->{
            boolean next=!autoShift;
            store.setFlag("scene_auto_day_night",next);
            if(next && checkCircadianScene()) {
                refreshWallpaperPalette();
                updateBackgroundInPlace();
                rebuildContentInPlace();
                updateWorkspaceAndMenuSurfaces();
            }
            scenesMenu(back);
        });
        menu("Living-room scenes & presets",labels,actions,back);
    }
    private void saveNamedPresetDialog(Runnable back) {
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        TextView sub=text("Save your wallpaper treatment, glass optics, icons, focus motion, Quick Settings & screensaver as a reusable preset.",18,muted());
        LinearLayout.LayoutParams subP=new LinearLayout.LayoutParams(-1,-2); subP.bottomMargin=px(14);
        box.addView(sub,subP);
        EditText edit=new EditText(this);
        edit.setText("Look "+(BackupPresetManager.listPresets(store).size()+1));
        edit.setHint("e.g. Movie Night, Morning Minimal, Neon");
        edit.setSingleLine(true);
        edit.setTextColor(foreground()); edit.setHintTextColor(muted());
        edit.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(22));
        edit.setPadding(px(18),px(14),px(18),px(14));
        edit.setBackground(shapeRadius(themed(0x1AFFFFFF,0xBB182435),accent(),2,12));
        box.addView(edit,new LinearLayout.LayoutParams(-1,px(60)));
        TextView tip=text("Tip: You can also save, switch, and export presets from Phone Studio.",15,muted());
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2); tp.topMargin=px(10);
        box.addView(tip,tp);
        showBladePanel("Save named preset",box,"Save preset",()->{
            String nm=edit.getText().toString().trim();
            BackupPresetManager.Preset saved=BackupPresetManager.savePreset(store,nm);
            if(saved!=null) toast("Saved preset: "+saved.name);
            scenesMenu(back);
        },()->scenesMenu(back),edit);
    }
    private void managePresetsMenu(Runnable back) {
        List<BackupPresetManager.Preset> savedPresets=BackupPresetManager.listPresets(store);
        List<String> labels=new ArrayList<>(); List<Runnable> actions=new ArrayList<>();
        add(labels,actions,"§SELECT A PRESET TO RENAME OR DELETE",null);
        for(BackupPresetManager.Preset p:savedPresets) {
            add(labels,actions,p.name+"\n"+p.summary,()->{
                List<String> ol=new ArrayList<>(); List<Runnable> oa=new ArrayList<>();
                add(ol,oa,"Apply \""+p.name+"\"",()->{
                    applyScene("preset:"+p.id,true);
                    toast("Applied "+p.name);
                    scenesMenu(back);
                });
                add(ol,oa,"Rename preset…",()->renameNamedPresetDialog(p,back));
                add(ol,oa,"Delete preset",()->{
                    BackupPresetManager.deletePreset(store,p.id);
                    toast("Deleted preset: "+p.name);
                    if(BackupPresetManager.listPresets(store).isEmpty()) scenesMenu(back);
                    else managePresetsMenu(back);
                });
                menu(p.name,ol,oa,()->managePresetsMenu(back));
            });
        }
        menu("Manage saved presets",labels,actions,()->scenesMenu(back));
    }
    private void renameNamedPresetDialog(BackupPresetManager.Preset preset, Runnable back) {
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        EditText edit=new EditText(this);
        edit.setText(preset.name);
        edit.setSingleLine(true);
        edit.setTextColor(foreground()); edit.setHintTextColor(muted());
        edit.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(22));
        edit.setPadding(px(18),px(14),px(18),px(14));
        edit.setBackground(shapeRadius(themed(0x1AFFFFFF,0xBB182435),accent(),2,12));
        box.addView(edit,new LinearLayout.LayoutParams(-1,px(60)));
        showBladePanel("Rename preset",box,"Save",()->{
            String nm=edit.getText().toString().trim();
            if(!nm.isEmpty() && BackupPresetManager.renamePreset(store,preset.id,nm)) {
                toast("Renamed to "+nm);
            }
            managePresetsMenu(back);
        },()->managePresetsMenu(back),edit);
    }
    private String backupSummary() {
        File local=BackupPresetManager.localBackupFile(this);
        int presets=BackupPresetManager.listPresets(store).size();
        if(local.exists()) {
            java.text.SimpleDateFormat fmt=new java.text.SimpleDateFormat("MMM d, HH:mm",Locale.getDefault());
            return "TV backup "+fmt.format(new java.util.Date(local.lastModified()))+" · "+presets+" preset"+(presets==1?"":"s");
        }
        return presets>0?(presets+" custom preset"+(presets==1?"":"s")+" · Phone Studio export"):"Local TV backup & Phone Studio JSON";
    }
    private void backupRestoreMenu(Runnable back) {
        File local=BackupPresetManager.localBackupFile(this);
        String localInfo=local.exists()
                ?("Saved "+new java.text.SimpleDateFormat("MMM d, HH:mm",Locale.getDefault()).format(new java.util.Date(local.lastModified()))+" · "+Math.max(1,local.length()/1024)+" KB")
                :"No local backup saved yet";
        List<String> labels=new ArrayList<>(); List<Runnable> actions=new ArrayList<>();
        add(labels,actions,"§LOCAL TV BACKUP",null);
        add(labels,actions,"@sparkles|Save full TV backup now\nCaptures all settings, apps, presets & remote keys",()->{
            if(BackupPresetManager.saveLocalBackup(this,store,versionName())) {
                toast("Full launcher backup saved on TV");
            } else {
                toast("Could not save local backup");
            }
            backupRestoreMenu(back);
        });
        add(labels,actions,"Restore from TV backup\n"+localInfo,()->{
            int n=BackupPresetManager.restoreLocalBackup(this,store);
            if(n>0) {
                applyFullUiRefresh();
                toast("Restored "+n+" settings from TV backup");
            } else {
                toast("Save a TV backup first");
            }
            backupRestoreMenu(back);
        });
        add(labels,actions,"§PHONE STUDIO EXPORT / IMPORT",null);
        add(labels,actions,"@wifi|Download or restore .json on your phone\nOpen Phone Studio → TV & Remote tab",()->phoneDropPanel(()->backupRestoreMenu(back)));
        menu("Backup & restore",labels,actions,back);
    }
    private Map<String,String> appNameMap() {
        Map<String,String> map=new HashMap<>();
        for(AppCatalog.App app:apps) map.put(app.pkg,name(app.pkg));
        return map;
    }
    private String remoteKeyMapSummary() {
        int count=RemoteKeyMapper.activeMappingCount(store);
        boolean global=RemoteKeyMapper.isGlobalEnabled(store);
        if(count==0) return "No buttons mapped · Tap to customize";
        return count+" button"+(count==1?"":"s")+" mapped · "+(global?"Global":"In-Luma only");
    }
    private void remoteKeyMappingMenu(Runnable back) {
        boolean global=RemoteKeyMapper.isGlobalEnabled(store);
        boolean a11yOn=QuickSettingsOverlayService.isAccessibilityServiceEnabled(this);
        Map<String,String> appNames=appNameMap();
        List<String> labels=new ArrayList<>(); List<Runnable> actions=new ArrayList<>();
        add(labels,actions,"§CAPTURE & SCOPE",null);
        add(labels,actions,"@sparkles|Press any remote button to map…\nLearn custom keys on your TV remote",()->captureCustomRemoteKeyDialog(back));
        add(labels,actions,"Work globally across all TV apps: "+onOff(global)+"\n"+(a11yOn?"Accessibility bridge active":"Enable Remote Overlay accessibility for global keys"),()->{
            store.setFlag(RemoteKeyMapper.PREF_GLOBAL_ENABLED,!global);
            if(!global && !a11yOn) {
                toast("Enable Accessibility in Remote overlay setup for global keys");
            }
            remoteKeyMappingMenu(back);
        });
        if(!a11yOn) {
            add(labels,actions,"@settings|Enable global remote bridge…",()->showAccessibilityDisclosureBlade(()->remoteKeyMappingMenu(back)));
        }
        add(labels,actions,"§REMAPPABLE REMOTE BUTTONS",null);
        for(RemoteKeyMapper.KeySlot slot:RemoteKeyMapper.allKnownKeys(store)) {
            final int keyCode=slot.code;
            String mapped=RemoteKeyMapper.getMapping(store,keyCode);
            String desc=mapped.isEmpty()?"Default ("+slot.hint+")":"→ "+RemoteKeyMapper.actionDisplayName(mapped,appNames);
            add(labels,actions,(mapped.isEmpty()?"○ ":"✓ ")+slot.label+"\n"+desc,()->pickActionForRemoteKey(keyCode,back));
        }
        if(RemoteKeyMapper.activeMappingCount(store)>0) {
            add(labels,actions,"§RESET",null);
            add(labels,actions,"Clear all remote key mappings",()->{
                RemoteKeyMapper.clearAllMappings(store);
                toast("All remote button mappings cleared");
                remoteKeyMappingMenu(back);
            });
        }
        menu("Remote key mapping",labels,actions,back);
    }
    private void pickActionForRemoteKey(int keyCode, Runnable back) {
        String current=RemoteKeyMapper.getMapping(store,keyCode);
        String keyTitle=RemoteKeyMapper.keyDisplayName(keyCode);
        List<String> labels=new ArrayList<>(); List<Runnable> actions=new ArrayList<>();
        add(labels,actions,"§LUMA ACTIONS",null);
        for(String[] row:RemoteKeyMapper.BUILTIN_ACTIONS) {
            final String actVal=row[0];
            boolean act=actVal.equals(current);
            add(labels,actions,(act?"✓ ":"○ ")+row[1],()->{
                RemoteKeyMapper.setMapping(store,keyCode,actVal);
                toast(actVal.isEmpty()?(keyTitle+" reset to default"):(keyTitle+" → "+row[1]));
                remoteKeyMappingMenu(back);
            });
        }
        add(labels,actions,"§LAUNCH ANY TV APP",null);
        for(AppCatalog.App app:apps) {
            final String appAction=RemoteKeyMapper.ACTION_APP_PREFIX+app.pkg;
            final String appLabel=name(app.pkg);
            boolean act=appAction.equals(current);
            add(labels,actions,(act?"✓ ":"○ ")+appLabel,()->{
                RemoteKeyMapper.setMapping(store,keyCode,appAction);
                toast(keyTitle+" → "+appLabel);
                remoteKeyMappingMenu(back);
            });
        }
        menu("Map "+keyTitle,labels,actions,()->remoteKeyMappingMenu(back));
    }
    private void captureCustomRemoteKeyDialog(Runnable back) {
        QuickSettingsOverlayService.sKeyCaptureActive=true;
        final Dialog cap=new Dialog(this,android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        FrameLayout scrim=new FrameLayout(this);
        scrim.setBackgroundColor(0xB8050810);
        LinearLayout card=new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(px(40),px(34),px(40),px(34));
        card.setBackground(shapeRadius(themed(0xEE18141A,0xEE0E1725),accent(),2,24));
        TextView ttl=text("Press any button on your TV remote",28,0xFFFFFFFF);
        ttl.setTypeface(medium);
        ttl.setGravity(Gravity.CENTER);
        card.addView(ttl,new LinearLayout.LayoutParams(-2,-2));
        TextView hint=text("Color keys, Guide, Info, Search, Source, Subtitle, or any custom shortcut key.\nNavigation arrows, OK, Home, Volume & Power stay protected.\nPress Back to cancel.",18,muted());
        hint.setGravity(Gravity.CENTER);
        hint.setLineSpacing(px(5),1f);
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(px(620),-2); hp.topMargin=px(16);
        card.addView(hint,hp);
        scrim.addView(card,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        cap.setContentView(scrim);
        cap.setOnDismissListener(d->QuickSettingsOverlayService.sKeyCaptureActive=false);
        final boolean[] sawDown={false};
        cap.setOnKeyListener((d,keyCode,ev)->{
            if(ev.getAction()==KeyEvent.ACTION_DOWN) {
                sawDown[0]=true;
                return true;
            }
            if(ev.getAction()==KeyEvent.ACTION_UP && sawDown[0]) {
                if(keyCode==KeyEvent.KEYCODE_BACK || keyCode==KeyEvent.KEYCODE_ESCAPE) {
                    cap.dismiss();
                    return true;
                }
                if(RemoteKeyMapper.isProtectedKey(keyCode)) {
                    toast("Navigation, Home, Volume & Power keys stay protected");
                    return true;
                }
                cap.dismiss();
                RemoteKeyMapper.rememberCapturedKey(store,keyCode);
                toast("Captured: "+RemoteKeyMapper.keyDisplayName(keyCode));
                pickActionForRemoteKey(keyCode,back);
                return true;
            }
            return true;
        });
        cap.show();
    }
    private Intent mirroringConnectionSettings() {
        Intent intent=new Intent("com.tcl.miracast.app.DeviceList").setPackage("com.tcl.miracast");
        android.content.pm.ResolveInfo info=getPackageManager().resolveActivity(intent,0);
        if(info==null || info.activityInfo==null || !info.activityInfo.exported || !info.activityInfo.enabled)return null;
        return intent;
    }
    private void screenMirroringMenu() {
        Intent receiverSettings=mirroringConnectionSettings();
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        String tvName=Settings.Global.getString(getContentResolver(),"device_name");
        if(tvName==null || tvName.trim().isEmpty())tvName=Build.MODEL;
        TextView device=text("TV name: "+tvName,26,0xFFFFFFFF);device.setTypeface(medium);
        box.addView(device,new LinearLayout.LayoutParams(-1,-2));
        TextView instructions=text(receiverSettings!=null
                ? "On Windows, press Win + K and select your TV.\nOn a compatible Android phone, open Screen Mirroring or Smart View."
                : "Open your TV's receiver to connect a compatible phone or computer.",19,muted());
        instructions.setLineSpacing(px(7),1f);
        LinearLayout.LayoutParams spacing=new LinearLayout.LayoutParams(-1,-2);spacing.topMargin=px(24);spacing.bottomMargin=px(24);
        box.addView(instructions,spacing);
        TextView status=text(receiverSettings!=null?"Uses your TV's built-in Miracast receiver":"A compatible receiver is required on this TV",16,muted());
        box.addView(status,new LinearLayout.LayoutParams(-1,-2));
        showBladePanel("Screen mirroring",box,receiverSettings!=null?"Connection settings":"TV settings",()->{
            closeBlade();
            if(receiverSettings!=null)startSafely(receiverSettings);
            else openSystemIntent(Settings.ACTION_SETTINGS);
        },this::closeBlade,null);
    }
    private void openSystemIntent(String... actions) {
        for(String action:actions) {
            Intent intent=new Intent(action);
            if(intent.resolveActivity(getPackageManager())!=null) {
                try{startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return;}catch(Exception ignored){}
            }
        }
        startSafely(new Intent(Settings.ACTION_SETTINGS));
    }
    private String backgroundSummary() {
        String bg=store.value("background","app_glow");
        if("photo".equals(bg)) {
            int slide=store.number("wallpaper_interval_min",0);
            int saved=PhoneDropServer.listSavedFiles(this,store).size();
            if(slide>0 && saved>=2) return "Slideshow · "+slideshowIntervalLabel(slide);
            return saved>0?"Phone photo ("+saved+")":"Custom photo";
        }
        return "app_glow".equals(bg)?"App-color glow":"sky".equals(bg)?"Dynamic sky":"solid_black".equals(bg)?"Black":"solid_slate".equals(bg)?"Slate":
                bg.substring(0,1).toUpperCase(Locale.ROOT)+bg.substring(1);
    }
    private String slideshowIntervalLabel(int min) {
        if(min<=0) return "Off";
        if(min>=60) return (min/60)+" hr";
        return min+" min";
    }
    private void appearanceMenu() {
        String bgLabel=backgroundSummary();
        int clockSize=store.number("clock_size",176);
        String clockLabel=clockSize==115?"Small":clockSize==138?"Medium":"Large";
        menu("Appearance",Arrays.asList(
                "§SHARED THEME & SURFACES",
                "Background: "+bgLabel,
                "Menu theme: "+themeName(),
                "Glass & surfaces: "+glassSurfacesSummary(),
                "Adaptive menu tint: "+colorIntensity()+"%",
                "@sparkles|Volume HUD appearance: "+volumeHudAppearanceSummary(),
                "High contrast: "+onOff(store.flag("contrast")),
                "@sparkles|3D door perspective: "+getSettingsPerspectiveSummary(),
                "§HOME SCREEN SECTION",
                "@palette|Home app icons\n"+getIconStyleSummary(false),
                "@sparkles|Home focus & border\n"+focusMotionSummary(false),
                "@sparkles|Home focus glow\n"+glowSummary(false),
                "@home|Home layout\n"+homeLayoutSummary(),
                "Always show Home names: "+onOff(store.flag("labels",false)),
                "§ALL APPS SECTION",
                "@palette|All Apps icons\n"+getIconStyleSummary(true),
                "@sparkles|All Apps focus & border\n"+focusMotionSummary(true),
                "@sparkles|All Apps focus glow\n"+glowSummary(true),
                "@grid|All Apps layout\n"+drawerLayoutSummary(),
                "Always show All Apps names: "+onOff(store.flag("drawer_labels",false)),
                "§HOME HEADER & DOCK",
                "Clock size: "+clockLabel,
                "Clock style: "+clockStyleName(),
                "Time-of-day greeting: "+onOff(store.flag("show_greeting",true)),
                "Quick glance widget: "+onOff(store.flag("show_glance",true)),
                "Weather & forecast: "+(latestWeather!=null?(latestWeather.tempDisplay()+" · "+latestWeather.city):"Open"),
                "Bottom dock bar: "+onOff(store.flag("show_dock",true))),
                Arrays.asList(
                        null,
                        this::backgroundMenu,
                        ()->choice("Menu theme",new String[]{"Warm glass · Translucent warm dark tint","Cool slate · Crisp deep blue-grey","Extract from wallpaper · Dynamically adapts to your background or photo"},
                                "wallpaper".equals(store.value("theme","wallpaper"))?2:"cool".equals(store.value("theme","wallpaper"))?1:0,
                                index->{
                                    store.set("theme",new String[]{"warm","cool","wallpaper"}[index]);
                                    refreshWallpaperPalette();
                                    updateWorkspaceAndMenuSurfaces();
                                },this::appearanceMenu),
                        ()->glassSurfacesMenu(this::appearanceMenu),
                        ()->colorIntensityDialog(this::appearanceMenu),
                        ()->volumeHudAppearanceMenu(this::appearanceMenu),
                        ()->{store.setFlag("contrast",!store.flag("contrast"));rebuildContentInPlace();updateWorkspaceAndMenuSurfaces();appearanceMenu();},
                        ()->perspectiveMenu(this::appearanceMenu),
                        null,
                        ()->appIconsSectionMenu(false,this::appearanceMenu),
                        ()->focusMotionSectionMenu(false,this::appearanceMenu),
                        ()->focusGlowSectionMenu(false,this::appearanceMenu),
                        ()->homeLayoutMenu(this::appearanceMenu),
                        ()->{store.setFlag("labels",!store.flag("labels",false));rebuildContentInPlace();appearanceMenu();},
                        null,
                        ()->appIconsSectionMenu(true,this::appearanceMenu),
                        ()->focusMotionSectionMenu(true,this::appearanceMenu),
                        ()->focusGlowSectionMenu(true,this::appearanceMenu),
                        ()->allAppsLayoutMenu(this::appearanceMenu),
                        ()->{store.setFlag("drawer_labels",!store.flag("drawer_labels",false));rebuildContentInPlace();appearanceMenu();},
                        null,
                        ()->choice("Clock size",new String[]{"Small","Medium","Large"},clockSize==115?0:clockSize==138?1:2,
                                index->{
                                    store.setNumber("clock_size",new int[]{115,138,176}[index]);
                                    rebuildContentInPlace();
                                },this::appearanceMenu),
                        ()->clockStyleChoice(this::appearanceMenu),
                        ()->{store.setFlag("show_greeting",!store.flag("show_greeting",true));rebuildContentInPlace();appearanceMenu();},
                        ()->{store.setFlag("show_glance",!store.flag("show_glance",true));rebuildContentInPlace();appearanceMenu();},
                        this::glanceDetailsBlade,
                        ()->{
                            boolean next=!store.flag("show_dock",true);
                            store.setFlag("show_dock",next);
                            if(!next)toast("Quick actions move to the top");
                            rebuildContentInPlace();
                            appearanceMenu();
                        }),this::lumaSettingsMenu);
    }

    private String quickSettingsLayoutName(String layout) {
        if ("bento".equals(layout)) return "Bento Grid (2×4)";
        if ("compact".equals(layout)) return "Compact Strip";
        if ("expanded".equals(layout)) return "Expanded Dashboard";
        if ("blade".equals(layout)) return "Side Blade";
        return "Control Center";
    }

    private String quickSettingsSummary() {
        QuickSettingsOverlayService.ensureQuickSettingsRedesignDefaults(store);
        String layout = quickSettingsLayoutName(store.value("qs_layout", "control_center"));
        String style = quickSettingsStyleName(store.value("qs_style", "frosted"));
        String pos = "left".equals(store.value("qs_position", "right")) ? " · Left" : "";
        return layout + " · " + style + pos;
    }

    private void stopQuickSettingsStagePreview() {
        if (!isQsPreviewActive && qsPreviewStage == null) return;
        isQsPreviewActive = false;
        if (qsPreviewStage != null) {
            final FrameLayout stage = qsPreviewStage;
            qsPreviewStage = null;
            stage.animate().cancel();
            stage.animate()
                    .alpha(0f)
                    .scaleX(0.96f)
                    .scaleY(0.96f)
                    .setDuration(190)
                    .setInterpolator(crispDecel)
                    .withEndAction(() -> {
                        if (stage.getParent() instanceof ViewGroup) {
                            ((ViewGroup) stage.getParent()).removeView(stage);
                        }
                    })
                    .start();
        }
        if (homeStage != null) {
            homeStage.animate().cancel();
            homeStage.animate().alpha(1f).setDuration(240).setInterpolator(crispDecel).start();
        }
        if (isBladeActive) {
            if (homeStageBorder != null) {
                homeStageBorder.animate().cancel();
                homeStageBorder.animate().alpha(1f).setDuration(240).start();
            }
            if (homeStageShadow != null) {
                homeStageShadow.animate().cancel();
                homeStageShadow.animate().alpha(1f).setDuration(240).start();
            }
            if (homeStageAmbientGlow != null) {
                homeStageAmbientGlow.animate().cancel();
                homeStageAmbientGlow.animate().alpha(1f).setDuration(240).start();
            }
        }
    }

    private void startQuickSettingsStagePreview() {
        if (destroyed || root == null) return;
        if (isQsPreviewActive && qsPreviewStage != null) return;
        isQsPreviewActive = true;

        if (homeStage != null) {
            homeStage.animate().cancel();
            homeStage.animate().alpha(0f).setDuration(220).setInterpolator(crispDecel).start();
        }
        if (homeStageBorder != null) {
            homeStageBorder.animate().cancel();
            homeStageBorder.animate().alpha(0f).setDuration(220).start();
        }
        if (homeStageShadow != null) {
            homeStageShadow.animate().cancel();
            homeStageShadow.animate().alpha(0f).setDuration(220).start();
        }
        if (homeStageAmbientGlow != null) {
            homeStageAmbientGlow.animate().cancel();
            homeStageAmbientGlow.animate().alpha(0f).setDuration(220).start();
        }

        if (qsPreviewStage == null) {
            FrameLayout stage = new FrameLayout(this);
            stage.setClipChildren(false);
            stage.setClipToPadding(false);
            stage.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            stage.setFocusable(false);
            stage.setClickable(false);
            stage.setAlpha(0f);
            stage.setScaleX(0.96f);
            stage.setScaleY(0.96f);
            int homeIdx = root.indexOfChild(homeStage);
            if (homeIdx >= 0) {
                root.addView(stage, homeIdx + 1, new FrameLayout.LayoutParams(-1, -1));
            } else {
                root.addView(stage, new FrameLayout.LayoutParams(-1, -1));
            }
            qsPreviewStage = stage;
            stage.animate()
                    .alpha(1f)
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(260)
                    .setInterpolator(crispDecel)
                    .start();
        }
    }

    private void updateQuickSettingsLivePreview() {
        if (!isQsPreviewActive || qsPreviewStage == null || destroyed) return;
        final FrameLayout stage = qsPreviewStage;
        final View oldView = stage.getChildCount() > 0 ? stage.getChildAt(stage.getChildCount() - 1) : null;
        View newView = QuickSettingsOverlayService.buildDashboardWidget(this, store, sfx, regular, medium, true, null);
        if (newView == null) return;

        if (oldView != null) {
            newView.setAlpha(0f);
            stage.addView(newView, new FrameLayout.LayoutParams(-1, -1));
            newView.animate()
                    .alpha(1f)
                    .setDuration(190)
                    .setInterpolator(crispDecel)
                    .start();
            oldView.animate().cancel();
            oldView.animate()
                    .alpha(0f)
                    .setDuration(160)
                    .withEndAction(() -> stage.removeView(oldView))
                    .start();
        } else {
            stage.addView(newView, new FrameLayout.LayoutParams(-1, -1));
        }
    }

    private void exitQuickSettingsMenu() {
        stopQuickSettingsStagePreview();
        Runnable target = qsPreviewBackTarget;
        qsPreviewBackTarget = null;
        if (target != null) target.run();
    }

    private void quickSettingsMenu(Runnable back) {
        QuickSettingsOverlayService.ensureQuickSettingsRedesignDefaults(store);
        if (qsPreviewBackTarget == null && back != null) {
            qsPreviewBackTarget = back;
        }
        startQuickSettingsStagePreview();
        updateQuickSettingsLivePreview();

        String curLayout = store.value("qs_layout", "control_center");
        String layoutName = quickSettingsLayoutName(curLayout);
        String curPosition = store.value("qs_position", "right");
        String posName = "left".equals(curPosition) ? "Left edge" : "Right edge (Default)";
        boolean isServiceEnabled = QuickSettingsOverlayService.isAccessibilityServiceEnabled(this);
        boolean curFloating = store.flag("qs_floating", true);
        boolean curBorderless = store.flag("qs_borderless", true);
        boolean curThemeIcons = store.flag("qs_theme_icons", true);
        boolean curLiveBrightness = store.flag("qs_live_brightness", true);
        boolean curStatusPills = store.flag("qs_status_pills", true);
        boolean curScrim = store.flag("qs_scrim", true);
        boolean catchMenu = store.flag("qs_catch_menu", true);

        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        add(labels, actions, "§CONTROL CENTER PRESET", null);
        add(labels, actions, "@sparkles|Apply full Control Center redesign\nFloating glass · Sliding lens · Ambient Dim · Status chips", () -> {
            QuickSettingsOverlayService.applyControlCenterPreset(store);
            updateQuickSettingsLivePreview();
            toast("Applied full Control Center redesign");
            quickSettingsMenu(back);
        });

        add(labels, actions, "§LAYOUT & MODULES", null);
        add(labels, actions, "Layout style: " + layoutName, () -> quickSettingsLayoutMenu(() -> quickSettingsMenu(back)));
        add(labels, actions, "Floating elevated panel: " + onOff(curFloating), () -> {
            store.setFlag("qs_floating", !curFloating);
            updateQuickSettingsLivePreview();
            quickSettingsMenu(back);
        });
        add(labels, actions, "Ambient Dim slider: " + onOff(curLiveBrightness), () -> {
            store.setFlag("qs_live_brightness", !curLiveBrightness);
            updateQuickSettingsLivePreview();
            quickSettingsMenu(back);
        });
        add(labels, actions, "Header status pills: " + onOff(curStatusPills), () -> {
            store.setFlag("qs_status_pills", !curStatusPills);
            updateQuickSettingsLivePreview();
            quickSettingsMenu(back);
        });
        add(labels, actions, "Screen alignment: " + posName, () -> quickSettingsPositionMenu(() -> quickSettingsMenu(back)));
        add(labels, actions, "Remote trigger: " + (catchMenu ? "Settings & Menu keys" : "Settings key only"), () -> {
            store.setFlag("qs_catch_menu", !catchMenu);
            quickSettingsMenu(back);
        });

        add(labels, actions, "§VISUAL POLISH & GLASS", null);
        add(labels, actions, "Borderless sliding focus lens: " + onOff(curBorderless), () -> {
            store.setFlag("qs_borderless", !curBorderless);
            updateQuickSettingsLivePreview();
            quickSettingsMenu(back);
        });
        add(labels, actions, "Theme-matched monochrome icons: " + onOff(curThemeIcons), () -> {
            store.setFlag("qs_theme_icons", !curThemeIcons);
            updateQuickSettingsLivePreview();
            quickSettingsMenu(back);
        });
        add(labels, actions, "Ambient backdrop dim: " + onOff(curScrim), () -> {
            store.setFlag("qs_scrim", !curScrim);
            updateQuickSettingsLivePreview();
            quickSettingsMenu(back);
        });
        add(labels, actions, "@sparkles|Glass surface & frost\n" + quickSettingsAppearanceSummary(), () -> quickSettingsAppearanceMenu(() -> quickSettingsMenu(back)));

        add(labels, actions, "§SYSTEM OVERLAY", null);
        add(labels, actions, "Accessibility service: " + (isServiceEnabled ? "Active (All apps)" : "Enable in TV Settings"), () -> {
            if (!isServiceEnabled) {
                QuickSettingsOverlayService.openAccessibilitySettings(this);
                toast("Enable 'Quick Settings' in TV Accessibility settings");
            } else {
                toast("Quick Settings is active globally across all TV apps");
            }
        });

        add(labels, actions, "§LIVE PREVIEW", null);
        add(labels, actions, "@sparkles|Preview Quick Settings overlay now", () -> {
            closeBlade();
            handler.postDelayed(() -> QuickSettingsOverlayService.showOrToggle(this), 180);
        });

        menu("Quick Settings", labels, actions, this::exitQuickSettingsMenu);
    }

    private void quickSettingsLayoutMenu(Runnable back) {
        startQuickSettingsStagePreview();
        updateQuickSettingsLivePreview();
        String cur = store.value("qs_layout", "control_center");
        choice("Quick Settings layout",
                new String[]{
                        "Control Center · 2×2 daily hero tiles + grouped list (Default)",
                        "Bento Grid · 2×4 balanced cards with clock header",
                        "Side Blade · Sleek single-column vertical list",
                        "Compact Strip · Minimalist 6-item vertical strip",
                        "Expanded Dashboard · 3×3 panoramic control center"
                },
                "bento".equals(cur) ? 1 : "blade".equals(cur) ? 2 : "compact".equals(cur) ? 3 : "expanded".equals(cur) ? 4 : 0,
                index -> {
                    String next = new String[]{"control_center", "bento", "blade", "compact", "expanded"}[index];
                    store.set("qs_layout", next);
                    updateQuickSettingsLivePreview();
                    toast("Quick Settings layout: " + quickSettingsLayoutName(next));
                },
                back);
    }

    private void quickSettingsPositionMenu(Runnable back) {
        startQuickSettingsStagePreview();
        updateQuickSettingsLivePreview();
        String cur = store.value("qs_position", "right");
        choice("Screen alignment",
                new String[]{
                        "Right edge · Standard right-docked pane (Default)",
                        "Left edge · Left-docked pane"
                },
                "left".equals(cur) ? 1 : 0,
                index -> {
                    String next = index == 1 ? "left" : "right";
                    store.set("qs_position", next);
                    updateQuickSettingsLivePreview();
                    toast("Quick Settings aligned to " + (index == 1 ? "Left edge" : "Right edge"));
                },
                back);
    }

    private String quickSettingsStyleName(String style) {
        if ("frosted".equals(style)) return "Frosted glass";
        if ("adaptive".equals(style)) return "Adaptive image tint";
        if ("solid_dark".equals(style)) return "Solid obsidian";
        return "Liquid glass";
    }

    private String quickSettingsAppearanceSummary() {
        String st = store.value("qs_style", "frosted");
        int frost = store.number("qs_frost", 45);
        if ("solid_dark".equals(st)) return quickSettingsStyleName(st);
        return quickSettingsStyleName(st) + " · " + (frost <= 0 ? "Light" : (frost + "%"));
    }

    private void quickSettingsAppearanceMenu(Runnable back) {
        startQuickSettingsStagePreview();
        updateQuickSettingsLivePreview();
        String curStyle = store.value("qs_style", "frosted");
        int curFrost = store.number("qs_frost", 45);
        boolean curScrim = store.flag("qs_scrim", true);
        String frostLabel = curFrost <= 12 ? "Crystal · 10%"
                : curFrost <= 30 ? "Light · 25%"
                : curFrost <= 52 ? "Balanced satin · 45% (Default)"
                : curFrost <= 68 ? "Deep smoked · 60%"
                : "Rich obsidian · 78%";

        menu("Quick Settings glass & frost", Arrays.asList(
                "§PANEL SURFACE",
                "Surface style: " + quickSettingsStyleName(curStyle),
                "Frost & tint depth: " + frostLabel,
                "Ambient backdrop dim: " + onOff(curScrim),
                "§LIVE PREVIEW",
                "@sparkles|Preview Quick Settings overlay now"),
                Arrays.asList(
                        null,
                        () -> choice("Quick Settings surface style",
                                new String[]{
                                        "Liquid glass · Optical refractive bevel & clear crystal interior",
                                        "Frosted glass · Velvet satin backdrop matched to your theme (Default)",
                                        "Adaptive image tint · Acquires dominant color from the active screen",
                                        "Solid obsidian · Deep high-contrast dark slate"
                                },
                                "frosted".equals(curStyle) ? 1
                                        : "adaptive".equals(curStyle) ? 2
                                        : "solid_dark".equals(curStyle) ? 3 : 0,
                                index -> {
                                    String next = new String[]{"liquid_glass", "frosted", "adaptive", "solid_dark"}[index];
                                    store.set("qs_style", next);
                                    updateQuickSettingsLivePreview();
                                    toast("Quick Settings set to " + quickSettingsStyleName(next));
                                },
                                () -> quickSettingsAppearanceMenu(back)),
                        () -> choice("Frost & tint depth",
                                new String[]{
                                        "Crystal · 10% (Airy ultra-clear glass)",
                                        "Light · 25% (Subtle smoked translucency)",
                                        "Balanced satin · 45% (Default — crisp contrast over any video)",
                                        "Deep smoked · 60% (Stronger frosted depth)",
                                        "Rich obsidian · 78% (Maximum legibility)"
                                },
                                curFrost <= 12 ? 0 : curFrost <= 30 ? 1 : curFrost <= 52 ? 2 : curFrost <= 68 ? 3 : 4,
                                index -> {
                                    int nextFrost = new int[]{10, 25, 45, 60, 78}[index];
                                    store.setNumber("qs_frost", nextFrost);
                                    updateQuickSettingsLivePreview();
                                },
                                () -> quickSettingsAppearanceMenu(back)),
                        () -> {
                            store.setFlag("qs_scrim", !curScrim);
                            updateQuickSettingsLivePreview();
                            quickSettingsAppearanceMenu(back);
                        },
                        null,
                        () -> {
                            closeBlade();
                            handler.postDelayed(() -> QuickSettingsOverlayService.showOrToggle(this), 180);
                        }),
                back);
    }

    private String volumeHudStyleName(String style) {
        if ("frosted".equals(style)) return "Frosted glass";
        if ("adaptive".equals(style)) return "Adaptive image tint";
        if ("solid_dark".equals(style)) return "Solid obsidian";
        return "Liquid glass";
    }

    private String volumeHudAppearanceSummary() {
        if (!store.flag("vol_hud_enabled", true)) return "Off (System default)";
        String st = store.value("vol_style", "frosted");
        int frost = store.number("vol_frost", 0);
        String orient = store.value("vol_orientation", "vertical");
        String orientSuffix = "horizontal".equals(orient) ? " · Horizontal" : "";
        if ("solid_dark".equals(st)) return volumeHudStyleName(st) + orientSuffix;
        return volumeHudStyleName(st) + " · " + (frost <= 0 ? "None" : (frost + "%")) + orientSuffix;
    }

    private void volumeHudAppearanceMenu(Runnable back) {
        boolean enabled = store.flag("vol_hud_enabled", true);
        String curStyle = store.value("vol_style", "frosted");
        int curFrost = store.number("vol_frost", 0);
        String curPos = store.value("vol_pos", "right_edge");
        String curOrient = store.value("vol_orientation", "vertical");
        String frostLabel = curFrost <= 0 ? "None · 0% (Default)"
                : curFrost <= 22 ? "Crystal clear · 20%"
                : curFrost <= 40 ? "Balanced · 35%"
                : curFrost <= 60 ? "Deep · 55%"
                : "Rich · 75%";
        String posLabel = "top_center".equals(curPos) ? "Top center"
                : "top_right".equals(curPos) ? "Top right"
                : "Right edge (Default)";
        String orientLabel = "horizontal".equals(curOrient) ? "Horizontal (Landscape pill)"
                : "Vertical (Tall slender slider · Default)";

        menu("Volume HUD appearance", Arrays.asList(
                "§VOLUME HUD OVERLAY",
                "Custom Volume HUD: " + onOff(enabled),
                "Orientation: " + orientLabel,
                "Surface style: " + volumeHudStyleName(curStyle),
                "Frost & tint depth: " + frostLabel,
                "Screen position: " + posLabel,
                "§LIVE PREVIEW",
                "@sparkles|Preview Volume HUD now"),
                Arrays.asList(
                        null,
                        () -> {
                            store.setFlag("vol_hud_enabled", !enabled);
                            volumeHudAppearanceMenu(back);
                        },
                        () -> choice("Volume HUD orientation",
                                new String[]{
                                        "Vertical · Tall slender portrait slider with rising volume level (Default)",
                                        "Horizontal · Landscape floating pill with horizontal progress track"
                                },
                                "horizontal".equals(curOrient) ? 1 : 0,
                                index -> {
                                    String nextOrient = index == 0 ? "vertical" : "horizontal";
                                    store.set("vol_orientation", nextOrient);
                                    toast("Volume HUD orientation set to " + (index == 0 ? "Vertical" : "Horizontal"));
                                },
                                () -> volumeHudAppearanceMenu(back)),
                        () -> choice("Volume HUD surface style",
                                new String[]{
                                        "Liquid glass · Optical refractive bevel & clear crystal interior",
                                        "Frosted glass · Soft blurred screen backdrop & satin finish (Default)",
                                        "Adaptive image tint · Acquires dominant color from the screen or wallpaper",
                                        "Solid obsidian · Deep high-contrast dark slate"
                                },
                                "frosted".equals(curStyle) ? 1
                                        : "adaptive".equals(curStyle) ? 2
                                        : "solid_dark".equals(curStyle) ? 3 : 0,
                                index -> {
                                    String next = new String[]{"liquid_glass", "frosted", "adaptive", "solid_dark"}[index];
                                    store.set("vol_style", next);
                                    toast("Volume HUD set to " + volumeHudStyleName(next));
                                },
                                () -> volumeHudAppearanceMenu(back)),
                        () -> choice("Frost & tint depth",
                                new String[]{
                                        "None · 0% (Default — pure refractive crystal with zero interior tint)",
                                        "Crystal clear · 20% (Ultra-transparent glass)",
                                        "Balanced · 35% (Balanced optical tint)",
                                        "Deep · 55% (Stronger frost or image color tint)",
                                        "Rich · 75% (Bold frosted or image-tinted surface)"
                                },
                                curFrost <= 0 ? 0 : curFrost <= 22 ? 1 : curFrost <= 40 ? 2 : curFrost <= 60 ? 3 : 4,
                                index -> {
                                    int nextFrost = new int[]{0, 20, 35, 55, 75}[index];
                                    store.setNumber("vol_frost", nextFrost);
                                },
                                () -> volumeHudAppearanceMenu(back)),
                        () -> choice("Screen position",
                                new String[]{
                                        "Right edge (Default right-side crystal slider)",
                                        "Top right (Floating pill)",
                                        "Top center (Centered ambient pill)"
                                },
                                "top_right".equals(curPos) ? 1 : "top_center".equals(curPos) ? 2 : 0,
                                index -> {
                                    String nextPos = new String[]{"right_edge", "top_right", "top_center"}[index];
                                    store.set("vol_pos", nextPos);
                                },
                                () -> volumeHudAppearanceMenu(back)),
                        null,
                        () -> {
                            QuickSettingsOverlayService.showVolumeHudPreview(this);
                        }),
                back);
    }

    private float iconSizeScale() { return iconSizeScale(false); }
    private float iconSizeScale(boolean allApps) {
        return Math.max(0.65f, Math.min(1.35f, store.number(sk(allApps, "icon_size_pct"), 100) / 100f));
    }

    private IconStylingEngine.Config iconConfig() { return iconConfig(false); }
    private IconStylingEngine.Config iconConfig(boolean allApps) {
        String ef = store.value(sk(allApps, "icon_effects"), "shadow");
        if ("glass".equals(ef)) ef = "shadow";
        // Outer icon containers now scale by iconSizeScale(), so keep inner glyph proportion at 100%
        // so the shape, glass plate, rim, and inner glyph all scale together as a single unit.
        return new IconStylingEngine.Config(
                store.value(sk(allApps, "icon_style"), "brand"),
                store.value(sk(allApps, "icon_color"), "original"),
                store.value(sk(allApps, "icon_shape"), "squircle"),
                100,
                store.value(sk(allApps, "icon_background"), "auto"),
                ef,
                accent(),
                // Same glass inputs as the dock / control surfaces, so glass icons follow them exactly.
                overrideFrostPct>=0?overrideFrostPct:glassFrostDepth(),
                Math.max(1.0f,sheenMultiplier()),
                themed(0xFF171114,0xFF0E1725),
                store.flag("contrast"),
                false
        );
    }

    private IconStylingEngine.Config iconConfig(String pkg){ return iconConfig(pkg, false); }
    private IconStylingEngine.Config iconConfig(String pkg, boolean allApps){
        IconStylingEngine.Config cfg=iconConfig(allApps);
        if(store.flag("icon_original."+pkg))return new IconStylingEngine.Config("original","original",cfg.shape,cfg.sizePct,"auto","none",cfg.accentColor);
        return cfg;
    }
    private String iconShapeKey() { return iconShapeKey(false); }
    private String iconShapeKey(boolean allApps) { return store.value(sk(allApps, "icon_shape"), "squircle"); }
    private int iconTileWidth(int baseSize, boolean allApps) { return IconStylingEngine.shapeTileWidth(iconShapeKey(allApps), baseSize); }
    private int iconTileHeight(int baseSize, boolean allApps) { return IconStylingEngine.shapeTileHeight(iconShapeKey(allApps), baseSize); }

    private String getIconStyleSummary() { return getIconStyleSummary(false); }
    private String getIconStyleSummary(boolean allApps) {
        String st = store.value(sk(allApps, "icon_style"), "brand");
        String cap = st.substring(0, 1).toUpperCase() + st.substring(1);
        String shCap = iconShapeShortName(iconShapeKey(allApps));
        int sz = store.number(sk(allApps, "icon_size_pct"), 100);
        return cap + " · " + shCap + " · " + sz + "%";
    }

    private float iconShapeRadius(float w, float h) { return iconShapeRadius(w, h, false); }
    private float iconShapeRadius(float w, float h, boolean allApps) {
        return IconStylingEngine.getShapeCornerRadius(iconShapeKey(allApps), Math.min(w, h));
    }

    private void applyIconShapeOutline(View view, android.graphics.Outline outline) { applyIconShapeOutline(view, outline, false); }
    private void applyIconShapeOutline(View view, android.graphics.Outline outline, boolean allApps) {
        int w = view.getWidth(), h = view.getHeight();
        if (w <= 0 || h <= 0) return;
        String sh = iconShapeKey(allApps);
        if (IconStylingEngine.usesCustomPath(sh) || IconStylingEngine.isFrameless(sh)) {
            outline.setRect(0, 0, w, h);
            return;
        }
        float rad = iconShapeRadius(w, h, allApps);
        if (rad >= Math.min(w, h) / 2f - 1f && Math.abs(w - h) <= 1) outline.setOval(0, 0, w, h);
        else outline.setRoundRect(0, 0, w, h, Math.round(rad));
    }

    private void resetPreviewTile(View tile) {
        if(!(tile instanceof ViewGroup) || ((ViewGroup)tile).getChildCount()==0) return;
        View slot=((ViewGroup)tile).getChildAt(0);
        if(!(slot instanceof ViewGroup)) return;
        ViewGroup sg=(ViewGroup)slot;
        for(int i=0;i<sg.getChildCount();i++) {
            View ch=sg.getChildAt(i);
            Object tag=ch.getTag();
            if("tile_picture".equals(tag)) {
                ch.animate().cancel();
                ch.setScaleX(1f); ch.setScaleY(1f); ch.setTranslationY(0f); ch.setTranslationZ(0f);
                ch.setRotation(0f); ch.setRotationX(0f); ch.setRotationY(0f);
            } else if("tile_focus_ring".equals(tag)) {
                ch.animate().cancel();
                ch.setScaleX(1f); ch.setScaleY(1f); ch.setTranslationY(0f);
                ch.setRotation(0f); ch.setRotationX(0f); ch.setRotationY(0f);
                ch.setAlpha(1f);
                ch.setVisibility(View.GONE);
            } else if("tile_glow".equals(tag)) {
                ch.animate().cancel();
                ch.setAlpha(0f); ch.setScaleX(1f); ch.setScaleY(1f);
                ch.setVisibility(View.INVISIBLE);
            }
        }
    }

    private void stopMotionPreviewLoop() {
        if(motionPreviewTick!=null) {
            handler.removeCallbacks(motionPreviewTick);
            motionPreviewTick=null;
        }
        previewMotionStyleOverride=null;
        motionStyleRowIds=null;
        if(motionPreviewPrevTile!=null) {
            resetPreviewTile(motionPreviewPrevTile);
            motionPreviewPrevTile=null;
        }
    }

    private void startMotionPreviewLoop(boolean targetAllApps, String previewStyle) {
        if(motionPreviewTick!=null) {
            handler.removeCallbacks(motionPreviewTick);
            motionPreviewTick=null;
        }
        previewMotionStyleOverride=previewStyle;
        previewMotionScopeAllApps=targetAllApps;
        if(destroyed || !isBladeActive || drawer!=targetAllApps || appViews.isEmpty()) return;
        final int idxA=appViews.size()>=3?1:0;
        final int idxB=appViews.size()>=3?2:(appViews.size()>=2?1:0);
        final View tileA=appViews.get(idxA);
        final View tileB=appViews.get(idxB);
        if(bladePreviewTile==tileA) motionPreviewStep=1;
        else if(bladePreviewTile==tileB) motionPreviewStep=0;
        else motionPreviewStep=0;
        final Runnable[] runner={null};
        runner[0]=()->{
            if(destroyed || !isBladeActive || drawer!=targetAllApps || motionPreviewTick!=runner[0]) return;
            View active=(motionPreviewStep%2==0)?tileA:tileB;
            View other=(active==tileA)?tileB:tileA;
            int dir=(active==tileB)?1:-1;
            if(other!=active && other instanceof ViewGroup && ((ViewGroup)other).getChildCount()>0) {
                View oSlot=((ViewGroup)other).getChildAt(0);
                if(oSlot instanceof ViewGroup) {
                    ViewGroup osg=(ViewGroup)oSlot;
                    for(int i=0;i<osg.getChildCount();i++) {
                        View ch=osg.getChildAt(i);
                        Object tag=ch.getTag();
                        if("tile_picture".equals(tag)) {
                            ch.animate().cancel();
                            ch.animate().scaleX(1f).scaleY(1f).translationY(0f).translationZ(0f)
                                    .rotation(0f).rotationX(0f).rotationY(0f)
                                    .setInterpolator(crispDecel).setDuration(focusDuration(160,targetAllApps)).start();
                        } else if("tile_focus_ring".equals(tag)) {
                            ch.animate().cancel();
                            ch.setVisibility(View.GONE);
                        } else if("tile_glow".equals(tag)) {
                            ch.animate().cancel();
                            ch.animate().alpha(0f).setDuration(focusDuration(120,targetAllApps))
                                    .withEndAction(()->ch.setVisibility(View.INVISIBLE)).start();
                        }
                    }
                }
            }
            if(motionPreviewPrevTile!=null && motionPreviewPrevTile!=active && motionPreviewPrevTile!=other) {
                resetPreviewTile(motionPreviewPrevTile);
            }
            motionPreviewPrevTile=other;
            bladePreviewTile=active;
            if(!(active instanceof ViewGroup) || ((ViewGroup)active).getChildCount()==0) return;
            View iconSlot=((ViewGroup)active).getChildAt(0);
            if(!(iconSlot instanceof ViewGroup)) return;
            int w=iconSlot.getWidth(), h=iconSlot.getHeight();
            if(w<=0 || h<=0) return;
            String pkg=active.getTag() instanceof String?(String)active.getTag():"";
            String motion=focusMotionStyle(targetAllApps);
            boolean useSpring=springFocusActive(targetAllApps);
            boolean bloom="bloom".equals(motion);
            boolean tilt="tilt".equals(motion);
            boolean whip="whip".equals(motion);
            boolean levitate="levitate".equals(motion);
            float zoom=focusZoomScale(targetAllApps,targetAllApps);
            float lift=focusLift(targetAllApps);
            android.view.animation.Interpolator interp=motionTileInterpolator(motion,useSpring);
            int dur=motionTileDurationMs(motion,true,useSpring);
            int glowCol=resolveGlowColor(pkg,targetAllApps);

            ViewGroup sg=(ViewGroup)iconSlot;
            for(int i=0;i<sg.getChildCount();i++) {
                View ch=sg.getChildAt(i);
                Object tag=ch.getTag();
                if("tile_picture".equals(tag)) {
                    ch.animate().cancel();
                    if(tilt) { ch.setCameraDistance(cameraDistPx()); ch.setRotationY(dir*5.2f); }
                    else if(whip) { ch.setRotation(dir*2.2f); }
                    else { ch.setRotation(0f); ch.setRotationY(0f); }
                    ch.animate().scaleX(zoom).scaleY(zoom).translationY(lift)
                            .translationZ(px(levitate?16:12)).rotation(0f).rotationX(0f).rotationY(0f)
                            .setInterpolator(interp).setDuration(focusDuration(dur,targetAllApps)).start();
                } else if("tile_focus_ring".equals(tag)) {
                    boolean showStatic=!useSpring && !"none".equals(focusGlassStyle(targetAllApps));
                    ch.animate().cancel();
                    ch.setVisibility(showStatic?View.VISIBLE:View.GONE);
                    if(showStatic) {
                        if(bloom) {
                            ch.setAlpha(0f); ch.setScaleX(zoom*1.065f); ch.setScaleY(zoom*1.065f); ch.setTranslationY(lift);
                            ch.animate().alpha(1f).scaleX(zoom).scaleY(zoom).translationY(lift)
                                    .setInterpolator(silkEase).setDuration(focusDuration(220,targetAllApps)).start();
                        } else {
                            ch.setAlpha(1f);
                            ch.animate().scaleX(zoom).scaleY(zoom).translationY(lift)
                                    .setInterpolator(interp).setDuration(focusDuration(dur,targetAllApps)).start();
                        }
                        ch.invalidate();
                    }
                } else if("tile_glow".equals(tag)) {
                    boolean showStaticGlow=!useSpring && ambientGlowEnabled(targetAllApps) && !backgroundGlow() && glowCol!=0;
                    ch.animate().cancel();
                    if(showStaticGlow) {
                        ch.setVisibility(View.VISIBLE);
                        if(bloom) {
                            ch.setAlpha(0f); ch.setScaleX(1.28f); ch.setScaleY(1.28f);
                            ch.animate().alpha(1f).scaleX(1.14f).scaleY(1.14f).setInterpolator(silkEase).setDuration(focusDuration(260,targetAllApps)).start();
                        } else {
                            ch.animate().alpha(1f).scaleX(1.15f).scaleY(1.15f).setDuration(focusDuration(180,targetAllApps)).start();
                        }
                    } else {
                        ch.setAlpha(0f); ch.setVisibility(View.INVISIBLE);
                    }
                }
            }
            SpringStage stage=targetAllApps?(recentSection!=null && views.get("recent."+pkg)==active?recentSpringStage:drawerSpringStage):homeSpringStage;
            if(useSpring && stage!=null) {
                stage.commitTarget(iconSlot,w,h,glowCol);
            } else if(stage!=null) {
                stage.hideImmediate();
            }
            motionPreviewStep++;
            int cadence="levitate".equals(motion)?1850:"silk".equals(motion)?1450:1150;
            handler.postDelayed(runner[0],cadence);
        };
        motionPreviewTick=runner[0];
        handler.postDelayed(runner[0],90);
    }

    private void clearStageFocusPreview() {
        View prev=bladePreviewTile;
        bladePreviewTile=null;
        resetPreviewTile(prev);
        if(motionPreviewPrevTile!=null) {
            resetPreviewTile(motionPreviewPrevTile);
            motionPreviewPrevTile=null;
        }
    }

    private void previewFocusBorderOnStage() { previewFocusBorderOnStage(false); }
    private void previewFocusBorderOnStage(boolean targetAllApps) {
        if(destroyed || !isBladeActive || drawer!=targetAllApps || appViews.isEmpty()) return;
        clearStageFocusPreview();
        View target=(lastFocus!=null && !lastFocus.isEmpty())?views.get(lastFocus):null;
        int idx=target!=null?appViews.indexOf(target):-1;
        if(!targetAllApps) {
            if(idx<0 || idx>=5) target=appViews.get(Math.min(2,appViews.size()-1));
        } else {
            if(idx<0 || idx>=6) target=appViews.get(0);
        }
        final View tile=target;
        if(!(tile instanceof ViewGroup) || ((ViewGroup)tile).getChildCount()==0) return;
        final View iconSlot=((ViewGroup)tile).getChildAt(0);
        if(!(iconSlot instanceof ViewGroup)) return;
        final String pkg=tile.getTag() instanceof String?(String)tile.getTag():"";
        bladePreviewTile=tile;
        final SpringStage stage=targetAllApps?(recentSection!=null && views.get("recent."+pkg)==tile?recentSpringStage:drawerSpringStage):homeSpringStage;
        final Runnable applyPreview=()->{
            if(destroyed || !isBladeActive || bladePreviewTile!=tile || !tile.isAttachedToWindow()) return;
            int w=iconSlot.getWidth(), h=iconSlot.getHeight();
            if(w<=0 || h<=0) return;
            float zoom=focusZoomScale(targetAllApps,targetAllApps);
            float lift=focusLift(targetAllApps);
            ViewGroup sg=(ViewGroup)iconSlot;
            for(int i=0;i<sg.getChildCount();i++) {
                View ch=sg.getChildAt(i);
                Object tag=ch.getTag();
                if("tile_picture".equals(tag)) {
                    ch.animate().cancel();
                    ch.setScaleX(zoom); ch.setScaleY(zoom); ch.setTranslationY(lift); ch.setTranslationZ(px(12));
                } else if("tile_focus_ring".equals(tag)) {
                    boolean showStatic=!springFocusActive(targetAllApps) && !"none".equals(focusGlassStyle(targetAllApps));
                    ch.animate().cancel();
                    ch.setScaleX(zoom); ch.setScaleY(zoom); ch.setTranslationY(lift);
                    ch.setVisibility(showStatic?View.VISIBLE:View.GONE);
                    if(showStatic) ch.invalidate();
                }
            }
            if(springFocusActive(targetAllApps) && stage!=null && (stage==homeSpringStage || stage==drawerSpringStage || stage==recentSpringStage)) {
                stage.commitTarget(iconSlot,w,h,resolveGlowColor(pkg,targetAllApps));
            }
        };
        if(iconSlot.getWidth()>0 && (stage==null || stage.host.getWidth()>0)) {
            iconSlot.post(applyPreview);
        } else {
            iconSlot.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                @Override public void onGlobalLayout() {
                    if(iconSlot.getWidth()>0 && (stage==null || stage.host.getWidth()>0)) {
                        if(iconSlot.getViewTreeObserver().isAlive()) iconSlot.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                        applyPreview.run();
                    }
                }
            });
        }
    }

    private void hideActivePreviewStages() {
        stopMotionPreviewLoop();
        clearStageFocusPreview();
        if (homeSpringStage != null) homeSpringStage.hideImmediate();
        if (drawerSpringStage != null) drawerSpringStage.hideImmediate();
        if (recentSpringStage != null) recentSpringStage.hideImmediate();
    }

    private void focusBorderFitChoice(Runnable back) { focusBorderFitChoice(false, back); }
    private void focusBorderFitChoice(boolean allApps, Runnable back) {
        String[] keys = {"spaced", "flush", "double", "frosted", "neon", "corners", "dashed", "prism", "pill"};
        String[] options = {
                "Spaced concentric · Floats cleanly outside the icon shape",
                "Flush hairline · Hugs the icon edge with contrast outline",
                "Double halo · Dual concentric inner and outer rings",
                "Frosted glass · Wide translucent glass frame with glossy rim",
                "Neon aura · Layered vivid glow hugging the icon shape",
                "Corner brackets · Precision curved brackets at the four corners",
                "Precision stitch · Symmetrical seamless dashed contour",
                "Iridescent prism · Soft multi-tone chromatic glass shimmer",
                "Minimal pill · Sleek floating indicator bar beneath the icon"
        };
        String title = allApps ? "All Apps focus border" : "Home focus border";
        int selected = Math.max(0, java.util.Arrays.asList(keys).indexOf(focusBorderFit(allApps)));
        choice(title, options, selected, idx -> {
            store.set(sk(allApps, "focus_border_fit"), keys[idx]);
            rebuildContentInPlace();
            previewFocusBorderOnStage(allApps);
        }, () -> {
            hideActivePreviewStages();
            back.run();
        });
        previewFocusBorderOnStage(allApps);
    }

    private Drawable styledIconDrawable(String pkg, Drawable original, int w, int h) {
        return styledIconDrawable(pkg, original, w, h, false);
    }
    private Drawable styledIconDrawable(String pkg, Drawable original, int w, int h, boolean allApps) {
        if (original == null) return null;
        return IconStylingEngine.getStyledIcon(this, pkg, original, w, h, iconConfig(pkg, allApps));
    }

    private void appIconsMenu(Runnable back) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        add(labels, actions, "§SELECT PAGE SECTION", null);
        add(labels, actions, "@home|Home icons section\n" + getIconStyleSummary(false) + " · " + focusBorderFitName(false),
                () -> appIconsSectionMenu(false, () -> appIconsMenu(back)));
        add(labels, actions, "@grid|All Apps icons section\n" + getIconStyleSummary(true) + " · " + focusBorderFitName(true),
                () -> appIconsSectionMenu(true, () -> appIconsMenu(back)));
        add(labels, actions, "§SYNC", null);
        add(labels, actions, "Copy Home icon look to All Apps", () -> {
            copyHomeIconsToAllApps();
            IconStylingEngine.clearCache();
            rebuildContentInPlace();
            toast("All Apps icons synced to match Home");
            appIconsMenu(back);
        });
        menu("App icons", labels, actions, back);
    }

    private void appIconsSectionMenu(boolean allApps, Runnable back) {
        String curStyle = store.value(sk(allApps, "icon_style"), "brand");
        String curColor = store.value(sk(allApps, "icon_color"), "original");
        String curShape = iconShapeKey(allApps);
        int curSize = store.number(sk(allApps, "icon_size_pct"), 100);
        String curBg = store.value(sk(allApps, "icon_background"), "auto");
        String curEffects = store.value(sk(allApps, "icon_effects"), "shadow");
        String sectionTitle = allApps ? "All Apps icons" : "Home app icons";

        menu(sectionTitle, Arrays.asList(
                "§BUILT-IN ICON STYLES",
                "Style: " + iconStyleDisplayName(curStyle),
                "§COLOR & SHAPE",
                "Layered logo color: " + iconColorDisplayName(curColor),
                "Shape: " + iconShapeDisplayName(curShape),
                "§SIZE & MATERIAL",
                "Size: " + curSize + "% · " + (curSize == 85 ? "Compact" : curSize == 115 ? "Large" : curSize == 130 ? "Extra Large" : "Standard"),
                "Background: " + iconBackgroundDisplayName(curBg),
                "Effects: " + iconEffectsDisplayName(curEffects),
                "§FOCUS BORDER",
                "Focus border: " + focusBorderFitName(allApps),
                "§LIVE PREVIEW",
                "@sparkles|Interactive preview & fine-tune",
                "§RESET",
                allApps ? "Restore All Apps icon defaults" : "Restore Home icon defaults"),
                Arrays.asList(
                        null,
                        () -> iconStyleChoice(allApps, back),
                        null,
                        () -> iconColorChoice(allApps, back),
                        () -> iconShapeChoice(allApps, back),
                        null,
                        () -> iconSizeChoice(allApps, back),
                        () -> iconBackgroundChoice(allApps, back),
                        () -> iconEffectsChoice(allApps, back),
                        null,
                        () -> focusBorderFitChoice(allApps, () -> appIconsSectionMenu(allApps, back)),
                        null,
                        () -> appIconPreviewBlade(allApps, back),
                        null,
                        () -> {
                            store.set(sk(allApps, "icon_style"), "brand");
                            store.set(sk(allApps, "icon_color"), "original");
                            store.set(sk(allApps, "icon_shape"), "squircle");
                            store.setNumber(sk(allApps, "icon_size_pct"), 100);
                            store.set(sk(allApps, "icon_background"), "auto");
                            store.set(sk(allApps, "icon_effects"), "shadow");
                            store.set(sk(allApps, "focus_border_fit"), "spaced");
                            IconStylingEngine.clearCache();
                            rebuildContentInPlace();
                            toast((allApps ? "All Apps" : "Home") + " icon defaults restored");
                            appIconsSectionMenu(allApps, back);
                        }
                ), back);
    }

    private void iconStyleChoice(boolean allApps, Runnable back){
        String[] keys={"brand","minimalist","monochrome","paper","glass","dark","flat","outlined","original"};
        String[] labels={"Brand - Balanced original logos","Minimalist - Quiet matte surface","Monochrome - Detailed grayscale","Paper-like - Warm matte texture","Glass - Translucent light and rim","Dark - Deep obsidian surface","Flat - Solid accent without depth","Outlined - Fine contour framing","Original - Complete untouched artwork"};
        int selected=java.util.Arrays.asList(keys).indexOf(store.value(sk(allApps,"icon_style"),"brand"));
        choice(allApps?"All Apps icon style":"Home icon style",labels,Math.max(0,selected),idx->{store.set(sk(allApps,"icon_style"),keys[idx]);IconStylingEngine.clearCache();rebuildContentInPlace();},()->appIconsSectionMenu(allApps,back));
    }

    private void iconColorChoice(boolean allApps, Runnable back) {
        String curCol = store.value(sk(allApps, "icon_color"), "original");
        String[] options = {
                "Pure White - White layered logos",
                "Obsidian Black · Deep matte charcoal",
                "Theme Accent · Matched to your dynamic wallpaper accent",
                "Original / Auto - Natural brand colors (Default)"
        };
        int selected = "black".equals(curCol) ? 1 : "accent".equals(curCol) ? 2 : "original".equals(curCol) ? 3 : 0;
        String[] keys = {"white", "black", "accent", "original"};
        choice(allApps ? "All Apps icon color" : "Home icon color", options, selected, idx -> {
            store.set(sk(allApps, "icon_color"), keys[idx]);
            IconStylingEngine.clearCache();
            rebuildContentInPlace();
        }, () -> appIconsSectionMenu(allApps, back));
    }

    private void iconShapeChoice(boolean allApps, Runnable back) {
        String title = allApps ? "All Apps icon shape" : "Home icon shape";
        String[][] groups = {
                {"§CLASSIC", ""},
                {"squircle", "Squircle · Smooth rounded square (Default)"},
                {"circle", "Circular · Classic circular disc"},
                {"rounded", "Rounded · Soft rounded square (22%)"},
                {"square", "Square · Modern square with gentle bevel (8%)"},
                {"§ORGANIC & SCULPTED", ""},
                {"superellipse", "True Superellipse · Continuous Apple-style curvature"},
                {"teardrop", "Teardrop · Circular with crisp bottom-right point"},
                {"petal", "Petal / Leaf · Asymmetric rounded and crisp corners"},
                {"scallop", "Scallop · Softly lobed Material You badge"},
                {"§GEOMETRIC & ARCHITECTURAL", ""},
                {"hexagon", "Rounded Hexagon · Soft-cornered honeycomb tile"},
                {"octagon", "Chamfered Octagon · Flat 45° architectural corners"},
                {"shield", "Shield / Crest · Rounded top with tapered emblem base"},
                {"cushion", "Cushion · Pillowed 4-point soft diamond"},
                {"§TV-NATIVE & FRAMELESS", ""},
                {"landscape", "Landscape Card · 16:9 TV banner tile"},
                {"poster", "Vertical Poster · 3:4 cinema poster capsule"},
                {"frameless", "Frameless Cutout · Floating logo with no plate"}
        };
        String curSh = iconShapeKey(allApps);
        if (!menuScrollHistory.containsKey(title)) {
            for (int i = 0; i < groups.length; i++) {
                if (curSh.equals(groups[i][0])) {
                    menuScrollHistory.put(title, new int[]{i, 0});
                    break;
                }
            }
        }
        final Runnable[] self = new Runnable[1];
        self[0] = () -> {
            String active = iconShapeKey(allApps);
            List<String> labels = new ArrayList<>();
            List<Runnable> actions = new ArrayList<>();
            for (String[] row : groups) {
                if (row[0].startsWith("§")) {
                    add(labels, actions, row[0], null);
                } else {
                    final String key = row[0];
                    add(labels, actions, (key.equals(active) ? "✓ " : "○ ") + row[1], () -> {
                        if (!key.equals(iconShapeKey(allApps))) {
                            store.set(sk(allApps, "icon_shape"), key);
                            IconStylingEngine.clearCache();
                            rebuildContentInPlace();
                            previewFocusBorderOnStage(allApps);
                            self[0].run();
                        }
                    });
                }
            }
            menu(title, labels, actions, () -> {
                hideActivePreviewStages();
                appIconsSectionMenu(allApps, back);
            });
        };
        self[0].run();
        previewFocusBorderOnStage(allApps);
    }

    private void iconSizeChoice(boolean allApps, Runnable back) {
        int curSz = store.number(sk(allApps, "icon_size_pct"), 100);
        String[] options = {
                "Compact · 85% scale with spacious margins",
                "Standard · 100% scale (Default)",
                "Large · 115% prominent size",
                "Extra Large · 130% maximum presence"
        };
        int selected = curSz == 85 ? 0 : curSz == 115 ? 2 : curSz == 130 ? 3 : 1;
        int[] values = {85, 100, 115, 130};
        choice(allApps ? "All Apps icon size" : "Home icon size", options, selected, idx -> {
            store.setNumber(sk(allApps, "icon_size_pct"), values[idx]);
            IconStylingEngine.clearCache();
            rebuildContentInPlace();
            previewFocusBorderOnStage(allApps);
        }, () -> {
            hideActivePreviewStages();
            appIconsSectionMenu(allApps, back);
        });
        previewFocusBorderOnStage(allApps);
    }

    private void iconBackgroundChoice(Runnable back) { iconBackgroundChoice(false, back); }
    private void iconBackgroundChoice(boolean allApps, Runnable back){
        String[] keys={"auto","glass","solid_dark","transparent","gradient"};
        String[] labels={
                "Style default · Material follows the style",
                "Liquid Glass · Refractive crystal lens & caustics",
                "Solid Dark · Charcoal override",
                "Transparent · No surrounding plate",
                "Accent Gradient · Wallpaper color"
        };
        int selected=java.util.Arrays.asList(keys).indexOf(store.value(sk(allApps,"icon_background"),"auto"));
        choice(allApps?"All Apps icon background":"Home icon background",labels,Math.max(0,selected),idx->{store.set(sk(allApps,"icon_background"),keys[idx]);IconStylingEngine.clearCache();rebuildContentInPlace();},()->appIconsSectionMenu(allApps,back));
    }

    private void iconEffectsChoice(Runnable back) { iconEffectsChoice(false, back); }
    private void iconEffectsChoice(boolean allApps, Runnable back) {
        String curEf = store.value(sk(allApps, "icon_effects"), "shadow");
        if ("glass".equals(curEf)) curEf = "shadow";
        String[] options = {
                "Soft Shadow · Subtle ambient drop shadow (Default)",
                "Specular Rim · Delicate glass / metal border",
                "Embossed Depth · Tactile raised bevel",
                "None · Clean flat minimalist"
        };
        int selected = "border".equals(curEf) ? 1 : "depth".equals(curEf) ? 2 : "none".equals(curEf) ? 3 : 0;
        String[] keys = {"shadow", "border", "depth", "none"};
        choice(allApps ? "All Apps icon effects" : "Home icon effects", options, selected, idx -> {
            store.set(sk(allApps, "icon_effects"), keys[idx]);
            IconStylingEngine.clearCache();
            rebuildContentInPlace();
        }, () -> appIconsSectionMenu(allApps, back));
    }

    private String[] findSampleIconPackages() {
        List<String> list = new ArrayList<>();
        String[] preferred = {
                "com.google.android.youtube.tv",
                "com.android.vending",
                "com.esaba.downloader",
                "com.android.tv.settings",
                "flix.com.vision",
                "com.alphainventor.filemanager"
        };
        for (String p : preferred) {
            if (byPackage.containsKey(p) && !list.contains(p)) {
                list.add(p);
                if (list.size() >= 4) break;
            }
        }
        if (list.size() < 4) {
            for (String f : favorites()) {
                if (!list.contains(f)) {
                    list.add(f);
                    if (list.size() >= 4) break;
                }
            }
        }
        if (list.size() < 4) {
            for (String p : byPackage.keySet()) {
                if (!list.contains(p)) {
                    list.add(p);
                    if (list.size() >= 4) break;
                }
            }
        }
        return list.toArray(new String[0]);
    }

    private void appIconPreviewBlade(boolean allApps, Runnable back) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView title = text(allApps ? "All Apps Icon Preview" : "Home Icon Preview", 22, foreground());
        title.setTypeface(medium);

        TextView subtitle = text("Layered logos can be recolored. Complete artwork keeps its proportions and brand colors.", 18, muted());
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = px(4);
        box.addView(subtitle, sp);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(16), px(16), px(16), px(16));
        card.setBackground(glassPanelDrawable(card, 20f, false));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = px(16);
        cp.bottomMargin = px(16);
        box.addView(card, cp);

        LinearLayout iconRow = new LinearLayout(this);
        iconRow.setOrientation(LinearLayout.VERTICAL);
        iconRow.setGravity(Gravity.CENTER);
        card.addView(iconRow, new LinearLayout.LayoutParams(-1, -2));

        String[] samplePkgs = findSampleIconPackages();
        final ImageView[] sampleViews = new ImageView[samplePkgs.length];
        int sampleIconSize = Math.round(px(120) * iconSizeScale(allApps));

        LinearLayout sampleLine=null;
        for (int i = 0; i < samplePkgs.length; i++) {
            if(i%2==0){sampleLine=new LinearLayout(this);sampleLine.setGravity(Gravity.CENTER);iconRow.addView(sampleLine,new LinearLayout.LayoutParams(-1,-2));}
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER);

            ImageView iv = new ImageView(this);
            sampleViews[i] = iv;
            col.addView(iv, new LinearLayout.LayoutParams(sampleIconSize, sampleIconSize));

            TextView lbl = text(name(samplePkgs[i]), 18, muted());
            lbl.setSingleLine(true);
            lbl.setEllipsize(android.text.TextUtils.TruncateAt.END);
            lbl.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = px(6);
            col.addView(lbl, lp);

            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) colLp.leftMargin = px(8);
            colLp.width=0;colLp.weight=1f;colLp.bottomMargin=px(16);sampleLine.addView(col,colLp);
        }

        Runnable refreshPreview = () -> {
            for (int i = 0; i < samplePkgs.length; i++) {
                Drawable raw = catalog.artwork(samplePkgs[i], true).drawable;
                if (raw == null) raw = catalog.artwork(samplePkgs[i], false).drawable;
                if (raw != null) {
                    sampleViews[i].setImageDrawable(IconStylingEngine.getStyledIcon(this, samplePkgs[i], raw, sampleIconSize, sampleIconSize, iconConfig(samplePkgs[i], allApps)));
                }
            }
        };
        refreshPreview.run();

        TextView pickStyleHeader = text("Quick style switch", 18, foreground());
        pickStyleHeader.setTypeface(medium);
        LinearLayout.LayoutParams pshp = new LinearLayout.LayoutParams(-1, -2);
        pshp.topMargin = px(8);
        box.addView(pickStyleHeader, pshp);

        String[] styleKeys = {"brand","minimalist","monochrome","paper","glass","dark","flat","outlined","original"};
        String[] styleLabels = {"Brand","Minimal","Mono","Paper","Glass","Dark","Flat","Outline","Original"};

        LinearLayout btnRow1 = new LinearLayout(this);
        btnRow1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout btnRow2 = new LinearLayout(this);
        btnRow2.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout btnRow3=new LinearLayout(this);btnRow3.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < styleKeys.length; i++) {
            final String k = styleKeys[i];
            Button btn = button(styleLabels[i], () -> {
                store.set(sk(allApps, "icon_style"), k);
                IconStylingEngine.clearCache();
                refreshPreview.run();
                rebuildContentInPlace();
            });
            btn.setSingleLine(true);btn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(18));
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, px(48), 1f);
            bp.setMargins(px(4), px(4), px(4), px(4));
            if (i < 3) btnRow1.addView(btn, bp);
            else if(i<6)btnRow2.addView(btn,bp);else btnRow3.addView(btn,bp);
        }
        box.addView(btnRow1, new LinearLayout.LayoutParams(-1, -2));
        box.addView(btnRow2, new LinearLayout.LayoutParams(-1, -2));
        box.addView(btnRow3,new LinearLayout.LayoutParams(-1,-2));

        showBladePanel(allApps ? "All Apps icon preview" : "Home icon preview", box, "Done", () -> appIconsSectionMenu(allApps, back), () -> appIconsSectionMenu(allApps, back), null);
    }

    private String iconStyleDisplayName(String s) {
        if ("brand".equals(s)) return "Brand - Balanced original logos";
        if ("minimalist".equals(s)) return "Minimalist - Quiet matte surface";
        if ("monochrome".equals(s)) return "Monochrome · Enhanced photographic contrast";
        if ("paper".equals(s)) return "Paper-like · Tactile embossed matte paper";
        if ("glass".equals(s)) return "Glass - Translucent light and rim";
        if ("dark".equals(s)) return "Dark · Stealth obsidian plate";
        if ("flat".equals(s)) return "Flat - Solid accent without depth";
        if ("outlined".equals(s)) return "Outlined - Glyph outline or artwork frame";
        return "Original · Official authentic artwork";
    }

    private String iconColorDisplayName(String c) {
        if ("black".equals(c)) return "Obsidian Black · Deep matte charcoal";
        if ("accent".equals(c)) return "Theme Accent · Matched to wallpaper accent";
        if ("original".equals(c)) return "Original / Auto - Natural brand colors (Default)";
        return "Pure White - White layered logos";
    }

    private String iconShapeShortName(String sh) {
        if ("circle".equals(sh)) return "Circular";
        if ("rounded".equals(sh)) return "Rounded";
        if ("square".equals(sh)) return "Square";
        if ("superellipse".equals(sh)) return "Superellipse";
        if ("teardrop".equals(sh)) return "Teardrop";
        if ("petal".equals(sh)) return "Petal";
        if ("scallop".equals(sh)) return "Scallop";
        if ("hexagon".equals(sh)) return "Hexagon";
        if ("octagon".equals(sh)) return "Octagon";
        if ("shield".equals(sh)) return "Shield";
        if ("cushion".equals(sh)) return "Cushion";
        if ("landscape".equals(sh)) return "Landscape";
        if ("poster".equals(sh)) return "Poster";
        if ("frameless".equals(sh)) return "Frameless";
        return "Squircle";
    }

    private String iconShapeDisplayName(String sh) {
        if ("circle".equals(sh)) return "Circular · Classic circular disc";
        if ("rounded".equals(sh)) return "Rounded · Soft rounded square (22%)";
        if ("square".equals(sh)) return "Square · Modern square (8%)";
        if ("superellipse".equals(sh)) return "True Superellipse · Continuous curvature";
        if ("teardrop".equals(sh)) return "Teardrop · Circular with bottom-right point";
        if ("petal".equals(sh)) return "Petal / Leaf · Asymmetric diagonal leaf";
        if ("scallop".equals(sh)) return "Scallop · Softly lobed organic badge";
        if ("hexagon".equals(sh)) return "Rounded Hexagon · 6-sided honeycomb tile";
        if ("octagon".equals(sh)) return "Chamfered Octagon · Flat 45° beveled corners";
        if ("shield".equals(sh)) return "Shield / Crest · Tapered emblem silhouette";
        if ("cushion".equals(sh)) return "Cushion · Pillowed 4-point soft diamond";
        if ("landscape".equals(sh)) return "Landscape Card · 16:9 TV banner tile";
        if ("poster".equals(sh)) return "Vertical Poster · 3:4 cinema capsule";
        if ("frameless".equals(sh)) return "Frameless Cutout · Floating logo, no plate";
        return "Squircle · Smooth rounded square (Default)";
    }

    private String iconBackgroundDisplayName(String bg) {
        if ("auto".equals(bg)) return "Style default · Material follows the style";
        if ("glass".equals(bg)) return "Liquid Glass · Refractive crystal plate";
        if ("solid_dark".equals(bg)) return "Solid Dark · Deep charcoal slate plate";
        if ("transparent".equals(bg)) return "Transparent · Floating glyphs directly on wallpaper";
        if ("gradient".equals(bg)) return "Accent Gradient · Subtle ambient illumination";
        return "Liquid Glass · Refractive crystal plate";
    }

    private String iconEffectsDisplayName(String ef) {
        if ("border".equals(ef)) return "Specular Rim · Delicate glass / metal border";
        if ("depth".equals(ef)) return "Embossed Depth · Tactile raised bevel";
        if ("none".equals(ef)) return "None · Clean flat minimalist";
        return "Soft Shadow · Subtle ambient drop shadow (Default)";
    }

    private void glassSurfacesMenu(Runnable back) {
        String st=uiSurfaceStyle();
        int frost=glassFrostDepth();
        int sheenIdx=glassSheenMode();
        boolean liveTrans=liveGlassTransition();
        menu("Glass & surfaces",Arrays.asList(
                "§GLASS MATERIAL",
                "Surface style: "+uiSurfaceStyleName(),
                "Optical lens refraction: "+onOff(glassRefractionEnabled()),
                "Glass frost: "+frost+"% · "+glassFrostName(frost),
                "Specular sheen: "+glassSheenName(),
                "§TRANSITIONS & PERFORMANCE",
                "Background transition glass: "+(liveTrans?"Live transition (Dynamic)":"Static snapshot (Performant)"),
                "§WIDGET LENS",
                "Dock spring lens: "+onOff(store.flag("dock_spring_lens",true)),
                "§RESET",
                "Restore glass defaults"),
                Arrays.asList(
                        null,
                        ()->choice("Surface style",new String[]{
                                "Liquid glass · Clear refractive lens & specular rims",
                                "Frosted glass · Soft blurred tint without lens glare",
                                "Solid dark · Opaque high-contrast panels"},
                                "matte".equals(st)?1:"solid".equals(st)?2:0,
                                idx->{
                                    store.set("ui_surface_style",new String[]{"glass","matte","solid"}[idx]);
                                    updateWorkspaceAndMenuSurfaces();
                                },()->glassSurfacesMenu(back)),
                        ()->{
                            store.setFlag("glass_refraction",!glassRefractionEnabled());
                            updateWorkspaceAndMenuSurfaces();
                            glassSurfacesMenu(back);
                        },
                        ()->glassFrostSliderDialog(back),
                        ()->choice("Specular sheen",new String[]{
                                "None · Pure liquid glass with no specular glare",
                                "Subtle · Delicate top highlight",
                                "Balanced · Natural optical glass reflection",
                                "Bright · High-gloss crystal catchlight"},
                                sheenIdx,
                                idx->{
                                    store.setNumber("glass_sheen",idx);
                                    updateWorkspaceAndMenuSurfaces();
                                },()->glassSurfacesMenu(back)),
                        null,
                        ()->choice("Background transition glass",new String[]{
                                "Static snapshot · Captures still backdrop for smooth 60fps on all TVs (Performant)",
                                "Live transition · Real-time dynamic refraction during background transitions (High-end TVs)"},
                                liveTrans?1:0,
                                idx->{
                                    store.setFlag("live_glass_transition",idx==1);
                                    updateWorkspaceAndMenuSurfaces();
                                    glassSurfacesMenu(back);
                                },()->glassSurfacesMenu(back)),
                        null,
                        ()->{
                            store.setFlag("dock_spring_lens",!store.flag("dock_spring_lens",true));
                            glassSurfacesMenu(back);
                        },
                        null,
                        ()->{
                            store.set("ui_surface_style","glass");
                            store.setFlag("glass_refraction",true);
                            store.setNumber("glass_frost",0);
                            store.setNumber("glass_sheen",0);
                            store.setFlag("live_glass_transition",false);
                            store.setFlag("dock_spring_lens",true);
                            updateWorkspaceAndMenuSurfaces();
                            toast("Glass surfaces restored to defaults");
                            glassSurfacesMenu(back);
                        }),back);
    }
    private void glassFrostSliderDialog(Runnable back) {
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        TextView value=text("",22,foreground());value.setTypeface(medium);box.addView(value);
        TextView hint=text("Left / Right adjusts frosted tint depth across widgets and this blade live.",18,muted());
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.topMargin=px(4);box.addView(hint,hp);

        LinearLayout card=new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(20),px(18),px(20),px(18));
        card.setBackground(glassPanelDrawable(card,20f,false));
        TextView ct=text("Liquid Glass Surface",22,foreground());ct.setTypeface(medium);card.addView(ct);
        TextView cs=text("Wallpaper colors refract softly underneath while text stays crisp.",17,muted());
        LinearLayout.LayoutParams csp=new LinearLayout.LayoutParams(-1,-2);csp.topMargin=px(4);card.addView(cs,csp);
        TextView pillSample=text("Focused Glass Lens",19,foreground());
        pillSample.setTypeface(medium);
        pillSample.setGravity(Gravity.CENTER);
        pillSample.setBackground(glassControlDrawable(pillSample,true,14f,accent(),false,false));
        LinearLayout.LayoutParams psp=new LinearLayout.LayoutParams(-1,px(48));psp.topMargin=px(14);
        card.addView(pillSample,psp);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=px(16);cp.bottomMargin=px(16);
        box.addView(card,cp);

        SeekBar slider=new SeekBar(this);
        slider.setFocusableInTouchMode(true);
        slider.setMax(100);
        slider.setProgress(glassFrostDepth());
        slider.setKeyProgressIncrement(4);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(accent()));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(accent()));
        box.addView(slider,new LinearLayout.LayoutParams(-1,px(60)));

        Runnable update=()->{
            int f=slider.getProgress();
            overrideFrostPct=f;
            value.setText("Glass frost · "+f+"% ("+glassFrostName(f)+")");
            card.invalidate();
            pillSample.invalidate();
            refreshGlassSurfaces();
        };
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){update.run();}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        update.run();

        showBladePanel("Glass frost",box,"Save",()->{
            int f=slider.getProgress();
            overrideFrostPct=-1;
            if("solid".equals(uiSurfaceStyle())) store.set("ui_surface_style","glass");
            store.setNumber("glass_frost",f);
            refreshGlassSurfaces();updateWorkspaceAndMenuSurfaces();glassSurfacesMenu(back);
        },()->{ overrideFrostPct=-1; refreshGlassSurfaces(); glassSurfacesMenu(back); },slider);
    }
    private void appGlowMenu(String pkg) {
        String cur=store.value("glow_app."+pkg,"default");
        String[] opts={"Default · Follow global Focus glow setting","Electric cyan","Royal blue","Neon violet","Crimson red","Warm amber","Emerald green","Pure white","Off for this app"};
        String[] vals={"default","hue:190","hue:225","hue:275","hue:355","hue:28","hue:145","white","off"};
        int sel=0;
        for(int i=0;i<vals.length;i++) if(vals[i].equals(cur)) { sel=i; break; }
        choice(name(pkg)+" · Glow",opts,sel,idx->{
            store.set("glow_app."+pkg,vals[idx]);render();showAppMenu(pkg);
        },()->showAppMenu(pkg));
    }
    private void focusGlowMenu(Runnable back) {
        menu("Focus glow",Arrays.asList(
                "§BY PAGE SECTION",
                "@home|Home screen glow\n"+glowSummary(false),
                "@grid|All Apps glow\n"+glowSummary(true),
                "§SHARED AMBIENT ROOM",
                "Liquid room aura: "+onOff(store.flag("liquid_ambient_glow",true)),
                "Living weather lighting: "+onOff(store.flag("living_weather_ambient",true)),
                "§SYNC",
                "Copy Home glow settings to All Apps"),
                Arrays.asList(
                        null,
                        ()->focusGlowSectionMenu(false,()->focusGlowMenu(back)),
                        ()->focusGlowSectionMenu(true,()->focusGlowMenu(back)),
                        null,
                        ()->{store.setFlag("liquid_ambient_glow",!store.flag("liquid_ambient_glow",true));updateAmbientInPlace();focusGlowMenu(back);},
                        ()->{store.setFlag("living_weather_ambient",!store.flag("living_weather_ambient",true));updateAmbientInPlace();focusGlowMenu(back);},
                        null,
                        ()->{
                            copyHomeGlowToAllApps();
                            rebuildContentInPlace();
                            toast("All Apps glow synced to match Home");
                            focusGlowMenu(back);
                        }),back);
    }
    private void focusGlowSectionMenu(boolean allApps,Runnable back) {
        int rad=glowRadiusSetting(allApps);
        String mode=store.value(sk(allApps,"glow_color_mode"),"auto");
        int customHue=store.number(sk(allApps,"glow_custom_hue"),190);
        String title=allApps?"All Apps focus glow":"Home focus glow";
        menu(title,Arrays.asList(
                "§GLOW PARAMETERS",
                "Focus glow: "+onOff(ambientGlowEnabled(allApps)),
                "Intensity: "+glowIntensity(allApps)+"%",
                "Radius: "+rad+"px · "+glowRadiusName(rad),
                "§GLOW COLOR",
                "Color mode: "+glowColorModeName(allApps),
                "Custom color: "+glowHueName(customHue)+" ("+customHue+"°)",
                "§RESET",
                allApps?"Restore All Apps glow defaults":"Restore Home glow defaults"),
                Arrays.asList(
                        null,
                        ()->{store.setFlag(sk(allApps,"ambient_glow"),!ambientGlowEnabled(allApps));rebuildContentInPlace();focusGlowSectionMenu(allApps,back);},
                        ()->glowSliderDialog(allApps,true,back),
                        ()->glowSliderDialog(allApps,false,back),
                        null,
                        ()->choice(allApps?"All Apps glow color":"Home glow color",new String[]{
                                "App icon · Automatically matches each app's brand color",
                                "Wallpaper / Theme · Uses your menu accent color",
                                "Pure white · Crisp icy glass halo",
                                "Custom color · Use your chosen preset or hue"},
                                "accent".equals(mode)?1:"white".equals(mode)?2:"custom".equals(mode)?3:0,
                                idx->{
                                    String picked=new String[]{"auto","accent","white","custom"}[idx];
                                    store.set(sk(allApps,"glow_color_mode"),picked);
                                    rebuildContentInPlace();
                                    if("custom".equals(picked)) glowCustomColorMenu(allApps,back);
                                },()->focusGlowSectionMenu(allApps,back)),
                        ()->glowCustomColorMenu(allApps,back),
                        null,
                        ()->{
                            store.setFlag(sk(allApps,"ambient_glow"),false);
                            store.setNumber(sk(allApps,"glow_intensity"),10);
                            store.setNumber(sk(allApps,"glow_radius"),20);
                            store.set(sk(allApps,"glow_color_mode"),"auto");
                            rebuildContentInPlace();
                            toast((allApps?"All Apps":"Home")+" glow defaults restored");
                            focusGlowSectionMenu(allApps,back);
                        }),back);
    }
    private void focusMotionMenu(Runnable back) {
        List<String> labels=new ArrayList<>(); List<Runnable> actions=new ArrayList<>();
        add(labels,actions,"§SELECT PAGE SECTION",null);
        add(labels,actions,"@home|Home focus & border\n"+focusMotionSummary(false),()->focusMotionSectionMenu(false,()->focusMotionMenu(back)));
        add(labels,actions,"@grid|All Apps focus & border\n"+focusMotionSummary(true),()->focusMotionSectionMenu(true,()->focusMotionMenu(back)));
        add(labels,actions,"§SYNC",null);
        add(labels,actions,"Copy Home focus settings to All Apps",()->{
            copyHomeFocusToAllApps();
            rebuildContentInPlace();
            toast("All Apps focus settings synced to match Home");
            focusMotionMenu(back);
        });
        menu("Focus motion & border",labels,actions,back);
    }
    private void motionStyleChoice(boolean allApps, Runnable back) {
        final String title = allApps ? "All Apps motion style" : "Home motion style";
        String curStyle = store.value(sk(allApps, "focus_motion_style"), "liquid");
        if (!menuScrollHistory.containsKey(title)) {
            for (int i = 0; i < MOTION_STYLE_CATALOG.length; i++) {
                if (curStyle.equals(MOTION_STYLE_CATALOG[i][0])) {
                    menuScrollHistory.put(title, new int[]{i, 0});
                    break;
                }
            }
        }
        final Runnable[] self = new Runnable[1];
        self[0] = () -> {
            String active = store.value(sk(allApps, "focus_motion_style"), "liquid");
            List<String> labels = new ArrayList<>();
            List<Runnable> actions = new ArrayList<>();
            List<String> rowIds = new ArrayList<>();
            for (String[] row : MOTION_STYLE_CATALOG) {
                if (row[0].startsWith("§")) {
                    add(labels, actions, row[0], null);
                    rowIds.add(null);
                } else {
                    final String key = row[0];
                    final String display = row[1] + " · " + row[2];
                    rowIds.add(key);
                    add(labels, actions, (key.equals(active) ? "✓ " : "○ ") + display, () -> {
                        store.set(sk(allApps, "focus_motion_style"), key);
                        previewMotionStyleOverride = key;
                        rebuildContentInPlace();
                        startMotionPreviewLoop(allApps, key);
                        self[0].run();
                    });
                }
            }
            motionStyleRowIds = rowIds;
            previewMotionScopeAllApps = allApps;
            menu(title, labels, actions, () -> {
                hideActivePreviewStages();
                if (back != null) back.run();
            });
            startMotionPreviewLoop(allApps, previewMotionStyleOverride != null ? previewMotionStyleOverride : active);
        };
        self[0].run();
    }

    private void focusMotionSectionMenu(boolean allApps,Runnable back) {
        String glass=focusGlassStyle(allApps);
        int zoomIdx=focusZoomMode(allApps);
        String title=allApps?"All Apps focus & border":"Home focus & border";
        menu(title,Arrays.asList(
                "§SPRING & GLIDE",
                "Motion style: "+focusMotionStyleName(allApps),
                "Glide speed: "+focusSpringSpeed(allApps)+"%",
                "Kinetic momentum: "+onOff(store.flag(sk(allApps,"focus_kinetic_momentum"),true)),
                "§BORDER & LENS",
                "Focus border: "+focusBorderFitName(allApps),
                "Glass lens: "+focusGlassStyleName(allApps),
                "Tile zoom: "+focusZoomName(allApps),
                "Inner icon parallax: "+onOff(store.flag(sk(allApps,"focus_parallax"),true)),
                "Sliding app labels: "+onOff(store.flag(sk(allApps,"focus_slide_labels"),true)),
                "§RESET",
                allApps?"Restore All Apps focus defaults":"Restore Home focus defaults"),
                Arrays.asList(
                        null,
                        ()->motionStyleChoice(allApps,()->focusMotionSectionMenu(allApps,back)),
                        ()->focusSpeedSliderDialog(allApps,back),
                        ()->{store.setFlag(sk(allApps,"focus_kinetic_momentum"),!store.flag(sk(allApps,"focus_kinetic_momentum"),true));focusMotionSectionMenu(allApps,back);},
                        null,
                        ()->focusBorderFitChoice(allApps,()->focusMotionSectionMenu(allApps,back)),
                        ()->choice(allApps?"All Apps glass lens":"Home glass lens",new String[]{
                                "Specular glass · Translucent top sheen + luminous rim",
                                "Clean rim · Crisp glowing border only",
                                "Glow only · Pure backlight halo without a border"},
                                "rim".equals(glass)?1:"none".equals(glass)?2:0,
                                idx->{
                                    store.set(sk(allApps,"focus_glass_style"),new String[]{"full","rim","none"}[idx]);
                                    rebuildContentInPlace();
                                    previewFocusBorderOnStage(allApps);
                                },()->{ hideActivePreviewStages(); focusMotionSectionMenu(allApps,back); }),
                        ()->choice(allApps?"All Apps tile zoom":"Home tile zoom",new String[]{
                                "Subtle · 1.06x gentle lift",
                                "Balanced · 1.12x CleanYourTV zoom",
                                "Bold · 1.17x dramatic pop"},
                                zoomIdx,
                                idx->{
                                    store.setNumber(sk(allApps,"focus_zoom_mode"),idx);
                                    rebuildContentInPlace();
                                    previewFocusBorderOnStage(allApps);
                                },()->{ hideActivePreviewStages(); focusMotionSectionMenu(allApps,back); }),
                        ()->{store.setFlag(sk(allApps,"focus_parallax"),!store.flag(sk(allApps,"focus_parallax"),true));focusMotionSectionMenu(allApps,back);},
                        ()->{store.setFlag(sk(allApps,"focus_slide_labels"),!store.flag(sk(allApps,"focus_slide_labels"),true));focusMotionSectionMenu(allApps,back);},
                        null,
                        ()->{
                            store.set(sk(allApps,"focus_motion_style"),"liquid");
                            store.setNumber(sk(allApps,"focus_spring_speed"),100);
                            store.set(sk(allApps,"focus_glass_style"),"full");
                            store.set(sk(allApps,"focus_border_fit"),"spaced");
                            store.setNumber(sk(allApps,"focus_zoom_mode"),1);
                            store.setFlag(sk(allApps,"focus_parallax"),true);
                            store.setFlag(sk(allApps,"focus_kinetic_momentum"),true);
                            store.setFlag(sk(allApps,"focus_slide_labels"),true);
                            rebuildContentInPlace();
                            toast((allApps?"All Apps":"Home")+" focus defaults restored");
                            focusMotionSectionMenu(allApps,back);
                        }),back);
    }
    private void focusSpeedSliderDialog(boolean allApps,Runnable back) {
        if(previewSpringStage!=null) { previewSpringStage.stop(); previewSpringStage=null; }
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        TextView value=text("",22,foreground());value.setTypeface(medium);box.addView(value);
        TextView hint=text("Watch the live glide bounce between icons as you adjust Left / Right.",18,muted());
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.topMargin=px(4);box.addView(hint,hp);

        List<String> favs=favorites();
        final String pkgA=!favs.isEmpty()?favs.get(0):"";
        final String pkgB=favs.size()>1?favs.get(1):pkgA;
        final int colA=resolveGlowColor(pkgA,allApps)!=0?resolveGlowColor(pkgA,allApps):0xFFFF1744;
        final int colB=resolveGlowColor(pkgB,allApps)!=0?resolveGlowColor(pkgB,allApps):0xFF00E5FF;

        FrameLayout outer=new FrameLayout(this);
        outer.setClipChildren(false);outer.setClipToPadding(false);
        outer.setBackground(shapeRadius(0xFF0E131D,0x1FFFFFFF,1,18));
        final int iconSz=px(92);
        final String pShape=iconShapeKey(allApps);
        final boolean pCustom=IconStylingEngine.usesCustomPath(pShape);
        final boolean pFrameless=IconStylingEngine.isFrameless(pShape);
        final int pW=Math.min(px(142),iconTileWidth(iconSz,allApps));
        final int pH=Math.min(px(108),iconTileHeight(iconSz,allApps));
        LinearLayout pair=new LinearLayout(this);
        pair.setOrientation(LinearLayout.HORIZONTAL);
        pair.setGravity(Gravity.CENTER);
        pair.setClipChildren(false);pair.setClipToPadding(false);
        pair.setPadding(px(36),px(46),px(36),px(46));
        final FrameLayout[] slots=new FrameLayout[2];
        String[] pkgs={pkgA,pkgB};
        int[] cols={colA,colB};
        for(int i=0;i<2;i++) {
            FrameLayout slot=new FrameLayout(this);
            if(!pCustom && !pFrameless) {
                slot.setClipToOutline(true);
                slot.setOutlineProvider(new android.view.ViewOutlineProvider() {
                    @Override public void getOutline(View v,android.graphics.Outline o) { applyIconShapeOutline(v,o,allApps); }
                });
            }
            slot.setBackground((pCustom || pFrameless)?new ColorDrawable(Color.TRANSPARENT):glassSurface(true,false,false,cols[i]));
            if(!pkgs[i].isEmpty()) {
                ImageView iv=new ImageView(this);iv.setScaleType(pFrameless?ImageView.ScaleType.FIT_CENTER:ImageView.ScaleType.CENTER_CROP);
                iv.setImageDrawable(styledIconDrawable(pkgs[i],catalog.artwork(pkgs[i],!"landscape".equals(pShape)).drawable,pW,pH,allApps));
                slot.addView(iv,new FrameLayout.LayoutParams(-1,-1));
            }
            LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(pW,pH);
            if(i==1) slp.leftMargin=px(56);
            pair.addView(slot,slp);
            slots[i]=slot;
        }
        final SpringStage stage=new SpringStage(pair,true,allApps);
        previewSpringStage=stage;
        outer.addView(stage.host,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        LinearLayout.LayoutParams op=new LinearLayout.LayoutParams(-1,px(220));op.topMargin=px(16);op.bottomMargin=px(16);
        box.addView(outer,op);

        SeekBar slider=new SeekBar(this);
        slider.setFocusableInTouchMode(true);
        slider.setMax(100);
        slider.setProgress(focusSpringSpeed(allApps)-50);
        slider.setKeyProgressIncrement(5);
        int uiAccent=store.flag("contrast")?accent():colA;
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(uiAccent));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(uiAccent));
        box.addView(slider,new LinearLayout.LayoutParams(-1,px(60)));

        Runnable updateLabel=()->{
            int sp=slider.getProgress()+50;
            stage.overrideSpeedPct=sp;
            String tag=sp<80?"Cinematic":sp<=115?"Balanced":"Snappy";
            value.setText("Glide speed · "+sp+"% ("+tag+")");
        };
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){updateLabel.run();}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        updateLabel.run();

        final int[] ping={0};
        final Runnable[] ticker={null};
        ticker[0]=()->{
            if(destroyed || previewSpringStage!=stage || !stage.host.isAttachedToWindow()) return;
            int idx=ping[0]%2;
            int other=1-idx;
            int dir=idx==1?1:-1;
            String mStyle=focusMotionStyle(allApps);
            boolean useSp=springFocusActive(allApps);
            float z=focusZoomScale(false,allApps);
            android.view.animation.Interpolator it=motionTileInterpolator(mStyle,useSp);
            int dMs=motionTileDurationMs(mStyle,true,useSp);
            slots[idx].animate().cancel();
            if("tilt".equals(mStyle)) { slots[idx].setCameraDistance(cameraDistPx()); slots[idx].setRotationY(dir*5.2f); }
            else if("whip".equals(mStyle)) { slots[idx].setRotation(dir*2.2f); }
            else { slots[idx].setRotation(0f); slots[idx].setRotationY(0f); }
            slots[idx].animate().scaleX(z).scaleY(z).translationY(focusLift(allApps)).rotation(0f).rotationY(0f).setInterpolator(it).setDuration(focusDuration(dMs,allApps)).start();
            slots[other].animate().scaleX(1f).scaleY(1f).translationY(0f).rotation(0f).rotationY(0f).setInterpolator(crispDecel).setDuration(170).start();
            if(useSp)stage.commitTarget(slots[idx],pW,pH,idx==0?colA:colB);else stage.hideImmediate();
            ping[0]++;
            handler.postDelayed(ticker[0],1150);
        };
        outer.postDelayed(ticker[0],180);

        showBladePanel(allApps?"All Apps glide speed":"Home glide speed",box,"Save",()->{
            int sp=slider.getProgress()+50;
            store.setNumber(sk(allApps,"focus_spring_speed"),sp);
            stage.stop(); previewSpringStage=null;
            focusMotionSectionMenu(allApps,back);
        },()->{ stage.stop(); previewSpringStage=null; focusMotionSectionMenu(allApps,back); },slider);
    }
    private void glowCustomColorMenu(boolean allApps,Runnable back) {
        int curHue=store.number(sk(allApps,"glow_custom_hue"),190);
        boolean isCustom="custom".equals(store.value(sk(allApps,"glow_color_mode"),"auto"));
        int[] presetHues={190,225,275,355,28,145,315};
        String[] presetNames={
                "Electric cyan · Cool neon blue",
                "Royal blue · Deep sapphire",
                "Neon violet · Electric purple",
                "Crimson red · Vivid ruby",
                "Warm amber · Golden orange",
                "Emerald green · Vibrant mint",
                "Magenta · Neon rose"};
        List<String> labels=new ArrayList<>(); List<Runnable> actions=new ArrayList<>();
        add(labels,actions,"§CUSTOM HUE SLIDER",null);
        add(labels,actions,"Fine-tune hue: "+curHue+"° ("+glowHueName(curHue)+")",()->glowHueSliderDialog(allApps,back));
        add(labels,actions,"§COLOR PRESETS",null);
        for(int i=0;i<presetHues.length;i++) {
            final int h=presetHues[i];
            boolean checked=isCustom && Math.abs(curHue-h)<=4;
            add(labels,actions,(checked?"✓ ":"○ ")+presetNames[i],()->{
                store.set(sk(allApps,"glow_color_mode"),"custom");
                store.setNumber(sk(allApps,"glow_custom_hue"),h);
                rebuildContentInPlace();
                focusGlowSectionMenu(allApps,back);
            });
        }
        menu(allApps?"All Apps glow color":"Home glow color",labels,actions,()->focusGlowSectionMenu(allApps,back));
    }
    private FrameLayout buildGlowPreviewStage(boolean allApps,View[] outGlow,FrameLayout[] outIcon,int sampleColor) {
        FrameLayout stage=new FrameLayout(this);
        stage.setClipChildren(false);stage.setClipToPadding(false);
        stage.setBackground(shapeRadius(0xFF0E131D,0x1FFFFFFF,1,18));
        String samplePkg=lastFocus!=null&&byPackage.containsKey(lastFocus)?lastFocus:(!favorites().isEmpty()?favorites().get(0):"");
        int iconSize=px(116);
        String gShape=iconShapeKey(allApps);
        boolean gCustom=IconStylingEngine.usesCustomPath(gShape);
        boolean gFrameless=IconStylingEngine.isFrameless(gShape);
        int gW=Math.min(px(184),iconTileWidth(iconSize,allApps));
        int gH=Math.min(px(134),iconTileHeight(iconSize,allApps));
        View glow=new View(this);
        outGlow[0]=glow;
        stage.addView(glow,new FrameLayout.LayoutParams(gW,gH,Gravity.CENTER));
        FrameLayout pic=new FrameLayout(this);
        if(!gCustom && !gFrameless) {
            pic.setClipToOutline(true);
            pic.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v,android.graphics.Outline o) { applyIconShapeOutline(v,o,allApps); }
            });
        }
        pic.setBackground((gCustom || gFrameless)?new ColorDrawable(Color.TRANSPARENT):glassSurface(true,false,true,sampleColor));
        if(!samplePkg.isEmpty()) {
            ImageView iv=new ImageView(this);iv.setScaleType(gFrameless?ImageView.ScaleType.FIT_CENTER:ImageView.ScaleType.CENTER_CROP);
            iv.setImageDrawable(styledIconDrawable(samplePkg,catalog.artwork(samplePkg,!"landscape".equals(gShape)).drawable,gW,gH,allApps));
            pic.addView(iv,new FrameLayout.LayoutParams(-1,-1));
        }
        outIcon[0]=pic;
        stage.addView(pic,new FrameLayout.LayoutParams(gW,gH,Gravity.CENTER));
        return stage;
    }
    private void glowSliderDialog(boolean allApps,boolean isIntensity,Runnable back) {
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        TextView value=text("",22,foreground());value.setTypeface(medium);box.addView(value);
        TextView hint=text("Use Left / Right on D-pad to preview live.",18,muted());
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.topMargin=px(4);box.addView(hint,hp);

        String samplePkg=lastFocus!=null&&byPackage.containsKey(lastFocus)?lastFocus:(!favorites().isEmpty()?favorites().get(0):"");
        final int previewColor=resolveGlowColor(samplePkg,allApps)!=0?resolveGlowColor(samplePkg,allApps):0xFF00E5FF;
        View[] glowHolder={null}; FrameLayout[] iconHolder={null};
        FrameLayout stage=buildGlowPreviewStage(allApps,glowHolder,iconHolder,previewColor);
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,px(250));sp.topMargin=px(16);sp.bottomMargin=px(16);
        box.addView(stage,sp);

        SeekBar slider=new SeekBar(this);
        slider.setFocusableInTouchMode(true);
        if(isIntensity) {
            slider.setMax(100); slider.setProgress(glowIntensity(allApps)); slider.setKeyProgressIncrement(5);
        } else {
            slider.setMax(76); slider.setProgress(glowRadiusSetting(allApps)-20); slider.setKeyProgressIncrement(4);
        }
        int uiAccent=store.flag("contrast")?accent():previewColor;
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(uiAccent));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(uiAccent));
        box.addView(slider,new LinearLayout.LayoutParams(-1,px(60)));

        final int iconSize=px(116);
        Runnable update=()->{
            int curInt=isIntensity?slider.getProgress():glowIntensity(allApps);
            int curRad=isIntensity?glowRadiusSetting(allApps):(slider.getProgress()+20);
            if(isIntensity) value.setText("Intensity · "+curInt+"%");
            else value.setText("Radius · "+curRad+"px ("+glowRadiusName(curRad)+")");
            int spread=px(Math.round(curRad*0.85f));
            FrameLayout.LayoutParams glp=new FrameLayout.LayoutParams(iconSize+spread*2,iconSize+spread*2,Gravity.CENTER);
            glowHolder[0].setLayoutParams(glp);
            glowHolder[0].setBackground(iconGlowDrawable(previewColor,true,iconSize/2f,spread,curInt));
        };
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){update.run();}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        update.run();
        showBladePanel(isIntensity?"Glow intensity":"Glow radius",box,"Save",()->{
            if(isIntensity) store.setNumber(sk(allApps,"glow_intensity"),slider.getProgress());
            else store.setNumber(sk(allApps,"glow_radius"),slider.getProgress()+20);
            rebuildContentInPlace();
            focusGlowSectionMenu(allApps,back);
        },()->focusGlowSectionMenu(allApps,back),slider);
    }
    private void glowHueSliderDialog(boolean allApps,Runnable back) {
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        TextView value=text("",22,foreground());value.setTypeface(medium);box.addView(value);
        TextView hint=text("Sweep across all 360° colors with Left / Right.",18,muted());
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);hp.topMargin=px(4);box.addView(hint,hp);

        int startHue=store.number(sk(allApps,"glow_custom_hue"),190);
        int startCol=Color.HSVToColor(new float[]{startHue,0.88f,1f});
        View[] glowHolder={null}; FrameLayout[] iconHolder={null};
        FrameLayout stage=buildGlowPreviewStage(allApps,glowHolder,iconHolder,startCol);
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,px(250));sp.topMargin=px(16);sp.bottomMargin=px(16);
        box.addView(stage,sp);

        SeekBar slider=new SeekBar(this);
        slider.setFocusableInTouchMode(true);
        slider.setMax(359); slider.setProgress(Math.max(0,Math.min(359,startHue))); slider.setKeyProgressIncrement(6);
        box.addView(slider,new LinearLayout.LayoutParams(-1,px(60)));

        final int iconSize=px(116);
        final int spread=px(Math.round(glowRadiusSetting(allApps)*0.85f));
        glowHolder[0].setLayoutParams(new FrameLayout.LayoutParams(iconSize+spread*2,iconSize+spread*2,Gravity.CENTER));
        Runnable update=()->{
            int hue=slider.getProgress();
            int col=Color.HSVToColor(new float[]{hue,0.88f,1f});
            value.setText(glowHueName(hue)+" · "+hue+"°");
            glowHolder[0].setBackground(iconGlowDrawable(col,true,iconSize/2f,spread,glowIntensity(allApps)));
            iconHolder[0].setBackground(glassSurface(true,false,true,col));
            slider.setProgressTintList(android.content.res.ColorStateList.valueOf(col));
            slider.setThumbTintList(android.content.res.ColorStateList.valueOf(col));
        };
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){update.run();}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        update.run();
        showBladePanel("Custom glow hue",box,"Save",()->{
            store.set(sk(allApps,"glow_color_mode"),"custom");
            store.setNumber(sk(allApps,"glow_custom_hue"),slider.getProgress());
            rebuildContentInPlace();
            focusGlowSectionMenu(allApps,back);
        },()->glowCustomColorMenu(allApps,back),slider);
    }
    private void colorIntensityDialog(){ colorIntensityDialog(this::appearanceMenu); }
    private void colorIntensityDialog(Runnable back){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        TextView value=text("",22,foreground());value.setTypeface(medium);box.addView(value);
        TextView hint=text("Left / Right on D-pad to adjust how strongly wallpaper colors tint menus & focus.",18,muted());
        LinearLayout.LayoutParams hintParams=new LinearLayout.LayoutParams(-1,-2);hintParams.topMargin=px(4);box.addView(hint,hintParams);
        LinearLayout sample=new LinearLayout(this);sample.setOrientation(LinearLayout.VERTICAL);sample.setPadding(px(22),px(20),px(22),px(20));
        TextView title=text("Adaptive UI palette",23,Color.WHITE);title.setTypeface(medium);sample.addView(title);
        String descText=!wallpaperTheme()
                ?"Set Menu theme to Extract from wallpaper to apply this tint live."
                :(wallpaperSeed==0?"No usable wallpaper color. Warm glass is the fallback.":"Controls how strongly wallpaper colors tint menus, buttons & focus.");
        TextView description=text(descText,18,muted());
        LinearLayout.LayoutParams descParams=new LinearLayout.LayoutParams(-1,-2);descParams.topMargin=px(4);sample.addView(description,descParams);
        TextView selected=text("Focused menu row",20,Color.WHITE);selected.setGravity(Gravity.CENTER_VERTICAL);selected.setPadding(px(16),0,px(16),0);
        LinearLayout.LayoutParams itemParams=new LinearLayout.LayoutParams(-1,px(52));itemParams.topMargin=px(16);sample.addView(selected,itemParams);
        LinearLayout.LayoutParams sampleParams=new LinearLayout.LayoutParams(-1,-2);sampleParams.topMargin=px(18);sampleParams.bottomMargin=px(18);box.addView(sample,sampleParams);
        SeekBar slider=new SeekBar(this);slider.setMax(100);slider.setProgress(store.number("color_intensity",45));slider.setKeyProgressIncrement(5);slider.setFocusableInTouchMode(true);
        box.addView(slider,new LinearLayout.LayoutParams(-1,px(64)));
        Runnable update=()->{
            int strength=slider.getProgress(),seed=wallpaperSeed==0?0xFF9A6A52:wallpaperSeed;
            value.setText("Adaptive menu tint · "+strength+"%");
            int accent=store.flag("contrast")?0xFFFFFF00:ThemePalette.accent(seed,strength);
            sample.setBackground(shapeRadius(ThemePalette.tint(seed,0xF7161113,strength),0x22FFFFFF,1,16));
            description.setTextColor(ThemePalette.muted(seed,strength));
            selected.setBackground(shapeRadius(ThemePalette.tint(seed,0x38FFFFFF,strength),accent,2,12));
            slider.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
            slider.setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
        };
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){
                update.run();
                if(user) {
                    overrideColorIntensity=progress;
                    updateWorkspaceAndMenuSurfaces();
                }
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        update.run();
        showBladePanel("Adaptive menu tint",box,"Save",()->{
            overrideColorIntensity=-1;
            store.setNumber("color_intensity",slider.getProgress());refreshWallpaperPalette();updateWorkspaceAndMenuSurfaces();
            if(back!=null) back.run();
        },()->{
            overrideColorIntensity=-1;
            updateWorkspaceAndMenuSurfaces();
            if(back!=null) back.run();
        },slider);
    }
    private void backgroundMenu() { backgroundMenu(this::appearanceMenu); }
    private void backgroundMenu(Runnable back) {
        String bg=store.value("background","app_glow");
        boolean hasPhoto=!store.value("background_image","").isEmpty();
        int savedCount=PhoneDropServer.listSavedFiles(this,store).size();
        int slideMin=store.number("wallpaper_interval_min",0);
        List<String> labels=new ArrayList<>(); List<Runnable> actions=new ArrayList<>();
        add(labels,actions,"§PHONE DROP (WI-FI QR)",null);
        add(labels,actions,"@wifi|Send from phone: Scan QR",()->phoneDropPanel(()->backgroundMenu(back)));
        add(labels,actions,"Phone gallery: "+(savedCount==0?"None saved":savedCount+" saved"),()->{
            if(savedCount==0) phoneDropPanel(()->backgroundMenu(back));
            else wallpaperGalleryMenu(()->backgroundMenu(back));
        });
        add(labels,actions,"Wallpaper slideshow: "+slideshowIntervalLabel(slideMin),()->wallpaperSlideshowMenu(()->backgroundMenu(back)));
        add(labels,actions,"§BUILT-IN STYLES",null);
        add(labels,actions,"App-color glow: "+("app_glow".equals(bg)?"Active":"Follows the selected app"),()->{
            store.set("background","app_glow");
            resetWallpaperSlideshowTimer();
            refreshWallpaperPalette();
            updateBackgroundInPlace();
            backgroundMenu(back);
        });
        if("app_glow".equals(bg)) {
            add(labels,actions,"  Liquid room aura: "+onOff(store.flag("liquid_ambient_glow",true)),()->{
                store.setFlag("liquid_ambient_glow",!store.flag("liquid_ambient_glow",true));
                updateAmbientInPlace();
                backgroundMenu(back);
            });
            add(labels,actions,"  Living weather lighting: "+onOff(store.flag("living_weather_ambient",true)),()->{
                store.setFlag("living_weather_ambient",!store.flag("living_weather_ambient",true));
                updateAmbientInPlace();
                backgroundMenu(back);
            });
        }
        add(labels,actions,"Dynamic sky: "+("sky".equals(bg)?"Active":"Time of day"),()->{
            store.set("background","sky");
            resetWallpaperSlideshowTimer();
            refreshWallpaperPalette();
            updateBackgroundInPlace();
            backgroundMenu(back);
        });
        add(labels,actions,"Gradient: "+("ember".equals(bg)||"midnight".equals(bg)||"ocean".equals(bg)||"forest".equals(bg)?bg.substring(0,1).toUpperCase(Locale.ROOT)+bg.substring(1):"Select"),
                ()->choice("Gradient",new String[]{"Ember · Warm ambient glow","Midnight · Deep indigo","Ocean · Coastal blue","Forest · Pine green"},
                        Arrays.asList("ember","midnight","ocean","forest").indexOf(store.value("background","app_glow")),
                        index->{
                            store.set("background",new String[]{"ember","midnight","ocean","forest"}[index]);
                            resetWallpaperSlideshowTimer();
                            refreshWallpaperPalette();
                            updateBackgroundInPlace();
                        },()->backgroundMenu(back)));
        add(labels,actions,"Solid color: "+("solid_black".equals(bg)?"Black":"solid_slate".equals(bg)?"Slate":"Select"),
                ()->choice("Solid color",new String[]{"Pure black · OLED friendly","Deep slate"},
                        "solid_black".equals(store.value("background",""))?0:"solid_slate".equals(store.value("background",""))?1:-1,
                        index->{
                            store.set("background",index==0?"solid_black":"solid_slate");
                            resetWallpaperSlideshowTimer();
                            refreshWallpaperPalette();
                            updateBackgroundInPlace();
                        },()->backgroundMenu(back)));
        if(hasPhoto) {
            add(labels,actions,"Photo wallpaper: "+("photo".equals(bg)?"Active":"Use photo"),()->{
                store.set("background","photo");
                resetWallpaperSlideshowTimer();
                refreshWallpaperPalette();
                updateBackgroundInPlace();
                backgroundMenu(back);
            });
        }
        add(labels,actions,"Import from TV storage",()->pickImage("background_image"));
        add(labels,actions,"§BACKGROUND TREATMENT",null);
        add(labels,actions,"Treatment style: "+treatmentStyleName(),()->treatmentStyleChoice(()->backgroundMenu(back)));
        add(labels,actions,"Treatment intensity: "+treatmentIntensity()+"%",()->treatmentIntensityDialog(()->backgroundMenu(back)));
        add(labels,actions,"Adaptive menu tint: "+colorIntensity()+"%",()->colorIntensityDialog(()->backgroundMenu(back)));
        add(labels,actions,"Restore default background",()->{
            store.set("background","app_glow");
            store.set("background_treatment","none");
            store.setNumber("dimming",0);
            resetWallpaperSlideshowTimer();
            refreshWallpaperPalette();
            updateBackgroundInPlace();
            backgroundMenu(back);
        });
        menu("Background",labels,actions,back);
    }
    private static String jsonEscape(String s) {
        if(s==null) return "";
        return s.replace("\\","\\\\").replace("\"","\\\"").replace("\n"," ").replace("\r"," ");
    }
    private String buildStudioStateJson() {
        StringBuilder sb=new StringBuilder(4096);
        sb.append('{');
        sb.append("\"activeScene\":\"").append(jsonEscape(store.value("active_scene",""))).append("\",");
        sb.append("\"sceneLabel\":\"").append(jsonEscape(sceneSummary())).append("\",");
        sb.append("\"autoDayNight\":").append(store.flag("scene_auto_day_night",false)).append(',');
        sb.append("\"presets\":").append(BackupPresetManager.presetsSummaryJson(store)).append(',');
        sb.append("\"background\":\"").append(jsonEscape(store.value("background","app_glow"))).append("\",");
        sb.append("\"backgroundTreatment\":\"").append(jsonEscape(backgroundTreatment())).append("\",");
        sb.append("\"treatmentIntensity\":").append(treatmentIntensity()).append(',');
        sb.append("\"theme\":\"").append(jsonEscape(store.value("theme","wallpaper"))).append("\",");
        sb.append("\"uiSurfaceStyle\":\"").append(jsonEscape(uiSurfaceStyle())).append("\",");
        sb.append("\"glassFrost\":").append(glassFrostDepth()).append(',');
        sb.append("\"glassSheen\":").append(glassSheenMode()).append(',');
        sb.append("\"liveGlassTransition\":").append(liveGlassTransition()).append(',');
        sb.append("\"colorIntensity\":").append(colorIntensity()).append(',');
        sb.append("\"recents\":").append(store.flag("recents",true)).append(',');
        sb.append("\"dockSpringLens\":").append(store.flag("dock_spring_lens",true)).append(',');
        sb.append("\"contrast\":").append(store.flag("contrast",false)).append(',');
        sb.append("\"iconStyle\":\"").append(jsonEscape(store.value("icon_style","brand"))).append("\",");
        sb.append("\"iconShape\":\"").append(jsonEscape(store.value("icon_shape","squircle"))).append("\",");
        sb.append("\"iconSize\":").append(store.number("icon_size_pct",100)).append(',');
        sb.append("\"focusBorderFit\":\"").append(jsonEscape(focusBorderFit())).append("\",");
        sb.append("\"focusMotionStyle\":\"").append(jsonEscape(store.value("focus_motion_style","liquid"))).append("\",");
        sb.append("\"focusGlassStyle\":\"").append(jsonEscape(focusGlassStyle(false))).append("\",");
        sb.append("\"focusZoomMode\":").append(focusZoomMode(false)).append(',');
        sb.append("\"focusSpringSpeed\":").append(focusSpringSpeed(false)).append(',');
        sb.append("\"clockStyle\":\"").append(jsonEscape(store.value("clock_style","modern"))).append("\",");
        sb.append("\"soundPack\":\"").append(jsonEscape(sfx!=null?sfx.pack():store.value("ui_sounds_pack","wood"))).append("\",");
        sb.append("\"ambientGlow\":").append(store.flag("ambient_glow",false)).append(',');
        sb.append("\"labels\":").append(store.flag("labels",false)).append(',');
        sb.append("\"showDock\":").append(store.flag("show_dock",true)).append(',');
        sb.append("\"qsLayout\":\"").append(jsonEscape(store.value("qs_layout","control_center"))).append("\",");
        sb.append("\"qsPosition\":\"").append(jsonEscape(store.value("qs_position","right"))).append("\",");
        sb.append("\"qsStyle\":\"").append(jsonEscape(store.value("qs_style","frosted"))).append("\",");
        sb.append("\"qsFrost\":").append(store.number("qs_frost",45)).append(',');
        sb.append("\"qsFloating\":").append(store.flag("qs_floating",true)).append(',');
        sb.append("\"qsLiveBrightness\":").append(store.flag("qs_live_brightness",true)).append(',');
        sb.append("\"qsStatusPills\":").append(store.flag("qs_status_pills",true)).append(',');
        sb.append("\"qsBorderless\":").append(store.flag("qs_borderless",true)).append(',');
        sb.append("\"qsThemeIcons\":").append(store.flag("qs_theme_icons",true)).append(',');
        sb.append("\"qsScrim\":").append(store.flag("qs_scrim",true)).append(',');
        sb.append("\"screensaverStyle\":\"").append(jsonEscape(screensaverStyle())).append("\",");
        sb.append("\"idleClockMinutes\":").append(store.number("idle_clock_minutes",30)).append(',');
        sb.append("\"screensaverClockPos\":\"").append(jsonEscape(screensaverClockPos())).append("\",");
        sb.append("\"screensaverClockSurface\":\"").append(jsonEscape(screensaverClockSurfaceStyle())).append("\",");
        sb.append("\"screensaverPhotoGrade\":\"").append(jsonEscape(screensaverPhotoGrade())).append("\",");
        sb.append("\"screensaverShowWeather\":").append(screensaverShowWeather()).append(',');
        sb.append("\"screensaverDimming\":").append(screensaverDimming()).append(',');
        sb.append("\"keyMapGlobal\":").append(RemoteKeyMapper.isGlobalEnabled(store)).append(',');
        sb.append("\"keyMappings\":").append(RemoteKeyMapper.toJsonArray(store,appNameMap())).append(',');
        sb.append("\"weatherCity\":\"").append(jsonEscape(store.value("weather_custom_city",""))).append("\",");
        sb.append("\"apps\":[");
        List<String> favs=favorites();
        List<String> ordered=new ArrayList<>(favs);
        for(AppCatalog.App app:apps) {
            if(!ordered.contains(app.pkg)) ordered.add(app.pkg);
        }
        for(int i=0;i<ordered.size();i++) {
            String pkg=ordered.get(i);
            boolean pinned=favs.contains(pkg);
            if(i>0) sb.append(',');
            sb.append("{\"pkg\":\"").append(jsonEscape(pkg)).append("\",")
              .append("\"name\":\"").append(jsonEscape(name(pkg))).append("\",")
              .append("\"pinned\":").append(pinned).append('}');
        }
        sb.append("]}");
        return sb.toString();
    }
    private String handleStudioActionOnUi(Map<String,String> params) {
        if(destroyed || store==null) return "{\"ok\":false}";
        String op=params.getOrDefault("op","");
        String msg="Updated on TV";
        if("scene".equals(op)) {
            String sc=params.getOrDefault("scene","");
            if(applyScene(sc,true)) {
                if(sfx!=null) sfx.preview(store.value("ui_sounds_pack","wood"),UiSoundEngine.roleSelect(),-1);
                msg="Applied "+sceneDisplayName(sc);
                toast(msg);
            } else {
                msg="Save a custom look first";
            }
        } else if("save_scene".equals(op)) {
            saveCustomSceneSnapshot();
            msg="Saved your current look!";
            toast(msg);
        } else if("save_preset".equals(op)) {
            String nm=params.getOrDefault("name","").trim();
            BackupPresetManager.Preset saved=BackupPresetManager.savePreset(store,nm);
            msg=saved!=null?("Saved preset: "+saved.name):"Could not save preset";
            toast(msg);
        } else if("apply_preset".equals(op)) {
            String id=params.getOrDefault("id","");
            if(applyScene("preset:"+id,true)) {
                if(sfx!=null) sfx.preview(store.value("ui_sounds_pack","wood"),UiSoundEngine.roleSelect(),-1);
                msg="Applied "+sceneDisplayName("preset:"+id);
                toast(msg);
            } else {
                msg="Preset not found";
            }
        } else if("delete_preset".equals(op)) {
            String id=params.getOrDefault("id","");
            msg=BackupPresetManager.deletePreset(store,id)?"Deleted preset":"Preset not found";
        } else if("copy_home_to_all".equals(op)) {
            copyHomeIconsToAllApps();
            copyHomeFocusToAllApps();
            copyHomeGlowToAllApps();
            IconStylingEngine.clearCache();
            rebuildContentInPlace();
            msg="Synced Home style to All Apps";
            toast(msg);
        } else if("preview_screensaver".equals(op)) {
            closeBlade();
            handler.postDelayed(this::showIdleClock,120);
            msg="Opening screensaver on TV";
        } else if("preview_qs".equals(op)) {
            closeBlade();
            handler.postDelayed(()->QuickSettingsOverlayService.showOrToggle(this),120);
            msg="Toggled Quick Settings on TV";
        } else if("set_key_map".equals(op)) {
            int code=0;
            try { code=Integer.parseInt(params.getOrDefault("code","0")); } catch(Exception ignored) {}
            String action=params.getOrDefault("action","");
            if(code>0 && !RemoteKeyMapper.isProtectedKey(code)) {
                RemoteKeyMapper.setMapping(store,code,action);
                msg=action.isEmpty()?(RemoteKeyMapper.keyDisplayName(code)+" reset"):(RemoteKeyMapper.keyDisplayName(code)+" updated");
            }
        } else if("clear_key_maps".equals(op)) {
            RemoteKeyMapper.clearAllMappings(store);
            msg="Cleared all remote key mappings";
            toast(msg);
        } else if("set".equals(op)) {
            String k=params.getOrDefault("key","");
            String v=params.getOrDefault("val","");
            if(!k.isEmpty()) {
                store.set(k,v);
                if("focus_motion_style".equals(k)) previewMotionStyleOverride=null;
                if("background_treatment".equals(k)) {
                    overrideTreatmentStyle=null; overrideTreatmentIntensity=-1;
                    if(!"none".equals(v) && store.number("dimming",0)==0) store.setNumber("dimming",45);
                }
                if(k.startsWith("icon_")) IconStylingEngine.clearCache();
                if("ui_sounds_pack".equals(k)) {
                    if(UiSoundEngine.PACK_NONE.equals(v)) {
                        store.setFlag("ui_sounds_enabled",false);
                        syncSystemSoundMuting();
                    } else {
                        store.set("ui_sounds_last_pack",v);
                        store.setFlag("ui_sounds_enabled",true);
                        syncSystemSoundMuting();
                        if(sfx!=null) sfx.preview(v,UiSoundEngine.roleSelect(),-1);
                    }
                }
                resetWallpaperSlideshowTimer();
                refreshGlassSurfaces();
                refreshWallpaperPalette();
                updateBackgroundInPlace();
                rebuildContentInPlace();
                updateWorkspaceAndMenuSurfaces();
            }
        } else if("num".equals(op)) {
            String k=params.getOrDefault("key","");
            int v=0;
            try { v=Integer.parseInt(params.getOrDefault("val","0")); } catch(Exception ignored) {}
            if(!k.isEmpty()) {
                store.setNumber(k,v);
                if("idle_clock_minutes".equals(k)) resetIdleTimer();
                if(k.startsWith("icon_")) IconStylingEngine.clearCache();
                refreshGlassSurfaces();
                refreshWallpaperPalette();
                updateBackgroundInPlace();
                rebuildContentInPlace();
                updateWorkspaceAndMenuSurfaces();
            }
        } else if("toggle".equals(op)) {
            String k=params.getOrDefault("key","");
            if(!k.isEmpty()) {
                boolean def="show_home_icons".equals(k)||"show_dock".equals(k)||"recents".equals(k)||"dock_spring_lens".equals(k)
                        ||RemoteKeyMapper.PREF_GLOBAL_ENABLED.equals(k)||"screensaver_show_weather".equals(k)
                        ||"qs_floating".equals(k)||"qs_live_brightness".equals(k)||"qs_status_pills".equals(k)
                        ||"qs_borderless".equals(k)||"qs_theme_icons".equals(k)||"qs_scrim".equals(k);
                boolean next=!store.flag(k,def);
                store.setFlag(k,next);
                if("scene_auto_day_night".equals(k) && next) checkCircadianScene();
                refreshGlassSurfaces();
                refreshWallpaperPalette();
                updateBackgroundInPlace();
                rebuildContentInPlace();
                updateWorkspaceAndMenuSurfaces();
            }
        } else if("city".equals(op)) {
            String city=params.getOrDefault("city","").trim();
            store.set("weather_custom_city",city);
            if(weatherService!=null) weatherService.fetch(store,true,this::updateGlanceWeather);
            rebuildContentInPlace();
            msg=city.isEmpty()?"Weather set to Auto-detect":"Weather city: "+city;
        } else if("pin_app".equals(op)) {
            String pkg=params.getOrDefault("pkg","");
            if(byPackage.containsKey(pkg)) {
                List<String> favs=favorites();
                List<String> removed=store.list("removed_favorites");
                if(favs.contains(pkg)) {
                    if(!removed.contains(pkg)) removed.add(pkg);
                    store.list("removed_favorites",removed);
                    favs.remove(pkg);
                    store.list("favorites",favs);
                    msg="Removed "+name(pkg)+" from Home";
                } else {
                    removed.remove(pkg);
                    store.list("removed_favorites",removed);
                    favs.add(pkg);
                    store.list("favorites",favs);
                    msg="Added "+name(pkg)+" to Home";
                }
                rebuildContentInPlace();
            }
        } else if("move_app".equals(op)) {
            String pkg=params.getOrDefault("pkg","");
            int dir=0;
            try { dir=Integer.parseInt(params.getOrDefault("dir","0")); } catch(Exception ignored) {}
            List<String> list=favorites();
            int from=list.indexOf(pkg), to=from+dir;
            if(from>=0 && to>=0 && to<list.size()) {
                list.remove(from); list.add(to,pkg);
                store.list("favorites",list);
                rebuildContentInPlace();
                msg="Moved "+name(pkg);
            }
        } else if("rename_app".equals(op)) {
            String pkg=params.getOrDefault("pkg","");
            String nm=params.getOrDefault("name","").trim();
            if(byPackage.containsKey(pkg)) {
                store.set("name."+pkg,nm.isEmpty()?byPackage.get(pkg).originalName:nm);
                refreshApps();
                rebuildContentInPlace();
                msg="Renamed to "+name(pkg);
            }
        }
        if(phoneDropPanelListener!=null) phoneDropPanelListener.onPhoneConnected();
        return "{\"ok\":true,\"message\":\""+jsonEscape(msg)+"\",\"state\":"+buildStudioStateJson()+"}";
    }
    private void ensurePhoneDrop() {
        if(phoneDrop!=null && phoneDrop.isRunning())return;
        PhoneDropServer server=new PhoneDropServer(this,store,new PhoneDropServer.Listener(){
            public void onPhoneConnected(){if(phoneDropPanelListener!=null)phoneDropPanelListener.onPhoneConnected();}
            public void onWallpaperReceived(String uri,int count){
                applyPhoneWallpaper(uri);
                if(phoneDropPanelListener!=null)phoneDropPanelListener.onWallpaperReceived(uri,count);
            }
            public void onWallpaperSelected(String uri){
                applyPhoneWallpaper(uri);
                if(phoneDropPanelListener!=null)phoneDropPanelListener.onWallpaperSelected(uri);
            }
            public void onWallpaperDeleted(String uri){
                deleteWallpaperUri(uri);
                if(phoneDropPanelListener!=null)phoneDropPanelListener.onWallpaperDeleted(uri);
            }
            public void onSlideshowChanged(int minutes){
                store.setNumber("wallpaper_interval_min",minutes);resetWallpaperSlideshowTimer();
                if(phoneDropPanelListener!=null)phoneDropPanelListener.onSlideshowChanged(minutes);
            }
            public void onIdentityChanged(){
                if(phoneDropAddressUi!=null)phoneDropAddressUi.run();
            }
            public String onStudioStateRequested(){
                return buildStudioStateJson();
            }
            public String onStudioAction(Map<String,String> params){
                return handleStudioActionOnUi(params);
            }
            public String onBackupExportRequested(){
                return BackupPresetManager.exportBackupJson(store,versionName());
            }
            public String onBackupImportRequested(String json){
                if(destroyed || store==null) return "{\"ok\":false,\"error\":\"TV unavailable\"}";
                int count=BackupPresetManager.importBackupJson(store,json);
                if(count<0) return "{\"ok\":false,\"error\":\"Invalid Luma Home backup file\"}";
                applyFullUiRefresh();
                toast("Restored "+count+" settings from backup");
                return "{\"ok\":true,\"restored\":"+count+",\"message\":\"Restored "+count+" settings on TV\",\"state\":"+buildStudioStateJson()+"}";
            }
        });
        if(server.start())phoneDrop=server;else server.stop();
        if(phoneDropAddressUi!=null)phoneDropAddressUi.run();
    }
    private void applyPhoneWallpaper(String uri){
        if(destroyed)return;
        store.set("background_image",uri);store.set("background","photo");
        resetWallpaperSlideshowTimer();refreshWallpaperPalette();updateBackgroundInPlace();
    }
    private void stopPhoneDrop() {
        if(phoneDrop!=null) {
            phoneDrop.stop();
            phoneDrop=null;
        }
    }
    private void resetWallpaperSlideshowTimer() {
        handler.removeCallbacks(wallpaperSlideshowTick);
        if(destroyed || store==null) return;
        int min=store.number("wallpaper_interval_min",0);
        if(min>0 && "photo".equals(store.value("background","app_glow"))
                && PhoneDropServer.listSavedFiles(this,store).size()>=2) {
            handler.postDelayed(wallpaperSlideshowTick,min*60000L);
        }
    }
    private void advanceWallpaperSlideshow() {
        if(destroyed || store==null) return;
        List<File> files=PhoneDropServer.listSavedFiles(this,store);
        if(files.size()<2 || !"photo".equals(store.value("background","app_glow"))) return;
        String cur=store.value("background_image","");
        int idx=0;
        for(int i=0;i<files.size();i++) {
            if(files.get(i).toURI().toString().equals(cur)) { idx=(i+1)%files.size(); break; }
        }
        store.set("background_image",files.get(idx).toURI().toString());
        refreshWallpaperPalette();
        updateBackgroundInPlace();
        resetWallpaperSlideshowTimer();
    }
    private void wallpaperSlideshowMenu(Runnable back) {
        int cur=store.number("wallpaper_interval_min",0);
        int[] mins={0,5,15,30,60,360};
        String[] opts={
                "Off · Keep your chosen wallpaper fixed",
                "Every 5 minutes · Lively photo rotation",
                "Every 15 minutes · Balanced ambient cycle",
                "Every 30 minutes · Gentle background shift",
                "Every 1 hour · Subtle hourly refresh",
                "Every 6 hours · Morning, afternoon & night"};
        int sel=0;
        for(int i=0;i<mins.length;i++) if(mins[i]==cur) { sel=i; break; }
        choice("Wallpaper slideshow",opts,sel,idx->{
            int picked=mins[idx];
            store.setNumber("wallpaper_interval_min",picked);
            List<File> files=PhoneDropServer.listSavedFiles(this,store);
            if(picked>0 && !files.isEmpty()) {
                store.set("background","photo");
                if(store.value("background_image","").isEmpty()) {
                    store.set("background_image",files.get(0).toURI().toString());
                }
            }
            resetWallpaperSlideshowTimer();
            refreshWallpaperPalette();
            updateBackgroundInPlace();
            if(picked>0 && files.size()<2) toast("Send at least 2 phone wallpapers to start rotating");
        },back);
    }
    private void wallpaperGalleryMenu(Runnable back) {
        List<File> files=PhoneDropServer.listSavedFiles(this,store);
        if(files.isEmpty()) { phoneDropPanel(back); return; }
        String activeBg=store.value("background","app_glow");
        String activeUri="photo".equals(activeBg)?store.value("background_image",""):"";
        List<String> labels=new ArrayList<>(); List<Runnable> actions=new ArrayList<>();
        add(labels,actions,"§SAVED PHONE WALLPAPERS ("+files.size()+")",null);
        for(int i=0;i<files.size();i++) {
            final File f=files.get(i);
            final String uri=f.toURI().toString();
            boolean isAct=uri.equals(activeUri);
            long kb=Math.max(1,f.length()/1024);
            String title="Wallpaper "+(i+1)+" · "+(isAct?"Live on TV ("+kb+" KB)":kb+" KB");
            add(labels,actions,(isAct?"✓ ":"○ ")+title,()->{
                store.set("background_image",uri);
                store.set("background","photo");
                resetWallpaperSlideshowTimer();
                refreshWallpaperPalette();
                updateBackgroundInPlace();
                wallpaperGalleryMenu(back);
            });
        }
        add(labels,actions,"§MANAGE COLLECTION",null);
        add(labels,actions,"@wifi|Add more from phone (QR)",()->phoneDropPanel(()->wallpaperGalleryMenu(back)));
        if(!activeUri.isEmpty()) {
            add(labels,actions,"Delete active wallpaper",()->{
                deleteWallpaperUri(activeUri);
                if(PhoneDropServer.listSavedFiles(this,store).isEmpty()) back.run();
                else wallpaperGalleryMenu(back);
            });
        }
        add(labels,actions,"Clear all phone wallpapers",()->{
            for(File f:PhoneDropServer.listSavedFiles(this,store)) {
                try { f.delete(); } catch(Exception ignored) {}
            }
            store.list("wallpaper_gallery",new ArrayList<>());
            if("photo".equals(store.value("background","app_glow"))) store.set("background","app_glow");
            store.set("background_image","");
            resetWallpaperSlideshowTimer();
            refreshWallpaperPalette();
            updateBackgroundInPlace();
            toast("Cleared saved phone wallpapers");
            back.run();
        });
        menu("Phone gallery",labels,actions,back);
    }
    private void deleteWallpaperUri(String uri) {
        if(uri==null || uri.isEmpty()) return;
        try {
            File f=new File(Uri.parse(uri).getPath());
            String wpDir=PhoneDropServer.wallpapersDir(this).getCanonicalPath()+File.separator;
            if(f.exists() && f.getCanonicalPath().startsWith(wpDir)) f.delete();
        } catch(Exception ignored) {}
        List<File> remaining=PhoneDropServer.listSavedFiles(this,store);
        if(uri.equals(store.value("background_image",""))) {
            if(!remaining.isEmpty()) {
                store.set("background_image",remaining.get(0).toURI().toString());
                store.set("background","photo");
            } else {
                store.set("background_image","");
                if("photo".equals(store.value("background","app_glow"))) store.set("background","app_glow");
            }
        }
        resetWallpaperSlideshowTimer();
        refreshWallpaperPalette();
        updateBackgroundInPlace();
    }
    private void phoneDropPanel(Runnable back) {
        ensurePhoneDrop();
        final boolean[] isPaired = new boolean[]{phoneDrop != null && phoneDrop.isPhoneConnected()};
        final boolean[] detailsExpanded = new boolean[]{false};

        LinearLayout container = createBladeContainer("Customize from Phone", back);
        ScrollView scrollView = scroll();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClipChildren(false);
        box.setClipToPadding(false);
        box.setPadding(px(4), px(2), px(4), px(10));

        // 1. Scannable Apple-style Live Connection Status Pill
        final LinearLayout statusPill = new LinearLayout(this);
        statusPill.setOrientation(LinearLayout.HORIZONTAL);
        statusPill.setGravity(Gravity.CENTER_VERTICAL);
        statusPill.setPadding(px(14), px(10), px(14), px(10));
        statusPill.setBackground(shapeRadius(0x52090D16, 0x26FFFFFF, 1, 22));

        final android.animation.ObjectAnimator[] pulseRef = new android.animation.ObjectAnimator[1];
        final View statusDot = new View(this) {
            @Override
            protected void onDetachedFromWindow() {
                if (pulseRef[0] != null) {
                    pulseRef[0].cancel();
                    pulseRef[0] = null;
                }
                super.onDetachedFromWindow();
            }
        };
        statusDot.setBackground(shapeRadius(accent(), 0, 0, 5));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(px(9), px(9));
        dotLp.rightMargin = px(10);
        statusPill.addView(statusDot, dotLp);

        final TextView statusTitle = text("Ready to pair", 15, 0xFFF8FAFC);
        statusTitle.setTypeface(medium);
        statusPill.addView(statusTitle, new LinearLayout.LayoutParams(0, -2, 1f));

        final TextView statusBadge = text("Same Wi-Fi", 13, 0xA8CBD5E1);
        statusBadge.setTypeface(medium);
        statusPill.addView(statusBadge, new LinearLayout.LayoutParams(-2, -2));
        box.addView(statusPill, new LinearLayout.LayoutParams(-1, -2));

        // 2. Hero Elevated Apple QR Pairing Card
        LinearLayout qrCard = new LinearLayout(this);
        qrCard.setOrientation(LinearLayout.VERTICAL);
        qrCard.setGravity(Gravity.CENTER_HORIZONTAL);
        qrCard.setPadding(px(18), px(20), px(18), px(18));
        qrCard.setBackground(shapeRadius(0x66080C15, 0x28FFFFFF, 1, 22));

        FrameLayout whitePlate = new FrameLayout(this);
        whitePlate.setBackground(shapeRadius(0xFFFFFFFF, 0, 0, 18));
        whitePlate.setPadding(px(11), px(11), px(11), px(11));
        whitePlate.setElevation(px(8));

        final ImageView qrImg = new ImageView(this);
        qrImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        whitePlate.addView(qrImg, new FrameLayout.LayoutParams(px(196), px(196), Gravity.CENTER));
        qrCard.addView(whitePlate, new LinearLayout.LayoutParams(-2, -2));

        final TextView qrHeadline = text("Scan with Phone Camera", 17, 0xFFFFFFFF);
        qrHeadline.setTypeface(medium);
        qrHeadline.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams qhlp = new LinearLayout.LayoutParams(-1, -2);
        qhlp.topMargin = px(14);
        qrCard.addView(qrHeadline, qhlp);

        final TextView qrSub = text("No app or login required", 13.5f, 0xA8CBD5E1);
        qrSub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams qslp = new LinearLayout.LayoutParams(-1, -2);
        qslp.topMargin = px(3);
        qrCard.addView(qrSub, qslp);

        LinearLayout.LayoutParams qrCardLp = new LinearLayout.LayoutParams(-1, -2);
        qrCardLp.topMargin = px(12);
        box.addView(qrCard, qrCardLp);

        // 3. Clean Horizontal 3-Step Visual Progression (Scan › Style › Live)
        LinearLayout stepCard = new LinearLayout(this);
        stepCard.setOrientation(LinearLayout.HORIZONTAL);
        stepCard.setGravity(Gravity.CENTER_VERTICAL);
        stepCard.setPadding(px(10), px(11), px(10), px(11));
        stepCard.setBackground(shapeRadius(0x52090D16, 0x1EFFFFFF, 1, 16));

        final TextView[] stepBadges = new TextView[3];
        final TextView[] stepLabels = new TextView[3];
        String[] stepTitles = {"Scan", "Style", "Live"};
        for (int i = 0; i < 3; i++) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);

            TextView badge = text(String.valueOf(i + 1), 12.5f, 0xFFFFFFFF);
            badge.setTypeface(medium);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(shapeRadius(i == 0 ? ((accent() & 0x00FFFFFF) | 0x44000000) : 0x1AFFFFFF,
                    i == 0 ? ((accent() & 0x00FFFFFF) | 0x99000000) : 0x24FFFFFF, 1, 12));
            stepBadges[i] = badge;
            col.addView(badge, new LinearLayout.LayoutParams(px(24), px(24)));

            TextView lbl = text(stepTitles[i], 12.5f, i == 0 ? 0xF5FFFFFF : 0xA0CBD5E1);
            lbl.setTypeface(medium);
            lbl.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
            llp.topMargin = px(5);
            stepLabels[i] = lbl;
            col.addView(lbl, llp);

            stepCard.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
            if (i < 2) {
                TextView arrow = text("›", 16, 0x48FFFFFF);
                arrow.setTypeface(medium);
                arrow.setGravity(Gravity.CENTER);
                stepCard.addView(arrow, new LinearLayout.LayoutParams(-2, -2));
            }
        }
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(-1, -2);
        scLp.topMargin = px(12);
        box.addView(stepCard, scLp);

        // 4. Dedicated High-Contrast Apple Primary Action Button (Open / Refresh QR)
        final LinearLayout primaryAction = new LinearLayout(this);
        primaryAction.setId(View.generateViewId());
        primaryAction.setOrientation(LinearLayout.HORIZONTAL);
        primaryAction.setGravity(Gravity.CENTER);
        primaryAction.setFocusable(true);
        primaryAction.setFocusableInTouchMode(true);
        primaryAction.setClickable(true);
        primaryAction.setSoundEffectsEnabled(!muteSystem());
        primaryAction.setPadding(px(16), px(12), px(16), px(12));

        final View qrActionIcon = new View(this) {
            private final android.graphics.Paint ip = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override
            protected void onDraw(android.graphics.Canvas c) {
                int w = getWidth(), h = getHeight();
                if (w <= 0 || h <= 0) return;
                boolean foc = primaryAction.isFocused();
                ip.setColor(foc ? 0xFF0A0E17 : 0xF5FFFFFF);
                ip.setStyle(android.graphics.Paint.Style.STROKE);
                float sw = Math.max(1.8f, w * 0.11f);
                ip.setStrokeWidth(sw);
                ip.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                ip.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                float m = sw;
                float q = w * 0.34f;
                c.drawRoundRect(new android.graphics.RectF(m, m, m + q, m + q), sw * 0.6f, sw * 0.6f, ip);
                c.drawRoundRect(new android.graphics.RectF(w - m - q, m, w - m, m + q), sw * 0.6f, sw * 0.6f, ip);
                c.drawRoundRect(new android.graphics.RectF(m, h - m - q, m + q, h - m), sw * 0.6f, sw * 0.6f, ip);
                ip.setStyle(android.graphics.Paint.Style.FILL);
                float dot = sw * 1.15f;
                c.drawCircle(w - m - q * 0.72f, h - m - q * 0.72f, dot, ip);
                c.drawCircle(w - m - dot, h - m - dot, dot, ip);
                c.drawCircle(w - m - q * 0.72f, h - m - dot, dot * 0.85f, ip);
            }
        };
        LinearLayout.LayoutParams qaiLp = new LinearLayout.LayoutParams(px(18), px(18));
        qaiLp.rightMargin = px(10);
        primaryAction.addView(qrActionIcon, qaiLp);

        final TextView primaryActionLabel = text("Refresh QR Studio", 16, 0xFF0A0E17);
        primaryActionLabel.setTypeface(medium);
        primaryAction.addView(primaryActionLabel, new LinearLayout.LayoutParams(-2, -2));

        final Runnable stylePrimaryBtn = () -> {
            boolean foc = primaryAction.isFocused();
            if (foc) {
                primaryAction.setBackground(shapeRadius(0xFFFFFFFF, (accent() & 0x00FFFFFF) | 0xCC000000, 2, 16));
                primaryActionLabel.setTextColor(0xFF0A0E17);
            } else {
                primaryAction.setBackground(shapeRadius((accent() & 0x00FFFFFF) | 0x36000000, (accent() & 0x00FFFFFF) | 0x80000000, 1, 16));
                primaryActionLabel.setTextColor(0xFFF8FAFC);
            }
            qrActionIcon.invalidate();
        };
        primaryAction.setOnFocusChangeListener((v, has) -> {
            stylePrimaryBtn.run();
            primaryAction.animate().scaleX(has && !instantFocus() ? 1.02f : 1f).scaleY(has && !instantFocus() ? 1.02f : 1f).setDuration(focusDuration(130)).start();
        });
        stylePrimaryBtn.run();

        LinearLayout.LayoutParams paLp = new LinearLayout.LayoutParams(-1, px(48));
        paLp.topMargin = px(14);
        box.addView(primaryAction, paLp);

        // 5. Grouped Apple Settings Card: Progressive Disclosure + Compact Phone Gallery Row
        LinearLayout groupCard = new LinearLayout(this);
        groupCard.setOrientation(LinearLayout.VERTICAL);
        groupCard.setClipChildren(false);
        groupCard.setClipToPadding(false);
        groupCard.setBackground(shapeRadius(0x56090D16, 0x20FFFFFF, 1, 18));

        // 5A. Progressive Disclosure Row (hides raw URL behind clean Apple accordion)
        final LinearLayout detailsRow = new LinearLayout(this);
        detailsRow.setId(View.generateViewId());
        detailsRow.setOrientation(LinearLayout.HORIZONTAL);
        detailsRow.setGravity(Gravity.CENTER_VERTICAL);
        detailsRow.setFocusable(true);
        detailsRow.setFocusableInTouchMode(true);
        detailsRow.setClickable(true);
        detailsRow.setSoundEffectsEnabled(!muteSystem());
        detailsRow.setPadding(px(14), px(12), px(14), px(12));

        TextView detailsTitle = text("Connection Details", 15, 0xF2F8FAFC);
        detailsTitle.setTypeface(medium);
        detailsRow.addView(detailsTitle, new LinearLayout.LayoutParams(0, -2, 1f));

        final TextView detailsToggle = text("Show ⌄", 13.5f, accent());
        detailsToggle.setTypeface(medium);
        detailsRow.addView(detailsToggle, new LinearLayout.LayoutParams(-2, -2));

        detailsRow.setOnFocusChangeListener((v, has) -> {
            detailsRow.setBackground(has ? shapeRadius(0x28FFFFFF, (accent() & 0x00FFFFFF) | 0x99000000, 1, 14) : null);
            detailsTitle.setTextColor(has ? 0xFFFFFFFF : 0xF2F8FAFC);
        });
        groupCard.addView(detailsRow, new LinearLayout.LayoutParams(-1, -2));

        // Collapsible drawer revealed ONLY when user opens Connection Details
        final LinearLayout detailsDrawer = new LinearLayout(this);
        detailsDrawer.setOrientation(LinearLayout.VERTICAL);
        detailsDrawer.setPadding(px(14), px(4), px(14), px(12));
        detailsDrawer.setVisibility(View.GONE);

        final TextView hostRow = text("Local studio · Connecting…", 13.5f, 0xD8E2E8F0);
        hostRow.setTypeface(medium);
        detailsDrawer.addView(hostRow, new LinearLayout.LayoutParams(-1, -2));

        final TextView mdnsRow = text("Bonjour · luma-tv.local", 13, accent());
        mdnsRow.setTypeface(medium);
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(-1, -2);
        mrLp.topMargin = px(3);
        detailsDrawer.addView(mdnsRow, mrLp);

        final TextView securityNote = text("Auto-reconnect · Multi-TV smart link", 12, 0x8CCBD5E1);
        LinearLayout.LayoutParams snLp = new LinearLayout.LayoutParams(-1, -2);
        snLp.topMargin = px(3);
        detailsDrawer.addView(securityNote, snLp);

        final TextView manualUrlView = text("", 11.5f, 0xA894A3B8);
        manualUrlView.setTypeface(android.graphics.Typeface.MONOSPACE);
        manualUrlView.setPadding(px(10), px(7), px(10), px(7));
        manualUrlView.setBackground(shapeRadius(0x36000000, 0x1AFFFFFF, 1, 10));
        LinearLayout.LayoutParams muLp = new LinearLayout.LayoutParams(-1, -2);
        muLp.topMargin = px(8);
        detailsDrawer.addView(manualUrlView, muLp);
        groupCard.addView(detailsDrawer, new LinearLayout.LayoutParams(-1, -2));

        detailsRow.setOnClickListener(v -> {
            detailsExpanded[0] = !detailsExpanded[0];
            detailsDrawer.setVisibility(detailsExpanded[0] ? View.VISIBLE : View.GONE);
            detailsToggle.setText(detailsExpanded[0] ? "Hide ⌃" : "Show ⌄");
            if (sfx != null) sfx.playDetent(0.76f, detailsExpanded[0] ? 78 : 30);
        });

        View cardDiv = new View(this);
        cardDiv.setBackgroundColor(0x18FFFFFF);
        LinearLayout.LayoutParams cdLp = new LinearLayout.LayoutParams(-1, Math.max(1, px(1)));
        cdLp.leftMargin = px(14);
        cdLp.rightMargin = px(14);
        groupCard.addView(cardDiv, cdLp);

        // 5B. Compact Phone Gallery Row (with tiny rounded live thumbnail)
        final LinearLayout galleryRow = new LinearLayout(this);
        galleryRow.setId(View.generateViewId());
        galleryRow.setOrientation(LinearLayout.HORIZONTAL);
        galleryRow.setGravity(Gravity.CENTER_VERTICAL);
        galleryRow.setFocusable(true);
        galleryRow.setFocusableInTouchMode(true);
        galleryRow.setClickable(true);
        galleryRow.setSoundEffectsEnabled(!muteSystem());
        galleryRow.setPadding(px(14), px(10), px(14), px(10));

        final ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setClipToOutline(true);
        thumb.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(6)); }
        });
        thumb.setBackground(shapeRadius(0xFF141C2B, 0x26FFFFFF, 1, 6));
        String curImg = store.value("background_image", "");
        if (!curImg.isEmpty()) images.show(thumb, curImg, px(96), px(54));
        LinearLayout.LayoutParams thLp = new LinearLayout.LayoutParams(px(44), px(26));
        thLp.rightMargin = px(11);
        galleryRow.addView(thumb, thLp);

        LinearLayout galCol = new LinearLayout(this);
        galCol.setOrientation(LinearLayout.VERTICAL);
        TextView galTitle = text("Phone Gallery", 15, 0xF2F8FAFC);
        galTitle.setTypeface(medium);
        galCol.addView(galTitle, new LinearLayout.LayoutParams(-1, -2));

        int existingCount = PhoneDropServer.listSavedFiles(this, store).size();
        final TextView galSub = text(existingCount == 0 ? "No photos saved yet"
                : (existingCount == 1 ? "1 wallpaper saved" : existingCount + " wallpapers saved"), 12.5f, 0x94CBD5E1);
        LinearLayout.LayoutParams gsLp = new LinearLayout.LayoutParams(-1, -2);
        gsLp.topMargin = px(1);
        galCol.addView(galSub, gsLp);
        galleryRow.addView(galCol, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView galChev = text("›", 18, 0x66FFFFFF);
        galChev.setTypeface(medium);
        galleryRow.addView(galChev, new LinearLayout.LayoutParams(-2, -2));

        galleryRow.setOnFocusChangeListener((v, has) -> {
            galleryRow.setBackground(has ? shapeRadius(0x28FFFFFF, (accent() & 0x00FFFFFF) | 0x99000000, 1, 14) : null);
            galTitle.setTextColor(has ? 0xFFFFFFFF : 0xF2F8FAFC);
            galChev.setTextColor(has ? 0xF2FFFFFF : 0x66FFFFFF);
        });
        galleryRow.setOnClickListener(v -> {
            if (sfx != null) sfx.playSelectAtPan(0.76f);
            int saved = PhoneDropServer.listSavedFiles(MainActivity.this, store).size();
            if (saved > 0) {
                wallpaperGalleryMenu(() -> phoneDropPanel(back));
            } else {
                toast("Scan the QR code to send wallpapers from your phone");
            }
        });
        groupCard.addView(galleryRow, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout.LayoutParams gcLp = new LinearLayout.LayoutParams(-1, -2);
        gcLp.topMargin = px(12);
        box.addView(groupCard, gcLp);

        scrollView.addView(box, new ScrollView.LayoutParams(-1, -2));
        container.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Clean Apple-style Footer Done Button
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setClipChildren(false);
        footer.setClipToPadding(false);
        footer.setPadding(px(4), px(12), px(4), px(4));
        Button doneBtn = button("Done", this::closeBlade);
        LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams(0, px(46), 1f);
        doneLp.setMargins(px(4), px(2), px(4), px(2));
        footer.addView(doneBtn, doneLp);
        container.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        // Deterministic D-pad navigation
        primaryAction.setNextFocusDownId(detailsRow.getId());
        detailsRow.setNextFocusUpId(primaryAction.getId());
        detailsRow.setNextFocusDownId(galleryRow.getId());
        galleryRow.setNextFocusUpId(detailsRow.getId());
        galleryRow.setNextFocusDownId(doneBtn.getId());
        doneBtn.setNextFocusUpId(galleryRow.getId());

        final Runnable updateStepVisuals = () -> {
            int acc = accent();
            if (isPaired[0]) {
                statusPill.setBackground(shapeRadius(0x40064E3B, 0x6634D399, 1, 22));
                statusDot.setBackground(shapeRadius(0xFF34D399, 0, 0, 5));
                if (pulseRef[0] != null) { pulseRef[0].cancel(); pulseRef[0] = null; }
                statusDot.setAlpha(1f);
                statusTitle.setTextColor(0xFFD1FAE5);
                statusTitle.setText("Phone connected");
                statusBadge.setText("Live");
                statusBadge.setTextColor(0xFF6EE7B7);
                stepBadges[0].setText("✓");
                stepBadges[0].setBackground(shapeRadius(0x4410B981, 0x9934D399, 1, 12));
                stepLabels[0].setTextColor(0xFFA7F3D0);
                stepBadges[1].setBackground(shapeRadius((acc & 0x00FFFFFF) | 0x48000000, (acc & 0x00FFFFFF) | 0xAA000000, 1, 12));
                stepLabels[1].setTextColor(0xFFFFFFFF);
                stepBadges[2].setBackground(shapeRadius((acc & 0x00FFFFFF) | 0x48000000, (acc & 0x00FFFFFF) | 0xAA000000, 1, 12));
                stepLabels[2].setTextColor(0xFFFFFFFF);
            } else {
                String url = phoneDrop == null ? "" : phoneDrop.getUrl();
                if (url.isEmpty()) {
                    statusPill.setBackground(shapeRadius(0x483B1F06, 0x66FBBF24, 1, 22));
                    statusDot.setBackground(shapeRadius(0xFFFBBF24, 0, 0, 5));
                    if (pulseRef[0] != null) { pulseRef[0].cancel(); pulseRef[0] = null; }
                    statusDot.setAlpha(1f);
                    statusTitle.setTextColor(0xFFFDE68A);
                    statusTitle.setText("No Wi-Fi detected");
                    statusBadge.setText("Offline");
                    statusBadge.setTextColor(0xFFFCD34D);
                } else {
                    statusPill.setBackground(shapeRadius(0x52090D16, 0x26FFFFFF, 1, 22));
                    statusDot.setBackground(shapeRadius(acc, 0, 0, 5));
                    statusTitle.setTextColor(0xFFF8FAFC);
                    statusTitle.setText("Ready to pair");
                    statusBadge.setText("Same Wi-Fi");
                    statusBadge.setTextColor(0xA8CBD5E1);
                    if (pulseRef[0] == null) {
                        android.animation.ObjectAnimator pulse = android.animation.ObjectAnimator.ofFloat(statusDot, "alpha", 1f, 0.32f, 1f);
                        pulse.setDuration(1800);
                        pulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                        pulse.start();
                        pulseRef[0] = pulse;
                    }
                }
            }
        };

        PhoneDropServer.Listener panelListener = new PhoneDropServer.Listener() {
            @Override public void onPhoneConnected() {
                if (destroyed || phoneDrop == null) return;
                isPaired[0] = true;
                updateStepVisuals.run();
                qrHeadline.setText("Studio Connected");
                qrSub.setText("Changes sync to your TV in real time");
            }
            @Override public void onWallpaperReceived(String fileUri, int sessionCount) {
                if (destroyed) return;
                isPaired[0] = true;
                updateStepVisuals.run();
                qrHeadline.setText("Applied Live on TV");
                int total = PhoneDropServer.listSavedFiles(MainActivity.this, store).size();
                qrSub.setText(sessionCount == 1 ? "1 photo received" : sessionCount + " photos received");
                images.show(thumb, fileUri, px(96), px(54));
                galSub.setText(total == 1 ? "1 wallpaper saved" : total + " wallpapers saved");
                stepBadges[2].setText("✓");
                stepBadges[2].setBackground(shapeRadius(0x4410B981, 0x9934D399, 1, 12));
                stepLabels[2].setTextColor(0xFFA7F3D0);
            }
            @Override public void onWallpaperSelected(String fileUri) {
                if (destroyed) return;
                images.show(thumb, fileUri, px(96), px(54));
                qrHeadline.setText("Wallpaper Switched");
                qrSub.setText("Updated live from your phone");
            }
            @Override public void onWallpaperDeleted(String fileUri) {
                if (destroyed) return;
                int total = PhoneDropServer.listSavedFiles(MainActivity.this, store).size();
                galSub.setText(total == 0 ? "No photos saved yet" : (total == 1 ? "1 wallpaper saved" : total + " wallpapers saved"));
            }
            @Override public void onSlideshowChanged(int minutes) {
                if (destroyed) return;
                qrSub.setText(minutes <= 0 ? "Slideshow off" : "Slideshow · Every " + slideshowIntervalLabel(minutes));
            }
        };

        Runnable refreshQrUi = () -> {
            String url = phoneDrop == null ? "" : phoneDrop.getUrl();
            String dispAddr = phoneDrop == null ? "" : phoneDrop.getDisplayAddress();
            String mdnsAddr = phoneDrop == null ? "" : phoneDrop.getMdnsDisplayAddress();
            if (url.isEmpty()) {
                qrImg.setImageDrawable(null);
                qrHeadline.setText("Connect TV to Wi-Fi");
                qrSub.setText("Your phone and TV share a local connection");
                primaryActionLabel.setText("Retry Wi-Fi Connection");
                hostRow.setText("Local studio · Waiting for network");
                mdnsRow.setVisibility(View.GONE);
                manualUrlView.setText("No active local network address");
            } else {
                qrImg.setImageBitmap(QrCode.encodeBitmap(url, px(196), 2, 0xFF0B101A, 0xFFFFFFFF));
                if (isPaired[0]) {
                    qrHeadline.setText("Studio Connected");
                    qrSub.setText("Changes sync to your TV in real time");
                } else {
                    qrHeadline.setText("Scan with Phone Camera");
                    qrSub.setText("No app or login required");
                }
                primaryActionLabel.setText("Refresh QR Studio");
                hostRow.setText("Local studio · " + dispAddr);
                mdnsRow.setVisibility(mdnsAddr.isEmpty() ? View.GONE : View.VISIBLE);
                mdnsRow.setText("Bonjour · " + mdnsAddr);
                manualUrlView.setText(url);
            }
            updateStepVisuals.run();
        };

        primaryAction.setOnClickListener(v -> {
            if (sfx != null) sfx.playSelectAtPan(0.76f);
            ensurePhoneDrop();
            if (phoneDrop != null) phoneDrop.refreshAddress();
            refreshQrUi.run();
            toast(phoneDrop != null && !phoneDrop.getUrl().isEmpty()
                    ? "QR Studio refreshed on local Wi-Fi"
                    : "Waiting for Wi-Fi connection");
        });

        presentBladeView("Customize from Phone", container, back, primaryAction, true);
        phoneDropPanelListener = panelListener;
        phoneDropAddressUi = refreshQrUi;
        refreshQrUi.run();
    }
    private void treatmentStyleChoice(Runnable back) {
        final String title="Treatment style";
        String curKey=backgroundTreatment();
        if(!menuScrollHistory.containsKey(title)) {
            for(int i=0;i<TREATMENT_STYLE_CATALOG.length;i++) {
                if(curKey.equals(TREATMENT_STYLE_CATALOG[i][0])) {
                    menuScrollHistory.put(title,new int[]{i,0});
                    break;
                }
            }
        }
        final Runnable[] self=new Runnable[1];
        self[0]=()->{
            String active=backgroundTreatment();
            List<String> labels=new ArrayList<>();
            List<Runnable> actions=new ArrayList<>();
            List<String> rowIds=new ArrayList<>();
            for(String[] row:TREATMENT_STYLE_CATALOG) {
                if(row[0].startsWith("§")) {
                    add(labels,actions,row[0],null);
                    rowIds.add(null);
                } else {
                    final String key=row[0];
                    final String display=row[1]+" · "+row[2];
                    rowIds.add(key);
                    add(labels,actions,(key.equals(active)?"✓ ":"○ ")+display,()->{
                        overrideTreatmentStyle=null;
                        overrideTreatmentIntensity=-1;
                        store.set("background_treatment",key);
                        if(!"none".equals(key) && store.number("dimming",0)==0) store.setNumber("dimming",45);
                        updateBackgroundInPlace();
                        self[0].run();
                    });
                }
            }
            treatmentStyleRowIds=rowIds;
            menu(title,labels,actions,()->{
                treatmentStyleRowIds=null;
                overrideTreatmentStyle=null;
                overrideTreatmentIntensity=-1;
                syncTreatmentLayers();
                if(back!=null) back.run();
            });
        };
        self[0].run();
    }
    private void treatmentIntensityDialog(Runnable back) {
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        final int initial=treatmentIntensity();
        TextView value=text("Intensity · "+initial+"%",22,foreground()); value.setTypeface(medium);
        box.addView(value);
        String subDesc=treatmentStyleName()+" · "+treatmentStyleDesc(backgroundTreatment());
        TextView sub=text(subDesc,18,muted());
        LinearLayout.LayoutParams subParams=new LinearLayout.LayoutParams(-1,-2); subParams.topMargin=px(6); subParams.bottomMargin=px(20);
        box.addView(sub,subParams);
        SeekBar slider=new SeekBar(this); slider.setMax(100); slider.setProgress(initial);
        slider.setKeyProgressIncrement(5); slider.setFocusableInTouchMode(true);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(accent()));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(accent()));
        box.addView(slider,new LinearLayout.LayoutParams(-1,px(64)));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){
                value.setText("Intensity · "+progress+"%");
                if(user) {
                    overrideTreatmentIntensity=progress;
                    syncTreatmentLayers();
                }
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        showBladePanel("Treatment intensity",box,"Save",()->{
            overrideTreatmentIntensity=-1;
            store.setNumber("dimming",slider.getProgress());
            render();
            back.run();
        },()->{
            overrideTreatmentIntensity=-1;
            syncTreatmentLayers();
            back.run();
        },slider);
    }
    private void dimmingDialog() { treatmentIntensityDialog(this::backgroundMenu); }
    private void dimmingDialog(Runnable back) { treatmentIntensityDialog(back); }
    private Typeface clockTypeface() {
        String style=store.value("clock_style","modern");
        if("editorial".equals(style)) return Typeface.SERIF;
        if("condensed".equals(style)) return Typeface.create("sans-serif-condensed",Typeface.BOLD);
        if("mono".equals(style)) return Typeface.MONOSPACE;
        if("thin".equals(style)) return Typeface.create("sans-serif-light",Typeface.NORMAL);
        return medium!=null?medium:Typeface.create("sans-serif-medium",Typeface.NORMAL);
    }
    private String clockStyleName() {
        String s=store.value("clock_style","modern");
        return "editorial".equals(s)?"Editorial Serif":
                "condensed".equals(s)?"Cinema Condensed":
                "mono".equals(s)?"Retro Monospace":
                "thin".equals(s)?"Ultra Light":"Modern Clean";
    }
    private View buildGlanceWidget() {
        LinearLayout pill=new LinearLayout(this);
        pill.setSoundEffectsEnabled(!muteSystem());
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setId(View.generateViewId());
        pill.setFocusable(true);pill.setClickable(true);pill.setFocusableInTouchMode(true);
        pill.setPadding(px(18),px(10),px(22),px(10));
        pill.setBackground(glassControlDrawable(pill,false,-1f,accent(),true,false));

        WeatherService.WeatherInfo info=latestWeather!=null?latestWeather:WeatherService.getCached(store);
        latestWeather=info;

        glanceIconView=new TextView(this);
        glanceIconView.setText(info!=null?info.emoji:"🌤️");
        glanceIconView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(24));
        glanceIconView.setPadding(0,0,px(10),0);
        pill.addView(glanceIconView);

        glanceTempView=text(info!=null?info.tempDisplay():"--°",22,0xF2FFFFFF);
        glanceTempView.setTypeface(medium);
        pill.addView(glanceTempView);

        glanceCondView=text(info!=null?("  ·  "+info.conditionText):"  ·  Weather",17,muted());
        pill.addView(glanceCondView);

        glanceCityView=text(info!=null&&!info.city.isEmpty()?("  ·  "+info.city):"",17,accent());
        glanceCityView.setTypeface(medium);
        pill.addView(glanceCityView);

        pill.setOnFocusChangeListener((v,has)->{
            pill.setBackground(glassControlDrawable(pill,has,-1f,accent(),true,false));
            glanceTempView.setTextColor(has?accent():0xF2FFFFFF);
            pill.animate().scaleX(has&&!instantFocus()?1.05f:1f).scaleY(has&&!instantFocus()?1.05f:1f).translationZ(has?px(12):0).setDuration(focusDuration(130)).start();
            if(has && sfx!=null) sfx.playFocus(v,screenWidth,1);
        });

        pill.setOnClickListener(v->{
            if(sfx!=null) sfx.playSelect(v,screenWidth);
            glanceDetailsBlade();
        });
        pill.setOnKeyListener((v,code,ev)->{
            if(ev.getAction()==KeyEvent.ACTION_DOWN) {
                if(code==KeyEvent.KEYCODE_DPAD_DOWN) {
                    if(!topPillViews.isEmpty()) topPillViews.get(0).requestFocus();
                    else if(focusedFavorite!=null) focusedFavorite.requestFocus();
                    else if(!appViews.isEmpty()) appViews.get(0).requestFocus();
                    else if(!dockViews.isEmpty()) dockViews.get(0).requestFocus();
                    return true;
                }
                if(code==KeyEvent.KEYCODE_DPAD_CENTER||code==KeyEvent.KEYCODE_ENTER) {
                    glanceDetailsBlade();
                    return true;
                }
            }
            return false;
        });

        return pill;
    }
    private void updateGlanceWeather(WeatherService.WeatherInfo info) {
        if(info==null) return;
        latestWeather=info;
        if(store!=null) {
            String badge=(info.emoji!=null && !info.emoji.isEmpty()?(info.emoji+" "):"")
                    +info.tempDisplay()+" · "+info.conditionText
                    +(!info.city.isEmpty()?(" · "+info.city):"");
            store.set("weather_cached_badge",badge);
        }
        if(glanceIconView!=null) glanceIconView.setText(info.emoji);
        if(glanceTempView!=null) glanceTempView.setText(info.tempDisplay());
        if(glanceCondView!=null) glanceCondView.setText("  ·  "+info.conditionText);
        if(glanceCityView!=null) glanceCityView.setText(!info.city.isEmpty()?("  ·  "+info.city):"");
    }
    private void glanceDetailsBlade() {
        WeatherService.WeatherInfo info=latestWeather!=null?latestWeather:WeatherService.getCached(store);
        List<String> labels=new ArrayList<>();
        List<Runnable> actions=new ArrayList<>();

        String loc=info!=null&&!info.city.isEmpty()?info.city:"Auto-detected location";
        String curWeather=info!=null?(info.emoji+" "+info.tempDisplay()+" · "+info.conditionText):"Loading weather...";
        String range=info!=null?(info.rangeDisplay()+" · Wind "+Math.round(info.windSpeed)+" km/h"):"Connecting to Open-Meteo";

        add(labels,actions,"§LIVE WEATHER",null);
        add(labels,actions," LIVE WEATHER",null);
        add(labels,actions,"@display|"+loc+" · "+curWeather+"\n"+range,()->weatherLocationDialog(this::glanceDetailsBlade));

        if(info!=null && info.forecast!=null && !info.forecast.isEmpty()) {
            add(labels,actions," 5-DAY FORECAST",null);
            for(WeatherService.ForecastDay d:info.forecast) {
                add(labels,actions,d.dayName+" · "+d.emoji+" "+d.conditionText+": "+Math.round(d.maxTemp)+"° / "+Math.round(d.minTemp)+"°",null);
            }
        }

        add(labels,actions,"§CONTROLS & STYLES",null);
        String unit="f".equalsIgnoreCase(store.value("temp_unit","c"))?"Fahrenheit (°F)":"Celsius (°C)";
        add(labels,actions,"Temperature unit: "+unit,()->{
            boolean isC=!"f".equalsIgnoreCase(store.value("temp_unit","c"));
            store.set("temp_unit",isC?"f":"c");
            if(weatherService!=null) weatherService.fetch(store,true,this::updateGlanceWeather);
            render();
            glanceDetailsBlade();
        });
        add(labels,actions,"Clock style: "+clockStyleName(),()->clockStyleChoice(this::glanceDetailsBlade));
        add(labels,actions,"Location: "+(store.value("weather_custom_city","").isEmpty()?"Auto (IP detection)":store.value("weather_custom_city","")),()->weatherLocationDialog(this::glanceDetailsBlade));
        add(labels,actions,"Refresh weather now",()->{
            toast("Refreshing weather...");
            if(weatherService!=null) {
                weatherService.fetch(store,true,i->{
                    updateGlanceWeather(i);
                    glanceDetailsBlade();
                });
            }
        });

        menu("Quick Glance",labels,actions,this::closeBlade);
    }
    private void clockStyleChoice(Runnable back) {
        String[] keys={"modern","editorial","condensed","mono","thin"};
        String[] titles={
                "Modern Clean · Contemporary geometric (Outfit)",
                "Editorial Serif · Luxury magazine typography",
                "Cinema Condensed · Tall cinematic architectural",
                "Retro Monospace · Digital timepiece terminal aesthetic",
                "Ultra Light · Airy Scandinavian minimalism"
        };
        int current=0;
        String curKey=store.value("clock_style","modern");
        for(int i=0;i<keys.length;i++) if(keys[i].equals(curKey)) { current=i; break; }
        choice("Clock style",titles,current,idx->{
            store.set("clock_style",keys[idx]);
            rebuildContentInPlace();
        },back);
    }
    private void weatherLocationDialog(Runnable back) {
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        TextView sub=text("Enter a city name (e.g. London, Tokyo, Nairobi) or leave empty for auto-detect:",18,muted());
        LinearLayout.LayoutParams subParams=new LinearLayout.LayoutParams(-1,-2); subParams.bottomMargin=px(16);
        box.addView(sub,subParams);
        EditText edit=new EditText(this);
        edit.setText(store.value("weather_custom_city",""));
        edit.setHint("e.g. London, New York, Tokyo");
        edit.setSingleLine(true);
        edit.setTextColor(foreground()); edit.setHintTextColor(muted());
        edit.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(22));
        edit.setPadding(px(18),px(14),px(18),px(14));
        edit.setBackground(shapeRadius(themed(0x1AFFFFFF,0xBB182435),accent(),2,12));
        box.addView(edit,new LinearLayout.LayoutParams(-1,px(60)));
        showBladePanel("Weather Location",box,"Save",()->{
            String val=edit.getText().toString().trim();
            store.set("weather_custom_city",val);
            if(weatherService!=null) weatherService.fetch(store,true,this::updateGlanceWeather);
            render();
            back.run();
        },back,edit);
    }
    private void recommendationMenu() {
        String access=Build.VERSION.SDK_INT<23||checkSelfPermission(TV_LISTINGS_PERMISSION)==PackageManager.PERMISSION_GRANTED
                ?"TV listings: Allowed":"TV listings: Request access";
        menu("Recommendations",Arrays.asList(
                "§DISPLAY",
                "All recommendations: "+onOff(store.flag("recommendations_master")),
                "Card size: "+recommendationSizeName(recommendationSize()),
                "§SOURCES & ACCESS",
                "Manage per-app feeds",
                access,
                "Refresh shared content",
                "How recommendations work"),
                Arrays.asList(
                        null,
                        ()->{
                            boolean enable=!store.flag("recommendations_master");
                            if (enable && Build.VERSION.SDK_INT >= 23 && checkSelfPermission(TV_LISTINGS_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
                                requestPermissions(new String[]{TV_LISTINGS_PERMISSION}, TV_LISTINGS);
                            }
                            store.setFlag("recommendations_master",enable);render();recommendationMenu();
                        },
                        this::recommendationSizeDialog,
                        null,
                        ()->chooseApp("App recommendations",false,this::toggleAppRecommendations,this::recommendationMenu),
                        this::requestListings,
                        ()->{recommendationRenderSerial=-1;recommendations.clear();updateHeader();updateRecommendationRows();toast("Shared content will be checked again");recommendationMenu();},
                        ()->info("Recommendations are optional","Each enabled app keeps its own recommendation row on Home while shared content is available. Moving focus to another app does not hide that row.\n\nThe master switch pauses all rows and the featured banner while remembering your choices. Enable individual apps from their hold-OK menu. Some apps or TVs do not share this data. No subscription details are collected.",this::recommendationMenu)),this::lumaSettingsMenu);
    }
    private void recommendationSizeDialog() {
        final int[] selected={recommendationSize()};
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        TextView value=text("",22,foreground());value.setTypeface(medium);box.addView(value);
        FrameLayout preview=new FrameLayout(this);
        LinearLayout.LayoutParams previewParams=new LinearLayout.LayoutParams(-1,px(280));previewParams.topMargin=px(12);
        box.addView(preview,previewParams);
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);
        FrameLayout picture=new FrameLayout(this);picture.setBackground(shapeRadius(Color.BLACK,0x33FFFFFF,1,14));picture.setClipToOutline(true);
        TextView placeholder=text("Preview artwork",19,muted());placeholder.setGravity(Gravity.CENTER);
        picture.addView(placeholder,new FrameLayout.LayoutParams(-1,-1));
        final int[] sampleDimensions={16,9};final Runnable[] refresh={null};
        ImageView image=new ImageView(this) {
            @Override public void setImageBitmap(android.graphics.Bitmap bitmap) {
                super.setImageBitmap(bitmap);
                if(bitmap!=null){sampleDimensions[0]=bitmap.getWidth();sampleDimensions[1]=bitmap.getHeight();if(refresh[0]!=null)refresh[0].run();}
            }
        };image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        picture.addView(image,new FrameLayout.LayoutParams(-1,-1));card.addView(picture);
        String sampleTitle="Example recommendation";
        for(AppCatalog.App app:apps) {
            RecommendationRepository.Feed feed=recommendations.cached(app.pkg);
            if(feed!=null && feed.featured()!=null) {
                RecommendationRepository.Item item=feed.featured();sampleTitle=item.title;
                placeholder.setVisibility(View.GONE);images.show(image,item.artwork,px(380),px(220));break;
            }
        }
        TextView title=text(sampleTitle,19,foreground());title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setGravity(Gravity.CENTER_VERTICAL);title.setPadding(px(4),0,px(4),0);card.addView(title);
        preview.addView(card,new FrameLayout.LayoutParams(px(256),px(192),Gravity.CENTER));
        SeekBar slider=new SeekBar(this);slider.setFocusableInTouchMode(true);slider.setMax(3);slider.setKeyProgressIncrement(1);slider.setProgress(selected[0]);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(accent()));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(accent()));
        Runnable update=()->{
            int size=selected[0],height=recommendationWidth(size)*9/16;
            int width=artworkWidth(sampleDimensions[0],sampleDimensions[1],px(height),px(380));
            value.setText(recommendationSizeName(size)+" · "+height+"px tall");
            slider.setContentDescription("Recommendation size: "+recommendationSizeName(size));
            card.setLayoutParams(new FrameLayout.LayoutParams(width,px(height+recommendationTitleHeight(size)),Gravity.CENTER));
            picture.setLayoutParams(new LinearLayout.LayoutParams(-1,px(height)));
            title.setLayoutParams(new LinearLayout.LayoutParams(-1,px(recommendationTitleHeight(size))));
            title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(Math.min(23,recommendationTextSize(size))));
        };
        refresh[0]=update;
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){selected[0]=progress;update.run();}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        box.addView(slider,new LinearLayout.LayoutParams(-1,px(60)));
        box.addView(text("Left / Right to preview. Save applies to all rows.",18,muted()));
        update.run();
        showBladePanel("Card size",box,"Save",()->{
            store.setNumber("recommendation_size",selected[0]);render();recommendationMenu();
        },this::recommendationMenu,slider);
    }
    private void bannerMenu() {
        String source=store.value("featured_source","");
        String status=!store.flag("featured")?"Status: Clock (banner off)":
                source.isEmpty()?"Status: Clock (choose a source)":
                !store.flag("recommendations_master")?"Status: Clock (recommendations paused)":
                !store.recommendations(source)?"Status: Clock (source feed off)":
                recommendations.cached(source)==null?"Status: Checking shared content":
                "Status: "+recommendations.cached(source).status;
        menu("Featured banner",Arrays.asList(
                "§HERO DISPLAY",
                "Featured banner: "+onOff(store.flag("featured")),
                "Source: "+(source.isEmpty()?"None":name(source)),
                "Source feed: "+(source.isEmpty()?"Select app":onOff(store.recommendations(source))),
                "Expanded height: "+(store.number("hero_height",0)==0?"Automatic":store.number("hero_height",0)+"%"),
                "§PLAYBACK & MOTION",
                "Title rotation: "+onOff(store.flag("hero_rotate")),
                "Video previews: "+onOff(store.flag("hero_video",true)),
                "Preview sound: "+onOff(store.flag("hero_sound")),
                "§FALLBACK",
                status,
                "Reset to clock"),
                Arrays.asList(
                        null,
                        ()->{store.setFlag("featured",!store.flag("featured"));render();bannerMenu();},
                        ()->chooseApp("Choose banner source",false,pkg->{store.set("featured_source",pkg);render();bannerMenu();},this::bannerMenu),
                        ()->{if(source.isEmpty())chooseApp("Choose banner source",false,pkg->{store.set("featured_source",pkg);render();bannerMenu();},this::bannerMenu);else toggleAppRecommendations(source);},
                        ()->{int height=store.number("hero_height",0);store.setNumber("hero_height",height==0?60:height==60?75:height==75?85:0);render();bannerMenu();},
                        null,
                        ()->{store.setFlag("hero_rotate",!store.flag("hero_rotate"));render();bannerMenu();},
                        ()->{store.setFlag("hero_video",!store.flag("hero_video",true));render();bannerMenu();},
                        ()->{store.setFlag("hero_sound",!store.flag("hero_sound"));render();bannerMenu();},
                        null,
                        ()->info("Clock fallback","The clock appears when no source is selected, recommendations are disabled, the app shares no accessible content, or the artwork cannot load. Your source choice is kept when you turn the banner off.",this::bannerMenu),
                        ()->{store.setFlag("featured",false);store.set("featured_source","");render();bannerMenu();}),this::lumaSettingsMenu);
        if (!source.isEmpty() && recommendations.cached(source)==null) recommendations.load(source,feed->{ /* Cache availability without changing the user's choices. */ });
    }
    private void inputMenu() {
        TvInputManager manager=(TvInputManager)getSystemService(TV_INPUT_SERVICE);
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        if(manager!=null)for(TvInputInfo input:manager.getTvInputList()) {
            if(input.getType()!=TvInputInfo.TYPE_HDMI||input.getParentId()!=null)continue;
            String key="input."+input.getId();
            add(labels,actions,inputName(input)+": "+onOff(store.flag(key,!input.isHidden(this))),()->{
                store.setFlag(key,!store.flag(key,!input.isHidden(this)));render();inputMenu();
            });
        }
        if(labels.isEmpty()){info("HDMI inputs","This device does not expose built-in HDMI inputs. The app and settings dock remain available.",this::lumaSettingsMenu);return;}
        menu("HDMI inputs",labels,actions,this::lumaSettingsMenu);
    }
    private ResolveInfo defaultHome(){
        return getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),PackageManager.MATCH_DEFAULT_ONLY);
    }
    private boolean isDefaultHome(){ResolveInfo home=defaultHome();return home!=null&&getPackageName().equals(home.activityInfo.packageName);}
    private boolean holdsHomeRole(){
        if(Build.VERSION.SDK_INT<29)return false;
        RoleManager roles=getSystemService(RoleManager.class);
        return roles!=null&&roles.isRoleAvailable(RoleManager.ROLE_HOME)&&roles.isRoleHeld(RoleManager.ROLE_HOME);
    }
    private String defaultHomeName(){
        ResolveInfo home=defaultHome();
        if(home==null||"android".equals(home.activityInfo.packageName))return "Not selected";
        return getPackageManager().getApplicationLabel(home.activityInfo.applicationInfo).toString();
    }
    private void defaultLauncherMenu(){
        boolean selected=isDefaultHome();
        menu("Default launcher",Arrays.asList(
                "§HOME ROLE",
                "Current default: "+(selected?"Luma Home":defaultHomeName()),
                "Set Luma Home as default",
                "Switch to another launcher",
                "§RECOVERY",
                "Open another installed home",
                "Recovery guidance"),
                Arrays.asList(
                        null,
                        ()->info("Default home",selected?"Home currently resolves to Luma Home.":"Luma Home is running as a preview. Your existing default launcher has been retained.",this::defaultLauncherMenu),
                        ()->{choosingLuma=true;if(isDefaultHome())finishLauncherSetup();else requestDefaultHome();},
                        ()->{choosingLuma=false;launcherManager(false);},
                        null,
                        this::otherHome,
                        ()->info("Recovery","Device settings remain available in Luma Settings.\n\nYou can open another enabled launcher here at any time. Restoring an app previously disabled through ADB requires the approved computer-side undo commands. Luma Home cannot silently re-enable protected system apps.",this::defaultLauncherMenu)),this::lumaSettingsMenu);
    }
    private void showAccessibilityDisclosureBlade(Runnable back) {
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(px(4),px(4),px(4),px(4));

        TextView badge=text("PROMINENT DISCLOSURE",12,accent());
        badge.setTypeface(medium);
        badge.setLetterSpacing(0.09f);
        badge.setPadding(px(4),0,px(4),px(10));
        box.addView(badge);

        LinearLayout purposeCard=new LinearLayout(this);
        purposeCard.setOrientation(LinearLayout.VERTICAL);
        purposeCard.setPadding(px(14),px(14),px(14),px(14));
        purposeCard.setBackground(shapeRadius(themed(0x18FFFFFF,0x221C2B3E),0x28FFFFFF,1,14));

        TextView purposeHeading=text("AccessibilityService API Usage",18,0xFFFFFFFF);
        purposeHeading.setTypeface(medium);
        purposeCard.addView(purposeHeading);

        TextView purposeBody=text(
                "Luma Home requires the Android AccessibilityService API to detect and filter hardware TV remote shortcut keys (such as Settings or Menu buttons).\n\n"
                +"When enabled, this allows Luma Home to display the Quick Settings overlay, TV input switcher, and volume HUD over other running applications without altering system firmware.",
                14,0xDEFFFFFF);
        purposeBody.setLineSpacing(px(3),1f);
        LinearLayout.LayoutParams pbp=new LinearLayout.LayoutParams(-1,-2);
        pbp.topMargin=px(8);
        purposeCard.addView(purposeBody,pbp);
        box.addView(purposeCard);

        LinearLayout privacyCard=new LinearLayout(this);
        privacyCard.setOrientation(LinearLayout.VERTICAL);
        privacyCard.setPadding(px(14),px(14),px(14),px(14));
        privacyCard.setBackground(shapeRadius(themed(0x1810B981,0x180E382B),0x3334D399,1,14));
        LinearLayout.LayoutParams pcp=new LinearLayout.LayoutParams(-1,-2);
        pcp.topMargin=px(12);
        box.addView(privacyCard,pcp);

        TextView privacyHeading=text("Privacy & Data Safety Commitment",17,0xFFA7F3D0);
        privacyHeading.setTypeface(medium);
        privacyCard.addView(privacyHeading);

        TextView privacyBody=text(
                "• Luma Home does NOT collect, store, or transmit any personal or sensitive user data.\n"
                +"• No keystrokes, passwords, or typed text are logged or monitored.\n"
                +"• Only designated remote shortcut keys (Settings/Menu) are filtered to trigger the overlay.\n"
                +"• 100% ad-free with zero user tracking or data sharing.",
                13,0xFFD1FAE5);
        privacyBody.setLineSpacing(px(3),1f);
        LinearLayout.LayoutParams prp=new LinearLayout.LayoutParams(-1,-2);
        prp.topMargin=px(6);
        privacyCard.addView(privacyBody,prp);

        boolean isEnabled=QuickSettingsOverlayService.isAccessibilityServiceEnabled(this);
        LinearLayout statusRow=new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setPadding(px(12),px(10),px(12),px(10));
        statusRow.setBackground(shapeRadius(isEnabled?0x2210B981:0x22F59E0B,isEnabled?0x4434D399:0x44FBBF24,1,12));
        LinearLayout.LayoutParams srp=new LinearLayout.LayoutParams(-1,-2);
        srp.topMargin=px(12);

        View dot=new View(this);
        dot.setBackground(shapeRadius(isEnabled?0xFF34D399:0xFFFBBF24,0,0,5));
        LinearLayout.LayoutParams dp=new LinearLayout.LayoutParams(px(10),px(10));
        dp.rightMargin=px(10);
        statusRow.addView(dot,dp);

        TextView statusTxt=text(isEnabled?"Status: Accessibility Service Active":"Status: Not enabled in TV Settings",14,isEnabled?0xFFA7F3D0:0xFFFDE68A);
        statusTxt.setTypeface(medium);
        statusRow.addView(statusTxt,new LinearLayout.LayoutParams(-1,-2));
        box.addView(statusRow,srp);

        String positiveLabel=isEnabled?"Done":"Agree & Enable";
        showBladePanel("Accessibility Disclosure",box,positiveLabel,()->{
            store.setFlag("accessibility_disclosure_seen",true);
            if(!isEnabled){
                QuickSettingsOverlayService.openAccessibilitySettings(this);
                toast("Enable 'Quick Settings' in TV Accessibility settings");
            }
            if(back!=null)back.run();
        },()->{
            store.setFlag("accessibility_disclosure_seen",true);
            if(back!=null)back.run();
        },null);
    }
    private void finishLauncherSetup(){
        menu("Use Luma Home",Arrays.asList("Disable other launchers","Done"),
                Arrays.asList(()->launcherManager(true),this::defaultLauncherMenu),this::defaultLauncherMenu);
    }
    private void launcherManager(boolean disable){
        disablingLaunchers=disable;
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        java.util.HashSet<String> seen=new java.util.HashSet<>();
        Intent home=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for(ResolveInfo candidate:getPackageManager().queryIntentActivities(home,PackageManager.MATCH_DISABLED_COMPONENTS)){
            String pkg=candidate.activityInfo.packageName;
            if(pkg.equals(getPackageName())||pkg.equals("android")||pkg.equals("com.android.tv.settings")||pkg.contains("setupwizard")||pkg.contains("setupwraith")||candidate.activityInfo.name.contains("Recovery")||!seen.add(pkg))continue;
            boolean enabled=candidate.activityInfo.applicationInfo.enabled;
            String label=getPackageManager().getApplicationLabel(candidate.activityInfo.applicationInfo).toString();
            if(disable&&!enabled)continue;
            add(labels,actions,(disable?"Disable ":!enabled?"Enable ":"")+label,()->{
                if(!disable&&enabled){choosingLuma=false;chooseDefaultLauncher();return;}
                try{
                    startActivityForResult(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+pkg)),MANAGE_LAUNCHER);
                    toast("Choose "+(disable?"Disable":"Enable")+" in the TV app settings, if available.");
                }catch(Exception error){toast("This TV does not allow changing that launcher.");}
            });
        }
        if(labels.isEmpty()){
            if(disable)toast("No other enabled launchers.");else toast("No other launchers found.");
            defaultLauncherMenu();return;
        }
        menu(disable?"Disable other launchers":"Switch launcher",labels,actions,this::defaultLauncherMenu);
    }
    private void requestDefaultHome(){
        if(Build.VERSION.SDK_INT>=29){
            RoleManager roles=getSystemService(RoleManager.class);
            if(roles!=null&&roles.isRoleAvailable(RoleManager.ROLE_HOME)&&!roles.isRoleHeld(RoleManager.ROLE_HOME)){
                try{startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME),DEFAULT_HOME);return;}
                catch(Exception ignored){}
            }
        }
        chooseDefaultLauncher();
    }
    private void chooseDefaultLauncher(){
        for(String action:new String[]{Settings.ACTION_HOME_SETTINGS,Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS}){
            Intent intent=new Intent(action);
            if(intent.resolveActivity(getPackageManager())!=null){
                try{startActivityForResult(intent,DEFAULT_HOME);return;}catch(Exception ignored){}
            }
        }
        ResolveInfo home=defaultHome();
        String pkg=home==null||"android".equals(home.activityInfo.packageName)?getPackageName():home.activityInfo.packageName;
        Intent details=new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+pkg));
        try{
            startActivityForResult(details,DEFAULT_HOME);
            toast("If available, clear the current Home defaults, then press Home to choose a launcher.");
        }catch(Exception error){info("Default launcher unavailable","This TV does not expose a supported default-home selector. You can still open Luma Home or another launcher manually. No app has been disabled or default changed.",this::defaultLauncherMenu);}
    }
    private void setupMenu() { defaultLauncherMenu(); }
    private void otherHome() {
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(ResolveInfo info:getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),0)) {
            if(info.activityInfo.packageName.equals(getPackageName())||info.activityInfo.packageName.equals("com.android.tv.settings"))continue;
            Intent intent=new Intent(Intent.ACTION_MAIN).setClassName(info.activityInfo.packageName,info.activityInfo.name);
            add(labels,actions,getPackageManager().getApplicationLabel(info.activityInfo.applicationInfo).toString(),()->startSafely(intent));
        }
        if(labels.isEmpty())info("Other home screens","No other enabled home screen is available. Use the saved computer-side recovery commands if you previously disabled one.",this::defaultLauncherMenu);
        else menu("Open another home",labels,actions,this::defaultLauncherMenu);
    }
    private void supportDeveloperMenu() {
        BillingManager bm=BillingManager.get(this,store);
        List<String> labels=new ArrayList<>();
        List<Runnable> actions=new ArrayList<>();
        boolean isSupporter=bm.isSupporter();
        int tipCount=bm.getTipsCount();

        if (isSupporter) {
            add(labels,actions,"\u00A7SUPPORTER STATUS",null);
            add(labels,actions,"@heart|Active Supporter: "+tipCount+" tip"+(tipCount>1?"s":""),()->{
                info("Thank You!","Your support directly funds independent, ad-free development of Luma Home. Thank you for making this launcher possible!",this::supportDeveloperMenu);
            });
        }

        add(labels,actions,"\u00A7SUPPORT TIERS ($1 AND UP)",null);
        for(BillingManager.Tier tier:BillingManager.TIERS) {
            String price=bm.getFormattedPrice(tier.id);
            add(labels,actions,"@heart|"+tier.title+": "+price,()->{
                bm.launchPurchase(this,tier.id,new BillingManager.BillingCallback() {
                    @Override public void onSuccess(String productId) {
                        toast("Thank you so much for your support!");
                        supportDeveloperMenu();
                    }
                    @Override public void onError(String message) {
                        info("Support Developer",message,MainActivity.this::supportDeveloperMenu);
                    }
                    @Override public void onCanceled() {}
                });
            });
        }

        add(labels,actions,"\u00A7M-PESA & MOBILE PAYMENT",null);
        add(labels,actions,"@wifi|Pay with M-Pesa: Scan QR",()->tipQrPanel(this::supportDeveloperMenu));
        add(labels,actions,"\u00A7ABOUT SUPPORT",null);
        add(labels,actions,"@info|About Developer Support: Details",()->{
            info("Developer Support","Luma Home is 100% ad-free, tracks no user data, and contains no paywalls. Tipping is completely voluntary and directly supports continuous improvements, TV optimizations, and new features.",this::supportDeveloperMenu);
        });

        menu("Support Developer",labels,actions,this::settingsMenu);
    }
    private void tipQrPanel(Runnable back) {
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(px(16),px(16),px(16),px(16));

        TextView intro=text("Point your phone camera at the QR code below to pay securely with M-Pesa or card on your mobile device.",18,0xEAFFFFFF);
        intro.setLineSpacing(px(4),1f);
        box.addView(intro,new LinearLayout.LayoutParams(-1,-2));

        FrameLayout qrStage=new FrameLayout(this);
        qrStage.setBackground(glassPanelDrawable(qrStage,20f,false));
        qrStage.setPadding(px(16),px(16),px(16),px(16));
        FrameLayout whiteCard=new FrameLayout(this);
        whiteCard.setBackground(shapeRadius(0xFFFFFFFF,0,0,16));
        whiteCard.setPadding(px(10),px(10),px(10),px(10));
        ImageView qrImg=new ImageView(this);
        qrImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        String tipUrl=store.value("tip_qr_url","https://payments.zadhron.com/pay/pl_4a5c5234");
        if("https://buymeacoffee.com/lumahome".equals(tipUrl)) {
            tipUrl="https://payments.zadhron.com/pay/pl_4a5c5234";
            store.set("tip_qr_url",tipUrl);
        }
        qrImg.setImageBitmap(QrCode.encodeBitmap(tipUrl,px(240),3,0xFF0B101A,0xFFFFFFFF));
        whiteCard.addView(qrImg,new FrameLayout.LayoutParams(px(240),px(240),Gravity.CENTER));
        qrStage.addView(whiteCard,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        LinearLayout.LayoutParams qp=new LinearLayout.LayoutParams(-1,-2);
        qp.topMargin=px(16); qp.bottomMargin=px(14);
        box.addView(qrStage,qp);

        TextView urlPill=text(tipUrl,13,accent());
        urlPill.setTypeface(medium);
        urlPill.setPadding(px(12),px(8),px(12),px(8));
        urlPill.setBackground(shapeRadius(0x16FFFFFF,0x24FFFFFF,1,10));
        urlPill.setGravity(Gravity.CENTER);
        box.addView(urlPill,new LinearLayout.LayoutParams(-1,-2));

        showBladePanel("Pay with M-Pesa",box,"Done",back,back,null);
    }
    private void aboutMenu() {
        menu("About Luma Home",Arrays.asList("Version: "+versionName(),"Your privacy","Open-source license"),Arrays.asList(
                ()->info("Luma Home","A personal Android TV home screen. Home apps, visual choices, recommendation switches and banner source are stored locally on this TV.",this::aboutMenu),
                ()->info("Local preferences","Luma Home has no analytics or account sign-in. Optional recent history records only apps launched here and can be cleared. Imported images are copied locally. Shared artwork is fetched only for enabled content; streaming apps retain their own accounts and subscriptions.",this::aboutMenu),
                ()->{try(java.io.InputStream stream=getAssets().open("LICENSE")){java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();byte[] b=new byte[2048];int n;while((n=stream.read(b))!=-1)bytes.write(b,0,n);info("MIT license",bytes.toString("UTF-8"),this::aboutMenu);}catch(Exception e){toast("License could not be opened");}}),this::lumaSettingsMenu);
    }
    private void pickImage(String target) {
        Intent pick=new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        List<ResolveInfo> handlers=getPackageManager().queryIntentActivities(pick,0);
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(ResolveInfo handler:handlers) {
            if(handler.activityInfo.packageName.contains("frameworkpackagestubs"))continue;
            add(labels,actions,handler.loadLabel(getPackageManager()).toString(),()->{
                imageTarget=target;
                Intent explicit=new Intent(pick).setClassName(handler.activityInfo.packageName,handler.activityInfo.name);
                try{startActivityForResult(explicit,PICK_IMAGE);}catch(Exception e){toast("The file picker could not be opened");}
            });
        }
        if(actions.isEmpty()){info("Choose a photo","This TV has no working image picker. You can use the built-in backgrounds, or install a TV file picker through your normal approved process. No storage permission is required by Luma Home.",this::backgroundMenu);return;}
        if(actions.size()==1)actions.get(0).run();else menu("Choose image picker",labels,actions,this::backgroundMenu);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==MANAGE_LAUNCHER){launcherManager(disablingLaunchers);return;}
        if(request==DEFAULT_HOME){
            if(choosingLuma&&(isDefaultHome()||holdsHomeRole()))finishLauncherSetup();
            else defaultLauncherMenu();
            return;
        }
        if(request!=PICK_IMAGE||result!=RESULT_OK||data==null||data.getData()==null)return;
        final String target=imageTarget;
        if(target.isEmpty())return;
        toast("Importing image…");
        int[] wallpaperSize=targetWallpaperSize();
        images.importImage(data.getData(),target.replaceAll("[^A-Za-z0-9._-]","_"),target.equals("background_image")?wallpaperSize[0]:640,
                target.equals("background_image")?wallpaperSize[1]:360,(path,error)->{
                    if(error!=null){info("Image import",error,this::backgroundMenu);return;}
                    String previous=store.value(target,"");
                    store.set(target,path);if(target.equals("background_image"))store.set("background","photo");
                    if(!previous.isEmpty()) {
                        try{
                            File old=new File(Uri.parse(previous).getPath());
                            String wpDir=PhoneDropServer.wallpapersDir(this).getCanonicalPath()+File.separator;
                            if(old.getCanonicalPath().startsWith(getFilesDir().getCanonicalPath()+File.separator)
                                    && !old.getCanonicalPath().startsWith(wpDir)) old.delete();
                        }catch(Exception ignored){}
                    }
                    imageTarget="";render();toast("Image saved on this TV");
                });
    }
    private void requestListings() {
        if(Build.VERSION.SDK_INT>=23&&checkSelfPermission(TV_LISTINGS_PERMISSION)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{TV_LISTINGS_PERMISSION},TV_LISTINGS);
        else info("TV listings","Access is allowed. Apps still need to publish content that this TV makes available to Luma Home.",this::recommendationMenu);
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==TV_LISTINGS){recommendations.clear();render();recommendationMenu();}
    }
    private void chooseApp(String title,boolean excludeFavorites,AppChosen chosen,Runnable back) {
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(AppCatalog.App app:apps) {
            if(excludeFavorites&&favorites().contains(app.pkg))continue;
            add(labels,actions,name(app.pkg),()->chosen.pick(app.pkg));
        }
        if(labels.isEmpty()){info(title,"Every available app is already on Home.",back);return;}
        menu(title,labels,actions,back);
    }
    private interface AppChosen {void pick(String pkg);}
    private interface Choice {void pick(int index);}
    private void choice(String title,String[] labels,int selected,Choice action,Runnable back) {
        final int[] currentSelected=new int[]{selected};
        if(!menuScrollHistory.containsKey(title) && selected>=0 && selected<labels.length) {
            menuScrollHistory.put(title,new int[]{selected,0});
        }
        final Runnable[] self=new Runnable[1];
        self[0]=()->{
            List<String> names=new ArrayList<>();
            List<Runnable> actions=new ArrayList<>();
            for(int i=0;i<labels.length;i++){
                final int index=i;
                add(names,actions,(index==currentSelected[0]?"✓ ":"○ ")+labels[index],()->{
                    if(currentSelected[0]!=index) {
                        currentSelected[0]=index;
                        action.pick(index);
                        self[0].run();
                    }
                });
            }
            menu(title,names,actions,back);
        };
        self[0].run();
    }
    private static void add(List<String> labels,List<Runnable> actions,String label,Runnable action){labels.add(label);actions.add(action);}
    private int[] iconOps(String key) {
        switch (key) {
            case "palette": return LineIcon.PALETTE;
            case "banner": return LineIcon.BANNER;
            case "sparkles": return LineIcon.SPARKLES;
            case "clock": return LineIcon.CLOCK;
            case "hdmi": return LineIcon.HDMI;
            case "home": return LineIcon.HOME;
            case "settings": return LineIcon.SETTINGS;
            case "gear": return LineIcon.GEAR;
            case "heart": return LineIcon.HEART;
            case "info": return LineIcon.INFO;
            case "wifi": return LineIcon.WIFI;
            case "display": return LineIcon.DISPLAY;
            case "sound": return LineIcon.SOUND;
            default: return null;
        }
    }
    private void resetIdleTimer() {
        if(destroyed || store==null) return;
        long now=android.os.SystemClock.uptimeMillis();
        if(now-lastIdleResetMs<2000L) return;
        lastIdleResetMs=now;
        handler.removeCallbacks(idleClockTrigger);
        int min=store.number("idle_clock_minutes",30);
        if(min>0 && hasWindowFocus() && (idleClockDialog==null || !idleClockDialog.isShowing())) {
            handler.postDelayed(idleClockTrigger,min*60000L);
        }
    }
    private String screensaverStyle() { return store.value("screensaver_style","cinema"); }
    private String screensaverMotion() { return store.value("screensaver_motion","cinematic"); }
    private String screensaverClockPos() { return store.value("screensaver_clock_pos","bottom_left"); }
    private int screensaverSlideSec() { return Math.max(5,Math.min(120,store.number("screensaver_slide_sec",60))); }
    private int screensaverDimming() { return Math.max(0,Math.min(75,store.number("screensaver_dimming",15))); }
    private String screensaverSummary() {
        int min=store.number("idle_clock_minutes",30);
        if(min<=0) return "Off";
        String st="minimal".equals(screensaverStyle())?"OLED clock":"Cinema frame";
        return st+" · "+min+" min";
    }
    private String screensaverClockPosName(String pos) {
        if("bottom_right".equals(pos)) return "Bottom right";
        if("center".equals(pos)) return "Center";
        if("hidden".equals(pos)) return "Hidden";
        return "Bottom left";
    }
    private String screensaverClockSurfaceStyle() { return store.value("screensaver_clock_surface_style","glass"); }
    private String screensaverClockSurfaceStyleName(String style) {
        if("solid".equals(style)) return "Solid dark";
        if("matte".equals(style)) return "Frosted glass";
        if("system".equals(style)) return "Match system ("+uiSurfaceStyleName()+")";
        return "Liquid glass";
    }
    private String resolveScreensaverClockSurfaceStyle() {
        String clkStyle=screensaverClockSurfaceStyle();
        if("system".equals(clkStyle)) return uiSurfaceStyle();
        return clkStyle;
    }
    private String screensaverMotionName(String m) {
        if("subtle".equals(m)) return "Subtle";
        if("off".equals(m)) return "Off";
        return "Cinematic";
    }
    private String screensaverPhotoGrade() { return store.value("screensaver_photo_grade","match"); }
    private boolean screensaverShowWeather() { return store.flag("screensaver_show_weather",true); }
    private String screensaverWeatherBadgeText() {
        if(latestWeather!=null) {
            return (latestWeather.emoji!=null && !latestWeather.emoji.isEmpty()?(latestWeather.emoji+" "):"")
                    +latestWeather.tempDisplay()+" · "+latestWeather.conditionText
                    +(!latestWeather.city.isEmpty()?(" · "+latestWeather.city):"");
        }
        return store.value("weather_cached_badge","");
    }
    private android.graphics.ColorMatrixColorFilter resolveScreensaverPhotoFilter() {
        String grade=screensaverPhotoGrade();
        if("none".equals(grade)) return null;
        if("match".equals(grade)) {
            return TreatmentColorFilters.build(backgroundTreatment(),treatmentIntensity(),accent());
        }
        return TreatmentColorFilters.build(grade,75,accent());
    }
    private void screensaverPhotoGradeChoice(Runnable back) {
        final String[] keys={
                "match","none",
                "noir","editorial","midnight","amber","emerald","duotone",
                "teal_orange","kodachrome","polaroid","sepia","cyber_neon","bleach_bypass","velvia","vintage_fade",
                "negative","mono_negative","cyanotype","infrared"
        };
        final String[] opts={
                "Match Home treatment · Mirrors your Home film grade ("+treatmentStyleName()+")",
                "Natural (None) · Original ungraded photo colors",
                "Monochrome Noir · High-contrast cinema black & white",
                "Muted Editorial · Architectural matte finish",
                "Midnight Indigo · Cool late-night blue grade",
                "Warm Amber · Golden tungsten lounge warmth",
                "Forest Emerald · Deep alpine green shadows",
                "Obsidian Duotone · Accent-tinted art print",
                "Hollywood Blockbuster · Teal shadows & warm golden highlights",
                "Vintage Slide · Rich archival Kodachrome saturation",
                "Instant Matte · Soft lifted Polaroid shadows",
                "Archival Sepia · Warm antique darkroom tone",
                "Neo-Tokyo Neon · Electric cyan & magenta night grade",
                "Bleach Bypass · Gritty silver-retained contrast",
                "Chroma Vivid · Lush Velvia landscape punch",
                "Sun-Faded 70s · Nostalgic warm-washed film fade",
                "Color Negative · Darkroom backlit color negative",
                "Silver Negative · Monochrome contact-sheet negative",
                "Prussian Cyanotype · Classic cobalt blueprint print",
                "Aerochrome Infrared · Surreal false-color infrared swap"
        };
        int sel=Math.max(0,Arrays.asList(keys).indexOf(screensaverPhotoGrade()));
        choice("Screensaver photo grade",opts,sel,idx->{
            store.set("screensaver_photo_grade",keys[idx]);
            startScreensaverStagePreview();
        },back);
    }
    private List<String> screensaverPhotoUris() {
        List<String> uris=new ArrayList<>();
        for(File f:PhoneDropServer.listSavedFiles(this,store)) {
            String u=f.toURI().toString();
            if(!uris.contains(u)) uris.add(u);
        }
        String customBg=store.value("background_image","");
        if(!customBg.isEmpty() && !uris.contains(customBg)) {
            try {
                File cf=new File(Uri.parse(customBg).getPath());
                if(cf.exists() && cf.isFile()) uris.add(0,customBg);
            } catch(Exception ignored) {}
        }
        if(uris.size()>1 && store.flag("screensaver_shuffle",true)) {
            Collections.shuffle(uris);
        }
        return uris;
    }
    private void soundProfileChoice(Runnable back) {
        final String title = "Sound profile";
        String[][] catalog = UiSoundEngine.PROFILE_CATALOG;
        String curPack = sfx != null ? sfx.pack() : store.value("ui_sounds_pack", "wood");
        if (!menuScrollHistory.containsKey(title)) {
            for (int i = 0; i < catalog.length; i++) {
                if (curPack.equals(catalog[i][0])) {
                    menuScrollHistory.put(title, new int[]{i, 0});
                    break;
                }
            }
        }
        final Runnable[] self = new Runnable[1];
        self[0] = () -> {
            String active = sfx != null ? sfx.pack() : store.value("ui_sounds_pack", "wood");
            List<String> labels = new ArrayList<>();
            List<Runnable> actions = new ArrayList<>();
            List<String> rowIds = new ArrayList<>();
            for (String[] row : catalog) {
                if (row[0].startsWith("§")) {
                    add(labels, actions, row[0], null);
                    rowIds.add(null);
                } else {
                    final String key = row[0];
                    final String display = row[1] + " · " + row[2];
                    rowIds.add(key);
                    add(labels, actions, (key.equals(active) ? "✓ " : "○ ") + display, () -> {
                        if (UiSoundEngine.PACK_NONE.equals(key)) {
                            String prev = sfx != null ? sfx.pack() : store.value("ui_sounds_pack", "wood");
                            if (prev != null && !UiSoundEngine.PACK_NONE.equals(prev)) {
                                store.set("ui_sounds_last_pack", prev);
                            }
                            store.set("ui_sounds_pack", UiSoundEngine.PACK_NONE);
                            store.setFlag("ui_sounds_enabled", false);
                            syncSystemSoundMuting();
                        } else {
                            store.set("ui_sounds_pack", key);
                            store.set("ui_sounds_last_pack", key);
                            store.setFlag("ui_sounds_enabled", true);
                            syncSystemSoundMuting();
                            if (sfx != null) sfx.preview(key, UiSoundEngine.roleSelect(), -1);
                        }
                        self[0].run();
                    });
                }
            }
            soundProfileRowIds = rowIds;
            menu(title, labels, actions, () -> {
                soundProfileRowIds = null;
                if (back != null) back.run();
            });
        };
        self[0].run();
    }

    private void soundMenu(Runnable back) {
        boolean on=sfx!=null && sfx.enabled();
        String curPack=sfx!=null?sfx.pack():"wood";
        int vol=sfx!=null?sfx.volumePct():65;
        boolean spatial=store.flag("ui_sounds_spatial",true);
        boolean pitch=store.flag("ui_sounds_pitch",true);
        boolean detents=store.flag("ui_sounds_detents",true);

        menu("UI sounds",Arrays.asList(
                "§SOUND PACK",
                "UI sounds: "+onOff(on),
                "Sound profile: "+(sfx!=null?sfx.packName():"Warm wood"),
                "Sound volume: "+vol+"%",
                "§ACOUSTIC DETAILS",
                "Spatial stereo pan: "+onOff(spatial),
                "Melodic glide pitch: "+onOff(pitch),
                "Slider & switch detents: "+onOff(detents),
                "§RESET",
                "Restore sound defaults"),
                Arrays.asList(
                        null,
                        ()->{
                            boolean next=!on;
                            if(next) {
                                String target = UiSoundEngine.PACK_NONE.equals(curPack)
                                        ? UiSoundEngine.lastAudiblePack(store) : curPack;
                                store.set("ui_sounds_pack", target);
                                store.set("ui_sounds_last_pack", target);
                                store.setFlag("ui_sounds_enabled", true);
                                syncSystemSoundMuting();
                                if(sfx!=null) sfx.preview(target, UiSoundEngine.roleSelect(), -1);
                            } else {
                                if(!UiSoundEngine.PACK_NONE.equals(curPack)) {
                                    store.set("ui_sounds_last_pack", curPack);
                                }
                                store.setFlag("ui_sounds_enabled", false);
                                syncSystemSoundMuting();
                            }
                            soundMenu(back);
                        },
                        ()->soundProfileChoice(()->soundMenu(back)),
                        ()->soundVolumeDialog(back),
                        null,
                        ()->{ store.setFlag("ui_sounds_spatial",!spatial); soundMenu(back); },
                        ()->{ store.setFlag("ui_sounds_pitch",!pitch); soundMenu(back); },
                        ()->{ store.setFlag("ui_sounds_detents",!detents); soundMenu(back); },
                        null,
                        ()->{
                            store.setFlag("ui_sounds_enabled",true);
                            store.set("ui_sounds_pack","wood");
                            store.set("ui_sounds_last_pack","wood");
                            store.setNumber("ui_sounds_volume",65);
                            store.setFlag("ui_sounds_spatial",true);
                            store.setFlag("ui_sounds_pitch",true);
                            store.setFlag("ui_sounds_detents",true);
                            syncSystemSoundMuting();
                            if(sfx!=null) sfx.preview("wood",UiSoundEngine.roleSelect(),65);
                            toast("UI sounds restored to defaults");
                            soundMenu(back);
                        }),back);
    }
    private void soundVolumeDialog(Runnable back) {
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        TextView value=text("",22,foreground()); value.setTypeface(medium); box.addView(value);
        TextView sub=text("Use Left / Right to adjust loudness, or audition each sound below.",18,muted());
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2); sp.topMargin=px(4); box.addView(sub,sp);

        final SeekBar slider=new SeekBar(this);
        slider.setMax(100);
        slider.setProgress(sfx!=null?sfx.volumePct():65);
        slider.setKeyProgressIncrement(5);
        slider.setFocusableInTouchMode(true);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(accent()));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(accent()));
        LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(-1,px(60));
        slp.topMargin=px(14); slp.bottomMargin=px(14);
        box.addView(slider,slp);

        // Live Acoustic Audition Card (2x2 tactile sample pads)
        LinearLayout card=new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(16),px(16),px(16),px(16));
        card.setBackground(glassPanelDrawable(card,20f,false));
        final String auditionPack = (sfx != null && !UiSoundEngine.PACK_NONE.equals(sfx.pack()))
                ? sfx.pack() : UiSoundEngine.lastAudiblePack(store);
        String pName = UiSoundEngine.packNameFor(auditionPack);
        TextView cardTitle=text("Audition · "+pName,19,foreground());
        cardTitle.setTypeface(medium);
        card.addView(cardTitle);
        TextView cardSub=text("Press OK on any pad to hear it at this volume",15,muted());
        LinearLayout.LayoutParams csp=new LinearLayout.LayoutParams(-1,-2); csp.topMargin=px(2); csp.bottomMargin=px(12);
        card.addView(cardSub,csp);

        String[] padNames={"Focus Tap","Select Bloom","Menu Glide","Back Settle"};
        int[] padRoles={UiSoundEngine.roleFocus(),UiSoundEngine.roleSelect(),UiSoundEngine.roleBlade(),UiSoundEngine.roleBack()};
        LinearLayout gridRow1=new LinearLayout(this); gridRow1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout gridRow2=new LinearLayout(this); gridRow2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2p=new LinearLayout.LayoutParams(-1,-2); r2p.topMargin=px(8);

        for(int i=0;i<4;i++) {
            final int role=padRoles[i];
            Button pad=button(padNames[i],()->{
                if(sfx!=null) sfx.preview(auditionPack,role,slider.getProgress());
            });
            pad.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(18));
            LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(0,px(48),1f);
            if(i%2==1) pp.leftMargin=px(8);
            (i<2?gridRow1:gridRow2).addView(pad,pp);
        }
        card.addView(gridRow1,new LinearLayout.LayoutParams(-1,-2));
        card.addView(gridRow2,r2p);
        box.addView(card,new LinearLayout.LayoutParams(-1,-2));

        Runnable update=()->{
            int v=slider.getProgress();
            String tag=v<=30?"Whisper subtle":v<=70?"Balanced tactile":"Crisp & prominent";
            value.setText("Sound volume · "+v+"% ("+tag+")");
        };
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar,int progress,boolean user) {
                update.run();
                if(user && sfx!=null) sfx.preview(auditionPack,UiSoundEngine.roleFocus(),progress);
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        update.run();

        showBladePanel("Sound volume",box,"Save",()->{
            int v=slider.getProgress();
            store.setNumber("ui_sounds_volume",v);
            if(UiSoundEngine.PACK_NONE.equals(store.value("ui_sounds_pack","wood"))) {
                store.set("ui_sounds_pack",auditionPack);
            }
            store.setFlag("ui_sounds_enabled",true);
            syncSystemSoundMuting();
            soundMenu(back);
        },()->soundMenu(back),slider);
    }

    private void stopScreensaverStagePreview() {
        if(!isScreensaverPreviewActive && screensaverPreviewStage==null) return;
        isScreensaverPreviewActive=false;
        if(screensaverPreviewAutoTick!=null) {
            handler.removeCallbacks(screensaverPreviewAutoTick);
            screensaverPreviewAutoTick=null;
        }
        if(screensaverPreviewClockDrift!=null) {
            handler.removeCallbacks(screensaverPreviewClockDrift);
            screensaverPreviewClockDrift=null;
        }
        if(screensaverPreviewStage!=null) {
            screensaverPreviewStage.animate().cancel();
            screensaverPreviewStage.setLayerType(View.LAYER_TYPE_NONE,null);
            if(screensaverPreviewStage.getParent() instanceof ViewGroup) {
                ((ViewGroup)screensaverPreviewStage.getParent()).removeView(screensaverPreviewStage);
            }
            screensaverPreviewStage=null;
        }
        screensaverPreviewDimVeil=null;
        if(content!=null) {
            content.setVisibility(View.VISIBLE);
            content.setAlpha(1f);
        }
    }

    private void startScreensaverStagePreview() {
        if(destroyed || homeStage==null) return;
        stopScreensaverStagePreview();
        isScreensaverPreviewActive=true;

        if(content!=null) {
            content.setVisibility(View.GONE);
        }

        final boolean minimal="minimal".equals(screensaverStyle());
        final FrameLayout stage=new FrameLayout(this);
        screensaverPreviewStage=stage;
        stage.setClipChildren(true);
        stage.setLayerType(View.LAYER_TYPE_HARDWARE,null);

        if(minimal) {
            GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xFF04060C,0xFF080E1C,0xFF030408});
            stage.setBackground(bg);
            LinearLayout box=new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            TextView greet=text(greetingText(),18,accent());
            greet.setTypeface(medium); greet.setLetterSpacing(0.18f);
            box.addView(greet,new LinearLayout.LayoutParams(-2,-2));
            TextClock time=new TextClock(this);
            time.setFormat12Hour("h:mm"); time.setFormat24Hour("H:mm");
            time.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(190));
            time.setTextColor(0xEEFFFFFF);
            time.setTypeface(clockTypeface());
            time.setIncludeFontPadding(false);
            box.addView(time,new LinearLayout.LayoutParams(-2,-2));
            TextClock date=new TextClock(this);
            date.setFormat12Hour("EEEE, d MMMM"); date.setFormat24Hour("EEEE, d MMMM");
            date.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(26));
            date.setTextColor(0x99FFFFFF);
            date.setTypeface(medium);
            box.addView(date,new LinearLayout.LayoutParams(-2,-2));
            if(screensaverShowWeather()) {
                String wBadge=screensaverWeatherBadgeText();
                if(!wBadge.isEmpty()) {
                    TextView wv=text(wBadge,20,0xCCFFFFFF);
                    wv.setTypeface(medium);
                    LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(-2,-2); wp.topMargin=px(12);
                    box.addView(wv,wp);
                }
            }
            TextView hint=text("Screensaver Preview · Minimal OLED",15,0x66FFFFFF);
            LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-2,-2); hp.topMargin=px(24);
            box.addView(hint,hp);
            stage.addView(box,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        } else {
            stage.setBackgroundColor(0xFF060911);
            final List<String> photos=screensaverPhotoUris();
            final String clockPos=screensaverClockPos();
            final long slideMs=Math.max(10000L,screensaverSlideSec()*1000L);
            final long crossfadeMs=500L;
            final int dimPct=screensaverDimming();
            final int dimAlpha=Math.round(dimPct*2.55f);
            final android.graphics.ColorMatrixColorFilter ssGradeFilter=resolveScreensaverPhotoFilter();

            final android.graphics.Bitmap ssSharpBmp=android.graphics.Bitmap.createBitmap(240,135,android.graphics.Bitmap.Config.ARGB_8888);
            final android.graphics.Bitmap ssFrostBmp=android.graphics.Bitmap.createBitmap(240,135,android.graphics.Bitmap.Config.ARGB_8888);
            final android.graphics.BitmapShader[] ssSharpShader={null};
            final android.graphics.BitmapShader[] ssFrostShader={null};
            final LinearLayout[] glassClockRef={null};
            final TextView[] eyebrowRef={null};

            final FrameLayout photoDeck=new FrameLayout(this);
            photoDeck.setClipChildren(true);
            stage.addView(photoDeck,new FrameLayout.LayoutParams(-1,-1));

            final int[] curPhotoIdx={-1};
            final int[] activeLayerIdx={1};
            final FrameLayout[] wraps=new FrameLayout[2];
            final ImageView[] layers=new ImageView[2];

            if(photos.isEmpty()) {
                View aurora=new View(this);
                aurora.setBackground(buildSkyBackground());
                photoDeck.addView(aurora,new FrameLayout.LayoutParams(-1,-1));
                try {
                    Drawable sky=buildSkyBackground();
                    android.graphics.Canvas cvS=new android.graphics.Canvas(ssSharpBmp);
                    cvS.drawColor(0xFF0B101A);
                    sky.setBounds(0,0,240,135);
                    sky.draw(cvS);
                    if(dimAlpha>0) cvS.drawColor(Color.argb(dimAlpha,0,0,0));
                    ssSharpShader[0]=new android.graphics.BitmapShader(ssSharpBmp,
                            android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);

                    android.graphics.Canvas cvF=new android.graphics.Canvas(ssFrostBmp);
                    cvF.drawBitmap(ssSharpBmp,0,0,null);
                    blurBitmapInPlace(ssFrostBmp,16);
                    ssFrostShader[0]=new android.graphics.BitmapShader(ssFrostBmp,
                            android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);
                } catch(Exception ignored) {}
            } else {
                for(int i=0;i<2;i++) {
                    final int slot=i;
                    final FrameLayout wrap=new FrameLayout(this);
                    wrap.setClipChildren(true);
                    wrap.setAlpha(0f);
                    wraps[i]=wrap;
                    ImageView iv=new ImageView(this) {
                        @Override public void setImageBitmap(android.graphics.Bitmap bmp) {
                            super.setImageBitmap(bmp);
                            if(bmp==null || !isScreensaverPreviewActive || screensaverPreviewStage!=stage) return;
                            try {
                                android.graphics.Canvas cvS=new android.graphics.Canvas(ssSharpBmp);
                                cvS.drawColor(0xFF0B101A);
                                int pw=Math.max(1,bmp.getWidth()), ph=Math.max(1,bmp.getHeight());
                                float sc=Math.max(240f/pw,135f/ph);
                                float dw=pw*sc, dh=ph*sc;
                                android.graphics.Paint gp=new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
                                if(ssGradeFilter!=null) gp.setColorFilter(ssGradeFilter);
                                cvS.drawBitmap(bmp,null,new android.graphics.RectF((240f-dw)/2f,(135f-dh)/2f,(240f+dw)/2f,(135f+dh)/2f),gp);
                                if(dimAlpha>0) cvS.drawColor(Color.argb(dimAlpha,0,0,0));
                                ssSharpShader[0]=new android.graphics.BitmapShader(ssSharpBmp,
                                        android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);

                                android.graphics.Canvas cvF=new android.graphics.Canvas(ssFrostBmp);
                                cvF.drawBitmap(ssSharpBmp,0,0,null);
                                blurBitmapInPlace(ssFrostBmp,16);
                                ssFrostShader[0]=new android.graphics.BitmapShader(ssFrostBmp,
                                        android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);

                                if(glassClockRef[0]!=null) glassClockRef[0].invalidate();
                            } catch(Exception ignored) {}

                            FrameLayout otherWrap=wraps[1-slot];
                            wrap.animate().cancel();
                            wrap.bringToFront();
                            wrap.animate().alpha(1f)
                                    .setInterpolator(crispDecel)
                                    .setDuration(crossfadeMs)
                                    .withEndAction(()->{
                                        if(otherWrap!=null) otherWrap.setAlpha(0f);
                                    }).start();
                        }
                    };
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    if(ssGradeFilter!=null) iv.setColorFilter(ssGradeFilter);
                    layers[i]=iv;
                    wrap.addView(iv,new FrameLayout.LayoutParams(-1,-1));
                    photoDeck.addView(wrap,new FrameLayout.LayoutParams(-1,-1));
                }
            }

            View vignette=new View(this);
            vignette.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x28000000,0x00000000,0x58000000}));
            stage.addView(vignette,new FrameLayout.LayoutParams(-1,-1));

            View dimVeil=new View(this);
            dimVeil.setBackgroundColor(Color.argb(dimAlpha,0,0,0));
            screensaverPreviewDimVeil=dimVeil;
            stage.addView(dimVeil,new FrameLayout.LayoutParams(-1,-1));

            final boolean centerClock="center".equals(clockPos);
            if(!"hidden".equals(clockPos)) {
                final LinearLayout glassCard=new LinearLayout(this);
                glassClockRef[0]=glassCard;
                glassCard.setOrientation(LinearLayout.VERTICAL);
                glassCard.setGravity(centerClock?Gravity.CENTER:Gravity.LEFT);
                int padH=px(centerClock?44:32), padV=px(centerClock?30:22);
                glassCard.setPadding(padH,padV,padH,padV);
                glassCard.setBackground(new Drawable() {
                    private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                    private final android.graphics.RectF r=new android.graphics.RectF();
                    private final android.graphics.Matrix mat=new android.graphics.Matrix();
                    private final int[] loc=new int[2];
                    private final LiquidPatchState patchState=new LiquidPatchState();

                    @Override public void draw(android.graphics.Canvas c) {
                        r.set(getBounds());
                        if(r.width()<=0 || r.height()<=0) return;
                        float rad=px(28);
                        String style=resolveScreensaverClockSurfaceStyle();
                        boolean isGlass="glass".equals(style);
                        boolean isSolid="solid".equals(style);

                        // 1. Refraction / Backdrop layer: ONLY Frosted Glass samples the blurred buffer.
                        // Liquid Glass is optically crystal-clear: the live backdrop shines directly through the transparent glass.
                        if(!isGlass && !isSolid && screenWidth>0 && screenHeight>0) {
                            android.graphics.BitmapShader activeShader = ssFrostShader[0];
                            if(activeShader != null) {
                                glassCard.getLocationOnScreen(loc);
                                mat.reset();
                                mat.setScale((float)screenWidth/240f,(float)screenHeight/135f);
                                mat.postTranslate(-loc[0],-loc[1]);
                                activeShader.setLocalMatrix(mat);
                                p.setStyle(android.graphics.Paint.Style.FILL);
                                p.setShader(activeShader);
                                c.drawRoundRect(r,rad,rad,p);
                                p.setShader(null);
                            }
                        }

                        // 2. Base surface tint
                        int baseRgb=themed(0xFF171114,0xFF0E1725)&0x00FFFFFF;
                        int topAlpha, botAlpha;
                        if(isSolid) {
                            topAlpha=250; botAlpha=255;
                        } else if(isGlass) {
                            // Crystal-clear low opacity optical glass so crisp backdrop shines through
                            topAlpha=28; botAlpha=48;
                        } else {
                            // Balanced dark obsidian base underneath the frosted diffusion veil
                            topAlpha=75; botAlpha=115;
                        }
                        p.setStyle(android.graphics.Paint.Style.FILL);
                        if (patchState.bgShader == null || patchState.bgTop != r.top || patchState.bgBottom != r.bottom
                                || patchState.bgTopCol != topAlpha || patchState.bgBotCol != botAlpha) {
                            patchState.bgShader = new android.graphics.LinearGradient(0,r.top,0,r.bottom,
                                    (topAlpha<<24)|baseRgb,(botAlpha<<24)|baseRgb,android.graphics.Shader.TileMode.CLAMP);
                            patchState.bgTop = r.top; patchState.bgBottom = r.bottom;
                            patchState.bgTopCol = topAlpha; patchState.bgBotCol = botAlpha;
                        }
                        p.setShader(patchState.bgShader);
                        c.drawRoundRect(r,rad,rad,p);
                        p.setShader(null);

                        // 3. Frosted Glass Luminous Diffusion Veil (milky translucent light scattering)
                        if(!isGlass && !isSolid) {
                            if (patchState.frostVeilShader == null || patchState.fvTop != r.top || patchState.fvBottom != r.bottom) {
                                patchState.frostVeilShader = new android.graphics.LinearGradient(0, r.top, 0, r.bottom,
                                        0x48FFFFFF, 0x22CBD5E1, android.graphics.Shader.TileMode.CLAMP);
                                patchState.fvTop = r.top; patchState.fvBottom = r.bottom;
                            }
                            p.setStyle(android.graphics.Paint.Style.FILL);
                            p.setShader(patchState.frostVeilShader);
                            c.drawRoundRect(r,rad,rad,p);
                            p.setShader(null);
                        }

                        // 4. Specular highlights & rims
                        if(isGlass) {
                            float clockSh = Math.max(1.15f, sheenMultiplier());
                            drawLiquidCausticsAndRim(c,r,rad,false,false,accent(),clockSh,p,patchState);
                        } else if(isSolid) {
                            float sw=Math.max(1f,px(store.flag("contrast")?2f:1.2f));
                            p.setStyle(android.graphics.Paint.Style.STROKE);
                            p.setStrokeWidth(sw);
                            p.setColor(store.flag("contrast")?accent():themed(0x28FFFFFF,0x3547556D));
                            float inset=sw/2f;
                            r.inset(inset,inset);
                            c.drawRoundRect(r,Math.max(0f,rad-inset),Math.max(0f,rad-inset),p);
                        } else {
                            // Acid-etched frosted glass border
                            float sw=Math.max(1f,px(store.flag("contrast")?2f:1.4f));
                            p.setStyle(android.graphics.Paint.Style.STROKE);
                            p.setStrokeWidth(sw);
                            p.setColor(store.flag("contrast")?accent():themed(0x60FFFFFF,0x66CBD5E1));
                            float inset=sw/2f;
                            r.inset(inset,inset);
                            c.drawRoundRect(r,Math.max(0f,rad-inset),Math.max(0f,rad-inset),p);
                        }
                    }
                    @Override public void setAlpha(int a) {}
                    @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
                    @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
                });

                TextView eyebrow=text(greetingText(),15,accent());
                eyebrow.setTypeface(medium);
                eyebrow.setLetterSpacing(0.16f);
                eyebrow.setShadowLayer(px(4),0,px(1),0x90000000);
                eyebrowRef[0]=eyebrow;
                glassCard.addView(eyebrow,new LinearLayout.LayoutParams(-2,-2));

                TextClock time=new TextClock(this);
                time.setFormat12Hour("h:mm"); time.setFormat24Hour("H:mm");
                time.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(centerClock?152:98));
                time.setTextColor(0xF8FFFFFF);
                time.setTypeface(clockTypeface());
                time.setIncludeFontPadding(false);
                time.setShadowLayer(px(6),0,px(2),0xB0000000);
                glassCard.addView(time,new LinearLayout.LayoutParams(-2,-2));

                TextClock date=new TextClock(this);
                date.setFormat12Hour("EEEE, d MMMM"); date.setFormat24Hour("EEEE, d MMMM");
                date.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(centerClock?26:21));
                date.setTextColor(0xCCFFFFFF);
                date.setTypeface(medium);
                date.setShadowLayer(px(4),0,px(1),0x90000000);
                glassCard.addView(date,new LinearLayout.LayoutParams(-2,-2));
                if(screensaverShowWeather()) {
                    String wBadge=screensaverWeatherBadgeText();
                    if(!wBadge.isEmpty()) {
                        TextView wv=text(wBadge,centerClock?21:17,0xE0FFFFFF);
                        wv.setTypeface(medium);
                        wv.setShadowLayer(px(4),0,px(1),0x90000000);
                        LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(-2,-2); wp.topMargin=px(8);
                        glassCard.addView(wv,wp);
                    }
                }

                FrameLayout.LayoutParams cp;
                if(centerClock) {
                    cp=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER);
                } else if("bottom_right".equals(clockPos)) {
                    cp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.RIGHT);
                    cp.bottomMargin=px(44); cp.rightMargin=px(64);
                } else {
                    cp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.LEFT);
                    cp.bottomMargin=px(44); cp.leftMargin=px(64);
                }
                stage.addView(glassCard,cp);
            }

            if(!photos.isEmpty()) {
                final java.util.function.IntConsumer advanceSlide=delta->{
                    if(!isScreensaverPreviewActive || screensaverPreviewStage!=stage || photos.isEmpty()) return;
                    curPhotoIdx[0]=(curPhotoIdx[0]+delta+photos.size())%photos.size();
                    activeLayerIdx[0]=1-activeLayerIdx[0];
                    ImageView nextView=layers[activeLayerIdx[0]];
                    String uri=photos.get(curPhotoIdx[0]);
                    int[] wpSlideSize=targetWallpaperSize();
                    images.show(nextView,uri,wpSlideSize[0],wpSlideSize[1]);
                    if(eyebrowRef[0]!=null) {
                        eyebrowRef[0].setText(photos.size()>1
                                ?(greetingText()+"  ·  "+(curPhotoIdx[0]+1)+" / "+photos.size())
                                :greetingText());
                    }
                    if(photos.size()>1 && screensaverPreviewAutoTick!=null) {
                        handler.postDelayed(screensaverPreviewAutoTick,slideMs);
                    }
                };
                screensaverPreviewAutoTick=()->advanceSlide.accept(1);
                advanceSlide.accept(1);
            }
        }

        int borderIdx=homeStage.indexOfChild(homeStageBorder);
        if(borderIdx>=0) {
            homeStage.addView(stage,borderIdx,new FrameLayout.LayoutParams(-1,-1));
        } else {
            homeStage.addView(stage,new FrameLayout.LayoutParams(-1,-1));
        }
    }

    private void exitScreensaverMenu() {
        stopScreensaverStagePreview();
        Runnable target=screensaverPreviewBackTarget;
        screensaverPreviewBackTarget=null;
        if(target!=null) target.run();
    }

    private void screensaverMenu(Runnable back) {
        if(screensaverPreviewBackTarget==null && back!=null) {
            screensaverPreviewBackTarget=back;
        }
        startScreensaverStagePreview();
        int idleMin=store.number("idle_clock_minutes",30);
        String style=screensaverStyle();
        String motion=screensaverMotion();
        String clockPos=screensaverClockPos();
        int slideSec=screensaverSlideSec();
        int dim=screensaverDimming();
        int photoCount=PhoneDropServer.listSavedFiles(this,store).size();
        boolean shuffle=store.flag("screensaver_shuffle",true);
        boolean keepAwake=store.flag("screensaver_keep_awake",true);
        boolean overrideSystem=store.flag("override_system_screensaver",true);

        List<String> labels=new ArrayList<>(); List<Runnable> actions=new ArrayList<>();
        add(labels,actions,"§PREVIEW",null);
        add(labels,actions,"@display|Preview screensaver now",()->{ closeBlade(); showIdleClock(); });
        add(labels,actions,"§BEHAVIOR",null);
        add(labels,actions,"Override system screensaver: "+onOff(overrideSystem),()->{
            boolean next=!overrideSystem;
            store.setFlag("override_system_screensaver",next);
            applySystemScreensaverOverride(this,next);
            toast(next?"Luma set as default system screensaver":"Default system screensaver restored");
            screensaverMenu(back);
        });
        add(labels,actions,"Start after: "+(idleMin<=0?"Off":idleMin+" min"),()->{
            int[] mins={0,2,5,10,15,30};
            String[] opts={"Off","2 minutes","5 minutes","10 minutes","15 minutes","30 minutes"};
            int sel=2;
            for(int i=0;i<mins.length;i++) if(mins[i]==idleMin) { sel=i; break; }
            choice("Start screensaver after",opts,sel,idx->{
                store.setNumber("idle_clock_minutes",mins[idx]);
                resetIdleTimer();
                screensaverMenu(back);
            },()->screensaverMenu(back));
        });
        add(labels,actions,"Style: "+("minimal".equals(style)?"Minimal OLED clock":"Cinema photo frame"),()->choice(
                "Screensaver style",
                new String[]{
                        "Cinema photo frame · Ken Burns motion + Liquid Glass clock",
                        "Minimal OLED clock · Pitch-dark drifting timepiece"},
                "minimal".equals(style)?1:0,
                idx->{
                    store.set("screensaver_style",idx==1?"minimal":"cinema");
                    screensaverMenu(back);
                },()->screensaverMenu(back)));
        add(labels,actions,"Keep TV awake: "+onOff(keepAwake),()->{
            store.setFlag("screensaver_keep_awake",!keepAwake);
            screensaverMenu(back);
        });
        add(labels,actions,"§CINEMA PHOTO FRAME",null);
        add(labels,actions,"Photo duration: "+slideSec+" sec",()->{
            int[] secs={8,15,30,60};
            String[] opts={
                    "8 seconds · Lively gallery pace",
                    "15 seconds · Balanced cinema showcase",
                    "30 seconds · Relaxed living-room frame",
                    "60 seconds · Slow ambient portrait"};
            int sel=1;
            for(int i=0;i<secs.length;i++) if(secs[i]==slideSec) { sel=i; break; }
            choice("Photo duration",opts,sel,idx->{
                store.setNumber("screensaver_slide_sec",secs[idx]);
                screensaverMenu(back);
            },()->screensaverMenu(back));
        });
        add(labels,actions,"Ken Burns motion: "+screensaverMotionName(motion),()->choice(
                "Ken Burns motion",
                new String[]{
                        "Cinematic · Smooth 60fps zoom & pan across photos",
                        "Subtle · Gentle slow camera drift",
                        "Off · Static photos with smooth crossfades"},
                "subtle".equals(motion)?1:"off".equals(motion)?2:0,
                idx->{
                    store.set("screensaver_motion",new String[]{"cinematic","subtle","off"}[idx]);
                    screensaverMenu(back);
                },()->screensaverMenu(back)));
        add(labels,actions,"Photo order: "+(shuffle?"Shuffle":"Newest first"),()->{
            store.setFlag("screensaver_shuffle",!shuffle);
            screensaverMenu(back);
        });
        add(labels,actions,"Photo color grade: "+TreatmentColorFilters.screensaverGradeLabel(screensaverPhotoGrade()),()->screensaverPhotoGradeChoice(()->screensaverMenu(back)));
        add(labels,actions,"@wifi|Frame photos: "+(photoCount==0?"Scan QR to add":photoCount+" saved"),()->{
            stopScreensaverStagePreview();
            if(photoCount==0) phoneDropPanel(()->screensaverMenu(back));
            else wallpaperGalleryMenu(()->screensaverMenu(back));
        });
        add(labels,actions,"§CLOCK & AMBIENCE",null);
        add(labels,actions,"Glass clock: "+screensaverClockPosName(clockPos),()->choice(
                "Glass clock position",
                new String[]{
                        "Bottom left · Classic cinema gallery plaque",
                        "Bottom right · Right-corner frosted plaque",
                        "Center · Floating centerpiece clock",
                        "Hidden · Pure unobstructed photo frame"},
                "bottom_right".equals(clockPos)?1:"center".equals(clockPos)?2:"hidden".equals(clockPos)?3:0,
                idx->{
                    store.set("screensaver_clock_pos",new String[]{"bottom_left","bottom_right","center","hidden"}[idx]);
                    screensaverMenu(back);
                },()->screensaverMenu(back)));
        final String clkStyle=screensaverClockSurfaceStyle();
        add(labels,actions,"Clock appearance: "+screensaverClockSurfaceStyleName(clkStyle),()->choice(
                "Glass clock appearance",
                new String[]{
                        "Liquid glass · Clear refractive lens & specular rims",
                        "Frosted glass · Soft blurred tint without lens glare",
                        "Solid dark · Deep obsidian non-refracting plaque",
                        "Match system · Follow launcher surface ("+uiSurfaceStyleName()+")"},
                "matte".equals(clkStyle)?1:"solid".equals(clkStyle)?2:"system".equals(clkStyle)?3:0,
                idx->{
                    store.set("screensaver_clock_surface_style",new String[]{"glass","matte","solid","system"}[idx]);
                    screensaverMenu(back);
                },()->screensaverMenu(back)));
        add(labels,actions,"Weather on clock: "+onOff(screensaverShowWeather()),()->{
            store.setFlag("screensaver_show_weather",!screensaverShowWeather());
            screensaverMenu(back);
        });
        add(labels,actions,"Night dimming: "+dim+"%",()->screensaverDimmingDialog(back));
        add(labels,actions,"Restore screensaver defaults",()->{
            store.setNumber("idle_clock_minutes",30);
            store.set("screensaver_style","cinema");
            store.setFlag("screensaver_keep_awake",true);
            store.setNumber("screensaver_slide_sec",60);
            store.set("screensaver_motion","cinematic");
            store.setFlag("screensaver_shuffle",true);
            store.set("screensaver_clock_pos","bottom_left");
            store.set("screensaver_clock_surface_style","glass");
            store.set("screensaver_photo_grade","match");
            store.setFlag("screensaver_show_weather",true);
            store.setNumber("screensaver_dimming",15);
            store.setFlag("override_system_screensaver",true);
            applySystemScreensaverOverride(this, true);
            resetIdleTimer();
            toast("Screensaver restored to defaults");
            screensaverMenu(back);
        });
        menu("Idle screensaver",labels,actions,this::exitScreensaverMenu);
    }

    public static void applySystemScreensaverOverride(Context context, boolean enable) {
        if (context == null) return;
        try {
            if (enable) {
                Settings.Secure.putString(context.getContentResolver(),
                        "screensaver_components", "com.lumahome.launcher/.LumaScreensaverDreamService");
                Settings.Secure.putInt(context.getContentResolver(), "screensaver_enabled", 1);
                Settings.Secure.putInt(context.getContentResolver(), "screensaver_activate_on_sleep", 1);
                Settings.Secure.putInt(context.getContentResolver(), "screensaver_activate_on_dock", 1);
                android.util.Log.i("LumaScreensaver", "Applied LumaScreensaverDreamService as system screensaver");
            } else {
                Settings.Secure.putString(context.getContentResolver(),
                        "screensaver_components", "com.google.android.backdrop/com.google.android.backdrop.Backdrop");
                android.util.Log.i("LumaScreensaver", "Restored stock system screensaver backdrop");
            }
        } catch (Exception e) {
            android.util.Log.w("LumaScreensaver", "Failed to apply system screensaver override: " + e.getMessage());
        }
    }
    private void screensaverDimmingDialog(Runnable back) {
        LinearLayout box=new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        TextView value=text("",22,foreground()); value.setTypeface(medium); box.addView(value);
        TextView sub=text("Use Left / Right to soften photo brightness for evening viewing.",18,muted());
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2); sp.topMargin=px(4); box.addView(sub,sp);

        FrameLayout preview=new FrameLayout(this);
        preview.setClipToOutline(true);
        preview.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v,android.graphics.Outline o) { o.setRoundRect(0,0,v.getWidth(),v.getHeight(),px(18)); }
        });
        preview.setBackground(buildSkyBackground());
        List<File> saved=PhoneDropServer.listSavedFiles(this,store);
        if(!saved.isEmpty()) {
            ImageView pvImg=new ImageView(this);
            pvImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
            preview.addView(pvImg,new FrameLayout.LayoutParams(-1,-1));
            images.show(pvImg,saved.get(0).toURI().toString(),px(400),px(225));
        }
        View veil=new View(this);
        preview.addView(veil,new FrameLayout.LayoutParams(-1,-1));

        LinearLayout miniClock=new LinearLayout(this);
        miniClock.setOrientation(LinearLayout.VERTICAL);
        miniClock.setPadding(px(14),px(10),px(16),px(10));
        miniClock.setBackground(shapeRadius(0x660E1522,0x55FFFFFF,1,14));
        TextClock mcTime=new TextClock(this);
        mcTime.setFormat12Hour("h:mm"); mcTime.setFormat24Hour("H:mm");
        mcTime.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(30));
        mcTime.setTextColor(0xF2FFFFFF); mcTime.setTypeface(medium); mcTime.setIncludeFontPadding(false);
        miniClock.addView(mcTime);
        TextView mcSub=text("Cinema Frame",13,0xCCFFFFFF);
        miniClock.addView(mcSub);
        FrameLayout.LayoutParams mcp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.LEFT);
        mcp.leftMargin=px(14); mcp.bottomMargin=px(14);
        preview.addView(miniClock,mcp);

        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,px(205));
        pp.topMargin=px(16); pp.bottomMargin=px(16);
        box.addView(preview,pp);

        SeekBar slider=new SeekBar(this);
        slider.setMax(100); slider.setProgress(screensaverDimming());
        slider.setKeyProgressIncrement(5); slider.setFocusableInTouchMode(true);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(accent()));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(accent()));
        box.addView(slider,new LinearLayout.LayoutParams(-1,px(60)));

        Runnable update=()->{
            int d=slider.getProgress();
            String tag=d==0?"Full vivid brightness":d<=25?"Balanced cinema glow":d<=50?"Cozy evening dim":"Late-night dark";
            value.setText("Night dimming · "+d+"% ("+tag+")");
            veil.setBackgroundColor(Color.argb(Math.round(d*2.55f),0,0,0));
            if(screensaverPreviewDimVeil!=null) {
                screensaverPreviewDimVeil.setBackgroundColor(Color.argb(Math.round(d*2.55f),0,0,0));
            }
        };
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar,int progress,boolean user) { update.run(); }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        update.run();
        showBladePanel("Night dimming",box,"Save",()->{
            store.setNumber("screensaver_dimming",slider.getProgress());
            screensaverMenu(back);
        },()->screensaverMenu(back),slider);
    }
    private void dismissIdleClock() {
        if(idleClockDialog!=null) {
            Dialog d=idleClockDialog; idleClockDialog=null;
            try { if(d.isShowing()) d.dismiss(); } catch(Exception ignored) {}
        }
        resetIdleTimer();
    }
    private void showIdleClock() {
        if(destroyed || (idleClockDialog!=null && idleClockDialog.isShowing())) return;
        final boolean minimal="minimal".equals(screensaverStyle());
        final Dialog d=new Dialog(this,android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        if(store.flag("screensaver_keep_awake",true) && d.getWindow()!=null) {
            d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        final long openedAt=android.os.SystemClock.uptimeMillis();
        final boolean[] sawKeyDown={false};

        if(minimal) {
            FrameLayout stage=new FrameLayout(this);
            GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xFF04060C,0xFF080E1C,0xFF030408});
            stage.setBackground(bg);
            LinearLayout box=new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            TextView greet=text(greetingText(),18,accent());
            greet.setTypeface(medium); greet.setLetterSpacing(0.18f);
            box.addView(greet,new LinearLayout.LayoutParams(-2,-2));
            TextClock time=new TextClock(this);
            time.setFormat12Hour("h:mm"); time.setFormat24Hour("H:mm");
            time.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(210));
            time.setTextColor(0xEEFFFFFF);
            time.setTypeface(clockTypeface());
            time.setIncludeFontPadding(false);
            box.addView(time,new LinearLayout.LayoutParams(-2,-2));
            TextClock date=new TextClock(this);
            date.setFormat12Hour("EEEE, d MMMM"); date.setFormat24Hour("EEEE, d MMMM");
            date.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(28));
            date.setTextColor(0x99FFFFFF);
            date.setTypeface(medium);
            box.addView(date,new LinearLayout.LayoutParams(-2,-2));
            if(screensaverShowWeather()) {
                String wBadge=screensaverWeatherBadgeText();
                if(!wBadge.isEmpty()) {
                    TextView wv=text(wBadge,22,0xCCFFFFFF);
                    wv.setTypeface(medium);
                    LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(-2,-2); wp.topMargin=px(14);
                    box.addView(wv,wp);
                }
            }
            TextView hint=text("Press any button to wake",16,0x55FFFFFF);
            LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-2,-2); hp.topMargin=px(32);
            box.addView(hint,hp);
            stage.addView(box,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));

            final float rangeX=px(48), rangeY=px(28);
            final android.animation.ValueAnimator minDriftX=android.animation.ValueAnimator.ofFloat(0f,1f);
            minDriftX.setDuration(29000L);
            minDriftX.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            minDriftX.setRepeatMode(android.animation.ValueAnimator.RESTART);
            minDriftX.setInterpolator(new android.view.animation.LinearInterpolator());
            minDriftX.addUpdateListener(a->{
                float f=a.getAnimatedFraction();
                box.setTranslationX((float)(Math.sin(f*(2.0*Math.PI))*rangeX));
            });

            final android.animation.ValueAnimator minDriftY=android.animation.ValueAnimator.ofFloat(0f,1f);
            minDriftY.setDuration(37000L);
            minDriftY.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            minDriftY.setRepeatMode(android.animation.ValueAnimator.RESTART);
            minDriftY.setInterpolator(new android.view.animation.LinearInterpolator());
            minDriftY.addUpdateListener(a->{
                float f=a.getAnimatedFraction();
                box.setTranslationY((float)(Math.sin(f*(2.0*Math.PI))*rangeY));
            });

            d.setContentView(stage);
            d.setOnKeyListener((dlg,key,ev)->{
                if(ev.getAction()==KeyEvent.ACTION_DOWN) sawKeyDown[0]=true;
                else if(ev.getAction()==KeyEvent.ACTION_UP && (sawKeyDown[0] || android.os.SystemClock.uptimeMillis()-openedAt>450)) dismissIdleClock();
                return true;
            });
            d.setOnDismissListener(dlg->{
                minDriftX.cancel(); minDriftY.cancel();
                if(idleClockDialog==d) idleClockDialog=null;
                resetIdleTimer();
            });
            idleClockDialog=d;
            d.show();
            if(d.getWindow()!=null && d.getWindow().getDecorView()!=null) applyViewSoundPolicy(d.getWindow().getDecorView());
            box.setAlpha(0f);
            box.animate().alpha(1f).setDuration(450).start();
            box.postDelayed(()->{
                if(idleClockDialog==d && d.isShowing()) {
                    minDriftX.start(); minDriftY.start();
                }
            },600);
            return;
        }

        // Cinema Photo Frame Screensaver (60fps Ken Burns + Live Frosted Liquid Glass Clock)
        final List<String> photos=screensaverPhotoUris();
        final String motionMode=screensaverMotion();
        final String clockPos=screensaverClockPos();
        final long slideMs=screensaverSlideSec()*1000L;
        final long crossfadeMs=1400L;
        final int dimPct=screensaverDimming();
        final int dimAlpha=Math.round(dimPct*2.55f);
        final android.graphics.ColorMatrixColorFilter ssGradeFilter=resolveScreensaverPhotoFilter();

        final FrameLayout stage=new FrameLayout(this);
        stage.setBackgroundColor(0xFF060911);
        stage.setClipChildren(true);

        // Live refraction state (dual buffer: sharp crystal optics for Liquid Glass, Gaussian blur for Frosted Glass)
        final android.graphics.Bitmap ssSharpBmp=android.graphics.Bitmap.createBitmap(240,135,android.graphics.Bitmap.Config.ARGB_8888);
        final android.graphics.Bitmap ssFrostBmp=android.graphics.Bitmap.createBitmap(240,135,android.graphics.Bitmap.Config.ARGB_8888);
        final android.graphics.BitmapShader[] ssSharpShader={null};
        final android.graphics.BitmapShader[] ssFrostShader={null};
        final int[] ssAccent={accent()};
        final LinearLayout[] glassClockRef={null};
        final TextView[] eyebrowRef={null};
        final android.animation.ValueAnimator[] clockDriftAnimators={null,null};

        final Runnable buildFallbackShader=()->{
            try {
                Drawable sky=buildSkyBackground();
                android.graphics.Canvas cvS=new android.graphics.Canvas(ssSharpBmp);
                cvS.drawColor(0xFF0B101A);
                sky.setBounds(0,0,240,135);
                sky.draw(cvS);
                if(dimAlpha>0) cvS.drawColor(Color.argb(dimAlpha,0,0,0));
                ssSharpShader[0]=new android.graphics.BitmapShader(ssSharpBmp,
                        android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);

                android.graphics.Canvas cvF=new android.graphics.Canvas(ssFrostBmp);
                cvF.drawBitmap(ssSharpBmp,0,0,null);
                blurBitmapInPlace(ssFrostBmp,16);
                ssFrostShader[0]=new android.graphics.BitmapShader(ssFrostBmp,
                        android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);
                if(glassClockRef[0]!=null) glassClockRef[0].invalidate();
            } catch(Exception|OutOfMemoryError ignored) {}
        };

        // 1. Photo Deck (holds double-buffered Ken Burns layers)
        final FrameLayout photoDeck=new FrameLayout(this);
        photoDeck.setClipChildren(true);
        stage.addView(photoDeck,new FrameLayout.LayoutParams(-1,-1));

        final android.view.animation.LinearInterpolator linearInterp=new android.view.animation.LinearInterpolator();
        final int[] curPhotoIdx={-1};
        final int[] moveCounter={0};
        final int[] activeLayerIdx={1};
        final FrameLayout[] wraps=new FrameLayout[2];
        final ImageView[] layers=new ImageView[2];
        final Runnable[] autoTick={null};

        final java.util.function.BiConsumer<View,Boolean> startKenBurns=(targetView,firstSlide)->{
            targetView.animate().cancel();
            if("off".equals(motionMode)) {
                targetView.setScaleX(1f); targetView.setScaleY(1f);
                targetView.setTranslationX(0f); targetView.setTranslationY(0f);
                return;
            }
            float amp="subtle".equals(motionMode)?0.5f:1.0f;
            float sMin=1f+0.06f*amp;
            float sMax=1f+0.15f*amp;
            float dx=px(26f*amp);
            float dy=px(15f*amp);
            int mv=(moveCounter[0]++)%4;
            float s0, s1, tx0, tx1, ty0, ty1;
            switch(mv) {
                case 0: s0=sMin; s1=sMax; tx0=-dx; tx1=dx; ty0=dy; ty1=-dy; break;
                case 1: s0=sMax; s1=sMin; tx0=dx; tx1=-dx; ty0=-dy; ty1=dy; break;
                case 2: s0=(sMin+sMax)*0.5f; s1=sMax; tx0=-dx*1.12f; tx1=dx*1.12f; ty0=-dy*0.4f; ty1=dy*0.4f; break;
                default: s0=sMin; s1=sMax*0.99f; tx0=dx*0.7f; tx1=-dx*0.7f; ty0=dy; ty1=-dy; break;
            }
            targetView.setScaleX(s0); targetView.setScaleY(s0);
            targetView.setTranslationX(tx0); targetView.setTranslationY(ty0);
            long moveTotal=photos.size()>1?(slideMs+crossfadeMs+400L):Math.max(22000L,slideMs*2);
            targetView.animate()
                    .scaleX(s1).scaleY(s1)
                    .translationX(tx1).translationY(ty1)
                    .setInterpolator(linearInterp)
                    .setDuration(moveTotal)
                    .start();
        };

        if(photos.isEmpty()) {
            View aurora=new View(this);
            aurora.setBackground(buildSkyBackground());
            aurora.setLayerType(View.LAYER_TYPE_HARDWARE,null);
            photoDeck.addView(aurora,new FrameLayout.LayoutParams(-1,-1));
            buildFallbackShader.run();
            startKenBurns.accept(aurora,true);
        } else {
            for(int i=0;i<2;i++) {
                final int slot=i;
                final FrameLayout wrap=new FrameLayout(this);
                wrap.setClipChildren(true);
                wrap.setAlpha(0f);
                wraps[i]=wrap;
                ImageView iv=new ImageView(this) {
                    @Override public void setImageBitmap(android.graphics.Bitmap bmp) {
                        super.setImageBitmap(bmp);
                        if(bmp==null || idleClockDialog!=d || !d.isShowing()) return;
                        try {
                            android.graphics.Canvas cvS=new android.graphics.Canvas(ssSharpBmp);
                            cvS.drawColor(0xFF0B101A);
                            int pw=Math.max(1,bmp.getWidth()), ph=Math.max(1,bmp.getHeight());
                            float sc=Math.max(240f/pw,135f/ph);
                            float dw=pw*sc, dh=ph*sc;
                            android.graphics.Paint gp=new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
                            if(ssGradeFilter!=null) gp.setColorFilter(ssGradeFilter);
                            cvS.drawBitmap(bmp,null,new android.graphics.RectF((240f-dw)/2f,(135f-dh)/2f,(240f+dw)/2f,(135f+dh)/2f),gp);
                            int[] pxSample=new int[48*27];
                            android.graphics.Bitmap tiny=android.graphics.Bitmap.createScaledBitmap(ssSharpBmp,48,27,true);
                            tiny.getPixels(pxSample,0,48,0,0,48,27);
                            if(tiny!=ssSharpBmp) tiny.recycle();
                            int seed=ThemePalette.seed(pxSample);
                            if(seed!=0) ssAccent[0]=ThemePalette.accent(seed,72);
                            if(dimAlpha>0) cvS.drawColor(Color.argb(dimAlpha,0,0,0));
                            ssSharpShader[0]=new android.graphics.BitmapShader(ssSharpBmp,
                                    android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);

                            android.graphics.Canvas cvF=new android.graphics.Canvas(ssFrostBmp);
                            cvF.drawBitmap(ssSharpBmp,0,0,null);
                            blurBitmapInPlace(ssFrostBmp,16);
                            ssFrostShader[0]=new android.graphics.BitmapShader(ssFrostBmp,
                                    android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP);

                            if(eyebrowRef[0]!=null) eyebrowRef[0].setTextColor(accent());
                            if(glassClockRef[0]!=null) glassClockRef[0].invalidate();
                        } catch(Exception|OutOfMemoryError ignored) {}

                        boolean first=(moveCounter[0]==0);
                        FrameLayout otherWrap=wraps[1-slot];
                        wrap.animate().cancel();
                        wrap.bringToFront();
                        wrap.setAlpha(0f);
                        startKenBurns.accept(this,first);
                        wrap.animate().alpha(1f)
                                .setInterpolator(crispDecel)
                                .setDuration(first?650L:crossfadeMs)
                                .withEndAction(()->{
                                    if(otherWrap!=null) otherWrap.setAlpha(0f);
                                }).start();
                    }
                };
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setLayerType(View.LAYER_TYPE_HARDWARE,null);
                if(ssGradeFilter!=null) iv.setColorFilter(ssGradeFilter);
                layers[i]=iv;
                wrap.addView(iv,new FrameLayout.LayoutParams(-1,-1));
                photoDeck.addView(wrap,new FrameLayout.LayoutParams(-1,-1));
            }
        }

        // Wait: even cleaner decoupled alpha + Ken Burns wrapper! Let's check below.
        // 2. Subtle Cinema Vignette + Night Dimming Veil
        View vignette=new View(this);
        GradientDrawable vig=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x28000000,0x00000000,0x58000000});
        vignette.setBackground(vig);
        stage.addView(vignette,new FrameLayout.LayoutParams(-1,-1));

        if(dimAlpha>0) {
            View dimVeil=new View(this);
            dimVeil.setBackgroundColor(Color.argb(dimAlpha,0,0,0));
            stage.addView(dimVeil,new FrameLayout.LayoutParams(-1,-1));
        }

        // 3. Floating Liquid Glass Clock Plaque
        final boolean centerClock="center".equals(clockPos);
        if(!"hidden".equals(clockPos)) {
            final LinearLayout glassCard=new LinearLayout(this);
            glassClockRef[0]=glassCard;
            glassCard.setOrientation(LinearLayout.VERTICAL);
            glassCard.setGravity(centerClock?Gravity.CENTER:Gravity.LEFT);
            int padH=px(centerClock?44:32), padV=px(centerClock?30:22);
            glassCard.setPadding(padH,padV,padH,padV);
            glassCard.setBackground(new Drawable() {
                private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                private final android.graphics.RectF r=new android.graphics.RectF();
                private final android.graphics.Matrix mat=new android.graphics.Matrix();
                private final int[] loc=new int[2];
                private final LiquidPatchState patchState=new LiquidPatchState();

                @Override public void draw(android.graphics.Canvas c) {
                    r.set(getBounds());
                    if(r.width()<=0 || r.height()<=0) return;
                    float rad=px(28);
                    String style=resolveScreensaverClockSurfaceStyle();
                    boolean isGlass="glass".equals(style);
                    boolean isSolid="solid".equals(style);

                    // 1. Refraction / Backdrop layer: ONLY Frosted Glass samples the blurred buffer.
                    // Liquid Glass is optically crystal-clear: the live 1080p full-res backdrop shines directly through the transparent glass.
                    if(!isGlass && !isSolid && screenWidth>0 && screenHeight>0) {
                        android.graphics.BitmapShader activeShader = ssFrostShader[0];
                        if(activeShader != null) {
                            glassCard.getLocationOnScreen(loc);
                            mat.reset();
                            mat.setScale((float)screenWidth/240f,(float)screenHeight/135f);
                            mat.postTranslate(-loc[0],-loc[1]);
                            activeShader.setLocalMatrix(mat);
                            p.setStyle(android.graphics.Paint.Style.FILL);
                            p.setShader(activeShader);
                            c.drawRoundRect(r,rad,rad,p);
                            p.setShader(null);
                        }
                    }

                    // 2. Base surface tint
                    int baseRgb=themed(0xFF171114,0xFF0E1725)&0x00FFFFFF;
                    int topAlpha, botAlpha;
                    if(isSolid) {
                        topAlpha=250; botAlpha=255;
                    } else if(isGlass) {
                        // Crystal-clear low opacity optical glass so crisp backdrop shines through
                        topAlpha=28; botAlpha=48;
                    } else {
                        // Balanced dark obsidian base underneath the frosted diffusion veil
                        topAlpha=75; botAlpha=115;
                    }
                    p.setStyle(android.graphics.Paint.Style.FILL);
                    if (patchState.bgShader == null || patchState.bgTop != r.top || patchState.bgBottom != r.bottom
                            || patchState.bgTopCol != topAlpha || patchState.bgBotCol != botAlpha) {
                        patchState.bgShader = new android.graphics.LinearGradient(0,r.top,0,r.bottom,
                                (topAlpha<<24)|baseRgb,(botAlpha<<24)|baseRgb,android.graphics.Shader.TileMode.CLAMP);
                        patchState.bgTop = r.top; patchState.bgBottom = r.bottom;
                        patchState.bgTopCol = topAlpha; patchState.bgBotCol = botAlpha;
                    }
                    p.setShader(patchState.bgShader);
                    c.drawRoundRect(r,rad,rad,p);
                    p.setShader(null);

                    // 3. Frosted Glass Luminous Diffusion Veil (milky translucent light scattering)
                    if(!isGlass && !isSolid) {
                        if (patchState.frostVeilShader == null || patchState.fvTop != r.top || patchState.fvBottom != r.bottom) {
                            patchState.frostVeilShader = new android.graphics.LinearGradient(0, r.top, 0, r.bottom,
                                    0x48FFFFFF, 0x22CBD5E1, android.graphics.Shader.TileMode.CLAMP);
                            patchState.fvTop = r.top; patchState.fvBottom = r.bottom;
                        }
                        p.setStyle(android.graphics.Paint.Style.FILL);
                        p.setShader(patchState.frostVeilShader);
                        c.drawRoundRect(r,rad,rad,p);
                        p.setShader(null);
                    }

                    // 4. Specular catchlight & rim
                    if(isGlass) {
                        float clockSh = Math.max(1.15f, sheenMultiplier());
                        drawLiquidCausticsAndRim(c,r,rad,false,false,accent(),clockSh,p,patchState);
                    } else if(isSolid) {
                        float sw=Math.max(1f,px(store.flag("contrast")?2f:1.2f));
                        p.setStyle(android.graphics.Paint.Style.STROKE);
                        p.setStrokeWidth(sw);
                        p.setColor(store.flag("contrast")?accent():themed(0x28FFFFFF,0x3547556D));
                        float inset=sw/2f;
                        r.inset(inset,inset);
                        c.drawRoundRect(r,Math.max(0f,rad-inset),Math.max(0f,rad-inset),p);
                    } else {
                        // Acid-etched frosted glass border
                        float sw=Math.max(1f,px(store.flag("contrast")?2f:1.4f));
                        p.setStyle(android.graphics.Paint.Style.STROKE);
                        p.setStrokeWidth(sw);
                        p.setColor(store.flag("contrast")?accent():themed(0x60FFFFFF,0x66CBD5E1));
                        float inset=sw/2f;
                        r.inset(inset,inset);
                        c.drawRoundRect(r,Math.max(0f,rad-inset),Math.max(0f,rad-inset),p);
                    }
                }
                @Override public void setAlpha(int a) {}
                @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
                @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
            });

            TextView eyebrow=text(greetingText(),15,accent());
            eyebrow.setTypeface(medium);
            eyebrow.setLetterSpacing(0.16f);
            eyebrow.setShadowLayer(px(4),0,px(1),0x90000000);
            eyebrowRef[0]=eyebrow;
            glassCard.addView(eyebrow,new LinearLayout.LayoutParams(-2,-2));

            TextClock time=new TextClock(this);
            time.setFormat12Hour("h:mm"); time.setFormat24Hour("H:mm");
            time.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(centerClock?152:98));
            time.setTextColor(0xF8FFFFFF);
            time.setTypeface(clockTypeface());
            time.setIncludeFontPadding(false);
            time.setShadowLayer(px(6),0,px(2),0xB0000000);
            glassCard.addView(time,new LinearLayout.LayoutParams(-2,-2));

            TextClock date=new TextClock(this);
            date.setFormat12Hour("EEEE, d MMMM"); date.setFormat24Hour("EEEE, d MMMM");
            date.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(centerClock?26:21));
            date.setTextColor(0xCCFFFFFF);
            date.setTypeface(medium);
            date.setShadowLayer(px(4),0,px(1),0x90000000);
            glassCard.addView(date,new LinearLayout.LayoutParams(-2,-2));
            if(screensaverShowWeather()) {
                String wBadge=screensaverWeatherBadgeText();
                if(!wBadge.isEmpty()) {
                    TextView wv=text(wBadge,centerClock?21:17,0xE0FFFFFF);
                    wv.setTypeface(medium);
                    wv.setShadowLayer(px(4),0,px(1),0x90000000);
                    LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(-2,-2); wp.topMargin=px(8);
                    glassCard.addView(wv,wp);
                }
            }

            int grav=centerClock?Gravity.CENTER:("bottom_right".equals(clockPos)?(Gravity.BOTTOM|Gravity.RIGHT):(Gravity.BOTTOM|Gravity.LEFT));
            FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(-2,-2,grav);
            if(!centerClock) {
                cp.leftMargin=px(64); cp.rightMargin=px(64); cp.bottomMargin=px(56);
            }
            stage.addView(glassCard,cp);

            glassCard.setAlpha(0f);
            glassCard.setTranslationY(px(14));
            glassCard.animate().alpha(1f).translationY(0f).setDuration(550).setInterpolator(crispDecel).start();

            // Gentle continuous OLED pixel-protection micro-drift (hardware-accelerated continuous Lissajous glide)
            final float rangeX=centerClock?px(24):px(8);
            final float rangeY=centerClock?px(15):px(6);

            final android.animation.ValueAnimator driftX=android.animation.ValueAnimator.ofFloat(0f,1f);
            driftX.setDuration(29000L);
            driftX.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            driftX.setRepeatMode(android.animation.ValueAnimator.RESTART);
            driftX.setInterpolator(new android.view.animation.LinearInterpolator());
            driftX.addUpdateListener(a->{
                float f=a.getAnimatedFraction();
                glassCard.setTranslationX((float)(Math.sin(f*(2.0*Math.PI))*rangeX));
            });

            final android.animation.ValueAnimator driftY=android.animation.ValueAnimator.ofFloat(0f,1f);
            driftY.setDuration(37000L);
            driftY.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            driftY.setRepeatMode(android.animation.ValueAnimator.RESTART);
            driftY.setInterpolator(new android.view.animation.LinearInterpolator());
            driftY.addUpdateListener(a->{
                float f=a.getAnimatedFraction();
                glassCard.setTranslationY((float)(Math.sin(f*(2.0*Math.PI))*rangeY));
            });

            clockDriftAnimators[0]=driftX;
            clockDriftAnimators[1]=driftY;

            glassCard.postDelayed(()->{
                if(idleClockDialog==d && d.isShowing()) {
                    driftX.start();
                    driftY.start();
                }
            },600);
        }

        // Subtle wake / browse hint pill that fades away cleanly after 4.5s
        String hintMsg=photos.size()>1?"Left / Right to change photo  ·  Any button to wake":
                photos.isEmpty()?"Drop photos via QR to showcase your gallery  ·  Any button to wake":
                "Press any button to wake";
        TextView wakeHint=text(hintMsg,15,0xCCFFFFFF);
        wakeHint.setTypeface(medium);
        wakeHint.setPadding(px(18),px(8),px(18),px(8));
        wakeHint.setBackground(shapeRadius(0x550B101A,0x28FFFFFF,1,99));
        FrameLayout.LayoutParams whp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.RIGHT);
        whp.topMargin=px(44); whp.rightMargin=px(56);
        stage.addView(wakeHint,whp);
        wakeHint.postDelayed(()->{
            if(idleClockDialog==d && d.isShowing()) wakeHint.animate().alpha(0f).setDuration(900).start();
        },4500);

        // Slide advancement helper
        final java.util.function.IntConsumer advanceSlide=delta->{
            if(photos.isEmpty() || idleClockDialog!=d || !d.isShowing()) return;
            if(autoTick[0]!=null) handler.removeCallbacks(autoTick[0]);
            curPhotoIdx[0]=(curPhotoIdx[0]+delta+photos.size())%photos.size();
            activeLayerIdx[0]=1-activeLayerIdx[0];
            ImageView nextView=layers[activeLayerIdx[0]];
            String uri=photos.get(curPhotoIdx[0]);
            if(eyebrowRef[0]!=null) {
                eyebrowRef[0].setText(photos.size()>1
                        ?(greetingText()+"  ·  "+(curPhotoIdx[0]+1)+" / "+photos.size())
                        :greetingText());
            }
            int[] wpSlideSize=targetWallpaperSize(); images.show(nextView,uri,wpSlideSize[0],wpSlideSize[1]);
            if(photos.size()>1 && autoTick[0]!=null) {
                handler.postDelayed(autoTick[0],slideMs);
            }
        };
        autoTick[0]=()->advanceSlide.accept(1);

        d.setContentView(stage);
        d.setOnKeyListener((dlg,key,ev)->{
            if(ev.getAction()==KeyEvent.ACTION_DOWN) {
                sawKeyDown[0]=true;
                if(photos.size()>1 && key==KeyEvent.KEYCODE_DPAD_RIGHT) { if(sfx!=null)sfx.playFocus(null,screenWidth,1); advanceSlide.accept(1); return true; }
                if(photos.size()>1 && key==KeyEvent.KEYCODE_DPAD_LEFT) { if(sfx!=null)sfx.playFocus(null,screenWidth,-1); advanceSlide.accept(-1); return true; }
                return true;
            }
            if(ev.getAction()==KeyEvent.ACTION_UP) {
                if(photos.size()>1 && (key==KeyEvent.KEYCODE_DPAD_RIGHT || key==KeyEvent.KEYCODE_DPAD_LEFT)) return true;
                if(sawKeyDown[0] || android.os.SystemClock.uptimeMillis()-openedAt>450) dismissIdleClock();
            }
            return true;
        });
        d.setOnDismissListener(dlg->{
            if(clockDriftAnimators[0]!=null) clockDriftAnimators[0].cancel();
            if(clockDriftAnimators[1]!=null) clockDriftAnimators[1].cancel();
            if(autoTick[0]!=null) handler.removeCallbacks(autoTick[0]);
            for(ImageView iv:layers) if(iv!=null) iv.animate().cancel();
            if(idleClockDialog==d) idleClockDialog=null;
            resetIdleTimer();
        });
        idleClockDialog=d;
        d.show();
        if(d.getWindow()!=null && d.getWindow().getDecorView()!=null) applyViewSoundPolicy(d.getWindow().getDecorView());
        if(!photos.isEmpty()) {
            curPhotoIdx[0]=-1;
            advanceSlide.accept(1);
        }
    }
    private Drawable floatingPanelDrawable(final View anchor,final float cornerDp) {
        return new Drawable() {
            private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF r=new android.graphics.RectF();
            private final android.graphics.Matrix mat=new android.graphics.Matrix();
            private final int[] loc=new int[2];
            private final LiquidPatchState patchState=new LiquidPatchState();

            @Override public void draw(android.graphics.Canvas c) {
                r.set(getBounds());
                if(r.width()<=0 || r.height()<=0) return;
                float rad=px(cornerDp);
                String style=uiSurfaceStyle();
                boolean isGlass="glass".equals(style);
                boolean isSolid="solid".equals(style);

                if(!isSolid && glassRefractionEnabled()) {
                    drawRefractedBackdrop(c,r,rad,false,isGlass,anchor,p,mat,loc,patchState);
                }

                int frost=overrideFrostPct>=0?overrideFrostPct:glassFrostDepth();
                int baseRgb=themed(0xFF131A26,0xFF0A0F17)&0x00FFFFFF;
                int topAlpha=isSolid?250:isGlass?Math.max(78,Math.min(235,Math.round(78+frost*1.45f))):238;
                int botAlpha=isSolid?254:isGlass?Math.max(110,Math.min(244,Math.round(110+frost*1.25f))):246;
                p.setStyle(android.graphics.Paint.Style.FILL);
                if (patchState.bgShader == null || patchState.bgTop != r.top || patchState.bgBottom != r.bottom
                        || patchState.bgTopCol != topAlpha || patchState.bgBotCol != botAlpha) {
                    patchState.bgShader = new android.graphics.LinearGradient(0,r.top,0,r.bottom,
                            (topAlpha<<24)|baseRgb,(botAlpha<<24)|baseRgb,android.graphics.Shader.TileMode.CLAMP);
                    patchState.bgTop = r.top; patchState.bgBottom = r.bottom;
                    patchState.bgTopCol = topAlpha; patchState.bgBotCol = botAlpha;
                }
                p.setShader(patchState.bgShader);
                c.drawRoundRect(r,rad,rad,p);
                p.setShader(null);

                float sh=sheenMultiplier();
                if(isGlass) {
                    drawLiquidCausticsAndRim(c,r,rad,false,false,accent(),sh,p,patchState);
                    return;
                }

                float sw=Math.max(1f,px(store.flag("contrast")?2f:1.2f));
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(sw);
                p.setColor(store.flag("contrast")?accent():0x28FFFFFF);
                float inset=sw/2f;
                r.inset(inset,inset);
                c.drawRoundRect(r,Math.max(0f,rad-inset),Math.max(0f,rad-inset),p);
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private Drawable menuRowDrawable(final View anchor,final boolean focused,final float cornerDp) {
        if(!focused) return null;
        return new Drawable() {
            private final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.RectF r=new android.graphics.RectF();
            private android.graphics.Shader fillShader;
            private float lastTop = -1f, lastBottom = -1f;
            private int lastTopCol, lastBotCol;

            @Override public void draw(android.graphics.Canvas c) {
                r.set(getBounds());
                if(r.width()<=0 || r.height()<=0) return;
                float rad=px(cornerDp);
                int effTint=accent();

                p.setStyle(android.graphics.Paint.Style.FILL);
                int fillTop=(effTint&0x00FFFFFF)|0x2E000000;
                int fillBot=(effTint&0x00FFFFFF)|0x18000000;
                if (fillShader == null || lastTop != r.top || lastBottom != r.bottom
                        || lastTopCol != fillTop || lastBotCol != fillBot) {
                    fillShader = new android.graphics.LinearGradient(0,r.top,0,r.bottom,fillTop,fillBot,android.graphics.Shader.TileMode.CLAMP);
                    lastTop = r.top; lastBottom = r.bottom;
                    lastTopCol = fillTop; lastBotCol = fillBot;
                }
                p.setShader(fillShader);
                c.drawRoundRect(r,rad,rad,p);
                p.setShader(null);

                float sw=Math.max(1.6f,px(store.flag("contrast")?2.8f:1.9f));
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(sw);
                if(store.flag("contrast")) {
                    p.setColor(0xFFFFFF00);
                } else {
                    int tc=effTint;
                    int rr=(((tc>>16)&0xFF)+510)/3;
                    int gg=(((tc>>8)&0xFF)+510)/3;
                    int bb=((tc&0xFF)+510)/3;
                    p.setColor(0xF0000000|(Math.min(255,rr)<<16)|(Math.min(255,gg)<<8)|Math.min(255,bb));
                }
                float inset=sw/2f;
                r.inset(inset,inset);
                c.drawRoundRect(r,Math.max(0f,rad-inset),Math.max(0f,rad-inset),p);
                p.setShader(null);
            }
            @Override public void setAlpha(int a) {}
            @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private void closeBlade() {
        hideActivePreviewStages();
        stopScreensaverStagePreview();
        stopQuickSettingsStagePreview();
        screensaverPreviewBackTarget=null;
        qsPreviewBackTarget=null;
        overrideFrostPct=-1;
        overrideTreatmentStyle=null;
        overrideTreatmentIntensity=-1;
        overrideColorIntensity=-1;
        treatmentStyleRowIds=null;
        syncTreatmentLayers();
        activeBladeBox=null;
        phoneDropPanelListener=null;phoneDropAddressUi=null;
        if(previewSpringStage!=null) { previewSpringStage.stop(); previewSpringStage=null; }
        if (activeBlade!=null) {
            final Dialog closing=activeBlade;
            final FrameLayout closingHost=bladeHost;
            activeBlade=null; bladeHost=null; bladeBack=null; lastBladeTitle="";
            isBladeActive=false;
            activeBladeList=null; activeBladeAdapter=null; activeBladeLabels=null; activeBladeActions=null; menuScrollHistory.clear();

            if(closingHost!=null && closingHost.getChildCount()>0) {
                View closingPanel=closingHost.getChildAt(closingHost.getChildCount()-1);
                closingPanel.animate()
                        .translationX(px(60))
                        .alpha(0f)
                        .setDuration(focusDuration(280))
                        .setInterpolator(new DecelerateInterpolator(1.5f))
                        .start();
            }

            if(homeStage!=null) {
                resetHomeStage3D(homeStage,true);
                homeStage.postDelayed(()->{
                    try { if(closing.isShowing()) closing.dismiss(); } catch(Exception ignored) {}
                    if(activeBlade==null){
                        View restore=views.get(lastFocus);
                        if(restore==null || !restore.isAttachedToWindow()) {
                            restore=!appViews.isEmpty()?appViews.get(0):!contentViews.isEmpty()?contentViews.get(0):!dockViews.isEmpty()?dockViews.get(0):!topPillViews.isEmpty()?topPillViews.get(0):glanceWidget;
                        }
                        if(restore!=null && restore.isAttachedToWindow()) restore.requestFocus();
                    }
                }, focusDuration(280));
            } else {
                try { if(closing.isShowing()) closing.dismiss(); } catch(Exception ignored) {}
                View restore=views.get(lastFocus);
                if(restore==null || !restore.isAttachedToWindow()) {
                    restore=!appViews.isEmpty()?appViews.get(0):!contentViews.isEmpty()?contentViews.get(0):!dockViews.isEmpty()?dockViews.get(0):!topPillViews.isEmpty()?topPillViews.get(0):glanceWidget;
                }
                if(restore!=null && restore.isAttachedToWindow()) restore.requestFocus();
            }
        } else {
            isBladeActive=false;
            if(homeStage!=null) resetHomeStage3D(homeStage,true);
        }
    }
    private LinearLayout createBladeContainer(String title,Runnable back) {
        LinearLayout box=new LinearLayout(this);
        activeBladeBox=box;
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClipChildren(false);
        box.setClipToPadding(false);
        box.setPadding(px(24),px(28),px(24),px(26));
        box.setBackground(floatingPanelDrawable(box,24f));
        box.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0,0,v.getWidth(),v.getHeight(),px(24));
            }
        });
        box.setClipToOutline(true);
        box.setElevation(px(18));

        if (back!=null) {
            TextView crumb=text("‹  Back",16,accent());
            crumb.setTypeface(medium);
            crumb.setPadding(px(8),0,px(8),px(4));
            box.addView(crumb,new LinearLayout.LayoutParams(-1,-2));
        }
        TextView heading=text(title,26,0xFFFFFFFF);
        heading.setTypeface(medium);
        heading.setMaxLines(1);
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heading.setPadding(px(8),0,px(8),0);
        LinearLayout.LayoutParams headParams=new LinearLayout.LayoutParams(-1,-2);
        headParams.topMargin=px(8);headParams.bottomMargin=px(18);
        box.addView(heading,headParams);
        View divider=new View(this);
        divider.setBackgroundColor(0x18FFFFFF);
        LinearLayout.LayoutParams divParams=new LinearLayout.LayoutParams(-1,Math.max(1,px(1)));
        divParams.leftMargin=px(8); divParams.rightMargin=px(8); divParams.bottomMargin=px(14);
        box.addView(divider,divParams);
        return box;
    }
    private void presentBladeView(String title,View panel,Runnable back,View initialFocus,boolean animate) {
        refreshWallpaperPalette();
        phoneDropPanelListener=null;phoneDropAddressUi=null;
        bladeGeneration++;
        bladeBack=back;
        int panelWidth=Math.min(Math.round(screenWidth*0.27f),px(395));
        FrameLayout.LayoutParams floatingLp=new FrameLayout.LayoutParams(panelWidth,FrameLayout.LayoutParams.MATCH_PARENT);
        floatingLp.gravity=Gravity.RIGHT|Gravity.CENTER_VERTICAL;
        floatingLp.topMargin=px(24);
        floatingLp.bottomMargin=px(24);
        floatingLp.rightMargin=px(28);

        if (activeBlade==null || !activeBlade.isShowing() || bladeHost==null) {
            if(sfx!=null) sfx.playBladeOpen();
            isBladeActive=true;
            applyHomeStage3D(homeStage,true);

            Dialog dialog=new Dialog(this,android.R.style.Theme_Material_NoActionBar);
            FrameLayout host=new FrameLayout(this) {
                @Override public void playSoundEffect(int soundConstant) {
                    if(muteSystem()) return;
                    super.playSoundEffect(soundConstant);
                }
            };
            host.setSoundEffectsEnabled(!muteSystem());
            host.getViewTreeObserver().addOnGlobalFocusChangeListener((oldF,newF)->{
                if(destroyed || sfx==null || oldF==null || newF==null || oldF==newF) return;
                if(android.os.SystemClock.uptimeMillis()-lastUserNavMs<280L) {
                    sfx.playFocus(newF,screenWidth,lastUserNavDir);
                }
            });
            dialog.setContentView(host);
            dialog.setOnKeyListener((d,key,event)->{
                if(handleRemoteSettingsKey(event))return true;
                noteNavKey(key,event);
                if(muteSystem() && dialog.getWindow()!=null) {
                    View bDecor=dialog.getWindow().getDecorView();
                    if(bDecor!=null && bDecor.isSoundEffectsEnabled()) bDecor.setSoundEffectsEnabled(false);
                }
                if(event.getAction()==KeyEvent.ACTION_DOWN
                        && (key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT)
                        && dialog.getCurrentFocus() instanceof SeekBar
                        && !"Sound volume".equals(lastBladeTitle)) {
                    SeekBar sb=(SeekBar)dialog.getCurrentFocus();
                    if((key==KeyEvent.KEYCODE_DPAD_LEFT && sb.getProgress()>0)
                            || (key==KeyEvent.KEYCODE_DPAD_RIGHT && sb.getProgress()<sb.getMax())) {
                        int pct=sb.getMax()>0?(sb.getProgress()*100/sb.getMax()):50;
                        if(sfx!=null) sfx.playDetent(0.76f,pct);
                    }
                }
                if(suppressCenterUp&&(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER)) {
                    if(event.getAction()==KeyEvent.ACTION_UP)suppressCenterUp=false;
                    return true;
                }
                if(key==KeyEvent.KEYCODE_BACK) {
                    if(event.getAction()==KeyEvent.ACTION_UP && ! event.isCanceled()) {
                        if(sfx!=null) sfx.playBack();
                        if(bladeBack!=null){Runnable r=bladeBack;bladeBack=null;r.run();}
                        else closeBlade();
                    }
                    return true;
                }
                return false;
            });
            dialog.setOnDismissListener(d->{
                if(activeBlade==dialog){
                    activeBlade=null;bladeHost=null;bladeBack=null;lastBladeTitle="";isBladeActive=false;
                    activeBladeList=null;activeBladeAdapter=null;activeBladeLabels=null;activeBladeActions=null;menuScrollHistory.clear();
                    if(homeStage!=null) resetHomeStage3D(homeStage,true);
                }
                stopQuickSettingsStagePreview();
                qsPreviewBackTarget=null;
                if(activeBlade==null){View restore=views.get(lastFocus);
                if(restore!=null && restore.isAttachedToWindow()) restore.requestFocus();}
            });
            Window window=dialog.getWindow();
            if(window!=null){
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                window.setDimAmount(0f);
            }
            activeBlade=dialog;
            bladeHost=host;
            bladeHost.addView(panel,floatingLp);
            dialog.show();
            if(window!=null){
                window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT);
                window.setGravity(Gravity.FILL);
                if(window.getDecorView()!=null) {
                    window.getDecorView().setBackgroundColor(Color.TRANSPARENT);
                    applyViewSoundPolicy(window.getDecorView());
                }
            }
            panel.setTranslationX(px(65)); panel.setAlpha(0f);
            panel.animate().translationX(0).alpha(1f).setDuration(focusDuration(320)).setInterpolator(new DecelerateInterpolator(1.7f)).start();
        } else {
            final FrameLayout host=bladeHost;
            final View previous=host.getChildCount()>0?host.getChildAt(host.getChildCount()-1):null;
            for(int i=host.getChildCount()-2;i>=0;i--)host.removeViewAt(i);
            if(previous!=null && previous instanceof ViewGroup)((ViewGroup)previous).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            host.addView(panel,floatingLp);
            if(previous!=null){
                previous.animate().cancel();
                if(animate&&!instantFocus())previous.animate().alpha(0f).setDuration(160).withEndAction(()->host.removeView(previous)).start();
                else host.removeView(previous);
            }
            if(activeBlade!=null && activeBlade.getWindow()!=null && activeBlade.getWindow().getDecorView()!=null) {
                applyViewSoundPolicy(activeBlade.getWindow().getDecorView());
            }
            if(animate && !instantFocus()) {
                panel.setTranslationX(px(16)); panel.setAlpha(0f);
                panel.animate().translationX(0).alpha(1f).setDuration(200).setInterpolator(crispDecel).start();
            }
        }
        applyViewSoundPolicy(panel);
        lastBladeTitle=title;
        if(initialFocus!=null) initialFocus.post(initialFocus::requestFocus);
    }
    private View buildMenuRow(String raw,boolean selected) {
        return buildMenuRow(raw,selected,true);
    }
    private View buildMenuRow(String raw,boolean selected,boolean actionable) {
        String text=raw==null?"":raw;
        if(text.startsWith("§")) {
            TextView sec=text(text.substring(1),12,store.flag("contrast")?accent():0xFFB0A0B8);
            sec.setTypeface(medium);
            sec.setLetterSpacing(0.09f);
            sec.setPadding(px(14),px(20),px(14),px(6));
            return sec;
        }
        int[] icon=null;
        if(text.startsWith("@")) {
            int pipe=text.indexOf('|');
            if(pipe>1) { icon=iconOps(text.substring(1,pipe)); text=text.substring(pipe+1); }
        }
        int radio=0;
        if(text.startsWith("✓ ")) { radio=1; text=text.substring(2); }
        else if(text.startsWith("○ ")) { radio=2; text=text.substring(2); }

        boolean external=text.endsWith(" ↗");
        if(external) text=text.substring(0,text.length()-2);

        String primary=text, secondary="", rightValue=null;
        if(text.contains("\n")) {
            int nl=text.indexOf("\n");
            secondary=text.substring(nl+1);
            text=text.substring(0,nl);
            primary=text;
        }
        int toggle=0;
        if(text.endsWith(": On")) { toggle=1; primary=text.substring(0,text.length()-4); }
        else if(text.endsWith(": Off")) { toggle=2; primary=text.substring(0,text.length()-5); }
        else if(text.endsWith(": On · paused")) { toggle=1; primary=text.substring(0,text.length()-13); secondary="Paused in Settings"; }
        else if(radio>0 && text.contains(" · ")) {
            int dot=text.indexOf(" · ");
            primary=text.substring(0,dot); secondary=text.substring(dot+3);
        } else if(text.contains(": ")) {
            int colon=text.indexOf(": ");
            primary=text.substring(0,colon); rightValue=text.substring(colon+2);
        }

        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(14),px(11),px(14),px(11));
        row.setMinimumHeight(px(64));
        row.setBackground(menuRowDrawable(row,selected,13f));

        if(icon!=null) {
            ImageView iv=new ImageView(this);
            iv.setImageDrawable(new LineIcon(icon,selected?accent():0xB8FFFFFF));
            LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(px(22),px(22));
            ip.rightMargin=px(14);
            row.addView(iv,ip);
        }

        LinearLayout leftCol=new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        TextView titleView=text(primary,21,selected?0xFFFFFFFF:0xDEFFFFFF);
        if(selected) titleView.setTypeface(medium);
        titleView.setMaxLines(2);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        leftCol.addView(titleView);
        if(!secondary.isEmpty()) {
            TextView subView=text(secondary,14,selected?0xC0FFFFFF:0xFF90A0B8);
            subView.setMaxLines(1);
            subView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            leftCol.addView(subView);
        }
        row.addView(leftCol,new LinearLayout.LayoutParams(0,-2,1f));
        row.setSoundEffectsEnabled(!muteSystem());

        if(toggle>0) {
            boolean on=toggle==1;
            FrameLayout track=new FrameLayout(this);
            track.setBackground(shapeRadius(on?accent():0x22FFFFFF,on?0:0x40FFFFFF,on?0:1,12));
            View thumb=new View(this);
            thumb.setBackground(shapeRadius(on?0xFF0D121B:0xE0FFFFFF,0,0,9));
            FrameLayout.LayoutParams tp=new FrameLayout.LayoutParams(px(16),px(16),Gravity.CENTER_VERTICAL|(on?Gravity.RIGHT:Gravity.LEFT));
            tp.leftMargin=px(3); tp.rightMargin=px(3);
            track.addView(thumb,tp);
            LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(px(40),px(22));
            sp.leftMargin=px(10);
            row.addView(track,sp);
        } else if(radio>0) {
            boolean checked=radio==1;
            FrameLayout ring=new FrameLayout(this);
            ring.setBackground(shapeRadius(checked?accent():0x00000000,checked?accent():0x60FFFFFF,2,10));
            if(checked) {
                View dot=new View(this);
                dot.setBackground(shapeRadius(0xFF0D121B,0,0,4));
                ring.addView(dot,new FrameLayout.LayoutParams(px(8),px(8),Gravity.CENTER));
            }
            LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(px(20),px(20));
            rp.leftMargin=px(10);
            row.addView(ring,rp);
        } else if(rightValue!=null) {
            TextView val=text(rightValue+(actionable?"  ›":""),16,selected?accent():0xFF98AEC5);
            val.setSingleLine(true);
            val.setEllipsize(android.text.TextUtils.TruncateAt.END);
            val.setMaxWidth(px(165));
            LinearLayout.LayoutParams vp=new LinearLayout.LayoutParams(-2,-2);
            vp.leftMargin=px(8);
            row.addView(val,vp);
        } else if(actionable) {
            TextView chev=text(external?"↗":"›",18,selected?accent():0x70FFFFFF);
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);
            cp.leftMargin=px(8);
            row.addView(chev,cp);
        }
        return row;
    }
    private void menu(String title,List<String> labels,List<Runnable> actions,Runnable back) {
        boolean sameMenu=title.equals(lastBladeTitle) && activeBlade!=null && activeBlade.isShowing();
        if(sameMenu && activeBladeList!=null && activeBladeAdapter!=null && activeBladeLabels!=null && activeBladeActions!=null) {
            bladeGeneration++;
            bladeBack=back;
            activeBladeLabels.clear();
            activeBladeLabels.addAll(labels);
            activeBladeActions.clear();
            activeBladeActions.addAll(actions);
            activeBladeAdapter.notifyDataSetChanged();
            return;
        }

        if(lastBladeTitle!=null && !lastBladeTitle.isEmpty() && activeBladeList!=null) {
            int sel=activeBladeList.getSelectedItemPosition();
            if(sel<0) sel=lastBladeSelection;
            int firstVis=activeBladeList.getFirstVisiblePosition();
            View selChild=(sel>=firstVis)?activeBladeList.getChildAt(sel-firstVis):null;
            int top=selChild!=null?selChild.getTop():0;
            menuScrollHistory.put(lastBladeTitle,new int[]{sel,top});
        }

        int targetIndex=-1;
        int targetTop=0;
        if(menuScrollHistory.containsKey(title)) {
            int[] hist=menuScrollHistory.get(title);
            if(hist!=null && hist.length>=2) {
                targetIndex=hist[0];
                targetTop=hist[1];
            }
        }

        LinearLayout box=createBladeContainer(title,back);
        ListView list=new ListView(this) {
            @Override public void playSoundEffect(int soundConstant) {
                if(muteSystem()) return;
                super.playSoundEffect(soundConstant);
            }
        };
        list.setSoundEffectsEnabled(!muteSystem());
        list.setDivider(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(px(5));
        list.setVerticalScrollBarEnabled(false);
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));

        final List<String> currentLabels=new ArrayList<>(labels);
        final List<Runnable> currentActions=new ArrayList<>(actions);
        activeBladeLabels=currentLabels;
        activeBladeActions=currentActions;

        final ArrayAdapter<String> adapter=new ArrayAdapter<String>(this,0,currentLabels) {
            @Override public boolean areAllItemsEnabled() { return false; }
            @Override public boolean isEnabled(int position) {
                return position>=0 && position<currentActions.size() && currentActions.get(position)!=null && !currentLabels.get(position).startsWith("§");
            }
            @Override public View getView(int position,View convert,ViewGroup parent) {
                boolean selected=list.isFocused() && list.getSelectedItemPosition()==position;
                boolean actionable=isEnabled(position);
                return buildMenuRow(currentLabels.get(position),selected,actionable);
            }
        };
        activeBladeAdapter=adapter;
        activeBladeList=list;
        list.setAdapter(adapter);

        final int[] prevSoundSel={-1};
        list.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> p,View v,int pos,long id) {
                if(prevSoundSel[0]>=0 && pos!=prevSoundSel[0]
                        && android.os.SystemClock.uptimeMillis()-lastUserNavMs<280L) {
                    if(("Home motion style".equals(title) || "All Apps motion style".equals(title))
                            && motionStyleRowIds!=null && pos>=0 && pos<motionStyleRowIds.size()) {
                        String hoveredMotion=motionStyleRowIds.get(pos);
                        if(hoveredMotion!=null) {
                            startMotionPreviewLoop("All Apps motion style".equals(title),hoveredMotion);
                        }
                    } else if("Treatment style".equals(title) && treatmentStyleRowIds!=null
                            && pos>=0 && pos<treatmentStyleRowIds.size()) {
                        String hoveredTreatment=treatmentStyleRowIds.get(pos);
                        if(hoveredTreatment!=null) {
                            overrideTreatmentStyle=hoveredTreatment;
                            overrideTreatmentIntensity=(!"none".equals(hoveredTreatment) && treatmentIntensity()==0)?55:-1;
                            syncTreatmentLayers();
                        }
                    }
                    if(sfx!=null) {
                        if("Sound profile".equals(title) && soundProfileRowIds!=null
                                && pos>=0 && pos<soundProfileRowIds.size()) {
                            String hoveredPack = soundProfileRowIds.get(pos);
                            if(hoveredPack!=null && !UiSoundEngine.PACK_NONE.equals(hoveredPack)) {
                                sfx.preview(hoveredPack, UiSoundEngine.roleFocus(), -1);
                            }
                        } else {
                            sfx.playFocus(v!=null?v:list,screenWidth,pos>prevSoundSel[0]?1:-1);
                        }
                    }
                }
                prevSoundSel[0]=pos;
                lastBladeSelection=pos; adapter.notifyDataSetChanged();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> p) { adapter.notifyDataSetChanged(); }
        });
        list.setOnFocusChangeListener((v,has)->adapter.notifyDataSetChanged());
        list.setOnItemClickListener((parent,view,position,id)->{
            if(position<0||position>=currentActions.size()||currentActions.get(position)==null)return;
            String rawLbl=currentLabels.get(position);
            if(sfx!=null && rawLbl!=null && !rawLbl.startsWith("UI sounds: ") && !rawLbl.startsWith("✓ ") && !rawLbl.startsWith("○ ")) {
                if(rawLbl.endsWith(": On") || rawLbl.endsWith(": Off") || rawLbl.endsWith(": On · paused")) {
                    sfx.playDetent(0.76f,rawLbl.endsWith(": Off")?85:25);
                } else {
                    sfx.playSelectAtPan(0.76f);
                }
            } else if(sfx!=null && rawLbl!=null && (rawLbl.startsWith("✓ ") || rawLbl.startsWith("○ ")) && !"Sound profile".equals(title)) {
                sfx.playSelectAtPan(0.76f);
            }
            lastBladeSelection=position;
            int before=bladeGeneration;
            currentActions.get(position).run();
            if(bladeGeneration==before && (rawLbl==null || (!rawLbl.startsWith("✓ ") && !rawLbl.startsWith("○ ") && !rawLbl.contains(": On") && !rawLbl.contains(": Off")))) {
                closeBlade();
            }
        });
        box.addView(list,new LinearLayout.LayoutParams(-1,0,1));

        int firstEnabled=0;
        for(int i=0;i<labels.size();i++) if(adapter.isEnabled(i)) { firstEnabled=i; break; }
        if(targetIndex<0 || targetIndex>=labels.size() || !adapter.isEnabled(targetIndex)) {
            targetIndex=(sameMenu && lastBladeSelection>=0 && lastBladeSelection<labels.size() && adapter.isEnabled(lastBladeSelection))
                    ?lastBladeSelection:firstEnabled;
        }
        lastBladeSelection=targetIndex;
        presentBladeView(title,box,back,list,!sameMenu);
        list.setSelection(targetIndex);
        if(targetIndex>=0 && menuScrollHistory.containsKey(title)) {
            final int ti=targetIndex;
            final int tp=targetTop;
            list.post(()->list.setSelectionFromTop(ti,tp));
        }
    }
    private void showBladePanel(String title,View body,String positiveLabel,Runnable onPositive,Runnable back,View focusTarget) {
        LinearLayout box=createBladeContainer(title,back);
        ScrollView scroll=scroll();
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(px(6),px(8),px(6),px(12));
        content.addView(body,new LinearLayout.LayoutParams(-1,-2));
        scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        box.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout footer=new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setClipChildren(false);
        footer.setClipToPadding(false);
        footer.setPadding(px(4),px(14),px(4),px(6));
        Button save=button(positiveLabel,()->{
            int before=bladeGeneration;
            if(onPositive!=null)onPositive.run();
            if(bladeGeneration==before)closeBlade();
        });
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(0,px(48),1f);
        sp.setMargins(px(4),px(4),px(4),px(4));
        footer.addView(save,sp);
        if(back!=null && onPositive!=null && !"Done".equals(positiveLabel)) {
            Button cancel=button("Cancel",back);
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,px(48),1f);
            cp.setMargins(px(6),px(4),px(4),px(4));
            footer.addView(cancel,cp);
        }
        box.addView(footer,new LinearLayout.LayoutParams(-1,-2));
        if(focusTarget!=null) {
            if(focusTarget.getId()==View.NO_ID) focusTarget.setId(View.generateViewId());
            focusTarget.setNextFocusDownId(save.getId());
            save.setNextFocusUpId(focusTarget.getId());
        }
        presentBladeView(title,box,back,focusTarget!=null?focusTarget:save,true);
    }
    private void info(String title,String message) { info(title,message,bladeBack); }
    private void info(String title,String message,Runnable back) {
        TextView body=text(message,20,0xEAFFFFFF);
        body.setLineSpacing(px(5),1f);
        body.setTextIsSelectable(false);
        showBladePanel(title,body,"Done",back,back,null);
    }
    private GradientDrawable shapeRadius(int color,int stroke,int width,int radius) {
        GradientDrawable drawable=new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(px(radius));
        if(width>0) drawable.setStroke(px(width),stroke);
        return drawable;
    }
    private String onOff(boolean value){return value?"On":"Off";}
    private boolean isAppLocked(String pkg) {
        return pkg != null && !store.value("app_pin." + pkg, "").isEmpty();
    }
    private String getAppPin(String pkg) {
        return store.value("app_pin." + pkg, "");
    }
    private void setAppPin(String pkg, String pin) {
        if(pin == null || pin.isEmpty()) store.remove("app_pin." + pkg);
        else store.set("app_pin." + pkg, pin);
        rebuildContentInPlace();
    }

    private void promptAppPin(String pkg, Runnable onAuthorized) {
        final String appLabel = name(pkg);
        final String targetPin = getAppPin(pkg);
        if (targetPin.isEmpty()) {
            if (onAuthorized != null) onAuthorized.run();
            return;
        }

        LinearLayout box = createBladeContainer("Enter PIN", this::closeBlade);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(px(4), px(2), px(4), px(14));

        int iconSz = px(44);
        ImageView iconView = new ImageView(this);
        AppCatalog.Artwork appArt = catalog != null ? catalog.artwork(pkg, true) : null;
        Drawable rawIcon = (appArt != null && appArt.drawable != null) ? appArt.drawable : (catalog != null ? catalog.artwork(pkg, false).drawable : null);
        if (rawIcon != null) {
            Drawable styled = IconStylingEngine.getStyledIcon(this, pkg, rawIcon, iconSz, iconSz, iconConfig(pkg));
            iconView.setImageDrawable(styled != null ? styled : rawIcon);
        }
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iconView.setClipToOutline(true);
        iconView.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                applyIconShapeOutline(view, outline);
            }
        });
        header.addView(iconView, new LinearLayout.LayoutParams(iconSz, iconSz));

        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.VERTICAL);
        meta.setPadding(px(14), 0, 0, 0);

        TextView titleView = text(appLabel, 20, foreground());
        titleView.setTypeface(medium);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        meta.addView(titleView, new LinearLayout.LayoutParams(-1, -2));

        final TextView subtitle = text("Locked · Enter 4-digit PIN", 14, muted());
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
        subLp.topMargin = px(3);
        meta.addView(subtitle, subLp);

        header.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));
        box.addView(header, new LinearLayout.LayoutParams(-1, -2));

        // 4 PIN Dot Indicators
        final LinearLayout dotsRow = new LinearLayout(this);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        final View[] dots = new View[4];
        int dotSize = px(20);
        for (int i = 0; i < 4; i++) {
            View dot = new View(this);
            dot.setBackground(shapeRadius(0x25FFFFFF, 0x55FFFFFF, 2, 99));
            LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(dotSize, dotSize);
            dp.leftMargin = px(10); dp.rightMargin = px(10);
            dots[i] = dot;
            dotsRow.addView(dot, dp);
        }
        LinearLayout.LayoutParams drp = new LinearLayout.LayoutParams(-1, -2);
        drp.topMargin = px(6);
        drp.bottomMargin = px(22);
        box.addView(dotsRow, drp);

        final StringBuilder entered = new StringBuilder();
        final boolean[] verifying = {false};
        final Button[] initialFocusBtn = {null};

        final Runnable updateDots = () -> {
            for (int i = 0; i < 4; i++) {
                if (i < entered.length()) {
                    dots[i].setBackground(shapeRadius(accent(), 0xFFFFFFFF, 1, 99));
                } else {
                    dots[i].setBackground(shapeRadius(0x25FFFFFF, 0x55FFFFFF, 2, 99));
                }
            }
        };

        final java.util.function.Consumer<String> appendDigit = digit -> {
            if (verifying[0] || entered.length() >= 4) return;
            entered.append(digit);
            updateDots.run();
            int idx = entered.length() - 1;
            if (idx >= 0 && idx < 4) {
                dots[idx].setScaleX(1.35f); dots[idx].setScaleY(1.35f);
                dots[idx].animate().scaleX(1f).scaleY(1f).setDuration(110).start();
            }
            if (entered.length() == 4) {
                verifying[0] = true;
                if (entered.toString().equals(targetPin)) {
                    if (sfx != null) sfx.playSelect(box, screenWidth);
                    for (View d : dots) d.setBackground(shapeRadius(0xFF4CAF50, 0xFF81C784, 1, 99));
                    subtitle.setTextColor(0xFF81C784);
                    subtitle.setText("Unlocked");
                    box.postDelayed(() -> {
                        closeBlade();
                        if (onAuthorized != null) onAuthorized.run();
                    }, 140);
                } else {
                    if (sfx != null) sfx.playBack();
                    subtitle.setTextColor(0xFFFF5252);
                    subtitle.setText("Incorrect PIN · Try again");
                    for (View d : dots) d.setBackground(shapeRadius(0xFFFF5252, 0xFFFF8A80, 2, 99));
                    dotsRow.animate().translationX(-px(14)).setDuration(45).withEndAction(() ->
                            dotsRow.animate().translationX(px(14)).setDuration(45).withEndAction(() ->
                                    dotsRow.animate().translationX(-px(8)).setDuration(40).withEndAction(() ->
                                            dotsRow.animate().translationX(px(8)).setDuration(40).withEndAction(() ->
                                                    dotsRow.animate().translationX(0).setDuration(30).start()))));
                    box.postDelayed(() -> {
                        entered.setLength(0);
                        subtitle.setTextColor(muted());
                        subtitle.setText("Locked · Enter 4-digit PIN");
                        updateDots.run();
                        verifying[0] = false;
                    }, 480);
                }
            }
        };

        final Runnable deleteDigit = () -> {
            if (verifying[0]) return;
            if (entered.length() > 0) {
                entered.deleteCharAt(entered.length() - 1);
                updateDots.run();
                if (sfx != null) sfx.playBack();
            }
        };

        LinearLayout keypad = new LinearLayout(this);
        keypad.setOrientation(LinearLayout.VERTICAL);
        keypad.setGravity(Gravity.CENTER);

        String[][] keys = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"⌫", "0", "Cancel"}
        };

        int btnW = px(96), btnH = px(52), btnMargin = px(4);
        Button[][] grid = new Button[4][3];
        for (int r = 0; r < keys.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            for (int c = 0; c < keys[r].length; c++) {
                final String k = keys[r][c];
                Button b;
                if ("⌫".equals(k)) {
                    b = button("⌫", deleteDigit);
                    b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(22));
                    b.setPadding(0, 0, 0, 0);
                } else if ("Cancel".equals(k)) {
                    b = button("Cancel", this::closeBlade);
                    b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(16));
                    b.setPadding(px(4), 0, px(4), 0);
                    b.setTextColor(muted());
                } else {
                    b = button(k, () -> appendDigit.accept(k));
                    b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(24));
                    b.setPadding(0, 0, 0, 0);
                }
                b.setSingleLine(true);
                b.setMaxLines(1);
                b.setGravity(Gravity.CENTER);
                grid[r][c] = b;
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(btnW, btnH);
                bp.setMargins(btnMargin, btnMargin, btnMargin, btnMargin);
                row.addView(b, bp);
                if (r == 0 && c == 0) initialFocusBtn[0] = b;
            }
            keypad.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }

        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 3; c++) {
                Button b = grid[r][c];
                if (c > 0) b.setNextFocusLeftId(grid[r][c - 1].getId());
                if (c < 2) b.setNextFocusRightId(grid[r][c + 1].getId());
                if (r > 0) b.setNextFocusUpId(grid[r - 1][c].getId());
                if (r < 3) b.setNextFocusDownId(grid[r + 1][c].getId());
            }
        }
        box.addView(keypad, new LinearLayout.LayoutParams(-1, -2));

        presentBladeView("Enter PIN", box, this::closeBlade, initialFocusBtn[0], true);

        if (activeBlade != null) {
            activeBlade.setOnKeyListener((d, code, event) -> {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) {
                        appendDigit.accept(String.valueOf(code - KeyEvent.KEYCODE_0));
                        return true;
                    }
                    if (code >= KeyEvent.KEYCODE_NUMPAD_0 && code <= KeyEvent.KEYCODE_NUMPAD_9) {
                        appendDigit.accept(String.valueOf(code - KeyEvent.KEYCODE_NUMPAD_0));
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_DEL) {
                        deleteDigit.run();
                        return true;
                    }
                }
                if (code == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                    closeBlade();
                    return true;
                }
                return false;
            });
        }
    }

    private void promptSetAppPin(String pkg, boolean isNewPin, Runnable onFinished) {
        final String appLabel = name(pkg);
        final String bladeTitle = isNewPin ? "Lock App" : "Change PIN";
        Runnable backAction = onFinished != null ? onFinished : this::closeBlade;

        LinearLayout box = createBladeContainer(bladeTitle, backAction);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(px(4), px(2), px(4), px(14));

        int iconSz = px(44);
        ImageView iconView = new ImageView(this);
        AppCatalog.Artwork appArt = catalog != null ? catalog.artwork(pkg, true) : null;
        Drawable rawIcon = (appArt != null && appArt.drawable != null) ? appArt.drawable : (catalog != null ? catalog.artwork(pkg, false).drawable : null);
        if (rawIcon != null) {
            Drawable styled = IconStylingEngine.getStyledIcon(this, pkg, rawIcon, iconSz, iconSz, iconConfig(pkg));
            iconView.setImageDrawable(styled != null ? styled : rawIcon);
        }
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iconView.setClipToOutline(true);
        iconView.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                applyIconShapeOutline(view, outline);
            }
        });
        header.addView(iconView, new LinearLayout.LayoutParams(iconSz, iconSz));

        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.VERTICAL);
        meta.setPadding(px(14), 0, 0, 0);

        TextView titleView = text(appLabel, 20, foreground());
        titleView.setTypeface(medium);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        meta.addView(titleView, new LinearLayout.LayoutParams(-1, -2));

        final TextView subtitle = text(isNewPin ? "Choose 4-digit PIN" : "New 4-digit PIN", 14, muted());
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
        subLp.topMargin = px(3);
        meta.addView(subtitle, subLp);

        header.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));
        box.addView(header, new LinearLayout.LayoutParams(-1, -2));

        // 4 PIN Dot Indicators
        final LinearLayout dotsRow = new LinearLayout(this);
        dotsRow.setOrientation(LinearLayout.HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        final View[] dots = new View[4];
        int dotSize = px(20);
        for (int i = 0; i < 4; i++) {
            View dot = new View(this);
            dot.setBackground(shapeRadius(0x25FFFFFF, 0x55FFFFFF, 2, 99));
            LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(dotSize, dotSize);
            dp.leftMargin = px(10); dp.rightMargin = px(10);
            dots[i] = dot;
            dotsRow.addView(dot, dp);
        }
        LinearLayout.LayoutParams drp = new LinearLayout.LayoutParams(-1, -2);
        drp.topMargin = px(6);
        drp.bottomMargin = px(22);
        box.addView(dotsRow, drp);

        final StringBuilder entered = new StringBuilder();
        final String[] firstPin = {null};
        final boolean[] verifying = {false};
        final Button[] initialFocusBtn = {null};

        final Runnable updateDots = () -> {
            for (int i = 0; i < 4; i++) {
                if (i < entered.length()) {
                    dots[i].setBackground(shapeRadius(accent(), 0xFFFFFFFF, 1, 99));
                } else {
                    dots[i].setBackground(shapeRadius(0x25FFFFFF, 0x55FFFFFF, 2, 99));
                }
            }
        };

        final java.util.function.Consumer<String> appendDigit = digit -> {
            if (verifying[0] || entered.length() >= 4) return;
            entered.append(digit);
            updateDots.run();
            int idx = entered.length() - 1;
            if (idx >= 0 && idx < 4) {
                dots[idx].setScaleX(1.35f); dots[idx].setScaleY(1.35f);
                dots[idx].animate().scaleX(1f).scaleY(1f).setDuration(110).start();
            }
            if (entered.length() == 4) {
                verifying[0] = true;
                if (firstPin[0] == null) {
                    firstPin[0] = entered.toString();
                    if (sfx != null) sfx.playDetent(0.5f, 75);
                    for (View d : dots) d.setBackground(shapeRadius(0xFF4FC3F7, 0xFFFFFFFF, 1, 99));
                    subtitle.setTextColor(accent());
                    subtitle.setText("Confirm PIN · Re-enter");
                    box.postDelayed(() -> {
                        entered.setLength(0);
                        updateDots.run();
                        verifying[0] = false;
                    }, 220);
                } else {
                    if (entered.toString().equals(firstPin[0])) {
                        if (sfx != null) sfx.playSelect(box, screenWidth);
                        for (View d : dots) d.setBackground(shapeRadius(0xFF4CAF50, 0xFF81C784, 1, 99));
                        subtitle.setTextColor(0xFF81C784);
                        subtitle.setText("PIN Saved!");
                        setAppPin(pkg, entered.toString());
                        toast(appLabel + " locked");
                        box.postDelayed(() -> {
                            if (onFinished != null) onFinished.run();
                            else closeBlade();
                        }, 250);
                    } else {
                        if (sfx != null) sfx.playBack();
                        subtitle.setTextColor(0xFFFF5252);
                        subtitle.setText("PINs didn't match · Enter PIN");
                        for (View d : dots) d.setBackground(shapeRadius(0xFFFF5252, 0xFFFF8A80, 2, 99));
                        dotsRow.animate().translationX(-px(14)).setDuration(45).withEndAction(() ->
                                dotsRow.animate().translationX(px(14)).setDuration(45).withEndAction(() ->
                                        dotsRow.animate().translationX(-px(8)).setDuration(40).withEndAction(() ->
                                                dotsRow.animate().translationX(px(8)).setDuration(40).withEndAction(() ->
                                                        dotsRow.animate().translationX(0).setDuration(30).start()))));
                        box.postDelayed(() -> {
                            firstPin[0] = null;
                            entered.setLength(0);
                            subtitle.setTextColor(muted());
                            subtitle.setText(isNewPin ? "Choose 4-digit PIN" : "New 4-digit PIN");
                            updateDots.run();
                            verifying[0] = false;
                        }, 480);
                    }
                }
            }
        };

        final Runnable deleteDigit = () -> {
            if (verifying[0]) return;
            if (entered.length() > 0) {
                entered.deleteCharAt(entered.length() - 1);
                updateDots.run();
                if (sfx != null) sfx.playBack();
            }
        };

        LinearLayout keypad = new LinearLayout(this);
        keypad.setOrientation(LinearLayout.VERTICAL);
        keypad.setGravity(Gravity.CENTER);

        String[][] keys = {
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {"⌫", "0", "Cancel"}
        };

        int btnW = px(96), btnH = px(52), btnMargin = px(4);
        Button[][] grid = new Button[4][3];
        for (int r = 0; r < keys.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            for (int c = 0; c < keys[r].length; c++) {
                final String k = keys[r][c];
                Button b;
                if ("⌫".equals(k)) {
                    b = button("⌫", deleteDigit);
                    b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(22));
                    b.setPadding(0, 0, 0, 0);
                } else if ("Cancel".equals(k)) {
                    b = button("Cancel", backAction);
                    b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(16));
                    b.setPadding(px(4), 0, px(4), 0);
                    b.setTextColor(muted());
                } else {
                    b = button(k, () -> appendDigit.accept(k));
                    b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(24));
                    b.setPadding(0, 0, 0, 0);
                }
                b.setSingleLine(true);
                b.setMaxLines(1);
                b.setGravity(Gravity.CENTER);
                grid[r][c] = b;
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(btnW, btnH);
                bp.setMargins(btnMargin, btnMargin, btnMargin, btnMargin);
                row.addView(b, bp);
                if (r == 0 && c == 0) initialFocusBtn[0] = b;
            }
            keypad.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }

        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 3; c++) {
                Button b = grid[r][c];
                if (c > 0) b.setNextFocusLeftId(grid[r][c - 1].getId());
                if (c < 2) b.setNextFocusRightId(grid[r][c + 1].getId());
                if (r > 0) b.setNextFocusUpId(grid[r - 1][c].getId());
                if (r < 3) b.setNextFocusDownId(grid[r + 1][c].getId());
            }
        }
        box.addView(keypad, new LinearLayout.LayoutParams(-1, -2));

        presentBladeView(bladeTitle, box, backAction, initialFocusBtn[0], true);

        if (activeBlade != null) {
            activeBlade.setOnKeyListener((d, code, event) -> {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) {
                        appendDigit.accept(String.valueOf(code - KeyEvent.KEYCODE_0));
                        return true;
                    }
                    if (code >= KeyEvent.KEYCODE_NUMPAD_0 && code <= KeyEvent.KEYCODE_NUMPAD_9) {
                        appendDigit.accept(String.valueOf(code - KeyEvent.KEYCODE_NUMPAD_0));
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_DEL) {
                        deleteDigit.run();
                        return true;
                    }
                }
                if (code == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                    backAction.run();
                    return true;
                }
                return false;
            });
        }
    }

    private void launch(String pkg) {
        if (isAppLocked(pkg)) {
            promptAppPin(pkg, () -> doLaunch(pkg));
            return;
        }
        doLaunch(pkg);
    }
    private void doLaunch(String pkg) {
        if(sfx!=null) sfx.playSelect(views.get(pkg),screenWidth);
        Intent intent=catalog.launch(pkg);
        if(intent==null){toast("This app is no longer available");dirty=true;return;}
        try{startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));store.recent(pkg);}
        catch(Exception e){toast("This app could not be opened");}
    }
    private void openTitle(RecommendationRepository.Item item) {
        if (item != null && item.source != null && isAppLocked(item.source)) {
            promptAppPin(item.source, () -> doOpenTitle(item));
            return;
        }
        doOpenTitle(item);
    }
    private void doOpenTitle(RecommendationRepository.Item item) {
        if(sfx!=null) sfx.playSelect(getCurrentFocus(),screenWidth);
        Intent intent=item.intent();
        if(intent==null){toast("This title has no supported app link");return;}
        try{startActivity(intent);store.recent(item.source);}
        catch(Exception e){toast("This app could not open that title. Open the app instead.");}
    }
    private void startSafely(Intent intent) {
        try{startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception e){toast("This action is not available on this TV");}
    }
    private List<TvInputInfo> hdmiInputs() {
        List<TvInputInfo> result=new ArrayList<>();TvInputManager manager=(TvInputManager)getSystemService(TV_INPUT_SERVICE);
        if(manager==null)return result;
        for(TvInputInfo input:manager.getTvInputList())if(input.getType()==TvInputInfo.TYPE_HDMI&&input.getParentId()==null
                &&store.flag("input."+input.getId(),!input.isHidden(this)))result.add(input);
        Collections.sort(result,(a,b)->a.getId().compareTo(b.getId()));
        return result.size()>4?new ArrayList<>(result.subList(0,4)):result;
    }
    private String inputName(TvInputInfo input) {
        CharSequence custom=input.loadCustomLabel(this);if(custom!=null&&custom.length()>0)return custom.toString();
        CharSequence original=input.loadLabel(this);return original==null?"HDMI":original.toString();
    }
    private void openInput(String id) {
        Intent view=new Intent(Intent.ACTION_VIEW,TvContract.buildChannelUriForPassthroughInput(id));
        String[][] players={{"com.tcl.tv","com.tcl.tv.TVActivity"},{"com.android.tv","com.android.tv.MainActivity"},{"com.droidlogic.tv","com.droidlogic.tv.TvActivity"},{"com.droidlogic.android.tv","com.android.tv.TvActivity"}};
        for(String[] player:players) {
            Intent explicit=new Intent(view).setClassName(player[0],player[1]);
            if(explicit.resolveActivity(getPackageManager())==null)continue;
            try{startActivity(explicit);return;}catch(Exception ignored){}
        }
        startSafely(view);
    }
    private TextView text(String value,float size,int color) {
        TextView view=new TextView(this);view.setTypeface(regular);view.setText(value);view.setTextColor(color);
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(size));return view;
    }
    private Button button(String label,Runnable action) {
        Button button=new Button(this);
        button.setSoundEffectsEnabled(!muteSystem());
        button.setTypeface(medium);button.setText(label);button.setAllCaps(false);button.setTextColor(foreground());
        button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(22));button.setPadding(px(14),0,px(14),0);
        button.setBackground(glassControlDrawable(button,false,16f,accent(),false,false));button.setId(View.generateViewId());
        button.setFocusableInTouchMode(true);
        button.setOnFocusChangeListener((v,has)->{
            button.setBackground(glassControlDrawable(button,has,16f,accent(),false,false));
            button.animate().scaleX(has&&!instantFocus()?1.025f:1f).scaleY(has&&!instantFocus()?1.025f:1f).setDuration(focusDuration(130)).start();
        });
        button.setOnClickListener(v->{
            boolean auditionPad="Focus Tap".equals(label)||"Select Bloom".equals(label)||"Menu Glide".equals(label)||"Back Settle".equals(label);
            if(sfx!=null && !auditionPad) {
                if("Cancel".equals(label)) sfx.playBack();
                else sfx.playSelect(button,screenWidth);
            }
            action.run();
        });return button;
    }
    private GradientDrawable shape(int color,int stroke,int width) {
        GradientDrawable drawable=new GradientDrawable();drawable.setColor(color);drawable.setCornerRadius(px(22));
        if(width>0)drawable.setStroke(px(width),stroke);return drawable;
    }
    private Drawable homeIconDrawable(Drawable original) {
        if(original==null)return null;
        try {
            int w=Math.max(1,original.getIntrinsicWidth()),h=Math.max(1,original.getIntrinsicHeight());
            float scale=Math.min(1f,512f/Math.max(w,h));w=Math.max(1,Math.round(w*scale));h=Math.max(1,Math.round(h*scale));
            android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Rect bounds=new android.graphics.Rect(original.getBounds());
            try {original.setBounds(0,0,w,h);original.draw(new android.graphics.Canvas(bitmap));}
            finally {original.setBounds(bounds);}
            int left=w,top=h,right=-1,bottom=-1;
            int[] pixels=new int[w*h];bitmap.getPixels(pixels,0,w,0,0,w,h);
            for(int y=0;y<h;y++)for(int x=0;x<w;x++)if((pixels[y*w+x]>>>24)>16) {
                left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=Math.max(bottom,y);
            }
            if(right>=left&&bottom>=top)bitmap=android.graphics.Bitmap.createBitmap(bitmap,left,top,right-left+1,bottom-top+1);
            return new android.graphics.drawable.BitmapDrawable(getResources(),bitmap);
        } catch(Exception|OutOfMemoryError error) {return original;}
    }
    private Drawable fitDrawable(Drawable original,int width,int height) {
        try {
            android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(width,height,android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas=new android.graphics.Canvas(bitmap);
            int w=Math.max(1,original.getIntrinsicWidth()),h=Math.max(1,original.getIntrinsicHeight());
            float ratio=Math.max((float)width/w,(float)height/h);
            int dw=Math.round(w*ratio),dh=Math.round(h*ratio);
            android.graphics.Rect bounds=new android.graphics.Rect(original.getBounds());
            original.setBounds((width-dw)/2,(height-dh)/2,(width+dw)/2,(height+dh)/2);
            original.draw(canvas);original.setBounds(bounds);
            return new android.graphics.drawable.BitmapDrawable(getResources(),bitmap);
        } catch(Exception|OutOfMemoryError error) {return new android.graphics.drawable.ColorDrawable(0xFF26374C);}
    }
    private ScrollView scroll() {
        ScrollView view=new ScrollView(this) {
            @Override public boolean executeKeyEvent(KeyEvent event) {
                int key=event.getKeyCode();
                if((this==homeScroll || this==drawerScroll) && (key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN)) {
                    // A vertical press changes sections or stays put; it never pans behind stationary focus.
                    if(event.getAction()==KeyEvent.ACTION_DOWN) {
                        View focused=findFocus();
                        int direction=key==KeyEvent.KEYCODE_DPAD_UP?View.FOCUS_UP:View.FOCUS_DOWN;
                        View next=focused!=null?focused.focusSearch(direction):null;
                        View ancestor=next;
                        while(ancestor!=null && ancestor!=this)
                            ancestor=ancestor.getParent() instanceof View?(View)ancestor.getParent():null;
                        if(next!=null && next!=focused && ancestor==this) {
                            next.requestFocus(direction);
                        } else if(direction==View.FOCUS_UP) {
                            if(this==homeScroll) {
                                if(glanceWidget!=null && glanceWidget.getVisibility()==View.VISIBLE) glanceWidget.requestFocus();
                                else if(!topPillViews.isEmpty()) {
                                    int targetPill = 0;
                                    if(focused != null) {
                                        for(List<View> r : appRows) {
                                            int idx = r.indexOf(focused);
                                            if(idx >= 0) {
                                                targetPill = Math.min(topPillViews.size() - 1, Math.round((float) idx / Math.max(1, r.size() - 1) * (topPillViews.size() - 1)));
                                                break;
                                            }
                                        }
                                    }
                                    topPillViews.get(targetPill).requestFocus();
                                }
                            } else if(this==drawerScroll && views.get("search")!=null) {
                                views.get("search").requestFocus();
                            }
                        }
                    }
                    return true;
                }
                return super.executeKeyEvent(event);
            }
            @Override public void requestChildFocus(View child,View focused) {
                super.requestChildFocus(child,focused);
                if(this==homeScroll)post(()->{if(this==homeScroll)positionHomeSection(focused);});
                else if(this==drawerScroll) {
                    if(getHeight()>0) centerDrawerChild(focused);
                    else post(()->{if(this==drawerScroll)centerDrawerChild(focused);});
                }
            }
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(android.graphics.Rect rect) {
                return (this==homeScroll||this==drawerScroll)?0:super.computeScrollDeltaToGetChildRectOnScreen(rect);
            }
            @Override public boolean requestChildRectangleOnScreen(View child,android.graphics.Rect rect,boolean immediate) {
                return (this==homeScroll||this==drawerScroll)?false:super.requestChildRectangleOnScreen(child,rect,immediate);
            }
            @Override public void playSoundEffect(int soundConstant) {
                if(muteSystem()) return;
                super.playSoundEffect(soundConstant);
            }
            @Override protected void onScrollChanged(int l,int t,int oldl,int oldt) {
                super.onScrollChanged(l,t,oldl,oldt);
                if(t!=oldt && glassRefractionEnabled()) refreshGlassSurfaces();
            }
        };
        view.setSoundEffectsEnabled(!muteSystem());
        view.setFillViewport(false);view.setClipToPadding(false);
        view.setClipChildren(false);
        view.setVerticalFadingEdgeEnabled(false);
        view.setVerticalScrollBarEnabled(false);view.setOverScrollMode(View.OVER_SCROLL_NEVER);return view;
    }
    private FrameLayout.LayoutParams at(int x,int y,int width,int height) {
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(width,height);params.leftMargin=x;params.topMargin=y;return params;
    }
    private void hideKeyboard(){View focus=getCurrentFocus();if(focus!=null)((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focus.getWindowToken(),0);}
    private void toast(String message){Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
}

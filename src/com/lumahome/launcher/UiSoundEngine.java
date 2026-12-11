package com.lumahome.launcher;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.SystemClock;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Zero-asset synthesized acoustic Micro-Sound Engine ("Haptics-for-Ears").
 * Synthesizes 20 distinct physical-modeling 44.1kHz 16-bit PCM micro-sound profiles
 * (plus None/Silent) into SoundPool's native FastMixer with LRU memory management,
 * sub-12ms polyphonic playback, spatial TV stereo panning, and melodic glide contours.
 */
final class UiSoundEngine {
    static final String PACK_NONE = "none";

    static final String[] PACK_IDS = {
            "none",
            "glass", "ice", "ceramic", "prism",
            "wood", "bamboo", "kalimba", "harp", "pebble",
            "pulse", "mechanical", "horology", "shutter",
            "console", "rhodes", "analog", "arcade",
            "dew", "temple", "sonar"
    };

    /**
     * Grouped menu catalog for TV Settings & Phone Studio.
     * Rows starting with '§' are section headers; others are {id, displayName, description}.
     */
    static final String[][] PROFILE_CATALOG = {
            {"§SILENT", "", ""},
            {"none", "None (Silent)", "Disable all launcher UI sound effects"},
            {"§CRYSTAL & GLASS", "", ""},
            {"glass", "Liquid glass", "Crisp frosted crystal taps"},
            {"ice", "Arctic frost", "Delicate shimmering high-ice crystal sparkle"},
            {"ceramic", "Porcelain", "Smooth resonant fine-china & ceramic pings"},
            {"prism", "Prism chime", "Airy harmonic glass chord blooms"},
            {"§ORGANIC & WOOD", "", ""},
            {"wood", "Warm wood", "Organic rosewood marimba mallet (Default)"},
            {"bamboo", "Bamboo", "Hollow Japanese bamboo clacks"},
            {"kalimba", "Kalimba", "Plucked African thumb-piano tines"},
            {"harp", "Silk harp", "Warm plucked nylon & studio harp strings"},
            {"pebble", "River stone", "Dry polished river-pebble acoustic clinks"},
            {"§TACTILE & MECHANICAL", "", ""},
            {"pulse", "Velvet pulse", "Deep tactile cinema thock"},
            {"mechanical", "Tactile switch", "Crisp lubed mechanical keycap thock"},
            {"horology", "Swiss crown", "Precision mechanical watch bezel ticks"},
            {"shutter", "Leica shutter", "Refined matte camera dial & leaf clicks"},
            {"§CONSOLE & SYNTH", "", ""},
            {"console", "Living room", "Sleek next-gen console air-pop & harmonic bloom"},
            {"rhodes", "Velvet keys", "Warm vintage electric-piano Rhodes tines"},
            {"analog", "Analog warmth", "Soft lo-fi polyphonic synth pulses"},
            {"arcade", "Micro retro", "Playful refined 8-bit chiptune micro-blips"},
            {"§ZEN & AMBIENT", "", ""},
            {"dew", "Dewdrop", "Zen water-drop harmonics"},
            {"temple", "Bronze bowl", "Warm Tibetan singing-bowl harmonic hums"},
            {"sonar", "Deep aurora", "Sub-warm cosmic sonar & airy pings"}
    };

    private static final int SR = 44100;
    private static final int MAX_LOADED_PACKS = 8;

    private static final int ROLE_FOCUS = 0;
    private static final int ROLE_SELECT = 1;
    private static final int ROLE_BACK = 2;
    private static final int ROLE_BLADE = 3;
    private static final int ROLE_DETENT = 4;
    private static final int ROLE_COUNT = 5;

    private static final class PendingPlay {
        final String packId;
        final int role;
        final float left;
        final float right;
        final float rate;
        final long expiresMs;

        PendingPlay(String packId, int role, float left, float right, float rate, long expiresMs) {
            this.packId = packId;
            this.role = role;
            this.left = left;
            this.right = right;
            this.rate = rate;
            this.expiresMs = expiresMs;
        }
    }

    private final Context context;
    private final LauncherStore store;
    private final SoundPool pool;
    private final Object lock = new Object();
    private final LinkedHashMap<String, int[]> soundIds = new LinkedHashMap<>(16, 0.75f, true);
    private final Map<Integer, Boolean> loadedSampleIds = new ConcurrentHashMap<>();
    private final Map<String, Boolean> loadingPacks = new ConcurrentHashMap<>();
    private final ExecutorService initWorker = Executors.newSingleThreadExecutor();
    private final int[] tmpLoc = new int[2];

    private volatile PendingPlay pendingPlay;
    private volatile boolean closed;
    private long lastFocusPlayMs;
    private long lastDetentPlayMs;
    private int glideStep;

    UiSoundEngine(Context context, LauncherStore store) {
        this.context = context.getApplicationContext();
        this.store = store;
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        this.pool = new SoundPool.Builder()
                .setMaxStreams(6)
                .setAudioAttributes(attrs)
                .build();
        this.pool.setOnLoadCompleteListener((soundPool, sampleId, status) -> {
            if (closed || status != 0) return;
            loadedSampleIds.put(sampleId, Boolean.TRUE);
            PendingPlay p = pendingPlay;
            if (p != null && SystemClock.uptimeMillis() <= p.expiresMs) {
                int targetSid = getSoundIdLocked(p.packId, p.role);
                if (targetSid == sampleId) {
                    pendingPlay = null;
                    try {
                        pool.play(sampleId, Math.min(1f, p.left), Math.min(1f, p.right), 1, 0, p.rate);
                    } catch (Exception ignored) {}
                }
            }
        });
        String initial = rawPack();
        if (!PACK_NONE.equals(initial)) {
            requestLoadPack(initial);
        }
    }

    boolean enabled() {
        return store.flag("ui_sounds_enabled", true) && !PACK_NONE.equals(rawPack());
    }

    private String rawPack() {
        String p = store.value("ui_sounds_pack", "wood");
        for (String id : PACK_IDS) if (id.equals(p)) return p;
        return "wood";
    }

    String pack() {
        if (!store.flag("ui_sounds_enabled", true)) return PACK_NONE;
        return rawPack();
    }

    String packName() {
        return packNameFor(pack());
    }

    static String packNameFor(String id) {
        if (id == null) return "Warm wood";
        for (String[] row : PROFILE_CATALOG) {
            if (id.equals(row[0])) return row[1];
        }
        return "Warm wood";
    }

    static String lastAudiblePack(LauncherStore store) {
        if (store == null) return "wood";
        String last = store.value("ui_sounds_last_pack", "wood");
        if (PACK_NONE.equals(last)) return "wood";
        for (String id : PACK_IDS) {
            if (id.equals(last)) return last;
        }
        return "wood";
    }

    int volumePct() {
        return Math.max(10, Math.min(100, store.number("ui_sounds_volume", 65)));
    }

    String summary() {
        if (!enabled()) return "None (Silent)";
        return packName() + " · " + volumePct() + "%";
    }

    void playFocus(View target, int screenWidth, int direction) {
        String activePack = pack();
        if (PACK_NONE.equals(activePack)) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastFocusPlayMs < 34L) return;

        float rate = 1.0f;
        boolean kinetic = store.flag("focus_kinetic_momentum", true);
        if (store.flag("ui_sounds_pitch", true)) {
            if (now - lastFocusPlayMs < 360L) {
                int maxStep = kinetic ? 6 : 4;
                glideStep = Math.max(-maxStep, Math.min(maxStep, glideStep + (direction >= 0 ? 1 : -1)));
            } else {
                glideStep = 0;
            }
            rate = 1.0f + glideStep * (kinetic ? 0.024f : 0.016f);
        } else {
            glideStep = 0;
        }
        lastFocusPlayMs = now;
        playInternal(activePack, ROLE_FOCUS, computePan(target, screenWidth), rate, 0.36f, -1);
    }

    void playSelect(View target, int screenWidth) {
        String activePack = pack();
        if (PACK_NONE.equals(activePack)) return;
        glideStep = 0;
        playInternal(activePack, ROLE_SELECT, computePan(target, screenWidth), 1.0f, 0.44f, -1);
    }

    void playSelectAtPan(float pan01) {
        String activePack = pack();
        if (PACK_NONE.equals(activePack)) return;
        glideStep = 0;
        playInternal(activePack, ROLE_SELECT, pan01, 1.0f, 0.44f, -1);
    }

    void playBack() {
        if (!enabled()) return;
        glideStep = 0;
        playInternal(pack(), ROLE_BACK, 0.5f, 1.0f, 0.38f, -1);
    }

    void playBladeOpen() {
        if (!enabled()) return;
        glideStep = 0;
        playInternal(pack(), ROLE_BLADE, 0.72f, 1.0f, 0.40f, -1);
    }

    void playDetent(float pan01, int stepPct) {
        if (!enabled() || !store.flag("ui_sounds_detents", true)) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastDetentPlayMs < 26L) return;
        lastDetentPlayMs = now;
        float rate = 1.0f;
        if (stepPct >= 0 && store.flag("ui_sounds_pitch", true)) {
            rate = 0.94f + Math.max(0f, Math.min(1f, stepPct / 100f)) * 0.14f;
        }
        playInternal(pack(), ROLE_DETENT, pan01, rate, 0.30f, -1);
    }

    /** Plays a sound unconditionally for Settings preview buttons/sliders even if toggled off. */
    void preview(String packId, int role, int overrideVolPct) {
        if (closed || packId == null || PACK_NONE.equals(packId)) return;
        float baseGain = role == ROLE_SELECT ? 0.44f : role == ROLE_BLADE ? 0.40f
                : role == ROLE_BACK ? 0.38f : role == ROLE_DETENT ? 0.30f : 0.36f;
        playInternal(packId, role, 0.65f, 1.0f, baseGain, overrideVolPct);
    }

    static int roleFocus() { return ROLE_FOCUS; }
    static int roleSelect() { return ROLE_SELECT; }
    static int roleBack() { return ROLE_BACK; }
    static int roleBlade() { return ROLE_BLADE; }
    static int roleDetent() { return ROLE_DETENT; }

    void close() {
        closed = true;
        pendingPlay = null;
        initWorker.shutdownNow();
        try { pool.release(); } catch (Exception ignored) {}
    }

    private float computePan(View target, int screenWidth) {
        if (target == null || screenWidth <= 0) return 0.5f;
        try {
            target.getLocationOnScreen(tmpLoc);
            float cx = tmpLoc[0] + target.getWidth() * 0.5f;
            return Math.max(0f, Math.min(1f, cx / screenWidth));
        } catch (Exception e) {
            return 0.5f;
        }
    }

    private int getSoundIdLocked(String packId, int role) {
        synchronized (lock) {
            int[] ids = soundIds.get(packId);
            if (ids == null || role < 0 || role >= ids.length) return 0;
            return ids[role];
        }
    }

    private void playInternal(String packId, int role, float pan01, float rate, float maxGain, int overrideVol) {
        if (closed || packId == null || PACK_NONE.equals(packId)) return;

        int vPct = overrideVol >= 0 ? overrideVol : volumePct();
        float norm = Math.max(0.05f, Math.min(1f, vPct / 100f));
        float gain = (float) Math.pow(norm, 1.55) * maxGain;

        float left = gain;
        float right = gain;
        if (store.flag("ui_sounds_spatial", true)) {
            float centered = (Math.max(0f, Math.min(1f, pan01)) - 0.5f) * 2f;
            left = gain * (1f - 0.28f * centered);
            right = gain * (1f + 0.28f * centered);
        }
        float clampedRate = Math.max(0.8f, Math.min(1.25f, rate));

        int sid = getSoundIdLocked(packId, role);
        if (sid != 0 && Boolean.TRUE.equals(loadedSampleIds.get(sid))) {
            try {
                pool.play(sid, Math.min(1f, left), Math.min(1f, right), 1, 0, clampedRate);
            } catch (Exception ignored) {}
            return;
        }

        pendingPlay = new PendingPlay(packId, role, left, right, clampedRate, SystemClock.uptimeMillis() + 650L);
        if (sid == 0) {
            requestLoadPack(packId);
        }
    }

    private void requestLoadPack(String packId) {
        if (closed || packId == null || PACK_NONE.equals(packId)) return;
        synchronized (lock) {
            if (soundIds.containsKey(packId)) return;
        }
        if (loadingPacks.putIfAbsent(packId, Boolean.TRUE) != null) return;
        try {
            initWorker.execute(() -> {
                try {
                    loadPackBlocking(packId);
                } finally {
                    loadingPacks.remove(packId);
                }
            });
        } catch (Exception ignored) {
            loadingPacks.remove(packId);
        }
    }

    private void loadPackBlocking(String packId) {
        if (closed) return;
        try {
            File dir = new File(context.getCacheDir(), "luma_sfx_v2");
            if (!dir.exists()) dir.mkdirs();
            int[] ids = new int[ROLE_COUNT];
            synchronized (lock) {
                if (closed) return;
                soundIds.put(packId, ids);
            }
            for (int r = 0; r < ROLE_COUNT; r++) {
                if (closed) return;
                File wav = new File(dir, packId + "_" + r + ".wav");
                if (!wav.exists() || wav.length() < 64) {
                    short[] pcm = synthesize(packId, r);
                    writeWav(wav, pcm);
                }
                int sid = pool.load(wav.getAbsolutePath(), 1);
                synchronized (lock) {
                    ids[r] = sid;
                }
            }
            java.util.List<Integer> toUnload;
            synchronized (lock) {
                if (closed) return;
                toUnload = evictExcessPacksLocked(packId);
            }
            for (int sid : toUnload) {
                try { pool.unload(sid); } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    private java.util.List<Integer> evictExcessPacksLocked(String keepPack) {
        java.util.List<Integer> toUnload = new java.util.ArrayList<>();
        String activePack = rawPack();
        while (soundIds.size() > MAX_LOADED_PACKS) {
            String victim = null;
            for (Iterator<String> it = soundIds.keySet().iterator(); it.hasNext(); ) {
                String k = it.next();
                if (!k.equals(keepPack) && !k.equals(activePack)) {
                    victim = k;
                    break;
                }
            }
            if (victim == null) break;
            int[] oldIds = soundIds.remove(victim);
            if (oldIds != null) {
                for (int sid : oldIds) {
                    if (sid != 0) {
                        loadedSampleIds.remove(sid);
                        toUnload.add(sid);
                    }
                }
            }
        }
        return toUnload;
    }

    private static short[] synthesize(String pack, int role) {
        int durMs;
        switch (role) {
            case ROLE_SELECT: durMs = 135; break;
            case ROLE_BACK:   durMs = 96;  break;
            case ROLE_BLADE:  durMs = 116; break;
            case ROLE_DETENT: durMs = 26;  break;
            default:          durMs = 48;  break;
        }
        int n = (SR * durMs) / 1000;
        float[] buf = new float[n];

        switch (pack) {
            case "wood":       synthWood(buf, role); break;
            case "pulse":      synthPulse(buf, role); break;
            case "dew":        synthDew(buf, role); break;
            case "ice":        synthIce(buf, role); break;
            case "ceramic":    synthCeramic(buf, role); break;
            case "prism":      synthPrism(buf, role); break;
            case "bamboo":     synthBamboo(buf, role); break;
            case "kalimba":    synthKalimba(buf, role); break;
            case "harp":       synthHarp(buf, role); break;
            case "pebble":     synthPebble(buf, role); break;
            case "mechanical": synthMechanical(buf, role); break;
            case "horology":   synthHorology(buf, role); break;
            case "shutter":    synthShutter(buf, role); break;
            case "console":    synthConsole(buf, role); break;
            case "rhodes":     synthRhodes(buf, role); break;
            case "analog":     synthAnalog(buf, role); break;
            case "arcade":     synthArcade(buf, role); break;
            case "temple":     synthTemple(buf, role); break;
            case "sonar":      synthSonar(buf, role); break;
            default:           synthGlass(buf, role); break;
        }

        // Normalize peak to 0.80 and apply click-free micro-ramps at boundaries
        float peak = 0.001f;
        for (float v : buf) peak = Math.max(peak, Math.abs(v));
        float scale = 0.80f / peak;

        int fadeIn = Math.min(n / 4, (int) (SR * 0.0015f));
        int fadeOut = Math.min(n / 3, (int) (SR * 0.0055f));
        short[] pcm = new short[n];
        for (int i = 0; i < n; i++) {
            float env = 1f;
            if (i < fadeIn) {
                env = 0.5f * (1f - (float) Math.cos(Math.PI * i / fadeIn));
            } else if (i >= n - fadeOut) {
                int rem = n - 1 - i;
                env = 0.5f * (1f - (float) Math.cos(Math.PI * rem / fadeOut));
            }
            int s = Math.round(buf[i] * scale * env * 32767f);
            pcm[i] = (short) Math.max(-32767, Math.min(32767, s));
        }
        return pcm;
    }

    // =========================================================================
    // CRYSTAL & GLASS
    // =========================================================================

    private static void synthGlass(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addMode(b, 0, 540f, 540f, 0.0018f, 0.0065f, 0.42f);
            addMode(b, 0, 1490f, 1490f, 0.0015f, 0.0095f, 0.52f);
            addMode(b, 0, 3420f, 3420f, 0.0010f, 0.0038f, 0.12f);
        } else if (role == ROLE_SELECT) {
            addMode(b, 0, 370f, 370f, 0.003f, 0.032f, 0.32f);
            addMode(b, 0, 740f, 740f, 0.002f, 0.028f, 0.48f);
            int delay = (int) (SR * 0.024f);
            addMode(b, delay, 1110f, 1110f, 0.0035f, 0.038f, 0.52f);
            addMode(b, delay, 2220f, 2220f, 0.0025f, 0.018f, 0.14f);
        } else if (role == ROLE_BACK) {
            addMode(b, 0, 780f, 740f, 0.002f, 0.018f, 0.44f);
            int delay = (int) (SR * 0.020f);
            addMode(b, delay, 520f, 495f, 0.003f, 0.028f, 0.52f);
        } else if (role == ROLE_BLADE) {
            addMode(b, 0, 440f, 660f, 0.006f, 0.038f, 0.46f);
            addMode(b, (int) (SR * 0.012f), 1320f, 1360f, 0.004f, 0.024f, 0.24f);
        } else {
            addMode(b, 0, 640f, 640f, 0.001f, 0.0035f, 0.38f);
            addMode(b, 0, 1880f, 1880f, 0.001f, 0.0038f, 0.52f);
        }
    }

    private static void synthIce(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addFmMode(b, 0, 2180f, 3.0f, 1.35f, 0.0008f, 0.010f, 0.004f, 0.50f);
            addMode(b, 0, 1090f, 1090f, 0.0012f, 0.007f, 0.30f);
            addClickBurst(b, 0, 4600f, 4.0f, 0.0022f, 0.16f, 11);
        } else if (role == ROLE_SELECT) {
            addFmMode(b, 0, 1568f, 2.5f, 1.4f, 0.0015f, 0.028f, 0.009f, 0.44f);
            int d = (int) (SR * 0.022f);
            addFmMode(b, d, 2349f, 2.0f, 1.1f, 0.0018f, 0.042f, 0.012f, 0.50f);
            addMode(b, d, 3136f, 3136f, 0.002f, 0.026f, 0.22f);
        } else if (role == ROLE_BACK) {
            addFmMode(b, 0, 1760f, 2.0f, 0.9f, 0.0015f, 0.018f, 0.007f, 0.42f);
            addFmMode(b, (int) (SR * 0.018f), 1175f, 2.0f, 0.7f, 0.002f, 0.028f, 0.009f, 0.48f);
        } else if (role == ROLE_BLADE) {
            addMode(b, 0, 1318f, 1760f, 0.004f, 0.034f, 0.36f);
            addFmMode(b, (int) (SR * 0.014f), 2637f, 1.5f, 0.8f, 0.003f, 0.036f, 0.012f, 0.38f);
        } else {
            addFmMode(b, 0, 2960f, 2.0f, 1.0f, 0.0006f, 0.0042f, 0.002f, 0.52f);
            addClickBurst(b, 0, 5200f, 5.0f, 0.0015f, 0.18f, 19);
        }
    }

    private static void synthCeramic(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addClickBurst(b, 0, 2600f, 6.0f, 0.0025f, 0.24f, 23);
            addMode(b, 0, 980f, 976f, 0.0010f, 0.0105f, 0.56f);
            addMode(b, 0, 2380f, 2375f, 0.0008f, 0.0055f, 0.34f);
        } else if (role == ROLE_SELECT) {
            addMode(b, 0, 880f, 880f, 0.0012f, 0.026f, 0.48f);
            addMode(b, 0, 2140f, 2140f, 0.0010f, 0.012f, 0.24f);
            int d = (int) (SR * 0.025f);
            addMode(b, d, 1318f, 1318f, 0.0014f, 0.036f, 0.54f);
            addMode(b, d, 3210f, 3210f, 0.0010f, 0.014f, 0.20f);
        } else if (role == ROLE_BACK) {
            addMode(b, 0, 1046f, 1020f, 0.0012f, 0.016f, 0.44f);
            addMode(b, (int) (SR * 0.020f), 698f, 684f, 0.0018f, 0.026f, 0.54f);
        } else if (role == ROLE_BLADE) {
            addMode(b, 0, 784f, 988f, 0.003f, 0.028f, 0.46f);
            addMode(b, (int) (SR * 0.018f), 1568f, 1568f, 0.002f, 0.030f, 0.34f);
        } else {
            addClickBurst(b, 0, 3100f, 7.0f, 0.0018f, 0.26f, 29);
            addMode(b, 0, 1480f, 1475f, 0.0007f, 0.0036f, 0.54f);
        }
    }

    private static void synthPrism(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addMode(b, 0, 880f, 880f, 0.0022f, 0.013f, 0.46f);
            addMode(b, 0, 1318f, 1322f, 0.0028f, 0.014f, 0.34f);
            addMode(b, 0, 1976f, 1980f, 0.0025f, 0.010f, 0.18f);
        } else if (role == ROLE_SELECT) {
            addMode(b, 0, 587f, 587f, 0.004f, 0.044f, 0.38f);
            addMode(b, (int) (SR * 0.012f), 880f, 880f, 0.004f, 0.046f, 0.40f);
            addMode(b, (int) (SR * 0.024f), 1318f, 1318f, 0.004f, 0.048f, 0.42f);
            addMode(b, (int) (SR * 0.032f), 1976f, 1976f, 0.005f, 0.038f, 0.22f);
        } else if (role == ROLE_BACK) {
            addMode(b, 0, 1175f, 1170f, 0.003f, 0.024f, 0.38f);
            addMode(b, (int) (SR * 0.016f), 880f, 865f, 0.003f, 0.028f, 0.42f);
            addMode(b, (int) (SR * 0.030f), 587f, 578f, 0.004f, 0.032f, 0.40f);
        } else if (role == ROLE_BLADE) {
            addMode(b, 0, 523f, 784f, 0.006f, 0.040f, 0.42f);
            addMode(b, (int) (SR * 0.014f), 1046f, 1175f, 0.006f, 0.038f, 0.36f);
            addMode(b, (int) (SR * 0.024f), 1568f, 1568f, 0.005f, 0.032f, 0.24f);
        } else {
            addMode(b, 0, 1175f, 1175f, 0.0012f, 0.0048f, 0.46f);
            addMode(b, 0, 1760f, 1760f, 0.0012f, 0.0045f, 0.32f);
        }
    }

    // =========================================================================
    // ORGANIC & WOOD
    // =========================================================================

    private static void synthWood(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addMode(b, 0, 170f, 145f, 0.0015f, 0.0048f, 0.34f);
            addMode(b, 0, 385f, 382f, 0.0018f, 0.0115f, 0.68f);
            addMode(b, 0, 1060f, 1055f, 0.0012f, 0.0042f, 0.22f);
        } else if (role == ROLE_SELECT) {
            addMode(b, 0, 330f, 330f, 0.002f, 0.032f, 0.55f);
            addMode(b, 0, 909f, 909f, 0.0015f, 0.010f, 0.18f);
            int delay = (int) (SR * 0.026f);
            addMode(b, delay, 495f, 495f, 0.0025f, 0.038f, 0.58f);
            addMode(b, delay, 1364f, 1364f, 0.0015f, 0.011f, 0.16f);
        } else if (role == ROLE_BACK) {
            addMode(b, 0, 392f, 385f, 0.002f, 0.020f, 0.48f);
            int delay = (int) (SR * 0.022f);
            addMode(b, delay, 262f, 255f, 0.0025f, 0.028f, 0.58f);
        } else if (role == ROLE_BLADE) {
            addMode(b, 0, 349f, 349f, 0.0025f, 0.026f, 0.46f);
            addMode(b, (int) (SR * 0.020f), 440f, 440f, 0.0025f, 0.034f, 0.52f);
        } else {
            addMode(b, 0, 680f, 660f, 0.001f, 0.0042f, 0.64f);
            addMode(b, 0, 1860f, 1840f, 0.001f, 0.0020f, 0.18f);
        }
    }

    private static void synthBamboo(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addClickBurst(b, 0, 1450f, 5.5f, 0.0038f, 0.36f, 31);
            addMode(b, 0, 610f, 595f, 0.0009f, 0.0085f, 0.62f);
            addMode(b, 0, 1520f, 1495f, 0.0007f, 0.0040f, 0.28f);
        } else if (role == ROLE_SELECT) {
            addClickBurst(b, 0, 1350f, 5.0f, 0.0035f, 0.28f, 37);
            addMode(b, 0, 540f, 535f, 0.001f, 0.020f, 0.52f);
            int d = (int) (SR * 0.030f);
            addClickBurst(b, d, 1820f, 5.5f, 0.0032f, 0.30f, 41);
            addMode(b, d, 760f, 755f, 0.001f, 0.026f, 0.60f);
        } else if (role == ROLE_BACK) {
            addClickBurst(b, 0, 1550f, 5.0f, 0.003f, 0.24f, 43);
            addMode(b, 0, 660f, 640f, 0.001f, 0.015f, 0.48f);
            int d = (int) (SR * 0.024f);
            addMode(b, d, 430f, 415f, 0.0012f, 0.022f, 0.56f);
        } else if (role == ROLE_BLADE) {
            addMode(b, 0, 480f, 580f, 0.0015f, 0.022f, 0.50f);
            addClickBurst(b, (int) (SR * 0.016f), 1950f, 6.0f, 0.0035f, 0.26f, 47);
            addMode(b, (int) (SR * 0.018f), 820f, 820f, 0.0012f, 0.026f, 0.48f);
        } else {
            addClickBurst(b, 0, 2100f, 6.5f, 0.0022f, 0.34f, 53);
            addMode(b, 0, 890f, 870f, 0.0007f, 0.0038f, 0.58f);
        }
    }

    private static void synthKalimba(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addPluck(b, 0, 659f, 0.965f, 0.52f, 59);
            addMode(b, 0, 1976f, 1970f, 0.0008f, 0.0055f, 0.24f);
        } else if (role == ROLE_SELECT) {
            addPluck(b, 0, 523f, 0.986f, 0.48f, 61);
            addPluck(b, (int) (SR * 0.024f), 784f, 0.988f, 0.56f, 67);
            addMode(b, (int) (SR * 0.024f), 2352f, 2345f, 0.0010f, 0.012f, 0.16f);
        } else if (role == ROLE_BACK) {
            addPluck(b, 0, 659f, 0.978f, 0.44f, 71);
            addPluck(b, (int) (SR * 0.022f), 440f, 0.982f, 0.54f, 73);
        } else if (role == ROLE_BLADE) {
            addPluck(b, 0, 440f, 0.984f, 0.44f, 79);
            addPluck(b, (int) (SR * 0.016f), 659f, 0.986f, 0.46f, 83);
            addPluck(b, (int) (SR * 0.032f), 880f, 0.986f, 0.42f, 89);
        } else {
            addPluck(b, 0, 1046f, 0.942f, 0.58f, 97);
        }
    }

    private static void synthHarp(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addPluck(b, 0, 587f, 0.972f, 0.56f, 101);
            addMode(b, 0, 587f, 587f, 0.002f, 0.014f, 0.28f);
        } else if (role == ROLE_SELECT) {
            addPluck(b, 0, 392f, 0.990f, 0.42f, 103);
            addPluck(b, (int) (SR * 0.016f), 587f, 0.990f, 0.46f, 107);
            addPluck(b, (int) (SR * 0.032f), 784f, 0.991f, 0.50f, 109);
        } else if (role == ROLE_BACK) {
            addPluck(b, 0, 587f, 0.984f, 0.46f, 113);
            addPluck(b, (int) (SR * 0.020f), 392f, 0.986f, 0.52f, 127);
        } else if (role == ROLE_BLADE) {
            addPluck(b, 0, 330f, 0.989f, 0.38f, 131);
            addPluck(b, (int) (SR * 0.014f), 494f, 0.989f, 0.42f, 137);
            addPluck(b, (int) (SR * 0.028f), 659f, 0.990f, 0.46f, 139);
        } else {
            addPluck(b, 0, 880f, 0.950f, 0.56f, 149);
        }
    }

    private static void synthPebble(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addClickBurst(b, 0, 2900f, 4.5f, 0.0022f, 0.36f, 151);
            addMode(b, 0, 1280f, 1220f, 0.0006f, 0.0052f, 0.52f);
            addMode(b, 0, 3190f, 3120f, 0.0005f, 0.0028f, 0.32f);
        } else if (role == ROLE_SELECT) {
            addClickBurst(b, 0, 2400f, 4.0f, 0.0025f, 0.32f, 157);
            addMode(b, 0, 1060f, 1040f, 0.0006f, 0.010f, 0.50f);
            int d = (int) (SR * 0.026f);
            addClickBurst(b, d, 3200f, 5.0f, 0.0024f, 0.34f, 163);
            addMode(b, d, 1620f, 1600f, 0.0007f, 0.014f, 0.56f);
        } else if (role == ROLE_BACK) {
            addClickBurst(b, 0, 2500f, 4.5f, 0.0022f, 0.28f, 167);
            addMode(b, 0, 1180f, 1140f, 0.0007f, 0.009f, 0.48f);
            addMode(b, (int) (SR * 0.020f), 790f, 750f, 0.0009f, 0.014f, 0.54f);
        } else if (role == ROLE_BLADE) {
            addClickBurst(b, 0, 2200f, 4.0f, 0.0025f, 0.26f, 173);
            addMode(b, 0, 920f, 1140f, 0.0012f, 0.016f, 0.50f);
            addMode(b, (int) (SR * 0.018f), 1780f, 1760f, 0.001f, 0.014f, 0.36f);
        } else {
            addClickBurst(b, 0, 3500f, 5.5f, 0.0016f, 0.42f, 179);
            addMode(b, 0, 1840f, 1790f, 0.0005f, 0.0026f, 0.46f);
        }
    }

    // =========================================================================
    // TACTILE & MECHANICAL
    // =========================================================================

    private static void synthPulse(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addMode(b, 0, 285f, 108f, 0.0018f, 0.0135f, 0.76f);
            addMode(b, 0, 760f, 520f, 0.0012f, 0.0034f, 0.18f);
        } else if (role == ROLE_SELECT) {
            addMode(b, 0, 146f, 146f, 0.005f, 0.045f, 0.56f);
            addMode(b, 0, 293f, 293f, 0.004f, 0.038f, 0.42f);
            addMode(b, (int) (SR * 0.018f), 440f, 440f, 0.005f, 0.036f, 0.34f);
        } else if (role == ROLE_BACK) {
            addMode(b, 0, 215f, 96f, 0.0025f, 0.030f, 0.72f);
        } else if (role == ROLE_BLADE) {
            addMode(b, 0, 145f, 255f, 0.006f, 0.038f, 0.58f);
            addMode(b, (int) (SR * 0.014f), 510f, 520f, 0.005f, 0.026f, 0.24f);
        } else {
            addMode(b, 0, 320f, 140f, 0.001f, 0.0046f, 0.72f);
        }
    }

    private static void synthMechanical(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            // Lubed tactile keycap bottom-out thock
            addClickBurst(b, 0, 2400f, 3.2f, 0.0024f, 0.42f, 181);
            addMode(b, 0, 290f, 145f, 0.0008f, 0.0085f, 0.66f);
            addMode(b, 0, 920f, 760f, 0.0006f, 0.0032f, 0.28f);
        } else if (role == ROLE_SELECT) {
            // Downstroke + crisp return upstroke
            addClickBurst(b, 0, 2200f, 3.0f, 0.0025f, 0.40f, 191);
            addMode(b, 0, 260f, 130f, 0.0009f, 0.012f, 0.60f);
            int up = (int) (SR * 0.032f);
            addClickBurst(b, up, 3100f, 3.8f, 0.0022f, 0.44f, 193);
            addMode(b, up, 460f, 380f, 0.0008f, 0.010f, 0.46f);
        } else if (role == ROLE_BACK) {
            addClickBurst(b, 0, 1800f, 3.0f, 0.0028f, 0.36f, 197);
            addMode(b, 0, 240f, 110f, 0.0010f, 0.016f, 0.68f);
        } else if (role == ROLE_BLADE) {
            addClickBurst(b, 0, 1900f, 3.0f, 0.0025f, 0.30f, 199);
            addMode(b, 0, 220f, 340f, 0.0012f, 0.016f, 0.56f);
            int d = (int) (SR * 0.022f);
            addClickBurst(b, d, 2900f, 3.6f, 0.0022f, 0.34f, 211);
            addMode(b, d, 420f, 440f, 0.0010f, 0.014f, 0.40f);
        } else {
            addClickBurst(b, 0, 2900f, 4.0f, 0.0016f, 0.46f, 223);
            addMode(b, 0, 410f, 240f, 0.0006f, 0.0036f, 0.54f);
        }
    }

    private static void synthHorology(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            // Precision Swiss watch bezel click
            addClickBurst(b, 0, 4800f, 7.5f, 0.0016f, 0.48f, 227);
            addMode(b, 0, 3280f, 3260f, 0.0004f, 0.0032f, 0.44f);
            addMode(b, 0, 1180f, 1120f, 0.0005f, 0.0030f, 0.24f);
        } else if (role == ROLE_SELECT) {
            addClickBurst(b, 0, 4400f, 7.0f, 0.0018f, 0.44f, 229);
            addMode(b, 0, 2640f, 2640f, 0.0005f, 0.006f, 0.42f);
            int d = (int) (SR * 0.022f);
            addClickBurst(b, d, 5600f, 8.0f, 0.0018f, 0.48f, 233);
            addMode(b, d, 3960f, 3960f, 0.0005f, 0.011f, 0.46f);
        } else if (role == ROLE_BACK) {
            addClickBurst(b, 0, 3900f, 6.5f, 0.0018f, 0.42f, 239);
            addMode(b, 0, 2200f, 2080f, 0.0006f, 0.008f, 0.42f);
            addMode(b, (int) (SR * 0.016f), 1460f, 1410f, 0.0007f, 0.010f, 0.40f);
        } else if (role == ROLE_BLADE) {
            for (int i = 0; i < 3; i++) {
                int d = (int) (SR * (i * 0.016f));
                addClickBurst(b, d, 4200f + i * 550f, 7.5f, 0.0015f, 0.34f, 241 + i * 4);
                addMode(b, d, 2400f + i * 450f, 2400f + i * 450f, 0.0004f, 0.0045f, 0.34f);
            }
        } else {
            addClickBurst(b, 0, 5400f, 8.5f, 0.0012f, 0.54f, 251);
            addMode(b, 0, 3820f, 3800f, 0.0003f, 0.0022f, 0.42f);
        }
    }

    private static void synthShutter(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            // Matte camera control dial detent
            addClickBurst(b, 0, 1750f, 3.8f, 0.0022f, 0.46f, 257);
            addMode(b, 0, 420f, 240f, 0.0006f, 0.0045f, 0.52f);
        } else if (role == ROLE_SELECT) {
            // Iconic twin-curtain leaf shutter snap
            addClickBurst(b, 0, 2100f, 3.2f, 0.0028f, 0.48f, 263);
            addMode(b, 0, 310f, 160f, 0.0006f, 0.007f, 0.50f);
            int cur2 = (int) (SR * 0.028f);
            addClickBurst(b, cur2, 2750f, 3.6f, 0.0032f, 0.52f, 269);
            addMode(b, cur2, 480f, 260f, 0.0006f, 0.008f, 0.48f);
        } else if (role == ROLE_BACK) {
            addClickBurst(b, 0, 1450f, 3.5f, 0.0030f, 0.46f, 271);
            addMode(b, 0, 320f, 150f, 0.0008f, 0.011f, 0.58f);
        } else if (role == ROLE_BLADE) {
            addClickBurst(b, 0, 1600f, 2.8f, 0.0040f, 0.36f, 277);
            addMode(b, 0, 260f, 380f, 0.0012f, 0.016f, 0.48f);
            addClickBurst(b, (int) (SR * 0.020f), 2600f, 4.2f, 0.0024f, 0.38f, 281);
        } else {
            addClickBurst(b, 0, 2250f, 4.5f, 0.0014f, 0.50f, 283);
            addMode(b, 0, 520f, 320f, 0.0005f, 0.0028f, 0.46f);
        }
    }

    // =========================================================================
    // CONSOLE & SYNTH
    // =========================================================================

    private static void synthConsole(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            // Next-gen living-room airy sine pop
            addMode(b, 0, 340f, 520f, 0.0022f, 0.0105f, 0.62f);
            addMode(b, 0, 1040f, 1080f, 0.0020f, 0.0065f, 0.22f);
            addClickBurst(b, 0, 1900f, 2.2f, 0.0030f, 0.10f, 293);
        } else if (role == ROLE_SELECT) {
            addMode(b, 0, 392f, 440f, 0.0035f, 0.036f, 0.44f);
            addMode(b, (int) (SR * 0.018f), 587f, 659f, 0.0045f, 0.044f, 0.52f);
            addMode(b, (int) (SR * 0.024f), 1318f, 1318f, 0.005f, 0.030f, 0.18f);
        } else if (role == ROLE_BACK) {
            addMode(b, 0, 523f, 330f, 0.003f, 0.026f, 0.58f);
            addMode(b, (int) (SR * 0.014f), 262f, 220f, 0.004f, 0.028f, 0.34f);
        } else if (role == ROLE_BLADE) {
            addMode(b, 0, 294f, 587f, 0.008f, 0.044f, 0.48f);
            addMode(b, (int) (SR * 0.014f), 880f, 1175f, 0.007f, 0.036f, 0.28f);
        } else {
            addMode(b, 0, 480f, 640f, 0.0012f, 0.0042f, 0.62f);
        }
    }

    private static void synthRhodes(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addFmMode(b, 0, 523f, 7.0f, 0.65f, 0.0016f, 0.014f, 0.004f, 0.56f);
            addMode(b, 0, 262f, 262f, 0.0020f, 0.012f, 0.28f);
        } else if (role == ROLE_SELECT) {
            // Lush Rhodes major 7th / 9th dyad
            addFmMode(b, 0, 392f, 7.0f, 0.72f, 0.0025f, 0.044f, 0.010f, 0.44f);
            int d = (int) (SR * 0.022f);
            addFmMode(b, d, 494f, 7.0f, 0.68f, 0.0025f, 0.048f, 0.010f, 0.42f);
            addFmMode(b, d, 587f, 5.0f, 0.55f, 0.0030f, 0.048f, 0.009f, 0.38f);
        } else if (role == ROLE_BACK) {
            addFmMode(b, 0, 494f, 7.0f, 0.55f, 0.002f, 0.022f, 0.007f, 0.44f);
            addFmMode(b, (int) (SR * 0.020f), 349f, 7.0f, 0.50f, 0.0025f, 0.032f, 0.008f, 0.50f);
        } else if (role == ROLE_BLADE) {
            addFmMode(b, 0, 330f, 7.0f, 0.60f, 0.003f, 0.036f, 0.009f, 0.42f);
            addFmMode(b, (int) (SR * 0.018f), 494f, 7.0f, 0.62f, 0.003f, 0.042f, 0.010f, 0.46f);
        } else {
            addFmMode(b, 0, 784f, 7.0f, 0.55f, 0.0009f, 0.0048f, 0.002f, 0.56f);
        }
    }

    private static void synthAnalog(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addWarmHarmonic(b, 0, 330f, 370f, 0.0022f, 0.0115f, 0.45f, 0.62f);
        } else if (role == ROLE_SELECT) {
            addWarmHarmonic(b, 0, 294f, 294f, 0.004f, 0.036f, 0.48f, 0.48f);
            int d = (int) (SR * 0.024f);
            addWarmHarmonic(b, d, 440f, 440f, 0.004f, 0.046f, 0.52f, 0.52f);
            addWarmHarmonic(b, d, 659f, 659f, 0.005f, 0.040f, 0.34f, 0.28f);
        } else if (role == ROLE_BACK) {
            addWarmHarmonic(b, 0, 392f, 247f, 0.003f, 0.028f, 0.42f, 0.62f);
        } else if (role == ROLE_BLADE) {
            addWarmHarmonic(b, 0, 262f, 392f, 0.007f, 0.042f, 0.46f, 0.54f);
            addWarmHarmonic(b, (int) (SR * 0.018f), 523f, 587f, 0.006f, 0.036f, 0.36f, 0.34f);
        } else {
            addWarmHarmonic(b, 0, 520f, 480f, 0.0010f, 0.0045f, 0.42f, 0.60f);
        }
    }

    private static void synthArcade(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addSoftSquare(b, 0, 660f, 0.0010f, 0.0085f, 0.55f);
            addSoftSquare(b, (int) (SR * 0.012f), 880f, 0.0010f, 0.0085f, 0.45f);
        } else if (role == ROLE_SELECT) {
            addSoftSquare(b, 0, 523f, 0.0012f, 0.016f, 0.48f);
            addSoftSquare(b, (int) (SR * 0.022f), 659f, 0.0012f, 0.016f, 0.48f);
            addSoftSquare(b, (int) (SR * 0.044f), 1046f, 0.0015f, 0.032f, 0.54f);
        } else if (role == ROLE_BACK) {
            addSoftSquare(b, 0, 659f, 0.0012f, 0.014f, 0.48f);
            addSoftSquare(b, (int) (SR * 0.022f), 440f, 0.0015f, 0.026f, 0.54f);
        } else if (role == ROLE_BLADE) {
            addSoftSquare(b, 0, 440f, 0.0015f, 0.014f, 0.44f);
            addSoftSquare(b, (int) (SR * 0.018f), 659f, 0.0015f, 0.016f, 0.46f);
            addSoftSquare(b, (int) (SR * 0.036f), 880f, 0.0018f, 0.026f, 0.48f);
        } else {
            addSoftSquare(b, 0, 988f, 0.0008f, 0.0040f, 0.58f);
        }
    }

    // =========================================================================
    // ZEN & AMBIENT
    // =========================================================================

    private static void synthDew(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addMode(b, 0, 560f, 890f, 0.0022f, 0.0115f, 0.68f);
        } else if (role == ROLE_SELECT) {
            addMode(b, 0, 540f, 790f, 0.0025f, 0.022f, 0.48f);
            addMode(b, (int) (SR * 0.028f), 810f, 1170f, 0.0025f, 0.030f, 0.56f);
        } else if (role == ROLE_BACK) {
            addMode(b, 0, 740f, 465f, 0.0025f, 0.025f, 0.62f);
        } else if (role == ROLE_BLADE) {
            addMode(b, 0, 490f, 740f, 0.004f, 0.032f, 0.52f);
            addMode(b, (int) (SR * 0.016f), 980f, 1080f, 0.004f, 0.024f, 0.22f);
        } else {
            addMode(b, 0, 790f, 1080f, 0.0012f, 0.0042f, 0.62f);
        }
    }

    private static void synthTemple(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            // Tibetan bronze singing bowl soft strike
            addMode(b, 0, 432f, 432f, 0.0028f, 0.018f, 0.50f);
            addMode(b, 0, 436f, 436f, 0.0032f, 0.017f, 0.24f);
            addMode(b, 0, 1196f, 1196f, 0.0018f, 0.010f, 0.26f);
        } else if (role == ROLE_SELECT) {
            addMode(b, 0, 324f, 324f, 0.004f, 0.052f, 0.46f);
            addMode(b, 0, 327f, 327f, 0.005f, 0.050f, 0.24f);
            addMode(b, 0, 897f, 897f, 0.003f, 0.038f, 0.30f);
            addMode(b, (int) (SR * 0.018f), 648f, 648f, 0.004f, 0.048f, 0.34f);
        } else if (role == ROLE_BACK) {
            addMode(b, 0, 528f, 520f, 0.003f, 0.024f, 0.44f);
            addMode(b, (int) (SR * 0.022f), 324f, 320f, 0.004f, 0.038f, 0.50f);
        } else if (role == ROLE_BLADE) {
            addMode(b, 0, 384f, 432f, 0.006f, 0.044f, 0.46f);
            addMode(b, (int) (SR * 0.014f), 1064f, 1072f, 0.005f, 0.034f, 0.26f);
        } else {
            addMode(b, 0, 864f, 864f, 0.0010f, 0.0052f, 0.54f);
            addMode(b, 0, 2390f, 2390f, 0.0008f, 0.0030f, 0.20f);
        }
    }

    private static void synthSonar(float[] b, int role) {
        if (role == ROLE_FOCUS) {
            addMode(b, 0, 220f, 220f, 0.0020f, 0.014f, 0.44f);
            addMode(b, 0, 1320f, 1315f, 0.0015f, 0.012f, 0.46f);
        } else if (role == ROLE_SELECT) {
            addMode(b, 0, 261f, 261f, 0.004f, 0.046f, 0.44f);
            addMode(b, 0, 1046f, 1046f, 0.002f, 0.034f, 0.42f);
            int d = (int) (SR * 0.026f);
            addMode(b, d, 1568f, 1568f, 0.0025f, 0.044f, 0.46f);
        } else if (role == ROLE_BACK) {
            addMode(b, 0, 1046f, 988f, 0.002f, 0.022f, 0.40f);
            addMode(b, (int) (SR * 0.020f), 392f, 349f, 0.003f, 0.034f, 0.52f);
        } else if (role == ROLE_BLADE) {
            addMode(b, 0, 330f, 494f, 0.007f, 0.042f, 0.46f);
            addMode(b, (int) (SR * 0.018f), 1480f, 1520f, 0.004f, 0.036f, 0.30f);
        } else {
            addMode(b, 0, 1568f, 1550f, 0.0009f, 0.0046f, 0.56f);
            addMode(b, 0, 392f, 392f, 0.0010f, 0.0040f, 0.28f);
        }
    }

    // =========================================================================
    // PHYSICAL-MODELING SYNTHESIS PRIMITIVES
    // =========================================================================

    private static void addMode(float[] out, int startSample, float fStart, float fEnd,
                                float attackSec, float tauSec, float amp) {
        double phase = 0.0;
        int len = out.length - startSample;
        if (len <= 0) return;
        for (int i = 0; i < len; i++) {
            float t = (float) i / SR;
            float glide = 1f - (float) Math.exp(-t / 0.014f);
            float freq = fStart + (fEnd - fStart) * glide;
            phase += (2.0 * Math.PI * freq) / SR;
            float att = attackSec <= 0f ? 1f : Math.min(1f, t / attackSec);
            float dec = (float) Math.exp(-t / tauSec);
            out[startSample + i] += (float) Math.sin(phase) * att * dec * amp;
        }
    }

    private static void addFmMode(float[] out, int startSample, float carrierHz, float modRatio,
                                  float modIndex, float attackSec, float tauSec, float modTauSec, float amp) {
        double cPhase = 0.0;
        double mPhase = 0.0;
        int len = out.length - startSample;
        if (len <= 0) return;
        double cInc = (2.0 * Math.PI * carrierHz) / SR;
        double mInc = (2.0 * Math.PI * carrierHz * modRatio) / SR;
        for (int i = 0; i < len; i++) {
            float t = (float) i / SR;
            float att = attackSec <= 0f ? 1f : Math.min(1f, t / attackSec);
            float dec = (float) Math.exp(-t / tauSec);
            float mEnv = modIndex * (float) Math.exp(-t / modTauSec);
            out[startSample + i] += (float) Math.sin(cPhase + mEnv * Math.sin(mPhase)) * att * dec * amp;
            cPhase += cInc;
            mPhase += mInc;
        }
    }

    private static void addPluck(float[] out, int startSample, float freqHz, float damping, float amp, int seed) {
        int len = out.length - startSample;
        if (len <= 0) return;
        int period = Math.max(8, Math.round(SR / Math.max(80f, freqHz)));
        float[] ring = new float[period];
        int rng = seed * 1103515245 + 12345;
        float mean = 0f;
        for (int i = 0; i < period; i++) {
            rng = rng * 1664525 + 1013904223;
            float noise = ((rng >>> 16) & 0xFFFF) / 32768f - 1f;
            float sineSeed = (float) Math.sin((2.0 * Math.PI * i) / period);
            ring[i] = noise * 0.55f + sineSeed * 0.45f;
            mean += ring[i];
        }
        mean /= period;
        for (int i = 0; i < period; i++) ring[i] -= mean;

        int idx = 0;
        for (int i = 0; i < len; i++) {
            int next = (idx + 1) % period;
            float val = ring[idx];
            float t = (float) i / SR;
            float att = Math.min(1f, t / 0.0014f);
            out[startSample + i] += val * att * amp;
            ring[idx] = 0.5f * (ring[idx] + ring[next]) * damping;
            idx = next;
        }
    }

    private static void addClickBurst(float[] out, int startSample, float centerHz, float q,
                                      float tauSec, float amp, int seed) {
        int len = out.length - startSample;
        if (len <= 0) return;
        double omega = 2.0 * Math.PI * Math.min(centerHz, SR * 0.42f) / SR;
        double sinW = Math.sin(omega);
        double cosW = Math.cos(omega);
        double alpha = sinW / (2.0 * Math.max(0.7f, q));
        double b0 = alpha;
        double b2 = -alpha;
        double a0 = 1.0 + alpha;
        double a1 = -2.0 * cosW;
        double a2 = 1.0 - alpha;

        double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
        int rng = seed * 747796405 + 289133645;
        for (int i = 0; i < len; i++) {
            float t = (float) i / SR;
            float env = (float) Math.exp(-t / tauSec);
            if (env < 0.001f) break;
            rng = rng * 1664525 + 1013904223;
            double x0 = (((rng >>> 16) & 0xFFFF) / 32768.0 - 1.0) * env;
            double y0 = (b0 * x0 + b2 * x2 - a1 * y1 - a2 * y2) / a0;
            x2 = x1; x1 = x0;
            y2 = y1; y1 = y0;
            out[startSample + i] += (float) y0 * amp;
        }
    }

    private static void addWarmHarmonic(float[] out, int startSample, float fStart, float fEnd,
                                        float attackSec, float tauSec, float warmth, float amp) {
        double phase = 0.0;
        int len = out.length - startSample;
        if (len <= 0) return;
        float lp = 0f;
        for (int i = 0; i < len; i++) {
            float t = (float) i / SR;
            float glide = 1f - (float) Math.exp(-t / 0.018f);
            float freq = fStart + (fEnd - fStart) * glide;
            phase += (2.0 * Math.PI * freq) / SR;
            float att = attackSec <= 0f ? 1f : Math.min(1f, t / attackSec);
            float dec = (float) Math.exp(-t / tauSec);
            // Rich fundamental + soft 2nd & 3rd analog harmonics with decaying low-pass filter
            float raw = (float) (Math.sin(phase)
                    + warmth * 0.42 * Math.sin(2.0 * phase)
                    + warmth * 0.18 * Math.sin(3.0 * phase));
            float cut = 0.10f + 0.32f * dec;
            lp += (raw - lp) * cut;
            out[startSample + i] += lp * att * dec * amp;
        }
    }

    private static void addSoftSquare(float[] out, int startSample, float freqHz,
                                      float attackSec, float tauSec, float amp) {
        double phase = 0.0;
        int len = out.length - startSample;
        if (len <= 0) return;
        double inc = (2.0 * Math.PI * freqHz) / SR;
        for (int i = 0; i < len; i++) {
            float t = (float) i / SR;
            float att = attackSec <= 0f ? 1f : Math.min(1f, t / attackSec);
            float dec = (float) Math.exp(-t / tauSec);
            // Band-limited 3-odd-harmonic chiptune square wave (crisp yet gentle on TV speakers)
            float wave = (float) (Math.sin(phase)
                    + (1.0 / 3.0) * Math.sin(3.0 * phase)
                    + (1.0 / 5.0) * Math.sin(5.0 * phase) * dec);
            out[startSample + i] += wave * att * dec * amp;
            phase += inc;
        }
    }

    private static void writeWav(File file, short[] pcm) throws IOException {
        int dataBytes = pcm.length * 2;
        int totalDataLen = dataBytes + 36;
        byte[] out = new byte[44 + dataBytes];

        // RIFF/WAVE header (44.1 kHz, mono, 16-bit PCM)
        out[0] = 'R'; out[1] = 'I'; out[2] = 'F'; out[3] = 'F';
        putIntLE(out, 4, totalDataLen);
        out[8] = 'W'; out[9] = 'A'; out[10] = 'V'; out[11] = 'E';
        out[12] = 'f'; out[13] = 'm'; out[14] = 't'; out[15] = ' ';
        putIntLE(out, 16, 16);
        putShortLE(out, 20, (short) 1);   // PCM
        putShortLE(out, 22, (short) 1);   // Mono
        putIntLE(out, 24, SR);
        putIntLE(out, 28, SR * 2);        // Byte rate
        putShortLE(out, 32, (short) 2);   // Block align
        putShortLE(out, 34, (short) 16);  // Bits per sample
        out[36] = 'd'; out[37] = 'a'; out[38] = 't'; out[39] = 'a';
        putIntLE(out, 40, dataBytes);

        int idx = 44;
        for (short s : pcm) {
            out[idx++] = (byte) (s & 0xFF);
            out[idx++] = (byte) ((s >>> 8) & 0xFF);
        }
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(out);
            fos.flush();
        }
    }

    private static void putIntLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >>> 8) & 0xFF);
        b[off + 2] = (byte) ((v >>> 16) & 0xFF);
        b[off + 3] = (byte) ((v >>> 24) & 0xFF);
    }

    private static void putShortLE(byte[] b, int off, short v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >>> 8) & 0xFF);
    }
}

package com.lumahome.launcher;

import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TV remote button remapping registry shared by MainActivity (in-app) and
 * QuickSettingsOverlayService (global across all TV apps via AccessibilityService).
 */
final class RemoteKeyMapper {
    static final String PREF_GLOBAL_ENABLED = "key_map_global";
    static final String PREF_KEY_PREFIX = "key_map.";
    static final String PREF_CAPTURED_KEYS = "key_map_captured_codes";

    static final String ACTION_HOME = "action:home";
    static final String ACTION_ALL_APPS = "action:all_apps";
    static final String ACTION_QUICK_SETTINGS = "action:quick_settings";
    static final String ACTION_LUMA_SETTINGS = "action:luma_settings";
    static final String ACTION_SCREENSAVER = "action:screensaver";
    static final String ACTION_INPUTS = "action:inputs";
    static final String ACTION_TOGGLE_DIM = "action:toggle_dim";
    static final String ACTION_TOGGLE_SOUNDS = "action:toggle_sounds";
    static final String ACTION_CYCLE_SCENE = "action:cycle_scene";
    static final String ACTION_APP_PREFIX = "app:";

    static final String EXTRA_RUN_MAPPED_ACTION = "luma.extra.RUN_MAPPED_ACTION";

    static final class KeySlot {
        final int code;
        final String label;
        final String hint;

        KeySlot(int code, String label, String hint) {
            this.code = code;
            this.label = label;
            this.hint = hint;
        }
    }

    static final KeySlot[] STANDARD_KEYS = {
            new KeySlot(KeyEvent.KEYCODE_PROG_RED, "Red button", "Color shortcut key"),
            new KeySlot(KeyEvent.KEYCODE_PROG_GREEN, "Green button", "Color shortcut key"),
            new KeySlot(KeyEvent.KEYCODE_PROG_YELLOW, "Yellow button", "Color shortcut key"),
            new KeySlot(KeyEvent.KEYCODE_PROG_BLUE, "Blue button", "Color shortcut key"),
            new KeySlot(KeyEvent.KEYCODE_GUIDE, "Guide / EPG", "TV guide button"),
            new KeySlot(KeyEvent.KEYCODE_INFO, "Info", "Display / info button"),
            new KeySlot(KeyEvent.KEYCODE_BOOKMARK, "Bookmark / Star", "Favorite shortcut key"),
            new KeySlot(KeyEvent.KEYCODE_SEARCH, "Search", "Remote search button"),
            new KeySlot(KeyEvent.KEYCODE_TV, "Live TV", "Broadcast TV button"),
            new KeySlot(KeyEvent.KEYCODE_TV_INPUT, "Source / Input", "Input switcher button"),
            new KeySlot(KeyEvent.KEYCODE_CAPTIONS, "Subtitles / CC", "Closed captions button"),
            new KeySlot(KeyEvent.KEYCODE_LAST_CHANNEL, "Last channel", "Previous channel button")
    };

    static final String[][] BUILTIN_ACTIONS = {
            {"", "Default (Unmapped)"},
            {ACTION_HOME, "Go to Luma Home"},
            {ACTION_ALL_APPS, "Open All Apps"},
            {ACTION_QUICK_SETTINGS, "Toggle Quick Settings"},
            {ACTION_LUMA_SETTINGS, "Open Luma Settings"},
            {ACTION_SCREENSAVER, "Start Screensaver"},
            {ACTION_INPUTS, "HDMI Inputs Switcher"},
            {ACTION_TOGGLE_DIM, "Toggle Night Dimmer"},
            {ACTION_TOGGLE_SOUNDS, "Mute / Unmute UI Sounds"},
            {ACTION_CYCLE_SCENE, "Cycle Next Scene / Preset"}
    };

    private RemoteKeyMapper() {}

    /** Protect essential TV navigation & power keys so users can never lock themselves out. */
    static boolean isProtectedKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_UNKNOWN:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_HOME:
            case KeyEvent.KEYCODE_POWER:
            case KeyEvent.KEYCODE_SLEEP:
            case KeyEvent.KEYCODE_WAKEUP:
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
                return true;
            default:
                return false;
        }
    }

    static boolean isGlobalEnabled(LauncherStore store) {
        return store == null || store.flag(PREF_GLOBAL_ENABLED, true);
    }

    static String getMapping(LauncherStore store, int keyCode) {
        if (store == null || isProtectedKey(keyCode)) return "";
        return store.value(PREF_KEY_PREFIX + keyCode, "");
    }

    static void setMapping(LauncherStore store, int keyCode, String action) {
        if (store == null || isProtectedKey(keyCode)) return;
        String val = action == null ? "" : action.trim();
        if (val.isEmpty()) {
            store.remove(PREF_KEY_PREFIX + keyCode);
        } else {
            store.set(PREF_KEY_PREFIX + keyCode, val);
            if (!isStandardKey(keyCode)) {
                rememberCapturedKey(store, keyCode);
            }
        }
    }

    static void clearAllMappings(LauncherStore store) {
        if (store == null) return;
        List<String> toRemove = new ArrayList<>();
        for (String k : store.prefs.getAll().keySet()) {
            if (k != null && k.startsWith(PREF_KEY_PREFIX)) toRemove.add(k);
        }
        for (String k : toRemove) store.remove(k);
        store.remove(PREF_CAPTURED_KEYS);
    }

    static boolean isStandardKey(int keyCode) {
        for (KeySlot slot : STANDARD_KEYS) {
            if (slot.code == keyCode) return true;
        }
        return false;
    }

    static void rememberCapturedKey(LauncherStore store, int keyCode) {
        if (store == null || isProtectedKey(keyCode) || isStandardKey(keyCode)) return;
        List<String> list = store.list(PREF_CAPTURED_KEYS);
        String s = String.valueOf(keyCode);
        if (!list.contains(s)) {
            list.add(s);
            store.list(PREF_CAPTURED_KEYS, list);
        }
    }

    static List<KeySlot> allKnownKeys(LauncherStore store) {
        List<KeySlot> out = new ArrayList<>();
        for (KeySlot s : STANDARD_KEYS) out.add(s);
        if (store != null) {
            for (String raw : store.list(PREF_CAPTURED_KEYS)) {
                try {
                    int code = Integer.parseInt(raw.trim());
                    if (!isProtectedKey(code) && !isStandardKey(code)) {
                        out.add(new KeySlot(code, keyDisplayName(code), "Custom remote key #" + code));
                    }
                } catch (Exception ignored) {}
            }
        }
        return out;
    }

    static int activeMappingCount(LauncherStore store) {
        if (store == null) return 0;
        int c = 0;
        for (Map.Entry<String, ?> e : store.prefs.getAll().entrySet()) {
            String k = e.getKey();
            if (k != null && k.startsWith(PREF_KEY_PREFIX) && e.getValue() instanceof String && !((String) e.getValue()).isEmpty()) {
                c++;
            }
        }
        return c;
    }

    static String keyDisplayName(int keyCode) {
        for (KeySlot slot : STANDARD_KEYS) {
            if (slot.code == keyCode) return slot.label;
        }
        String raw = KeyEvent.keyCodeToString(keyCode);
        if (raw != null && raw.startsWith("KEYCODE_")) {
            String clean = raw.substring("KEYCODE_".length()).replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
            if (!clean.isEmpty()) {
                return clean.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + clean.substring(1) + " (#" + keyCode + ")";
            }
        }
        return "Remote key #" + keyCode;
    }

    static String actionDisplayName(String action, Map<String, String> appNames) {
        if (action == null || action.isEmpty()) return "Default";
        for (String[] row : BUILTIN_ACTIONS) {
            if (row[0].equals(action)) return row[1];
        }
        if (action.startsWith(ACTION_APP_PREFIX)) {
            String pkg = action.substring(ACTION_APP_PREFIX.length());
            if (appNames != null && appNames.containsKey(pkg)) {
                return "App: " + appNames.get(pkg);
            }
            return "App: " + pkg;
        }
        return action;
    }

    static String toJsonArray(LauncherStore store, Map<String, String> appNames) {
        JSONArray arr = new JSONArray();
        for (KeySlot slot : allKnownKeys(store)) {
            try {
                String action = getMapping(store, slot.code);
                JSONObject o = new JSONObject();
                o.put("code", slot.code);
                o.put("label", slot.label);
                o.put("hint", slot.hint);
                o.put("action", action);
                o.put("actionLabel", actionDisplayName(action, appNames));
                arr.put(o);
            } catch (Exception ignored) {}
        }
        return arr.toString();
    }

    /** Launches an app package globally from either an Activity or an AccessibilityService. */
    static boolean launchMappedApp(Context context, String pkg) {
        if (context == null || pkg == null || pkg.isEmpty()) return false;
        try {
            Intent intent = context.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
            if (intent == null) {
                intent = context.getPackageManager().getLaunchIntentForPackage(pkg);
            }
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                context.startActivity(intent);
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }
}

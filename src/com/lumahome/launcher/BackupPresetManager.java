package com.lumahome.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Manages multiple named custom appearance presets and full JSON configuration backup/restore
 * (both local on TV storage and downloadable/uploadable via Phone Studio).
 */
final class BackupPresetManager {
    private static final String PREF_CUSTOM_PRESETS = "custom_presets_json";
    private static final String LOCAL_BACKUP_FILENAME = "luma-home-backup.json";

    static final String[] PRESET_STR_KEYS = {
            "background", "background_treatment", "theme", "ui_surface_style",
            "icon_style", "icon_color", "icon_shape", "icon_background", "icon_effects",
            "glow_color_mode", "focus_motion_style", "focus_glass_style", "focus_border_fit",
            "drawer_icon_style", "drawer_icon_color", "drawer_icon_shape", "drawer_icon_background", "drawer_icon_effects",
            "drawer_glow_color_mode", "drawer_focus_motion_style", "drawer_focus_glass_style", "drawer_focus_border_fit",
            "clock_style", "ui_sounds_pack", "qs_layout", "qs_position", "qs_style",
            "screensaver_style", "screensaver_motion", "screensaver_clock_pos",
            "screensaver_clock_surface_style", "screensaver_photo_grade"
    };

    static final String[] PRESET_INT_KEYS = {
            "dimming", "color_intensity", "glass_frost", "glass_sheen",
            "icon_size_pct", "glow_intensity", "glow_radius", "focus_spring_speed", "focus_zoom_mode",
            "drawer_icon_size_pct", "drawer_glow_intensity", "drawer_glow_radius", "drawer_focus_spring_speed", "drawer_focus_zoom_mode",
            "clock_size", "qs_frost", "screensaver_dimming", "screensaver_slide_sec", "idle_clock_minutes"
    };

    static final String[] PRESET_BOOL_KEYS = {
            "glass_refraction", "ambient_glow", "drawer_ambient_glow", "ui_sounds_enabled",
            "live_glass_transition", "dock_spring_lens", "contrast", "labels", "drawer_labels",
            "recents", "show_dock", "focus_parallax", "focus_kinetic_momentum", "focus_slide_labels",
            "screensaver_show_weather", "qs_floating", "qs_borderless", "qs_theme_icons",
            "qs_live_brightness", "qs_status_pills", "qs_scrim"
    };

    static final class Preset {
        final String id;
        final String name;
        final long createdAt;
        final String summary;

        Preset(String id, String name, long createdAt, String summary) {
            this.id = id;
            this.name = name;
            this.createdAt = createdAt;
            this.summary = summary;
        }
    }

    private BackupPresetManager() {}

    static List<Preset> listPresets(LauncherStore store) {
        List<Preset> out = new ArrayList<>();
        if (store == null) return out;
        JSONArray arr = readPresetArray(store);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject obj = arr.optJSONObject(i);
            if (obj == null) continue;
            String id = obj.optString("id", "");
            String name = obj.optString("name", "");
            if (id.isEmpty() || name.isEmpty()) continue;
            out.add(new Preset(id, name, obj.optLong("createdAt", 0L), obj.optString("summary", "")));
        }
        return out;
    }

    static Preset savePreset(LauncherStore store, String rawName) {
        if (store == null) return null;
        JSONArray arr = readPresetArray(store);
        String name = rawName == null ? "" : rawName.trim();
        if (name.isEmpty()) {
            name = "Preset " + (arr.length() + 1);
        }
        if (name.length() > 32) name = name.substring(0, 32).trim();

        try {
            JSONObject snap = new JSONObject();
            for (String k : PRESET_STR_KEYS) {
                if (store.prefs.contains(k)) snap.put("s:" + k, store.value(k, ""));
            }
            for (String k : PRESET_INT_KEYS) {
                if (store.prefs.contains(k)) snap.put("i:" + k, store.number(k, 0));
            }
            for (String k : PRESET_BOOL_KEYS) {
                if (store.prefs.contains(k)) snap.put("b:" + k, store.flag(k, false));
            }
            String bg = store.value("background", "app_glow");
            String tr = store.value("background_treatment", "none");
            String motion = store.value("focus_motion_style", "liquid");
            String summary = formatToken(bg) + " · " + formatToken(tr) + " · " + formatToken(motion);

            String existingId = null;
            int replaceIdx = -1;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && name.equalsIgnoreCase(o.optString("name", ""))) {
                    existingId = o.optString("id", "");
                    replaceIdx = i;
                    break;
                }
            }
            String id = (existingId != null && !existingId.isEmpty())
                    ? existingId
                    : ("p_" + System.currentTimeMillis() + "_" + (arr.length() + 1));
            long now = System.currentTimeMillis();

            JSONObject entry = new JSONObject();
            entry.put("id", id);
            entry.put("name", name);
            entry.put("createdAt", now);
            entry.put("summary", summary);
            entry.put("data", snap);

            if (replaceIdx >= 0) {
                arr.put(replaceIdx, entry);
            } else {
                // Keep up to 16 named presets
                while (arr.length() >= 16) arr.remove(0);
                arr.put(entry);
            }
            store.set(PREF_CUSTOM_PRESETS, arr.toString());
            store.set("active_scene", "preset:" + id);
            return new Preset(id, name, now, summary);
        } catch (Exception e) {
            return null;
        }
    }

    static String applyPreset(LauncherStore store, String presetId) {
        if (store == null || presetId == null || presetId.isEmpty()) return null;
        JSONArray arr = readPresetArray(store);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject entry = arr.optJSONObject(i);
            if (entry == null || !presetId.equals(entry.optString("id", ""))) continue;
            JSONObject snap = entry.optJSONObject("data");
            if (snap == null) return null;
            SharedPreferences.Editor ed = store.prefs.edit();
            Iterator<String> keys = snap.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if (k.startsWith("s:")) {
                    ed.putString(k.substring(2), snap.optString(k, ""));
                } else if (k.startsWith("i:")) {
                    ed.putInt(k.substring(2), snap.optInt(k, 0));
                } else if (k.startsWith("b:")) {
                    ed.putBoolean(k.substring(2), snap.optBoolean(k, false));
                }
            }
            ed.putString("active_scene", "preset:" + presetId);
            ed.apply();
            return entry.optString("name", "Preset");
        }
        return null;
    }

    static boolean renamePreset(LauncherStore store, String presetId, String newName) {
        if (store == null || presetId == null || newName == null || newName.trim().isEmpty()) return false;
        String clean = newName.trim();
        if (clean.length() > 32) clean = clean.substring(0, 32).trim();
        JSONArray arr = readPresetArray(store);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject entry = arr.optJSONObject(i);
            if (entry != null && presetId.equals(entry.optString("id", ""))) {
                try {
                    entry.put("name", clean);
                    store.set(PREF_CUSTOM_PRESETS, arr.toString());
                    return true;
                } catch (Exception ignored) {
                    return false;
                }
            }
        }
        return false;
    }

    static boolean deletePreset(LauncherStore store, String presetId) {
        if (store == null || presetId == null || presetId.isEmpty()) return false;
        JSONArray arr = readPresetArray(store);
        JSONArray next = new JSONArray();
        boolean removed = false;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject entry = arr.optJSONObject(i);
            if (entry != null && presetId.equals(entry.optString("id", ""))) {
                removed = true;
            } else if (entry != null) {
                next.put(entry);
            }
        }
        if (removed) {
            store.set(PREF_CUSTOM_PRESETS, next.toString());
            if (("preset:" + presetId).equals(store.value("active_scene", ""))) {
                store.set("active_scene", "");
            }
        }
        return removed;
    }

    static String presetNameForId(LauncherStore store, String presetId) {
        for (Preset p : listPresets(store)) {
            if (p.id.equals(presetId)) return p.name;
        }
        return "Saved Preset";
    }

    static String presetsSummaryJson(LauncherStore store) {
        JSONArray out = new JSONArray();
        for (Preset p : listPresets(store)) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("name", p.name);
                o.put("summary", p.summary);
                o.put("createdAt", p.createdAt);
                out.put(o);
            } catch (Exception ignored) {}
        }
        return out.toString();
    }

    private static JSONArray readPresetArray(LauncherStore store) {
        String raw = store.value(PREF_CUSTOM_PRESETS, "");
        if (raw == null || raw.isEmpty()) return new JSONArray();
        try {
            return new JSONArray(raw);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    static String exportBackupJson(LauncherStore store, String versionName) {
        try {
            JSONObject root = new JSONObject();
            root.put("app", "luma-home");
            root.put("schema", 1);
            root.put("version", versionName != null ? versionName : "");
            root.put("exportedAt", System.currentTimeMillis());

            JSONObject prefsObj = new JSONObject();
            Map<String, ?> all = store.prefs.getAll();
            for (Map.Entry<String, ?> entry : all.entrySet()) {
                String k = entry.getKey();
                Object v = entry.getValue();
                if (k == null || v == null) continue;
                // Exclude volatile session/device-specific tokens and local file paths that won't port cleanly
                if ("phone_drop_token".equals(k) || "weather_cached_badge".equals(k)) continue;
                JSONObject typed = new JSONObject();
                if (v instanceof Boolean) {
                    typed.put("t", "b");
                    typed.put("v", (Boolean) v);
                } else if (v instanceof Integer) {
                    typed.put("t", "i");
                    typed.put("v", (Integer) v);
                } else if (v instanceof Long) {
                    typed.put("t", "l");
                    typed.put("v", (Long) v);
                } else if (v instanceof Float) {
                    typed.put("t", "f");
                    typed.put("v", ((Float) v).doubleValue());
                } else if (v instanceof String) {
                    typed.put("t", "s");
                    typed.put("v", (String) v);
                } else {
                    continue;
                }
                prefsObj.put(k, typed);
            }
            root.put("prefs", prefsObj);
            return root.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    static int importBackupJson(LauncherStore store, String json) {
        if (store == null || json == null || json.trim().isEmpty()) return -1;
        try {
            JSONObject root = new JSONObject(json);
            if (!"luma-home".equals(root.optString("app", ""))) return -1;
            JSONObject prefsObj = root.optJSONObject("prefs");
            if (prefsObj == null) return -1;
            SharedPreferences.Editor ed = store.prefs.edit();
            int count = 0;
            Iterator<String> keys = prefsObj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if ("phone_drop_token".equals(k)) continue;
                JSONObject typed = prefsObj.optJSONObject(k);
                if (typed == null) continue;
                String t = typed.optString("t", "");
                if ("b".equals(t)) {
                    ed.putBoolean(k, typed.optBoolean("v", false));
                    count++;
                } else if ("i".equals(t)) {
                    ed.putInt(k, typed.optInt("v", 0));
                    count++;
                } else if ("l".equals(t)) {
                    ed.putLong(k, typed.optLong("v", 0L));
                    count++;
                } else if ("f".equals(t)) {
                    ed.putFloat(k, (float) typed.optDouble("v", 0.0));
                    count++;
                } else if ("s".equals(t)) {
                    ed.putString(k, typed.optString("v", ""));
                    count++;
                }
            }
            ed.apply();
            return count;
        } catch (Exception e) {
            return -1;
        }
    }

    static File localBackupFile(Context context) {
        return new File(context.getFilesDir(), LOCAL_BACKUP_FILENAME);
    }

    static boolean saveLocalBackup(Context context, LauncherStore store, String versionName) {
        try {
            String json = exportBackupJson(store, versionName);
            File f = localBackupFile(context);
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(json.getBytes(StandardCharsets.UTF_8));
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static int restoreLocalBackup(Context context, LauncherStore store) {
        File f = localBackupFile(context);
        if (!f.exists() || !f.isFile()) return -1;
        try (FileInputStream fis = new FileInputStream(f);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) out.write(buf, 0, n);
            return importBackupJson(store, new String(out.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return -1;
        }
    }

    private static String formatToken(String raw) {
        if (raw == null || raw.isEmpty()) return "Default";
        String spaced = raw.replace('_', ' ');
        return spaced.substring(0, 1).toUpperCase(Locale.ROOT) + spaced.substring(1);
    }
}

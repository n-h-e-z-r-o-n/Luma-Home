package com.lumahome.launcher;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Reads only recommendations exposed to this launcher by the TV provider. */
final class RecommendationRepository {
    static final class Item {
        final String source, title, description, artwork, action;
        String preview="";
        Item(String source, String title, String description, String artwork, String action) {
            this.source=source; this.title=title; this.description=description; this.artwork=artwork; this.action=action;
        }
        Intent intent() {
            try {
                Intent intent = Intent.parseUri(action, Intent.URI_INTENT_SCHEME);
                if (intent.getComponent() != null) {
                    String cmpPkg = intent.getComponent().getPackageName();
                    if (!matchesPackage(source, cmpPkg)) return null;
                    intent.setPackage(cmpPkg);
                } else {
                    intent.setPackage(source);
                }
                String actionName = intent.getAction();
                if (actionName != null && !Intent.ACTION_VIEW.equals(actionName) && !Intent.ACTION_MAIN.equals(actionName)) return null;
                intent.setSelector(null);
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (intent.getAction() == null) intent.setAction(Intent.ACTION_VIEW);
                return intent;
            } catch (Exception e) { return null; }
        }
    }
    static final class Feed {
        final List<Item> items;
        final String status;
        Feed(List<Item> items, String status) { this.items=items; this.status=status; }
        Item featured() { for (Item item : items) if (!item.artwork.isEmpty()) return item; return null; }
    }
    interface Loaded { void ready(Feed feed); }
    private final Context context;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, Feed> cache = new HashMap<>();
    private final Map<String, List<Loaded>> inFlight = new HashMap<>();
    private static final String[] PROJECTION = {
            "package_name", "title", "intent_uri", "poster_art_uri",
            "thumbnail_uri", "short_description", "long_description", "preview_video_uri"
    };
    private volatile boolean closed;

    RecommendationRepository(Context context) { this.context=context.getApplicationContext(); }
    Feed cached(String pkg) { return cache.get(pkg); }
    void clear() { cache.clear(); }

    static boolean matchesPackage(String targetPkg, String candidatePkg) {
        if (targetPkg == null || candidatePkg == null) return false;
        if (targetPkg.equals(candidatePkg)) return true;
        String t = targetPkg.endsWith(".debug") ? targetPkg.substring(0, targetPkg.length() - 6) : targetPkg;
        String c = candidatePkg.endsWith(".debug") ? candidatePkg.substring(0, candidatePkg.length() - 6) : candidatePkg;
        return t.equals(c);
    }

    void load(String pkg, Loaded callback) {
        Feed known = cache.get(pkg);
        if (known != null) { callback.ready(known); return; }
        List<Loaded> waiters = inFlight.get(pkg);
        if (waiters != null) {
            waiters.add(callback);
            return;
        }
        waiters = new ArrayList<>();
        waiters.add(callback);
        inFlight.put(pkg, waiters);
        worker.execute(() -> {
            List<Item> items = new ArrayList<>();
            HashSet<String> actions = new HashSet<>();
            boolean blocked = false;
            String basePkg = pkg.endsWith(".debug") ? pkg.substring(0, pkg.length() - 6) : pkg;
            String[] selArgs = new String[] { basePkg, basePkg + ".debug" };
            for (String table : new String[] {"preview_program", "watch_next_program"}) {
                Uri uri = Uri.parse("content://android.media.tv/" + table);
                Cursor cursor = null;
                try {
                    try {
                        cursor = context.getContentResolver().query(uri, PROJECTION, "package_name = ? OR package_name = ?", selArgs, null);
                    } catch (IllegalArgumentException fallback) {
                        cursor = context.getContentResolver().query(uri, PROJECTION, null, null, null);
                    }
                    if (cursor == null) continue;
                    int idxPkg = cursor.getColumnIndex("package_name");
                    int idxTitle = cursor.getColumnIndex("title");
                    int idxIntent = cursor.getColumnIndex("intent_uri");
                    int idxPoster = cursor.getColumnIndex("poster_art_uri");
                    int idxThumb = cursor.getColumnIndex("thumbnail_uri");
                    int idxShort = cursor.getColumnIndex("short_description");
                    int idxLong = cursor.getColumnIndex("long_description");
                    int idxPreview = cursor.getColumnIndex("preview_video_uri");
                    int checked = 0;
                    while (cursor.moveToNext() && checked++ < 400 && items.size() < 8) {
                        String rowPkg = idxPkg < 0 ? "" : value(cursor, idxPkg);
                        if (!matchesPackage(pkg, rowPkg)) continue;
                        String title = idxTitle < 0 ? "" : value(cursor, idxTitle);
                        String action = idxIntent < 0 ? "" : value(cursor, idxIntent);
                        if (title.isEmpty() || action.isEmpty() || !actions.add(action)) continue;
                        String art = idxPoster < 0 ? "" : value(cursor, idxPoster);
                        if (art.isEmpty() && idxThumb >= 0) art = value(cursor, idxThumb);
                        String description = idxShort < 0 ? "" : value(cursor, idxShort);
                        if (description.isEmpty() && idxLong >= 0) description = value(cursor, idxLong);
                        Item item = new Item(rowPkg, title, description, art, action);
                        item.preview = idxPreview < 0 ? "" : value(cursor, idxPreview);
                        if (item.intent() != null) items.add(item);
                    }
                } catch (SecurityException e) {
                    blocked = true;
                    Log.w("LumaRec", "TV provider restricted reading table " + table + ": " + e.getMessage());
                } catch (Exception e) {
                    Log.w("LumaRec", "Error reading table " + table + ": " + e.getMessage());
                } finally {
                    if (cursor != null) {
                        try { cursor.close(); } catch (Exception ignored) {}
                    }
                }
            }
            Feed feed = new Feed(items, !items.isEmpty() ? "Ready · " + items.size() + " shared titles" : blocked
                    ? "This TV restricts recommendation access. The clock remains available."
                    : "No shared recommendations are available from this app on this TV.");
            if (!closed) ui.post(() -> {
                if (!closed) {
                    cache.put(pkg, feed);
                    List<Loaded> cbs = inFlight.remove(pkg);
                    if (cbs != null) {
                        for (Loaded cb : cbs) cb.ready(feed);
                    }
                }
            });
        });
    }
    private static String column(Cursor c,String name) {int index=c.getColumnIndex(name);return index<0?"":value(c,index);}
    private static String value(Cursor c,int column) { return c.isNull(column) ? "" : c.getString(column); }
    void close() { closed=true; worker.shutdownNow(); }
}

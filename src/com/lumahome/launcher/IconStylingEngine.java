package com.lumahome.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.CornerPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.Log;
import android.util.LruCache;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

/**
 * Cached material rendering for app icons. Flattened tile artwork fills the chosen mask without stretching;
 * only explicit Android foreground layers are eligible for glyph recoloring.
 * Material backgrounds, optional effects and optical sizing share one output shape.
 */
public final class IconStylingEngine {

    private static final String TAG = "LumaIconEngine";
    private static final int SOLID_ALPHA = 160;

    public static final class Config {
        public final String style;       // "original", "minimalist", "monochrome", "paper", "glass", "dark", "flat", "outlined"
        public final String color;       // "white", "black", "accent", "original"
        public final String shape;       // "circle", "squircle", "rounded", "square"
        public final int sizePct;        // 85, 100, 115, 130
        public final String background;  // "glass", "solid_dark", "transparent", "gradient"
        public final String effects;     // "shadow", "border", "depth", "none"
        public final int accentColor;
        // Liquid glass plate parameters, shared with the launcher's glass surfaces (dock, controls).
        public final int glassFrost;      // 0..100, same as the "Glass Frost Depth" setting
        public final float glassSheen;    // same multiplier the launcher's surfaces use (0 = none)
        public final int glassTint;       // theme tint of the glass body (opaque RGB)
        public final boolean glassContrast; // high-contrast mode: accent rim instead of specular rim
        public final boolean livePlate;   // host draws a live refracted plate behind; engine renders glyph only

        public Config(String style, String color, String shape, int sizePct, String background, String effects, int accentColor) {
            this(style, color, shape, sizePct, background, effects, accentColor, 0, 0.55f, 0xFF171114, false, false);
        }

        public Config(String style, String color, String shape, int sizePct, String background, String effects, int accentColor,
                      int glassFrost, float glassSheen, int glassTint, boolean glassContrast, boolean livePlate) {
            this.style = style != null ? style : "brand";
            this.color = color != null ? color : "original";
            this.shape = shape != null ? shape : "squircle";
            this.sizePct = sizePct > 0 ? sizePct : 100;
            this.background = background != null ? background : "auto";
            this.effects = effects != null ? effects : "shadow";
            this.accentColor = accentColor;
            this.glassFrost = Math.max(0, Math.min(100, glassFrost));
            this.glassSheen = Math.max(0f, glassSheen);
            this.glassTint = glassTint | 0xFF000000;
            this.glassContrast = glassContrast;
            this.livePlate = livePlate;
        }

        public Config withLivePlate(boolean live) {
            return new Config(style, color, shape, sizePct, background, effects, accentColor,
                    glassFrost, glassSheen, glassTint, glassContrast, live);
        }

        public String cacheKey(String pkg, int targetSize) {
            return cacheKey(pkg, targetSize, targetSize);
        }

        public String cacheKey(String pkg, int targetW, int targetH) {
            String dim = targetW == targetH ? String.valueOf(targetW) : (targetW + "x" + targetH);
            String key = pkg + ":" + dim + ":" + style + ":" + color + ":" + shape + ":" + sizePct + ":" + background + ":" + effects + ":" + accentColor;
            if (usesGlassPlate(this)) {
                key += ":g" + glassFrost + ":" + Math.round(glassSheen * 100f) + ":" + Integer.toHexString(glassTint)
                        + ":" + (glassContrast ? 1 : 0) + ":" + (livePlate ? "live" : "baked");
            }
            return key;
        }
    }

    /** True when the icon sits on the liquid glass plate (explicit glass background, or glass style on auto). */
    public static boolean usesGlassPlate(Config config) {
        if (config == null || isFrameless(config.shape)) return false;
        return "glass".equals(config.background) || ("glass".equals(config.style) && "auto".equals(config.background));
    }

    public static boolean isFrameless(String shape) {
        return "frameless".equals(shape);
    }

    public static boolean usesCustomPath(String shape) {
        if (shape == null) return false;
        return "superellipse".equals(shape) || "teardrop".equals(shape) || "petal".equals(shape)
                || "scallop".equals(shape) || "hexagon".equals(shape) || "octagon".equals(shape)
                || "shield".equals(shape) || "cushion".equals(shape);
    }

    public static int shapeTileWidth(String shape, int baseSize) {
        if ("landscape".equals(shape)) return Math.round(baseSize * 1.62f);
        if ("poster".equals(shape)) return Math.round(baseSize * 0.84f);
        return baseSize;
    }

    public static int shapeTileHeight(String shape, int baseSize) {
        if ("landscape".equals(shape)) return Math.round(baseSize * 0.92f);
        if ("poster".equals(shape)) return Math.round(baseSize * 1.12f);
        return baseSize;
    }

    /** Result of glyph extraction for one app icon. Style-independent, so it is cached separately. */
    private static final class Glyph {
        Bitmap bitmap;
        boolean ok;
        String method;
        String reason = "";
        float fill;          // ink density inside the glyph's own bounding box
        float inkFrac;       // ink relative to the analysed source area
        float seamDensity;   // share of glyph pixels that sit on a hard colour boundary
        float structure;     // share of glyph pixels that differ clearly from the dominant tone
        float holes;         // enclosed transparent area (counters, cut-outs) relative to bbox
        int tones;           // quantised colours needed to cover 85% of the glyph
        int parts;           // significant connected components
        int domLum = 255;    // dominant luminance of the glyph
        int lumSpread;       // luminance spread around the dominant tone

        Glyph(String method) { this.method = method; }

        Glyph fail(String why) { ok = false; reason = why; return this; }

        String describe() {
            return String.format(Locale.US, "%s %s fill=%.2f ink=%.3f seams=%.3f struct=%.2f holes=%.2f tones=%d parts=%d",
                    method, ok ? "OK" : "FALLBACK(" + reason + ")", fill, inkFrac, seamDensity, structure, holes, tones, parts);
        }
    }

    private static final LruCache<String, Drawable> sCache = new LruCache<String, Drawable>(8 * 1024) {
        @Override protected int sizeOf(String key, Drawable value) {
            return value instanceof BitmapDrawable ? Math.max(1, ((BitmapDrawable)value).getBitmap().getByteCount()/1024) : 1;
        }
    };

    // Extracted glyphs are style-independent: switching styles re-uses them instead of re-analysing icons.
    private static final LruCache<String, Glyph> sGlyphCache = new LruCache<String, Glyph>(6 * 1024) {
        @Override
        protected int sizeOf(String key, Glyph g) {
            return g.bitmap != null ? Math.max(1, g.bitmap.getByteCount() / 1024) : 1;
        }
    };

    private static final java.util.concurrent.ConcurrentHashMap<String, Long> sPackageRevisions =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static final LruCache<String, Path> sShapePathCache = new LruCache<>(64);

    public static void invalidatePackage(String pkg) {
        if (pkg != null) {
            sPackageRevisions.remove(pkg);
        }
    }

    public static void clearCache() {
        sCache.evictAll();
        sGlyphCache.evictAll();
        sPackageRevisions.clear();
    }

    public static Drawable getStyledIcon(Context context, String pkg, Drawable original, int width, int height, Config config) {
        if (original == null) return null;
        int targetW = Math.max(16, width > 0 ? width : 160);
        int targetH = Math.max(16, height > 0 ? height : 160);
        int targetMin = Math.min(targetW, targetH);
        long revision = 0;
        if (pkg != null) {
            Long cachedRev = sPackageRevisions.get(pkg);
            if (cachedRev != null) {
                revision = cachedRev;
            } else {
                try {
                    revision = context.getPackageManager().getPackageInfo(pkg, 0).lastUpdateTime;
                } catch (Exception ignored) {}
                sPackageRevisions.put(pkg, revision);
            }
        }
        String key = config.cacheKey(pkg != null ? pkg : "sample", targetW, targetH)+":"+revision;
        if(original instanceof BitmapDrawable)key+=":"+((BitmapDrawable)original).getBitmap().getGenerationId();
        Drawable cached = sCache.get(key);
        if (cached != null) return cached.getConstantState().newDrawable(context.getResources()).mutate();

        try {
            // Brand and Original keep flattened logos intact on "auto" background,
            // except when using the "glass" background or "frameless" cutout shape so the
            // floating adaptive foreground glyph can sit directly over glass or wallpaper.
            boolean extractGlyph = isFrameless(config.shape)
                    || (!"brand".equals(config.style) && !"original".equals(config.style))
                    || "glass".equals(config.background);
            Glyph glyph=extractGlyph?obtainGlyph((pkg==null?"sample":pkg)+":"+revision,original,targetMin):null;
            Bitmap rendered=(glyph!=null&&glyph.ok)?renderStyledBitmap(glyph,targetW,targetH,config):renderOriginalFallback(original,targetW,targetH,config);
            if (rendered != null) {
                Drawable result = new BitmapDrawable(context.getResources(), rendered);
                sCache.put(key, result);
                return result;
            }
        } catch (Throwable t) {
            // Graceful fallback to original drawable on unexpected memory or render error
            Log.w(TAG, "styling failed for " + pkg, t);
        }
        return original;
    }

    public static Bitmap renderFullOriginalBitmap(Drawable original) {
        if (original == null) return null;
        try {
            int w = Math.max(1, original.getIntrinsicWidth());
            int h = Math.max(1, original.getIntrinsicHeight());
            float scale = Math.min(1f, 512f / Math.max(w, h));
            w = Math.max(1, Math.round(w * scale));
            h = Math.max(1, Math.round(h * scale));
            Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Rect bounds = new Rect(original.getBounds());
            try {
                original.setBounds(0, 0, w, h);
                original.draw(new Canvas(bitmap));
            } finally {
                original.setBounds(bounds);
            }
            // Trim transparent borders only - NEVER strip backgrounds or segment glyphs
            Bitmap trimmed = trimTransparent(bitmap);
            if (trimmed != bitmap) bitmap.recycle();
            return trimmed;
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------------------------------

    public static Path buildShapePath(String shape, RectF baseBounds, float outset, Path reuse) {
        Path path = reuse != null ? reuse : new Path();
        path.reset();
        if (baseBounds == null || baseBounds.width() <= 0f || baseBounds.height() <= 0f) return path;
        int bwQ = Math.round(baseBounds.width() * 2f);
        int bhQ = Math.round(baseBounds.height() * 2f);
        int outQ = Math.round(outset * 4f);
        String cacheKey = (shape != null ? shape : "squircle") + ":" + bwQ + "x" + bhQ + ":" + outQ;
        Path cached = sShapePathCache.get(cacheKey);
        if (cached != null) {
            path.set(cached);
            if (baseBounds.left != 0f || baseBounds.top != 0f) {
                path.offset(baseBounds.left, baseBounds.top);
            }
            return path;
        }
        Path built = new Path();
        float L = -outset;
        float T = -outset;
        float R = baseBounds.width() + outset;
        float B = baseBounds.height() + outset;
        float w = R - L;
        float h = B - T;
        if (w <= 0.5f || h <= 0.5f) return path;
        float cx = (L + R) * 0.5f;
        float cy = (T + B) * 0.5f;
        float baseMin = Math.min(baseBounds.width(), baseBounds.height());
        float minDim = Math.min(w, h);
        RectF r = new RectF(L, T, R, B);

        if ("teardrop".equals(shape)) {
            float rBig = Math.min(minDim * 0.5f, Math.max(0f, baseMin * 0.5f + outset));
            float rTip = Math.min(minDim * 0.5f, Math.max(0f, baseMin * 0.11f + outset));
            built.addRoundRect(r, new float[]{rBig, rBig, rBig, rBig, rTip, rTip, rBig, rBig}, Path.Direction.CW);
        } else if ("petal".equals(shape)) {
            float rBig = Math.min(minDim * 0.5f, Math.max(0f, baseMin * 0.48f + outset));
            float rSharp = Math.min(minDim * 0.5f, Math.max(0f, baseMin * 0.10f + outset));
            built.addRoundRect(r, new float[]{rBig, rBig, rSharp, rSharp, rBig, rBig, rSharp, rSharp}, Path.Direction.CW);
        } else if ("superellipse".equals(shape)) {
            float rx = w * 0.5f;
            float ry = h * 0.5f;
            double exp = 2.0 / 4.4;
            int steps = 96;
            for (int i = 0; i < steps; i++) {
                double a = (2.0 * Math.PI * i) / steps;
                double ca = Math.cos(a), sa = Math.sin(a);
                float x = (float) (cx + rx * Math.signum(ca) * Math.pow(Math.abs(ca), exp));
                float y = (float) (cy + ry * Math.signum(sa) * Math.pow(Math.abs(sa), exp));
                if (i == 0) built.moveTo(x, y);
                else built.lineTo(x, y);
            }
            built.close();
        } else if ("scallop".equals(shape)) {
            float baseHalf = baseMin * 0.5f;
            float amp = baseHalf * 0.068f;
            float meanR = Math.max(1f, minDim * 0.5f - amp);
            float scaleX = w / Math.max(1f, minDim);
            float scaleY = h / Math.max(1f, minDim);
            int steps = 128;
            for (int i = 0; i < steps; i++) {
                double a = (2.0 * Math.PI * i) / steps;
                float rad = Math.max(1f, meanR + (float) (amp * Math.cos(8.0 * a)));
                float x = cx + rad * scaleX * (float) Math.cos(a);
                float y = cy + rad * scaleY * (float) Math.sin(a);
                if (i == 0) built.moveTo(x, y);
                else built.lineTo(x, y);
            }
            built.close();
        } else if ("hexagon".equals(shape)) {
            float rx = baseBounds.width() * 0.495f + outset * 1.12f;
            float ry = baseBounds.height() * 0.455f + outset;
            float[] vx = {cx - rx, cx - rx * 0.50f, cx + rx * 0.50f, cx + rx, cx + rx * 0.50f, cx - rx * 0.50f};
            float[] vy = {cy, cy - ry, cy - ry, cy, cy + ry, cy + ry};
            float t = 0.16f;
            for (int i = 0; i < 6; i++) {
                int prev = (i + 5) % 6;
                int next = (i + 1) % 6;
                float sx = vx[i] + (vx[prev] - vx[i]) * t;
                float sy = vy[i] + (vy[prev] - vy[i]) * t;
                float ex = vx[i] + (vx[next] - vx[i]) * t;
                float ey = vy[i] + (vy[next] - vy[i]) * t;
                if (i == 0) built.moveTo(sx, sy);
                else built.lineTo(sx, sy);
                built.quadTo(vx[i], vy[i], ex, ey);
            }
            built.close();
        } else if ("octagon".equals(shape)) {
            float baseCut = baseMin * 0.24f;
            float cut = Math.max(0f, Math.min(minDim * 0.44f, baseCut + outset * 0.5858f));
            if (cut <= 1f) {
                built.addRect(r, Path.Direction.CW);
            } else {
                built.moveTo(L + cut, T);
                built.lineTo(R - cut, T);
                built.lineTo(R, T + cut);
                built.lineTo(R, B - cut);
                built.lineTo(R - cut, B);
                built.lineTo(L + cut, B);
                built.lineTo(L, B - cut);
                built.lineTo(L, T + cut);
                built.close();
            }
        } else if ("shield".equals(shape)) {
            float rTop = Math.min(w * 0.28f, Math.max(2f, baseMin * 0.18f + outset));
            float yMid = T + h * 0.48f;
            float tipW = Math.max(2f, w * 0.055f);
            float tipLift = Math.max(1f, h * 0.024f);
            float tipY = B + Math.max(0f, outset * 0.12f);
            built.moveTo(L + rTop, T);
            built.lineTo(R - rTop, T);
            built.arcTo(new RectF(R - rTop * 2f, T, R, T + rTop * 2f), 270f, 90f, false);
            built.lineTo(R, yMid);
            built.cubicTo(R, T + h * 0.72f, cx + w * 0.24f, B - h * 0.07f, cx + tipW, tipY - tipLift);
            built.quadTo(cx, tipY, cx - tipW, tipY - tipLift);
            built.cubicTo(cx - w * 0.24f, B - h * 0.07f, L, T + h * 0.72f, L, yMid);
            built.lineTo(L, T + rTop);
            built.arcTo(new RectF(L, T, L + rTop * 2f, T + rTop * 2f), 180f, 90f, false);
            built.close();
        } else if ("cushion".equals(shape)) {
            float rx = w * 0.5f;
            float ry = h * 0.5f;
            int steps = 96;
            for (int i = 0; i < steps; i++) {
                double a = (2.0 * Math.PI * i) / steps;
                float x = cx + rx * (float) (0.915 * Math.cos(a) + 0.085 * Math.cos(3.0 * a));
                float y = cy + ry * (float) (0.915 * Math.sin(a) - 0.085 * Math.sin(3.0 * a));
                if (i == 0) built.moveTo(x, y);
                else built.lineTo(x, y);
            }
            built.close();
        } else {
            float baseRad = getShapeCornerRadius(shape, baseMin);
            float rad = Math.min(minDim * 0.5f, Math.max(0f, baseRad + outset));
            if (rad >= minDim * 0.5f - 0.5f && Math.abs(w - h) <= 1f) {
                built.addOval(r, Path.Direction.CW);
            } else {
                built.addRoundRect(r, rad, rad, Path.Direction.CW);
            }
        }
        sShapePathCache.put(cacheKey, built);
        path.set(built);
        if (baseBounds.left != 0f || baseBounds.top != 0f) {
            path.offset(baseBounds.left, baseBounds.top);
        }
        return path;
    }

    private static int sampleBorderFillColor(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (w <= 0 || h <= 0) return 0xFF181D24;
        long r = 0, g = 0, b = 0, cnt = 0;
        int[][] pts = {
                {w / 8, h / 8}, {w * 7 / 8, h / 8}, {w / 8, h * 7 / 8}, {w * 7 / 8, h * 7 / 8},
                {w / 2, Math.max(0, h / 12)}, {w / 2, Math.min(h - 1, h * 11 / 12)},
                {Math.max(0, w / 12), h / 2}, {Math.min(w - 1, w * 11 / 12), h / 2}
        };
        for (int[] pt : pts) {
            int c = bmp.getPixel(Math.max(0, Math.min(w - 1, pt[0])), Math.max(0, Math.min(h - 1, pt[1])));
            if (Color.alpha(c) >= 200) {
                r += Color.red(c); g += Color.green(c); b += Color.blue(c); cnt++;
            }
        }
        if (cnt == 0) return 0xFF181D24;
        return Color.rgb((int) (r / cnt), (int) (g / cnt), (int) (b / cnt));
    }

    /** Aspect-preserving artwork clipped to the selected shape (optionally colour-filtered). */
    private static Bitmap renderShapedArtwork(Bitmap fullOriginal, int targetW, int targetH, Config config, ColorFilter filter) {
        Bitmap output = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(output);

        int targetMin = Math.min(targetW, targetH);
        RectF bounds = new RectF(0, 0, targetW, targetH);
        float radius = getShapeCornerRadius(config.shape, targetMin);
        Path path = buildShapePath(config.shape, bounds, 0f, null);
        boolean frameless = isFrameless(config.shape);

        renderBackground(canvas, path, bounds, radius, config);
        canvas.save();
        if (!frameless) canvas.clipPath(path);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setColorFilter(filter);
        float scale = Math.max(.65f, Math.min(1.35f, config.sizePct / 100f));
        // Full tile artwork fills the mask when its aspect ratio matches the tile;
        // mismatched square icons inside landscape/poster cards sit on a color-matched plate without cropping.
        boolean tileArtwork = hasArtworkBacking(fullOriginal);
        float srcAspect = fullOriginal.getWidth() / (float) Math.max(1, fullOriginal.getHeight());
        float dstAspect = targetW / (float) Math.max(1, targetH);
        boolean aspectMatches = Math.max(srcAspect / dstAspect, dstAspect / srcAspect) <= 1.38f;
        float w, h;
        if (frameless) {
            float availW = targetW * Math.min(0.92f, 0.80f * scale);
            float availH = targetH * Math.min(0.92f, 0.80f * scale);
            float factor = Math.min(availW / fullOriginal.getWidth(), availH / fullOriginal.getHeight());
            w = fullOriginal.getWidth() * factor;
            h = fullOriginal.getHeight() * factor;
            RectF dst = new RectF((targetW - w) / 2f, (targetH - h) / 2f, (targetW + w) / 2f, (targetH + h) / 2f);
            Path softClip = null;
            if (tileArtwork) {
                softClip = new Path();
                float sr = Math.min(w, h) * 0.24f;
                softClip.addRoundRect(dst, sr, sr, Path.Direction.CW);
            }
            if (!"none".equals(config.effects)) {
                Paint shadow = new Paint(paint);
                shadow.setColorFilter(new PorterDuffColorFilter(0x52000000, PorterDuff.Mode.SRC_IN));
                RectF offset = new RectF(dst);
                offset.offset(0, targetMin * 0.032f);
                if (softClip != null) {
                    canvas.save();
                    Path sClip = new Path(softClip);
                    sClip.offset(0, targetMin * 0.032f);
                    canvas.clipPath(sClip);
                    canvas.drawBitmap(fullOriginal, null, offset, shadow);
                    canvas.restore();
                } else {
                    canvas.drawBitmap(fullOriginal, null, offset, shadow);
                }
            }
            if (softClip != null) canvas.clipPath(softClip);
            canvas.drawBitmap(fullOriginal, null, dst, paint);
            canvas.restore();
            return output;
        } else if (tileArtwork && aspectMatches) {
            float factor = Math.max(targetW / (float) fullOriginal.getWidth(), targetH / (float) fullOriginal.getHeight()) * Math.max(1f, scale);
            w = fullOriginal.getWidth() * factor;
            h = fullOriginal.getHeight() * factor;
        } else if (tileArtwork) {
            // Square brand tile placed inside a landscape or poster card: fill card with its edge tone
            if ("auto".equals(config.background) && ("brand".equals(config.style) || "original".equals(config.style))) {
                Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
                fill.setColor(sampleBorderFillColor(fullOriginal));
                if (filter != null) fill.setColorFilter(filter);
                canvas.drawRect(bounds, fill);
            }
            float availW = targetW * Math.min(0.86f, 0.78f * scale);
            float availH = targetH * Math.min(0.86f, 0.78f * scale);
            float factor = Math.min(availW / fullOriginal.getWidth(), availH / fullOriginal.getHeight());
            w = fullOriginal.getWidth() * factor;
            h = fullOriginal.getHeight() * factor;
        } else {
            float availW = targetW * Math.min(.94f, .76f * scale);
            float availH = targetH * Math.min(.94f, .76f * scale);
            float factor = Math.min(availW / fullOriginal.getWidth(), availH / fullOriginal.getHeight());
            w = fullOriginal.getWidth() * factor;
            h = fullOriginal.getHeight() * factor;
            float diagLimit = "cushion".equals(config.shape) ? 0.78f
                    : ("scallop".equals(config.shape) || "hexagon".equals(config.shape) || "shield".equals(config.shape)) ? 0.86f
                    : ("circle".equals(config.shape) || "teardrop".equals(config.shape) || "petal".equals(config.shape)) ? 0.93f : 2f;
            if (diagLimit < 1.5f) {
                float diagonal = (float) Math.hypot(w, h), limit = targetMin * diagLimit;
                if (diagonal > limit) { w *= limit / diagonal; h *= limit / diagonal; }
            }
        }
        RectF destination = new RectF((targetW - w) / 2f, (targetH - h) / 2f, (targetW + w) / 2f, (targetH + h) / 2f);
        if ("shadow".equals(config.effects) || "depth".equals(config.effects)) {
            Paint shadow = new Paint(paint);
            shadow.setColorFilter(new PorterDuffColorFilter(0x55000000, PorterDuff.Mode.SRC_IN));
            RectF offset = new RectF(destination);
            offset.offset(0, targetMin * .018f);
            canvas.drawBitmap(fullOriginal, null, offset, shadow);
        }
        canvas.drawBitmap(fullOriginal, null, destination, paint);
        canvas.restore();
        if (!usesGlassPlate(config) && (("paper".equals(config.style) && !"glass".equals(config.effects)) || "depth".equals(config.effects))) {
            renderMaterialEdge(canvas, bounds, config.shape, targetMin);
        }
        return output;
    }

    /** Detect a complete artwork tile by alpha coverage, never by package or backing color. */
    private static boolean hasArtworkBacking(Bitmap artwork) {
        int aw = artwork.getWidth(), ah = artwork.getHeight();
        if (aw <= 0 || ah <= 0) return false;
        int[] px = new int[aw * ah];
        artwork.getPixels(px, 0, aw, 0, 0, aw, ah);
        int opaque = 0, total = 0;
        for (int y = 0; y < 32; y++) {
            int sy = Math.min(ah - 1, (int) ((y + .5f) * ah / 32));
            int row = sy * aw;
            for (int x = 0; x < 32; x++) {
                int sx = Math.min(aw - 1, (int) ((x + .5f) * aw / 32));
                if ((px[row + sx] >>> 24) >= 240) opaque++;
                total++;
            }
        }
        return opaque >= total * .85f;
    }

    /**
     * Used when no trustworthy glyph exists: keep the real logo intact rather than produce a broken
     * silhouette. Monochrome can safely desaturate (that never alters shapes); other styles keep colour.
     */
    private static Bitmap renderOriginalFallback(Drawable original, int targetW, int targetH, Config config) {
        Bitmap full = renderFullOriginalBitmap(original);
        if (full == null) return null;
        ColorFilter filter = null;
        if ("monochrome".equals(config.style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(0f);
            filter = new ColorMatrixColorFilter(cm);
        }
        Bitmap out = renderShapedArtwork(full, targetW, targetH, config, filter);
        if (wantsBorderRim(config)) {
            RectF bounds = new RectF(0, 0, targetW, targetH);
            renderBorderRim(new Canvas(out), bounds, config);
        }
        return out;
    }

    private static Bitmap renderStyledBitmap(Glyph glyph, int targetW, int targetH, Config config) {
        Bitmap output = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(output);

        int targetMin = Math.min(targetW, targetH);
        RectF bounds = new RectF(0, 0, targetW, targetH);
        float radius = getShapeCornerRadius(config.shape, targetMin);
        boolean frameless = isFrameless(config.shape);

        // Clip canvas to the user-selected icon shape
        Path shapePath = buildShapePath(config.shape, bounds, 0f, null);

        // Step 1: Render background plate if not transparent / frameless
        renderBackground(canvas, shapePath, bounds, radius, config);

        // Step 2: Transform glyph according to chosen style and color
        Bitmap styledGlyph = transformGlyphArtwork(glyph, config);

        // Step 3: Position and scale glyph by visual weight (ink area), not by bounding box
        if (styledGlyph != null) {
            canvas.save();
            if (!frameless) canvas.clipPath(shapePath);

            RectF box = glyphBox(glyph, styledGlyph.getWidth(), styledGlyph.getHeight(), targetW, targetH, config.shape, config.sizePct);
            Rect dst = new Rect(Math.round(box.left), Math.round(box.top), Math.round(box.right), Math.round(box.bottom));

            // Optional drop shadow effect under the glyph
            if ((frameless || "shadow".equals(config.effects) || "depth".equals(config.effects)) && !"flat".equals(config.style) && !"none".equals(config.effects)) {
                Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                shadowPaint.setColorFilter(new PorterDuffColorFilter(frameless ? 0x58000000 : 0x40000000, PorterDuff.Mode.SRC_IN));
                int off = Math.max(1, targetMin / (frameless ? 32 : 50));
                Rect shadowDst = new Rect(dst.left, dst.top + off, dst.right, dst.bottom + off);
                canvas.drawBitmap(styledGlyph, null, shadowDst, shadowPaint);
            }

            Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            canvas.drawBitmap(styledGlyph, null, dst, glyphPaint);
            canvas.restore();
        }

        if (!frameless && "depth".equals(config.effects) && !usesGlassPlate(config)) {
            renderMaterialEdge(canvas, bounds, config.shape, targetMin);
        }
        // Step 4: Render subtle specular rim / border if requested or for glass style.
        // The liquid glass plate already carries its own optical rim, so never stack a second one on it.
        if (wantsBorderRim(config)) {
            renderBorderRim(canvas, bounds, config);
        }

        return output;
    }

    private static boolean wantsBorderRim(Config config) {
        if (usesGlassPlate(config) || isFrameless(config.shape)) return false;
        return "border".equals(config.effects) || "glass".equals(config.style) || "outlined".equals(config.style) || "depth".equals(config.effects);
    }

    /**
     * Sizes a glyph so that every icon carries similar visual weight: dense/solid glyphs are drawn a
     * little smaller, thin/airy glyphs a little larger, and nothing touches the curved edge of the shape.
     */
    private static RectF glyphBox(Glyph glyph, int gw, int gh, int targetW, int targetH, String shape, int sizePct) {
        int size = Math.min(targetW, targetH);
        float aspect = gw / (float) Math.max(1, gh);
        float zoom = Math.max(.65f, Math.min(1.35f, sizePct / 100f));
        float base = size * (isFrameless(shape) ? 0.72f : 0.62f);
        float w, h;
        if (aspect >= 1f) { w = base; h = base / aspect; } else { h = base; w = base * aspect; }

        float area = Math.max(0.02f, glyph.fill) * w * h / (size * (float) size);
        float k = (float) Math.sqrt(0.20f / Math.max(0.01f, area));
        k = Math.max(0.86f, Math.min(1.14f, k));
        w *= k * zoom;
        h *= k * zoom;

        float maxW = targetW * 0.88f;
        float maxH = targetH * 0.88f;
        if (w > maxW) { float f = maxW / w; w *= f; h *= f; }
        if (h > maxH) { float f = maxH / h; w *= f; h *= f; }

        float diagCap = "cushion".equals(shape) ? 0.78f
                : ("scallop".equals(shape) || "hexagon".equals(shape) || "shield".equals(shape)) ? 0.86f
                : ("circle".equals(shape) || "teardrop".equals(shape) || "petal".equals(shape)) ? 0.90f
                : ("squircle".equals(shape) || "superellipse".equals(shape)) ? 0.96f
                : "octagon".equals(shape) ? 0.98f : 1.30f;
        float diag = (float) Math.hypot(w, h);
        if (diag > diagCap * size) { float f = diagCap * size / diag; w *= f; h *= f; }

        float left = (targetW - w) / 2f, top = (targetH - h) / 2f;
        return new RectF(left, top, left + w, top + h);
    }

    private static void renderBackground(Canvas canvas,Path shapePath,RectF bounds,float radius,Config config){
        if(isFrameless(config.shape)||"transparent".equals(config.background)||("original".equals(config.style)&&"auto".equals(config.background)))return;
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);canvas.save();canvas.clipPath(shapePath);
        if(usesGlassPlate(config)){
            // Live plate: the host view draws refracted backdrop + body + rim behind a transparent icon.
            if(!config.livePlate) renderDockMatchedLiquidGlass(canvas, bounds, radius, config);
            canvas.restore();
            return;
        }
        String style=config.style;int top=0xFF202A32,bottom=0xFF131B22;
        if("paper".equals(style)){top=0xFF514A41;bottom=0xFF39342F;}
        else if("dark".equals(style)){top=0xFF14181F;bottom=0xFF06090E;}
        else if("flat".equals(style)){top=bottom=0xFF000000|(config.accentColor&0xFFFFFF);}
        else if("outlined".equals(style)){top=bottom=0x12000000;}
        else if("minimalist".equals(style)){top=bottom=0xFF202428;}
        else if("monochrome".equals(style)){top=0xFF363636;bottom=0xFF181818;}
        else if("glass".equals(style)){top=0x65FFFFFF;bottom=0x35000000|(config.accentColor&0xFFFFFF);}
        if("black".equals(config.color)&&"auto".equals(config.background)){top=0xFFE4E7EB;bottom=0xFFC9CFD6;}
        if("solid_dark".equals(config.background)){top=bottom=0xFF141920;}
        else if("gradient".equals(config.background)){top=0xFF202A38;bottom=0xB0000000|(config.accentColor&0xFFFFFF);}
        p.setShader(new LinearGradient(0,bounds.top,0,bounds.bottom,top,bottom,Shader.TileMode.CLAMP));canvas.drawRect(bounds,p);p.setShader(null);
        if("paper".equals(style)){
            p.setColor(0x0CFFFFFF);p.setStrokeWidth(Math.max(1,bounds.width()/220f));
            for(float y=3;y<bounds.height();y+=Math.max(3,bounds.height()/72f))canvas.drawLine(0,y,bounds.width(),y,p);
        }
        if("glass".equals(style)){
            p.setShader(new LinearGradient(0,0,bounds.width(),bounds.height(),new int[]{0x55FFFFFF,0x08FFFFFF,0x00FFFFFF},new float[]{0,.45f,1},Shader.TileMode.CLAMP));canvas.drawRect(bounds,p);
        }
        canvas.restore();
    }

    /**
     * Translucent optical Liquid Glass lens for icon backgrounds.
     *
     * Unlike a static screen-captured bitmap patch (which freezes the background image from an old screen
     * coordinate when scrolling or changing focus), this renders a true see-through optical glass lens:
     * 1. Smoked-crystal translucent body so the live wallpaper behind the icon flows through in real time
     * 2. Inverse-power radial bevel meniscus near the rim (clear center, compressed glowing glass edge)
     * 3. Diagonal Fresnel reflection & internal cyan caustic bounce
     * 4. Top 42% curved specular dome catchlight
     * 5. Razor-sharp 5-stop diagonal dual-lobe (30 deg / 210 deg) specular rim
     */
    private static void renderDockMatchedLiquidGlass(Canvas canvas, RectF bounds, float radius, Config config) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // Always maintain optical liquid glass highlights even if global sheen pref is 0
        float sh = Math.max(0.85f, config.glassSheen);
        int baseRgb = config.glassTint & 0x00FFFFFF;

        // 1. Crystal-clear translucent body matching glassPanelDrawable on the control dock
        //    (keeps flat center transparent so live wallpaper and outer bevel refraction shine through)
        int eff = Math.min(54, Math.round(config.glassFrost * 0.58f));
        int topA = Math.max(14, Math.min(180, Math.round(eff * 1.15f)));
        int botA = Math.max(22, Math.min(200, Math.round(eff * 1.45f)));
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom,
                (topA << 24) | baseRgb, (botA << 24) | baseRgb, Shader.TileMode.CLAMP));
        canvas.drawRect(bounds, p);

        // 2. Outer bevel ring meniscus sheen (0..76% completely clear center, 76..100% curved rim meniscus)
        float cx = bounds.centerX();
        float cy = bounds.centerY();
        float maxR = Math.max(1f, Math.min(bounds.width(), bounds.height()) * 0.5f);
        int meniscusEdge = Color.argb(Math.min(54, Math.round(28 * sh)), 255, 255, 255);
        int meniscusMid = Color.argb(Math.min(28, Math.round(14 * sh)), 186, 230, 253);
        p.setShader(new RadialGradient(
                cx, cy, maxR,
                new int[]{0x00FFFFFF, 0x00FFFFFF, meniscusMid, meniscusEdge},
                new float[]{0f, 0.76f, 0.90f, 1f},
                Shader.TileMode.CLAMP
        ));
        canvas.drawRect(bounds, p);

        // 3. Subtle diagonal Fresnel reflection & bottom-right internal cyan caustic bounce (matching dock)
        int topGlow = Color.argb(Math.min(48, Math.round(20 * sh)), 255, 255, 255);
        int botCaustic = Color.argb(Math.min(56, Math.round(18 * sh)), 186, 230, 253);
        p.setShader(new LinearGradient(bounds.left, bounds.top, bounds.right, bounds.bottom,
                new int[]{topGlow, 0x00FFFFFF, 0x00FFFFFF, botCaustic},
                new float[]{0f, 0.26f, 0.74f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(bounds, p);

        // 4. Subtle top crown catchlight (matching drawLiquidCausticsAndRim on the dock)
        float domeH = bounds.height() * 0.32f;
        canvas.save();
        canvas.clipRect(bounds.left, bounds.top, bounds.right, bounds.top + domeH);
        p.setShader(new LinearGradient(0, bounds.top, 0, bounds.top + domeH,
                Color.argb(Math.min(42, Math.round(16 * sh)), 255, 255, 255), 0x00FFFFFF,
                Shader.TileMode.CLAMP));
        canvas.drawRect(bounds, p);
        canvas.restore();
        p.setShader(null);

        // 5. Single beveled 5-stop diagonal dual-lobe specular rim (matching dock)
        float sw = Math.max(1.25f, Math.min(2.6f, Math.min(bounds.width(), bounds.height()) / 64f));
        float inset = sw / 2f;
        RectF strokeBounds = new RectF(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset);
        Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeJoin(Paint.Join.ROUND);
        rim.setStrokeWidth(sw);
        if (config.glassContrast) {
            rim.setColor(config.accentColor | 0xFF000000);
        } else {
            int rimTop = Color.argb(Math.min(242, Math.round(165 * sh)), 255, 255, 255);
            int rimChromatic = Color.argb(Math.min(115, Math.round(58 * sh)), 186, 230, 253);
            int rimBot = Color.argb(Math.min(195, Math.round(110 * sh)), 255, 255, 255);
            rim.setShader(new LinearGradient(strokeBounds.left, strokeBounds.top, strokeBounds.right, strokeBounds.bottom,
                    new int[]{rimTop, 0x1CFFFFFF, 0x10000000, rimChromatic, rimBot},
                    new float[]{0f, 0.26f, 0.52f, 0.78f, 1f}, Shader.TileMode.CLAMP));
        }
        canvas.drawPath(buildShapePath(config.shape, bounds, -inset, null), rim);
    }

    private static void renderMaterialEdge(Canvas canvas, RectF bounds, String shape, int minSize) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        float sw = Math.max(1f, minSize * .012f);
        p.setStrokeWidth(sw);
        p.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom, 0x60FFFFFF, 0x70000000, Shader.TileMode.CLAMP));
        canvas.drawPath(buildShapePath(shape, bounds, -sw, null), p);
    }

    private static void renderBorderRim(Canvas canvas, RectF bounds, Config config) {
        Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeJoin(Paint.Join.ROUND);
        rimPaint.setStrokeWidth(Math.max(1.2f, Math.min(bounds.width(), bounds.height()) / 100f));
        float inset = rimPaint.getStrokeWidth() / 2f;

        int topRim = "outlined".equals(config.style) ? 0xDDFFFFFF : "glass".equals(config.style) ? 0x88FFFFFF : 0x3AFFFFFF;
        int botRim = 0x12FFFFFF;
        rimPaint.setShader(new LinearGradient(0, bounds.top + inset, 0, bounds.bottom - inset, topRim, botRim, Shader.TileMode.CLAMP));
        canvas.drawPath(buildShapePath(config.shape, bounds, -inset, null), rimPaint);
    }

    public static float getShapeCornerRadius(String shape, float size) {
        if ("circle".equals(shape)) return size / 2f;
        if ("rounded".equals(shape)) return size * 0.22f;
        if ("square".equals(shape)) return size * 0.08f;
        if ("landscape".equals(shape)) return size * 0.16f;
        if ("poster".equals(shape)) return size * 0.18f;
        if ("frameless".equals(shape)) return size * 0.24f;
        return size * 0.38f; // squircle (default)
    }

    // ---------------------------------------------------------------------------------------------
    // Glyph extraction
    // ---------------------------------------------------------------------------------------------

    private static Glyph obtainGlyph(String pkg, Drawable original, int targetSize) {
        int analysis = Math.max(128, Math.min(256, targetSize));
        String name = pkg != null ? pkg : "sample";
        String key = name + "@" + analysis + ":" + original.getIntrinsicWidth() + "x" + original.getIntrinsicHeight();
        Glyph cached = sGlyphCache.get(key);
        if (cached != null) return cached;

        Glyph glyph=new Glyph("complete-artwork").fail("flattened artwork preserved");
        if(Build.VERSION.SDK_INT>=26&&original instanceof AdaptiveIconDrawable){
            Drawable foreground=((AdaptiveIconDrawable)original).getForeground();
            Bitmap raw=foreground==null?null:rasterize(foreground,analysis);
            if(raw!=null){
                Bitmap trimmed=trimTransparent(raw);
                if (trimmed != raw) raw.recycle();
                if(trimmed!=null){
                    Glyph separated=curatedGlyph(trimmed,"android foreground");
                    if(separated!=null){
                        long weight=0,luminance=0;
                        int tw=trimmed.getWidth(), th=trimmed.getHeight();
                        int[] tpx=new int[tw*th];
                        trimmed.getPixels(tpx,0,tw,0,0,tw,th);
                        boolean[] seenTones=new boolean[4096];
                        int toneCount=0;
                        for(int i=0;i<tpx.length;i++){
                            int pixel=tpx[i],alpha=pixel>>>24;
                            weight+=alpha;luminance+=(long)alpha*lum((pixel>>16)&255,(pixel>>8)&255,pixel&255);
                            if(alpha>160){
                                int keyTone=((pixel>>20)&15)<<8|((pixel>>12)&15)<<4|((pixel>>4)&15);
                                if(!seenTones[keyTone]){seenTones[keyTone]=true;toneCount++;}
                            }
                        }
                        separated.domLum=weight==0?128:(int)(luminance/weight);separated.lumSpread=64;
                        separated.method="android-foreground";
                        if(toneCount<=24)glyph=separated;else glyph.fail("illustrated foreground preserved");
                    }
                }
            }
        }
        if (!glyph.ok) glyph.bitmap = null; // failed glyphs are never drawn; don't keep their pixels
        Log.d(TAG, name + " -> " + glyph.describe());
        sGlyphCache.put(key, glyph);
        return glyph;
    }

    private static Glyph extractGlyph(Drawable original, int size) {
        Glyph fgResult = null;
        // Adaptive icons: the foreground layer *is* the logo; the background layer is the plate.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && original instanceof AdaptiveIconDrawable) {
            Drawable fg = ((AdaptiveIconDrawable) original).getForeground();
            if (fg != null) {
                Bitmap fgBmp = rasterize(fg, size);
                if (fgBmp != null) {
                    fgResult = analyze(fgBmp, "adaptive-fg", true, 0);
                    if (fgResult.ok) return fgResult;
                }
            }
        }
        Bitmap full = rasterize(original, size);
        if (full == null) {
            return fgResult != null ? fgResult : new Glyph("full-icon").fail("could not rasterize");
        }
        return analyze(full, "full-icon", false, 0);
    }

    private static Bitmap rasterize(Drawable d, int size) {
        try {
            int iw = d.getIntrinsicWidth(), ih = d.getIntrinsicHeight();
            int w = size, h = size;
            if (iw > 0 && ih > 0) {
                if (iw >= ih) h = Math.max(1, Math.round(size * ih / (float) iw));
                else w = Math.max(1, Math.round(size * iw / (float) ih));
            }
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Rect old = new Rect(d.getBounds());
            try {
                d.setBounds(0, 0, w, h);
                d.draw(new Canvas(bmp));
            } finally {
                d.setBounds(old);
            }
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Separates a glyph from its plate.
     *
     * @param preferWhole treat the whole image as the glyph first (adaptive foregrounds)
     * @param depth       0 for the first pass; 1 when peeling an inner plate
     */
    private static Glyph analyze(Bitmap src, String method, boolean preferWhole, int depth) {
        Bitmap trimmed = trimTransparent(src);
        int w = trimmed.getWidth(), h = trimmed.getHeight();
        if (w < 12 || h < 12) return new Glyph(method).fail("too small");
        int n = w * h;
        int[] px = new int[n];
        trimmed.getPixels(px, 0, w, 0, 0, w, h);

        Glyph whole = null;
        if (preferWhole) {
            whole = finalizeGlyph(px.clone(), w, h, null, method + "/whole", n);
            if (whole.ok) return whole;
        }

        // A plate is a solid shape (disc, squircle, square) filling most of its bounding box.
        boolean[] solid = new boolean[n];
        int solidCount = 0;
        for (int i = 0; i < n; i++) {
            if ((px[i] >>> 24) >= SOLID_ALPHA) { solid[i] = true; solidCount++; }
        }
        boolean[] band = null;
        float[] model = null;
        if (solidCount >= n * 0.62f) {
            // Sample the plate along a ring just inside its real edge (works for circles, unlike the bitmap border).
            int k = Math.max(2, Math.round(Math.min(w, h) * 0.045f));
            boolean[] core = erode(solid, w, h, k);
            band = new boolean[n];
            for (int i = 0; i < n; i++) band[i] = solid[i] && !core[i];
            model = fitContainer(px, band, w, h);
        }

        Glyph split = null;
        if (model != null) {
            int[] seg = segment(px, w, h, model);
            split = finalizeGlyph(seg, w, h, band, method + "/plate", n);
            boolean plateLike = split.bitmap != null && split.fill + split.holes > 0.72f;
            if (plateLike && depth == 0) {
                // The separated shape is itself a plate (e.g. a coloured disc on a white tile): peel once more.
                Glyph inner = analyze(split.bitmap, method + "/inner", false, 1);
                if (inner.ok) return inner;
            }
            if (split.ok) return split;
        }
        if (!preferWhole) {
            whole = finalizeGlyph(px, w, h, null, method + "/whole", n);
            if (whole.ok) return whole;
        }
        if (split != null && split.bitmap != null) return split;
        return whole != null ? whole : new Glyph(method).fail("no glyph");
    }

    /**
     * Fits the plate colour as a linear gradient (c = a + b*x + c*y per channel) from ring samples,
     * so gradient plates are removed as cleanly as flat ones. Returns null when there is no uniform plate.
     * Layout: {aR,bR,cR, aG,bG,cG, aB,bB,cB, rms}.
     */
    private static float[] fitContainer(int[] px, boolean[] band, int w, int h) {
        int n = w * h;
        int[] count = new int[4096];
        long[] sr = new long[4096], sg = new long[4096], sb = new long[4096];
        int bandCount = 0;
        for (int i = 0; i < n; i++) {
            if (!band[i]) continue;
            int c = px[i];
            int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
            int bucket = ((r >> 4) << 8) | ((g >> 4) << 4) | (b >> 4);
            count[bucket]++; sr[bucket] += r; sg[bucket] += g; sb[bucket] += b;
            bandCount++;
        }
        if (bandCount < 40) return null;
        int best = 0;
        for (int i = 1; i < 4096; i++) if (count[i] > count[best]) best = i;
        float cr = sr[best] / (float) count[best], cg = sg[best] / (float) count[best], cb = sb[best] / (float) count[best];

        // Pass 1: samples close to the dominant ring colour.
        float[] model = fitGradient(px, band, w, h, null, cr, cg, cb, 40f, bandCount, 0.25f);
        if (model == null) return null;
        // Pass 2: re-select against the fitted gradient (captures the full sweep of gradient plates).
        model = fitGradient(px, band, w, h, model, 0, 0, 0, 36f, bandCount, 0.60f);
        if (model == null || model[9] > 30f) return null;
        return model;
    }

    private static float[] fitGradient(int[] px, boolean[] band, int w, int h, float[] prev,
                                       float cr, float cg, float cb, float tol, int bandCount, float minFrac) {
        double s1 = 0, sx = 0, sy = 0, sxx = 0, sxy = 0, syy = 0;
        double[] sv = new double[3], sxv = new double[3], syv = new double[3];
        int selected = 0;
        float fx = 2f / Math.max(1, w - 1), fy = 2f / Math.max(1, h - 1);
        for (int y = 0; y < h; y++) {
            float ny = y * fy - 1f;
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (!band[i]) continue;
                float nx = x * fx - 1f;
                int c = px[i];
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                float er = cr, eg = cg, eb = cb;
                if (prev != null) {
                    er = prev[0] + prev[1] * nx + prev[2] * ny;
                    eg = prev[3] + prev[4] * nx + prev[5] * ny;
                    eb = prev[6] + prev[7] * nx + prev[8] * ny;
                }
                if (colorDist(r, g, b, er, eg, eb) > tol) continue;
                selected++;
                s1 += 1; sx += nx; sy += ny; sxx += nx * nx; sxy += nx * ny; syy += ny * ny;
                sv[0] += r; sv[1] += g; sv[2] += b;
                sxv[0] += nx * r; sxv[1] += nx * g; sxv[2] += nx * b;
                syv[0] += ny * r; syv[1] += ny * g; syv[2] += ny * b;
            }
        }
        if (selected < 30 || selected < bandCount * minFrac) return null;

        float[] m = new float[10];
        double det = s1 * (sxx * syy - sxy * sxy) - sx * (sx * syy - sxy * sy) + sy * (sx * sxy - sxx * sy);
        for (int ch = 0; ch < 3; ch++) {
            double a, bx, by;
            if (Math.abs(det) < 1e-6) {
                a = sv[ch] / s1; bx = 0; by = 0;
            } else {
                a = (sv[ch] * (sxx * syy - sxy * sxy) - sx * (sxv[ch] * syy - sxy * syv[ch]) + sy * (sxv[ch] * sxy - sxx * syv[ch])) / det;
                bx = (s1 * (sxv[ch] * syy - sxy * syv[ch]) - sv[ch] * (sx * syy - sxy * sy) + sy * (sx * syv[ch] - sxv[ch] * sy)) / det;
                by = (s1 * (sxx * syv[ch] - sxv[ch] * sxy) - sx * (sx * syv[ch] - sxv[ch] * sy) + sv[ch] * (sx * sxy - sxx * sy)) / det;
            }
            m[ch * 3] = (float) a; m[ch * 3 + 1] = (float) bx; m[ch * 3 + 2] = (float) by;
        }

        // Residual of the selected samples against the fit.
        double err = 0;
        int cnt = 0;
        for (int y = 0; y < h; y++) {
            float ny = y * fy - 1f;
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (!band[i]) continue;
                float nx = x * fx - 1f;
                int c = px[i];
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                float pr = m[0] + m[1] * nx + m[2] * ny, pg = m[3] + m[4] * nx + m[5] * ny, pb = m[6] + m[7] * nx + m[8] * ny;
                float d = colorDist(r, g, b, pr, pg, pb);
                if (d > tol) continue;
                err += d * d;
                cnt++;
            }
        }
        m[9] = cnt > 0 ? (float) Math.sqrt(err / cnt) : 99f;
        return m;
    }

    /** Removes the plate with a soft, gradient-aware threshold and decontaminates anti-aliased glyph edges. */
    private static int[] segment(int[] px, int w, int h, float[] m) {
        int n = w * h;
        int[] out = new int[n];
        float tol = Math.min(70f, Math.max(24f, m[9] * 2.5f));
        float soft = 28f;
        float fx = 2f / Math.max(1, w - 1), fy = 2f / Math.max(1, h - 1);
        for (int y = 0; y < h; y++) {
            float ny = y * fy - 1f;
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                int c = px[i];
                int a = c >>> 24;
                if (a <= 20) continue;
                float nx = x * fx - 1f;
                float pr = m[0] + m[1] * nx + m[2] * ny, pg = m[3] + m[4] * nx + m[5] * ny, pb = m[6] + m[7] * nx + m[8] * ny;
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                float t = smoothstep(tol, tol + soft, colorDist(r, g, b, pr, pg, pb));
                if (t <= 0f) continue;
                if (t < 1f && t >= 0.2f) {
                    // Pixel = t*glyph + (1-t)*plate  ->  recover the glyph colour (removes coloured fringes).
                    r = clamp255((r - (1f - t) * pr) / t);
                    g = clamp255((g - (1f - t) * pg) / t);
                    b = clamp255((b - (1f - t) * pb) / t);
                }
                int oa = Math.round(a * t);
                out[i] = (oa << 24) | (r << 16) | (g << 8) | b;
            }
        }
        return out;
    }

    /**
     * Cleans the separated pixels (specks, plate outlines, baked shadows), trims, measures and validates.
     */
    private static Glyph finalizeGlyph(int[] px, int w, int h, boolean[] band, String method, int sourceArea) {
        Glyph glyph = new Glyph(method);
        int n = w * h;

        // 1. Connected components of clearly visible pixels.
        int[] labels = new int[n];
        int[] stack = new int[n];
        ArrayList<int[]> comps = new ArrayList<>();
        comps.add(null); // label 0 = none
        int totalArea = 0;
        for (int i = 0; i < n; i++) {
            if (labels[i] != 0 || (px[i] >>> 24) <= 60) continue;
            int label = comps.size();
            int[] st = {0, 0, w, h, -1, -1, 0}; // area, alphaSum, minX, minY, maxX, maxY, touchesRing
            int sp = 0;
            stack[sp++] = i;
            labels[i] = label;
            while (sp > 0) {
                int p = stack[--sp];
                int x = p % w, y = p / w;
                st[0]++;
                st[1] += px[p] >>> 24;
                if (x < st[2]) st[2] = x;
                if (y < st[3]) st[3] = y;
                if (x > st[4]) st[4] = x;
                if (y > st[5]) st[5] = y;
                if (band != null && band[p]) st[6] = 1;
                if (x > 0) { int q = p - 1; if (labels[q] == 0 && (px[q] >>> 24) > 60) { labels[q] = label; stack[sp++] = q; } }
                if (x < w - 1) { int q = p + 1; if (labels[q] == 0 && (px[q] >>> 24) > 60) { labels[q] = label; stack[sp++] = q; } }
                if (y > 0) { int q = p - w; if (labels[q] == 0 && (px[q] >>> 24) > 60) { labels[q] = label; stack[sp++] = q; } }
                if (y < h - 1) { int q = p + w; if (labels[q] == 0 && (px[q] >>> 24) > 60) { labels[q] = label; stack[sp++] = q; } }
            }
            comps.add(st);
            totalArea += st[0];
        }
        if (totalArea == 0) return glyph.fail("nothing left after separation");

        int minArea = Math.max(6, Math.round(totalArea * 0.004f));
        boolean[] keep = new boolean[comps.size()];
        int keptArea = 0;
        for (int l = 1; l < comps.size(); l++) {
            int[] st = comps.get(l);
            boolean k = st[0] >= minArea;
            if (k && band != null && st[6] == 1) {
                int bw = st[4] - st[2] + 1, bh = st[5] - st[3] + 1;
                boolean ring = bw >= w * 0.85f && bh >= h * 0.85f && st[0] < bw * bh * 0.30f; // plate outline
                boolean faint = st[1] / (float) st[0] < 100f;                                  // baked shadow / glow
                if (ring || faint) k = false;
            }
            keep[l] = k;
            if (k) keptArea += st[0];
        }
        if (keptArea == 0) return glyph.fail("only specks or plate edges left");
        int significant = 0;
        for (int l = 1; l < comps.size(); l++) {
            if (keep[l] && comps.get(l)[0] >= keptArea * 0.015f) significant++;
        }
        for (int i = 0; i < n; i++) {
            int l = labels[i];
            if (l > 0) {
                if (!keep[l]) px[i] = 0;
            } else if (px[i] != 0) {
                // Faint pixels survive only as anti-aliasing next to a kept shape.
                int x = i % w, y = i / w;
                boolean near = (x > 0 && keep[labels[i - 1]]) || (x < w - 1 && keep[labels[i + 1]])
                        || (y > 0 && keep[labels[i - w]]) || (y < h - 1 && keep[labels[i + w]]);
                if (!near) px[i] = 0;
            }
        }
        glyph.parts = significant;

        // 2. Trim to the glyph.
        int left = w, top = h, right = -1, bottom = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((px[y * w + x] >>> 24) > 20) {
                    if (x < left) left = x;
                    if (x > right) right = x;
                    if (y < top) top = y;
                    if (y > bottom) bottom = y;
                }
            }
        }
        if (right < left) return glyph.fail("nothing left after cleanup");
        int gw = right - left + 1, gh = bottom - top + 1;
        int[] gp = new int[gw * gh];
        for (int y = 0; y < gh; y++) System.arraycopy(px, (top + y) * w + left, gp, y * gw, gw);
        glyph.bitmap = Bitmap.createBitmap(gp, gw, gh, Bitmap.Config.ARGB_8888);

        // 3. Measurements.
        long inkSum = 0;
        int strong = 0;
        int[] lumHist = new int[32];
        int[] toneHist = new int[4096];
        for (int c : gp) {
            int a = c >>> 24;
            inkSum += a;
            if (a >= SOLID_ALPHA) {
                strong++;
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                lumHist[lum(r, g, b) >> 3]++;
                toneHist[((r >> 4) << 8) | ((g >> 4) << 4) | (b >> 4)]++;
            }
        }
        glyph.inkFrac = inkSum / 255f / sourceArea;
        glyph.fill = inkSum / 255f / (gw * (float) gh);
        glyph.holes = enclosedHoleFraction(gp, gw, gh);
        if (strong < 20) return glyph.fail("glyph too faint");

        int domBin = 0;
        for (int b = 1; b < 32; b++) if (lumHist[b] > lumHist[domBin]) domBin = b;
        glyph.domLum = domBin * 8 + 4;
        int lo = Math.round(strong * 0.03f), hi = Math.round(strong * 0.97f);
        int acc = 0, p3 = -1, p97 = -1;
        for (int b = 0; b < 32; b++) {
            acc += lumHist[b];
            if (p3 < 0 && acc > lo) p3 = b * 8 + 4;
            if (p97 < 0 && acc > hi) p97 = b * 8 + 4;
        }
        if (p3 < 0) p3 = glyph.domLum;
        if (p97 < 0) p97 = glyph.domLum;
        glyph.lumSpread = Math.max(glyph.domLum - p3, p97 - glyph.domLum);

        int structured = 0;
        for (int c : gp) {
            if ((c >>> 24) < SOLID_ALPHA) continue;
            if (Math.abs(lum((c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF) - glyph.domLum) > 45) structured++;
        }
        glyph.structure = structured / (float) strong;

        int nz = 0;
        for (int v : toneHist) if (v > 0) nz++;
        int[] tones = new int[nz];
        nz = 0;
        for (int v : toneHist) if (v > 0) tones[nz++] = v;
        Arrays.sort(tones);
        int need = Math.round(strong * 0.85f), covered = 0, toneCount = 0;
        for (int j = tones.length - 1; j >= 0 && covered < need; j--) { covered += tones[j]; toneCount++; }
        glyph.tones = toneCount;

        boolean[] seams = computeSeams(gp, gw, gh, false);
        int seamCount = 0;
        for (boolean s : seams) if (s) seamCount++;
        glyph.seamDensity = seamCount / (float) strong;

        // 4. Validation: is this still a recognisable glyph?
        boolean plate = glyph.fill + glyph.holes > 0.72f;
        if (glyph.inkFrac < 0.012f) return glyph.fail("too little left after separation");
        if (glyph.seamDensity > 0.14f) return glyph.fail("detailed illustration");
        if (glyph.parts > 14) return glyph.fail("fragmented artwork");
        if (plate && glyph.structure < 0.06f && glyph.holes < 0.03f) return glyph.fail("featureless block");
        if (plate && band == null && glyph.tones > 6 && glyph.holes < 0.03f) return glyph.fail("full-frame artwork");
        if (glyph.tones > 48 && glyph.seamDensity > 0.07f) return glyph.fail("photographic colours");

        glyph.ok = true;
        // 5. Stroke-weight normalisation so hairline glyphs don't vanish next to bold ones.
        Bitmap normalized = normalizeStroke(gp, gw, gh);
        if (normalized != null) glyph.bitmap = normalized;
        return glyph;
    }

    private static Bitmap normalizeStroke(int[] gp, int w, int h) {
        int strong = 0, edge = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if ((gp[i] >>> 24) < SOLID_ALPHA) continue;
                strong++;
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1
                        || (gp[i - 1] >>> 24) <= 60 || (gp[i + 1] >>> 24) <= 60
                        || (gp[i - w] >>> 24) <= 60 || (gp[i + w] >>> 24) <= 60) edge++;
            }
        }
        if (edge == 0) return null;
        int maxDim = Math.max(w, h);
        float rel = (2f * strong / edge) / maxDim;
        int r = rel < 0.03f && maxDim >= 160 ? 2 : rel < 0.05f ? 1 : 0;
        if (r == 0) return null;

        int pw = w + 2 * r, ph = h + 2 * r;
        int[] padded = new int[pw * ph];
        for (int y = 0; y < h; y++) System.arraycopy(gp, y * w, padded, (y + r) * pw + r, w);
        int[] tmp = new int[pw * ph], out = new int[pw * ph];
        for (int y = 0; y < ph; y++) {
            for (int x = 0; x < pw; x++) {
                int best = padded[y * pw + x];
                for (int dx = -r; dx <= r; dx++) {
                    int xx = x + dx;
                    if (xx < 0 || xx >= pw) continue;
                    int c = padded[y * pw + xx];
                    if ((c >>> 24) > (best >>> 24)) best = c;
                }
                tmp[y * pw + x] = best;
            }
        }
        for (int y = 0; y < ph; y++) {
            for (int x = 0; x < pw; x++) {
                int best = tmp[y * pw + x];
                for (int dy = -r; dy <= r; dy++) {
                    int yy = y + dy;
                    if (yy < 0 || yy >= ph) continue;
                    int c = tmp[yy * pw + x];
                    if ((c >>> 24) > (best >>> 24)) best = c;
                }
                out[y * pw + x] = best;
            }
        }
        return Bitmap.createBitmap(out, pw, ph, Bitmap.Config.ARGB_8888);
    }

    /** Transparent area fully enclosed by the glyph (letter counters, cut-out triangles), relative to bbox. */
    private static float enclosedHoleFraction(int[] gp, int w, int h) {
        int n = w * h;
        boolean[] outside = new boolean[n];
        int[] stack = new int[n];
        int sp = 0;
        for (int x = 0; x < w; x++) {
            int a = x, b = (h - 1) * w + x;
            if ((gp[a] >>> 24) <= 60 && !outside[a]) { outside[a] = true; stack[sp++] = a; }
            if ((gp[b] >>> 24) <= 60 && !outside[b]) { outside[b] = true; stack[sp++] = b; }
        }
        for (int y = 0; y < h; y++) {
            int a = y * w, b = y * w + w - 1;
            if ((gp[a] >>> 24) <= 60 && !outside[a]) { outside[a] = true; stack[sp++] = a; }
            if ((gp[b] >>> 24) <= 60 && !outside[b]) { outside[b] = true; stack[sp++] = b; }
        }
        while (sp > 0) {
            int p = stack[--sp];
            int x = p % w, y = p / w;
            if (x > 0) { int q = p - 1; if (!outside[q] && (gp[q] >>> 24) <= 60) { outside[q] = true; stack[sp++] = q; } }
            if (x < w - 1) { int q = p + 1; if (!outside[q] && (gp[q] >>> 24) <= 60) { outside[q] = true; stack[sp++] = q; } }
            if (y > 0) { int q = p - w; if (!outside[q] && (gp[q] >>> 24) <= 60) { outside[q] = true; stack[sp++] = q; } }
            if (y < h - 1) { int q = p + w; if (!outside[q] && (gp[q] >>> 24) <= 60) { outside[q] = true; stack[sp++] = q; } }
        }
        int holes = 0;
        for (int i = 0; i < n; i++) if (!outside[i] && (gp[i] >>> 24) <= 60) holes++;
        return holes / (float) n;
    }

    /** Hard colour boundaries inside the glyph (e.g. between the facets of a multi-colour logo). */
    private static boolean[] computeSeams(int[] px, int w, int h, boolean wide) {
        boolean[] s = new boolean[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                int c = px[i];
                if ((c >>> 24) < SOLID_ALPHA) continue;
                if (x + 1 < w) {
                    int c2 = px[i + 1];
                    if ((c2 >>> 24) >= SOLID_ALPHA && colorDist(c, c2) > 60f) { s[i] = true; if (wide) s[i + 1] = true; }
                }
                if (y + 1 < h) {
                    int c2 = px[i + w];
                    if ((c2 >>> 24) >= SOLID_ALPHA && colorDist(c, c2) > 60f) { s[i] = true; if (wide) s[i + w] = true; }
                }
            }
        }
        return s;
    }

    private static boolean[] erode(boolean[] m, int w, int h, int k) {
        int n = w * h;
        boolean[] hz = new boolean[n];
        int[] run = new int[Math.max(w, h)];
        for (int y = 0; y < h; y++) {
            int r = 0;
            for (int x = 0; x < w; x++) { r = m[y * w + x] ? r + 1 : 0; run[x] = r; }
            r = 0;
            for (int x = w - 1; x >= 0; x--) {
                int i = y * w + x;
                r = m[i] ? r + 1 : 0;
                hz[i] = run[x] > k && r > k;
            }
        }
        boolean[] out = new boolean[n];
        for (int x = 0; x < w; x++) {
            int r = 0;
            for (int y = 0; y < h; y++) { r = hz[y * w + x] ? r + 1 : 0; run[y] = r; }
            r = 0;
            for (int y = h - 1; y >= 0; y--) {
                int i = y * w + x;
                r = hz[i] ? r + 1 : 0;
                out[i] = run[y] > k && r > k;
            }
        }
        return out;
    }

    private static Bitmap trimTransparent(Bitmap bitmap) {
        if (bitmap == null) return null;
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        int left = w, top = h, right = -1, bottom = -1;
        int[] pixels = new int[w * h];
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((pixels[y * w + x] >>> 24) > 20) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y);
                }
            }
        }
        if (right >= left && bottom >= top) {
            return Bitmap.createBitmap(bitmap, left, top, right - left + 1, bottom - top + 1);
        }
        return bitmap;
    }

    // ---------------------------------------------------------------------------------------------
    // Curated glyphs (used only when automatic extraction is rejected)
    // ---------------------------------------------------------------------------------------------

    private static String curatedKind(String pkg) {
        if (pkg == null) return null;
        if (pkg.equals("com.google.android.apps.youtube.music") || pkg.startsWith("com.google.android.youtube.tvmusic")) return "ytmusic";
        if (pkg.startsWith("com.google.android.youtube")) return "youtube";
        if (pkg.equals("com.android.vending")) return "play";
        if (pkg.equals("com.android.settings") || pkg.endsWith(".tv.settings")) return "settings";
        if (pkg.startsWith("com.netflix.")) return "netflix";
        if (pkg.startsWith("com.spotify.")) return "spotify";
        if (pkg.startsWith("com.plexapp.")) return "plex";
        if (pkg.contains("filemanager") || pkg.contains("filecommander") || pkg.equals("com.google.android.apps.nbu.files")
                || pkg.equals("com.android.documentsui")) return "folder";
        return null;
    }

    private static Bitmap renderCurated(String pkg, int size) {
        String kind = curatedKind(pkg);
        if (kind == null) return null;
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float s = size;
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(0xFFFFFFFF);
        Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
        clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        Paint clearStroke = new Paint(clear);
        clearStroke.setStyle(Paint.Style.STROKE);
        clearStroke.setStrokeCap(Paint.Cap.ROUND);

        switch (kind) {
            case "youtube": {
                c.drawRoundRect(new RectF(s * 0.06f, s * 0.19f, s * 0.94f, s * 0.81f), s * 0.17f, s * 0.17f, fill);
                Path t = new Path();
                t.moveTo(s * 0.41f, s * 0.35f); t.lineTo(s * 0.66f, s * 0.50f); t.lineTo(s * 0.41f, s * 0.65f); t.close();
                c.drawPath(t, clear);
                break;
            }
            case "ytmusic": {
                c.drawCircle(s / 2f, s / 2f, s * 0.44f, fill);
                c.drawCircle(s / 2f, s / 2f, s * 0.36f, clear);
                Path t = new Path();
                t.moveTo(s * 0.42f, s * 0.33f); t.lineTo(s * 0.68f, s * 0.50f); t.lineTo(s * 0.42f, s * 0.67f); t.close();
                c.drawPath(t, fill);
                break;
            }
            case "play": {
                Paint p = new Paint(fill);
                p.setPathEffect(new CornerPathEffect(s * 0.07f));
                Path t = new Path();
                t.moveTo(s * 0.22f, s * 0.10f); t.lineTo(s * 0.86f, s * 0.50f); t.lineTo(s * 0.22f, s * 0.90f); t.close();
                c.drawPath(t, p);
                clearStroke.setStrokeWidth(s * 0.035f);
                c.drawLine(s * 0.22f, s * 0.10f, s * 0.62f, s * 0.65f, clearStroke);
                c.drawLine(s * 0.22f, s * 0.90f, s * 0.62f, s * 0.35f, clearStroke);
                break;
            }
            case "settings": {
                float cx = s / 2f, cy = s / 2f;
                c.drawCircle(cx, cy, s * 0.31f, fill);
                for (int i = 0; i < 8; i++) {
                    c.save();
                    c.rotate(i * 45f, cx, cy);
                    c.drawRoundRect(new RectF(cx - s * 0.075f, cy - s * 0.45f, cx + s * 0.075f, cy - s * 0.24f), s * 0.03f, s * 0.03f, fill);
                    c.restore();
                }
                c.drawCircle(cx, cy, s * 0.13f, clear);
                break;
            }
            case "netflix": {
                c.drawRect(s * 0.24f, s * 0.10f, s * 0.40f, s * 0.90f, fill);
                c.drawRect(s * 0.60f, s * 0.10f, s * 0.76f, s * 0.90f, fill);
                Path d = new Path();
                d.moveTo(s * 0.24f, s * 0.10f); d.lineTo(s * 0.40f, s * 0.10f); d.lineTo(s * 0.76f, s * 0.90f); d.lineTo(s * 0.60f, s * 0.90f); d.close();
                c.drawPath(d, fill);
                break;
            }
            case "spotify": {
                c.drawCircle(s / 2f, s / 2f, s * 0.46f, fill);
                float[][] arcs = {
                        {0.22f, 0.38f, 0.50f, 0.24f, 0.78f, 0.44f, 0.075f},
                        {0.26f, 0.53f, 0.50f, 0.42f, 0.73f, 0.58f, 0.062f},
                        {0.29f, 0.67f, 0.50f, 0.58f, 0.68f, 0.71f, 0.050f}};
                for (float[] a : arcs) {
                    Path p = new Path();
                    p.moveTo(s * a[0], s * a[1]);
                    p.quadTo(s * a[2], s * a[3], s * a[4], s * a[5]);
                    clearStroke.setStrokeWidth(s * a[6]);
                    c.drawPath(p, clearStroke);
                }
                break;
            }
            case "plex": {
                Path p = new Path();
                p.moveTo(s * 0.30f, s * 0.15f); p.lineTo(s * 0.52f, s * 0.15f); p.lineTo(s * 0.76f, s * 0.50f);
                p.lineTo(s * 0.52f, s * 0.85f); p.lineTo(s * 0.30f, s * 0.85f); p.lineTo(s * 0.54f, s * 0.50f); p.close();
                c.drawPath(p, fill);
                break;
            }
            case "folder": {
                c.drawRoundRect(new RectF(s * 0.08f, s * 0.18f, s * 0.46f, s * 0.36f), s * 0.05f, s * 0.05f, fill);
                c.drawRoundRect(new RectF(s * 0.08f, s * 0.28f, s * 0.92f, s * 0.82f), s * 0.07f, s * 0.07f, fill);
                clearStroke.setStrokeCap(Paint.Cap.BUTT);
                clearStroke.setStrokeWidth(s * 0.03f);
                c.drawLine(s * 0.08f, s * 0.39f, s * 0.92f, s * 0.39f, clearStroke);
                break;
            }
            default:
                return null;
        }
        return bmp;
    }

    private static Glyph curatedGlyph(Bitmap bmp, String extractionReason) {
        Bitmap t = trimTransparent(bmp);
        int w = t.getWidth(), h = t.getHeight();
        int[] px = new int[w * h];
        t.getPixels(px, 0, w, 0, 0, w, h);
        long ink = 0;
        for (int c : px) ink += c >>> 24;
        if (ink == 0) return null;
        Glyph g = new Glyph("curated (extraction: " + extractionReason + ")");
        g.bitmap = t;
        g.fill = ink / 255f / (w * (float) h);
        g.inkFrac = g.fill;
        g.domLum = 255;
        g.lumSpread = 0;
        g.tones = 1;
        g.parts = 1;
        g.ok = true;
        return g;
    }

    // ---------------------------------------------------------------------------------------------
    // Styling
    // ---------------------------------------------------------------------------------------------

    private static Bitmap transformGlyphArtwork(Glyph glyph, Config config) {
        Bitmap src = glyph.bitmap;
        int w = src.getWidth(), h = src.getHeight();
        int[] pixels = new int[w * h];
        src.getPixels(pixels, 0, w, 0, 0, w, h);

        int targetColor;
        if ("black".equals(config.color)) {
            targetColor = 0xFF141720;
        } else if ("accent".equals(config.color)) {
            targetColor = config.accentColor;
        } else {
            targetColor = 0xFFFFFFFF; // Pure White (default)
        }

        int tr = (targetColor >> 16) & 0xFF;
        int tg = (targetColor >> 8) & 0xFF;
        int tb = targetColor & 0xFF;

        String style = config.style;
        int[] result = new int[w * h];

        // Tone-relative mapping: the glyph's dominant tone keeps full weight; secondary tones become
        // lighter "detail" so the logo's inner shapes stay readable without fading the whole glyph.
        float dom = glyph.domLum;
        float spread = Math.max(40f, glyph.lumSpread);
        boolean[] seams = "monochrome".equals(style) ? null : computeSeams(pixels, w, h, Math.max(w, h) >= 150);
        boolean invertMono = glyph.domLum < 80; // dark logos would disappear on dark plates

        for (int i = 0; i < pixels.length; i++) {
            int c = pixels[i];
            int a = (c >>> 24);
            if (a < 20) {
                result[i] = 0;
                continue;
            }

            int r = (c >> 16) & 0xFF;
            int g = (c >> 8) & 0xFF;
            int b = c & 0xFF;
            int lum = lum(r, g, b);
            float detail = Math.min(1f, Math.abs(lum - dom) / spread);
            boolean seam = seams != null && seams[i];

            if (("original".equals(config.color) || "brand".equals(style) || "original".equals(style)) && !"monochrome".equals(style)) {
                result[i]=c;
            } else if ("monochrome".equals(style)) {
                // High-contrast perceptual monochrome
                int base = invertMono ? 255 - lum : lum;
                int boosted = clamp255((base - 128f) * 1.35f + 128f);
                if ("accent".equals(config.color)) {
                    result[i] = (a << 24) | (Math.round(boosted * tr / 255f) << 16) | (Math.round(boosted * tg / 255f) << 8) | Math.round(boosted * tb / 255f);
                } else if ("black".equals(config.color)) {
                    int dark = Math.round(boosted * 0.35f + 25f);
                    result[i] = (a << 24) | (dark << 16) | (dark << 8) | dark;
                } else {
                    result[i] = (a << 24) | (boosted << 16) | (boosted << 8) | boosted;
                }
            } else if ("paper".equals(style)) {
                // Tactile papercraft: chalky matte paper; secondary tones read as folds
                float tone = 250f - 30f * detail;
                int outA = Math.round(a * (1f - 0.40f * detail) * (seam ? 0.2f : 1f));
                result[i] = (outA << 24) | (clamp255(tr*tone/255f) << 16) | (clamp255(tg*(tone-2f)/255f) << 8) | clamp255(tb*(tone-7f)/255f);
            } else if ("glass".equals(style)) {
                // Frosted glass glyph
                int outA = Math.round(a * (0.92f - 0.50f * detail) * (seam ? 0.2f : 1f));
                result[i] = (outA << 24) | (tr << 16) | (tg << 8) | tb;
            } else if ("dark".equals(style)) {
                // Stealth dark: luminous silver glyph; detail slightly dimmer
                float k = 1f - 0.32f * detail;
                int outA = Math.round(a * (seam ? 0.2f : 1f));
                result[i] = (outA << 24) | (clamp255(tr * k) << 16) | (clamp255(tg * k) << 8) | clamp255(tb * k);
            } else if ("flat".equals(style)) {
                // Bold solid flat vector; strongly different tones become cut-outs
                int outA = Math.round((detail > 0.5f ? a * 0.25f : a) * (seam ? 0.15f : 1f));
                result[i] = (outA << 24) | (tr << 16) | (tg << 8) | tb;
            } else if ("outlined".equals(style)) {
                // Wireframe outline with translucent interior; seams become inner outlines
                int outA = seam ? 0 : Math.round(a * 0.65f);
                result[i] = (outA << 24) | (tr << 16) | (tg << 8) | tb;
            } else {
                // "minimalist" (Default styled)
                int outA = Math.round(a * (1f - 0.68f * detail) * (seam ? 0.15f : 1f));
                result[i] = (outA << 24) | (tr << 16) | (tg << 8) | tb;
            }
        }

        Bitmap transformed = Bitmap.createBitmap(result, w, h, Bitmap.Config.ARGB_8888);

        // For outlined style, apply outline edge filter
        if ("outlined".equals(style)) {
            return applyOutlineFilter(transformed, targetColor,"original".equals(config.color));
        }
        // For paper style, apply directional embossing
        if ("paper".equals(style)) {
            return applyPaperEmboss(transformed);
        }

        return transformed;
    }

    private static Bitmap applyOutlineFilter(Bitmap src, int strokeColor,boolean preserveColor) {
        int w = src.getWidth(), h = src.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);

        // Faint 15% fill
        Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        fillPaint.setAlpha(38);
        canvas.drawBitmap(src, 0, 0, fillPaint);

        // Edge detection stroke
        int[] pixels = new int[w * h];
        src.getPixels(pixels, 0, w, 0, 0, w, h);
        int[] edgePixels = new int[w * h];

        int radius = Math.max(1, w / 80);
        for (int y = radius; y < h - radius; y++) {
            for (int x = radius; x < w - radius; x++) {
                int aCenter = (pixels[y * w + x] >>> 24);
                if (aCenter > 30) {
                    boolean isEdge = false;
                    for (int dy = -radius; dy <= radius; dy++) {
                        for (int dx = -radius; dx <= radius; dx++) {
                            if ((pixels[(y + dy) * w + (x + dx)] >>> 24) < 20) {
                                isEdge = true;
                                break;
                            }
                        }
                        if (isEdge) break;
                    }
                    if (isEdge) {
                        edgePixels[y * w + x] = preserveColor?(0xFF000000|(pixels[y*w+x]&0xFFFFFF)):strokeColor;
                    }
                }
            }
        }
        Bitmap edgeBmp = Bitmap.createBitmap(edgePixels, w, h, Bitmap.Config.ARGB_8888);
        canvas.drawBitmap(edgeBmp, 0, 0, null);
        return out;
    }

    private static Bitmap applyPaperEmboss(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);

        // Ambient contact shadow (offset +1.5px, +1.5px)
        Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        shadow.setColorFilter(new PorterDuffColorFilter(0x40101520, PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(src, 1.5f, 1.5f, shadow);

        // Bevel highlight (offset -1.2px, -1.2px)
        Paint highlight = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        highlight.setColorFilter(new PorterDuffColorFilter(0x50FFFFFF, PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(src, -1.2f, -1.2f, highlight);

        // Main paper glyph
        canvas.drawBitmap(src, 0, 0, null);
        return out;
    }

    // ---------------------------------------------------------------------------------------------
    // Small helpers
    // ---------------------------------------------------------------------------------------------

    private static int lum(int r, int g, int b) {
        return Math.round(0.299f * r + 0.587f * g + 0.114f * b);
    }

    /** Perceptually weighted RGB distance on a 0..255 scale. */
    private static float colorDist(int r, int g, int b, float r2, float g2, float b2) {
        float dr = r - r2, dg = g - g2, db = b - b2;
        return (float) Math.sqrt((2f * dr * dr + 4f * dg * dg + 3f * db * db) / 9f);
    }

    private static float colorDist(int c1, int c2) {
        return colorDist((c1 >> 16) & 0xFF, (c1 >> 8) & 0xFF, c1 & 0xFF, (c2 >> 16) & 0xFF, (c2 >> 8) & 0xFF, c2 & 0xFF);
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Math.max(0f, Math.min(1f, (x - e0) / (e1 - e0)));
        return t * t * (3f - 2f * t);
    }

    private static int clamp255(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }
}

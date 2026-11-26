package com.lumahome.launcher;

import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;

/**
 * Shared GPU color-grading matrix engine used across Home background treatments,
 * dock refraction buffers, in-app screensaver, and the system DreamService screensaver.
 */
final class TreatmentColorFilters {
    private TreatmentColorFilters() {}

    static ColorMatrixColorFilter build(String style, int intensity, int accentColor) {
        if (intensity <= 0 || style == null || style.isEmpty() || "none".equals(style)) return null;
        float f = Math.max(0f, Math.min(1f, intensity / 100f));

        if ("noir".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f - f);
            float c = 1f + 0.18f * f;
            float t = (-0.5f * c + 0.5f) * 255f - 10f * f;
            cm.postConcat(new ColorMatrix(new float[]{
                    c, 0, 0, 0, t,
                    0, c, 0, 0, t,
                    0, 0, c, 0, t,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("editorial".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f - 0.58f * f);
            float c = 1f - 0.12f * f;
            float lift = 9f * f;
            float lum = 1f - 0.07f * f;
            cm.postConcat(new ColorMatrix(new float[]{
                    c * lum, 0, 0, 0, lift,
                    0, c * lum, 0, 0, lift,
                    0, 0, c * lum, 0, lift,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("midnight".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f - 0.42f * f);
            cm.postConcat(new ColorMatrix(new float[]{
                    1f - 0.36f * f, 0, 0, 0, -8f * f,
                    0, 1f - 0.21f * f, 0, 0, -4f * f,
                    0, 0, 1f - 0.02f * f, 0, 8f * f,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("amber".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f - 0.14f * f);
            cm.postConcat(new ColorMatrix(new float[]{
                    1f + 0.12f * f, 0, 0, 0, 8f * f,
                    0, 1f - 0.02f * f, 0, 0, 3f * f,
                    0, 0, 1f - 0.32f * f, 0, -8f * f,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("emerald".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f - 0.32f * f);
            cm.postConcat(new ColorMatrix(new float[]{
                    1f - 0.28f * f, 0, 0, 0, -6f * f,
                    0, 1f - 0.04f * f, 0, 0, 4f * f,
                    0, 0, 1f - 0.09f * f, 0, 2f * f,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("duotone".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f - 0.92f * f);
            int acc = accentColor != 0 ? accentColor : 0xFF4FC3F7;
            float ar = ((acc >> 16) & 0xFF) / 255f;
            float ag = ((acc >> 8) & 0xFF) / 255f;
            float ab = (acc & 0xFF) / 255f;
            float maxC = Math.max(0.25f, Math.max(ar, Math.max(ag, ab)));
            float nr = 0.60f + 0.45f * (ar / maxC);
            float ng = 0.60f + 0.45f * (ag / maxC);
            float nb = 0.60f + 0.45f * (ab / maxC);
            float mr = 1f + (nr - 1f) * f;
            float mg = 1f + (ng - 1f) * f;
            float mb = 1f + (nb - 1f) * f;
            float shift = -8f * f;
            cm.postConcat(new ColorMatrix(new float[]{
                    mr, 0, 0, 0, shift,
                    0, mg, 0, 0, shift,
                    0, 0, mb, 0, shift,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("teal_orange".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f + 0.12f * f);
            cm.postConcat(new ColorMatrix(new float[]{
                    1f + 0.14f * f, 0.04f * f, -0.08f * f, 0, 4f * f,
                    -0.04f * f, 1f + 0.02f * f, 0.04f * f, 0, 1f * f,
                    -0.12f * f, 0.08f * f, 1f + 0.06f * f, 0, 10f * f,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("kodachrome".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f + 0.26f * f);
            float c = 1f + 0.14f * f;
            float off = (-0.5f * c + 0.5f) * 255f;
            cm.postConcat(new ColorMatrix(new float[]{
                    c * (1f + 0.09f * f), 0, 0, 0, off + 6f * f,
                    0, c * (1f + 0.01f * f), 0, 0, off + 1f * f,
                    0, 0, c * (1f - 0.14f * f), 0, off - 6f * f,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("polaroid".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f - 0.28f * f);
            float c = 1f - 0.16f * f;
            cm.postConcat(new ColorMatrix(new float[]{
                    c * (1f + 0.06f * f), 0, 0, 0, 22f * f,
                    0, c * (1f + 0.03f * f), 0, 0, 19f * f,
                    0, 0, c * (1f - 0.08f * f), 0, 14f * f,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("sepia".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f - f);
            cm.postConcat(new ColorMatrix(new float[]{
                    1f + 0.12f * f, 0, 0, 0, 10f * f,
                    0, 1f - 0.04f * f, 0, 0, 2f * f,
                    0, 0, 1f - 0.34f * f, 0, -10f * f,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("cyber_neon".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f + 0.36f * f);
            float c = 1f + 0.20f * f;
            float off = (-0.5f * c + 0.5f) * 255f - 10f * f;
            cm.postConcat(new ColorMatrix(new float[]{
                    c * (1f + 0.08f * f), -0.06f * f, 0.10f * f, 0, off + 4f * f,
                    -0.05f * f, c * (1f - 0.12f * f), 0.08f * f, 0, off - 4f * f,
                    0.08f * f, 0.06f * f, c * (1f + 0.16f * f), 0, off + 12f * f,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("bleach_bypass".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f - 0.68f * f);
            float c = 1f + 0.32f * f;
            float off = (-0.5f * c + 0.5f) * 255f - 8f * f;
            cm.postConcat(new ColorMatrix(new float[]{
                    c, 0, 0, 0, off,
                    0, c, 0, 0, off,
                    0, 0, c * (1f + 0.04f * f), 0, off + 2f * f,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("velvia".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f + 0.52f * f);
            float c = 1f + 0.14f * f;
            float off = (-0.5f * c + 0.5f) * 255f - 4f * f;
            cm.postConcat(new ColorMatrix(new float[]{
                    c, 0, 0, 0, off,
                    0, c * (1f + 0.04f * f), 0, 0, off,
                    0, 0, c * (1f + 0.06f * f), 0, off,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("vintage_fade".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f - 0.36f * f);
            float c = 1f - 0.20f * f;
            cm.postConcat(new ColorMatrix(new float[]{
                    c * (1f + 0.10f * f), 0.04f * f, 0, 0, 26f * f,
                    0, c * (1f + 0.02f * f), 0, 0, 18f * f,
                    0, 0, c * (1f - 0.16f * f), 0, 10f * f,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("negative".equals(style)) {
            float negScale = -(0.66f + 0.24f * f);
            float ceil = 190f + 42f * f;
            ColorMatrix cm = new ColorMatrix(new float[]{
                    negScale, 0, 0, 0, ceil,
                    0, negScale, 0, 0, ceil,
                    0, 0, negScale, 0, ceil,
                    0, 0, 0, 1, 0
            });
            ColorMatrix sat = new ColorMatrix();
            sat.setSaturation(0.88f + 0.26f * f);
            cm.postConcat(sat);
            return new ColorMatrixColorFilter(cm);
        }
        if ("mono_negative".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(0f);
            float negScale = -(0.64f + 0.28f * f);
            float ceil = 186f + 44f * f;
            cm.postConcat(new ColorMatrix(new float[]{
                    negScale, 0, 0, 0, ceil - 4f,
                    0, negScale, 0, 0, ceil - 1f,
                    0, 0, negScale, 0, ceil + 6f,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("cyanotype".equals(style)) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1f - f);
            cm.postConcat(new ColorMatrix(new float[]{
                    1f - 0.76f * f, 0, 0, 0, -10f * f,
                    0, 1f - 0.36f * f, 0, 0, 2f * f,
                    0, 0, 1f + 0.12f * f, 0, 26f * f,
                    0, 0, 0, 1, 0
            }));
            return new ColorMatrixColorFilter(cm);
        }
        if ("infrared".equals(style)) {
            float k = 1f - f;
            ColorMatrix cm = new ColorMatrix(new float[]{
                    k + 0.15f * f, 0.95f * f, -0.12f * f, 0, 8f * f,
                    0.18f * f, k + 0.08f * f, 0.65f * f, 0, -8f * f,
                    0.55f * f, -0.18f * f, k + 0.62f * f, 0, 6f * f,
                    0, 0, 0, 1, 0
            });
            ColorMatrix sat = new ColorMatrix();
            sat.setSaturation(1f + 0.20f * f);
            cm.postConcat(sat);
            return new ColorMatrixColorFilter(cm);
        }
        return null;
    }

    static String screensaverGradeLabel(String grade) {
        if (grade == null || grade.isEmpty() || "none".equals(grade)) return "Natural (None)";
        if ("match".equals(grade)) return "Match Home treatment";
        switch (grade) {
            case "noir": return "Monochrome Noir";
            case "editorial": return "Muted Editorial";
            case "midnight": return "Midnight Indigo";
            case "amber": return "Warm Amber";
            case "emerald": return "Forest Emerald";
            case "teal_orange": return "Hollywood Blockbuster";
            case "kodachrome": return "Vintage Slide";
            case "polaroid": return "Instant Matte";
            case "sepia": return "Archival Sepia";
            case "cyber_neon": return "Neo-Tokyo Neon";
            case "bleach_bypass": return "Bleach Bypass";
            case "velvia": return "Chroma Vivid";
            case "vintage_fade": return "Sun-Faded 70s";
            case "negative": return "Color Negative";
            case "mono_negative": return "Silver Negative";
            case "cyanotype": return "Prussian Cyanotype";
            case "infrared": return "Aerochrome Infrared";
            case "duotone": return "Obsidian Duotone";
            default: return "Match Home treatment";
        }
    }
}

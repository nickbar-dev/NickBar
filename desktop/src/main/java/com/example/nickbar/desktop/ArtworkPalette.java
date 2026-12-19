package com.example.nickbar.desktop;

import java.awt.Color;
import java.awt.image.BufferedImage;

/** Small, bounded histogram: artwork colours, not a synthetic average of unrelated hues. */
public record ArtworkPalette(int primary, int secondary, int background, int surface,
                             int foreground, int muted, int outline) {
    public static ArtworkPalette from(BufferedImage image) {
        final int bins = 24;
        double[] weight = new double[bins], saturation = new double[bins], x = new double[bins], y = new double[bins];
        float[] hsb = new float[3];
        int opaque = 0, chromatic = 0;
        int dx = Math.max(1, (image.getWidth() + 47) / 48);
        int dy = Math.max(1, (image.getHeight() + 47) / 48);
        for (int j = 0; j < image.getHeight(); j += dy) {
            for (int i = 0; i < image.getWidth(); i += dx) {
                int rgb = image.getRGB(i, j);
                if ((rgb >>> 24) < 128) continue;
                opaque++;
                Color.RGBtoHSB((rgb >>> 16) & 255, (rgb >>> 8) & 255, rgb & 255, hsb);
                if (hsb[1] < .20f || hsb[2] < .14f) continue;
                chromatic++;
                int b = Math.min(bins - 1, (int)(hsb[0] * bins));
                double w = (.25 + hsb[1]) * (.35 + hsb[2]);
                weight[b] += w;
                saturation[b] += w * hsb[1];
                x[b] += w * Math.cos(hsb[0] * Math.PI * 2);
                y[b] += w * Math.sin(hsb[0] * Math.PI * 2);
            }
        }
        if (opaque == 0) return null;
        if (chromatic < opaque * .06) {
            return new ArtworkPalette(0xffe0e0e0, 0xffbcbcbc, 0xff141414, 0xff252525,
                    0xfff3f3f3, 0xffc2c2c2, 0xff858585);
        }
        int best = 0;
        for (int i = 1; i < bins; i++) if (score(weight, i) > score(weight, best)) best = i;
        float hue = hue(x, y, best);
        float sat = (float)(score(saturation, best) / score(weight, best));
        int second = -1;
        for (int i = 0; i < bins; i++) {
            int distance = Math.abs(i - best);
            if (Math.min(distance, bins - distance) < 4) continue;
            if (second < 0 || score(weight, i) > score(weight, second)) second = i;
        }
        float secondaryHue = second >= 0 && score(weight, second) >= score(weight, best) * .30
                ? hue(x, y, second) : hue;
        return new ArtworkPalette(
                accessibleAccent(hue, Math.min(.83f, Math.max(.38f, sat))),
                accessibleAccent(secondaryHue, .47f),
                rgb(hue, .46f, .12f), rgb(hue, .39f, .21f),
                rgb(hue, .10f, .97f), rgb(hue, .18f, .82f), rgb(hue, .22f, .62f));
    }
    private static double score(double[] values, int i) {
        return values[i] + values[(i + values.length - 1) % values.length]
                + values[(i + 1) % values.length];
    }
    private static float hue(double[] x, double[] y, int i) {
        double angle = Math.atan2(score(y, i), score(x, i)) / (Math.PI * 2);
        return (float)((angle + 1) % 1);
    }
    private static int rgb(float h, float s, float v) { return Color.HSBtoRGB(h, s, v); }
    private static int accessibleAccent(float hue, float sat) {
        // Blue/red can have low luminance despite a high HSV value.
        // Mix in white only as much as is needed for the dark artwork surfaces.
        int c = rgb(hue, sat, 1f);
        while (luminance(c) < .37 && sat > .05f) {
            sat -= .025f;
            c = rgb(hue, sat, 1f);
        }
        return c;
    }
    static double luminance(int c) {
        return .2126 * linear((c >>> 16) & 255) + .7152 * linear((c >>> 8) & 255) + .0722 * linear(c & 255);
    }
    private static double linear(int c) {
        double s = c / 255.0;
        return s <= .04045 ? s / 12.92 : Math.pow((s + .055) / 1.055, 2.4);
    }
}

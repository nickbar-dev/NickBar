package com.example.nickbar.desktop;

import java.util.ArrayList;
import java.util.Arrays;

/** Positions are in outgoing source milliseconds, before pixel conversion. */
public final class BeatTimeline {
    private BeatTimeline() {}
    public record Rates(float outgoing, float incoming) {}

    public static Rates syncRates(double bpmA, double bpmB, float currentOut) {
        if (!(bpmA > 0 && bpmB > 0 && Double.isFinite(bpmA) && Double.isFinite(bpmB))) return null;
        double ratio = bpmA / bpmB;
        double low = Math.max(.8, .8 / ratio);
        double high = Math.min(1.25, 1.25 / ratio);
        if (low > high + 1e-9) return null;
        double a = Math.min(high, Math.max(low, currentOut));
        return new Rates((float)a, (float)(a * ratio));
    }

    public static double[] beats(double bpm, long phase, long start, long length, double ratio, long loop) {
        if (!(bpm > 0 && Double.isFinite(bpm) && length > 0 && ratio > 0 && Double.isFinite(ratio))) return new double[0];
        double interval = 60000.0 / bpm;
        double span = length * ratio;
        ArrayList<Double> result = new ArrayList<>();
        if (loop > 0 && loop < span) {
            append(result, start, phase, interval, loop, 0, ratio, false);
            append(result, start, phase, interval, span - loop, loop, ratio, true);
        } else {
            append(result, start, phase, interval, span, 0, ratio, true);
        }
        return result.stream().mapToDouble(Double::doubleValue).toArray();
    }

    private static void append(ArrayList<Double> result, long start, long phase, double interval,
                               double span, double shift, double ratio, boolean includeEnd) {
        double first = phase + Math.ceil((start - (double)phase) / interval - 1e-9) * interval - start;
        for (int i = 0; i < 1024; i++) {
            double elapsed = first + i * interval;
            if (includeEnd ? elapsed > span + 1e-6 : elapsed >= span - 1e-6) break;
            if (elapsed >= -1e-6) result.add((Math.max(0, Math.min(span, elapsed)) + shift) / ratio);
        }
    }

    public static double nearest(double[] sorted, double time) {
        if (sorted.length == 0) return Double.NaN;
        int i = Arrays.binarySearch(sorted, time);
        if (i >= 0) return sorted[i];
        i = -i - 1;
        if (i == 0) return sorted[0];
        if (i == sorted.length) return sorted[i-1];
        return time - sorted[i-1] <= sorted[i] - time ? sorted[i-1] : sorted[i];
    }
}

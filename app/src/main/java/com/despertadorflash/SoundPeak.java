package com.despertadorflash;

import java.util.Arrays;

/** Locate the peak within a brief rise, so adjacent model windows cannot borrow it. */
final class SoundPeak {
    private SoundPeak() {}

    static int offsetMs(float[] pcm) {
        final int width = SoundAudioCapturePolicy.SAMPLE_RATE_HZ / 50;
        int count = pcm.length / width;
        if (count < 12) return -1;
        double[] energy = new double[count];
        int peakIndex = 0;
        for (int band = 0; band < count; band++) {
            double sum = 0;
            for (int i = band * width; i < (band + 1) * width; i++) {
                double sample = pcm[i];
                if (!Double.isFinite(sample)) return -1;
                sum += sample * sample;
            }
            energy[band] = sum / width;
            if (energy[band] > energy[peakIndex]) peakIndex = band;
        }
        double peak = energy[peakIndex];
        Arrays.sort(energy);
        if (peak < .000025 || peak < energy[count / 2] * 10 || energy[count - 10] >= peak * .15)
            return -1;
        int start = peakIndex * width;
        int at = start;
        for (int i = start + 1; i < start + width; i++)
            if (Math.abs(pcm[i]) > Math.abs(pcm[at])) at = i;
        return at * 1000 / SoundAudioCapturePolicy.SAMPLE_RATE_HZ;
    }

    static boolean inside(long startMs, long peakMs) {
        return startMs >= 0 && peakMs >= startMs && peakMs - startMs < 975;
    }
}

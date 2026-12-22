package com.despertadorflash;

/** One voluntary trial. Holds only counters and timing, never audio or profile names. */
final class SoundPractice {
    static final int ACTION_MS = 8000;
    // Let two overlapping 975 ms frames see an onset at the end of the exercise.
    static final int CAPTURE_MS = ACTION_MS + 1000;
    static final int DRAIN_MS = 1500;
    private long first = -1;
    private long lastEnd = -1;
    private int blocks, usable, clipped, frames;
    private double bestDb = -120;
    private boolean gap;

    enum Result { CANCELLED, ERROR, INCOMPLETE, MATCH, OTHER, CLIPPED, QUIET, PARTIAL, UNKNOWN }

    synchronized void block(long start, double db, boolean overloaded) {
        if (first < 0) first = start;
        if (start != first + blocks * (long) SoundAudioCapturePolicy.blockDurationMs()) gap = true;
        blocks++;
        bestDb = Math.max(db, bestDb);
        if (overloaded) clipped++;
        else if (db >= -48) usable++;
    }

    synchronized void frame(long start) {
        if (first < 0 || start < first) return;
        long end = start + 975;
        if (end <= lastEnd) return;
        if (start > (lastEnd < 0 ? first : lastEnd)) gap = true;
        lastEnd = end;
        frames++;
    }

    synchronized boolean covered() {
        return first >= 0 && lastEnd - first >= ACTION_MS + 480;
    }

    synchronized Result result(boolean cancelled, boolean failed, long lost,
                               boolean confirmed, boolean target, boolean partial) {
        if (cancelled) return Result.CANCELLED;
        if (failed) return Result.ERROR;
        if (gap || lost > 0 || frames == 0) return Result.INCOMPLETE;
        if (confirmed && target) return Result.MATCH;
        if (!covered()) return Result.INCOMPLETE;
        if (confirmed) return Result.OTHER;
        if (usable == 0 && clipped > 0) return Result.CLIPPED;
        if (usable == 0) return Result.QUIET;
        if (partial) return Result.PARTIAL;
        if (clipped > 0) return Result.CLIPPED;
        return Result.UNKNOWN;
    }

    synchronized String summary() {
        return "Ventanas analizadas " + frames + " · bloques útiles " + usable + "/" + blocks
            + " · saturados " + clipped + " · nivel máximo por bloque "
            + (blocks == 0 ? "sin lectura" : Math.round(bestDb) + " dBFS");
    }
}

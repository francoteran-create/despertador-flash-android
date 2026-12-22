package com.despertadorflash;

import java.util.Map;

/** Short, independent check of the normal live decision path. No notifications or history. */
final class SoundCheck {
    enum Target {
        BELL("Timbre", "POSIBLE TIMBRE DE PUERTA"),
        IMPACT("Golpes", "POSIBLES GOLPES O IMPACTOS", "POSIBLES GOLPES EN UNA PUERTA"),
        CLAP("Aplausos", "POSIBLES APLAUSOS"),
        BARK("Ladrido", "POSIBLE PERRO LADRANDO"),
        CRY("Llanto", "POSIBLE LLANTO"),
        PHONE("Teléfono", "POSIBLE TELÉFONO");

        final String title;
        private final String[] labels;
        Target(String title, String... labels) { this.title = title; this.labels = labels; }
        boolean includes(String label) {
            for (String expected : labels) if (expected.equals(label)) return true;
            return false;
        }
    }

    private final Target target;
    private final SoundEventGate gate = new SoundEventGate(true);
    private int bestScore;
    private boolean partial, matched;
    private String other;
    private int otherScore;
    private long lastFrame = -1;

    SoundCheck(Target target) { this.target = target; }

    boolean observe(Map<String, Float> raw, long at, boolean onset) {
        if (at <= lastFrame || matched) return matched;
        lastFrame = at;
        Map<String, Float> scores = SoundEvidence.liveScores(raw);
        // Evaluate the specific target first. When Dog and Bark both qualify in this
        // frame, the generic label must not claim the shared cooldown by map order.
        for (Map.Entry<String, Float> entry : scores.entrySet()) {
            String label = entry.getKey();
            if (!target.includes(label)) continue;
            int score = Math.round(entry.getValue() * 100);
            bestScore = Math.max(bestScore, score);
            if (score >= SoundEventGate.threshold(label, 1, true)) partial = true;
            if (gate.accept(label, score, 1, at, onset)) matched = true;
        }
        if (matched) return true;
        for (Map.Entry<String, Float> entry : scores.entrySet()) {
            String label = entry.getKey();
            if (target.includes(label)) continue;
            int score = Math.round(entry.getValue() * 100);
            if (gate.accept(label, score, 1, at, onset) && score > otherScore) {
                other = label;
                otherScore = score;
            }
        }
        return matched;
    }

    boolean matched() { return matched; }
    boolean partial() { return partial; }
    String other() { return other; }
    int bestScore() { return bestScore; }
}

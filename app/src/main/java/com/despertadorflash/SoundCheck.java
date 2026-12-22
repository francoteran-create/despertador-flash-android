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
    // The cooldown of a generic observation (Dog) must never consume a later
    // specific match (Bark) during a voluntary check. Live alerts still share it.
    private final SoundEventGate targetGate = new SoundEventGate(true);
    private final SoundEventGate otherGate = new SoundEventGate(true);
    private int bestScore;
    private boolean partial, matched;
    private String other;
    private int otherScore;
    private long lastFrame = -1;

    SoundCheck(Target target) { this.target = target; }

    boolean observe(Map<String, Float> raw, long at, boolean onset) {
        if (at <= lastFrame || matched) return matched;
        lastFrame = at;
        for (Map.Entry<String, Float> entry : SoundEvidence.liveScores(raw).entrySet()) {
            String label = entry.getKey();
            int score = Math.round(entry.getValue() * 100);
            if (target.includes(label)) {
                bestScore = Math.max(bestScore, score);
                if (score >= SoundEventGate.threshold(label, 1, true)) partial = true;
                if (targetGate.accept(label, score, 1, at, onset)) matched = true;
            } else if (otherGate.accept(label, score, 1, at, onset) && score > otherScore) {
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

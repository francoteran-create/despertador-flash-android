package com.despertadorflash;

import java.util.ArrayDeque;
import java.util.List;

/** Text for the live screen. The full journal is independent of this bounded view. */
final class LiveTranscript {
    private static final int MAX_LINES = 8;
    private final ArrayDeque<String> lines = new ArrayDeque<>();
    private String draft = "";
    private String last = "";
    private boolean provisional;

    static String firstUsable(List<String> hypotheses) {
        if (hypotheses != null) {
            for (String value : hypotheses) {
                if (value != null && !value.trim().isEmpty()) return value.trim();
            }
        }
        return "";
    }

    boolean revise(List<String> hypotheses) {
        String next = firstUsable(hypotheses);
        if (next.isEmpty() || next.equals(draft)) return false;
        // Hypotheses replace one another, even when the recognizer corrects to a shorter text.
        draft = next;
        return true;
    }

    String confirm(List<String> hypotheses) {
        String phrase = firstUsable(hypotheses);
        if (!phrase.isEmpty()) append(phrase, false);
        return phrase;
    }

    /** Return the journal entry once, without upgrading an unfinished phrase to a final. */
    String interrupt() {
        if (draft.isEmpty()) return "";
        String entry = "PARCIAL · " + draft;
        append(draft, true);
        return entry;
    }

    private void append(String text, boolean incomplete) {
        if (lines.size() == MAX_LINES) lines.removeFirst();
        lines.addLast((incomplete ? "PARCIAL · " : "") + text);
        last = text;
        provisional = incomplete;
        draft = "";
    }

    String latest() { return draft.isEmpty() ? last : draft; }
    boolean provisional() { return !draft.isEmpty() || provisional; }

    String display() {
        StringBuilder out = new StringBuilder();
        for (String line : lines) out.append(line).append('\n');
        if (!draft.isEmpty()) out.append(draft).append(" …");
        else if (out.length() > 0) out.setLength(out.length() - 1);
        return out.toString();
    }

    void clear() {
        lines.clear();
        draft = last = "";
        provisional = false;
    }
}

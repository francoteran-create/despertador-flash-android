package com.despertadorflash;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.Locale;

/** Compare only a short, prompted utterance. No audio or conversation journal access. */
final class SpanishSpeechCheck {
    static final String PROMPT = "Mañana a la tarde nos vemos en la plaza";

    private static String[] words(String value) {
        if (value == null) return new String[0];
        String text = Normalizer.normalize(value, Normalizer.Form.NFC)
            .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").trim();
        return text.isEmpty() ? new String[0] : text.split(" ");
    }

    static String report(String heard) {
        String[] expected = words(PROMPT);
        String[] actual = words(heard);
        if (actual.length == 0) return "No hubo una frase final. Acercate al teléfono y volvé a probar.";
        if (actual.length > 60) return "La respuesta es muy larga. Probá solo con la frase de arriba.";
        int n = expected.length, m = actual.length;
        int[][] edits = new int[n + 1][m + 1];
        for (int i = 0; i <= n; i++) edits[i][0] = i;
        for (int j = 0; j <= m; j++) edits[0][j] = j;
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                int substitution = expected[i-1].equals(actual[j-1]) ? 0 : 1;
                edits[i][j] = Math.min(edits[i-1][j-1] + substitution,
                    1 + Math.min(edits[i-1][j], edits[i][j-1]));
            }
        }
        if (edits[n][m] == 0) return "Coincidieron las " + n + " palabras de esta prueba.";
        ArrayDeque<String> changes = new ArrayDeque<>();
        int i = n, j = m;
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0 && expected[i-1].equals(actual[j-1])) {
                i--; j--;
            } else if (i > 0 && j > 0 && edits[i][j] == edits[i-1][j-1] + 1) {
                changes.addFirst("En lugar de «" + expected[--i] + "» apareció «" + actual[--j] + "».");
            } else if (i > 0 && edits[i][j] == edits[i-1][j] + 1) {
                changes.addFirst("Faltó «" + expected[--i] + "».");
            } else {
                changes.addFirst("Se agregó «" + actual[--j] + "».");
            }
        }
        StringBuilder result = new StringBuilder("Android transcribió «").append(heard.trim()).append("».\n");
        for (String change : changes) result.append('\n').append(change);
        return result.toString();
    }
}

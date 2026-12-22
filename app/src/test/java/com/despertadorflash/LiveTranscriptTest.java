package com.despertadorflash;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public final class LiveTranscriptTest {
    @Test public void partialsReplaceOnlyTheCurrentLine() {
        LiveTranscript text = new LiveTranscript();
        text.confirm(Collections.singletonList("Nos vemos mañana."));
        text.revise(Collections.singletonList("A las seis"));
        text.revise(Collections.singletonList("A las"));
        assertEquals("Nos vemos mañana.\nA las …", text.display());
        assertEquals("A las", text.latest());
        assertTrue(text.provisional());
        text.confirm(Collections.singletonList("A las siete."));
        assertEquals("Nos vemos mañana.\nA las siete.", text.display());
        assertFalse(text.provisional());
        assertEquals("", text.interrupt());
    }

    @Test public void useFirstNonemptyCandidateWithoutReorderingOrCombining() {
        assertEquals("", LiveTranscript.firstUsable(null));
        assertEquals("", LiveTranscript.firstUsable(Collections.emptyList()));
        assertEquals("¿Venís?", LiveTranscript.firstUsable(Arrays.asList(null, " ", " ¿Venís? ")));
        assertEquals("No", LiveTranscript.firstUsable(Arrays.asList("No", "No quiero", "Sí")));
    }

    @Test public void emptyCallbacksDoNotEraseOrMultiplyUnconfirmedWords() {
        LiveTranscript text = new LiveTranscript();
        assertTrue(text.revise(Collections.singletonList("Llamá a mamá")));
        assertFalse(text.revise(Collections.singletonList(" Llamá a mamá ")));
        assertFalse(text.revise(Arrays.asList("", null)));
        assertEquals("", text.confirm(null));
        assertEquals("PARCIAL · Llamá a mamá", text.interrupt());
        assertEquals("", text.interrupt());
        assertEquals("Llamá a mamá", text.latest());
        assertEquals("PARCIAL · Llamá a mamá", text.display());
        assertTrue(text.provisional());
        text.clear();
        assertEquals("", text.display());
        assertFalse(text.provisional());
    }

    @Test public void realRepetitionsAcrossTurnsSurvive() {
        LiveTranscript text = new LiveTranscript();
        text.confirm(Collections.singletonList("No"));
        text.confirm(Collections.singletonList("No"));
        assertEquals("No\nNo", text.display());
    }

    @Test public void longSessionKeepsScreenBoundedAndAllFinalEvents() {
        LiveTranscript text = new LiveTranscript();
        for (int i=1; i<=2000; i++) {
            String phrase = "Frase " + i;
            assertTrue(text.revise(Collections.singletonList(phrase)));
            assertEquals(phrase, text.confirm(Collections.singletonList(phrase)));
        }
        assertEquals(8, text.display().split("\n").length);
        assertTrue(text.display().startsWith("Frase 1993\n"));
        assertEquals("Frase 2000", text.latest());
        text.clear();
        assertEquals("", text.latest());
    }

    @Test public void promptComparisonIgnoresCasePunctuationAndCanonicalUnicode() {
        String report = SpanishSpeechCheck.report("¡MAN\u0303ANA, a la tarde... Nos vemos en la plaza!");
        assertTrue(report.contains("9 palabras"));
    }

    @Test public void distinguishInsertedMissingAndSubstitutedWords() {
        assertTrue(SpanishSpeechCheck.report("Mañana a la tarde vemos en la plaza").contains("Faltó «nos»"));
        assertTrue(SpanishSpeechCheck.report("Mañana a la tarde nos vemos en la plaza central").contains("Se agregó «central»"));
        assertTrue(SpanishSpeechCheck.report("Mañana a la tarde nos vemos en la playa").contains("«plaza» apareció «playa»"));
        assertTrue(SpanishSpeechCheck.report("Manana a la tarde nos vemos en la plaza").contains("«mañana»"));
    }

    @Test public void noResultIsNotScoredAsBadSpeech() {
        assertTrue(SpanishSpeechCheck.report("…").contains("No hubo una frase final"));
        assertTrue(SpanishSpeechCheck.report(null).contains("No hubo una frase final"));
        assertTrue(SpanishSpeechCheck.report("uno ".repeat(80)).contains("muy larga"));
    }
}

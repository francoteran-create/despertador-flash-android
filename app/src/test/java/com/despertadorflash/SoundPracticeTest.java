package com.despertadorflash;

import org.junit.Test;
import java.util.Map;
import static org.junit.Assert.*;
import static com.despertadorflash.SoundPractice.Result.*;

public class SoundPracticeTest {
    private SoundPractice trial(double db, boolean clipped) {
        SoundPractice trial = new SoundPractice();
        for (int block = 0; block < 18; block++) trial.block(130 + block * 500L, db, clipped);
        for (int frame = 0; frame < 17; frame++) trial.frame(130 + frame * 480L);
        return trial;
    }

    @Test public void lastSecondMustReachTheClassifier() {
        SoundPractice trial = new SoundPractice();
        trial.block(1000, -24, false);
        for (int i = 0; i < 15; i++) trial.frame(1000 + i * 480L);
        assertFalse(trial.covered());
        assertEquals(INCOMPLETE, trial.result(false,false,0,false,false,false));
        trial.frame(8200);
        assertFalse(trial.covered());
        trial.frame(8680);
        assertTrue(trial.covered());
        assertEquals(MATCH, trial.result(false,false,0,true,true,false));
    }

    @Test public void cancellationFailureOrDroppedAudioCannotTriggerFeedback() {
        SoundPractice t = trial(-23, false);
        assertEquals(CANCELLED, t.result(true,true,0,true,true,false));
        assertEquals(ERROR, t.result(false,true,0,true,true,false));
        assertEquals(INCOMPLETE, t.result(false,false,1,true,true,false));
        assertEquals(OTHER, t.result(false,false,0,true,false,false));
        assertEquals(PARTIAL, t.result(false,false,0,false,true,true));
        assertEquals(UNKNOWN, t.result(false,false,0,false,false,false));
    }

    @Test public void distinguishClippingSilenceAndMissingFrames() {
        assertEquals(QUIET, trial(-70,false).result(false,false,0,false,false,false));
        assertEquals(CLIPPED, trial(-1,true).result(false,false,0,false,false,false));
        assertEquals(UNKNOWN, trial(-48,false).result(false,false,0,false,false,false));
        SoundPractice t = new SoundPractice();
        t.block(0,-15,false);
        assertEquals(INCOMPLETE,t.result(false,false,0,false,false,false));
        t.frame(0);
        assertEquals(MATCH,t.result(false,false,0,true,true,false));
        t.frame(1600);
        assertEquals(INCOMPLETE,t.result(false,false,0,true,true,false));
    }

    @Test public void onsetMustBeInsideThisFrameAcrossEveryBlockAlignment() {
        float[] pcm = new float[8000];
        for(int ms = 0; ms < 500; ms++) {
            pcm[ms*16] = .8f;
            int at = SoundPeak.offsetMs(pcm);
            assertEquals(ms, at);
            assertEquals(ms >= 480, SoundPeak.inside(480, at));
            assertEquals(ms < 475, SoundPeak.inside(0, 500 + at));
            pcm[ms*16] = 0;
        }
        assertEquals(-1, SoundPeak.offsetMs(pcm));
        java.util.Arrays.fill(pcm, .6f);
        assertEquals(-1, SoundPeak.offsetMs(pcm));
        pcm[40] = Float.NaN;
        assertEquals(-1, SoundPeak.offsetMs(pcm));
    }

    @Test public void preciseDoorbellRequiresTwoFramesEvenWithAnOnset() {
        SoundEventGate gate = new SoundEventGate(true);
        String bell = "POSIBLE TIMBRE DE PUERTA";
        assertFalse(gate.accept(bell, 99, 2, 1000, true));
        assertTrue(gate.accept(bell, 70, 2, 1480, false));
        assertTrue(gate.accept("POSIBLE SIRENA", 90, 2, 1480, false));
    }

    @Test public void evenOneObservationInCooldownCannotConfirmANewAlert() {
        SoundEventGate gate = new SoundEventGate(true);
        assertTrue(gate.accept("POSIBLE PERRO LADRANDO", 90, 1, 0));
        assertFalse(gate.accept("POSIBLE PERRO", 65, 1, 14800));
        assertFalse(gate.accept("POSIBLE PERRO", 65, 1, 15280));
        assertTrue(gate.accept("POSIBLE PERRO", 65, 1, 15760));
    }

    @Test public void actualSlamRequiresDoorAndCannotBecomeKnockByAccident() {
        String slam = "POSIBLE PORTAZO";
        assertFalse(SoundEvidence.liveScores(Map.of("Slam", .95f)).containsKey(slam));
        Map<String,Float> result = SoundEvidence.liveScores(Map.of("Door", .81f, "Slam", .88f, "Bark", .85f));
        assertTrue(result.containsKey(slam));
        assertTrue(result.containsKey("POSIBLE PERRO LADRANDO"));
        assertFalse(result.containsKey("POSIBLES GOLPES O IMPACTOS"));
        assertFalse(result.containsKey("POSIBLE PUERTA O CAJÓN"));
        result = SoundEvidence.liveScores(Map.of("Slam", .90f, "Door", .80f, "Knock", .78f));
        assertFalse(result.containsKey("POSIBLES GOLPES EN UNA PUERTA"));
        assertFalse(result.containsKey(slam));
    }

    @Test public void noSubstringCollisionsOnLiveCategories() {
        assertEquals("POSIBLE TREN",SoundLabelsEs.auditedName("Train"));
        assertEquals("POSIBLE TREN",SoundLabelsEs.auditedName("Railroad car, train wagon"));
        assertEquals("POSIBLE AGUA",SoundLabelsEs.auditedName("Rain"));
        assertEquals("POSIBLE TELÉFONO",SoundLabelsEs.auditedName("Busy signal"));
        assertEquals("POSIBLES RISAS",SoundLabelsEs.auditedName("Belly laugh"));
        assertNull(SoundLabelsEs.auditedName("Crowd"));
        assertEquals("POSIBLES AVES",SoundLabelsEs.auditedName("Crow"));
        assertEquals("POSIBLE MÁQUINA",SoundLabelsEs.auditedName("Chainsaw"));
        assertEquals("POSIBLE MÚSICA",SoundLabelsEs.auditedName("Wind instrument, woodwind instrument"));
        assertEquals("POSIBLES APLAUSOS",SoundLabelsEs.auditedName("Clapping"));
    }

    @Test public void quickChecksUseLiveLabelsAndDoNotMistakeGenericAnimalsOrBellsForTargets() {
        SoundCheck bell = new SoundCheck(SoundCheck.Target.BELL);
        assertFalse(bell.observe(Map.of("Telephone bell ringing", .99f), 0, true));
        assertEquals("POSIBLE TELÉFONO", bell.other());
        assertFalse(bell.observe(Map.of("Bell",.94f),480,true));
        assertFalse(bell.observe(Map.of("Doorbell",.43f),960,false));
        assertTrue(bell.partial());
        assertFalse(bell.observe(Map.of("Doorbell",.99f),960,true));
        assertTrue(bell.observe(Map.of("Ding-dong",.45f,"Speech",.93f),1440,false));
        assertEquals(45,bell.bestScore());
        SoundCheck dog = new SoundCheck(SoundCheck.Target.BARK);
        assertFalse(dog.observe(Map.of("Dog", .98f),0,false));
        assertFalse(dog.observe(Map.of("Dog", .98f),480,false));
        assertFalse(dog.partial());
        assertTrue(new SoundCheck(SoundCheck.Target.BARK).observe(Map.of("Bark",.81f),0,false));
    }

    @Test public void earlierGenericConfirmationKeepsTheExistingFamilyCooldown() {
        SoundCheck trial = new SoundCheck(SoundCheck.Target.BARK);
        assertFalse(trial.observe(Map.of("Dog", .94f), 0, false));
        assertFalse(trial.observe(Map.of("Dog", .94f), 480, false));
        assertEquals("POSIBLE PERRO", trial.other());
        assertFalse(trial.partial());
        assertFalse(trial.observe(Map.of("Bark", .41f), 960, false));
        assertTrue(trial.partial());
        assertFalse(trial.observe(Map.of("Bark", .5f), 1440, false));
    }

    @Test public void barkMatchIsIndependentOfModelLabelOrder() {
        for (boolean dogFirst : new boolean[]{true, false}) {
            SoundCheck trial = new SoundCheck(SoundCheck.Target.BARK);
            Map<String, Float> frame = new java.util.LinkedHashMap<>();
            if (dogFirst) frame.put("Dog", .80f);
            frame.put("Bow-wow", .50f);
            frame.put("Dog", .80f);
            assertFalse(trial.observe(frame, 0, false));
            frame.put("Dog", .94f);
            frame.put("Bow-wow", .67f);
            assertTrue(trial.observe(frame, 480, false));
        }
    }

    @Test public void windAndInstrumentsCannotTriggerAPhoneNotification() {
        SoundCheck phone = new SoundCheck(SoundCheck.Target.PHONE);
        assertFalse(phone.observe(Map.of("Wind noise (microphone)", .33203125f), 0, false));
        assertFalse(phone.observe(Map.of("Wind noise (microphone)", .33203125f), 3840, false));
        for (String name : new String[]{"Saxophone", "Vibraphone", "Marimba, xylophone"}) {
            assertEquals("POSIBLE MÚSICA", SoundLabelsEs.auditedName(name));
            assertFalse(phone.observe(Map.of(name, .99f), 3840 + name.length() * 480L, false));
        }
        assertFalse(phone.partial());
        assertEquals("POSIBLE VIENTO", SoundLabelsEs.auditedName("Wind noise (microphone)"));
        for (String name : new String[]{"Telephone", "Telephone bell ringing", "Ringtone",
                "Telephone dialing, DTMF", "Dial tone", "Busy signal", "Phone"}) {
            assertEquals("POSIBLE TELÉFONO", SoundLabelsEs.auditedName(name));
        }
        assertTrue(phone.observe(Map.of("Telephone bell ringing", .97f), 20000, false));
    }

    @Test public void unrelatedAppliancesCannotBecomeBirdsOrDoorKnocks() {
        assertEquals("POSIBLE MÁQUINA", SoundLabelsEs.auditedName("Microwave oven"));
        assertEquals("POSIBLE MÁQUINA", SoundLabelsEs.auditedName("Jackhammer"));
        assertEquals("POSIBLE ESTALLIDO", SoundLabelsEs.auditedName("Fireworks"));
        assertEquals("POSIBLE ESTALLIDO", SoundLabelsEs.auditedName("Artillery fire"));
        assertEquals("POSIBLE ESTALLIDO", SoundLabelsEs.auditedName("Machine gun"));
        assertEquals("POSIBLES AVES", SoundLabelsEs.auditedName("Crow"));
        assertEquals("POSIBLES GOLPES O IMPACTOS", SoundLabelsEs.auditedName("Knock"));
    }

    @Test public void quickChecksSeparateImpactsClapsPhonesAndCrying() {
        SoundCheck clap = new SoundCheck(SoundCheck.Target.CLAP);
        assertFalse(clap.observe(Map.of("Knock",.95f),0,true));
        assertTrue(clap.observe(Map.of("Clapping",.97f),480,false));
        SoundCheck knocks = new SoundCheck(SoundCheck.Target.IMPACT);
        assertFalse(knocks.observe(Map.of("Door",.97f),0,true));
        assertTrue(knocks.observe(Map.of("Knock",.85f,"Door",.84f),480,true));
        assertTrue(new SoundCheck(SoundCheck.Target.PHONE).observe(Map.of("Ringtone",.96f),0,false));
        SoundCheck cry = new SoundCheck(SoundCheck.Target.CRY);
        assertFalse(cry.observe(Map.of("Baby laughter",.98f),0,true));
        assertTrue(cry.observe(Map.of("Baby cry, infant cry",.97f),480,false));
    }
}

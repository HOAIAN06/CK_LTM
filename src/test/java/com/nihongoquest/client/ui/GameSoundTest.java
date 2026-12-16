package com.nihongoquest.client.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameSoundTest {

    @Test
    void everyEffectSynthesizesNonSilentPcmWithinRange() {
        for (GameSound.Effect effect : GameSound.Effect.values()) {
            byte[] pcm = GameSound.pcm(effect);
            assertTrue(pcm.length > 0, effect + " rỗng");
            assertEquals(0, pcm.length % 2, effect + " phải là PCM 16-bit");
            int peak = 0;
            for (int i = 0; i < pcm.length; i += 2) {
                short sample = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8));
                peak = Math.max(peak, Math.abs(sample));
            }
            assertTrue(peak > 1_000, effect + " quá nhỏ");
            assertTrue(peak <= Short.MAX_VALUE * 0.5, effect + " quá to, dễ rè");
        }
    }

    @Test
    void effectsAreShortEnoughNotToDelayGameplay() {
        for (GameSound.Effect effect : GameSound.Effect.values()) {
            double seconds = GameSound.pcm(effect).length / 2.0 / GameSound.SAMPLE_RATE;
            assertTrue(seconds < 1.0, effect + " dài " + seconds + "s");
        }
    }

    @Test
    void pcmIsCachedAndEnvelopeStartsAndEndsNearSilence() {
        byte[] first = GameSound.pcm(GameSound.Effect.CORRECT);
        assertSame(first, GameSound.pcm(GameSound.Effect.CORRECT));
        short start = (short) ((first[0] & 0xff) | (first[1] << 8));
        short end = (short) ((first[first.length - 2] & 0xff) | (first[first.length - 1] << 8));
        assertTrue(Math.abs(start) < 200);
        assertTrue(Math.abs(end) < 200);
    }

    @Test
    void disabledSoundIsNoOpAndNullInputsAreIgnored() {
        boolean previous = GameSound.isEnabled();
        try {
            GameSound.setEnabled(false);
            assertFalse(GameSound.isEnabled());
            assertDoesNotThrow(() -> GameSound.play(GameSound.Effect.VICTORY));
            assertDoesNotThrow(() -> GameSound.playResult("LOSE"));
            assertDoesNotThrow(() -> GameSound.play(null));
            assertDoesNotThrow(() -> GameSound.playResult(null));
        } finally {
            GameSound.setEnabled(previous);
        }
    }
}

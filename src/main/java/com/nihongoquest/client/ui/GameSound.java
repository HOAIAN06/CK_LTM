package com.nihongoquest.client.ui;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Hiá»‡u á»©ng Ã¢m thanh cho Ranked 1v1 vÃ  Quiz Room (D-024).
 *
 * <p>Ã‚m thanh Ä‘Æ°á»£c sinh PCM 16-bit mono táº¡i runtime báº±ng {@code javax.sound.sampled} cá»§a JDK:
 * khÃ´ng thÃªm dependency, khÃ´ng cáº§n file asset. Viá»‡c phÃ¡t cháº¡y trÃªn má»™t thread daemon riÃªng nÃªn
 * khÃ´ng bao giá» cháº·n JavaFX Application Thread; lá»—i thiáº¿t bá»‹ Ã¢m thanh chá»‰ ghi log vÃ  bá»‹ bá» qua.
 * Táº¯t Ã¢m thanh báº±ng {@code -Dnihongoquest.sound=off} hoáº·c biáº¿n mÃ´i trÆ°á»ng
 * {@code NIHONGO_SOUND=off}.</p>
 */
public final class GameSound {

    /** CÃ¡c sá»± kiá»‡n gameplay cÃ³ Ã¢m thanh. */
    public enum Effect { CORRECT, WRONG, TIME_UP, TICK, VICTORY, DEFEAT, DRAW }

    static final float SAMPLE_RATE = 44_100f;
    private static final Logger LOG = Logger.getLogger(GameSound.class.getName());
    private static final AudioFormat FORMAT = new AudioFormat(SAMPLE_RATE, 16, 1, true, false);
    private static final Map<Effect, byte[]> CACHE = new EnumMap<>(Effect.class);
    private static final AtomicBoolean ENABLED = new AtomicBoolean(readEnabledSetting());
    private static final ExecutorService PLAYER = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "game-sound");
        thread.setDaemon(true);
        return thread;
    });

    private GameSound() {
    }

    /** PhÃ¡t hiá»‡u á»©ng báº¥t Ä‘á»“ng bá»™; an toÃ n khi gá»i tá»« JavaFX thread. */
    public static void play(Effect effect) {
        if (effect == null || !ENABLED.get()) return;
        try {
            PLAYER.execute(() -> playBlocking(effect));
        } catch (RuntimeException rejected) {
            LOG.log(Level.FINE, "sound_rejected effect=" + effect, rejected);
        }
    }

    /** PhÃ¡t Ã¢m tháº¯ng/thua/hÃ²a theo káº¿t quáº£ server gá»­i vá» ("WIN", "LOSE", "DRAW"). */
    public static void playResult(String result) {
        if (result == null) return;
        switch (result) {
            case "WIN" -> play(Effect.VICTORY);
            case "LOSE" -> play(Effect.DEFEAT);
            default -> play(Effect.DRAW);
        }
    }

    public static boolean isEnabled() {
        return ENABLED.get();
    }

    public static void setEnabled(boolean enabled) {
        ENABLED.set(enabled);
    }

    private static void playBlocking(Effect effect) {
        byte[] pcm = pcm(effect);
        try (SourceDataLine line = AudioSystem.getSourceDataLine(FORMAT)) {
            line.open(FORMAT);
            line.start();
            line.write(pcm, 0, pcm.length);
            line.drain();
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException error) {
            LOG.log(Level.INFO, "sound_unavailable effect={0} reason={1}",
                    new Object[]{effect, error.getMessage()});
        }
    }

    /** PCM little-endian Ä‘Ã£ cache cho má»—i hiá»‡u á»©ng (package-private Ä‘á»ƒ test). */
    static synchronized byte[] pcm(Effect effect) {
        return CACHE.computeIfAbsent(effect, GameSound::synthesize);
    }

    private static byte[] synthesize(Effect effect) {
        return switch (effect) {
            // ÄÃºng: hai ná»‘t Ä‘i lÃªn sÃ¡ng (E6 -> A6), kiá»ƒu "ding-ding".
            case CORRECT -> concat(tone(1318.5, 90, 0.45, Wave.SINE), tone(1760.0, 160, 0.45, Wave.SINE));
            // Sai: hai ná»‘t tráº§m Ä‘i xuá»‘ng, sÃ³ng vuÃ´ng nháº¹ kiá»ƒu "buzz".
            case WRONG -> concat(tone(220.0, 140, 0.30, Wave.SQUARE), tone(164.8, 220, 0.30, Wave.SQUARE));
            // Háº¿t giá»: má»™t tiáº¿ng cÃ²i ngáº¯n tráº§m.
            case TIME_UP -> tone(330.0, 320, 0.32, Wave.TRIANGLE);
            // TÃ­ch táº¯c Ä‘áº¿m ngÆ°á»£c 5 giÃ¢y cuá»‘i.
            case TICK -> tone(1000.0, 35, 0.25, Wave.SINE);
            // Tháº¯ng: arpeggio C5-E5-G5-C6 rá»“i ngÃ¢n dÃ i.
            case VICTORY -> concat(tone(523.3, 110, 0.4, Wave.TRIANGLE), tone(659.3, 110, 0.4, Wave.TRIANGLE),
                    tone(784.0, 110, 0.4, Wave.TRIANGLE), tone(1046.5, 450, 0.45, Wave.TRIANGLE));
            // Thua: ba ná»‘t Ä‘i xuá»‘ng cháº­m.
            case DEFEAT -> concat(tone(392.0, 220, 0.35, Wave.TRIANGLE), tone(349.2, 220, 0.35, Wave.TRIANGLE),
                    tone(261.6, 520, 0.35, Wave.TRIANGLE));
            // HÃ²a: hai ná»‘t ngang nhau.
            case DRAW -> concat(tone(587.3, 180, 0.35, Wave.TRIANGLE), tone(587.3, 300, 0.35, Wave.TRIANGLE));
        };
    }

    private enum Wave { SINE, SQUARE, TRIANGLE }

    /** Sinh má»™t ná»‘t cÃ³ attack/release ngáº¯n Ä‘á»ƒ khÃ´ng bá»‹ tiáº¿ng "click". */
    private static byte[] tone(double frequency, int millis, double volume, Wave wave) {
        int samples = (int) (SAMPLE_RATE * millis / 1000.0);
        int attack = Math.min(samples / 4, (int) (SAMPLE_RATE * 0.005));
        int release = Math.min(samples / 2, (int) (SAMPLE_RATE * 0.04));
        byte[] out = new byte[samples * 2];
        for (int i = 0; i < samples; i++) {
            double phase = 2 * Math.PI * frequency * i / SAMPLE_RATE;
            double value = switch (wave) {
                case SINE -> Math.sin(phase);
                case SQUARE -> Math.signum(Math.sin(phase)) * 0.6;
                case TRIANGLE -> 2 / Math.PI * Math.asin(Math.sin(phase));
            };
            double envelope = 1.0;
            if (attack > 0 && i < attack) envelope = (double) i / attack;
            else if (release > 0 && i >= samples - release) envelope = (double) (samples - i) / release;
            short sample = (short) Math.round(value * envelope * volume * Short.MAX_VALUE);
            out[2 * i] = (byte) sample;
            out[2 * i + 1] = (byte) (sample >> 8);
        }
        return out;
    }

    private static byte[] concat(byte[]... parts) {
        int length = 0;
        for (byte[] part : parts) length += part.length;
        byte[] out = new byte[length];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, offset, part.length);
            offset += part.length;
        }
        return out;
    }

    private static boolean readEnabledSetting() {
        String value = System.getProperty("nihongoquest.sound");
        if (value == null) value = System.getenv("NIHONGO_SOUND");
        return value == null || !(value.equalsIgnoreCase("off") || value.equalsIgnoreCase("false")
                || value.equals("0"));
    }
}

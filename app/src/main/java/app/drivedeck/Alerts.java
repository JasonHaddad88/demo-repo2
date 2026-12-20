package app.drivedeck;

import android.content.Context;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Beeps and spoken warnings, each limited so the same warning doesn't repeat too often. */
final class Alerts implements TextToSpeech.OnInitListener {

    private TextToSpeech tts;
    private ToneGenerator tone;
    private boolean ttsReady;
    private boolean enabled;
    private final Map<String, Long> lastPlayed = new HashMap<String, Long>();

    Alerts(Context context, boolean enabled) {
        this.enabled = enabled;
        try {
            tts = new TextToSpeech(context.getApplicationContext(), this);
        } catch (Throwable ignored) {
            // No speech engine (common on head units): beeps only.
        }
        try {
            tone = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onInit(int status) {
        ttsReady = status == TextToSpeech.SUCCESS;
        if (ttsReady) {
            try {
                tts.setLanguage(Locale.CANADA);
            } catch (Throwable ignored) {
            }
        }
    }

    boolean isEnabled() {
        return enabled;
    }

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * Plays a warning unless the same {@code key} played less than {@code repeatMs} ago.
     * Use Long.MAX_VALUE to play it only once.
     */
    @SuppressWarnings("deprecation")
    void say(String key, String text, boolean urgent, long repeatMs) {
        long now = SystemClock.elapsedRealtime();
        Long last = lastPlayed.get(key);
        if (last != null && now - last < repeatMs) return;
        lastPlayed.put(key, now);
        if (!enabled) return;
        try {
            if (tone != null) {
                tone.startTone(urgent ? ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD : ToneGenerator.TONE_PROP_BEEP2,
                        urgent ? 700 : 200);
            }
            if (ttsReady && tts != null) tts.speak(text, TextToSpeech.QUEUE_ADD, null);
        } catch (Throwable ignored) {
        }
    }

    void shutdown() {
        try {
            if (tts != null) tts.shutdown();
            if (tone != null) tone.release();
        } catch (Throwable ignored) {
        }
    }
}

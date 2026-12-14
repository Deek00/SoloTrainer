package com.david.solotrainer;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import java.util.Random;

/**
 * Synthesises the backing: plucked-string (Karplus-Strong) chord strums plus a metronome click.
 * Everything is generated sample-by-sample from a beat grid, so the UI can work out exactly
 * where playback is from the AudioTrack play-head.
 */
public class AudioEngine {

    public static final int SAMPLE_RATE = 44100;
    public static final int BEATS_PER_BAR = 4;
    public static final int COUNT_IN_BEATS = 4;

    public static final int STRUM_BAR = 0;     // beat 1 only
    public static final int STRUM_HALF = 1;    // beats 1 and 3
    public static final int STRUM_EVERY = 2;   // every beat
    public static final int STRUM_EIGHTHS = 3; // 8th-note chugs

    /** Immutable description of what to play. */
    public static final class Song {
        public final int bpm;
        public final boolean countIn;
        public final boolean metal;
        public final int[][] voicings;
        public final int[] chordStartBeat;
        public final int[] chordBeats;
        public final int totalBeats;

        public Song(int bpm, boolean countIn, boolean metal, int[][] voicings, int[] bars) {
            this.bpm = bpm;
            this.countIn = countIn;
            this.metal = metal;
            this.voicings = voicings;
            int n = bars.length;
            chordStartBeat = new int[n];
            chordBeats = new int[n];
            int t = 0;
            for (int i = 0; i < n; i++) {
                chordStartBeat[i] = t;
                chordBeats[i] = bars[i] * BEATS_PER_BAR;
                t += chordBeats[i];
            }
            totalBeats = t;
        }

        public double framesPerBeat() { return SAMPLE_RATE * 60.0 / bpm; }

        /** @return {chordIndex (-1 during count-in), beatInChord, beatInBar} */
        public int[] position(long beat) {
            int offset = countIn ? COUNT_IN_BEATS : 0;
            if (beat < offset) return new int[]{-1, (int) beat, (int) beat};
            if (totalBeats == 0) return new int[]{-1, 0, 0};
            int b = (int) ((beat - offset) % totalBeats);
            for (int i = 0; i < chordStartBeat.length; i++) {
                if (b < chordStartBeat[i] + chordBeats[i]) {
                    int inChord = b - chordStartBeat[i];
                    return new int[]{i, inChord, inChord % BEATS_PER_BAR};
                }
            }
            return new int[]{-1, 0, 0};
        }
    }

    // ---- live settings ----
    public volatile boolean metronomeOn = true;
    public volatile int strumStyle = STRUM_HALF;
    public volatile float chordVolume = 0.8f;
    public volatile float clickVolume = 0.7f;

    private volatile boolean running;
    private Thread thread;
    private AudioTrack track;
    private Song song;

    public synchronized void start(Song s) {
        stop();
        song = s;
        int minBuf = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT);
        int bufBytes = Math.max(minBuf * 2, 4096 * 4);
        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setBufferSizeInBytes(bufBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        running = true;
        final AudioTrack t = track;
        final Song songRef = s;
        thread = new Thread(() -> render(t, songRef), "SoloTrainerAudio");
        thread.setPriority(Thread.MAX_PRIORITY);
        t.play();
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        if (thread != null) {
            try { thread.join(500); } catch (InterruptedException ignored) { }
            thread = null;
        }
        if (track != null) {
            try { track.pause(); track.flush(); track.stop(); } catch (IllegalStateException ignored) { }
            track.release();
            track = null;
        }
        song = null;
    }

    public boolean isRunning() { return running; }

    public Song getSong() { return song; }

    /** Frames actually played so far (or -1 if stopped). */
    public long playedFrames() {
        AudioTrack t = track;
        if (t == null) return -1;
        try {
            return t.getPlaybackHeadPosition() & 0xffffffffL;
        } catch (IllegalStateException e) {
            return -1;
        }
    }

    // ================= synthesis =================

    private static final int MAX_VOICES = 20;
    private final Voice[] voices = new Voice[MAX_VOICES];
    private final Random rnd = new Random();

    // pending strum note onsets
    private final long[] pendFrame = new long[64];
    private final int[] pendMidi = new int[64];
    private final float[] pendAmp = new float[64];
    private int pendCount = 0;

    // click state
    private int clickLeft = 0;
    private int clickPos = 0;
    private double clickFreq = 1000;
    private float clickAmp = 0;
    private float lastClick = 0;
    private float toneState = 0;

    private void render(AudioTrack t, Song s) {
        for (int i = 0; i < MAX_VOICES; i++) voices[i] = new Voice();
        pendCount = 0;
        clickLeft = 0;
        final int block = 256;
        float[] buf = new float[block];
        double fpb = s.framesPerBeat();
        long frame = 0;
        long beat = 0;
        long nextBeatFrame = 0;
        long half = 1;
        long nextHalfFrame = Math.round(fpb / 2);

        while (running) {
            for (int i = 0; i < block; i++) {
                if (frame >= nextBeatFrame) {
                    onBeat(s, beat, frame, fpb);
                    beat++;
                    nextBeatFrame = Math.round(beat * fpb);
                }
                if (frame >= nextHalfFrame) {
                    onOffbeat(s, half / 2, frame);
                    half += 2;
                    nextHalfFrame = Math.round(half * fpb / 2);
                }
                // trigger pending onsets
                for (int p = 0; p < pendCount; ) {
                    if (pendFrame[p] <= frame) {
                        pluck(pendMidi[p], pendAmp[p], s.metal);
                        pendCount--;
                        pendFrame[p] = pendFrame[pendCount];
                        pendMidi[p] = pendMidi[pendCount];
                        pendAmp[p] = pendAmp[pendCount];
                    } else {
                        p++;
                    }
                }
                float mix = 0f;
                for (Voice v : voices) if (v.active) mix += v.next();
                mix *= chordVolume * 0.35f;
                lastClick = 0f;
                if (clickLeft > 0) {
                    double tt = clickPos / (double) SAMPLE_RATE;
                    lastClick = (float) (Math.sin(2 * Math.PI * clickFreq * tt) * Math.exp(-tt / 0.012) * clickAmp);
                    mix += lastClick;
                    clickPos++;
                    clickLeft--;
                }
                if (s.metal) {
                    // distortion on the guitar only, then add the click clean
                    float click = lastClick;
                    float dry = mix - click;
                    float dist = (float) Math.tanh(dry * 9f) * 0.33f;
                    toneState += 0.4f * (dist - toneState); // tame the fizz
                    buf[i] = toneState + click;
                } else {
                    // soft clip
                    buf[i] = (float) Math.tanh(mix);
                }
                frame++;
            }
            int w = t.write(buf, 0, block, AudioTrack.WRITE_BLOCKING);
            if (w < 0) break;
        }
    }

    private void onBeat(Song s, long beat, long frame, double fpb) {
        int[] pos = s.position(beat);
        boolean countingIn = pos[0] < 0;
        int beatInBar = pos[2];
        if (metronomeOn || countingIn) {
            clickFreq = beatInBar == 0 ? 1600 : 1000;
            clickAmp = clickVolume * (beatInBar == 0 ? 0.9f : 0.6f);
            clickPos = 0;
            clickLeft = SAMPLE_RATE / 15;
        }
        if (countingIn) return;
        int style = strumStyle;
        boolean strum = pos[1] == 0
                || (style == STRUM_BAR && beatInBar == 0)
                || (style == STRUM_HALF && (beatInBar == 0 || beatInBar == 2))
                || style == STRUM_EVERY
                || style == STRUM_EIGHTHS;
        if (!strum) return;
        queueStrum(s, pos[0], frame, beatInBar == 0 ? 1.0f : 0.7f);
    }

    /** The "and" between beats: only used for 8th-note chugs. */
    private void onOffbeat(Song s, long beat, long frame) {
        if (strumStyle != STRUM_EIGHTHS) return;
        int[] pos = s.position(beat);
        if (pos[0] < 0) return;
        queueStrum(s, pos[0], frame, 0.6f);
    }

    private void queueStrum(Song s, int chordIdx, long frame, float level) {
        int[] notes = s.voicings[chordIdx];
        boolean accent = level >= 1.0f;
        int spread = (int) (SAMPLE_RATE * (s.metal ? 0.004 : 0.014)); // strings a few ms apart
        for (int i = 0; i < notes.length && pendCount < pendFrame.length; i++) {
            pendFrame[pendCount] = frame + (long) i * spread;
            pendMidi[pendCount] = notes[i];
            pendAmp[pendCount] = (accent ? 1.0f : level) * (i == 0 ? 1.0f : 0.8f);
            pendCount++;
        }
    }

    private void pluck(int midi, float amp, boolean metal) {
        // reuse a voice already playing this pitch, else a free one, else the quietest
        Voice target = null;
        for (Voice v : voices) if (v.active && v.midi == midi) { target = v; break; }
        if (target == null) for (Voice v : voices) if (!v.active) { target = v; break; }
        if (target == null) {
            target = voices[0];
            for (Voice v : voices) if (v.age > target.age) target = v;
        }
        target.start(midi, amp, rnd, metal, strumStyle == STRUM_EIGHTHS);
    }

    /** Karplus-Strong plucked string with fractional-delay all-pass tuning. */
    private static final class Voice {
        boolean active;
        int midi;
        long age;
        float[] buf = new float[2048];
        int len;
        int idx;
        float apC;
        float apX1, apY1;
        float decay;
        float level;
        int silentCount;

        void start(int midi, float amp, Random rnd, boolean metal, boolean strumChug) {
            this.midi = midi;
            double freq = 440.0 * Math.pow(2, (midi - 69) / 12.0);
            double period = SAMPLE_RATE / freq - 0.5; // averaging filter adds half a sample
            len = (int) Math.floor(period);
            if (len < 2) len = 2;
            if (len > buf.length) len = buf.length;
            double frac = period - len;
            if (frac < 0.1) { len -= 1; frac += 1.0; } // keep all-pass coefficient stable
            apC = (float) ((1 - frac) / (1 + frac));
            apX1 = 0; apY1 = 0;
            // warm noise burst (low-passed)
            float prev = 0;
            for (int i = 0; i < len; i++) {
                float n = rnd.nextFloat() * 2f - 1f;
                prev = prev + 0.5f * (n - prev);
                buf[i] = prev * amp;
            }
            idx = 0;
            if (metal) {
                decay = strumChug ? 0.985f : 0.996f; // shorter, palm-muted feel on chugs
            } else {
                decay = midi < 52 ? 0.9985f : 0.997f;
            }
            level = 1f;
            silentCount = 0;
            age = 0;
            active = true;
        }

        float next() {
            age++;
            int i1 = idx + 1;
            if (i1 >= len) i1 = 0;
            float out = buf[idx];
            float avg = decay * 0.5f * (out + buf[i1]);
            float y = apC * avg + apX1 - apC * apY1;
            apX1 = avg;
            apY1 = y;
            buf[idx] = y;
            idx = i1;
            if (Math.abs(out) < 0.0005f) {
                if (++silentCount > len * 4) active = false;
            } else {
                silentCount = 0;
            }
            return out;
        }
    }
}

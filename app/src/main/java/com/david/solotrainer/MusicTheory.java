package com.david.solotrainer;

import java.util.ArrayList;
import java.util.List;

/** Pure-Java music theory helpers (no Android dependencies). */
public final class MusicTheory {

    private MusicTheory() {}

    public static final String[] NOTE_NAMES = {"C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"};
    public static final String[] KEY_NAMES = {"C", "C#/Db", "D", "Eb", "E", "F", "F#/Gb", "G", "Ab", "A", "Bb", "B"};

    public static final int[] MAJOR = {0, 2, 4, 5, 7, 9, 11};
    public static final int[] MINOR = {0, 2, 3, 5, 7, 8, 10};

    public static final int MAJ = 0, MIN = 1, DIM = 2;
    private static final int[] MAJOR_Q = {MAJ, MIN, MIN, MAJ, MAJ, MIN, DIM};
    private static final int[] MINOR_Q = {MIN, DIM, MAJ, MIN, MIN, MAJ, MAJ};

    private static final String[] MAJ_LABEL = {"1", "b2", "2", "b3", "3", "4", "b5", "5", "b6", "6", "b7", "7"};
    private static final String[] MIN_LABEL = {"1", "b2", "2", "3", "#3", "4", "b5", "5", "6", "#6", "7", "#7"};
    private static final String[] ROMAN = {"I", "II", "III", "IV", "V", "VI", "VII"};

    /** Pentatonic degrees (indexes into the 7-note key scale). */
    private static final int[] MAJOR_PENT = {0, 1, 2, 4, 5};
    private static final int[] MINOR_PENT = {0, 2, 3, 4, 6};

    /** Standard tuning, low E to high E, as MIDI notes. */
    public static final int[] TUNING = {40, 45, 50, 55, 59, 64};

    public static final class Chord {
        public int degree;      // 0..6 in the key
        public int quality = -1; // -1 = diatonic, else MAJ/MIN/DIM override
        public int bars = 1;

        public Chord(int degree, int quality, int bars) {
            this.degree = degree;
            this.quality = quality;
            this.bars = bars;
        }

        public Chord copy() { return new Chord(degree, quality, bars); }
    }

    public static int[] scale(boolean minor) { return minor ? MINOR : MAJOR; }

    public static int rootPc(int keyPc, boolean minor, Chord c) {
        return (keyPc + scale(minor)[c.degree]) % 12;
    }

    public static int quality(boolean minor, Chord c) {
        if (c.quality >= 0) return c.quality;
        return (minor ? MINOR_Q : MAJOR_Q)[c.degree];
    }

    public static int[] intervals(int q) {
        if (q == MIN) return new int[]{0, 3, 7};
        if (q == DIM) return new int[]{0, 3, 6};
        return new int[]{0, 4, 7};
    }

    public static int[] chordPcs(int keyPc, boolean minor, Chord c) {
        int root = rootPc(keyPc, minor, c);
        int[] iv = intervals(quality(minor, c));
        int[] out = new int[iv.length];
        for (int i = 0; i < iv.length; i++) out[i] = (root + iv[i]) % 12;
        return out;
    }

    public static String chordName(int keyPc, boolean minor, Chord c) {
        int q = quality(minor, c);
        String suffix = q == MIN ? "m" : (q == DIM ? "dim" : "");
        return NOTE_NAMES[rootPc(keyPc, minor, c)] + suffix;
    }

    public static String roman(boolean minor, Chord c) {
        int q = quality(minor, c);
        String r = ROMAN[c.degree];
        if (q == MIN) return r.toLowerCase();
        if (q == DIM) return r.toLowerCase() + "°";
        return r;
    }

    /** Label of a pitch class as a degree of the key, e.g. "1", "b3", "5". */
    public static String degreeLabel(int keyPc, boolean minor, int pc) {
        int iv = ((pc - keyPc) % 12 + 12) % 12;
        return (minor ? MIN_LABEL : MAJOR_LABEL_REF)[iv];
    }

    private static final String[] MAJOR_LABEL_REF = MAJ_LABEL;

    /** Label of a pitch class as an interval above a chord root, e.g. "1", "b3", "5". */
    public static String intervalLabel(int rootPc, int pc) {
        int iv = ((pc - rootPc) % 12 + 12) % 12;
        return MAJ_LABEL[iv];
    }

    /** Pitch classes allowed in the solo scale: full key scale or its pentatonic. */
    public static boolean[] soloScale(int keyPc, boolean minor, boolean pentatonic) {
        boolean[] set = new boolean[12];
        int[] sc = scale(minor);
        if (pentatonic) {
            for (int d : (minor ? MINOR_PENT : MAJOR_PENT)) set[(keyPc + sc[d]) % 12] = true;
        } else {
            for (int s : sc) set[(keyPc + s) % 12] = true;
        }
        return set;
    }

    /** Guitar-ish voicing as MIDI notes: bass root (E2..D#3), fifth, root, third, fifth above. */
    public static int[] voicing(int keyPc, boolean minor, Chord c) {
        int root = rootPc(keyPc, minor, c);
        int[] iv = intervals(quality(minor, c));
        int bass = 40 + ((root - 4 + 12) % 12);
        return new int[]{bass, bass + iv[2], bass + 12, bass + 12 + iv[1], bass + 12 + iv[2]};
    }

    /** Fret ranges [start, end] for a "position" box of the solo scale; null means whole neck. */
    public static List<int[]> positionWindows(int keyPc, boolean minor, boolean pentatonic, int position, int maxFret) {
        if (position < 0) return null;
        boolean[] set = soloScale(keyPc, minor, pentatonic);
        List<Integer> starts = new ArrayList<>();
        // Start positions: scale notes on the low E string, beginning at the key's tonic.
        int tonicFret = ((keyPc - 4) % 12 + 12) % 12;
        for (int f = tonicFret; f < tonicFret + 12; f++) {
            if (set[(4 + f) % 12]) starts.add(f % 12);
        }
        if (starts.isEmpty()) return null;
        int start = starts.get(position % starts.size());
        int width = pentatonic ? 3 : 4;
        List<int[]> out = new ArrayList<>();
        for (int s = start; s <= maxFret; s += 12) {
            out.add(new int[]{s, Math.min(maxFret, s + width)});
        }
        // Also show the window an octave down if it wraps under fret 12.
        if (start + width > 12 && start - 12 + width >= 0) {
            out.add(new int[]{0, start - 12 + width});
        }
        return out;
    }

    public static int positionCount(boolean pentatonic) { return pentatonic ? 5 : 7; }

    // ---- Progression (de)serialisation ----
    public static String encode(List<Chord> chords) {
        StringBuilder sb = new StringBuilder();
        for (Chord c : chords) {
            if (sb.length() > 0) sb.append(',');
            sb.append(c.degree).append(':').append(c.quality).append(':').append(c.bars);
        }
        return sb.toString();
    }

    public static List<Chord> decode(String s) {
        List<Chord> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        for (String part : s.split(",")) {
            String[] p = part.split(":");
            if (p.length != 3) continue;
            try {
                int d = Integer.parseInt(p[0]);
                int q = Integer.parseInt(p[1]);
                int b = Integer.parseInt(p[2]);
                if (d >= 0 && d < 7 && b > 0 && b <= 16) out.add(new Chord(d, q, b));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    // ---- Presets: degree lists (0-based), 1 bar each unless noted ----
    public static final String[] PRESET_NAMES = {
            "Pop: I – V – vi – IV",
            "50s: I – vi – IV – V",
            "Jazz: ii – V – I",
            "12-bar blues",
            "Rock: I – IV – V – IV",
            "Minor: i – VI – III – VII",
            "Minor: i – iv – v – i",
            "Andalusian: i – VII – VI – V"
    };

    public static List<Chord> preset(int index) {
        List<Chord> out = new ArrayList<>();
        switch (index) {
            case 0: add(out, 0, 4, 5, 3); break;
            case 1: add(out, 0, 5, 3, 4); break;
            case 2: out.add(new Chord(1, -1, 1)); out.add(new Chord(4, -1, 1)); out.add(new Chord(0, -1, 2)); break;
            case 3: add(out, 0, 0, 0, 0, 3, 3, 0, 0, 4, 3, 0, 4); break;
            case 4: add(out, 0, 3, 4, 3); break;
            case 5: add(out, 0, 5, 2, 6); break;
            case 6: add(out, 0, 3, 4, 0); break;
            case 7: add(out, 0, 6, 5); out.add(new Chord(4, MAJ, 1)); break;
            default: break;
        }
        return out;
    }

    private static void add(List<Chord> out, int... degrees) {
        for (int d : degrees) out.add(new Chord(d, -1, 1));
    }
}

package com.david.solotrainer;

import java.util.ArrayList;
import java.util.List;

/** Pure-Java music theory helpers (no Android dependencies). */
public final class MusicTheory {

    private MusicTheory() {}

    public static final String[] NOTE_NAMES = {"C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B"};
    public static final String[] KEY_NAMES = {"C", "C#/Db", "D", "Eb", "E", "F", "F#/Gb", "G", "Ab", "A", "Bb", "B"};

    // ---- Modes (all rotations of the major scale) ----
    public static final int IONIAN = 0, DORIAN = 1, PHRYGIAN = 2, LYDIAN = 3, MIXOLYDIAN = 4, AEOLIAN = 5, LOCRIAN = 6;

    public static final String[] MODE_NAMES = {
            "Ionian (major)", "Dorian", "Phrygian", "Lydian", "Mixolydian", "Aeolian (natural minor)", "Locrian"
    };
    public static final String[] MODE_SHORT = {"major", "Dorian", "Phrygian", "Lydian", "Mixolydian", "minor", "Locrian"};

    private static final int[] MAJOR = {0, 2, 4, 5, 7, 9, 11};
    private static final int[][] MODE_SCALES = new int[7][7];

    static {
        for (int m = 0; m < 7; m++) {
            for (int i = 0; i < 7; i++) {
                MODE_SCALES[m][i] = ((MAJOR[(m + i) % 7] - MAJOR[m]) + 12) % 12;
            }
        }
    }

    public static final int MAJ = 0, MIN = 1, DIM = 2;

    /** Chromatic interval names above a root: 1, b2, 2, b3, 3, 4, b5, 5, b6, 6, b7, 7. */
    private static final String[] INTERVAL_LABEL = {"1", "b2", "2", "b3", "3", "4", "b5", "5", "b6", "6", "b7", "7"};
    /** Accidental to show on a roman numeral, by how far the degree sits from the major-scale degree. */
    private static final String[] ROMAN = {"I", "II", "III", "IV", "V", "VI", "VII"};

    /** Standard tuning, low E to high E, as MIDI notes. */
    public static final int[] TUNING = {40, 45, 50, 55, 59, 64};

    public static final class Chord {
        public int degree;      // 0..6 in the mode
        public int quality = -1; // -1 = diatonic, else MAJ/MIN/DIM override
        public int bars = 1;

        public Chord(int degree, int quality, int bars) {
            this.degree = degree;
            this.quality = quality;
            this.bars = bars;
        }

        public Chord copy() { return new Chord(degree, quality, bars); }
    }

    public static int[] scale(int mode) { return MODE_SCALES[((mode % 7) + 7) % 7]; }

    /** True if the mode has a minor third (Dorian, Phrygian, Aeolian, Locrian). */
    public static boolean isMinorMode(int mode) { return scale(mode)[2] == 3; }

    public static int rootPc(int keyPc, int mode, Chord c) {
        return (keyPc + scale(mode)[c.degree]) % 12;
    }

    /** Diatonic triad quality on a degree of the mode, worked out from the scale itself. */
    public static int diatonicQuality(int mode, int degree) {
        int[] sc = scale(mode);
        int root = sc[degree];
        int third = (sc[(degree + 2) % 7] - root + 12) % 12;
        int fifth = (sc[(degree + 4) % 7] - root + 12) % 12;
        if (third == 4) return MAJ;
        return fifth == 6 ? DIM : MIN;
    }

    public static int quality(int mode, Chord c) {
        if (c.quality >= 0) return c.quality;
        return diatonicQuality(mode, c.degree);
    }

    public static int[] intervals(int q) {
        if (q == MIN) return new int[]{0, 3, 7};
        if (q == DIM) return new int[]{0, 3, 6};
        return new int[]{0, 4, 7};
    }

    public static int[] chordPcs(int keyPc, int mode, Chord c) {
        int root = rootPc(keyPc, mode, c);
        int[] iv = intervals(quality(mode, c));
        int[] out = new int[iv.length];
        for (int i = 0; i < iv.length; i++) out[i] = (root + iv[i]) % 12;
        return out;
    }

    public static String chordName(int keyPc, int mode, Chord c) {
        int q = quality(mode, c);
        String suffix = q == MIN ? "m" : (q == DIM ? "dim" : "");
        return NOTE_NAMES[rootPc(keyPc, mode, c)] + suffix;
    }

    /** Roman numeral measured against the major scale, e.g. bVII in Mixolydian, #IV in Lydian. */
    public static String roman(int mode, Chord c) {
        int q = quality(mode, c);
        int diff = scale(mode)[c.degree] - MAJOR[c.degree];
        String acc = diff < 0 ? "b" : (diff > 0 ? "#" : "");
        String r = ROMAN[c.degree];
        if (q == MIN) r = r.toLowerCase();
        if (q == DIM) r = r.toLowerCase() + "°";
        return acc + r;
    }

    /** Label of a pitch class as a degree of the key (measured from the key root), e.g. "1", "b3", "6". */
    public static String degreeLabel(int keyPc, int mode, int pc) {
        return intervalLabel(keyPc, pc);
    }

    /** Label of a pitch class as an interval above a chord root, e.g. "1", "b3", "5". */
    public static String intervalLabel(int rootPc, int pc) {
        int iv = ((pc - rootPc) % 12 + 12) % 12;
        return INTERVAL_LABEL[iv];
    }

    /**
     * Pitch classes allowed in the solo scale: the full 7-note mode, or a 5-note pentatonic.
     * Major-type modes use the major pentatonic (1 2 3 5 6), minor-type modes the minor
     * pentatonic (1 b3 4 5 b7), and Locrian 1 b3 4 b5 b7.
     */
    public static boolean[] soloScale(int keyPc, int mode, boolean pentatonic) {
        boolean[] set = new boolean[12];
        int[] sc = scale(mode);
        if (pentatonic) {
            int[] degrees = isMinorMode(mode) ? new int[]{0, 2, 3, 4, 6} : new int[]{0, 1, 2, 4, 5};
            for (int d : degrees) set[(keyPc + sc[d]) % 12] = true;
        } else {
            for (int s : sc) set[(keyPc + s) % 12] = true;
        }
        return set;
    }

    /** Power chord name, e.g. "A5". */
    public static String powerName(int keyPc, int mode, Chord c) {
        return NOTE_NAMES[rootPc(keyPc, mode, c)] + "5";
    }

    /** Power chord pitch classes: root and perfect fifth. */
    public static int[] powerPcs(int keyPc, int mode, Chord c) {
        int root = rootPc(keyPc, mode, c);
        return new int[]{root, (root + 7) % 12};
    }

    /** Low power-chord voicing: root (E2..D#3), fifth, octave. */
    public static int[] powerVoicing(int keyPc, int mode, Chord c) {
        int root = rootPc(keyPc, mode, c);
        int bass = 40 + ((root - 4 + 12) % 12);
        return new int[]{bass, bass + 7, bass + 12};
    }

    /** Guitar-ish voicing as MIDI notes: bass root (E2..D#3), fifth, root, third, fifth above. */
    public static int[] voicing(int keyPc, int mode, Chord c) {
        int root = rootPc(keyPc, mode, c);
        int[] iv = intervals(quality(mode, c));
        int bass = 40 + ((root - 4 + 12) % 12);
        return new int[]{bass, bass + iv[2], bass + 12, bass + 12 + iv[1], bass + 12 + iv[2]};
    }

    /** Fret ranges [start, end] for a "position" box of the solo scale; null means whole neck. */
    public static List<int[]> positionWindows(int keyPc, int mode, boolean pentatonic, int position, int maxFret) {
        if (position < 0) return null;
        boolean[] set = soloScale(keyPc, mode, pentatonic);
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

    // ---- Presets: name, mode to switch to (-1 = keep current), degree list ----
    public static final String[] PRESET_NAMES = {
            "Pop: I – V – vi – IV",
            "50s: I – vi – IV – V",
            "Jazz: ii – V – I",
            "12-bar blues",
            "Rock: I – IV – V – IV",
            "Minor: i – bVI – bIII – bVII",
            "Minor: i – iv – v – i",
            "Andalusian: i – bVII – bVI – V",
            "Dorian vamp: i – IV",
            "Dorian: i – bVII – IV – i",
            "Mixolydian: I – bVII – IV – I",
            "Lydian: I – II",
            "Phrygian: i – bII",
            "Aeolian: i – bVI – bVII",
            "Locrian: i° – bII"
    };

    private static final int[] PRESET_MODES = {
            IONIAN, IONIAN, IONIAN, IONIAN, IONIAN, AEOLIAN, AEOLIAN, AEOLIAN,
            DORIAN, DORIAN, MIXOLYDIAN, LYDIAN, PHRYGIAN, AEOLIAN, LOCRIAN
    };

    public static int presetMode(int index) { return PRESET_MODES[index]; }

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
            case 8: out.add(new Chord(0, -1, 2)); out.add(new Chord(3, -1, 2)); break;
            case 9: add(out, 0, 6, 3, 0); break;
            case 10: add(out, 0, 6, 3, 0); break;
            case 11: out.add(new Chord(0, -1, 2)); out.add(new Chord(1, -1, 2)); break;
            case 12: out.add(new Chord(0, -1, 2)); out.add(new Chord(1, -1, 2)); break;
            case 13: out.add(new Chord(0, -1, 2)); add(out, 5, 6); break;
            case 14: out.add(new Chord(0, -1, 2)); out.add(new Chord(1, -1, 2)); break;
            default: break;
        }
        return out;
    }

    private static void add(List<Chord> out, int... degrees) {
        for (int d : degrees) out.add(new Chord(d, -1, 1));
    }
}

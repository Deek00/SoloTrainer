package com.david.solotrainer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    private static final String PREFS = "solo_trainer";
    private static final int MIN_BPM = 40, MAX_BPM = 220;

    private final AudioEngine engine = new AudioEngine();
    private final Handler handler = new Handler(Looper.getMainLooper());

    // state
    private int keyPc = 9;          // A
    private int mode = MusicTheory.AEOLIAN;
    private int bpm = 80;
    private boolean metronome = true;
    private boolean countIn = true;
    private int strumStyle = AudioEngine.STRUM_HALF;
    private boolean metal = false;
    private boolean pentatonic = true;
    private int position = -1;
    private boolean numberFromChord = true;
    private int cueNote = 1;   // 0 off, 1 root, 2 third, 3 fifth
    private int cueBeats = 1;  // how many beats before the change
    private final List<MusicTheory.Chord> chords = new ArrayList<>();
    private int selectedIdx = 0;
    private int playingIdx = -1;
    private int lastBeatShown = -99;
    private boolean playing = false;

    // views
    private TextView nowText, nextText, tempoText;
    private final TextView[] beatDots = new TextView[4];
    private FretboardView fretboard;
    private HorizontalScrollView fretScroll;
    private FlowLayout chipRow, addRow;
    private Button playBtn;
    private Spinner positionSpinner;
    private float dp;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dp = getResources().getDisplayMetrics().density;
        loadState();
        setContentView(buildUi());
        refreshAll();
    }

    // ------------------------------------------------------------------ UI build

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#121212"));
        LinearLayout root = vertical();
        int pad = px(12);
        root.setPadding(pad, pad, pad, px(40));
        scroll.addView(root);

        // --- Now playing panel
        LinearLayout nowRow = horizontal();
        nowRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout nowCol = vertical();
        nowText = text("", 30, Color.WHITE, true);
        nextText = text("", 15, Color.parseColor("#B0BEC5"), false);
        nowCol.addView(nowText);
        nowCol.addView(nextText);
        nowRow.addView(nowCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout dots = horizontal();
        for (int i = 0; i < 4; i++) {
            TextView d = text("●", 26, Color.parseColor("#424242"), false);
            d.setPadding(px(3), 0, px(3), 0);
            beatDots[i] = d;
            dots.addView(d);
        }
        nowRow.addView(dots);
        root.addView(nowRow);

        // --- Fretboard
        fretScroll = new HorizontalScrollView(this);
        fretboard = new FretboardView(this);
        fretScroll.addView(fretboard);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = px(8);
        root.addView(fretScroll, flp);
        root.addView(legend());

        // --- Scale + position
        LinearLayout scaleRow = horizontal();
        scaleRow.setGravity(Gravity.CENTER_VERTICAL);
        Spinner scaleSpinner = spinner(new String[]{"Pentatonic", "Full scale (7 notes)"}, pentatonic ? 0 : 1, i -> {
            boolean p = i == 0;
            if (p == pentatonic) return;
            pentatonic = p;
            position = -1;
            rebuildPositionSpinner();
            refreshFretboard();
        });
        scaleRow.addView(scaleSpinner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        positionSpinner = new Spinner(this);
        scaleRow.addView(positionSpinner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        rebuildPositionSpinner();
        root.addView(scaleRow);

        LinearLayout numRow = horizontal();
        numRow.setGravity(Gravity.CENTER_VERTICAL);
        numRow.addView(text("Numbers: ", 15, Color.WHITE, false));
        Spinner numSpinner = spinner(new String[]{"From the chord playing (chord root = 1)", "From the key (key root = 1)"},
                numberFromChord ? 0 : 1, i -> {
                    boolean fromChord = i == 0;
                    if (fromChord == numberFromChord) return;
                    numberFromChord = fromChord;
                    refreshFretboard();
                });
        numRow.addView(numSpinner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(numRow);

        LinearLayout cueRow = horizontal();
        cueRow.setGravity(Gravity.CENTER_VERTICAL);
        cueRow.addView(text("Flash next: ", 15, Color.WHITE, false));
        Spinner cueSpinner = spinner(new String[]{"Off", "Root", "3rd", "5th"}, cueNote, i -> {
            cueNote = i;
            if (!playing) fretboard.setCue(-1, null);
        });
        cueRow.addView(cueSpinner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Spinner cueTime = spinner(new String[]{"On the last beat", "Last 2 beats"}, cueBeats - 1, i -> cueBeats = i + 1);
        cueRow.addView(cueTime, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(cueRow);

        root.addView(divider());

        // --- Transport
        LinearLayout transport = horizontal();
        transport.setGravity(Gravity.CENTER_VERTICAL);
        playBtn = new Button(this);
        playBtn.setTextSize(18);
        playBtn.setOnClickListener(v -> togglePlay());
        transport.addView(playBtn, new LinearLayout.LayoutParams(px(120), px(56)));
        LinearLayout tempoCol = vertical();
        tempoText = text("", 15, Color.WHITE, true);
        tempoText.setPadding(px(12), 0, 0, 0);
        tempoCol.addView(tempoText);
        SeekBar tempo = new SeekBar(this);
        tempo.setMax(MAX_BPM - MIN_BPM);
        tempo.setProgress(bpm - MIN_BPM);
        tempo.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                bpm = MIN_BPM + p;
                tempoText.setText("Tempo: " + bpm + " BPM");
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { restartIfPlaying(); }
        });
        tempoCol.addView(tempo);
        LinearLayout tempoBtns = horizontal();
        tempoBtns.addView(smallButton("−5", v -> { tempo.setProgress(Math.max(0, tempo.getProgress() - 5)); restartIfPlaying(); }));
        tempoBtns.addView(smallButton("+5", v -> { tempo.setProgress(Math.min(tempo.getMax(), tempo.getProgress() + 5)); restartIfPlaying(); }));
        tempoCol.addView(tempoBtns);
        transport.addView(tempoCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(transport);
        tempoText.setText("Tempo: " + bpm + " BPM");

        // --- Options
        LinearLayout opts = horizontal();
        opts.setGravity(Gravity.CENTER_VERTICAL);
        CheckBox metroBox = new CheckBox(this);
        metroBox.setText("Metronome");
        metroBox.setTextColor(Color.WHITE);
        metroBox.setChecked(metronome);
        metroBox.setOnCheckedChangeListener((b, c) -> { metronome = c; engine.metronomeOn = c; });
        opts.addView(metroBox);
        CheckBox countBox = new CheckBox(this);
        countBox.setText("Count-in");
        countBox.setTextColor(Color.WHITE);
        countBox.setChecked(countIn);
        countBox.setOnCheckedChangeListener((b, c) -> countIn = c);
        opts.addView(countBox);
        root.addView(opts);

        LinearLayout strumRow = horizontal();
        strumRow.setGravity(Gravity.CENTER_VERTICAL);
        strumRow.addView(text("Strum: ", 15, Color.WHITE, false));
        Spinner strumSpinner = spinner(new String[]{"Once per bar", "Beats 1 & 3", "Every beat", "8th-note chugs"}, strumStyle, i -> {
            strumStyle = i;
            engine.strumStyle = i;
        });
        strumRow.addView(strumSpinner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(strumRow);

        root.addView(divider());

        // --- Progression
        LinearLayout progHeader = horizontal();
        progHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView progTitle = text("Progression", 18, Color.WHITE, true);
        progHeader.addView(progTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        progHeader.addView(smallButton("Presets", v -> showPresets()));
        progHeader.addView(smallButton("Clear", v -> {
            chords.clear();
            selectedIdx = 0;
            stopPlayback();
            refreshAll();
        }));
        root.addView(progHeader);

        // --- Key + mode (part of the progression)
        LinearLayout keyRow = horizontal();
        keyRow.setGravity(Gravity.CENTER_VERTICAL);
        keyRow.addView(text("Key: ", 15, Color.WHITE, false));
        Spinner keySpinner = spinner(MusicTheory.KEY_NAMES, keyPc, i -> {
            if (i == keyPc) return;
            keyPc = i;
            onKeyChanged();
        });
        keyRow.addView(keySpinner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2));
        keyRow.addView(text("  Mode: ", 15, Color.WHITE, false));
        Spinner modeSpinner = spinner(MusicTheory.MODE_NAMES, mode, i -> {
            if (i == mode) return;
            mode = i;
            onKeyChanged();
        });
        keyRow.addView(modeSpinner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 5));
        root.addView(keyRow);
        modeSpinnerRef = modeSpinner;

        // --- Sound: clean chords or metal power chords
        LinearLayout soundRow = horizontal();
        soundRow.setGravity(Gravity.CENTER_VERTICAL);
        soundRow.addView(text("Sound: ", 15, Color.WHITE, false));
        Spinner soundSpinner = spinner(new String[]{"Clean strum (full chords)", "Metal (power chords: root + 5th)"}, metal ? 1 : 0, i -> {
            boolean m = i == 1;
            if (m == metal) return;
            metal = m;
            restartIfPlaying();
            refreshAll();
        });
        soundRow.addView(soundSpinner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(soundRow);
        TextView hint = text("Tap a chord to change its length, move or delete it.", 13, Color.parseColor("#9E9E9E"), false);
        root.addView(hint);
        chipRow = new FlowLayout(this);
        chipRow.setPadding(0, px(8), 0, px(8));
        root.addView(chipRow);

        root.addView(text("Add chord:", 15, Color.WHITE, true));
        addRow = new FlowLayout(this);
        addRow.setPadding(0, px(6), 0, px(6));
        root.addView(addRow);

        return scroll;
    }

    private Spinner modeSpinnerRef;

    private View legend() {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        appendDot(sb, FretboardView.COLOR_CHORD_ROOT, "chord root (1)   ");
        appendDot(sb, FretboardView.COLOR_CHORD_TONE, "chord tone   ");
        appendDot(sb, FretboardView.COLOR_TONIC, "key root   ");
        appendDot(sb, FretboardView.COLOR_SCALE, "scale note   ");
        appendDot(sb, FretboardView.COLOR_CUE, "next chord (flashing)");
        TextView t = text("", 13, Color.parseColor("#CFD8DC"), false);
        t.setText(sb);
        t.setPadding(0, px(4), 0, px(2));
        return t;
    }

    private void appendDot(SpannableStringBuilder sb, int color, String label) {
        int start = sb.length();
        sb.append("● ");
        sb.setSpan(new ForegroundColorSpan(color), start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append(label);
    }

    private void rebuildPositionSpinner() {
        int n = MusicTheory.positionCount(pentatonic);
        String[] items = new String[n + 1];
        items[0] = "Whole neck";
        for (int i = 1; i <= n; i++) items[i] = "Position " + i;
        ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        positionSpinner.setOnItemSelectedListener(null);
        positionSpinner.setAdapter(a);
        positionSpinner.setSelection(Math.min(position + 1, n), false);
        positionSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int i, long id) {
                if (i - 1 == position) return;
                position = i - 1;
                refreshFretboard();
                scrollToPosition();
            }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
    }

    private void scrollToPosition() {
        List<int[]> w = MusicTheory.positionWindows(keyPc, mode, pentatonic, position, FretboardView.MAX_FRET);
        if (w == null || w.isEmpty()) return;
        int fret = w.get(0)[0];
        float cell = 54 * dp;
        fretScroll.post(() -> fretScroll.smoothScrollTo((int) Math.max(0, cell * fret - cell), 0));
    }

    // ------------------------------------------------------------------ refresh

    private void refreshAll() {
        rebuildChips();
        rebuildAddButtons();
        refreshFretboard();
        updatePlayButton();
        showBeat(-1);
    }

    private void onKeyChanged() {
        restartIfPlaying();
        position = Math.min(position, MusicTheory.positionCount(pentatonic) - 1);
        refreshAll();
        if (position >= 0) scrollToPosition();
    }

    private int displayIdx() {
        if (playing && playingIdx >= 0) return playingIdx;
        if (chords.isEmpty()) return -1;
        return Math.max(0, Math.min(selectedIdx, chords.size() - 1));
    }

    private void refreshFretboard() {
        fretboard.setKey(keyPc, mode);
        fretboard.setNumberFromChord(numberFromChord);
        fretboard.setScale(pentatonic, position);
        int idx = displayIdx();
        if (idx >= 0) {
            MusicTheory.Chord c = chords.get(idx);
            fretboard.setChord(metal ? MusicTheory.powerPcs(keyPc, mode, c) : MusicTheory.chordPcs(keyPc, mode, c),
                    MusicTheory.rootPc(keyPc, mode, c));
            nowText.setText(name(c) + "   " + MusicTheory.roman(mode, c));
            MusicTheory.Chord n = chords.get((idx + 1) % chords.size());
            nextText.setText("Next: " + name(n) + " (" + MusicTheory.roman(mode, n) + ")"
                    + "    Key: " + keyName());
        } else {
            fretboard.setChord(null, -1);
            nowText.setText(keyName());
            nextText.setText("Add some chords below to build a progression");
        }
        highlightChips();
    }

    private void rebuildChips() {
        chipRow.removeAllViews();
        for (int i = 0; i < chords.size(); i++) {
            final int idx = i;
            MusicTheory.Chord c = chords.get(i);
            TextView chip = text(name(c) + "\n"
                    + MusicTheory.roman(mode, c) + " · " + c.bars + (c.bars == 1 ? " bar" : " bars"), 15, Color.WHITE, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(px(14), px(8), px(14), px(8));
            chip.setMinWidth(px(64));
            chip.setOnClickListener(v -> chipMenu(v, idx));
            chipRow.addView(chip);
        }
        highlightChips();
    }

    private void highlightChips() {
        if (chipRow == null) return;
        int shown = displayIdx();
        for (int i = 0; i < chipRow.getChildCount(); i++) {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(px(10));
            boolean active = i == shown;
            bg.setColor(Color.parseColor(active ? "#4E342E" : "#263238"));
            bg.setStroke(px(active ? 3 : 1), active ? FretboardView.COLOR_CHORD_TONE : Color.parseColor("#455A64"));
            chipRow.getChildAt(i).setBackground(bg);
        }
    }

    private void rebuildAddButtons() {
        addRow.removeAllViews();
        for (int d = 0; d < 7; d++) {
            MusicTheory.Chord c = new MusicTheory.Chord(d, -1, 1);
            addRow.addView(addButton(c));
        }
        if (mode == MusicTheory.AEOLIAN || mode == MusicTheory.DORIAN) {
            // harmonic-minor style major V, very common in minor keys
            addRow.addView(addButton(new MusicTheory.Chord(4, MusicTheory.MAJ, 1)));
        }
    }

    private View addButton(MusicTheory.Chord c) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(name(c) + "\n" + MusicTheory.roman(mode, c));
        b.setTextSize(14);
        b.setMinWidth(px(64));
        b.setOnClickListener(v -> {
            chords.add(c.copy());
            selectedIdx = chords.size() - 1;
            restartIfPlaying();
            rebuildChips();
            refreshFretboard();
        });
        return b;
    }

    private void chipMenu(View anchor, int idx) {
        selectedIdx = idx;
        if (!playing) refreshFretboard();
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, "1 bar");
        m.getMenu().add(0, 2, 1, "2 bars");
        m.getMenu().add(0, 4, 2, "4 bars");
        m.getMenu().add(0, 10, 3, "Move left");
        m.getMenu().add(0, 11, 4, "Move right");
        m.getMenu().add(0, 12, 5, "Duplicate");
        m.getMenu().add(0, 13, 6, "Delete");
        m.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (idx >= chords.size()) return true;
            MusicTheory.Chord c = chords.get(idx);
            if (id <= 4) {
                c.bars = id;
            } else if (id == 10 && idx > 0) {
                chords.remove(idx);
                chords.add(idx - 1, c);
                selectedIdx = idx - 1;
            } else if (id == 11 && idx < chords.size() - 1) {
                chords.remove(idx);
                chords.add(idx + 1, c);
                selectedIdx = idx + 1;
            } else if (id == 12) {
                chords.add(idx + 1, c.copy());
                selectedIdx = idx + 1;
            } else if (id == 13) {
                chords.remove(idx);
                selectedIdx = Math.max(0, idx - 1);
                if (chords.isEmpty()) stopPlayback();
            }
            restartIfPlaying();
            rebuildChips();
            refreshFretboard();
            return true;
        });
        m.show();
    }

    private void showPresets() {
        new AlertDialog.Builder(this)
                .setTitle("Load a progression")
                .setItems(MusicTheory.PRESET_NAMES, (d, which) -> {
                    chords.clear();
                    chords.addAll(MusicTheory.preset(which));
                    selectedIdx = 0;
                    int wantMode = MusicTheory.presetMode(which);
                    if (wantMode != mode) {
                        mode = wantMode;
                        if (modeSpinnerRef != null) modeSpinnerRef.setSelection(mode, false);
                    }
                    restartIfPlaying();
                    refreshAll();
                })
                .show();
    }

    // ------------------------------------------------------------------ playback

    private void togglePlay() {
        if (playing) stopPlayback();
        else startPlayback();
    }

    private void startPlayback() {
        if (chords.isEmpty()) {
            Toast.makeText(this, "Add at least one chord first", Toast.LENGTH_SHORT).show();
            return;
        }
        int n = chords.size();
        int[][] voicings = new int[n][];
        int[] bars = new int[n];
        for (int i = 0; i < n; i++) {
            voicings[i] = metal ? MusicTheory.powerVoicing(keyPc, mode, chords.get(i))
                    : MusicTheory.voicing(keyPc, mode, chords.get(i));
            bars[i] = chords.get(i).bars;
        }
        engine.metronomeOn = metronome;
        engine.strumStyle = strumStyle;
        engine.start(new AudioEngine.Song(bpm, countIn, metal, voicings, bars));
        playing = true;
        playingIdx = -1;
        lastBeatShown = -99;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        updatePlayButton();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    private void stopPlayback() {
        engine.stop();
        playing = false;
        playingIdx = -1;
        handler.removeCallbacks(ticker);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        updatePlayButton();
        showBeat(-1);
        fretboard.setCue(-1, null);
        refreshFretboard();
    }

    private void restartIfPlaying() {
        if (playing) {
            if (chords.isEmpty()) stopPlayback();
            else startPlayback();
        }
    }

    private void updatePlayButton() {
        if (playBtn != null) playBtn.setText(playing ? "■  Stop" : "▶  Play");
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!playing) return;
            AudioEngine.Song s = engine.getSong();
            long frames = engine.playedFrames();
            if (s != null && frames >= 0) {
                double beatPos = frames / s.framesPerBeat();
                long beat = (long) beatPos;
                updateCue(s, beat, beatPos - beat);
                if (beat != lastBeatShown) {
                    lastBeatShown = (int) beat;
                    int[] pos = s.position(beat);
                    if (pos[0] < 0) {
                        nowText.setText("Count-in… " + (pos[2] + 1));
                        showBeat(pos[2]);
                    } else {
                        showBeat(pos[2]);
                        if (pos[0] != playingIdx) {
                            playingIdx = pos[0];
                            refreshFretboard();
                        }
                    }
                }
            }
            handler.postDelayed(this, 20);
        }
    };

    /** Flash the chosen note of the upcoming chord during the last beat(s) before it starts. */
    private void updateCue(AudioEngine.Song s, long beat, double frac) {
        if (cueNote == 0 || chords.isEmpty()) {
            fretboard.setCue(-1, null);
            return;
        }
        int[] pos = s.position(beat);
        int beatsLeft;
        int nextIdx;
        if (pos[0] < 0) {
            beatsLeft = AudioEngine.COUNT_IN_BEATS - pos[1];
            nextIdx = 0;
        } else {
            beatsLeft = s.chordBeats[pos[0]] - pos[1];
            nextIdx = (pos[0] + 1) % s.chordBeats.length;
        }
        if (nextIdx >= chords.size() || beatsLeft > cueBeats) {
            fretboard.setCue(-1, null);
            return;
        }
        boolean on = ((int) (frac * 4)) % 2 == 0; // flashes twice per beat
        if (!on) {
            fretboard.setCue(-1, null);
            return;
        }
        MusicTheory.Chord next = chords.get(nextIdx);
        int[] pcs = MusicTheory.chordPcs(keyPc, mode, next);
        int root = pcs[0];
        int target = pcs[Math.min(cueNote - 1, pcs.length - 1)];
        fretboard.setCue(target, MusicTheory.intervalLabel(root, target));
    }

    private String name(MusicTheory.Chord c) {
        return metal ? MusicTheory.powerName(keyPc, mode, c) : MusicTheory.chordName(keyPc, mode, c);
    }

    private String keyName() {
        return MusicTheory.NOTE_NAMES[keyPc] + " " + MusicTheory.MODE_SHORT[mode];
    }

    private void showBeat(int b) {
        for (int i = 0; i < 4; i++) {
            int col = Color.parseColor("#424242");
            if (i == b) col = i == 0 ? FretboardView.COLOR_CHORD_ROOT : Color.parseColor("#66BB6A");
            if (beatDots[i] != null) beatDots[i].setTextColor(col);
        }
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onStop() {
        super.onStop();
        if (playing) stopPlayback();
        saveState();
    }

    @Override
    protected void onDestroy() {
        engine.stop();
        super.onDestroy();
    }

    private void loadState() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        keyPc = p.getInt("key", 9);
        mode = p.getInt("mode", p.getBoolean("minor", true) ? MusicTheory.AEOLIAN : MusicTheory.IONIAN);
        if (mode < 0 || mode > 6) mode = MusicTheory.AEOLIAN;
        bpm = p.getInt("bpm", 80);
        metronome = p.getBoolean("metronome", true);
        countIn = p.getBoolean("countIn", true);
        strumStyle = p.getInt("strum", AudioEngine.STRUM_HALF);
        if (strumStyle < 0 || strumStyle > AudioEngine.STRUM_EIGHTHS) strumStyle = AudioEngine.STRUM_HALF;
        metal = p.getBoolean("metal", false);
        pentatonic = p.getBoolean("pent", true);
        position = p.getInt("position", -1);
        numberFromChord = p.getBoolean("numChord", true);
        cueNote = p.getInt("cueNote", 1);
        cueBeats = p.getInt("cueBeats", 1);
        chords.clear();
        if (p.contains("prog")) {
            chords.addAll(MusicTheory.decode(p.getString("prog", "")));
        } else {
            chords.addAll(MusicTheory.preset(5)); // i – VI – III – VII in A minor
        }
        if (position >= MusicTheory.positionCount(pentatonic)) position = -1;
    }

    private void saveState() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt("key", keyPc)
                .putInt("mode", mode)
                .putBoolean("metal", metal)
                .putInt("bpm", bpm)
                .putBoolean("metronome", metronome)
                .putBoolean("countIn", countIn)
                .putInt("strum", strumStyle)
                .putBoolean("pent", pentatonic)
                .putInt("position", position)
                .putBoolean("numChord", numberFromChord)
                .putInt("cueNote", cueNote)
                .putInt("cueBeats", cueBeats)
                .putString("prog", MusicTheory.encode(chords))
                .apply();
    }

    // ------------------------------------------------------------------ helpers

    private interface IntListener { void on(int i); }

    private Spinner spinner(String[] items, int selected, IntListener l) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a);
        s.setSelection(selected, false);
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int i, long id) { l.on(i); }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        return s;
    }

    private Button smallButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(14);
        b.setOnClickListener(l);
        return b;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(Color.parseColor("#333333"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(1));
        lp.topMargin = px(10);
        lp.bottomMargin = px(10);
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout vertical() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout horizontal() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    private int px(int dpVal) { return Math.round(dpVal * dp); }
}

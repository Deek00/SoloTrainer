package com.david.solotrainer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

import java.util.List;

/**
 * Draws the neck tab-style (high E on top) with the solo scale marked and every note
 * numbered as a degree of the key. Notes of the chord that is playing are highlighted.
 */
public class FretboardView extends View {

    public static final int MAX_FRET = 15;

    public static final int COLOR_CHORD_ROOT = Color.parseColor("#E53935");
    public static final int COLOR_CHORD_TONE = Color.parseColor("#FB8C00");
    public static final int COLOR_TONIC = Color.parseColor("#1E88E5");
    public static final int COLOR_SCALE = Color.parseColor("#546E7A");
    public static final int COLOR_CUE = Color.parseColor("#00E676");

    private int keyPc = 9;
    private boolean minor = true;
    private boolean pentatonic = true;
    private int position = -1;
    private int[] chordPcs = null;
    private int chordRoot = -1;
    private boolean numberFromChord = true;
    private int cuePc = -1;
    private String cueLabel = null;
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final float density;
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint smallText = new Paint(Paint.ANTI_ALIAS_FLAG);

    public FretboardView(Context ctx) {
        super(ctx);
        density = ctx.getResources().getDisplayMetrics().density;
        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        smallText.setColor(Color.parseColor("#9E9E9E"));
        smallText.setTextAlign(Paint.Align.CENTER);
        smallText.setTextSize(11 * density);
    }

    public void setKey(int keyPc, boolean minor) {
        this.keyPc = keyPc;
        this.minor = minor;
        invalidate();
    }

    public void setScale(boolean pentatonic, int position) {
        this.pentatonic = pentatonic;
        this.position = position;
        invalidate();
    }

    public void setNumberFromChord(boolean fromChord) {
        this.numberFromChord = fromChord;
        invalidate();
    }

    /** Flash a target note of the next chord (pc -1 = no cue). */
    public void setCue(int pc, String label) {
        if (pc == cuePc && (label == null ? cueLabel == null : label.equals(cueLabel))) return;
        this.cuePc = pc;
        this.cueLabel = label;
        invalidate();
    }

    public void setChord(int[] pcs, int root) {
        this.chordPcs = pcs;
        this.chordRoot = root;
        invalidate();
    }

    private float cellW() { return 54 * density; }

    private float rowH() { return 38 * density; }

    private float topPad() { return 22 * density; }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = (int) (cellW() * (MAX_FRET + 1) + 8 * density);
        int h = (int) (topPad() + rowH() * 6 + 6 * density);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas c) {
        float cw = cellW(), rh = rowH(), top = topPad();
        float boardTop = top + rh / 2, boardBottom = top + rh * 5.5f;
        float nutX = cw;
        float right = cw * (MAX_FRET + 1);

        // board
        fillPaint.setColor(Color.parseColor("#2B2118"));
        c.drawRect(nutX, boardTop - rh * 0.4f, right, boardBottom + rh * 0.4f, fillPaint);

        // position window shading
        List<int[]> windows = MusicTheory.positionWindows(keyPc, minor, pentatonic, position, MAX_FRET);
        if (windows != null) {
            fillPaint.setColor(Color.parseColor("#3D3326"));
            for (int[] w : windows) {
                float x0 = w[0] == 0 ? 0 : cw * w[0];
                float x1 = cw * (w[1] + 1);
                c.drawRect(x0, boardTop - rh * 0.45f, x1, boardBottom + rh * 0.45f, fillPaint);
            }
        }

        // inlays
        fillPaint.setColor(Color.parseColor("#6D5D4B"));
        int[] inlays = {3, 5, 7, 9, 15};
        float midY = (boardTop + boardBottom) / 2;
        for (int f : inlays) c.drawCircle(cw * f + cw / 2, midY, 5 * density, fillPaint);
        c.drawCircle(cw * 12 + cw / 2, midY - rh, 5 * density, fillPaint);
        c.drawCircle(cw * 12 + cw / 2, midY + rh, 5 * density, fillPaint);

        // fret numbers
        for (int f = 0; f <= MAX_FRET; f++) {
            c.drawText(String.valueOf(f), cw * f + cw / 2, top - 6 * density, smallText);
        }

        // frets
        linePaint.setColor(Color.parseColor("#B0B0B0"));
        linePaint.setStrokeWidth(2 * density);
        for (int f = 1; f <= MAX_FRET; f++) {
            float x = cw * (f + 1);
            c.drawLine(x, boardTop - rh * 0.4f, x, boardBottom + rh * 0.4f, linePaint);
        }
        linePaint.setColor(Color.parseColor("#EEEEEE"));
        linePaint.setStrokeWidth(5 * density);
        c.drawLine(nutX, boardTop - rh * 0.4f, nutX, boardBottom + rh * 0.4f, linePaint);

        // strings (row 0 = high E)
        linePaint.setColor(Color.parseColor("#D7CCC8"));
        for (int row = 0; row < 6; row++) {
            float y = top + rh * row + rh / 2;
            linePaint.setStrokeWidth((1 + row * 0.35f) * density);
            c.drawLine(cw * 0.5f, y, right, y, linePaint);
        }

        // notes
        boolean[] scale = MusicTheory.soloScale(keyPc, minor, pentatonic);
        boolean[] chord = new boolean[12];
        if (chordPcs != null) for (int p : chordPcs) chord[p] = true;
        float radius = Math.min(cw, rh) * 0.40f;
        textPaint.setTextSize(radius * 0.95f);
        for (int row = 0; row < 6; row++) {
            int open = MusicTheory.TUNING[5 - row];
            float y = top + rh * row + rh / 2;
            for (int f = 0; f <= MAX_FRET; f++) {
                int pc = (open + f) % 12;
                boolean inChord = chord[pc];
                boolean isCue = pc == cuePc;
                if (!scale[pc] && !inChord && !isCue) continue;
                boolean inWindow = windows == null || inWindows(windows, f);
                int col;
                if (isCue) col = COLOR_CUE;
                else if (pc == chordRoot) col = COLOR_CHORD_ROOT;
                else if (inChord) col = COLOR_CHORD_TONE;
                else if (pc == keyPc) col = COLOR_TONIC;
                else col = COLOR_SCALE;
                int alpha = inWindow ? 255 : 55;
                float x = cw * f + cw / 2;
                fillPaint.setColor(col);
                fillPaint.setAlpha(alpha);
                c.drawCircle(x, y, radius, fillPaint);
                if (isCue) {
                    ringPaint.setStyle(Paint.Style.STROKE);
                    ringPaint.setStrokeWidth(3 * density);
                    ringPaint.setColor(Color.WHITE);
                    ringPaint.setAlpha(alpha);
                    c.drawCircle(x, y, radius + 2 * density, ringPaint);
                } else if (!scale[pc]) {
                    // chord tone outside the solo scale: hollow ring look
                    fillPaint.setColor(Color.parseColor("#2B2118"));
                    fillPaint.setAlpha(alpha);
                    c.drawCircle(x, y, radius * 0.72f, fillPaint);
                }
                textPaint.setAlpha(alpha);
                String label = isCue && cueLabel != null ? cueLabel
                        : (numberFromChord && chordRoot >= 0)
                        ? MusicTheory.intervalLabel(chordRoot, pc)
                        : MusicTheory.degreeLabel(keyPc, minor, pc);
                c.drawText(label, x, y + textPaint.getTextSize() * 0.35f, textPaint);
            }
        }
        fillPaint.setAlpha(255);
        textPaint.setAlpha(255);
    }

    private static boolean inWindows(List<int[]> windows, int fret) {
        for (int[] w : windows) if (fret >= w[0] && fret <= w[1]) return true;
        return false;
    }
}

package io.github.bulixengine.benchmark.engine_comparison;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.bulixengine.core.l1_base.raster.Pixmap;

import java.util.ArrayList;
import java.util.List;

/**
 * 表示の照合の 1 回の走りの記録（計画書 BX-353）。本エンジン（{@link CoreCheck}）と Chrome（{@code chrome-check.js}）が同じ形の JSON を 1 行
 * （{@code CHECK {…}}）で書き、{@link DisplayCheck} が比べる。時間は測らない。欄を足すときは両側を同時に直す（{@code BenchScenariosTest}）。
 */
public final class CheckRecord {
    public int schema = TrialRecord.SCHEMA;
    /** {@code core} か {@code chrome}。 */
    public String side = "";
    public String scenario = "";
    public TrialRecord.Env env = new TrialRecord.Env();
    public String docHash = "";
    /** ページから見える寸法と倍率（{@code innerWidth}・{@code innerHeight}・{@code devicePixelRatio}）。 */
    public int width;
    public int height;
    public float dpr;
    /** 当てた入力の数と、反映された入力の数（{@link TrialRecord.Work#reflected} と同じ数え方。何もしない場面は -1）。 */
    public int inputs;
    public int reflected = -1;
    /** 矩形を読んだ要素のセレクタ（{@link BenchScenario.Check#rects} の順）。 */
    public List<String> rects = new ArrayList<>();
    /** 升の一辺（CSS px）と、横・縦の升の数。 */
    public int cellPx;
    public int cols;
    public int rows;
    public List<Point> points = new ArrayList<>();

    /** 1 つの記録したフレーム。 */
    public static final class Point {
        /** 入力の番号（開く場面は 0）。 */
        public int k;
        /** 要素ごとの {x, y, w, h}（CSS px。{@link #rects} の順）。 */
        public float[][] rects = new float[0][];
        /** 升ごとの平均の色（白の上に重ねた {@code 0xRRGGBB}。行ごとに左から）。 */
        public int[] cells = new int[0];
    }

    /**
     * 面の画素（事前乗算の ARGB・装置の画素）を、CSS px で {@code cellPx} 四方の升の平均の色にする（白の上に重ねる。Chrome 側の
     * {@code chrome-check.js} の {@code cellsOf} と同じ式: 升の範囲は {@code floor(c × cellPx × dpr)} から次の升の始まりまで、面の外は数えない）。
     */
    static int[] cells(Pixmap pm, float dpr, int cssW, int cssH, int cellPx) {
        int cols = cols(cssW, cellPx), rows = cols(cssH, cellPx);
        int[] out = new int[cols * rows];
        int[] px = pm.pixels();
        for (int cy = 0; cy < rows; cy++) {
            int y0 = (int) Math.floor(cy * cellPx * dpr), y1 = Math.min(pm.height(), (int) Math.floor((cy + 1) * cellPx * dpr));
            for (int cx = 0; cx < cols; cx++) {
                int x0 = (int) Math.floor(cx * cellPx * dpr), x1 = Math.min(pm.width(), (int) Math.floor((cx + 1) * cellPx * dpr));
                long r = 0, g = 0, b = 0, n = 0;
                for (int y = y0; y < y1; y++) {
                    for (int x = x0; x < x1; x++) {
                        int p = px[y * pm.width() + x], under = 255 - (p >>> 24);
                        r += ((p >> 16) & 0xff) + under;
                        g += ((p >> 8) & 0xff) + under;
                        b += (p & 0xff) + under;
                        n++;
                    }
                }
                out[cy * cols + cx] = n == 0 ? 0xffffff : (int) (Math.min(255, r / n) << 16 | Math.min(255, g / n) << 8 | Math.min(255, b / n));
            }
        }
        return out;
    }

    static int cols(int css, int cellPx) {
        return (css + cellPx - 1) / cellPx;
    }

    private static final Gson GSON = new GsonBuilder().serializeSpecialFloatingPointValues().disableHtmlEscaping().create();

    /** 1 行の JSON。 */
    public String toJson() {
        return GSON.toJson(this);
    }

    /** 1 行の JSON から読む。 */
    public static CheckRecord parse(String line) {
        CheckRecord r = GSON.fromJson(line, CheckRecord.class);
        if (r.env == null) r.env = new TrialRecord.Env();
        if (r.rects == null) r.rects = new ArrayList<>();
        if (r.points == null) r.points = new ArrayList<>();
        return r;
    }
}

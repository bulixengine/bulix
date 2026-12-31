package io.github.bulixengine.core.l4_paint.software_renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.PaintCostProbe;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.PaintTally.Unit;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * 描画の素因数（{@code docs/COVERAGE.html} §2）: CSS の機能が画面に載るときに書く画素の数を、描く前に px から式で求められることを確かめる。
 *
 * <p>各機能について、箱の寸法 {@code w × h}（整数の px・整数の位置・等倍）と値から、描くときの単位（{@link Unit}）ごとの画素の数を
 * 式で予測し、ソフトウェア描画で数えた値（{@code PaintTally}。何も無い文書の分を引く）と<b>完全に</b>一致することを見る。寸法と値は
 * 固定の種の乱数で選ぶ。式が外れたら、式か描画のどちらかが変わった（文書の式を直す）。</p>
 */
class PaintCostFormulaTest {
    static int pos(int x) { return Math.max(0, x); }

    /** 角丸の内側（行ごとに埋める領域）が四隅で欠ける画素の数。半径 {@code r} だけで決まる（形の値 {@code Ring} の円の角の行ごとの区間の規則を閉じた式にしたもの）。 */
    static long cornerLoss(int r) {
        double e = 0.503; // 被覆率 1 と言える内側の余白（0.5 画素＋丸めの余裕。Ring.margin）
        long lost = 0;
        for (int j = 1; j + 0.5 < r; j++) {
            double dyc = r - (j + 0.5), rd = r - e;
            double xl = Math.max(e, r - Math.sqrt(rd * rd - dyc * dyc));
            lost += (long) Math.ceil(xl + 1e-3 - 0.5) - 1;
        }
        return 4 * lost;
    }

    static Map<Unit, Long> m(Object... kv) {
        Map<Unit, Long> out = new EnumMap<>(Unit.class);
        for (int i = 0; i < kv.length; i += 2) {
            long v = ((Number) kv[i + 1]).longValue();
            if (v != 0) out.merge((Unit) kv[i], v, Long::sum);
        }
        return out;
    }

    /**
     * 上下の縁の 1 行のうち、値が一定なので 2 点だけ評価して埋める画素（BX-401）: 幅 w から両端の角（半径 r）と 2 画素ずつを除き、中心の上の
     * 画素（w が奇数なら 3、偶数なら 4）も除く。除く前が 6 画素に満たなければ 0。
     */
    static long flat(int w, int r) {
        int n = w - 2 * (r + 2);
        return n < 6 ? 0 : n - (w % 2 == 0 ? 4 : 3);
    }

    /** 背景（単色・円の角の半径 r）: 1 命令。内側は行ごとに埋める。縁の 2px の帯のうち、上下の直線の部分は埋め（箱の外の行は飛ばす）、残りを画素ごとに評価する。 */
    static Map<Unit, Long> fill(int w, int h, int r) {
        long row = (long) pos(w - 2) * pos(h - 2) - cornerLoss(r) + Math.min(h, 2) * flat(w, r), skip = 2 * flat(w, r);
        return m(Unit.FILL_ROW, row, Unit.FILL_SKIPPED, skip, Unit.FILL_SHADED, (long) (w + 2) * (h + 2) - row - skip);
    }

    /** 輪の縁の行（{@link #flat} の幅 n）: 外の縁の上下 2 行ずつと穴の縁の上下 2 行ずつ。輪の側の行は埋め、外と穴の側の行は飛ばす（幅 1px の輪では輪の側が 1 行）。 */
    static long ringFlatRows(int b) { return 2L * Math.min(b, 2); }

    static void add(Map<Unit, Long> to, Map<Unit, Long> from) { from.forEach((u, v) -> to.merge(u, v, Long::sum)); }

    /** 実線の枠線（4 辺とも幅 b）・輪郭線: 4 命令（上下は外形の幅、左右は外形の高さ）。どれも角の無い塗り {@link #fill}。 */
    static Map<Unit, Long> border(int w, int h, int b) {
        Map<Unit, Long> out = new EnumMap<>(Unit.class);
        for (int i = 0; i < 2; i++) {
            add(out, fill(w + 2 * b, b, 0));
            add(out, fill(b, h + 2 * b, 0));
        }
        return out;
    }

    /**
     * 角丸の枠線（外の半径 r、幅 b）: 1 命令（形の値の輪。BX-253）。輪の行ごとの区間 {@link #ringRows} を埋め、内側（半径 r−b の角丸）を飛ばす。
     */
    static Map<Unit, Long> ring(int w, int h, int b, int r) {
        long area = (long) (w + 2 * b + 2) * (h + 2 * b + 2);
        long flat = flat(w + 2 * b, r);
        long row = ringRows(w, h, b, r) + ringFlatRows(b) * flat;
        long skip = (long) pos(w - 2) * pos(h - 2) - cornerLoss(pos(r - b)) + 4 * flat;
        return m(Unit.FILL_ROW, row, Unit.FILL_SKIPPED, skip, Unit.FILL_SHADED, area - row - skip);
    }

    /**
     * 角丸の枠線（4 辺とも幅 b・同じ色、外の半径 r、内の半径 r−b。整数の位置・等倍）の行ごとに埋める画素の数。4 辺が同じ色なので単色の輪:
     * 外形 W = w+2b・H = h+2b の行 {@code ly = y + 0.5} ごとに、外の角丸の被覆率 1 の内側（縁と円から余白 e = 0.503 内側）から、穴の縁が届く
     * 範囲（内の角丸の縁と円から e 外側）を抜いた区間。区間の両端から 1e-3 内側に中心がある画素を数える。
     */
    static long ringRows(int w, int h, int b, int r) {
        double e = 0.5f + 3e-3f, W = w + 2.0 * b, H = h + 2.0 * b;
        long n = 0;
        for (int y = 0; y < H; y++) {
            double ly = y + 0.5;
            double[] core = circleSpan(0, 0, W, H, r, ly, -e);
            if (core == null) continue;
            double[] reach = circleSpan(b, b, W - b, H - b, r - b, ly, e);
            if (reach == null) { n += count(core[0], core[1]); continue; }
            n += count(core[0], Math.min(core[1], reach[0])) + count(Math.max(core[0], reach[1]), core[1]);
        }
        return n;
    }

    /** 区間 {@code [lo, hi]} の両端から 1e-3 内側に中心がある画素の数。 */
    static long count(double lo, double hi) {
        if (!(hi > lo)) return 0;
        return Math.max(0, (long) Math.floor(hi - 1e-3 - 0.5) + 1 - (long) Math.ceil(lo + 1e-3 - 0.5));
    }

    /**
     * 円の角（半径 r）の角丸矩形の行 {@code ly} の区間。{@code g < 0} なら縁から −g 内側（被覆率 1）、{@code g > 0} なら縁から g 外側
     * （被覆率が 0 でない所）。無ければ null。
     */
    static double[] circleSpan(double x0, double y0, double x1, double y1, double r, double ly, double g) {
        if (g < 0 ? ly < y0 - g || ly > y1 + g : ly <= y0 - g || ly >= y1 + g) return null;
        double xl = x0 - g, xr = x1 + g, cy = ly < (y0 + y1) / 2 ? y0 + r : y1 - r;
        boolean corner = ly < (y0 + y1) / 2 ? ly < y0 + r : ly > y1 - r;
        if (r > (g < 0 ? -g : 0) && corner) {
            double rd = r + g, q = rd * rd - (ly - cy) * (ly - cy);
            if (q < 0) return g < 0 ? null : new double[]{x0 + r, x1 - r};
            xl = x0 + r - Math.sqrt(q);
            xr = x1 - r + Math.sqrt(q);
            if (g < 0) { xl = Math.max(xl, x0 - g); xr = Math.min(xr, x1 + g); }
        }
        return xl <= xr ? new double[]{xl, xr} : null;
    }

    /** 外の影（ぼかし s、広がり 0）＋背景: 影は箱を 1.5s 広げた範囲の 1 命令で、箱の内側を飛ばす。 */
    static Map<Unit, Long> shadow(int w, int h, int s) {
        int e = (int) Math.ceil(1.5 * s);
        long area = (long) (w + 2 * e) * (h + 2 * e), hole = (long) pos(w - 2) * pos(h - 2);
        Map<Unit, Long> out = fill(w, h, 0);
        out.merge(Unit.FILL_SKIPPED, hole, Long::sum);
        out.merge(Unit.FILL_SHADED, area - hole, Long::sum);
        return out;
    }

    /**
     * 広がりだけの影（sp）＋背景: 影は箱を sp 広げた矩形から箱を抜いた輪の 1 命令。箱の内側は飛ばし、輪の上下の帯（外形の幅）と
     * 左右の帯（箱の高さ＋2）の内側と、縁の行の直線の部分を埋め、影の縁と箱の縁の残りだけを評価する。
     */
    static Map<Unit, Long> spread(int w, int h, int sp) {
        Map<Unit, Long> out = fill(w, h, 0);
        long W = w + 2L * sp, H = h + 2L * sp, area = (W + 2) * (H + 2);
        long flat = flat(w, 0), row = 2L * pos(sp - 2) * (W + h) + ringFlatRows(sp) * flat, skip = (long) pos(w - 2) * pos(h - 2) + 4 * flat;
        out.merge(Unit.FILL_ROW, row, Long::sum);
        out.merge(Unit.FILL_SKIPPED, skip, Long::sum);
        out.merge(Unit.FILL_SHADED, area - row - skip, Long::sum);
        return out;
    }

    /** filter: blur(σ)（σ は 12 未満の整数）＋背景: 層を作り、ぼかしは描いた範囲を 3σ 広げて親へ重ねる（BX-302 ②。以前は余白の 1 を足した）。 */
    static Map<Unit, Long> blur(int w, int h, int sigma) {
        Map<Unit, Long> out = fill(w, h, 0);
        out.put(Unit.FILTER, (long) (w + 2) * (h + 2));
        out.put(Unit.LAYER, (long) (w + 2 + 6 * sigma) * (h + 2 + 6 * sigma));
        return out;
    }

    /** 層を作る効果（clip-path・mix-blend-mode・mask）＋背景: 層の描いた範囲 (w+2)(h+2) を効果ごとに 1 回、重ねるのに 1 回。 */
    static Map<Unit, Long> layered(int w, int h, Unit... effects) {
        Map<Unit, Long> out = fill(w, h, 0);
        long a = (long) (w + 2) * (h + 2);
        out.put(Unit.LAYER, a);
        for (Unit u : effects) out.merge(u, a, Long::sum);
        return out;
    }

    /**
     * 回転（θ 度、中心が軸）した背景: 範囲は (w+2)×(h+2) を回した外接矩形。そのうち、画素の正方形が (w+2)×(h+2) を回した四角形
     * （描く範囲）に触れない外接矩形の隅は飛ばし（BX-270）、内側の矩形 [e, w−e]×[e, h−e]（e = 0.503。角丸の領域の余白）を回した四角形に
     * 中心が入る画素は行ごとに埋め、残り（縁の帯。周 × 約 2px）を評価する。
     */
    static Map<Unit, Long> rotated(int x, int y, int w, int h, double deg) {
        long a = rotatedBounds(x, y, w, h, deg), touched = rotatedTouched(x, y, w, h, deg);
        long row = rotatedInterior(x, y, w, h, deg);
        return m(Unit.FILL_ROW, row, Unit.FILL_SKIPPED, a - touched, Unit.FILL_SHADED, touched - row);
    }

    /** 回転したグラデーション: 描く範囲に触れる画素だけが GRADIENT、外接矩形の隅は飛ばす（BX-270）。 */
    static Map<Unit, Long> rotatedGradient(int x, int y, int w, int h, double deg) {
        long a = rotatedBounds(x, y, w, h, deg), touched = rotatedTouched(x, y, w, h, deg);
        return m(Unit.GRADIENT, touched, Unit.FILL_SKIPPED, a - touched);
    }

    /** (w+2)×(h+2) を中心で θ 度回した四角形の頂点（x, y を 4 つ。順に回る）。 */
    static double[] rotatedQuad(int x, int y, int w, int h, double deg) {
        double t = Math.toRadians(deg), cx = x + w / 2.0, cy = y + h / 2.0;
        double[][] local = {{-1, -1}, {w + 1, -1}, {w + 1, h + 1}, {-1, h + 1}};
        double[] q = new double[8];
        for (int i = 0; i < 4; i++) {
            double lx = local[i][0] - w / 2.0, ly = local[i][1] - h / 2.0;
            q[2 * i] = cx + lx * Math.cos(t) - ly * Math.sin(t);
            q[2 * i + 1] = cy + lx * Math.sin(t) + ly * Math.cos(t);
        }
        return q;
    }

    /** 回した四角形の外接矩形（床・天井）の画素の数。 */
    static long rotatedBounds(int x, int y, int w, int h, double deg) {
        double[] q = rotatedQuad(x, y, w, h, deg);
        double x0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y0 = Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            x0 = Math.min(x0, q[2 * i]); x1 = Math.max(x1, q[2 * i]); y0 = Math.min(y0, q[2 * i + 1]); y1 = Math.max(y1, q[2 * i + 1]);
        }
        return (long) (Math.ceil(x1 - 1e-6) - Math.floor(x0 + 1e-6)) * (long) (Math.ceil(y1 - 1e-6) - Math.floor(y0 + 1e-6));
    }

    /**
     * 画素の正方形が回した四角形に触れる画素の数。行 {@code py} ごとに、四角形を帯 {@code [py, py+1]}（上下に 1e-4 の余裕）で切った多角形
     * （Sutherland–Hodgman）の x の範囲 {@code [lo, hi]} を求め、{@code ⌊lo−1e-4⌋ ≤ px ≤ ⌊hi+1e-4⌋} の画素を数える（外接矩形の中に限る）。
     */
    static long rotatedTouched(int x, int y, int w, int h, double deg) {
        double[] q = rotatedQuad(x, y, w, h, deg);
        double x0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y0 = Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            x0 = Math.min(x0, q[2 * i]); x1 = Math.max(x1, q[2 * i]); y0 = Math.min(y0, q[2 * i + 1]); y1 = Math.max(y1, q[2 * i + 1]);
        }
        long bx0 = (long) Math.floor(x0 + 1e-6), bx1 = (long) Math.ceil(x1 - 1e-6);
        long n = 0;
        for (long py = (long) Math.floor(y0 + 1e-6); py < (long) Math.ceil(y1 - 1e-6); py++) {
            List<double[]> poly = new ArrayList<>();
            for (int i = 0; i < 4; i++) poly.add(new double[]{q[2 * i], q[2 * i + 1]});
            poly = clipY(poly, py - 1e-4, true);
            poly = clipY(poly, py + 1 + 1e-4, false);
            if (poly.isEmpty()) continue;
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (double[] v : poly) { lo = Math.min(lo, v[0]); hi = Math.max(hi, v[0]); }
            long a = Math.max(bx0, (long) Math.floor(lo - 1e-4)), b = Math.min(bx1, (long) Math.floor(hi + 1e-4) + 1);
            n += Math.max(0, b - a);
        }
        return n;
    }

    /** 多角形を半平面 {@code y ≥ line}（{@code keepAbove}）または {@code y ≤ line} で切る。 */
    static List<double[]> clipY(List<double[]> poly, double line, boolean keepAbove) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < poly.size(); i++) {
            double[] a = poly.get(i), b = poly.get((i + 1) % poly.size());
            boolean ina = keepAbove ? a[1] >= line : a[1] <= line, inb = keepAbove ? b[1] >= line : b[1] <= line;
            if (ina) out.add(a);
            if (ina != inb) {
                double t = (line - a[1]) / (b[1] - a[1]);
                out.add(new double[]{a[0] + t * (b[0] - a[0]), line});
            }
        }
        return out;
    }

    /**
     * 回した内側の矩形に中心が入る画素の数。行 {@code py + 0.5} ごとに、局所の座標 {@code u = c(px−cx) + s(py−cy) + w/2}・
     * {@code v = −s(px−cx) + c(py−cy) + h/2} の 4 つの半平面 {@code e ≤ u ≤ w−e}・{@code e ≤ v ≤ h−e} を満たす px の区間を解き、
     * 両端から 1e-3 内側に中心がある画素を数える（描画器は四角形の辺と行の交点で同じ区間を求める）。
     */
    static long rotatedInterior(int x, int y, int w, int h, double deg) {
        double t = Math.toRadians(deg), c = Math.cos(t), s = Math.sin(t), cx = x + w / 2.0, cy = y + h / 2.0;
        float e = 0.5f + 1e-3f + 2e-3f;
        long n = 0;
        for (int py = y - w - h; py < y + 2 * (w + h); py++) {
            double dy = py + 0.5, lo = -Double.MAX_VALUE, hi = Double.MAX_VALUE;
            double[][] cons = {{c, s * (dy - cy) + w / 2.0 - c * cx, w}, {-s, c * (dy - cy) + h / 2.0 + s * cx, h}}; // 係数・定数・幅
            for (double[] k : cons) {
                double a0 = (e - k[1]) / k[0], a1 = (k[2] - e - k[1]) / k[0];
                lo = Math.max(lo, Math.min(a0, a1)); hi = Math.min(hi, Math.max(a0, a1));
            }
            lo += 1e-3; hi -= 1e-3;
            if (hi < lo) continue;
            n += Math.max(0, (long) Math.floor(hi - 0.5) + 1 - (long) Math.ceil(lo - 0.5));
        }
        return n;
    }

    record Check(String name, String css, int w, int h, Map<Unit, Long> expect) {}

    static List<Check> checks() {
        Random rnd = new Random(20261202);
        List<Check> l = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            int w = 30 + rnd.nextInt(250), h = 30 + rnd.nextInt(120);
            int r = 2 + rnd.nextInt(Math.min(w, h) / 2 - 2), b = 1 + rnd.nextInt(12), s = 2 * (1 + rnd.nextInt(12)), sg = 1 + rnd.nextInt(11);
            int rr = Math.max(b + 1, Math.min(r, 14)), deg = 5 + rnd.nextInt(80);
            l.add(new Check("背景", "background:#c03", w, h, fill(w, h, 0)));
            l.add(new Check("グラデーション", "background:linear-gradient(#c03,#36c)", w, h, m(Unit.GRADIENT, (long) (w + 2) * (h + 2))));
            l.add(new Check("角丸 r=" + r, "background:#c03;border-radius:" + r + "px", w, h, fill(w, h, r)));
            l.add(new Check("枠線 b=" + b, "border:" + b + "px solid #36c", w, h, border(w, h, b)));
            l.add(new Check("輪郭線 o=" + b, "outline:" + b + "px solid #36c", w, h, border(w, h, b)));
            l.add(new Check("角丸の枠線 b=" + b + " r=" + rr, "border:" + b + "px solid #36c;border-radius:" + rr + "px", w, h, ring(w, h, b, rr)));
            l.add(new Check("影 s=" + s, "background:#c03;box-shadow:0 0 " + s + "px #000", w, h, shadow(w, h, s)));
            l.add(new Check("広がり sp=" + b, "background:#c03;box-shadow:0 0 0 " + b + "px #000", w, h, spread(w, h, b)));
            l.add(new Check("単体の opacity", "background:#c03;opacity:.5", w, h, fill(w, h, 0)));
            l.add(new Check("blur σ=" + sg, "background:#c03;filter:blur(" + sg + "px)", w, h, blur(w, h, sg)));
            l.add(new Check("clip-path", "background:#c03;clip-path:circle(40%)", w, h, layered(w, h, Unit.CLIP)));
            l.add(new Check("mix-blend-mode", "background:#c03;mix-blend-mode:multiply", w, h, layered(w, h)));
            Map<Unit, Long> mask = layered(w, h, Unit.MASK);
            mask.put(Unit.GRADIENT, (long) (w + 2) * (h + 2)); // マスクの画像（グラデーション）を別の層に描く
            l.add(new Check("mask-image", "background:#c03;mask-image:linear-gradient(#000,transparent)", w, h, mask));
            l.add(new Check("回転 " + deg + "°", "background:#c03;transform:rotate(" + deg + "deg)", w, h, rotated(100, 100, w, h, deg)));
            l.add(new Check("回転したグラデーション " + deg + "°", "background:linear-gradient(#c03,#36c);transform:rotate(" + deg + "deg)", w, h,
                    rotatedGradient(100, 100, w, h, deg)));
        }
        return l;
    }

    @Test
    void pixelCountsFollowTheFormulas() throws IOException {
        StringBuilder tsv = new StringBuilder("feature\tw\th\tunit\texpected\tmeasured\n");
        List<String> bad = new ArrayList<>();
        for (Check c : checks()) {
            String html = PaintCostProbe.doc("<div style=\"position:absolute;left:100px;top:100px;width:" + c.w + "px;height:" + c.h + "px;"
                    + c.css + "\"></div>");
            Map<Unit, Long> got = new EnumMap<>(Unit.class);
            PaintCostProbe.measure(html).forEach((u, v) -> { if (v.pixels() != 0) got.put(u, v.pixels()); });
            for (Unit u : Unit.values()) {
                long e = c.expect.getOrDefault(u, 0L), g = got.getOrDefault(u, 0L);
                if (e != 0 || g != 0) tsv.append(c.name).append('\t').append(c.w).append('\t').append(c.h).append('\t').append(u)
                        .append('\t').append(e).append('\t').append(g).append('\n');
            }
            if (!got.equals(c.expect)) bad.add(c.name + " " + c.w + "x" + c.h + ": 式 " + c.expect + " / 実測 " + got);
        }
        Path out = Path.of("build/paint-cost/formulas.tsv");
        Files.createDirectories(out.getParent());
        Files.writeString(out, tsv);
        assertEquals(List.of(), bad, "式と描画の画素の数が違う（docs/COVERAGE.html §2 の式を直す）");
    }

    @Test
    void textCostsOneGlyphCommandPerVisibleCharacter() {
        for (String s : new String[]{"x", "Hamburgefonts", "a b  c"}) {
            long glyphs = s.chars().filter(ch -> ch != ' ').count();
            var got = PaintCostProbe.measure(PaintCostProbe.doc("<div style=\"position:absolute;left:100px;top:100px;white-space:pre\">" + s + "</div>"));
            assertEquals(glyphs, got.get(Unit.GLYPH).ops(), "字形の命令の数は見える字の数: " + s);
        }
    }
}

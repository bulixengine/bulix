package io.github.bulixengine.core.paint.model;

import io.github.bulixengine.core.css.CssGradient.ColorStop;
import io.github.bulixengine.core.css.CssGradient.ConicGradient;
import io.github.bulixengine.core.css.CssGradient.Extent;
import io.github.bulixengine.core.css.Gradient;
import io.github.bulixengine.core.css.CssGradient.Interpolation;
import io.github.bulixengine.core.css.CssGradient.LinearGradient;
import io.github.bulixengine.core.css.CssGradient.RadialGradient;
import io.github.bulixengine.core.css.LayerPositions;
import io.github.bulixengine.core.raster.Pixmap;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleToIntFunction;

/**
 * CSS のグラデーション（CSS Images 3 / 4）を描く形に直す: 宣言を読んだときに型にした値（{@link io.github.bulixengine.core.css.CssGradient}。
 * {@code ImageLayers} が層ごとに持つ）の停止点の位置・半径・中心を箱の寸法で解き、シェーダーの区間 {@link ShaderGradient} にする。
 * 字句は読まない（M9-3B ②。以前はここで層の書き方を読み、プロセスに 1 つの表 {@code PARSE_CACHE} に覚えていた）。
 *
 * 何が壊れていたか: 以前は {@code linear-gradient()} だけを文字列の分割で読み、{@code radial-gradient()} /
 * {@code conic-gradient()} / {@code repeating-*} は読めず（背景が描かれない）、色の補間のヒント
 * （色の間に書く位置だけの項）は読み飛ばし、補間は常に乗算済みアルファの sRGB だった。
 */
public final class Gradients {

    private Gradients() {}


    // ==========================================
    // 停止点の位置の解決と、線上の色
    // ==========================================

    /**
     * 位置を解いた停止点。{@code hints[k]} は停止点 k と k+1 の間の補間のヒントの位置（無ければ NaN）。{@code colors} は ARGB、{@code stops} は元の
     * 停止点（色空間を指定した補間は丸める前の色から混ぜる。M9-3B の 5）、{@code current} は {@code currentcolor} の色。
     */
    public record ResolvedStops(float[] positions, int[] colors, float[] hints, ColorStop[] stops, int current) {
        /** 停止点 k と k+1 の間の色（{@code space} で補間）。 */
        DoubleToIntFunction between(int k, Interpolation space) {
            return space.between(stops[k], stops[k + 1], current);
        }
    }

    /**
     * 停止点の位置を、グラデーションの線上の割合に解く（§3.5.1）。位置の無い最初と最後は 0 と 1、
     * 前の停止点より手前の位置は前の位置に揃え、位置の無い中間は前後の位置の間に均等に並べる。
     * 位置が 2 つある停止点は同じ色の停止点 2 つに分ける。ヒントは前後の停止点の間に収める。
     *
     * @param length  位置の長さが割合 1 に当たる px（角度のグラデーションでは使わない）
     * 円錐の角度は読んだときに割合（360° が 1）にしてあるので、円錐は {@code length} を使わない。
     * @param currentColor 素の {@code currentcolor} の停止点の色（要素の {@code color}）
     */
    public static ResolvedStops resolveStops(List<ColorStop> stops, float length, int currentColor, float rootW, float rootH,
                                      float fontSize, float rootFontSize) {
        // 停止点の位置は箱の寸法で決まるので呼ぶたびに解く（M3f-3。以前はプロセスで共有する 1 枠の記憶 STOPS_MEMO に覚えていた）。
        // 箱詰めの一覧を使わず、停止点の数で決まる大きさの配列だけを確保する
        int cap = 0;
        for (ColorStop stop : stops) if (!stop.hint()) cap += stop.has(true) ? 2 : 1;
        int[] colorArray = new int[cap];
        ColorStop[] sources = new ColorStop[cap];
        float[] positions = new float[cap];
        boolean[] given = new boolean[cap];
        float[] hintAfter = new float[cap];
        java.util.Arrays.fill(hintAfter, Float.NaN);
        int n = 0;
        for (ColorStop stop : stops) {
            if (stop.hint()) {
                if (n > 0) hintAfter[n - 1] = stop.fraction(false, length, rootW, rootH, fontSize, rootFontSize);
                continue;
            }
            sources[n] = stop;
            colorArray[n] = stop.color(currentColor);
            if (stop.has(false)) {
                positions[n] = stop.fraction(false, length, rootW, rootH, fontSize, rootFontSize);
                given[n] = true;
            }
            n++;
            if (stop.has(true)) {
                // 1 つの停止点から作った 2 つの間にヒントは入らない（ヒントは元の停止点の後ろ）
                sources[n] = stop;
                colorArray[n] = colorArray[n - 1];
                positions[n] = stop.fraction(true, length, rootW, rootH, fontSize, rootFontSize);
                given[n] = true;
                n++;
            }
        }
        if (!given[0]) { positions[0] = 0f; given[0] = true; }
        if (!given[n - 1]) { positions[n - 1] = 1f; given[n - 1] = true; }
        float max = positions[0];
        for (int i = 1; i < n; i++) {
            if (given[i]) {
                positions[i] = Math.max(positions[i], max);
                max = positions[i];
            }
        }
        int i = 0;
        while (i < n) {
            if (given[i]) {
                i++;
                continue;
            }
            int j = i;
            while (!given[j]) j++;
            float from = positions[i - 1], to = positions[j];
            for (int m = i; m < j; m++) positions[m] = from + (to - from) * (m - i + 1) / (j - i + 1);
            i = j;
        }
        float[] hints = new float[Math.max(0, n - 1)];
        for (int k = 0; k < hints.length; k++) {
            float h = hintAfter[k];
            hints[k] = Float.isNaN(h) ? Float.NaN : Math.clamp(h, positions[k], positions[k + 1]);
        }
        return new ResolvedStops(positions, colorArray, hints, sources, currentColor);
    }

    /**
     * 線上の位置 {@code t} の色。停止点の間は補間し（{@code space} が null なら乗算済みアルファの sRGB、
     * そうでなければその色空間。§3.5.3）、補間のヒントは中間点を動かす。{@code repeating} なら最初と最後の
     * 停止点の間を繰り返す。
     */
    public static int colorAt(ResolvedStops stops, float t, boolean repeating, Interpolation space) {
        float[] positions = stops.positions();
        int[] colors = stops.colors();
        int n = positions.length;
        if (repeating) {
            float span = positions[n - 1] - positions[0];
            if (span > 1e-6f) {
                t = positions[0] + (float) (((t - positions[0]) % span + span) % span);
            } else {
                return colors[n - 1];
            }
        }
        if (t <= positions[0]) return colors[0];
        if (t >= positions[n - 1]) return colors[n - 1];
        for (int i = 0; i + 1 < n; i++) {
            float a = positions[i], b = positions[i + 1];
            if (t > b) continue;
            // 同じ位置に並んだ停止点は後ろの色へ急に切り替わる
            if (b - a <= 1e-6f) return colors[i + 1];
            double f = (t - a) / (b - a);
            float hint = stops.hints()[i];
            if (!Float.isNaN(hint) && hint > a && hint < b) {
                // 中間点を hint に動かす: f' = f^(ln 0.5 / ln h)（h は区間内での hint の位置）
                double h = (hint - a) / (b - a);
                f = Math.pow(f, Math.log(0.5) / Math.log(h));
            }
            return space == null ? lerpPremultiplied(colors[i], colors[i + 1], (float) f) : stops.between(i, space).applyAsInt(f);
        }
        return colors[n - 1];
    }

    private static int lerpChannel(int c1, int c2, int s, float a1, float a2, float f, float a) {
        float v1 = ((c1 >>> s) & 0xFF) * a1, v2 = ((c2 >>> s) & 0xFF) * a2;
        return Math.clamp(Math.round((v1 + (v2 - v1) * f) / a), 0, 255) << s;
    }

    public static int lerpPremultiplied(int c1, int c2, float f) {
        float a1 = (c1 >>> 24) / 255f, a2 = (c2 >>> 24) / 255f;
        float a = a1 + (a2 - a1) * f;
        if (a <= 0) return 0;
        int out = Math.round(a * 255) << 24;
        out |= lerpChannel(c1, c2, 16, a1, a2, f, a);
        out |= lerpChannel(c1, c2, 8, a1, a2, f, a);
        out |= lerpChannel(c1, c2, 0, a1, a2, f, a);
        return out;
    }

    // ==========================================
    // シェーダーの記述に直す
    // ==========================================

    /** sRGB でない補間は、停止点の間をまずこの数に刻み、sRGB の補間とずれる所だけを半分ずつ、合わせて {@link #MAX_SUBDIVISIONS} まで刻む。 */
    private static final int FIRST_SUBDIVISIONS = 8, MAX_SUBDIVISIONS = 128;
    /** 刻んだ区間の数の上限（停止点が多いときは色空間の細分を粗くして収める）。 */
    private static final int MAX_SHADER_SEGMENTS = 512;

    /**
     * グラデーション（{@code linear-} / {@code radial-} / {@code conic-}、{@code repeating-} を含む）を、シェーダーが画素ごとに計算して描く
     * 1 つの多段の記述（{@link ShaderGradient}）にする。帯や格子に刻まないので、継ぎ目も段もない。null は描くものがない（タイルの大きさが 0、
     * 線の長さが 0）。
     */
    public static ShaderGradient shaderGradient(Gradient g, float x, float y, float w, float h, float rootW, float rootH, float fontSize,
                                                float rootFontSize) {
        return shaderGradient(g, x, y, w, h, INITIAL_COLOR, 0f, 0f, rootW, rootH, fontSize, rootFontSize);
    }

    /** {@code color} の初期値（{@code currentcolor} の停止点を要素の色なしで解くとき）。 */
    private static final int INITIAL_COLOR = 0xFF000000;

    /**
     * 座標オフセット {@code (offX, offY)} を直接反映したシェーダー記述を返す（{@code offset} 再確保を避ける）。{@code currentColor} は素の
     * {@code currentcolor} の停止点の色（要素の {@code color}）。
     */
    public static ShaderGradient shaderGradient(Gradient g, float x, float y, float w, float h, int currentColor, float offX, float offY,
                                                float rootW, float rootH, float fontSize, float rootFontSize) {
        if (w <= 0 || h <= 0) return null;
        Interpolation space = g.space();
        return switch (g) {
            case LinearGradient linear -> {
                double rad = Math.toRadians(linear.angleFor(w, h));
                double sin = Math.sin(rad), cos = Math.cos(rad);
                if (Math.abs(sin) < 1e-9) sin = 0;
                if (Math.abs(cos) < 1e-9) cos = 0;
                double length = Math.abs(w * sin) + Math.abs(h * cos);
                if (length <= 0) yield null;
                ResolvedStops stops = resolveStops(g.stops(), (float) length, currentColor, rootW, rootH, fontSize, rootFontSize);
                double cx = x + w / 2.0, cy = y + h / 2.0;
                float dx = (float) (sin / length), dy = (float) (-cos / length);
                float off = (float) ((-cx * sin + cy * cos) / length + 0.5);
                yield build(ShaderGradient.LINEAR, dx, dy, off, 0f, offX, offY, stops, linear.repeating(), space);
            }
            case RadialGradient radial -> {
                float[] center = resolveCenter(radial.center(), x, y, w, h, rootW, rootH, fontSize, rootFontSize);
                float[] radii = radialRadii(radial, x, y, w, h, center[0], center[1], rootW, rootH, fontSize, rootFontSize);
                float rx = Math.max(radii[0], 1e-3f), ry = Math.max(radii[1], 1e-3f);
                ResolvedStops stops = resolveStops(g.stops(), rx, currentColor, rootW, rootH, fontSize, rootFontSize);
                yield build(ShaderGradient.RADIAL, center[0], center[1], 1f / rx, 1f / ry, offX, offY, stops, radial.repeating(), space);
            }
            case ConicGradient conic -> {
                float[] center = resolveCenter(conic.center(), x, y, w, h, rootW, rootH, fontSize, rootFontSize);
                ResolvedStops stops = resolveStops(g.stops(), 1, currentColor, rootW, rootH, fontSize, rootFontSize);
                float from = (float) (conic.from() / 360.0);
                yield build(ShaderGradient.CONIC, center[0], center[1], from, 0f, offX, offY, stops, conic.repeating(), space);
            }
        };
    }

    /**
     * 勾配 {@code g}（層の画像を 1 つに決めたもの）を {@code tileW × tileH}（CSS px）のタイル 1 枚として {@code pxW × pxH} の画素（事前乗算）に塗る
     * （SVG の要素のマスクの層。{@link io.github.bulixengine.core.raster.svg.GradientPainter}。M9-3B ②）。値は背景と同じ {@link #shaderGradient}
     * で解き、画素の中心の色を {@link ShaderGradient#position}・{@link ShaderGradient#colorAt}（CPU の描画器と同じ式）で求める。塗るものが
     * 無ければ null。
     */
    public static Pixmap tile(Gradient g, float tileW, float tileH, int pxW, int pxH, int currentColor, float vw, float vh,
                              float fontPx, float rootFontPx) {
        if (g == null || pxW <= 0 || pxH <= 0) return null;
        ShaderGradient s = shaderGradient(g, 0f, 0f, tileW, tileH, currentColor, 0f, 0f, vw, vh, fontPx, rootFontPx);
        if (s == null) return null;
        Pixmap p = new Pixmap(pxW, pxH);
        int[] px = p.pixels();
        float sx = tileW / pxW, sy = tileH / pxH;
        for (int y = 0; y < pxH; y++) {
            float ly = (y + 0.5f) * sy;
            for (int x = 0; x < pxW; x++) px[y * pxW + x] = s.colorAt(s.position((x + 0.5f) * sx, ly));
        }
        return p;
    }

    /**
     * 解いた停止点を 1 つの多段の記述にする。停止点が 1 つなら単色、周期が 0 の繰り返しは最後の色の単色（CSS Images 3 §3.5.2）。補間の色空間の指定
     * （{@code in oklab} など）は、幅のある区間を刻み、刻みの端の色をその色空間で求めて sRGB の補間でつなぐ近似にする（ヒントも刻みの色に
     * 入れる）。色域の縁の折れ目のように sRGB の補間とずれる所だけを細かく刻む（M9-3B の 5。以前は一律 32 で、最大 37 階調ずれた）。同じ位置の停止点（色の切り替わり）は幅 0 の区間のまま残す。
     */
    private static ShaderGradient build(int kind, float g0, float g1, float g2, float g3, float offX, float offY,
                                        ResolvedStops stops, boolean repeating, Interpolation space) {
        if (offX != 0f || offY != 0f) {
            if (kind == ShaderGradient.LINEAR) g2 = (float) ((double) g2 - ((double) g0 * offX + (double) g1 * offY));
            else {
                g0 += offX;
                g1 += offY;
            }
        }
        float[] pos = stops.positions();
        int[] colors = stops.colors();
        int n = pos.length;
        float period = pos[n - 1] - pos[0];
        if (n == 1 || repeating && !(period > 1e-6f)) {
            int c = colors[n - 1];
            return new ShaderGradient(kind, g0, g1, g2, g3, 0f, 0f, new float[]{0f, 1f}, new float[]{1f}, new int[]{c, c});
        }
        float origin = repeating ? pos[0] : 0f, repeat = repeating ? period : 0f;
        if (space == null) {
            float[] hints = new float[n - 1];
            for (int i = 0; i + 1 < n; i++) hints[i] = hintExponent(stops.hints()[i], pos[i], pos[i + 1]);
            return new ShaderGradient(kind, g0, g1, g2, g3, origin, repeat, pos.clone(), hints, colors.clone());
        }
        int intervals = 0;
        for (int i = 0; i + 1 < n; i++) if (pos[i + 1] - pos[i] > 1e-6f) intervals++;
        int most = Math.clamp(MAX_SHADER_SEGMENTS / Math.max(1, intervals), 1, MAX_SUBDIVISIONS), first = Math.min(most, FIRST_SUBDIVISIONS);
        int depth = 31 - Integer.numberOfLeadingZeros(most / first);
        Ramp ramp = new Ramp(1 + (n - 1 - intervals) + intervals * most);
        ramp.add(pos[0], colors[0]);
        for (int i = 0; i + 1 < n; i++) {
            float a = pos[i], span = pos[i + 1] - a;
            if (span > 1e-6f) {
                float e = hintExponent(stops.hints()[i], a, pos[i + 1]);
                DoubleToIntFunction mix = stops.between(i, space);
                DoubleToIntFunction at = e != 1f ? f -> mix.applyAsInt(Math.pow(f, e)) : mix;
                int before = colors[i];
                for (int s = 1; s <= first; s++) {
                    int color = s == first ? colors[i + 1] : at.applyAsInt(s / (double) first);
                    ramp.refine(at, a, span, (s - 1) / (double) first, before, s / (double) first, color, depth);
                    if (s < first) ramp.add(a + span * s / first, color);
                    before = color;
                }
            }
            ramp.add(pos[i + 1], colors[i + 1]);
        }
        float[] hints = new float[ramp.n - 1];
        java.util.Arrays.fill(hints, 1f);
        return new ShaderGradient(kind, g0, g1, g2, g3, origin, repeat, java.util.Arrays.copyOf(ramp.positions, ramp.n), hints,
                java.util.Arrays.copyOf(ramp.colors, ramp.n));
    }

    /** 刻んだ停止点の列（{@link #build}）。 */
    private static final class Ramp {
        final float[] positions;
        final int[] colors;
        int n;

        Ramp(int most) {
            positions = new float[most];
            colors = new int[most];
        }

        void add(float position, int color) {
            positions[n] = position;
            colors[n++] = color;
        }

        /** 割合 {@code f0}〜{@code f1} の中点の色 {@code at} が、両端 {@code c0}・{@code c1} の sRGB の補間と 1 階調より離れるなら、中点を足して両側を続ける。 */
        void refine(DoubleToIntFunction at, float start, float span, double f0, int c0, double f1, int c1, int depth) {
            if (depth == 0) return;
            double mid = (f0 + f1) / 2;
            int color = at.applyAsInt(mid);
            if (close(color, lerpPremultiplied(c0, c1, 0.5f))) return;
            refine(at, start, span, f0, c0, mid, color, depth - 1);
            add((float) (start + span * mid), color);
            refine(at, start, span, mid, color, f1, c1, depth - 1);
        }

        private static boolean close(int a, int b) {
            for (int s = 0; s <= 24; s += 8) if (Math.abs(((a >>> s) & 0xFF) - ((b >>> s) & 0xFF)) > 1) return false;
            return true;
        }
    }

    /** 区間 [a, b] の補間のヒントを t の指数にする（中間点を hint に動かす: t' = t^(ln 0.5 / ln h)）。ヒントがなければ 1。 */
    private static float hintExponent(float hint, float a, float b) {
        if (Float.isNaN(hint) || hint <= a || hint >= b) return 1f;
        double h = (hint - a) / (b - a);
        return (float) (Math.log(0.5) / Math.log(h));
    }

    /** 終点の半径（横・縦）。円は同じ値（§3.2.3）。 */
    public static float[] radialRadii(RadialGradient g, float x, float y, float w, float h, float cx, float cy, float rootW,
                                      float rootH,
                                       float fontSize, float rootFontSize) {
        Extent extent = g.extent();
        if (extent == null) return g.radii(w, h, rootW, rootH, fontSize, rootFontSize);
        boolean closest = extent == Extent.CLOSEST_SIDE || extent == Extent.CLOSEST_CORNER;
        float left = cx - x, right = x + w - cx;
        float top = cy - y, bottom = y + h - cy;
        float sideX = closest ? Math.min(Math.abs(left), Math.abs(right)) : Math.max(Math.abs(left), Math.abs(right));
        float sideY = closest ? Math.min(Math.abs(top), Math.abs(bottom)) : Math.max(Math.abs(top), Math.abs(bottom));
        if (extent == Extent.CLOSEST_SIDE || extent == Extent.FARTHEST_SIDE) {
            if (!g.circle()) return new float[]{sideX, sideY};
            // 円: 4 辺までの距離の最小（closest-side）または最大（farthest-side）
            float nearest = Math.min(Math.min(Math.abs(left), Math.abs(right)), Math.min(Math.abs(top), Math.abs(bottom)));
            float farthest = Math.max(Math.max(Math.abs(left), Math.abs(right)), Math.max(Math.abs(top), Math.abs(bottom)));
            float r = closest ? nearest : farthest;
            return new float[]{r, r};
        }
        // 角: 最も近い（遠い）角までの距離
        float[] dxs = {Math.abs(left), Math.abs(right)};
        float[] dys = {Math.abs(top), Math.abs(bottom)};
        float bestDx = 0, bestDy = 0, best = closest ? Float.MAX_VALUE : -1;
        for (float dx : dxs) {
            for (float dy : dys) {
                float d = dx * dx + dy * dy;
                if (closest ? d < best : d > best) {
                    best = d;
                    bestDx = dx;
                    bestDy = dy;
                }
            }
        }
        if (g.circle()) {
            float r = (float) Math.sqrt(best);
            return new float[]{r, r};
        }
        // 楕円: side の楕円と同じ縦横比で、その角を通る大きさにする
        float rx0 = Math.max(sideX, 1e-3f), ry0 = Math.max(sideY, 1e-3f);
        float scale = (float) Math.sqrt((bestDx / rx0) * (bestDx / rx0) + (bestDy / ry0) * (bestDy / ry0));
        return new float[]{rx0 * scale, ry0 * scale};
    }

    /**
     * {@code at <position>}（放射・円錐の中心）をタイル {@code (x, y, w, h)} の中の座標にする。% はタイルの幅・高さに対する割合、{@code right}・{@code bottom} からの
     * ずれは終わりの辺から測る（{@link LayerPositions.Axis#resolve} に余白としてタイルの大きさを渡す）。
     */
    public static float[] resolveCenter(LayerPositions.Position center, float x, float y, float w, float h, float rootW, float rootH,
                                        float fontSize, float rootFontSize) {
        return new float[]{x + center.x().resolve(w, rootW, rootH, fontSize, rootFontSize),
                y + center.y().resolve(h, rootW, rootH, fontSize, rootFontSize)};
    }
}

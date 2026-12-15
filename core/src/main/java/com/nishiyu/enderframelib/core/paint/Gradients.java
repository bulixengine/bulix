package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.ColorParser;
import com.nishiyu.enderframelib.core.css.CssGradient.ColorStop;
import com.nishiyu.enderframelib.core.css.CssGradient.ConicGradient;
import com.nishiyu.enderframelib.core.css.CssGradient.Extent;
import com.nishiyu.enderframelib.core.css.CssGradient.Gradient;
import com.nishiyu.enderframelib.core.css.CssGradient.LinearGradient;
import com.nishiyu.enderframelib.core.css.CssGradient.RadialGradient;
import com.nishiyu.enderframelib.core.css.LayerPositions;
import com.nishiyu.enderframelib.core.paint.BoxDecorations.Rect;
import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;

import java.util.ArrayList;
import java.util.List;

/**
 * CSS のグラデーション（CSS Images 3 / 4）を描く形に直す: 宣言を読んだときに型にした値（{@link com.nishiyu.enderframelib.core.css.CssGradient}。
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

    /** 位置を解いた停止点。{@code hints[k]} は停止点 k と k+1 の間の補間のヒントの位置（無ければ NaN）。 */
    record ResolvedStops(float[] positions, int[] colors, float[] hints) {}

    /**
     * 停止点の位置を、グラデーションの線上の割合に解く（§3.5.1）。位置の無い最初と最後は 0 と 1、
     * 前の停止点より手前の位置は前の位置に揃え、位置の無い中間は前後の位置の間に均等に並べる。
     * 位置が 2 つある停止点は同じ色の停止点 2 つに分ける。ヒントは前後の停止点の間に収める。
     *
     * @param length  位置の長さが割合 1 に当たる px（角度のグラデーションでは使わない）
     * 円錐の角度は読んだときに割合（360° が 1）にしてあるので、円錐は {@code length} を使わない。
     * @param currentColor 素の {@code currentcolor} の停止点の色（要素の {@code color}）
     */
    static ResolvedStops resolveStops(List<ColorStop> stops, float length, int currentColor, float rootW, float rootH,
                                      float fontSize, float rootFontSize) {
        // 停止点の位置は箱の寸法で決まるので呼ぶたびに解く（M3f-3。以前はプロセスで共有する 1 枠の記憶 STOPS_MEMO に覚えていた）。
        // 箱詰めの一覧を使わず、停止点の数で決まる大きさの配列だけを確保する
        int cap = 0;
        for (ColorStop stop : stops) if (!stop.hint()) cap += stop.has(true) ? 2 : 1;
        int[] colorArray = new int[cap];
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
            colorArray[n] = stop.color(currentColor);
            if (stop.has(false)) {
                positions[n] = stop.fraction(false, length, rootW, rootH, fontSize, rootFontSize);
                given[n] = true;
            }
            n++;
            if (stop.has(true)) {
                // 1 つの停止点から作った 2 つの間にヒントは入らない（ヒントは元の停止点の後ろ）
                colorArray[n] = stop.color(currentColor);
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
        return new ResolvedStops(positions, colorArray, hints);
    }

    /**
     * 線上の位置 {@code t} の色。停止点の間は補間し（{@code space} が null なら乗算済みアルファの sRGB、
     * そうでなければその色空間。§3.5.3）、補間のヒントは中間点を動かす。{@code repeating} なら最初と最後の
     * 停止点の間を繰り返す。
     */
    static int colorAt(ResolvedStops stops, float t, boolean repeating, ColorParser.ColorMixer mixer) {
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
            return mixer == null ? lerpPremultiplied(colors[i], colors[i + 1], (float) f)
                    : mixer.mix(colors[i], colors[i + 1], f);
        }
        return colors[n - 1];
    }

    private static int lerpChannel(int c1, int c2, int s, float a1, float a2, float f, float a) {
        float v1 = ((c1 >>> s) & 0xFF) * a1, v2 = ((c2 >>> s) & 0xFF) * a2;
        return Math.clamp(Math.round((v1 + (v2 - v1) * f) / a), 0, 255) << s;
    }

    static int lerpPremultiplied(int c1, int c2, float f) {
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

    /** 補間空間の指定があるとき、停止点の間をこの数に刻んで sRGB の補間で近似する。 */
    private static final int COLOR_SPACE_SUBDIVISIONS = 32;
    /** 区間の数の上限（停止点が多いときは色空間の細分を粗くして収める）。 */
    private static final int MAX_SHADER_SEGMENTS = 512;

    /**
     * グラデーション（{@code linear-} / {@code radial-} / {@code conic-}、{@code repeating-} を含む）を、
     * シェーダーが画素ごとに計算して描くための記述にする。帯や格子に刻まないので、継ぎ目も段もない。
     *
     * <p>停止点の間（区間）ごとに 1 つ返す。区間は同じ矩形を重ねて描き、各区間は自分の t（0〜1）の範囲の外を捨てる
     * （{@link ShaderGradient#LOWER_CLOSED} / {@link ShaderGradient#UPPER_CLOSED}）ので、画素ごとにちょうど 1 区間が塗る。
     * 最初の区間の手前と最後の区間の先は端の色が伸びる。幅 0 の区間（同じ位置の停止点。色の切り替わり）は描かず、
     * その手前・先の端の色は単色の区間で塗る。繰り返しはシェーダーが位置を周期に畳む。
     * 補間のヒントは区間の t の指数で表す。補間空間の指定（{@code in oklab} など）は、区間を細かく刻んで、
     * その色空間での色を sRGB の補間でつなぐ近似にする。
     *
     * <p>空のときは描くものがない（タイルの大きさが 0、線の長さが 0）。形式は {@link ShaderGradient}。
     */
    public static List<ShaderGradient> shaderGradients(Gradient g, Rect tile, float rootW, float rootH, float fontSize, float rootFontSize) {
        return shaderGradients(g, tile, INITIAL_COLOR, 0f, 0f, rootW, rootH, fontSize, rootFontSize);
    }

    /** {@code color} の初期値（{@code currentcolor} の停止点を要素の色なしで解くとき）。 */
    private static final int INITIAL_COLOR = 0xFF000000;

    /**
     * 座標オフセット {@code (offX, offY)} を直接反映したシェーダー記述を返す（{@code offset} 再確保を避ける）。{@code currentColor} は素の
     * {@code currentcolor} の停止点の色（要素の {@code color}）。
     */
    public static List<ShaderGradient> shaderGradients(Gradient g, Rect tile, int currentColor, float offX, float offY,
                                                       float rootW, float rootH, float fontSize, float rootFontSize) {
        if (tile.w() <= 0 || tile.h() <= 0) return List.of();
        ColorParser.ColorMixer mixer = g.mixer();
        return switch (g) {
            case LinearGradient linear -> {
                double rad = Math.toRadians(linear.angleFor(tile.w(), tile.h()));
                double sin = Math.sin(rad), cos = Math.cos(rad);
                if (Math.abs(sin) < 1e-9) sin = 0;
                if (Math.abs(cos) < 1e-9) cos = 0;
                double length = Math.abs(tile.w() * sin) + Math.abs(tile.h() * cos);
                if (length <= 0) yield List.<ShaderGradient>of();
                ResolvedStops stops = resolveStops(g.stops(), (float) length, currentColor, rootW, rootH, fontSize, rootFontSize);
                double cx = tile.x() + tile.w() / 2.0, cy = tile.y() + tile.h() / 2.0;
                float dx = (float) (sin / length), dy = (float) (-cos / length);
                float off = (float) ((-cx * sin + cy * cos) / length + 0.5);
                yield segments(ShaderGradient.LINEAR, dx, dy, off, 0f, offX, offY, stops, linear.repeating(), mixer);
            }
            case RadialGradient radial -> {
                float[] center = resolveCenter(radial.center(), tile, rootW, rootH, fontSize, rootFontSize);
                float[] radii = radialRadii(radial, tile, center[0], center[1], rootW, rootH, fontSize, rootFontSize);
                float rx = Math.max(radii[0], 1e-3f), ry = Math.max(radii[1], 1e-3f);
                ResolvedStops stops = resolveStops(g.stops(), rx, currentColor, rootW, rootH, fontSize, rootFontSize);
                yield segments(ShaderGradient.RADIAL, center[0], center[1], 1f / rx, 1f / ry, offX, offY, stops, radial.repeating(), mixer);
            }
            case ConicGradient conic -> {
                float[] center = resolveCenter(conic.center(), tile, rootW, rootH, fontSize, rootFontSize);
                ResolvedStops stops = resolveStops(g.stops(), 1, currentColor, rootW, rootH, fontSize, rootFontSize);
                float from = (float) (conic.from() / 360.0);
                yield segments(ShaderGradient.CONIC, center[0], center[1], from, 0f, offX, offY, stops, conic.repeating(), mixer);
            }
        };
    }

    /** 区間 1 つ分。{@code p0} は始まりの位置、{@code span} は幅（どちらも停止点の尺度）、{@code hint} は t の指数。 */
    private record Piece(float p0, float span, int color0, int color1, float hint) {}

    private static List<ShaderGradient> segments(int kind, float g0, float g1, float g2, float g3,
                                                 float offX, float offY, ResolvedStops stops,
                                                 boolean repeating, ColorParser.ColorMixer mixer) {
        float[] pos = stops.positions();
        int[] colors = stops.colors();
        int n = pos.length;
        if (mixer == null) {
            int realCount = 0;
            int firstReal = -1, lastReal = -1;
            for (int i = 0; i + 1 < n; i++) {
                if (pos[i + 1] - pos[i] > 1e-6f) {
                    if (firstReal < 0) firstReal = i;
                    lastReal = i;
                    realCount++;
                }
            }
            float period = pos[n - 1] - pos[0];
            if (repeating && period > 1e-6f) {
                if (realCount == 0) return List.of();
                int both = ShaderGradient.LOWER_CLOSED | ShaderGradient.UPPER_CLOSED;
                if (realCount == 1) {
                    int i = firstReal;
                    float a = pos[i], b = pos[i + 1];
                    return List.of(make(kind, g0, g1, g2, g3, offX, offY, a, b - a, colors[i], colors[i + 1],
                            hintExponent(stops.hints()[i], a, b), pos[0], period, both));
                }
                ShaderGradient[] arr = new ShaderGradient[realCount];
                int idx = 0;
                for (int i = 0; i + 1 < n; i++) {
                    float a = pos[i], b = pos[i + 1], span = b - a;
                    if (span <= 1e-6f) continue;
                    arr[idx++] = make(kind, g0, g1, g2, g3, offX, offY, a, span, colors[i], colors[i + 1],
                            hintExponent(stops.hints()[i], a, b), pos[0], period, both);
                }
                return java.util.Arrays.asList(arr);
            }
            if (repeating) {
                return List.of(make(kind, g0, g1, g2, g3, offX, offY, pos[n - 1], 1f,
                        colors[n - 1], colors[n - 1], 1f, 0f, 0f, 0));
            }
            boolean padBefore = firstReal != 0;
            boolean padAfter = lastReal != n - 2;
            int total = realCount + (padBefore ? 1 : 0) + (padAfter ? 1 : 0);
            if (total == 1 && realCount == 1) {
                int i = firstReal;
                float a = pos[i], b = pos[i + 1];
                return List.of(make(kind, g0, g1, g2, g3, offX, offY, a, b - a, colors[i], colors[i + 1],
                        hintExponent(stops.hints()[i], a, b), 0f, 0f, 0));
            }
            ShaderGradient[] arr = new ShaderGradient[total];
            int idx = 0;
            if (padBefore) {
                float edge = firstReal >= 0 ? pos[firstReal] : pos[0];
                arr[idx++] = make(kind, g0, g1, g2, g3, offX, offY, edge - 1f, 1f,
                        colors[0], colors[0], 1f, 0f, 0f, ShaderGradient.UPPER_CLOSED);
            }
            int k = 0;
            for (int i = 0; i + 1 < n; i++) {
                float a = pos[i], b = pos[i + 1], span = b - a;
                if (span <= 1e-6f) continue;
                int bounds = (k > 0 || padBefore ? ShaderGradient.LOWER_CLOSED : 0)
                        | (k < realCount - 1 || padAfter ? ShaderGradient.UPPER_CLOSED : 0);
                arr[idx++] = make(kind, g0, g1, g2, g3, offX, offY, a, span, colors[i], colors[i + 1],
                        hintExponent(stops.hints()[i], a, b), 0f, 0f, bounds);
                k++;
            }
            if (padAfter) {
                float edge = lastReal >= 0 ? pos[lastReal + 1] : pos[n - 1];
                arr[idx] = make(kind, g0, g1, g2, g3, offX, offY, edge, 1f,
                        colors[n - 1], colors[n - 1], 1f, 0f, 0f, ShaderGradient.LOWER_CLOSED);
            }
            return java.util.Arrays.asList(arr);
        }

        List<Piece> real = new ArrayList<>();
        int intervals = 0;
        for (int i = 0; i + 1 < n; i++) {
            if (pos[i + 1] - pos[i] > 1e-6f) intervals++;
        }
        int sub = Math.clamp(MAX_SHADER_SEGMENTS / Math.max(1, intervals), 1, COLOR_SPACE_SUBDIVISIONS);
        int firstReal = -1, lastReal = -1;
        for (int i = 0; i + 1 < n; i++) {
            float a = pos[i], b = pos[i + 1], span = b - a;
            if (span <= 1e-6f) continue;
            if (firstReal < 0) firstReal = i;
            lastReal = i;
            // 色空間での色を刻みの端で求め、刻みの中は sRGB でつなぐ（ヒントも色の側に入っている）
            for (int s = 0; s < sub; s++) {
                float pa = a + span * s / sub, pb = a + span * (s + 1) / sub;
                real.add(new Piece(pa, pb - pa, colorAt(stops, pa, false, mixer), colorAt(stops, pb, false, mixer), 1f));
            }
        }

        List<ShaderGradient> out = new ArrayList<>();
        float period = pos[n - 1] - pos[0];
        if (repeating && period > 1e-6f) {
            // 周期の中の区間は両側を閉じる（周期の外は畳まれて入ってこない）
            int both = ShaderGradient.LOWER_CLOSED | ShaderGradient.UPPER_CLOSED;
            for (Piece p : real) out.add(make(kind, g0, g1, g2, g3, offX, offY, p, pos[0], period, both));
            return out;
        }
        if (repeating) {
            // 周期が 0 の繰り返しは最後の色の単色（§3.5.2）
            out.add(make(kind, g0, g1, g2, g3, offX, offY, new Piece(pos[n - 1], 1f, colors[n - 1], colors[n - 1], 1f), 0f, 0f, 0));
            return out;
        }
        boolean padBefore = firstReal != 0;
        boolean padAfter = lastReal != n - 2;
        if (padBefore) {
            // 最初の区間より手前（幅 0 の区間のさらに手前）は最初の停止点の色。その停止点までを単色で塗る
            float edge = firstReal >= 0 ? pos[firstReal] : pos[0];
            out.add(make(kind, g0, g1, g2, g3, offX, offY, new Piece(edge - 1f, 1f, colors[0], colors[0], 1f), 0f, 0f, ShaderGradient.UPPER_CLOSED));
        }
        for (int k = 0; k < real.size(); k++) {
            int bounds = (k > 0 || padBefore ? ShaderGradient.LOWER_CLOSED : 0)
                    | (k < real.size() - 1 || padAfter ? ShaderGradient.UPPER_CLOSED : 0);
            out.add(make(kind, g0, g1, g2, g3, offX, offY, real.get(k), 0f, 0f, bounds));
        }
        if (padAfter) {
            float edge = lastReal >= 0 ? pos[lastReal + 1] : pos[n - 1];
            out.add(make(kind, g0, g1, g2, g3, offX, offY, new Piece(edge, 1f, colors[n - 1], colors[n - 1], 1f), 0f, 0f, ShaderGradient.LOWER_CLOSED));
        }
        return out;
    }

    private static ShaderGradient make(int kind, float g0, float g1, float g2, float g3, float offX, float offY,
                                       Piece p, float repeatOrigin, float repeatPeriod, int bounds) {
        return make(kind, g0, g1, g2, g3, offX, offY, p.p0(), p.span(), p.color0(), p.color1(), p.hint(),
                repeatOrigin, repeatPeriod, bounds);
    }

    private static ShaderGradient make(int kind, float g0, float g1, float g2, float g3, float offX, float offY,
                                       float p0, float span, int color0, int color1, float hint,
                                       float repeatOrigin, float repeatPeriod, int bounds) {
        if (offX != 0f || offY != 0f) {
            if (kind == ShaderGradient.LINEAR) {
                g2 = (float) ((double) g2 - ((double) g0 * offX + (double) g1 * offY));
            } else {
                g0 += offX;
                g1 += offY;
            }
        }
        return ShaderGradient.of(kind, g0, g1, g2, g3, p0, 1f / span, hint, repeatOrigin, repeatPeriod,
                color0, color1, bounds);
    }

    /** 区間 [a, b] の補間のヒントを t の指数にする（中間点を hint に動かす: t' = t^(ln 0.5 / ln h)）。ヒントがなければ 1。 */
    private static float hintExponent(float hint, float a, float b) {
        if (Float.isNaN(hint) || hint <= a || hint >= b) return 1f;
        double h = (hint - a) / (b - a);
        return (float) (Math.log(0.5) / Math.log(h));
    }

    /** 終点の半径（横・縦）。円は同じ値（§3.2.3）。 */
    static float[] radialRadii(RadialGradient g, Rect tile, float cx, float cy, float rootW, float rootH,
                                       float fontSize, float rootFontSize) {
        Extent extent = g.extent();
        if (extent == null) return g.radii(tile.w(), tile.h(), rootW, rootH, fontSize, rootFontSize);
        boolean closest = extent == Extent.CLOSEST_SIDE || extent == Extent.CLOSEST_CORNER;
        float left = cx - tile.x(), right = tile.x() + tile.w() - cx;
        float top = cy - tile.y(), bottom = tile.y() + tile.h() - cy;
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
     * {@code at <position>}（放射・円錐の中心）をタイル内の座標にする。% はタイルの幅・高さに対する割合、{@code right}・{@code bottom} からの
     * ずれは終わりの辺から測る（{@link LayerPositions.Axis#resolve} に余白としてタイルの大きさを渡す）。
     */
    static float[] resolveCenter(LayerPositions.Position center, Rect tile, float rootW, float rootH, float fontSize, float rootFontSize) {
        return new float[]{tile.x() + center.x().resolve(tile.w(), rootW, rootH, fontSize, rootFontSize),
                tile.y() + center.y().resolve(tile.h(), rootW, rootH, fontSize, rootFontSize)};
    }
}

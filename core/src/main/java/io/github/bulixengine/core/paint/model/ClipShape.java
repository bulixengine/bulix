package io.github.bulixengine.core.paint.model;

import io.github.bulixengine.core.css.ClipPath;
import io.github.bulixengine.core.css.PathEdges;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code clip-path} の基本図形（CSS Shapes 1 / Masking 1）を、箱の座標（レイアウトの座標。{@code box.x} などと同じ）で解いたもの。
 * 字句は算出値を組むときに {@link ClipPath} が 1 回だけ読み、ここは基準の箱の寸法で解く（M9-3A。以前は層を組むたびに読み直した）。
 * レイヤーの合成シェーダーが、箱の座標に戻した画素の位置でこの図形の符号付き距離を計算して切る。
 *
 * <p>対応: {@code inset()}・{@code rect()}・{@code xywh()}（角丸の {@code round}・楕円の半径を含む）・{@code circle()}・{@code ellipse()}・{@code polygon()}
 * ({@code nonzero} / {@code evenodd})・{@code path()}（SVG パスを線分に平らにする）・箱だけの値（箱の辺と {@code border-radius} の角）。基準の箱は
 * {@code border-box}（既定）・{@code margin-box}・{@code padding-box}・{@code content-box}。文書の中の {@code <clipPath>} の参照 {@code url(#id)} は
 * 子の形の多角形（{@link #ofReference}）。
 *
 * <p>データの並び（{@link Kind} ごと）:
 * <ul>
 *   <li>{@code INSET}: {@code [x0, y0, x1, y1, rxTL, rxTR, rxBR, rxBL, ryTL, ryTR, ryBR, ryBL]}（12 値）</li>
 *   <li>{@code CIRCLE}: {@code [cx, cy, r]}</li>
 *   <li>{@code ELLIPSE}: {@code [cx, cy, rx, ry]}</li>
 *   <li>{@code POLYGON}: 辺の列 {@code [ax, ay, bx, by, ...]}（閉じた輪の辺を全部持つ。本数に上限は無い）</li>
 * </ul>
 * シェーダーの {@code sdEllipseBox} と同じ式を {@link #signedDistance} に持ち、テストが形を直接確かめる。
 *
 * <p>辺が {@link #MAX_EDGES} 本を越える多角形（{@link #rasterized}）は、シェーダーの uniform に収まらない。CPU は画素ごとの距離の代わりに
 * スキャンラインの覆い率（ラスタマスク。{@code ClipCoverage}）で切り、GPU はその層を CPU の層で描く（{@code GpuRenderBackend#beginGroup}）。
 * 以前は辺を 96 本に間引いて形を変えた（M9-3B ②）。
 */
public record ClipShape(Kind kind, float[] data, boolean evenOdd) {

    public enum Kind { INSET, CIRCLE, ELLIPSE, POLYGON }

    /**
     * 距離で切る多角形の辺の上限（シェーダーの uniform 配列 {@code uClipD[96]} の大きさ）。これを越える多角形はラスタの覆い率で切る
     * （{@link #rasterized}）。CPU と GPU が同じ境で切り替えるので、どちらの描画器でも同じ画素になる。
     */
    public static final int MAX_EDGES = 96;

    /** 値を解くための寸法。{@code x, y, w, h} は基準の箱（border-box など）。 */
    public record Context(float x, float y, float w, float h, float rootW, float rootH, float fontSize, float rootFontSize,
                          float borderX, float borderY, float borderW, float borderH,
                          float paddingX, float paddingY, float paddingW, float paddingH,
                          float contentX, float contentY, float contentW, float contentH, float[] margin, ClipShape corners) {
        /**
         * 基準の箱を 3 つ（border / padding / content）と、{@code margin-box} のための余白 {@code margin}（上・右・下・左）、箱だけの値のための
         * 枠の箱の角 {@code corners}（{@code border-radius}。無ければ null）を与える。値の中の geometry-box キーワードで選ぶ。
         */
        public static Context of(float[] border, float[] padding, float[] content, float[] margin, ClipShape corners, float rootW, float rootH, float fontSize, float rootFontSize) {
            return new Context(border[0], border[1], border[2], border[3], rootW, rootH, fontSize, rootFontSize,
                    border[0], border[1], border[2], border[3], padding[0], padding[1], padding[2], padding[3],
                    content[0], content[1], content[2], content[3], margin, corners);
        }

        Context withBox(ClipPath.Box box) {
            return switch (box) {
                case PADDING -> at(paddingX, paddingY, paddingW, paddingH);
                case CONTENT, FILL -> at(contentX, contentY, contentW, contentH);
                case MARGIN -> at(borderX - margin[3], borderY - margin[0], Math.max(0f, borderW + margin[1] + margin[3]),
                        Math.max(0f, borderH + margin[0] + margin[2]));
                case BORDER, STROKE, VIEW -> this; // CSS の箱を持つ要素の stroke-box・view-box は border-box（CSS Masking 1 §5.1）
            };
        }

        private Context at(float x, float y, float w, float h) {
            return new Context(x, y, w, h, rootW, rootH, fontSize, rootFontSize, borderX, borderY, borderW, borderH,
                    paddingX, paddingY, paddingW, paddingH, contentX, contentY, contentW, contentH, margin, corners);
        }

        /** この箱の辺の図形: 枠の箱の角 {@code corners} を、枠の箱の辺からのずれだけ縮める（外側へは同じだけ広げる）。 */
        private ClipShape edges() {
            float[] d = new float[12];
            d[0] = x;
            d[1] = y;
            d[2] = x + w;
            d[3] = y + h;
            if (corners != null) {
                float l = x - borderX, t = y - borderY, r = borderX + borderW - d[2], b = borderY + borderH - d[3];
                float[] dx = {l, r, r, l}, dy = {t, t, b, b};
                for (int i = 0; i < 4; i++) {
                    float rx = corners.data[4 + i], ry = corners.data[8 + i];
                    if (rx <= 0f || ry <= 0f || rx <= dx[i] || ry <= dy[i]) continue; // 角の丸みより内側は直角
                    d[4 + i] = rx - dx[i];
                    d[8 + i] = ry - dy[i];
                }
            }
            return new ClipShape(Kind.INSET, d, false);
        }
    }

    // ==========================================
    // 解析
    // ==========================================

    /**
     * {@code clip-path} の算出値（{@link ClipPath}。字句はスタイルを組むときに 1 回だけ読んである。M9-3A）を、基準の箱の寸法で図形に解く。
     * {@code none}・読めない値・負の半径は null（切らない）。
     */
    public static ClipShape of(ClipPath value, Context ctx) {
        if (value == null || value.shape() == null) return null;
        Context c = ctx.withBox(value.box());
        float x = c.x(), y = c.y(), w = c.w(), h = c.h(), vw = c.rootW(), vh = c.rootH(), f = c.fontSize(), rf = c.rootFontSize();
        return switch (value.shape()) {
            case BOX -> c.edges();
            case INSET -> new ClipShape(Kind.INSET, value.inset(x, y, w, h, vw, vh, f, rf), false);
            case CIRCLE -> {
                float[] d = value.circle(x, y, w, h, vw, vh, f, rf);
                yield d == null ? null : new ClipShape(Kind.CIRCLE, d, false);
            }
            case ELLIPSE -> {
                float[] d = value.ellipse(x, y, w, h, vw, vh, f, rf);
                yield d == null ? null : new ClipShape(Kind.ELLIPSE, d, false);
            }
            case POLYGON -> {
                float[] p = value.polygon(x, y, w, h, vw, vh, f, rf);
                List<float[]> points = new ArrayList<>(p.length / 2);
                for (int i = 0; i + 1 < p.length; i += 2) points.add(new float[]{p[i], p[i + 1]});
                yield new ClipShape(Kind.POLYGON, PathEdges.edges(List.of(points)), value.evenOdd());
            }
            case PATH -> path(value.pathEdges(), value.evenOdd(), x, y);
            case SHAPE -> {
                float[] e = value.shapeEdges(x, y, w, h, vw, vh, f, rf);
                // 辺の無い図形（点だけ・線だけ）は面積 0 で全てを切る
                yield e == null ? null : e.length == 0 ? new ClipShape(Kind.INSET, new float[12], false) : new ClipShape(Kind.POLYGON, e, value.evenOdd());
            }
        };
    }

    /**
     * {@code clip-path: url(#id)} の文書の中の {@code <clipPath>}（箱の組み立てが写した {@link SvgReference}。M9-3B ②）を、枠の箱 {@code w × h}
     * （左上が原点）で辺の多角形に解く。参照先が無い・{@code <clipPath>} でなければ null（切らない。CSS Masking 1 §6.1）。形の無い
     * {@code <clipPath>}（子が無い・どの子も形を持たない）は全てを切る（大きさ 0 の矩形）。
     */
    public static ClipShape ofReference(io.github.bulixengine.core.raster.svg.SvgReference ref, float w, float h) {
        io.github.bulixengine.core.raster.svg.SvgReference.ClipGeometry g = ref != null ? ref.clip(w, h) : null;
        if (g == null) return null;
        if (g.edges().length == 0) return new ClipShape(Kind.INSET, new float[12], false);
        return new ClipShape(Kind.POLYGON, g.edges(), g.evenOdd());
    }

    /** {@code path()} の辺（算出値が 1 度だけ平らにした、基準の箱の左上が原点の辺）を基準の箱の左上 {@code (x, y)} へ移す。 */
    private static ClipShape path(float[] edges, boolean evenOdd, float x, float y) {
        if (edges == null) return null;
        float[] out = new float[edges.length];
        for (int i = 0; i < out.length; i += 2) {
            out[i] = edges[i] + x;
            out[i + 1] = edges[i + 1] + y;
        }
        return new ClipShape(Kind.POLYGON, out, evenOdd);
    }

    /**
     * 画素ごとの距離ではなくラスタの覆い率で切る図形か: 辺が {@link #MAX_EDGES} 本を越える多角形（シェーダーの uniform に収まらない）。
     */
    public boolean rasterized() {
        return kind == Kind.POLYGON && data.length / 4 > MAX_EDGES;
    }

    // ==========================================
    // 符号付き距離（シェーダーと同じ式）
    // ==========================================

    /** 図形を覆う箱 {@code {x0, y0, x1, y1}}（箱の座標）。 */
    public float[] bounds() {
        return switch (kind) {
            case INSET -> new float[]{data[0], data[1], data[2], data[3]};
            case CIRCLE -> new float[]{data[0] - data[2], data[1] - data[2], data[0] + data[2], data[1] + data[2]};
            case ELLIPSE -> new float[]{data[0] - data[2], data[1] - data[3], data[0] + data[2], data[1] + data[3]};
            case POLYGON -> {
                float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
                for (int i = 0; i + 1 < data.length; i += 2) {
                    x0 = Math.min(x0, data[i]);
                    x1 = Math.max(x1, data[i]);
                    y0 = Math.min(y0, data[i + 1]);
                    y1 = Math.max(y1, data[i + 1]);
                }
                yield new float[]{x0, y0, x1, y1};
            }
        };
    }

    /**
     * 画素 {@code (px, py)} の中心での覆い率（0〜1）。{@code inv} はデバイス画素を箱の座標へ戻す変換、{@code scale} は箱の 1 単位が何画素か。
     * 縁の 1 画素を距離で滑らかにする（{@code 0.5 - 距離 * scale}）。GPU のシェーダーと同じ式。
     */
    public float coverage(io.github.bulixengine.core.raster.Matrix2D inv, float scale, int px, int py) {
        float dx = px + 0.5f, dy = py + 0.5f;
        float bx = (float) (inv.a() * dx + inv.c() * dy + inv.e());
        float by = (float) (inv.b() * dx + inv.d() * dy + inv.f());
        float k = 0.5f - signedDistance(bx, by) * scale;
        return k <= 0f ? 0f : Math.min(k, 1f);
    }

    /** 点 {@code (x, y)} から図形までの符号付き距離（図形の内側が負）。 */
    public float signedDistance(float x, float y) {
        return switch (kind) {
            case INSET -> {
                float cx = (data[0] + data[2]) / 2f, cy = (data[1] + data[3]) / 2f;
                float hx = Math.max(0.001f, (data[2] - data[0]) / 2f), hy = Math.max(0.001f, (data[3] - data[1]) / 2f);
                yield sdEllipseBox(x - cx, y - cy, hx, hy, data); // 角の半径は data[4..7]（横）・data[8..11]（縦）。画素ごとに確保しない（M3g-9）
            }
            case CIRCLE -> (float) Math.hypot(x - data[0], y - data[1]) - data[2];
            case ELLIPSE -> sdEllipse(x - data[0], y - data[1], Math.max(data[2], 0.001f), Math.max(data[3], 0.001f));
            case POLYGON -> {
                float min = Float.MAX_VALUE;
                int winding = 0, crossings = 0;
                for (int i = 0; i + 3 < data.length; i += 4) {
                    float ax = data[i], ay = data[i + 1], bx = data[i + 2], by = data[i + 3];
                    min = Math.min(min, segmentDistance(x, y, ax, ay, bx, by));
                    if ((ay <= y) != (by <= y)) {
                        float t = (y - ay) / (by - ay);
                        if (x < ax + t * (bx - ax)) {
                            crossings++;
                            winding += by > ay ? 1 : -1;
                        }
                    }
                }
                boolean inside = evenOdd ? (crossings & 1) == 1 : winding != 0;
                yield inside ? -min : min;
            }
        };
    }

    private static float segmentDistance(float px, float py, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay;
        float len2 = dx * dx + dy * dy;
        float t = len2 <= 0f ? 0f : Math.max(0f, Math.min(1f, ((px - ax) * dx + (py - ay) * dy) / len2));
        return (float) Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
    }

    /** 楕円までの距離の近似（勾配で正規化。円なら厳密）。 */
    static float sdEllipse(float px, float py, float rx, float ry) {
        float qx = Math.abs(px) / rx, qy = Math.abs(py) / ry;
        float k0 = (float) Math.hypot(qx, qy);
        float k1 = (float) Math.hypot(px / (rx * rx), py / (ry * ry));
        if (k1 < 1e-9f) return -Math.min(rx, ry);
        return k0 * (k0 - 1f) / k1;
    }

    /** 楕円の角を持つ角丸矩形までの距離（シェーダーの {@code sdEllipseBox}）。{@code rx / ry} は左上・右上・右下・左下。 */
    static float sdEllipseBox(float px, float py, float bx, float by, float[] radii) {
        int corner = px > 0 ? (py > 0 ? 2 : 1) : (py > 0 ? 3 : 0);
        float rrx = Math.min(radii[4 + corner], bx), rry = Math.min(radii[8 + corner], by);
        float ax = Math.abs(px) - bx, ay = Math.abs(py) - by;
        if (rrx <= 0f || rry <= 0f) {
            return (float) Math.hypot(Math.max(ax, 0f), Math.max(ay, 0f)) + Math.min(Math.max(ax, ay), 0f);
        }
        float qx = ax + rrx, qy = ay + rry;
        if (qx > 0f && qy > 0f) {
            float k0 = (float) Math.hypot(qx / rrx, qy / rry);
            float k1 = (float) Math.hypot(qx / (rrx * rrx), qy / (rry * rry));
            return k0 * (k0 - 1f) / Math.max(k1, 1e-6f);
        }
        return Math.max(qx - rrx, qy - rry);
    }
}

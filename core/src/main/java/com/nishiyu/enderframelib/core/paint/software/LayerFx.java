package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.emit.Clip;
import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;

import com.nishiyu.enderframelib.core.paint.model.ClipShape;
import com.nishiyu.enderframelib.core.paint.model.CompositeOp;
import com.nishiyu.enderframelib.core.paint.model.FilterOp;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Pixmap;

import com.nishiyu.enderframelib.core.paint.software.FilterScratch.Plane;

import java.util.ArrayList;
import java.util.List;

/**
 * 層（{@link Pixmap}）に {@code filter} と {@code mask} を掛ける CPU 版。フィルターは事前乗算の ARGB の整数のまま、層の画素にその場で順にかける
 * （色の行列と不透明度は画素ごと、ぼかしは {@link Blur}、影はぼかした形を {@link FilterScratch} の作業用の面に持って重ねる）。作業用の面は
 * 描画器が 1 つ持って使い回し、かけるたびに確保しない（M3g-4 ②。以前は浮動小数点の作業面を段ごとに作った）。
 *
 * <p>画素は事前乗算の ARGB。色の行列は、アルファで割った（ストレートな）色に掛ける。層の画素は、フィルターをかける範囲の外が透明であること
 * （描いた範囲 {@code region} の外を読まない）。</p>
 */
final class LayerFx {
    private LayerFx() {}

    private enum Kind { COLOR, BLUR, DROP }

    private static final class Stage {
        Kind kind;
        float[] matrix;
        float opacity = 1f;
        float sigma, dx, dy;
        int color;
    }

    /** 色の行列と {@code opacity()} の連続は 1 段に畳む。 */
    private static List<Stage> stages(List<FilterOp> ops) {
        List<Stage> out = new ArrayList<>();
        for (FilterOp op : ops) {
            switch (op.kind()) {
                case COLOR_MATRIX, OPACITY -> {
                    Stage s = out.isEmpty() || out.get(out.size() - 1).kind != Kind.COLOR ? null : out.get(out.size() - 1);
                    if (s == null) {
                        s = new Stage();
                        s.kind = Kind.COLOR;
                        out.add(s);
                    }
                    if (op.matrix() == null) { // OPACITY
                        s.opacity *= op.amount();
                    } else {
                        s.matrix = s.matrix == null ? op.matrix() : FilterOp.optimize(List.of(FilterOp.color(s.matrix), FilterOp.color(op.matrix()))).get(0).matrix();
                    }
                }
                case BLUR -> {
                    Stage s = new Stage();
                    s.kind = Kind.BLUR;
                    s.sigma = op.amount();
                    out.add(s);
                }
                case DROP_SHADOW -> {
                    Stage s = new Stage();
                    s.kind = Kind.DROP;
                    s.sigma = op.amount();
                    s.dx = op.dx();
                    s.dy = op.dy();
                    s.color = op.color();
                    out.add(s);
                }
            }
        }
        return out;
    }

    /**
     * {@code region} の範囲に描いた層 {@code pm} へ {@code ops} を順に掛け、結果を層に書き戻す。
     * ぼかしや影で広がった領域を返す（描画先の外へは出ない）。{@code map} は錨の姿勢の線形部 {@code {a, b, c, d}}。
     */
    static int[] filter(Pixmap pm, int[] region, List<FilterOp> ops, double[] map, FilterScratch fs) {
        int w = pm.width(), h = pm.height();
        Plane cur = fs.target.on(pm.pixels(), w, 0, 0, w, h)
                .rect(Math.max(0, region[0]), Math.max(0, region[1]), Math.min(w, region[2]), Math.min(h, region[3]));
        for (Stage st : stages(ops)) {
            if (cur.isEmpty()) break;
            switch (st.kind) {
                case COLOR -> color(cur, st);
                case BLUR -> {
                    float sx = st.sigma * (float) Math.hypot(map[0], map[1]), sy = st.sigma * (float) Math.hypot(map[2], map[3]);
                    if (sx >= 0.05f || sy >= 0.05f) Blur.blur(cur, sx, sy, fs, cur);
                }
                case DROP -> drop(cur, st, map, fs);
            }
        }
        return new int[]{cur.x0, cur.y0, cur.x1, cur.y1};
    }

    /**
     * 0〜1 の値の 8 ビット（{@code Math.round(v × 255)}）。{@code x = v × 255} は 0 より大きく 255 未満で、{@code x + 0.5} を切り捨てる
     * 速い式は {@code Math.round} とビットで一致する（和が 2 の冪をまたいで丸まるのは 0.5 のすぐ下の 1 つだけで、それは 0 と決まっている）。
     */
    static int clamp255(float v) {
        if (v <= 0f) return 0;
        if (v >= 1f) return 255;
        float x = v * 255f;
        return x < 0.5f ? 0 : (int) (x + 0.5f);
    }

    /** 8 ビットの値 {@code i} の {@code i / 255}（画素ごとに割らない。値は割った値そのもの）。 */
    private static final float[] UNIT = new float[256];

    static {
        for (int i = 0; i < 256; i++) UNIT[i] = i / 255f;
    }

    /**
     * 色の行列と不透明度を、面の矩形の画素にその場でかける。画素の色は画素だけで決まるので、前の画素と同じ色は前の結果を写す（単色の塗り・
     * 文字の地は同じ色が続く。M9-2K P2）。不透明な画素はアルファで割る・掛けるのを省く（1 で割る・掛けるのと同じ値）。
     */
    private static void color(Plane p, Stage st) {
        final float[] m = st.matrix;
        final float k = st.opacity;
        final int[] px = p.px;
        Rows.forEach(p.y0, p.y1, (long) p.w() * p.h(), (ya, yb) -> {
            int last = 0, lastOut = 0;
            for (int y = ya; y < yb; y++) {
                int rb = p.row(y);
                for (int x = p.x0; x < p.x1; x++) {
                    int c = px[rb + x];
                    if ((c >>> 24) == 0) continue;
                    if (c != last) {
                        last = c;
                        lastOut = colored(c, m, k);
                    }
                    px[rb + x] = lastOut;
                }
            }
        });
    }

    /** 事前乗算の画素 {@code c}（アルファは 0 でない）に色の行列 {@code m}（null なら無し）と不透明度 {@code k} をかけた色。 */
    private static int colored(int c, float[] m, float k) {
        int ia = c >>> 24;
        float r = UNIT[(c >> 16) & 0xFF], g = UNIT[(c >> 8) & 0xFF], b = UNIT[c & 0xFF];
        if (ia == 255) {
            if (m != null) {
                float sr = r, sg = g, sb = b;
                r = clamp01(m[0] * sr + m[1] * sg + m[2] * sb + m[3]);
                g = clamp01(m[4] * sr + m[5] * sg + m[6] * sb + m[7]);
                b = clamp01(m[8] * sr + m[9] * sg + m[10] * sb + m[11]);
            }
            if (k == 1f) return 0xFF000000 | (clamp255(r) << 16) | (clamp255(g) << 8) | clamp255(b);
            int oa = clamp255(k);
            return (oa << 24) | (Math.min(oa, clamp255(r * k)) << 16) | (Math.min(oa, clamp255(g * k)) << 8) | Math.min(oa, clamp255(b * k));
        }
        float a = UNIT[ia];
        if (m != null) {
            float sr = r / a, sg = g / a, sb = b / a;
            r = clamp01(m[0] * sr + m[1] * sg + m[2] * sb + m[3]) * a;
            g = clamp01(m[4] * sr + m[5] * sg + m[6] * sb + m[7]) * a;
            b = clamp01(m[8] * sr + m[9] * sg + m[10] * sb + m[11]) * a;
        }
        int oa = clamp255(a * k);
        return (oa << 24) | (Math.min(oa, clamp255(r * k)) << 16) | (Math.min(oa, clamp255(g * k)) << 8) | Math.min(oa, clamp255(b * k));
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : Math.min(v, 1f);
    }

    /**
     * 影を落とす。層 {@code p} のアルファをぼかした形（作業用の面）を、箱の座標のずれ（画素に直したもの）だけずらして色を付け、元の層の下に
     * 敷く（層の画素へその場で。面の矩形は広がった範囲にする）。
     */
    private static void drop(Plane p, Stage st, double[] m, FilterScratch fs) {
        Plane blurred = Blur.blur(p, st.sigma * (float) Math.hypot(m[0], m[1]), st.sigma * (float) Math.hypot(m[2], m[3]), fs, null);
        float ox = (float) (m[0] * st.dx + m[2] * st.dy);
        float oy = (float) (m[1] * st.dx + m[3] * st.dy);
        int ex = (int) Math.ceil(Math.abs(ox)) + 1, ey = (int) Math.ceil(Math.abs(oy)) + 1;
        int w = p.gw, h = p.gh;
        int x0 = Math.max(0, Math.min(p.x0, blurred.x0) - ex), y0 = Math.max(0, Math.min(p.y0, blurred.y0) - ey);
        int x1 = Math.min(w, Math.max(p.x1, blurred.x1) + ex), y1 = Math.min(h, Math.max(p.y1, blurred.y1) + ey);
        float ca = ((st.color >>> 24) & 0xFF) / 255f, cr = ((st.color >>> 16) & 0xFF) / 255f;
        float cg = ((st.color >>> 8) & 0xFF) / 255f, cb = (st.color & 0xFF) / 255f;
        final int px0 = p.x0, py0 = p.y0, px1 = p.x1, py1 = p.y1;
        final int[] px = p.px, bp = blurred.px;
        Rows.forEach(y0, y1, (long) (x1 - x0) * (y1 - y0), (ya, yb) -> {
            for (int y = ya; y < yb; y++) {
                int rb = p.row(y);
                boolean inRow = y >= py0 && y < py1;
                float sy = y - oy;
                int iy = (int) Math.floor(sy);
                float fy = sy - iy;
                int ra = rowOf(blurred, iy, h), rbb = rowOf(blurred, iy + 1, h);
                for (int x = x0; x < x1; x++) {
                    int base = inRow && x >= px0 && x < px1 ? px[rb + x] : 0;
                    // 影のアルファ（ずらした位置を線形補間。描画先の外は端の画素、形の外は透明）
                    float sx = x - ox;
                    int ix = (int) Math.floor(sx);
                    float fx = sx - ix;
                    float a00 = alphaAt(blurred, bp, ra, ix, w), a10 = alphaAt(blurred, bp, ra, ix + 1, w);
                    float a01 = alphaAt(blurred, bp, rbb, ix, w), a11 = alphaAt(blurred, bp, rbb, ix + 1, w);
                    float sa = ((a00 * (1 - fx) + a10 * fx) * (1 - fy) + (a01 * (1 - fx) + a11 * fx) * fy) / 255f * ca;
                    if (sa <= 0f) {
                        px[rb + x] = base;
                        continue;
                    }
                    float ba = (base >>> 24) / 255f, k = (1f - ba) * sa;
                    int oa = clamp255(ba + k);
                    px[rb + x] = (oa << 24) | (Math.min(oa, clamp255(((base >> 16) & 0xFF) / 255f + cr * k)) << 16)
                            | (Math.min(oa, clamp255(((base >> 8) & 0xFF) / 255f + cg * k)) << 8)
                            | Math.min(oa, clamp255((base & 0xFF) / 255f + cb * k));
                }
            }
        });
        p.rect(x0, y0, x1, y1);
    }

    /**
     * 面 {@code b} の行 {@code y}（描画先の外は端の行）の x = 0 の位置。面の矩形の外なら {@link Blur#NO_ROW}（位置は原点が矩形の左上なので負にも
     * なる。以前は -1 で表し、影の形の上の行を透明として読んだ）。
     */
    private static int rowOf(Plane b, int y, int h) {
        int q = y < 0 ? 0 : y >= h ? h - 1 : y;
        return q >= b.y0 && q < b.y1 ? b.row(q) : Blur.NO_ROW;
    }

    /** 面 {@code b} の行 {@code row}（{@link #rowOf}）の列 {@code x}（描画先の外は端の列）のアルファ。面の矩形の外は 0。 */
    private static float alphaAt(Plane b, int[] bp, int row, int x, int w) {
        if (row == Blur.NO_ROW) return 0f;
        int q = x < 0 ? 0 : x >= w ? w - 1 : x;
        return q >= b.x0 && q < b.x1 ? bp[row + q] >>> 24 : 0f;
    }

    /**
     * マスクの層 {@code layer}（描いた範囲 {@code region}。描いていなければ null）を、演算 {@code op} で下の層の結果 {@code below}（描いた範囲
     * {@code belowDrawn}）へ重ね、{@code layer} の画素を透明に戻す（{@code mask-composite}。M9-3B ②）。source-out・source-in は {@code layer}
     * の外の下の層を消すので、下の層の描いた範囲の全部を読む。{@code below} の変わりうる範囲（無ければ null）を返す。
     */
    static int[] composite(Pixmap layer, int[] region, Pixmap below, int[] belowDrawn, CompositeOp op) {
        int w = layer.width(), h = layer.height();
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
        if (region != null) {
            x0 = region[0]; y0 = region[1]; x1 = region[2]; y1 = region[3];
        }
        if (op.clearsOutside() && belowDrawn != null && belowDrawn[2] > belowDrawn[0] && belowDrawn[3] > belowDrawn[1]) {
            x0 = Math.min(x0, belowDrawn[0]); y0 = Math.min(y0, belowDrawn[1]);
            x1 = Math.max(x1, belowDrawn[2]); y1 = Math.max(y1, belowDrawn[3]);
        }
        x0 = Math.max(0, x0); y0 = Math.max(0, y0); x1 = Math.min(w, x1); y1 = Math.min(h, y1);
        if (x1 <= x0 || y1 <= y0) return null;
        int[] src = layer.pixels(), dst = below.pixels();
        for (int y = y0; y < y1; y++) {
            for (int i = y * w + x0, end = y * w + x1; i < end; i++) {
                int s = src[i], d = dst[i];
                int sa = s >>> 24, da = d >>> 24;
                dst[i] = switch (op) {
                    case ADD -> s == 0 ? d : SoftShapes.over(s, d);
                    case SUBTRACT -> scale(s, 255 - da);
                    case INTERSECT -> scale(s, da);
                    case EXCLUDE -> addPremul(scale(s, 255 - da), scale(d, 255 - sa));
                };
                src[i] = 0;
            }
        }
        return new int[]{x0, y0, x1, y1};
    }

    /** 事前乗算の画素 {@code px} の全ての成分に {@code a / 255} を掛ける。 */
    private static int scale(int px, int a) {
        if (a >= 255 || px == 0) return a <= 0 ? 0 : px;
        if (a <= 0) return 0;
        int r = 0;
        for (int shift = 0; shift < 32; shift += 8) r |= (((px >>> shift) & 0xFF) * a + 127) / 255 << shift;
        return r;
    }

    /** 事前乗算の画素の成分ごとの和（255 で止める）。 */
    private static int addPremul(int a, int b) {
        if (a == 0) return b;
        if (b == 0) return a;
        int r = 0;
        for (int shift = 0; shift < 32; shift += 8) r |= Math.min(255, ((a >>> shift) & 0xFF) + ((b >>> shift) & 0xFF)) << shift;
        return r;
    }

    /**
     * 層 {@code pm}（領域 {@code region}）にマスク画像 {@code mask}（領域 {@code maskRegion}）を掛ける。マスクの領域の外は 0（見えない）。
     * {@code luminance} なら輝度（事前乗算の色から）、そうでなければアルファ。
     */
    static void mask(Pixmap pm, int[] region, Pixmap mask, int[] maskRegion, boolean luminance) {
        int w = pm.width();
        int[] px = pm.pixels(), mp = mask.pixels();
        for (int y = region[1]; y < region[3]; y++) {
            for (int x = region[0]; x < region[2]; x++) {
                int i = y * w + x;
                int c = px[i];
                if (c == 0) continue;
                if (x < maskRegion[0] || x >= maskRegion[2] || y < maskRegion[1] || y >= maskRegion[3]) {
                    px[i] = 0;
                    continue;
                }
                int m = mp[i];
                if (luminance) {
                    px[i] = SoftShapes.scalePremul(c, (0.2126f * ((m >> 16) & 0xFF) + 0.7152f * ((m >> 8) & 0xFF) + 0.0722f * (m & 0xFF)) / 255f);
                } else {
                    // アルファ a は被覆の係数 f（0〜256）を (255·f) >> 8 で入れた値なので、a + 1 で f に戻す（a / 255 を丸め直すと 1 ずれ、
                    // background-clip: text の字が同じ色の字を直に描いたものと 1/255 違った。M9-3B ②）
                    int a = m >>> 24;
                    px[i] = a == 255 ? c : a == 0 ? 0 : SoftShapes.scale256(c, a + 1);
                }
            }
        }
    }

    /** 箱の座標の矩形 {@code box} を、姿勢 {@code pose} でデバイスへ写した覆いの箱（整数画素・描画先に収めたもの）。 */
    static int[] deviceBounds(float[] box, Matrix2D pose, int w, int h, int pad) {
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            double bx = (i & 1) == 0 ? box[0] : box[2], by = (i & 2) == 0 ? box[1] : box[3];
            double dx = pose.applyX(bx, by), dy = pose.applyY(bx, by);
            x0 = Math.min(x0, dx);
            x1 = Math.max(x1, dx);
            y0 = Math.min(y0, dy);
            y1 = Math.max(y1, dy);
        }
        return new int[]{(int) Math.max(0, Math.floor(x0) - pad), (int) Math.max(0, Math.floor(y0) - pad),
                (int) Math.min(w, Math.ceil(x1) + pad), (int) Math.min(h, Math.ceil(y1) + pad)};
    }

    /** 箱の 1 単位が何画素か（GPU の {@code uShapeScale} と同じ）。 */
    static float shapeScale(Matrix2D pose) {
        return (float) Math.sqrt(Math.abs(pose.determinant()));
    }

    /**
     * 層 {@code pm}（領域 {@code region}）を祖先の切り抜き {@code clip}（デバイス画素）で切る。外は 0、縁は覆い率で薄める（フィルターで外へ
     * 広がった画素を、祖先の {@code overflow} と角丸の中に収める。M9-1 ①）。
     */
    static void clipTo(Pixmap pm, int[] region, Clip clip) {
        int w = pm.width();
        int[] px = pm.pixels();
        for (int y = region[1]; y < region[3]; y++) {
            for (int x = region[0]; x < region[2]; x++) {
                int c = px[y * w + x];
                if (c == 0) continue;
                float k = clip.coverage(x + 0.5, y + 0.5);
                if (k < 1f) px[y * w + x] = k <= 0f ? 0 : SoftShapes.scalePremul(c, k);
            }
        }
    }

    /**
     * 層 {@code pm}（領域 {@code region}）を {@code clip-path} の図形で切る。図形の外は 0、縁は覆い率で薄める。辺の多い多角形はラスタの覆い率で
     * 切る（{@link ClipCoverage}。M9-3B ②）。
     */
    static void clip(Pixmap pm, int[] region, ClipShape shape, Matrix2D pose) {
        ClipCoverage cov = ClipCoverage.of(shape, pose, region);
        if (cov == null) {
            return;
        }
        int w = pm.width();
        int[] px = pm.pixels();
        for (int y = region[1]; y < region[3]; y++) {
            for (int x = region[0]; x < region[2]; x++) {
                int c = px[y * w + x];
                if (c == 0) continue;
                px[y * w + x] = SoftShapes.scalePremul(c, cov.at(x, y));
            }
        }
    }

    /**
     * {@code backdrop-filter} の貼る範囲と読む範囲（{@code w × h} の画素の上のデバイス画素）: {@code {貼る x0, y0, x1, y1, 読む x0, y0, x1, y1}}。
     * 貼る範囲は {@code shape}（箱の角丸）と {@code clip} と祖先の切り抜き {@code ancestors}（null 可）の外接矩形、読む範囲はそれを加工が
     * 届く幅だけ広げたもの。何もしなければ null。
     */
    static int[] backdropArea(int w, int h, List<FilterOp> ops, double[] map, Matrix2D pose, ClipShape shape, ClipShape clip, Clip ancestors,
                              float opacity) {
        if (pose.invert() == null || opacity <= 0f) return null;
        int[] area = deviceBounds(shape.bounds(), pose, w, h, 1);
        if (clip != null) {
            int[] c = deviceBounds(clip.bounds(), pose, w, h, 1);
            area = new int[]{Math.max(area[0], c[0]), Math.max(area[1], c[1]), Math.min(area[2], c[2]), Math.min(area[3], c[3])};
        }
        if (ancestors != null) {
            area = new int[]{Math.max(area[0], ancestors.x0()), Math.max(area[1], ancestors.y0()), Math.min(area[2], ancestors.x1()),
                    Math.min(area[3], ancestors.y1())};
        }
        if (area[2] <= area[0] || area[3] <= area[1]) return null;
        // 加工の入力は、ぼかしが届く範囲まで広げる
        float reach = 0f;
        for (Stage st : stages(ops)) {
            if (st.kind == Kind.BLUR || st.kind == Kind.DROP) {
                reach += 3f * st.sigma * (float) Math.max(Math.hypot(map[0], map[1]), Math.hypot(map[2], map[3]))
                        + (st.kind == Kind.DROP ? Math.abs(st.dx) + Math.abs(st.dy) : 0f);
            }
        }
        int m = (int) Math.ceil(reach) + 2;
        return new int[]{area[0], area[1], area[2], area[3], Math.max(0, area[0] - m), Math.max(0, area[1] - m), Math.min(w, area[2] + m),
                Math.min(h, area[3] + m)};
    }

    /**
     * {@code backdrop-filter}: 背景の絵 {@code source} のうち {@code shape}（箱の角丸）の中を {@code ops} で加工し、{@code parent} へ貼る
     * （{@code areas} は {@link #backdropArea}）。貼る強さは 形の覆い率 × {@code clip} の覆い率 × 祖先の切り抜き {@code ancestors}（null 可。
     * M9-1 ①）の覆い率 × {@code opacity}。加工した絵と背景の絵を、
     * この強さで混ぜる（{@code 背景 * (1-k) + 加工 * k}）。背景は親の絵そのもの（{@code composed} が偽。親の読む範囲を {@code scratch} へ写す）か、
     * 保つ層の描画器が段と層を重ねて {@code scratch} の読む範囲へ描いた下の絵（{@code composed}。M3g-9: 貼る範囲は先に親へ写して混ぜる元にする。
     * 背景は不透明なので、親の段に下の絵を写しても重ねた絵は同じ）。{@code scratch} は読む範囲の外が 0 の作業用の画素（加工した範囲は使ったあと
     * 0 に戻す）。{@code under} は親の絵を写すときに下へ敷く塗りの色（事前乗算。根のグループの背景は UA の塗りの色の上。0 なら敷かない。M9-1 ②。
     * 混ぜる元は親の絵のまま: 加工した絵が不透明なら、混ぜてから塗りの色を敷いても、敷いてから混ぜても同じ）。貼った範囲（デバイス画素）を返す。
     */
    static int[] backdrop(Pixmap parent, Pixmap scratch, boolean composed, int under, int[] areas, List<FilterOp> ops, double[] map, Matrix2D pose,
                          ClipShape shape, ClipShape clip, Clip ancestors, float opacity, FilterScratch fs) {
        Matrix2D inv = pose.invert();
        int w = parent.width();
        int[] area = {areas[0], areas[1], areas[2], areas[3]}, in = {areas[4], areas[5], areas[6], areas[7]};
        int[] sp = scratch.pixels(), pp = parent.pixels(), bp = pp;
        if (composed) {
            for (int y = area[1]; y < area[3]; y++) System.arraycopy(sp, y * w + area[0], pp, y * w + area[0], area[2] - area[0]);
        } else {
            for (int y = in[1]; y < in[3]; y++) {
                System.arraycopy(pp, y * w + in[0], sp, y * w + in[0], in[2] - in[0]);
                if (under != 0) under(sp, y * w + in[0], y * w + in[2], under);
            }
        }
        int[] out = filter(scratch, in, ops, map, fs);
        float scale = shapeScale(pose);
        ClipCoverage clipCov = clip == null ? null : ClipCoverage.of(clip, pose, area);
        for (int y = area[1]; y < area[3]; y++) {
            for (int x = area[0]; x < area[2]; x++) {
                float k = shape.coverage(inv, scale, x, y);
                if (k <= 0f) continue;
                if (clipCov != null) k *= clipCov.at(x, y);
                if (ancestors != null) k *= ancestors.coverage(x + 0.5, y + 0.5);
                k *= opacity;
                if (k <= 0f) continue;
                int i = y * w + x;
                boolean inside = x >= out[0] && x < out[2] && y >= out[1] && y < out[3];
                int f = inside ? sp[i] : 0;
                pp[i] = mix(bp[i], f, k);
            }
        }
        for (int y = out[1]; y < out[3]; y++) java.util.Arrays.fill(sp, y * w + out[0], y * w + out[2], 0);
        return area;
    }

    /** {@code px} の {@code [from, to)} の画素の下へ、事前乗算の色 {@code c} を敷く（{@code px = px over c}。M9-1 ②）。 */
    static void under(int[] px, int from, int to, int c) {
        for (int i = from; i < to; i++) {
            int p = px[i];
            if (p >>> 24 == 0xFF) continue;
            px[i] = p == 0 ? c : SoftShapes.over(p, c);
        }
    }

    /** 事前乗算の ARGB を {@code a * (1-k) + b * k} で混ぜる。 */
    private static int mix(int a, int b, float k) {
        int r = 0;
        for (int s = 0; s <= 24; s += 8) {
            float v = ((a >>> s) & 0xFF) * (1f - k) + ((b >>> s) & 0xFF) * k;
            r |= clamp255(v / 255f) << s;
        }
        return r;
    }
}

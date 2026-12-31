package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.box_painting.animated_values.AnimatedValues;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Group;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Resolved;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.Layerization;
import io.github.bulixengine.core.l2_document.css.animation.MotionCurve;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.OpItem;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollLayering;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 走査器（{@link SceneWalker}）の姿勢（BX-206B。走査器から分けた）: 錨（{@link WalkAnchor}）ごとに 1 度だけ作る姿勢（親の錨から引き継ぐ
 * 変形）・祖先の不透明度・グループの鎖と、項目の姿勢（補間の無い項目は親の錨のものを共有する）。平行移動は錨の姿勢を作るときに足す（スクロールの
 * 移動は走査が錨に書いたもの、利用者の移動は同じ ID の最初の錨へ 1 度だけ）。1 回の走査の間だけ使い、前のフレームの姿勢は使い回さない。
 *
 * <p>錨の今の値（変形・不透明度）は property tree の動いている値（{@link MotionFrame}。論理の側が目標を渡した不変の曲線。BX-281）をこの走査の時刻で
 * 引き、曲線の無い錨は錨の静的な値を使う。部品（背景・文字）の色も同じ節の曲線から引く（BX-282。描画の側は補間の表を持たない。値の入れ物は
 * 走査の間だけ使い回す）。</p>
 *
 * <p><b>保つ層</b>（BX-299。計画書 §1.20 決定 CJ）: 層割り（{@link Layerization}）の層の錨では、子孫が基準にする姿勢を層の画素の座標
 * （錨の局所の座標を層の倍率で写し、部分木の包含矩形を原点に寄せたもの。{@link #base}）にし、祖先の不透明度とグループの鎖を断つ。錨自身の姿勢は
 * 合成の先（根）の座標のまま（描画側が層の画素を重ねる姿勢）。項目のクリップの持ち主は、層の錨を越えて探さない（{@link LayerContext#OUTSIDE}。祖先の切り抜きは
 * 描画側が重ねるときに掛ける）。</p>
 */
final class WalkPoses {
    /** 保つ層の画素の縁の余白（画素。双一次で写すときに縁の外を透明として読む）。 */
    static final int PAD = 2;
    /** 保つ層の画素の 1 辺の上限（越えるなら倍率を下げる）。 */
    static final double MAX_PX = 8192;
    /**
     * 保つ層の窓（BX-301 ②）の格子（層の画素）: 窓の縁をこの倍数へ外へ広げてそろえるので、層が動いても窓は格子をまたぐまで同じ値で、画素を
     * 描き直さない（Chrome の interest rect と同じ働き）。
     */
    static final int WINDOW_GRID = 256;
    /** 窓を画面に見える範囲から広げる余白（層の画素。フィルターの届く距離は別に足す）。 */
    static final int WINDOW_MARGIN = 64;

    float scrollSnapDpr;
    long built;
    private final PoseMath poseMath = new PoseMath();
    private Matrix2D frame = Matrix2D.IDENTITY;
    private double now;
    /** 部品の値の入れ物（1 回の走査の間、部品ごとに別の実体。走査をまたいで使い回す）。 */
    private AnimatedValues[] pool = new AnimatedValues[64];
    private int poolN;
    /** 直近の {@link #anim} の部品の曲線（無ければ null）。 */
    private MotionCurve itemCurve;
    private MotionFrame motion = MotionFrame.NONE;
    private Layerization layers = Layerization.NONE;
    /** 合成の先（画面）のデバイス画素の範囲 {@code [0, viewW) × [0, viewH)}（保つ層の窓を決める。0 以下なら窓を絞らない）。 */
    private double viewW, viewH;
    private int seq;
    /** 利用者の平行移動の表の ID → 番号と移動量（1 回の走査の間だけ。姿勢を作るときに、同じ ID の最初の錨へ 1 度だけ足す）。 */
    private final Map<String, Integer> offsetOf = new HashMap<>();
    private float[] offDx = new float[8], offDy = new float[8];

    void begin(Matrix2D frame, double now, PaintOffsets offsets, MotionFrame motion, Layerization layers, double viewW, double viewH) {
        this.frame = frame;
        this.viewW = viewW;
        this.viewH = viewH;
        this.now = now;
        this.motion = motion != null ? motion : MotionFrame.NONE;
        this.layers = layers != null ? layers : Layerization.NONE;
        this.poolN = 0;
        this.itemCurve = null;
        this.seq = 0;
        offsetOf.clear();
        if (offsets == null || offsets.isEmpty()) return;
        collectOffsets(offsets); // 不変の表（BX-273）
    }

    void end() {
        offsetOf.clear();
        itemCurve = null;
        motion = MotionFrame.NONE;
        layers = Layerization.NONE;
    }

    /** 走査の動いている値（{@link #begin} で渡したもの）。 */
    MotionFrame motion() { return motion; }

    /** 合成の先のデバイス画素の幅と高さ（{@link #begin} で渡したもの）。 */
    double viewW() { return viewW; }

    double viewH() { return viewH; }

    /** 走査の層割り（{@link #begin} で渡したもの。層を保たない走査では空）。 */
    Layerization layers() { return layers; }

    /**
     * 錨 {@code a} が保つ層の錨なら層割りの位置、そうでなければ -1（節の錨と、スクロールの中身の節の錨〈コンテナの鍵の中身の層。BX-313F〉だけ。
     * 錨ごとに 1 度だけ引く）。
     */
    int retainedIndex(WalkAnchor a) {
        if (a == null || layers.isEmpty()) return -1;
        if (a.retained == WalkAnchor.UNKNOWN) {
            int r = -1;
            if (a.item instanceof OpItem it) { // 鍵の無いスクロールの中身の節はビューポートの中身（BX-356 ④。ScrollLayering#contentKey）
                if (it.motionKey() != 0 && it.isNodeAnchor()) r = layers.indexOfKey(it.motionKey());
                else if (it.type() == ElementType.NODE && isScrollContent(it)) r = layers.indexOfKey(ScrollLayering.contentKey(it.motionKey()));
            }
            a.retained = r;
        }
        return a.retained;
    }

    /** 錨 {@code a}（無ければ根）の子孫が属する保つ層（根の段は -1）: 自分か一番近い祖先の保つ層の錨。錨ごとに 1 度だけ求めて錨に書く。 */
    int surfaceOf(WalkAnchor a) {
        if (a == null || layers.isEmpty()) return -1;
        WalkAnchor x = a;
        int s = -1;
        for (int guard = 0; x != null && guard < 1024; guard++, x = x.parent) {
            if (x.surface != WalkAnchor.UNKNOWN) {
                s = x.surface;
                break;
            }
            int i = retainedIndex(x);
            if (i >= 0) {
                s = i;
                break;
            }
        }
        for (WalkAnchor y = a; y != x && y != null; y = y.parent) y.surface = s;
        if (x != null) x.surface = s;
        return s;
    }

    /** この走査で番号を振った錨の数。 */
    int seqCount() { return seq; }

    Matrix2D frame() { return frame; }

    /**
     * グループの効果の内側の保つ層 {@code li}（{@link Layerization#nested}）の錨 {@code a} の、今の姿勢で写した層の包含矩形の画面の範囲（CSS px）を
     * 祖先のフィルターの届く幅だけ広げて {@code out} に入れて返す（BX-303: 層を写すグループの層は、層の前と今の範囲を描き直す）。
     */
    float[] nestedBounds(WalkAnchor a, int li, float[] out) {
        Resolved dev = anchor(a);
        PaintItem el = a.item;
        SceneLayer l = layers.layer(li);
        boolean rel = el.relativeOrigin();
        double ox = rel ? 0.0 : el.x(), oy = rel ? 0.0 : el.y();
        OutsideSceneRecord.rect(ox + l.boundsMinX - 1, oy + l.boundsMinY - 1, ox + l.boundsMaxX + 1, oy + l.boundsMaxY + 1, dev.pose(), frame, out);
        return OutsideSceneRecord.spread(out, frame, dev.groups());
    }

    private void collectOffsets(PaintOffsets eff) {
        int n = eff.size();
        if (offDx.length < n) {
            offDx = new float[Math.max(n, offDx.length * 2)];
            offDy = new float[offDx.length];
        }
        for (int k = 0; k < n; k++) {
            if (offsetOf.putIfAbsent(eff.idAt(k), k) != null) continue;
            offDx[k] = eff.dxAt(k);
            offDy[k] = eff.dyAt(k);
        }
    }

    /** 錨 {@code a} の走査の中の通し番号（グループの錨の番号。初めて聞いたときに振る）。 */
    int seqOf(WalkAnchor a) {
        if (a.seq < 0) a.seq = seq++;
        return a.seq;
    }

    /** 錨 {@code a} の動いている値の曲線（無ければ null。1 度だけ引く）。 */
    MotionCurve curve(WalkAnchor a) {
        if (!a.curveLooked) {
            a.curveLooked = true;
            a.curve = motion.anchorCurve(a.item);
        }
        return a.curve;
    }

    /** 錨 {@code a} の今の値（曲線があればこの走査の時刻の値、無ければ錨の静的な値）。 */
    AnimatedValues values(WalkAnchor a) {
        MotionCurve c = curve(a);
        AnimatedValues v = a.values;
        if (c != null) {
            PaintItem el = a.item; // 節の錨: 不透明度と変形の遷移を足し、色は静的な値のまま
            c.sample(now, el.opacity(), el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(), el.skew(), el.color(), el.bgColor(),
                    a.refW, a.refH, el.animDef(), true, false, v);
        } else {
            PaintItem el = a.item;
            v.set(el.opacity(), el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(), el.skew(), el.color(), el.bgColor());
        }
        return v;
    }

    /**
     * 部品 {@code el} の今の値（色は節の曲線から引く。曲線の無い節・補間を受けない部品は静的な値）と、描くときに読むスタイルの写し。入れ物は
     * この走査の間だけ有効。
     */
    AnimatedValues anim(PaintItem el) {
        if (poolN == pool.length) pool = java.util.Arrays.copyOf(pool, poolN * 2);
        AnimatedValues v = pool[poolN];
        if (v == null) v = pool[poolN] = new AnimatedValues();
        poolN++;
        MotionCurve c = motion.itemCurve(el);
        boolean inherited = c != null && MotionFrame.inheritsColor(el);
        itemCurve = c;
        if (c != null) {
            c.sampleItem(now, el.opacity(), el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(), el.skew(), el.color(),
                    el.bgColor(), el.width(), el.height(), el.animDef(), inherited, el.transitionDuration() > 0, v);
        } else {
            v.set(el.opacity(), el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(), el.skew(), el.color(), el.bgColor());
        }
        v.style(el);
        return v;
    }

    /** 直近の {@link #anim} の部品の曲線（無ければ null）。 */
    MotionCurve itemCurve() {
        return itemCurve;
    }

    /** 錨 {@code a} の姿勢（無ければ null。このフレームで 1 度だけ作る）。 */
    Resolved anchor(WalkAnchor a) {
        if (a == null) return null;
        Resolved r = a.resolved;
        if (r != null || a.resolving) return r;
        a.resolving = true; // 親子が輪になっていても止まる
        Resolved parent;
        try {
            parent = base(a.parent);
            AnimatedValues av = values(a);
            boolean node = a.item.type() == ElementType.NODE;
            r = parent != null && !node && isIdentityGeometry(av) ? parent : build(a.item, a, parent, av);
        } finally {
            a.resolving = false;
        }
        a.resolved = r;
        int li = retainedIndex(a);
        if (li >= 0) a.inner = local(a, li, r, parent);
        return r;
    }

    /** 錨 {@code a}（無ければ null）の子孫が基準にする姿勢: 保つ層の錨なら層の画素の座標の姿勢、そうでなければ錨の姿勢。 */
    Resolved base(WalkAnchor a) {
        if (a == null) return null;
        Resolved r = anchor(a);
        return a.inner != null ? a.inner : r;
    }

    /**
     * 保つ層 {@code li} の錨 {@code a}（姿勢 {@code device}・親の基準 {@code parent}）の、子孫が基準にする姿勢: 錨の局所の座標（項目の座標）を、
     * 層の倍率 × 親の基準の倍率で写し、部分木の包含矩形の左上を {@link #PAD} の位置へ寄せた（整数の画素に揃えた）層の画素の座標から、窓
     * （{@link #window}）の左上を引いたもの。不透明度とグループは断つ。窓の大きさを錨に書く。
     */
    private Resolved local(WalkAnchor a, int li, Resolved device, Resolved parent) {
        if (layers.isScroll(li)) return scrollLocal(a, device, parent);
        PaintItem el = a.item;
        SceneLayer l = layers.layer(li);
        boolean rel = el.relativeOrigin();
        double ox = rel ? 0.0 : el.x(), oy = rel ? 0.0 : el.y();
        float[] cb = layers.bounds(li); // 自分の変形の前の範囲（変形は重ねるときに掛ける。BX-297）
        double x0 = ox + cb[0], y0 = oy + cb[1], x1 = ox + cb[2], y1 = oy + cb[3];
        Matrix2D b = parent != null ? parent.pose() : frame;
        double k = layers.scale(li) * b.meanScale();
        k /= Layerization.blurDivisor(l, k); // ぼかした層は縮めて持つ（BX-301 ③）
        double side = Math.max(x1 - x0, y1 - y0);
        if (side * k > MAX_PX) k = MAX_PX / side;
        if (!(k > 0.0) || !Double.isFinite(k)) k = 1.0;
        a.envelope = envelope(a, b, x0 - (PAD + 2) / k, y0 - (PAD + 2) / k, x1 + (PAD + 2) / k, y1 + (PAD + 2) / k, a.envelope);
        double fx = Math.floor(x0 * k), fy = Math.floor(y0 * k);
        int fullW = (int) Math.ceil(x1 * k - fx) + 2 * PAD, fullH = (int) Math.ceil(y1 * k - fy) + 2 * PAD;
        Matrix2D p0 = new Matrix2D(k, 0.0, 0.0, k, PAD - fx, PAD - fy);
        double reach = l.effects() != null ? l.effects().filterReach() * k : 0.0;
        int[] win = window(p0, device.pose(), fullW, fullH, reach, a.window);
        a.window = win;
        a.innerW = win[2] - win[0];
        a.innerH = win[3] - win[1];
        Matrix2D pose = new Matrix2D(k, 0.0, 0.0, k, PAD - fx - win[0], PAD - fy - win[1]);
        view(a, device.pose(), pose);
        return new Resolved(pose, 1f, 1f, List.of(), device.anim());
    }

    /**
     * 保つ層の錨 {@code a}（錨の姿勢 {@code d}・子孫の層の画素の姿勢 {@code pose}）の、層の画素からビューポートの座標への写しと窓の矩形を錨に書く
     * （中身の子をたどる範囲。{@link #viewOf}。BX-313F でスクロールの中身の層、BX-313K で全ての保つ層: 以前はほかの層の中身を根の段の範囲で飛ばし、
     * 層の中だけが変わるフレームに層の範囲を描かなかった）。変形の下の子は組む座標が描く位置を表さず、もともとカリングしない（{@code WalkBox}）。
     */
    private void view(WalkAnchor a, Matrix2D d, Matrix2D pose) {
        Matrix2D inv = pose.invert(), fi = frame.invert(); // 窓（層の画素）→ 画面 → ビューポートの座標
        if (inv == null || fi == null) return;
        double[] v = boxScratch2;
        a.viewMap = fi.multiply(d.multiply(inv));
        corners(a.viewMap, 0.0, 0.0, a.innerW, a.innerH, v);
        a.view = new float[]{(float) v[0], (float) v[1], (float) v[2], (float) v[3]};
    }

    /**
     * スクロールの中身の層の錨 {@code a}（姿勢 {@code device}・親〈コンテナ〉の基準 {@code parent}）の、子孫が基準にする姿勢（BX-313F）: 中身の局所の
     * 座標を親の基準の倍率で写した層の画素（中身の座標。スクロール量に依らない）から窓の左上を引いたもの。窓はコンテナの枠の画面に見える所を
     * 含むタイル（{@link #SCROLL_TILE}）の格子の矩形で、大きさは枠（画面で抑える）よりタイル 1 つ大きい一定の値（スクロールで窓が動いても大きさが
     * 変わらず、描画器は前の画素をタイルの単位でずらして使う）。軸に沿う姿勢では錨の位置の小数の部分を層の画素に持たせ（層を整数のずれで重ねる。
     * 一から描いた絵と同じ画素）、動く範囲はコンテナの枠（中身は枠の切り取りの中だけに見える）。窓のビューポートの座標を錨に書く（中身の子を
     * たどる範囲）。
     */
    private Resolved scrollLocal(WalkAnchor a, Resolved device, Resolved parent) {
        PaintItem el = a.item;
        Matrix2D b = parent != null ? parent.pose() : frame, d = device.pose();
        double k = b.meanScale();
        if (!(k > 0.0) || !Double.isFinite(k)) k = 1.0;
        double[] box = boxScratch; // コンテナの枠（中身の節の矩形は動かす前の枠）の画面の範囲
        corners(b, el.x(), el.y(), el.x() + el.width(), el.y() + el.height(), box);
        double vx0 = box[0], vy0 = box[1], vx1 = box[2], vy1 = box[3];
        if (viewW > 0 && viewH > 0) {
            vx0 = Math.max(vx0, 0.0);
            vy0 = Math.max(vy0, 0.0);
            vx1 = Math.min(vx1, viewW);
            vy1 = Math.min(vy1, viewH);
        }
        boolean axis = d.b() == 0.0 && d.c() == 0.0 && d.a() == k && d.d() == k;
        double fx = 0.0, fy = 0.0, sx = 0.0, sy = 0.0; // 位置の小数の部分と、画面 → 層の画素（中身の座標）のずれ
        if (axis) { // 位置は 1/256 画素に丸めてから整数と端数に分ける（float の補間の誤差で端数が揺れて層を描き直さない）
            double ex = Math.rint(d.e() * PHASE) / PHASE, ey = Math.rint(d.f() * PHASE) / PHASE;
            sx = Math.floor(ex);
            sy = Math.floor(ey);
            fx = ex - sx;
            fy = ey - sy;
        } else {
            Matrix2D inv = d.invert();
            if (inv != null && inv.isFinite()) {
                double[] lb = boxScratch2;
                corners(Matrix2D.scale(k, k).multiply(inv), vx0, vy0, vx1, vy1, lb);
                vx0 = lb[0];
                vy0 = lb[1];
                vx1 = lb[2];
                vy1 = lb[3];
            }
        }
        int t = SCROLL_TILE;
        double side = viewW > 0 ? Math.min(box[2] - box[0], viewW) : box[2] - box[0];
        double sideY = viewH > 0 ? Math.min(box[3] - box[1], viewH) : box[3] - box[1];
        int lw = ((int) Math.ceil(Math.max(1.0, side) / t) + 1) * t, lh = ((int) Math.ceil(Math.max(1.0, sideY) / t) + 1) * t;
        double ax0 = vx1 > vx0 ? vx0 - sx : 0.0, ay0 = vy1 > vy0 ? vy0 - sy : 0.0;
        int ox = (int) Math.floor(ax0 / t) * t, oy = (int) Math.floor(ay0 / t) * t;
        int[] win = a.window != null ? a.window : new int[4];
        win[0] = ox;
        win[1] = oy;
        win[2] = ox + lw;
        win[3] = oy + lh;
        a.window = win;
        a.innerW = lw;
        a.innerH = lh;
        int[] env = a.envelope != null ? a.envelope : new int[4];
        env[0] = (int) Math.floor(box[0]) - 2;
        env[1] = (int) Math.floor(box[1]) - 2;
        env[2] = (int) Math.ceil(box[2]) + 2;
        env[3] = (int) Math.ceil(box[3]) + 2;
        a.envelope = env;
        Matrix2D pose = new Matrix2D(k, 0.0, 0.0, k, fx - ox, fy - oy);
        view(a, d, pose);
        return new Resolved(pose, 1f, 1f, List.of(), device.anim());
    }

    /**
     * 保つ層の錨 {@code a} の、層の画素の鋏 {@code scissor}（{@code {x, y, 幅, 高さ}} の列）をビューポートの座標の矩形
     * （{@code {x0, y0, x1, y1}} の列）へ写す（中身の子をたどる範囲。BX-313K）。写しが無ければ窓の全部（{@link WalkAnchor#view}）。返す配列は錨が
     * 使い回す（次の呼び出しまで有効。持つ側は写す: {@link WalkBox#cullTo}）。大きさ 0 の鋏は 0 の矩形にする。
     */
    float[] viewOf(WalkAnchor a, int[] scissor) {
        if (a.viewMap == null) return a.view;
        float[] out = a.redrawView;
        if (out == null || out.length != scissor.length) out = a.redrawView = new float[scissor.length];
        double[] v = boxScratch2;
        for (int o = 0; o + 3 < scissor.length; o += 4) {
            if (scissor[o + 2] <= 0 || scissor[o + 3] <= 0) {
                out[o] = out[o + 1] = out[o + 2] = out[o + 3] = 0f;
                continue;
            }
            corners(a.viewMap, scissor[o], scissor[o + 1], scissor[o] + scissor[o + 2], scissor[o + 1] + scissor[o + 3], v);
            out[o] = (float) v[0];
            out[o + 1] = (float) v[1];
            out[o + 2] = (float) v[2];
            out[o + 3] = (float) v[3];
        }
        return out;
    }

    /** スクロールの中身の層の窓の格子と大きさの単位（層の画素。CPU の置き場のタイルと同じ。BX-313F）。 */
    static final int SCROLL_TILE = 64;
    /** スクロールの中身の層の位置の端数を丸める細かさ（1 画素の分割数。2 の冪なので丸めた値は double で正確）。 */
    private static final double PHASE = 256.0;
    private final double[] boxScratch = new double[4], boxScratch2 = new double[4];

    /** 矩形 {@code [x0, x1) × [y0, y1)} を {@code m} で写した外接矩形を {@code out} に書く。 */
    private static void corners(Matrix2D m, double x0, double y0, double x1, double y1, double[] out) {
        double ax = m.applyX(x0, y0), ay = m.applyY(x0, y0), bx = m.applyX(x1, y0), by = m.applyY(x1, y0);
        double cx = m.applyX(x1, y1), cy = m.applyY(x1, y1), dx = m.applyX(x0, y1), dy = m.applyY(x0, y1);
        out[0] = Math.min(Math.min(ax, bx), Math.min(cx, dx));
        out[1] = Math.min(Math.min(ay, by), Math.min(cy, dy));
        out[2] = Math.max(Math.max(ax, bx), Math.max(cx, dx));
        out[3] = Math.max(Math.max(ay, by), Math.max(cy, dy));
    }

    private final float[] reach = new float[12];
    private final io.github.bulixengine.core.l2_document.css.animation.PoseScratch reachScratch = new io.github.bulixengine.core.l2_document.css.animation.PoseScratch();

    /**
     * 保つ層の動く範囲（BX-301 ②。決定 CM。画面の画素 {@code {x0, y0, x1, y1}} を {@code out}〔null なら作る〕に書いて返す。見積もれなければ null）:
     * 錨 {@code a} の局所の座標の矩形 {@code [x0, x1) × [y0, y1)}（層の画素の全部）が、補間の全部の時刻の変形（{@link MotionCurve#reach}。曲線が
     * 無ければ静的な変形）で写る範囲を、親の基準の姿勢 {@code base}（動かない。層割りは動く祖先の下の層を保たない）で画面へ写した外接矩形。
     * 回転か傾きがあれば変形の原点の周りの円（半径は最大の拡大率 ×〈1 + 傾きの正接〉× 原点から角までの距離）、無ければ拡大の範囲で写した矩形に、
     * 平行移動の範囲を足す。時刻に依らない値で、段のタイルの併合（{@code RetainedSegments}）が使う。
     */
    private int[] envelope(WalkAnchor a, Matrix2D base, double x0, double y0, double x1, double y1, int[] out) {
        PaintItem el = a.item;
        boolean rel = el.relativeOrigin();
        float w = el.width(), h = el.height();
        float[] r = reach;
        MotionCurve curve = curve(a);
        if (curve != null) {
            curve.reach(el.animDef(), el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(), el.skew(), a.refW, a.refH, reachScratch, r);
        } else {
            MotionCurve.still(el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(), el.skew(), r);
        }
        for (float f : r) if (!Float.isFinite(f)) return null;
        if (Math.max(Math.abs(r[10]), Math.abs(r[11])) >= 80f) return null; // 傾きが大きすぎる
        double px = rel ? el.x() : 0.0, py = rel ? el.y() : 0.0;
        double lx = (rel ? 0.0 : el.x()) + w * el.originX(), ly = (rel ? 0.0 : el.y()) + h * el.originY();
        double qx0, qy0, qx1, qy1; // 平行移動の前の、原点の周りの範囲（局所の座標）
        boolean turns = r[8] != 0f || r[9] != 0f || r[10] != 0f || r[11] != 0f;
        if (turns) {
            double tan = Math.max(Math.abs(Math.tan(Math.toRadians(r[10]))), Math.abs(Math.tan(Math.toRadians(r[11]))));
            double s = Math.max(Math.max(Math.abs(r[4]), Math.abs(r[5])), Math.max(Math.abs(r[6]), Math.abs(r[7]))) * (1.0 + tan);
            double dx = Math.max(Math.abs(x0 - lx), Math.abs(x1 - lx)), dy = Math.max(Math.abs(y0 - ly), Math.abs(y1 - ly));
            double rad = s * Math.hypot(dx, dy);
            qx0 = lx - rad;
            qx1 = lx + rad;
            qy0 = ly - rad;
            qy1 = ly + rad;
        } else {
            qx0 = lx + Math.min(Math.min(r[4] * (x0 - lx), r[4] * (x1 - lx)), Math.min(r[5] * (x0 - lx), r[5] * (x1 - lx)));
            qx1 = lx + Math.max(Math.max(r[4] * (x0 - lx), r[4] * (x1 - lx)), Math.max(r[5] * (x0 - lx), r[5] * (x1 - lx)));
            qy0 = ly + Math.min(Math.min(r[6] * (y0 - ly), r[6] * (y1 - ly)), Math.min(r[7] * (y0 - ly), r[7] * (y1 - ly)));
            qy1 = ly + Math.max(Math.max(r[6] * (y0 - ly), r[6] * (y1 - ly)), Math.max(r[7] * (y0 - ly), r[7] * (y1 - ly)));
        }
        qx0 += px + r[0];
        qx1 += px + r[1];
        qy0 += py + r[2];
        qy1 += py + r[3];
        double ax = base.applyX(qx0, qy0), ay = base.applyY(qx0, qy0), bx = base.applyX(qx1, qy0), by = base.applyY(qx1, qy0);
        double cx = base.applyX(qx1, qy1), cy = base.applyY(qx1, qy1), dx = base.applyX(qx0, qy1), dy = base.applyY(qx0, qy1);
        double ex0 = Math.min(Math.min(ax, bx), Math.min(cx, dx)), ey0 = Math.min(Math.min(ay, by), Math.min(cy, dy));
        double ex1 = Math.max(Math.max(ax, bx), Math.max(cx, dx)), ey1 = Math.max(Math.max(ay, by), Math.max(cy, dy));
        if (!(Math.abs(ex0) < 1e8 && Math.abs(ey0) < 1e8 && Math.abs(ex1) < 1e8 && Math.abs(ey1) < 1e8)) return null;
        int[] e = out != null ? out : new int[4];
        e[0] = (int) Math.floor(ex0) - 2;
        e[1] = (int) Math.floor(ey0) - 2;
        e[2] = (int) Math.ceil(ex1) + 2;
        e[3] = (int) Math.ceil(ey1) + 2;
        return e;
    }

    /**
     * 保つ層の窓（BX-301 ②。層の画素 {@code [0, fullW) × [0, fullH)} のうち画素にする範囲 {@code {x0, y0, x1, y1}} を {@code out}〔null なら作る〕に
     * 書いて返す）: 合成の先（画面）を層の画素へ逆に写した外接矩形を、余白 {@link #WINDOW_MARGIN} とフィルターの届く距離 {@code reach} だけ広げ、
     * 格子 {@link #WINDOW_GRID} の倍数へ外へそろえて包含矩形で切ったもの。今の姿勢 {@code device}（局所 → 画面）と画面の大きさだけで決まる値で、
     * 前のフレームの窓を読まない（格子が揃えるので、層が少し動いても同じ窓）。逆に写せない姿勢・画面の大きさが無いときは包含矩形の全部。
     * 画面に全く掛からない層は 1 画素の窓（中身を描かない）。
     */
    int[] window(Matrix2D p0, Matrix2D device, int fullW, int fullH, double reach, int[] out) {
        int[] w = out != null ? out : new int[4];
        Matrix2D inv = device.invert();
        if (viewW <= 0 || viewH <= 0 || inv == null || !inv.isFinite()) {
            w[0] = 0;
            w[1] = 0;
            w[2] = fullW;
            w[3] = fullH;
            return w;
        }
        Matrix2D toLayer = p0.multiply(inv); // 画面 → 層の画素
        double ax = toLayer.applyX(0, 0), ay = toLayer.applyY(0, 0), bx = toLayer.applyX(viewW, 0), by = toLayer.applyY(viewW, 0);
        double cx = toLayer.applyX(viewW, viewH), cy = toLayer.applyY(viewW, viewH), dx = toLayer.applyX(0, viewH), dy = toLayer.applyY(0, viewH);
        double m = WINDOW_MARGIN + Math.ceil(reach);
        double vx0 = Math.min(Math.min(ax, bx), Math.min(cx, dx)) - m, vy0 = Math.min(Math.min(ay, by), Math.min(cy, dy)) - m;
        double vx1 = Math.max(Math.max(ax, bx), Math.max(cx, dx)) + m, vy1 = Math.max(Math.max(ay, by), Math.max(cy, dy)) + m;
        int g = WINDOW_GRID;
        int wx0 = (int) Math.max(0, Math.min(fullW, Math.floor(vx0 / g) * g)), wy0 = (int) Math.max(0, Math.min(fullH, Math.floor(vy0 / g) * g));
        int wx1 = (int) Math.max(0, Math.min(fullW, Math.ceil(vx1 / g) * g)), wy1 = (int) Math.max(0, Math.min(fullH, Math.ceil(vy1 / g) * g));
        if (wx1 <= wx0 || wy1 <= wy0) { // 画面に掛からない
            wx0 = Math.min(wx0, fullW - 1);
            wy0 = Math.min(wy0, fullH - 1);
            wx1 = wx0 + 1;
            wy1 = wy0 + 1;
        }
        w[0] = wx0;
        w[1] = wy0;
        w[2] = wx1;
        w[3] = wy1;
        return w;
    }

    /** 錨 {@code parent}（無ければ null）の下の項目 {@code el}（補間値 {@code av}）の姿勢。姿勢の変わらない項目は親の錨のものを共有する。 */
    Resolved item(PaintItem el, WalkAnchor parent, AnimatedValues av) {
        Resolved p = base(parent);
        return p != null && el.type() != ElementType.NODE && isIdentityGeometry(av) ? p : build(el, null, p, av);
    }

    /**
     * 錨 {@code from} 自身か祖先のうち、鍵が {@code key} の錨の子孫の基準の姿勢（無ければ null。クリップの持ち主は項目の祖先の箱）。保つ層の錨を
     * 越えて探さない（越えた先の持ち主は {@link LayerContext#OUTSIDE}。祖先の切り抜きは層を重ねるときに掛ける）。
     */
    Resolved ancestor(WalkAnchor from, long key) {
        if (key == 0L) return null;
        WalkAnchor a = from, layer = null;
        for (int guard = 0; a != null && guard < 1024; guard++, a = a.parent) {
            if (a.item.key() == key) return layer != null ? LayerContext.OUTSIDE : base(a);
            if (layer == null && retainedIndex(a) >= 0) layer = a;
        }
        // 錨の無い持ち主（中身の大きさ 0 の箱ほか）の矩形は根の座標: 根の段は描く先の基準（null）、保つ層の中では根の基準を層の画素へ写した姿勢
        // （BX-313F。以前は層の外の持ち主として落とし、層の中の切り取りが効かなかった）
        return layer != null ? rootIn(layer) : null;
    }

    /** 保つ層の錨 {@code layer} の、根の基準（描く先の基準 {@link #frame}）を層の画素の座標へ写した姿勢（錨ごとに 1 度だけ作る）。 */
    private Resolved rootIn(WalkAnchor layer) {
        if (layer.rootIn == null) {
            Resolved dev = anchor(layer);
            Matrix2D inv = dev != null ? dev.pose().invert() : null;
            Matrix2D pose = inv == null || layer.inner == null ? frame : layer.inner.pose().multiply(inv).multiply(frame);
            layer.rootIn = new Resolved(pose, 1f, 1f, List.of(), null);
        }
        return layer.rootIn;
    }

    private static boolean isIdentityGeometry(AnimatedValues a) {
        return a.opacity() == 1f && a.tx() == 0f && a.ty() == 0f && a.sx() == 1f && a.sy() == 1f && a.rot() == 0f && a.skew() == 0f;
    }

    private static boolean isScrollContent(PaintItem it) {
        return PaintKeys.partOrdinalOf(it.key()) == PaintKeys.PART_SCROLL_CONTENT || it.isPart(SceneWalker.SCROLL_CONTENT_SUFFIX);
    }

    private static boolean hasFx(LayerSpec spec) { return spec != null && spec.hasEffects(); }

    /** 姿勢を作る（{@code a} は錨。項目なら null）。前のフレームの姿勢は使い回さない。 */
    private Resolved build(PaintItem el, WalkAnchor a, Resolved parent, AnimatedValues anim) {
        built++;
        Matrix2D base = parent != null ? parent.pose() : frame;
        float parentOpacity = parent != null ? parent.opacity() : 1f;
        float parentResidual = parent != null ? parent.residual() : 1f;
        List<Group> parentGroups = parent != null ? parent.groups() : List.of();
        boolean node = el.type() == ElementType.NODE;
        boolean relOrigin = node && el.relativeOrigin();
        float atx = anim.tx(), aty = anim.ty();
        if (node) {
            Integer k = offsetOf.isEmpty() || el.id() == null ? null : offsetOf.remove(el.id());
            if (a != null && a.moved) { // スクロールの移動（走査が書いた）は利用者の移動より先
                atx += a.dx;
                aty += a.dy;
            } else if (k != null) {
                atx += offDx[k];
                aty += offDy[k];
            }
        }
        if (scrollSnapDpr > 0f && node && isScrollContent(el)) {
            atx = Math.round(atx * scrollSnapDpr) / scrollSnapDpr;
            aty = Math.round(aty * scrollSnapDpr) / scrollSnapDpr;
        }
        Matrix2D pose;
        if (anim.rot() == 0f && anim.skew() == 0f && anim.sx() == 1f && anim.sy() == 1f) {
            float tx = atx + (relOrigin ? el.x() : 0f);
            float ty = aty + (relOrigin ? el.y() : 0f);
            pose = tx == 0f && ty == 0f ? base : PoseMath.translated(null, base, tx, ty);
        } else {
            float ox = el.originX(), oy = el.originY();
            double lx = (relOrigin ? 0.0 : el.x()) + el.width() * ox;
            double ly = (relOrigin ? 0.0 : el.y()) + el.height() * oy;
            double px = relOrigin ? el.x() : 0.0;
            double py = relOrigin ? el.y() : 0.0;
            pose = poseMath.transformed(null, base, anim, lx, ly, px + lx + atx, py + ly + aty);
        }
        boolean fx = node && hasFx(el.layer());
        boolean group = node && (anim.opacity() < 0.999f || fx);
        List<Group> groups = parentGroups;
        if (group) {
            groups = new ArrayList<>(parentGroups.size() + 1);
            groups.addAll(parentGroups);
            LayerSpec spec = fx ? el.layer() : null;
            boolean spreads = spec != null && (!spec.filters().isEmpty() || spec.hasBackdrop()); // 出力が祖先の切り抜きを要る効果（BX-322 ①）
            groups.add(new Group(a != null ? a.own.motionKey() : 0, a != null ? seqOf(a) : -1, 0, Math.max(0f, anim.opacity()), spec,
                    new double[]{pose.a(), pose.b(), pose.c(), pose.d()}, false, pose, spreads ? el.clipRect() : null, a == null || a.many));
        }
        return new Resolved(pose, parentOpacity * anim.opacity(), parentResidual * (group ? 1f : anim.opacity()), groups, anim);
    }
}

package io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion;

import io.github.bulixengine.core.l2_document.css.animation.MotionCurve;
import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l2_document.css.animation.PoseScratch;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.Transform2D;

/**
 * 変形の木（{@link PropertyTrees} の 1 本。BX-280・BX-281。計画書 §2.4・§3.5a）。
 *
 * <p><b>節と形</b>: 節は変形を持つ層（静的な {@link SceneLayer#transform}、または今のフレームで動いている層）。木の形は scroll の木
 * （{@link ScrollTree}）と同じくシーンの層の親子が表し、節の番号の表は持たない。節の局所の値（静的な姿勢と原点）は層の
 * {@link SceneLayer#transform} が 1 度だけ持つ。</p>
 *
 * <p><b>値</b>: 動いている錨の不変の曲線（{@link MotionFrame}。補間の書き手 {@code StyleAnimator} がスタイルの変化から作り、ビューの補間の表
 * {@code MotionTable} に載せたもの。BX-329 ⑦）と、利用者の平行移動の写し
 * （{@link PaintOffsets}）と、当たり判定・CSSOM が曲線を引く時刻（木を作ったフレームの時刻）。不透明度（effect）の値も同じ曲線が持ち、
 * 走査器は自分のフレームの時刻で {@link #motion} の曲線を引く。曲線と組み合わせるシーンから、カリングから外す層の列（{@link #unculled}。
 * {@link MovingLayers}）を作るときに 1 度だけ作って並べる（BX-283）。</p>
 *
 * <p><b>今の姿勢を解くのはここだけ</b>（{@link #local}）: 当たり判定（{@code SceneHitGeometry#toLayerSpace}）と CSSOM の境界の矩形
 * （{@code BoxLayoutQuery#boundingRect}）は、層の今の姿勢をこの口から読み、前向きの写像 {@link #forward} とその逆 {@link #inverse} で写す。
 * 走査器の錨の姿勢（{@code WalkPoses}）も同じ曲線を読む（BX-281。以前は描画の側が書く補間の表を読んだ）。</p>
 */
public final class TransformTree {
    /** 局所の姿勢の欄の数: {@code {tx, ty, sx, sy, rotateDeg, skewDeg, originX, originY}}（原点は箱に対する割合）。 */
    public static final int POSE = 8;

    /** 動いている層の無い木。 */
    public static final TransformTree STATIC = new TransformTree(null, MotionFrame.NONE, MovingLayers.NONE, null, PaintOffsets.EMPTY, 0L);

    private final MotionFrame motion;
    private final MovingLayers unculled;
    /** 曲線と組み合わせるシーン（層割りを作る。{@link #of} で作った木だけが持つ）。 */
    private final DisplayScene scene;
    /** {@link #of} で作った木（自分か、{@link #at} の元）。層割りはそこで 1 度だけ作る。 */
    private final TransformTree origin;
    /**
     * 層割り（保つ層。BX-298）: 層を保つ描画器が初めて聞いたときに作る（保たない描画器のフレームは作らない）。値は不変で欄は全て final なので、
     * 2 つのスレッドが同時に作っても同じ形の値が入るだけ（{@code String#hash} と同じ無害な競合）。
     */
    private Layerization layers;
    private final PaintOffsets offsets;
    private final double timeMs;

    private TransformTree(DisplayScene scene, MotionFrame motion, MovingLayers unculled, TransformTree origin, PaintOffsets offsets, double timeMs) {
        this.scene = scene;
        this.motion = motion;
        this.unculled = unculled;
        this.origin = origin != null ? origin : this;
        this.layers = scene == null && origin == null ? Layerization.NONE : null;
        this.offsets = offsets;
        this.timeMs = timeMs;
    }

    /**
     * シーン {@code scene} と組み合わせる、動いている値 {@code motion}（null は無し）・利用者の平行移動の写し {@code offsets}（null は無し。不変の
     * 写しを渡す）・曲線を引く時刻 {@code timeMs} の木。カリングから外す層の列（{@link #unculled}）はここで 1 度だけ作る（BX-283）。
     * 曲線も平行移動も無ければ {@link #STATIC} だが、シーンに {@code will-change} で層にする印があれば（BX-297）層割りを作るためにシーンを持つ木
     * （曲線の無いフレームの層割りの置き場。シーンが替わるまで同じ木）。
     */
    public static TransformTree of(DisplayScene scene, MotionFrame motion, PaintOffsets offsets, double timeMs) {
        MotionFrame m = motion != null ? motion : MotionFrame.NONE;
        PaintOffsets o = offsets != null ? offsets : PaintOffsets.EMPTY;
        return m.isEmpty() && o.isEmpty() && !hinted(scene) ? STATIC
                : new TransformTree(scene, m, MovingLayers.of(scene, m), null, o, timeMs);
    }

    /** シーンが {@code will-change} で層にする印を持つか（BX-297。根の子の並びの印を読むだけ）。 */
    private static boolean hinted(DisplayScene scene) {
        return scene != null && scene.root != null && scene.root.children.hintsLayer;
    }

    /**
     * 同じ利用者の平行移動で、時刻だけを {@code timeMs} に替えた木（描く時刻の木。BX-329 ⑥）。動いている値が無ければ時刻は姿勢に効かないので
     * この木のまま。
     */
    public TransformTree at(double timeMs) {
        return motion.isEmpty() || timeMs == this.timeMs ? this : at(timeMs, offsets);
    }

    /**
     * 同じシーン・同じ動いている値で、時刻 {@code timeMs} と利用者の平行移動の写し {@code offsets}（null は無し）だけを替えた木。カリングから外す
     * 層の列は時刻に依らないので、この木の値を共有する（変わらない値は {@code ==} で共有する。計画書 §2.3 の L4a）。
     */
    public TransformTree at(double timeMs, PaintOffsets offsets) {
        PaintOffsets o = offsets != null ? offsets : PaintOffsets.EMPTY;
        if (motion.isEmpty() && o.isEmpty() && !hinted(origin.scene)) return STATIC;
        return timeMs == this.timeMs && o == this.offsets ? this : new TransformTree(null, motion, unculled, origin, o, timeMs);
    }

    /**
     * シーン {@code scene} の、前に描いたフレームの後に止まった曲線 {@code ended}（{@link MotionFrame#endedBetween}）の節から根まで（BX-313K）。描く前の
     * 走査が止まった後の姿勢の範囲を求めるときだけ作る（論理の側が捨てた曲線の節は、今のフレームの木の {@link #unculled} に無い）。記憶しない。
     */
    public static MovingLayers unculledFor(DisplayScene scene, MotionFrame ended) {
        return ended == null || ended.isEmpty() ? MovingLayers.NONE : MovingLayers.of(scene, ended);
    }

    /** 動いている錨の曲線（走査器は自分のフレームの時刻で引く）。 */
    public MotionFrame motion() {
        return motion;
    }

    /**
     * カリングから外す層の列（曲線を持つ節から根まで。木を作ったシーンの層・チャンク）。走査器・当たり判定・描き直す範囲が同じ値を読む（BX-283。
     * 以前はそれぞれが求め、当たり判定はシーンの実体を鍵にした表の外の記憶を持った）。
     */
    public MovingLayers unculled() {
        return unculled;
    }

    /**
     * 層割り（保つ層。BX-298。計画書 §3.5d）。描画器は形 {@link Layerization#shape} を画素の置き場の鍵にする。{@link #of} の木が初めて聞かれたときに
     * 1 度だけ作り、{@link #at} の木はそれを自分の時刻で引く（動いている曲線の組が同じなら同じ実体）。
     */
    public Layerization layers() {
        Layerization l = layers;
        if (l == null) {
            l = origin == this ? Layerization.of(scene, motion, unculled, timeMs) : origin.layers().at(timeMs);
            layers = l;
        }
        return l;
    }

    /** 当たり判定・CSSOM が曲線を引く時刻（木を作ったフレームの時刻。描いたフレームの木は描いた時刻。{@link #at(double)}）。 */
    public double timeMs() {
        return timeMs;
    }

    /**
     * 層 {@code l} の今の局所の姿勢を {@code out}（長さ {@link #POSE} 以上）へ書く。変形が無ければ偽（{@code out} は書かない）。
     * 動いている錨の曲線があれば時刻 {@link #timeMs} の値を、無ければ静的な変形を使い、利用者の平行移動を足す。原点は静的な変形の値（無ければ中心）。
     */
    public boolean local(SceneLayer l, float[] out) {
        return local(l, out, null);
    }

    /** {@link #local(SceneLayer, float[])} の、変形を掛け合わせる作業域 {@code ps}（null は要るときに作る）を呼び手が持ち回す形（当たり判定）。 */
    public boolean local(SceneLayer l, float[] out, PoseScratch ps) {
        Transform2D tr = l.transform();
        if (!moving(l, out, ps)) {
            if (tr == null) return false;
            out[0] = tr.tx();
            out[1] = tr.ty();
            out[2] = tr.sx();
            out[3] = tr.sy();
            out[4] = tr.rotate();
            out[5] = tr.skew();
        }
        out[6] = tr != null ? tr.originX() : 0.5f;
        out[7] = tr != null ? tr.originY() : 0.5f;
        return true;
    }

    /** 層 {@code layer} が動いて（補間の途中・利用者の平行移動）いれば、姿勢 {@code {tx, ty, sx, sy, rotateDeg, skewDeg}} を {@code out6} へ書いて真。 */
    private boolean moving(SceneLayer layer, float[] out6, PoseScratch ps) {
        if (this == STATIC) return false;
        MotionCurve c = motion.isEmpty() ? null : motion.curve(layer.motionKey()); // 節の曲線
        if (c == null && offsets.isEmpty()) return false;
        String key = layer.key();
        if (key.isEmpty()) return false;
        float udx = offsets.dx(key), udy = offsets.dy(key);
        if (c == null && udx == 0f && udy == 0f) return false;
        Transform2D tr = layer.transform();
        if (c != null) { // 静的な姿勢に遷移の残りを足し、節の錨のキーフレーム（箱の大きさで解いた値）を重ねる
            c.pose(timeMs, tr != null ? tr.tx() : 0f, tr != null ? tr.ty() : 0f, tr != null ? tr.sx() : 1f, tr != null ? tr.sy() : 1f,
                    tr != null ? tr.rotate() : 0f, tr != null ? tr.skew() : 0f, Transform2D.refW(layer), Transform2D.refH(layer),
                    c.animation() != null ? layer.anchorAnimation() : null, out6, ps != null ? ps : new PoseScratch());
            out6[0] += udx;
            out6[1] += udy;
            return true;
        }
        out6[0] = (tr != null ? tr.tx() : 0f) + udx;
        out6[1] = (tr != null ? tr.ty() : 0f) + udy;
        out6[2] = tr != null ? tr.sx() : 1f;
        out6[3] = tr != null ? tr.sy() : 1f;
        out6[4] = tr != null ? tr.rotate() : 0f;
        out6[5] = tr != null ? tr.skew() : 0f;
        return true;
    }

    /**
     * 点の列（{@code xs}・{@code ys}）を、位置 {@code (lx, ly)}・大きさ {@code w×h} の箱の姿勢 {@code pose}（{@link #local} の値）で前向きに写す
     * （拡大 → 傾斜 → 回転 → 平行移動。原点が軸）。
     */
    public static void forward(double[] xs, double[] ys, float lx, float ly, float w, float h, float[] pose) {
        double cx = lx + w * pose[6], cy = ly + h * pose[7];
        double rad = Math.toRadians(pose[4]), cos = Math.cos(rad), sin = Math.sin(rad), tan = Math.tan(Math.toRadians(pose[5]));
        for (int i = 0; i < xs.length; i++) {
            double dx = (xs[i] - cx) * pose[2], dy = (ys[i] - cy) * pose[3];
            dx += tan * dy;
            xs[i] = dx * cos - dy * sin + cx + pose[0];
            ys[i] = dx * sin + dy * cos + cy + pose[1];
        }
    }

    /** 4 隅 {@code xs}・{@code ys}（{@link #forward} で写した後）の外接矩形 {@code {x, y, w, h}}。 */
    public static float[] hull(double[] xs, double[] ys) {
        double x0 = Math.min(Math.min(xs[0], xs[1]), Math.min(xs[2], xs[3])), x1 = Math.max(Math.max(xs[0], xs[1]), Math.max(xs[2], xs[3]));
        double y0 = Math.min(Math.min(ys[0], ys[1]), Math.min(ys[2], ys[3])), y1 = Math.max(Math.max(ys[0], ys[1]), Math.max(ys[2], ys[3]));
        return new float[] {(float) x0, (float) y0, (float) (x1 - x0), (float) (y1 - y0)};
    }

    /**
     * 点 {@code (px, py)} を {@link #forward} の逆で箱の局所へ戻し、{@code out2 = {x, y}} へ書く。拡大が 0 の軸は割らずにそのまま
     * （潰れた箱でも答えが有限になる）。
     */
    public static void inverse(double px, double py, float lx, float ly, float w, float h, float[] pose, double[] out2) {
        double cx = lx + w * pose[6];
        double cy = ly + h * pose[7];
        double dx = px - cx - pose[0];
        double dy = py - cy - pose[1];
        float rot = pose[4], skew = pose[5], sx = pose[2], sy = pose[3];
        if (rot != 0f) {
            double rad = -Math.toRadians(rot);
            double cos = Math.cos(rad), sin = Math.sin(rad);
            double nx = dx * cos - dy * sin;
            double ny = dx * sin + dy * cos;
            dx = nx;
            dy = ny;
        }
        if (skew != 0f) dx -= Math.tan(Math.toRadians(skew)) * dy;
        if (sx != 0f && sx != 1f) dx /= sx;
        if (sy != 0f && sy != 1f) dy /= sy;
        out2[0] = dx + cx;
        out2[1] = dy + cy;
    }
}

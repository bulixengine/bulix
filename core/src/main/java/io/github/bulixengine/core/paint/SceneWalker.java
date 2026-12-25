package io.github.bulixengine.core.paint;

import io.github.bulixengine.core.paint.scene.OpItem;
import io.github.bulixengine.core.css.Keyframes;
import io.github.bulixengine.core.paint.model.PaintItem;
import io.github.bulixengine.core.paint.model.ClipRect;
import io.github.bulixengine.core.paint.model.CompositeOp;
import io.github.bulixengine.core.paint.model.LayerSpec;
import io.github.bulixengine.core.paint.model.PaintParts;
import io.github.bulixengine.core.paint.scene.DisplayScene;
import io.github.bulixengine.core.paint.scene.DrawOps;
import io.github.bulixengine.core.paint.scene.LayerPaths;
import io.github.bulixengine.core.paint.scene.Layerization;
import io.github.bulixengine.core.paint.scene.PropertyTrees;
import io.github.bulixengine.core.css.MotionCurve;
import io.github.bulixengine.core.paint.scene.MotionFrame;
import io.github.bulixengine.core.paint.scene.MovingLayers;
import io.github.bulixengine.core.paint.scene.TransformTree;
import io.github.bulixengine.core.paint.scene.SceneLayer;
import io.github.bulixengine.core.raster.Matrix2D;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 走査器（M3b-4.6。計画書 §3.4）: 全バックエンド（CPU・GPU・Vulkan・MOD の面）の描画の経路。M3b-4.24b から<b>シーンを直接たどる</b>:
 * 準備したフレームのシーンを描く順にたどり（{@link SceneTraversal}。層の命令をその場で項目に組む）、描画側（{@link Painter}）へ渡す。
 * 項目の姿勢（親の錨から引き継ぐ変形）・祖先の不透明度・グループ（不透明度・フィルター・マスクの層）の鎖を解くのはここ 1 か所。項目の親は走査が渡す
 * 錨（{@link WalkAnchor}）で、保持層の範囲は走査の入れ子（中身の始まりと終わり）で決まる（以前の表示項目の列と列の階層 {@code FrameStructure} は削除）。
 * 描画側へは項目・保持層の中身を層の文脈（{@link LayerContext}）で渡す。
 *
 * <p><b>描く順に 1 回だけたどる</b>（M3b-4.24a）: 項目を描くときに決めることは、その項目より前と、その錨と、前の走査の記録だけで決める。
 * グループを層にするか（項目が 2 つ以上か）は、錨の箱の部分木の項目の数の上限（シーンの値 {@link SceneLayer#paintsMany}）で決め、描く範囲で
 * 飛ばした項目に依らない（M9-1。以前は項目を 1 つ待たせて次の項目で決め、部分の描き直しと全面の描画で形が違った）。補間・外の事情で
 * 変わる項目の描き直す範囲と描く前の判定は、前の走査で描いた項目の記録（{@link OutsideSceneRecord}）から求める。保持層の扱いは中身の始まりで問う。</p>
 *
 * <p>補間の状態は持たない（錨の変形・不透明度も部品の色も、論理の側がスタイルの変化から作った曲線〈property tree の動いている値
 * {@link MotionFrame}。M3d-5・M3d-6〉を自分の時刻で引くだけ）。フレームをまたいで持つのは、前のフレームの時刻・前のフレームの重ね描きの
 * 範囲と動く項目の記録（どれも比べる相手）と、組み立ての道具（キーフレーム・画素比で作り直す）だけ。
 * 錨・姿勢は毎フレーム作り直す。スレッドセーフではない。</p>
 *
 * <p><b>保つ層</b>（M3g-2。計画書 §1.20 決定 CJ）: 描画側が層を保つなら（{@link Painter#retain}）、変形の木の層割りの層の中身を層の画素の
 * 座標で渡し（{@link WalkPoses}）、錨に来たら {@link Painter#retained}、項目の属する層が変わったら {@link Painter#target} で知らせる。描き直す範囲は
 * 根の段と保つ層ごとに分ける（{@link LayerDamage}）。保つ層の補間は範囲にしない。層割りの同じ位置の層が前の走査と別の実体なら、その層は全面。</p>
 */
public final class SceneWalker {
    /** 項目の姿勢（親から引き継いだ変形）と、祖先の不透明度の積。{@code anim} は姿勢を作った項目の補間値（共有した項目の値は {@link LayerContext.Item#anim}）。 */
    public record Resolved(Matrix2D pose, float opacity, float residual, List<Group> groups, AnimatedValues anim) {}

    /**
     * 不透明度を持つ祖先（グループ）。層にまとめて描き、{@code opacity} を掛けて重ねる。{@code anchor} は錨の走査の中の通し番号で、{@code step} は
     * 同じ錨の何番目の層か（0 は箱のグループ、1 はマスクの層、2 からは演算で重ねるマスクの層。錨の無い {@code background-clip: text} の層は錨が -1 で、
     * 並びの通し番号）。同じ層かはこの 2 つで決める（{@link #sameLayer}。作者の {@code id} は重なる）。{@code box} は箱の補間の鍵
     * （{@link MotionFrame#keyOf}。フレームをまたいで箱を指す。無ければ 0）。{@code mask} は 1 つ外の層のマスクか。{@code clip} は
     * 錨の祖先の切り抜き（錨の項目のクリップ。無ければ null）で、外へ広がる効果（{@code filter}・{@code backdrop-filter}）の出力を描画側が
     * これで切る（層の中身は項目ごとに切られているが、ぼかしの広がりと貼る背景は切られない。M9-1 ①）。効果の無いグループは null。{@code many} は
     * 錨の箱の部分木が 2 つ以上の項目を描きうるか（{@link WalkAnchor#many}。偽なら不透明度を項目に掛けて層にしない。M9-1）。
     */
    public record Group(int box, int anchor, int step, float opacity, LayerSpec spec, double[] map, boolean mask, Matrix2D pose, ClipRect clip,
                        boolean many) {
        /** 1 回の走査の中で、{@code o} と同じ層か（続けて描く項目は同じ層へ描く）。 */
        public boolean sameLayer(Group o) { return anchor == o.anchor && step == o.step; }
    }

    /** スクロール節（{@code _scrollc}）の id の接尾辞。 */
    public static final String SCROLL_CONTENT_SUFFIX = "_scrollc";

    /** シーンの無いフレーム（重ね描きだけ）の補間の置き場（毎フレーム空にする。シーンのあるフレームはビューの表 {@link SceneSource#animations()}）。 */
    private final WalkPoses poses = new WalkPoses();
    private final Visit visit = new Visit();
    /** シーンの外の重ね描きを項目にする組み立て（M3b-4.30b。シーンの無いフレームでも使う）。 */
    private final ItemComposer overlayComposer = new ItemComposer();
    /** 動く項目の今の範囲を描く前に求める受け手（M3e-7。{@link #addMotionDamage}）。 */
    private final MotionDamage motionDamage = new MotionDamage(poses);

    // ---- 1 フレームの間だけ使う ----
    private Painter painter;
    private java.util.function.Predicate<PaintItem> exclude;
    private double now;
    /** 保つ層の画素を受けるので、項目の数に依らず層にするグループ（錨の通し番号ごと。{@link #announce}）。 */
    private boolean[] forced = new boolean[64];
    private final List<Group> layeredScratch = new ArrayList<>();

    /** 保つ層ごとの描き直す範囲（走査ごとに空にする）・この走査で錨を知らせた層・描画側の今の描く先の層（根の段は -1）。 */
    private final LayerDamage layerDamage = new LayerDamage();
    private boolean[] announced = new boolean[0];
    /** 中身を描かない保つ層（描画側が前のフレームの画素を使う。{@link Painter#retained}。M3g-10）。 */
    private boolean[] still = new boolean[0];
    private int curTarget = -1;
    /** 錨を知らせて層の画素をまだ写していないグループの効果の内側の保つ層（無ければ -1。{@link #leaveNested}。M3g-8）。 */
    private int nestedOpen = -1;

    // ---- フレームをまたぐもの（覚えではなく、比べる相手・印と道具） ----
    private double lastNow = Double.NaN;
    /** 前の走査の層割り（層の部分木がシーンの違いで変わったかを比べる相手。層を保たない走査では null）。 */
    private Layerization prevLayers;
    private long generation;
    private final SceneDamage.Rects prevOverlay = new SceneDamage.Rects();
    /** 前の走査で描いた重ね描き（中身が同じなら、範囲を描き直さない。描いていなければ null）。 */
    private DrawOps drawnOverlay = DrawOps.EMPTY;
    private final OutsideSceneRecord outside = new OutsideSceneRecord();
    /**
     * 記録（{@link #outside}）を書いた走査の動いている値と時刻（無ければ {@link MotionFrame#NONE} と {@link MotionDamage#NO_CAUSE}）: 記録の項目を
     * 動かしていた補間が今は止まっていれば、描く前の走査がその節をたどって止まった後の範囲を足す（M9-2K。論理の側は終わった曲線を捨てる）。
     */
    private MotionFrame recordedMotion = MotionFrame.NONE;
    private double recordedNow = MotionDamage.NO_CAUSE;
    private SceneTraversal traversal;
    private Map<String, Keyframes> keyframes;
    private float dpr = Float.NaN;
    private int width = -1, height = -1;

    public SceneWalker() {
    }

    /** スクロールの中身の節の見える移動量を、デバイス画素の整数倍へ丸める（{@code dpr} が 0 以下なら丸めない。保持した層をずらして使うとき）。 */
    public void setScrollSnapDpr(float dpr) { poses.scrollSnapDpr = dpr; }

    /** {@link #run} のたびに進む（項目はたどるたびに組むので、項目の実体で引く描画側の覚え〔クリップ〕はフレームの間だけ有効）。 */
    public long generation() { return generation; }

    /**
     * 準備したフレーム {@code p} を、変換 {@code frame}（CSS px → デバイス画素）の見た目で描く順にたどり、{@code painter} へ渡す。シーンがあれば
     * シーンをたどり、後ろに重ね描きを描く（列だけのフレームは M3b-4.30b で消した）。
     *
     * @param damage 描き直す範囲（{@link SceneDamage} がシーンの違いから求めたもの）。null でなければ、補間・外の事情で変わる項目
     *               （前の走査の記録）と重ね描きの範囲を足す
     */
    public void run(PreparedFrame p, Matrix2D frame, Painter painter, SceneDamage.Rects damage) {
        RenderFrame f = p.frame();
        SceneSource source = f.scene();
        double nowMs = f.nowMs();
        double prevNow = lastNow;
        lastNow = nowMs;
        generation++;
        boolean scene = source != null && source.scene() != null;
        if (f.isEmpty()) {
            outside.clear();
            recordedMotion = MotionFrame.NONE;
            recordedNow = MotionDamage.NO_CAUSE;
            backdrops.clear();
            return;
        }
        try {
            this.now = nowMs;
            motionDamage.at(nowMs);
            this.painter = painter;
            this.exclude = f.excluded();
            Layerization layers = scene ? painter.retain(source.scene(), source.properties(), nowMs, damage) : Layerization.NONE;
            layerDamage.reset(layers, prevLayers, damage);
            prevLayers = layers.isEmpty() ? null : layers;
            if (announced.length < layers.size()) announced = new boolean[layers.size()];
            else Arrays.fill(announced, false);
            if (still.length < layers.size()) still = new boolean[layers.size()];
            else Arrays.fill(still, false);
            curTarget = -1;
            int[] view = layers.isEmpty() ? null : painter.compositeSize(); // 保つ層の窓を決める合成の先（M3g-4 ②）
            poses.begin(frame, nowMs, f.offsets(), scene ? source.properties().transform.motion() : MotionFrame.NONE, layers,
                    view != null ? view[0] : 0, view != null ? view[1] : 0);
            // 補間でカリングから外す範囲: 変形の木が持つ不変の値を、描く前の走査と描く走査で読む（M3d-7。走査器は求めない）
            // 保つ層の錨への道も飛ばさない（根の段の範囲の外でも層の中の範囲を描く。M9-2K）
            WalkMotion motion = scene ? new WalkMotion(source.properties().transform.unculled(), MovingLayers.NONE, layers.paths()) : null;
            float[] repaint = null;
            if (damage == null || damage.everything()) layerDamage.setAllFull(damage == null ? "full" : damage.fullReason());
            if (damage != null) {
                // 根が全面でも、保つ層の範囲は補間と外の事情から振り分ける（保つ層が無ければ根の全面で足りる）
                boolean collect = !damage.full() || !layers.isEmpty();
                if (collect) outside.addDamage(damage, layerDamage, nowMs, prevNow);
                if (collect && scene) addMotionDamage(f, source, damage);
                addOverlayDamage(damage, f.overlays());
                backdrops.expand(damage, painter.movingBounds(), painter.damageTile()); // 背景を読む範囲に掛かる要素は読む範囲ごと描き直す（M3g-9）
            }
            if (!painter.beginWalk(damage, layerDamage)) return;
            repaint = painter.repaintBounds();
            outside.begin();
            backdrops.begin(repaint == null);
            if (scene) {
                DisplayScene sc = source.scene();
                traversalFor(source).walk(sc, source.properties(), cullOf(f, source, repaint), visit, motion);
            }
            overlayComposer.composeOverlay(f.overlays(), visit);
            drawnOverlay = damage != null ? f.overlays() : null; // 範囲を求めない走査は、前の範囲も覚えない
            leaveNested();
            painter.syncLayers(List.of(), null);
            outside.commit();
            recordedMotion = scene ? source.properties().transform.motion() : MotionFrame.NONE;
            recordedNow = nowMs;
            backdrops.commit(repaint);
        } finally {
            poses.end();
            Arrays.fill(forced, 0, Math.min(forced.length, poses.seqCount()), false);
            layeredScratch.clear();
            nestedOpen = -1;
            clipText = null; // 錨は次の走査で使い回すので、文字の形で切る層の親の錨を残さない
            clipTextParent = null;
            clipTextChain = clipTextMaskChain = null;
            clipTextSeq = 0;
            layerDamage.release();
            this.painter = null;
            this.exclude = null;
        }
    }

    /**
     * 描く範囲: 利用者の平行移動が無ければビューポート（見えるチャンクだけをたどる）、あれば全部（描く位置が組む位置と違う）。描画側が描き直す範囲
     * {@code repaint}（CSS px の矩形の列。{@link Painter#repaintBounds}。無ければ null）を返したら、どれかと交わる所だけ（外の画素は前のフレームの
     * まま。M3e-7。M3e-8 で矩形の列）。
     */
    private static float[] cullOf(RenderFrame f, SceneSource s, float[] repaint) {
        if (!f.offsets().isEmpty()) return null;
        PropertyTrees d = s.properties();
        float w = Math.round(d.viewportW()), h = Math.round(d.viewportH());
        if (repaint == null) return new float[]{0f, 0f, w, h};
        float[] out = new float[repaint.length];
        for (int o = 0; o + 3 < repaint.length; o += 4) {
            out[o] = Math.max(0f, repaint[o]);
            out[o + 1] = Math.max(0f, repaint[o + 1]);
            out[o + 2] = Math.min(w, repaint[o + 2]);
            out[o + 3] = Math.min(h, repaint[o + 3]);
        }
        return out;
    }

    /**
     * 動く項目（自分か祖先の錨の補間が今動いている）の今の姿勢の範囲を、描く前に {@code damage} へ足す（M3e-7。計画書 §1.14 決定 BQ）: 曲線を持つ節から
     * 根までだけを、描く範囲の外としてたどる（{@link MotionDamage}。費用は曲線の量に比例する）。記録を書いた走査の時刻に動いていて今は止まった曲線の
     * 節もたどり、止まった後の姿勢の範囲を足す（M9-2K）。どの曲線も今動いておらず、止まった曲線も無ければたどらない。前の範囲は前の走査の記録が足す。姿勢（錨の番号・利用者の平行移動）は描く走査のために作り直す。
     */
    private void addMotionDamage(RenderFrame f, SceneSource source, SceneDamage.Rects damage) {
        DisplayScene sc = source.scene();
        // 記録を書いた走査の後に止まった曲線（論理の側が捨てた曲線を含む）: その節もたどり、止まった後の姿勢の範囲を足す（M9-2K）
        MotionFrame settled = recordedNow == MotionDamage.NO_CAUSE ? MotionFrame.NONE : recordedMotion.endedBetween(recordedNow, now);
        if (!source.properties().transform.unculled().activeAt(now) && settled.isEmpty()) return;
        WalkMotion reach = new WalkMotion(source.properties().transform.unculled(), TransformTree.unculledFor(sc, settled), LayerPaths.NONE); // 層の錨への道は要らない
        motionDamage.begin(damage, layerDamage, exclude, settled.isEmpty() ? MotionDamage.NO_CAUSE : recordedNow, settled);
        try {
            traversalFor(source).walk(sc, source.properties(), NOWHERE, motionDamage, reach);
        } finally {
            motionDamage.end();
            MotionFrame m = poses.motion();
            Layerization layers = poses.layers();
            poses.end();
            poses.begin(poses.frame(), now, f.offsets(), m, layers, poses.viewW(), poses.viewH());
        }
    }

    /** シーンをたどる道具（キーフレーム・画素比が変われば作り直し、ビューポートが変われば合わせる）。 */
    private SceneTraversal traversalFor(SceneSource s) {
        PropertyTrees dyn = s.properties();
        int w = Math.round(dyn.viewportW()), h = Math.round(dyn.viewportH());
        if (traversal == null || s.keyframes() != keyframes || Float.compare(s.devicePixelRatio(), dpr) != 0) {
            traversal = new SceneTraversal(w, h, s.keyframes());
            traversal.setDevicePixelRatio(s.devicePixelRatio());
            keyframes = s.keyframes();
            dpr = s.devicePixelRatio();
            width = w;
            height = h;
        } else if (w != width || h != height) {
            traversal.setViewport(w, h);
            width = w;
            height = h;
        }
        return traversal;
    }

    // ---- 描き直す範囲（M3b-4.5） ----

    /**
     * 補間・外の事情で変わる項目と重ね描きの前後の範囲を足さずに、描き直しが要るかを答える（描く前の判定用で、シーンをたどらない。M3b-4.7・4.24a）:
     * 重ね描きが前のフレームと違う・前の走査で描いた項目に外の事情で変わるものがある・その補間が前の時刻か今に動いている（補間の始まりはスタイルの解決の段が
     * 決めるので、見えない節のために走査させることは無い。M3d-6）。
     */
    public boolean changesOutsideScene(PreparedFrame p) {
        if (!p.frame().overlays().sameAs(drawnOverlay)) return true;
        return outside.changes(p.frame().nowMs(), lastNow);
    }

    /** どのチャンクの包含矩形とも交わらない描く範囲（{@link #addMotionDamage}。動いている節から根までだけをたどる）。 */
    private static final float[] NOWHERE = {-1e9f, -1e9f, -1e9f, -1e9f};

    /**
     * シーンの外から足した重ね描き（キャレット・選択の一覧・インスペクタ。親を持たない）の、前のフレームと今の範囲を足す。論理の側は毎フレーム
     * 組み直すので、中身が前に描いた列と同じなら足さない（画像の遅れた到着のような外の事情は {@link #outside} の記録が足す）。
     */
    private void addOverlayDamage(SceneDamage.Rects damage, DrawOps overlays) {
        if (overlays.sameAs(drawnOverlay)) return;
        for (int i = 0, n = prevOverlay.size(); i < n; i++) {
            damage.add(prevOverlay.x0(i), prevOverlay.y0(i), prevOverlay.x1(i), prevOverlay.y1(i));
        }
        prevOverlay.clear();
        overlayDamage.damage = damage;
        try {
            overlayComposer.composeOverlay(overlays, overlayDamage);
        } finally {
            overlayDamage.damage = null;
        }
    }

    private final float[] boundsScratch = new float[4];
    private final OverlayDamage overlayDamage = new OverlayDamage();
    /** 描いた {@code backdrop-filter} の読む範囲（M3g-9。{@link BackdropRecord}）。 */
    private final BackdropRecord backdrops = new BackdropRecord();

    /** 重ね描きの項目の範囲を、今の範囲として覚えて描き直す範囲に足す受け手。 */
    private final class OverlayDamage implements SceneTraversal.Visitor {
        SceneDamage.Rects damage;

        @Override public void anchor(WalkAnchor a) { }

        @Override
        public void item(OpItem it, WalkAnchor parent, boolean mask) {
            Matrix2D pose = poses.item(it, null, poses.anim(it)).pose();
            float[] b = OutsideSceneRecord.bounds(it, pose, poses.frame(), boundsScratch);
            prevOverlay.add(b[0], b[1], b[2], b[3]);
            damage.add(b[0], b[1], b[2], b[3]);
        }
    }

    // ---- 走査の受け手 ----

    /** 走査が渡す錨・項目・保持層の中身を描画側へつなぐ。 */
    private final class Visit implements SceneTraversal.Visitor {
        @Override
        public void anchor(WalkAnchor a) {
            // 錨の補間は論理の側が作った曲線（property tree の動いている値。M3d-5・M3d-6）を読むだけ。動いている錨は次のフレームの判定に記録する
            MotionCurve c = poses.curve(a);
            if (c != null) outside.add(c.until(), false, OutsideSceneRecord.NONE, -1, false, 0f, 0f, 0f, 0f);
            int i = poses.retainedIndex(a);
            if (i >= 0 && poses.layers().nested(i) && c != null) { // グループの層は次のフレームも層の前の範囲を描き直す（M3g-8）
                float[] b = poses.nestedBounds(a, i, boundsScratch);
                outside.add(OutsideSceneRecord.NONE, false, c.until(), -1, true, b[0], b[1], b[2], b[3]);
            }
            if (i >= 0 && !announced[i]) announce(i, a);
        }

        @Override
        public void item(OpItem el, WalkAnchor parent, boolean mask) {
            if (exclude != null && exclude.test(el)) return; // 描かない節の部品は描かない（動いても絵を変えない）
            AnimatedValues av = poses.anim(el);
            MotionCurve own = poses.itemCurve();
            Resolved r = poses.item(el, parent, av);
            record(el, own, r, parent);
            if (!r.groups().isEmpty() && poses.surfaceOf(parent) < 0) backdrops.note(r.groups(), poses.frame());
            if (r.opacity() <= 0.005f) return;
            int s = poses.surfaceOf(parent);
            if (s >= 0 && s < still.length && still[s]) return; // 中身を描かない保つ層（記録は前の範囲のために残す。M3g-10）
            List<Group> chain;
            if ((el.flags() & DrawOps.CLIP_TEXT) != 0) {
                chain = clipTextChain(r, parent, mask);
                if (chain == null) return;
            } else {
                clipText = null;
                chain = r.groups().isEmpty() ? List.of() : mask ? maskChain(parent, r.groups(), el.key()) : r.groups();
            }
            drawChained(el, r, av, parent, chain);
        }

        /**
         * 保つ層（スクロールの中身の層は M9-2F、ほかの層は M9-2K）の中身を描くフレームは、中身の子を層の描き直す範囲でたどる（根の段の範囲の外でも
         * 層の範囲を描く。以前はスクロールの中身でない層の中身を根の段の範囲で飛ばした）。
         */
        @Override
        public float[] childCull(WalkAnchor a) {
            int i = poses.retainedIndex(a);
            if (i < 0 || i >= still.length || still[i] || !announced[i]) return null;
            if (a.viewMap == null) return a.view; // 写しを作れなかった
            int[] redraw = painter.layerRedraw(i); // 描き直す範囲だけをたどる（窓がずれたフレームは出た帯だけ。M9-2K）
            return redraw == null ? a.view : poses.viewOf(a, redraw);
        }
    }

    /**
     * 描く項目 {@code el}（姿勢 {@code r}・親の錨 {@code parent}）を、補間・外の事情で変わりうるなら記録する（次のフレームの描き直す範囲と描く前の判定。
     * {@link OutsideSceneRecord}）。補間の状態は、補間が走った・キーフレームを持つものだけ。動く項目（祖先の錨の補間で動くものを含む。
     * {@link MotionDamage#cause}）は、次のフレームが前の位置を描き直すよう、動かした補間と範囲を記録する（M3e-7）。
     */
    private void record(PaintItem el, MotionCurve own, Resolved r, WalkAnchor parent) {
        boolean external = el.type().isExternallyDriven();
        double until = own != null ? own.until() : Double.NEGATIVE_INFINITY;
        double cause = motionDamage.cause(until, parent);
        boolean moved = cause != MotionDamage.NO_CAUSE;
        boolean animated = own != null; // 色を継いだ祖先の曲線を引く文字は、自分の遷移を持たなくても動く（M9-4 ②）
        if (!external && !animated && !moved) return;
        int s = poses.surfaceOf(parent); // 保つ層の中の項目は層の画素の座標で記録する（M3g-2）
        float[] b = OutsideSceneRecord.bounds(el, r.pose(), s < 0 ? poses.frame() : Matrix2D.IDENTITY, r.groups(), boundsScratch);
        outside.add(animated ? until : OutsideSceneRecord.NONE, external, moved ? cause : OutsideSceneRecord.NONE, s, true,
                b[0], b[1], b[2], b[3]);
    }

    // ---- グループ ----

    private void force(Group g) {
        int k = g.anchor();
        if (k < 0) return;
        if (k >= forced.length) forced = Arrays.copyOf(forced, Math.max(k + 1, forced.length * 2));
        forced[k] = true;
    }

    private boolean forced(Group g) {
        int k = g.anchor();
        return k >= 0 && k < forced.length && forced[k];
    }

    /** フィルター・マスクの無い（不透明度だけの）グループか（層にするかを項目の数で決める）。 */
    private static boolean counted(Group g) { return g.spec() == null && !g.mask(); }

    /**
     * 保つ層 {@code i} の錨 {@code a} を描画側へ知らせる（描く順。走査ごとに 1 度）: 開いた内側の層を閉じてから、錨の根の座標の
     * 姿勢と層の画素の座標の姿勢を渡す。以後の根の段の項目は描画側が次の段へ描く。グループの効果の内側の層（{@link Layerization#nested}。M3g-8）は
     * 段を区切らない: 祖先のグループ（項目の数で決めるものも層にする）を開いたままにし、層の中身を描き終えた所で層の画素をグループの層へ写す
     * （{@link #leaveNested}）。
     */
    private void announce(int i, WalkAnchor a) {
        announced[i] = true;
        Resolved device = poses.anchor(a);
        boolean nested = poses.layers().nested(i);
        List<Group> outer = nested && device != null ? outerGroups(device.groups(), poses.seqOf(a)) : List.of();
        for (int gi = 0, gn = outer.size(); gi < gn; gi++) if (counted(outer.get(gi))) force(outer.get(gi)); // 層の画素を受けるので層にする
        leaveNested();
        painter.syncLayers(outer, device == null ? null : itemAt(a.item, device, a.values, a.parent));
        if (device == null || a.inner == null) return;
        layerDamage.place(i, a.viewMap, a.innerW, a.innerH); // スクロールの中身の違いを層の画素へ（M9-2K）
        still[i] = !painter.retained(i, a.item, itemAt(a.item, device, a.values, a.parent), a.inner.pose(), a.innerW, a.innerH, a.envelope);
        curTarget = -1;
        nestedOpen = nested ? i : -1;
    }

    /** 錨の姿勢の鎖 {@code groups} のうち、錨（番号 {@code seq}）自身のグループを除いた祖先のもの（自身の効果は層を重ねるときにかける）。 */
    private static List<Group> outerGroups(List<Group> groups, int seq) {
        int n = groups.size();
        return n > 0 && groups.get(n - 1).anchor() == seq ? groups.subList(0, n - 1) : groups;
    }

    /**
     * 開いているグループの効果の内側の保つ層（{@link #nestedOpen}）の中身を描き終えた: 層の中のグループを閉じ、描く先を根の段へ戻し（祖先の
     * グループは開いたまま）、層の画素をグループの層へ写させる（M3g-8）。
     */
    private void leaveNested() {
        int i = nestedOpen;
        if (i < 0) return;
        nestedOpen = -1;
        if (curTarget == i) {
            painter.syncLayers(List.of(), null);
            painter.target(-1);
            curTarget = -1;
        }
        painter.paste(i);
    }

    private void drawChained(PaintItem el, Resolved r, AnimatedValues av, WalkAnchor parent, List<Group> chain) {
        int s = poses.surfaceOf(parent);
        if (nestedOpen >= 0 && s != nestedOpen) leaveNested();
        if (s != curTarget) { // 項目の属する保つ層が変わった（M3g-2）
            if (s != nestedOpen) painter.syncLayers(List.of(), null); // グループの内側の層へ入るときは祖先のグループを開いたままにする
            painter.target(s);
            curTarget = s;
        }
        if (chain.isEmpty()) {
            painter.syncLayers(List.of(), null);
            painter.drawItem(el, itemAt(el, r, av, parent), 1f);
            return;
        }
        List<Group> layered = layeredScratch;
        layered.clear();
        float flat = 1f;
        for (int gi = 0, gn = chain.size(); gi < gn; gi++) {
            Group g = chain.get(gi);
            // フィルター・マスクのあるグループと、錨の箱の部分木が 2 つ以上の項目を描きうるグループだけ層にする（項目が 1 つなら、項目に不透明度を
            // 掛けても同じ）。走査が範囲で飛ばした項目に依らずシーンの値で決める（部分の描き直しと全面の描画が同じ形で描く。M9-1）
            if (!counted(g) || g.many() || forced(g)) layered.add(g);
            else flat *= g.opacity();
        }
        LayerContext.Item at = itemAt(el, r, av, parent);
        painter.syncLayers(layered, at);
        painter.drawItem(el, at, flat);
    }

    /** 開いている {@code background-clip: text} の層（背景の並び 1 つ分）・その親の錨・層とマスクの鎖・マスクの文字を描き始めたか（M9-3B ②）。 */
    private Group clipText;
    private WalkAnchor clipTextParent;
    private List<Group> clipTextChain, clipTextMaskChain;
    private boolean clipTextInMask;
    private int clipTextSeq;

    /**
     * {@code background-clip: text} の項目（{@link DrawOps#CLIP_TEXT}）の鎖（M9-3B ②）: 背景の項目は祖先のグループの鎖の後ろに文字の形で切る層を
     * 足し（続けて並ぶ背景は同じ層、マスクの文字の後の背景は次の層）、マスクの文字はその層のマスクの層に描く。組み立てが背景の並びの直後に
     * 同じ親の錨で文字を差し込む（{@code ItemComposer#composeAll}）。切る層が無い（背景を描かなかった）文字は描かない（null）。
     */
    private List<Group> clipTextChain(Resolved r, WalkAnchor parent, boolean mask) {
        if (mask) {
            if (clipText == null || parent != clipTextParent) return null;
            clipTextInMask = true;
            return clipTextMaskChain;
        }
        if (clipText == null || clipTextInMask || parent != clipTextParent) {
            clipTextSeq += 2;
            Matrix2D pose = r.pose();
            double[] map = {pose.a(), pose.b(), pose.c(), pose.d()};
            List<Group> base = r.groups();
            clipText = new Group(0, -1, clipTextSeq, 1f, LayerSpec.CLIP_TEXT, map, false, pose, null, true);
            clipTextParent = parent;
            clipTextInMask = false;
            clipTextChain = new ArrayList<>(base.size() + 1);
            clipTextChain.addAll(base);
            clipTextChain.add(clipText);
            clipTextMaskChain = new ArrayList<>(base.size() + 2);
            clipTextMaskChain.addAll(clipTextChain);
            clipTextMaskChain.add(new Group(0, -1, clipTextSeq + 1, 1f, null, map, true, pose, null, true));
        }
        return clipTextChain;
    }

    /**
     * マスク画像を描く項目の鎖: 祖先のグループの鎖の、マスクを持つ箱（項目の親の錨 {@code owner}）のグループの後ろにマスクの層を挟む（M3b-4.19）。
     * 層の中身は錨の子孫なので、ほかの項目の鎖は親子の鎖のまま。{@code mask-composite} が {@code add} でないマスクの層（鍵 {@code key} の
     * 項目の層）は、マスクの層の中の層にまとめ、閉じるときに層の全体を演算で下の層の結果へ重ねる（M9-3B ②。層は下から順に描く）。
     */
    private List<Group> maskChain(WalkAnchor owner, List<Group> base, long key) {
        if (owner == null) return base;
        int seq = poses.seqOf(owner);
        for (int gi = 0, gn = base.size(); gi < gn; gi++) {
            Group g = base.get(gi);
            if (g.anchor() != seq || g.spec() == null || !g.spec().masked()) continue;
            List<Group> out = new ArrayList<>(gn + 1);
            out.addAll(base.subList(0, gi + 1));
            out.add(new Group(g.box(), g.anchor(), 1, 1f, null, g.map(), true, g.pose(), null, true));
            List<CompositeOp> ops = g.spec().maskComposites();
            int layer = ops.isEmpty() ? -1 : PaintParts.maskLayerOf(key);
            CompositeOp op = layer >= 0 && layer < ops.size() ? ops.get(layer) : CompositeOp.ADD;
            if (op != CompositeOp.ADD) {
                out.add(new Group(g.box(), g.anchor(), 2 + layer, 1f, LayerSpec.maskLayer(op), g.map(), false, g.pose(), null, true));
            }
            out.addAll(base.subList(gi + 1, gn));
            return out;
        }
        return base;
    }

    // ---- 描画側へ渡す層の文脈（描画側は走査の位置で問わない） ----

    /** 描く項目の文脈（使い回す。{@link Painter#drawItem} の間だけ有効）。 */
    private final class ItemView implements LayerContext.Item {
        PaintItem el;
        Resolved r;
        AnimatedValues av;
        WalkAnchor parent;

        @Override public Resolved resolved() { return r; }

        @Override public AnimatedValues anim() { return av; }

        @Override
        public Resolved owner(long key) {
            if (key == 0L) return null;
            if (el.key() == key) return r;
            return poses.ancestor(parent, key);
        }
    }

    private final ItemView itemView = new ItemView();

    private LayerContext.Item itemAt(PaintItem el, Resolved r, AnimatedValues av, WalkAnchor parent) {
        itemView.el = el;
        itemView.r = r;
        itemView.av = av;
        itemView.parent = parent;
        return itemView;
    }


}

package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.scene.OpItem;
import com.nishiyu.enderframelib.core.css.model.Keyframes;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.scene.DisplayScene;
import com.nishiyu.enderframelib.core.paint.scene.DrawOps;
import com.nishiyu.enderframelib.core.paint.scene.Layerization;
import com.nishiyu.enderframelib.core.paint.scene.PropertyTrees;
import com.nishiyu.enderframelib.core.paint.scene.MotionCurve;
import com.nishiyu.enderframelib.core.paint.scene.MotionFrame;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.raster.Matrix2D;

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
 * グループを層にするか（部品が 2 つ以上か）は、部品が 1 つのうちは項目を 1 つだけ待たせ、次の項目がそのグループに続くかで決める。補間・外の事情で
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
     * 不透明度を持つ祖先（グループ）。層にまとめて描き、{@code opacity} を掛けて重ねる。{@code anchor} は錨の走査の中の通し番号。{@code clip} は
     * 錨の祖先の切り抜き（錨の項目のクリップ。無ければ null）で、外へ広がる効果（{@code filter}・{@code backdrop-filter}）の出力を描画側が
     * これで切る（層の中身は項目ごとに切られているが、ぼかしの広がりと貼る背景は切られない。M9-1 ①）。効果の無いグループは null。
     */
    public record Group(String id, float opacity, int anchor, LayerSpec spec, double[] map, String maskOf, Matrix2D pose, ClipRect clip) {}

    /** スクロール節（{@code _scrollc}）の id の接尾辞。 */
    public static final String SCROLL_CONTENT_SUFFIX = "_scrollc";

    /** グループの部品の数え（錨ごと）: まだ見ていない・1 つ目を待たせている・2 つ以上（層にする）・1 つで終わった。 */
    private static final byte G_NONE = 0, G_ONE = 1, G_MANY = 2, G_ENDED = 3;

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
    private long now;
    private byte[] groupSeen = new byte[64];
    private final List<Group> layeredScratch = new ArrayList<>();
    /** 部品が 1 つのグループを持つので、描くのを待たせている項目（無ければ null。{@link #held} を指す）と、その文脈・鎖。 */
    private PaintItem pending;
    /**
     * 待たせる項目の置き場（走査器が 1 つ持って使い回す。M3b-4.30f。以前は待たせるたびに写しのオブジェクトを作った）。待たせるのは 1 つまでで、次の項目で
     * 描き終えるので 1 つで足りる。組み立ての読み口は、待たせた後に描かない項目（除く節・不透明度 0）を組むときにも書き換わるので、置き場は別に持つ。
     */
    private final OpItem held = new OpItem();
    private Resolved pendingRes;
    private AnimatedValues pendingAnim;
    private WalkAnchor pendingParent;
    private List<Group> pendingChain;
    /** 記録中の保持層の、記録を始めたときの動く項目の記録の長さ（入れ子の順）。 */
    private int[] openMark = new int[4];
    private int openN;

    /** 保つ層ごとの描き直す範囲（走査ごとに空にする）・この走査で錨を知らせた層・描画側の今の描く先の層（根の段は -1）。 */
    private final LayerDamage layerDamage = new LayerDamage();
    private boolean[] announced = new boolean[0];
    /** 中身を描かない保つ層（描画側が前のフレームの画素を使う。{@link Painter#retained}。M3g-10）。 */
    private boolean[] still = new boolean[0];
    private int curTarget = -1;
    /** 錨を知らせて層の画素をまだ写していないグループの効果の内側の保つ層（無ければ -1。{@link #leaveNested}。M3g-8）。 */
    private int nestedOpen = -1;

    // ---- フレームをまたぐもの（覚えではなく、比べる相手・印と道具） ----
    private long lastNow = -1L;
    /** 前の走査の層割り（層の部分木がシーンの違いで変わったかを比べる相手。層を保たない走査では null）。 */
    private Layerization prevLayers;
    private long generation;
    private final SceneDamage.Rects prevOverlay = new SceneDamage.Rects();
    private final OutsideSceneRecord outside = new OutsideSceneRecord();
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
        long nowMs = f.nowMs();
        long prevNow = lastNow;
        lastNow = nowMs;
        generation++;
        boolean scene = source != null && source.scene() != null;
        if (f.isEmpty()) {
            outside.clear();
            backdrops.clear();
            return;
        }
        try {
            this.now = nowMs;
            motionDamage.at(nowMs);
            this.painter = painter;
            this.exclude = f.excluded();
            Layerization layers = scene ? painter.retain(source.properties().transform, nowMs) : Layerization.NONE;
            layerDamage.reset(layers, prevLayers);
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
            WalkMotion motion = scene ? new WalkMotion(source.properties().transform.unculled(), nowMs) : null;
            float[] repaint = null;
            if (damage == null || damage.everything()) layerDamage.setAllFull(damage == null ? "full" : damage.fullReason());
            if (damage != null) {
                // 根が全面でも、保つ層の範囲は補間と外の事情から振り分ける（保つ層が無ければ根の全面で足りる）
                boolean collect = !damage.full() || !layers.isEmpty();
                if (collect) outside.addDamage(damage, layerDamage, nowMs, prevNow);
                if (collect && scene) addMotionDamage(f, source, damage, motion);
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
            flush();
            leaveNested();
            painter.syncLayers(List.of(), null);
            outside.commit();
            backdrops.commit();
        } finally {
            poses.end();
            Arrays.fill(groupSeen, 0, Math.min(groupSeen.length, poses.seqCount()), G_NONE);
            layeredScratch.clear();
            pending = null;
            held.release(); // 前のシーンの値を持ち続けない
            pendingRes = null;
            pendingAnim = null;
            pendingParent = null;
            pendingChain = null;
            nestedOpen = -1;
            openN = 0;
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
     * 根までだけを、描く範囲の外としてたどる（{@link MotionDamage}。費用は曲線の量に比例する）。シーンの曲線のどれも今動いていなければたどらない。
     * 前の範囲は前の走査の記録が足す。姿勢（錨の番号・利用者の平行移動）は描く走査のために作り直す。
     */
    private void addMotionDamage(RenderFrame f, SceneSource source, SceneDamage.Rects damage, WalkMotion motion) {
        DisplayScene sc = source.scene();
        if (!source.properties().transform.unculled().activeAt(now)) return;
        motionDamage.begin(damage, layerDamage, exclude);
        try {
            traversalFor(source).walk(sc, source.properties(), NOWHERE, motionDamage, motion);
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
     * 重ね描きが今か前のフレームにある・前の走査で描いた項目に外の事情で変わるものがある・その補間が前の時刻か今に動いている（補間の始まりはスタイルの解決の段が
     * 決めるので、見えない節のために走査させることは無い。M3d-6）。
     */
    public boolean changesOutsideScene(PreparedFrame p) {
        if (prevOverlay.size() > 0) return true;
        if (p.frame().overlays().count() > 0) return true;
        return outside.changes(p.frame().nowMs(), lastNow);
    }

    /** どのチャンクの包含矩形とも交わらない描く範囲（{@link #addMotionDamage}。動いている節から根までだけをたどる）。 */
    private static final float[] NOWHERE = {-1e9f, -1e9f, -1e9f, -1e9f};

    /** シーンの外から足した重ね描き（キャレット・選択の一覧・インスペクタ。親を持たない）の、前のフレームと今の範囲を足す。 */
    private void addOverlayDamage(SceneDamage.Rects damage, DrawOps overlays) {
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
            List<Group> chain = r.groups().isEmpty() ? List.of() : mask ? maskChain(parent, r.groups()) : r.groups();
            submit(el, r, av, parent, chain);
        }

        @Override
        public RetainPlan beginContent(SceneTraversal.Content c) {
            Resolved r = poses.anchor(c.anchor);
            if (!r.groups().isEmpty() || r.opacity() < 0.999f) return RetainPlan.NONE; // 祖先にグループがある中身は保持しない
            RetainPlan d = painter.planRetained(contentAt(c));
            if (d == null || d == RetainPlan.NONE) return RetainPlan.NONE;
            flush();
            leaveNested();
            painter.syncLayers(List.of(), null);
            if (d == RetainPlan.SKIP) { // 保持済みの層を重ねる: 中身はたどらない
                painter.drawRetained(contentAt(c));
                return RetainPlan.SKIP;
            }
            painter.beginRetained(contentAt(c));
            if (openN == openMark.length) openMark = Arrays.copyOf(openMark, openN * 2);
            openMark[openN++] = outside.mark();
            return RetainPlan.RECORD;
        }

        @Override
        public boolean endContent(SceneTraversal.Content c) {
            flush();
            leaveNested();
            painter.syncLayers(List.of(), null);
            int mark = openMark[--openN];
            if (painter.endRetained(contentAt(c))) return true;
            outside.truncate(mark); // 保持できなかった: 同じ中身をふつうに描き直すので、記録した分を捨てる
            return false;
        }
    }

    /**
     * 描く項目 {@code el}（姿勢 {@code r}・親の錨 {@code parent}）を、補間・外の事情で変わりうるなら記録する（次のフレームの描き直す範囲と描く前の判定。
     * {@link OutsideSceneRecord}）。補間の状態は、補間が走った・キーフレームを持つものだけ。動く項目（祖先の錨の補間で動くものを含む。
     * {@link MotionDamage#cause}）は、次のフレームが前の位置を描き直すよう、動かした補間と範囲を記録する（M3e-7）。
     */
    private void record(PaintItem el, MotionCurve own, Resolved r, WalkAnchor parent) {
        boolean external = el.type().isExternallyDriven();
        long until = own != null ? own.until() : Long.MIN_VALUE;
        long cause = motionDamage.cause(until, parent);
        boolean moved = cause != MotionDamage.NO_CAUSE;
        if (!external && !moved && el.transitionDuration() <= 0 && (el.animDef() == null || el.animDef().isEmpty())) return;
        boolean animated = own != null;
        if (!external && !animated && !moved) return;
        int s = poses.surfaceOf(parent); // 保つ層の中の項目は層の画素の座標で記録する（M3g-2）
        float[] b = OutsideSceneRecord.bounds(el, r.pose(), s < 0 ? poses.frame() : Matrix2D.IDENTITY, r.groups(), boundsScratch);
        outside.add(animated ? until : OutsideSceneRecord.NONE, external, moved ? cause : OutsideSceneRecord.NONE, s, true,
                b[0], b[1], b[2], b[3]);
    }

    // ---- グループ ----

    private byte seen(Group g) {
        int k = g.anchor();
        return k >= 0 && k < groupSeen.length ? groupSeen[k] : G_NONE;
    }

    private void setSeen(Group g, byte v) {
        int k = g.anchor();
        if (k < 0) return;
        if (k >= groupSeen.length) groupSeen = Arrays.copyOf(groupSeen, Math.max(k + 1, groupSeen.length * 2));
        groupSeen[k] = v;
    }

    /**
     * 描く順に来た項目（グループの鎖 {@code chain}）を描く。鎖に部品の数がまだ 1 つのグループがあれば、層にするかが決まるまで 1 つだけ待たせる
     * （{@link #settle}）。フィルター・マスクのあるグループはいつも層にするので数えない。
     */
    private void submit(OpItem el, Resolved r, AnimatedValues av, WalkAnchor parent, List<Group> chain) {
        if (pending != null) settle(chain);
        boolean wait = false;
        for (int gi = 0, gn = chain.size(); gi < gn; gi++) {
            Group g = chain.get(gi);
            if (!counted(g) || seen(g) == G_MANY) continue;
            setSeen(g, G_ONE); // 初めて（か、1 つで終わった後にまた）部品が来た
            wait = true;
        }
        if (!wait) {
            drawChained(el, r, av, parent, chain);
            return;
        }
        held.copyFrom(el); // 項目は呼び出しの間だけ有効な読み口なので、待たせるなら置き場へ写す（M3b-4.29・4.30f）
        pending = held;
        pendingRes = r;
        pendingAnim = av;
        pendingParent = parent;
        pendingChain = chain;
    }

    /**
     * 待たせた項目のグループのうち部品が 1 つのものを、次に描く項目の鎖 {@code next}（無ければ null）にも入っているかで決めてから描く: 入っていれば
     * 部品が 2 つ以上（層にする）、入っていなければ 1 つで終わった（グループの部品は描画順で続くので、不透明度を項目に掛けても同じ絵）。
     */
    private void settle(List<Group> next) {
        PaintItem el = pending;
        List<Group> chain = pendingChain;
        Resolved r = pendingRes;
        AnimatedValues av = pendingAnim;
        WalkAnchor parent = pendingParent;
        pending = null;
        pendingRes = null;
        pendingAnim = null;
        pendingParent = null;
        pendingChain = null;
        for (int gi = 0, gn = chain.size(); gi < gn; gi++) {
            Group g = chain.get(gi);
            if (!counted(g) || seen(g) != G_ONE) continue;
            setSeen(g, next != null && containsSame(next, g) ? G_MANY : G_ENDED);
        }
        drawChained(el, r, av, parent, chain);
    }

    /** 待たせた項目があれば、そのグループを終わったものとして描く（保持層の範囲の前後・走査の終わり）。 */
    private void flush() {
        if (pending != null) settle(null);
    }

    private static boolean counted(Group g) { return g.spec() == null && g.maskOf() == null; }

    private static boolean containsSame(List<Group> chain, Group g) {
        for (int i = 0, n = chain.size(); i < n; i++) if (chain.get(i) == g) return true;
        return false;
    }

    /**
     * 保つ層 {@code i} の錨 {@code a} を描画側へ知らせる（描く順。走査ごとに 1 度）: 待たせた項目とグループを先に描き切ってから、錨の根の座標の
     * 姿勢と層の画素の座標の姿勢を渡す。以後の根の段の項目は描画側が次の段へ描く。グループの効果の内側の層（{@link Layerization#nested}。M3g-8）は
     * 段を区切らない: 祖先のグループ（部品の数を数えるものも層にする）を開いたままにし、層の中身を描き終えた所で層の画素をグループの層へ写す
     * （{@link #leaveNested}）。
     */
    private void announce(int i, WalkAnchor a) {
        announced[i] = true;
        Resolved device = poses.anchor(a);
        boolean nested = poses.layers().nested(i);
        List<Group> outer = nested && device != null ? outerGroups(device.groups(), poses.seqOf(a)) : List.of();
        for (int gi = 0, gn = outer.size(); gi < gn; gi++) if (counted(outer.get(gi))) setSeen(outer.get(gi), G_MANY); // 層の画素を受けるので層にする
        flush();
        leaveNested();
        painter.syncLayers(outer, device == null ? null : itemAt(a.item, device, a.values, a.parent));
        if (device == null || a.inner == null) return;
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
            // フィルター・マスクのあるグループと、描く部品が 2 つ以上のグループだけ層にする（部品が 1 つなら、部品ごとに不透明度を掛けても同じ）
            if (!counted(g) || seen(g) == G_MANY) layered.add(g);
            else flat *= g.opacity();
        }
        LayerContext.Item at = itemAt(el, r, av, parent);
        painter.syncLayers(layered, at);
        painter.drawItem(el, at, flat);
    }

    /**
     * マスク画像を描く項目の鎖: 祖先のグループの鎖の、マスクを持つ箱（項目の親の錨 {@code owner}）のグループの後ろにマスクの層を挟む（M3b-4.19）。
     * 層の中身は錨の子孫なので、ほかの項目の鎖は親子の鎖のまま。
     */
    private List<Group> maskChain(WalkAnchor owner, List<Group> base) {
        if (owner == null) return base;
        int seq = poses.seqOf(owner);
        for (int gi = 0, gn = base.size(); gi < gn; gi++) {
            Group g = base.get(gi);
            if (g.anchor() != seq || g.spec() == null || !g.spec().masked()) continue;
            List<Group> out = new ArrayList<>(gn + 1);
            out.addAll(base.subList(0, gi + 1));
            out.add(new Group(g.id() + "#mask", 1f, g.anchor(), null, g.map(), g.id(), g.pose(), null));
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
        public Resolved owner(String id) {
            if (id == null) return null;
            if (el.idIs(id)) return r;
            return poses.ancestor(parent, id);
        }
    }

    /** 保持層の中身の文脈（使い回す。保持の呼び出しの間だけ有効）。 */
    private final class ContentView implements LayerContext.Content {
        SceneTraversal.Content c;

        @Override public String id() { return c.id; }

        @Override
        public String ownerId() { // 中身の節の ID はコンテナの ID に接尾辞を足したもの（HtmlNode#scrollContentKey）
            String id = id();
            return id.endsWith(SCROLL_CONTENT_SUFFIX) ? id.substring(0, id.length() - SCROLL_CONTENT_SUFFIX.length()) : id;
        }

        @Override public Object token() { return c.token(); }

        @Override public Resolved resolved() { return poses.anchor(c.anchor); }

        @Override public Resolved owner(String id) { return poses.ancestor(c.anchor, id); }

        @Override public ClipRect clip() { return c.clip; }

        @Override public boolean retainable() { return traversal.contentRetainable(c); }
    }

    private final ItemView itemView = new ItemView();
    private final ContentView contentView = new ContentView();

    private LayerContext.Item itemAt(PaintItem el, Resolved r, AnimatedValues av, WalkAnchor parent) {
        itemView.el = el;
        itemView.r = r;
        itemView.av = av;
        itemView.parent = parent;
        return itemView;
    }

    private LayerContext.Content contentAt(SceneTraversal.Content c) {
        contentView.c = c;
        return contentView;
    }

}

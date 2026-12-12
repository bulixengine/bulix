package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.box.BoxRole;
import com.nishiyu.enderframelib.core.css.WritingModes;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.function.Supplier;

/**
 * 書字方向の根（M8-2。CSS Writing Modes 4 §3.1・§7。旧 M2b-5 の包む箱と回転の {@code transform} の代わり）: 座標の写し方が親の内容と違う箱
 * （{@link BoxNode#orthogonal}。横書きの中の縦書き・縦書きの中の横書き・{@code vertical-rl} の中の {@code vertical-lr} など）の、親の流れと
 * 自分の流れの受け渡し。
 *
 * <p>根は自分の書字方向の論理の軸で、自分の整形（ブロック・flex・グリッド・表）が組む（中の断片 {@code F}。制約の書字方向は根の書字方向）。
 * この口はその前後だけを受け持つ: 親の制約から根の制約を作り（直交なら親のブロックの寸法が根の行の長さ。§7.3）、{@code F} を親の軸の
 * 断片（外の断片）に包んで返す。外の断片は親の軸の大きさと余白を持ち、流れに {@code F} 1 つを {@code (0, 0)} に持つ（縁は持たない。
 * 描画の出口 {@code SceneEmitter} は外の断片を飛ばして {@code F} の層を作る）。根の中の流れの外の子孫で包含ブロックが根の外にあるもの
 * （{@code fixed} など）の静的位置は、根の軸から親の軸へ写して上へ渡す。</p>
 *
 * <ul>
 *   <li>直交（横書きと縦書き）: 根の行の長さは親が決めたブロックの寸法・指定・包含ブロックの確定したブロックの寸法（親が渡す使える
 *       ブロックの寸法 {@link ConstraintSpace#availableBlockSize}）
 *       ・初期包含ブロックの順（根の整形が自分の幅として決める）。親の軸の幅は {@code F} のブロックの寸法、高さは行の長さ。</li>
 *   <li>平行（縦書きどうしで写し方が違う）: インラインの軸は同じなので、親の制約の寸法をそのまま渡す。</li>
 * </ul>
 */
final class OrthogonalFlow implements FormattingEngine {
    static final OrthogonalFlow INSTANCE = new OrthogonalFlow();

    private OrthogonalFlow() { }

    /** 書字方向 {@code wm} の流れに置かれた箱 {@code n} をこの口が受け持つか（書字方向の根で、写し方が {@code wm} と違う）。 */
    static boolean adapts(BoxNode n, int wm) {
        return n.orthogonal != 0 && n.kind != BoxKind.NONE
                && WritingModes.coordinates(wm) != WritingModes.coordinates(ownFlow(n));
    }

    /**
     * 書字方向 {@code wm} の流れに置かれた箱 {@code n} が制約の使えるブロックの寸法（{@link ConstraintSpace#availableBlockSize}）を読むか:
     * 直交フローの根だけ（行の長さの上限。平行な根は親の寸法をそのまま使う）。
     */
    static boolean readsAvailableBlockSize(BoxNode n, int wm) {
        return n.orthogonal != 0 && WritingModes.orthogonal(wm, ownFlow(n));
    }

    /** 書字方向の根の書字方向（{@code WritingModes} の定数）。 */
    static int ownFlow(BoxNode n) {
        return n.orthogonal & 0x0F;
    }

    /** 外の断片（親の軸）か: 書字方向の根の断片で、制約が根の書字方向でないもの。中の断片は {@link #inner}。 */
    static boolean isOuter(LayoutFragment f) {
        return f.box != null && adapts(f.box, f.space.writingMode);
    }

    /** 外の断片 {@code f} の中の断片（根の軸）。 */
    static LayoutFragment inner(LayoutFragment f) {
        return f.flow.chunks[0].frags[0];
    }

    /** 書字方向を {@code wm} にして {@code work} を走らせる（終われば元へ戻す）。 */
    static <T> T within(int wm, LayoutSession s, Supplier<T> work) {
        int prev = s.enterWritingMode(wm);
        try {
            return work.get();
        } finally {
            s.enterWritingMode(prev);
        }
    }

    @Override
    public LayoutFragment layout(BoxNode node, ConstraintSpace space, LayoutFragment prior, LayoutSession s) {
        int outer = space.writingMode, own = ownFlow(node);
        boolean orth = WritingModes.orthogonal(outer, own);
        BoxGeometry g = new BoxGeometry(node.style, space.availableWidth, s); // 親の軸の余白
        ConstraintSpace in = innerSpace(node, space, orth, own, space.edgeBase(), s);
        LayoutFragment pf = prior != null && isOuter(prior) && prior.box == node ? inner(prior) : null;
        LayoutFragment f = within(own, s, () -> s.cache().layout(node, in, pf, s));
        float w = orth ? f.height : f.width, h = orth ? f.width : f.height;
        float ml = g.mL;
        boolean definite = !Float.isNaN(space.fixedWidth) || !Float.isNaN(g.specifiedWidth(node.style, space.availableWidth, s));
        // 縮小して合わせた幅（直交の根の auto の幅は内容のブロックの寸法）の箱は auto 余白で寄せない
        if (definite && node.kind.blockLevel()) ml = BoxSizing.marginLeft(g, space.availableWidth, w, space.containerRtl());
        FlowChunk fc = new FlowChunk(null, null, new LayoutFragment[]{f}, new float[]{0}, new float[]{0}, h, 0, 0, 0, 0,
                false, null, null, 0);
        ChunkedFlow chunks = new ChunkedFlow(new FlowChunk[]{fc}, new float[]{0}, 0, false);
        return new LayoutFragment(node, space, w, h, LayoutUnit.snap(ml), Math.max(0, g.mT), Math.min(0, g.mT),
                Math.max(0, g.mB), Math.min(0, g.mB), 0, 0, false, chunks, null, escaped(f, own, outer), null,
                baseline(f, orth, own, outer, h, true), baseline(f, orth, own, outer, h, false), kinds(f, orth, own, outer),
                Floats.Space.EMPTY, null);
    }

    /**
     * 根の制約（根の書字方向）。直交なら: 使えるインラインの寸法は親の使えるブロックの寸法（{@link ConstraintSpace#availableBlockSize}。
     * 包含ブロックの確定したブロックの寸法か、グリッドが行を決める前の見積もり）、無ければ
     * 初期包含ブロックの根のインラインの軸の大きさ（CSS Writing Modes 4 §7.3）。親が決めた高さは根の幅（行の長さ）、親が決めた幅は根の
     * ブロックの寸法、ブロックの寸法の % の基準は親の使える幅、根自身の % の余白・パディングの基準は {@code edge}。親が行の長さを
     * 決めなければ使えるインラインの寸法へ縮小して合わせる。根自身の行の長さの %（親の軸の {@code height} など）も使える寸法で解く
     * （包含ブロックが不定なら初期包含ブロック。CSS Writing Modes 4 §7.3.1。親の % の高さの基準は読まない）。平行なら親の寸法をそのまま。
     * どちらも独立した整形コンテキスト。
     */
    private static ConstraintSpace innerSpace(BoxNode node, ConstraintSpace p, boolean orth, int own, float edge, LayoutSession s) {
        int flags = ConstraintSpace.FORMATTING_ROOT | (p.flags & ConstraintSpace.CONTENT_BLOCK_SIZE);
        if (!orth) return new ConstraintSpace(p.availableWidth, p.fixedWidth, p.fixedHeight, p.percentHeightBase, flags, own).withSubgrid(p.subgrid());
        float pct = p.availableBlockSize;
        float avail = !Float.isNaN(pct) && pct > 0 ? pct : WritingModes.isVertical(own) ? s.viewportH() : s.viewportW();
        float fixed = p.fixedHeight;
        // auto の行の長さは使える寸法へ縮小して合わせる（fit-content。CSS Writing Modes 4 §7.3）。ルート要素は初期包含ブロックを
        // 埋め（文書の主な書字方向は根が決める）、aspect-ratio の箱は根の整形が確定した寸法から比で決める
        if (Float.isNaN(fixed) && node.role != BoxRole.ROOT && !(BoxGeometry.aspectRatio(node.style, s) > 0)) {
            fixed = within(own, s, () -> {
                BoxGeometry g = new BoxGeometry(node.style, edge, s);
                MinMaxContext ctx = MinMaxContext.of(p.availableWidth, p.fixedWidth).forBox(node, own);
                return BoxSizing.fitContentWidth(node, g, avail, Math.max(0, avail - g.mL - g.mR), ctx, s);
            });
        }
        // 根自身の % の余白・パディングは包含ブロックの（親の書字方向の）インラインの寸法が基準（CSS Writing Modes 4 §7.1）
        // 親グリッドが渡すサブグリッドの共有の軸は根の書字方向の軸で渡されている（GridSubgrid#tracks）
        return new ConstraintSpace(avail, fixed, p.fixedWidth, p.availableWidth, flags, own, edge).withSubgrid(p.subgrid());
    }

    /**
     * 根の中から上へ渡す流れの外の子孫の静的位置を、根の軸から親の軸へ写す（根の border-box 基準のまま）。静的位置は箱の始めの角
     * （行の左・ブロックの始め）なので、点も大きさ 0 の領域として写し、親の軸で終わりの側になった辺には箱の大きさが決まった後で
     * 揃える（{@code vertical-rl} の根の中の点は、親の横書きの軸では箱の右の辺）。領域の揃え方も軸ごとに写す。
     */
    private static OutOfFlow.Pending[] escaped(LayoutFragment f, int own, int outer) {
        if (f.pending == null || f.pending.length == 0) return null;
        float[] o = WritingModeConverter.between(own, outer, 0, 0, 0, 0, f.width, f.height);
        float[] ux = WritingModeConverter.between(own, outer, 1, 0, 0, 0, f.width, f.height);
        float[] uy = WritingModeConverter.between(own, outer, 0, 1, 0, 0, f.width, f.height);
        boolean swap = ux[0] == o[0]; // 根の行の向き（x）が親の x に写らない＝軸が入れ替わる
        OutOfFlow.Pending[] out = new OutOfFlow.Pending[f.pending.length];
        for (int i = 0; i < out.length; i++) {
            OutOfFlow.Pending p = f.pending[i];
            float aw = Float.isNaN(p.areaW()) ? 0 : p.areaW(), ah = Float.isNaN(p.areaH()) ? 0 : p.areaH();
            float[] r = WritingModeConverter.between(own, outer, p.x(), p.y(), aw, ah, f.width, f.height);
            // 親の x・y の軸に写る根の軸の揃え方（向きが逆なら 1 から引く）
            float ax = swap ? p.alignY() : p.alignX(), ay = swap ? p.alignX() : p.alignY();
            boolean revX = swap ? uy[0] < o[0] : ux[0] < o[0], revY = swap ? ux[1] < o[1] : uy[1] < o[1];
            out[i] = new OutOfFlow.Pending(p.box(), r[0], r[1], r[2], r[3], revX ? 1 - ax : ax, revY ? 1 - ay : ay, -1, p.path());
        }
        return out;
    }

    /**
     * 外の断片のベースラインの組の片側（親の軸の border-box の上から。M8-6 ④）。直交なら組を持たない（NaN。揃える側が自分の文脈の縁から
     * 合成する。CSS Box Alignment 3 §9.1・CSS Inline 3 §4.1.3）。平行なら中の断片の組で、ブロックの向きが逆なら最初と最後が入れ替わり、
     * 反対の縁から測る。
     */
    private static float baseline(LayoutFragment f, boolean orth, int own, int outer, float h, boolean first) {
        if (orth) return Float.NaN;
        if (!flipped(own, outer)) return first ? f.firstBaseline : f.lastBaseline;
        return h - (first ? f.lastBaseline : f.firstBaseline);
    }

    /** 外の断片の組の種類（{@link #baseline} と同じく、ブロックの向きが逆なら最初と最後の印を入れ替える）。 */
    private static int kinds(LayoutFragment f, boolean orth, int own, int outer) {
        if (orth || !flipped(own, outer)) return orth ? 0 : f.baselineKinds;
        int k = f.baselineKinds;
        return ((k & Baselines.FIRST_CENTRAL) != 0 ? Baselines.LAST_CENTRAL : 0) | ((k & Baselines.LAST_CENTRAL) != 0 ? Baselines.FIRST_CENTRAL : 0);
    }

    private static boolean flipped(int own, int outer) {
        return WritingModes.blockFromRight(own) != WritingModes.blockFromRight(outer);
    }

    /**
     * 内在サイズ（親のインラインの軸）。直交なら根を組んだブロックの寸法（min と max は同じ。根の幅は内容を組んで決まる）。使える
     * インラインの寸法は整形と同じ規則で、親が決めた確定したブロックの寸法（{@link MinMaxContext#blockSize}）、文脈の使えるブロックの寸法
     * （{@link MinMaxContext#availableBlockSize}）、初期包含ブロックの順。平行なら根の整形の内在サイズ。
     */
    @Override
    public MinMaxSizes computeMinMaxSizes(BoxNode node, MinMaxContext ctx, LayoutSession s) {
        int own = ownFlow(node);
        if (!WritingModes.orthogonal(s.writingMode(), own)) {
            return within(own, s, () -> FormattingEngine.ofKind(node).computeMinMaxSizes(node, ctx, s));
        }
        ConstraintSpace p = new ConstraintSpace(Float.NaN, Float.NaN, ctx.blockSize, Float.NaN, ctx.availableBlockSize, 0, s.writingMode());
        ConstraintSpace in = innerSpace(node, p, true, own, 0, s); // 内在サイズへの寄与では % の余白・パディングは 0（CSS Sizing 3 §5.2.1）
        LayoutFragment f = within(own, s, () -> s.cache().layout(node, in, (LayoutFragment) null, s));
        float size = LayoutUnit.snap(Math.max(0, f.height));
        return new MinMaxSizes(size, size);
    }
}

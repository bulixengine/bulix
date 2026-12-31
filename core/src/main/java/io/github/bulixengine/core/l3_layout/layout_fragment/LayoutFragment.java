package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BreakToken;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import io.github.bulixengine.core.l3_layout.constraint_space.Insets;
import io.github.bulixengine.core.l3_layout.constraint_space.SizingContext;
import io.github.bulixengine.core.l3_layout.constraint_space.UsedEdges;

/**
 * 不変のレイアウト出力（Engine v3 BX-170）。{@code (BoxNode, ConstraintSpace) → LayoutFragment} の純粋な変換の結果で、
 * 作った後は一切書き換えない。一時的な通信欄（旧 {@code overrideWidth}・{@code floatSpace}）は持たない。
 *
 * <p>入力の {@link #box} と {@link #space} を自分で持つので、断片がそのままキャッシュのスロットになる
 * （{@code box == 子 && space.equals(制約)} なら使い回せる）。</p>
 *
 * <p>余白の相殺: 親と相殺できる上下の余白は、正の最大と負の最小の組（margin strut）として外へ出す。
 * 親はこれを兄弟の間・自分の上下と組み合わせる（{@code BlockFlow}）。子の余白と相殺して変わった箱だけが {@link Struts} を持ち、ほかは使った縁
 * （{@link #edges}）の自分の余白から答える（BX-399E。実文書 9 本の 2,217 個は、全てが自分の余白のままだった）。</p>
 */
public final class LayoutFragment {
    /** 元の箱（匿名のインラインの塊は null）。 */
    public final BoxNode box;
    /** この断片を作った制約。 */
    public final ConstraintSpace space;
    /** border-box の寸法。 */
    public final float width, height;
    /** ブロックの流れでの左の余白（auto の中央寄せを解いた後）。 */
    public final float marginLeft;
    /** 外へ出す上・下の余白のうち、自分の余白（{@link #edges}）と違うもの。同じなら null。 */
    private final Struts struts;
    /**
     * 使った縁（余白・枠線・パディング。{@link #space} の書字方向の論理の辺）。余白の左は {@link #marginLeft}。枠線を重ねる表とセルは重ねて決めた枠線を、
     * 切り出した断片は切り口の無い縁を持つ。行・行グループは持たない。書字方向の根の外の断片は余白だけを持つ（ほかは中の断片）。
     */
    public final UsedEdges edges;
    /** 内容ボックスの左上（border-box の左上から。パディング＋枠線）。 */
    public final float insetLeft, insetTop;
    /** 高さ 0 で上下の余白が素通しに相殺される箱か。 */
    public final boolean collapseThrough;
    /** 子の断片（ブロック・flex の子。無ければ null）。 */
    public final ChunkedFlow flow;
    /** インライン整形の行（無ければ null）。 */
    public final LineFragment[] lines;
    /** 包含ブロックへ渡す流れの外の子孫の静的位置（border-box 基準。無ければ null）。 */
    public final PendingOof[] pending;
    /** この箱が包含ブロックとして置いた流れの外の断片（無ければ null）。 */
    public final PlacedFragment[] oof;
    /**
     * ベースラインの組（BX-308 ④。CSS Box Alignment 3 §9.1。border-box の上端から）: 最初と最後のベースライン。整形コンテキストが決めた値
     * （flex・グリッドの最初の行の揃え・表の最初の行・置換要素の部品）か、行と子の流れから求めた値（{@link Baselines#derive}）。持たない（NaN）
     * ことが合成の印で、揃える側が自分の文脈の縁から合成する（{@link Baselines#resolve}）。
     */
    public final float firstBaseline, lastBaseline;
    /** 組の種類（{@link Baselines#FIRST_CENTRAL}・{@link Baselines#LAST_CENTRAL}: 中央のベースライン。無ければアルファベット）。 */
    public final byte baselineKinds;
    /**
     * この断片の部分木が置いた float の除外領域（自分の border-box 基準）。独立した整形コンテキストを作らないブロックだけが持ち、
     * 親が後ろの兄弟に避けさせる（{@code Floats}）。無ければ {@link FloatSpace#EMPTY}。
     */
    public final FloatSpace floatsOut;
    /**
     * 段組の容器の希少な出力（列の間の線と、断片化の器を受けて組んだときの器の切れ目。{@link ColumnOutput}）。段組でない箱は null。
     */
    public final ColumnOutput columns;

    private LayoutFragment(Builder b) {
        box = b.box;
        space = b.space;
        width = b.width;
        height = b.height;
        marginLeft = b.marginLeft;
        edges = b.edges;
        assert edges != null : "箱の断片は使った縁を決める: " + box;
        struts = b.topPos == Math.max(0, edges.mT()) && b.topNeg == Math.min(0, edges.mT()) && b.bottomPos == Math.max(0, edges.mB())
                && b.bottomNeg == Math.min(0, edges.mB()) ? null : new Struts(b.topPos, b.topNeg, b.bottomPos, b.bottomNeg);
        insetLeft = b.insetLeft;
        insetTop = b.insetTop;
        collapseThrough = b.collapseThrough;
        flow = b.flow;
        lines = b.lines;
        pending = b.pending;
        oof = b.oof;
        floatsOut = b.floatsOut;
        columns = b.columns;
        boolean own = box != null && Baselines.central(box.style, space.writingMode);
        if (b.baselineKinds == Baselines.DERIVE) {
            long f = Baselines.derive(box, lines, flow, insetTop, true, own), l = Baselines.derive(box, lines, flow, insetTop, false, own);
            this.firstBaseline = Baselines.position(f);
            this.lastBaseline = Baselines.position(l);
            this.baselineKinds = (byte) ((Baselines.centralOf(f) ? Baselines.FIRST_CENTRAL : 0) | (Baselines.centralOf(l) ? Baselines.LAST_CENTRAL : 0));
        } else {
            this.firstBaseline = b.firstBaseline;
            this.lastBaseline = b.lastBaseline;
            this.baselineKinds = (byte) (b.baselineKinds != Baselines.OWN_KIND ? b.baselineKinds
                    : own ? Baselines.FIRST_CENTRAL | Baselines.LAST_CENTRAL : 0);
        }
    }

    /** 子の余白と相殺した後の、外へ出す上・下の余白（正の最大と負の最小）。 */
    private record Struts(float topPos, float topNeg, float bottomPos, float bottomNeg) {}

    /** 外へ出す上の余白の、正の最大。親と相殺しない箱では自分の余白だけ（下の 3 つも同じ）。 */
    public float topPos() {
        return struts != null ? struts.topPos : Math.max(0, edges.mT());
    }

    /** 外へ出す上の余白の、負の最小。 */
    public float topNeg() {
        return struts != null ? struts.topNeg : Math.min(0, edges.mT());
    }

    /** 外へ出す下の余白の、正の最大。 */
    public float bottomPos() {
        return struts != null ? struts.bottomPos : Math.max(0, edges.mB());
    }

    /** 外へ出す下の余白の、負の最小。 */
    public float bottomNeg() {
        return struts != null ? struts.bottomNeg : Math.min(0, edges.mB());
    }

    /**
     * 箱 {@code box}（匿名の塊は null）を制約 {@code space} で組んだ、大きさ {@code width} × {@code height} の断片を作り始める。箱を整形する
     * 道は、作業域を使い回す {@link LayoutSession#fragment} で始める（ここは段組の切り出しなど、数の少ない所の口）。
     */
    public static Builder of(BoxNode box, ConstraintSpace space, float width, float height) {
        return new Builder().start(box, space, width, height);
    }

    /** 断片 {@code f} から断片化で切り出す、印 {@code k}・高さ {@code height} の断片を作り始める（切り口の辺の縁を落とす）。中身は呼び手が決める。 */
    public static Builder slice(LayoutFragment f, BreakToken k, float height) {
        return of(f.box, f.space.withBreakToken(k), f.width, height).marginLeft(f.marginLeft).edges(f.edges.slice(k));
    }

    /** この断片の値から始める（一部だけを替えた断片を作る）。 */
    public Builder with(ConstraintSpace s) {
        Builder b = of(box, s, width, height);
        b.marginLeft = marginLeft;
        b.topMargin(topPos(), topNeg()).bottomMargin(bottomPos(), bottomNeg());
        b.edges = edges;
        b.insetLeft = insetLeft;
        b.insetTop = insetTop;
        b.collapseThrough = collapseThrough;
        b.flow = flow;
        b.lines = lines;
        b.pending = pending;
        b.oof = oof;
        b.floatsOut = floatsOut;
        b.columns = columns;
        return b.baselines(firstBaseline, lastBaseline, baselineKinds);
    }

    /**
     * 断片の値を名前で決める（BX-372。以前は 16〜21 個の値を位置で並べ、余白の 4 つや {@code pending} と {@code oof} の取り違えを型が止め
     * なかった）。決めなかった値は「無し」: 余白と内容ボックスのずれは 0、中身・流れの外の箱・段組は null、ベースラインは行と子の流れから
     * 求める。
     */
    public static final class Builder {
        private BoxNode box;
        private ConstraintSpace space;
        private float width, height;
        private float marginLeft, topPos, topNeg, bottomPos, bottomNeg, insetLeft, insetTop;
        private UsedEdges edges;
        private boolean collapseThrough;
        private ChunkedFlow flow;
        private LineFragment[] lines;
        private PendingOof[] pending;
        private PlacedFragment[] oof;
        private float firstBaseline, lastBaseline;
        private int baselineKinds;
        private FloatSpace floatsOut;
        private ColumnOutput columns;

        /** 全ての値を「無し」に戻して始める。 */
        Builder start(BoxNode box, ConstraintSpace space, float width, float height) {
            assert this.space == null : "前の断片を作り終える前に、同じ作業域で次の断片を始めた";
            this.box = box;
            this.space = space;
            this.width = width;
            this.height = height;
            marginLeft = topPos = topNeg = bottomPos = bottomNeg = insetLeft = insetTop = 0;
            edges = box == null ? UsedEdges.NONE : null;
            collapseThrough = false;
            floatsOut = FloatSpace.EMPTY;
            return baselines(Float.NaN, Float.NaN, Baselines.DERIVE);
        }

        /** 高さを決め直す。 */
        public Builder height(float v) {
            height = v;
            return this;
        }

        Builder marginLeft(float v) {
            marginLeft = v;
            return this;
        }

        /** 使った縁（{@link LayoutFragment#edges}）。箱の断片は必ず決める。 */
        public Builder edges(UsedEdges v) {
            edges = v;
            return this;
        }

        /**
         * 縁 {@code g} で整形した箱の値: 行の左の余白 {@code marginLeft}（auto を配った後）・使った縁・外へ出す上下の余白（箱自身の余白だけ。子の余白と
         * 相殺するなら {@link #topMargin}・{@link #bottomMargin} で決め直す）。
         */
        public Builder box(BoxGeometry g, float marginLeft) {
            return marginLeft(marginLeft).edges(g.used(marginLeft, space.writingMode))
                    .topMargin(Math.max(0, g.mT), Math.min(0, g.mT)).bottomMargin(Math.max(0, g.mB), Math.min(0, g.mB));
        }

        /** 外へ出す上の余白（正の最大と負の最小）。 */
        public Builder topMargin(float positive, float negative) {
            topPos = positive;
            topNeg = negative;
            return this;
        }

        /** 外へ出す下の余白（正の最大と負の最小）。 */
        public Builder bottomMargin(float positive, float negative) {
            bottomPos = positive;
            bottomNeg = negative;
            return this;
        }

        /** 内容ボックスの左上。 */
        public Builder inset(float left, float top) {
            insetLeft = left;
            insetTop = top;
            return this;
        }

        public Builder collapseThrough(boolean v) {
            collapseThrough = v;
            return this;
        }

        public Builder flow(ChunkedFlow v) {
            flow = v;
            return this;
        }

        public Builder lines(LineFragment[] v) {
            lines = v;
            return this;
        }

        /** 包含ブロックへ渡す流れの外の子孫（無ければ null）。 */
        public Builder pending(PendingOof[] v) {
            pending = v;
            return this;
        }

        /** この箱が置いた流れの外の断片（無ければ null）。 */
        public Builder placed(PlacedFragment[] v) {
            oof = v;
            return this;
        }

        /** 置いた断片の後ろに {@code more} を足す（null なら足さない）。 */
        public Builder addPlaced(PlacedFragment[] more) {
            oof = PlacedFragment.concat(oof, more);
            return this;
        }

        /** 置いた断片の先頭に {@code extra}（外側のマーカー・fieldset の legend）を足す。 */
        public Builder prependPlaced(PlacedFragment extra) {
            oof = PlacedFragment.concat(new PlacedFragment[]{extra}, oof);
            return this;
        }

        /** 最初と最後を兼ねるベースライン（種類は箱自身の主なベースライン）。NaN なら行と子の流れから求める。 */
        public Builder baseline(float y) {
            return baselines(y, y, Float.isNaN(y) ? Baselines.DERIVE : Baselines.OWN_KIND);
        }

        /**
         * ベースラインの組を明示する。{@code kinds} は組の種類の印（{@link Baselines#OWN_KIND} なら箱自身の主なベースライン）。明示した NaN は
         * 「組を持たない」（直交する書字方向の根）。
         */
        public Builder baselines(float first, float last, int kinds) {
            firstBaseline = first;
            lastBaseline = last;
            baselineKinds = kinds;
            return this;
        }

        /** ベースラインを持たない。 */
        public Builder noBaselines() {
            return baselines(Float.NaN, Float.NaN, 0);
        }

        public Builder floatsOut(FloatSpace v) {
            floatsOut = v;
            return this;
        }

        public Builder columns(ColumnOutput v) {
            columns = v;
            return this;
        }

        /** 断片を作り、作業域を空にする（使い回す作業域が前の木をつかんだままにしない）。 */
        public LayoutFragment build() {
            LayoutFragment f = new LayoutFragment(this);
            box = null;
            space = null;
            edges = null;
            flow = null;
            lines = null;
            pending = null;
            oof = null;
            floatsOut = null;
            columns = null;
            return f;
        }
    }

    /**
     * 箱 {@code f} だけを原点に置いた子に持つ、箱の無い仮の根（段組の歩き手が 1 つの箱を器の並びへ切るときの根。段抜きの {@code ColumnFlow} と
     * 流れの外の子を切る {@code OofSplit} が共有する。BX-357 A3）。寸法は {@code f} と同じで、余白・ベースラインを持たない。
     */
    public static LayoutFragment walkerRoot(LayoutFragment f) {
        ChunkedFlow flow = new ChunkedFlow(new FlowChunk[]{new FlowChunk(f.space, new LayoutFragment[]{f}, new float[]{0}, new float[]{0},
                f.height, null)}, new float[]{0});
        return of(null, f.space, f.width, f.height).flow(flow).noBaselines().build();
    }

    /** 上下の余白を持たない（流れの余白と相殺しない）同じ断片（段組の中のスパナーを列の幅で組んだ断片。{@link LayoutCache#layout}）。 */
    LayoutFragment withoutBlockMargins() {
        return with(space).topMargin(0, 0).bottomMargin(0, 0).collapseThrough(false).build();
    }

    /**
     * 制約・子の流れ・置いた流れの外の断片だけを替えた断片（段組の列で、列をまたぐ流れの外の子孫を外した箱。{@code Fragmenter}。BX-309 ⑥）。
     * 寸法・余白・行・ベースラインはそのまま。
     */
    public LayoutFragment withPlaced(ConstraintSpace s, ChunkedFlow f, PlacedFragment[] placed) {
        return with(s).flow(f).placed(placed).build();
    }

    /**
     * 行の高さ {@code h} に伸ばし、中身を {@code off} だけ下げた表のセルの断片（中身・行・子の断片は同じ参照。中身の原点 {@link #insetTop} だけが
     * 変わる）。{@code s} は手を加えた印を付けた制約（{@link ConstraintSpace#asAdjusted}）、{@code up} はずらした静的位置。
     */
    public LayoutFragment stretched(ConstraintSpace s, float h, float off, PendingOof[] up) {
        return with(s).height(h).inset(insetLeft, insetTop + off).collapseThrough(false).pending(up)
                .baselines(firstBaseline + off, lastBaseline + off, baselineKinds).build();
    }

    /**
     * 段組の容器の列の間の線（{@code column-rule}。BX-185）。矩形 {x, y, w, h} を border-box 基準で 4 つずつ並べた値。線が無ければ null。
     * 線の種類と幅はレイアウトの入力（{@code column-rule-style}・{@code -width}）で、色だけを描画が読む。
     */
    public float[] columnRules() {
        return columns != null ? columns.rules() : null;
    }

    /** 断片化の器（{@code Fragmentainer}）を受けて組んだ段組の容器の、次の器へ移る位置（border-box の上端から。無ければ null。BX-309 ①）。 */
    public float[] fragmentBreaks() {
        return columns != null ? columns.breaks() : null;
    }

    /** 器を受けて組んだ段組の容器の、器の切れ目が変わり得る器の高さの最小の伸び（{@link ColumnOutput#shortage}。段組でなければ無限）。 */
    public float fragmentShortage() {
        return columns != null ? columns.shortage() : Float.POSITIVE_INFINITY;
    }

    /**
     * 段組の列で切り出した断片か（BX-185。同じ箱が列ごとに複数の断片になる。{@code ColumnFlow}）。切り出した断片は制約に印を持つので、次のフレームの
     * 照合（{@link #reusableFor}）で箱の全体の断片として使われない。
     */
    public boolean columnSlice() {
        return space.breakToken() != null;
    }

    /**
     * 中身を持たない断片か（行の箱も流れの子も無い。float は中身、位置指定の箱と潰れた空白は中身ではない。CSS 2.2 §17.6.1.1 の空のセル）:
     * 表の行のベースライン（{@code TableFlow#baselineAligned}）と {@code empty-cells: hide}（描画。{@code SceneLayer#isEmptyCellHidden}）が
     * 同じ判定を読む（BX-310 ④。以前の描画は層の子のタグと文字の命令を毎回たどって決めていた）。
     */
    public boolean hasNoContent() {
        if (lines != null) return false;
        if (flow != null) for (FlowChunk k : flow.chunks) if (k.frags.length > 0) return false;
        return true;
    }

    /** この制約で作った、この箱の断片か（キャッシュの照合。{@code ==} の高速路つきの値等価）。 */
    public boolean reusableFor(BoxNode b, ConstraintSpace s) {
        return box == b && (space == s || space.equals(s));
    }

    @Override
    public String toString() {
        return "Fragment[" + box + " " + width + "x" + height + "]";
    }

    /** 外の断片（親の軸）か: 書字方向の根の断片で、制約が根の書字方向でないもの。中の断片は {@link #inner}。 */
    public boolean isOuter() {
        return box != null && FormattingKind.adapts(box, space.writingMode);
    }

    /** 外の断片（{@link #isOuter}）の中の断片（根の軸）。 */
    public LayoutFragment inner() {
        return flow.chunks[0].frags[0];
    }

    /** 余白を含む高さ。 */
    public float outerHeight() {
        return height + edges.mT() + edges.mB();
    }

    /**
     * {@code position: relative} のずれ {dx, dy}（ずれなしなら null。BX-326 ④）。% の基準は受け取った制約の包含ブロック（幅は
     * {@link ConstraintSpace#availableWidth}、高さは {@link ConstraintSpace#percentHeightBase}。相対位置の % を持つ子には親が載せる
     * {@link LayoutSession#childSpace}）。ブロック・flex・グリッド・表の全ての親がこの口を通るので、グリッドの項目は領域、表のセルは表が渡した
     * 基準で解ける。
     */
    public float[] relativeOffset(SizingContext s) {
        return box == null ? null : Insets.relative(box.style, space.availableWidth, space.percentHeightBase, s);
    }
}

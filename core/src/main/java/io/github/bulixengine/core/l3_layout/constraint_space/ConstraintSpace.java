package io.github.bulixengine.core.l3_layout.constraint_space;

/**
 * 親が子の整形に渡す制約（Engine v3 BX-170）。寸法は論理の軸（BX-307）: {@link #writingMode} の書字方向で、幅はインラインの寸法
 * （横書きの幅・縦書きの高さ）、高さはブロックの寸法。箱はこの書字方向の軸でスタイルを読み（{@link BoxGeometry}・{@link LogicalBox}）、
 * 断片もこの軸で出す（物理へは描画の出口の {@code WritingModeConverter} が写す）。呼び出しのたびに作り得る値オブジェクトなので、キャッシュは
 * <b>{@code ==} の高速路つきの値等価</b>（{@link #equals}）で照合する（計画書 §3.3 A-4 の案 A。BX-170 の実測で採用）。
 *
 * <p>子の結果に効かない欄は入れない（キーの粗粒化）。例えば % の高さの基準は、子自身が % の高さを持つときだけ載せる
 * （載せないと、親が 2 パスで測られるたびに全ての子が別の制約になり、入れ子で再測定が倍々に増える）。どの欄をどの子に載せるかは
 * {@code LayoutSession#childSpace} の 1 か所で決める。</p>
 *
 * <p>ブロックの寸法の入力は 2 つの欄に分ける（BX-326 ②。決定 DA。LayoutNG の {@code PercentageResolutionSize} と {@code AvailableSize} と
 * 同じ分け方）: {@link #percentHeightBase} は % の高さ・相対位置の % の基準、{@link #availableBlockSize} は直交フローの根の行の長さと
 * 文書の根の初期包含ブロックの使える寸法。多くの親では同じ値（包含ブロックの確定したブロックの寸法）だが、グリッドが行を決める前は
 * % の基準が不定（auto 扱い）で、使える寸法はグリッドの容器の高さの見積もり（CSS Grid 2 §12.1）と、意味が分かれる。以前は 1 つの欄が
 * 両方を兼ね、グリッドが直交する項目だけに見積もりを % の基準として渡していた（その項目の % の高さが行の大きさを決める間に解けていた）。</p>
 *
 * <p>将来の鍵（機能の候補「画面の外のレイアウトを省く」・BX-346）: {@code content-visibility: auto} の箱のレイアウトも省くなら、「今は中身を組まない」の印と、代わりに置く最後に測った
 * 大きさ（{@code contain-intrinsic-size: auto} の記憶）が要る。どちらもスクロールと前の整形で決まり、箱からは引けない。大きさは内在サイズにも効くので
 * {@link MinMaxContext} にも足す。</p>
 */
public final class ConstraintSpace {
    /** 独立した整形コンテキストを作る（flex の項目・ルート）。子との余白の相殺をしない。 */
    public static final int FORMATTING_ROOT = 1;
    /** 自分の {@code height} を掛けずに内容の高さで測る（column flex の内容基準の基準の大きさ・自動最小サイズ）。 */
    public static final int CONTENT_BLOCK_SIZE = 2;
    /** 包含ブロックの {@code direction} が rtl（ブロックの箱の左右の余白が決まりすぎたとき、右の余白を残して右に寄せる。CSS 2.1 §10.3.3）。 */
    public static final int CONTAINER_RTL = 4;
    /**
     * 親が整形の後で手を加えた断片の印（BX-326 ②。表が行の高さへ伸ばし中身を {@code vertical-align} でずらしたセル。{@code TableFlow#stretched}）。
     * 整形の結果ではないので、どの整形の制約とも一致させない（子へ渡す制約には付かない）。以前は {@link #fixedHeight} に伸ばした高さを
     * 載せて鍵を分けていたが、セルは高さを決められて整形されたわけではなく、1 つの欄に 2 つの意味を持たせていた（決定 DA）。
     */
    static final int ADJUSTED = 8;
    /**
     * 段組の容器と同じ整形コンテキストの中の箱の印（BX-309 ④）: この制約で組む箱が {@code column-span: all} ならスパナー（{@link Columns#spanner}）。
     * 段組の容器が中身の子へ付け、独立した整形コンテキストを作らず {@code fixed} の包含ブロックでもないブロックの流れが子へ渡す（CSS Multicol 1
     * §6.1。Blink の {@code IsInColumnBfc} と同じ入力）。スパナーは独立した整形コンテキストの根で、列の幅で組むときは上下の余白を流れへ出さない
     * （余白は段組の容器が列の並びの外に置く。{@code LayoutCache#layout}）。
     */
    public static final int IN_COLUMNS = 16;
    /**
     * 表のセルの印（BX-310 ④。CSS Tables 3 の行の整形）: 断片の高さは中身の高さ（縁を含む）のまま返し、指定の高さと行の高さは表が足す
     * （{@code TableFlow#rowHeights}・{@code #stretched}。縦揃えは中身の高さで決まる）。{@link #fixedHeight} は行の高さが決まった後で整形し直す
     * セルの高さで、中身の % の高さの基準になる（NaN なら指定の高さ）。以前はセルの断片が指定の高さを含み、指定の高さのセルの中身が縦に揃わず、
     * 行や表の高さで伸びたセルの中身の % が伸びる前の高さで解けていた。
     */
    public static final int CELL_CONTENT = 32;

    /** 包含ブロックの幅（余白・パディング・幅の % の基準。auto の幅はここから余白を引いた値）。 */
    public final float availableWidth;
    /** 親が決めた枠の幅（border-box）。NaN なら箱自身が決める。 */
    public final float fixedWidth;
    /** 親が決めた枠の高さ（border-box）。NaN なら箱自身が決める。 */
    public final float fixedHeight;
    /**
     * % の高さの基準（{@code height}・{@code min/max-height}・{@code position: relative} の {@code top/bottom} の %。確定していなければ NaN。
     * 載るのはそれを持つ箱だけ）。
     */
    public final float percentHeightBase;
    /**
     * 使えるブロックの寸法（NaN なら無い）: 直交フローの根では行の長さの上限（CSS Writing Modes 4 §7.3 の使える大きさ。包含ブロックの
     * 確定したブロックの寸法か、グリッドが行を決める前の容器の高さの見積もり。無ければ初期包含ブロック。{@code OrthogonalFlow}）、文書の根では
     * 初期包含ブロックの高さ（ルート要素の % の高さの基準・流れの外の箱の包含ブロック）。載るのはこの 2 つの箱だけ。
     */
    public final float availableBlockSize;
    public final int flags;
    /**
     * 制約の書字方向（{@code WritingModes} の定数。BX-307）: 箱を組む論理の軸。親の内容の書字方向で、書字方向の根の中身を組むときだけ根の
     * 書字方向（{@code OrthogonalFlow}）。{@link #flags} の {@link #CONTAINER_RTL} と合わせて書字方向と向き（writing direction mode）。
     */
    public final int writingMode;
    /**
     * 箱自身の余白・パディングの % の基準（BX-307。NaN なら {@link #availableWidth}）。書字方向の根の中身を組む制約だけが持つ: % の余白・
     * パディングは包含ブロックの親の書字方向のインラインの寸法が基準で（CSS Writing Modes 4 §7.1・CSS Box 4 §3）、根の使える
     * インラインの寸法（親のブロックの寸法）とは別の値になる。読むのは {@link #edgeBase()}。
     */
    public final float edgeBasis;
    /**
     * 同じ BFC の外の float の除外領域（x は包含ブロックの内容ボックス、y は自分の border-box の上端が基準。自分の上端より下に掛かる
     * 矩形だけ）。独立した整形コンテキストを作らないブロックの子にだけ載り、それ以外は {@link FloatSpace#EMPTY}。値等価で鍵に入る。
     */
    public final FloatSpace exclusions;
    /**
     * 特定の整形だけが子へ渡す付加の入力（無ければ null）。値等価で鍵に入る。以前は 3 択の排他の 1 スロットだったが、互いに合成できる
     * 3 つの欄の束にした（BX-309。決定 CV。表のセルの中の断片化・サブグリッドの中の断片化を同時に表せる）。
     */
    public final Extras extras;

    /**
     * 付加の入力の束（値等価。全て無ければ束ごと null）。
     * <ul>
     *   <li>{@code borders}: 枠線を重ねる表（{@code border-collapse: collapse}）のセルの使う枠線の幅（表が隣のセル・表の枠線と
     *       重ねて決めた半分ずつ。BX-183）。</li>
     *   <li>{@code subgrid}: 親グリッドがサブグリッドの項目へ渡す、共有する軸の線の名前と寸法（G2）。</li>
     *   <li>{@code fragmentainer}: 外側の段組の列で分けて組む段組の容器（入れ子の段組）へ渡す、断片化の器の残りと高さ（{@link Fragmentainer}。
     *       BX-309 ①）。</li>
     *   <li>{@code breakToken}: 断片化で切り出した断片の印（{@link BreakToken}。子へ渡す入力ではなく、切り出した断片を箱の全体の断片と
     *       照合させない）。</li>
     * </ul>
     */
    public record Extras(Edges borders, SubgridTracks subgrid, Fragmentainer fragmentainer, BreakToken breakToken) {
        static Extras of(Edges b, SubgridTracks t, Fragmentainer f, BreakToken k) {
            return b == null && t == null && f == null && k == null ? null : new Extras(b, t, f, k);
        }
    }

    public ConstraintSpace(float availableWidth, float fixedWidth, float fixedHeight, float percentHeightBase, int flags) {
        this(availableWidth, fixedWidth, fixedHeight, percentHeightBase, flags, 0);
    }

    /** 書字方向 {@code writingMode}（{@code WritingModes} の定数）の制約。 */
    public ConstraintSpace(float availableWidth, float fixedWidth, float fixedHeight, float percentHeightBase, int flags, int writingMode) {
        this(availableWidth, fixedWidth, fixedHeight, percentHeightBase, Float.NaN, flags, writingMode);
    }

    /** 使えるブロックの寸法 {@code availableBlockSize}（{@link #availableBlockSize}）も持つ制約。 */
    public ConstraintSpace(float availableWidth, float fixedWidth, float fixedHeight, float percentHeightBase, float availableBlockSize, int flags,
                    int writingMode) {
        this(availableWidth, fixedWidth, fixedHeight, percentHeightBase, availableBlockSize, flags, writingMode, Float.NaN, FloatSpace.EMPTY, null);
    }

    /** 書字方向の根の中身を組む制約（{@code edgeBasis} は根自身の余白・パディングの % の基準。{@code OrthogonalFlow}）。 */
    public ConstraintSpace(float availableWidth, float fixedWidth, float fixedHeight, float percentHeightBase, int flags, int writingMode,
                    float edgeBasis) {
        this(availableWidth, fixedWidth, fixedHeight, percentHeightBase, Float.NaN, flags, writingMode, edgeBasis, FloatSpace.EMPTY, null);
    }

    public ConstraintSpace(float availableWidth, float fixedWidth, float fixedHeight, float percentHeightBase, float availableBlockSize, int flags,
                    int writingMode, float edgeBasis, FloatSpace exclusions, Extras extras) {
        this.availableBlockSize = availableBlockSize;
        this.writingMode = writingMode;
        this.edgeBasis = edgeBasis;
        this.extras = extras;
        this.availableWidth = availableWidth;
        this.fixedWidth = fixedWidth;
        this.fixedHeight = fixedHeight;
        this.percentHeightBase = percentHeightBase;
        this.flags = flags;
        this.exclusions = exclusions;
    }

    /**
     * 使える幅だけを {@code w} へ縮めた制約（float の横の残り幅へ縮小して合わせる表と直交フローの根。{@code FloatAvoid}）。余白・パディングの % の基準は包含ブロックの幅のまま
     * （{@link #edgeBase()} を保つ。CSS 2.2 §8.3）で、確定した寸法・書字方向・除外領域・付加の入力は全て引き継ぐ。
     */
    public ConstraintSpace withAvailableWidth(float w) {
        float edge = edgeBase();
        if (Float.compare(w, availableWidth) == 0) return this;
        return new ConstraintSpace(w, fixedWidth, fixedHeight, percentHeightBase, availableBlockSize, flags, writingMode, w == edge ? Float.NaN : edge, exclusions, extras);
    }

    /** 親が幅を {@code w}（border-box）に決めた制約。% の基準（使える幅）は変えない（float を避けて残り幅に縮む箱。{@code FloatAvoid}）。 */
    public ConstraintSpace withFixedWidth(float w) {
        return new ConstraintSpace(availableWidth, w, fixedHeight, percentHeightBase, availableBlockSize, flags, writingMode, edgeBasis, exclusions, extras);
    }

    /** 除外領域だけを差し替えた制約（同じなら自分）。 */
    public ConstraintSpace withExclusions(FloatSpace e) {
        return e.equals(exclusions) ? this : new ConstraintSpace(availableWidth, fixedWidth, fixedHeight, percentHeightBase, availableBlockSize, flags, writingMode, edgeBasis, e, extras);
    }

    /** セルの使う枠線だけを差し替えた制約（同じなら自分）。 */
    public ConstraintSpace withBorders(Edges b) {
        return withExtras(Extras.of(b, subgrid(), fragmentainer(), breakToken()));
    }

    /** サブグリッドの項目へ渡す共有の軸だけを差し替えた制約（同じなら自分。G2）。 */
    public ConstraintSpace withSubgrid(SubgridTracks t) {
        return withExtras(Extras.of(usedBorders(), t, fragmentainer(), breakToken()));
    }

    /** 断片化で切り出した断片の印を付けた制約（BX-185・BX-309）。他の付加の入力は引き継ぐ。 */
    public ConstraintSpace withBreakToken(BreakToken k) {
        return withExtras(Extras.of(usedBorders(), subgrid(), fragmentainer(), k));
    }

    /** 断片化の器を渡す制約（入れ子の段組。BX-309 ①）。他の付加の入力は引き継ぐ。 */
    public ConstraintSpace withFragmentainer(Fragmentainer f) {
        return withExtras(Extras.of(usedBorders(), subgrid(), f, breakToken()));
    }

    private ConstraintSpace withExtras(Extras e) {
        return java.util.Objects.equals(e, extras) ? this
                : new ConstraintSpace(availableWidth, fixedWidth, fixedHeight, percentHeightBase, availableBlockSize, flags, writingMode, edgeBasis, exclusions, e);
    }

    /** 親グリッドから受け取ったサブグリッドの共有の軸（無ければ null）。 */
    public SubgridTracks subgrid() { return extras == null ? null : extras.subgrid; }

    /** 外側の段組の列で分けて組むときの断片化の器（無ければ null。BX-309 ①）。 */
    public Fragmentainer fragmentainer() { return extras == null ? null : extras.fragmentainer; }

    /** 断片化で切り出した断片の印（全体の断片なら null）。 */
    public BreakToken breakToken() { return extras == null ? null : extras.breakToken; }

    /** 箱自身の余白・パディングの % の基準（{@link #edgeBasis}。無ければ {@link #availableWidth}）。 */
    public float edgeBase() { return Float.isNaN(edgeBasis) ? availableWidth : edgeBasis; }

    public boolean formattingRoot() { return (flags & FORMATTING_ROOT) != 0; }

    /** 枠線を重ねる表のセルの使う枠線の幅（セルの箱の断片の枠線になる。無ければ null）。 */
    public Edges usedBorders() { return extras == null ? null : extras.borders; }

    public boolean contentBlockSize() { return (flags & CONTENT_BLOCK_SIZE) != 0; }

    public boolean containerRtl() { return (flags & CONTAINER_RTL) != 0; }

    /** 表のセルの断片を中身の高さで返すか（{@link #CELL_CONTENT}）。 */
    public boolean cellContent() { return (flags & CELL_CONTENT) != 0; }

    /** 段組の容器と同じ整形コンテキストの中か（{@link #IN_COLUMNS}）。 */
    public boolean inColumns() { return (flags & IN_COLUMNS) != 0; }

    /** ブロックの寸法の 2 つの入力（{@link #percentHeightBase}・{@link #availableBlockSize}）が {@code pct}・{@code avail} か（NaN どうしは同じ）。 */
    public boolean blockBasesAre(float pct, float avail) {
        return Float.compare(percentHeightBase, pct) == 0
                && Float.compare(availableBlockSize, avail) == 0;
    }

    /** 親が整形の後で手を加えた断片の制約か（{@link #ADJUSTED}）。 */
    boolean adjusted() { return (flags & ADJUSTED) != 0; }

    /** 親が整形の後で手を加えた断片の印を付けた制約（{@link #ADJUSTED}。他の欄は同じ）。 */
    public ConstraintSpace asAdjusted() {
        return adjusted() ? this : new ConstraintSpace(availableWidth, fixedWidth, fixedHeight, percentHeightBase, availableBlockSize, flags | ADJUSTED, writingMode,
                edgeBasis, exclusions, extras);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ConstraintSpace s)) return false;
        return flags == s.flags && writingMode == s.writingMode
                && Float.compare(availableWidth, s.availableWidth) == 0
                && Float.compare(fixedWidth, s.fixedWidth) == 0
                && Float.compare(fixedHeight, s.fixedHeight) == 0
                && Float.compare(percentHeightBase, s.percentHeightBase) == 0
                && Float.compare(availableBlockSize, s.availableBlockSize) == 0
                && Float.compare(edgeBasis, s.edgeBasis) == 0
                && (exclusions == s.exclusions || exclusions.equals(s.exclusions))
                && java.util.Objects.equals(extras, s.extras);
    }

    @Override
    public int hashCode() {
        int h = Float.hashCode(availableWidth);
        h = h * 31 + Float.hashCode(fixedWidth);
        h = h * 31 + Float.hashCode(fixedHeight);
        h = h * 31 + Float.hashCode(percentHeightBase);
        h = h * 31 + Float.hashCode(availableBlockSize);
        h = h * 31 + Float.hashCode(edgeBasis);
        return (((h * 31 + flags) * 31 + writingMode) * 31 + exclusions.hashCode()) * 31 + java.util.Objects.hashCode(extras);
    }

    @Override
    public String toString() {
        return "Space[aw=" + availableWidth + " fw=" + fixedWidth + " fh=" + fixedHeight + " pct=" + percentHeightBase
                + (Float.isNaN(availableBlockSize) ? "" : " ab=" + availableBlockSize)
                + (formattingRoot() ? " root" : "") + (adjusted() ? " adjusted" : "") + (writingMode != 0 ? " wm=" + writingMode : "") + "]";
    }
}

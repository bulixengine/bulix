package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;

/**
 * 内在サイズの問い合わせの文脈（BX-320。旧は欄の無い {@code NONE} 1 つ）。値オブジェクトで、内在サイズの記憶は
 * {@code (BoxNode ==, MinMaxContext 値等価)} を鍵にする（{@link SizingContext#minMax}。計画書 §2.3 の L3）。
 *
 * <ul>
 *   <li>{@link #availableBlockSize}: 箱の包含ブロックの確定したブロック寸法（内容ボックス。確定していなければ NaN）。レイアウトが同じ箱に
 *       渡す % の高さの基準（{@link ConstraintSpace#percentHeightBase}）と同じ値で、直交フローの根の行の長さ（CSS Writing Modes 4 §7.3 の
 *       使える大きさ。NaN なら初期包含ブロック）と、子へ渡す文脈を決める。記憶の鍵に残すのは、この値を読む箱（直交フローの根と、ブロックの
 *       寸法に % を持つ箱）だけ（{@link #forBox}。箱自身の書字方向と宣言だけで決め、部分木の中身から親へ伝える印は読まない。BX-330 ③）。</li>
 *   <li>{@link #blockSize}: 親が決めた箱の確定したブロック寸法（border-box。1 行の flex の容器の確定した高さへの stretch・上下のオフセットで
 *       決まる位置指定の箱の高さなど。無ければ NaN）。{@code aspect-ratio} の箱の寄与を比で幅へ移し（CSS Sizing 4 §5.1。
 *       {@link BoxSizing#contribution}）、直交フローの根では行の長さになる（整形で親が決めた高さ {@link ConstraintSpace#fixedHeight} と同じ）。
 *       記憶の鍵に入るのは直交フローの根だけ。</li>
 * </ul>
 */
public final class MinMaxContext {
    /** 文脈の無い問い合わせ（使えるブロック寸法も確定したブロック寸法も無い）。 */
    public static final MinMaxContext NONE = new MinMaxContext(Float.NaN, Float.NaN, 0);

    /** 包含ブロックの確定したブロック寸法（内容ボックス。無ければ NaN）。 */
    public final float availableBlockSize;
    /** 親が決めた箱の確定したブロック寸法（border-box。無ければ NaN）。 */
    public final float blockSize;
    /**
     * 問い合わせた流れの書字方向（BX-307）。記憶の鍵に持つのは、箱が自分で持つ書字方向（{@code BoxNode} の文脈の符号）から決まらない箱だけ: 書字方向の根
     * （同じ根を親の軸で測った寄与と、根の中で自分の軸で測った内在サイズ〔{@code width: min-content} など〕を取り違えない）と、流れの外の箱（包含ブロックの
     * 書字方向で組む。BX-399E。以前は持たず、包含ブロックの書字方向だけが変わると、位置指定の置換要素に前の軸の幅が残った）。他の箱では 0。
     */
    final int writingMode;

    private MinMaxContext(float availableBlockSize, float blockSize, int writingMode) {
        this.availableBlockSize = availableBlockSize;
        this.blockSize = blockSize;
        this.writingMode = writingMode;
    }

    /** 包含ブロックの確定したブロック寸法 {@code availableBlockSize} の文脈（NaN なら {@link #NONE}）。 */
    public static MinMaxContext of(float availableBlockSize) {
        return of(availableBlockSize, Float.NaN);
    }

    /** 両方の欄を持つ文脈（どちらも NaN なら {@link #NONE}）。 */
    public static MinMaxContext of(float availableBlockSize, float blockSize) {
        if (Float.isNaN(availableBlockSize) && Float.isNaN(blockSize)) return NONE;
        return new MinMaxContext(availableBlockSize, blockSize, 0);
    }

    /**
     * 箱 {@code box} の内在サイズの記憶の鍵: 内容の内在サイズに効く欄だけを残す（BX-326 ②で読み手と同じ述語に絞った）。決めるのは箱自身の
     * 書字方向と宣言だけで、部分木の中身は読まない（BX-330 ③。以前は部分木に直交フローの根があるかの印 {@code BoxNode#hasOrthogonalFlow} を
     * 子から親へ伝えて鍵を粗くしていた。計画書 §2.3 の外の、使い回せるかを子から親へ伝える述語だった）。
     * <ul>
     *   <li>直交フローの根は全ての欄（使えるブロック寸法が行の長さ、確定したブロック寸法が行の長さの上書き）。</li>
     *   <li>ブロックの寸法に % を持つ箱は使えるブロック寸法だけ: % の基準で、置換要素は比で寄与が決まり、他の箱は自分の確定した高さとして
     *       子へ渡す（{@link #forChildren}。部分木の直交フローの根の行の長さになる）。部分木に読む箱が無ければ値は同じで、記憶が外れるだけ。</li>
     *   <li>流れの外の箱（根でないもの。置換要素）は書字方向（{@link #writingMode}）も。</li>
     *   <li>他の箱は文脈を捨てる（{@link #NONE}）。子へ渡す文脈は自分の固定の高さだけで決まり（{@link #forChildren}）、入ってきた文脈を読まない。</li>
     * </ul>
     */
    public MinMaxContext forBox(BoxNode box, int wm) {
        if (box.orthogonal != 0) return wm == writingMode ? this : new MinMaxContext(availableBlockSize, blockSize, wm);
        int flow = box.outOfFlowPositioned() ? wm : 0;
        if (flow == 0 && this == NONE) return NONE;
        float base = percentBlockSize(box, wm) ? availableBlockSize : Float.NaN;
        return flow == 0 ? of(base) : new MinMaxContext(base, Float.NaN, flow);
    }

    /** ブロックの寸法（{@code height}・{@code min/max-height}）に % を持つ箱か: % は使えるブロック寸法が基準（CSS Sizing 3 §5.2.1）。 */
    private static boolean percentBlockSize(BoxNode box, int wm) {
        var st = box.style;
        var x = st.box.exprs;
        return CssLength.hasPercent(LogicalBox.height(st, wm), x) || CssLength.hasPercent(LogicalBox.minHeight(st, wm), x)
                || CssLength.hasPercent(LogicalBox.maxHeight(st, wm), x);
    }

    /**
     * 箱 {@code node}（縁 {@code g}）の子へ渡す文脈: 自分の確定した高さ（% はこの文脈の使えるブロック寸法が基準）を
     * {@code min/max-height} で挟んだ内容の高さ。高さが auto なら NaN（レイアウトが子へ渡す % の高さの基準と同じ規則。{@code BlockFlow}）。
     * 子の鍵に残るかは子が決める（{@link #forBox}）。
     */
    public MinMaxContext forChildren(BoxNode node, BoxGeometry g, SizingContext s) {
        float h = g.specifiedHeight(node.style, availableBlockSize, s);
        if (Float.isNaN(h)) return NONE;
        return of(Math.max(0, g.clampHeight(node.style, h, availableBlockSize, s) - g.vdec()));
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        return o instanceof MinMaxContext c && Float.compare(availableBlockSize, c.availableBlockSize) == 0
                && Float.compare(blockSize, c.blockSize) == 0 && writingMode == c.writingMode;
    }

    @Override
    public int hashCode() {
        return (Float.hashCode(availableBlockSize) * 31 + Float.hashCode(blockSize)) * 31 + writingMode;
    }

    @Override
    public String toString() {
        return this == NONE ? "MinMaxContext[]" : "MinMaxContext[avail=" + availableBlockSize + " block=" + blockSize + "]";
    }
}

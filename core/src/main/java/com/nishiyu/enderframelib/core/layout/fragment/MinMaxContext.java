package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.CssLength;

/**
 * 内在サイズの問い合わせの文脈（M8-1。旧は欄の無い {@code NONE} 1 つ）。値オブジェクトで、内在サイズの記憶は
 * {@code (BoxNode ==, MinMaxContext 値等価)} を鍵にする（{@link LayoutCache#minMax}。計画書 §2.3 の L3）。
 *
 * <ul>
 *   <li>{@link #availableBlockSize}: 箱の包含ブロックの確定したブロック寸法（内容ボックス。確定していなければ NaN）。レイアウトが同じ箱に
 *       渡す % の高さの基準（{@link ConstraintSpace#percentHeightBase}）と同じ値で、直交フローの根の行の長さ（CSS Writing Modes 4 §7.3 の
 *       使える大きさ。NaN なら初期包含ブロック）と、子へ渡す文脈を決める。直交フローの根を含まない部分木には効かないので、記憶の鍵では
 *       捨てる（{@link #forBox}。鍵の粗粒化: 親の高さが変わっても横書きだけの部分木の内在サイズは当たる）。</li>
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
     * 問い合わせた流れの書字方向（M8-2）。書字方向の根だけが記憶の鍵に持つ（同じ根を親の軸で測った寄与と、根の中で自分の軸で測った
     * 内在サイズ〔{@code width: min-content} など〕を取り違えない）。他の箱では 0。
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
     * 箱 {@code box} の内在サイズの記憶の鍵: 内容の内在サイズに効く欄だけを残す（M8-5 ②で読み手と同じ述語に絞った）。使えるブロック寸法を
     * 読むのは、直交フローの根（行の長さ）と、ブロックの寸法に % を持つ箱のうち部分木に直交フローの根があるもの（自分の確定した高さを
     * 子の文脈にする {@link #forChildren}）・置換要素（比で寄与が決まる）だけ。確定したブロック寸法は直交フローの根の行の長さだけに効き、
     * 他の箱では寄与だけに効くので捨てる。
     */
    MinMaxContext forBox(BoxNode box, int wm) {
        if (box.orthogonal != 0) return wm == writingMode ? this : new MinMaxContext(availableBlockSize, blockSize, wm);
        if (this == NONE) return NONE;
        return (box.hasOrthogonalFlow() || ReplacedFlow.is(box)) && percentBlockSize(box, wm) ? of(availableBlockSize) : NONE;
    }

    /**
     * ブロックの寸法（{@code height}・{@code min/max-height}）に % を持つ箱か: % は使えるブロック寸法が基準。置換要素は確定した包含ブロックの
     * 中では寄与が比で決まる（CSS Sizing 3 §5.2.1。縦書きの根の中の {@code width: 100%} の画像の行の長さ。M8-2b）。文脈が届くのは直交
     * フローの根を含む部分木の中だけ（{@link #forChildren}）。
     */
    private static boolean percentBlockSize(BoxNode box, int wm) {
        var st = box.style;
        var x = st.box.exprs;
        return CssLength.hasPercent(LogicalBox.height(st, wm), x) || CssLength.hasPercent(LogicalBox.minHeight(st, wm), x)
                || CssLength.hasPercent(LogicalBox.maxHeight(st, wm), x);
    }

    /**
     * 箱 {@code node}（縁 {@code g}）の子へ渡す文脈: 自分の確定した高さ（% はこの文脈の使えるブロック寸法が基準）を
     * {@code min/max-height} で挟んだ内容の高さ。高さが auto なら NaN（レイアウトが子へ渡す % の高さの基準と同じ規則。{@code BlockFlow}）。
     */
    MinMaxContext forChildren(BoxNode node, BoxGeometry g, LayoutSession s) {
        if (!node.hasOrthogonalFlow()) return NONE;
        float h = g.specifiedHeight(node.style, availableBlockSize, s);
        if (Float.isNaN(h)) return NONE;
        return of(Math.max(0, g.clampHeight(node.style, h, availableBlockSize, s) - g.vdec()));
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        return o instanceof MinMaxContext c && Float.floatToIntBits(availableBlockSize) == Float.floatToIntBits(c.availableBlockSize)
                && Float.floatToIntBits(blockSize) == Float.floatToIntBits(c.blockSize) && writingMode == c.writingMode;
    }

    @Override
    public int hashCode() {
        return (Float.floatToIntBits(availableBlockSize) * 31 + Float.floatToIntBits(blockSize)) * 31 + writingMode;
    }

    @Override
    public String toString() {
        return this == NONE ? "MinMaxContext[]" : "MinMaxContext[avail=" + availableBlockSize + " block=" + blockSize + "]";
    }
}

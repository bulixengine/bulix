package io.github.bulixengine.core.l4_paint.scene_building.scene_layer;

import io.github.bulixengine.core.l3_layout.table_layout.ScrollableOverflow;
import io.github.bulixengine.core.l2_document.css.keyword_types.Visibility;
import io.github.bulixengine.core.l2_document.css.css_syntax.CustomProperties;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.Display;
import io.github.bulixengine.core.l2_document.box_tree.box_node.DomValues;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.constraint_space.BreakToken;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.table_layout.TableBorders;
import io.github.bulixengine.core.l3_layout.constraint_space.UsedEdges;
import io.github.bulixengine.core.l3_layout.flow_placement.WritingModeConverter;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.OofRoute;

/**
 * 層 {@link SceneLayer} の控え（BX-399C）: 層を作った箱と断片への参照、要素への戻り道、到達範囲、使い回しで照らす値。読むのは、シーンの組み立て・
 * 当たり判定・入力・問い合わせで、描画は読まない（描画が要る値は、層か {@link LayerGroup} が解いた形で持つ。
 * {@code LayoutPaintGuardTest#paintingDoesNotReadLayerSources}）。
 *
 * <p>箱と断片から引ける値（節・要素の定義・スタイル・表示型・鍵）は写さず、ここの口が引く。箱を持たない層は無い。生成した箱（疑似要素・マーカー・
 * その中の文字・表の匿名の箱）の層だけが、綴ると文字列を作る鍵を持つ。</p>
 */
public final class LayerSource implements ScrollableOverflow.Reach {
    /** 層を作ったときの最新の箱。 */
    public final BoxNode box;
    /** 層の断片（行に出たインラインの箱と文字は、行の片から作るので null）。 */
    public final LayoutFragment frag;
    /** 使った縁（物理の辺）。断片か行の箱の分が持つ値を写すだけで、縁の無い層は {@link UsedEdges#NONE}（BX-399A 手順 3）。 */
    public final UsedEdges edges;
    /** スクロールできる範囲（物理の軸）。 */
    public final float scrollWidth, scrollHeight;
    /**
     * 子孫のはみ出しの右端と下端（{@link ScrollableOverflow.Reach#right}・{@code bottom}。断片の軸。断片の無い層は NaN）。層を使い回すとき、親が到達範囲を求め直しても使い回した子の中へ下りない（段組の列のように親の断片だけが毎フレーム新しくなる流れ）。
     */
    private final float overflowR, overflowB;
    /**
     * 通す列（BX-313 ①。{@link OofRoute}）: 包含ブロックとの間の重ねの文脈の層の子に置く流れの外の層へ、この層が受け渡した項（道の層と、置いた主の層
     * だけが持つ。無ければ null）。層の記憶の鍵の一部（§2.3）。
     */
    public final OofRoute[] routes;
    /** 生成した箱の層の鍵（{@link SceneNodes#keyOf}。文字列を作るので 1 度だけ綴る。節のある層は null）。 */
    private final String generatedKey;

    private LayerSource(BoxNode box, LayoutFragment frag, UsedEdges edges, float scrollWidth, float scrollHeight, float overflowR, float overflowB,
                        OofRoute[] routes, String generatedKey) {
        this.box = box;
        this.frag = frag;
        this.edges = edges;
        this.scrollWidth = scrollWidth;
        this.scrollHeight = scrollHeight;
        this.overflowR = overflowR;
        this.overflowB = overflowB;
        this.routes = routes;
        this.generatedKey = generatedKey;
    }

    /** 断片 {@code f} の層の控え。{@code reach} は断片の到達範囲（{@code ScrollableOverflow#of}。断片の軸）。 */
    public static LayerSource ofFragment(BoxNode box, LayoutFragment f, UsedEdges edges, ScrollableOverflow.Reach reach, OofRoute[] routes) {
        int wm = f.space.writingMode;
        float w = reach.scrollW(), h = reach.scrollH();
        return new LayerSource(box, f, edges, WritingModeConverter.width(wm, w, h), WritingModeConverter.height(wm, w, h),
                reach.right(), reach.bottom(), routes, generated(box));
    }

    /** 行に出たインラインの箱・文字の層の控え。 */
    public static LayerSource ofInline(BoxNode box, UsedEdges edges) {
        return new LayerSource(box, null, edges, 0f, 0f, Float.NaN, Float.NaN, null, generated(box));
    }

    private static String generated(BoxNode box) {
        return box.generated() ? SceneNodes.keyOf(box) : null;
    }

    /** 縁だけを替えた控え。 */
    LayerSource withEdges(UsedEdges e) {
        return e == edges ? this : new LayerSource(box, frag, e, scrollWidth, scrollHeight, overflowR, overflowB, routes, generatedKey);
    }

    // ---- 断片の到達範囲（断片の軸。{@link #ofFragment} に渡した値） ----

    @Override public float scrollW() { return WritingModeConverter.width(frag.space.writingMode, scrollWidth, scrollHeight); }
    @Override public float scrollH() { return WritingModeConverter.height(frag.space.writingMode, scrollWidth, scrollHeight); }
    @Override public float right() { return overflowR; }
    @Override public float bottom() { return overflowB; }

    /**
     * 層の DOM の節。生成した箱の層は null（持ち主の要素は {@link #element()}、鍵は {@link #key()}。BX-330 ②: 以前はシーンが持ち主の下に仮の節を
     * 作って繋いだ）。当たり判定は中身を読まない不透明な参照で（BX-323D・決定 DN。番号・鍵は箱が写した値）、要素として使うのは入力を受け取る論理の側だけ。
     * 番号でなく参照を渡すので、番号を再利用した新しい要素と取り違えない。
     */
    public HtmlNode node() { return box.generated() ? null : box.node; }

    /** 層が描く DOM の要素（節。生成した箱の層は持ち主の要素。当たり判定の対象・不活性の判定に使う）。 */
    public HtmlNode element() { return box.node; }

    /**
     * 文書内の DOM 要素の数値 ID（生成した箱は 0）。箱を作るときに写した番号（{@code BoxNode#number}。BX-323D・決定 DN）で、フレームを
     * 確定した後に節を外しても番号を振り直しても変わらない。
     */
    public int nodeId() { return box.generated() ? 0 : box.number; }

    /**
     * 層の要素の定義（箱が作るときに引いた {@code BoxNode#def}。BX-323C・決定 DM）。描画・当たり判定は要素の名前を読まず、これの欄を読む。
     * 生成した箱は文字なら {@code StandardElements#TEXT}、ほかは {@code StandardElements#GENERIC}。
     */
    public ElementDefinition def() { return box.def; }

    /** {@link #element} の要素の番号（生成した箱の層は持ち主の要素の番号。番号の無い節は 0）。 */
    public int elementNumber() { return box.number; }

    /** 算出スタイル。 */
    public Style style() { return box.style; }

    /** 表示型（{@link SceneNodes#displayOf}）。 */
    public Display display() { return SceneNodes.displayOf(box); }

    public DomValues values() { return box.values; }

    /**
     * 層の鍵（箱を作るときに写した節の鍵 {@code BoxNode#key()}。BX-323D: 以前は描くたびに生きた節の {@code key()} を読み、フレームを確定した後の
     * {@code id} の変更が古いフレームに現れた。生成した箱は持ち主の鍵と種類から決めた ID。どちらも無ければ空）。
     */
    public String key() { return generatedKey != null ? generatedKey : box.key(); }

    /** 作者の {@code id}（箱を作るときに写した値。生成した箱・id の無い要素は空。拡張の描き手へ渡す。BX-365F）。 */
    public String authorId() { return box.generated() ? "" : box.authorId(); }

    /** 層の節が DOM に無い使い捨ての節（画像のマーカーの {@code img}）か（{@code BoxNode#virtualNode}。BX-323D）。 */
    public boolean virtualNode() { return !box.generated() && box.virtualNode(); }

    /**
     * 描画項目の整数鍵に使う節の番号（{@code BoxNode#paintHandle}。BX-323D。文書に繋がっていなかった節・生成した箱の層は 0 で、鍵は {@link #key()} の
     * 文字列から導く）。
     */
    public int paintHandle() { return box.generated() ? 0 : box.paintHandle(); }

    /** 段組の列の間の線（矩形 {x, y, w, h} を border-box 基準で 4 つずつ。無ければ null。BX-185）。 */
    public float[] columnRules() { return frag != null ? frag.columnRules() : null; }

    /**
     * 段組の列で切り出した断片の、物理の辺 {上, 右, 下, 左} ごとの「残す」印（1 は残す、0 は切り口。{@code box-decoration-break: slice}）。
     * 前の断片から続く（{@code resumed}）なら論理の上の辺、次の断片へ続く（{@code continues}）なら論理の下の辺が切り口で、描画の出口が書字方向に
     * 従って物理の辺へ写す（BX-330 ⑤: 以前は断片が写した）。切り出した断片でなければ null。切り口の角丸を落とすのに読む（縁は断片が落としてある。{@link UsedEdges}）。
     */
    float[] sliceKeep() {
        BreakToken k = frag == null || frag.space == null ? null : frag.space.breakToken();
        if (k == null || !k.isSlice()) return null;
        return WritingModeConverter.physicalEdges(frag.space.writingMode, k.resumed() ? 0 : 1, 1, k.continues() ? 0 : 1, 1);
    }

    /**
     * フォームの部品（input・select）の文字のベースライン（border-box の上端から）。レイアウトが断片に記録した最初のベースライン
     * （{@code Baselines#controlText}）で、描画と編集の重ね描きが書体の指標から縦の位置を決め直さずに読む（BX-330 ⑤）。縦書きの流れの断片は
     * 論理のブロックの軸の値なので持たない（NaN）。
     */
    public float textBaseline() {
        return frag == null || frag.space == null || WritingModes.isVertical(frag.space.writingMode) ? Float.NaN : frag.firstBaseline;
    }

    /** 段組の列で切り出した断片の層か（同じ節の層が列ごとにある。BX-185）。 */
    public boolean columnSlice() { return frag != null && frag.space != null && frag.columnSlice(); }

    /** 枠線を重ねる表か、そのセルか（枠線は表の層の {@link LayerGroup#tableBorders} が描く）。 */
    boolean collapsesBorders() { return TableBorders.collapses(box) || frag != null && frag.space.usedBorders() != null; }

    /**
     * {@code empty-cells: hide} により背景・枠線・当たり判定を隠す、分離した枠線の表の空のセルか（CSS 2.2 §17.6.1.1。空かは整形の断片が
     * 決める: {@link LayoutFragment#hasNoContent}）。行・行グループの背景もこのセルの中には描かない（{@code TablePartBackground}）。
     */
    public boolean isEmptyCellHidden() {
        return frag != null && box.style.inheritedPaint.emptyCells == PropertyKeywords.EmptyCells.HIDE
                && display().inner() == Display.Inner.TABLE_CELL && !collapsesBorders() && frag.hasNoContent();
    }

    // ---- 入力（当たり判定・カーソル・窓の役）への答え。スタイルの値の意味はここだけで解く（BX-399C） ----

    /** ポインタの的になりうるか（{@code pointer-events: none} でも {@code visibility} で隠れてもいない）。 */
    public boolean takesPointer() {
        return box.style.inheritedPaint.pointerEvents != CssKeywords.PointerEvents.NONE && box.style.inherited.visibility == Visibility.VISIBLE;
    }

    /** {@code pointer-events: none} か（スクロールバーは {@code visibility} に依らずこれだけで決まる）。 */
    public boolean ignoresPointer() { return box.style.inheritedPaint.pointerEvents == CssKeywords.PointerEvents.NONE; }

    /** スタイルが箱を当てる的にするか: 塗る背景色か、{@code on} で始まるカスタムプロパティを持つ。 */
    public boolean styleMakesTarget() {
        if ((box.style.backgroundColor() & 0xFF000000) != 0) return true;
        CustomProperties custom = box.style.custom;
        if (custom != null) {
            for (String k : custom.asMap().keySet()) {
                if (k != null && k.regionMatches(true, 0, "on", 0, 2)) return true;
            }
        }
        return false;
    }

    /** 書かれた {@code cursor}。 */
    public String cursor() { return box.style.inheritedPaint.cursor; }

    /** 文字を選べるか（{@code user-select: none} でない）。 */
    public boolean selectable() { return box.style.visual.userSelect != PropertyKeywords.UserSelect.NONE; }

    /** 窓の役（{@code app-region}）を持つか（{@code none} でないか）。 */
    public boolean hasWindowRole() {
        return box.style.visual.appRegion != null && box.style.visual.appRegion != CssKeywords.AppRegion.NONE;
    }

    /** 窓を動かす箱（{@code app-region: drag}）か。 */
    public boolean dragsWindow() { return box.style.visual.appRegion == CssKeywords.AppRegion.DRAG; }
}

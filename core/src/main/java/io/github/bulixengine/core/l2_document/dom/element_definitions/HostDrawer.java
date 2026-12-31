package io.github.bulixengine.core.l2_document.dom.element_definitions;

/**
 * ホストの場面の要素 1 つの中身を描画の側で用意する描き手（BX-363C。拡張の {@code ElementSpec#renderer} を写したもの）。要素が 1 つ持ち
 * （{@code HtmlElement#hostDrawer}）、描いた画素と版は描き手の中にある（BX-382）。
 *
 * <p>ここは目印と知らせの口だけで、描く口（画素・テクスチャを返す {@code core.l4_paint.paint_item.item_content.SceneDrawer}）は描画の層が持つ: DOM の層は
 * ラスタの型を読まず、描画器は要素の定義の型を読まない。実装は両方を実装し、項目の組み立て（{@code ControlPainter}）が描画の口へ渡す。</p>
 */
public interface HostDrawer {

    /** 要素の中身が外の事情で変わった（{@code view.invalidate().paint}）。次に描くときに新しい版で描く。論理の側から届く。 */
    void changed();
}

package io.github.bulixengine.core.dom.element;

/**
 * ホストの場面の要素の中身を描画の側で用意する描き手の目印（M6f-5C。拡張の {@code ElementSpec#renderer} を写したもの）。要素の定義は
 * 描き手を持つことだけを知り、描く口（画素・テクスチャを返す {@code core.paint.model.SceneDrawer}）は描画の層が持つ: DOM の層は
 * ラスタの型を読まず、描画器は要素の定義の型を読まない。実装は両方を実装し、項目の組み立て（{@code ControlPainter}）が描画の口へ渡す。
 */
public interface HostDrawer {
}

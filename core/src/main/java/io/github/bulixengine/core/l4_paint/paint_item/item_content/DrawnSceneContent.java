package io.github.bulixengine.core.l4_paint.paint_item.item_content;

import java.util.Map;
import java.util.Objects;

/**
 * 拡張の描き手（{@code ElementSpec#renderer}。内部の {@link SceneDrawer}）が中身を用意する場面の要素（BX-363C）。描画器は項目を描くたびに
 * {@link #drawer} を呼び、返した画素かテクスチャを内容の矩形へ貼る。
 *
 * @param element    要素の番号（文書の中で変わらない）
 * @param id         作者の {@code id}（無ければ空）
 * @param attributes 箱を作るときに写した属性（変更不可）
 * @param drawer     描き手（要素ごとに 1 つ。描いた画素は描き手の中にある。BX-382）
 */
public record DrawnSceneContent(long element, String id, Map<String, String> attributes, SceneDrawer drawer) implements ItemContent {
    public DrawnSceneContent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(attributes, "attributes");
        Objects.requireNonNull(drawer, "drawer");
    }
}

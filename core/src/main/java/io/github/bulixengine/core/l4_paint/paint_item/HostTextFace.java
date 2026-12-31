package io.github.bulixengine.core.l4_paint.paint_item;

import io.github.bulixengine.core.l4_paint.paint_item.item_content.SceneDrawer;

/**
 * 字形をホストが描く書体（拡張の {@code HostFont}。BX-365F）の、描画の側の口。書体の解決がこの書体を返した文書の文字の項目は、描画器が
 * 輪郭の書体で描かずにここへ聞き、返った中身を項目の矩形へ貼る（{@link SceneDrawer} と同じ貼り方）。以前は MOD がフレームごとに
 * 項目の値を集めて描き置いていた（{@code HostTextures}・{@code HostContent}）。
 */
public interface HostTextFace {

    /**
     * 文字の項目 {@code item} の中身（何も描かなければ null）。描画の側で呼ぶ。
     *
     * @param pixelWidth  求める画素の幅（項目の幅にデバイスの拡大を掛けたもの。1 以上）
     * @param pixelHeight 求める画素の高さ
     */
    SceneDrawer.Drawn drawText(PaintItem item, int pixelWidth, int pixelHeight);
}

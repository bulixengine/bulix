package io.github.bulixengine.core.l4_paint.paint_item.item_content;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import java.util.Map;

/**
 * ホストの場面の要素の中身を描画の側で用意する口（BX-363C。拡張の {@code ElementSpec#renderer} を写したもの）。描画器は場面の項目を描くたびに
 * 呼び、返した画素か外のテクスチャを内容の矩形へ貼る（角の丸み・切り抜き・変形・不透明度・重なりの順はエンジンが合わせる）。
 * 描き手は要素ごとに 1 つ（BX-382）。DOM は読まない: 要素の値は箱を作るときに写した属性だけ。
 */
@FunctionalInterface
public interface SceneDrawer {

    /**
     * @param element     要素の番号（文書の中で変わらない）
     * @param id          作者の {@code id}（無ければ空）
     * @param attributes  箱を作るときに写した属性（変更不可）
     * @param cssWidth    内容の矩形の幅（CSS px）
     * @param cssHeight   内容の矩形の高さ（CSS px）
     * @param pixelWidth  求める画素の幅（デバイス画素。1 以上）
     * @param pixelHeight 求める画素の高さ
     * @return 貼る中身（何も描かなければ null）
     */
    Drawn draw(long element, String id, Map<String, String> attributes, float cssWidth, float cssHeight, int pixelWidth, int pixelHeight);

    /** 貼る中身。 */
    sealed interface Drawn permits Pixels, Texture {}

    /** 画素（前乗算の ARGB。CPU と GPU のどちらの描画器でも貼る。同じ画素は同じ参照で返すと描画器が使い回す）。 */
    record Pixels(Pixmap pixmap) implements Drawn {}

    /**
     * ホストが持つ GPU のテクスチャ（GPU の描画器だけが貼る。CPU の描画器では何も描かない）。{@code fence} はホストの文脈が置いた同期で、
     * 貼る前に GPU の側で待つ（無ければ 0）。{@code flipY} は行が下から上へ並ぶ（GL の描画先へ描いたもの）。
     */
    record Texture(long handle, int width, int height, long fence, boolean flipY) implements Drawn {}
}

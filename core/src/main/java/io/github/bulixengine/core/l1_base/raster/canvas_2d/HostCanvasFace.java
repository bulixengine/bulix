package io.github.bulixengine.core.l1_base.raster.canvas_2d;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import org.jetbrains.annotations.Nullable;

/**
 * 字形をホストが描く書体（拡張の {@code HostFont}）の、{@code canvas} の口（BX-397）。{@code canvas} は論理の側がその場で画素へ描くので、描画の側だけの口
 * （{@code HostTextFace}。GPU のテクスチャも返す）では描けない。以前は輪郭を持たない書体の {@code fillText} が何も描かず、何も知らせなかった。
 */
public interface HostCanvasFace {

    /**
     * 文字 {@code text} の画素（1 行分の箱 {@code width × height} いっぱい。書体が描けなければ null で、書体の側が 1 度だけ知らせる）。
     *
     * @param baseline    箱の上からベースラインまで
     * @param color       文字の色（ストレートな ARGB）
     * @param pixelWidth  求める画素の幅
     * @param pixelHeight 求める画素の高さ
     */
    @Nullable
    Pixmap canvasText(String text, FontStyle style, float baseline, float width, float height, int color, int pixelWidth, int pixelHeight);
}

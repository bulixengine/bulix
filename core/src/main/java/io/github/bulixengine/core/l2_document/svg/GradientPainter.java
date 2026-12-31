package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.css.CssGradient;
import io.github.bulixengine.core.l2_document.css.Gradient;
import io.github.bulixengine.core.l1_base.raster.Pixmap;

/**
 * SVG の描き手が自分で塗れない CSS の勾配の画像（{@code mask-image} の {@code linear-gradient()} などの層）を 1 枚のタイルの画素に塗る口
 * （BX-323B ②）。勾配の値の解き方と塗り方は HTML の箱の背景・マスクと同じ 1 か所（{@code paint.model.Gradients#tile}）にあり、描き手を呼ぶ
 * {@code paint} が書体（{@link io.github.bulixengine.core.l1_base.text.model.FontResolver}）と同じく渡す（下の層は上の層を名指さない）。null なら勾配の層は
 * 塗れない（数えない）。
 */
@FunctionalInterface
public interface GradientPainter {

    /**
     * 勾配 {@code g} を、{@code tileW × tileH}（CSS px）のタイルとして {@code pxW × pxH} の画素に塗る（事前乗算）。
     * {@code currentColor} は素の {@code currentcolor} の停止点の色。塗るものが無ければ null。
     */
    Pixmap tile(Gradient g, float tileW, float tileH, int pxW, int pxH, int currentColor);
}

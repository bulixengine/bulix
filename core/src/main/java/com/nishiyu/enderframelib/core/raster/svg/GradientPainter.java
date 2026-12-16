package com.nishiyu.enderframelib.core.raster.svg;

import com.nishiyu.enderframelib.core.css.ImageLayers;
import com.nishiyu.enderframelib.core.raster.Pixmap;

/**
 * SVG の描き手が自分で塗れない CSS の勾配の画像（{@code mask-image} の {@code linear-gradient()} などの層）を 1 枚のタイルの画素に塗る口
 * （M9-3B ②）。勾配の値の解き方と塗り方は HTML の箱の背景・マスクと同じ 1 か所（{@code paint.model.Gradients#tile}）にあり、描き手を呼ぶ
 * {@code paint} が書体（{@link com.nishiyu.enderframelib.core.text.model.FontResolver}）と同じく渡す（下の層は上の層を名指さない）。null なら勾配の層は
 * 塗れない（数えない）。
 */
@FunctionalInterface
public interface GradientPainter {

    /**
     * 層 {@code layers} の {@code index} 番目の勾配を、{@code tileW × tileH}（CSS px）のタイルとして {@code pxW × pxH} の画素に塗る（事前乗算）。
     * {@code currentColor} は素の {@code currentcolor} の停止点の色、{@code vw}・{@code vh}・{@code fontPx}・{@code rootFontPx} は長さの単位の基準。
     * 勾配でない・塗るものが無ければ null。
     */
    Pixmap tile(ImageLayers layers, int index, float tileW, float tileH, int pxW, int pxH, int currentColor, float vw, float vh, float fontPx,
                float rootFontPx);
}

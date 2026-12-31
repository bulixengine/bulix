package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;
import io.github.bulixengine.core.l4_paint.image_resources.ImageFiles;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;

import io.github.bulixengine.core.l3_layout.scroll_and_viewport.IntrinsicSizeResolver;

/**
 * 標準の {@code ImageProvider} と同じ出所から、画像の頭だけを読んで画素数を答える {@link IntrinsicSizeResolver}（何も覚えない）。ホスト（Minecraft クライアント等）が
 * 自分の解決を入れていない単体の描画で、{@code border-image} のように画素数が要る描画が画像の大きさを知るための既定
 * （文脈の既定の値 {@code HostServices.DEFAULTS} が持つ。ビューを作るときに文脈へ書き込まない。BX-263 ①）。
 */
public final class ImageSizes {
    private ImageSizes() {}

    public static final IntrinsicSizeResolver STANDARD = src -> {
        int[] size = src == null || src.isBlank() ? null : ImageFiles.DEFAULT.size(src);
        return size == null ? null : new int[]{size[0], size[1]};
    };
}

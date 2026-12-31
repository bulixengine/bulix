package io.github.bulixengine.core.l5_host.engine_context;

import io.github.bulixengine.core.l1_base.BaseServices;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l2_document.DocumentServices;
import io.github.bulixengine.core.l3_layout.LayoutWorkers;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.IntrinsicSizeResolver;
import io.github.bulixengine.core.l4_paint.box_painting.image_placement.PaintServices;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.ImageSizes;

import java.util.function.UnaryOperator;

/**
 * ホストがエンジンへ差し込む口（BX-129 ②）: 層ごとの値を 1 つにまとめた不変の値で、{@link EngineContext#updateHost} が丸ごと差し替える（読む側は
 * 1 回読んだ値を使い続けてよく、途中で一部だけ変わった状態を見ない）。1 つだけ替えるときは
 * {@code h.base(b -> b.withFontReader(r))}・{@code h.document(d -> d.withI18nResolver(f))} と書く。
 *
 * @param base              基盤の層が受け取るもの（書体・画像の復号・クラスパスの資源）
 * @param document          文書の層が受け取るもの（翻訳・資源の本文・解析の上限・独自要素の語彙）
 * @param pixelSizeFallback {@code border-image} 用の画素数の既定。null なら無し
 * @param workers           エンジンが持つ作業スレッドの池（BX-360）。null ならプロセスの既定の池
 */
public record HostServices(BaseServices base, DocumentServices document, IntrinsicSizeResolver pixelSizeFallback, LayoutWorkers workers)
        implements PaintServices.Source {
    /** 何も差し込んでいない既定。画像の画素数の解決は標準の画像の読み方（{@link ImageSizes#STANDARD}）を値として持つ（BX-263 ①）。 */
    public static final HostServices DEFAULTS = new HostServices(BaseServices.DEFAULTS, DocumentServices.DEFAULTS, ImageSizes.STANDARD, null);

    /** 基盤の層が受け取るものを {@code change} の結果へ替える。 */
    public HostServices base(UnaryOperator<BaseServices> change) {
        return new HostServices(change.apply(base), document, pixelSizeFallback, workers);
    }

    /** 文書の層が受け取るものを {@code change} の結果へ替える。 */
    public HostServices document(UnaryOperator<DocumentServices> change) {
        return new HostServices(base, change.apply(document), pixelSizeFallback, workers);
    }

    public HostServices withPixelSizeFallback(IntrinsicSizeResolver v) {
        return new HostServices(base, document, v, workers);
    }

    /** エンジンの作業スレッドの池を差し込む（BX-360。ビューの文脈はエンジンの池を持つ）。 */
    public HostServices withWorkers(LayoutWorkers v) {
        return new HostServices(base, document, pixelSizeFallback, v);
    }

    /** SVG 内の文字の書体の解決（描画の層が引く）。 */
    @Override
    public FontResolver fontResolver() {
        return base.fontResolver();
    }
}

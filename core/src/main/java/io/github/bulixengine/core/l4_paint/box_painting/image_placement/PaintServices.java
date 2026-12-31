package io.github.bulixengine.core.l4_paint.box_painting.image_placement;

import io.github.bulixengine.core.l3_layout.scroll_and_viewport.IntrinsicSizeResolver;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import java.util.function.Supplier;

/**
 * ディスプレイリスト生成が外の世界（フォント）に頼る点の読み口。
 * 値は面ごとの文脈（{@code EngineContext.current().host()}。{@code HostServices} がこの {@link Source} を実装する）が持ち、
 * ここには状態を持たない（BX-107。以前は static の差し込み口 4 個）。既定は純 Java で完結する実装（システムフォント）。
 * 差し替えは {@code EngineContext#updateHost} の {@code withFontResolver} / {@code withPixelSizeFallback}。画像としての SVG と画像の固有サイズは
 * ビューの画像の読み方だけが答える（BX-366 で文脈の {@code svgSource}・{@code intrinsicSizeResolver} を消した。ホストの画像は公開の
 * {@code View.Builder#images}・拡張のスキーム）。
 */
public final class PaintServices {

    /** 文脈が差し込む値（各値は null なら既定）。L4 が L5 の型を知らずに済むよう、読み口だけをここで宣言する。 */
    public interface Source {
        FontResolver fontResolver();

        IntrinsicSizeResolver pixelSizeFallback();
    }

    private static final Source NONE = new Source() {
        @Override public FontResolver fontResolver() { return null; }
        @Override public IntrinsicSizeResolver pixelSizeFallback() { return null; }
    };

    private static volatile Supplier<Source> source = () -> NONE;

    private PaintServices() {}

    /** 「このスレッドの文脈の値」を引く口を結ぶ（{@code EngineContext} が 1 回だけ呼ぶ。層の逆転）。 */
    public static void bindSource(Supplier<Source> contextSource) {
        source = contextSource == null ? () -> NONE : contextSource;
    }

    /**
     * 画像の画素数 {@code [w, h]}（{@code border-image} の切り出しに要る）: 文脈の {@code pixelSizeFallback}。無い・分からなければ null。
     * 背景画像の寸法決めには使わない。
     */
    public static int[] imagePixelSize(String url) {
        IntrinsicSizeResolver f = source.get().pixelSizeFallback();
        return f == null || url == null ? null : f.getSize(url);
    }

    /** SVG 内の文字を描くときの書体解決。未設定ならシステムフォント。 */
    public static FontResolver fontResolver() {
        FontResolver r = source.get().fontResolver();
        return r != null ? r : SystemFonts.system();
    }
}

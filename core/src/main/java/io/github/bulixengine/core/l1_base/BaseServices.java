package io.github.bulixengine.core.l1_base;

import io.github.bulixengine.core.l1_base.raster.image_decoding.ImageDecoder;
import io.github.bulixengine.core.l1_base.resource_access.ClasspathResources;
import io.github.bulixengine.core.l1_base.text.font.FontFaceRules;
import io.github.bulixengine.core.l1_base.text.font.WebFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 基盤の層（L1）がホストから受け取るもの: 書体・画像の復号・クラスパスの資源。不変の値で、ホストの層の {@code HostServices} が持つ。この層の
 * 入口で、受け取った値を使う側の型へ配る（{@link #bind}）。
 *
 * <p><b>読む順</b>: 書体は {@link FontFaceRules}（{@code @font-face}）→ {@code text.font.SystemFonts} → {@code text.font.font_file.SfntFont}、
 * 画像は {@link ImageDecoder} → {@code raster.Pixmap}、図形は {@code raster.vector_path.Path2D} → {@code Rasterizer}、動画は
 * {@code media.VideoPlayer} → {@code media.container_demux.Demuxers}、3D は {@code scene3d.ViewportState}。</p>
 *
 * @param fontResolver      SVG 内の文字の書体の解決。null ならシステムフォント
 * @param glyphFontResolver {@code ch} / {@code ex} の測定に使う書体の解決。null ならビューの書体の解決
 * @param fontReader        {@code @font-face} の出所の読み手。null なら読まない
 * @param webFonts          {@code @font-face} の登録簿（ビューが持つ。BX-337）。null ならプロセスで共有する登録簿
 * @param fontFaceRules     CSS の解析が見つけた {@code @font-face} の規則の受け手（BX-337）。null なら登録しない
 * @param imageDecoder      圧縮画像（PNG / JPEG / GIF など）の復号器。null なら標準（JDK の ImageIO 版）
 * @param classpath         クラスパスの資源（{@code ns:path}・{@code classpath:}・先頭 {@code /}）を探す範囲（BX-367F）。null ならエンジン自身の資源だけ
 */
public record BaseServices(FontResolver fontResolver, FontResolver glyphFontResolver, FontFaceRules.FontReader fontReader, WebFonts webFonts,
                           Consumer<String> fontFaceRules, ImageDecoder imageDecoder, ClasspathResources classpath) implements FontFaceRules.Source {
    /** 何も差し込んでいない既定。 */
    public static final BaseServices DEFAULTS = new BaseServices(null, null, null, null, null, null, null);

    public BaseServices {
        if (classpath == null) classpath = ClasspathResources.ENGINE_ONLY;
    }

    /** 「このスレッドの文脈の値」{@code current} を、この層で使う側へ配る（文脈の型が 1 回だけ呼ぶ。低い層は文脈の型を知らない）。 */
    public static void bind(Supplier<BaseServices> current) {
        FontFaceRules.bindSource(current);
        ImageDecoder.bindSource(() -> current.get().imageDecoder);
    }

    public BaseServices withFontResolver(FontResolver v) {
        return new BaseServices(v, glyphFontResolver, fontReader, webFonts, fontFaceRules, imageDecoder, classpath);
    }

    public BaseServices withGlyphFontResolver(FontResolver v) {
        return new BaseServices(fontResolver, v, fontReader, webFonts, fontFaceRules, imageDecoder, classpath);
    }

    public BaseServices withFontReader(FontFaceRules.FontReader v) {
        return new BaseServices(fontResolver, glyphFontResolver, v, webFonts, fontFaceRules, imageDecoder, classpath);
    }

    public BaseServices withWebFonts(WebFonts v) {
        return new BaseServices(fontResolver, glyphFontResolver, fontReader, v, fontFaceRules, imageDecoder, classpath);
    }

    public BaseServices withFontFaceRules(Consumer<String> v) {
        return new BaseServices(fontResolver, glyphFontResolver, fontReader, webFonts, v, imageDecoder, classpath);
    }

    public BaseServices withImageDecoder(ImageDecoder v) {
        return new BaseServices(fontResolver, glyphFontResolver, fontReader, webFonts, fontFaceRules, v, classpath);
    }

    public BaseServices withClasspath(ClasspathResources v) {
        return new BaseServices(fontResolver, glyphFontResolver, fontReader, webFonts, fontFaceRules, imageDecoder, v);
    }
}

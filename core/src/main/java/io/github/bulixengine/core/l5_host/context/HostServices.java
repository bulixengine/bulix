package io.github.bulixengine.core.l5_host.context;

import io.github.bulixengine.core.l3_layout.model.IntrinsicSizeResolver;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * ホストがエンジンへ差し込む口（ENGINE_REARCHITECTURE_PLAN BX-129 ②）: 翻訳・箱の木の描画関数・リソースの本文（画像の固有サイズと SVG の取得元は BX-366 でビューの画像の読み方へ移した）。
 * 不変の値で、{@link EngineContext#updateHost} が丸ごと差し替える（読む側は 1 回読んだ値を使い続けてよく、途中で一部だけ変わった状態を見ない）。
 *
 * @param i18nResolver           {@code {{i18n:key}}} などの翻訳。null（既定）なら訳さず、書かれたまま残る
 * @param i18nFormatter          引数つきの翻訳（{@code {{i18n:key, arg…}}}）。null（既定）なら訳さない
 * @param resourceTextResolver   リソース（{@code <link>} / {@code @import} / テンプレート）の本文を引く関数。null なら既定の解決
 *                               （{@code ns:path} をクラスパスの {@code /assets/<ns>/<path>} から）。ホストが全体を差し替えるときに使う（BX-365E で
 *                               Minecraft のデータパック・資源パックの代わりの読み口を MOD へ移した）
 * @param fontResolver           SVG 内の文字の書体解決。null ならシステムフォント
 * @param pixelSizeFallback      {@code border-image} 用の画素数の既定。null なら無し
 * @param fontReader             {@code @font-face} の出所の読み手。null なら読まない
 * @param parseLimits            HTML 解析の既定の上限。null なら {@code ParseLimits.DEFAULT}
 * @param glyphFontResolver      {@code ch} / {@code ex} の測定に使う書体の解決。null なら代替の 0.5em
 * @param vocabulary             ホストと拡張が持ち込む語彙（独自要素の定義・展開の規則・構文・空要素・利用者の層の CSS・要素の振る舞い。
 *                               {@code HostVocabulary}。BX-363A で要素の定義・構文・タグマクロの 3 つの欄をまとめた）。null なら空
 * @param imageDecoder           圧縮画像（PNG / JPEG / GIF など）の復号器。null なら標準（JDK の ImageIO 版）
 * @param webFonts               {@code @font-face} の登録簿（ビューが持つ。BX-337）。null ならプロセスで共有する登録簿
 * @param fontFaceRules          CSS の解析が見つけた {@code @font-face} の規則の受け手（BX-337。以前は {@code CssParser.fontFaceCallback}）。
 *                               null なら登録しない
 * @param workers                エンジンが持つ作業スレッドの池（BX-360）。null ならプロセスの既定の池
 * @param classpath              クラスパスの資源（{@code ns:path}・{@code classpath:}・先頭 {@code /}）を探す範囲（BX-367F）。null ならエンジン自身の資源だけ
 */
public record HostServices(
        Function<String, String> i18nResolver,
        BiFunction<String, Object[], String> i18nFormatter,
        Function<String, String> resourceTextResolver,
        io.github.bulixengine.core.l1_base.text.model.FontResolver fontResolver,
        IntrinsicSizeResolver pixelSizeFallback,
        io.github.bulixengine.core.l1_base.text.font.FontFaceRules.FontReader fontReader,
        io.github.bulixengine.core.l2_document.dom.parser.ParseLimits parseLimits,
        io.github.bulixengine.core.l1_base.text.model.FontResolver glyphFontResolver,
        io.github.bulixengine.core.l2_document.dom.node.HostVocabulary vocabulary,
        io.github.bulixengine.core.l1_base.raster.image.ImageDecoder imageDecoder,
        io.github.bulixengine.core.l1_base.text.font.WebFonts webFonts,
        java.util.function.Consumer<String> fontFaceRules,
        io.github.bulixengine.core.l3_layout.LayoutWorkers workers,
        io.github.bulixengine.core.l1_base.net.ClasspathResources classpath)
        implements io.github.bulixengine.core.l4_paint.item.image.PaintServices.Source,
                io.github.bulixengine.core.l1_base.text.font.FontFaceRules.Source,
                io.github.bulixengine.core.l2_document.dom.parser.HtmlParser.Source,
                io.github.bulixengine.core.l2_document.css.style.GlyphUnits.Source,
                io.github.bulixengine.core.l2_document.dom.node.ElementRegistry.Source,
                io.github.bulixengine.core.l1_base.raster.image.ImageDecoder.Source {

    /**
     * 内部の文脈（global・試験が作る文脈）の既定の語彙: 3D の窓 {@code <viewport-3d>} と板だけ（BX-363C。公開のビューは空から始め、公式の 3D 拡張
     * {@code host.OfficialExtensions#scene3d} を入れたときだけ持つ。内部の文脈は MOD の画面と内部の試験のもので、BX-365 で消す）。
     */
    public static final io.github.bulixengine.core.l2_document.dom.node.HostVocabulary INTERNAL_VOCABULARY = io.github.bulixengine.core.l2_document.dom.node.HostVocabulary.EMPTY
            .withElement(io.github.bulixengine.core.l2_document.dom.element.Scene3DElement.NAME, io.github.bulixengine.core.l2_document.dom.element.Scene3DElement.DEFINITION)
            .withElement(io.github.bulixengine.core.l2_document.dom.element.Scene3DElement.PANEL_NAME, io.github.bulixengine.core.l2_document.dom.element.Scene3DElement.PANEL);

    /**
     * 何も差し込んでいない既定。画像の画素数の解決（{@code pixelSizeFallback}）は標準の画像の読み方（{@link io.github.bulixengine.core.l4_paint.software.raster.ImageSizes#STANDARD}）
     * を値として持つ（BX-263 ①。以前はビューを作るたびに文脈へ書き戻し、同じ JVM の別のホストの解決を消していた）。
     */
    public static final HostServices DEFAULTS = new HostServices(null, null, null, null,
            io.github.bulixengine.core.l4_paint.software.raster.ImageSizes.STANDARD, null, null, null,
            INTERNAL_VOCABULARY, null, null, null, null, null);

    public HostServices {
        if (vocabulary == null) vocabulary = io.github.bulixengine.core.l2_document.dom.node.HostVocabulary.EMPTY;
        if (classpath == null) classpath = io.github.bulixengine.core.l1_base.net.ClasspathResources.ENGINE_ONLY;
    }

    public HostServices withI18nResolver(Function<String, String> v) {
        return new HostServices(v, i18nFormatter, resourceTextResolver, fontResolver, pixelSizeFallback, fontReader, parseLimits, glyphFontResolver, vocabulary, imageDecoder, webFonts, fontFaceRules, workers, classpath);
    }

    public HostServices withI18nFormatter(BiFunction<String, Object[], String> v) {
        return new HostServices(i18nResolver, v, resourceTextResolver, fontResolver, pixelSizeFallback, fontReader, parseLimits, glyphFontResolver, vocabulary, imageDecoder, webFonts, fontFaceRules, workers, classpath);
    }


    public HostServices withResourceTextResolver(Function<String, String> v) {
        return new HostServices(i18nResolver, i18nFormatter, v, fontResolver, pixelSizeFallback, fontReader, parseLimits, glyphFontResolver, vocabulary, imageDecoder, webFonts, fontFaceRules, workers, classpath);
    }

    public HostServices withFontResolver(io.github.bulixengine.core.l1_base.text.model.FontResolver v) {
        return new HostServices(i18nResolver, i18nFormatter, resourceTextResolver, v, pixelSizeFallback, fontReader, parseLimits, glyphFontResolver, vocabulary, imageDecoder, webFonts, fontFaceRules, workers, classpath);
    }

    public HostServices withPixelSizeFallback(IntrinsicSizeResolver v) {
        return new HostServices(i18nResolver, i18nFormatter, resourceTextResolver, fontResolver, v, fontReader, parseLimits, glyphFontResolver, vocabulary, imageDecoder, webFonts, fontFaceRules, workers, classpath);
    }

    public HostServices withFontReader(io.github.bulixengine.core.l1_base.text.font.FontFaceRules.FontReader v) {
        return new HostServices(i18nResolver, i18nFormatter, resourceTextResolver, fontResolver, pixelSizeFallback, v, parseLimits, glyphFontResolver, vocabulary, imageDecoder, webFonts, fontFaceRules, workers, classpath);
    }

    public HostServices withParseLimits(io.github.bulixengine.core.l2_document.dom.parser.ParseLimits v) {
        return new HostServices(i18nResolver, i18nFormatter, resourceTextResolver, fontResolver, pixelSizeFallback, fontReader, v, glyphFontResolver, vocabulary, imageDecoder, webFonts, fontFaceRules, workers, classpath);
    }

    public HostServices withGlyphFontResolver(io.github.bulixengine.core.l1_base.text.model.FontResolver v) {
        return new HostServices(i18nResolver, i18nFormatter, resourceTextResolver, fontResolver, pixelSizeFallback, fontReader, parseLimits, v, vocabulary, imageDecoder, webFonts, fontFaceRules, workers, classpath);
    }

    /** ホストの置換要素の表（タグ → 差し込み）を丸ごと差し替える（null・空なら無し。登録のときに要素の定義へ写す）。 */
    public HostServices withReplacedElements(Map<String, io.github.bulixengine.core.l2_document.dom.element.CustomElementPainter> v) {
        var defs = io.github.bulixengine.core.l2_document.dom.node.ElementRegistry.hostDefinitions(v);
        // 内部の文脈の既定（3D の窓と板）は残す（BX-363C。消すのは置換要素の表だけ）
        var all = new java.util.HashMap<>(INTERNAL_VOCABULARY.elements());
        if (defs != null) all.putAll(defs);
        return withVocabulary(vocabulary.withElements(Map.copyOf(all)));
    }

    /** ホストと拡張の語彙を丸ごと替える（BX-363A）。 */
    public HostServices withVocabulary(io.github.bulixengine.core.l2_document.dom.node.HostVocabulary v) {
        return new HostServices(i18nResolver, i18nFormatter, resourceTextResolver, fontResolver, pixelSizeFallback, fontReader, parseLimits, glyphFontResolver, v, imageDecoder, webFonts, fontFaceRules, workers, classpath);
    }

    /** ホストと拡張の要素の定義（{@link io.github.bulixengine.core.l2_document.dom.node.ElementRegistry} が引く）。 */
    @Override
    public Map<String, io.github.bulixengine.core.l2_document.dom.element.ElementDefinition> elements() {
        return vocabulary.elements();
    }

    /** 展開の規則（{@code CustomTagExpander} が引く）。 */
    public Map<String, io.github.bulixengine.core.l2_document.dom.node.TagMacro> tagMacros() {
        return vocabulary.tagMacros();
    }



    /** ホスト置換要素を 1 つ足す（同名は上書き。他の面の登録は変えない）。 */
    public HostServices withReplacedElement(String tag, io.github.bulixengine.core.l2_document.dom.element.CustomElementPainter painter) {
        if (tag == null || tag.isEmpty() || painter == null || painter.kind() == null) {
            throw new IllegalArgumentException("tag/painter");
        }
        return withVocabulary(vocabulary.withElement(tag, io.github.bulixengine.core.l2_document.dom.element.ElementDefinition.host(tag, painter)));
    }


    /** タグマクロを 1 つ足す（同名は上書き。タグ名は小文字へ寄せる。他の面の登録は変えない）。 */
    public HostServices withTagMacro(String tag, io.github.bulixengine.core.l2_document.dom.node.TagMacro macro) {
        if (tag == null || tag.isEmpty() || macro == null) throw new IllegalArgumentException("tag/macro");
        return withVocabulary(vocabulary.withTagMacro(tag, macro));
    }

    public HostServices withImageDecoder(io.github.bulixengine.core.l1_base.raster.image.ImageDecoder v) {
        return new HostServices(i18nResolver, i18nFormatter, resourceTextResolver, fontResolver, pixelSizeFallback, fontReader, parseLimits, glyphFontResolver, vocabulary, v, webFonts, fontFaceRules, workers, classpath);
    }

    public HostServices withWebFonts(io.github.bulixengine.core.l1_base.text.font.WebFonts v) {
        return new HostServices(i18nResolver, i18nFormatter, resourceTextResolver, fontResolver, pixelSizeFallback, fontReader, parseLimits, glyphFontResolver, vocabulary, imageDecoder, v, fontFaceRules, workers, classpath);
    }

    public HostServices withFontFaceRules(java.util.function.Consumer<String> v) {
        return new HostServices(i18nResolver, i18nFormatter, resourceTextResolver, fontResolver, pixelSizeFallback, fontReader, parseLimits, glyphFontResolver, vocabulary, imageDecoder, webFonts, v, workers, classpath);
    }

    /** エンジンの作業スレッドの池を差し込む（BX-360。ビューの文脈はエンジンの池を持つ）。 */
    public HostServices withWorkers(io.github.bulixengine.core.l3_layout.LayoutWorkers v) {
        return new HostServices(i18nResolver, i18nFormatter, resourceTextResolver, fontResolver, pixelSizeFallback, fontReader, parseLimits, glyphFontResolver, vocabulary, imageDecoder, webFonts, fontFaceRules, v, classpath);
    }

    public HostServices withClasspath(io.github.bulixengine.core.l1_base.net.ClasspathResources v) {
        return new HostServices(i18nResolver, i18nFormatter, resourceTextResolver, fontResolver, pixelSizeFallback, fontReader, parseLimits, glyphFontResolver, vocabulary, imageDecoder, webFonts, fontFaceRules, workers, v);
    }
}

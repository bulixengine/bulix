package io.github.bulixengine.core;

import io.github.bulixengine.core.layout.model.IntrinsicSizeResolver;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * ホストがエンジンへ差し込む口（ENGINE_REARCHITECTURE_PLAN S1 ②）: 翻訳・JSON リストの解析・画像などの固有サイズ・箱の木の描画関数・リソースの本文。
 * 不変の値で、{@link EngineContext#updateHost} が丸ごと差し替える（読む側は 1 回読んだ値を使い続けてよく、途中で一部だけ変わった状態を見ない）。
 *
 * @param i18nResolver           {@code {{i18n:key}}} などの翻訳。既定はキーをそのまま返す
 * @param i18nFormatter          引数つきの翻訳（{@code {{i18n:key, arg…}}}）
 * @param jsonListParser         {@code data-for} の JSON 配列の解析。null なら解析しない
 * @param intrinsicSizeResolver  画像などの固有サイズの解決。null なら解決しない
 * @param resourceTextResolver   リソース（{@code <link>} / {@code @import} / テンプレート）の本文を引く関数。null なら既定の解決
 *                               （組み込みテーマ → データパック → クライアント → クラスパス）。ホストが全体を差し替えるときに使う
 * @param clientResourceFallback クライアント側リソース（リソースパックなど）の本文を引く。null なら引かない
 * @param datapackResourceFallback サーバー側リソース（データパック）の本文を引く。null なら引かない
 * @param svgSource              画像としての SVG の取得（{@code PaintServices.svg}）。null なら {@code data:} の SVG だけ
 * @param fontResolver           SVG 内の文字の書体解決。null ならシステムフォント
 * @param pixelSizeFallback      {@code border-image} 用の画素数の既定。null なら無し
 * @param svgResourceReader      SVG のリソース（{@code ns:path/icon.svg}）の読み手。null なら読まない
 * @param svgHttpSource          {@code http(s)} の SVG の非同期な取得元。null なら無し
 * @param fontReader             {@code @font-face} の出所の読み手。null なら読まない
 * @param parseLimits            HTML 解析の既定の上限。null なら {@code ParseLimits.DEFAULT}
 * @param glyphFontResolver      {@code ch} / {@code ex} の測定に使う書体の解決。null なら代替の 0.5em
 * @param vocabulary             ホストと拡張が持ち込む語彙（独自要素の定義・展開の規則・構文・空要素・利用者の層の CSS・要素の振る舞い。
 *                               {@code HostVocabulary}。M6f-5A で要素の定義・構文・タグマクロの 3 つの欄をまとめた）。null なら空
 * @param localEnvBase           ローカル環境変数（{@code @lang} 等）の基本の供給元。null なら既定値
 * @param localEnvVariables      自前のローカル環境変数（キーは {@code @} 無し）。null なら無し
 * @param imageDecoder           圧縮画像（PNG / JPEG / GIF など）の復号器。null なら標準（JDK の ImageIO 版）
 * @param webFonts               {@code @font-face} の登録簿（ビューが持つ。M6a-0）。null ならプロセスで共有する登録簿
 * @param fontFaceRules          CSS の解析が見つけた {@code @font-face} の規則の受け手（M6a-0。以前は {@code CssParser.fontFaceCallback}）。
 *                               null なら登録しない
 * @param workers                エンジンが持つ作業スレッドの池（M6f-2）。null ならプロセスの既定の池
 */
public record HostServices(
        Function<String, String> i18nResolver,
        BiFunction<String, Object[], String> i18nFormatter,
        Function<String, List<Map<String, String>>> jsonListParser,
        IntrinsicSizeResolver intrinsicSizeResolver,
        Function<String, String> resourceTextResolver,
        Function<String, String> clientResourceFallback,
        Function<String, String> datapackResourceFallback,
        Function<String, io.github.bulixengine.core.raster.svg.SvgImage> svgSource,
        io.github.bulixengine.core.text.model.FontResolver fontResolver,
        IntrinsicSizeResolver pixelSizeFallback,
        io.github.bulixengine.core.raster.svg.SvgSources.ResourceReader svgResourceReader,
        Function<String, io.github.bulixengine.core.raster.svg.SvgImage> svgHttpSource,
        io.github.bulixengine.core.text.font.FontFaceRules.FontReader fontReader,
        io.github.bulixengine.core.dom.parser.ParseLimits parseLimits,
        io.github.bulixengine.core.text.model.FontResolver glyphFontResolver,
        io.github.bulixengine.core.dom.node.HostVocabulary vocabulary,
        java.util.function.Supplier<Map<String, String>> localEnvBase,
        Map<String, java.util.function.Supplier<String>> localEnvVariables,
        io.github.bulixengine.core.raster.ImageDecoder imageDecoder,
        io.github.bulixengine.core.text.font.WebFonts webFonts,
        java.util.function.Consumer<String> fontFaceRules,
        io.github.bulixengine.core.layout.LayoutWorkers workers)
        implements io.github.bulixengine.core.paint.PaintServices.Source,
                io.github.bulixengine.core.raster.svg.SvgSources.Source,
                io.github.bulixengine.core.text.font.FontFaceRules.Source,
                io.github.bulixengine.core.dom.parser.HtmlParser.Source,
                io.github.bulixengine.core.css.GlyphUnits.Source,
                io.github.bulixengine.core.dom.node.ElementRegistry.Source,
                io.github.bulixengine.core.dom.node.HostSyntax.Source,
                io.github.bulixengine.core.raster.ImageDecoder.Source {

    /** 何も差し込んでいない既定（翻訳はキーのまま・ほかは無し）。 */
    /**
     * 既定。画像の画素数の解決（{@code pixelSizeFallback}）は標準の画像の読み方（{@link io.github.bulixengine.core.paint.software.ImageSizes#STANDARD}）
     * を値として持つ（M6g ①。以前はビューを作るたびに文脈へ書き戻し、同じ JVM の別のホストの解決を消していた）。
     */
    public static final HostServices DEFAULTS = new HostServices(key -> key, (key, args) -> key, null, null, null, null, null, null, null,
            io.github.bulixengine.core.paint.software.ImageSizes.STANDARD, null, null, null, null, null,
            io.github.bulixengine.core.dom.node.HostVocabulary.EMPTY, null, null, null, null, null, null);

    public HostServices {
        if (vocabulary == null) vocabulary = io.github.bulixengine.core.dom.node.HostVocabulary.EMPTY;
    }

    public HostServices withI18nResolver(Function<String, String> v) {
        return new HostServices(v, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withI18nFormatter(BiFunction<String, Object[], String> v) {
        return new HostServices(i18nResolver, v, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withJsonListParser(Function<String, List<Map<String, String>>> v) {
        return new HostServices(i18nResolver, i18nFormatter, v, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withIntrinsicSizeResolver(IntrinsicSizeResolver v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, v, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withResourceTextResolver(Function<String, String> v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, v, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withClientResourceFallback(Function<String, String> v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, v, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withDatapackResourceFallback(Function<String, String> v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, v, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withSvgSource(Function<String, io.github.bulixengine.core.raster.svg.SvgImage> v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, v, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withFontResolver(io.github.bulixengine.core.text.model.FontResolver v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, v, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withPixelSizeFallback(IntrinsicSizeResolver v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, v, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withSvgResourceReader(io.github.bulixengine.core.raster.svg.SvgSources.ResourceReader v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, v, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withSvgHttpSource(Function<String, io.github.bulixengine.core.raster.svg.SvgImage> v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, v, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withFontReader(io.github.bulixengine.core.text.font.FontFaceRules.FontReader v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, v, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withParseLimits(io.github.bulixengine.core.dom.parser.ParseLimits v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, v, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withGlyphFontResolver(io.github.bulixengine.core.text.model.FontResolver v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, v, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    /** ホストの置換要素の表（タグ → 差し込み）を丸ごと差し替える（null・空なら無し。登録のときに要素の定義へ写す）。 */
    public HostServices withReplacedElements(Map<String, io.github.bulixengine.core.dom.element.CustomElementPainter> v) {
        var defs = io.github.bulixengine.core.dom.node.ElementRegistry.hostDefinitions(v);
        return withVocabulary(vocabulary.withElements(defs == null ? Map.of() : defs));
    }

    /** ホストと拡張の語彙を丸ごと替える（M6f-5A）。 */
    public HostServices withVocabulary(io.github.bulixengine.core.dom.node.HostVocabulary v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, v, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    /** ホストと拡張の要素の定義（{@link io.github.bulixengine.core.dom.node.ElementRegistry} が引く）。 */
    @Override
    public Map<String, io.github.bulixengine.core.dom.element.ElementDefinition> elements() {
        return vocabulary.elements();
    }

    /** 属性の別名・Markdown ブロックのタグ（{@link io.github.bulixengine.core.dom.node.HostSyntax} が引く）。 */
    @Override
    public io.github.bulixengine.core.dom.node.HostSyntax.Extras syntaxExtras() {
        return vocabulary.syntax();
    }

    /** 展開の規則（{@code CustomTagExpander} が引く）。 */
    public Map<String, io.github.bulixengine.core.dom.node.TagMacro> tagMacros() {
        return vocabulary.tagMacros();
    }

    /** 独自の空要素（解析器が引く）。 */
    @Override
    public java.util.Set<String> hostVoidElements() {
        return vocabulary.voidElements();
    }

    public HostServices withLocalEnvBase(java.util.function.Supplier<Map<String, String>> v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, v, localEnvVariables, imageDecoder, webFonts, fontFaceRules, workers);
    }

    public HostServices withLocalEnvVariables(Map<String, java.util.function.Supplier<String>> v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, v, imageDecoder, webFonts, fontFaceRules, workers);
    }

    /** ホスト置換要素を 1 つ足す（同名は上書き。他の面の登録は変えない）。 */
    public HostServices withReplacedElement(String tag, io.github.bulixengine.core.dom.element.CustomElementPainter painter) {
        if (tag == null || tag.isEmpty() || painter == null || painter.kind() == null) {
            throw new IllegalArgumentException("tag/painter");
        }
        return withVocabulary(vocabulary.withElement(tag, io.github.bulixengine.core.dom.element.ElementDefinition.host(tag, painter)));
    }

    /** 自前のローカル環境変数を 1 つ足す（キーの先頭の {@code @} は有っても無くてもよい）。 */
    public HostServices withLocalEnvVariable(String key, java.util.function.Supplier<String> supplier) {
        String clean = key.startsWith("@") ? key.substring(1) : key;
        Map<String, java.util.function.Supplier<String>> m = new java.util.HashMap<>(localEnvVariables == null ? Map.of() : localEnvVariables);
        m.put(clean, supplier);
        return withLocalEnvVariables(Map.copyOf(m));
    }

    /** タグマクロを 1 つ足す（同名は上書き。タグ名は小文字へ寄せる。他の面の登録は変えない）。 */
    public HostServices withTagMacro(String tag, io.github.bulixengine.core.dom.node.TagMacro macro) {
        if (tag == null || tag.isEmpty() || macro == null) throw new IllegalArgumentException("tag/macro");
        return withVocabulary(vocabulary.withTagMacro(tag, macro));
    }

    /** 属性の別名を 1 つ足す（他の面の登録は変えない）。 */
    public HostServices withAttributeAlias(String alias, String canonical) {
        return withVocabulary(vocabulary.withSyntax(vocabulary.syntax().withAttributeAlias(alias, canonical)));
    }

    /** Markdown ブロックのタグを 1 つ足す。 */
    public HostServices withMarkdownTag(String tag) {
        return withVocabulary(vocabulary.withSyntax(vocabulary.syntax().withMarkdownTag(tag)));
    }

    /** 独自の空要素を 1 つ足す（MOD の文書の構文。M6f-5B で解析前の変換へ移す）。 */
    public HostServices withVoidElement(String tag) {
        return withVocabulary(vocabulary.withVoidElement(tag));
    }

    public HostServices withImageDecoder(io.github.bulixengine.core.raster.ImageDecoder v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, v, webFonts, fontFaceRules, workers);
    }

    public HostServices withWebFonts(io.github.bulixengine.core.text.font.WebFonts v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, v, fontFaceRules, workers);
    }

    public HostServices withFontFaceRules(java.util.function.Consumer<String> v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, v, workers);
    }

    /** エンジンの作業スレッドの池を差し込む（M6f-2。ビューの文脈はエンジンの池を持つ）。 */
    public HostServices withWorkers(io.github.bulixengine.core.layout.LayoutWorkers v) {
        return new HostServices(i18nResolver, i18nFormatter, jsonListParser, intrinsicSizeResolver, resourceTextResolver, clientResourceFallback, datapackResourceFallback, svgSource, fontResolver, pixelSizeFallback, svgResourceReader, svgHttpSource, fontReader, parseLimits, glyphFontResolver, vocabulary, localEnvBase, localEnvVariables, imageDecoder, webFonts, fontFaceRules, v);
    }
}

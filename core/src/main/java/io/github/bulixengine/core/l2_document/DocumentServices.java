package io.github.bulixengine.core.l2_document;

import io.github.bulixengine.core.l1_base.BaseServices;
import io.github.bulixengine.core.l2_document.css.computed_style.GlyphUnits;
import io.github.bulixengine.core.l2_document.dom.BindingHooks;
import io.github.bulixengine.core.l2_document.dom.element_definitions.CustomElementPainter;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import io.github.bulixengine.core.l2_document.dom.element_definitions.Scene3DElement;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.core.l2_document.dom.html_parser.ParseLimits;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRegistry;
import io.github.bulixengine.core.l2_document.dom.document_object.HostVocabulary;
import io.github.bulixengine.core.l2_document.dom.document_object.TagMacro;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 文書の層（L2）がホストから受け取るもの: 翻訳・資源の本文・HTML 解析の上限・独自要素の語彙。不変の値で、ホストの層の {@code HostServices} が
 * 持つ。この層の入口で、受け取った値を使う側の型へ配る（{@link #bind}）。
 *
 * <p><b>読む順</b>: HTML の文字列 → {@link HtmlParser} → 節の木（{@code dom.node_tree.HtmlDocument}）。CSS の文字列 →
 * {@code css.stylesheet.CssParser} → {@code css.StyleResolver} → 算出スタイル（{@code css.computed_style.Style}）。節の木と算出スタイルから、
 * {@code box_tree.BoxTreeCompiler} がレイアウトの入力になる箱の木を作る。</p>
 *
 * @param i18nResolver         {@code {{i18n:key}}} などの翻訳。null（既定）なら訳さず、書かれたまま残る
 * @param i18nFormatter        引数つきの翻訳（{@code {{i18n:key, arg…}}}）。null（既定）なら訳さない
 * @param resourceTextResolver リソース（{@code <link>} / {@code @import} / テンプレート）の本文を引く関数。null なら既定の解決
 *                             （{@code ns:path} をクラスパスの {@code /assets/<ns>/<path>} から）
 * @param parseLimits          HTML 解析の既定の上限。null なら {@link ParseLimits#DEFAULT}
 * @param vocabulary           ホストと拡張が持ち込む語彙（独自要素の定義・展開の規則・構文・空要素・利用者の層の CSS・要素の振る舞い。BX-363A）。
 *                             null なら空
 */
public record DocumentServices(Function<String, String> i18nResolver, BiFunction<String, Object[], String> i18nFormatter,
                               Function<String, String> resourceTextResolver, ParseLimits parseLimits, HostVocabulary vocabulary) implements BindingHooks {
    /**
     * 内部の文脈（既定の文脈・試験が作る文脈）の既定の語彙: 3D の窓 {@code <viewport-3d>} と板だけ（BX-363C。公開のビューは空から始め、公式の 3D 拡張
     * {@code host.OfficialExtensions#scene3d} を入れたときだけ持つ）。
     */
    public static final HostVocabulary INTERNAL_VOCABULARY = HostVocabulary.EMPTY
            .withElement(Scene3DElement.NAME, Scene3DElement.DEFINITION).withElement(Scene3DElement.PANEL_NAME, Scene3DElement.PANEL);
    /** 何も差し込んでいない既定。 */
    public static final DocumentServices DEFAULTS = new DocumentServices(null, null, null, null, INTERNAL_VOCABULARY);

    public DocumentServices {
        if (vocabulary == null) vocabulary = HostVocabulary.EMPTY;
    }

    /** 「このスレッドの文脈の値」{@code current} と {@code base} を、この層で使う側へ配る（文脈の型が 1 回だけ呼ぶ。低い層は文脈の型を知らない）。 */
    public static void bind(Supplier<DocumentServices> current, Supplier<BaseServices> base) {
        BindingHooks.install(current);
        HtmlParser.bindLimits(() -> current.get().parseLimits);
        ElementRegistry.bindElements(() -> current.get().vocabulary.elements());
        GlyphUnits.bindFonts(() -> base.get().glyphFontResolver());
    }

    public DocumentServices withI18nResolver(Function<String, String> v) {
        return new DocumentServices(v, i18nFormatter, resourceTextResolver, parseLimits, vocabulary);
    }

    public DocumentServices withI18nFormatter(BiFunction<String, Object[], String> v) {
        return new DocumentServices(i18nResolver, v, resourceTextResolver, parseLimits, vocabulary);
    }

    public DocumentServices withResourceTextResolver(Function<String, String> v) {
        return new DocumentServices(i18nResolver, i18nFormatter, v, parseLimits, vocabulary);
    }

    public DocumentServices withParseLimits(ParseLimits v) {
        return new DocumentServices(i18nResolver, i18nFormatter, resourceTextResolver, v, vocabulary);
    }

    /** ホストと拡張の語彙を丸ごと替える（BX-363A）。 */
    public DocumentServices withVocabulary(HostVocabulary v) {
        return new DocumentServices(i18nResolver, i18nFormatter, resourceTextResolver, parseLimits, v);
    }

    /** ホストの置換要素の表（タグ → 差し込み）を丸ごと差し替える（null・空なら無し）。内部の文脈の既定（3D の窓と板）は残す（BX-363C）。 */
    public DocumentServices withReplacedElements(Map<String, CustomElementPainter> v) {
        var all = new HashMap<>(INTERNAL_VOCABULARY.elements());
        var hosted = ElementRegistry.hostDefinitions(v);
        if (hosted != null) all.putAll(hosted);
        return withVocabulary(vocabulary.withElements(Map.copyOf(all)));
    }

    /** ホスト置換要素を 1 つ足す（同名は上書き。他の面の登録は変えない）。 */
    public DocumentServices withReplacedElement(String tag, CustomElementPainter painter) {
        if (tag == null || tag.isEmpty() || painter == null || painter.kind() == null) throw new IllegalArgumentException("tag/painter");
        return withVocabulary(vocabulary.withElement(tag, ElementDefinition.host(tag, painter)));
    }

    /** タグマクロを 1 つ足す（同名は上書き。タグ名は小文字へ寄せる。他の面の登録は変えない）。 */
    public DocumentServices withTagMacro(String tag, TagMacro macro) {
        if (tag == null || tag.isEmpty() || macro == null) throw new IllegalArgumentException("tag/macro");
        return withVocabulary(vocabulary.withTagMacro(tag, macro));
    }
}

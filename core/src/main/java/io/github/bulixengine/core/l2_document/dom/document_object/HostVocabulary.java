package io.github.bulixengine.core.l2_document.dom.document_object;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * ホストと拡張が文脈（面）へ持ち込む語彙（計画書 §2.5 の BX-363A）: 独自要素の定義・展開の規則・利用者の層の CSS・要素の
 * 振る舞い。不変の値で、文脈の {@code HostServices#vocabulary} が持つ。解析の規則（空要素・属性の別名・Markdown のタグ）は持たない: 独自の
 * 構文は {@code view.load(source, transform)} の解析前の変換だけが標準の HTML へ直す（BX-363B）。
 *
 * @param elements      独自要素の定義（タグ名 → 定義 {@link ElementDefinition#host} か性質を持たない定義）
 * @param tagMacros     展開の規則（タグ名 → 規則。{@code CustomTagExpander}）
 * @param userSheet     利用者の層（user origin）の CSS（重ねた順に連結）
 * @param behaviors     要素の振る舞いの表（{@link ElementReactions}）
 */
public record HostVocabulary(Map<String, ElementDefinition> elements, Map<String, TagMacro> tagMacros, String userSheet,
                             ElementReactions.Table behaviors) {

    /** 何も持ち込まない語彙。 */
    public static final HostVocabulary EMPTY = new HostVocabulary(Map.of(), Map.of(), "", ElementReactions.Table.EMPTY);

    public HostVocabulary {
        elements = Map.copyOf(elements);
        tagMacros = Map.copyOf(tagMacros);
        java.util.Objects.requireNonNull(userSheet, "userSheet");
        java.util.Objects.requireNonNull(behaviors, "behaviors");
    }

    /** 要素の定義を 1 つ足す（同名は上書き）。 */
    public HostVocabulary withElement(String tag, ElementDefinition definition) {
        Map<String, ElementDefinition> m = new HashMap<>(elements);
        m.put(tag.toLowerCase(Locale.ROOT), definition);
        return new HostVocabulary(m, tagMacros, userSheet, behaviors);
    }

    /** 要素の定義を丸ごと替える。 */
    public HostVocabulary withElements(Map<String, ElementDefinition> v) {
        return new HostVocabulary(v, tagMacros, userSheet, behaviors);
    }

    /** 展開の規則を 1 つ足す（同名は上書き。タグ名は小文字へ寄せる）。 */
    public HostVocabulary withTagMacro(String tag, TagMacro macro) {
        Map<String, TagMacro> m = new HashMap<>(tagMacros);
        m.put(tag.toLowerCase(Locale.ROOT), macro);
        return new HostVocabulary(elements, m, userSheet, behaviors);
    }

    /** 利用者の層の CSS を後ろに足す。 */
    public HostVocabulary withUserSheet(String css) {
        if (css == null || css.isBlank()) return this;
        return new HostVocabulary(elements, tagMacros, userSheet + css + "\n", behaviors);
    }

    public HostVocabulary withBehaviors(ElementReactions.Table v) {
        return new HostVocabulary(elements, tagMacros, userSheet, v);
    }
}

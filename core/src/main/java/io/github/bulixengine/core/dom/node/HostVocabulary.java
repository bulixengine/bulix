package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.core.dom.element.ElementDefinition;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * ホストと拡張が文脈（面）へ持ち込む語彙（計画書 PUBLIC_API_DESIGN の M6f-5A）: 独自要素の定義・展開の規則・属性の別名と Markdown の
 * タグ・独自の空要素・利用者の層の CSS・要素の振る舞い。不変の値で、文脈の {@code HostServices#vocabulary} が持つ。以前は
 * {@code ServiceLoader} で読んだプロセスに 1 つの表（{@code HostElementProvider}）があり、クラスパスにあるだけで全ての面に効いた。
 *
 * @param elements      独自要素の定義（タグ名 → 定義 {@link ElementDefinition#host} か性質を持たない定義）
 * @param tagMacros     展開の規則（タグ名 → 規則。{@code CustomTagExpander}）
 * @param syntax        属性の別名・Markdown ブロックのタグ（{@code HostSyntax}。MOD の文書の構文。M6f-5B で解析前の変換へ移す）
 * @param voidElements  閉じタグを持たない独自要素（MOD の文書の構文。M6f-5B で解析前の変換へ移す）
 * @param userSheet     利用者の層（user origin）の CSS（重ねた順に連結）
 * @param behaviors     要素の振る舞いの表（{@link ElementReactions}）
 */
public record HostVocabulary(Map<String, ElementDefinition> elements, Map<String, TagMacro> tagMacros, HostSyntax.Extras syntax,
                             Set<String> voidElements, String userSheet, ElementReactions.Table behaviors) {

    /** 何も持ち込まない語彙。 */
    public static final HostVocabulary EMPTY = new HostVocabulary(Map.of(), Map.of(), HostSyntax.Extras.NONE, Set.of(), "",
            ElementReactions.Table.EMPTY);

    public HostVocabulary {
        elements = Map.copyOf(elements);
        tagMacros = Map.copyOf(tagMacros);
        voidElements = Set.copyOf(voidElements);
        java.util.Objects.requireNonNull(syntax, "syntax");
        java.util.Objects.requireNonNull(userSheet, "userSheet");
        java.util.Objects.requireNonNull(behaviors, "behaviors");
    }

    /** 要素の定義を 1 つ足す（同名は上書き）。 */
    public HostVocabulary withElement(String tag, ElementDefinition definition) {
        Map<String, ElementDefinition> m = new HashMap<>(elements);
        m.put(tag.toLowerCase(Locale.ROOT), definition);
        return new HostVocabulary(m, tagMacros, syntax, voidElements, userSheet, behaviors);
    }

    /** 要素の定義を丸ごと替える。 */
    public HostVocabulary withElements(Map<String, ElementDefinition> v) {
        return new HostVocabulary(v, tagMacros, syntax, voidElements, userSheet, behaviors);
    }

    /** 展開の規則を 1 つ足す（同名は上書き。タグ名は小文字へ寄せる）。 */
    public HostVocabulary withTagMacro(String tag, TagMacro macro) {
        Map<String, TagMacro> m = new HashMap<>(tagMacros);
        m.put(tag.toLowerCase(Locale.ROOT), macro);
        return new HostVocabulary(elements, m, syntax, voidElements, userSheet, behaviors);
    }

    public HostVocabulary withSyntax(HostSyntax.Extras v) {
        return new HostVocabulary(elements, tagMacros, v, voidElements, userSheet, behaviors);
    }

    /** 独自の空要素を 1 つ足す（小文字へ寄せる）。 */
    public HostVocabulary withVoidElement(String tag) {
        if (tag == null || tag.isEmpty()) throw new IllegalArgumentException("tag");
        Set<String> s = new HashSet<>(voidElements);
        s.add(tag.toLowerCase(Locale.ROOT));
        return new HostVocabulary(elements, tagMacros, syntax, s, userSheet, behaviors);
    }

    /** 利用者の層の CSS を後ろに足す。 */
    public HostVocabulary withUserSheet(String css) {
        if (css == null || css.isBlank()) return this;
        return new HostVocabulary(elements, tagMacros, syntax, voidElements, userSheet + css + "\n", behaviors);
    }

    public HostVocabulary withBehaviors(ElementReactions.Table v) {
        return new HostVocabulary(elements, tagMacros, syntax, voidElements, userSheet, v);
    }
}

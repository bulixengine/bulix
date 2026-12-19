package io.github.bulixengine.core.dom.node;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * ホストが持ち込むテンプレート構文（属性の別名・Markdown ブロックのタグ）の台帳。面ごとの文脈の語彙（{@link HostVocabulary#syntax}。
 * A13）だけを読む（M6f-5A で {@code ServiceLoader} のプロセスに 1 つの宣言を消した）。エンジン本体は {@code mc-if} などの具体名を持たない。
 * 読み取りは不変スナップショットの参照 1 回（ロック・確保なし）。MOD の文書の構文で、M6f-5B で解析前の変換へ移す。
 */
public final class HostSyntax {

    private static final String[] NO_ALIASES = new String[0];

    private record Snapshot(Map<String, String[]> aliasesByCanonical, Map<String, String> canonicalByAlias, Set<String> markdownTags) {}

    private static final Snapshot NONE = build(Map.of(), Set.of());

    /** 文脈が差し込む構文。不変で、引く形の表を作ったときに持つ（読むたびに合成しない）。 */
    public static final class Extras {
        /** 追加のない状態。 */
        public static final Extras NONE = new Extras(Map.of(), Set.of());

        private final Map<String, String> aliasToCanonical;
        private final Set<String> markdownTags;
        private final Snapshot merged;

        private Extras(Map<String, String> aliasToCanonical, Set<String> markdownTags) {
            this.aliasToCanonical = aliasToCanonical;
            this.markdownTags = markdownTags;
            this.merged = build(aliasToCanonical, markdownTags);
        }

        /** 属性の別名を 1 つ足した新しい追加（同名は上書き）。 */
        public Extras withAttributeAlias(String alias, String canonical) {
            if (alias == null || alias.isEmpty() || canonical == null || canonical.isEmpty() || alias.equalsIgnoreCase(canonical)) {
                throw new IllegalArgumentException("属性別名の宣言が不正です: " + alias + " -> " + canonical);
            }
            Map<String, String> m = new HashMap<>(aliasToCanonical);
            m.put(alias.toLowerCase(Locale.ROOT), canonical.toLowerCase(Locale.ROOT));
            return new Extras(Map.copyOf(m), markdownTags);
        }

        /** Markdown ブロックのタグを 1 つ足した新しい追加。 */
        public Extras withMarkdownTag(String tag) {
            if (tag == null || tag.isEmpty()) throw new IllegalArgumentException("tag");
            Set<String> md = new HashSet<>(markdownTags);
            md.add(tag.toLowerCase(Locale.ROOT));
            return new Extras(aliasToCanonical, Set.copyOf(md));
        }
    }

    /** 文脈が持つ追加の読み口（{@code HostServices} が実装する）。null なら追加なし。 */
    public interface Source {
        Extras syntaxExtras();
    }

    private static volatile java.util.function.Supplier<Source> source = () -> () -> null;

    /** 「このスレッドの文脈の値」を引く口を結ぶ（{@code EngineContext} が 1 回だけ呼ぶ）。 */
    public static void bindSource(java.util.function.Supplier<Source> contextSource) {
        source = contextSource == null ? () -> () -> null : contextSource;
    }

    private static Snapshot snap() {
        Extras x = source.get().syntaxExtras();
        return x == null ? NONE : x.merged;
    }

    private HostSyntax() {}

    private static Snapshot build(Map<String, String> aliasToCanonical, Set<String> md) {
        Map<String, List<String>> by = new HashMap<>();
        aliasToCanonical.forEach((a, c) -> by.computeIfAbsent(c, k -> new java.util.ArrayList<>()).add(a));
        Map<String, String[]> arr = new HashMap<>();
        by.forEach((c, l) -> arr.put(c, l.toArray(new String[0])));
        return new Snapshot(Map.copyOf(arr), Map.copyOf(aliasToCanonical), Set.copyOf(md));
    }

    /** 正規名に対するホストの別名（無ければ空配列）。 */
    public static String[] aliasesOf(String canonical) {
        String[] a = snap().aliasesByCanonical().get(canonical);
        return a == null ? NO_ALIASES : a;
    }

    /** 属性名を正規名へ寄せる（別名でなければそのまま）。 */
    public static String canonicalOf(String attrName) {
        String c = snap().canonicalByAlias().get(attrName);
        return c == null ? attrName : c;
    }

    /** 正規名の属性値。無ければホストの別名を順に探す。どちらも無ければ null。 */
    /** 要素 {@code node} の {@link #attr(Map, String)}（表を作らない）。 */
    public static String attr(HtmlNode node, String canonical) {
        String v = node.getAttribute(canonical);
        if (v != null) return v;
        for (String a : aliasesOf(canonical)) {
            v = node.getAttribute(a);
            if (v != null) return v;
        }
        return null;
    }

    public static String attr(Map<String, String> attrs, String canonical) {
        String v = attrs.get(canonical);
        if (v != null) return v;
        for (String a : aliasesOf(canonical)) {
            v = attrs.get(a);
            if (v != null) return v;
        }
        return null;
    }

    /** ホストが Markdown ブロックとして宣言したタグ。 */
    public static Set<String> markdownTags() {
        return snap().markdownTags();
    }

    public static boolean isMarkdownTag(String tag) {
        return snap().markdownTags().contains(tag);
    }
}

package io.github.bulixengine.core.l2_document.dom.element_definitions;

import io.github.bulixengine.core.l2_document.dom.element_definitions.CustomElementPainter;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import io.github.bulixengine.core.l2_document.dom.element_definitions.StandardElements;

import java.util.HashMap;
import java.util.Map;

/**
 * 要素の定義を引く唯一の口（BX-323C・決定 DM。旧 {@code ReplacedElements} と {@code ElementTraits}・{@code BoxRole} のタグの判定を集めた）。
 * 標準の要素は不変の表 {@link StandardElements}、ホストと拡張の要素は面ごとの文脈の語彙（{@code HostVocabulary#elements}。拡張は
 * {@code View.Builder#extension} で明示して登録する。BX-363A で {@code ServiceLoader} のプロセスに 1 つの表を消した）が同じ形の定義を持つ。
 * 引く順は標準・文脈で、どちらにも無ければ {@link StandardElements#GENERIC}。読み取りは不変の表の参照だけ（ロック・確保なし）。
 *
 * <p>引くのは箱を作るとき（{@code BoxNode}）と論理の側（節の {@code HtmlNode#definition}）だけで、レイアウト・描画・当たり判定は箱に写した
 * 定義の欄を読む。</p>
 */
public final class ElementRegistry {
    /** 文脈が差し込むホストの要素の定義（BX-107）。null なら無し。 */
    private static volatile java.util.function.Supplier<Map<String, ElementDefinition>> elements = () -> null;

    /** 「このスレッドの文脈の値」を引く口を結ぶ（{@code DocumentServices#bind} が 1 回だけ呼ぶ）。 */
    public static void bindElements(java.util.function.Supplier<Map<String, ElementDefinition>> current) {
        elements = current == null ? () -> null : current;
    }

    private ElementRegistry() {}

    /**
     * 要素 {@code name}・{@code type} 属性 {@code type}（{@code input} だけが読む。null は省略）の定義。名前は ASCII の大文字小文字を
     * 区別しない（パーサは小文字で持つが、DOM の API 経由は保証しない）。null にならない。
     */
    public static ElementDefinition of(String name, String type) {
        if (name == null || name.isEmpty()) return StandardElements.GENERIC;
        String n = lower(name);
        ElementDefinition d = StandardElements.get(n, type);
        if (d != null) return d;
        Map<String, ElementDefinition> ctx = elements.get();
        d = ctx == null ? null : ctx.get(n);
        return d != null ? d : StandardElements.GENERIC;
    }

    /** ホストの置換要素の表（タグ → 差し込み）を定義の表にする（{@code DocumentServices} が登録のときに 1 回だけ呼ぶ）。 */
    public static Map<String, ElementDefinition> hostDefinitions(Map<String, CustomElementPainter> painters) {
        if (painters == null || painters.isEmpty()) return null;
        Map<String, ElementDefinition> m = new HashMap<>();
        for (Map.Entry<String, CustomElementPainter> e : painters.entrySet()) m.put(e.getKey(), ElementDefinition.host(e.getKey(), e.getValue()));
        return Map.copyOf(m);
    }

    private static String lower(String s) {
        for (int i = 0, n = s.length(); i < n; i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') return s.toLowerCase(java.util.Locale.ROOT);
        }
        return s;
    }
}

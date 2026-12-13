package com.nishiyu.enderframelib.core.dom.node;

import com.nishiyu.enderframelib.core.dom.element.CustomElementPainter;
import com.nishiyu.enderframelib.core.dom.element.ElementDefinition;
import com.nishiyu.enderframelib.core.dom.element.StandardElements;

import java.util.HashMap;
import java.util.Map;
import java.util.ServiceLoader;

/**
 * 要素の定義を引く唯一の口（M9-3C・決定 DM。旧 {@code ReplacedElements} と {@code ElementTraits}・{@code BoxRole} のタグの判定を集めた）。
 * 標準の要素は不変の表 {@link StandardElements}、ホストの要素は文脈（{@code HostServices#withReplacedElement}。面ごと）と SPI
 * （{@link HostElementProvider}。起動後は変わらない）が同じ形の定義（{@link ElementDefinition#host}）を持つ。引く順は標準・文脈・SPI で、
 * どれにも無ければ {@link StandardElements#GENERIC}。読み取りは不変の表の参照だけ（ロック・確保なし）。
 *
 * <p>引くのは箱を作るとき（{@code BoxNode}）と論理の側（節の {@code HtmlNode#definition}）だけで、レイアウト・描画・当たり判定は箱に写した
 * 定義の欄を読む。</p>
 */
public final class ElementRegistry {
    /** SPI（ServiceLoader）が宣言したホストの要素の定義。起動後は変わらない。 */
    private static final Map<String, ElementDefinition> SPI = spiDefinitions();

    /** 文脈が差し込むホストの要素の定義（A13。以前は static の登録表）。null なら無し。 */
    public interface Source {
        Map<String, ElementDefinition> elements();
    }

    private static volatile java.util.function.Supplier<Source> source = () -> () -> null;

    /** 「このスレッドの文脈の値」を引く口を結ぶ（{@code EngineContext} が 1 回だけ呼ぶ）。 */
    public static void bindSource(java.util.function.Supplier<Source> contextSource) {
        source = contextSource == null ? () -> () -> null : contextSource;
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
        Map<String, ElementDefinition> ctx = source.get().elements();
        d = ctx == null ? null : ctx.get(n);
        if (d == null) d = SPI.get(n);
        return d != null ? d : StandardElements.GENERIC;
    }

    /** ホストの要素の定義を引く表（SPI の宣言。{@link HostElementProvider} が宣言した置換要素を同じ形の定義にする）。 */
    private static Map<String, ElementDefinition> spiDefinitions() {
        Map<String, ElementDefinition> m = new HashMap<>();
        for (HostElementProvider p : ServiceLoader.load(HostElementProvider.class, HostElementProvider.class.getClassLoader())) {
            for (Map.Entry<String, CustomElementPainter> e : p.replacedElements().entrySet()) {
                CustomElementPainter cp = e.getValue();
                if (e.getKey() == null || e.getKey().isEmpty() || cp == null || cp.kind() == null) {
                    throw new IllegalStateException(p.getClass().getName() + " の置換要素の宣言が不正です: " + e.getKey());
                }
                m.put(e.getKey(), ElementDefinition.host(e.getKey(), cp));
            }
        }
        return Map.copyOf(m);
    }

    /** ホストの置換要素の表（タグ → 差し込み）を定義の表にする（{@code HostServices} が登録のときに 1 回だけ呼ぶ）。 */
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

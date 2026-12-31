package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorMatcher;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 文書のスタイルシートの規則と {@code style} 属性が SVG の要素へ与える宣言（{@link SvgStyle#declarable}。BX-330 ② で {@link SvgRenderer} から
 * 分けた）。セレクタは生きた木の祖先まで照らすので、描く前（写すとき。{@link SvgSnapshot}）に 1 度だけ求め、描き手は求めた表だけを読む。
 * {@code var()} を含む値は字句のまま載せ、描き手が要素の変数で解く（{@link SvgStyle}。BX-399B。以前は捨てた）。
 */
final class SvgCascade {
    private static final int MAX_DEPTH = 32 * 4;

    private SvgCascade() { }

    /**
     * 木 {@code svg} の要素ごとの宣言（節の同一性で引く表。宣言の無い要素は載せない）。{@code style} 属性は規則に勝つ。{@code sheet} が null なら
     * {@code style} 属性だけ。
     */
    static Map<HtmlNode, Map<String, String>> of(HtmlNode svg, StyleSheet sheet) {
        List<StyleSheet.StyleRule> rules = usableRules(sheet);
        Map<HtmlNode, Map<String, String>> out = new IdentityHashMap<>();
        into(svg, rules, out, 0);
        return out;
    }

    /** 静的に当てられる規則だけ（状態・疑似要素・コンテナクエリの規則と、メディアが外れた規則を除く）。 */
    private static List<StyleSheet.StyleRule> usableRules(StyleSheet sheet) {
        if (sheet == null || sheet.rules().isEmpty()) return List.of();
        List<StyleSheet.StyleRule> out = new ArrayList<>();
        for (StyleSheet.StyleRule r : sheet.rules()) {
            if (!r.mediaActive || r.isStartingStyle() || r.pseudoElement != null || r.isBefore || r.isAfter || r.stateMask != 0
                    || !r.containerQueries.isEmpty()) continue;
            if (r.parsedSelector() == null) continue;
            for (String k : r.properties.keySet()) {
                if (SvgStyle.declarable(k)) {
                    out.add(r);
                    break;
                }
            }
        }
        return out;
    }

    private static void into(HtmlNode n, List<StyleSheet.StyleRule> rules, Map<HtmlNode, Map<String, String>> out, int depth) {
        if (depth > MAX_DEPTH || n.nodeType != NodeType.ELEMENT) return;
        Map<String, String> d = declarations(n, rules);
        if (!d.isEmpty()) out.put(n, d);
        for (HtmlNode c : n.children()) into(c, rules, out, depth + 1);
    }

    /** 要素に当たる規則の宣言と {@code style} 属性の宣言（カスケード順に上書き。{@code !important} は取り除く）。 */
    private static Map<String, String> declarations(HtmlNode el, List<StyleSheet.StyleRule> rules) {
        Map<String, String> out = new LinkedHashMap<>();
        for (StyleSheet.StyleRule r : rules) {
            if (!SelectorMatcher.matches(r.parsedSelector(), el)) continue;
            for (Map.Entry<String, String> d : r.properties.entrySet()) {
                put(out, d.getKey(), d.getValue());
            }
        }
        String style = el.getAttribute("style");
        if (style != null) {
            for (String decl : style.split(";")) {
                int colon = decl.indexOf(':');
                if (colon > 0) put(out, decl.substring(0, colon), decl.substring(colon + 1));
            }
        }
        return out;
    }

    private static void put(Map<String, String> out, String name, String value) {
        String k = name.trim();
        if (!k.startsWith("--")) k = k.toLowerCase(Locale.ROOT); // カスタムプロパティの名前は大文字と小文字を分ける
        String v = value.replace("!important", "").trim();
        if (v.isEmpty() || !SvgStyle.declarable(k)) return;
        out.remove(k); // 並びは勝った宣言の順（mask の短縮形とロングハンドは後に書いた方が勝つ）
        out.put(k, v);
    }
}

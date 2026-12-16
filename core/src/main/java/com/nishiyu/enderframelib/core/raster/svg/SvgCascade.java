package com.nishiyu.enderframelib.core.raster.svg;

import com.nishiyu.enderframelib.core.css.SelectorMatcher;
import com.nishiyu.enderframelib.core.css.StyleSheet;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.NodeType;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 文書のスタイルシートの規則が SVG の要素へ与える提示属性と CSS だけのプロパティ（{@link SvgRenderer#CSS_ONLY}）の宣言（M8-8 ② で
 * {@link SvgRenderer} から分けた）。セレクタは生きた木の祖先まで照らすので、描く前（写すとき。{@link SvgSnapshot}）に 1 度だけ求め、描き手は求めた表だけを読む。
 */
final class SvgCascade {
    private static final int MAX_DEPTH = 32 * 4;

    private SvgCascade() { }

    /**
     * 木 {@code svg} の要素ごとの、規則の提示属性の宣言（節の同一性で引く表。宣言の無い要素は載せない）。{@code sheet} が null か使える規則が
     * 無ければ空。
     */
    static Map<HtmlNode, Map<String, String>> of(HtmlNode svg, StyleSheet sheet) {
        List<StyleSheet.StyleRule> rules = usableRules(sheet);
        if (rules.isEmpty()) return Map.of();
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
                if (SvgRenderer.declarable(k)) {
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

    /** 要素に当たる規則の提示属性の宣言（カスケード順に上書き。{@code !important} は取り除く）。 */
    private static Map<String, String> declarations(HtmlNode el, List<StyleSheet.StyleRule> rules) {
        Map<String, String> out = new LinkedHashMap<>();
        for (StyleSheet.StyleRule r : rules) {
            if (!SelectorMatcher.matches(r.parsedSelector(), el)) continue;
            for (Map.Entry<String, String> d : r.properties.entrySet()) {
                String k = d.getKey().toLowerCase(Locale.ROOT);
                if (!SvgRenderer.declarable(k)) continue;
                String v = d.getValue().replace("!important", "").trim();
                if (!v.isEmpty() && !v.contains("var(")) out.put(k, v);
            }
        }
        return out;
    }
}

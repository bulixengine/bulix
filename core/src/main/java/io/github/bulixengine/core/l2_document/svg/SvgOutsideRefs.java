package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * inline の {@code <svg>} の部分木が引く、部分木の外の文書の要素（BX-323B ②。{@link SvgSnapshot} の委譲）: {@code url(#id)}（{@code fill}・
 * {@code stroke}・{@code clip-path}・{@code mask}・{@code mask-image}。属性・{@code style} 属性・規則の宣言）と {@code href="#id"}（{@code <use>}・
 * 勾配の継承）で引く id のうち部分木に無いものを、文書の索引（{@link HtmlNode#getElementById}）で引く。引いた要素の中の参照もたどる。
 *
 * <p>何が壊れていたか: 描き手の id の表は {@code <svg>} の部分木だけだったので、隠した別の {@code <svg>} に置いた {@code <mask>}・{@code <clipPath>}・
 * 勾配・{@code <symbol>}（アイコンの束の {@code <use href="#icon">}）を引けず、マスク・切り抜き・塗りを無いものとして描いた（WPT
 * {@code mask-image-3i}）。</p>
 *
 * <p>引く先は SVG の要素の名前のものだけで、{@code <svg>} の祖先・子孫は引かない（祖先を写すと文書の大きな部分木を写す）。引く先は
 * {@link #MAX_TARGETS} まで。</p>
 */
final class SvgOutsideRefs {

    /** 1 つの {@code <svg>} が引く部分木の外の要素の数の上限。 */
    static final int MAX_TARGETS = 32;
    private static final int MAX_DEPTH = 128;
    /** 引く先にできる要素（HTML の要素を写さない）。 */
    private static final Set<String> TARGETS = Set.of("mask", "clippath", "lineargradient", "radialgradient", "pattern", "symbol", "g",
            "path", "rect", "circle", "ellipse", "line", "polyline", "polygon", "text", "use", "svg", "marker", "filter");
    private static final Pattern LOCAL_URL = Pattern.compile("url\\(\\s*['\"]?#([^'\")\\s]+)");

    /** 引いた要素（生きた木の節。文書の順ではなく引いた順）と、部分木の外を指した id（引けなかったものを含む）。 */
    record Result(List<HtmlNode> targets, List<String> ids) {
        static final Result NONE = new Result(List.of(), List.of());
    }

    private SvgOutsideRefs() {}

    /**
     * {@code live} の部分木の外を指す参照を解く。{@code declared} は規則の宣言の表（{@code live} の分が入っている。引いた要素の分をここへ足す）、
     * {@code sheet} は文書の作者のスタイルシート。
     */
    static Result of(HtmlNode live, Map<HtmlNode, Map<String, String>> declared, StyleSheet sheet) {
        Set<String> local = new HashSet<>();
        List<String> refs = new ArrayList<>();
        scan(live, declared, local, refs, 0);
        if (refs.isEmpty()) return Result.NONE;
        HtmlNode top = live;
        while (top.parent() != null) top = top.parent();
        List<HtmlNode> targets = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < refs.size(); i++) { // 引いた要素の参照が後ろに足される
            String id = refs.get(i);
            if (local.contains(id) || ids.contains(id)) continue;
            ids.add(id);
            if (targets.size() >= MAX_TARGETS) continue;
            HtmlNode t = top.getElementById(id);
            if (t == null || !TARGETS.contains(t.tag) || encloses(t, live) || encloses(live, t)) continue;
            declared.putAll(SvgCascade.of(t, sheet));
            targets.add(t);
            scan(t, declared, local, refs, 0);
        }
        return new Result(List.copyOf(targets), List.copyOf(ids));
    }

    /** 部分木 {@code n} の id を {@code local} へ、引く id を {@code refs} へ集める。 */
    private static void scan(HtmlNode n, Map<HtmlNode, Map<String, String>> declared, Set<String> local, List<String> refs, int depth) {
        if (depth > MAX_DEPTH || n.nodeType != NodeType.ELEMENT) return;
        for (int i = 0, c = n.attributeCount(); i < c; i++) {
            String name = n.attributeName(i), value = n.attributeValue(i);
            if (value == null) continue;
            if (name.equals("id")) {
                if (!value.isEmpty()) local.add(value);
            } else if ((name.equals("href") || name.equals("xlink:href")) && value.startsWith("#") && value.length() > 1) {
                refs.add(value.substring(1));
            } else {
                urls(value, refs);
            }
        }
        Map<String, String> rules = declared.get(n);
        if (rules != null) for (String v : rules.values()) urls(v, refs);
        for (HtmlNode c : n.children()) scan(c, declared, local, refs, depth + 1);
    }

    private static void urls(String value, List<String> refs) {
        if (value.indexOf('#') < 0) return;
        Matcher m = LOCAL_URL.matcher(value);
        while (m.find()) refs.add(m.group(1));
    }

    /** {@code outer} が {@code inner} か、その祖先か。 */
    private static boolean encloses(HtmlNode outer, HtmlNode inner) {
        for (HtmlNode cur = inner; cur != null; cur = cur.parent()) if (cur == outer) return true;
        return false;
    }
}

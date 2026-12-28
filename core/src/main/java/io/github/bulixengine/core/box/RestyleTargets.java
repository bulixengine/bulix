package io.github.bulixengine.core.box;

import io.github.bulixengine.core.css.MotionList;
import io.github.bulixengine.core.css.RuleChanges;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.dom.node.HtmlNode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 解き方の差し替え（{@link BoxTreeCompiler#restyleWith}: ビューポートの大きさ・DPR・シート）で解き直す要素（M8-14・M7-9）。挙げた要素は台帳の
 * {@code STYLE} と同じく「自身が変わった節」になり、継承する値が変われば子孫は継承の打ち切りの規則で解き直される。
 * <ul>
 *   <li>足された・消えた規則が当たる要素（{@link RuleChanges#elements}。{@code @media} の切り替わりを含む）。</li>
 *   <li>大きさが変わったなら、前回の算出値がビューポートの単位を使った要素（派生の事実 {@code StyleFacts.usesViewportUnits}）。大きさか DPR が
 *       変わったなら、それで候補を選ぶ置換要素（{@link ReplacedInput#dependsOnViewport}）。</li>
 *   <li>替わった {@code @keyframes} の名前を挙げる要素（スタイルは変わらず、補間だけが替わる）。</li>
 * </ul>
 * ルート要素は {@link BoxTreeCompiler} が必ず解き直す（{@code rem} の基準を新しい解き方に覚えさせる）。
 */
final class RestyleTargets {
    private static final BoxNode.Pseudo[] PSEUDOS = {BoxNode.Pseudo.BEFORE, BoxNode.Pseudo.AFTER, BoxNode.Pseudo.MARKER};

    private RestyleTargets() { }

    /** 解き方が {@code before} から {@code now} へ替わり、掛かる規則が {@code rules} だけ替わったときの要素。{@code root} は前回の箱の木。 */
    static List<HtmlNode> of(HtmlNode domRoot, BoxNode root, StyleSource before, StyleSource now, RuleChanges rules) {
        List<HtmlNode> out = new ArrayList<>();
        rules.elements(domRoot, out::add);
        boolean resized = before.viewportW() != now.viewportW() || before.viewportH() != now.viewportH();
        boolean rescaled = before.devicePixelRatio() != now.devicePixelRatio();
        if (resized || rescaled || !rules.keyframes().isEmpty()) styled(root, resized, resized || rescaled, rules.keyframes(), out);
        return out;
    }

    /** 前回の箱の木 {@code root} から、算出値がビューポートの単位か替わった {@code @keyframes} を使う要素と、候補を選び直す置換要素を挙げる。 */
    private static void styled(BoxNode root, boolean units, boolean candidates, Set<String> keyframes, List<HtmlNode> out) {
        ArrayDeque<BoxNode> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            BoxNode b = stack.pop();
            if (b.kind != BoxKind.TEXT && b.node != null && b.style != null
                    && (uses(b, units, keyframes) || candidates && ReplacedInput.dependsOnViewport(b.node))) {
                out.add(b.node.isPseudoNode() && b.node.parent() != null ? b.node.parent() : b.node);
            }
            BoxChildren kids = b.children;
            for (int c = 0, cn = kids.chunkCount(); c < cn; c++) {
                BoxChunk ch = kids.chunk(c);
                for (int i = 0, n = ch.size(); i < n; i++) stack.push(ch.get(i));
            }
        }
    }

    /** 要素か、その疑似要素の箱（{@link BoxNode#flow} にあり {@code children} には無い。持ち主を解き直すと作り直される）が使うか。 */
    private static boolean uses(BoxNode b, boolean units, Set<String> keyframes) {
        if (uses(b.style, units, keyframes)) return true;
        for (BoxNode.Pseudo which : PSEUDOS) {
            BoxNode p = b.pseudoChild(which);
            if (p != null && uses(p.style, units, keyframes)) return true;
        }
        // 箱を作らず、持ち主の箱がスタイルだけを持つもの（M9-9A。以前は見ず、大きさが変わっても前の px のまま残った）
        return uses(b.firstLine(), units, keyframes) || uses(b.firstLetter(), units, keyframes) || uses(b.backdrop(), units, keyframes);
    }

    private static boolean uses(Style style, boolean units, Set<String> keyframes) {
        if (style == null) return false;
        if (units && style.facts.usesViewportUnits) return true;
        MotionList names = style.visual.animationName;
        return names != null && !keyframes.isEmpty() && names.namesAny(keyframes);
    }
}

package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.css.CounterStyles;
import com.nishiyu.enderframelib.core.css.CssSyntax;
import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 疑似要素 {@code ::before} / {@code ::after} の箱（Engine v3 M2b-1。計画書 §3.4.2-5）。DOM に疑似の節は作らず、
 * {@link BoxNode#pseudo} の種類と持ち主の節（{@link BoxNode#node}）の組で表す。中身は {@code content} を評価した文字の節 1 つ。
 *
 * <p>前回の同じ種類の疑似要素の箱があり、スタイル・種類・文字が同じなら前回の参照をそのまま返す（下流のキャッシュが当たる）。
 * {@code content} の評価（文字列・{@code attr()}・{@code counter()}・{@code counters()}）は旧 {@code BoxTreeBuilder.evaluateContent}
 * のアルゴリズムの移植。{@code open-quote} / {@code close-quote} / {@code no-open-quote} / {@code no-close-quote} は {@link Quotes}
 * （旧経路は何も出さない）。</p>
 */
final class PseudoBoxes {
    private PseudoBoxes() { }

    /** 疑似要素を作る要素か（置換要素・値を持つフォーム部品・空要素には作らない。CSS 2.2 §12.1）。 */
    static boolean capable(HtmlNode owner) {
        return owner.definition().pseudoElements();
    }

    /**
     * 疑似要素 1 つの箱（作らないなら null）。{@code prev} は前回の同じ種類の箱、{@code counters} はカウンタを使う文書でだけ非 null
     * （疑似要素自身のカウンタの宣言を当ててから {@code content} を評価する）。{@code viewportMoved} はビューポートの大きさが前回から
     * 変わったか（ビューポートの単位を使う疑似要素は前回の箱・レイアウトの入力の箱を使い回さない。{@code BoxTreeCompiler} と同じ）。
     * {@code item} は持ち主の箱が flex・grid のコンテナか（疑似要素は項目になり、外側の表示型がブロックになる。M7-4c）。{@code resolved} は
     * {@link StyleSource#pseudo} で解いた疑似要素のスタイル（箱を作らないなら null。始まりのスタイルは呼び手が補間の記録へ渡す。M9-4 ④）。
     */
    static BoxNode build(BoxNode.Pseudo which, HtmlNode owner, StyleSource.Resolved resolved, BoxNode prev, StyleSource styles, Counters counters,
                         CounterStyles counterStyles, boolean viewportMoved, boolean item) {
        if (resolved == null) return null;
        Style st = resolved.style();
        if (counters != null) counters.apply(owner, st, false);
        int[] qd = Quotes.depth(owner, which == BoxNode.Pseudo.AFTER, counters);
        String raw = evaluate(st.rare.content, owner, st, qd, counters, counterStyles);
        if (counters != null) counters.quoteDepth = qd[0]; // 文書順の深さを次の疑似要素へ
        BoxNode prevText = prev != null && prev.children.size() == 1 ? prev.children.get(0) : null;
        if (prev != null) st = st.shareEqualGroups(prev.style);
        BoxKind kind = BoxKind.of(owner, st, item);
        if (kind == BoxKind.NONE || kind == BoxKind.TEXT) return null;
        Style ts = styles.text(st);
        if (prevText != null) ts = ts.shareEqualGroups(prevText.style);
        String text = TextContent.of(raw, ts);
        if (prevText != null && prevText.text != null && prevText.text.equals(text)) text = prevText.text;
        boolean freshLayout = viewportMoved && st.facts.usesViewportUnits;
        if (!freshLayout && prev != null && prev.style == st && prev.kind == kind && prevText != null && prevText.style == ts
                && prevText.text == text && prev.sameIdentity(owner)) {
            return prev;
        }
        BoxNode tb = new BoxNode(owner, ts, BoxKind.TEXT, text, BoxChunk.EMPTY, which, null, null, BoxExtras.NONE,
                prevText != null ? prevText.layout : null);
        return new BoxNode(owner, st, kind, null, new BoxChunk(new BoxNode[]{tb}), which, null, null, BoxExtras.NONE,
                prev != null && !freshLayout ? prev.layout : null);
    }

    /**
     * {@code content} の値（文字列・{@code attr()}・{@code counter()}・{@code counters()}・引用符の語の並び）を評価する。{@code st} は
     * 疑似要素のスタイル（{@code quotes}）、{@code depth} は引用符の入れ子の深さ（{@link Quotes#depth}。評価で増減する）。
     * 値は字句の読み手（{@link CssSyntax}）のトークンで読む: 文字列のエスケープ（{@code \A}・{@code \627 } の 16 進と行継続。CSS Syntax 3
     * §4.3.5・§4.3.7）は字句の読み手が解く（以前は値を 1 字ずつ手で切り出し、{@code \} の次の 1 字をそのまま出していた）。
     * {@code /} の後ろの代替テキスト（CSS Generated Content 3 §1.1）は描かない。
     */
    static String evaluate(String content, HtmlNode owner, Style st, int[] depth, Counters counters, CounterStyles cs) {
        if (content == null) return "";
        StringBuilder out = new StringBuilder();
        for (ComponentValue v : CssSyntax.parseComponentValues(content)) {
            if (v instanceof CssSyntax.Function f) {
                out.append(function(f, owner, counters, cs));
                continue;
            }
            Token t = CssSyntax.tokenOf(v);
            if (t == null) continue;
            if (t.type() == Type.STRING) out.append(t.value());
            else if (t.type() == Type.IDENT) out.append(Quotes.keyword(t.value(), st, depth)); // open-quote などの語
            else if (t.isDelim('/')) break;
        }
        return out.toString();
    }

    private static String function(CssSyntax.Function f, HtmlNode owner, Counters counters, CounterStyles cs) {
        List<List<ComponentValue>> parts = CssSyntax.split(f.args(), Type.COMMA);
        String name = ident(parts.getFirst());
        return switch (f.name().toLowerCase(Locale.ROOT)) {
            case "attr" -> owner != null && name != null ? owner.getAttributeOr(name, "") : "";
            case "counter" -> name == null ? ""
                    : cs.representation(counters != null ? counters.value(name) : 0, parts.size() > 1 ? CssSyntax.serialize(parts.get(1)) : "decimal");
            case "counters" -> {
                Token sep = parts.size() > 1 ? CssSyntax.soleToken(parts.get(1)) : null;
                if (name == null || sep == null || sep.type() != Type.STRING) yield "";
                String style = parts.size() > 2 ? CssSyntax.serialize(parts.get(2)) : "decimal";
                List<String> formatted = new ArrayList<>();
                if (counters != null) for (int v : counters.values(name)) formatted.add(cs.representation(v, style));
                if (formatted.isEmpty()) formatted.add(cs.representation(0, style));
                yield String.join(sep.value(), formatted);
            }
            default -> "";
        };
    }

    /** 引数の頭の識別子（エスケープを解いた名前。{@code attr(foo type(<string>))} の型の部分は読まない）。無ければ null。 */
    private static String ident(List<ComponentValue> part) {
        Token t = part.isEmpty() ? null : CssSyntax.tokenOf(part.getFirst());
        return t != null && t.type() == Type.IDENT ? t.value() : null;
    }
}

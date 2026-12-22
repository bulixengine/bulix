package io.github.bulixengine.core;

import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.css.LengthResolver;
import io.github.bulixengine.core.dom.node.HtmlNode;
import java.util.List;
import java.util.function.Function;

/**
 * 型の参照で数える番人（{@link BoundaryGuards} の {@code dom-read}・{@code dom-tag}・{@code css-helper}）が、局所の名前・別名・メソッド参照・
 * 補助を通した読みを持ち主の型で数え、値の読みでない口を数えないことを確かめる見本（呼ばない）。節の番号と鍵も DOM の読みとして数える
 * （M9-3D。箱が写した値を読む）。
 */
final class BoundaryFixture {
    private BoundaryFixture() {}

    static List<Object> reads(HtmlNode n, org.w3c.dom.Element e) {
        HtmlNode alias = n;
        HtmlNode p = alias.parent();                                   // dom-read（局所の名前を通しても数える）
        String t = alias.tag;                                          // dom-tag
        boolean b = n.is(io.github.bulixengine.core.dom.element.ElementRole.BUTTON); // dom-tag（節から引く定義）
        Object d = n.definition().role();                              // dom-tag（同じ型の別のメンバー）。定義の欄の読みは数えない
        String k = alias.key() + n.paintHandle();                      // dom-read（節の鍵と番号。M9-3D で例外を外した）
        String a = e.getAttribute("title");                            // dom-read（org.w3c.dom の口）
        float o = LengthResolver.parseDim("1em", 0, 1, 1);             // css-helper
        String or = Style.or(null, "x");                               // 値の読みでない口（数えない）
        Function<HtmlNode, HtmlNode> f = HtmlNode::parent;             // 同じメンバー（1 つに数える）
        return List.of(p, b, d, k, a, o, or, f, t);
    }

    /** CSS の値を文字列から読み直す見本（{@code css-parse}）と、同じ綴りの別の型の口。 */
    static List<Object> parses(String v, String prefix, List<String> words, OutOfFlowLike r) {
        java.util.function.Function<String, String> trim = String::trim;   // メソッド参照も数える
        boolean p = v.startsWith(prefix);                                  // 語を変数に受けても数える
        float f = Float.parseFloat(v.split(" ")[0]);                       // 2 つ
        int at = v.indexOf('x');                                           // 字 1 つを探す（数えない）
        words.replaceAll(w -> w);                                          // 並びの口（数えない）
        return List.of(trim, p, f, at, r.matches("a"));                    // 自分の型の同じ名前（数えない）
    }

    interface OutOfFlowLike {
        boolean matches(String s);
    }
}

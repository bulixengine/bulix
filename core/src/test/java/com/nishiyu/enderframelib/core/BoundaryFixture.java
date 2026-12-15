package com.nishiyu.enderframelib.core;

import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.LengthResolver;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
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
        boolean b = n.is(com.nishiyu.enderframelib.core.dom.element.ElementRole.BUTTON); // dom-tag（節から引く定義）
        Object d = n.definition().role();                              // dom-tag（同じ型の別のメンバー）。定義の欄の読みは数えない
        String k = alias.key() + n.paintHandle();                      // dom-read（節の鍵と番号。M9-3D で例外を外した）
        String a = e.getAttribute("title");                            // dom-read（org.w3c.dom の口）
        float o = LengthResolver.parseDim("1em", 0, 1, 1);             // css-helper
        String or = Style.or(null, "x");                               // 値の読みでない口（数えない）
        Function<HtmlNode, HtmlNode> f = HtmlNode::parent;             // 同じメンバー（1 つに数える）
        return List.of(p, b, d, k, a, o, or, f, t);
    }
}

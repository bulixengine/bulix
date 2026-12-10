package com.nishiyu.enderframelib.core;

import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.TransformOrigin;
import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import java.util.List;
import java.util.function.Function;

/**
 * 型の参照で数える番人（{@link BoundaryGuards} の {@code dom-read}・{@code dom-tag}・{@code css-helper}）が、局所の名前・別名・メソッド参照・
 * 補助を通した読みを持ち主の型で数え、節の同一性の札と値の読みでない口を数えないことを確かめる見本（呼ばない）。
 */
final class BoundaryFixture {
    private BoundaryFixture() {}

    static List<Object> reads(HtmlNode n, org.w3c.dom.Element e) {
        HtmlNode alias = n;
        HtmlNode p = alias.parent();                                   // dom-read（局所の名前を通しても数える）
        String t = alias.tag;                                          // dom-tag
        boolean b = ElementTraits.isButton(t);                         // dom-tag
        String k = alias.key();                                        // 節の同一性の札（数えない）
        String a = e.getAttribute("title");                            // dom-read（org.w3c.dom の口）
        float o = TransformOrigin.fractions("top", 1, 1, 1, 1)[0];     // css-helper
        String or = Style.or(null, "x");                               // 値の読みでない口（数えない）
        Function<HtmlNode, HtmlNode> f = HtmlNode::parent;             // 同じメンバー（1 つに数える）
        return List.of(p, b, k, a, o, or, f);
    }
}

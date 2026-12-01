package com.nishiyu.enderframelib.core.layout.fragment;

import static org.junit.jupiter.api.Assertions.*;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.box.StyleSource;
import com.nishiyu.enderframelib.core.dom.node.HtmlElement;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * M5-10: 親の継承する値だけが変わった要素は、継承しない群を前回のまま使い、継承する群だけを作り直す（{@code Style#reinherit}）。
 * 判定は独立の面（同じ DOM を前回の木も記憶も無しで作った箱の木。{@code FrameOracle} と同じ考え方）との比較で、要素ごとの算出スタイルが
 * 値で等しく、断片木も同じであること。宣言は継承する値に依るもの（{@code em}・{@code rem}・{@code currentcolor}・相対の
 * {@code font-size}・{@code bolder}・{@code var()}・{@code inherit}・論理プロパティ・{@code match-parent}・補間）と依らないものを混ぜ、
 * 祖先の継承する値（色・書体・行の高さ・書字の向き・{@code --*}）を乱数で書き換える。
 */
class ReinheritOracleTest {

    private static final String[] DECLS = {
            "margin-left: 1em", "padding: 2px 3px", "width: 10rem", "border: 1px solid", "border-left: 2px solid red",
            "box-shadow: 0 0 2px currentcolor", "text-decoration: underline", "font-size: 80%", "font-size: 13px", "font-size: larger",
            "font-weight: bolder", "font-weight: 700", "color: #345", "color: currentcolor", "line-height: 150%", "line-height: 1.4",
            "letter-spacing: 0.1em", "outline: 1px solid currentcolor", "margin-inline-start: 4px", "padding-block-end: 1em",
            "text-align: match-parent", "width: inherit", "height: var(--h, 12px)", "--h: 20px", "transition: color 1s",
            "background: #eee", "display: inline-block", "text-indent: 2ch", "min-height: 1lh", "visibility: visible",
            "--w: 2em", "margin-top: var(--w, 3px)", "padding-left: var(--w)"};

    private static final String[] ANCESTOR = {"color: red", "color: blue", "font-size: 20px", "font-size: 12px", "line-height: 2",
            "writing-mode: vertical-rl", "direction: rtl", "--h: 30px", "font-weight: 300", "text-align: right", "width: 300px",
            "font-family: serif", "visibility: hidden"};

    private static String document(Random rnd) {
        StringBuilder sb = new StringBuilder("<html><head><style>");
        for (int k = 0; k < 6; k++) {
            sb.append(".c").append(k).append(" {");
            for (int j = 0, n = 1 + rnd.nextInt(3); j < n; j++) sb.append(DECLS[rnd.nextInt(DECLS.length)]).append("; ");
            sb.append("} ");
        }
        sb.append(".c2::before { content: 'x'; border: 1px solid; }</style></head><body><div id=\"a0\"><div id=\"a1\">");
        for (int i = 0; i < 24; i++) {
            sb.append("<div id=\"e").append(i).append("\" class=\"c").append(rnd.nextInt(6)).append('"');
            if (rnd.nextInt(4) == 0) sb.append(" style=\"").append(DECLS[rnd.nextInt(DECLS.length)]).append('"');
            sb.append(">t").append(i);
            if (rnd.nextBoolean()) sb.append("<span class=\"c").append(rnd.nextInt(6)).append("\">s</span>");
            sb.append("</div>");
        }
        return sb.append("</div></div></body></html>").toString();
    }

    private static BoxNode scratchBoxes(SpikeView v) {
        FragmentPipeline p = new FragmentPipeline(new StyleSource(v.doc.sheet, v.state, null, v.vw, v.vh), new LayoutSession(FontResolver.FALLBACK));
        p.frame(v.doc.root, null, v.vw, v.vh);
        return p.boxRoot();
    }

    private static void compare(BoxNode inc, BoxNode fresh, String path, List<String> bad) {
        if (inc == null || fresh == null) {
            if (inc != fresh) bad.add(path + ": 片方だけに箱がある");
            return;
        }
        if (inc.node != fresh.node) {
            bad.add(path + ": 節が違う");
            return;
        }
        if (!inc.computed.equals(fresh.computed)) {
            bad.add(path + " " + inc.node + ": 算出スタイルが違う " + diff(inc, fresh));
        }
        for (BoxNode.Pseudo which : List.of(BoxNode.Pseudo.BEFORE, BoxNode.Pseudo.AFTER)) {
            compare(inc.pseudoChild(which), fresh.pseudoChild(which), path + "::" + which, bad);
        }
        int n = Math.min(inc.children.size(), fresh.children.size());
        if (inc.children.size() != fresh.children.size()) bad.add(path + ": 子の数が違う");
        for (int i = 0; i < n; i++) compare(inc.children.get(i), fresh.children.get(i), path + "/" + i, bad);
    }

    private static String diff(BoxNode a, BoxNode b) {
        List<String> out = new ArrayList<>();
        a.computed.toCssMap().forEach((k, v) -> {
            if (!v.equals(b.computed.cssProperty(k))) out.add(k + "=" + v + " / " + b.computed.cssProperty(k));
        });
        return out.toString();
    }

    @Test
    void reinheritedStylesEqualStylesBuiltFromScratch() {
        Random rnd = new Random(20261202);
        int reinherited = 0, rounds = 0;
        for (int doc = 0; doc < 60; doc++) {
            SpikeView v = new SpikeView(document(rnd), 800, 600);
            v.frame();
            for (int step = 0; step < 6; step++) {
                HtmlElement target = (HtmlElement) v.byId(rnd.nextBoolean() ? "a0" : "a1");
                StringBuilder style = new StringBuilder();
                for (int j = 0, n = 1 + rnd.nextInt(2); j < n; j++) style.append(ANCESTOR[rnd.nextInt(ANCESTOR.length)]).append("; ");
                target.setAttribute("style", style.toString());
                if (rnd.nextInt(5) == 0) { // 子孫の宣言を書き換えた節も混ぜる（その節は全部を解く）
                    HtmlNode e = v.byId("e" + rnd.nextInt(24));
                    ((HtmlElement) e).setAttribute("class", "c" + rnd.nextInt(6));
                }
                LayoutFragment incremental = v.frame();
                reinherited += v.compiler.stats().reinherited();
                rounds++;
                List<String> bad = new ArrayList<>();
                compare(v.boxRoot, scratchBoxes(v), "", bad);
                assertEquals(List.of(), bad, "文書 " + doc + " 手 " + step + " " + style);
                assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(incremental), "断片木 文書 " + doc + " 手 " + step);
            }
        }
        assertTrue(reinherited > rounds * 3, "継承し直しの経路を通っていない: " + reinherited + " / " + rounds + " 手");
    }
}

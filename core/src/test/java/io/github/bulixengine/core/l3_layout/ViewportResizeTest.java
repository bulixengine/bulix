package io.github.bulixengine.core.l3_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ビューポートの大きさの変化（BX-176。{@link FragmentPipeline#restyleWith}）: 全ての要素を解き直すが、箱の木は前回と照合して値が同じ箱を前回の
 * 参照のまま使い、整形は前回の断片木をキャッシュにする。結果は同じ大きさでゼロから組んだものと一致する（{@code vw}・メディアクエリ・
 * 割合の幅を含む）。
 */
class ViewportResizeTest {
    private static final String DOC = "<html><head><style>body{margin:0;font:14px sans-serif} .fix{width:120px;height:30px}"
            + " .rel{width:50%} .vw{font-size:3vw} @media (max-width:500px){.mq{color:red;padding:8px}}"
            + " .side{position:absolute;right:0;top:0;width:10vw;height:20px}</style></head><body>"
            + "<div id=fix class=fix>fixed <b>bold</b></div><div id=rel class=rel>relative width text that wraps around</div>"
            + "<p id=vw class=vw>viewport font</p><div id=mq class=mq>media</div><div id=side class=side></div>"
            + "<ul id=list>" + items(30) + "</ul></body></html>";

    private static String items(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= n; i++) sb.append("<li id=li").append(i).append(">item ").append(i).append("</li>");
        return sb.toString();
    }

    @Test
    void resizeRestylesIncrementallyAndMatchesAFreshBuild() {
        int h = 480;
        Document doc = DocumentLoader.parseDocument(DOC, null, 640, h);
        InteractionState state = new InteractionState();
        ((HtmlDocument) doc.root).setInteractionState(state);
        FragmentPipeline p = new FragmentPipeline(new StyleSource(doc.sheet, state, null, 640, h, FontResolver.FALLBACK), FormattingEngines.session(FontResolver.FALLBACK));
        state.changeLedger().freeze();
        p.frame(doc.root, state.changeLedger(), 640, h);
        BoxNode fixBefore = boxOf(p.boxRoot(), "fix");
        BoxNode li7Before = boxOf(p.boxRoot(), "li7");
        for (int w : new int[]{480, 400, 640, 700, 700, 300}) {
            boolean rulesChanged = doc.sheet.updateMediaEnvironment(doc.sheet.mediaEnvironment().withSize(w, h)); // EngineView.recomputeLayout と同じ
            p.restyleWith(new StyleSource(doc.sheet, state, null, w, h, FontResolver.FALLBACK));
            state.changeLedger().freeze();
            LayoutFragment inc = p.frame(doc.root, state.changeLedger(), w, h);
            assertFalse(p.compiler().stats().full(), "w=" + w + " は前回の木と照合する");
            int restyled = p.compiler().stats().restyled();
            // ビューポートに依る要素（vw の 2 つ・ルート要素）と、@media が替わったなら替わった規則が当たる要素（.mq）だけ（BX-370。以前は全ての要素）
            assertTrue(restyled <= (rulesChanged ? 8 : 6), "w=" + w + ": " + p.compiler().stats());
            LayoutFragment fresh = new FragmentPipeline(new StyleSource(doc.sheet, state, null, w, h, FontResolver.FALLBACK), FormattingEngines.session(FontResolver.FALLBACK))
                    .frame(doc.root, null, w, h);
            assertEquals(SpikeView.dump(fresh), SpikeView.dump(inc), "w=" + w);
        }
        assertSame(fixBefore, boxOf(p.boxRoot(), "fix"), "ビューポートに依らない箱は前回の参照");
        assertSame(li7Before, boxOf(p.boxRoot(), "li7"), "ビューポートに依らない箱は前回の参照");
        int restyled = p.compiler().stats().restyled();
        state.changeLedger().freeze();
        p.frame(doc.root, state.changeLedger(), 700, h);
        assertTrue(p.compiler().stats().restyled() < restyled, "大きさが変わらなければ解き直さない: " + p.compiler().stats());
    }

    /**
     * 幅の決まった親の中の {@code vw} の箱と疑似要素（夜間の差分ファズ cards の種 21793001・21793023）: 算出値は {@code 50vw} の文字のままで
     * 前回と等しく、親の制約も同じなので、箱（レイアウトの入力の箱）が前回の参照のままだと整形の記憶が当たり、前の大きさの幅が残っていた。
     * ビューポートの大きさは記憶の鍵（箱の {@code ==} と {@code ConstraintSpace}）に無いので、大きさが変わったらビューポートの単位を使う箱は
     * 前回の入力の箱を使い回さない。
     */
    @Test
    void viewportUnitsInsideAFixedWidthParentFollowTheResize() {
        String html = "<html><head><style>body{margin:0;font:14px sans-serif} .t{width:100px} .b{width:50vw;padding:6px}"
                + " .p::before{content:'x';display:block;width:20vw} .k{width:60px}</style></head><body>"
                + "<div class=t><div id=b class=b>wide</div></div>"
                + "<div class=t><div class=k><div class=p id=p>pseudo</div></div></div></body></html>";
        int h = 300;
        Document doc = DocumentLoader.parseDocument(html, null, 320, h);
        InteractionState state = new InteractionState();
        ((HtmlDocument) doc.root).setInteractionState(state);
        FragmentPipeline p = new FragmentPipeline(new StyleSource(doc.sheet, state, null, 320, h, FontResolver.FALLBACK), FormattingEngines.session(FontResolver.FALLBACK));
        state.changeLedger().freeze();
        p.frame(doc.root, state.changeLedger(), 320, h);
        for (int w : new int[]{400, 320, 500, 500, 260}) {
            doc.sheet.updateMediaEnvironment(doc.sheet.mediaEnvironment().withSize(w, h));
            p.restyleWith(new StyleSource(doc.sheet, state, null, w, h, FontResolver.FALLBACK));
            state.changeLedger().freeze();
            LayoutFragment inc = p.frame(doc.root, state.changeLedger(), w, h);
            LayoutFragment fresh = new FragmentPipeline(new StyleSource(doc.sheet, state, null, w, h, FontResolver.FALLBACK), FormattingEngines.session(FontResolver.FALLBACK))
                    .frame(doc.root, null, w, h);
            assertEquals(SpikeView.dump(fresh), SpikeView.dump(inc), "w=" + w);
        }
    }

    /**
     * 算出値の px が同じでも、ビューポートに依る宣言に替わったら、次の大きさの変化に付いていく（BX-399A）: {@code 200px} と、幅 400 での
     * {@code 50vw} は同じ算出値なので、前回のスタイルへ寄せるときに「ビューポートに依る」印まで前回の値に戻すと、箱が古い大きさのまま残る。
     */
    @Test
    void aViewportDeclarationWithTheSamePxValueFollowsTheNextResize() {
        String html = "<html><head><style>body{margin:0;font:16px sans-serif} .t{width:900px}"
                + " .box{width:200px} .box.on{width:50vw} .be::before{content:'x';display:block;width:200px} .be.on::before{width:50vw}"
                + " .li{list-style:decimal inside} .li::marker{font-size:20px} .li.on::marker{font-size:5vw}"
                + " .fl::first-line{font-size:20px} .fl.on::first-line{font-size:5vw}"
                + " .fc::first-letter{font-size:20px} .fc.on::first-letter{font-size:5vw}</style></head><body>"
                + "<div class=t><div class=box>box</div><div class=be>before</div><div class=li style='display:list-item'>marker</div>"
                + "<div class=fl>line</div><div class=fc>letter</div></div></body></html>";
        int h = 300;
        for (String selector : new String[]{"box", "be", "li", "fl", "fc"}) { // 1 つずつ（ほかの要素の解き直しに助けられない）
            StringBuilder one = new StringBuilder(html.substring(0, html.indexOf("<div class=box>")));
            String body = html.substring(html.indexOf("<div class=box>"));
            int at = body.indexOf("<div class=" + selector);
            one.append(body, at, body.indexOf("</div>", at) + 6).insert(one.indexOf("<div class=" + selector) + 5, "id=x ").append("</div></body></html>");
            Document doc = DocumentLoader.parseDocument(one.toString(), null, 400, h);
            InteractionState state = new InteractionState();
            ((HtmlDocument) doc.root).setInteractionState(state);
            FragmentPipeline p = new FragmentPipeline(new StyleSource(doc.sheet, state, null, 400, h, FontResolver.FALLBACK), FormattingEngines.session(FontResolver.FALLBACK));
            state.changeLedger().freeze();
            p.frame(doc.root, state.changeLedger(), 400, h);
            ((io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement) boxOf(p.boxRoot(), "x").node).setAttribute("class", selector + " on"); // 同じ px のまま、vw の宣言へ
            state.changeLedger().freeze();
            p.frame(doc.root, state.changeLedger(), 400, h);
            for (int w : new int[]{600, 300}) {
                doc.sheet.updateMediaEnvironment(doc.sheet.mediaEnvironment().withSize(w, h));
                p.restyleWith(new StyleSource(doc.sheet, state, null, w, h, FontResolver.FALLBACK));
                state.changeLedger().freeze();
                LayoutFragment inc = p.frame(doc.root, state.changeLedger(), w, h);
                LayoutFragment fresh = new FragmentPipeline(new StyleSource(doc.sheet, state, null, w, h, FontResolver.FALLBACK), FormattingEngines.session(FontResolver.FALLBACK))
                        .frame(doc.root, null, w, h);
                assertEquals(SpikeView.dump(fresh), SpikeView.dump(inc), selector + " w=" + w);
            }
        }
    }

    /**
     * 同じ規則の兄弟は、大きさが変わって解き直した後も 1 つのスタイルを分け合い、その子も分け合う（BX-399A）: 前回の値へ寄せるときに要素ごとの
     * 実体を作ると、子の共有の鍵（親のスタイルの {@code ==}）が外れ、{@code vw} を使う行の数だけ算出をやり直す（1,000 行で確保 +73%）。
     */
    @Test
    void rowsWithTheSameRulesKeepSharingOneStyleAcrossAResize() {
        String html = "<html><head><style>body{margin:0;font:14px sans-serif} .r{width:50vw;padding:1vw} .r span{font-size:2vw}</style></head><body>"
                + "<div class=r id=a>one <span id=as>x</span></div><div class=r id=b>two <span id=bs>x</span></div></body></html>";
        int h = 300;
        Document doc = DocumentLoader.parseDocument(html, null, 400, h);
        InteractionState state = new InteractionState();
        ((HtmlDocument) doc.root).setInteractionState(state);
        FragmentPipeline p = new FragmentPipeline(new StyleSource(doc.sheet, state, null, 400, h, FontResolver.FALLBACK), FormattingEngines.session(FontResolver.FALLBACK));
        for (int w : new int[]{400, 401, 400, 600}) {
            doc.sheet.updateMediaEnvironment(doc.sheet.mediaEnvironment().withSize(w, h));
            p.restyleWith(new StyleSource(doc.sheet, state, null, w, h, FontResolver.FALLBACK));
            state.changeLedger().freeze();
            p.frame(doc.root, state.changeLedger(), w, h);
            assertSame(boxOf(p.boxRoot(), "a").style, boxOf(p.boxRoot(), "b").style, "行 w=" + w);
            assertSame(boxOf(p.boxRoot(), "as").style, boxOf(p.boxRoot(), "bs").style, "行の中の要素 w=" + w);
        }
    }

    private static BoxNode boxOf(BoxNode b, String id) {
        if (b.node != null && id.equals(b.node.getAttribute("id"))) return b;
        for (int i = 0; i < b.children.size(); i++) {
            BoxNode hit = boxOf(b.children.get(i), id);
            if (hit != null) return hit;
        }
        return null;
    }
}

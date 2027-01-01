package io.github.bulixengine.whole_page.box_layout;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Anchor Positioning（anchor-name / position-anchor / anchor()）。 */
public class AnchorPositioningTest {

    private static final int W = 400, H = 300;
    private static final String CSS = "<style>body{margin:0} #a{position:absolute;left:100px;top:50px;width:80px;height:30px;anchor-name:--a}"
            + " #t{position:absolute;width:40px;height:20px}</style>";

    private static TestBoxes.Box layout(String html) {
        Document doc = DocumentLoader.parseDocument(CSS + html, "", W, H);
        return TestBoxes.root(FrameRender.document(doc, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
    }

    private static TestBoxes.Box find(TestBoxes.Box box, String id) {
        if (box.node != null && id.equals(box.node.getAttribute("id"))) return box;
        for (TestBoxes.Box c : TestBoxes.elements(box)) {
            TestBoxes.Box h = find(c, id);
            if (h != null) return h;
        }
        return null;
    }

    @Test
    public void positionTryFlipBlockAvoidsBottomOverflow() {
        TestBoxes.Box root = layout(
                "<style>#a{left:100px;top:265px;width:80px;height:25px}</style>"
                + "<div id=a></div>"
                + "<div id=t style='position-anchor:--a;height:30px;margin-top:4px;top:anchor(bottom);left:anchor(left);position-try-fallbacks:flip-block'></div>");
        TestBoxes.Box t = find(root, "t");
        assertEquals(100, t.x(), 0.5f);
        assertEquals(265 - 4 - 30, t.y(), 0.5f);
        assertEquals(0, t.mT(), 0.5f);
        assertEquals(4, t.mB(), 0.5f);
    }

    /** 候補で入れ替えた余白は、アンカーが動いて候補が変わったフレームでも、変わった候補の余白になる（前回の節を使い回さない。G8）。 */
    @Test
    public void flippedMarginsFollowTheChosenFallbackAcrossFrames() {
        String html = CSS + "<div id=a style='top:265px'></div>"
                + "<div id=t style='position-anchor:--a;height:30px;margin-top:4px;top:anchor(bottom);left:anchor(left);"
                + "position-try-fallbacks:flip-block'></div>";
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            var a = ((HtmlDocument) v.root().nodeDocument()).getElementById("a");
            float[][] expect = {{0, 4}, {4, 0}, {0, 4}}; // 下にはみ出す（上へ反転）→ 収まる → はみ出す
            String[] tops = {"265px", "20px", "265px"};
            for (int i = 0; i < tops.length; i++) {
                a.setAttribute("style", "top:" + tops[i]);
                v.ui().flushInvalidation();
                TestBoxes.Box t = find(TestBoxes.root(v.ui()), "t");
                assertEquals(expect[i][0], t.mT(), 0.5f, "frame " + i + " margin-top");
                assertEquals(expect[i][1], t.mB(), 0.5f, "frame " + i + " margin-bottom");
            }
        }
    }

    @Test
    public void atPositionTryRuleWithShorthandAndInvalidFallbackSkipped() {
        TestBoxes.Box root = layout(
                "<style>"
                + "@position-try --bad { top: 290px; left: 0; }"
                + "@position-try --good { inset: auto; bottom: anchor(top); right: anchor(right); width: 70px; margin-bottom: 5px; width: 70px !important; background-color: red; }"
                + "#a{left:100px;top:265px;width:80px;height:25px}"
                + "</style>"
                + "<div id=a></div>"
                + "<div id=t style='position-anchor:--a;top:anchor(bottom);left:anchor(left);position-try-fallbacks:--undefined, --bad, --good'>"
                + "<div id=c style='width:100%;height:10px'></div>"
                + "</div>");
        TestBoxes.Box t = find(root, "t");
        assertEquals(180 - 70, t.x(), 0.5f);
        assertEquals(265 - 20 - 5, t.y(), 0.5f);
        assertEquals(70, t.w(), 0.5f);
        assertEquals(70, find(root, "c").w(), 0.5f);
        assertNotEquals("red", t.style().get("background-color"));
    }

    @Test
    public void positionTryFlipsOnScrollReposition() {
        Document doc = DocumentLoader.parseDocument(
                "<style>body{margin:0}"
                + " #sc{width:400px;height:200px;overflow-y:auto}"
                + " #spacer{height:150px}"
                + " #a{width:80px;height:30px;anchor-name:--a}"
                + " #t{position:fixed;width:60px;height:40px;position-anchor:--a;top:anchor(bottom);left:anchor(left);position-try-fallbacks:flip-block}"
                + "</style>"
                + "<div id=sc><div id=spacer></div><div id=a></div><div style='height:300px'></div></div>"
                + "<div id=t></div>", "", W, H);
        ScrollState scroll = new ScrollState();
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, W, H, Map.of(), scroll, FontResolver.FALLBACK, null).scene(), scroll, W, H);
        // スクロール前: #a は y=150..180、#t は下 (y=180..220) で 300px 以内に収まる
        assertEquals(180, find(root, "t").y(), 0.5f);

        // スクロールして #a が下端付近に動いた場合（実際には下スクロールで #a は上へ行くので、#spacer を 250px にして初期状態では下にはみ出し、スクロール後に下に収まる逆向きで検証）
        Document doc2 = DocumentLoader.parseDocument(
                "<style>body{margin:0}"
                + " #sc{width:400px;height:300px;overflow-y:auto}"
                + " #spacer{height:250px}"
                + " #a{width:80px;height:30px;anchor-name:--a}"
                + " #t{position:fixed;width:60px;height:40px;position-anchor:--a;top:anchor(bottom);left:anchor(left);position-try-fallbacks:flip-block}"
                + "</style>"
                + "<div id=sc><div id=spacer></div><div id=a></div><div style='height:300px'></div></div>"
                + "<div id=t></div>", "", W, H);
        ScrollState scroll2 = new ScrollState();
        TestBoxes.Box root2 = TestBoxes.root(FrameRender.document(doc2, W, H, Map.of(), scroll2, FontResolver.FALLBACK, null).scene(), scroll2, W, H);
        // 初期: #a は y=250..280 → 下 (280..320) ははみ出すため上 (250 - 40 = 210) に反転
        assertEquals(210, find(root2, "t").y(), 0.5f);
        // スクロール後: #a は y=150..180 → 下 (180..220) が収まるので下へ戻る
        scroll2.setScroll(find(root2, "sc").node, 0, 100);
        root2 = TestBoxes.root(FrameRender.document(doc2, W, H, Map.of(), scroll2, FontResolver.FALLBACK, null).scene(), scroll2, W, H);
        assertEquals(180, find(root2, "t").y(), 0.5f);
    }
}

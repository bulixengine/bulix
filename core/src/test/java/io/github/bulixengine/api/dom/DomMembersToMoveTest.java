package io.github.bulixengine.api.dom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.WebViewSurface;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 公開の DOM の型にあり、M6f-1 の台帳（{@code public-api-migration.txt}）で別の型・面へ移す、または消すと決めたメンバーの今の動作。
 * 公開の面（{@link BulixEngine} の面と {@link Document}）だけで書く。移す段（M6f-3A・M6f-4）では、移した先の入口でこの試験を書き直し、
 * 旧い入口と一緒にこの試験の該当の項目を消す。
 */
class DomMembersToMoveTest {
    private static final String PAGE = """
            <html><body style="margin:0">
            <div id="box" style="margin:5px;border:3px solid black;padding:7px;width:100px;height:40px"></div>
            <div id="clip" style="overflow:hidden;width:100px;height:50px">
              <div id="inner" style="margin-top:30px;height:200px"></div>
            </div>
            <form id="form"><input id="need" required><input id="off" required disabled></form>
            </body></html>""";

    private static WebViewSurface surface() {
        return BulixEngine.html(PAGE).size(200, 300).build();
    }

    /** {@code getContentRect} は内容の箱（padding box の左上が原点。ResizeObserver の contentRect）。移す先は inspect（M6f-4）。 */
    @Test
    void contentRectIsTheContentBoxFromThePaddingOrigin() {
        try (WebViewSurface s = surface()) {
            s.frame(0, true);
            DOMRect r = s.dom().getElementById("box").getContentRect();
            assertNotNull(r, "レイアウトした要素");
            assertEquals(7, r.x(), 0.01);
            assertEquals(7, r.y(), 0.01);
            assertEquals(100, r.width(), 0.01);
            assertEquals(40, r.height(), 0.01);
        }
    }

    /** {@code getVisibleClientRect} は切り取る祖先で切った見えている部分（IntersectionObserver が読む）。移す先は inspect（M6f-4）。 */
    @Test
    void visibleClientRectIsClippedByTheOverflowAncestor() {
        try (WebViewSurface s = surface()) {
            s.frame(0, true);
            Element inner = s.dom().getElementById("inner");
            DOMRect whole = inner.getBoundingClientRect();
            DOMRect seen = inner.getVisibleClientRect(null);
            assertEquals(200, whole.height(), 0.5);
            assertEquals(20, seen.height(), 0.5, "50px の箱の 30px の下から見える 20px");
            assertEquals(whole.y(), seen.y(), 0.5);
        }
    }

    /** 内部の購読口 {@code LayoutObserver} は確定のたびに呼ばれ、外せば呼ばれない。消して標準の観測者に置き換える（M6f-3A）。 */
    @Test
    void layoutObserverRunsAfterEachLayoutUntilRemoved() {
        try (WebViewSurface s = surface()) {
            Document doc = s.dom();
            List<String> calls = new ArrayList<>();
            Document.LayoutObserver observer = () -> calls.add("layout");
            doc.addLayoutObserver(observer);
            s.frame(0, true);
            int afterFirst = calls.size();
            assertTrue(afterFirst > 0, "初めの確定で呼ばれる");
            doc.removeLayoutObserver(observer);
            doc.getElementById("box").getStyle().setProperty("width", "150px");
            s.frame(16, true);
            assertEquals(afterFirst, calls.size(), "外した後は呼ばれない");
        }
    }

    /** 実装を差し込む可変の static（{@code MutationObserver.Factory}）はエンジンが起動時に入れる。M6f-3A で消す（プロセスに 1 つの口）。 */
    @Test
    void mutationObserverFactoryIsInstalledByTheEngine() {
        try (WebViewSurface s = surface()) {
            assertNotNull(MutationObserver.Factory.provider, "エンジンが実装を差し込む");
            assertNotNull(MutationObserver.create((records, observer) -> {}), "公開の生成はその口を通る");
        }
    }

    /** 制約の検証の参加と報告（{@code willValidate}・{@code reportValidity}）。M6f-3A でフォームの部品の型へ移す。 */
    @Test
    void reportValidityFiresInvalidAndFocusesTheFirstProblem() {
        try (WebViewSurface s = surface()) {
            Document doc = s.dom();
            Element need = doc.getElementById("need");
            Element off = doc.getElementById("off");
            List<String> log = new ArrayList<>();
            need.addEventListener("invalid", e -> log.add("invalid"));
            s.frame(0, true);
            assertTrue(need.isWillValidate());
            assertFalse(off.isWillValidate(), "無効にした部品は検証に参加しない");
            assertFalse(need.reportValidity());
            assertEquals(List.of("invalid"), log);
            assertSame(need, doc.getActiveElement(), "報告で問題の部品にフォーカスが移る");
            need.setAttribute("value", "ok");
            assertTrue(need.reportValidity());
            assertEquals(List.of("invalid"), log, "満たせば invalid は出ない");
        }
    }
}

package io.github.bulixengine.whole_page.dom_and_style_changes;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.observer.ResizeObserverEntry;
import io.github.bulixengine.api.observer.IntersectionObserverEntry;
import io.github.bulixengine.api.observer.MutationObserverInit;
import io.github.bulixengine.api.observer.MutationRecord;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.observer.MutationObserver;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 監視の知らせが動きの無い頁でも届く: MutationObserver は変更の後（同期でなく、次の描画の前）に記録を渡し、IntersectionObserver と
 * ResizeObserver は監視を始めた最初の 1 回を、レイアウトが変わらなくても知らせる（DOM Standard §4.3・Intersection Observer §3.2.5・
 * Resize Observer §3.4）。スクロールだけのフレーム（シーンを組み直さない）でも交差の変化を知らせる。
 */
class ObserverDeliveryTest {
    private static final String PAGE = """
            <html><head><style>
            html, body { margin: 0; }
            #box { width: 200px; height: 100px; }
            #sc { position: absolute; left: 0; top: 200px; width: 300px; height: 100px; overflow: auto; }
            #spacer { height: 400px; }
            #deep { height: 20px; }
            #off { position: absolute; left: 0; top: 2000px; width: 10px; height: 10px; }
            </style></head><body>
            <div id="box"></div>
            <div id="sc"><div id="spacer"></div><div id="deep"></div></div>
            <div id="off"></div>
            </body></html>""";

    private StandaloneHost view;
    private SoftwareRenderBackend cpu;
    private Clock.Manual clock;
    private Document doc;

    @BeforeEach
    void open() {
        view = new StandaloneHost(PAGE, 800, 600);
        cpu = new SoftwareRenderBackend(800, 600, 1f);
        clock = new Clock.Manual(1_000_000_000L);
        view.clock(clock);
        doc = view.document();
        run(5);
    }

    @AfterEach
    void close() {
        cpu.close();
        view.close();
    }

    @Test
    void mutationRecordsReachTheCallbackAfterTheChange() {
        Element box = doc.getElementById("box");
        List<MutationRecord> seen = new ArrayList<>();
        MutationObserver mo = doc.getDefaultView().newMutationObserver((records, o) -> {
            seen.addAll(records);
            if (box.getAttribute("data-echo") == null) box.setAttribute("data-echo", "1"); // 知らせの中の変更も次の回で届く
        });
        mo.observe(box, MutationObserverInit.builder().attributes(true).attributeOldValue(true).build());
        box.setAttribute("title", "t1");
        box.setAttribute("title", "t2");
        assertTrue(seen.isEmpty(), "変更の中では呼ばない");
        assertTrue(view.needsFrame(), "渡す記録があればフレームを求める");
        run(2);
        assertEquals(3, seen.size(), "title 2 回と、知らせの中で足した data-echo");
        assertEquals("t1", seen.get(1).getOldValue());
        assertEquals("data-echo", seen.get(2).getAttributeName());
        mo.disconnect();
    }

    @Test
    void observersReportTheirFirstObservationOnAStaticPage() {
        List<IntersectionObserverEntry> io = new ArrayList<>();
        doc.getDefaultView().newIntersectionObserver((entries, o) -> io.addAll(entries)).observe(doc.getElementById("off"));
        List<ResizeObserverEntry> ro = new ArrayList<>();
        doc.getDefaultView().newResizeObserver((entries, o) -> ro.addAll(entries)).observe(doc.getElementById("box"));
        assertTrue(view.needsFrame(), "最初の知らせのためにフレームを求める");
        run(2);
        assertEquals(1, io.size(), "見えていない要素も最初に 1 回知らせる");
        assertFalse(io.getFirst().isIntersecting());
        assertEquals(1, ro.size());
        assertEquals(200, ro.getFirst().getContentRect().getWidth());
        run(3);
        assertEquals(1, io.size(), "変わらなければ二度は知らせない");
        assertEquals(1, ro.size());
    }

    @Test
    void scrollingAloneReportsTheNewIntersection() {
        List<IntersectionObserverEntry> io = new ArrayList<>();
        doc.getDefaultView().newIntersectionObserver((entries, o) -> io.addAll(entries)).observe(doc.getElementById("deep"));
        run(2);
        assertFalse(io.getLast().isIntersecting(), "最初は箱の下に隠れている");
        doc.getElementById("sc").setScrollTop(380);
        run(2);
        assertTrue(io.getLast().isIntersecting(), "スクロールで見えた: " + io.size() + " 件");
    }

    private void run(int frames) {
        for (int i = 0; i < frames; i++) {
            clock.advanceMillis(16);
            view.frame(clock.millis(), cpu, false);
        }
    }
}

package io.github.bulixengine.web.documents_and_elements;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.HTMLFormElement;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.IntersectionObserverEntry;
import io.github.bulixengine.web.MutationObserver;
import io.github.bulixengine.web.MutationObserverInit;
import io.github.bulixengine.web.MutationRecord;
import io.github.bulixengine.web.ResizeObserver;
import io.github.bulixengine.web.Window;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-359 の台帳で別の型へ移すと決めた DOM のメンバーの、移した先（BX-361A）での動作。旧い入口（{@code Element#getContentRect}・
 * {@code getVisibleClientRect}・{@code Document.LayoutObserver}・{@code MutationObserver.Factory}・{@code Element} の制約の検証）は消した。
 * 公開の面（{@link View#window()} と Web IDL の型）だけで書く。
 */
class MovedMemberHomesTest {
    private static final String PAGE = """
            <html><body style="margin:0">
            <div id="box" style="margin:5px;border:3px solid black;padding:7px;width:100px;height:40px"></div>
            <div id="clip" style="overflow:hidden;width:100px;height:50px">
              <div id="inner" style="margin-top:30px;height:200px"></div>
            </div>
            <form id="form"><input id="need" required><input id="off" required disabled></form>
            </body></html>""";

    private static View surface() {
        return BulixEngine.html(PAGE).size(200, 300).build();
    }

    /** 内容の箱（padding box の左上が原点）は ResizeObserver の {@code contentRect} で読む（Resize Observer §3.3）。 */
    @Test
    void resizeObserverReportsTheContentBoxFromThePaddingOrigin() {
        try (View s = surface()) {
            Window w = s.window();
            List<DOMRect> seen = new ArrayList<>();
            w.newResizeObserver((entries, o) -> entries.forEach(e -> seen.add(e.getContentRect())))
                    .observe(w.getDocument().getElementById("box"));
            s.frame(0, true);
            assertEquals(1, seen.size(), "初めの確定で 1 度知らせる");
            DOMRect r = seen.get(0);
            assertEquals(7, r.getX(), 0.01);
            assertEquals(7, r.getY(), 0.01);
            assertEquals(100, r.getWidth(), 0.01);
            assertEquals(40, r.getHeight(), 0.01);
        }
    }

    /** 切り取る祖先で切った見えている部分は IntersectionObserver の {@code intersectionRect} で読む（Intersection Observer §3.2.6）。 */
    @Test
    void intersectionObserverClipsByTheOverflowAncestor() {
        try (View s = surface()) {
            Window w = s.window();
            List<IntersectionObserverEntry> seen = new ArrayList<>();
            Element inner = w.getDocument().getElementById("inner");
            w.newIntersectionObserver((entries, o) -> seen.addAll(entries)).observe(inner);
            s.frame(0, true);
            assertEquals(1, seen.size());
            IntersectionObserverEntry e = seen.get(0);
            assertSame(inner, e.getTarget());
            assertTrue(e.isIntersecting());
            assertEquals(200, e.getBoundingClientRect().getHeight(), 0.5);
            assertEquals(20, e.getIntersectionRect().getHeight(), 0.5, "50px の箱の 30px の下から見える 20px");
            assertEquals(0.1, e.getIntersectionRatio(), 0.01);
        }
    }

    /** 確定のたびの購読（旧 {@code Document.LayoutObserver}）は標準の観測者に置き換えた: 大きさが変わったときだけ知らせ、外せば知らせない。 */
    @Test
    void resizeObserverRunsOnChangeUntilDisconnected() {
        try (View s = surface()) {
            Window w = s.window();
            Element box = w.getDocument().getElementById("box");
            List<Double> widths = new ArrayList<>();
            ResizeObserver ro = w.newResizeObserver((entries, o) -> entries.forEach(e -> widths.add(e.getContentRect().getWidth())));
            ro.observe(box);
            s.frame(0, true);
            box.getStyle().setProperty("height", "41px");
            s.frame(16, true);
            assertEquals(List.of(100.0, 100.0), widths, "高さが変われば知らせる");
            s.frame(32, true);
            assertEquals(2, widths.size(), "変わらなければ知らせない");
            ro.disconnect();
            box.getStyle().setProperty("width", "150px");
            s.frame(48, true);
            assertEquals(2, widths.size(), "外した後は知らせない");
        }
    }

    /** MutationObserver は Window の生成口で作る（プロセスに 1 つの差し込み口 {@code Factory} は消した）。 */
    @Test
    void mutationObserverIsCreatedFromTheWindowAndHasNoStaticEntry() {
        try (View s = surface()) {
            Window w = s.window();
            List<String> types = new ArrayList<>();
            MutationObserver mo = w.newMutationObserver((records, o) -> records.forEach(r -> types.add(r.getType())));
            mo.observe(w.getDocument().getBody(), MutationObserverInit.builder().childList(true).build());
            w.getDocument().getBody().appendChild(w.getDocument().createElement("p"));
            assertEquals(List.of("childList"), mo.takeRecords().stream().map(MutationRecord::getType).toList());
        }
        assertTrue(Arrays.stream(MutationObserver.class.getDeclaredClasses()).noneMatch(c -> c.getSimpleName().equals("Factory")));
        assertTrue(Arrays.stream(MutationObserver.class.getDeclaredMethods()).noneMatch(m -> Modifier.isStatic(m.getModifiers())),
                "MutationObserver に static の生成口を置かない");
    }

    /** 制約の検証の参加と報告は、検証に加わる部品の型（{@code HTMLInputElement} ほか）にだけある（HTML §4.10.20）。 */
    @Test
    void reportValidityLivesOnTheListedElementTypes() {
        try (View s = surface()) {
            Document doc = s.window().getDocument();
            HTMLInputElement need = assertInstanceOf(HTMLInputElement.class, doc.getElementById("need"));
            HTMLInputElement off = assertInstanceOf(HTMLInputElement.class, doc.getElementById("off"));
            HTMLFormElement form = assertInstanceOf(HTMLFormElement.class, doc.getElementById("form"));
            assertSame(form, need.getForm());
            List<String> log = new ArrayList<>();
            need.addEventListener("invalid", e -> log.add("invalid"));
            s.frame(0, true);
            assertTrue(need.isWillValidate());
            assertFalse(off.isWillValidate(), "無効にした部品は検証に参加しない");
            assertFalse(form.checkValidity());
            assertEquals(List.of("invalid"), log, "checkValidity も無効な部品に invalid を出す");
            assertFalse(need.reportValidity());
            assertEquals(List.of("invalid", "invalid"), log);
            assertSame(need, doc.getActiveElement(), "報告で問題の部品にフォーカスが移る");
            need.setValue("ok");
            assertTrue(need.reportValidity());
            assertTrue(form.checkValidity());
            assertEquals(2, log.size(), "満たせば invalid は出ない");
        }
    }
}

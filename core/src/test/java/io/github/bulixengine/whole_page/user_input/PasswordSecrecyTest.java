package io.github.bulixengine.whole_page.user_input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.renderer_checks.PasswordFieldCheck;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.EditState;
import io.github.bulixengine.host.FocusInfo;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.TextInputHints;
import io.github.bulixengine.host.View;
import io.github.bulixengine.inspect.Inspector;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.renderer_checks.PasswordFieldCheck;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.HTMLInputElement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * パスワードの欄の値が、頁の外へ出ないこと（BX-410）: 画素・シーンの文字・ホストが読む編集の状態・IME・ドラッグ・頁の選択・診断。コピーと切り取りは
 * {@code ClipboardContractTest}、キーと押下が語の切れ目を教えないことは {@code PasswordFieldChromeParityTest}。
 */
class PasswordSecrecyTest {
    private static final String SECRET = "Zq7 vK9";

    private static View view(String body) {
        View v = BulixEngine.html("<!DOCTYPE html><style>body{margin:0}input{display:block;font:16px sans-serif}</style>" + body).size(400, 200).manualTime().build();
        v.frame(0, true);
        return v;
    }

    private static HTMLInputElement field(View v) {
        return (HTMLInputElement) v.window().getDocument().getElementById("t");
    }

    @Test
    void valuesOfTheSameLengthHaveTheSamePixels() {
        assertEquals(List.of(), PasswordFieldCheck.run(SoftwareRenderBackend::new));
    }

    /** 描く側へ渡る文字にも、値は無い（画素だけを合わせたのではない）。 */
    @Test
    void theSceneHoldsOnlyMarks() {
        try (View v = view("<input id=t type=password value='" + SECRET + "'>")) {
            HTMLInputElement t = field(v);
            t.focus();
            t.select();
            v.frame(16, true);
            List<String> texts = new ArrayList<>();
            for (var item : TestItems.of(v)) if (item.text() != null && !item.text().isEmpty()) texts.add(item.text());
            assertEquals(List.of("\u2022".repeat(SECRET.length())), texts);
            assertEquals(SECRET, t.getValue(), "値は変えない");
        }
    }

    /** 値と種類を変えながら続けて描いた絵が、その時の頁を最初から描いた絵と同じ（伏せ字の数の同じ別の値では、箱を使い回す。鍵の見直し）。 */
    @Test
    void changingTheValueAndTheTypeLeavesNothingBehind() {
        String[][] steps = {{"password", "abc"}, {"password", "xyz"}, {"password", "wxyz"}, {"text", "wxyz"}, {"text", "\u2022\u2022\u2022\u2022"}, {"password", "\u2022\u2022\u2022\u2022"},
                {"password", "e\u0301"}, {"text", "e\u0301"}, {"search", "ab"}, {"password", ""}, {"text", ""}, {"password", "q"}};
        String page = "<input id=t type=%s value='%s' placeholder=hint style='%s'>";
        for (String style : new String[] {"", "width:60px;text-align:right;letter-spacing:2px", "position:absolute;left:9px;opacity:.5"}) {
            try (View v = view(page.formatted("text", "first", style))) {
                double now = 0;
                for (String[] step : steps) {
                    field(v).setType(step[0]);
                    field(v).setValue(step[1]);
                    v.frame(now += 16, true);
                    try (View fresh = view(page.formatted(step[0], step[1], style))) {
                        assertTrue(java.util.Arrays.equals(fresh.pixels(), v.pixels()), style + " " + String.join(" ", step));
                    }
                }
            }
        }
    }

    /** IME へ渡す周りの文字は空で、窓は IME を外す（矩形が無い）。キャレットの場所は、ホストへ答える。 */
    @Test
    void theHostReadsNoTextAroundTheCaret() {
        try (View v = view("<input id=t type=password spellcheck=true value='" + SECRET + "'>")) {
            HTMLInputElement t = field(v);
            t.focus();
            t.setSelectionRange(3, 5);
            v.frame(16, true);
            EditState e = v.input().edit().orElseThrow();
            assertEquals("|", e.textBefore() + "|" + e.textAfter());
            assertEquals("3 5", e.selectionStart() + " " + e.selectionEnd());
            assertTrue(e.caret().getHeight() > 0);
            FocusInfo f = v.input().focus().orElseThrow();
            assertTrue(f.textEntry());
            assertEquals(new TextInputHints("", "", "", false, false, true), f.hints());
            t.setType("text");
            v.frame(32, true);
            e = v.input().edit().orElseThrow();
            assertEquals("Zq7|K9", e.textBefore() + "|" + e.textAfter());
            assertFalse(v.input().focus().orElseThrow().hints().password());
        }
        try (StandaloneHost h = new StandaloneHost("<input id=t type=password value=abc><input id=u value=abc>", 300, 100, FontResolver.FALLBACK)) {
            h.frame(0L, new SoftwareRenderBackend(300, 100), true);
            ((HTMLInputElement) h.document().getElementById("t")).focus();
            assertNull(h.imeCursorRect());
            ((HTMLInputElement) h.document().getElementById("u")).focus();
            assertTrue(h.imeCursorRect() != null);
        }
    }

    /** 選択を引いても、ドラッグは始まらない（頁にもホストにも、データを渡さない）。 */
    @Test
    void theSelectionCannotBeDragged() {
        for (String type : new String[] {"password", "text"}) {
            try (View v = view("<input id=t type=" + type + " value='" + SECRET + "'>")) {
                HTMLInputElement t = field(v);
                List<String> seen = new ArrayList<>();
                Document d = v.window().getDocument();
                d.addEventListener("dragstart", e -> seen.add("dragstart"));
                t.focus();
                t.select();
                v.frame(16, true);
                v.input().dispatch(HostInput.pointerMove(9, 10));
                v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
                v.input().dispatch(HostInput.pointerMove(30, 90));
                v.input().dispatch(HostInput.pointerMove(60, 120));
                boolean dragged = v.input().drag().isPresent();
                v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
                assertEquals(type.equals("text") + " " + (type.equals("text") ? "[dragstart]" : "[]"), dragged + " " + seen, type);
            }
        }
    }

    /** 頁の全体を選んだ文字と、要素の診断。 */
    @Test
    void selectingThePageAndInspectingItRevealNothing() {
        try (View v = view("<p>before</p><input id=t type=password value='" + SECRET + "'><p>after</p>")) {
            Document d = v.window().getDocument();
            d.getSelection().selectAllChildren(d.getBody());
            String all = d.getSelection().toString();
            assertTrue(all.contains("before") && all.contains("after") && !all.contains("Zq7"), all);
            String report = Inspector.of(v).element(v.elements().handle(field(v))).orElseThrow().toString();
            assertFalse(report.contains("Zq7"), report);
        }
    }
}

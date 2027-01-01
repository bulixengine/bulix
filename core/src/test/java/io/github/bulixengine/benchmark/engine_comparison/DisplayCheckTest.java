package io.github.bulixengine.benchmark.engine_comparison;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 表示の照合（計画書 BX-353）を本エンジンどうしで確かめる: 同じ文書・同じ入力の 2 回は一致し、位置・画素・補間の途中の位置・倍率を
 * わざとずらした側は外れる（BX-353 の完了条件「DPR・位置・画素をわざとずらした組が外れる」）。Chrome 側の記録は同じ形なので、
 * ここで外れる差は Chrome との組でも外れる。
 */
class DisplayCheckTest {

    private static CheckRecord run(BenchScenario s, String html, String side) {
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(s.width(), s.height(), s.dpr())) {
            CheckRecord c = CoreCheck.run(s, html, FontResolver.FALLBACK, be, null);
            c.side = side;
            return c;
        }
    }

    /** 文書の最初の {@code </style>} の前に規則を足した本文（内容の要約は変わるので、照合の docHash を元に戻して画面だけを比べる）。 */
    private static CheckRecord shifted(BenchScenario s, String css) {
        String html = BenchScenarios.documentText(s);
        int i = html.indexOf("</style>");
        CheckRecord c = run(s, html.substring(0, i) + " " + css + html.substring(i), "chrome");
        c.docHash = BenchScenarios.hash(html);
        return c;
    }

    private static List<String> fields(DisplayCheck.Result r) {
        return r.mismatches().stream().map(m -> m.field().replaceAll(" k=\\d+$", "")).distinct().toList();
    }

    @Test
    void theSameDocumentAndInputsMatch() {
        for (String id : List.of("large-list-2000/hover/gl", "table-2000/child/gl", "grid-2000/query/gl", "showcase/resize/gl", "voidwave.html/open/gl")) {
            BenchScenario s = BenchScenarios.byId(id);
            String html = BenchScenarios.documentText(s);
            DisplayCheck.Result r = DisplayCheck.compare(run(s, html, "core"), run(s, html, "chrome"), s);
            assertTrue(r.same(), id + ": " + r.mismatches());
            assertEquals(0f, r.rectPx(), id);
            assertEquals(0, r.cellWorst(), id);
        }
    }

    /** 位置をずらす（スクロールの箱を相対位置で 3px 下げる。余白は body の余白と相殺するので使わない）と矩形が外れる。 */
    @Test
    void aShiftedPositionIsCaught() {
        BenchScenario s = BenchScenarios.byId("large-list-2000/scroll/gl");
        DisplayCheck.Result r = DisplayCheck.compare(run(s, BenchScenarios.documentText(s), "core"), shifted(s, "#scroller { position: relative; top: 3px; }"), s);
        assertFalse(r.same());
        assertEquals(3f, r.rectPx(), 1e-4);
        assertTrue(fields(r).contains("rect #scroller"), fields(r).toString());
    }

    /** 矩形を変えずに画素だけを変える（行の背景を灰色にする）と画素が外れる。 */
    @Test
    void changedPixelsAreCaughtWithoutAnyRectChange() {
        BenchScenario s = BenchScenarios.byId("flex-2000/text/gl");
        DisplayCheck.Result r = DisplayCheck.compare(run(s, BenchScenarios.documentText(s), "core"), shifted(s, ".row { background: #888; }"), s);
        assertFalse(r.same());
        assertEquals(0f, r.rectPx(), "矩形は同じ");
        assertEquals(List.of("pixels"), fields(r));
    }

    /**
     * 補間の途中の位置: 照合のフレーム（16 × (k + 1) ms）でアニメーションの走る箱は動いていて、時刻をずらした側（遅れ 100ms。直線の走者は
     * 60 px/s なので 6px）は矩形が外れる（Chrome 側は全てのアニメーションを止めて同じ時刻にするので、時刻の取り方がずれていればここで見つかる）。
     */
    @Test
    void midAnimationPositionsAreComparedAtTheSameTime() {
        BenchScenario s = BenchScenarios.byId("animation_test.html/idle/gl");
        CheckRecord a = run(s, BenchScenarios.documentText(s), "core");
        float x0 = a.points.get(0).rects[0][0], x1 = a.points.get(1).rects[0][0];
        assertNotEquals(x0, x1, "直線の走者が k=23 と k=47 で同じ位置（補間の途中を読んでいない）");
        CheckRecord late = shifted(s, ".lane-linear { animation-delay: 100ms; }");
        DisplayCheck.Result r = DisplayCheck.compare(a, late, s);
        assertFalse(r.same());
        assertTrue(fields(r).contains("rect .lane-linear"), fields(r).toString());
        assertFalse(fields(r).contains("rect .lane-ease"), "遅らせていない走者は同じ位置: " + fields(r));
    }

    /**
     * 倍率: ページへ倍率を渡さない（BX-331 の {@code CoreTrial} の誤り。描画器だけが倍率 2）側は、定義の倍率と照らして外れる。升は CSS px で
     * 取るので、倍率が正しく渡っていれば倍率 2 の面でも升の数は同じ。
     */
    @Test
    void aSideThatDoesNotPassTheDprToThePageIsCaught() {
        BenchScenario s = BenchScenarios.byId("showcase/hover/cpu@2");
        String html = BenchScenarios.documentText(s);
        CheckRecord ok = run(s, html, "core");
        assertEquals(2f, ok.dpr);
        assertEquals(40 * 30, ok.points.get(0).cells.length);
        BenchScenario atOne = new BenchScenario(s.id(), s.doc(), s.input(), s.backend(), s.width(), s.height(), 1f, s.frames(), s.coreWarmup(),
                s.chromeWarmup(), s.targets(), s.probe(), s.values(), s.extraCss(), s.check());
        CheckRecord wrong;
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(s.width(), s.height(), 2f)) {
            wrong = CoreCheck.run(atOne, html, FontResolver.FALLBACK, be, null); // 面は 2、ページは 1
        }
        wrong.side = "chrome";
        DisplayCheck.Result r = DisplayCheck.compare(ok, wrong, s);
        assertTrue(fields(r).contains("view(定義)/chrome"), fields(r).toString());
        assertTrue(DisplayCheck.compare(ok, run(s, html, "chrome"), s).same());
    }
}

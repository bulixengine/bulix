package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 件数の番人（BX-354・BX-369。計画書 §1.8・決定 DO）: 560px のスクロール容器の中の表・縦の flex・折り返す flex・4 列の grid・行と float の混ざる流れで、1 件の文字の変更と hover の 1 フレーム（箱の組み立て・
 * 整形・シーン）が組み直す箱・シーンの層の数と確保量が、項目の総数に比例しない。1,000 件と 16,000 件で同じ操作を比べる。
 */
class ItemCountScalingTest {
    private static final int W = 800, H = 600;

    /** 1 回の操作の観測値（中央値）。 */
    record Cost(long laidOut, int builtLayers, long bytes) { }

    static String doc(String kind, int n) {
        StringBuilder sb = new StringBuilder("<!DOCTYPE html><html><head><style>body{margin:0;font:12px monospace} #box{height:560px;overflow-y:auto}"
                + " .flex{display:flex;flex-direction:column} .wrap{display:flex;flex-wrap:wrap} .wrap>div{width:90px}"
                + " .grid{display:grid;grid-template-columns:repeat(4,1fr)} td{padding:1px} .h:hover{color:#c00}</style></head><body><div id=box>\n");
        if (kind.equals("table")) {
            sb.append("<table id=c cellspacing=0>\n");
            for (int i = 0; i < n; i++) sb.append("  <tr>\n    <td id=i").append(i).append(" class=h>row ").append(i).append("</td>\n    <td>b</td>\n  </tr>\n");
            sb.append("</table>");
        } else if (FLOWS.contains(kind)) {
            flow(sb, kind, n);
        } else {
            sb.append("<div id=c class=").append(kind).append(">\n");
            for (int i = 0; i < n; i++) sb.append("  <div id=i").append(i).append(" class=h>row ").append(i).append("</div>\n");
            sb.append("</div>");
        }
        return sb.append("</div></body></html>").toString();
    }

    /** 流れの全体を 1 つに組んでいた、行・float・{@code display: contents} の混ざるブロックの流れ（BX-369）。 */
    static final List<String> FLOWS = List.of("text", "float", "inner", "hanging", "contents", "mixed", "links");

    private static void flow(StringBuilder sb, String kind, int n) {
        sb.append("<style>.f{float:left;width:20px;height:5px} .c{display:contents}</style><div id=c>");
        switch (kind) {
            case "text" -> sb.append("先頭の文字");
            case "float" -> sb.append("<div class=f></div>");
            case "contents" -> sb.append("<div class=c><p>x</p></div>");
            default -> { }
        }
        for (int i = 0; i < n; i++) {
            String row = "<div id=i" + i + " class=h>row " + i + "</div>";
            sb.append(switch (kind) {
                case "inner" -> i == 3 ? "<div><div class=f></div>x</div>" + row : row; // 子の中の float
                case "hanging" -> "<div><div class=f style='height:30px'></div></div>" + row; // 全ての行に、外へはみ出す float
                case "mixed" -> "文字 " + i + row; // 行とブロックが交互
                case "links" -> "<a>" + row + "</a> "; // ブロックを包むインライン（連なりは 1 つずつ閉じる）
                default -> row;
            });
        }
        sb.append("</div>");
    }

    /** {@code kind} の {@code n} 件の文書で、画面の中の項目 {@code i10} の文字を変える（{@code hover} なら項目の上へ指を動かす）1 フレーム。 */
    static Cost measure(String kind, int n, boolean hover) {
        var mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().threadId();
        try (StandaloneHost v = new StandaloneHost(doc(kind, n), W, H, FontResolver.FALLBACK)) {
            v.clock(new Clock.Manual());
            var none = new MutationScenario.NoDraw();
            long t = 10_000L;
            v.frame(t, none, true);
            var target = v.document().getElementById("i10");
            var r = target.getBoundingClientRect();
            int rounds = 9;
            long[] laid = new long[rounds], bytes = new long[rounds];
            int[] built = new int[rounds];
            for (int i = 0; i < rounds + 3; i++) {
                long l0 = v.ui().v3().laidOutBoxes(), a0 = mx.getThreadAllocatedBytes(tid);
                if (hover) v.mouseMove(i % 2 == 0 ? (int) (r.getX() + 2) : W - 2, i % 2 == 0 ? (int) (r.getY() + r.getHeight() / 2) : H - 2);
                else target.setTextContent("row x" + i);
                v.frame(t += 16, none, true);
                if (i < 3) continue; // 慣らし
                laid[i - 3] = v.ui().v3().laidOutBoxes() - l0;
                bytes[i - 3] = mx.getThreadAllocatedBytes(tid) - a0;
                built[i - 3] = v.ui().v3().emitter().builtLayers();
            }
            java.util.Arrays.sort(laid);
            java.util.Arrays.sort(bytes);
            java.util.Arrays.sort(built);
            return new Cost(laid[rounds / 2], built[rounds / 2], bytes[rounds / 2]);
        }
    }

    private static void check(String kind) {
        List<String> report = new ArrayList<>();
        for (boolean hover : new boolean[]{false, true}) {
            Cost small = measure(kind, 1_000, hover), large = measure(kind, 16_000, hover);
            String what = kind + (hover ? " hover" : " 文字") + ": 1,000 件 " + small + " / 16,000 件 " + large;
            System.out.println(what);
            if (large.laidOut() > small.laidOut() + 4) report.add(what + " — 整形した箱が総数に比例");
            if (large.builtLayers() > small.builtLayers() + 8) report.add(what + " — 組んだ層が総数に比例");
            if (large.bytes() > small.bytes() * 2 + 128 * 1024) report.add(what + " — 確保が総数に比例");
        }
        assertEquals(List.of(), report);
    }

    @Test
    void oneChangeInATableDoesNotScaleWithTheRowCount() {
        check("table");
    }

    @Test
    void oneChangeInAColumnFlexDoesNotScaleWithTheItemCount() {
        check("flex");
    }

    @Test
    void oneChangeInAWrappingFlexDoesNotScaleWithTheItemCount() {
        check("wrap");
    }

    @Test
    void oneChangeInAGridDoesNotScaleWithTheItemCount() {
        check("grid");
    }

    /**
     * 行・float・{@code display: contents} の混ざる流れも、1 件の変更で組み直すのは変わった塊だけ（以前は、流れに文字か float が 1 つあるだけで
     * 塊の鍵が無くなり、配置もシーンも全ての子を組み直した: 8,000 行で 7.0 ms・3.0 MB。今は 0.6 ms・60 KB）。
     */
    @Test
    void oneChangeInAMixedFlowDoesNotScaleWithTheRowCount() {
        FLOWS.forEach(ItemCountScalingTest::check);
    }

    /** 1 つの段落の 1 語の変更は、段落の長さに比例する（{@code n} 語。1 語あたりの確保量）。 */
    @Test
    void oneChangeInALongParagraphCostsInProportionToItsLength() {
        long[] bytes = new long[2];
        int[] sizes = {4_000, 16_000};
        for (int k = 0; k < 2; k++) {
            StringBuilder sb = new StringBuilder("<div id=p>");
            for (int i = 0; i < sizes[k]; i++) sb.append(i == 50 ? "<b id=w>word</b> " : "word ");
            bytes[k] = edit(sb.append("</div>").toString(), "w", 5);
        }
        System.out.println("長い段落: 4,000 語 " + bytes[0] + " B / 16,000 語 " + bytes[1] + " B");
        assertTrue(bytes[1] <= bytes[0] * 5 + 64 * 1024, "4 倍の長さで " + bytes[0] + " → " + bytes[1] + " B");
    }

    /**
     * ブロックの前後に文字のあるインラインの並び（前の要素の後ろの文字と次の要素の前の文字が同じ行に入るので、塊に分けられない 1 つの連なり）は、
     * 並びの長さに比例する（以前はブロックごとに連なりの項目の列を頭から作り直し、2 乗だった: 2,000 件で 602 MB）。
     */
    @Test
    void oneChangeInARunOfSplitInlinesCostsInProportionToItsLength() {
        long[] bytes = new long[2];
        int[] sizes = {500, 2_000};
        for (int k = 0; k < 2; k++) {
            StringBuilder sb = new StringBuilder("<div>");
            for (int i = 0; i < sizes[k]; i++) sb.append("<span>前<div>").append(i == 10 ? "<b id=w>word</b>" : "row").append("</div>後</span>");
            bytes[k] = edit(sb.append("</div>").toString(), "w", 3);
        }
        System.out.println("割れたインライン: 500 件 " + bytes[0] + " B / 2,000 件 " + bytes[1] + " B");
        assertTrue(bytes[1] <= bytes[0] * 5 + 64 * 1024, "4 倍の件数で " + bytes[0] + " → " + bytes[1] + " B");
    }

    /** 深い入れ子の底の文字の変更は、深さに比例する（{@code n} 段。各段に兄弟の文字と float を置く）。 */
    @Test
    void oneChangeInADeepNestingCostsInProportionToItsDepth() {
        long[] bytes = new long[2];
        int[] depths = {60, 240};
        for (int k = 0; k < 2; k++) {
            String open = "<div>a<div style='float:left;width:3px;height:3px'></div>";
            bytes[k] = edit(open.repeat(depths[k]) + "<b id=w>word</b>" + "</div>".repeat(depths[k]), "w", 5);
        }
        System.out.println("入れ子: 60 段 " + bytes[0] + " B / 240 段 " + bytes[1] + " B");
        assertTrue(bytes[1] <= bytes[0] * 5 + 64 * 1024, "4 倍の深さで " + bytes[0] + " → " + bytes[1] + " B");
    }

    /** {@code html} の要素 {@code id} の文字を変える 1 フレームの確保量（中央値）。 */
    private static long edit(String html, String id, int rounds) {
        var mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().threadId();
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.clock(new Clock.Manual());
            var none = new MutationScenario.NoDraw();
            v.frame(10_000, none, true);
            long[] bytes = new long[rounds];
            for (int i = 0; i < rounds + 3; i++) {
                v.document().getElementById(id).setTextContent("word" + i % 10);
                long a0 = mx.getThreadAllocatedBytes(tid);
                v.frame(10_016 + i * 16L, none, true);
                if (i >= 3) bytes[i - 3] = mx.getThreadAllocatedBytes(tid) - a0;
            }
            java.util.Arrays.sort(bytes);
            return bytes[rounds / 2];
        }
    }

    /** 割れない {@code n} 字の語の幅の変更 1 回の確保量（中央値。BX-369）。 */
    private static long wordBytes(int n) {
        var mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().threadId();
        java.util.Random r = new java.util.Random(1);
        StringBuilder w = new StringBuilder();
        for (int i = 0; i < n; i++) w.append((char) ('a' + r.nextInt(26)));
        try (StandaloneHost v = new StandaloneHost("<style>#w{overflow-wrap:anywhere;width:400px}</style><div id=w>" + w + "</div>", W, H, FontResolver.FALLBACK)) {
            v.clock(new Clock.Manual());
            var none = new MutationScenario.NoDraw();
            long[] bytes = new long[5];
            for (int i = 0; i < bytes.length + 3; i++) {
                v.document().getElementById("w").setAttribute("style", "width:" + (400 + i % 2 * 30) + "px");
                long a0 = mx.getThreadAllocatedBytes(tid);
                v.frame(10_000 + i * 16L, none, true);
                if (i >= 3) bytes[i - 3] = mx.getThreadAllocatedBytes(tid) - a0;
            }
            java.util.Arrays.sort(bytes);
            return bytes[bytes.length / 2];
        }
    }

    /** 割れない長い語の費用は、長さに比例する（以前は行ごとに残りの全体を測り、長さの二乗で増えた）。 */
    @Test
    void anUnbreakableWordCostsInProportionToItsLength() {
        for (int n : new int[]{5_000, 40_000}) { // 1 字あたり: 今は 22〜40 B、以前は 320 B と 2,550 B
            long bytes = wordBytes(n);
            System.out.println("割れない語: " + n + " 字 " + bytes + " B");
            assertTrue(bytes <= n * 80L, n + " 字で " + bytes + " B");
        }
    }

    /** カウンタを使う文書のスクロールは、組んだ窓の外まで動いても要素を解き直さない（以前は 1 回で文書の全ての要素を解き直した）。 */
    @Test
    void scrollingADocumentWithCountersRestylesNothing() {
        StringBuilder sb = new StringBuilder("<style>#s{height:500px;overflow:auto;counter-reset:c} .r{counter-increment:c} .r::before{content:counter(c) '. '}</style><div id=s>");
        for (int i = 0; i < 1_000; i++) sb.append("<div class=r id=i").append(i).append(">row</div>");
        try (StandaloneHost v = new StandaloneHost(sb.append("</div>").toString(), W, H, FontResolver.FALLBACK)) {
            v.clock(new Clock.Manual());
            var none = new MutationScenario.NoDraw();
            long t = 10_000;
            v.frame(t, none, true);
            for (int top : new int[]{40, 6_000, 9_000, 0}) {
                long before = v.ui().restyledNodes();
                v.document().getElementById("s").setScrollTop(top);
                v.frame(t += 16, none, true);
                assertEquals(0, v.ui().restyledNodes() - before, "scrollTop=" + top);
            }
            assertNull(FrameOracle.firstDifference(v), "先頭へ戻した絵（最初から作る面はスクロール量を写さない）");
            v.document().getElementById("i3").setAttribute("style", "counter-increment:c 5"); // 番号を動かす変化と重なれば、数え直す
            v.document().getElementById("s").setScrollTop(6_000);
            v.frame(t += 16, none, true);
            v.document().getElementById("s").setScrollTop(0);
            v.frame(t += 16, none, true);
            assertNull(FrameOracle.firstDifference(v), "数え直した絵");
        }
    }

    /** 親の継承しない値だけの変化は、それを {@code inherit} で受け取った子だけを解き直す（以前は、要素の子を全て解き直した）。 */
    @Test
    void aParentsOwnValueRestylesOnlyTheChildrenThatTookIt() {
        StringBuilder sb = new StringBuilder("<style>.t{border:1px solid;border-color:inherit} .v{width:var(--none,inherit)} .a{all:inherit}</style><div id=p>");
        for (int i = 0; i < 1_000; i++) sb.append("<div class=").append(i == 500 ? "t" : i == 501 ? "v" : i == 502 ? "a" : "r").append(">row</div>");
        try (StandaloneHost v = new StandaloneHost(sb.append("</div>").toString(), W, H, FontResolver.FALLBACK)) {
            v.clock(new Clock.Manual());
            var none = new MutationScenario.NoDraw();
            long t = 10_000;
            v.frame(t, none, true);
            v.frame(t += 16, none, true); // 親と、その値を受け取った子（.a は中の文字も新しい値を受け取り得るので上限で見る）
            Object[][] steps = {{"background:red", 3L}, {"background:red;border-top-color:blue", 4L}, {"background:red;border-top-color:blue;width:300px", 4L}, {"", 6L}};
            for (Object[] step : steps) {
                long before = v.ui().restyledNodes();
                v.document().getElementById("p").setAttribute("style", (String) step[0]);
                v.frame(t += 16, none, true);
                long restyled = v.ui().restyledNodes() - before;
                assertTrue(restyled >= 2 && restyled <= (long) step[1], "{" + step[0] + "} で " + restyled + " 節");
                assertNull(FrameOracle.firstDifference(v), (String) step[0]);
            }
        }
    }

    /** ビューポートの単位を値に持つ {@code --*} がルートにあっても、幅の変更で解き直すのはそれを使った要素だけ（以前は継いだ全ての要素）。 */
    @Test
    void resizingRestylesOnlyTheElementsThatUseTheViewportUnit() {
        StringBuilder sb = new StringBuilder("<style>:root{--gap:2vw;--c:#333} #u{padding-left:var(--gap)} .r{color:var(--c)}</style><div id=u>u</div>");
        for (int i = 0; i < 1_000; i++) sb.append("<div class=r>row</div>");
        try (StandaloneHost v = new StandaloneHost(sb.toString(), W, H, FontResolver.FALLBACK)) {
            v.clock(new Clock.Manual());
            var none = new MutationScenario.NoDraw();
            long t = 10_000;
            v.frame(t, none, true);
            for (int w : new int[]{W - 40, W + 40}) {
                long before = v.ui().restyledNodes();
                v.resize(w, H);
                for (int i = 0; i < 3; i++) v.frame(t += 1_000, none, true);
                long restyled = v.ui().restyledNodes() - before;
                assertTrue(restyled >= 1 && restyled <= 5, "幅 " + w + " で " + restyled + " 節");
                assertNull(FrameOracle.firstDifference(v), "幅 " + w);
            }
        }
    }
}

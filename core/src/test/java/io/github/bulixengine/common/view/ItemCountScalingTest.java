package io.github.bulixengine.common.view;

import io.github.bulixengine.common.host.MutationScenario;
import io.github.bulixengine.common.host.StandaloneHost;
import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 件数の番人（M8-22。計画書 §1.8・決定 DO）: 560px のスクロール容器の中の表・縦の flex・折り返す flex・4 列の grid で、1 件の文字の変更と hover の 1 フレーム（箱の組み立て・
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
        } else {
            sb.append("<div id=c class=").append(kind).append(">\n");
            for (int i = 0; i < n; i++) sb.append("  <div id=i").append(i).append(" class=h>row ").append(i).append("</div>\n");
            sb.append("</div>");
        }
        return sb.append("</div></body></html>").toString();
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
}

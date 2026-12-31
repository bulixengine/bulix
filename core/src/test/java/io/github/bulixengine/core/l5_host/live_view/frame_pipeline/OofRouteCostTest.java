package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-313B: 流れの外の層を描く順の親へ振り分け（{@code OofRouter}）、子の並びの文書の順の位置へ差し込む（{@code OofOrder}）費用が、子と流れの外の箱の
 * 数に比例する（計画書 §4.2）。修正前は、共通の包含ブロックの下の兄弟 N 個がそれぞれ 1 つの項を受けると、子ごとに全ての項を比べて全ての項の数の
 * 枠を確保し（4,000 個で初回の描画まで 99 MB）、項の無い場合も流れの外の層ごとに子の並びを先頭から探した（4,000 個でシーンの組み立て 430 ms）。
 *
 * <p>比べた回数と確保した枠の数は {@link io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter#routeVisits}・{@code routeSlots}。
 * 同時に、置いた箱の画素の数（消えも重なりもしない）・主に届かなかった層の数 0・幅を変えたフレームと最初から描いた面の画素の一致を見る。</p>
 */
class OofRouteCostTest {
    private static final int W = 400, H = 300;
    /** 子 1 個あたりの比べる回数と枠の数の上限（項の表・差し込みの歩き・並べ替えを含む）。 */
    private static final int PER_CHILD = 16;

    /** 兄弟の形: 各兄弟が重ねの文脈（項を 1 つ受ける）、重ねの文脈の無い兄弟、1 つの重ねの文脈の下の兄弟、包含ブロックの直下の箱だけ。 */
    private enum Shape { SIBLING_CONTEXTS, PLAIN_SIBLINGS, ONE_CONTEXT, DIRECT }

    private static String html(Shape shape, int n, int width) {
        StringBuilder sb = new StringBuilder("<html><body style='margin:0;background:#fff'><div id=g style='position:relative;width:")
                .append(width).append("px'>");
        if (shape == Shape.ONE_CONTEXT) sb.append("<div style='opacity:.5'>");
        for (int i = 0; i < n; i++) {
            String abs = "<div style='position:absolute;width:2px;height:2px;background:#00f;left:" + (i % 100) * 4 + "px;top:" + (i / 100) * 4
                    + "px'></div>";
            switch (shape) {
                case SIBLING_CONTEXTS -> sb.append("<div style='opacity:.5'>").append(abs).append("</div>");
                case PLAIN_SIBLINGS, ONE_CONTEXT -> sb.append("<div>").append(abs).append("</div>");
                case DIRECT -> sb.append(abs);
            }
        }
        if (shape == Shape.ONE_CONTEXT) sb.append("</div>");
        return sb.append("</div></body></html>").toString();
    }

    @Test
    void routingAndInsertingGrowWithTheNumberOfChildren() {
        for (Shape shape : Shape.values()) {
            long[] visits = new long[3], slots = new long[3];
            int[] sizes = {500, 1000, 2000};
            for (int k = 0; k < sizes.length; k++) {
                int n = sizes[k];
                StandaloneHost view = new StandaloneHost(html(shape, n, 380), W, H, FontResolver.FALLBACK);
                try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
                    view.frame(1000, cpu, true);
                    var emitter = view.ui().v3().emitter();
                    assertEquals(0, emitter.routeMisses(), shape + " n=" + n + ": 道の上の重ねの文脈に届かなかった層");
                    visits[k] = emitter.routeVisits();
                    slots[k] = emitter.routeSlots();
                    boolean half = shape != Shape.PLAIN_SIBLINGS && shape != Shape.DIRECT;
                    assertEquals(4 * n, count(cpu.pixmap().pixels(), half ? 0xFF8080FF : 0xFF0000FF), shape + " n=" + n + ": 置いた箱の画素");
                } finally {
                    view.close();
                }
                System.out.println("BX-313B " + shape + " n=" + n + " visits=" + visits[k] + " slots=" + slots[k]);
                assertTrue(visits[k] <= (long) PER_CHILD * n, shape + " n=" + n + ": 比べた回数 " + visits[k]);
                assertTrue(slots[k] <= (long) PER_CHILD * n, shape + " n=" + n + ": 確保した枠 " + slots[k]);
            }
            // 2 倍ごとの伸び（子の数に比例するなら 2、二次なら 4）
            for (int k = 1; k < sizes.length; k++) {
                assertTrue(visits[k] <= visits[k - 1] * 5 / 2 + 64, shape + ": 比べた回数の伸び " + visits[k - 1] + " → " + visits[k]);
                assertTrue(slots[k] <= slots[k - 1] * 5 / 2 + 64, shape + ": 確保した枠の伸び " + slots[k - 1] + " → " + slots[k]);
            }
        }
    }

    /** 振り分けと差し込みを作り直す幅の変更の後も、最初から描いた面と画素が一致する（往復の各フレーム）。 */
    @Test
    void aWidthChangeDrawsLikeAFreshView() {
        for (Shape shape : Shape.values()) {
            StandaloneHost live = new StandaloneHost(html(shape, 300, 380), W, H, FontResolver.FALLBACK);
            try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
                long now = 1000;
                live.frame(now, cpu, true);
                for (int width : new int[]{390, 380, 390}) {
                    ((HtmlElement) live.root().getNodeById("g")).setAttribute("style", "position:relative;width:" + width + "px");
                    live.frame(now += 16, cpu, true);
                    assertArrayEquals(fresh(html(shape, 300, width)), cpu.pixmap().pixels().clone(), shape + " 幅 " + width);
                }
            } finally {
                live.close();
            }
        }
    }

    /**
     * 差し込む位置は文書の順: 後の子の中の流れの外の箱が上に描かれる。包含ブロックが自分で置く箱（{@code f.oof}）と主として通された箱
     * （置いた後に足す）が混ざっても、通された箱の位置は文書の順（ここでは前）。
     */
    @Test
    void insertedLayersFollowTheDocumentOrder() {
        String red = "position:absolute;left:0;top:0;width:40px;height:40px;background:#f00";
        String blue = red.replace("#f00", "#00f");
        // 重ねの文脈の兄弟の中（通す）と、ただの兄弟の中（包含ブロックが置く）。後の方が上
        assertEquals(0xFF0000FF, at(fresh("<body style='margin:0'><div style='position:relative'><div style='opacity:.999'><div style='" + red
                + "'></div></div><div><div style='" + blue + "'></div></div></div>"), 20, 20));
        assertEquals(0xFFFF0000, at(fresh("<body style='margin:0'><div style='position:relative'><div><div style='" + blue
                + "'></div></div><div style='opacity:.999'><div style='" + red + "'></div></div></div>"), 20, 20));
        // 重ねの文脈で包含ブロックでもある箱: 自分が置く absolute（後の子）と、主として通された fixed（前の子）。後の absolute が上
        assertEquals(0xFF0000FF, at(fresh("<body style='margin:0'><div style='position:relative;opacity:.999'><div><div style='"
                + red.replace("absolute", "fixed") + "'></div></div><div><div style='" + blue + "'></div></div></div>"), 20, 20));
        // 流れの子の並びの中へ差し込む: 前の子の中の箱は、後の重ねの文脈の兄弟（z-index: auto。文書の順に描く）の下、前の兄弟の上
        String green = "<div style='opacity:.999;height:40px;background:#0f0'></div>";
        String plain = "<div style='height:2px'></div>".repeat(3);
        assertEquals(0xFF00FF00, at(fresh("<body style='margin:0'><div style='position:relative'>" + plain + "<div><div style='" + red
                + "'></div></div>" + green + plain + "</div>"), 20, 20));
        assertEquals(0xFFFF0000, at(fresh("<body style='margin:0'><div style='position:relative'>" + plain + green + "<div><div style='" + red
                + "'></div></div>" + plain + "</div>"), 20, 20));
    }

    private static int at(int[] px, int x, int y) {
        return px[y * W + x];
    }

    private static int[] fresh(String html) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            assertEquals(0, view.ui().v3().emitter().routeMisses(), "道の上の重ねの文脈に届かなかった層");
            return cpu.pixmap().pixels().clone();
        } finally {
            view.close();
        }
    }

    /** 色 {@code argb} に近い（各成分 ±3）画素の数。 */
    private static int count(int[] px, int argb) {
        int n = 0;
        outer:
        for (int p : px) {
            for (int sh = 0; sh < 32; sh += 8) if (Math.abs(((p >>> sh) & 0xFF) - ((argb >>> sh) & 0xFF)) > 3) continue outer;
            n++;
        }
        return n;
    }
}

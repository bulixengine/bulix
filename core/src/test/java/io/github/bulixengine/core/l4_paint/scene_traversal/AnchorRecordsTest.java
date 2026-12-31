package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.OpItem;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * BX-209A: 節の錨は描く項目ではない。
 * <ul>
 *   <li>層の命令の列は錨（箱の錨・文字の影の層の錨）を描く命令に数えない記録として持ち、描く命令だけを読むカーソルは錨を飛ばす</li>
 *   <li>走査は錨の記録を使い回す錨へ直接写す: 走査の中では錨ごとに別の実体で、次の走査は同じ実体を使う（描くフレームで錨ごとにオブジェクトを作らない）</li>
 *   <li>錨は走査器が走査の後に待たせた項目を描き終えるまで有効（走査の終わりに放すと、最後の項目がクリップの持ち主の錨を引けない）</li>
 * </ul>
 */
class AnchorRecordsTest {
    private static final int W = 320, H = 240;

    private static final String DOC = "<style>body{margin:0;font:13px sans-serif}"
            + ".card{margin:6px;padding:4px;border:2px solid #345;border-radius:6px;transform:rotate(2deg);opacity:.8}"
            + ".blur{text-shadow:2px 2px 3px #c00}"
            + "#s{overflow:auto;height:60px;width:200px}</style>"
            + "<div class=card id=a>first <b>bold</b></div>"
            + "<p class=blur id=t>shadowed text</p>"
            + "<div id=s>" + "<p>row</p>".repeat(8) + "</div>";

    @Test
    void layerOpsHoldAnchorsAsRecordsThatTheDrawCursorSkips() {
        try (StandaloneHost v = new StandaloneHost(DOC, W, H, FontResolver.FALLBACK)) {
            var scene = v.ui().renderFrame(null, null, 0L).scene().scene();
            int anchors = 0, drawn = 0, shadowAnchors = 0;
            DrawOps.Cursor c = new DrawOps.Cursor();
            for (SceneLayer l : scene.nodeLayers()) {
                DrawOps ops = l.ops();
                int seen = 0, seenAnchors = 0;
                for (c.reset(ops); c.next(); ) {
                    assertFalse(c.isAnchor(), "描く命令のカーソルが錨を返した: " + Long.toHexString(c.key()));
                    assertNotEquals(ElementType.NODE, c.type());
                    seen++;
                }
                for (c.reset(ops); c.nextEntry(); ) {
                    if (!c.isAnchor()) continue;
                    seenAnchors++;
                    if (l.node() != null && io.github.bulixengine.core.l4_paint.paint_item.PaintParts.idOf(l.node().key(), c.key()) != null
                            && io.github.bulixengine.core.l4_paint.paint_item.PaintParts.idOf(l.node().key(), c.key()).contains("_tsh")) shadowAnchors++;
                }
                assertEquals(ops.count(), seen, "描く命令の数に錨を数えない");
                assertEquals(ops.anchorCount(), seenAnchors);
                anchors += seenAnchors;
                drawn += seen;
            }
            assertTrue(anchors > 5 && drawn > 10, "前提: 錨と描く命令がある: " + anchors + " / " + drawn);
            assertTrue(shadowAnchors > 0, "前提: ぼかした文字の影の層の錨がある");
        }
    }

    @Test
    void anchorsAreReusedAcrossWalksAndDistinctWithinAWalk() {
        try (StandaloneHost v = new StandaloneHost(DOC, W, H, FontResolver.FALLBACK)) {
            var source = v.ui().renderFrame(null, null, 0L).scene();
            SceneTraversal t = new SceneTraversal(W, H, source.keyframes());
            List<WalkAnchor> first = walk(t, source), second = walk(t, source);
            assertTrue(first.size() > 5, "前提: 錨がある: " + first.size());
            assertEquals(first.size(), second.size());
            assertEquals(first.size(), distinct(first).size(), "走査の中では錨ごとに別の実体");
            Set<WalkAnchor> before = distinct(first);
            for (WalkAnchor a : second) assertTrue(before.contains(a), "次の走査は同じ錨の実体を使う（錨ごとに作らない）: " + a);
            for (WalkAnchor a : second) assertNotNull(a.item().id());
        }
    }

    private static List<WalkAnchor> walk(SceneTraversal t, io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.SceneSource s) {
        List<WalkAnchor> out = new ArrayList<>();
        t.walk(s.scene(), s.properties(), null, new SceneTraversal.Visitor() {
            @Override public void anchor(WalkAnchor a) { out.add(a); }
            @Override public void item(OpItem item, WalkAnchor parent, boolean mask) { }
        });
        return out;
    }

    private static Set<WalkAnchor> distinct(List<WalkAnchor> l) {
        Set<WalkAnchor> s = Collections.newSetFromMap(new IdentityHashMap<>());
        s.addAll(l);
        return s;
    }

    /**
     * 最後に描く項目が部品の 1 つの不透明度のグループ（層にするかを次の項目で決めるので、走査の後に描く）で、角丸で切る回した箱の中にあるとき、
     * その項目は走査の後でもクリップの持ち主（回した箱の錨）の姿勢で切られる。後ろに項目を足した文書（走査の中で描く）と同じ画素。
     */
    @Test
    void itemSettledAfterTheWalkStillReadsItsClipOwnerAnchor() {
        String head = "<style>body{margin:0}#c{margin:20px;width:120px;height:80px;overflow:hidden;border-radius:24px;"
                + "transform:rotate(12deg);background:#ddd}#f{opacity:.6;background:#06c;width:200px;height:200px}</style>"
                + "<div id=c><div id=f></div></div>";
        int[] last = pixels(SoftwareRendering.renderHtml(head, W, H, 0L));
        int[] followed = pixels(SoftwareRendering.renderHtml(head + "<div style='position:absolute;left:300px;top:230px;width:4px;height:4px;"
                + "background:#000'></div>", W, H, 0L));
        int diff = 0;
        for (int y = 0; y < 200; y++) for (int x = 0; x < 260; x++) if (last[y * W + x] != followed[y * W + x]) diff++;
        assertEquals(0, diff, "走査の後に描いた項目の画素が、走査の中で描いたときと違う");
        assertNotEquals(0, last[80 * W + 80] >>> 24, "前提: 箱を描いた");
    }

    private static int[] pixels(SoftwareRenderBackend b) {
        return b.pixmap().pixels().clone();
    }
}

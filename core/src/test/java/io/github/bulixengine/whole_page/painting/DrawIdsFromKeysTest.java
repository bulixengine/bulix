package io.github.bulixengine.whole_page.painting;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l4_paint.paint_item.PaintParts;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.RealDocumentScript;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * BX-209E: 命令は描画 ID の綴りの語を持たず、ID は持ち主の節と部品の番号から組む（{@link PaintParts}）。
 * <ul>
 *   <li>同梱の実文書の全ての層で、命令と錨はどれも鍵（同一性）を持ち、層の参照の表に描く命令の ID の文字列が無い</li>
 *   <li>描く項目の ID は「層の節の鍵 ＋ 部品の綴り」で、層の中で ID が重ならない</li>
 *   <li>綴りが番号から 1 つに決まるよう部品の番号を分けた所（円の枠線・点線の辺の片・16 枚を超える背景の画像のタイル・キャンバスの背景）が、
 *       以前と同じ綴りの ID になる</li>
 * </ul>
 */
class DrawIdsFromKeysTest {
    private static final int W = 640, H = 480;

    @Test
    void realDocumentLayersCarryKeysButNoIdStrings() throws Exception {
        int layers = 0, entries = 0;
        for (String name : RealDocumentScript.DOCS) {
            try (StandaloneHost v = new StandaloneHost(RealDocumentScript.html(name), RealDocumentScript.W, RealDocumentScript.H,
                    FontResolver.FALLBACK)) {
                var scene = v.ui().renderFrame(null, null, 0L).scene().scene();
                DrawOps.Cursor c = new DrawOps.Cursor();
                for (SceneLayer l : scene.nodeLayers()) {
                    if (l.node() == null) continue;
                    String owner = l.node().key();
                    DrawOps ops = l.ops();
                    Set<String> ids = new HashSet<>(), drawn = new HashSet<>();
                    for (c.reset(ops); c.nextEntry(); ) {
                        entries++;
                        assertNotEquals(0L, c.key(), name + ": 命令は鍵を持つ（" + owner + "）");
                        String id = PaintParts.idOf(owner, c.key());
                        assertTrue(id.startsWith(owner), name + ": ID は持ち主の節の鍵で始まる: " + id);
                        assertTrue(ids.add(id), name + ": 層の中で ID が重なった: " + id);
                        if (!c.isAnchor()) drawn.add(id);
                        assertFalse(PaintParts.isStringKey(c.key()), name + ": 文書の中の節は番号の鍵: " + id);
                    }
                    for (int i = 0; i < ops.refCount(); i++) {
                        Object r = ops.ref(i);
                        // 親の錨の ID（メタの付帯情報）は持つが、描く命令自身の ID の文字列は持たない
                        assertFalse(r instanceof String s && drawn.contains(s), name + ": 層は描く命令の ID の文字列を持たない: " + r);
                    }
                    layers++;
                }
            }
        }
        assertTrue(layers > 100 && entries > 1000, "前提: 層と命令がある: " + layers + " / " + entries);
    }

    @Test
    void partsSplitByFamilyKeepTheirSpelling() {
        String html = "<style>body{margin:0}"
                + "#c{width:40px;height:40px;border:3px solid #123;border-radius:50%}"
                + "#d{width:200px;height:20px;border-top:4px dotted #345}"
                // 画像とグラデーションの層は全てのタイルを 1 項目の敷き詰めにする（Tiling。BX-323B ②）
                + "#t{width:200px;height:100px;background:url('data:image/svg+xml;utf8,<svg xmlns=%22http://www.w3.org/2000/svg%22 width=%2210%22"
                + " height=%2210%22><rect width=%225%22 height=%225%22 fill=%22%23888%22/></svg>') 0 0/10px 10px}"
                + "#g{width:200px;height:100px;background:linear-gradient(red,blue) 0 0/10px 10px}"
                + "</style><div id=c></div><div id=d></div><div id=t></div><div id=g></div>";
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            List<TestItem> items = TestItems.of(v.ui());
            Set<String> ids = new HashSet<>();
            for (TestItem it : items) if (it.id() != null) ids.add(it.id());
            assertTrue(ids.contains("c_cb"), "円の枠線: " + ids);
            assertTrue(ids.contains("d_b_top") && ids.contains("d_b_top_9"), "点線の辺の 2 つ目から番号が付く: " + ids);
            assertTrue(ids.contains("d_b_top_16") && ids.contains("d_b_top_24"),
                    "16 を超える片も番号の綴り: " + ids.stream().filter(s -> s.startsWith("d_")).sorted().toList());
            assertTrue(ids.contains("bg_root") || items.stream().noneMatch(i -> i.key() != 0L
                    && PaintKeys.partOrdinalOf(i.key()) == PaintParts.CANVAS_BG), "キャンバスの背景の ID");
            long distinctSideKeys = items.stream().filter(i -> i.id() != null && i.id().startsWith("d_b_top")).mapToLong(TestItem::key).distinct().count();
            long sides = items.stream().filter(i -> i.id() != null && i.id().startsWith("d_b_top")).count();
            assertEquals(sides, distinctSideKeys, "片の鍵は折り返さない（以前は背景のタイルが 16 枚で重なった）");
            assertEquals(List.of("t_bgl0_0"), items.stream().map(TestItem::id).filter(id -> id != null && id.startsWith("t_bgl")).toList(),
                    "画像の層は 1 項目（200 枚のタイル）");
            assertEquals(List.of("g_bgl0_0"), items.stream().map(TestItem::id).filter(id -> id != null && id.startsWith("g_bgl")).toList(),
                    "グラデーションの層は 1 項目");
        }
    }

    @Test
    void canvasBackgroundKeepsItsIdAndIsKeyedToTheSourceNode() {
        String html = "<style>body{margin:0;background:#224;transition:background-color 1s}</style><body><p>x</p></body>";
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            TestItem canvas = TestItems.of(v.ui()).stream().filter(i -> "bg_root".equals(i.id())).findFirst().orElseThrow();
            assertEquals(PaintParts.CANVAS_BG, PaintKeys.partOrdinalOf(canvas.key()), "キャンバスの背景は自分の部品の番号");
            assertTrue(PaintKeys.nodeHandleOf(canvas.key()) > 0, "背景を譲った節の番号の鍵（補間の状態・除く節はその節で引く）");
        }
    }
}

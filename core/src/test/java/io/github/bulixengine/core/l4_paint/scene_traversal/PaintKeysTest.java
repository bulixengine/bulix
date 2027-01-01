package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.test_support.page_samples.TestItems;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 戦略 BX-051 / 鍵の置き換え: 64-bit 整数鍵（PaintKeys.keyOf(nodeHandle, partOrdinal)）の検証（BX-209C で値の項目 {@code DisplayItem} から鍵の型へ移した）。
 * 文字列連結・AtomTable.intern を回避し、0 アロケーションで nodeHandle と partOrdinal を
 * 可逆的にパック・アンパックできることを保証する。
 */
class PaintKeysTest {

    @Test
    void packAndUnpackIsReversible() {
        int[] nodes = {1, 2, 42, 1000, 65535, 1_000_000};
        int[] parts = {0, 1, 2, 15, 255, 65535};
        for (int node : nodes) {
            for (int part : parts) {
                long key = PaintKeys.keyOf(node, part);
                assertNotEquals(0L, key, "有効なノードと部品番号の鍵は非ゼロ");
                assertEquals(node, PaintKeys.nodeHandleOf(key), "nodeHandle が正確に復元される");
                assertEquals(part, PaintKeys.partOrdinalOf(key), "partOrdinal が正確に復元される");
            }
        }
    }

    @Test
    void nonPositiveNodeHandleReturnsZero() {
        assertEquals(0L, PaintKeys.keyOf(0, 0));
        assertEquals(0L, PaintKeys.keyOf(-1, 5));
    }

    @Test
    void sameIdSameKeyDifferentIdDifferentKey() {
        long a = PaintKeys.keyOf("k_a"), b = PaintKeys.keyOf("k_b");
        assertNotEquals(0L, a);
        assertNotEquals(a, b);
        assertEquals(a, PaintKeys.keyOf(new String("k_a")));
        assertEquals(0L, PaintKeys.keyOf((String) null));
    }

    @Test
    void stringKeysNeverCollideWithNodePartKeys() {
        // 文字列の番号が 65,536 を超えても、節の番号と部品の鍵（nodeHandle << 16 | part）と値が重ならない（BX-191）
        long s = PaintKeys.keyOf("string_key_range_probe");
        assertNotEquals(0L, s & PaintKeys.STRING_KEY_BIT, "文字列の鍵は専用の範囲にある");
        long maxNodeKey = PaintKeys.keyOf(Integer.MAX_VALUE, 0xFFFF);
        assertEquals(0L, maxNodeKey & PaintKeys.STRING_KEY_BIT, "節の鍵は文字列の鍵の範囲に入らない");
        int atom = (int) (s & ~PaintKeys.STRING_KEY_BIT);
        assertNotEquals(PaintKeys.keyOf(atom >>> 16, atom & 0xFFFF), s, "同じ下位ビットでも節の鍵とは別の値");
        assertEquals(0L, PaintKeys.keyOf((String) null));
        assertEquals(0L, PaintKeys.keyOf(""));
    }

    @Test
    void keysDoNotCollideAcrossDifferentNodesAndParts() {
        long k1 = PaintKeys.keyOf(10, 1);
        long k2 = PaintKeys.keyOf(10, 2);
        long k3 = PaintKeys.keyOf(11, 1);
        assertNotEquals(k1, k2);
        assertNotEquals(k1, k3);
        assertNotEquals(k2, k3);
    }

    @Test
    void decorationPartsUsePackedKeysInTheirOwnNamespaceAndNeverCollide() {
        String html = "<div id=\"card\" style=\"width:120px;height:40px;background:#fc0;"
                + "box-shadow:4px 4px 0 #000, 0 0 8px #333, inset 0 0 3px #00f;\">card text</div>"
                + "<p>a <code id=\"c\" style=\"background:#eee;border:1px solid #888;border-radius:4px\">inline code</code> b</p>";
        io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost view = new io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost(
                html, 300, 200, io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK);
        try {
            java.util.List<TestItem> items = TestItems.of(view.ui());
            java.util.Set<Long> seen = new java.util.HashSet<>();
            int shadows = 0, insets = 0, frags = 0;
            for (TestItem it : items) {
                // 鍵は全項目で一意（文字列由来の鍵とも、パック鍵同士とも衝突しない）
                assertTrue(seen.add(it.key()), "鍵の衝突: " + it.id() + " key=" + it.key());
                String id = it.id();
                boolean shadow = id.contains("_shadow_in") ? false : id.contains("_shadow_");
                boolean inset = id.contains("_shadow_in");
                boolean frag = id.contains("_frag_") || (id.contains("_b_round_") && id.matches(".*_b_round_\\d+$") && id.startsWith("c"));
                if (!(shadow || inset || frag)) continue;
                int handle = PaintKeys.nodeHandleOf(it.key());
                int part = PaintKeys.partOrdinalOf(it.key());
                assertTrue(handle > 0, "装飾部品は節ハンドルをパックしている: " + id);
                if (shadow) { shadows++; assertTrue(part >= 0xC000 && part < 0xE000, id + " part=" + part); }
                if (inset) { insets++; assertTrue(part >= 0xE000, id + " part=" + part); }
                if (frag) { frags++; assertTrue(part >= 0x8000 && part < 0xC000, id + " part=" + part); }
            }
            assertTrue(shadows >= 2, "外側の影（ぼかしなし・あり）が出ている: " + shadows);
            assertEquals(1, insets, "内側の影が 1 つ");
            assertTrue(frags >= 1, "インライン断片の背景が出ている: " + frags);
        } finally {
            view.close();
        }
    }

    @Test
    void renderedTextDisplayItemsHavePackedKeysFromNode() {
        String html = "<div id=\"parent\"><span id=\"s1\">hello</span> <span id=\"s2\">world</span></div>";
        io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost view = new io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost(
                html, 300, 200, io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK);
        try {
            java.util.List<TestItem> items = TestItems.of(view.ui());
            int textCount = 0;
            for (TestItem it : items) {
                if (it.type() == ElementType.TEXT) {
                    textCount++;
                    int nodeHandle = PaintKeys.nodeHandleOf(it.key());
                    assertTrue(nodeHandle > 0, "テキスト項目の鍵は nodeHandle をパックしている: " + it.key() + " (" + it.text() + ")");
                }
            }
            assertTrue(textCount >= 2, "2 つ以上のテキスト項目が生成された");
        } finally {
            view.close();
        }
    }

    @Test
    void majorPartOrdinalsAreDistinctAndInReservedNamespace() {
        int[] parts = {
                PaintKeys.PART_NODE,
                PaintKeys.PART_BG,
                PaintKeys.PART_BORDER,
                PaintKeys.PART_INPUT,
                PaintKeys.PART_CHECKBOX,
                PaintKeys.PART_RADIO,
                PaintKeys.PART_SELECT,
                PaintKeys.PART_CANVAS,
                PaintKeys.PART_SCENE,
                PaintKeys.PART_MEDIA,
                PaintKeys.PART_PLACEHOLDER,
                PaintKeys.PART_SCROLLBAR_V,
                PaintKeys.PART_SCROLLBAR_H
        };
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (int p : parts) {
            assertTrue(p >= 0x7000 && p <= 0x7FFF, "主要部品番号は 0x7000〜0x7FFF の予約領域にある: 0x" + Integer.toHexString(p));
            assertTrue(seen.add(p), "部品番号の重複なし: 0x" + Integer.toHexString(p));
        }
    }

    @Test
    void nodeAndBackgroundAndControlItemsUsePackedKeys() {
        String html = "<div id=\"card\" style=\"width:100px;height:50px;background:#336699\">"
                + "<input id=\"in\" type=\"text\" value=\"abc\">"
                + "<input id=\"chk\" type=\"checkbox\" checked>"
                + "<select id=\"sel\"><option value=\"1\">one</option></select>"
                + "</div>";
        io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost view = new io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost(
                html, 300, 200, io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK);
        try {
            java.util.List<TestItem> items = TestItems.of(view.ui());
            boolean foundNode = false, foundBg = false, foundInput = false, foundChk = false, foundSel = false;
            for (TestItem it : items) {
                int handle = PaintKeys.nodeHandleOf(it.key());
                int part = PaintKeys.partOrdinalOf(it.key());
                if (it.type() == ElementType.NODE && "card".equals(it.id())) {
                    foundNode = true;
                    assertTrue(handle > 0, "card NODE item has positive node handle");
                    assertEquals(PaintKeys.PART_NODE, part, "card NODE has PART_NODE");
                } else if ("card_bg".equals(it.id())) {
                    foundBg = true;
                    assertTrue(handle > 0, "card_bg item has positive node handle");
                    assertEquals(PaintKeys.PART_BG, part, "card_bg has PART_BG");
                } else if ("in_input".equals(it.id())) {
                    foundInput = true;
                    assertTrue(handle > 0, "in_input item has positive node handle");
                    assertEquals(PaintKeys.PART_INPUT, part, "in_input has PART_INPUT");
                } else if ("chk_input".equals(it.id())) {
                    foundChk = true;
                    assertTrue(handle > 0, "chk_input item has positive node handle");
                    assertEquals(PaintKeys.PART_CHECKBOX, part, "chk_input has PART_CHECKBOX");
                } else if ("sel_select".equals(it.id())) {
                    foundSel = true;
                    assertTrue(handle > 0, "sel_select item has positive node handle");
                    assertEquals(PaintKeys.PART_SELECT, part, "sel_select has PART_SELECT");
                }
            }
            assertTrue(foundNode, "card NODE item found");
            assertTrue(foundBg, "card_bg item found");
            assertTrue(foundInput, "in_input item found");
            assertTrue(foundChk, "chk_input item found");
            assertTrue(foundSel, "sel_select item found");

            // SceneQuery lookup test
            io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode cardNode = view.root().getNodeById("card");
            assertNotNull(cardNode);
            int cardHandle = cardNode.nodeId();
            var cardLoc = view.ui().locate(cardNode);
            assertNotNull(cardLoc, "SceneQuery locates card node");
            assertEquals(cardHandle, cardLoc.nodeId());

            // 走査器（SceneWalker）は描く項目の文脈から祖先（クリップの持ち主）の姿勢を引ける（BX-229・BX-234）
            SceneWalker walker = new SceneWalker();
            TestItem[] bg = new TestItem[1];
            SceneWalker.Resolved[] owner = new SceneWalker.Resolved[1];
            boolean[] noSuchOwner = {false};
            walker.run(PreparedFrame.full(view.ui().renderFrame(null, null, 1000)), io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D.IDENTITY, new Painter() {
                @Override public void syncLayers(List<SceneWalker.Group> want, io.github.bulixengine.core.l4_paint.scene_traversal.LayerContext at) { }
                @Override public void drawItem(io.github.bulixengine.core.l4_paint.paint_item.PaintItem el, LayerContext.Item item, float flat) {
                    if (!"card_bg".equals(el.id())) return;
                    bg[0] = io.github.bulixengine.test_support.page_samples.TestItems.value(el);
                    owner[0] = item.owner(PaintKeys.nodeKeyOf(cardHandle));
                    noSuchOwner[0] = item.owner(PaintKeys.nodeKeyOf(cardHandle + 10_000)) == null;
                }
            }, null);
            assertNotNull(bg[0], "card_bg is drawn");
            assertEquals(cardHandle, PaintKeys.nodeHandleOf(bg[0].key()));
            assertEquals(PaintKeys.PART_BG, PaintKeys.partOrdinalOf(bg[0].key()));
            assertNotNull(owner[0], "the card anchor is an ancestor of card_bg");
            assertTrue(noSuchOwner[0], "a box that is not an ancestor has no pose");
        } finally {
            view.close();
        }
    }

    @Test
    void remainingPartOrdinalsAreDistinctAndInReservedNamespace() {
        int[] parts = {
                PaintKeys.PART_NODE,
                PaintKeys.PART_BG,
                PaintKeys.PART_BORDER,
                PaintKeys.PART_INPUT,
                PaintKeys.PART_CHECKBOX,
                PaintKeys.PART_RADIO,
                PaintKeys.PART_SELECT,
                PaintKeys.PART_CANVAS,
                PaintKeys.PART_SCENE,
                PaintKeys.PART_MEDIA,
                PaintKeys.PART_PLACEHOLDER,
                PaintKeys.PART_SCROLLBAR_V,
                PaintKeys.PART_SCROLLBAR_H,
                PaintKeys.PART_SCROLLBAR_TRACK_V,
                PaintKeys.PART_SCROLLBAR_TRACK_H,
                PaintKeys.PART_PROGRESS,
                PaintKeys.PART_CIRCLE_BORDER,
                PaintKeys.PART_SCROLLBAR_NODE_V,
                PaintKeys.PART_SCROLLBAR_NODE_H,
                PaintKeys.PART_SCROLL_CONTENT
        };
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (int p : parts) {
            assertTrue(p >= 0x7000 && p <= 0x7FFF, "Part ordinal 0x" + Integer.toHexString(p) + " must be in 0x7000..0x7FFF");
            assertTrue(seen.add(p), "Part ordinal 0x" + Integer.toHexString(p) + " must be distinct");
        }
    }

    @Test
    void bordersProgressScrollbarsAndScrollContentUsePackedKeys() {
        String html = "<div id=\"container\" style=\"width:100px;height:60px;overflow:scroll;border:2px solid #ff0000;border-radius:4px;\">"
                + "<progress id=\"prog\" value=\"40\" max=\"100\" style=\"width:80px;height:10px;\"></progress>"
                + "<div id=\"content\" style=\"width:150px;height:120px;\">hello</div>"
                + "</div>";
        io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost view = new io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost(
                html, 300, 200, io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK);
        try {
            java.util.List<TestItem> items = TestItems.of(view.ui());
            boolean foundProg = false, foundBorder = false, foundSbV = false, foundSbVt = false, foundScrollc = false;
            for (TestItem it : items) {
                int handle = PaintKeys.nodeHandleOf(it.key());
                int part = PaintKeys.partOrdinalOf(it.key());
                if ("prog_progress".equals(it.id())) {
                    foundProg = true;
                    assertTrue(handle > 0, "prog_progress has positive node handle");
                    assertEquals(PaintKeys.PART_PROGRESS, part, "prog_progress has PART_PROGRESS");
                } else if ("container_b_round".equals(it.id())) {
                    foundBorder = true;
                    assertTrue(handle > 0, "container_b_round has positive node handle");
                    assertEquals(PaintKeys.PART_BORDER, part, "container_b_round has PART_BORDER");
                } else if (it.id() != null && it.id().endsWith("_sb_v")) {
                    foundSbV = true;
                    assertTrue(handle > 0, "scrollbar thumb has positive node handle");
                    assertEquals(PaintKeys.PART_SCROLLBAR_V, part, "scrollbar thumb has PART_SCROLLBAR_V");
                } else if (it.id() != null && it.id().endsWith("_sb_vt")) {
                    foundSbVt = true;
                    assertTrue(handle > 0, "scrollbar track has positive node handle");
                    assertEquals(PaintKeys.PART_SCROLLBAR_TRACK_V, part, "scrollbar track has PART_SCROLLBAR_TRACK_V");
                } else if (it.id() != null && it.id().endsWith("_scrollc")) {
                    foundScrollc = true;
                    assertTrue(handle > 0, "scrollc node has positive node handle");
                    assertEquals(PaintKeys.PART_SCROLL_CONTENT, part, "scrollc node has PART_SCROLL_CONTENT");
                }
            }
            assertTrue(foundProg, "prog_progress found");
            assertTrue(foundBorder, "container_b_round found");
            assertTrue(foundSbV, "scrollbar thumb found");
            assertTrue(foundSbVt, "scrollbar track found");
            assertTrue(foundScrollc, "scrollc node found");
        } finally {
            view.close();
        }
    }

    @Test
    void parentKeyMatchesParentNodeKey() {
        String html = "<div id=\"box\" style=\"width:100px;height:50px;background:#112233;\">"
                + "<span id=\"txt\">Sample</span>"
                + "</div>";
        io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost view = new io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost(
                html, 300, 200, io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK);
        try {
            java.util.List<TestItem> items = TestItems.of(view.ui());
            io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode boxNode = view.root().getNodeById("box");
            assertNotNull(boxNode);
            long expectedBoxNodeKey = PaintKeys.nodeKeyOf(boxNode.nodeId());

            boolean verifiedBg = false;
            for (TestItem it : items) {
                if ("box_bg".equals(it.id())) {
                    assertEquals(expectedBoxNodeKey, it.parentKey(), "box_bg hints.parentKey matches box nodeKey");
                    assertEquals("box", it.parentId(), "box_bg hints.parentId matches 'box'");
                    verifiedBg = true;
                }
            }
            assertTrue(verifiedBg, "box_bg parentKey was verified");
        } finally {
            view.close();
        }
    }
}

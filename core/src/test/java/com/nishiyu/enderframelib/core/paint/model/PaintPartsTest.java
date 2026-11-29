package com.nishiyu.enderframelib.core.paint.model;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

/**
 * M3b-4.30e: 描画 ID は持ち主の節の鍵と部品の番号から組む（{@link PaintParts}）。
 * <ul>
 *   <li>部品の番号から綴りが 1 つに決まり、綴りの違う部品は番号も違う（族の領域が重ならない）</li>
 *   <li>文字列を作らずに比べる口（{@code idIs}・{@code isPart}）が、組んだ ID と同じ答えを返す</li>
 *   <li>以前の綴り（生成器が文字列で組んでいた ID）と同じ綴りになる</li>
 *   <li>文書の外の木の節（番号 0）は ID を綴った文字列の鍵に落ち、ID は鍵の原子の名前</li>
 * </ul>
 */
class PaintPartsTest {
    private static final String OWNER = "~42";
    private static final int NODE = 42;

    @Test
    void partsSpellTheSameIdsAsTheOldStringSpelling() {
        Map<Integer, String> expected = new HashMap<>();
        expected.put(PaintKeys.PART_NODE, OWNER);
        expected.put(PaintKeys.PART_BG, OWNER + "_bg");
        expected.put(PaintKeys.PART_BORDER, OWNER + "_b_round");
        expected.put(PaintKeys.PART_CIRCLE_BORDER, OWNER + "_cb");
        expected.put(PaintKeys.PART_INPUT, OWNER + "_input");
        expected.put(PaintKeys.PART_CHECKBOX, OWNER + "_input");
        expected.put(PaintKeys.PART_PLACEHOLDER, OWNER + "_ph");
        expected.put(PaintKeys.PART_SCROLL_CONTENT, OWNER + "_scrollc");
        expected.put(PaintKeys.PART_SCROLLBAR_NODE_V, OWNER + "_scrollv");
        expected.put(PaintKeys.PART_SCROLLBAR_TRACK_H, OWNER + "_sb_ht");
        expected.put(PaintParts.SVG, OWNER + "_svg");
        expected.put(PaintParts.BACKDROP, OWNER + "_backdrop");
        expected.put(PaintParts.text(0), OWNER + "_txt_0");
        expected.put(PaintParts.text(12345), OWNER + "_txt_12345");
        expected.put(PaintParts.backgroundTile(0, 0), OWNER + "_bgl0_0");
        expected.put(PaintParts.backgroundTile(2, 517), OWNER + "_bgl2_517");
        expected.put(PaintParts.maskTile(0, 1), OWNER + "_mask0_1");
        expected.put(PaintParts.fragmentTile(3, 1, 2), OWNER + "_f3_bgl1_2");
        expected.put(PaintParts.legendRing(2), OWNER + "_b_round_2");
        expected.put(PaintParts.borderImage(8), OWNER + "_bi8");
        expected.put(PaintParts.borderSide(0, 0), OWNER + "_b_top");
        expected.put(PaintParts.borderSide(3, 9), OWNER + "_b_left_9");
        expected.put(PaintParts.outlineSide(1, 0), OWNER + "_o_right");
        expected.put(PaintParts.outlineSide(2, 300), OWNER + "_o_bottom_300");
        expected.put(PaintParts.textShadowAnchor(7), OWNER + "_tsh7");
        expected.put(PaintParts.fragment(5), OWNER + "_frag_5");
        expected.put(PaintParts.fragmentRing(6), OWNER + "_b_round_6");
        expected.put(PaintParts.firstLineBackground(1), OWNER + "_flbg_1");
        expected.put(PaintParts.fragmentSide(2, 11), OWNER + "_b_bottom_11");
        expected.put(PaintParts.shadow(0), OWNER + "_shadow_0");
        expected.put(PaintParts.insetShadow(3), OWNER + "_shadow_in3");
        for (Map.Entry<Integer, String> e : expected.entrySet()) {
            long key = PaintKeys.keyOf(NODE, e.getKey());
            assertEquals(e.getValue(), PaintParts.idOf(OWNER, key), "部品 0x" + Integer.toHexString(e.getKey()));
            assertTrue(PaintParts.idIs(OWNER, key, e.getValue()), "idIs: " + e.getValue());
            assertTrue(PaintParts.isPart(OWNER, key, e.getValue().substring(OWNER.length())), "isPart: " + e.getValue());
        }
        assertEquals(PaintParts.CANVAS_BG_ID, PaintParts.idOf(null, PaintKeys.keyOf(NODE, PaintParts.CANVAS_BG)),
                "キャンバスの背景の ID は持ち主に依らない");
        assertNull(PaintParts.idOf(OWNER, 0L), "鍵の無い命令は ID を持たない");
    }

    @Test
    void everyPartNumberSpellsADistinctIdAndTheComparisonsAgreeWithIt() {
        Map<String, Integer> seen = new HashMap<>();
        int spelled = 0;
        for (int part = 0; part <= 0xFFFF; part++) {
            if (part == PaintParts.CANVAS_BG) continue;
            String id = PaintParts.idOf(OWNER, part);
            if (id.contains("_part")) continue; // 使わない番号
            spelled++;
            long key = PaintKeys.keyOf(NODE, part);
            assertTrue(PaintParts.idIs(OWNER, key, id), "idIs が組んだ ID を認めない: " + id);
            assertFalse(PaintParts.idIs(OWNER, key, id + "0"), "idIs が後ろに続く数字を認めた: " + id);
            assertFalse(PaintParts.idIs("x" + OWNER, key, id), "idIs が別の持ち主を認めた: " + id);
            assertTrue(PaintParts.isPart(OWNER, key, id.substring(OWNER.length())), "isPart: " + id);
            Integer prev = seen.put(id, part);
            // 同じ綴りを 2 つの番号が持つのは、以前から同じ綴りだった部品だけ（フォームの部品・角丸の枠線の 2 つの族・枠線の辺の片の 2 つの族）
            if (prev != null) {
                assertTrue(id.endsWith("_input") || id.contains("_b_round_") || id.matches(".*_b_(top|right|bottom|left)_[0-9]+"),
                        "綴りが重なった: " + id + " 0x"
                        + Integer.toHexString(prev) + " / 0x" + Integer.toHexString(part));
            }
        }
        assertTrue(spelled > 40_000, "前提: 族の領域が番号を使う: " + spelled);
    }

    @Test
    void detachedOwnersFallBackToStringKeysWhoseAtomNameIsTheId() {
        String owner = "detached-owner-4-30e";
        long key = PaintParts.keyOf(0, owner, PaintParts.text(3));
        assertTrue(PaintParts.isStringKey(key), "番号 0 の節は文字列の鍵");
        assertEquals(owner + "_txt_3", PaintParts.idOf(owner, key));
        assertEquals(owner + "_txt_3", PaintParts.idOf(null, key), "文字列の鍵の ID は持ち主に依らず原子の名前");
        assertTrue(PaintParts.idIs(owner, key, owner + "_txt_3"));
        assertTrue(PaintParts.isPart(owner, key, "_txt_3"));
        assertFalse(PaintParts.isPart(owner, key, "_txt_30"));
        assertEquals(PaintKeys.keyOf(NODE, PaintKeys.PART_BG), PaintParts.keyOf(NODE, owner, PaintKeys.PART_BG),
                "文書の中の節は番号の鍵");
    }
}

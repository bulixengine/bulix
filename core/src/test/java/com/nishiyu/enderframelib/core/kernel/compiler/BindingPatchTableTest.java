package com.nishiyu.enderframelib.core.kernel.compiler;

import static org.junit.jupiter.api.Assertions.*;

import com.nishiyu.enderframelib.core.dom.node.HtmlDocument;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.parser.HtmlParser;
import com.nishiyu.enderframelib.core.dom.node.NodeIds;
import org.junit.jupiter.api.Test;

class BindingPatchTableTest {

    private static final String PAGE = """
            <div id="hud"><div id="bar" class="bar" style="width: {{hp_pct}}%; height: 4px"></div>
            <div id="fade" style="opacity: {{alpha}}"></div>
            <div id="two" style="width: {{hp_pct}}%"></div>
            <div id="mixed" style="width: calc({{a}}% - 2px)"></div>
            <div id="size" style="font-size: {{fs}}px; flex-grow: {{grow}}"></div></div>
            """;

    private static HtmlDocument doc() {
        return (HtmlDocument) HtmlParser.parseDocument(PAGE);
    }

    @Test
    void compilesStyleBindingsIntoDirectPatches() {
        HtmlDocument d = doc();
        HtmlNode root = d;
        BindingPatchTable t = new BindingPatchTable(d.nodeIds());
        int n = t.compile(root);
        assertEquals(5, n, "hp_pct x2 / alpha / fs / grow（calc() 混在は対象外）");
        assertTrue(t.hasKey("hp_pct"));
        assertTrue(t.hasKey("alpha"));
        assertFalse(t.hasKey("a"), "式の中の置換は従来経路");
    }

    @Test
    void registerGrowsColumnsForLateNodes() {
        NodeIds arena = new NodeIds(8);
        BindingPatchTable t = new BindingPatchTable(arena);
        t.register("k", 5000, BindingPatchTable.F_WIDTH_PX);
        assertTrue(Float.isNaN(t.get(BindingPatchTable.F_WIDTH_PX, 5000)), "未使用の節番号でも欄が伸びる");
        assertThrows(IllegalArgumentException.class, () -> t.register("k", -1, 0));
        assertThrows(IllegalArgumentException.class, () -> t.register("k", 1, 99));
    }

    private static final java.util.Set<String> ALL =
            java.util.Set.of(com.nishiyu.enderframelib.core.dom.TemplateDeps.ALWAYS);

    private static String inlineOf(HtmlNode n) {
        java.util.Map<String, String> m = new java.util.TreeMap<>();
        for (var decl : com.nishiyu.enderframelib.core.css.CssSyntax.parseDeclarationList(n.getAttributeOr("style", ""))) {
            m.put(decl.name(), decl.valueText());
        }
        if (n.inlineOverlay() != null) n.inlineOverlay().overlayInline(n, m);
        return m.toString();
    }

    private static String cascadedWidth(HtmlNode n, com.nishiyu.enderframelib.core.css.StyleSheet sheet) {
        return com.nishiyu.enderframelib.core.css.StyleResolver.resolveDeclarations(n, java.util.Map.of(), sheet, null).toMap().get("width");
    }

    @Test
    void numericBindingsGoToTheTableAndNeverRewriteTheStyleAttribute() {
        HtmlDocument d = doc();
        var binder = new com.nishiyu.enderframelib.core.dom.ReactiveDomBinder();
        java.util.Map<String, String> values = new java.util.HashMap<>();
        values.put("hp_pct", "30");
        values.put("alpha", "0.75");
        values.put("fs", "12");
        values.put("grow", "2");
        values.put("a", "5");
        assertTrue(binder.sync(d, values, java.util.Map.of(), ALL));
        var table = binder.patchTable();
        assertNotNull(table);
        HtmlNode bar = d.getElementById("bar");
        assertEquals(30f, table.get(BindingPatchTable.F_WIDTH_PCT, bar.nodeId()));
        assertEquals(0.75f, table.get(BindingPatchTable.F_OPACITY, d.getElementById("fade").nodeId()));
        assertEquals(12f, table.get(BindingPatchTable.F_FONT_SIZE_PX, d.getElementById("size").nodeId()));

        // 属性には数値バインディングの宣言が残らない（文字列置換＋再パースの二重コストを払わない）
        assertEquals("height: 4px", bar.getAttribute("style").trim());
        assertEquals("", d.getElementById("two").getAttribute("style").trim());
        // 式の中の置換は従来の属性経路
        assertTrue(d.getElementById("mixed").getAttribute("style").contains("calc(5% - 2px)"));
        // スタイル解決が読む宣言（属性＋重ね書き）には値が揃っている
        assertEquals("{height=4px, width=30%}", inlineOf(bar));
        assertEquals("{opacity=0.75}", inlineOf(d.getElementById("fade")));
        assertEquals("{flex-grow=2, font-size=12px}", inlineOf(d.getElementById("size")));

        values.put("hp_pct", "55");
        assertTrue(binder.sync(d, values, java.util.Map.of(), java.util.Set.of("hp_pct")));
        assertEquals(55f, table.get(BindingPatchTable.F_WIDTH_PCT, d.getElementById("two").nodeId()));
        assertEquals("{height=4px, width=55%}", inlineOf(bar));
    }

    @Test
    void changedPatchedNodesAreReportedAndTheCascadeReadsTheNewValue() {
        HtmlDocument d = doc();
        var binder = new com.nishiyu.enderframelib.core.dom.ReactiveDomBinder();
        java.util.Map<String, String> values = new java.util.HashMap<>(java.util.Map.of("hp_pct", "30", "alpha", "1",
                "fs", "10", "grow", "1", "a", "1"));
        binder.sync(d, values, java.util.Map.of(), ALL);
        binder.drainChangedNodes();
        HtmlNode bar = d.getElementById("bar");
        // 文書のシートの宣言の記憶が style 属性の解いた組を覚えていても、直接書き込み値は重ねるたびに読む（M3f-2。属性の版で捨てさせない）
        var sheet = com.nishiyu.enderframelib.core.css.CssParser.parse("", 800);
        assertEquals("30%", cascadedWidth(bar, sheet));

        values.put("hp_pct", "31");
        assertTrue(binder.sync(d, values, java.util.Map.of(), java.util.Set.of("hp_pct")));
        var changed = binder.drainChangedNodes();
        assertTrue(changed.contains(bar), "再スタイルの印を付ける対象に載る");
        assertTrue(changed.contains(d.getElementById("two")));
        assertFalse(changed.contains(d.getElementById("fade")), "無関係の節は載らない");
        assertEquals("31%", cascadedWidth(bar, sheet), "新しい直接書き込み値がカスケードに届く");
        assertEquals("31%", cascadedWidth(bar, null), "宣言の記憶の無いカスケードも同じ");
        assertFalse(binder.drainLayoutTreeChanged(), "見た目だけの更新は箱の木を作り直さない");

        assertFalse(binder.sync(d, values, java.util.Map.of(), java.util.Set.of("hp_pct")), "同じ値なら何も変えない");
    }

    @Test
    void nonNumericValueFallsBackToTheAttributePathAndBack() {
        HtmlDocument d = doc();
        var binder = new com.nishiyu.enderframelib.core.dom.ReactiveDomBinder();
        java.util.Map<String, String> values = new java.util.HashMap<>(java.util.Map.of("hp_pct", "30", "alpha", "1",
                "fs", "10", "grow", "1", "a", "1"));
        binder.sync(d, values, java.util.Map.of(), ALL);
        HtmlNode bar = d.getElementById("bar");

        values.put("hp_pct", "auto");
        binder.sync(d, values, java.util.Map.of(), java.util.Set.of("hp_pct"));
        assertTrue(Float.isNaN(binder.patchTable().get(BindingPatchTable.F_WIDTH_PCT, bar.nodeId())),
                "数値でなくなったら直接書き込みを取り消す");
        assertEquals("{height=4px, width=auto%}", inlineOf(bar), "従来の属性経路に戻る（値は利用側が弾く）");

        values.put("hp_pct", "40");
        binder.sync(d, values, java.util.Map.of(), java.util.Set.of("hp_pct"));
        assertEquals("{height=4px, width=40%}", inlineOf(bar));
        assertEquals("height: 4px", bar.getAttribute("style").trim());
    }

    @Test
    void duplicatedPropertyInOneStyleStaysOnTheAttributePath() {
        HtmlDocument d = (HtmlDocument) HtmlParser.parseDocument(
                "<div id=\"x\" style=\"width: {{k}}px; width: 5px\"></div>");
        var binder = new com.nishiyu.enderframelib.core.dom.ReactiveDomBinder();
        binder.sync(d, new java.util.HashMap<>(java.util.Map.of("k", "9")), java.util.Map.of(), ALL);
        HtmlNode x = d.getElementById("x");
        assertNull(x.inlineOverlay(), "後ろの width が勝つ宣言順を壊さない");
        assertTrue(x.getAttribute("style").contains("width: 9px"));
    }

    @Test
    void cssNumberFormattingNeverUsesExponentNotation() {
        assertEquals("30", BindingPatchTable.css(30f));
        assertEquals("0.75", BindingPatchTable.css(0.75f));
        assertEquals("-2", BindingPatchTable.css(-2f));
        assertFalse(BindingPatchTable.css(0.00001f).contains("E"));
        assertFalse(BindingPatchTable.css(1.0e10f + 0.5f).contains("E"));
    }

    @Test
    void directSetClearsWithNaNAndOnlyDirtiesOnChange() {
        HtmlDocument d = doc();
        HtmlNode bar = d.getElementById("bar");
        BindingPatchTable t = new BindingPatchTable(bar.nodeIds());
        int id = bar.nodeId();
        assertTrue(t.set(id, BindingPatchTable.F_WIDTH_PCT, 10f));
        assertFalse(t.set(id, BindingPatchTable.F_WIDTH_PCT, 10f));
        assertTrue(t.set(id, BindingPatchTable.F_WIDTH_PCT, Float.NaN));
        assertTrue(Float.isNaN(t.get(BindingPatchTable.F_WIDTH_PCT, id)));
        assertFalse(t.set(id + 5000, BindingPatchTable.F_OPACITY, Float.NaN), "未確保の添字へ NaN は書かない");
        assertNull(BindingPatchTable.parsePatch("width: calc({{a}}% - 2px)"));
        assertNull(BindingPatchTable.parsePatch("opacity: {{a}} !important"));
        assertEquals("hp", BindingPatchTable.parsePatch(" Width : {{ hp }}% ").key());
    }

    /**
     * 列を広げても前の値は残り、広げた領域は「書かれていない」（NaN）。列は {@code OffHeapFloatColumn} の 1 種類で、広げるときは前の列の頭を
     * 一括で写す（M6a-7 B6。以前は {@code OffHeapColumns.Floats} を 1 つずつ写していた）。
     */
    @Test
    void growingTheColumnsKeepsOldValuesAndLeavesNewSlotsUnwritten() {
        NodeIds arena = new NodeIds(8);
        BindingPatchTable t = new BindingPatchTable(arena);
        assertTrue(t.set(0, BindingPatchTable.F_OPACITY, 0.25f));
        assertTrue(t.set(3, BindingPatchTable.F_WIDTH_PCT, 42f));
        assertTrue(t.set(5000, BindingPatchTable.F_HEIGHT_PX, 7f), "列の外の添字へ書くと広げる");
        assertEquals(0.25f, t.get(BindingPatchTable.F_OPACITY, 0), "広げる前の値は残る");
        assertEquals(42f, t.get(BindingPatchTable.F_WIDTH_PCT, 3));
        assertEquals(7f, t.get(BindingPatchTable.F_HEIGHT_PX, 5000));
        for (int id : new int[]{1, 7, 8, 4999, 5001}) {
            for (int f = 0; f < BindingPatchTable.FIELD_COUNT; f++) {
                assertTrue(Float.isNaN(t.get(f, id)), "書いていない欄は NaN: " + f + "@" + id);
            }
        }
        assertTrue(Float.isNaN(t.get(BindingPatchTable.F_OPACITY, 5000)), "広げた領域の別の欄も NaN");
    }
}

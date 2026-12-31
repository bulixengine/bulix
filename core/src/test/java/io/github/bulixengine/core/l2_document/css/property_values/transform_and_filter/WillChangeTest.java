package io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * {@code will-change}（BX-297。CSS Will Change 1 §3.1）の効果: 挙げたプロパティが初期値でない値で重ねの文脈を作るなら重ねの文脈を作り、
 * 流れの外の子孫の包含ブロックを作るなら包含ブロックを作る（{@code z-index} は位置指定の箱か flex・grid の項目だけ、{@code position} は
 * {@code absolute} だけ）。ほかの名前は何もしない。構文と算出値は WPT の {@code css-will-change/parsing}（{@code WptParsingRatchetTest}）、
 * 層にする理由は {@code LayerizationTest}・{@code RetainedLayersTest}。
 */
class WillChangeTest {
    private static final int GREEN = 0xff008000, RED = 0xffff0000;

    @Test
    void namesMapToTheirEffects() {
        int sc = WillChange.STACKING, fixed = WillChange.CONTAINS_FIXED, comp = WillChange.COMPOSITE, root = WillChange.BACKDROP_ROOT;
        assertEquals(0, WillChange.bits("auto"));
        assertEquals(0, WillChange.bits(null));
        assertEquals(0, WillChange.bits("height, scroll-position, contents, foo"));
        assertEquals(sc | fixed | comp, WillChange.bits("Transform"));
        assertEquals(sc | fixed | comp, WillChange.bits("scroll-position, translate"));
        assertEquals(sc | comp | root, WillChange.bits("opacity"));
        assertEquals(sc | fixed | root, WillChange.bits("filter"));
        assertEquals(sc | fixed, WillChange.bits("contain"));
        assertEquals(sc, WillChange.bits("isolation"));
        assertEquals(sc | WillChange.CONTAINS_ABSOLUTE, WillChange.bits("position"));
        assertEquals(WillChange.Z_INDEX, WillChange.bits("z-index"));
        assertEquals(sc | fixed | comp, WillChange.bits("isolation, rotate"));
    }

    /** 重ねの文脈: 中の相対配置の子（z-index が負）は、文脈があれば親の背景の上、無ければ根の文脈で親の背景の下に描く。 */
    @Test
    void namesThatWouldCreateAStackingContextCreateOne() {
        String doc = "<style>body{margin:0}div{width:100px;height:100px}#wc{%s;background:red}"
                + "#child{position:relative;z-index:-1;background:green}</style><div id=wc><div id=child></div></div>";
        for (String hint : new String[]{"will-change:opacity", "will-change:isolation", "will-change:mix-blend-mode", "will-change:transform",
                "will-change:filter", "will-change:z-index;position:relative", "will-change:height, clip-path"}) {
            assertEquals(GREEN, pixel(doc.formatted(hint), 50, 50), hint + " が重ねの文脈を作らない");
        }
        for (String hint : new String[]{"will-change:height", "will-change:z-index", "will-change:auto", "color:black"}) {
            assertEquals(RED, pixel(doc.formatted(hint), 50, 50), hint + " が重ねの文脈を作った");
        }
    }

    /** 背景の範囲（Filter Effects 2 §2.1）: 中の {@code backdrop-filter} は、効果を挙げた箱より下（外の赤）を読まない。変形は区切らない。 */
    @Test
    void namesOfGroupEffectsBoundTheBackdrop() {
        String doc = "<style>body{margin:0;background:red}#wc{%s;width:100px;height:100px}#f{width:100px;height:100px;backdrop-filter:invert(1)}</style>"
                + "<div id=wc><div id=f></div></div>";
        for (String hint : new String[]{"will-change:opacity", "will-change:filter", "will-change:clip-path", "will-change:mask-image",
                "will-change:mix-blend-mode", "will-change:backdrop-filter", "clip-path:inset(0)"}) {
            assertEquals(RED, pixel(doc.formatted(hint), 50, 50), hint + " の外の背景を読んだ");
        }
        for (String hint : new String[]{"will-change:transform", "will-change:height", "color:black"}) {
            assertEquals(0xff00ffff, pixel(doc.formatted(hint), 50, 50), hint + " が背景の範囲を区切った");
        }
    }

    /** 包含ブロック: {@code fixed} の子は変形の系・フィルター・containment で親に置き、{@code position} では置かない（{@code absolute} だけ）。 */
    @Test
    void namesThatWouldCreateAContainingBlockCreateOne() {
        String fixed = "<style>body{margin:0}#wc{%s;margin:60px 0 0 60px;width:100px;height:100px}"
                + "#f{position:fixed;left:0;top:0;width:20px;height:20px;background:green}</style><div id=wc><div id=f></div></div>";
        for (String hint : new String[]{"will-change:transform", "will-change:translate", "will-change:filter", "will-change:perspective",
                "will-change:contain", "will-change:backdrop-filter"}) {
            assertEquals(GREEN, pixel(fixed.formatted(hint), 70, 70), hint + " が fixed の包含ブロックを作らない");
            assertEquals(0, pixel(fixed.formatted(hint), 10, 10) & 0xff000000, hint);
        }
        for (String hint : new String[]{"will-change:position", "will-change:opacity", "will-change:height"}) {
            assertEquals(GREEN, pixel(fixed.formatted(hint), 10, 10), hint + " が fixed の包含ブロックを作った");
        }
        String abs = fixed.replace("position:fixed", "position:absolute");
        assertEquals(GREEN, pixel(abs.formatted("will-change:position"), 70, 70), "position が absolute の包含ブロックを作らない");
        assertEquals(GREEN, pixel(abs.formatted("will-change:height"), 10, 10), "height が absolute の包含ブロックを作った");
    }

    /**
     * インラインの中に位置指定のブロックだけがある（WPT の {@code will-change-stacking-context-opacity-2}）: ブロックで分けた匿名の塊が行を持たず、
     * シーンを組むときに落ちた（BX-297 で見つけた。{@code will-change} に依らない）。位置指定の箱は描く。
     */
    @Test
    void anInlineHoldingOnlyAPositionedBlockBuildsItsScene() {
        String doc = "<style>html,body{margin:0}.indicator{position:absolute;width:100px;height:100px;background:green;z-index:1}"
                + ".w{%s;width:100px;height:100px}.top{position:absolute;width:100px;height:100px;background:green;z-index:3}</style>"
                + "<div class=indicator></div><span class=w><div class=top></div></span>";
        for (String hint : new String[]{"color:black", "will-change:opacity"}) assertEquals(GREEN, pixel(doc.formatted(hint), 50, 50), hint);
    }

    private static int pixel(String html, int x, int y) {
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(200, 200, 1f);
             StandaloneHost h = new StandaloneHost(html, 200, 200, FontResolver.FALLBACK)) {
            h.frame(1000, sw, true);
            return sw.pixmap().get(x, y);
        }
    }
}

package io.github.bulixengine.core.l4_paint.box_painting.border_and_background;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.ShadowList;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * BX-323B ②: {@code box-shadow}・{@code text-shadow} は宣言を読むときに影ごとの長さ・色・{@code inset} の型（{@link ShadowList}）にし、描画は
 * 要素の色で解くだけ（長さは算出の段で px）。以前は描くたびに算出値をカンマと空白で区切り直し、語ごとに字句へ分けて確かめた。
 */
class ShadowListTest {

    @Test
    void lengthsAreCompiledOnceAndColorsResolvedPerElement() {
        ShadowList l = ShadowList.parse("calc(2px + 10px) 6px 5px -2px RGB(255, 0, 0), INSET 0 0 0 20px CurrentColor, 1px 2px");
        List<BoxDecorations.Shadow> s = BoxDecorations.shadows(l, 0xFF00FF00);
        assertEquals(3, s.size());
        assertEquals(new BoxDecorations.Shadow(12, 6, 5, -2, 0xFFFF0000, false), s.get(0), "calc() は 1 つの長さ");
        assertEquals(new BoxDecorations.Shadow(0, 0, 0, 20, 0xFF00FF00, true), s.get(1), "大文字の INSET・CurrentColor");
        assertEquals(0xFF00FF00, s.get(2).color(), "色の無い影は要素の色");
        assertEquals(List.of(new BoxDecorations.Shadow(0, 0, 0, 0, 0xFF0000FF, false)),
                BoxDecorations.shadows(ShadowList.parse("0 0 blue"), 0xFF00FF00), "同じ値でも要素の色ごとに解く");
    }

    @Test
    void invalidShadowsMakeTheWholeValueEmpty() {
        assertTrue(ShadowList.isNone(ShadowList.parse("2px red")), "長さが 1 つ");
        assertTrue(ShadowList.isNone(ShadowList.parse("1px 1px red blue")), "色が 2 つ");
        assertTrue(ShadowList.isNone(ShadowList.parse("1px 1px 1px 1px 1px")), "長さが 5 つ");
        assertTrue(ShadowList.isNone(ShadowList.parse("1px 1px, bogus 1px 1px")), "1 つでも読めない影があれば全体が無効");
        assertSame(ShadowList.NONE, ShadowList.parse("none"));
        assertTrue(ShadowList.isNone(null));
        assertFalse(ShadowList.isNone(ShadowList.parse("1px 1px")));
        assertEquals(0f, BoxDecorations.shadows(ShadowList.parse("1px 1px -3px red"), 0).getFirst().blur(), "ぼかしは 0 以上");
    }
}

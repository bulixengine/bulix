package com.nishiyu.enderframelib.core.paint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.core.css.ShadowList;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * M9-3B ②: {@code box-shadow}・{@code text-shadow} は宣言を読むときに影ごとの長さ・色・{@code inset} の型（{@link ShadowList}）にし、描画は
 * 要素の色・字の大きさ・ビューポートで px に解くだけ。以前は描くたびに算出値をカンマと空白で区切り直し、語ごとに字句へ分けて確かめた。
 */
class ShadowListTest {

    @Test
    void lengthsAreCompiledOnceAndResolvedWithTheElementMetrics() {
        ShadowList l = ShadowList.parse("calc(2px + 1em) 1vh 0.5em -2px RGB(255, 0, 0), INSET 0 0 0 1rem CurrentColor, 1px 2px");
        List<BoxDecorations.Shadow> s = BoxDecorations.shadows(l, 0xFF00FF00, 800, 600, 10, 20);
        assertEquals(3, s.size());
        assertEquals(new BoxDecorations.Shadow(12, 6, 5, -2, 0xFFFF0000, false), s.get(0), "calc() と em・vh は要素の字の大きさ・ビューポート");
        assertEquals(new BoxDecorations.Shadow(0, 0, 0, 20, 0xFF00FF00, true), s.get(1), "大文字の INSET・CurrentColor と rem");
        assertEquals(0xFF00FF00, s.get(2).color(), "色の無い影は要素の色");
        assertEquals(List.of(new BoxDecorations.Shadow(0, 0, 0, 0, 0xFF0000FF, false)),
                BoxDecorations.shadows(ShadowList.parse("0 0 blue"), 0xFF00FF00, 800, 600, 10, 20), "同じ値でも要素の色ごとに解く");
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
        assertEquals(0f, BoxDecorations.shadows(ShadowList.parse("1px 1px -3px red"), 0, 800, 600, 16, 16).getFirst().blur(), "ぼかしは 0 以上");
    }
}

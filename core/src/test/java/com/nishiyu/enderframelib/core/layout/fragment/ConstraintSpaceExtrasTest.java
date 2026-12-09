package com.nishiyu.enderframelib.core.layout.fragment;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 付加の入力の合成（M8-7。決定 CV）。以前は表の枠線・サブグリッドの軸・段組の切り出しの印が排他の 1 スロットで、同時に持てなかった。
 * 3 つを別々の欄にして、どの組み合わせでも互いを消さず、値等価の鍵に全て入ることを確かめる。
 */
class ConstraintSpaceExtrasTest {
    private static ConstraintSpace base() {
        return new ConstraintSpace(100, Float.NaN, Float.NaN, Float.NaN, 0);
    }

    @Test
    void extrasCompose() {
        TableBorders.Edges edges = new TableBorders.Edges(1, 2, 3, 4);
        BreakToken token = new BreakToken(20, true, false);
        ConstraintSpace s = base().withBorders(edges).withBreakToken(token);
        assertEquals(edges, s.usedBorders());
        assertEquals(token, s.breakToken());
        // 後から別の欄を足しても、前の欄は消えない
        assertEquals(edges, s.withBreakToken(new BreakToken(40, true, true)).usedBorders());
        assertEquals(token, s.withBorders(new TableBorders.Edges(0, 0, 0, 0)).breakToken());
    }

    @Test
    void clearingTheLastExtraDropsTheBundle() {
        ConstraintSpace s = base().withBreakToken(new BreakToken(5, false, true));
        ConstraintSpace cleared = s.withBreakToken(null);
        assertNull(cleared.breakToken());
        assertNull(cleared.extras); // 全て無ければ束ごと無い（値等価で素の制約と同じ鍵）
        assertEquals(base(), cleared);
        assertEquals(base().hashCode(), cleared.hashCode());
    }

    @Test
    void everyExtraIsPartOfTheKey() {
        ConstraintSpace plain = base();
        ConstraintSpace withToken = plain.withBreakToken(new BreakToken(0, false, true));
        ConstraintSpace withEdges = plain.withBorders(new TableBorders.Edges(1, 1, 1, 1));
        assertNotEquals(plain, withToken);
        assertNotEquals(plain, withEdges);
        assertNotEquals(withToken, withEdges);
        assertNotEquals(withToken, plain.withBreakToken(new BreakToken(0, true, false)));
        assertEquals(withToken, plain.withBreakToken(new BreakToken(0, false, true)));
    }

    @Test
    void sameExtrasReturnTheSameInstance() {
        ConstraintSpace s = base().withBreakToken(new BreakToken(7, false, true));
        assertSame(s, s.withBreakToken(new BreakToken(7, false, true)));
    }

    @Test
    void otherDerivationsCarryTheExtras() {
        BreakToken token = new BreakToken(7, true, true);
        ConstraintSpace s = base().withBreakToken(token);
        assertEquals(token, s.withAvailableWidth(50).breakToken());
        assertEquals(token, s.withExclusions(Floats.Space.EMPTY).breakToken());
        assertEquals(token, s.asAdjusted().breakToken());
    }

    @Test
    void breakTokenTellsSlicesFromWholes() {
        assertTrue(new BreakToken(0, true, false).isSlice());
        assertTrue(new BreakToken(0, false, true).isSlice());
        assertTrue(!new BreakToken(0, false, false).isSlice());
    }
}

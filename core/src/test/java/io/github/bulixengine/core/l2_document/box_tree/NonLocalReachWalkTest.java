package io.github.bulixengine.core.l2_document.box_tree;

import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-334: {@code :has(~ X)} の持ち主は先行する兄弟の全てなので、台帳に兄弟が並ぶと（スタイルの無効化が持ち主を台帳へ書く）、節ごとに先頭まで
 * 歩くと兄弟の数の二乗になる。1 回の台帳の読みの間、限りなく歩いた兄弟で止まるので、挙げる数は兄弟の数に比例し、挙げる節の集合は変わらない。
 */
class NonLocalReachWalkTest {

    @Test
    void unboundedPrecedingWalksStopAtSiblingsAlreadyListed() {
        long[] calls = new long[3];
        int[] sizes = {500, 1000, 2000};
        for (int s = 0; s < 3; s++) {
            int n = sizes[s];
            HtmlElement body = HtmlElement.create("body");
            List<HtmlNode> kids = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                HtmlElement e = HtmlElement.create("i");
                body.appendChild(e);
                kids.add(e);
                if (i % 7 == 0) body.appendChild(new HtmlText(" "));
            }
            NonLocalReach reach = new NonLocalReach();
            reach.read(CssParser.parse("i:has(~ .a) { color: red }", 400));
            Set<HtmlNode> listed = Collections.newSetFromMap(new IdentityHashMap<>());
            long[] c = {0};
            for (int k = n - 1; k >= 0; k -= (k % 3 == 0 ? 2 : 1)) { // 後ろから、飛び飛びに台帳の節を読む
                reach.reach(kids.get(k), false, false, x -> { c[0]++; listed.add(x); }, x -> { });
            }
            for (int i = 0; i < n - 1; i++) assertTrue(listed.contains(kids.get(i)), "先行する兄弟は全て持ち主: " + i);
            reach.clear();
            calls[s] = c[0];
            assertTrue(c[0] <= 2L * n + 4, "挙げる数は兄弟の数に比例: n=" + n + " " + c[0]);
        }
        assertEquals(calls[2] / 4, calls[0], calls[0] / 4.0 + 4, "倍の兄弟で倍の数");
    }

    @Test
    void walksFromTheFrontAlsoReachEverySibling() {
        HtmlElement body = HtmlElement.create("body");
        List<HtmlNode> kids = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            HtmlElement e = HtmlElement.create("i");
            body.appendChild(e);
            kids.add(e);
        }
        NonLocalReach reach = new NonLocalReach();
        reach.read(CssParser.parse("i:has(~ .a) { color: red }", 400));
        Set<HtmlNode> listed = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int k : new int[]{10, 3, 40, 20, 49}) reach.reach(kids.get(k), false, false, listed::add, x -> { });
        for (int i = 0; i < 49; i++) assertTrue(listed.contains(kids.get(i)), "前から読んでも全て: " + i);
    }
}

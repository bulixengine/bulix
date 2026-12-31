package io.github.bulixengine.core.l2_document.css.selector_matching;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.css.element_state.SiblingHasScan;
import io.github.bulixengine.core.l2_document.css.element_state.StateLookup;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-334: 兄弟を対象にする {@code :has()} の照合が調べる候補の数（{@link SiblingHasScan#visits}）。1 回のスタイル計算のように全ての兄弟を
 * 文書の順に照合し直すとき、単純な {@code :has(+ X)} は持ち主ごとに隣の 1 個だけ、単純な {@code :has(~ X)} は同じ親につき 1 度だけ後ろから
 * 調べ、どちらも兄弟の数に比例する。答えは作業域なしの照合（前から 1 つずつ調べる）と一致する。以前は持ち主ごとに後続の兄弟とその部分木を
 * 全て列挙し、一致した後も続けた（兄弟の数の二乗）。
 */
class SiblingHasScanTest {

    /** 作業域を持つ問い合わせ先（状態は全て無し）。 */
    private static final class Pass implements StateLookup {
        final SiblingHasScan scan = new SiblingHasScan();

        @Override
        public ElementState stateOf(HtmlNode node) {
            return ElementState.NONE;
        }

        @Override
        public SiblingHasScan siblingHasScan() {
            return scan;
        }
    }

    private static List<HtmlNode> items(int n, int activeAt) {
        StringBuilder html = new StringBuilder("<html><body>");
        for (int i = 0; i < n; i++) html.append(i == activeAt ? "<i class=active></i>" : "<i></i>").append(i % 5 == 0 ? " t " : "");
        Document doc = DocumentLoader.parseDocument(html.append("</body></html>").toString(), null, 400, 300);
        List<HtmlNode> out = new ArrayList<>();
        collect(doc.root, out);
        return out;
    }

    private static void collect(HtmlNode n, List<HtmlNode> out) {
        if ("i".equals(n.tag)) out.add(n);
        for (HtmlNode c : n.children()) collect(c, out);
    }

    /** 全ての {@code <i>} を文書の順に照合し、調べた候補の数を返す（答えは作業域なしの照合と比べる）。 */
    private static long recalc(String selector, int n, int activeAt) {
        Selector sel = SelectorParser.parse(selector);
        List<HtmlNode> kids = items(n, activeAt);
        Pass pass = new Pass();
        for (HtmlNode k : kids) {
            assertEquals(SelectorMatcher.matches(sel, k), SelectorMatcher.matches(sel, k, pass), selector + " の答え " + kids.indexOf(k));
        }
        return pass.scan.visits();
    }

    @Test
    void adjacentHasVisitsOneCandidatePerOwner() {
        for (int n : new int[]{500, 1000, 2000}) {
            long v = recalc("i:has(+ .active)", n, n - 1);
            assertTrue(v <= n, "+ は持ち主ごとに隣の 1 個だけ: n=" + n + " visits=" + v);
        }
    }

    @Test
    void laterSiblingHasVisitsGrowLinearly() {
        for (double where : new double[]{-1, 0, 1, 0.5}) { // 一致なし・先頭・末尾・中ほど（件数に対する位置）
            long[] v = new long[3];
            int[] sizes = {500, 1000, 2000};
            for (int s = 0; s < 3; s++) v[s] = recalc("i:has(~ .active)", sizes[s], where < 0 ? -1 : (int) Math.min(sizes[s] - 1, where * sizes[s]));
            String activeAt = String.valueOf(where);
            assertTrue(v[2] <= 2L * 2000 + 10, "~ は同じ親につき 1 度だけ後ろから: " + Arrays.toString(v) + " at " + activeAt);
            assertTrue(v[2] < 4.8 * Math.max(1, v[0]) + 10, "~ の訪問は兄弟の数に比例: " + Arrays.toString(v) + " at " + activeAt);
        }
    }

    /** 兄弟の結合子だけの連なり（{@code ~ A + X}）は後続の兄弟だけを調べ、部分木へは降りない。答えは作業域なしと一致する。 */
    @Test
    void siblingChainsDoNotDescendIntoSubtrees() {
        long v = recalc("i:has(~ i + .active)", 300, 299);
        assertTrue(v <= 300L * 300, "後続の兄弟だけ: " + v);
        recalc("i:has(+ .active ~ i)", 300, 150);
        recalc("i:has(+ i + .active)", 300, 150);
    }
}

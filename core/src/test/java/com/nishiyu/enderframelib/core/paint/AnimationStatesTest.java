package com.nishiyu.enderframelib.core.paint;

import static org.junit.jupiter.api.Assertions.*;

import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.DisplayItem;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.ImageFitMode;
import com.nishiyu.enderframelib.core.paint.model.RenderMeta;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 補間の状態を節ごとに持つ表（{@link AnimationStates}。M3b-4b-2）。
 * <ul>
 *   <li>部品の鍵は項目ごとに一意でない（キャンバスの背景 {@code bg_root} と body の背景が同じ鍵）。節の中では項目の ID で引くので、
 *       2 つの項目が 1 つの状態を取り合わない（鍵で引いたときに {@code NoHtmlSiteTest} ほかが落ちた欠陥の番人）。</li>
 *   <li>後片付けは実時間でなく、列の構造が変わった印で行う。列から消えた節の状態はその場で捨て、節が残る限り消えた部品の状態は残す。</li>
 * </ul>
 */
class AnimationStatesTest {
    private static final int BODY = 7, OTHER = 9;

    private static DisplayItem item(String id, long key, ElementType type, int bg, float opacity, int transitionMs) {
        return new DisplayItem(id, id, type, 0, 0, 10, 10, "", 0xFF000000, bg, Map.of(), 0, opacity,
                0f, 0f, 1f, 1f, 0f, transitionMs, AnimationSpec.NONE, ImageFitMode.FILL, RenderMeta.EMPTY, key);
    }

    @Test
    void partsOfOneNodeShareTheNodeButNotTheState() {
        AnimationStates states = new AnimationStates();
        DisplayItem canvasBg = item("bg_root", DisplayItem.bgKeyOf(BODY), ElementType.RECT, 0xFF112233, 1f, 100);
        DisplayItem bodyBg = item("n7_bg", DisplayItem.bgKeyOf(BODY), ElementType.RECT, 0xFF445566, 1f, 100);
        DisplayItem anchor = item("n7", DisplayItem.nodeKeyOf(BODY), ElementType.NODE, 0, 1f, 100);
        assertEquals(canvasBg.key(), bodyBg.key(), "前提: 2 つの項目の鍵が同じ");

        CssAnimator.AnimState a = CssAnimator.stateFor(states, canvasBg, 0L);
        CssAnimator.AnimState b = CssAnimator.stateFor(states, bodyBg, 0L);
        CssAnimator.AnimState c = CssAnimator.stateFor(states, anchor, 0L);
        assertNotSame(a, b, "鍵の同じ 2 つの項目が 1 つの状態を取り合った");
        assertEquals(1, states.nodeCount(), "1 つの節の部品が別の節に分かれた");
        assertEquals(3, states.size());
        assertEquals(Map.of(BODY, List.of("bg_root", "n7_bg", "n7")), states.partsByNode());
        assertSame(c, states.peek(BODY, "n7"), "当たり判定が節の錨の状態を節の番号と ID で引けない");

        // 片方の色が変わっても、もう片方の補間は動かない
        CssAnimator.stateFor(states, item("bg_root", DisplayItem.bgKeyOf(BODY), ElementType.RECT, 0xFFFFFFFF, 1f, 100), 1000L);
        assertTrue(a.isActiveAt(1050L), "変えた部品の遷移が始まらない");
        assertFalse(b.isActiveAt(1050L), "変えていない部品の遷移が始まった");
        assertEquals(0xFF445566, CssAnimator.stateFor(states, bodyBg, 1050L).getInterpolatedValues(1050L).bgColor());
    }

    @Test
    void itemsWithoutANodeGoToTheLooseBucket() {
        AnimationStates states = new AnimationStates();
        DisplayItem loose = item("free", 0L, ElementType.RECT, 0, 1f, 0); // 鍵は ID の文字列から
        assertNotEquals(0L, loose.key() & DisplayItem.STRING_KEY_BIT, "前提: 文字列から作った鍵");
        CssAnimator.AnimState st = CssAnimator.stateFor(states, loose, 0L);
        assertSame(st, states.peek(loose));
        assertSame(st, states.peek(0, "free"));
        assertEquals(Map.of(0, List.of("free")), states.partsByNode());
    }

    @Test
    void sweepDropsNodesThatLeftTheListAndKeepsVanishedPartsOfLiveNodes() {
        AnimationStates states = new AnimationStates();
        DisplayItem anchor = item("n7", DisplayItem.nodeKeyOf(BODY), ElementType.NODE, 0, 1f, 200);
        DisplayItem bg = item("n7_bg", DisplayItem.bgKeyOf(BODY), ElementType.RECT, 0xFF000000, 1f, 200);
        DisplayItem other = item("n9", DisplayItem.nodeKeyOf(OTHER), ElementType.NODE, 0, 1f, 200);
        CssAnimator.stateFor(states, anchor, 0L);
        CssAnimator.AnimState bgState = CssAnimator.stateFor(states, bg, 0L);
        CssAnimator.stateFor(states, other, 0L);
        // 背景の遷移を始めてから、背景の部品だけが列から消える（節 7 は残る）・節 9 は列から消える
        CssAnimator.stateFor(states, item("n7_bg", DisplayItem.bgKeyOf(BODY), ElementType.RECT, 0xFFFFFFFF, 1f, 200), 100L);
        states.retainNodes(new int[]{AnimationStates.nodeOf(anchor)}, 1);
        assertNull(states.peek(OTHER, "n9"), "列から消えた節の状態が残った");
        assertSame(bgState, states.peek(BODY, "n7_bg"), "節が残っているのに、消えた部品の状態を捨てた");
        assertTrue(bgState.isActiveAt(150L), "戻った部品の遷移が続かない");
        assertEquals(2, states.size());
        states.retainNodes(new int[0], 0);
        assertTrue(states.isEmpty());
    }

    /**
     * たどらなかった節は、補間を宣言していてシーンにあるときだけ残す（M3b-4.26）。シーンにあるかは、印の無い宣言のある節だけを昇順にまとめて
     * 1 度問う（M3b-4.27b。シーンは節から層を引く索引を持たない）。
     */
    @Test
    void untouchedDeclaredNodesAreKeptOnlyWhileTheSceneHasThem() {
        AnimationStates states = new AnimationStates();
        int[] declared = {13, 7, 11, 9};
        for (int n : declared) CssAnimator.stateFor(states, item("n" + n, DisplayItem.nodeKeyOf(n), ElementType.NODE, 0, 1f, 150), 0L);
        CssAnimator.stateFor(states, item("n15", DisplayItem.nodeKeyOf(15), ElementType.NODE, 0, 1f, 0), 0L); // 宣言なし
        CssAnimator.stateFor(states, item("n21", DisplayItem.nodeKeyOf(21), ElementType.NODE, 0, 1f, 150), 0L); // たどった節
        List<int[]> asked = new java.util.ArrayList<>();
        states.retainNodes(new int[]{21}, 1, (ids, n, present) -> {
            asked.add(java.util.Arrays.copyOf(ids, n));
            for (int i = 0; i < n; i++) present[i] = ids[i] == 9 || ids[i] == 13;
        });
        assertEquals(1, asked.size(), "まとめて 1 度問う");
        assertArrayEquals(new int[]{7, 9, 11, 13}, asked.get(0), "問うのは印の無い宣言のある節だけ（昇順）");
        assertEquals(Map.of(9, List.of("n9"), 13, List.of("n13"), 21, List.of("n21")), states.partsByNode(),
                "シーンに無い節・宣言の無い節は捨て、シーンにある節とたどった節は残す");
    }

    /**
     * 描く側（{@link SceneWalker}）はシーンが別の実体になったその場で、たどった節の分だけを残して掃除する（M3b-4.24b。以前は列が別の実体に
     * なったとき。その前は実時間で 1 秒に 1 回で、消えた節の状態が残った）。
     */
    @Test
    void driverSweepsOnStructureChangeWithoutWallClock() {
        String session = "anim-states-" + System.identityHashCode(this);
        try (com.nishiyu.enderframelib.common.StandaloneView v = new com.nishiyu.enderframelib.common.StandaloneView(
                "<html><body style='margin:0'><div id=a style='height:10px;background:#000'></div>"
                        + "<div id=b style='height:10px;background:#000'></div></body></html>", 100, 100,
                com.nishiyu.enderframelib.core.text.model.FontResolver.FALLBACK)) {
            SceneWalker driver = new SceneWalker(session);
            Painter none = new Painter() {
                @Override public void syncLayers(List<SceneWalker.Group> want) { }
                @Override public void drawItem(com.nishiyu.enderframelib.core.paint.model.PaintItem el, LayerContext.Item item, float flat) { }
            };
            int a = v.root().getNodeById("a").paintHandle(), b = v.root().getNodeById("b").paintHandle();
            com.nishiyu.enderframelib.common.SceneWalkAccess.walk(v, driver, 0L, Matrix2D.IDENTITY, none);
            AnimationStates states = CssAnimator.states(session, false);
            assertNotNull(states);
            assertNotNull(states.peek(b, "b_bg"), "前提: 描いた項目に状態ができる: " + states.partsByNode());
            v.root().getNodeById("b").remove();
            v.ui().flushInvalidation();
            com.nishiyu.enderframelib.common.SceneWalkAccess.walk(v, driver, 1L, Matrix2D.IDENTITY, none); // 1 ミリ秒後（実時間の 1 秒を待たない）
            assertNull(states.peek(b, "b_bg"), "シーンから消えた節の状態が残った");
            assertNotNull(states.peek(a, "a_bg"));
        } finally {
            CssAnimator.clearSession(session);
        }
    }
}

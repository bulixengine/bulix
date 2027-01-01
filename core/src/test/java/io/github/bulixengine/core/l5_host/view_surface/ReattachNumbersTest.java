package io.github.bulixengine.core.l5_host.view_surface;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.api.frame.FrameSnapshot;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 外して戻した節の番号（BX-386）: 1 つのフレームの中で 1 つの番号は 1 つの節だけを指し、層の番号は節の今の番号と同じ。外した節の番号は、その節の
 * 無いフレームを確定するまで別の節へ渡さず、戻った節は自分の番号に戻る。公開のハンドル・当たり判定・除いて描く口はこの番号で要素を引く。
 */
class ReattachNumbersTest {
    private static final int W = 200, H = 200;
    private static final int RED = 0xFFFF0000, BLUE = 0xFF0000FF, LIME = 0xFF00FF00, WHITE = 0xFFFFFFFF;
    private double time;

    private static View view(String body) {
        return BulixEngine.html("<!doctype html><style>body{margin:0}.b{width:50px;height:50px}</style>" + body)
                .size(W, H).systemFonts(false).clearColor(WHITE).manualTime().build();
    }

    private void frame(View v) {
        v.frame(time += 16, true);
    }

    private static Document doc(View v) {
        return v.window().getDocument();
    }

    private static Element id(View v, String id) {
        return doc(v).getElementById(id);
    }

    private static Element box(View v, String id, String color) {
        Element e = doc(v).createElement("div");
        e.setAttribute("id", id);
        e.setAttribute("class", "b");
        e.setAttribute("style", "background:" + color);
        return e;
    }

    private static int pixel(View v, int x, int y) {
        return v.pixels()[y * W + x];
    }

    private static FrameSnapshot committed(View v) {
        return v.frames().committed().orElseThrow();
    }

    /** 今のシーンの層の番号は、節の今の番号と同じで、2 つの節が 1 つの番号を持たない。 */
    private static void checkNumbers(View v, String at) {
        Map<Integer, HtmlNode> owners = new HashMap<>();
        for (SceneLayer l : ((EngineSurface) v).view().ui().scene().nodeLayers()) {
            if (l.node() == null || !l.node().hasNodeId()) continue;
            assertEquals(l.node().nodeId(), l.nodeId(), at + ": 層の番号は節の今の番号 " + l.node().key());
            HtmlNode other = owners.put(l.nodeId(), l.node());
            assertTrue(other == null || other == l.node(), at + ": 番号 " + l.nodeId() + " を 2 つの節が持つ");
        }
    }

    /** 要素 {@code e} のハンドルが往復し、(x, y) に当たり、除いて描くとその要素だけが消える。 */
    private void checkElement(View v, Element e, int x, int y, int color, int[] others, String at) {
        ElementHandle h = v.elements().handle(e);
        assertSame(e, v.elements().resolve(h).orElse(null), at + ": ハンドルの往復");
        FrameSnapshot f = committed(v);
        assertTrue(f.bounds(h).isPresent(), at + ": 矩形が引ける");
        assertEquals(h, f.hitTest(x, y).orElseThrow().element(), at + ": 当たり");
        assertEquals(color, pixel(v, x, y), at + ": 描いた色");
        int[] before = new int[others.length / 2];
        for (int i = 0; i < before.length; i++) before[i] = pixel(v, others[2 * i], others[2 * i + 1]);
        v.render(f, time, List.of(h));
        assertEquals(WHITE, pixel(v, x, y), at + ": 除いた要素は描かない");
        for (int i = 0; i < before.length; i++) {
            assertEquals(before[i], pixel(v, others[2 * i], others[2 * i + 1]), at + ": ほかの要素は残る");
        }
        v.render(f, time, List.of());
    }

    /** 要素だけを外し、別の要素を足してから戻す（文書の読み込みで作った要素と、後から足した要素の両方）。 */
    @Test
    void anElementReturnedAfterAnotherIsAddedKeepsItsOwnNumber() {
        for (boolean parsed : new boolean[] {true, false}) {
            try (View v = view("<div id=p>" + (parsed ? "<div id=a class=b style='background:red'></div>" : "") + "</div>")) {
                Element p = id(v, "p");
                if (!parsed) p.appendChild(box(v, "a", "red"));
                Element a = id(v, "a");
                frame(v);
                ElementHandle h = v.elements().handle(a);
                FrameSnapshot before = committed(v);

                a.remove();
                Element b = box(v, "b", "blue");
                p.appendChild(b);
                p.appendChild(a);
                frame(v);

                String at = parsed ? "読み込んだ要素" : "足した要素";
                checkNumbers(v, at);
                assertEquals(h, v.elements().handle(a), at + ": 戻った要素のハンドルは前と同じ");
                checkElement(v, b, 10, 10, BLUE, new int[] {10, 60}, at + " b");
                checkElement(v, a, 10, 60, RED, new int[] {10, 10}, at + " a");
                assertEquals(h, before.hitTest(10, 10).orElseThrow().element(), at + ": 前に確定したフレームは変わらない");
                assertTrue(before.bounds(h).isPresent(), at);
                assertTrue(before.bounds(v.elements().handle(b)).isEmpty(), at + ": 前のフレームに後から足した要素は無い");
            }
        }
    }

    /** 親ごと外して戻す: 使い回した箱の中の節も、別の要素と番号が重ならない。 */
    @Test
    void aSubtreeReturnedAfterOthersAreAddedKeepsItsNumbers() {
        try (View v = view("<div id=p></div>")) {
            Element p = id(v, "p");
            Element group = doc(v).createElement("section");
            Element a = box(v, "a", "red"), c = box(v, "c", "lime");
            group.appendChild(a);
            group.appendChild(c);
            p.appendChild(group);
            frame(v);
            ElementHandle ha = v.elements().handle(a), hc = v.elements().handle(c);

            group.remove();
            Element b = box(v, "b", "blue");
            p.appendChild(b);
            p.appendChild(group);
            frame(v);

            checkNumbers(v, "親ごと");
            assertEquals(ha, v.elements().handle(a));
            assertEquals(hc, v.elements().handle(c));
            checkElement(v, b, 10, 10, BLUE, new int[] {10, 60, 10, 110}, "b");
            checkElement(v, a, 10, 60, RED, new int[] {10, 10, 10, 110}, "a");
            checkElement(v, c, 10, 110, LIME, new int[] {10, 10, 10, 60}, "c");
        }
    }

    /** 塊（チャンク）の大きさを超える数の子をまとめて外して戻す。 */
    @Test
    void aWholeChunkReturnedAfterOthersAreAddedKeepsItsNumbers() {
        try (View v = view("<div id=p></div>")) {
            Element p = id(v, "p");
            Element[] rows = new Element[100]; // どれも窓の中に置く（窓の外の行は層を作らない）
            for (int i = 0; i < rows.length; i++) {
                rows[i] = box(v, "r" + i, "red;height:1px");
                p.appendChild(rows[i]);
            }
            frame(v);
            for (Element r : rows) r.remove();
            for (int i = 0; i < 50; i++) p.appendChild(box(v, "n" + i, "blue;height:1px"));
            for (Element r : rows) p.appendChild(r);
            frame(v);
            checkNumbers(v, "塊ごと");
            for (Element r : rows) assertSame(r, v.elements().resolve(v.elements().handle(r)).orElse(null));
        }
    }

    /** 間にフレームを確定してから戻した要素も、足した要素と番号が重ならず、前に確定したフレームは変わらない。 */
    @Test
    void anElementReturnedInALaterFrameNeverSharesANumber() {
        try (View v = view("<div id=p></div>")) {
            Element p = id(v, "p");
            Element a = box(v, "a", "red");
            p.appendChild(a);
            frame(v);
            FrameSnapshot first = committed(v);
            ElementHandle h = v.elements().handle(a);
            a.remove();
            frame(v);
            Element b = box(v, "b", "blue");
            p.appendChild(b);
            p.appendChild(a);
            frame(v);
            checkNumbers(v, "間にフレーム");
            checkElement(v, b, 10, 10, BLUE, new int[] {10, 60}, "b");
            checkElement(v, a, 10, 60, RED, new int[] {10, 10}, "a");
            assertEquals(h, first.hitTest(10, 10).orElseThrow().element(), "最初のフレームは変わらない");
        }
    }

    /** 外している間に変えた属性・文字・子は、同じフレームで同じ所へ戻しても絵に出る（台帳は外れた節の変更を持たない）。 */
    @Test
    void whatChangedWhileDetachedIsDrawnAfterTheReturn() {
        try (View v = view("<div id=p><section id=s><div id=a class=b style='background:red'></div><div id=t>x</div></section></div>")) {
            Element s = id(v, "s"), a = id(v, "a"), t = id(v, "t"), p = id(v, "p");
            frame(v);
            s.remove();
            a.setAttribute("style", "background:lime");
            ((io.github.bulixengine.api.dom.Text) t.getFirstChild()).setData("changed");
            s.appendChild(box(v, "b", "blue"));
            p.appendChild(s);
            frame(v);

            checkNumbers(v, "外している間の変更");
            int[] shown = v.pixels().clone();
            try (View fresh = view("<div id=p>" + p.getInnerHTML() + "</div>")) {
                fresh.frame(0, true);
                assertArrayEquals(fresh.pixels(), shown, "今の DOM から新しく作ったビューと同じ");
            }
            assertEquals(LIME, pixel(v, 10, 10));
        }
    }

    /** 外して戻した要素のアニメーションは最初から始まり（Chrome と同じ）、同じフレームで足した要素には移らない。 */
    @Test
    void anAnimationRestartsAndNeverMovesToAnotherElement() {
        try (View v = view("<style>@keyframes k{from{background:red}to{background:blue}}.k{animation:k 1s linear forwards}</style><div id=p><div id=a class='b k'></div></div>")) {
            Element p = id(v, "p"), a = id(v, "a");
            frame(v);
            time += 900;
            frame(v);
            assertTrue((pixel(v, 10, 10) & 0xFF) > 200, "終わりに近い");
            a.remove();
            p.appendChild(box(v, "b", "lime"));
            p.appendChild(a);
            frame(v);
            checkNumbers(v, "アニメーション");
            assertEquals(LIME, pixel(v, 10, 10), "足した要素は動かない");
            assertTrue((pixel(v, 10, 60) & 0xFF) < 30, "戻した要素は最初から");
            time += 2000;
            frame(v);
            assertEquals(LIME, pixel(v, 10, 10));
            assertEquals(BLUE, pixel(v, 10, 60));
        }
    }

    /** 切り抜きの形を持つ部分木を外して戻しても、参照する要素は切り抜かれたまま。外している間は切り抜かない。 */
    @Test
    void aReturnedClipPathStillClips() {
        try (View v = view("<div id=a class=b style='background:red;clip-path:url(#c)'></div><div id=p><section id=s><svg width=0 height=0>"
                + "<clipPath id=c><rect width=20 height=50 /></clipPath></svg></section></div>")) {
            Element p = id(v, "p"), s = id(v, "s");
            frame(v);
            assertEquals(RED, pixel(v, 10, 10));
            assertEquals(WHITE, pixel(v, 40, 10));
            s.remove();
            p.appendChild(box(v, "b", "blue"));
            p.appendChild(s);
            frame(v);
            assertEquals(WHITE, pixel(v, 40, 10), "同じフレームで戻した");
            s.remove();
            frame(v);
            assertEquals(RED, pixel(v, 40, 10), "参照の先が無い");
            p.appendChild(s);
            frame(v);
            assertEquals(WHITE, pixel(v, 40, 10), "後のフレームで戻した");
        }
    }

    /** 別のビューへ移した要素は移った先の番号を持ち、元のビューのハンドルでは引けない。 */
    @Test
    void anElementMovedToAnotherViewLeavesNothingBehind() {
        try (View one = view("<div id=p></div>"); View two = view("<div id=p></div>")) {
            Element a = box(one, "a", "red");
            id(one, "p").appendChild(a);
            frame(one);
            frame(two);
            ElementHandle old = one.elements().handle(a);
            id(two, "p").appendChild(a);
            id(one, "p").appendChild(box(one, "b", "blue"));
            frame(one);
            frame(two);
            checkNumbers(one, "元のビュー");
            checkNumbers(two, "移した先");
            assertNull(one.elements().resolve(old).orElse(null));
            checkElement(two, a, 10, 10, RED, new int[0], "移した先");

            id(one, "p").appendChild(a); // 戻す
            frame(one);
            frame(two);
            checkNumbers(one, "戻した先");
            checkElement(one, a, 10, 60, RED, new int[] {10, 10}, "戻した先");
        }
    }
}

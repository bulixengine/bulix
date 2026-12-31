package io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.SceneNodeSearch;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 層割り（BX-298。計画書 §1.20 決定 CI〜CL・§3.5d）: 保つ層は {@code transform}・{@code opacity} を動かしている補間の節だけで、値で決まる
 * （描画器は「使い回せるか」を調べない）。補間が終われば層を出る・入れ子の内側・自分の切り抜きは保たない・グループの効果の内側は
 * グループの層へ写す層として保つ（BX-303）・
 * {@code backdrop-filter} のあるシーンは保たない・数に上限・動いている組が同じなら同じ実体・シーンを作り直しても形は値で等しい。
 */
class LayerizationTest {
    private static final int W = 480, H = 420;

    private static final String KEYFRAMES = "<style>body{margin:0}"
            + "@keyframes spin{to{transform:rotate(360deg)}}"
            + "@keyframes grow{from{transform:scale(.6)}to{transform:scale(1.35)}}"
            + "@keyframes fade{from{opacity:.2}to{opacity:1}}"
            + "@keyframes hue{from{color:#f00}to{color:#00f}}"
            + "@keyframes once{from{transform:translateX(0)}to{transform:translateX(40px)}}"
            + ".b{position:absolute;width:40px;height:40px;background:#c00}</style>";

    private static final String DOC = KEYFRAMES
            + "<div id=spin class=b style='left:0;animation:spin 4s linear infinite'></div>"
            + "<div id=grow class=b style='left:50px;animation:grow 2s infinite alternate'></div>"
            + "<div id=fade class=b style='left:100px;animation:fade 2s infinite alternate'></div>"
            + "<div id=hue class=b style='left:150px;animation:hue 2s infinite'>x</div>"
            + "<div id=once class=b style='left:200px;animation:once 500ms'></div>"
            + "<div id=held class=b style='left:300px;animation:once 500ms forwards'></div>"
            + "<div id=still class=b style='left:250px'>still</div>"
            + "<div id=dim style='position:absolute;top:60px;opacity:.5'><div id=inDim class=b style='animation:spin 4s linear infinite'></div></div>"
            + "<div id=blur style='position:absolute;top:120px;filter:blur(4px)'><div id=inBlur class=b style='animation:spin 4s linear infinite'></div></div>"
            + "<div id=outer class=b style='top:180px;width:100px;height:100px;opacity:.8;filter:blur(2px);animation:spin 4s linear infinite'>"
            + "<div id=inner class=b style='animation:grow 2s infinite'></div></div>"
            + "<div id=clipped class=b style='top:300px;clip-path:circle(10px);animation:spin 4s linear infinite'></div>"
            // 混ぜる子孫を囲う重ねの文脈（isolate）の中と、スクロールコンテナを含む部分木
            + "<div id=iso style='position:absolute;top:360px;z-index:1;background:#eee'><div id=inIso class=b style='animation:spin 4s linear infinite'></div>"
            + "<i style='mix-blend-mode:multiply'>m</i></div>"
            + "<div id=scroller class=b style='top:420px;animation:spin 4s linear infinite'><div style='height:30px;overflow:auto'><p style='height:90px'>s</p></div></div>";

    private static Layerization layersAt(StandaloneHost v, Clock.Manual clock, long ms) {
        clock.advanceMillis(ms - clock.millis());
        v.frame(ms, new SoftwareRenderBackend(W, H), true);
        return v.ui().propertyTrees().transform.layers();
    }

    private static List<String> ids(StandaloneHost v, Layerization l) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < l.size(); i++) out.add(l.layer(i).node().getAttribute("id"));
        return out;
    }

    private static int indexOf(StandaloneHost v, Layerization l, String id) {
        for (int i = 0; i < l.size(); i++) if (id.equals(l.layer(i).node().getAttribute("id"))) return i;
        return -1;
    }

    private static StandaloneHost host(String html, Clock.Manual clock) {
        StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        v.clock(clock);
        return v;
    }

    /**
     * 変形・不透明度を動かす節だけを保ち、色だけの補間・入れ子の内側・自分の切り抜きは保たない。スクロールコンテナを含む部分木も保つ（BX-313F。
     * 中でスクロールしたフレームは描画器が層の全部を描き直す。以前は保たなかった）。自分の効果は層が包む。グループの効果（不透明度・フィルター・混ぜる子孫を囲う文脈）の内側の層は、グループの層へ写す層として保つ（BX-303。
     * {@link Layerization#nested}。以前は保たなかった）。
     */
    @Test
    void keepsTransformAndOpacityMoversAndMarksThoseInsideGroupEffects() {
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        try (StandaloneHost v = host(DOC, clock)) {
            Layerization l = layersAt(v, clock, 1_100L);
            List<String> kept = ids(v, l);
            assertTrue(kept.containsAll(List.of("spin", "grow", "fade", "once", "outer", "inDim", "inBlur", "inIso", "scroller")), "保つ層: " + kept);
            for (String no : List.of("hue", "still", "inner", "clipped", "dim", "blur")) {
                assertTrue(!kept.contains(no), no + " は保たない: " + kept);
            }
            for (String id : kept) {
                boolean inside = List.of("inDim", "inBlur", "inIso").contains(id);
                assertEquals(inside, l.nested(indexOf(v, l, id)), id + " がグループの効果の内側か");
            }
            assertEquals(1.35f, l.scale(indexOf(v, l, "grow")), 1e-6f, "拡大の補間は最大の倍率で画素にする");
            assertEquals(1f, l.scale(indexOf(v, l, "spin")), 1e-6f);
            for (int i = 1; i < l.size(); i++) assertTrue(l.key(i - 1) < l.key(i), "鍵の昇順");
            assertEquals(l.layer(indexOf(v, l, "spin")), l.layer(l.indexOf(l.layer(indexOf(v, l, "spin")))));
        }
    }

    /** 補間が終われば層を出る（Chrome の降格と同じ）。動いている組が変わらない間は同じ実体。 */
    @Test
    void finishedAnimationsLeaveAndUnchangedSetsKeepTheSameValue() {
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        try (StandaloneHost v = host(DOC, clock)) {
            Layerization early = layersAt(v, clock, 1_100L);
            assertTrue(ids(v, early).containsAll(List.of("once", "held")));
            assertSame(early, early.at(1_200L), "動いている組が同じなら同じ実体");
            Layerization late = layersAt(v, clock, 2_000L);
            assertTrue(!ids(v, late).contains("once"), "終わった補間は層を出る: " + ids(v, late));
            assertTrue(!ids(v, late).contains("held"), "forwards で止まった層も出る（曲線は残るが動いていない）: " + ids(v, late));
            assertTrue(v.ui().propertyTrees().transform.motion().size() > late.size(), "止まった曲線は動いている値に残る");
            assertNotEquals(early.shape(), late.shape());
            assertSame(late, late.at(5_000L), "無限の補間だけが残れば以後も同じ");
        }
    }

    /** シーンを作り直しても、保つ層の組が同じなら形（画素の置き場の鍵）は値で等しい。 */
    @Test
    void rebuildingTheSceneKeepsTheShapeWhenTheSameLayersMove() {
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        try (StandaloneHost v = host(DOC, clock)) {
            Layerization before = layersAt(v, clock, 1_100L);
            DisplayScene scene = v.ui().scene();
            v.document().getElementById("still").setTextContent("changed");
            Layerization after = layersAt(v, clock, 1_150L);
            assertNotSame(scene, v.ui().scene(), "シーンを作り直した");
            assertEquals(before.shape(), after.shape(), "形は値で等しい");
        }
    }

    /**
     * 背景を読む層（{@code backdrop-filter}）のあるシーンも保つ（BX-305。以前はどの層も保たなかった）。自分か子孫が背景を読む動く節は保たない
     * （層の画素の中では層の外の下の絵を読めない）。
     */
    @Test
    void scenesWithBackdropFiltersKeepLayersOutsideTheReaders() {
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        String readers = "<div class=b style='top:360px;backdrop-filter:blur(4px)'></div>"
                + "<div id=glassy class=b style='top:380px;backdrop-filter:blur(4px);animation:spin 4s linear infinite'></div>"
                + "<div id=holds class=b style='top:400px;animation:spin 4s linear infinite'><i style='display:block;width:9px;height:9px;"
                + "backdrop-filter:blur(2px)'></i></div>";
        try (StandaloneHost v = host(DOC + readers, clock)) {
            Layerization l = layersAt(v, clock, 1_100L);
            List<String> kept = ids(v, l);
            assertTrue(v.ui().scene().root.backdropBelow(), "シーンに backdrop-filter が無い");
            assertTrue(kept.containsAll(List.of("spin", "grow", "fade")), "保つ層: " + kept);
            assertTrue(!kept.contains("glassy") && !kept.contains("holds"), "背景を読む節を保った: " + kept);
        }
    }

    /**
     * {@code will-change}（BX-297）: {@code transform}・{@code opacity} の系を挙げた節は、補間が無くても保つ層（Chrome と同じ合成の理由）。ほかの
     * 名前（{@code height}・{@code scroll-position}）だけの節・印の無い節は保たない。保つ層の中の印は入れ子なので保たない。補間と印の両方を持つ節は
     * 1 つの層。曲線の無いフレームの層割りは、シーンに印があればシーンを持つ変形の木が持つ（印が無ければ {@link TransformTree#STATIC} のまま）。
     */
    @Test
    void willChangeHintsKeepLayersWithoutAnimations() {
        String html = KEYFRAMES
                + "<div id=t class=b style='will-change:transform'></div>"
                + "<div id=o class=b style='left:50px;will-change:opacity'></div>"
                + "<div id=r class=b style='left:100px;will-change:scroll-position, Rotate'></div>"
                + "<div id=h class=b style='left:150px;will-change:height'></div>"
                + "<div id=s class=b style='left:200px;will-change:scroll-position'></div>"
                + "<div id=plain class=b style='left:250px'></div>"
                + "<div id=outer class=b style='top:60px;width:90px;height:90px;will-change:transform'>"
                + "<div id=inner class=b style='will-change:opacity'></div></div>"
                + "<div id=both class=b style='top:60px;left:120px;will-change:transform;animation:spin 4s linear infinite'></div>";
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        try (StandaloneHost v = host(html, clock)) {
            Layerization l = layersAt(v, clock, 1_100L);
            List<String> kept = ids(v, l);
            assertEquals(java.util.Set.of("t", "o", "r", "outer", "both"), new java.util.HashSet<>(kept), "保つ層: " + kept);
            assertEquals(kept.size(), new java.util.HashSet<>(kept).size(), "1 つの節は 1 つの層");
            assertTrue(v.ui().propertyTrees().transform != TransformTree.STATIC, "印のあるシーンは層割りを持つ変形の木");
        }
        try (StandaloneHost v = host(KEYFRAMES + "<div class=b style='will-change:height'></div>", clock)) {
            assertTrue(layersAt(v, clock, 1_200L).isEmpty());
            assertSame(TransformTree.STATIC, v.ui().propertyTrees().transform, "印も補間も無いシーンは静的な木のまま");
        }
    }

    /** 保つ層は {@link Layerization#MAX_LAYERS} まで（浅い層・鍵の小さい層から）。越えた層は保たない。 */
    @Test
    void capsTheNumberOfKeptLayersDeterministically() {
        StringBuilder sb = new StringBuilder(KEYFRAMES);
        int n = Layerization.MAX_LAYERS + 8;
        for (int i = 0; i < n; i++) {
            sb.append("<div id=m").append(i).append(" class=b style='left:").append(i * 10).append("px;animation:spin 4s linear infinite'></div>");
        }
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        try (StandaloneHost v = host(sb.toString(), clock)) {
            Layerization l = layersAt(v, clock, 1_100L);
            assertEquals(Layerization.MAX_LAYERS, l.size());
            List<Integer> handles = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                HtmlNode node = v.ui().document().root.getElementById("m" + i);
                handles.add(MotionFrame.keyOf(node.paintHandle(), 0));
            }
            handles.sort(Integer::compare);
            for (int i = 0; i < l.size(); i++) assertEquals(handles.get(i), l.key(i), "鍵の小さい層から採る #" + i);
            // 描画器のバイトの上限で絞る: 採る順の初めの n 層（同じ n なら形は値で等しい・層の数以上ならこの実体・0 なら保たない）
            Layerization few = l.first(5);
            assertEquals(5, few.size());
            for (int i = 0; i < 5; i++) assertEquals(handles.get(i), few.key(i), "採る順の初めから残す #" + i);
            assertEquals(few.shape(), l.first(5).shape());
            assertSame(l, l.first(Layerization.MAX_LAYERS));
            assertTrue(l.first(0).isEmpty());
        }
    }

    /**
     * 曲線の節の層と根からの道は変形の木が 1 度だけ求め（{@link MovingLayers}。BX-313G）、層割りはそれを読む: 道は根から節の層までの親子の鎖で、
     * 疑似要素の層（同じ節の番号・違う鍵）は持ち主の候補に混ざらない。シーンを引き直した答え（{@link SceneNodeSearch#all}）と同じ層を指す。
     */
    @Test
    void layeringReadsTheCurvePathsOfTheTransformTree() {
        String html = KEYFRAMES + "<style>#pp::before{content:'b';display:block;width:10px;height:10px;animation:spin 4s linear infinite}</style>"
                + "<div style='position:absolute;top:10px;left:10px;transform:translateX(1px)'><div style='position:relative;z-index:1'>"
                + "<div id=deep class=b style='animation:spin 4s linear infinite'></div></div></div>"
                + "<div id=pp class=b style='left:200px;animation:grow 2s infinite alternate'></div>";
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        try (StandaloneHost v = host(html, clock)) {
            Layerization l = layersAt(v, clock, 1_100L);
            TransformTree tree = v.ui().propertyTrees().transform;
            MovingLayers moving = tree.unculled();
            DisplayScene scene = v.ui().scene();
            MotionFrame motion = tree.motion();
            assertTrue(motion.size() >= 3, "前提: 曲線が 3 つ（深い箱・持ち主・疑似要素）: " + motion.size());
            for (int i = 0; i < motion.size(); i++) {
                List<SceneLayer> searched = new ArrayList<>();
                SceneNodeSearch.all(scene.root, MotionFrame.handleOf(motion.keyAt(i)), searched);
                assertEquals(searched.size(), moving.matchesTo(i) - moving.matchesFrom(i), "節の層の数 #" + i);
                for (int m = moving.matchesFrom(i), k = 0; m < moving.matchesTo(i); m++, k++) {
                    assertSame(searched.get(k), moving.matchLayer(m), "描く順の節の層 #" + i);
                    SceneLayer[] path = moving.pathOf(m);
                    assertSame(scene.root, path[0], "道は根から");
                    assertSame(moving.matchLayer(m), path[path.length - 1], "道は節の層まで");
                    for (int d = 1; d < path.length; d++) assertTrue(childOf(path[d - 1], path[d]), "道は親子の鎖 #" + d);
                }
            }
            assertTrue(indexOf(v, l, "deep") >= 0, "深い箱を保っていない: " + ids(v, l));
            assertTrue(indexOf(v, l, "pp") >= 0, "疑似要素を持つ箱を保っていない（持ち主と疑似要素の層を分けていない）: " + ids(v, l));
        }
    }

    /** 層割りは同じシーンと曲線から作った道だけを読む（別の入力の値を渡したら例外。道の取り違えで別の層を保たない）。 */
    @Test
    void layeringRefusesPathsOfAnotherInput() {
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        try (StandaloneHost a = host(DOC, clock); StandaloneHost b = host(DOC, new Clock.Manual(1_000_000_000L))) {
            layersAt(a, clock, 1_100L);
            b.frame(1_100L, new SoftwareRenderBackend(W, H), true);
            TransformTree ta = a.ui().propertyTrees().transform, tb = b.ui().propertyTrees().transform;
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                    () -> Layerization.of(a.ui().scene(), ta.motion(), tb.unculled(), 1_100L));
            assertEquals(ta.layers().shape(), Layerization.of(a.ui().scene(), ta.motion(), ta.unculled(), 1_100L).shape());
        }
    }

    private static boolean childOf(SceneLayer parent, SceneLayer child) {
        for (SceneChunk c : parent.children.chunks) for (SceneLayer k : c.layers) if (k == child) return true;
        return false;
    }
}

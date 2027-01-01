package io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion;

import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneQuery;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.BoxLayoutQuery;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.test_support.page_samples.TestMotion;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestMotion;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 変形の木（property tree の 1 本。BX-280）: 層の今の姿勢（動いている姿勢、無ければ静的な変形）を解く口を 1 つ（{@link TransformTree#local}）にし、
 * 前向きの写像（CSSOM の境界の矩形）と逆の写像（当たり判定）も同じ木の式にしたので、2 つの読み手がどの姿勢でも同じ箱を答える。
 */
class TransformTreeTest {
    private static final int W = 480, H = 400;

    /** 変形の入れ子（静的な変形を持つ外側・持たない中間・静的な変形を持つ内側）と、静的な変形を持たない隣の箱。 */
    private static final String DOC = "<style>body{margin:0}div{box-sizing:border-box}</style>"
            + "<div id=outer style='position:absolute;left:120px;top:110px;width:200px;height:160px;transform:rotate(10deg);background:#ddd'>"
            + "  <div id=mid style='position:absolute;left:30px;top:20px;width:140px;height:110px;background:#bbb'>"
            + "    <div id=inner style='position:absolute;left:35px;top:30px;width:60px;height:40px;transform:scale(1.2);background:#c00'></div>"
            + "  </div>"
            + "</div>"
            + "<div id=side style='position:absolute;left:10px;top:10px;width:50px;height:50px;background:#00c'></div>";

    private record Compiled(Document doc, DisplayScene scene) {
        HtmlNode el(String id) {
            return doc.root.getElementById(id);
        }
    }

    private static Compiled compile(String html) {
        Document doc = DocumentLoader.parseDocument(html, "", W, H);
        InteractionState ist = doc.root instanceof HtmlDocument hd && hd.interactionState() instanceof InteractionState s ? s : new InteractionState();
        return new Compiled(doc, FrameRender.document(doc, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK, ist).scene());
    }

    /** 前向きの写像の逆は元の点に戻る（回転・傾斜・拡縮・平行移動・原点の組み合わせ）。 */
    @Test
    void inverseUndoesForwardForRandomPoses() {
        Random r = new Random(7);
        double[] xs = new double[1], ys = new double[1], back = new double[2];
        for (int i = 0; i < 500; i++) {
            float[] pose = {r.nextFloat() * 80 - 40, r.nextFloat() * 80 - 40, 0.3f + r.nextFloat() * 2f, 0.3f + r.nextFloat() * 2f,
                    r.nextFloat() * 360 - 180, r.nextFloat() * 50 - 25, r.nextFloat(), r.nextFloat()};
            float lx = r.nextFloat() * 300, ly = r.nextFloat() * 300, w = 1 + r.nextFloat() * 200, h = 1 + r.nextFloat() * 200;
            double px = lx + r.nextDouble() * w, py = ly + r.nextDouble() * h;
            xs[0] = px;
            ys[0] = py;
            TransformTree.forward(xs, ys, lx, ly, w, h, pose);
            TransformTree.inverse(xs[0], ys[0], lx, ly, w, h, pose, back);
            assertEquals(px, back[0], 1e-6 * Math.max(1, Math.abs(px)), "x #" + i);
            assertEquals(py, back[1], 1e-6 * Math.max(1, Math.abs(py)), "y #" + i);
        }
    }

    /** 動いている姿勢が静的な変形より先、原点は静的な変形の値、変形も動きも無い層は偽。 */
    @Test
    void localPrefersTheMovingPoseAndKeepsTheStaticOrigin() {
        Compiled c = compile(DOC);
        PropertyTrees still = PropertyTrees.of(null, W, H);
        SceneLayer inner = SceneQuery.locateById(c.scene, still, "inner").layer();
        SceneLayer side = SceneQuery.locateById(c.scene, still, "side").layer();
        float[] pose = new float[TransformTree.POSE];
        assertTrue(still.transform.local(inner, pose));
        assertEquals(1.2f, pose[2], 1e-6f, "静的な変形");
        assertFalse(still.transform.local(side, pose), "変形も動きも無い層");
        PropertyTrees moving = PropertyTrees.of(null, W, H,
                TransformTree.of(c.scene, TestMotion.poses(Map.of(inner, new float[]{5f, 6f, 2f, 3f, 0f, 0f})), null, 0L));
        assertTrue(moving.transform.local(inner, pose));
        assertArrayEquals(new float[]{5f, 6f, 2f, 3f, 0f, 0f, inner.transform().originX(), inner.transform().originY()}, pose, 1e-6f);
    }

    /**
     * BX-283: カリングから外す層の列（曲線を持つ節から根まで）は、木をシーンと曲線から作るときに 1 度だけ作る不変の値で、時刻と平行移動だけを替えた木は
     * 同じ値を共有する。値は時刻に依らず（終わった曲線の節も外す）、今動いているかは読み手が自分の時刻で問う。
     */
    @Test
    void unculledLayersAreBuiltOnceWithTheSceneAndSharedAcrossTimes() {
        Compiled c = compile(DOC);
        PropertyTrees still = PropertyTrees.of(null, W, H);
        SceneLayer inner = SceneQuery.locateById(c.scene, still, "inner").layer();
        SceneLayer outer = SceneQuery.locateById(c.scene, still, "outer").layer();
        SceneLayer side = SceneQuery.locateById(c.scene, still, "side").layer();
        assertSame(MovingLayers.NONE, TransformTree.STATIC.unculled(), "動いている層の無い木");
        TransformTree t0 = TransformTree.of(c.scene, TestMotion.poses(Map.of(inner, new float[]{5f, 6f, 2f, 3f, 0f, 0f})), null, 0L);
        MovingLayers u = t0.unculled();
        assertTrue(u.contains(inner) && u.contains(outer) && u.contains(c.scene.root), "曲線を持つ節から根まで");
        assertFalse(u.contains(side), "曲線の無い枝は外さない");
        TransformTree t1 = t0.at(TestMotion.ACTIVE_MS + 500, null);
        assertNotSame(t0, t1);
        assertEquals(TestMotion.ACTIVE_MS + 500, t1.timeMs());
        assertSame(u, t1.unculled(), "時刻だけを替えた木は外す層の列を共有する（求め直さない）");
        assertSame(t0, t0.at(0L, null), "同じ時刻・平行移動なら同じ木");
        assertTrue(u.contains(outer) && u.activeAt(10L), "曲線が動いている時刻");
        assertFalse(u.activeAt(TestMotion.ACTIVE_MS + 500), "終わった時刻");
        assertTrue(u.contains(inner), "終わっても曲線がある間はカリングから外す（forwards で止まる）");
        assertTrue(TransformTree.of(null, t0.motion(), null, 0L).unculled().isEmpty(), "シーン無しの木は層を指さない");
    }

    /**
     * CSSOM の境界の矩形（前向きの写像）と当たり判定（逆の写像）が、乱数の動いている姿勢でも同じ箱を答える。アフィン写像は矩形を平行四辺形へ写し、
     * 平行四辺形の外接矩形の中心は写した中心なので、境界の矩形の中心に当てると、その箱（上に重なる箱が無い）に当たる。
     */
    @Test
    void boundingRectAndHitTestAgreeAtRandomMovingPoses() {
        Compiled c = compile(DOC);
        Random r = new Random(11);
        Map<String, float[]> poses = new HashMap<>();
        PropertyTrees still = PropertyTrees.of(null, W, H);
        Map<String, SceneLayer> layers = new HashMap<>();
        for (String id : new String[]{"outer", "mid", "inner"}) layers.put(id, SceneQuery.locateById(c.scene, still, id).layer());
        TransformTree[] tree = {TransformTree.STATIC};
        ScrollState scroll = new ScrollState();
        BoxLayoutQuery cssom = new BoxLayoutQuery(scroll, () -> { },
                () -> new BoxLayoutQuery.Frame(c.scene, PropertyTrees.of(scroll.offsets(), W, H, tree[0]), null,
                        io.github.bulixengine.core.l1_base.scene3d.Scene3DSnapshots.EMPTY), null);
        int checked = 0;
        for (int round = 0; round < 100; round++) {
            poses.clear();
            Map<SceneLayer, float[]> byLayer = new HashMap<>();
            for (String id : new String[]{"outer", "mid", "inner"}) {
                if (r.nextInt(4) == 0) continue; // 動いていない層（静的な変形か、変形無し）を混ぜる
                float[] p = {r.nextFloat() * 60 - 30, r.nextFloat() * 60 - 30, 0.7f + r.nextFloat() * 0.6f,
                        0.7f + r.nextFloat() * 0.6f, r.nextFloat() * 90 - 45, r.nextFloat() * 20 - 10};
                poses.put(id, p);
                byLayer.put(layers.get(id), p);
            }
            tree[0] = TransformTree.of(c.scene, TestMotion.poses(byLayer), null, 0L); // 論理の側が渡す錨の曲線（BX-281）
            PropertyTrees props = PropertyTrees.of(scroll.offsets(), W, H, tree[0]);
            // カリングしたまま: 動いている姿勢が包含矩形の外へ出ても、曲線を持つ節から根までは木の外す層の列が飛ばさない（BX-283）
            SceneHitTest.Context ctx = SceneHitTest.Context.of(props, null, true);
            for (String id : new String[]{"inner", "mid"}) {
                float[] rect = cssom.boundingRect(c.el(id));
                assertNotNull(rect, id);
                double cx = rect[0] + rect[2] / 2.0, cy = rect[1] + rect[3] / 2.0;
                if (id.equals("mid") && insideInner(cssom, c, cx, cy)) continue; // 中間の箱の中心が内側の箱に隠れている
                if (cx < 0 || cy < 0 || cx >= W || cy >= H) continue;
                SceneHit hit = SceneHitTest.hitTest(c.scene, ctx, cx, cy);
                assertNotNull(hit, "round " + round + " " + id + " @" + cx + "," + cy + " poses " + describe(poses));
                assertEquals(id, hit.baseId(), "round " + round + " @" + cx + "," + cy + " poses " + describe(poses));
                checked++;
            }
        }
        assertTrue(checked >= 80, "確かめた中心が少ない: " + checked);
    }

    /** 点が内側の箱の今の姿勢の中にあるか（当たり判定で確かめる。中間の箱の中心が隠れているときは比べない）。 */
    private static boolean insideInner(BoxLayoutQuery cssom, Compiled c, double x, double y) {
        float[] rect = cssom.boundingRect(c.el("inner"));
        return rect != null && x >= rect[0] - 1 && y >= rect[1] - 1 && x <= rect[0] + rect[2] + 1 && y <= rect[1] + rect[3] + 1;
    }

    private static String describe(Map<String, float[]> poses) {
        StringBuilder sb = new StringBuilder();
        poses.forEach((k, v) -> sb.append(k).append(java.util.Arrays.toString(v)).append(' '));
        return sb.toString();
    }
}

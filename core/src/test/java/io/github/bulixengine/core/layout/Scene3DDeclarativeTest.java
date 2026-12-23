package io.github.bulixengine.core.layout;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.common.host.StandaloneHost;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.software.SoftwareScene3DRasterizer;
import io.github.bulixengine.core.raster.Pixmap;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

/** X3-3: 宣言的 3D（{@code <scene-3d>} の子要素 → {@link Scene3DWorld}）。属性の読み取り・差分更新・消えた要素の解放・束縛・描画。 */
class Scene3DDeclarativeTest {

    private static final String SCENE = "<scene-3d id='s' style='width:64px;height:64px' data-background='#101820'>"
            + "<camera-3d position='0 0 4' look-at='0 0 0' fov='45'></camera-3d>"
            + "<light-3d type='directional' direction='0 0 -1' color='#ffffff' intensity='1'></light-3d>"
            + "<light-3d type='ambient' color='#ffffff' intensity='0.2'></light-3d>"
            + "<mesh-3d id='hero' shape='box' size='1.5' color='#ff0000' position='0 0 0'></mesh-3d>"
            + "</scene-3d>";

    private static StandaloneHost view(String html) {
        StandaloneHost v = new StandaloneHost("<div>" + html + "</div>", 200, 200, FontResolver.FALLBACK);
        v.ui().flushInvalidation();
        return v;
    }

    private static Scene3DWorld world(StandaloneHost v) {
        Scene3DWorld w = v.ui().scene3d().byElementId("s");
        assertNotNull(w, "scene-3d の世界ができている");
        return w;
    }

    private static void set(StandaloneHost v, String id, String attr, String value) {
        HtmlNode n = v.ui().findNode(id);
        assertNotNull(n, id);
        n.setAttribute(attr, value); // 知らせる書き込み: 台帳に載り、そのシーンだけが読み直される（M5-4 ⑤）
        v.ui().flushInvalidation();
    }

    @Test
    void childrenBecomeNodesCameraAndLights() {
        StandaloneHost v = view(SCENE);
        Scene3DWorld w = world(v);
        assertEquals(1, w.arena().aliveCount(), "mesh-3d が 1 ノード");
        assertEquals(4f, w.camera().eyeZ(), 1e-5f);
        assertEquals(45f, (float) Math.toDegrees(w.camera().fovYRadians()), 1e-3f);
        assertEquals(0.2f, w.light().ambientR(), 1e-5f);
        assertEquals(-1f, w.light().dirZ(), 1e-5f);
        assertEquals(0, w.light().extraCount());
        assertEquals(0xFF101820, w.look().clearColorArgb());
    }

    @Test
    void theDeclaredSceneRendersWhatItDescribes() {
        Scene3DWorld w = world(view(SCENE));
        Pixmap p = SoftwareScene3DRasterizer.render(w.snapshot(), 64, 64);
        int c = p.get(32, 32);
        assertTrue(((c >> 16) & 0xFF) > 200 && (c & 0xFF) < 110, "中央に赤い箱（正面の光の白い照り返しが混ざる）: " + Integer.toHexString(c));
        assertEquals(0xFF101820, p.get(2, 2), "背景色");
    }

    @Test
    void noChangeMeansNoWorldChange() {
        StandaloneHost v = view(SCENE);
        Scene3DWorld w = world(v);
        var before = w.snapshot();
        v.ui().requestRestyle();
        v.ui().flushInvalidation();
        v.ui().flushInvalidation();
        assertSame(before, w.snapshot(), "記述が同じなら世界は触らない（静止した 3D は描き直されない）");
    }

    @Test
    void anAttributeChangeUpdatesOnlyThatNode() {
        StandaloneHost v = view(SCENE);
        Scene3DWorld w = world(v);
        var meshes = w.geometry().buffers();
        set(v, "hero", "position", "1.5 0 0");
        assertEquals(1, w.arena().aliveCount(), "ノードは作り直さない");
        assertSame(meshes, w.geometry().buffers(), "形も作り直さない");
        Pixmap p = SoftwareScene3DRasterizer.render(w.snapshot(), 64, 64);
        assertEquals(0xFF101820, p.get(20, 32), "元の位置は空いた");
        int moved = p.get(52, 32);
        assertTrue(((moved >> 16) & 0xFF) > 100, "右へ動いた: " + Integer.toHexString(moved));
    }

    @Test
    void changingTheSameShapeBackAndForthDoesNotGrowThePools() {
        StandaloneHost v = view(SCENE);
        Scene3DWorld w = world(v);
        set(v, "hero", "color", "#00ff00");
        int materials = w.materials().count();
        var geometry = w.geometry().buffers();
        for (int i = 0; i < 6; i++) {
            set(v, "hero", "color", i % 2 == 0 ? "#ff0000" : "#00ff00");
        }
        assertEquals(materials, w.materials().count(), "赤・緑を行き来しても材質は増えない（同じ記述は共有）");
        assertSame(geometry, w.geometry().buffers());
    }

    @Test
    void pointLightsAndSpotsFillTheExtraLightList() {
        StandaloneHost v = view("<scene-3d id='s' style='width:64px;height:64px'>"
                + "<light-3d type='point' position='1 2 3' color='#ff0000' intensity='4' range='9'></light-3d>"
                + "<light-3d type='spot' position='0 3 0' direction='0 -1 0' inner='10' outer='20'></light-3d>"
                + "</scene-3d>");
        Scene3DWorld w = world(v);
        assertEquals(2, w.light().extraCount());
        float[] d = w.light().extraData();
        assertEquals(1f, d[0], 1e-5f);
        assertEquals(9f, d[3], 1e-5f);
        assertEquals(4f, d[4], 1e-5f, "色 × 強さ");
        assertEquals(0f, w.light().intensity(), "主ライトの記述が無いので消える");
    }

    @Test
    void groupsMoveTheirChildrenAndRemovedElementsAreFreed() {
        StandaloneHost v = view("<scene-3d id='s' style='width:64px;height:64px' data-background='#000000'>"
                + "<camera-3d position='0 0 6'></camera-3d>"
                + "<group-3d id='g' position='1 0 0'>"
                + "<mesh-3d id='a' shape='sphere' radius='0.4'></mesh-3d>"
                + "<mesh-3d id='b' shape='plane' size='1 1' position='0 1 0'></mesh-3d>"
                + "</group-3d></scene-3d>");
        Scene3DWorld w = world(v);
        assertEquals(3, w.arena().aliveCount(), "group + 子 2 つ");
        int a = -1;
        for (int i = 0; i < w.arena().highWater(); i++) if (w.arena().meshId(i) >= 0 && w.arena().parentOf(i) >= 0) { a = i; break; }
        assertTrue(a >= 0, "子はグループの下にいる");

        HtmlNode b = v.ui().findNode("b");
        b.parent().removeChild(b);
        v.ui().requestRestyle();
        v.ui().flushInvalidation();
        assertEquals(2, w.arena().aliveCount(), "消えた要素のノードは解放される");

        HtmlNode g = v.ui().findNode("g");
        g.parent().removeChild(g);
        v.ui().requestRestyle();
        v.ui().flushInvalidation();
        assertEquals(0, w.arena().aliveCount(), "グループを消せば子も一緒に（二重解放なし）");
    }

    @Test
    void invalidAttributesFallBackToDefaultsWithoutThrowing() {
        StandaloneHost v = view("<scene-3d id='s' style='width:64px;height:64px'>"
                + "<camera-3d position='a b c' fov='wide'></camera-3d>"
                + "<mesh-3d shape='teapot' size='x y' color='nonsense' position='1 2'></mesh-3d>"
                + "<mesh-3d src='not-a-model'></mesh-3d>"
                + "</scene-3d>");
        Scene3DWorld w = world(v);
        assertEquals(2, w.arena().aliveCount());
        assertEquals(5f, w.camera().eyeZ(), 1e-5f, "既定のカメラ位置");
        SoftwareScene3DRasterizer.render(w.snapshot(), 32, 32); // 描いても落ちない
    }

    @Test
    void anImageAttributeTexturesTheMesh() throws Exception {
        byte[] png = io.github.bulixengine.core.raster.PngEncoder.encode(2, 1, new int[]{0xFFFF0000, 0xFF0000FF});
        String uri = "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(png);
        StandaloneHost v = view("<scene-3d id='s' style='width:64px;height:64px' data-background='#000000'>"
                + "<camera-3d position='0 0 3.2'></camera-3d>"
                + "<light-3d type='ambient' color='#ffffff' intensity='1'></light-3d>"
                + "<mesh-3d shape='box' size='2 2 0.2' unlit texture='" + uri + "'></mesh-3d></scene-3d>");
        Pixmap p = SoftwareScene3DRasterizer.render(world(v).snapshot(), 64, 64);
        int left = p.get(16, 32), right = p.get(48, 32); // 画素の中心より外（隣の色が混ざらない所）
        assertTrue(((left >> 16) & 0xFF) > 200 && (left & 0xFF) < 60, "左は赤: " + Integer.toHexString(left));
        assertTrue((right & 0xFF) > 200 && ((right >> 16) & 0xFF) < 60, "右は青: " + Integer.toHexString(right));
    }

    @Test
    void aSceneThatDisappearsDropsItsSyncState() {
        StandaloneHost v = view(SCENE);
        world(v);
        HtmlNode s = v.ui().findNode("s");
        s.parent().removeChild(s);
        v.ui().requestRestyle();
        v.ui().flushInvalidation();
        assertNull(v.ui().scene3d().byElementId("s"), "要素が無い");
    }

    /** シーンの無い文書でも、あとから入れた scene-3d は次のフレームで拾う（子の並びが変わった親の下を台帳から探す）。 */
    @Test
    void aSceneAddedLaterIsPickedUpAfterSceneLessFrames() {
        StandaloneHost v = view("<p id='p'>no scene yet</p>");
        for (int i = 0; i < 3; i++) { // シーンの無いフレームを重ねる（走査を省く状態にする）
            v.ui().requestRestyle();
            v.ui().flushInvalidation();
        }
        assertNull(v.ui().scene3d().byElementId("late"));
        HtmlNode holder = v.ui().findNode("p").parent();
        io.github.bulixengine.core.dom.node.HtmlElement scene = io.github.bulixengine.core.dom.node.HtmlElement.create("scene-3d");
        scene.setAttribute("id", "late");
        scene.setAttribute("style", "width:64px;height:64px");
        holder.appendChild(scene);
        v.ui().requestRestyle();
        v.ui().flushInvalidation();
        // world() は作らずに引く（byElementId は無ければ作るので、同期が拾ったかを確かめられない）
        assertNotNull(v.ui().scene3d().world(scene.nodeId()), "あとから入れた scene-3d の世界ができる");
    }
}

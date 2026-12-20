package io.github.bulixengine.extension.scene3d;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.OfficialExtensions;
import io.github.bulixengine.host.View;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * X3-3: 公式の 3D 拡張のサービス {@code Scene3D#controller(id)}（ヘッドレスの面で、描画・ピック・文書との同居・失敗時の不変性）。M6f-5C で
 * {@code View#scene3d} から拡張のサービスへ移し、拡張を入れないビューの {@code <scene-3d>} は 3D の世界を作らない。
 */
class Scene3DControllerTest {

    private static final String PAGE = "<html><body style='margin:0;background:#202020'>"
            + "<scene-3d id='view' style='position:absolute;left:20px;top:10px;width:120px;height:100px' data-background='#101820'>"
            + "<camera-3d position='0 0 4' look-at='0 0 0'></camera-3d>"
            + "<light-3d type='directional' direction='0 0 -1' intensity='1'></light-3d>"
            + "<light-3d type='ambient' intensity='0.3'></light-3d>"
            + "<mesh-3d id='doc' shape='box' size='1' color='#00ff00' position='-1.4 0 0'></mesh-3d>"
            + "</scene-3d>"
            + "<div id='cover' style='position:absolute;left:150px;top:10px;width:40px;height:40px;background:#f00'></div>"
            + "</body></html>";

    private static View surface() {
        return BulixEngine.html(PAGE).size(200, 130).clearColor(0xFF000000).extension(OfficialExtensions.scene3d()).build();
    }

    private static Optional<Scene3DController> ctl(View s, String id) {
        return s.extensions().require(Scene3D.class).controller(id);
    }

    private static int px(View s, int x, int y) { return s.pixels()[y * s.pixelWidth() + x]; }

    /**
     * M6f-5C: 拡張を入れないビューの {@code <scene-3d>} は名前の知られていない要素（置換要素でない・3D の世界を作らない・サービスが無い）。
     * 同じエンジンで拡張を入れたビューと入れないビューを並べ、入れた方だけが 3D を描く。
     */
    @Test
    void withoutTheOfficialExtensionSceneThreeDIsAnUnknownElement() {
        try (BulixEngine engine = BulixEngine.builder().build();
             View plain = engine.createView().html(PAGE).size(200, 130).clearColor(0xFF000000).build();
             View with = engine.createView().html(PAGE).size(200, 130).clearColor(0xFF000000).extension(OfficialExtensions.scene3d()).build()) {
            assertTrue(plain.extensions().find(Scene3D.class).isEmpty(), "サービスは拡張を入れたビューだけ");
            assertTrue(with.extensions().find(Scene3D.class).isPresent());
            assertTrue(plain.frame(0, true));
            assertTrue(with.frame(0, true));
            // 拡張なし: 子の <mesh-3d> ほかは名前の知られていないインラインの要素で、空の文字しか持たない（3D の背景 #101820 を描かない）
            assertEquals(0xFF202020, px(plain, 30, 15), "拡張なしの scene-3d は場面を描かない（本文の背景のまま）");
            assertEquals(0xFF101820, px(with, 30, 15), "拡張ありは 3D の背景を描く");
        }
    }

    @Test
    void noSuchSceneGivesAnEmptyController() {
        try (View s = surface()) {
            assertTrue(ctl(s, "nope").isEmpty());
            assertTrue(ctl(s, "cover").isEmpty(), "scene-3d でない要素");
            assertTrue(ctl(s, null).isEmpty());
            assertTrue(ctl(s, "view").isPresent());
        }
    }

    @Test
    void nodesAddedThroughTheApiAreDrawnNextToTheDocumentsOwn() {
        try (View s = surface()) {
            Scene3DController c = ctl(s, "view").orElseThrow();
            assertEquals("view", c.elementId());
            c.setDirectionalLight(0, 0, -1, 0xFFFFFFFF, 1.0);
            int box = c.addBox(1.2, 1.2, 1.2, 0xFFFF0000);
            c.setPosition(box, 1.4, 0, 0);
            assertTrue(s.frame(0, true));
            // 領域は (20,10)-(140,110)。中心 (80,60)。文書の緑の箱は左、API の赤い箱は右
            int left = px(s, 80 - 35, 60), right = px(s, 80 + 35, 60);
            assertTrue(((left >> 8) & 0xFF) > 100 && ((left >> 16) & 0xFF) < 60, "左は文書の緑: " + Integer.toHexString(left));
            assertTrue(((right >> 16) & 0xFF) > 100 && ((right >> 8) & 0xFF) < 60, "右は API の赤: " + Integer.toHexString(right));
        }
    }

    @Test
    void raycastReturnsTheNodeTheApiAdded() {
        try (View s = surface()) {
            Scene3DController c = ctl(s, "view").orElseThrow();
            int box = c.addBox(1.2, 1.2, 1.2, 0xFFFF0000);
            s.frame(0, true); // 一度配置して要素の大きさを確定する
            Optional<Hit3DResult> hit = c.raycast(60, 50); // 要素の中心
            assertTrue(hit.isPresent());
            assertEquals(box, hit.get().nodeId());
            assertEquals(0.6, hit.get().z(), 1e-3, "手前の面（z = +0.6）");
            assertTrue(hit.get().distance() > 3.0 && hit.get().distance() < 4.0);
            assertTrue(c.raycast(2, 2).isEmpty(), "角は何にも当たらない");
        }
    }

    @Test
    void pickRespectsTwoDElementsAboveTheScene() {
        try (View s = surface()) {
            Scene3DController c = ctl(s, "view").orElseThrow();
            c.addBox(1.2, 1.2, 1.2, 0xFFFF0000);
            s.frame(0, true);
            assertTrue(c.pick(80, 60).isPresent(), "シーンの中心");
            assertTrue(c.pick(30, 20).isEmpty(), "角は外れ");
            assertTrue(c.pick(170, 30).isEmpty(), "カバー（別の 2D 要素）の上は 3D ではない");
        }
    }

    @Test
    void cameraLightsAndBackgroundCanBeChanged() {
        try (View s = surface()) {
            Scene3DController c = ctl(s, "view").orElseThrow();
            c.setBackground(0xFF0000FF);
            s.frame(0, true);
            int blue = px(s, 25, 15);
            assertTrue((blue & 0xFF) > 200 && ((blue >> 16) & 0xFF) < 40, "背景が青: " + Integer.toHexString(blue));

            int before = px(s, 80 - 35, 60);
            c.setDirectionalLight(0, 0, 1, 0xFFFFFFFF, 1.0); // 裏から照らす → 手前の面は暗く
            c.setAmbientLight(0xFF000000, 0.0);
            s.frame(16, false);
            int dark = px(s, 80 - 35, 60);
            assertTrue(((dark >> 8) & 0xFF) < ((before >> 8) & 0xFF) / 2, "ライトを変えると絵が変わる: " + Integer.toHexString(before) + " → " + Integer.toHexString(dark));

            assertTrue(c.addPointLight(-1.4, 0, 2, 0xFFFFFFFF, 6.0, 8.0));
            s.frame(32, false);
            int lit = px(s, 80 - 35, 60);
            assertTrue(((lit >> 8) & 0xFF) > ((dark >> 8) & 0xFF) + 40, "ポイントライトで明るくなる");
            c.clearExtraLights();

            c.setCamera(0, 0, 8, 0, 0, 0, 30);
            c.setBloom(true, 0.8, 0.5, 6.0);
            assertTrue(s.frame(48, false), "カメラとブルームの変更も描き直しを起こす");
        }
    }

    @Test
    void aBadGltfIsRejectedAndTheSceneIsUntouched() {
        try (View s = surface()) {
            Scene3DController c = ctl(s, "view").orElseThrow();
            assertThrows(IllegalArgumentException.class, () -> c.loadGltf(new byte[]{1, 2, 3, 4}));
            assertThrows(IllegalArgumentException.class, () -> c.loadGltf("{}".getBytes()));
            s.frame(0, true);
            assertTrue(c.raycast(60, 50).isEmpty(), "失敗したので何も増えていない（文書の箱は左にある）");
        }
    }

    @Test
    void unknownNodesAreRejectedAndRemovedNodesDisappear() {
        try (View s = surface()) {
            Scene3DController c = ctl(s, "view").orElseThrow();
            assertThrows(IllegalArgumentException.class, () -> c.setPosition(9999, 0, 0, 0));
            int box = c.addBox(1.2, 1.2, 1.2, 0xFFFF0000);
            s.frame(0, true);
            assertTrue(c.raycast(60, 50).isPresent());
            c.setVisible(box, false);
            assertTrue(c.raycast(60, 50).isEmpty(), "隠したら当たらない");
            c.setVisible(box, true);
            c.removeNode(box);
            assertTrue(c.raycast(60, 50).isEmpty());
            assertThrows(IllegalArgumentException.class, () -> c.removeNode(box), "二重に外せない");
        }
    }

    @Test
    void aStaticSceneIsNotRedrawnButAnApiChangeIs() {
        try (View s = surface()) {
            Scene3DController c = ctl(s, "view").orElseThrow();
            assertTrue(s.frame(0, false));
            assertFalse(s.frame(16, false), "静止した 3D は描き直さない（面の静止判定）");
            assertFalse((s.untilNextFrameMs() == 0));
            int box = c.addBox(1, 1, 1, 0xFFFFFFFF);
            assertTrue((s.untilNextFrameMs() == 0), "API でノードを足したら次のフレームが要る");
            assertTrue(s.frame(32, false));
            c.setRotationDegrees(box, 0, 30, 0);
            assertTrue(s.frame(48, false));
            assertFalse(s.frame(64, false));
        }
    }
}

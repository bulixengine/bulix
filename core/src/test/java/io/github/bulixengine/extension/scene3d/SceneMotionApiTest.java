package io.github.bulixengine.extension.scene3d;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.scene3d.SkinnedGlb;
import io.github.bulixengine.host.View;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

/** P6d: 動き・骨・影の公開の API の使い方と、断り方・寿命。 */
class SceneMotionApiTest {
    private static Vector3 position(Object3D o) { return o.getPosition(new Vector3()); }

    @Test
    void aModelFromJavaPlaysItsAnimation() {
        try (View v = SceneApiTest.view(SceneApiTest.EMPTY)) {
            Scene s = SceneApiTest.scene(v);
            Object3D model = s.loadGltf(SkinnedGlb.bytes());
            s.add(model);
            List<AnimationClip> clips = model.getAnimations();
            assertEquals(2, clips.size());
            assertEquals("wave", clips.get(0).getName());
            assertEquals(1.0, clips.get(0).getDuration());
            assertEquals(clips, model.getAnimations());
            assertEquals(List.of(), s.createGroup().getAnimations());

            AnimationMixer mixer = s.createAnimationMixer(model);
            AnimationAction wave = mixer.clipAction(clips.get(0));
            assertSame(wave, mixer.clipAction(model.getAnimations().get(0)));
            assertSame(clips.get(0), wave.getClip());
            assertFalse(wave.isRunning());
            wave.setLoop(AnimationLoop.ONCE, 1).setClampWhenFinished(true).play();
            assertTrue(wave.isRunning());
            mixer.update(0.5);
            Object3D body = model.getObjectByName("body");
            assertEquals(2, position(body).x(), 1e-5);
            assertEquals(0.5, wave.getTime(), 1e-9);
            assertEquals(1, wave.getEffectiveWeight());
            mixer.setTimeScale(2);
            mixer.update(5);
            assertEquals(4, position(body).x(), 1e-5);
            assertEquals(10.5, mixer.getTime(), 1e-9);
            assertFalse(wave.isRunning());

            SkinnedMesh skin = (SkinnedMesh) model.getObjectByName("part");
            assertEquals(2, skin.getSkeleton().getBones().size());
            assertEquals(skin.getSkeleton(), ((SkinnedMesh) skin.getChildren().get(0)).getSkeleton(), "形の 2 つの部分は同じ骨組み");
            assertEquals(4, skin.getGeometry().getAttribute("skinIndex").getCount());

            AnimationAction grow = mixer.clipAction(clips.get(1));
            wave.reset().setTimeScale(0.5).setWeight(0.5).play();
            grow.play();
            wave.crossFadeTo(grow, 1);
            mixer.setTimeScale(1);
            mixer.update(0.5);
            assertEquals(0.25, wave.getEffectiveWeight(), 1e-9);
            assertEquals(0.5, grow.getEffectiveWeight(), 1e-9);
            wave.setPaused(true);
            assertTrue(wave.isPaused());
            mixer.stopAllAction();
            assertEquals(0, position(body).x(), 0, "止めると動かす前へ戻る");
            model.dispose();
            assertThrows(IllegalStateException.class, () -> mixer.update(0.1));
        }
    }

    @Test
    void aModelInTheDocumentHasAnimationsUntilItsSourceChanges() {
        String src = "data:model/gltf-binary;base64," + Base64.getEncoder().encodeToString(SkinnedGlb.bytes());
        try (View v = SceneApiTest.view("<html><body style='margin:0'><scene-3d id='view' style='display:block;width:100px;height:100px'>"
                + "<mesh-3d id='m' src='" + src + "'></mesh-3d></scene-3d></body></html>")) {
            v.frame(0, true);
            Object3D m = SceneApiTest.scene(v).getObjectByName("m");
            assertEquals(2, m.getAnimations().size());
            AnimationMixer mixer = SceneApiTest.scene(v).createAnimationMixer(m);
            mixer.clipAction(m.getAnimations().get(0)).play();
            mixer.update(0.5);
            assertEquals(2, position(m.getObjectByName("body")).x(), 1e-5);
            v.window().getDocument().getElementById("m").removeAttribute("src");
            v.frame(16, true);
            assertEquals(List.of(), m.getAnimations());
            mixer.update(0.5); // 動かす物はもう無い
        }
    }

    @Test
    void aClipMadeInJavaMovesAnyTree() {
        try (View v = SceneApiTest.view(SceneApiTest.EMPTY)) {
            Scene s = SceneApiTest.scene(v);
            Group door = s.createGroup();
            Mesh leaf = SceneApiTest.box(s, 1, 0xFF0000);
            leaf.setName("door.leaf");
            door.add(leaf);
            KeyframeTrack turn = new KeyframeTrack("door.leaf.quaternion", new float[] {0, 2}, new float[] {0, 0, 0, 1, 0, 1, 0, 0});
            KeyframeTrack hop = new KeyframeTrack(".position", new float[] {0, 1}, new float[] {0, 0, 0, 0, 3, 0}, KeyframeInterpolation.DISCRETE);
            assertEquals(KeyframeInterpolation.LINEAR, turn.getInterpolation());
            assertEquals("door.leaf.quaternion", turn.getName());
            assertEquals(2, turn.getTimes().length);
            assertEquals(8, turn.getValues().length);
            AnimationClip open = s.createAnimationClip("open", -1, List.of(turn, hop));
            assertEquals(2.0, open.getDuration());
            AnimationMixer mixer = s.createAnimationMixer(door);
            assertSame(door, mixer.getRoot());
            mixer.clipAction(open).play();
            mixer.update(1);
            assertEquals(3, position(door).y(), 1e-6, "名前が空なら根");
            assertEquals(Math.sqrt(0.5), leaf.getQuaternion(new Quaternion()).y(), 1e-6);

            for (String bad : new String[] {"leaf", "leaf.color", "position"}) {
                assertThrows(IllegalArgumentException.class, () -> s.createAnimationClip("x", 1,
                        List.of(new KeyframeTrack(bad, new float[] {0}, new float[] {0, 0, 0}))), bad);
            }
            assertThrows(IllegalArgumentException.class, () -> mixer.update(Double.NaN));
            assertThrows(IllegalArgumentException.class, () -> mixer.clipAction(open).setWeight(-1));
            assertThrows(IllegalArgumentException.class, () -> mixer.clipAction(open).setLoop(AnimationLoop.REPEAT, 0));
        }
    }

    @Test
    void aSkinnedMeshMadeInJavaFollowsItsBones() {
        try (View v = SceneApiTest.view(SceneApiTest.EMPTY)) {
            Scene s = SceneApiTest.scene(v);
            PerspectiveCamera camera = s.createPerspectiveCamera(45, 0.1, 100);
            camera.setPosition(0, 0, 5);
            s.setCamera(camera);
            BufferGeometry strip = s.createBufferGeometry()
                    .setAttribute("position", new BufferAttribute(new float[] {-0.5f, 0, 0, 0.5f, 0, 0, 0.5f, 1, 0, -0.5f, 1, 0}, 3))
                    .setIndex(new int[] {0, 1, 2, 0, 2, 3});
            strip.update();
            Group hip = s.createGroup(), knee = s.createGroup();
            hip.add(knee);
            s.add(hip);
            Skeleton bones = s.createSkeleton(List.of(hip, knee));
            assertEquals(List.of(hip, knee), bones.getBones());
            Material red = s.createMaterial().setColor(0xFF0000).setUnlit(true).setDoubleSided(true);
            assertThrows(IllegalArgumentException.class, () -> s.createSkinnedMesh(strip, red, bones), "骨の番号と重みが無い");
            strip.setAttribute("skinIndex", new BufferAttribute(new float[] {0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0}, 4))
                    .setAttribute("skinWeight", new BufferAttribute(new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0}, 4));
            strip.update();
            SkinnedMesh mesh = s.createSkinnedMesh(strip, red, bones);
            s.add(mesh);
            assertEquals(bones, mesh.getSkeleton());
            v.frame(0, true);
            assertNotEquals(0xFFFF0000, v.pixels()[20 * v.pixelWidth() + 90]);
            knee.setPosition(1.5, 0.5, 0);
            v.frame(16, true);
            assertEquals(0xFFFF0000, v.pixels()[20 * v.pixelWidth() + 80], "先の頂点だけが骨と動く");
            BufferGeometry plain = s.createBoxGeometry(1, 1, 1);
            assertThrows(IllegalArgumentException.class, () -> mesh.setGeometry(plain));
            assertThrows(IllegalArgumentException.class, () -> s.createSkinnedMesh(strip, red, s.createSkeleton(List.of(hip))), "骨が足りない");
            assertThrows(IllegalArgumentException.class, () -> s.createSkeleton(List.of()));
            knee.dispose();
            assertNull(bones.getBones().get(1));
        }
    }

    @Test
    void shadowSettingsSurviveOtherChanges() {
        try (View v = SceneApiTest.view(SceneApiTest.EMPTY)) {
            Scene s = SceneApiTest.scene(v);
            DirectionalLight sun = s.createDirectionalLight(0xFFFFFF, 1);
            assertFalse(sun.isCastShadow());
            assertEquals(100, sun.getShadowDistance());
            sun.setCastShadow(true);
            sun.setShadowDistance(40);
            sun.setColor(0x808080);
            sun.setIntensity(2);
            sun.setDirection(1, -1, 0);
            assertTrue(sun.isCastShadow());
            assertEquals(40, sun.getShadowDistance());
            assertThrows(IllegalArgumentException.class, () -> sun.setShadowDistance(0));
            Mesh m = SceneApiTest.box(s, 1, 0xFF0000);
            assertTrue(m.isCastShadow() && m.isReceiveShadow());
            m.setCastShadow(false);
            assertTrue(!m.isCastShadow() && m.isReceiveShadow());
            m.setReceiveShadow(false);
            m.setCastShadow(true);
            assertTrue(m.isCastShadow() && !m.isReceiveShadow());
        }
    }
}

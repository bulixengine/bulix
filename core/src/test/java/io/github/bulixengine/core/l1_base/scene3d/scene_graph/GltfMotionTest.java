package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.test_support.page_samples.SkinnedGlb;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.gltf_loading.GltfBinaryLoader;
import io.github.bulixengine.core.l1_base.scene3d.animation.MotionAction;
import io.github.bulixengine.core.l1_base.scene3d.animation.MotionMixer;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionClip;
import io.github.bulixengine.test_support.page_samples.SkinnedGlb;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/** BX-213K: glTF のスキンと節の動き（{@code GltfMotion}）。 */
class GltfMotionTest {
    private static final class Loaded {
        final Scene3DWorld w = new Scene3DWorld();
        final int holder = w.arena().allocateNode();
        final GltfBinaryLoader.Result r;
        final MotionMixer mixer = new MotionMixer(w, holder);

        Loaded(UnaryOperator<String> edit) { r = GltfBinaryLoader.load(SkinnedGlb.bytes(edit), w, holder); }

        List<MotionClip> clips() { return ((ClipsPart) w.arena().part(holder)).clips(); }

        void play(int clip, double seconds) {
            MotionAction a = mixer.action(clips().get(clip));
            a.loopOnce();
            a.setClampWhenFinished(true);
            a.play();
            mixer.update(seconds);
        }

        /** 形の {@code v} 番目の頂点の今の位置（2 つの形で同じはず）。 */
        float[] vertex(int v) {
            Scene3DSnapshot s = w.snapshot();
            float[] first = null;
            int shapes = 0;
            for (int i = s.next(0); i >= 0; i = s.next(i + 1), shapes++) {
                MeshHandle mesh = s.geometry().mesh(s.meshId(i));
                float[] p = new float[6];
                for (int k = 0; k < 6; k++) p[k] = mesh.vertices().data().getFloat((mesh.firstVertex() + v) * mesh.vertices().stride() + k * 4);
                mesh.skin().move(v, s.pose(i), new float[12], p);
                p = java.util.Arrays.copyOf(p, 3);
                if (first == null) first = p;
                else assertArrayEquals(first, p, 0f);
            }
            assertEquals(2, shapes, "2 つ目の形にも骨組みが付く");
            return first;
        }
    }

    /** 登録の途中で失敗したら（形の置き場のメモリが無い）、足したノード・形・材質を捨てて、世界は前のまま（BX-382）。 */
    @Test
    void aLoadThatFailsHalfwayLeavesTheWorldAsItWas() {
        int[] left = {Integer.MAX_VALUE};
        Scene3DWorld w = new Scene3DWorld(1, bytes -> {
            if (left[0]-- <= 0) throw new OutOfMemoryError("試験");
            return ByteBuffer.allocateDirect(bytes);
        });
        int holder = w.arena().allocateNode();
        int failures = 0;
        for (int pages = 0; ; pages++, failures++) {
            int nodes = w.arena().aliveCount();
            left[0] = pages;
            try {
                GltfBinaryLoader.load(SkinnedGlb.bytes(), w, holder);
                break;
            } catch (OutOfMemoryError e) {
                String at = "ページ " + pages + " 枚の後";
                assertEquals(nodes, w.arena().aliveCount(), at);
                assertTrue(w.materials().count() <= 2, at + ": 既定の材質のほかは、捨てた番号を使い回す");
                assertEquals(Scene3DArena.NULL_NODE, w.arena().firstChild(holder), at);
                assertNull(w.arena().part(holder), at + ": 動きも付かない");
                assertNull(w.geometry().meshOrNull(0), at);
                assertEquals(0, w.geometry().reservedBytes(), at);
            }
        }
        assertEquals(3, failures, "頂点・添字・骨のページの 3 か所で失敗した");
        assertNotNull(w.arena().part(holder));
    }

    @Test
    void aSkinnedModelMovesWithItsClips() {
        Loaded m = new Loaded(j -> j);
        assertArrayEquals(new float[] {0.5f, 2, 0}, m.vertex(2), 1e-5f, "動かす前");
        assertEquals(List.of("wave", ""), m.clips().stream().map(MotionClip::name).toList());
        assertEquals(1f, m.clips().get(0).duration());
        assertEquals(0.5f, m.clips().get(1).duration());
        m.play(0, 1);
        // 先の骨は (0, 1) のまわりに 90° 回り、全体は x へ 4 進む: (0.5, 2) → (-1, 1.5) → (3, 1.5)
        assertArrayEquals(new float[] {3, 1.5f, 0}, m.vertex(2), 1e-5f);
        assertArrayEquals(new float[] {4.5f, 0, 0}, m.vertex(1), 1e-5f, "根元は進むだけ");
        m.play(1, 0.6);
        assertArrayEquals(new float[] {2, 2, 0}, m.vertex(2), 1e-5f, "先の骨の拡大は 2 倍");
    }

    @Test
    void aSkinWithoutMatricesUsesTheBonesAsTheyAre() {
        Loaded m = new Loaded(j -> j.replace(",\"inverseBindMatrices\":5", ""));
        assertArrayEquals(new float[] {0.5f, 3, 0}, m.vertex(2), 1e-5f, "逆行列は単位行列");
    }

    @Test
    void movedNodesGetNamesThatPointAtOnlyOneNode() {
        Loaded m = new Loaded(j -> j);
        Scene3DArena a = m.w.arena();
        assertEquals("part", a.name(m.r.allNodes()[1]), "動かさない節の名前はそのまま");
        assertEquals(NAMES, java.util.stream.IntStream.of(m.r.allNodes()).mapToObj(a::name).filter(java.util.Objects::nonNull)
                .filter(n -> n.startsWith("part") || n.equals("body")).sorted().toList());
    }

    private static final List<String> NAMES = List.of("body", "part", "part_3");

    @Test
    void brokenSkinsAndClipsAreRefusedBeforeTheWorldChanges() {
        String[][] cases = {
                {"\"joints\":[2,3]", "\"joints\":[2,9]"}, {"\"joints\":[2,3]", "\"joints\":[]"}, {"\"joints\":[2,3]", "\"joints\":[2]"},
                {"\"skin\":0", "\"skin\":4"}, {"\"path\":\"scale\"", "\"path\":\"colour\""}, {"\"interpolation\":\"STEP\"", "\"interpolation\":\"BEZIER\""},
                {"\"interpolation\":\"STEP\"", "\"interpolation\":\"CUBICSPLINE\""}, {"{\"sampler\":1,", "{\"sampler\":7,"},
                {"\"node\":0,\"path\"", "\"node\":8,\"path\""}, {"\"inverseBindMatrices\":5", "\"inverseBindMatrices\":6"},
                {"\"children\":[1,2]", "\"children\":[1]"}, {"{\"input\":6,\"output\":7}", "{\"output\":7}"},
        };
        for (String[] c : cases) {
            assertTrue(SkinnedGlb.JSON.contains(c[0]), c[0]);
            Scene3DWorld w = new Scene3DWorld();
            int holder = w.arena().allocateNode();
            assertThrows(GltfBinaryLoader.GltfException.class, () -> GltfBinaryLoader.load(SkinnedGlb.bytes(j -> j.replace(c[0], c[1])), w, holder), c[1]);
            assertEquals(Scene3DArena.NULL_NODE, w.arena().firstChild(holder), c[1]);
            assertNull(w.arena().part(holder), c[1]);
        }
    }
}

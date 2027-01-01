package io.github.bulixengine.whole_page.scenes_3d;

import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.scene3d_on_cpu.SoftwareScene3DRasterizer;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshSource;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BX-248B: 3D のワールドも、論理の側が変形を解いて作る不変の写し {@code Scene3DSnapshot} だけが描画の側へ渡る。以前はホストが描画器へ
 * ライブのワールドの引き当てを渡し、描画器がワールドの変形を解いてカメラに縦横比を書き込んでいたので、論理の側があとでワールドを動かすと
 * 前に取ったフレームの絵も変わり、描くだけでワールドの変更の通し回数が進んだ。
 */
class Scene3DFrameBoundaryTest {
    private static final int W = 200, H = 100;
    private static final String HTML = "<html><body style='margin:0'>"
            + "<viewport-3d id='s' style='display:block;width:200px;height:100px'></viewport-3d></body></html>";

    private static int populate(ViewportState v) {
        Scene3DWorld w = v.world();
        w.clearColorArgb(0xFF203040);
        v.camera().lookAt(0, 0, 4, 0, 0, 0, 0, 1, 0);
        MeshHandle box = w.geometry().createBox(1.2f, 1.2f, 1.2f);
        int n = w.arena().allocateNode();
        w.arena().setMesh(n, box.meshId());
        w.arena().setMaterial(n, w.materials().registerColor(0xFFCC6633).materialId());
        w.arena().setRotationEulerRadians(n, 0.3f, 0.4f, 0f);
        return n;
    }

    /** 幅 {@code w} の、手前を向いた四角。 */
    private static MeshSource sheet(float w) {
        return new MeshSource(new float[] {-w, -1, 0, w, -1, 0, w, 1, 0, -w, 1, 0}, null, null, null, 4, null, new int[] {0, 1, 2, 0, 2, 3}, 4, 6);
    }

    private static int[] draw(RenderFrame frame) {
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            cpu.render(cpu.prepare(frame));
            return cpu.pixmap().pixels().clone();
        }
    }

    @Test
    void aFrameKeepsTheWorldAsItWasWhenTaken() {
        try (StandaloneHost v = new StandaloneHost(HTML, W, H, FontResolver.FALLBACK)) {
            ViewportState view = TestScenes.viewport(v, "s");
            Scene3DWorld w = view.world();
            int node = populate(view);
            RenderFrame before = v.ui().renderFrame(null, null, 0L);
            int[] expected = draw(before);
            assertSame(w.snapshot(), before.scene().scene3d().get(view.id()).world(), "フレームの値がワールドの写しを持つ");

            w.arena().setRotationEulerRadians(node, 0.3f, 1.4f, 0f); // 論理の側が回す
            RenderFrame after = v.ui().renderFrame(null, null, 16L);
            assertNotSame(before.scene().scene3d(), after.scene().scene3d(), "変わったワールドは新しい写し");
            assertArrayEquals(expected, draw(before), "前に取ったフレームは、取ったときのワールドの絵で描ける");
            assertFalse(Arrays.equals(expected, draw(after)), "今のフレームは回した絵");
        }
    }

    /**
     * BX-213 §3.1: 確定したフレームは、次を確定するまで、論理の側がどれだけ形を書き換えても取ったときの絵のまま描ける。次を確定した後に先へ進めば
     * もう読めず、描画の側はそのフレームを丸ごと飛ばす（新しい形と古い姿勢を混ぜた絵を描かない）。
     */
    @Test
    void aCommittedFrameIsDrawnAsItWasOrNotAtAll() {
        try (StandaloneHost v = new StandaloneHost(HTML, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            ViewportState view = TestScenes.viewport(v, "s");
            Scene3DWorld w = view.world();
            int mesh = w.arena().meshId(populate(view));
            v.frame(0L, cpu, true);
            RenderFrame old = v.committedFrame();
            int[] expected = cpu.pixmap().pixels().clone();
            for (int i = 1; i < 6; i++) {
                w.geometry().replace(mesh, sheet(0.2f * i));
                w.snapshot();
            }
            assertNotNull(v.drawFrame(cpu, old, null, 1L, true));
            assertArrayEquals(expected, cpu.pixmap().pixels(), "確定したフレームは、取ったときの形で描く");

            v.frame(16L, cpu, true);
            int[] now = cpu.pixmap().pixels().clone();
            assertFalse(Arrays.equals(expected, now));
            for (int i = 1; i < 4; i++) {
                w.geometry().replace(mesh, sheet(0.3f * i));
                w.snapshot();
            }
            assertNull(v.drawFrame(cpu, old, null, 17L, true), "読めなくなったフレームは描かない");
            assertArrayEquals(now, cpu.pixmap().pixels(), "前の絵のまま");
            assertNotNull(v.drawFrame(cpu, null, null, 18L, true), "最後に確定したフレームはいつも描ける");
        }
    }

    @Test
    void drawingDoesNotWriteTheWorldAndEachReaderUsesItsOwnAspect() {
        try (StandaloneHost v = new StandaloneHost(HTML, W, H, FontResolver.FALLBACK)) {
            ViewportState view = TestScenes.viewport(v, "s");
            Scene3DWorld w = view.world();
            populate(view);
            v.ui().flushInvalidation(); // 映し始めの知らせを受け取る
            RenderFrame frame = v.ui().renderFrame(null, null, 0L);
            ViewportSnapshot snap = frame.scene().scene3d().get(view.id());
            assertSame(snap, view.snapshot(), "変わっていなければ同じ写し");

            float aspect = view.camera().aspect();
            draw(frame);
            SoftwareScene3DRasterizer.render(snap, 64, 128); // 縦長に描いても、ワールドのカメラは書き換えない
            assertEquals(aspect, view.camera().aspect(), "縦横比は読み手が描く範囲から決め、ワールドへは書かない");
            assertSame(snap, view.snapshot(), "描くだけではワールドは変わらない");
            assertFalse(v.ui().interactionState().changeLedger().hasPending(), "次のフレームも要らない");
            assertSame(frame.scene().scene3d(), v.ui().renderFrame(null, null, 16L).scene().scene3d(), "3D が変わらなければ同じ組");
        }
    }

    @Test
    void carriedSnapshotSetMatchesTheSetBuiltFromScratch() {
        // BX-286（計画書 §1.16 の外れ 7）: ワールドの写しの組（Scene3DWorlds#lastSnapshots）はどのワールドも変わらなければ前の組を返す。
        // 持ち越した組が、今の各ワールドの写しから最初から組んだ組と同じであることを、片方だけ・両方・どちらも変えないフレームで確かめる
        String html = "<html><body style='margin:0'><viewport-3d id='a' style='display:block;width:100px;height:50px'></viewport-3d>"
                + "<viewport-3d id='b' style='display:block;width:100px;height:50px'></viewport-3d></body></html>";
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            ViewportState a = TestScenes.viewport(v, "a"), b = TestScenes.viewport(v, "b");
            int na = populate(a), nb = populate(b);
            float[][] turns = {{1f, 0f}, {0f, 0f}, {0f, 1f}, {1f, 1f}, {0f, 0f}};
            long t = 0;
            for (float[] turn : turns) {
                if (turn[0] != 0f) a.world().arena().setRotationEulerRadians(na, 0.3f, (float) (t * 0.01), 0f);
                if (turn[1] != 0f) b.world().arena().setRotationEulerRadians(nb, 0.3f, (float) (t * 0.02), 0f);
                var set = v.ui().renderFrame(null, null, t += 16).scene().scene3d();
                assertEquals(2, set.size());
                assertSame(a.snapshot(), set.get(a.id()), "今の窓 a の写し");
                assertSame(b.snapshot(), set.get(b.id()), "今の窓 b の写し");
            }
        }
    }
}

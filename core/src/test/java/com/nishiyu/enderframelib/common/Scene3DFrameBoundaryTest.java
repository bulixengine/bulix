package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.paint.RenderFrame;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.paint.software.SoftwareScene3DRasterizer;
import com.nishiyu.enderframelib.core.scene3d.MeshHandle;
import com.nishiyu.enderframelib.core.scene3d.Scene3DSnapshot;
import com.nishiyu.enderframelib.core.scene3d.Scene3DWorld;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M4-5b: 3D のワールドも、論理の側が変形を解いて作る不変の写し {@link Scene3DSnapshot} だけが描画の側へ渡る。以前はホストが描画器へ
 * ライブのワールドの引き当てを渡し、描画器がワールドの変形を解いてカメラに縦横比を書き込んでいたので、論理の側があとでワールドを動かすと
 * 前に取ったフレームの絵も変わり、描くだけでワールドの変更の通し回数が進んだ。
 */
class Scene3DFrameBoundaryTest {
    private static final int W = 200, H = 100;
    private static final String HTML = "<html><body style='margin:0'>"
            + "<scene-3d id='s' style='display:block;width:200px;height:100px'></scene-3d></body></html>";

    private static int populate(Scene3DWorld w) {
        w.clearColorArgb(0xFF203040);
        w.camera().lookAt(0, 0, 4, 0, 0, 0, 0, 1, 0);
        MeshHandle box = w.geometry().createBox(1.2f, 1.2f, 1.2f);
        int n = w.arena().allocateNode();
        w.arena().setMesh(n, box.meshId());
        w.arena().setMaterial(n, w.materials().registerColor(0xFFCC6633).materialId());
        w.arena().setRotationEulerRadians(n, 0.3f, 0.4f, 0f);
        return n;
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
            Scene3DWorld w = v.scene3d().byElementId("s");
            int node = populate(w);
            RenderFrame before = v.ui().renderFrame(null, null, 0L);
            int[] expected = draw(before);
            assertNotNull(before.scene().scene3d().get(w.worldId()), "フレームの値がワールドの写しを持つ");

            w.arena().setRotationEulerRadians(node, 0.3f, 1.4f, 0f); // 論理の側が回す
            RenderFrame after = v.ui().renderFrame(null, null, 16L);
            assertNotSame(before.scene().scene3d(), after.scene().scene3d(), "変わったワールドは新しい写し");
            assertArrayEquals(expected, draw(before), "前に取ったフレームは、取ったときのワールドの絵で描ける");
            assertFalse(Arrays.equals(expected, draw(after)), "今のフレームは回した絵");
        }
    }

    @Test
    void drawingDoesNotWriteTheWorldAndTheLogicSideSetsTheAspect() {
        try (StandaloneHost v = new StandaloneHost(HTML, W, H, FontResolver.FALLBACK)) {
            Scene3DWorld w = v.scene3d().byElementId("s");
            populate(w);
            RenderFrame frame = v.ui().renderFrame(null, null, 0L);
            assertEquals(2f, w.camera().aspect(), 1e-4f, "論理の側がカメラの縦横比を <scene-3d> の箱に合わせる（当たり判定も同じカメラ）");
            Scene3DSnapshot snap = frame.scene().scene3d().get(w.worldId());
            assertSame(snap, w.snapshot(), "変わっていなければ同じ写し");

            long changes = w.changeCount();
            draw(frame);
            SoftwareScene3DRasterizer.render(snap, 64, 128); // 縦長に描いても、ワールドのカメラは書き換えない
            assertEquals(changes, w.changeCount(), "描くだけではワールドの変更の通し回数は進まない");
            assertEquals(2f, w.camera().aspect(), 1e-4f);
            assertSame(snap, w.snapshot());
            assertSame(frame.scene().scene3d(), v.ui().renderFrame(null, null, 16L).scene().scene3d(), "3D が変わらなければ同じ組");
        }
    }
}

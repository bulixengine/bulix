package io.github.bulixengine.core.l1_base.scene3d.geometry;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Raycaster3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.test_support.renderer_checks.SceneMotionCheck;
import io.github.bulixengine.core.l4_paint.software_renderer.scene3d_on_cpu.SoftwareScene3DRasterizer;
import io.github.bulixengine.test_support.renderer_checks.SceneMotionCheck;
import org.junit.jupiter.api.Test;

/** BX-213 §3.1: 写しは、読み手が確保している間、論理の側がどれだけ先へ進んでも、取ったときの形・姿勢・境界箱の組のまま読める。 */
class SnapshotLifetimeTest {

    @Test
    void anOldPictureOfASkinnedShapeSurvivesItsReplacement() {
        SceneMotionCheck.Bent b = SceneMotionCheck.bent();
        Scene3DWorld w = b.world();
        ViewportSnapshot view = b.view().snapshot();
        Scene3DSnapshot first = view.world();
        int node = first.next(0);
        while (first.pose(node) == null) node = first.next(node + 1);
        int[] picture = SoftwareScene3DRasterizer.render(view, 64, 64).pixels().clone();
        float x = (first.bound(node, 0) + first.bound(node, 3)) / 2, y = (first.bound(node, 1) + first.bound(node, 4)) / 2;
        Raycaster3D.Hit was = new Raycaster3D.Hit(), now = new Raycaster3D.Hit();
        new Raycaster3D().cast(first, x, y, 50, 0, 0, -1, Float.POSITIVE_INFINITY, was);

        assertTrue(first.retain());
        for (int i = 0; i < 4; i++) { // 骨付きの形を骨の無い形へ替えて、写しを進める
            w.geometry().replace(first.meshId(node), MeshShapes.box(1 + i, 1, 1));
            w.snapshot();
        }
        new Raycaster3D().cast(first, x, y, 50, 0, 0, -1, Float.POSITIVE_INFINITY, now);
        assertEquals(was.node, now.node);
        assertEquals(was.t, now.t);
        assertArrayEquals(picture, SoftwareScene3DRasterizer.render(view, 64, 64).pixels(), "前の写しの絵");
        first.release();

        w.geometry().replace(first.meshId(node), MeshShapes.box(9, 1, 1));
        w.snapshot();
        assertFalse(first.retain(), "手放した後に先へ進めば、もう読めない");
        assertThrows(IllegalStateException.class, () -> SoftwareScene3DRasterizer.render(view, 64, 64), "別の時点の形では描かない");
    }
}

package io.github.bulixengine.demo.scene3d;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** 3D のデモ: 場面が描け、球のクリックで名前が出て、地形のブロックは叩くと壊れる。 */
class Scene3DAppTest {
    @Test
    void clickingTheTerrainBreaksABlock() throws Exception {
        String html = Files.readString(Path.of("core-demo/src/main/resources/scene3d/scene3d.html"));
        try (StandaloneHost v = new StandaloneHost(html, 1100, 1000); SoftwareRenderBackend be = new SoftwareRenderBackend(1100, 1000, 1f)) {
            Scene3DApp.wire(v);
            v.frame(0, be, true);
            var chunk = v.document().getElementById("chunk").getBoundingClientRect();
            int x = (int) (chunk.getX() + chunk.getWidth() / 2), y = (int) (chunk.getY() + chunk.getHeight() * 0.6);
            int before = be.pixmap().pixels()[y * 1100 + x], corner = be.pixmap().pixels()[((int) chunk.getY() + 20) * 1100 + x - 480];
            v.mouseMove(x, y);
            v.frame(16, be, false);
            assertEquals(before, be.pixmap().pixels()[y * 1100 + x], "乗せただけでは変わらない");
            v.mouseButton(true, 0);
            v.mouseButton(false, 0);
            v.frame(32, be, false);
            assertNotEquals(before, be.pixmap().pixels()[y * 1100 + x], "叩いたブロックが無くなり、奥が見える");
            assertEquals(corner, be.pixmap().pixels()[((int) chunk.getY() + 20) * 1100 + x - 480], "空はそのまま");
        }
    }

    @Test
    void theDemoDrawsPicksAndRests() throws Exception {
        String html = Files.readString(Path.of("core-demo/src/main/resources/scene3d/scene3d.html"));
        try (StandaloneHost v = new StandaloneHost(html, 1100, 600); SoftwareRenderBackend be = new SoftwareRenderBackend(1100, 600, 1f)) {
            Scene3DApp.wire(v);
            v.frame(0, be, true);
            int first = Arrays.hashCode(be.pixmap().pixels());
            assertTrue(v.frame(200, be, false), "角錐が回る");
            v.frame(400, be, false);
            assertNotEquals(first, Arrays.hashCode(be.pixmap().pixels()));

            var grid = v.document().getElementById("grid").getBoundingClientRect();
            v.mouseMove(grid.getX() + grid.getWidth() / 2, grid.getY() + grid.getHeight() * 0.42); // 真ん中の列の 2 行目あたり
            for (int dy = 0; dy < 60 && v.document().getElementById("gridPicked").getTextContent().equals("なし"); dy += 6) {
                v.mouseMove(grid.getX() + grid.getWidth() / 2, grid.getY() + grid.getHeight() * 0.42 + dy);
                v.mouseButton(true, 0);
                v.mouseButton(false, 0);
            }
            assertTrue(v.document().getElementById("gridPicked").getTextContent().startsWith("金属度"), "球を選んだ");
        }
    }
}

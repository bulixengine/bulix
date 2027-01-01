package io.github.bulixengine.core.l4_paint.image_resources;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.image_resources.PaintResources;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 文字・画像の供給元を独立した持ち物にし、描画器どうしで共有できること。 */
class PaintResourcesTest {

    @Test
    void nullResetsToDefaultsAndSettersChain() {
        PaintResources r = new PaintResources();
        ImageProvider std = r.images();
        FontResolver sysFonts = r.fonts();
        assertNotNull(std);
        assertNotNull(sysFonts);
        ImageProvider custom = new ImageProvider() {
            @Override public Image load(String src, int w, int h) { return null; }
        };
        assertSame(r, r.images(custom));
        assertSame(custom, r.images());
        r.images(null);
        assertNotNull(r.images());
        assertNotSame(custom, r.images());
        FontResolver f = family -> null;
        r.fonts(f);
        assertSame(f, r.fonts());
        r.fonts(null);
        assertNotSame(f, r.fonts());
    }

    @Test
    void sharedResourcesReachTheRendererWithoutForwarding() {
        Pixmap pm = new Pixmap(4, 4);
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) pm.setStraight(x, y, 0xFF336699);
        PaintResources shared = new PaintResources();
        // 2 つの描画器が同じ供給元を共有する。供給元に 1 回書けば、どちらの描画にも効く
        SoftwareRenderBackend a = new SoftwareRenderBackend(60, 40, 1f, shared);
        SoftwareRenderBackend b = new SoftwareRenderBackend(60, 40, 1f, shared);
        io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame items = TestItems.sceneFrame(
                "<html><body style='margin:0'><img src='host:pic' style='display:block;width:40px;height:30px'></body></html>", 60, 40);
        a.render(items.at(1000L));
        assertEquals(0, a.pixmap().get(20, 15) >>> 24, "供給元が無ければ画像は空");
        shared.images(new ImageProvider() {
            @Override public Image load(String src, int w, int h) { return "host:pic".equals(src) ? new Image(pm, 4, 4) : null; }
        });
        a.render(items.at(1000L));
        b.render(items.at(1000L));
        assertEquals(0xFF336699, a.pixmap().get(20, 15));
        assertEquals(0xFF336699, b.pixmap().get(20, 15));
    }

    @Test
    void ownResourcesAreIndependentAndNullIsRejected() {
        SoftwareRenderBackend a = new SoftwareRenderBackend(8, 8);
        SoftwareRenderBackend b = new SoftwareRenderBackend(8, 8);
        a.images(new ImageProvider() {
            @Override public Image load(String src, int w, int h) { return null; }
        });
        assertThrows(NullPointerException.class, () -> new SoftwareRenderBackend(8, 8, 1f, (io.github.bulixengine.core.l4_paint.image_resources.PaintResources) null));
    }
}

package io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes;

import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.PanelPart;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.extension.scene3d.Panel3D;
import io.github.bulixengine.web.Element;

/** {@link Panel3D} の実装（設定はノードの {@link PanelPart} だけが持つ）。 */
final class PanelImpl extends NodeImpl implements Panel3D {
    PanelImpl(Lease<Scene3DWorld> world, int id) {
        super(world, id);
    }

    private PanelPart panel() { return (PanelPart) arena().part(id()); }

    @Override public Element getElement() { return host().panelElement(panel().number()); }

    @Override public double getPixelsPerUnit() { return panel().pixelsPerUnit(); }

    @Override
    public void setPixelsPerUnit(double pixels) {
        if (!(pixels > 0)) throw new IllegalArgumentException("pixels: " + pixels);
        world.get().panels().pixelsPerUnit(id(), f(pixels, "pixels"));
    }
}

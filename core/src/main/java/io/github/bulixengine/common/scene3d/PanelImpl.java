package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.core.scene3d.PanelPart;
import io.github.bulixengine.extension.scene3d.Panel3D;
import io.github.bulixengine.web.Element;

/** {@link Panel3D} の実装（設定はノードの {@link PanelPart} だけが持つ）。 */
final class PanelImpl extends NodeImpl implements Panel3D {
    PanelImpl(NodeHost host, int id) {
        super(host, id);
    }

    private PanelPart panel() { return (PanelPart) arena().part(id()); }

    @Override public Element getElement() { return host.panelElement(panel().number()); }

    @Override public double getPixelsPerUnit() { return panel().pixelsPerUnit(); }

    @Override
    public void setPixelsPerUnit(double pixels) {
        if (!(pixels > 0)) throw new IllegalArgumentException("pixels: " + pixels);
        host.world().panels().pixelsPerUnit(id(), f(pixels, "pixels"));
    }

    /** Java が作った板は、要素も文書から外す。 */
    @Override
    public void dispose() {
        if (!alive()) return;
        Element element = getElement();
        int number = panel().number();
        super.dispose();
        host.world().panels().remove(number);
        element.remove();
    }
}

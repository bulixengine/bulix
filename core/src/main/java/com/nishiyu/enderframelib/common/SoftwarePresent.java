package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.raster.Pixmap;

/** {@link PresentTarget#software}: CPU の描画器の画素を窓へ写す。大きさか倍率が変わったら描画器を作り直す。 */
final class SoftwarePresent implements PresentTarget {
    private final WindowSpec spec;
    private final Blit blit;
    private SoftwareRenderBackend cpu;
    private int cssW, cssH;
    private float scale;

    SoftwarePresent(int cssW, int cssH, float scale, WindowSpec spec, Blit blit) {
        this.spec = spec;
        this.blit = blit;
        this.cpu = create(cssW, cssH, scale);
    }

    private SoftwareRenderBackend create(int w, int h, float s) {
        if (!(s > 0f)) throw new IllegalArgumentException("scale must be > 0");
        cssW = w;
        cssH = h;
        scale = s;
        SoftwareRenderBackend b = new SoftwareRenderBackend(w, h, s).clearColor(spec.clearColor());
        if (spec.images() != null) b.images(spec.images());
        return b;
    }

    @Override
    public Kind kind() {
        return Kind.SOFTWARE;
    }

    @Override
    public RenderBackend backend() {
        return cpu;
    }

    @Override
    public void resize(int w, int h, float s) {
        if (w == cssW && h == cssH && s == scale) return;
        SoftwareRenderBackend old = cpu;
        cpu = create(w, h, s);
        old.close();
    }

    @Override
    public void present() {
        Pixmap pm = cpu.pixmap();
        blit.blit(pm.pixels(), pm.width(), pm.height());
    }

    @Override
    public void close() {
        cpu.close();
    }
}

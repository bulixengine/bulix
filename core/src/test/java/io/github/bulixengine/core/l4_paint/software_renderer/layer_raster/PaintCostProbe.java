package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.PaintTally;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.PaintTally.Unit;
import java.util.EnumMap;
import java.util.Map;

/** 文書を 1 枚描き、描くときの単位ごとの命令の数・画素の数を返す（何も無い文書の分を引く）。{@code PaintCostFormulaTest} の道具。 */
public final class PaintCostProbe {
    static final int W = 800, H = 600;
    private static final String EMPTY = doc("");

    private PaintCostProbe() {}

    /** 1 つの単位の命令の数と画素の数。 */
    public record Cost(long ops, long pixels) {}

    public static String doc(String body) {
        return "<!DOCTYPE html><html><head><style>body{margin:0;font:16px sans-serif}</style></head><body>" + body + "</body></html>";
    }

    public static Map<Unit, Cost> measure(String html) {
        Map<Unit, Cost> base = raw(EMPTY), got = raw(html);
        Map<Unit, Cost> out = new EnumMap<>(Unit.class);
        for (Unit u : Unit.values()) {
            long o = got.get(u).ops - base.get(u).ops, p = got.get(u).pixels - base.get(u).pixels;
            if (o != 0 || p != 0) out.put(u, new Cost(o, p));
        }
        return out;
    }

    private static Map<Unit, Cost> raw(String html) {
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.current().updateHost(x -> x.withPixelSizeFallback(ImageSizes.STANDARD));
        io.github.bulixengine.core.l5_host.document_loading.Document doc = DocumentLoader.parseDocument(html, "", W, H);
        io.github.bulixengine.core.l2_document.dom.InteractionState state = new io.github.bulixengine.core.l2_document.dom.InteractionState();
        if (doc.root instanceof io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument hd) hd.setInteractionState(state);
        SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f);
        PaintTally tally = new PaintTally().attach(b);
        b.render(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, W, H, Map.of(), new io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState(),
                io.github.bulixengine.core.l1_base.text.font.SystemFonts.system(), state).renderFrameAt(10_000L));
        Map<Unit, Cost> m = new EnumMap<>(Unit.class);
        for (Unit u : Unit.values()) m.put(u, new Cost(tally.ops(u), tally.pixels(u)));
        return m;
    }
}

package io.github.bulixengine.core.paint.software;

import io.github.bulixengine.common.document.DocumentLoader;
import io.github.bulixengine.core.paint.software.PaintTally.Unit;
import java.util.EnumMap;
import java.util.Map;

/** 文書を 1 枚描き、描くときの単位ごとの命令の数・画素の数を返す（何も無い文書の分を引く）。{@link PaintCostFormulaTest} の道具。 */
final class PaintCostProbe {
    static final int W = 800, H = 600;
    private static final String EMPTY = doc("");

    private PaintCostProbe() {}

    /** 1 つの単位の命令の数と画素の数。 */
    record Cost(long ops, long pixels) {}

    static String doc(String body) {
        return "<!DOCTYPE html><html><head><style>body{margin:0;font:16px sans-serif}</style></head><body>" + body + "</body></html>";
    }

    static Map<Unit, Cost> measure(String html) {
        Map<Unit, Cost> base = raw(EMPTY), got = raw(html);
        Map<Unit, Cost> out = new EnumMap<>(Unit.class);
        for (Unit u : Unit.values()) {
            long o = got.get(u).ops - base.get(u).ops, p = got.get(u).pixels - base.get(u).pixels;
            if (o != 0 || p != 0) out.put(u, new Cost(o, p));
        }
        return out;
    }

    private static Map<Unit, Cost> raw(String html) {
        io.github.bulixengine.core.EngineContext.current().updateHost(x -> x.withPixelSizeFallback(ImageSizes.STANDARD));
        io.github.bulixengine.common.document.Document doc = DocumentLoader.parseDocument(html, "", W, H);
        io.github.bulixengine.core.dom.InteractionState state = new io.github.bulixengine.core.dom.InteractionState();
        if (doc.root instanceof io.github.bulixengine.core.dom.node.HtmlDocument hd) hd.setInteractionState(state);
        SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f);
        PaintTally tally = new PaintTally().attach(b);
        b.render(io.github.bulixengine.common.view.FrameRender.document(doc, W, H, Map.of(), new io.github.bulixengine.common.view.ScrollState(),
                io.github.bulixengine.core.text.font.SystemFonts.system(), state).renderFrameAt(10_000L));
        Map<Unit, Cost> m = new EnumMap<>(Unit.class);
        for (Unit u : Unit.values()) m.put(u, new Cost(tally.ops(u), tally.pixels(u)));
        return m;
    }
}

package io.github.bulixengine.core.l3_layout.inline_layout;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.SceneRun;

import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-221A: シーンの文字の命令は、レイアウトが行に置いた文字の片（{@link LinePiece}）ごとに 1 つで、幅は片の幅そのもの。
 * シーンは語に分けて送り幅を測り直さない（以前は語ごとに測り直し、語ごとに命令を作っていた。測る書体と描く書体が違うと語の間が空いた）。
 */
class TextRunPerPieceTest {

    private static void pieces(LayoutFragment f, List<String> out) {
        if (f.lines != null) {
            for (LineFragment l : f.lines) {
                for (LinePiece p : l.pieces()) {
                    if (!p.string().isBlank()) out.add(p.string() + "|" + p.width());
                }
                for (PlacedFragment a : l.atoms()) pieces(a.frag(), out);
            }
        }
        if (f.flow != null) f.flow.forEach((child, x, y) -> pieces(child, out));
        if (f.oof != null) for (PlacedFragment o : f.oof) pieces(o.frag(), out);
    }

    private static void runs(TestBoxes.Box b, List<String> out) {
        for (SceneRun r : b.runs()) {
            if (r.isText() && !r.text().isBlank()) out.add(r.text() + "|" + r.w());
        }
        for (TestBoxes.Box c : b.paintChildren()) runs(c, out);
    }

    @Test
    void oneTextCommandPerLayoutPieceWithTheLayoutWidth() {
        SpikeView v = new SpikeView(SpikeView.variedList(40), 640, 480);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        LayoutFragment root = v.frame();
        DisplayScene scene = emitter.emit(root, v.boxRoot(), v.vw, v.vh, null);
        List<String> want = new ArrayList<>(), got = new ArrayList<>();
        pieces(root, want);
        runs(TestBoxes.root(scene), got);
        assertTrue(want.size() > 40, "片が少ない: " + want.size());
        assertTrue(want.stream().anyMatch(s -> s.substring(0, s.indexOf('|')).trim().contains(" ")), "複数の語を持つ片が無い");
        want.sort(null);
        got.sort(null);
        assertEquals(want, got);
    }
}

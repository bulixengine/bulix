package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.core.l3_layout.FormattingEngines;
import io.github.bulixengine.core.l4_paint.box_painting.LayerOps;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l3_layout.FragmentPipeline;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.List;

/**
 * 記憶の無い新経路で、ビューの今の文書・対話の状態・スクロールの状態から表示リストをゼロから作る（増分の結果と比べる独立の基準）。
 * 箱の木・断片・描画シーンのどれも前回を持たないので、レイアウトの記憶の古さもシーンの記憶の古さも同じ形で見つかる。
 */
public final class V3Fresh {
    private V3Fresh() { }

    public static List<TestItem> displayList(EngineView ui) {
        return TestItems.of(scene(ui), PropertyTrees.of(ui.scrollState().offsets(), ui.rootW(), ui.rootH()), ui.document().sheet.keyframes);
    }

    /** ビューの今の状態からゼロから組んだシーン（層の描画命令も作る。BX-399C: 命令の無い層は何も描かない）。 */
    public static DisplayScene scene(EngineView ui) {
        int w = ui.rootW(), h = ui.rootH();
        Document doc = ui.document();
        LayoutSession session = FormattingEngines.session(FontResolver.FALLBACK);
        FragmentPipeline p = new FragmentPipeline(new StyleSource(doc.sheet, ui.interactionState(), ui.env(), w, h, FontResolver.FALLBACK), session);
        p.compiler().remembered(ui.v3().remembered());
        LayoutFragment f = p.frame(doc.root, null, w, h);
        SceneEmitter emitter = new SceneEmitter(session);
        emitter.opsSource(new LayerOps(w, h, doc.sheet.keyframes));
        return emitter.emit(f, p.boxRoot(), w, h, null);
    }
}

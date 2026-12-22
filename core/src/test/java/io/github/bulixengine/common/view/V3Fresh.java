package io.github.bulixengine.common.view;

import io.github.bulixengine.common.document.Document;
import io.github.bulixengine.common.host.TestItems;
import io.github.bulixengine.core.box.StyleSource;
import io.github.bulixengine.core.layout.fragment.FragmentPipeline;
import io.github.bulixengine.core.layout.fragment.LayoutFragment;
import io.github.bulixengine.core.layout.fragment.LayoutSession;
import io.github.bulixengine.core.paint.scene.DisplayScene;
import io.github.bulixengine.core.paint.scene.PropertyTrees;
import io.github.bulixengine.core.paint.scene.SceneEmitter;
import io.github.bulixengine.core.text.model.FontResolver;

import java.util.List;

/**
 * 記憶の無い新経路で、ビューの今の文書・対話の状態・スクロールの状態から表示リストをゼロから作る（増分の結果と比べる独立の基準）。
 * 箱の木・断片・描画シーンのどれも前回を持たないので、レイアウトの記憶の古さもシーンの記憶の古さも同じ形で見つかる。
 */
public final class V3Fresh {
    private V3Fresh() { }

    public static List<TestItem> displayList(EngineView ui) {
        int w = ui.rootW(), h = ui.rootH();
        Document doc = ui.document();
        LayoutSession session = new LayoutSession(FontResolver.FALLBACK);
        FragmentPipeline p = new FragmentPipeline(new StyleSource(doc.sheet, ui.interactionState(), ui.env(), w, h, FontResolver.FALLBACK), session);
        LayoutFragment f = p.frame(doc.root, null, w, h);
        DisplayScene scene = new SceneEmitter(session).emit(f, p.boxRoot(), w, h, null);
        return TestItems.of(scene, PropertyTrees.of(ui.scrollState().offsets(), w, h), doc.sheet.keyframes);
    }
}

package io.github.bulixengine.core.l4_paint.box_painting;

import io.github.bulixengine.core.l3_layout.FormattingEngines;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l3_layout.FragmentPipeline;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneQuery;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 層ごとに記憶する描画命令（BX-190。{@link LayerOps}・{@link OpComposer}）。
 *
 * <ul>
 *   <li>命令は層の位置に依らない（位置だけ違う同じ箱から同じ命令ができる）。</li>
 *   <li>祖先の文字色のアニメーションは命令に入れず、組み立てで祖先から解く。</li>
 * </ul>
 * 作り直さなかった層が命令をそのまま持つことは {@code SceneEmitterIncrementalTest#hoverKeepsTheOpsOfUntouchedLayers}。
 */
class LayerOpsTest {
    private static final int W = 400, H = 300;

    private record Built(Document doc, DisplayScene scene) { }

    private static Built build(String html) {
        Document doc = DocumentLoader.parseDocument("<style>body{margin:0}</style>" + html, "", W, H);
        LayoutSession session = FormattingEngines.session(FontResolver.FALLBACK);
        FragmentPipeline p = new FragmentPipeline(new StyleSource(doc.sheet, new InteractionState(), Map.of(), W, H, FontResolver.FALLBACK), session);
        LayoutFragment f = p.frame(doc.root, null, W, H);
        SceneEmitter emitter = new SceneEmitter(session);
        emitter.opsSource(new LayerOps(W, H, doc.sheet.keyframes));
        return new Built(doc, emitter.emit(f, p.boxRoot(), W, H, null));
    }

    private static List<TestItem> items(Built b) {
        return io.github.bulixengine.test_support.page_samples.TestItems.of(b.scene, PropertyTrees.of(new ScrollState().offsets(), W, H), b.doc.sheet.keyframes);
    }

    private static SceneLayer layer(Built b, String id) {
        var loc = SceneQuery.locateById(b.scene, PropertyTrees.of(new ScrollState().offsets(), W, H), id);
        assertNotNull(loc, id);
        return loc.layer();
    }

    /** 命令の中身から、ID・鍵（箱ごとに違う）を除いた要約。 */
    private static List<String> shape(DrawOps ops) {
        List<String> out = new ArrayList<>();
        DrawOps.Cursor it = new DrawOps.Cursor().reset(ops);
        while (it.next()) {
            StringBuilder sb = new StringBuilder().append(it.type()).append(' ')
                    .append(it.x()).append(',').append(it.y()).append(',').append(it.w()).append(',').append(it.h())
                    .append(" c=").append(it.color()).append(" bg=").append(it.bgColor()).append(" r=").append(it.radius())
                    .append(" f=").append(it.flags());
            var item = new io.github.bulixengine.core.l4_paint.scene_building.draw_ops.OpItem(); // メタは語から写して読む（BX-209D）
            it.load(item);
            if (item.metaClip() != null) {
                for (var part : item.metaClip().chain()) sb.append(" clip").append(java.util.Arrays.toString(part.rect()));
            }
            if (item.shadowShape() != null) sb.append(" shadow=").append(item.shadowShape());
            out.add(sb.toString());
        }
        return out;
    }

    @Test
    void opsDoNotDependOnTheLayerPosition() {
        String box = "position:absolute;width:40px;height:20px;background:#f00;border:2px solid #00f;border-radius:4px;"
                + "box-shadow:2px 3px 4px #000;outline:1px dashed #0f0;overflow:hidden";
        Built b = build("<div id='a' style='" + box + ";left:10.25px;top:5.5px'><i style='background:#0a0'>x</i></div>"
                + "<div id='b' style='" + box + ";left:123.75px;top:77.3px'><i style='background:#0a0'>x</i></div>");
        DrawOps a = layer(b, "a").ops(), c = layer(b, "b").ops();
        assertTrue(a.count() > 3, "背景・枠線・影・輪郭の命令がある");
        assertEquals(shape(a), shape(c), "位置だけ違う同じ箱は同じ命令になる（命令は層の位置に依らない）");
    }

    @Test
    void textColorAnimationIsResolvedFromAncestorsWhenComposing() {
        String html = "<style>@keyframes flash{0%{color:#f00}100%{color:#00f}}</style>"
                + "<span id='s' style='animation:flash 1s infinite'>blink</span>";
        Built memoScene = build(html);
        boolean flagged = false;
        for (SceneLayer l : allLayers(memoScene.scene.root, new ArrayList<>())) {
            DrawOps.Cursor o = new DrawOps.Cursor().reset(l.ops());
            while (o.next()) {
                if ((o.flags() & DrawOps.INHERIT_TEXT_COLOR_ANIM) != 0) flagged = true;
            }
        }
        assertTrue(flagged, "文字の命令は祖先の文字色のアニメーションを持たず、印だけを持つ");
        List<TestItem> memo = items(memoScene);
        TestItem text = memo.stream().filter(i -> "blink".equals(i.text())).findFirst().orElseThrow();
        assertFalse(text.animDef().isEmpty(), "組み立てで祖先の文字色のアニメーションが入る");
    }

    /**
     * 層の命令は詰めた列で、命令ごとのオブジェクトを持たない（BX-203）: 文字の命令は層の断片を番号で指し、箱の文字のメタは 1 つを共有し、
     * 参照の表に描画 ID の文字列は無い。
     */
    @Test
    void textOpsPointAtTheLayerRunsAndShareOneMetaPerBox() {
        StringBuilder words = new StringBuilder();
        for (int i = 0; i < 120; i++) words.append("w").append(i % 7).append(' ');
        String html = "<p id='p' style='width:200px;margin:0'>" + words + "</p>";
        Built b = build(html);
        SceneLayer text = null;
        for (SceneLayer l : allLayers(b.scene.root, new ArrayList<>())) {
            if (l.ops().runCount() >= 10) text = l; // 文字の命令は行の片ごと（BX-221A）: 幅 200px に 120 語で 10 行以上
        }
        assertNotNull(text, "120 語の文字の層");
        DrawOps ops = text.ops();
        int textOps = 0;
        DrawOps.Cursor c = new DrawOps.Cursor().reset(ops);
        while (c.next()) {
            if (c.type() == io.github.bulixengine.core.l4_paint.paint_item.ElementType.TEXT) textOps++;
        }
        for (int i = 0; i < ops.refCount(); i++) {
            Object r = ops.ref(i);
            assertFalse(r instanceof io.github.bulixengine.core.l4_paint.paint_item.RenderMeta, "メタは語の表に持つ");
            assertFalse(r instanceof String s && s.contains("_txt_") && s.length() > "_txt_".length(), "描画 ID の文字列を持たない: " + r);
        }
        assertEquals(ops.runCount(), textOps, "行の片ごとに 1 つの文字の命令");
        assertEquals(2, ops.metaCount(), "メタは錨の 1 つと、文字の命令が共有する 1 つだけ（行の値は命令の語）");
        assertTrue(ops.refCount() < 20, "参照の表は持ち主・接尾辞・属性・メタ・7 種の語だけ: " + ops.refCount());
        int runWords = ops.runCount() * 7;
        // 文字の命令は 頭 2・断片の番号 1・鍵 1（部品の番号）・色 1・属性 1・メタ 1・接尾辞と番号 2 の 9 語（座標・中身・行の値は断片の語、
        // 持ち主は層の持ち主。BX-204）。残りは錨の命令とメタの表（メタ 2 つ。1 つ 7 語と参照の語）
        assertTrue(ops.words() - runWords <= textOps * 9 + 48, "断片を指す文字の命令は 9 語以下: " + (ops.words() - runWords) + " / " + textOps);
    }

    private static List<SceneLayer> allLayers(SceneLayer l, List<SceneLayer> out) {
        out.add(l);
        for (var c : l.children.chunks) for (SceneLayer k : c.layers) allLayers(k, out);
        return out;
    }
}

package io.github.bulixengine.core.paint;

import io.github.bulixengine.core.paint.model.ItemContent;
import io.github.bulixengine.common.StandaloneHost;
import io.github.bulixengine.common.TestItems;
import io.github.bulixengine.common.TestItem;
import io.github.bulixengine.core.paint.model.ElementType;
import io.github.bulixengine.core.paint.model.TextureRef;
import io.github.bulixengine.core.paint.model.HostContent;
import io.github.bulixengine.core.paint.resource.HostTextures;
import io.github.bulixengine.core.paint.resource.PaintResources;
import io.github.bulixengine.core.paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ホストが描く中身（{@link HostContent}。M3b-4.21）: 描画器の準備は描くフレームと同じ見えるチャンクをたどってホストに聞いて中身を集め（M3b-4.24b。
 * {@link HostContentCollector}）、ホストは表示項目の列を読まずにそれだけを用意する。集めた中身は描く項目のうちホストが欲しいものと 1 対 1 に引け
 * （{@link HostContent#matches}。描くフレームはビューポートにかかるチャンクだけをたどるので、画面の外のチャンクの中身も用意しない）、描かない節の中身は含まず、重ね描きの中身は含む。
 */
public class HostContentTest {
    private static final int W = 200, H = 100;

    /** {@code item:} の画像だけを自分で描くホスト。 */
    private static final HostTextures ITEMS = new HostTextures() {
        @Override public TextureRef texture(io.github.bulixengine.core.paint.model.PaintItem item, int deviceW, int deviceH) { return null; }
        @Override public boolean wants(ElementType type, String text, String fontFamily, ItemContent content) {
            return type == ElementType.IMAGE && text != null && text.startsWith("item:");
        }
    };

    private static SoftwareRenderBackend backend() {
        return new SoftwareRenderBackend(W, H, 1f, new PaintResources().hostTextures(ITEMS));
    }

    private static StandaloneHost view(String body) {
        StandaloneHost v = new StandaloneHost("<html><body style='margin:0'>" + body + "</body></html>", W, H, FontResolver.FALLBACK);
        v.frame(1000L, new SoftwareRenderBackend(W, H, 1f), true);
        return v;
    }

    @Test
    public void contentsAreTheWantedDrawnItemsOneToOne() {
        try (StandaloneHost v = view("<img id=a src='item:minecraft:stone' style='width:16px;height:16px'>"
                + "<img id=b src='data:,x' style='width:16px;height:16px'><span>text</span>")) {
            PreparedFrame p = backend().prepare(v.ui().renderFrame(null, null, 1000L));
            List<HostContent> contents = p.hostContents();
            assertEquals(1, contents.size(), "ホストが欲しいと答えた中身だけ: " + contents);
            HostContent c = contents.getFirst();
            assertEquals("item:minecraft:stone", c.text());
            assertEquals(ElementType.IMAGE, c.type());
            List<TestItem> drawn = TestItems.drawn(p.frame());
            long matching = drawn.stream().filter(c::matches).count();
            assertEquals(1, matching, "描く項目の 1 つと引ける");
            assertTrue(drawn.stream().filter(c::matches).allMatch(it -> it.width() == 16 && it.height() == 16));
        }
    }

    @Test
    public void contentsFollowTheCulledDrawList() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 400; i++) rows.append("<div style='height:20px'><img src='item:minecraft:stone' style='width:16px;height:16px'></div>");
        try (StandaloneHost v = view(rows.toString())) {
            PreparedFrame p = backend().prepare(v.ui().renderFrame(null, null, 1000L));
            List<TestItem> wanted = TestItems.drawn(p.frame()).stream()
                    .filter(it -> it.type() == ElementType.IMAGE && "item:minecraft:stone".equals(it.text())).toList();
            assertTrue(wanted.size() < 400, "前提: 描くフレームは見えるチャンクだけを組む（" + wanted.size() + "）");
            assertEquals(wanted.size(), p.hostContents().size(), "描く分だけ用意する");
            for (int i = 0; i < wanted.size(); i++) assertTrue(p.hostContents().get(i).matches(wanted.get(i)), "描く順に 1 対 1: " + i);
        }
    }

    @Test
    public void excludedNodesAreLeftOutButOverlaysAreIn() {
        try (StandaloneHost v = view("<img src='item:minecraft:stone' data-hide style='width:16px;height:16px'>"
                + "<img src='item:minecraft:dirt' style='width:16px;height:16px'>")) {
            ExcludedNodes hide = ExcludedNodes.of(((io.github.bulixengine.core.dom.node.HtmlNode) v.document().querySelector("[data-hide]")).nodeId());
            RenderFrame f = v.ui().renderFrame(null, hide, 1000L);
            List<HostContent> kept = backend().prepare(f).hostContents();
            assertEquals(1, kept.size(), "描かない節の中身は用意しない: " + kept);
            assertEquals("item:minecraft:dirt", kept.getFirst().text());
            f = v.ui().renderFrame(null, null, 1000L);

            var overlay = new io.github.bulixengine.core.paint.OverlayOps()
                    .item(ElementType.IMAGE, "ov", 0, 0, 8, 8, "item:minecraft:apple", 0, 0, null).build();
            List<HostContent> withOverlay = backend().prepare(f.withOverlays(overlay)).hostContents();
            assertEquals(3, withOverlay.size(), "重ね描きの中身は含む（シーンの 2 つの後ろ）");
            assertTrue(withOverlay.getLast().matches(TestItems.of(overlay).getFirst()));
        }
    }

    /**
     * M3b-4.30c: 文字の中身は、ホストが文字を置くのに読む書体の高さとベースラインを欄で持つ（以前はメタのオブジェクトを値に戻して持たせていた）。
     * 値は描く項目の同じ欄と同じで、ベースラインは行の上からの位置（0 ならホストは縦の中央に置く）。
     */
    @Test
    public void textContentsCarryFontHeightAndBaselineOfTheDrawnItem() {
        HostTextures texts = new HostTextures() {
            @Override public TextureRef texture(io.github.bulixengine.core.paint.model.PaintItem item, int deviceW, int deviceH) { return null; }
            @Override public boolean wants(ElementType type, String text, String fontFamily, ItemContent content) {
                return type == ElementType.TEXT;
            }
        };
        try (StandaloneHost v = view("<p style='margin:0;font-size:18px;line-height:30px'>Hello</p>")) {
            PreparedFrame p = new SoftwareRenderBackend(W, H, 1f, new PaintResources().hostTextures(texts))
                    .prepare(v.ui().renderFrame(null, null, 1000L));
            List<HostContent> contents = p.hostContents();
            assertEquals(1, contents.size(), "文字の中身が 1 つ: " + contents);
            HostContent c = contents.getFirst();
            TestItem drawn = TestItems.drawn(p.frame()).stream().filter(c::matches).findFirst().orElseThrow();
            assertTrue(drawn.hasMeta(), "前提: 文字の項目はメタを持つ");
            assertEquals(drawn.fontHeight(), c.fontHeight(), "書体の高さは描く項目の欄");
            assertEquals(drawn.baseline(), c.baseline(), "ベースラインは描く項目の欄");
            assertEquals(18f, c.fontHeight(), 0.01f, "font-size の高さ");
            assertTrue(c.baseline() > 0f && c.baseline() < 30f, "ベースラインは行の中: " + c.baseline());
        }
    }

    /**
     * M3f-6: 前に集めた中身の 1 層メモ（鍵はフレームの property tree の実体と聞く相手）は、どのフレームでも新しい描画器がゼロから集めた中身と
     * 一致する（スクロールコンテナの中のスクロール・文書の変更・利用者の平行移動の付け外し）。何も変わらないフレームは前の一覧をそのまま返す。
     */
    @Test
    public void memoizedContentsMatchAFreshCollectorOnEveryFrame() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 60; i++) rows.append("<div style='height:20px'><img src='item:minecraft:stone' style='width:16px;height:16px'></div>");
        try (StandaloneHost v = view("<div id=box style='height:80px;overflow-y:auto'>" + rows + "</div>"
                + "<img id=top src='item:minecraft:dirt' style='width:16px;height:16px'>");
             SoftwareRenderBackend carried = backend()) {
            long[] t = {1000L};
            Runnable check = () -> {
                v.frame(t[0] += 16, new SoftwareRenderBackend(W, H, 1f), true);
                RenderFrame f = v.ui().renderFrame(null, null, t[0]);
                List<HostContent> memo = carried.prepare(f).hostContents();
                try (SoftwareRenderBackend fresh = backend()) {
                    assertEquals(fresh.prepare(f).hostContents(), memo, "前の一覧を使い回した中身がゼロから集めた中身と同じ");
                }
            };
            check.run();
            RenderFrame still = v.ui().renderFrame(null, null, t[0]);
            List<HostContent> first = carried.prepare(still).hostContents();
            org.junit.jupiter.api.Assertions.assertSame(first, carried.prepare(v.ui().renderFrame(null, null, t[0])).hostContents(),
                    "何も変わらなければ同じ一覧");
            v.mouseMove(20, 40);
            for (int i = 0; i < 3; i++) {
                v.scroll(0, -2);
                check.run();
            }
            v.ui().setPaintOffset("top", 30f, 0f);
            check.run();
            v.ui().clearPaintOffset("top");
            check.run();
            v.root().getNodeById("top").setAttribute("src", "item:minecraft:gold_block");
            v.ui().requestRender();
            check.run();
        }
    }

    @Test
    public void hostThatWantsNothingCollectsNothing() {
        try (StandaloneHost v = view("<img src='item:minecraft:stone' style='width:16px;height:16px'>")) {
            PreparedFrame p = new SoftwareRenderBackend(W, H, 1f).prepare(v.ui().renderFrame(null, null, 1000L));
            assertEquals(List.of(), p.hostContents());
        }
    }
}

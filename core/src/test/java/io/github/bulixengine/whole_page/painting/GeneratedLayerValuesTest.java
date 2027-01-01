package io.github.bulixengine.whole_page.painting;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-330 ②: 生成した箱（疑似要素・マーカー・その中の文字・表の匿名の箱）の層は DOM の節を持たず（{@code SceneLayer#node} が null）、
 * 鍵（{@code SceneLayer#key()}）と要素の名前（{@code SceneLayer#tag}）を値として持つ。当たり判定は持ち主の要素を返し（DOM のイベントの
 * 対象と同じ）、項目の ID は持ち主の鍵と種類から決まる（以前はシーンが持ち主の下に仮の節を作って繋ぎ、作るたびに文書の番号を振った）。
 */
class GeneratedLayerValuesTest {
    private static final String HTML = "<style>body{margin:0}#a::before{content:'';display:inline-block;width:30px;height:30px;"
            + "background:#ff0000}#a{width:60px;height:30px}</style><div id=a></div><p id=p>x</p>";

    @Test
    void aHitOnAPseudoElementTargetsItsOwnerAndKeepsTheGeneratedId() {
        try (StandaloneHost v = new StandaloneHost(HTML, 100, 100, FontResolver.FALLBACK);
             SoftwareRenderBackend sw = new SoftwareRenderBackend(100, 100, 1f)) {
            v.frame(1000, sw, true);
            SceneHit hit = v.ui().hitTest(10, 10);
            assertNotNull(hit);
            assertSame(byId(v, "a"), hit.node(), "疑似要素に当たれば持ち主の要素");
            assertEquals("a_before", hit.baseId());
            assertNull(hit.layer().node(), "生成した箱の層は DOM の節を持たない");
            assertSame(io.github.bulixengine.core.l2_document.dom.element_definitions.StandardElements.GENERIC, hit.layer().def(), "生成した箱の層は汎用の定義");
            assertSame(byId(v, "a"), v.ui().target(hit), "対話状態の持ち主は当たりから引ける");
        }
    }

    @Test
    void theGeneratedItemsKeepTheirKeysAcrossRebuilds() {
        try (StandaloneHost v = new StandaloneHost(HTML, 100, 100, FontResolver.FALLBACK);
             SoftwareRenderBackend sw = new SoftwareRenderBackend(100, 100, 1f)) {
            v.frame(1000, sw, true);
            List<Long> before = keys(v);
            byId(v, "a").setAttribute("style", "height:31px"); // 持ち主の層を組み直す
            v.frame(1016, sw, true);
            assertEquals(before, keys(v), "組み直しても生成した箱の項目の鍵は同じ（節の番号を振り直さない）");
            assertEquals(false, before.isEmpty());
        }
    }

    private static List<Long> keys(StandaloneHost v) {
        return TestItems.of(v).stream().filter(i -> i.id().startsWith("a_before")).map(TestItem::key).toList();
    }

    private static HtmlNode byId(StandaloneHost v, String id) {
        return (HtmlNode) ((HtmlDocument) v.root().nodeDocument()).getElementById(id);
    }
}

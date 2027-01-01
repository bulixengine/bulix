package io.github.bulixengine.core.l2_document.box_tree.box_types;

import io.github.bulixengine.core.l2_document.dom.html_elements.CanvasElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.document_context.NodeServices;
import io.github.bulixengine.core.l1_base.raster.CanvasPixels;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.api.canvas.CanvasRenderingContext2D;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * {@code <canvas>} の確定した画素の写し（BX-366B）: 描いていなければ写さない（同じ参照・同じ器）、描けば新しい写し、描画の側の器は同じ大きさなら
 * 同じ {@link Pixmap} の版を進める（GPU は同じテクスチャへ上げ直す）。写した後に描いても、写した値は変わらない（フレームの途中の画素を見せない）。
 */
class CanvasSnapshotTest {

    private static CanvasElement canvas(String attrs) {
        HtmlNode doc = NodeServices.get().parseDocument("<canvas id='c' " + attrs + "></canvas>");
        return (CanvasElement) NodeServices.get().querySelector(doc, "#c");
    }

    @Test
    void unchangedCanvasesAreNotCopiedAgain() {
        CanvasElement el = canvas("width='4' height='2'");
        assertNull(el.backing(), "getContext を呼ぶまで画素を持たない");
        CanvasRenderingContext2D c = el.getContext("2d");
        CanvasContext2D k = (CanvasContext2D) el.backing();
        assertNull(k.snapshot(), "描いていなければ写さない（透明）");

        c.setFillStyle("red");
        c.fillRect(0, 0, 2, 2);
        CanvasPixels first = k.snapshot();
        assertEquals(4, first.width());
        assertSame(first, k.snapshot(), "描いていなければ同じ参照");
        c.setLineWidth(3); // 様式だけ: 画素は変わらない
        assertSame(first, k.snapshot());

        Pixmap shown = first.pixmap();
        assertEquals(0xFFFF0000, shown.get(0, 0));
        int version = shown.version();
        assertSame(shown, first.pixmap(), "同じ写しは書き移さない");
        assertEquals(version, shown.version());

        c.setFillStyle("blue");
        c.fillRect(2, 0, 2, 2);
        CanvasPixels second = k.snapshot();
        assertNotSame(first, second);
        c.fillRect(0, 0, 4, 2); // 写した後に描いても写しは変わらない
        Pixmap again = second.pixmap();
        assertSame(shown, again, "同じ大きさなら同じ器");
        assertEquals(version + 1, again.version(), "版を進める");
        assertEquals(0xFFFF0000, again.get(0, 0), "写した時点の画素");
        assertEquals(0xFF0000FF, again.get(3, 0));
    }
}

package io.github.bulixengine.web.documents_and_elements;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.HTMLElement;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 変形を含む {@code getBoundingClientRect()}（CSSOM View §6.1: 変形した後の境界の箱）と、変形を含まない {@code offset*}・レイアウトの幅の違い、
 * {@code dataset}（HTML §3.2.6.6: {@code data-*} 属性を写す生きた表）の動作（BX-361A）。
 */
class ElementGeometryAndDatasetTest {

    private static final String PAGE = "<html><body style='margin:0'>"
            + "<div id='box' style='margin-left:10px;width:100px;height:40px'></div>"
            + "<div id='next' style='width:50px;height:10px'></div></body></html>";

    @Test
    void boundingClientRectIncludesTransformsButLayoutDoesNot() {
        try (View s = BulixEngine.html(PAGE).size(300, 200).build()) {
            Document doc = s.window().getDocument();
            HTMLElement box = assertInstanceOf(HTMLElement.class, doc.getElementById("box"));
            s.frame(0, true);
            assertEquals(new DOMRect(10, 0, 100, 40), box.getBoundingClientRect());

            box.getStyle().setProperty("transform", "translate(30px, 5px) scale(2)");
            DOMRect r = box.getBoundingClientRect();
            assertEquals(30 + 10 - 50, r.getX(), 0.01, "中心で 2 倍にした後に 30px 動かす: 左は 10 − 50 + 30");
            assertEquals(5 - 20, r.getY(), 0.01);
            assertEquals(200, r.getWidth(), 0.01, "境界の矩形は変形した後の大きさ");
            assertEquals(80, r.getHeight(), 0.01);
            assertEquals(100, box.getOffsetWidth(), "offsetWidth は変形を含めない（レイアウトの幅）");
            assertEquals(10, box.getOffsetLeft());
            assertEquals(40, doc.getElementById("next").getBoundingClientRect().getY(), 0.01, "変形は後ろの兄弟を動かさない");
            s.frame(16, true);
            assertEquals(r, box.getBoundingClientRect(), "次のフレームの後も同じ");
        }
    }

    @Test
    void datasetMirrorsDataAttributes() {
        try (View s = BulixEngine.html("<html><body><div id='d' data-user-id='7' data-x=''></div></body></html>").size(100, 100).build()) {
            Element d = s.window().getDocument().getElementById("d");
            Map<String, String> data = d.getDataset();
            assertEquals("7", data.get("userId"), "data-user-id は userId（ダッシュの後の小文字を大文字に）");
            assertEquals("", data.get("x"));
            assertNull(data.get("missing"));
            data.put("fooBar", "1");
            assertEquals("1", d.getAttribute("data-foo-bar"), "書くと属性になる");
            d.setAttribute("data-late", "z");
            assertEquals("z", data.get("late"), "属性の変更は表に写る（生きた表）");
            data.remove("userId");
            assertFalse(d.hasAttribute("data-user-id"));
            assertTrue(data.containsKey("fooBar"));
        }
    }
}

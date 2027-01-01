package io.github.bulixengine.web.documents_and_elements;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.FormData;
import io.github.bulixengine.web.MediaQueryList;
import io.github.bulixengine.web.Window;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Web の値の型（DOMRect・DOMException・FormData・MediaQueryList）の契約（ENGINE_REARCHITECTURE_PLAN BX-135）。 */
class DomValueContractTest {

    /** Geometry §2.1: 辺は幅・高さが負なら入れ替わる（{@code left = min(x, x + width)}）。値の型（同じ値なら等しい）。 */
    @Test
    void domRectEdgesFollowTheSignOfTheSize() {
        DOMRect r = new DOMRect(10, 20, 30, 40);
        assertEquals(10, r.getLeft());
        assertEquals(20, r.getTop());
        assertEquals(40, r.getRight());
        assertEquals(60, r.getBottom());
        DOMRect flipped = new DOMRect(40, 60, -30, -40);
        assertEquals(10, flipped.getLeft(), "幅が負なら x + width が左");
        assertEquals(20, flipped.getTop());
        assertEquals(40, flipped.getRight());
        assertEquals(60, flipped.getBottom());
        assertEquals(new DOMRect(), new DOMRect(0, 0, 0, 0), "引数なしは全て 0");
        assertEquals(new DOMRect(1.5, 2, 3, 4), new DOMRect(1.5, 2, 3, 4));
        assertFalse(new DOMRect(1, 2, 3, 4).equals(new DOMRect(1, 2, 3, 5)));
    }

    @Test
    void domExceptionDerivesTheLegacyCodeFromTheName() {
        DOMException e = new DOMException("bad", "NotFoundError");
        assertEquals("NotFoundError", e.getName());
        assertEquals(DOMException.NOT_FOUND_ERR, e.getCode());
        assertEquals("bad", e.getMessage());
        assertEquals(8, DOMException.NOT_FOUND_ERR, "WHATWG DOM の表の値");
        assertEquals(12, new DOMException("", "SyntaxError").getCode());
        assertEquals(20, new DOMException("", "AbortError").getCode());
        assertEquals(0, new DOMException("", "QuotaExceededLikeButUnknown").getCode(), "表に無い名前は 0");
        assertEquals(0, new DOMException("", null).getCode());
        DOMException plain = new DOMException("x");
        assertEquals("Error", plain.getName());
        assertEquals(0, plain.getCode());
        assertEquals(DOMException.INVALID_STATE_ERR, new DOMException("m", "Custom", DOMException.INVALID_STATE_ERR).getCode(), "明示した code が優先");
        assertTrue(e instanceof RuntimeException, "検査例外ではない");
    }

    @Test
    void formDataKeepsInsertionOrderAndSetReplacesInPlace() {
        FormData f = new FormData();
        assertTrue(f.entries().isEmpty());
        f.append("a", "1");
        f.append("b", "2");
        f.append("a", "3");
        assertEquals("1", f.get("a"), "get は最初の値");
        assertEquals(List.of("1", "3"), f.getAll("a"));
        assertTrue(f.has("b"));
        assertNull(f.get("zz"));
        assertEquals(List.of(), f.getAll("zz"));

        f.set("a", "9"); // 最初の a の位置で置き換え、残りの a は消える
        assertEquals(List.of("a", "b"), f.keys());
        assertEquals(List.of("9", "2"), f.values());
        f.set("c", "new"); // 無ければ末尾に足す
        assertEquals(List.of("a", "b", "c"), f.keys());

        f.delete("b");
        assertFalse(f.has("b"));
        assertEquals(2, f.entries().size());

        List<String> iterated = new ArrayList<>();
        for (FormData.Entry e : f) iterated.add(e.name() + "=" + e.value());
        assertEquals(List.of("a=9", "c=new"), iterated);
        assertThrows(UnsupportedOperationException.class, () -> f.entries().clear(), "取り出した一覧から中身を変えられない");
        assertThrows(UnsupportedOperationException.class, () -> f.getAll("a").add("x"));

        f.append(null, null);
        assertEquals("", f.get(""), "null の名前・値は空文字");
        f.append("file", "data", "a.txt");
        assertEquals("a.txt", f.entries().get(f.entries().size() - 1).filename());
    }

    /** {@code matchMedia} の結果は今の状態を読む（CSSOM View §4.2。{@code matches} は読むたびに評価する。変化の通知は無い）。 */
    @Test
    void mediaQueryListReadsTheCurrentViewport() {
        try (var s = io.github.bulixengine.host.BulixEngine.html("<p>x</p>").size(300, 200).build()) {
            Window w = s.window();
            MediaQueryList wide = w.matchMedia("(min-width: 250px)");
            assertEquals("(min-width: 250px)", wide.getMedia());
            assertTrue(wide.isMatches());
            assertFalse(w.matchMedia("(min-width: 400px)").isMatches());
            assertFalse(w.matchMedia("print").isMatches());
        }
    }
}

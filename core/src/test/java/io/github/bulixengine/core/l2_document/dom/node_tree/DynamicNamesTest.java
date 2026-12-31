package io.github.bulixengine.core.l2_document.dom.node_tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.css.selector_matching.Selector.SelectorToken;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorEngine;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.core.l1_base.primitives.offheap_memory.AtomTable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * BX-238（§1.9 決定 AC）: 連番の id・class を付け替え続ける長く動くアプリが、プロセス共有で解放の無い辞書 {@link AtomTable}
 * （上限 約 419 万）に当たらない。
 *
 * <p>以前は {@link SelectorIndex} が id・class・タグの語を全て辞書に振って Bloom と class の照合に使ったので、付け替えのたびに
 * 辞書が 1 つずつ増え、上限で {@link AtomTable.ExhaustedException} になってプロセスの全てのビューが落ちた。今は名前のハッシュで
 * Bloom と class の照合を行い（ハッシュが一致したら文字列で確かめる）、DOM は辞書を使わない。</p>
 */
class DynamicNamesTest {

    @Test
    void renamingIdsAndClassesTenMillionTimesDoesNotGrowTheSharedTable() {
        HtmlDocument doc = new HtmlDocument();
        HtmlElement body = (HtmlElement) doc.createElement("body");
        doc.appendChild(body);
        HtmlElement connected = (HtmlElement) doc.createElement("div");
        body.appendChild(connected);
        int before = AtomTable.shared().size();
        // 先に少ない回数で確かめる（辞書を増やす変異で 1,000 万回を回すと、共有の辞書が尽きて同じ JVM の他のテストまで落ちる）
        for (int i = 0; i < 10_000; i++) {
            connected.setAttribute("class", "row c-" + i);
            connected.setAttribute("id", "item-" + i);
        }
        assertEquals(before, AtomTable.shared().size(), "文書の中の付け替えで辞書が増えた");

        HtmlElement detached = HtmlElement.create("li");
        for (int i = 0; i < 10_000_000; i++) {
            if ((i & 1) == 0) detached.setAttribute("class", "c-" + i);
            else detached.setAttribute("id", "n-" + i);
        }
        assertEquals(before, AtomTable.shared().size(), "1,000 万回の付け替えで辞書が増えた");
        assertTrue(detached.hasClass("c-9999998"));
        assertFalse(detached.hasClass("c-9999996"), "前の class は外れている");
    }

    /** {@code "Aa"} と {@code "BB"} は {@code String#hashCode} が同じ。ハッシュだけで照合すると取り違える。 */
    @Test
    void hashCollisionsNeverMatchTheWrongClassOrId() {
        assertEquals("Aa".hashCode(), "BB".hashCode());
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument(
                "<html><body><div id=Aa class='Aa x'><p class=AaAa>p</p></div><div id=other class=BBBB>q</div></body></html>");
        HtmlNode aa = doc.getElementById("Aa");
        assertTrue(aa.hasClass("Aa"));
        assertFalse(aa.hasClass("BB"), "ハッシュが同じ別の名前");
        assertTrue(SelectorEngine.querySelectorAll(doc, SelectorEngine.parse(".BB"), null).isEmpty());
        assertTrue(SelectorEngine.querySelectorAll(doc, SelectorEngine.parse("#BB"), null).isEmpty());
        assertEquals(List.of(aa), SelectorEngine.querySelectorAll(doc, SelectorEngine.parse("div.Aa"), null));
        assertEquals(1, SelectorEngine.querySelectorAll(doc, SelectorEngine.parse(".BBBB"), null).size());
        assertEquals("other", ((HtmlNode) SelectorEngine.querySelectorAll(doc, SelectorEngine.parse(".AaBB, .BBBB"), null).get(0)).getId());
        assertEquals(1, SelectorEngine.querySelectorAll(doc, SelectorEngine.parse("div:has(.AaAa)"), null).size());
        assertTrue(SelectorEngine.querySelectorAll(doc, SelectorEngine.parse("div:has(.BBBB)"), null).isEmpty(), "子孫に無い名前（ハッシュは衝突する）");
    }

    /** セレクタを先に作り、名前が後から DOM に現れても一致する（辞書の登録の順に依らない）。 */
    @Test
    void selectorBuiltBeforeTheNameExistsStillMatchesLater() {
        String name = "zz-m56-late-" + System.nanoTime();
        SelectorToken token = io.github.bulixengine.core.l2_document.css.selector_matching.SelectorParser.parse("li." + name).subject();
        long need = token.requiredBloom();
        assertNotEquals(0L, need);
        assertEquals(need, token.requiredBloom(), "要る Bloom は名前の登録に依らず決まる");
        HtmlNode list = HtmlParser.parseFragment("<li>a</li><li>b</li>", "ul");
        HtmlNode li = list.children.get(1);
        assertTrue(SelectorEngine.querySelectorAll(list, SelectorEngine.parse("li." + name), null).isEmpty());
        li.setAttribute("class", name);
        assertTrue(AtomTable.mayContain(SelectorIndex.selfBloom(li), need));
        assertEquals(List.of(li), SelectorEngine.querySelectorAll(list, SelectorEngine.parse("li." + name), null));
        assertSame(li, SelectorEngine.querySelectorAll(list, SelectorEngine.parse("#nope, ." + name), null).get(0));
    }

    /** DOM の索引はプロセス共有の辞書を使わない（再登場の番人）。 */
    @Test
    void domDoesNotUseTheSharedAtomTable() throws IOException {
        Path dom = Path.of("core/src/main/java/io/github/bulixengine/core/l2_document/dom");
        try (Stream<Path> files = Files.walk(dom)) {
            List<String> users = files.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> {
                        try {
                            return Files.readString(p).contains("AtomTable.shared()");
                        } catch (IOException e) {
                            throw new java.io.UncheckedIOException(e);
                        }
                    })
                    .map(p -> dom.relativize(p).toString()).toList();
            assertEquals(List.of(), users, "DOM が共有の辞書へ名前を振っている");
        }
    }
}

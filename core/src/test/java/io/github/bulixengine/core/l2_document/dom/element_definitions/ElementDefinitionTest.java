package io.github.bulixengine.core.l2_document.dom.element_definitions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementPart;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedContent;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.element_definitions.StandardElements;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRegistry;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeBuild;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 要素の定義の登録表（BX-323C・決定 DM。旧 {@code ElementTraits}・{@code ReplacedElements}・{@code BoxRole} の名前の判定を 1 つの不変の表へ
 * 集めた）の振る舞いと、「要素の名前の列挙を表の外へ書かない」ラチェット。
 */
class ElementDefinitionTest {

    private static HtmlNode el(String tag, String... attrs) {
        HtmlElement e = HtmlElement.create(tag);
        for (int i = 0; i < attrs.length; i += 2) NodeBuild.putAttribute(e, attrs[i], attrs[i + 1]);
        return e;
    }

    private static ElementDefinition def(String tag, String type) {
        return ElementRegistry.of(tag, type);
    }

    @Test
    void lookupIsCaseInsensitiveAndUnknownNamesAreGeneric() {
        assertSame(def("input", null), def("INPUT", null));
        assertSame(StandardElements.GENERIC, def("div", null));
        assertSame(StandardElements.GENERIC, def("x-unknown", null));
        assertSame(StandardElements.GENERIC, def(null, null));
        assertSame(StandardElements.TEXT, new io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText("a").definition());
    }

    @Test
    void formControlAndValueControlSets() {
        for (String t : List.of("input", "button", "select", "textarea", "INPUT", "Button")) assertTrue(def(t, null).formControl(), t);
        for (String t : List.of("div", "a", "label", "option", "img")) assertFalse(def(t, null).formControl(), t);
        assertTrue(def("select", null).valueControl());
        assertTrue(def("textarea", null).valueControl());
        assertTrue(def("input", "checkbox").valueControl());
        assertFalse(def("button", null).valueControl(), "button は value 同期の対象外");
        assertEquals(ReplacedContent.GAUGE, def("progress", null).replaced());
        assertEquals(ElementPart.GAUGE, def("meter", null).part());
        assertEquals(ElementRole.METER, def("meter", null).role(), "meter は progress と別の定義（BX-323C）");
    }

    @Test
    void replacedKindsAndAtomicity() {
        assertEquals(ReplacedContent.IMAGE, def("img", null).replaced());
        assertEquals(ReplacedContent.CANVAS, def("canvas", null).replaced());
        assertEquals(ReplacedContent.SVG, def("svg", null).replaced());
        for (String t : List.of("img", "canvas", "svg")) assertTrue(def(t, null).replaced().image(), t);
        for (String t : List.of("video", "iframe")) assertEquals(ReplacedContent.EMBED, def(t, null).replaced(), t);
        assertEquals(ReplacedContent.NONE, def("audio", null).replaced(), "audio は置換要素でない（操作盤だけ描く）");
        assertEquals(ReplacedContent.NONE, def("button", null).replaced(), "button は中身を持つ");
        assertTrue(def("button", null).atomic(), "button はインライン水準なら原子");
        for (String t : List.of("img", "input", "select", "progress")) assertTrue(def(t, null).atomic(), t);
        for (String t : List.of("span", "div", "textarea", "a")) assertFalse(def(t, null).atomic(), t);
        // viewport-3d は標準の要素でなく公式の 3D 拡張の定義（BX-363C）
        assertNull(StandardElements.get("viewport-3d", null), "viewport-3d は標準の表に無い");
        var d = io.github.bulixengine.core.l2_document.dom.element_definitions.Scene3DElement.DEFINITION;
        assertTrue(d.atomic());
        assertEquals(ReplacedContent.HOST_SCENE, d.replaced());
        assertEquals("viewport-3d", io.github.bulixengine.core.l2_document.dom.element_definitions.Scene3DElement.NAME);
        var size = d.host().sceneSize(java.util.Map.of());
        assertEquals(300, size.width());
        assertEquals(150, size.height());
        assertFalse(size.fillsWidth());
    }

    @Test
    void inputVariantsDependOnTheTypeAttribute() {
        assertSame(def("input", null), def("input", "text"), "type 省略は text");
        assertSame(def("input", " PASSWORD "), def("input", "password"));
        assertTrue(def("input", "password").textEntry(), "伏せる欄も、文字を打つ欄（BX-410）");
        assertTrue(def("input", "password").secret());
        assertFalse(def("input", "text").secret());
        assertTrue(def("input", "search").textEntry());
        assertTrue(def("textarea", null).textEntry());
        assertFalse(def("input", "checkbox").textEntry());
        assertFalse(def("select", null).textEntry());
        assertTrue(def("input", "Checkbox").checkable());
        assertTrue(def("input", "radio").checkable());
        assertEquals(ControlKind.RADIO, def("input", "RADIO").control());
        assertFalse(def("input", "text").checkable());
        assertEquals(ReplacedContent.RANGE, def("input", " RANGE ").replaced());
        assertEquals(ReplacedContent.COLOR, def("input", "color").replaced());
        assertEquals(ElementDefinition.Focus.NONE, def("input", "hidden").focus());
        assertFalse(def("input", "checkbox").capturesPress(), "チェック類は押下を捕まえない");
        assertTrue(def("input", "text").capturesPress());
        assertEquals(ControlKind.OTHER, def("input", "file").control());
    }

    @Test
    void behaviorFields() {
        for (String t : List.of("button", "select", "summary")) assertTrue(def(t, null).clickActivated(), t);
        assertFalse(def("a", null).clickActivated());
        assertTrue(def("label", null).forwardsClick());
        assertTrue(def("a", null).hitTarget());
        assertFalse(def("progress", null).hitTarget(), "progress は当たりの的でない");
        assertFalse(def("div", null).hitTarget());

        assertTrue(el("input").definition().naturallyFocusable(false));
        assertFalse(el("input", "type", "HIDDEN").definition().naturallyFocusable(false));
        assertTrue(el("summary").definition().naturallyFocusable(false));
        assertTrue(def("a", null).naturallyFocusable(true));
        assertFalse(def("a", null).naturallyFocusable(false));
        assertFalse(def("div", null).naturallyFocusable(true));
    }

    @Test
    void pseudoElementsAreNotGeneratedForReplacedAndVoidElements() {
        for (String t : List.of("img", "canvas", "svg", "video", "iframe", "select", "textarea", "br", "wbr")) {
            assertFalse(def(t, null).pseudoElements(), t);
        }
        assertFalse(def("input", "text").pseudoElements());
        for (String t : List.of("div", "span", "button", "progress", "meter", "viewport-3d")) assertTrue(def(t, null).pseudoElements(), t);
    }

    @Test
    void nodeIsReadsTheDefinitionRole() {
        assertTrue(el("details").is(ElementRole.DETAILS));
        assertTrue(el("SUMMARY").is(ElementRole.SUMMARY));
        assertFalse(el("div").is(ElementRole.DETAILS));
    }

    /** 4 部品（input・button・select・textarea）の列挙を表の外で書き直さない。直し漏れの元になる。 */
    @Test
    void noDuplicatedFormControlEnumerationOutsideTheTable() throws IOException {
        Path root = Path.of("core/src/main/java");
        List<String> offenders = new ArrayList<>();
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".java"))::iterator) {
                if (p.getFileName().toString().equals("StandardElements.java")) continue;
                List<String> lines = Files.readAllLines(p);
                for (int i = 0; i < lines.size(); i++) {
                    String l = lines.get(i);
                    if (l.contains("case ")) continue; // switch の case は SelectorMatcher の「無効にできる」別の集合
                    if (l.contains("\"input\"") && l.contains("\"textarea\"") && (l.contains("\"button\"") || l.contains("\"select\""))) offenders.add(p + ":" + (i + 1));
                }
            }
        }
        assertEquals(List.of(), offenders, "フォーム部品の列挙は要素の定義（StandardElements）に書く");
    }

    /** レイアウト・描画は要素の名前を文字列で比べない（要素の定義の欄を読む。BX-323C）。 */
    @Test
    void layoutAndPaintDoNotCompareElementNames() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (String dir : List.of("l3_layout", "l4_paint", "l2_document/box_tree")) {
            Path root = Path.of("core/src/main/java/io/github/bulixengine/core/" + dir);
            try (Stream<Path> s = Files.walk(root)) {
                for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".java"))::iterator) {
                    List<String> lines = Files.readAllLines(p);
                    for (int i = 0; i < lines.size(); i++) {
                        String l = lines.get(i);
                        for (String t : List.of("input", "select", "progress", "meter", "canvas", "svg", "img", "textarea", "button", "video",
                                "iframe", "fieldset", "legend", "details", "summary", "br", "wbr", "html", "body", "label", "a", "option")) {
                            if (l.contains("\"" + t + "\".equals") || l.contains(".equals(\"" + t + "\")")) offenders.add(p + ":" + (i + 1));
                        }
                    }
                }
            }
        }
        assertEquals(List.of(), offenders, "要素の分類は要素の定義の欄を読む");
    }

    /**
     * 部品のタグ名を文字列で比べるファイルの数の上限（BX-130 のラチェット）。残りは構文解析（HTML のツリー構築は仕様がタグ名で書かれている）だけ。
     * 構文解析はパッケージ {@code core/l2_document/dom/html_parser} を 1 つと数える。
     */
    private static final int MAX_FILES_COMPARING_TAG_NAMES = 1;

    @Test
    void filesComparingControlTagNamesOnlyShrink() throws IOException {
        Path root = Path.of("core/src/main/java");
        List<String> tags = List.of("img", "input", "textarea", "select", "button", "canvas", "video", "audio", "svg", "iframe",
                "progress", "meter", "details", "summary", "fieldset", "option", "label");
        java.util.TreeSet<String> files = new java.util.TreeSet<>();
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".java"))::iterator) {
                String fn = p.getFileName().toString();
                if (fn.equals("StandardElements.java")) continue;
                if (p.getParent().endsWith(Path.of("dom", "html_parser"))) fn = "dom/html_parser";
                for (String l : Files.readAllLines(p)) {
                    if (!l.contains(".equals") || !(l.contains("tag") || l.contains("Tag"))) continue;
                    for (String t : tags) {
                        if (l.contains("\"" + t + "\"")) { files.add(fn); break; }
                    }
                }
            }
        }
        assertTrue(files.size() <= MAX_FILES_COMPARING_TAG_NAMES,
                "部品のタグ名を文字列で比べるファイルが増えた: " + files.size() + " > " + MAX_FILES_COMPARING_TAG_NAMES + " " + files
                        + " （StandardElements に定義を足して、その欄を引く）");
    }
}

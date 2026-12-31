package io.github.bulixengine.core.l2_document.dom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.SelectorIndex;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 束縛の字句の読み解き（{@link TextTemplate}・{@link BindingCondition}・{@link BindingPlan}）: 値の決め方と、読む値の名前。 */
class BindingSyntaxTest {
    private static final Map<String, String> VALUES = Map.of("name", "Steve", "score", "100", "word", "gui.done", "ready", "true",
            "off", "false", "zero", "0", "empty", "", "status", "active", "a.b", "dotted");

    private static Scope scope() {
        return new Scope() {
            @Override public String get(String key) { return VALUES.get(key); }

            @Override public void decide(String key, String value) { throw new AssertionError(key); }
        };
    }

    private static String fill(String template) { return TextTemplate.of(template, k -> { }).in(scope()); }

    private static List<String> reads(String template) {
        List<String> keys = new ArrayList<>();
        TextTemplate.of(template, keys::add);
        return keys;
    }

    private static Boolean holds(String condition) { return BindingCondition.of(condition).in(scope()); }

    @Test
    void namesBecomeTheirValuesAndUnknownNamesStay() {
        assertEquals("Hello Steve (100)", fill("Hello {{name}} ({{ score }})"));
        assertEquals("dotted", fill("{{a.b}}"));
        assertEquals("", fill("{{empty}}"));
        assertEquals("{{unknown}} Steve", fill("{{unknown}} {{name}}"));
        assertEquals("{{@fps}} {{}} {{ }} Steve", fill("{{@fps}} {{}} {{ }} {{name}}"), "ホストが解く字句と、名前の無い括弧はそのまま");
        assertEquals(List.of("name", "score", "a.b"), reads("{{name}} {{ score }} {{a.b}} {{@fps}}"));
    }

    @Test
    void translationsUseTheHooksOfTheCurrentContext() {
        EngineContext ctx = new EngineContext();
        ctx.updateHost(h -> h.document(d -> d.withI18nResolver(k -> "TR:" + k).withI18nFormatter((k, args) -> k + Arrays.toString(args))));
        EngineContext.runWith(ctx, () -> {
            assertEquals("TR:gui.yes", fill("{{i18n:gui.yes}}"));
            assertEquals("TR:gui.done", fill("{{word|i18n}}"), "値がキー");
            assertEquals("TR:literal.key", fill("{{'literal.key'|i18n}}"), "値の無い名前は、それ自身がキー");
            assertEquals("m.hello[Steve, 100, a, b, none]", fill("{{i18n:m.hello, name, score, 'a, b', none}}"), "引数は値か、引用符の中身か、書かれたまま");
        });
        EngineContext.runWith(new EngineContext(), () -> assertEquals("{{i18n:gui.yes}} {{word|i18n}} {{i18n:m.hello, name}} Steve",
                fill("{{i18n:gui.yes}} {{word|i18n}} {{i18n:m.hello, name}} {{name}}"), "翻訳の無いビューでは書かれたまま"));
        assertEquals(List.of("name", "word"), reads("{{i18n:m.hello, name, 'x'}} {{word|i18n}} {{i18n:gui.yes}}"), "翻訳のキーは値の名前ではない");
    }

    @Test
    void conditionsAreTruthAndComparison() {
        for (String c : List.of("ready", "!off", "!zero", "!empty", "score == 100", "score == 100.0", "score >= 100", "score > 99", "score < 200", "score != 1",
                "status == 'active'", "status != inactive", "status > \"abc\"")) assertEquals(true, holds(c), c);
        for (String c : List.of("off", "zero", "empty", "!ready", "score != 100", "score <= 5", "score > 100", "status == 'idle'")) assertEquals(false, holds(c), c);
        for (String c : List.of("missing", "!missing", "missing == 1")) assertNull(holds(c), "値の無い名前では決まらない: " + c);
        assertNull(BindingCondition.of(" "));
    }

    /** 節の束縛が読む名前: 雛形・束縛の属性の値の側だけで、写す先の名前・行の名前・比べる字句は読まない。 */
    @Test
    void aPlanReadsOnlyTheNamesOfValues() {
        assertReads("<p title='{{a}}'>x", "a");
        assertReads("<p data-bind='text:b, value:c, style.color:d'>", "b", "c", "d");
        assertReads("<p data-bind=e>", "e");
        assertReads("<input data-model=f>", "f");
        assertReads("<ul data-list=g>", "g");
        assertReads("<ul data-for='row in h'>", "h");
        assertReads("<p data-if=i data-show='j > 0' data-class='on:k == 2, off:!l'>", "i", "j", "k", "l");
        assertReads("<p data-i18n=gui.title data-i18n-title=gui.tip>");
        assertReads("<p title='{{@fps}}' data-x='{{'>");
    }

    private static void assertReads(String html, String... names) {
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument("<body>" + html);
        HtmlNode n = doc.querySelector("body").children().get(0);
        BindingPlan plan = n.binding() != null ? BindingPlan.of(n, n.binding()) : null;
        long expected = 0;
        for (String name : names) expected |= SelectorIndex.nameBits(name);
        assertEquals(expected, plan != null ? plan.keys : 0, html);
    }
}

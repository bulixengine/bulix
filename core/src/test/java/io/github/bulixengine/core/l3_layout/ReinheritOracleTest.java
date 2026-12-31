package io.github.bulixengine.core.l3_layout;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * BX-243: 親の継承する値だけが変わった要素は、継承しない群を前回のまま使い、継承する群だけを作り直す（{@code Style#reinherit}）。
 * 判定は独立の面（同じ DOM を前回の木も記憶も無しで作った箱の木。{@code FrameOracle} と同じ考え方）との比較で、要素ごとの算出スタイルが
 * 値で等しく、断片木も同じであること。
 *
 * <p>BX-266: 宣言は決め打ちの一覧でなく、{@link PropertyRegistry} の全プロパティ（ショートハンドを含む）と論理プロパティ × 値の見本
 * （全域キーワード・キーワードの全部・初期値・型ごとの相対の単位・{@code currentcolor}・{@code var()}）から作り、決まった種で混ぜて
 * 全部を文書へ配る。1 つの要素は宣言を 1 つだけ持つ（見本の約半分は全部を解く印の付く全域キーワードなので、並べるとほかの宣言の印を
 * 隠す）。祖先は毎文書で、書体・色・子孫が宣言したのと同じプロパティ・ほかの値の基準になる継承値（{@code direction} ほか）を 1 手ずつ
 * 変え、残りの手で継承する全プロパティ × 値の見本を順に回す。新しいプロパティは登録しただけで対象に入る（{@code StyleGroupCoverageTest}
 * と同じ考え方）。{@code InheritanceRecipe#depsOf} の特例は、どれを外してもこのクラスのどれかが落ちる。</p>
 */
class ReinheritOracleTest {

    /** 登録の外の形（カスタムプロパティ・ショートハンドの具体的な値・擬似要素）。 */
    private static final String[] EXTRA = {
            "padding: 2px 3px", "border: 1px solid", "border-left: 2px solid red", "box-shadow: 0 0 2px currentcolor",
            "outline: 1px solid currentcolor", "font-size: larger", "font-size: smaller", "font-size: 80%", "font-size: 13px",
            "font-size: xx-large", "font-weight: bolder", "font-weight: lighter", "font-weight: 700", "line-height: 150%",
            "line-height: 1.4", "line-height: 2em", "--h: 20px", "--w: 2em", "--n: 3", "--c: green", "transition: color 1s",
            "animation: none", "background: #eee", "margin: 1em auto", "font: italic 1.2em serif", "text-decoration: underline currentcolor",
            "all: inherit", "all: unset", "all: initial", "all: revert", "width: var(--none, inherit)", "border-top-color: var(--none, inherit)"};

    private static final List<String> LENGTHS = List.of("2em", "1rem", "3ch", "2ex", "1lh", "5px", "2vw", "calc(1em + 2px)",
            "max(1em, 4px)", "var(--w, 3px)");
    private static final List<String> COLORS = List.of("currentcolor", "#345", "color-mix(in srgb, currentcolor 40%, red)",
            "var(--c, blue)");
    private static final List<String> WIDE = List.of("inherit", "initial", "unset", "revert", "revert-layer");

    /** 全プロパティ × 値の見本の宣言（登録の順。決まった順に配るので、どの宣言も必ず 1 回は文書に載る）。 */
    static List<String> declarations() {
        List<String> out = new ArrayList<>();
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            for (String v : samples(p)) out.add(p.name() + ": " + v);
        }
        for (String logical : logicalProperties()) {
            for (String v : logical.startsWith("border") && logical.endsWith("color") ? COLORS
                    : logical.startsWith("border") && logical.endsWith("style") ? List.of("solid", "inherit") : lengthsAnd("10%")) {
                out.add(logical + ": " + v);
            }
            out.add(logical + ": inherit");
        }
        out.addAll(List.of(EXTRA));
        return out;
    }

    /** 継承する全プロパティ × 値の見本（祖先へ書く）。 */
    static List<String> ancestorDeclarations() {
        List<String> out = new ArrayList<>();
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (!p.inherited()) continue;
            for (String v : samples(p)) out.add(p.name() + ": " + v);
        }
        out.addAll(List.of("--h: 30px", "--w: 1.5em", "--c: purple", "--n: 1"));
        return out;
    }

    private static Set<String> samples(PropertyRegistry.Property p) {
        Set<String> v = new LinkedHashSet<>(WIDE);
        if (p.keywords() != null) {
            for (Object e : p.keywords().getEnumConstants()) v.add(((CssKeywords.Keyword) e).cssName());
        }
        if (p.initial() != null && !p.initial().isBlank()) v.add(p.initial());
        if (p.isShorthand()) {
            v.add("var(--w)");
            return v;
        }
        switch (p.type()) {
            case LENGTH -> v.addAll(LENGTHS);
            case LENGTH_PERCENTAGE -> v.addAll(lengthsAnd("10%"));
            case NUMBER -> v.addAll(List.of("1.5", "0", "var(--n, 2)"));
            case INTEGER -> v.addAll(List.of("2", "var(--n, 2)"));
            case COLOR -> v.addAll(COLORS);
            case TIME -> v.addAll(List.of("1s", "var(--t, 2s)"));
            default -> v.add("var(--x, " + (p.initial() == null || p.initial().isBlank() ? "0" : p.initial()) + ")");
        }
        return v;
    }

    /** 宣言 {@code decl} と同じプロパティの、全域キーワードでも var() でもない別の値（祖先へ書く）。 */
    private static String sameProperty(String decl, Random rnd) {
        String name = decl.substring(0, decl.indexOf(':')).trim(), value = decl.substring(decl.indexOf(':') + 1).trim();
        PropertyRegistry.Property p = PropertyRegistry.get(name);
        List<String> pool = new ArrayList<>();
        if (p != null) {
            for (String v : samples(p)) if (!WIDE.contains(v) && !v.contains("var(") && !v.equals(value)) pool.add(v);
        }
        if (pool.isEmpty()) pool.addAll(name.startsWith("--") ? List.of("7px", "1.5em", "purple") : List.of("7px", "1.5em"));
        return name + ": " + pool.get(rnd.nextInt(pool.size()));
    }

    private static List<String> lengthsAnd(String extra) {
        List<String> out = new ArrayList<>(LENGTHS);
        out.add(extra);
        return out;
    }

    /** 論理プロパティ（{@code LogicalProperties} が物理へ写す名前の全部）。 */
    private static List<String> logicalProperties() {
        List<String> out = new ArrayList<>();
        for (String axis : List.of("inline", "block")) {
            for (String prefix : List.of("margin", "padding", "inset")) {
                out.add(prefix + "-" + axis);
                out.add(prefix + "-" + axis + "-start");
                out.add(prefix + "-" + axis + "-end");
            }
            for (String suffix : List.of("width", "style", "color")) {
                out.add("border-" + axis + "-" + suffix);
                out.add("border-" + axis + "-start-" + suffix);
                out.add("border-" + axis + "-end-" + suffix);
            }
            for (String size : List.of("", "min-", "max-")) out.add(size + axis + "-size");
        }
        return out;
    }

    /** 宣言を順に配る位置（文書をまたいで進む）。 */
    private static final class Cursor {
        final List<String> items;
        int next;

        /** 決まった種で混ぜる（登録の順のままだと、1 つの規則に同じプロパティの値が並んで最後の 1 つしか効かない）。 */
        Cursor(List<String> items, long seed) {
            this.items = new ArrayList<>(items);
            java.util.Collections.shuffle(this.items, new Random(seed));
        }

        /** 今の文書に配った宣言（同じプロパティを祖先で変える手に使う）。 */
        final List<String> taken = new ArrayList<>();

        String take() {
            String d = items.get(next++ % items.size());
            taken.add(d);
            return d;
        }

        boolean wrapped() {
            return next >= items.size();
        }
    }

    /** 規則の数（1 つの規則に宣言を 1 つだけ置き、要素も宣言を 1 つだけ持つ。ほかの宣言の印に隠されず、1 つの印を単独で確かめる）。 */
    private static final int RULES = 18;

    private static String document(Random rnd, Cursor decls, String[] rules) {
        StringBuilder sb = new StringBuilder("<html><head><style>");
        for (int k = 0; k < RULES; k++) {
            rules[k] = decls.take();
            sb.append(".c").append(k).append(" {").append(rules[k]).append("} ");
        }
        sb.append(".c2::before { content: 'x'; border: 1px solid; }</style></head><body><div id=\"a0\"><div id=\"a1\">");
        for (int i = 0; i < 24; i++) {
            sb.append("<div id=\"e").append(i).append('"');
            if (i < RULES) sb.append(" class=\"c").append(i).append('"');
            else sb.append(" style=\"").append(decls.take().replace('"', '\'')).append('"');
            sb.append(">t").append(i);
            if (rnd.nextBoolean()) sb.append("<span class=\"c").append(rnd.nextInt(RULES)).append("\">s</span>");
            sb.append("</div>");
        }
        return sb.append("</div></div></body></html>").toString();
    }

    private static BoxNode scratchBoxes(SpikeView v) {
        FragmentPipeline p = new FragmentPipeline(new StyleSource(v.doc.sheet, v.state, null, v.vw, v.vh, FontResolver.FALLBACK), FormattingEngines.session(FontResolver.FALLBACK));
        p.frame(v.doc.root, null, v.vw, v.vh);
        return p.boxRoot();
    }

    private static void compare(BoxNode inc, BoxNode fresh, String path, List<String> bad) {
        if (inc == null || fresh == null) {
            if (inc != fresh) bad.add(path + ": 片方だけに箱がある");
            return;
        }
        if (inc.node != fresh.node) {
            bad.add(path + ": 節が違う");
            return;
        }
        if (!inc.style.equals(fresh.style)) {
            bad.add(path + " " + describe(inc.node) + ": 算出スタイルが違う " + diff(inc, fresh));
        }
        for (BoxNode.Pseudo which : List.of(BoxNode.Pseudo.BEFORE, BoxNode.Pseudo.AFTER)) {
            compare(inc.pseudoChild(which), fresh.pseudoChild(which), path + "::" + which, bad);
        }
        int n = Math.min(inc.children.size(), fresh.children.size());
        if (inc.children.size() != fresh.children.size()) bad.add(path + ": 子の数が違う");
        for (int i = 0; i < n; i++) compare(inc.children.get(i), fresh.children.get(i), path + "/" + i, bad);
    }

    private static String describe(HtmlNode n) {
        if (n == null) return "(擬似)";
        return "<" + n.tag + " class=" + n.getAttribute("class") + " style=" + n.getAttribute("style") + ">";
    }

    private static String diff(BoxNode a, BoxNode b) {
        List<String> out = new ArrayList<>();
        a.style.toCssMap().forEach((k, v) -> {
            if (!v.equals(b.style.cssProperty(k))) out.add(k + "=" + v + " / " + b.style.cssProperty(k));
        });
        return out.toString();
    }

    /**
     * 終わって値を保つアニメーション（{@code forwards}）の {@code em} の値は、駆動側がもう解き直さない節でも、祖先の書体の大きさに従う
     * （補間・アニメーションの宣言は印を持たない。重ねた値を算出し直した表の値の印が守る。BX-266）。
     */
    @Test
    void aFinishedForwardsAnimationFollowsTheAncestorsFontSize() {
        SpikeView v = new SpikeView("<html><head><style>@keyframes g { to { width: 2em; margin-left: 3em } }</style></head><body>"
                + "<div id=\"p\" style=\"font-size: 10px\"><div id=\"c\" style=\"animation: g 100ms linear forwards\">t</div></div></body></html>",
                400, 300);
        v.state.setAnimationTime(0);
        v.frame();
        v.state.setAnimationTime(5000); // 終わった後
        v.frame();
        assertEquals("20px", boxOf(v.boxRoot(), v.byId("c")).style.cssProperty("width"));
        ((HtmlElement) v.byId("p")).setAttribute("style", "font-size: 20px");
        v.frame();
        assertEquals("40px", boxOf(v.boxRoot(), v.byId("c")).style.cssProperty("width"));
        assertEquals("60px", boxOf(v.boxRoot(), v.byId("c")).style.cssProperty("margin-left"));
        List<String> bad = new ArrayList<>();
        compare(v.boxRoot(), scratchBoxes(v), "", bad);
        assertEquals(List.of(), bad);
    }

    /**
     * 登録したカスタムプロパティ（{@code @property}。長さは算出で px になる）を {@code em} で宣言した要素は、祖先の書体の大きさに依る。
     * {@code var()} で読む子が、作り直した値を見る。
     */
    @Test
    void aRegisteredCustomPropertyFollowsTheAncestorsFontSize() {
        SpikeView v = new SpikeView("<html><head><style>@property --rw { syntax: '<length>'; inherits: true; initial-value: 0px }"
                + " .u { display: inline-block; width: var(--rw) }</style></head><body><div id=\"a\" style=\"font-size: 10px\">"
                + "<div id=\"w\" style=\"--rw: 2em\"><span id=\"u\" class=\"u\">u</span></div></div></body></html>", 400, 300);
        v.frame();
        ((HtmlElement) v.byId("a")).setAttribute("style", "font-size: 20px");
        v.frame();
        List<String> bad = new ArrayList<>();
        compare(v.boxRoot(), scratchBoxes(v), "", bad);
        assertEquals(List.of(), bad);
        assertEquals("40px", boxOf(v.boxRoot(), v.byId("u")).style.cssProperty("width"));
    }

    /**
     * 祖先の {@code direction} が変わると、論理プロパティの写し先が移った {@code margin-left}・{@code padding-left} は初期値へ遷移する。
     * 要素を次に解き直しても（ここでは最初から作る面が同じ駆動側で解く）、宣言の無いプロパティの遷移を捨てない（BX-308。以前は捨てて
     * 終点へ飛び、増分と最初から作る面が違った）。
     */
    @Test
    void aTransitionTowardAnUndeclaredValueSurvivesTheNextRestyle() {
        SpikeView v = new SpikeView("<html><body><div id=\"p\"><div id=\"c\" style=\"transition-property: all; transition-duration: 1s;"
                + " margin-inline-start: max(1em, 4px); padding-inline-start: 5px\">t</div></div></body></html>", 400, 300);
        v.state.setAnimationTime(1000L);
        v.frame();
        ((HtmlElement) v.byId("p")).setAttribute("style", "font-size: 20px");
        v.frame();
        ((HtmlElement) v.byId("p")).setAttribute("style", "direction: rtl");
        v.frame();
        String moving = boxOf(v.boxRoot(), v.byId("c")).style.cssProperty("margin-left");
        assertNotNull(moving, "遷移の始まりの値");
        List<String> bad = new ArrayList<>();
        compare(v.boxRoot(), scratchBoxes(v), "", bad);
        assertEquals(List.of(), bad);
        assertEquals(moving, boxOf(v.boxRoot(), v.byId("c")).style.cssProperty("margin-left"), "解き直しても遷移を捨てない");
    }

    private static BoxNode boxOf(BoxNode b, HtmlNode n) {
        if (b == null) return null;
        if (b.node == n) return b;
        for (int i = 0; i < b.children.size(); i++) {
            BoxNode f = boxOf(b.children.get(i), n);
            if (f != null) return f;
        }
        return null;
    }

    @Test
    void reinheritedStylesEqualStylesBuiltFromScratch() {
        Random rnd = new Random(20261202);
        Cursor decls = new Cursor(declarations(), 1), ancestors = new Cursor(ancestorDeclarations(), 2);
        String[] fontAndColor = {"font-size: 20px", "font-size: 12px", "color: red", "color: blue"};
        // 他の値の基準になる継承する値（論理プロパティ・match-parent・bolder・% の行の高さ・var() の基準）を毎文書で 1 手変える
        String[] context = {"direction: rtl", "font-weight: 300", "font-weight: 900", "text-align: right", "line-height: 2",
                "--h: 30px", "--w: 1.5em", "visibility: hidden", "font-family: serif", "writing-mode: vertical-rl"};
        int reinherited = 0, rounds = 0;
        List<String> misses = new ArrayList<>();
        String[] rules = new String[RULES];
        for (int doc = 0; !decls.wrapped() || !ancestors.wrapped(); doc++) {
            decls.taken.clear();
            SpikeView v = new SpikeView(document(rnd, decls, rules), 800, 600);
            List<String> docDecls = new ArrayList<>(decls.taken);
            v.state.setAnimationTime(1000L); // 補間の時刻を止める（増分のフレームと最初から作る面が同じ時刻を見る。実時間を読まない）
            v.frame();
            int steps = 2 + 1 + context.length + 2;
            for (int step = 0; step < steps; step++) {
                HtmlElement target = (HtmlElement) v.byId(rnd.nextBoolean() ? "a0" : "a1");
                StringBuilder style = new StringBuilder();
                if (step < 2) style.append(fontAndColor[2 * step + (doc & 1)]).append("; "); // 書体・色の変更は毎文書
                else if (step == 2) { // 子孫が宣言した全部のプロパティを祖先でも変える（inherit などの全域キーワードは親の継承しない値も読む）
                    for (String d : docDecls) {
                        if (!d.startsWith("--") && !d.startsWith("writing-mode")) style.append(sameProperty(d, rnd)).append("; ");
                    }
                } else if (step < 3 + context.length) style.append(context[step - 3]).append("; "); // 基準の値を 1 つずつ
                else for (int j = 0; j < 2; j++) style.append(ancestors.take()).append("; ");
                target.setAttribute("style", style.toString());
                if (rnd.nextInt(5) == 0) { // 子孫の宣言を書き換えた節も混ぜる（その節は全部を解く）
                    HtmlNode e = v.byId("e" + rnd.nextInt(24));
                    ((HtmlElement) e).setAttribute("class", "c" + rnd.nextInt(RULES));
                }
                LayoutFragment incremental = v.frame();
                reinherited += v.compiler.stats().reinherited();
                rounds++;
                List<String> bad = new ArrayList<>();
                compare(v.boxRoot(), scratchBoxes(v), "", bad);
                if (bad.isEmpty() && !SpikeView.dump(v.scratch()).equals(SpikeView.dump(incremental))) bad.add("断片木が違う");
                if (!bad.isEmpty()) { // 1 文書で 1 件（崩れた木の上で手を重ねない）。規則を添えて、全部の取りこぼしを一度に見る
                    misses.add("文書 " + doc + " 手 " + step + " 祖先 {" + style + "} 規則 " + java.util.Arrays.toString(rules) + ": " + bad);
                    break;
                }
            }
        }
        System.out.println("[reinherit] 宣言 " + decls.items.size() + "・祖先の宣言 " + ancestors.items.size() + "・" + rounds + " 手・継承し直し "
                + reinherited);
        assertEquals(List.of(), misses, misses.size() + " 件の取りこぼし");
        assertTrue(reinherited > rounds, // 基準の値を変える手は全部を解く要素が多いので、1 手あたり 1 件を下限にする
                "継承し直しの経路を通っていない: " + reinherited + " / " + rounds + " 手");
    }

    private static final String[] WRITING_MODES = {"writing-mode: vertical-rl", "writing-mode: vertical-lr", "writing-mode: sideways-rl",
            "writing-mode: horizontal-tb", "direction: rtl", "direction: ltr", "text-orientation: upright", "text-orientation: sideways"};

    /**
     * BX-324（決定 DC）: 1 つの要素が宣言を<b>重ねて</b>持つ形。規則（詳細度の違う 2 つの選択子・{@code !important}・{@code @layer}）と
     * {@code style} 属性が同じプロパティを取り合い、論理プロパティと物理プロパティが同じ辺を取り合う。祖先は書字方向（{@code writing-mode}・
     * {@code direction}・{@code text-orientation}。論理の辺の写し先が変わる）と書体・色を同じ手で変える。上の 1 宣言の形は印を単独で
     * 確かめるが、カスケードの勝ち負けと論理の写しが継承し直しで崩れる形は見ない。書字方向を変える手は子孫を全部解き直すので、
     * 書字方向を保ったまま書体・色だけを変える手（継承し直しの経路）を交互に挟む。
     */
    @Test
    void stackedDeclarationsCascadeAndWritingModesReinheritLikeScratch() {
        Random rnd = new Random(20261208);
        List<String> pool = new ArrayList<>();
        for (String d : declarations()) if (!d.startsWith("writing-mode") && !d.startsWith("--")) pool.add(d);
        java.util.Collections.shuffle(pool, new Random(3));
        int next = 0, rounds = 0, reinherited = 0;
        List<String> misses = new ArrayList<>();
        for (int doc = 0; doc < 40; doc++) {
            StringBuilder css = new StringBuilder("@layer low, high; ");
            StringBuilder body = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                String[] d = new String[5];
                for (int k = 0; k < d.length; k++) d[k] = pool.get(next++ % pool.size()).replace('"', '\'');
                String side = List.of("inline-start", "inline-end", "block-start", "block-end").get(rnd.nextInt(4));
                String phys = List.of("left", "right", "top", "bottom").get(rnd.nextInt(4));
                css.append(".k").append(i).append(" { ").append(d[0]).append("; margin-").append(side).append(": 1em; padding-").append(phys)
                        .append(": 3px } ");
                css.append("div.k").append(i).append(" { ").append(d[1]).append("; margin-").append(phys).append(": 2px } ");
                css.append("@layer high { .k").append(i).append(" { ").append(d[2]).append(" } } ");
                css.append("@layer low { .k").append(i).append(" { ").append(d[3]).append(" !important } } ");
                body.append("<div id=\"e").append(i).append("\" class=\"k").append(i).append("\" style=\"").append(d[4])
                        .append("; border-").append(side).append(": 1px solid currentcolor\">t").append(i)
                        .append("<span style=\"padding-").append(side).append(": 1em; ").append(d[rnd.nextInt(4)]).append("\">s</span></div>");
            }
            SpikeView v = new SpikeView("<html><head><style>" + css + "</style></head><body><div id=\"a0\"><div id=\"a1\">" + body
                    + "</div></div></body></html>", 800, 600);
            v.state.setAnimationTime(1000L);
            v.frame();
            String[] modes = {"", ""};
            for (int step = 0; step < 6; step++) {
                int t = rnd.nextInt(2);
                HtmlElement target = (HtmlElement) v.byId("a" + t);
                if (step % 2 == 0) {
                    modes[t] = WRITING_MODES[rnd.nextInt(WRITING_MODES.length)] + "; " + WRITING_MODES[rnd.nextInt(WRITING_MODES.length)] + "; ";
                }
                String style = modes[t] + "font-size: " + (10 + rnd.nextInt(12)) + "px; color: " + (rnd.nextBoolean() ? "red" : "blue");
                target.setAttribute("style", style);
                LayoutFragment incremental = v.frame();
                reinherited += v.compiler.stats().reinherited();
                rounds++;
                List<String> bad = new ArrayList<>();
                compare(v.boxRoot(), scratchBoxes(v), "", bad);
                if (bad.isEmpty() && !SpikeView.dump(v.scratch()).equals(SpikeView.dump(incremental))) bad.add("断片木が違う");
                if (!bad.isEmpty()) {
                    misses.add("文書 " + doc + " 手 " + step + " 祖先 {" + style + "}: " + bad);
                    break;
                }
            }
        }
        System.out.println("[reinherit-stacked] " + rounds + " 手・継承し直し " + reinherited);
        assertEquals(List.of(), misses, misses.size() + " 件の取りこぼし");
        assertTrue(reinherited * 8 > rounds, // 全域キーワードの宣言を重ねた要素は全部を解くので、書体・色だけの手の一部が通れば足りる
                "継承し直しの経路を通っていない: " + reinherited + " / " + rounds + " 手");
    }
}

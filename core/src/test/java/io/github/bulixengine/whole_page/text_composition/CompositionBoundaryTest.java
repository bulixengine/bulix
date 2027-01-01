package io.github.bulixengine.whole_page.text_composition;

import static io.github.bulixengine.whole_page.text_composition.CompositionOwnershipTest.set;
import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.FIELD;
import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.HOST;
import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.TARGETS;

import io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.Page;
import io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.Wrong;
import io.github.bulixengine.api.input.EditState;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.dom.CharacterData;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.selection.Selection;
import io.github.bulixengine.api.dom.Text;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * 変換の始まりと、消してよい物の境界（BX-394。不具合 25〜28）: 始まった時に受けていない変換はどこにも入らない・IME の文字列は平文の座標で数える・自分の文字の隣の
 * 描かれない節には触れない・組み直した後の別の物を、選んでいた物と取り違えない。入力は公開の {@link HostInput} だけを使う。
 */
class CompositionBoundaryTest {
    private static final String BUTTON = "<button id=x>Go</button>";

    // ---- 不具合 25: 受ける対象の無い始まり ----

    /** 対象の無い時に始まった変換は、後でフォーカスした欄や次の文書の欄へ、終わりの知らせまで入らない。ホストへも、使ったとは答えない。 */
    @Test
    void aStartWithoutATargetNeverReachesALaterOne() {
        Map<String, Consumer<Page>> nowhere = new LinkedHashMap<>();
        nowhere.put("ボタン", p -> p.byId("x").focus());
        nowhere.put("フォーカス無し", p -> p.a.blur());
        Map<String, BiConsumer<Page, List<Boolean>>> begins = new LinkedHashMap<>();
        begins.put("始まりと更新", (p, used) -> {
            used.add(send(p, HostInput.compositionStart()));
            used.add(send(p, HostInput.compositionUpdate("ka", 2)));
        });
        begins.put("始まりだけ", (p, used) -> used.add(send(p, HostInput.compositionStart())));
        begins.put("更新だけ", (p, used) -> used.add(send(p, HostInput.compositionUpdate("ka", 2))));
        Wrong wrong = new Wrong();
        for (String to : TARGETS) {
            nowhere.forEach((where, leave) -> begins.forEach((how, begin) -> {
                for (boolean load : new boolean[] {false, true}) {
                    for (List<String> rest : List.of(List.of("KA"), List.of(""), List.of("kan", "KA"), List.of("", "KA"), List.of("kan"))) {
                        String name = to + " / " + where + " / " + how + " / " + (load ? "別の文書" : "同じ文書") + " / " + rest;
                        try (Page p = new Page(BUTTON + TARGETS[0], to)) {
                            List<Boolean> used = new ArrayList<>();
                            leave.accept(p);
                            p.log.clear();
                            begin.accept(p, used);
                            if (load) p.view.load("<!DOCTYPE html><body>" + to.formatted("b", "DRAFT"));
                            p.frame();
                            p.b = p.byId("b");
                            if (load) p.watch();
                            p.select(p.b, 0, 5);
                            p.frame();
                            for (String s : rest) used.add(send(p, s.equals("kan") || s.isEmpty() && rest.size() > 1 ? HostInput.compositionUpdate(s, s.length()) : HostInput.compositionEnd(s)));
                            p.frame();
                            wrong.same(name, "DRAFT", Page.text(p.b));
                            wrong.same(name + " のイベント", List.of(), p.log);
                            wrong.same(name + " の答え", false, used.contains(true));
                            if (!Page.text(p.b).equals("DRAFT")) continue;
                            p.range(p.b, 5, 5);
                            p.type("x");
                            p.start(); // 前の変換の終わりが来ないままでも、次の始まりからは新しい変換
                            p.update("ni");
                            p.end("NI");
                            p.end("KU"); // 始まりの無い確定
                            wrong.same(name + " の次の文字と変換", "DRAFTxNIKU", Page.text(p.b));
                        }
                    }
                }
            }));
        }
        wrong.done();
    }

    private static boolean send(Page p, HostInput input) {
        return p.view.input().dispatch(input).toCompletableFuture().join().consumed();
    }

    // ---- 不具合 26: IME の文字列と平文の座標 ----

    private static final String[] STRINGS = {"k\na", "k\r\na", "k\ra", "\r\nk", "k\r\n", "\r\n", "k\r\n\r\na", "\r\r\n\n", "\uD83C\uDF63\r\na", "a \r\n b", " \n ", "a \nb", "a\n b", "a  b", " ", "\u00A0\n\u00A0"};

    /** IME の文字列の改行を、平文の改行 1 つにそろえたもの。 */
    private static String lines(String s) {
        return s.replace("\r\n", "\n").replace('\r', '\n');
    }

    /** どんな改行と空白を含む未確定の文字列も、確定なら確定の文字だけが残り、取り消しなら始めのまま。途中のカーソルも、同じ文字の横に立つ。 */
    @Test
    void theComposedStringIsCountedInThePlainText() {
        Wrong wrong = new Wrong();
        for (String mode : new String[] {"true", "plaintext-only"}) {
            for (String space : new String[] {"normal", "pre-line", "pre-wrap", "pre"}) {
                String host = "<div id=%s contenteditable=" + mode + " style='white-space:" + space + "'>%s</div>";
                for (String s : STRINGS) {
                    for (int[] at : new int[][] {{0, 0}, {2, 2}, {6, 6}, {2, 4}}) {
                        for (String last : new String[] {"KA", "", "K\r\nA", "空の後", "続き"}) {
                            String name = mode + " / " + space + " / " + shown(s) + " / " + at[0] + "-" + at[1] + " / " + shown(last);
                            try (Page p = new Page(host, FIELD)) {
                                p.range(p.a, at[0], at[1]);
                                p.start();
                                p.view.input().dispatch(HostInput.compositionUpdate(s, s.length() - 1));
                                p.frame();
                                EditState st = p.view.input().edit().orElseThrow();
                                int cursor = lines(s.substring(0, s.length() - 1)).length();
                                wrong.same(name + " の未確定の文字", shown(lines(s)) + " " + cursor, shown(st.composition()) + " " + st.compositionCursor());
                                wrong.same(name + " のキャレット", at[0] + cursor, st.selectionStart());
                                if (last.equals("空の後")) p.update("");
                                if (last.equals("続き")) p.update("n\r\n i");
                                String in = last.equals("空の後") || last.equals("続き") ? "NI" : last;
                                p.end(in);
                                p.frame();
                                String want = "abcdef".substring(0, at[0]) + lines(in) + "abcdef".substring(at[0] == at[1] || in.isEmpty() && s.isEmpty() ? at[0] : at[1]);
                                st = p.view.input().edit().orElseThrow();
                                wrong.same(name, shown(want), shown(st.textBefore() + st.textAfter()));
                                wrong.same(name + " の後のキャレット", at[0] + lines(in).length(), st.selectionStart());
                                wrong.same(name + " の DOM の \\r", false, p.a.getTextContent().contains("\r"));
                                p.key("z", KeyMods.CONTROL);
                                wrong.same(name + " の Ctrl+Z", "abcdef", p.a.getInnerHTML());
                            }
                        }
                    }
                }
            }
        }
        wrong.done();
    }

    private static String shown(String s) {
        return s.replace("\r", "\\r").replace("\n", "\\n").replace('\u00A0', ' ');
    }

    /** 1 文字ずつ、制御文字・空白・幅の無い文字・片割れのサロゲートを含んでも、未確定の文字は過不足なく消える。 */
    @Test
    void everyCharacterComesAndGoes() {
        List<Integer> chars = new ArrayList<>();
        for (int c = 0; c < 0x180; c++) chars.add(c);
        for (int c = 0x2000; c < 0x2070; c++) chars.add(c);
        for (int c : new int[] {0x0300, 0x05D0, 0x0E33, 0x1680, 0x3000, 0x3099, 0xAC00, 0xD83C, 0xDF63, 0xFB01, 0xFE0F, 0xFEFF, 0xFFFC, 0xFFFD}) chars.add(c);
        Wrong wrong = new Wrong();
        for (String mode : new String[] {"true", "plaintext-only"}) {
            for (String style : new String[] {"white-space:normal", "white-space:pre-line"}) {
                try (Page p = new Page("<div id=%s contenteditable=" + mode + " style='" + style + "'>%s</div>", FIELD)) {
                    for (int c : chars) {
                        for (String s : new String[] {"k" + (char) c + "a", "" + (char) c}) {
                            for (String last : new String[] {"", "KA"}) {
                                p.a.setInnerHTML("ab<b>cd</b>");
                                p.document().getSelection().collapse(p.a.getFirstChild(), 2);
                                p.start();
                                p.update(s);
                                p.end(last);
                                String name = mode + " / " + style + " / " + Integer.toHexString(c) + " " + s.length() + s.indexOf(c) + " / " + last;
                                wrong.same(name, "ab" + last + "<b>cd</b>", p.a.getInnerHTML());
                            }
                        }
                    }
                }
            }
        }
        wrong.done();
    }

    /** 欄の確定も、貼り付けと同じ改行で入る（1 行の欄では空白）。未確定の文字列も同じ形で見せる。頁へのイベントは IME の文字列のまま。 */
    @Test
    void aFieldTakesTheSameLineBreaksAsAPaste() {
        Wrong wrong = new Wrong();
        for (String field : new String[] {TARGETS[0], TARGETS[1]}) {
            for (String s : STRINGS) {
                for (boolean leave : new boolean[] {false, true}) {
                    try (Page p = new Page(field, FIELD)) {
                        String name = field + " / " + shown(s) + " / " + leave, in = field.equals(TARGETS[1]) ? lines(s) : lines(s).replace('\n', ' ');
                        p.start();
                        p.log.clear();
                        p.view.input().dispatch(HostInput.compositionUpdate(s, s.length() - 1));
                        EditState st = p.view.input().edit().orElseThrow();
                        wrong.same(name + " の未確定の文字", shown(in) + " " + lines(s.substring(0, s.length() - 1)).length(), shown(st.composition()) + " " + st.compositionCursor());
                        wrong.same(name + " のイベント", "compositionupdate@a(" + s + ")", p.log.getFirst());
                        if (leave) p.b.focus();
                        else p.end(s);
                        wrong.same(name, shown("ab" + in + "cdef"), shown(Page.text(p.a)));
                        if (!leave) wrong.same(name + " のキャレット", 2 + in.length(), p.view.input().edit().orElseThrow().selectionStart());
                    }
                }
            }
        }
        wrong.done();
    }

    // ---- 不具合 27: 自分の文字の隣の、描かれない節 ----

    /** 平文に出ない節。 */
    private static final String[] UNSEEN = {"<span hidden=\"\">DRAFT</span>", "<input type=\"hidden\" name=\"draft\" value=\"DRAFT\">", "<!--DRAFT-->", "<i id=\"mark\"></i>",
            "<b><span hidden=\"\">DRAFT</span></b>", "<div hidden=\"\"><p>DRAFT</p></div>"};

    /** 頁が未確定の文字の節 {@code own}（続く節も含む）の周りへ節を足す仕方。足した節を返す。 */
    private interface Place {
        List<Node> put(Page p, List<Node> own, String html);
    }

    private static final Map<String, Place> PLACES = new LinkedHashMap<>();

    static {
        PLACES.put("後ろ", (p, own, html) -> List.of(after(own.getLast(), make(p, html))));
        PLACES.put("前", (p, own, html) -> List.of(before(own.getFirst(), make(p, html))));
        PLACES.put("前後", (p, own, html) -> List.of(before(own.getFirst(), make(p, html)), after(own.getLast(), make(p, html))));
        PLACES.put("後ろに 2 つ", (p, own, html) -> List.of(after(own.getLast(), make(p, html)), after(own.getLast(), make(p, html))));
        PLACES.put("包んだ中の後ろ", (p, own, html) -> {
            Element b = wrap(p, own);
            return List.of(b, b.appendChild(make(p, html)));
        });
        PLACES.put("包んだ中の前", (p, own, html) -> {
            Element b = wrap(p, own);
            return List.of(b, before(own.getFirst(), make(p, html)));
        });
        PLACES.put("二重に包んだ中と外", (p, own, html) -> {
            Element b = wrap(p, own), c = wrap(p, List.of(b));
            return List.of(b, c, b.appendChild(make(p, html)), before(b, make(p, html)));
        });
        PLACES.put("空白を挟んだ後ろ", (p, own, html) -> {
            Node n = after(own.getLast(), make(p, html));
            before(n, p.document().createTextNode("\n"));
            return List.of(n);
        });
    }

    /** 節 1 つを作る（HTML を読む口は注釈を捨てるので、注釈は DOM の口で作る）。 */
    private static Node make(Page p, String html) {
        if (html.startsWith("<!--")) return p.document().createComment(html.substring(4, html.length() - 3));
        Element box = p.document().createElement("div");
        box.setInnerHTML(html);
        return box.getFirstChild();
    }

    private static Node before(Node at, Node n) {
        return at.getParentNode().insertBefore(n, at);
    }

    private static Node after(Node at, Node n) {
        return at.getParentNode().insertBefore(n, at.getNextSibling());
    }

    private static Element wrap(Page p, List<Node> own) {
        Element b = p.document().createElement("em");
        before(own.getFirst(), b);
        for (Node n : own) b.appendChild(n);
        return b;
    }

    /** 編集の根の中で、未確定の文字 {@code s}（{@code k} で始まる）を隣の文字から切り離した節の並び（改行が {@code <br>} なら 3 つ）。 */
    private static List<Node> cut(Page p, String s) {
        List<Text> texts = new ArrayList<>();
        texts(p.a, texts);
        Text t = texts.stream().filter(x -> x.getData().contains("k")).findFirst().orElseThrow();
        if (t.getData().indexOf('k') > 0) t = t.splitText(t.getData().indexOf('k'));
        if (t.getData().startsWith(s)) {
            if (t.getLength() > s.length()) t.splitText(s.length());
            return List.of(t);
        }
        Text rest = (Text) t.getNextSibling().getNextSibling();
        if (rest.getLength() > 1) rest.splitText(1);
        return List.of(t, t.getNextSibling(), rest);
    }

    /** 頁が未確定の文字の周りに足した描かれない節は、どう終えても、実体も親も中身もそのまま残る。文字は、変換の文字だけが替わる。 */
    @Test
    void whatIsNotShownBesideTheCompositionStays() {
        Wrong wrong = new Wrong();
        for (String mode : new String[] {"true", "plaintext-only"}) {
            for (String inner : new String[] {"abcdef", "<p>ab<b>cdef</b></p>", "<div>abcdef</div><p>gh</p>"}) {
                for (String unseen : UNSEEN) {
                    if (unseen.startsWith("<div") && inner.contains("<p>")) continue;
                    PLACES.forEach((where, place) -> {
                        for (int[] at : new int[][] {{2, 2}, {6, 6}, {0, 6}}) {
                            for (String s : new String[] {"ka", "k\na"}) {
                                for (String last : new String[] {"", "KA", "空の後に続ける", "離れる"}) {
                                    String name = mode + " / " + inner + " / " + unseen + " / " + where + " / " + at[0] + "-" + at[1] + " / " + shown(s) + " / " + last;
                                    unseen(wrong, name, mode, inner, unseen, place, at, s, last);
                                }
                            }
                        }
                    });
                }
            }
        }
        wrong.done();
    }

    private static void unseen(Wrong wrong, String name, String mode, String inner, String unseen, Place place, int[] at, String s, String last) {
        try (Page p = new Page("<div id=%s contenteditable=" + mode + ">%s</div>", FIELD)) {
            p.a.setInnerHTML(inner);
            pick(p, at[0], at[1]);
            p.start();
            p.update(s);
            p.frame();
            List<Node> own = cut(p, s), added = place.put(p, own, unseen), parents = added.stream().map(Node::getParentNode).toList();
            List<String> was = added.stream().filter(n -> !n.getNodeName().equals("EM")).map(CompositionBoundaryTest::source).toList();
            p.frame();
            String text = p.a.getTextContent(), in = last.equals("空の後に続ける") ? "NI" : last.equals("離れる") ? s : last;
            if (last.equals("空の後に続ける")) p.update("");
            if (last.equals("離れる")) p.b.focus();
            else p.end(in);
            p.frame();
            for (int i = 0; i < added.size(); i++) {
                wrong.same(name + " の " + i, true, added.get(i).isConnected() && added.get(i).getParentNode() == parents.get(i));
            }
            wrong.same(name + " の中身", was, added.stream().filter(n -> !n.getNodeName().equals("EM")).map(CompositionBoundaryTest::source).toList());
            String own1 = s.replace("\n", mode.equals("true") ? "" : "\n"), now = in.replace("\n", mode.equals("true") ? "" : "\n");
            wrong.same(name, letters(text.replaceFirst(own1, now)), letters(p.a.getTextContent()));
            p.key("z", KeyMods.CONTROL);
            wrong.same(name + " の Ctrl+Z の後", true, added.stream().allMatch(Node::isConnected));
        }
    }

    private static String source(Node n) {
        return n instanceof Element e ? e.getOuterHTML() : ((CharacterData) n).getData();
    }

    private static String letters(String s) {
        return s.replaceAll("[\\s\u00A0]", "").replace("DRAFT", "");
    }

    /** 編集の根の見える文字の {@code [from, to)} を選ぶ。 */
    private static void pick(Page p, int from, int to) {
        List<Text> texts = new ArrayList<>();
        texts(p.a, texts);
        Node a = null, b = null;
        int i = 0, j = 0;
        int k = 0;
        for (Text t : texts) {
            if (a == null && (from < k + t.getLength() || from == k + t.getLength() && from == to)) {
                a = t;
                i = from - k;
            }
            if (b == null && to <= k + t.getLength()) {
                b = t;
                j = to - k;
            }
            k += t.getLength();
        }
        p.document().getSelection().setBaseAndExtent(a, i, b, j);
    }

    private static void texts(Node n, List<Text> out) {
        if (n instanceof Text t) out.add(t);
        if (n instanceof HTMLElement e && e.hasAttribute("hidden")) return;
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) texts(c, out);
    }

    /** 始めから隣にあった描かれない節も残る（取り消せば、文書は始めのまま）。選んでいた物の間にあった節は、選んでいた物と一緒に替わる。 */
    @Test
    void whatWasNotSelectedBesideTheSelectionStays() {
        Wrong wrong = new Wrong();
        for (String unseen : UNSEEN) {
            for (String html : new String[] {"ab" + unseen + "cdef", "ab<b>cd" + unseen + "</b>ef", "<p>ab" + unseen + "</p><p>" + unseen + "cdef</p>", "ab<i>c</i>d" + unseen + "ef"}) {
                if (unseen.startsWith("<div") && html.contains("<p>")) continue;
                for (int[] at : new int[][] {{2, 2}, {2, 4}, {1, 4}}) {
                    for (String s : new String[] {"ka", "k\na"}) {
                        for (String last : new String[] {"", "KA"}) {
                            String name = html + " / " + at[0] + "-" + at[1] + " / " + shown(s) + " / " + last;
                            try (Page p = new Page(HOST, FIELD)) {
                                p.a.setInnerHTML(html.replace("<!--DRAFT-->", "<u></u>"));
                                p.a.querySelectorAll("u").forEach(u -> u.getParentNode().replaceChild(p.document().createComment("DRAFT"), u));
                                pick(p, at[0], at[1]);
                                Selection sel = p.document().getSelection();
                                List<Node> outside = new ArrayList<>();
                                each(p.a, n -> {
                                    if (n != p.a && !(n instanceof Text) && source(n).equals(unseen.replaceAll("<!--|-->", "")) && !sel.getRangeAt(0).intersectsNode(n)) outside.add(n);
                                });
                                p.start();
                                p.update(s);
                                p.end(last);
                                p.frame();
                                wrong.same(name, true, outside.stream().allMatch(Node::isConnected));
                                wrong.same(name + " の文字", "abcdef".substring(0, at[0]) + last + "abcdef".substring(at[1]), letters(p.a.getTextContent()));
                                if (at[0] == at[1] && last.isEmpty()) wrong.same(name + " の後", html, p.a.getInnerHTML());
                            }
                        }
                    }
                }
            }
        }
        wrong.done();
    }

    private static void each(Node n, Consumer<Node> act) {
        act.accept(n);
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) each(c, act);
    }

    // ---- 不具合 28: 組み直した後の、別の物 ----

    /** 選んでいた物と、頁が組み直した物。 */
    private static final String[][] OTHERS = {
            {"<span contenteditable=\"false\">original</span>", "<span contenteditable=\"false\">DRAFT</span>"},
            {"<span contenteditable=\"false\">original</span>", "<input value=\"DRAFT\">"},
            {"<span contenteditable=\"false\">original</span>", "<b contenteditable=\"false\">original</b>"},
            {"<span contenteditable=\"false\">original</span>", "<span contenteditable=\"false\" id=\"q\">original</span>"},
            {"<img alt=\"original\" style=\"width:9px;height:9px\">", "<img alt=\"DRAFT\" style=\"width:9px;height:9px\">"},
            {"<input value=\"original\">", "<input value=\"DRAFT\">"},
            {"<input value=\"original\">", "<textarea>original</textarea>"},
            {"<hr>", "<div contenteditable=\"false\">DRAFT</div>"},
            {"<select><option>original</option></select>", "<select><option>DRAFT</option></select>"},
            {"x", "x<span hidden=\"\">DRAFT</span>"},
            {"xy", "x<input type=\"hidden\" value=\"DRAFT\">y"},
            {"x<span contenteditable=\"false\">original</span>y", "x<span contenteditable=\"false\">DRAFT</span>y"},
            {"<img alt=\"1\"><img alt=\"2\">", "<img alt=\"2\"><img alt=\"1\">"},
    };

    /** 頁が別の物に組み直したら、同じ所を選び直しても、その物は消えない。新しい文字は、今のキャレットへ入る。 */
    @Test
    void anotherThingInTheSamePlaceIsNotWhatWasSelected() {
        Wrong wrong = new Wrong();
        for (String[] pair : OTHERS) {
            for (boolean reselect : new boolean[] {true, false}) {
                for (String when : new String[] {"始まりの後", "始まりの後とフレーム", "空の更新の後", "compositionupdate", "beforeinput"}) {
                    for (List<String> rest : List.of(List.of("ka", ""), List.of("ka", "KA"), List.of("KA"), List.of(""))) {
                        String name = pair[0] + " → " + pair[1] + " / " + reselect + " / " + when + " / " + rest;
                        try (Page p = new Page(HOST, FIELD)) {
                            select(p, "before" + pair[0] + "after");
                            List<Node> added = new ArrayList<>();
                            Runnable act = () -> {
                                p.a.setInnerHTML("before" + pair[1] + "after");
                                each(p.a, n -> {
                                    if (n != p.a && !(n instanceof Text)) added.add(n);
                                });
                                if (reselect) between(p);
                            };
                            if (when.startsWith("comp") || when.startsWith("before")) p.once(when, act);
                            p.start();
                            if (when.startsWith("空")) p.update("");
                            if (when.startsWith("始") || when.startsWith("空")) act.run();
                            if (when.endsWith("フレーム")) p.frame();
                            for (String s : rest.subList(0, rest.size() - 1)) p.update(s);
                            p.end(rest.getLast());
                            p.frame();
                            wrong.same(name, true, added.stream().allMatch(Node::isConnected));
                            boolean typed = !rest.getLast().isEmpty();
                            wrong.same(name + " の入力", typed && !added.isEmpty(), p.a.getTextContent().contains("KA") && !added.isEmpty());
                        }
                    }
                }
            }
        }
        wrong.done();
    }

    /** 頁が同じ中身を新しい節に組み直して同じ所を選び直したら、選んでいた物のまま続く。文字を包み直しただけでも同じ。 */
    @Test
    void theSameThingInTheSamePlaceIsStillSelected() {
        Wrong wrong = new Wrong();
        List<String[]> same = new ArrayList<>();
        for (String[] pair : OTHERS) same.add(new String[] {pair[0], pair[0]});
        same.add(new String[] {"xyz", "x<b>y</b>z"});
        same.add(new String[] {"x<img alt=\"1\">z", "<em>x<img alt=\"1\">z</em>"});
        same.add(new String[] {"x<span hidden=\"\">DRAFT</span>y", "x<span hidden=\"\">DRAFT</span>y"});
        for (String[] pair : same) {
            for (List<String> rest : List.of(List.of("ka", ""), List.of("ka", "KA"), List.of("KA"))) {
                String name = pair[0] + " → " + pair[1] + " / " + rest;
                try (Page p = new Page(HOST, FIELD)) {
                    select(p, "before" + pair[0] + "after");
                    p.start();
                    p.a.setInnerHTML("before" + pair[1] + "after");
                    between(p);
                    p.frame();
                    for (String s : rest.subList(0, rest.size() - 1)) p.update(s);
                    p.end(rest.getLast());
                    p.frame();
                    wrong.same(name, "before" + rest.getLast() + "after", p.a.getInnerHTML().replaceAll("</?(em|b)>|<br>", ""));
                }
            }
        }
        wrong.done();
    }

    /** 欄の値は中身: 利用者の書いた値の欄を選んでいたら、ほかの値を持つ新しい欄は別の物。 */
    @Test
    void aFieldWithAnotherValueIsAnotherThing() {
        Wrong wrong = new Wrong();
        for (String field : new String[] {"<input id=f value=attribute>", "<textarea id=f>attribute</textarea>"}) {
            for (boolean same : new boolean[] {true, false}) {
                try (Page p = new Page(HOST, FIELD)) {
                    select(p, "before" + field + "after");
                    set(p.byId("f"), "typed");
                    p.start();
                    p.a.setInnerHTML("before" + field + "after");
                    HTMLElement f = p.byId("f");
                    set(f, same ? "typed" : "DRAFT");
                    between(p);
                    p.frame();
                    p.update("ka");
                    p.end("");
                    wrong.same(field + " / 同じ値 " + same, same, !f.isConnected());
                }
            }
        }
        wrong.done();
    }

    /** 編集の根の中身を {@code html} にし、{@code before} と {@code after} の間を選ぶ。 */
    private static void select(Page p, String html) {
        p.a.focus();
        p.a.setInnerHTML(html);
        between(p);
        p.frame();
    }

    private static void between(Page p) {
        Node from = p.a, to = p.a;
        while (!(from instanceof Text)) from = from.getFirstChild();
        while (!(to instanceof Text)) to = to.getLastChild();
        p.document().getSelection().setBaseAndExtent(from, 6, to, ((Text) to).getLength() - 5);
    }
}

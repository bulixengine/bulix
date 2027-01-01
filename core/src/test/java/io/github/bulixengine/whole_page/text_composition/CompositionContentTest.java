package io.github.bulixengine.whole_page.text_composition;

import static io.github.bulixengine.whole_page.text_composition.CompositionOwnershipTest.set;
import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.FIELD;
import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.HOST;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.Page;
import io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.Wrong;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.dom.CharacterData;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.HTMLSelectElement;
import io.github.bulixengine.api.transfer.InputEvent;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.Text;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;

/**
 * 変換を始めた時に選んでいた物へ、頁が後から書いた中身（BX-395。不具合 29）: 節の実体が同じままでも、子・属性・値が替われば、選んでいた物ではない。変換は何も消さずに、
 * 今のキャレットへ入る。見た目だけの違い（{@code class}・{@code style}・強調で包む）と、範囲の外の変化なら、選んでいた物の置き換えが続く。同じ「取った物か」を聞く、切り取り・
 * ドラッグの移動・やり直しも見る。
 */
class CompositionContentTest {
    /** 選択の中の節 1 つ（{@code id=t}）と、頁が後からそこへ書く物。 */
    private record Change(String name, String html, BiConsumer<Page, HTMLElement> write, boolean unseen, String goes) {
        Change(String name, String html, BiConsumer<Page, HTMLElement> write) {
            this(name, html, write, html.contains("hidden") && !html.contains("contenteditable") || html.startsWith("<i id=t>"), "");
        }

        /** 範囲の端の描かれない節は、始めから消す物でない（{@code goes}: 一緒に選んでいた文字だけが消える）。 */
        Change(String name, String html, BiConsumer<Page, HTMLElement> write, String goes) {
            this(name, html, write, false, goes);
        }

        void run(Page p) {
            write.accept(p, p.byId("t"));
        }

        @Override
        public String toString() {
            return html + " の" + name;
        }
    }

    private static final String ISLAND = "<span id=t contenteditable=false data-x=1>old</span>", IMAGE = "<img id=t alt=old src=old.png style='width:9px;height:9px'>",
            HIDDEN = "<input id=t type=hidden name=old value=old>", NESTED = "<span contenteditable=false><input id=t value=old></span>";

    /** 文字の並びの中に置ける物。 */
    private static final List<Change> THINGS = List.of(
            new Change("文字の書き替え", ISLAND, (p, t) -> chars(t).setData("DRAFT")),
            new Change("文字の追加", ISLAND, (p, t) -> chars(t).appendData("DRAFT")),
            new Change("文字の節の追加", ISLAND, (p, t) -> t.appendChild(p.document().createTextNode("DRAFT"))),
            new Change("空白の追加", ISLAND, (p, t) -> chars(t).appendData(" ")),
            new Change("要素の追加", ISLAND, (p, t) -> t.appendChild(p.document().createElement("img"))),
            new Change("描かれない要素の追加", ISLAND, (p, t) -> t.appendChild(hidden(p))),
            new Change("子の削除", ISLAND, (p, t) -> t.removeChild(t.getFirstChild())),
            new Change("子の移動", "<span id=t contenteditable=false><i>1</i><b>2</b></span>", (p, t) -> t.appendChild(t.getFirstChild())),
            new Change("属性の追加", ISLAND, (p, t) -> t.setAttribute("data-draft", "DRAFT")),
            new Change("属性の変更", ISLAND, (p, t) -> t.setAttribute("data-x", "DRAFT")),
            new Change("属性の削除", ISLAND, (p, t) -> t.removeAttribute("data-x")),
            new Change("画像の src", IMAGE, (p, t) -> t.setAttribute("src", "new.png")),
            new Change("画像の alt", IMAGE, (p, t) -> t.setAttribute("alt", "DRAFT")),
            new Change("画像の data-*", IMAGE, (p, t) -> t.setAttribute("data-draft", "DRAFT")),
            new Change("値", HIDDEN, (p, t) -> set(t, "DRAFT")),
            new Change("名前", HIDDEN, (p, t) -> ((HTMLInputElement) t).setName("DRAFT")),
            new Change("値", "<input id=t value=old>", (p, t) -> set(t, "DRAFT")),
            new Change("値", "<textarea id=t>old</textarea>", (p, t) -> set(t, "DRAFT")),
            new Change("値", "<input id=t type=range value=10>", (p, t) -> set(t, "42")),
            new Change("印", "<input id=t type=checkbox>", (p, t) -> ((HTMLInputElement) t).setChecked(true)),
            new Change("選んだ値", "<select id=t><option>old<option>DRAFT</select>", (p, t) -> ((HTMLSelectElement) t).setValue("DRAFT")),
            new Change("選択肢の追加", "<select id=t><option>old</select>", (p, t) -> t.appendChild(p.document().createElement("option"))),
            new Change("選択肢の文字", "<select id=t><option>old</select>", (p, t) -> chars(t.getFirstChild()).setData("DRAFT")),
            new Change("中の欄の値", NESTED, (p, t) -> set(t, "DRAFT")),
            new Change("中の描かれない欄の値", "<span contenteditable=false>x" + HIDDEN + "</span>", (p, t) -> set(t, "DRAFT")),
            new Change("ボタンの文字", "<button id=t>old</button>", (p, t) -> chars(t).setData("DRAFT")),
            new Change("描かれない要素の文字", "<span id=t hidden>old</span>", (p, t) -> chars(t).setData("DRAFT")),
            new Change("描かれない要素への追加", "<span id=t hidden></span>", (p, t) -> t.appendChild(p.document().createTextNode("DRAFT"))),
            new Change("包まれた描かれない要素の文字", "<b><span id=t hidden>old</span></b>", (p, t) -> chars(t).setData("DRAFT")),
            new Change("中身の無い要素の属性", "<i id=t></i>", (p, t) -> t.setAttribute("data-draft", "DRAFT")),
            new Change("注釈", "<i id=t></i>", (p, t) -> ((CharacterData) t.getNextSibling()).setData("DRAFT")),
            new Change("画像を包むリンクの行き先", "<a id=t href=old><img style='width:9px;height:9px'></a>", (p, t) -> t.setAttribute("href", "DRAFT")),
            new Change("前への追加", ISLAND, (p, t) -> t.getParentNode().insertBefore(hidden(p), t)),
            new Change("後ろへの追加", ISLAND, (p, t) -> t.getParentNode().insertBefore(hidden(p), t.getNextSibling())));

    /** 選択の両端に文字があるときの、文字を持つ要素と段落。{@code before} と {@code after} の間を選ぶ。 */
    private static final List<Change> BLOCKS = List.of(
            new Change("文字", "beforec<b id=t>old</b>xafter", (p, t) -> chars(t).setData("DRAFT")),
            new Change("行き先", "beforec<a id=t href=old>link</a>xafter", (p, t) -> t.setAttribute("href", "DRAFT")),
            new Change("行き先（範囲の終わり）", "beforec<a id=t href=old>link</a>after", (p, t) -> t.setAttribute("href", "DRAFT")),
            new Change("行き先（範囲の始め）", "before<a id=t href=old>link</a>xafter", (p, t) -> t.setAttribute("href", "DRAFT")),
            new Change("行き先（範囲の全て）", "before<a id=t href=old>link</a>after", (p, t) -> t.setAttribute("href", "DRAFT")),
            new Change("名前", "beforec<b id=t>old</b>xafter", (p, t) -> t.setId("DRAFT")),
            new Change("間の段落の属性", "<p>beforec</p><p id=t>old</p><p>xafter</p>", (p, t) -> t.setAttribute("data-draft", "DRAFT")),
            new Change("間の空の段落の属性", "<p>beforec</p><p id=t><br></p><p>xafter</p>", (p, t) -> t.setAttribute("data-draft", "DRAFT")),
            new Change("つながる段落の属性", "<p>beforec</p><p id=t>xafter</p>", (p, t) -> t.setAttribute("data-draft", "DRAFT")),
            new Change("つながる段落の外の属性", "<p>beforec</p><div id=t><div>xafter</div></div>", (p, t) -> t.setAttribute("data-draft", "DRAFT")),
            new Change("段落の間の欄の値", "<p>beforec</p>" + HIDDEN + "<p>xafter</p>", (p, t) -> set(t, "DRAFT")),
            new Change("段落の間の欄の値（文字の無い両端）", "<p>before</p>" + HIDDEN + "<p>after</p>", (p, t) -> set(t, "DRAFT")),
            new Change("段落の始めの欄の値", "<p>before</p><p>" + HIDDEN + "after</p>", (p, t) -> set(t, "DRAFT")),
            new Change("段落の終わりの欄の値", "<p>beforec" + HIDDEN + "</p><p>xafter</p>", (p, t) -> set(t, "DRAFT")),
            new Change("空の段落の中の欄の値", "<p>before</p><p>" + HIDDEN + "<br></p><p>after</p>", (p, t) -> set(t, "DRAFT")),
            new Change("段落の間の描かれないブロックの文字", "<p>beforec</p><div id=t hidden>old</div><p>xafter</p>", (p, t) -> chars(t).setData("DRAFT")),
            new Change("区切り線の属性", "<p>beforec</p><hr id=t><p>xafter</p>", (p, t) -> t.setAttribute("data-draft", "DRAFT")),
            new Change("編集できないブロックの文字", "<p>beforec</p><div id=t contenteditable=false>old</div><p>xafter</p>", (p, t) -> chars(t).setData("DRAFT")),
            new Change("箇条書きの属性", "<ul><li>beforec</li></ul><ul id=t><li>xafter</li></ul>", (p, t) -> t.setAttribute("data-draft", "DRAFT")),
            new Change("表のセルの間の欄の値", "<p>beforec</p><table><tr><td>1</td><td>2" + HIDDEN + "</td></tr></table><p>xafter</p>", (p, t) -> set(t, "DRAFT")),
            new Change("塊の中の欄の値", "beforec<span style='display:inline-block'>x" + HIDDEN + "y</span>xafter", (p, t) -> set(t, "DRAFT")),
            new Change("行の外に置く物の属性", "beforec<span id=t style='float:left'>f</span>xafter", (p, t) -> t.setAttribute("data-draft", "DRAFT")));

    private static CharacterData chars(Node n) {
        return (CharacterData) n.getFirstChild();
    }

    private static Element hidden(Page p) {
        Element e = p.document().createElement("input");
        e.setAttribute("type", "hidden");
        e.setAttribute("value", "DRAFT");
        return e;
    }

    /** 頁が動ける時。最後の 2 つは、変える直前。 */
    private static final String[] TIMES = {"始まりの受け手", "始まりの後", "始まりの後とフレーム", "空の更新の後", "compositionupdate", "beforeinput"};

    /** 変換の続き（最後が終わりの知らせ。{@code null} なら、対象を離れる）。 */
    private static final List<List<String>> RESTS = List.of(List.of("ka", ""), List.of("ka", "KA"), List.of("KA"), List.of("ka", "", "ni", "NI"), List.of("ka", "離れる"));

    /** {@code before} と {@code after} の間を選んで変換を始め、{@code when} に {@code act} を行って、{@code rest} で終える。 */
    private static void compose(Page p, String when, List<String> rest, Runnable act) {
        boolean[] ran = {false};
        String type = when.equals("始まりの受け手") ? "compositionstart" : when;
        if (type.equals("compositionstart") || type.equals("compositionupdate")) p.once(type, act);
        if (when.equals("beforeinput")) p.once(type, () -> { ran[0] = true; act.run(); });
        p.start();
        if (when.startsWith("空")) p.update("");
        if (when.startsWith("始まりの後") || when.startsWith("空")) act.run();
        if (when.endsWith("フレーム")) p.frame();
        for (String s : rest.subList(0, rest.size() - 1)) p.update(s);
        if (rest.getLast().equals("離れる")) p.b.focus();
        else p.end(rest.getLast());
        p.frame();
        if (when.equals("beforeinput")) assertTrue(ran[0]);
    }

    /** 編集の根の中身を {@code html} にし、{@code before} と {@code after} の間を選ぶ。 */
    private static void select(Page p, String html) {
        p.a.focus();
        p.a.setInnerHTML(html);
        if (p.byId("t") != null && html.contains("<i id=t></i>")) p.byId("t").getParentNode().insertBefore(p.document().createComment("old"), p.byId("t").getNextSibling());
        Text to = last(p.a);
        p.document().getSelection().setBaseAndExtent(first(p.a), 6, to, to.getLength() - 5);
        p.frame();
    }

    /** 編集の根の中身（注釈も）。 */
    private static String source(Node n) {
        StringBuilder out = new StringBuilder();
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) {
            if (c instanceof Element e) out.append(e.getOuterHTML().substring(0, e.getOuterHTML().indexOf('>') + 1)).append(source(c)).append("</>");
            else out.append(c.getNodeName().equals("#comment") ? "<!--" + ((CharacterData) c).getData() + "-->" : ((CharacterData) c).getData());
        }
        return out.toString();
    }

    /** 頁が替えた物は残り、ほかの物も 1 つも消えない: 終えた後の中身は、頁が書いた直後の中身に、変換の文字だけを足したもの。 */
    @Test
    void whatThePageWritesIntoTheSelectionStays() {
        Wrong wrong = new Wrong();
        List<Change> all = new ArrayList<>(BLOCKS);
        for (Change c : THINGS) {
            for (String[] side : new String[][] {{"", ""}, {"c", ""}, {"", "x"}, {"c", "x"}, {"c<b>d</b>", "<b>y</b>x"}}) {
                if (c.name.endsWith("への追加") && (side[0].isEmpty() || side[1].isEmpty()) && !c.unseen) continue; // 端に足した節は範囲の外（下の「隣へ足す」）
                all.add(new Change(c.name, "before" + side[0] + c.html + side[1] + "after", c.write, c.unseen && (side[0] + side[1]).length() == 1 ? side[0] + side[1] : ""));
            }
        }
        for (Change c : all) {
            for (String when : TIMES) {
                for (List<String> rest : RESTS) {
                    String name = c + " / " + when + " / " + rest;
                    try (Page p = new Page(HOST, FIELD)) {
                        select(p, c.html);
                        String[] written = {null};
                        String last = rest.getLast().equals("離れる") ? "ka" : rest.getLast();
                        compose(p, when, rest, () -> {
                            c.run(p);
                            written[0] = source(p.a);
                        });
                        String now = source(p.a), want = written[0].replace("before" + c.goes, "before").replace(c.goes + "after", "after");
                        wrong.same(name, want, last.isEmpty() ? now : now.replaceFirst(last, ""));
                        if (!last.isEmpty()) wrong.same(name + " の入力", true, now.contains(last));
                        p.key("z", KeyMods.CONTROL);
                        wrong.same(name + " の Ctrl+Z", written[0], source(p.a));
                    }
                }
            }
        }
        wrong.done();
    }

    /** 選んでいた物の中身が変わらなければ、頁が何をしても、選んでいた物だけが変換の文字に替わる。 */
    @Test
    void whatIsStillTheSameIsReplaced() {
        Map<String, BiConsumer<Page, HTMLElement>> same = new LinkedHashMap<>();
        same.put("何もしない", (p, t) -> { });
        same.put("前へ文字を足す", (p, t) -> first(p.a).insertData(0, "NEW"));
        same.put("前へ段落を足す", (p, t) -> p.a.insertBefore(p.document().createElement("p"), p.a.getFirstChild()).appendChild(p.document().createTextNode("NEW")));
        same.put("後ろへ文字を足す", (p, t) -> p.a.appendChild(p.document().createTextNode("NEW")));
        same.put("範囲の外の文字を書き替える", (p, t) -> first(p.a).replaceData(0, 3, "NEW"));
        same.put("同じ値を書き直す", (p, t) -> {
            for (String n : t.getAttributeNames()) t.setAttribute(n, t.getAttribute(n));
        });
        same.put("class を付ける", (p, t) -> t.setAttribute("class", "on"));
        same.put("style を替える", (p, t) -> t.setAttribute("style", t.getAttribute("style") + ";color:red"));
        same.put("強調で包む", (p, t) -> wrap(p, t, "mark").setAttribute("class", "hit"));
        same.put("文字の節を割る", (p, t) -> first(p.a).splitText(6));
        same.put("範囲のすぐ隣へ描かれない欄を足す", (p, t) -> {
            Text a = first(p.a).splitText(6), b = last(p.a);
            a.getParentNode().insertBefore(hidden(p), a);
            b.splitText(b.getLength() - 5);
            b.getParentNode().insertBefore(hidden(p), b.getNextSibling());
        });
        same.put("編集の根の属性", (p, t) -> p.a.setAttribute("data-draft", "DRAFT"));
        List<String> htmls = new ArrayList<>();
        for (String t : List.of(ISLAND, IMAGE, HIDDEN, "<input id=t value=old>", "<select id=t><option>old</select>", "<a id=t href=old>link</a>", "<span id=t hidden>old</span>")) {
            for (String[] side : new String[][] {{"c", "x"}, {"c", ""}, {"c<b>d</b>", "<b>y</b>x"}}) {
                if (!side[1].isEmpty() || !t.contains("hidden")) htmls.add("before" + side[0] + t + side[1] + "after"); // 範囲の端の描かれない節は、始めから消す物でない
            }
        }
        htmls.add("<p>beforec</p>" + HIDDEN + "<p>xafter</p>");
        htmls.add("<p>beforec</p><p>" + ISLAND + "</p><p>xafter</p>");
        Wrong wrong = new Wrong();
        for (String html : htmls) {
            same.forEach((what, act) -> {
                // 間に描かれない節のある選択は、範囲の節そのもので追うので、節を割るか包めば、選んでいた物とは言い切れない（何も消さない）
                if ((what.equals("強調で包む") || what.equals("文字の節を割る") || what.startsWith("範囲のすぐ隣")) && html.contains("hidden")) return;
                for (String when : TIMES) {
                    for (List<String> rest : RESTS) {
                        String name = html + " / " + what + " / " + when + " / " + rest;
                        try (Page p = new Page(HOST, FIELD)) {
                            select(p, html);
                            HTMLElement t = p.byId("t");
                            String was = p.a.getTextContent(), last = rest.getLast().equals("離れる") ? "ka" : rest.getLast();
                            String[] want = {null};
                            compose(p, when, rest, () -> {
                                act.accept(p, t);
                                want[0] = p.a.getTextContent().replace(was.substring(6, was.length() - 5), last);
                            });
                            wrong.same(name + " の隣の節", what.startsWith("範囲のすぐ隣") ? 2 : 0, p.a.querySelectorAll("[value=DRAFT]").getLength());
                            boolean blocks = html.contains("<p>") && what.startsWith("後ろへ");
                            wrong.same(name, want[0], p.a.getTextContent());
                            wrong.same(name + " の物", false, t.isConnected());
                            if (blocks) continue;
                            p.key("z", KeyMods.CONTROL);
                            wrong.same(name + " の Ctrl+Z", true, t.isConnected());
                        }
                    }
                }
            });
        }
        wrong.done();
    }

    /** 頁がどの口で書いた文字でも（{@code textContent} の作る節は、エンジンの内部の {@code id} を持つ）、選んだ文字が同じなら替わる。 */
    @Test
    void howTheTextWasWrittenDoesNotMatter() {
        Map<String, BiConsumer<Page, String>> writes = new LinkedHashMap<>();
        writes.put("innerHTML", (p, s) -> p.a.setInnerHTML(s));
        writes.put("textContent", (p, s) -> p.a.setTextContent(s));
        writes.put("appendChild", (p, s) -> {
            p.a.setInnerHTML("");
            p.a.appendChild(p.document().createTextNode(s));
        });
        Map<String, BiConsumer<Page, int[]>> same = new LinkedHashMap<>();
        same.put("何もしない", (p, r) -> { });
        same.put("前へ文字を足す", (p, r) -> first(p.a).insertData(0, "NEW"));
        same.put("前の文字を消す", (p, r) -> first(p.a).deleteData(0, r[0]));
        same.put("後ろへ文字を足す", (p, r) -> first(p.a).appendData("NEW"));
        same.put("後ろの文字を消す", (p, r) -> first(p.a).deleteData(r[1], 6 - r[1]));
        same.put("強調で包んで選び直す", (p, r) -> { // 節を移すと、選択はつぶれる
            wrap(p, first(p.a), "mark");
            p.document().getSelection().setBaseAndExtent(first(p.a), r[0], first(p.a), r[1]);
        });
        writes.forEach((again, write) -> same.put(again + " で書き直して選び直す", (p, r) -> {
            write.accept(p, "abcdef");
            p.document().getSelection().setBaseAndExtent(first(p.a), r[0], first(p.a), r[1]);
        }));
        Wrong wrong = new Wrong();
        writes.forEach((how, write) -> same.forEach((what, act) -> {
            for (int[] range : new int[][] {{0, 6}, {0, 3}, {3, 6}, {2, 4}}) {
                for (String when : TIMES) {
                    for (List<String> rest : RESTS) {
                        try (Page p = new Page(HOST, FIELD)) {
                            p.a.focus();
                            write.accept(p, "abcdef");
                            p.document().getSelection().setBaseAndExtent(first(p.a), range[0], first(p.a), range[1]);
                            p.frame();
                            String[] want = {null};
                            String last = rest.getLast().equals("離れる") ? "ka" : rest.getLast();
                            compose(p, when, rest, () -> {
                                act.accept(p, range);
                                want[0] = p.a.getTextContent().replace("abcdef".substring(range[0], range[1]), last);
                            });
                            wrong.same(how + " " + range[0] + "-" + range[1] + " / " + what + " / " + when + " / " + rest, want[0], p.a.getTextContent());
                        }
                    }
                }
            }
        }));
        wrong.done();
    }

    /** 変換の文字を包む要素へ頁が書いた属性も、文字を取り消した後に残る。始めから選んでいたリンクと、見た目だけの要素は、文字と一緒に外れる。 */
    @Test
    void anElementAroundTheCompositionKeepsWhatThePageWrote() {
        Map<String, BiConsumer<Page, Element>> writes = new LinkedHashMap<>();
        writes.put("行き先", (p, w) -> w.setAttribute("href", "DRAFT"));
        writes.put("data-*", (p, w) -> w.setAttribute("data-draft", "DRAFT"));
        writes.put("class", (p, w) -> w.setAttribute("class", "DRAFT"));
        writes.put("何もしない", (p, w) -> { });
        Wrong wrong = new Wrong();
        for (String html : new String[] {"before<a href=old>link</a>after", "before<a href=old>li<b>n</b>k</a>after", "before<a href=old>li</a>nkafter", "beforeafter"}) {
            writes.forEach((what, write) -> {
                for (List<String> rest : List.of(List.of(""), List.of("KA"), List.of("kan", ""), List.of("kan", "KA"), List.of("", "ni", ""), List.of("", "ni", "NI"))) {
                    String name = html + " / " + what + " / " + rest;
                    try (Page p = new Page(HOST, FIELD)) {
                        select(p, html);
                        p.start();
                        p.update("ka");
                        Element w = (Element) p.a.getChildren().item(0);
                        if (w == null) {
                            Text own = first(p.a).splitText(6);
                            own.splitText(2);
                            w = wrap(p, own, "span");
                        }
                        write.accept(p, w);
                        boolean data = !what.equals("class") && !what.equals("何もしない"), gone = rest.getFirst().isEmpty() || rest.getLast().isEmpty();
                        for (String s : rest.subList(0, rest.size() - 1)) p.update(s);
                        p.end(rest.getLast());
                        wrong.same(name, data || !gone, w.isConnected());
                        wrong.same(name + " の文字", "before" + rest.getLast() + "after", p.a.getTextContent());
                    }
                }
            });
        }
        wrong.done();
    }

    private static Text first(Node n) {
        while (!(n instanceof Text)) n = n.getFirstChild();
        return (Text) n;
    }

    private static Text last(Node n) {
        while (!(n instanceof Text)) n = n.getLastChild();
        return (Text) n;
    }

    private static Element wrap(Page p, Node n, String tag) {
        Element b = p.document().createElement(tag);
        n.getParentNode().insertBefore(b, n);
        b.appendChild(n);
        return b;
    }

    /** 切り取りも、聞いている間に頁が中身を替えた物は消さない（クリップボードには、取った時の文字が残る）。見た目だけの違いなら消す。 */
    @Test
    void aCutLeavesWhatThePageChanged() {
        Wrong wrong = new Wrong();
        for (Change c : THINGS) {
            try (Page p = new Page(HOST, FIELD)) {
                select(p, "beforec" + c.html + "xafter");
                String[] written = {null};
                p.once("beforeinput", () -> {
                    c.run(p);
                    written[0] = source(p.a);
                });
                p.key("x", KeyMods.CONTROL);
                wrong.same(c.toString(), written[0], source(p.a));
            }
        }
        for (String look : new String[] {"class", "style"}) {
            try (Page p = new Page(HOST, FIELD)) {
                select(p, "beforec" + ISLAND + "xafter");
                p.once("beforeinput", () -> p.byId("t").setAttribute(look, "color:red"));
                p.key("x", KeyMods.CONTROL);
                wrong.same(look, "beforeafter", p.a.getInnerHTML());
            }
        }
        wrong.done();
    }

    /** やり直しが外す節の中の欄の値を頁が替えていたら、文字を替えたのと同じく、やり直さない。 */
    @Test
    void aRedoLeavesTheValuesThePageChanged() {
        Wrong wrong = new Wrong();
        for (Change c : THINGS) {
            if (!c.name.endsWith("値")) continue;
            try (Page p = new Page(HOST, FIELD)) {
                select(p, "beforec" + c.html + "xafter");
                p.type("K");
                wrong.same(c + " の置き換え", "beforeKafter", p.a.getInnerHTML());
                p.key("z", KeyMods.CONTROL);
                c.run(p);
                String written = source(p.a);
                p.key("y", KeyMods.CONTROL);
                wrong.same(c.toString(), written, source(p.a));
            }
        }
        wrong.done();
    }

    /** 変換でない打鍵と削除は、今の選択を消す（頁は {@code beforeinput} で止められる。Chrome と同じ）。 */
    @Test
    void anOrdinaryKeyReplacesTheSelectionAsItIsNow() {
        Wrong wrong = new Wrong();
        for (String key : new String[] {"K", ""}) {
            try (Page p = new Page(HOST, FIELD)) {
                select(p, "beforec" + ISLAND + "xafter");
                p.a.addEventListener("beforeinput", e -> {
                    if (((InputEvent) e).getInputType().startsWith("insert") == !key.isEmpty()) chars(p.byId("t")).setData("DRAFT");
                });
                if (key.isEmpty()) p.key("Backspace", 0);
                else p.type(key);
                wrong.same(key, "before" + key + "after", p.a.getInnerHTML());
            }
        }
        wrong.done();
    }
}

package io.github.bulixengine.whole_page.dom_and_style_changes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 作者の {@code id} は節の同一性ではない（BX-390）: 同じ {@code id} の要素は 1 つの頁にいくつあってもよく、描いた絵は変わらない。{@code id} の無い
 * 全ての要素に同じ {@code id} を付けた頁と、付けない頁の画素を、開いた直後・スクロールした後・動いた後で比べる。
 *
 * <p>以前はクリップの持ち主を {@code id} の文字列で引いたので、{@code overflow} で切る箱と同じ {@code id} の子孫の中身が、箱の外へ描かれた。</p>
 */
class RepeatedIdTest {
    private static final int W = 400, H = 300;

    /** 3 つの時点の画素。{@code same} なら、{@code id} の無い全ての要素に同じ {@code id} を付けてから描く。 */
    private static int[][] shots(String html, boolean same) {
        try (View v = BulixEngine.html(html).size(W, H).manualTime().build()) {
            var d = v.window().getDocument();
            if (same) for (Node n : d.querySelectorAll(":not([id])")) ((Element) n).setAttribute("id", "same");
            int[][] out = new int[3][];
            v.frame(16, true);
            out[0] = v.pixels().clone();
            for (Node n : d.querySelectorAll("*")) ((Element) n).setScrollTop(7);
            v.frame(32, true);
            out[1] = v.pixels().clone();
            for (Node n : d.querySelectorAll("div, p, span")) if (n instanceof io.github.bulixengine.api.html.HTMLElement e) e.getStyle().setProperty("translate", "3px 2px");
            v.frame(48, true);
            v.frame(400, true);
            out[2] = v.pixels().clone();
            return out;
        }
    }

    private static String difference(String html) {
        int[][] a = shots(html, false), b = shots(html, true);
        String[] when = {"開いた直後", "スクロールした後", "動いた後"};
        for (int i = 0; i < a.length; i++) {
            if (Arrays.equals(a[i], b[i])) continue;
            int n = 0, first = -1;
            for (int k = 0; k < a[i].length; k++) if (a[i][k] != b[i][k]) { n++; if (first < 0) first = k; }
            return when[i] + " " + n + " 画素（初めは " + first % W + "," + first / W + "）";
        }
        return null;
    }

    private static void allSame(Map<String, String> docs) {
        Map<String, String> bad = new ConcurrentHashMap<>();
        docs.entrySet().parallelStream().forEach(e -> {
            String d = difference(e.getValue());
            if (d != null) bad.put(e.getKey(), d);
        });
        assertTrue(bad.isEmpty(), bad.size() + " / " + docs.size() + " 文書の絵が、同じ id の要素で変わる:\n"
                + String.join("\n", new TreeMap<>(bad).entrySet().stream().limit(40).map(Object::toString).toList()));
    }

    /** 切り抜き・変形・スクロール・貼り付け・効果の層を、入れ子と兄弟で重ねる。 */
    @Test
    void everyWayToMoveOrClipABoxIgnoresTheId() {
        String[] styles = {"overflow:hidden", "overflow:auto", "overflow:clip;border-radius:9px", "transform:translate(5px,3px)", "position:sticky;top:2px",
                "opacity:.6", "filter:blur(1px)", "position:relative;z-index:1;left:4px", "will-change:transform;overflow:hidden", "position:absolute;left:30px",
                "text-shadow:2px 2px 1px red;background:linear-gradient(red,blue) padding-box;border:3px dashed", "-webkit-mask:linear-gradient(#000,#0000)"};
        Map<String, String> docs = new TreeMap<>();
        for (String outer : styles) {
            for (String inner : styles) {
                String in = "<div class=g style='" + inner + ";width:70px;height:26px'>in<p>text</p><b>more</b></div>";
                docs.put(outer + " > " + inner, "<style>.g::before{content:'b';" + inner + "}.g::after{content:'a';opacity:.5}</style><div style='height:90px;overflow:auto'><div style='" + outer + ";width:120px;height:40px'><p>a</p>" + in + in
                        + "<i>z</i></div><div style='" + outer + ";width:120px;height:30px'>" + in + "</div><p>end</p><p>end</p><p>end</p></div>");
            }
        }
        assertEquals(144, docs.size());
        allSame(docs);
    }

    /** 利用者の入力（乗せる・押す・動かす・離す・ホイール・キー・文字）が、指した要素に届く: 届いたイベントと、終わりの状態と画素を比べる。 */
    @Test
    void everyInputReachesTheElementUnderThePointer() {
        String[] parts = {"<button>b</button>", "<input value=t>", "<input type=checkbox>", "<input type=radio name=r>", "<input type=range>",
                "<select><option>x<option>y<option>z</select>", "<textarea>ta</textarea>", "<div class=s><p>1</p><p>2</p><p>3</p><p>4</p></div>",
                "<p contenteditable>edit</p>", "<details><summary>sum</summary>body</details>", "<label>lab<input type=checkbox></label>",
                "<a href='#x'>link</a>", "<span class=g>gen</span>", "<div draggable=true>drag</div>"};
        Map<String, String> bad = new TreeMap<>();
        for (String part : parts) {
            String html = "<style>body{margin:0}.r{height:44px;overflow:hidden}.s{overflow:auto;height:36px;width:90px}p{margin:0}"
                    + ".g::before{content:'before'}.r *:hover{color:red}.r *:active{color:blue}.r *:focus{outline:2px solid green}</style>"
                    + ("<div class=r>" + part + "</div>").repeat(3);
            for (int row = 0; row < 3; row++) {
                String a = inputs(html, false, row), b = inputs(html, true, row);
                if (!a.equals(b)) bad.put(part + " の " + (row + 1) + " つ目", firstDifference(a, b));
            }
        }
        assertTrue(bad.isEmpty(), bad.size() + " / " + parts.length * 3 + " 通りの入力が、同じ id の要素で変わる:\n" + String.join("\n",
                bad.entrySet().stream().map(Object::toString).toList()));
    }

    private static String firstDifference(String a, String b) {
        String[] x = a.split("\n"), y = b.split("\n");
        for (int i = 0; i < Math.min(x.length, y.length); i++) if (!x[i].equals(y[i])) return x[i] + " | " + y[i];
        return x.length + " 行 | " + y.length + " 行";
    }

    private static String inputs(String html, boolean same, int row) {
        List<String> log = new ArrayList<>();
        try (View v = BulixEngine.html(html).size(W, 160).manualTime().build()) {
            var d = v.window().getDocument();
            List<Node> all = new ArrayList<>();
            for (Node n : d.querySelectorAll("*")) all.add(n);
            if (same) for (Node n : all) ((Element) n).setAttribute("id", "same");
            for (String type : new String[]{"mouseover", "mouseout", "mousemove", "mousedown", "mouseup", "click", "dblclick", "wheel", "scroll", "focusin", "focusout",
                    "input", "change", "keydown", "keyup", "beforeinput", "selectionchange", "dragstart", "dragend", "toggle", "contextmenu"}) {
                d.addEventListener(type, e -> log.add(type + " " + all.indexOf(e.getTarget())), true);
            }
            double t = 16;
            v.frame(t, true);
            double y = row * 44 + 12;
            List<HostInput> script = new ArrayList<>(List.of(HostInput.pointerMove(12, y), HostInput.pointerButton(MouseButton.LEFT, true),
                    HostInput.pointerButton(MouseButton.LEFT, false), HostInput.text("q"), HostInput.keyDown("ArrowDown", "ArrowDown", 0),
                    HostInput.keyDown("Tab", "Tab", 0), HostInput.wheel(0, -1), HostInput.pointerMove(87, y), HostInput.pointerButton(MouseButton.LEFT, true),
                    HostInput.pointerMove(87, y + 12), HostInput.pointerButton(MouseButton.LEFT, false), HostInput.pointerMove(30, y),
                    HostInput.pointerButton(MouseButton.LEFT, true), HostInput.pointerMove(60, y + 3), HostInput.pointerMove(20, y + 9),
                    HostInput.pointerButton(MouseButton.LEFT, false), HostInput.pointerButton(MouseButton.RIGHT, true),
                    HostInput.pointerButton(MouseButton.RIGHT, false), HostInput.pointerMove(12, 150 - 44 * row), HostInput.pointerLeave()));
            for (HostInput in : script) {
                log.add("-- " + script.indexOf(in));
                v.input().dispatch(in).toCompletableFuture().join();
                v.frame(t += 200, true);
                log.add("画素 " + Arrays.hashCode(v.pixels()) + " 焦点 " + all.indexOf(d.getActiveElement()));
                for (Node n : all) if (((Element) n).getScrollTop() != 0) log.add("スクロール " + all.indexOf(n) + " " + ((Element) n).getScrollTop());
            }
        }
        return String.join("\n", log);
    }

    /** 見本と WPT のスモークの文書（{@code id} の有無を選ぶ文書は除く）。 */
    @Test
    void realDocumentsIgnoreTheId() throws IOException {
        Map<String, String> docs = new TreeMap<>();
        for (String root : new String[]{"core-demo/src/main/resources", "core/src/test/fixtures/resources/documents", "core/src/test/resources/wpt/smoke/tree"}) {
            try (Stream<Path> walk = Files.walk(Path.of(root))) {
                for (Path p : walk.filter(x -> x.toString().endsWith(".html")).toList()) {
                    String html = Files.readString(p);
                    if (!html.contains("[id")) docs.put(p.toString(), html);
                }
            }
        }
        assertTrue(docs.size() > 1000, "文書が見つからない: " + docs.size());
        allSame(docs);
    }
}

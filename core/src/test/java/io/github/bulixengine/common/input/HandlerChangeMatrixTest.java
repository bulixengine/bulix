package io.github.bulixengine.common.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.KeyMods;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.View;
import io.github.bulixengine.platform.window.Clipboard;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.HTMLElement;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.HTMLTextAreaElement;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.web.Text;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * 利用者の操作の途中で頁のコードが要素を動かす、全ての組み合わせ（M6a-15）: 操作 {@link #OPS} × その操作で起きるイベントの全て（先に何もしないで 1 度行い、
 * 起きた種類と的を集める）× その受け手の中での変化 {@link #CHANGES}。どの組でも守る約束を確かめる。操作か変化を足せば、組み合わせは自動で増える。
 *
 * <ul>
 *   <li>別のビューへ移した要素には、続きのイベントも既定の動作も届かない（1 つの入力は、受けたビューの今の文書の中だけで効く）。</li>
 *   <li>押している間に文書を離れた要素に {@code click} は起きない（すぐ戻しても。Chrome と同じ）。</li>
 *   <li>利用者の書いた文字はどこかに残る。例外は出ない。</li>
 *   <li>終わった後のフォーカスと選択は文書の中を指し、次の操作はいつもどおり動く。</li>
 *   <li>文書を替えたら、前の文書へも新しい文書へも続きは届かず、次の操作は新しい文書で動く。</li>
 * </ul>
 */
class HandlerChangeMatrixTest {
    private static final List<String> TYPES = List.of("pointerover", "pointerenter", "mouseover", "mouseenter", "pointermove", "mousemove", "pointerout", "pointerleave", "mouseout",
            "mouseleave", "pointerdown", "mousedown", "pointerup", "mouseup", "pointercancel", "click", "dblclick", "contextmenu", "auxclick", "wheel", "scroll", "keydown", "keyup",
            "beforeinput", "input", "change", "select", "selectionchange", "compositionstart", "compositionupdate", "compositionend", "focusin", "focus", "focusout", "blur", "submit",
            "formdata", "reset", "invalid", "toggle", "beforetoggle", "cancel", "close", "dragstart", "drag", "dragenter", "dragover", "dragleave", "drop", "dragend");

    /** 頁 1 枚と、移す先の別のビュー。 */
    private static final class Page implements AutoCloseable {
        final List<String> errors = new ArrayList<>();
        final List<String> foreign = new ArrayList<>();
        final List<String> events = new ArrayList<>();
        final List<String> stale = new ArrayList<>();
        final StringBuilder clipboard = new StringBuilder();
        final View view, other;
        final Document d, d2;
        double t;

        Page(String html) {
            view = open("<form id=f><div id=w>" + html + "</div></form><form id=g></form><input id=next value=next>"
                    + "<div id=sink contenteditable>sink</div><button id=ok type=button>ok</button>");
            other = open("<form id=z><input id=mine value=mine></form>");
            d = view.window().getDocument();
            d2 = other.window().getDocument();
            view.input().setClipboard(new Clipboard() {
                @Override public String get() { return clipboard.toString(); }
                @Override public void set(String text) { clipboard.setLength(0); clipboard.append(text); }
            });
            for (String type : TYPES) {
                d.addEventListener(type, e -> {
                    events.add(type + "@" + idOf(e));
                    if (view.window().getDocument() != d) stale.add(type + "@" + idOf(e));
                }, true);
                d2.addEventListener(type, e -> foreign.add(type + "@" + idOf(e)), true);
            }
            frames();
        }

        private View open(String body) {
            return BulixEngine.html("<!DOCTYPE html><style>*{margin:0;font:16px sans-serif}#ok{position:fixed;left:0;top:360px;width:60px;height:30px}"
                    + "#sink{height:24px}</style><body>" + body).size(400, 400).manualTime().onError(r -> errors.add(r.toString())).build();
        }

        void frames() {
            view.frame(t += 60, true);
            other.frame(t, true);
        }

        HTMLElement id(String id) { return (HTMLElement) d.getElementById(id); }

        void send(HostInput in) { view.input().dispatch(in); }

        void move(Element el, double dx) {
            DOMRect r = el.getBoundingClientRect();
            send(HostInput.pointerMove(r.getX() + dx, r.getY() + Math.min(8, r.getHeight() / 2)));
        }

        void button(MouseButton b, boolean down) { send(HostInput.pointerButton(b, down)); }

        void click(Element el) {
            move(el, 5);
            button(MouseButton.LEFT, true);
            button(MouseButton.LEFT, false);
        }

        void key(String key, int mods) {
            String code = key.equals(" ") ? "Space" : key.length() == 1 ? "Key" + key.toUpperCase(java.util.Locale.ROOT) : key;
            send(HostInput.keyDown(key, code, mods));
            send(HostInput.keyUp(key, code, mods));
        }

        /** 頁と別のビューとクリップボードと、頁が外した要素 {@code e} の、文字と欄の値の全て。 */
        String allText(Element e) { return text(d.getBody()) + "|" + text(d2.getBody()) + "|" + clipboard + (e.isConnected() ? "" : "|" + text(e)); }

        @Override
        public void close() {
            view.close();
            other.close();
        }
    }

    private static String idOf(Event e) { return e.getTarget() instanceof Element el ? el.getId() : "#"; }

    private static String text(Node n) {
        StringBuilder out = new StringBuilder();
        if (n instanceof HTMLInputElement i) out.append(i.getValue());
        else if (n instanceof HTMLTextAreaElement a) return a.getValue();
        else if (n instanceof Text s) out.append(s.getData());
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) out.append(text(c));
        return out.toString();
    }

    private interface Act { void on(Page p, HTMLElement e); }

    /** 操作: 要素 {@code e} のある頁で、{@code before} をしてから、{@code act} を行う（間のイベントだけを数える）。 */
    private record Op(String name, String html, Act before, Act act) { }

    /** 受け手の中での変化。{@code leaves} は要素 {@code e} が（戻るとしても）文書を離れる。 */
    private record Change(String name, boolean leaves, Act act) { }

    private static final List<Op> OPS = new ArrayList<>();
    private static final List<Change> CHANGES = new ArrayList<>();

    /** 文書を替える変化（{@link View#load}）の頁。 */
    private static final String NEXT = "<!DOCTYPE html><style>*{margin:0}</style><body><input value=new><button id=ok style='position:fixed;left:0;top:360px;width:60px;height:30px'>ok</button>";

    private static void op(String name, String html, Act before, Act act) { OPS.add(new Op(name, html, before, act)); }

    private static void clicks(String name, String html) { op(name + "を押す", html, (p, e) -> { }, (p, e) -> p.click(e)); }

    private static void keys(String name, String html, String key, int mods) { op(name + "で " + (mods == 0 ? "" : mods + "+") + key, html, (p, e) -> p.click(e), (p, e) -> p.key(key, mods)); }

    private static final String FIELD = "<input id=e name=e value=DRAFT>", AREA = "<textarea id=e name=e>DRAFT</textarea>", HOST = "<div id=e contenteditable>DRAFT</div>";

    static {
        clicks("送信ボタン", "<button id=e>go</button><input id=n name=n value=DRAFT>");
        clicks("リセットボタン", "<button id=e type=reset>go</button>");
        clicks("ただのボタン", "<button id=e type=button>go</button>");
        clicks("チェックボックス", "<input id=e type=checkbox>");
        clicks("ラジオボタン", "<input id=e type=radio name=r><input id=r2 type=radio name=r checked>");
        clicks("ラベル", "<label id=e>label <input id=c type=checkbox></label>");
        clicks("欄のラベル", "<label id=e for=c>label</label><input id=c value=DRAFT>");
        clicks("リンク", "<a id=e href='#ok'>link</a>");
        clicks("summary", "<details id=dt><summary id=e>s</summary>body</details>");
        clicks("popover のボタン", "<button id=e type=button popovertarget=pop>go</button><div id=pop popover>pop</div>");
        clicks("欄", FIELD);
        clicks("textarea", AREA);
        clicks("編集の根", HOST);
        clicks("引ける要素", "<div id=e draggable=true>drag</div>");
        clicks("select", "<select id=e><option>A<option>B</select>");
        op("select の一覧から選ぶ", "<select id=e><option>A<option>B</select>", (p, e) -> p.click(e), (p, e) -> { p.key("ArrowDown", 0); p.key("Enter", 0); });
        op("つまみを引く", "<input id=e type=range min=0 max=100 value=0>", (p, e) -> { }, (p, e) -> {
            p.move(e, 5);
            p.button(MouseButton.LEFT, true);
            p.t += 100;
            p.frames();
            p.move(e, 60);
            p.button(MouseButton.LEFT, false);
        });
        op("続けて 2 回押す", "<button id=e type=button>go</button>", (p, e) -> { }, (p, e) -> { p.click(e); p.click(e); });
        op("右を押す", "<div id=e>x</div>", (p, e) -> { }, (p, e) -> { p.move(e, 5); p.button(MouseButton.RIGHT, true); p.button(MouseButton.RIGHT, false); });
        op("中を押す", "<div id=e>x</div>", (p, e) -> { }, (p, e) -> { p.move(e, 5); p.button(MouseButton.MIDDLE, true); p.button(MouseButton.MIDDLE, false); });
        op("乗せて出る", "<div id=e><b id=in>x</b></div>", (p, e) -> { }, (p, e) -> { p.move(e, 3); p.move(e, 5); p.send(HostInput.pointerLeave()); });
        op("ホイール", "<div id=e style='height:20px;overflow:auto'><p>1<p>2<p>3<p>4</div>", (p, e) -> { }, (p, e) -> {
            p.move(e, 5);
            p.send(HostInput.wheel(0, -2));
            for (int i = 0; i < 4; i++) p.frames();
        });
        for (String[] target : new String[][] {{"欄", FIELD}, {"textarea", AREA}, {"編集の根", HOST}}) {
            String name = target[0], html = target[1];
            keys(name, html, "Enter", 0);
            keys(name, html, "Backspace", 0);
            keys(name, html, "Tab", 0);
            op(name + "へ打つ", html, (p, e) -> p.click(e), (p, e) -> p.send(HostInput.text("x")));
            op(name + "で全部選んで切り取る", html, (p, e) -> { p.click(e); p.key("a", KeyMods.CONTROL); }, (p, e) -> p.key("x", KeyMods.CONTROL));
            op(name + "へ貼る", html, (p, e) -> { p.click(e); p.clipboard.append("PASTE"); }, (p, e) -> p.key("v", KeyMods.CONTROL));
            op(name + "で打って取り消す", html, (p, e) -> { p.click(e); p.send(HostInput.text("x")); }, (p, e) -> p.key("z", KeyMods.CONTROL));
            op(name + "で変換する", html, (p, e) -> p.click(e), (p, e) -> {
                p.send(HostInput.compositionStart());
                p.send(HostInput.compositionUpdate("ka", 2));
                p.send(HostInput.compositionEnd("KA"));
            });
            op(name + "の文字を引く", html, (p, e) -> { p.click(e); p.key("a", KeyMods.CONTROL); }, (p, e) -> drag(p, e, p.id("sink")));
            op(name + "へ文字を落とす", html, (p, e) -> { p.click(p.id("next")); p.key("a", KeyMods.CONTROL); }, (p, e) -> drag(p, p.id("next"), e));
        }
        keys("チェックボックス", "<input id=e type=checkbox>", " ", 0);
        keys("送信ボタン", "<button id=e>go</button>", "Enter", 0);
        keys("リンク", "<a id=e href='#ok'>link</a>", "Enter", 0);
        op("dialog で Esc", "<dialog id=e>d <button id=in type=button>in</button></dialog>", (p, e) -> { ((io.github.bulixengine.web.HTMLDialogElement) e).showModal(); p.frames(); p.id("in").focus(); },
                (p, e) -> p.key("Escape", 0));
        op("accesskey", "<button id=e accesskey=s>go</button>", (p, e) -> p.id("next").focus(), (p, e) -> p.key("s", KeyMods.ALT));
        op("要素を引く", "<div id=e draggable=true>drag</div>", (p, e) -> {
            p.id("sink").addEventListener("dragover", Event::preventDefault);
            p.id("sink").addEventListener("drop", Event::preventDefault);
        }, (p, e) -> drag(p, e, p.id("sink")));
        op("要素を落とす", "<div id=e>zone</div><div id=src draggable=true>drag</div>", (p, e) -> {
            e.addEventListener("dragover", Event::preventDefault);
            e.addEventListener("drop", Event::preventDefault);
        }, (p, e) -> drag(p, p.id("src"), e));

        change("別のビューへ移す", true, (p, e) -> p.d2.getElementById("z").appendChild(e));
        change("入れ物ごと別のビューへ移す", true, (p, e) -> { if (e.getParentNode() instanceof Element w) p.d2.getElementById("z").appendChild(w); });
        change("外す", true, (p, e) -> e.remove());
        change("外して戻す", true, (p, e) -> { Node up = e.getParentNode(), next = e.getNextSibling(); e.remove(); up.insertBefore(e, next); });
        change("別の form へ移す", true, (p, e) -> p.id("g").appendChild(e));
        change("フォーカスを移す", false, (p, e) -> p.id("next").focus());
        change("隠す", false, (p, e) -> e.setAttribute("style", "display:none"));
        change("無効にする", false, (p, e) -> { e.setAttribute("disabled", ""); e.setAttribute("contenteditable", "false"); });
        change("文書を替える", true, (p, e) -> p.view.load(NEXT));
        change("inert にする", false, (p, e) -> e.setAttribute("inert", ""));
    }

    private static void change(String name, boolean leaves, Act act) { CHANGES.add(new Change(name, leaves, act)); }

    private static void drag(Page p, Element from, Element to) {
        p.move(from, 8);
        p.button(MouseButton.LEFT, true);
        p.move(from, 14);
        p.move(to, 8);
        p.move(to, 12);
        p.button(MouseButton.LEFT, false);
    }

    /** 操作の途中で文書を替えた後の約束（替わるのは、次のフレームの始め）。 */
    @Nullable
    private static String brokenAfterLoad(Page p) {
        Document now = p.view.window().getDocument();
        if (now == p.d) return "文書が替わらない";
        if (!p.stale.isEmpty()) return "替えた後に、前の文書に届いた " + p.stale;
        String body = now.getBody().getInnerHTML();
        List<String> seen = new ArrayList<>();
        for (String type : TYPES) now.addEventListener(type, e -> seen.add(type + "@" + idOf(e)), true);
        p.view.input().dispatch(HostInput.pointerMove(20, 370));
        p.button(MouseButton.LEFT, true);
        p.button(MouseButton.LEFT, false);
        p.frames();
        if (!now.getBody().getInnerHTML().equals(body) || !body.contains("value=\"new\"")) return "新しい文書が変わった " + body;
        return seen.containsAll(List.of("pointerdown@ok", "pointerup@ok", "click@ok")) ? null : "次の押下 " + seen;
    }

    /** 1 つの組を行い、破れた約束を返す（守っていれば null）。 */
    @Nullable
    private static String broken(Op op, String at, Change change) {
        try (Page p = new Page(op.html)) {
            HTMLElement e = p.id("e");
            op.before.on(p, e);
            p.frames();
            String[] moved = {null};
            int[] from = {0};
            boolean[] pressed = {false};
            p.events.clear();
            String type = at.substring(0, at.indexOf('@')), target = at.substring(type.length() + 1);
            io.github.bulixengine.web.EventListener once = ev -> {
                if (moved[0] != null || !idOf(ev).equals(target)) return;
                moved[0] = "";
                pressed[0] = p.events.stream().anyMatch(s -> s.startsWith("pointerdown")) && p.events.stream().noneMatch(s -> s.startsWith("click"));
                change.act.on(p, e);
                p.foreign.clear();
                from[0] = p.events.size();
                moved[0] = type.equals("click") && !e.isConnected() ? "" : away(p, e); // 外したときの click の動作は、外した要素に効く（Chrome と同じ）
            };
            p.d.addEventListener(type, once, true);
            try {
                op.act.on(p, e);
                p.frames();
            } catch (Throwable x) {
                return "例外 " + x;
            }
            if (moved[0] == null) return "変化が起きなかった";
            if (!p.errors.isEmpty()) return "例外 " + p.errors.getFirst();
            if (!p.foreign.isEmpty()) return "別のビューに届いた " + p.foreign;
            if (change.name.equals("文書を替える")) return brokenAfterLoad(p);
            if (!moved[0].isEmpty() && !away(p, e).equals(moved[0])) return "出て行った中身が変わった " + moved[0] + " → " + away(p, e);
            List<String> after = p.events.subList(from[0], p.events.size());
            if (change.leaves && pressed[0] && op.name.endsWith("押す") && !op.name.startsWith("続けて") && after.stream().anyMatch(s -> s.equals("click@e"))) return "離れた要素に click " + after;
            if (op.html.contains("DRAFT") && !op.name.endsWith("Backspace") && !kept(p.allText(e))) return "文字が消えた " + p.allText(e);
            if (p.d.getActiveElement() instanceof Node n && !p.d.contains(n)) return "フォーカスが文書の外";
            if (p.d.getSelection().getAnchorNode() instanceof Node n && !p.d.contains(n)) return "選択が文書の外";
            // 次の操作
            p.events.clear();
            if (p.d.querySelector("dialog[open]") == null) {
                p.click(p.id("ok"));
                p.frames();
                List<String> next = p.events.stream().filter(s -> s.matches("(pointerdown|mousedown|pointerup|mouseup|click)@.*")).toList();
                if (!next.equals(List.of("pointerdown@ok", "mousedown@ok", "pointerup@ok", "mouseup@ok", "click@ok"))) return "次の押下 " + next;
            }
            return null;
        }
    }

    /** 頁を離れた中身: 別のビューの全てと、外したままの要素 {@code e}。 */
    private static String away(Page p, HTMLElement e) { return p.d2.getBody().getInnerHTML() + (e.isConnected() ? "" : " " + e.getOuterHTML()); }

    /** 書いてあった文字が、並びのまま（間に打った文字が入るのはよい）どこかに残っているか。 */
    private static boolean kept(String all) { return KEPT.matcher(all).find(); }

    private static final Pattern KEPT = Pattern.compile(String.join("(x|KA|PASTE|next|\\s)*", "DRAFT".split("")));

    @Test
    void aChangeInsideAnyHandlerStaysInItsOwnView() {
        TreeMap<String, List<String>> wrong = new TreeMap<>();
        int count = 0;
        for (Op op : OPS) {
            Set<String> seen;
            try (Page p = new Page(op.html)) {
                op.before.on(p, p.id("e"));
                p.frames();
                p.events.clear();
                op.act.on(p, p.id("e"));
                p.frames();
                seen = new LinkedHashSet<>(p.events);
                assertEquals(List.of(), p.errors, op.name);
            }
            assertTrue(!seen.isEmpty(), op.name + ": イベントが無い");
            for (String at : seen) {
                for (Change change : CHANGES) {
                    count++;
                    String why = broken(op, at, change);
                    if (why != null) wrong.computeIfAbsent(op.name + " / " + change.name, k -> new ArrayList<>()).add(at + ": " + why);
                }
            }
        }
        StringBuilder out = new StringBuilder();
        wrong.forEach((k, v) -> out.append("\n").append(k).append("\n    ").append(String.join("\n    ", v)));
        assertEquals("", out.toString(), wrong.values().stream().mapToInt(List::size).sum() + " / " + count);
    }
}

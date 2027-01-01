package io.github.bulixengine.whole_page.handler_interference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.Text;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.form.HTMLFormElement;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.HTMLTextAreaElement;
import io.github.bulixengine.api.html.HTMLDialogElement;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.Clipboard;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Nullable;

/**
 * 操作の途中で頁のコードが頁を変える、全ての組み合わせの土台（BX-390・BX-391）: 操作 × その操作で起きるイベントの全て（先に何もしないで 1 度行い、起きた種類と的を
 * 集める）× その受け手の中での変化 {@link #CHANGES}。どの組でも守る約束を {@link #run} が確かめる。操作か変化を足せば、組み合わせは自動で増える。操作は入口ごとの
 * 試験が持つ: 利用者のポインタとキー（{@link HandlerChangeMatrixTest}・{@link EditingChangeMatrixTest}）、頁のコードが呼ぶ公開 API（{@link ScriptedChangeMatrixTest}）。
 *
 * <ul>
 *   <li>別のビューへ移した要素には、続きのイベントも既定の動作も届かない。別のビューの値・フォーカス・開いた popover は変わらず、打った文字は元の欄に入る。</li>
 *   <li>押している間に文書を離れた要素に {@code click} は起きない（すぐ戻しても。Chrome と同じ）。</li>
 *   <li>利用者の書いた文字はどこかに残る。例外は出ない（受け手の投げた例外は報告され、操作は続く）。</li>
 *   <li>同じ送信・リセット・クリックを 2 度行わない。止まらない再帰も無い。</li>
 *   <li>終わった後のフォーカスと選択は文書の中を指し、次の操作も、同じ操作のやり直しも、いつもどおり動く（途中の印が残らない）。</li>
 *   <li>文書を替えたら、前の文書へも新しい文書へも続きは届かず、次の操作は新しい文書で動く。</li>
 * </ul>
 */
final class HandlerMatrix {
    private HandlerMatrix() { }

    private static final List<String> TYPES = List.of("pointerover", "pointerenter", "mouseover", "mouseenter", "pointermove", "mousemove", "pointerout", "pointerleave", "mouseout",
            "mouseleave", "pointerdown", "mousedown", "pointerup", "mouseup", "pointercancel", "click", "dblclick", "contextmenu", "auxclick", "wheel", "scroll", "keydown", "keyup",
            "beforeinput", "input", "change", "select", "selectionchange", "compositionstart", "compositionupdate", "compositionend", "focusin", "focus", "focusout", "blur", "submit",
            "formdata", "reset", "invalid", "toggle", "beforetoggle", "cancel", "close", "dragstart", "drag", "dragenter", "dragover", "dragleave", "drop", "dragend", "copy", "cut", "paste");

    /** 頁 1 枚と、移す先の別のビュー。 */
    static final class Page implements AutoCloseable {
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
                    + "<div id=sink contenteditable>sink</div><button id=ok type=button>ok</button><dialog id=dlg><input id=da></dialog>");
            other = open("<form id=z><input id=mine value=INITIAL></form><div id=menu popover>menu</div>");
            d = view.window().getDocument();
            d2 = other.window().getDocument();
            view.input().setClipboard(new Clipboard() {
                @Override public String get() { return clipboard.toString(); }
                @Override public void set(String text) { clipboard.setLength(0); clipboard.append(text); }
            });
            mine().setValue("OTHER");
            mine().focus();
            ((HTMLElement) d2.getElementById("menu")).showPopover();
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

        /** 今、受け手の中か（フレームは頁のコードの中からは進められない）。 */
        private boolean handling;

        void frames() {
            if (handling) return;
            view.frame(t += 60, true);
            other.frame(t, true);
        }

        HTMLElement id(String id) { return (HTMLElement) d.getElementById(id); }

        HTMLInputElement mine() { return (HTMLInputElement) d2.getElementById("mine"); }

        /** 別のビューのフォーカスのある欄（{@link #mine} のはず）へ 1 文字打って、入ったか。 */
        boolean typesInOther() {
            other.input().dispatch(HostInput.text("q"));
            other.frame(t += 60, true);
            return d2.getActiveElement() == mine() && mine().getValue().replace("q", "").equals("OTHER") && mine().getValue().length() == 6;
        }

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

    static String idOf(Event e) { return e.getTarget() instanceof Element el ? el.getId() : "#"; }

    private static String text(Node n) {
        StringBuilder out = new StringBuilder();
        if (n instanceof HTMLInputElement i) out.append(i.getValue());
        else if (n instanceof HTMLTextAreaElement a) return a.getValue();
        else if (n instanceof Text s) out.append(s.getData());
        for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) out.append(text(c));
        return out.toString();
    }

    static final String FIELD = "<input id=e name=e value=DRAFT>", AREA = "<textarea id=e name=e>DRAFT</textarea>", HOST = "<div id=e contenteditable>DRAFT</div>";

    interface Act { void on(Page p, HTMLElement e); }

    /**
     * 操作: 要素 {@code e} のある頁で、{@code before} をしてから、{@code act} を行う（間のイベントだけを数える）。{@code scripted} は頁のコードが呼ぶ公開 API の操作で、
     * 何度行っても同じことが起きる。
     */
    record Op(String name, String html, Act before, Act act, boolean scripted) { }

    /**
     * 受け手の中での変化。{@code leaves} は要素 {@code e} が（戻るとしても）文書を離れる。{@code settles} は、変化の後も同じ操作をやり直せる（要素の置き場所も
     * 使えるかも変わらない）。{@code starts} は、変化そのものが別の操作を行う（イベントの数が増える）。
     */
    record Change(String name, boolean leaves, boolean settles, boolean starts, Handler act) { }

    /** 変化の中身。{@code again} は、今の操作をもう 1 度始める。 */
    interface Handler { void on(Page p, HTMLElement e, Event ev, Runnable again); }

    private static final String THROWN = "thrown by the page";
    private static final List<Change> CHANGES = new ArrayList<>();

    /** 1 つの操作で 2 度は起きないイベント。 */
    private static final Set<String> ONCE = Set.of("click", "submit", "formdata", "reset", "input", "change", "cancel", "close", "invalid");

    /** 文書を替える変化（{@link View#load}）の頁。 */
    private static final String NEXT = "<!DOCTYPE html><style>*{margin:0}</style><body><input value=new><button id=ok style='position:fixed;left:0;top:360px;width:60px;height:30px'>ok</button>";

    static {
        leaves("別のビューへ移す", (p, e, ev, again) -> p.d2.getElementById("z").appendChild(e));
        leaves("入れ物ごと別のビューへ移す", (p, e, ev, again) -> { if (e.getParentNode() instanceof Element w) p.d2.getElementById("z").appendChild(w); });
        leaves("form ごと別のビューへ移す", (p, e, ev, again) -> p.d2.getBody().appendChild(p.id("f")));
        leaves("別のビューへ移して戻す", (p, e, ev, again) -> {
            Node up = e.getParentNode(), next = e.getNextSibling();
            p.d2.getElementById("z").appendChild(e);
            up.insertBefore(e, next);
        });
        leaves("外す", (p, e, ev, again) -> e.remove());
        leaves("外して戻す", (p, e, ev, again) -> {
            Node up = e.getParentNode(), next = e.getNextSibling();
            e.remove();
            up.insertBefore(e, next);
        });
        leaves("別の form へ移す", (p, e, ev, again) -> p.id("g").appendChild(e));
        leaves("文書を替える", (p, e, ev, again) -> p.view.load(NEXT));
        changes("持ち主の form を替える", (p, e, ev, again) -> e.setAttribute("form", "g"));
        changes("隠す", (p, e, ev, again) -> e.setAttribute("style", "display:none"));
        changes("無効にする", (p, e, ev, again) -> { e.setAttribute("disabled", ""); e.setAttribute("contenteditable", "false"); });
        changes("inert にする", (p, e, ev, again) -> e.setAttribute("inert", ""));
        changes("読むだけにする", (p, e, ev, again) -> e.setAttribute("readonly", ""));
        CHANGES.add(new Change("フォーカスを移す", false, true, false, (p, e, ev, again) -> p.id("next").focus()));
        CHANGES.add(new Change("選択を変える", false, true, false, (p, e, ev, again) -> {
            p.d.getSelection().selectAllChildren(p.id("sink"));
            ((HTMLInputElement) p.id("next")).setSelectionRange(1, 2);
        }));
        CHANGES.add(new Change("止める", false, true, false, (p, e, ev, again) -> ev.preventDefault()));
        CHANGES.add(new Change("投げる", false, true, false, (p, e, ev, again) -> { throw new IllegalStateException(THROWN); }));
        CHANGES.add(new Change("同じ操作をまた始める", false, true, true, (p, e, ev, again) -> again.run()));
        CHANGES.add(new Change("別の操作をする", false, true, true, (p, e, ev, again) -> {
            p.id("ok").click();
            ((HTMLFormElement) p.id("g")).requestSubmit();
            ((HTMLFormElement) p.id("g")).reset();
        }));
        CHANGES.add(new Change("dialog を開いて閉じる", false, true, true, (p, e, ev, again) -> {
            HTMLDialogElement open = (HTMLDialogElement) p.d.querySelector("dialog[open]"), dlg = open != null ? open : (HTMLDialogElement) p.id("dlg");
            if (open == null) dlg.showModal();
            dlg.close();
        }));
    }

    private static void leaves(String name, Handler act) { CHANGES.add(new Change(name, true, false, false, act)); }

    private static void changes(String name, Handler act) { CHANGES.add(new Change(name, false, false, false, act)); }

    static void drag(Page p, Element from, Element to) {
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

    /** 1 つの組を行い、破れた約束を返す（守っていれば null）。{@code usual} は、変化が無いときに起きるイベント。 */
    @Nullable
    private static String broken(Op op, List<String> usual, String at, Change change) {
        try (Page p = new Page(op.html)) {
            HTMLElement e = p.id("e");
            op.before.on(p, e);
            p.frames();
            String[] moved = {null};
            int[] from = {0};
            boolean[] pressed = {false};
            p.events.clear();
            p.foreign.clear();
            String type = at.substring(0, at.indexOf('@')), target = at.substring(type.length() + 1);
            io.github.bulixengine.api.event.EventListener once = ev -> {
                if (moved[0] != null || !idOf(ev).equals(target)) return;
                moved[0] = "";
                pressed[0] = p.events.stream().anyMatch(s -> s.startsWith("pointerdown")) && p.events.stream().noneMatch(s -> s.startsWith("click"));
                p.handling = true;
                try {
                    change.act.on(p, e, ev, () -> op.act.on(p, e));
                } finally {
                    p.handling = false;
                    p.foreign.clear();
                    from[0] = p.events.size();
                    moved[0] = type.equals("click") && !e.isConnected() ? "" : away(op, p, e); // 外したときの click の動作は、外した要素に効く（Chrome と同じ）
                }
            };
            p.d.addEventListener(type, once, true);
            try {
                op.act.on(p, e);
                p.frames();
            } catch (Throwable x) {
                return "例外 " + x;
            }
            if (moved[0] == null) return "変化が起きなかった";
            if (change.name.equals("投げる") && p.errors.size() == 1 && p.errors.getFirst().contains(THROWN)) p.errors.clear();
            if (!p.errors.isEmpty()) return "例外 " + p.errors.getFirst();
            if (!p.foreign.isEmpty()) return "別のビューに届いた " + p.foreign;
            if (!p.typesInOther()) return "別のビューの欄に打てない " + p.d2.getActiveElement().getId() + " " + p.d2.getBody().getInnerHTML();
            if (!p.d2.getElementById("menu").matches(":popover-open")) return "別のビューの popover が閉じた";
            p.mine().setValue("OTHER");
            if (change.name.equals("文書を替える")) return brokenAfterLoad(p);
            if (!moved[0].isEmpty() && !away(op, p, e).equals(moved[0])) return "出て行った中身が変わった " + moved[0] + " → " + away(op, p, e);
            List<String> after = p.events.subList(from[0], p.events.size());
            if (change.leaves && pressed[0] && op.name.endsWith("押す") && !op.name.startsWith("続けて") && after.stream().anyMatch(s -> s.equals("click@e"))) return "離れた要素に click " + after;
            if (!change.starts) {
                for (String one : ONCE) if (count(p.events, one) > Math.max(1, count(usual, one))) return "余分に行った " + one + " " + p.events;
            }
            if (op.html.contains("DRAFT") && !op.name.endsWith("Backspace") && !kept(p.allText(e))) return "文字が消えた " + p.allText(e);
            if (p.d.getActiveElement() instanceof Node n && !p.d.contains(n)) return "フォーカスが文書の外";
            if (p.d.getSelection().getAnchorNode() instanceof Node n && !p.d.contains(n)) return "選択が文書の外";
            if (op.scripted && change.settles) { // 同じ操作のやり直し
                op.before.on(p, e);
                p.frames();
                p.events.clear();
                op.act.on(p, e);
                p.frames();
                List<String> again = p.events.stream().filter(HandlerMatrix::isOnce).toList();
                if (!again.equals(usual.stream().filter(HandlerMatrix::isOnce).toList())) return "やり直し " + again;
            }
            p.events.clear(); // 次の操作
            if (p.d.querySelector("dialog[open]") == null) {
                p.click(p.id("ok"));
                p.frames();
                List<String> next = p.events.stream().filter(s -> s.matches("(pointerdown|mousedown|pointerup|mouseup|click)@.*")).toList();
                if (!next.equals(List.of("pointerdown@ok", "mousedown@ok", "pointerup@ok", "mouseup@ok", "click@ok"))) return "次の押下 " + next;
            }
            return null;
        }
    }

    private static long count(List<String> events, String type) { return events.stream().filter(s -> s.startsWith(type + "@")).count(); }

    private static boolean isOnce(String event) { return ONCE.contains(event.substring(0, event.indexOf('@'))); }

    /** 頁を離れた中身: 別のビューの全てと、利用者の操作なら、外したままの要素 {@code e}（頁のコードの操作は、外した要素にも効く。Chrome と同じ）。 */
    private static String away(Op op, Page p, HTMLElement e) { return p.d2.getBody().getInnerHTML() + "/" + p.d2.getActiveElement().getId() + (op.scripted || e.isConnected() ? "" : " " + e.getOuterHTML()); }

    /** 書いてあった文字が、並びのまま（間に打った文字が入るのはよい）どこかに残っているか。 */
    private static boolean kept(String all) { return KEPT.matcher(all).find(); }

    private static final Pattern KEPT = Pattern.compile(String.join("(x|KA|PASTE|next|\\s)*", "DRAFT".split("")));

    /** 全ての組を行い、破れた約束をまとめて落とす。 */
    static void run(List<Op> ops) {
        TreeMap<String, List<String>> wrong = new TreeMap<>();
        int count = 0;
        for (Op op : ops) {
            List<String> seen;
            try (Page p = new Page(op.html)) {
                op.before.on(p, p.id("e"));
                p.frames();
                p.events.clear();
                op.act.on(p, p.id("e"));
                p.frames();
                seen = List.copyOf(p.events);
                assertEquals(List.of(), p.errors, op.name);
            }
            assertTrue(!seen.isEmpty(), op.name + ": イベントが無い");
            for (String at : new LinkedHashSet<>(seen)) {
                for (Change change : CHANGES) {
                    count++;
                    String why = broken(op, seen, at, change);
                    if (why != null) wrong.computeIfAbsent(op.name + " / " + change.name, k -> new ArrayList<>()).add(at + ": " + why);
                }
            }
        }
        StringBuilder out = new StringBuilder();
        wrong.forEach((k, v) -> out.append("\n").append(k).append("\n    ").append(String.join("\n    ", v)));
        assertEquals("", out.toString(), wrong.values().stream().mapToInt(List::size).sum() + " / " + count);
    }
}

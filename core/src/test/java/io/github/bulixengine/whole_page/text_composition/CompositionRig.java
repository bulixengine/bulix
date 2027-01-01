package io.github.bulixengine.whole_page.text_composition;

import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.FIELD;
import static io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.HOST;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.whole_page.text_composition.InterruptedCompositionTest.Page;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.event.CompositionEvent;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.HTMLTextAreaElement;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.selection.Selection;
import io.github.bulixengine.api.dom.Text;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/** 変換を、公開の入力と DOM で動かし、写し（{@link CompositionModel}）と 1 手ずつ照らす台（BX-393）。 */
final class CompositionRig implements AutoCloseable {
    final Page p;
    final boolean field;
    CompositionModel model;
    final StringBuilder steps = new StringBuilder();
    /** 次に {@code type} のイベントが届いた時に 1 度だけ行う、頁の変更。 */
    String type;
    private Consumer<CompositionRig> act;
    /** 受け手の中か（描かない）と、組の間の片付けの途中か（照らさない）。 */
    private boolean inside, idle;

    CompositionRig(String target) {
        p = new Page(target, FIELD);
        field = !target.equals(HOST);
        for (String t : List.of("compositionstart", "compositionupdate", "compositionend", "beforeinput", "input")) {
            p.a.addEventListener(t, e -> {
                if (idle) return;
                boolean was = inside;
                inside = true;
                try {
                    model.event(t + (e instanceof CompositionEvent c ? "(" + c.getData() + ")" : ""));
                    if (!t.equals(type)) return;
                    type = null;
                    act.accept(this);
                } catch (IllegalStateException | IndexOutOfBoundsException x) {
                    model.wrong.add(t + " の中で " + x);
                } finally {
                    inside = was;
                }
            });
        }
    }

    /** 中身と選択を始めの形に戻す。 */
    void reset(String value, int from, int to) {
        type = null;
        idle = true;
        p.b.focus();
        p.view.input().dispatch(HostInput.compositionStart()); // 前の組の変換の残りを、よそで終わらせる
        p.view.input().dispatch(HostInput.compositionEnd(""));
        ((HTMLInputElement) p.b).setValue("DRAFT");
        CompositionOwnershipTest.set(p.a, value);
        p.select(p.a, from, to);
        p.frame();
        idle = false;
        model = new CompositionModel(field, value, from, to);
        steps.setLength(0);
        steps.append(value).append(' ').append(from).append('-').append(to);
    }

    void frame() {
        if (!inside) p.frame();
    }

    void at(String type, Consumer<CompositionRig> act) {
        this.type = type;
        this.act = act;
    }

    private void note(String s) {
        steps.append(" | ").append(s);
    }

    String value() { return Page.text(p.a); }

    // ---- 利用者の入力 ----

    private void input(String name, Runnable expect, HostInput event) {
        note(name);
        expect.run();
        p.view.input().dispatch(event);
        model.finish();
        check();
    }

    void start() { input("start", model::start, HostInput.compositionStart()); }

    void update(String s, int cursor) { input("update " + s + ":" + cursor, () -> model.update(s, cursor), HostInput.compositionUpdate(s, cursor)); }

    void end(String s) { input("end " + s, () -> model.end(s), HostInput.compositionEnd(s)); }

    void type(String s) { input("type " + s, () -> model.type(s), HostInput.text(s)); }

    void erase() {
        if (model.canErase()) input("Backspace", () -> model.edit(""), HostInput.keyDown("Backspace", "Backspace", 0));
    }

    /** 別の欄へ移って、戻る。 */
    void leave() {
        note("leave");
        List<Object> outer = List.copyOf(model.todo); // 受け手の中なら、外の入力の続きは、この後
        model.todo.clear();
        model.leave();
        p.b.focus();
        model.finish();
        model.todo.addAll(outer);
        p.a.focus();
    }

    // ---- 頁の変更（{@code act} の中からも呼べる） ----

    private void page(String name, Runnable change) {
        note("[" + name + "]");
        change.run();
        sync();
    }

    /** 実際の選択を写しへ。 */
    void sync() {
        if (!field) {
            String[] at = p.selected().split("-");
            Selection s = p.document().getSelection();
            model.sync(Integer.parseInt(at[0]), Integer.parseInt(at[1]), s.isCollapsed() && !(s.getFocusNode() instanceof Text));
            return;
        }
        int from = p.a instanceof HTMLInputElement i ? i.getSelectionStart() : ((HTMLTextAreaElement) p.a).getSelectionStart();
        int to = p.a instanceof HTMLInputElement i ? i.getSelectionEnd() : ((HTMLTextAreaElement) p.a).getSelectionEnd();
        boolean back = "backward".equals(p.a instanceof HTMLInputElement i ? i.getSelectionDirection() : ((HTMLTextAreaElement) p.a).getSelectionDirection());
        model.sync(back ? to : from, back ? from : to, false);
    }

    /** {@code from}〜{@code to} を {@code s} に替える（編集の根では、1 つの文字の節の中だけ）。 */
    void replace(int from, int to, String s) {
        if (inPair(from) || inPair(to)) return;
        String was = value().substring(from, to);
        if (field) {
            boolean same = from < to && was.equals(s);
            page("setRangeText " + from + "," + to + " " + s, () -> {
                if (p.a instanceof HTMLInputElement i) i.setRangeText(s, from, to, "preserve");
                else ((HTMLTextAreaElement) p.a).setRangeText(s, from, to, "preserve");
                model.replace(from, to, s, same && model.wider(from, to, 0, value().length()));
            });
            return;
        }
        Spot at = spot(from);
        if (at == null) {
            page("append " + s, () -> {
                tidy(s);
                p.a.appendChild(p.document().createTextNode(s));
                model.replace(from, from, s, false);
            });
            return;
        }
        int till = Math.min(to, at.start + at.node.getLength());
        boolean same = from < till && value().substring(from, till).equals(s);
        page("replaceData " + from + "," + till + " " + s, () -> {
            int a = at.start, b = a + at.node.getLength();
            tidy(s);
            at.node.replaceData(from - a, till - from, s);
            model.replace(from, till, s, same && model.wider(from, till, a, b));
        });
    }

    /** 空の編集の根の {@code <br>} は、文字を入れる頁が外す（残すと改行になる。写しは 1 行だけを見る）。 */
    private void tidy(String s) {
        Node br = p.a.getFirstChild();
        if (!s.isEmpty() && br != null && br.getNodeName().equals("BR") && value().isEmpty()) br.getParentNode().removeChild(br);
    }

    void select(int from, int to) {
        page("select " + from + "-" + to, () -> {
            if (p.a instanceof HTMLInputElement i) i.setSelectionRange(Math.min(from, to), Math.max(from, to), from <= to ? "forward" : "backward");
            else if (p.a instanceof HTMLTextAreaElement t) t.setSelectionRange(Math.min(from, to), Math.max(from, to), from <= to ? "forward" : "backward");
            else {
                Spot a = spot(from), b = spot(to);
                if (a != null && b != null) p.document().getSelection().setBaseAndExtent(a.node, from - a.start, b.node, to - b.start);
            }
        });
    }

    void set(String s) {
        page("set " + s, () -> {
            CompositionOwnershipTest.set(p.a, s);
            model.set(s);
        });
    }

    void redraw() {
        if (field) return;
        page("redraw", () -> {
            p.a.setInnerHTML(p.a.getInnerHTML());
            model.set(model.value());
        });
    }

    /** {@code at} が、サロゲートの対の間か。 */
    private boolean inPair(int at) {
        String s = value();
        return at > 0 && at < s.length() && Character.isSurrogatePair(s.charAt(at - 1), s.charAt(at));
    }

    void split(int at) {
        if (inPair(at)) return;
        Spot s = field ? null : spot(at);
        if (s != null && at > s.start) page("split " + at, () -> s.node.splitText(at - s.start));
    }

    void wrap(int at) {
        Spot s = field ? null : spot(at);
        if (s == null) return;
        page("wrap " + at, () -> {
            Node b = p.document().createElement("b"), parent = s.node.getParentNode();
            parent.insertBefore(b, s.node);
            b.appendChild(s.node);
        });
    }

    void merge(int at) {
        Spot s = field ? null : spot(at);
        if (s == null || !(s.node.getNextSibling() instanceof Text next)) return;
        int y = s.start + s.node.getLength(), z = y + next.getLength();
        page("merge " + s.start + "," + y + "," + z, () -> {
            s.node.appendData(next.getData());
            next.remove();
            model.merge(s.start, y, z);
        });
    }

    void reinsert() {
        page("reinsert", () -> {
            Node next = p.a.getNextSibling();
            p.a.remove();
            p.document().getBody().insertBefore(p.a, next);
            model.removed();
            p.a.focus();
        });
    }

    /** 文字の節と、その始めの位置。 */
    record Spot(Text node, int start) { }

    /** 位置 {@code at} の後ろの文字のある節（無ければ最後の節。文字の節が無ければ null）。 */
    Spot spot(int at) {
        Spot last = null;
        int n = 0;
        for (Text t : texts(p.a, new ArrayList<>())) {
            last = new Spot(t, n);
            n += t.getLength();
            if (at < n) return last;
        }
        return last;
    }

    private static List<Text> texts(Node in, List<Text> out) {
        for (Node c = in.getFirstChild(); c != null; c = c.getNextSibling()) {
            if (c instanceof Text t) out.add(t);
            else texts(c, out);
        }
        return out;
    }

    // ---- 照らす ----

    void check() {
        sameAs("文字", model.value(), value());
        CompositionModel m = model;
        int anchor = m.anchor, focus = m.focus;
        sync();
        sameAs("選択", anchor + "-" + focus, m.anchor + "-" + m.focus);
        sameAs("変換中", m.composing(), p.composing());
        sameAs("イベント", List.of(), m.wrong);
        sameAs("よその欄", "DRAFT", Page.text(p.b));
    }

    private void sameAs(String what, Object want, Object got) {
        if (!want.equals(got)) throw new Broken(what + ": " + want + " のはずが " + got);
    }

    @Override
    public void close() {
        p.close();
    }

    private static final class Broken extends RuntimeException {
        Broken(String s) {
            super(s);
        }
    }

    /** 破れた組を集める。 */
    static final class Report {
        private final StringBuilder all = new StringBuilder();
        private final Map<String, Integer> kinds = new TreeMap<>();
        private int count, broken;

        void run(String name, CompositionRig rig, Runnable steps) {
            count++;
            try {
                steps.run();
            } catch (Broken | IllegalStateException | IndexOutOfBoundsException e) {
                kinds.merge(e.getMessage().replaceAll("[0-9]+", "#"), 1, Integer::sum);
                if (broken++ < 25) all.append('\n').append(name).append(": ").append(rig.steps).append("\n    ").append(e.getMessage());
            }
        }

        void done(int least) {
            assertEquals("", all.toString(), broken + " / " + count);
            assertEquals(true, count >= least, "組の数 " + count);
        }
    }
}

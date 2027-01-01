package io.github.bulixengine.chrome_comparison.input_and_editing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.form.HTMLFormElement;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.html.HTMLDialogElement;
import io.github.bulixengine.api.html.HTMLElement;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * 頁のコードから始めた操作（{@code click()}・{@code dispatchEvent}・ラベル・送信・リセット・検証・フォーカス・{@code showModal}）の途中で、受け手が頁を変えたときの続きを、
 * 実機の Chrome の表（{@code chrome_comparison/activation/chrome-handlers.txt}。{@code scripts/chrome-recordings/handler-reentrance.mjs}）と突き合わせる（BX-391）。操作と変化の書き方は道具と同じ。
 * わざと違える所は {@link #DIFFERENT} に理由を書く。別のビューへ移す変化は Chrome に無いので、{@code HandlerChangeMatrixTest} が確かめる。
 */
class HandlerReentranceChromeParityTest {
    private static final Path TABLE = Path.of("core/src/test/resources/chrome_comparison/activation/chrome-handlers.txt");
    private static final List<String> TYPES = List.of("click", "input", "change", "submit", "formdata", "reset", "invalid", "focus", "blur");
    private static final String PAGE = "<form id=f><input id=a name=a value=A><input id=x type=checkbox><label id=l for=x>label</label><button id=go name=go>go</button>"
            + "<button id=undo type=reset>undo</button></form><form id=g></form><input id=s><input id=n><button id=b type=button>b</button>"
            + "<dialog id=dlg><input id=in><input id=af autofocus></dialog>";

    /** わざと違える組（行の始めに一致する正規表現）と理由。 */
    private static final Map<String, String> DIFFERENT = new LinkedHashMap<>();

    static {
        DIFFERENT.put("\\S+ (focus|click|input|change)@(a|af|x) (moveForm|putBack|remove|toG)", "フォーカスのある要素を文書から外したとき、blur を送らない（DOM の仕様どおり。Chrome は送る）");
        DIFFERENT.put("\\S+ \\S+ inert", "inert にした所のフォーカスは、その場で外れる（Chrome は次の描画の更新で外す。終わりの状態は同じ）");
        DIFFERENT.put("dlg\\.showModal\\S* \\S+ closeDialog", "dialog を閉じても、開く前にフォーカスのあった要素へ戻さない（計画書 §1.4 の制限）");
        DIFFERENT.put("f\\.requestSubmit/invalid invalid@a (formAttr|remove|toG)", "始めに満たさない部品があれば、受け手がそれを form から出しても送らない（HTML §4.10.21.3 の手順どおり。Chrome は送る）");
        DIFFERENT.put("\\S+ click@x (resetF|disable)", "チェックの切り替えは、click の受け手が終わってから行う（Chrome は受け手の前に切り替え、止められたら戻す。計画書 §1.4 の制限）");
    }

    /** 頁 1 枚。 */
    private static final class Page implements AutoCloseable {
        final List<String> errors = new ArrayList<>();
        final View view = BulixEngine.html("<!DOCTYPE html><body>" + PAGE).size(400, 300).manualTime().onError(r -> errors.add(r.toString())).build();
        final Document d = view.window().getDocument();
        final Map<String, HTMLElement> el = new HashMap<>();

        Page() {
            for (Node n : d.querySelectorAll("[id]")) el.put(((Element) n).getId(), (HTMLElement) n);
            view.frame(0, true);
        }

        HTMLElement get(String id) { return el.get(id); }

        HTMLInputElement input(String id) { return (HTMLInputElement) el.get(id); }

        HTMLFormElement form() { return (HTMLFormElement) el.get("f"); }

        HTMLDialogElement dialog() { return (HTMLDialogElement) el.get("dlg"); }

        void click(String id) { get(id).dispatchEvent(io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent.click(0, 0, 0)); }

        @Override public void close() { view.close(); }
    }

    private interface Act { void on(Page p); }

    private interface Change { void on(Page p, HTMLElement star, Event ev, Runnable again); }

    private record Op(String star, Act before, Act act) { }

    private static final Map<String, Op> OPS = new HashMap<>();
    private static final Map<String, Change> CHANGES = new HashMap<>();

    static {
        Act nothing = p -> { }, typed = p -> p.input("a").setValue("typed"), fromS = p -> p.get("s").focus(), invalid = p -> {
            p.input("a").setAttribute("required", "");
            p.input("a").setValue("");
        };
        OPS.put("go.click", new Op("go", nothing, p -> p.get("go").click()));
        OPS.put("go.dispatch", new Op("go", nothing, p -> p.click("go")));
        OPS.put("undo.click", new Op("undo", typed, p -> p.get("undo").click()));
        OPS.put("x.click", new Op("x", nothing, p -> p.get("x").click()));
        OPS.put("x.dispatch", new Op("x", nothing, p -> p.click("x")));
        OPS.put("l.click", new Op("l", nothing, p -> p.get("l").click()));
        OPS.put("l.click/x", new Op("x", nothing, p -> p.get("l").click()));
        OPS.put("f.requestSubmit", new Op("f", nothing, p -> p.form().requestSubmit()));
        OPS.put("f.requestSubmit(go)", new Op("go", nothing, p -> p.form().requestSubmit(p.get("go"))));
        OPS.put("f.requestSubmit/invalid", new Op("a", invalid, p -> p.form().requestSubmit()));
        OPS.put("f.reportValidity", new Op("a", invalid, p -> p.form().reportValidity()));
        OPS.put("f.reset", new Op("f", typed, p -> p.form().reset()));
        OPS.put("a.focus", new Op("a", fromS, p -> p.get("a").focus()));
        OPS.put("s.blur", new Op("s", fromS, p -> p.get("s").blur()));
        OPS.put("dlg.showModal", new Op("dlg", fromS, p -> p.dialog().showModal()));
        OPS.put("dlg.showModal/af", new Op("af", fromS, p -> p.dialog().showModal()));

        CHANGES.put("prevent", (p, e, ev, again) -> ev.preventDefault());
        CHANGES.put("throw", (p, e, ev, again) -> { throw new IllegalStateException("page"); });
        CHANGES.put("remove", (p, e, ev, again) -> e.remove());
        CHANGES.put("putBack", (p, e, ev, again) -> {
            Node up = e.getParentNode(), next = e.getNextSibling();
            e.remove();
            up.insertBefore(e, next);
        });
        CHANGES.put("toG", (p, e, ev, again) -> { if (e != p.form()) p.get("g").appendChild(e); });
        CHANGES.put("moveForm", (p, e, ev, again) -> p.d.getBody().appendChild(p.form()));
        CHANGES.put("formAttr", (p, e, ev, again) -> e.setAttribute("form", "g"));
        CHANGES.put("disable", (p, e, ev, again) -> { if (e instanceof HTMLInputElement || e.getTagName().equalsIgnoreCase("button")) e.setAttribute("disabled", ""); });
        CHANGES.put("readonly", (p, e, ev, again) -> e.setAttribute("readonly", ""));
        CHANGES.put("inert", (p, e, ev, again) -> e.setAttribute("inert", ""));
        CHANGES.put("focusN", (p, e, ev, again) -> p.get("n").focus());
        CHANGES.put("again", (p, e, ev, again) -> again.run());
        CHANGES.put("clickB", (p, e, ev, again) -> p.get("b").click());
        CHANGES.put("resetF", (p, e, ev, again) -> p.form().reset());
        CHANGES.put("submitF", (p, e, ev, again) -> p.form().requestSubmit());
        CHANGES.put("openDialog", (p, e, ev, again) -> { if (!p.dialog().hasAttribute("open")) p.dialog().showModal(); });
        CHANGES.put("closeDialog", (p, e, ev, again) -> p.dialog().close());
        CHANGES.put("redispatch", (p, e, ev, again) -> p.get("b").dispatchEvent(ev));
    }

    /** 1 つの組の結果（書き方は道具と同じ）。 */
    private static String run(String opName, String at, String change) {
        Op op = OPS.get(opName);
        try (Page p = new Page()) {
            op.before.on(p);
            List<String> log = new ArrayList<>();
            boolean[] changed = {false};
            for (HTMLElement e : p.el.values()) {
                for (String type : TYPES) {
                    e.addEventListener(type, ev -> {
                        if (ev.getTarget() != e) return;
                        String name = type + "@" + e.getId();
                        log.add(name);
                        if (changed[0] || !name.equals(at)) return;
                        changed[0] = true;
                        CHANGES.get(change).on(p, p.get(op.star), ev, () -> op.act.on(p));
                    });
                }
            }
            op.act.on(p);
            Element now = p.d.getActiveElement();
            boolean expected = change.equals("throw") || change.equals("redispatch");
            if (p.errors.size() != (expected ? 1 : 0)) return "例外 " + p.errors;
            return String.join(" ", log) + " | " + p.input("a").getValue() + " " + (p.input("x").isChecked() ? "on" : "off") + " "
                    + (p.dialog().hasAttribute("open") ? "open" : "closed") + " " + (now == null || now.getId().isEmpty() ? "-" : now.getId());
        }
    }

    @Test
    void everyChangeInsideAHandlerActsLikeChrome() throws IOException {
        TreeMap<String, List<String>> wrong = new TreeMap<>();
        Map<String, Integer> used = new HashMap<>();
        int rows = 0, bad = 0;
        for (String line : Files.readAllLines(TABLE)) {
            int arrow = line.indexOf(" => ");
            if (line.startsWith("#") || arrow < 0) continue;
            rows++;
            String key = line.substring(0, arrow), want = line.substring(arrow + 4);
            String[] k = key.split(" ");
            String got = k.length == 1 ? run(k[0], "", "none") : run(k[0], k[1], k[2]);
            String known = DIFFERENT.keySet().stream().filter(key::matches).findFirst().orElse(null);
            if (got.equals(want)) continue;
            if (known != null) {
                used.merge(known, 1, Integer::sum);
                continue;
            }
            bad++;
            wrong.computeIfAbsent(k[0] + (k.length == 1 ? "" : " " + k[2]), x -> new ArrayList<>()).add(key + "\n      Chrome " + want + "\n      今     " + got);
        }
        assertTrue(rows >= 700, "表の件数が少ない: " + rows);
        StringBuilder out = new StringBuilder();
        wrong.forEach((name, list) -> out.append("\n").append(name).append("\n    ").append(String.join("\n    ", list)));
        assertEquals("", out.toString(), bad + " / " + rows);
        assertEquals(DIFFERENT.keySet(), used.keySet(), "もう違わない組の理由は消す");
    }
}

package io.github.bulixengine.whole_page.user_input;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.CharacterData;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.event.EventListener;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.HTMLTextAreaElement;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.selection.Range;
import io.github.bulixengine.api.selection.Selection;
import io.github.bulixengine.api.transfer.InputEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 編集の試験の頁 1 枚: 5 種の編集の対象を同じ書き方で読み書きし、編集のイベントを記録する（{@code EditHistoryTest}・{@link DraggedTextTest}）。 */
public final class EditPage implements AutoCloseable {
    /** 編集の対象: 編集の根 2 つ・平文だけの編集の根・1 行の欄・複数行の欄。 */
    public static final String[] TARGETS = {"host", "other", "plain", "line", "area"};
    /** 書き込めなくする方法（編集の根では {@code readonly} も {@code disabled} も、{@code contenteditable=false}）。 */
    public static final String[] LOCKS = {"readonly", "disabled", "remove"};

    public final View view;
    public final Document document;
    private final Map<String, HTMLElement> elements = new HashMap<>();
    private final List<String> log = new ArrayList<>();
    private String stopped = "";

    /** どの対象の中身も {@code abcd}。 */
    public EditPage() {
        this("abcd", "abcd", "abcd", "abcd", "abcd");
    }

    /** 中身は {@link #TARGETS} の順。 */
    EditPage(String... texts) {
        view = BulixEngine.html("<!DOCTYPE html><style>*{margin:0;border:0;padding:0;font:16px sans-serif} body>*{display:block;width:200px;height:24px}</style><body>"
                + String.format("<div id=host contenteditable>%s</div><div id=other contenteditable>%s</div><div id=plain contenteditable=plaintext-only>%s</div>"
                + "<input id=line value=%s><textarea id=area>%s</textarea>", (Object[]) texts)).size(400, 300).manualTime().build();
        document = view.window().getDocument();
        view.frame(0, true);
        for (String type : new String[] {"beforeinput", "input"}) {
            document.addEventListener(type, e -> {
                log.add(type + ":" + ((InputEvent) e).getInputType() + "@" + ((Element) e.getTarget()).getId());
                if (type.equals("beforeinput") && ((InputEvent) e).getInputType().equals(stopped)) e.preventDefault();
            });
        }
    }

    /** 要素（外した後も同じもの）。 */
    public HTMLElement element(String id) {
        return elements.computeIfAbsent(id, k -> (HTMLElement) document.getElementById(k));
    }

    /** これから、この種類の {@code beforeinput} を止める。 */
    public void stop(String inputType) {
        stopped = inputType;
    }

    /** 前に読んでからの {@code beforeinput} と {@code input}。 */
    public String fired() {
        String s = String.join(" ", log);
        log.clear();
        return s;
    }

    /** {@code from} から {@code to} への移動を取り消した（やり直した）ときのイベント。 */
    public static String travelled(String type, String from, String to) {
        return "beforeinput:" + type + "@" + from + " input:" + type + "@" + from + (from.equals(to) ? "" : " input:" + type + "@" + to);
    }

    public void select(String id, int from, int to) {
        element(id).focus();
        range(id, from, to);
    }

    /** フォーカスを動かさずに選ぶ。 */
    public void range(String id, int from, int to) {
        switch (element(id)) {
            case HTMLInputElement i -> i.setSelectionRange(from, to);
            case HTMLTextAreaElement a -> a.setSelectionRange(from, to);
            case HTMLElement e -> document.getSelection().setBaseAndExtent(e.getFirstChild(), from, e.getFirstChild(), to);
        }
    }

    public String text(String id) {
        return switch (element(id)) {
            case HTMLInputElement i -> i.getValue();
            case HTMLTextAreaElement a -> a.getValue();
            case HTMLElement e -> e.getTextContent().replace('\u00A0', ' ');
        };
    }

    /** スクリプトが中身を替える（編集の根なら、同じ文字の節の文字を）。 */
    public void replace(String id, String text) {
        switch (element(id)) {
            case HTMLInputElement i -> i.setValue(text);
            case HTMLTextAreaElement a -> a.setValue(text);
            case HTMLElement e -> ((CharacterData) e.getFirstChild()).setData(text);
        }
    }

    /** 頁が中身を組み直す: 編集の根なら同じ中身の新しい節に、欄なら同じ値を入れ直す。 */
    public void rerender(String id) {
        switch (element(id)) {
            case HTMLInputElement i -> i.setValue(i.getValue());
            case HTMLTextAreaElement a -> a.setValue(a.getValue());
            case HTMLElement e -> e.setInnerHTML(e.getInnerHTML());
        }
    }

    /** 頁が、同じ文字の節（欄なら値）の始めに {@code s} を足す。 */
    public void prepend(String id, String s) {
        switch (element(id)) {
            case HTMLInputElement i -> i.setRangeText(s, 0, 0);
            case HTMLTextAreaElement a -> a.setRangeText(s, 0, 0);
            case HTMLElement e -> ((CharacterData) e.getFirstChild()).insertData(0, s);
        }
    }

    /** 次の、この種類の編集のイベント（{@code input:deleteByDrag} ほか）で 1 度だけ {@code action} を行う。 */
    public void when(String event, Runnable action) {
        String type = event.split(":")[0], input = event.substring(event.indexOf(':') + 1);
        document.addEventListener(type, new EventListener() {
            @Override
            public void handleEvent(Event e) {
                if (!((InputEvent) e).getInputType().equals(input)) return;
                document.removeEventListener(type, this);
                action.run();
            }
        });
    }

    /** 書き込めなくする（{@link #LOCKS}）。 */
    public void lock(String id, String how) {
        HTMLElement e = element(id);
        if (how.equals("remove")) e.remove();
        else if (e instanceof HTMLInputElement || e instanceof HTMLTextAreaElement) e.setAttribute(how, "");
        else e.setAttribute("contenteditable", "false");
    }

    /** また書き込めるようにする。 */
    public void free(String id) {
        HTMLElement e = element(id);
        if (!e.isConnected()) document.getBody().appendChild(e);
        e.removeAttribute("readonly");
        e.removeAttribute("disabled");
        if (!(e instanceof HTMLInputElement || e instanceof HTMLTextAreaElement)) e.setAttribute("contenteditable", id.equals("plain") ? "plaintext-only" : "true");
    }

    /** フォーカスのある欄と、その選択の範囲（文字の数）。 */
    public String selected() {
        HTMLElement at = (HTMLElement) document.getActiveElement();
        return at.getId() + " " + switch (at) {
            case HTMLInputElement i -> i.getSelectionStart() + "-" + i.getSelectionEnd();
            case HTMLTextAreaElement a -> a.getSelectionStart() + "-" + a.getSelectionEnd();
            case HTMLElement e -> {
                Selection s = document.getSelection();
                Range before = document.createRange();
                before.setStart(e, 0);
                before.setEnd(s.getAnchorNode(), s.getAnchorOffset());
                int from = before.toString().length();
                before.setEnd(s.getFocusNode(), s.getFocusOffset());
                yield from + "-" + before.toString().length();
            }
        };
    }

    public void type(String s) {
        view.input().dispatch(HostInput.text(s));
    }

    /** 押して離す。修飾キーも離すまで。 */
    public void key(String key, int mods) {
        String code = key.length() == 1 ? "Key" + key.toUpperCase(Locale.ROOT) : key;
        view.input().dispatch(HostInput.keyDown(key, code, mods));
        view.input().dispatch(HostInput.keyUp(key, code, mods));
        if (mods != 0) view.input().dispatch(HostInput.keyUp("Control", "ControlLeft", 0));
    }

    /** 選択の上を押して、{@code to} の右の端へ引いて落とす。 */
    public void drag(String from, String to, int mods) {
        boolean inside = from.equals(to) && selected().endsWith(" 0-4"); // 全部を選んでいれば、選択の中へ
        drag(from, to, inside ? 16 : 180, mods, () -> { });
    }

    /** 選択の上を押して、{@code to} の左から {@code x} の所へ引き、離す前に {@code during} を行って落とす。 */
    public void drag(String from, String to, double x, int mods, Runnable during) {
        view.frame(16, true);
        DOMRect caret = view.input().edit().orElseThrow().caret(), box = element(to).getBoundingClientRect();
        fired();
        view.input().dispatch(HostInput.pointerMove(caret.getX() - 4, caret.getY() + caret.getHeight() / 2));
        view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
        if (mods != 0) view.input().dispatch(HostInput.keyDown("Control", "ControlLeft", KeyMods.CONTROL));
        for (double at : new double[] {x - 14, x - 7, x}) view.input().dispatch(HostInput.pointerMove(box.getX() + Math.max(1, at), box.getY() + 12));
        during.run();
        view.input().dispatch(HostInput.pointerMove(box.getX() + x, box.getY() + 12));
        view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
        if (mods != 0) view.input().dispatch(HostInput.keyUp("Control", "ControlLeft", 0));
    }

    @Override
    public void close() {
        view.close();
    }
}

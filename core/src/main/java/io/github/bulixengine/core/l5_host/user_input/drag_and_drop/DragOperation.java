package io.github.bulixengine.core.l5_host.user_input.drag_and_drop;

import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor.Taken;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreDataTransfer;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreDragEvent;
import io.github.bulixengine.core.l2_document.dom.event_objects.DragDataStore;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.PointerSample;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.api.dom.Document;
import org.jetbrains.annotations.Nullable;

/**
 * 1 回のドラッグ＆ドロップ（HTML §6.11.5）: 運ぶデータ・元・今の的（current target element）・今の効果（current drag operation）と、ドラッグのイベントの配送。
 * ビューの中で引き始めたもの（{@link DragController}）も、外から来たもの（{@link ExternalDragBridge}）も、始まるたびに 1 つ作り、終われば捨てる。
 *
 * <p>イベントの受け手は、途中でドラッグを終わらせることも、文書を替えることもできる。だから配送の前に自分の状態を書き終え、後で読み直す。</p>
 */
final class DragOperation {
    private final EngineView view;
    private final DragTextEdit text;
    /** 始まった時の文書。ビューが次の文書へ替わったら、そちらの要素には何も送らない。 */
    private final Document document;
    private final EventScope events;
    private final DragDataStore data;
    /** 引いた要素（ビューの外から来たなら null）と、それが編集の対象なら引いた選択。 */
    @Nullable
    private final HtmlNode source;
    @Nullable
    private final Taken picked;
    @Nullable
    private HtmlNode target;
    private String effect = "none";
    /** 直近の点（イベントの座標）。 */
    private double x, y;

    DragOperation(EngineView view, DragTextEdit text, DragDataStore data, @Nullable HtmlNode source, @Nullable Taken picked) {
        this.view = view;
        this.text = text;
        this.document = view.domDocument();
        this.events = view.inputState().events;
        this.data = data;
        this.source = source;
        this.picked = picked;
    }

    DragDataStore data() { return data; }

    String effect() { return effect; }

    double x() { return x; }

    double y() { return y; }

    /** 始まった時の文書が、まだビューの今の文書か。 */
    boolean isHere() { return view.domDocument() == document; }

    /** 引いた要素（ビューの外から来たか、始まった時の文書から出ていれば null）。 */
    @Nullable
    private HtmlNode sourceHere() { return source != null && document.contains(source) ? source : null; }

    DragSnapshot snapshot() {
        return new DragSnapshot(true, sourceHere(), data.typesList(), effect, data.effectAllowed(), DragSnapshot.cursorFor(effect));
    }

    // ---- 引いた側 ----

    /** 押した点で {@code dragstart} を送る（ここだけ、受け手がデータを書ける）。始めてよいか。 */
    boolean start(double pressX, double pressY) {
        x = pressX;
        y = pressY;
        boolean starts = !send("dragstart", source, null, "none", DragDataStore.Mode.READ_WRITE).isDefaultPrevented() && events.owns(source);
        data.setMode(DragDataStore.Mode.PROTECTED);
        return starts;
    }

    /** 点 {@code (x, y)} で {@code drag} を送る。続けてよいか。 */
    boolean drag(double x, double y) {
        this.x = x;
        this.y = y;
        return !send("drag", source, null, "none").isDefaultPrevented();
    }

    /** 行った効果を {@code dragend} で知らせる。 */
    void end(String done) {
        HtmlNode from = sourceHere();
        if (from != null) send("dragend", from, null, done);
    }

    // ---- 落とす側 ----

    /** 外から点 {@code (x, y)} へ入ってきた。 */
    void enter(double x, double y) {
        this.x = x;
        this.y = y;
        target = hit();
        effect = target == null ? "none" : ask("dragenter");
    }

    /**
     * 点 {@code (x, y)} の上へ来た（動かなくても、一定の間ごとに呼ぶ）。{@code dragenter} が止められなくても点の下の要素を的に保つので、{@code dragover} だけを止める
     * 要素にも {@code dragover} と {@code drop} が届く（Blink と同じ）。
     */
    void over(double x, double y) {
        this.x = x;
        this.y = y;
        HtmlNode was = target, now = hit();
        if (now != was) {
            target = now;
            if (now != null) send("dragenter", now, was, offered());
            if (was != null) send("dragleave", was, now, "none");
        }
        effect = target == null ? "none" : ask("dragover");
    }

    /** 的から出た（ポインタがビューを出たか、やめた）。 */
    void leave() {
        HtmlNode was = target;
        target = null;
        effect = "none";
        if (was != null) send("dragleave", was, null, "none");
    }

    /** 今の的へ落とす。行った効果を返す（受け入れる的が無ければ {@code none}）。 */
    String drop(double x, double y) {
        this.x = x;
        this.y = y;
        HtmlNode to = target;
        String does = effect;
        if (to == null || does.equals("none")) {
            leave();
            return "none";
        }
        DragTextEdit.Aim aim = text.aim(to, x, y, picked);
        CoreDragEvent ev = send("drop", to, null, does, DragDataStore.Mode.READ_ONLY);
        if (ev.isDefaultPrevented()) return ev.getDataTransfer().getDropEffect();
        return aim == null ? "none" : text.drop(aim, data, does, picked);
    }

    /** 今の的へ {@code dragenter} か {@code dragover} を送り、受け入れる効果を返す: 止めた受け手の選んだものか、止められなければ文字の編集の既定。 */
    private String ask(String type) {
        HtmlNode to = target;
        CoreDragEvent ev = send(type, to, null, offered());
        if (!events.shows(to)) return "none";
        if (!ev.isDefaultPrevented()) return text.effect(to, x, y, data, picked);
        String asked = ev.getDataTransfer().getDropEffect();
        return DragDataStore.isEffectAllowed(data.effectAllowed(), asked) ? asked : "none";
    }

    /** 受け手に始めに示す効果。 */
    private String offered() {
        PointerSample p = view.inputState().pointer.current();
        return DragDataStore.initialDropEffect(data.effectAllowed(), p.ctrl(), p.shift(), p.alt());
    }

    private CoreDragEvent send(String type, HtmlNode to, @Nullable HtmlNode related, String dropEffect) {
        return send(type, to, related, dropEffect, DragDataStore.Mode.PROTECTED);
    }

    private CoreDragEvent send(String type, HtmlNode to, @Nullable HtmlNode related, String dropEffect, DragDataStore.Mode mode) {
        data.setMode(mode);
        PointerSample p = view.inputState().pointer.current();
        CoreDataTransfer dt = new CoreDataTransfer(data, document instanceof HtmlDocument doc ? doc.window()::queueMicrotask : null, dropEffect);
        CoreDragEvent ev = CoreDragEvent.trusted(type, x, y, 0, type.equals("drop") || type.equals("dragend") ? 0 : 1,
                p.ctrl(), p.shift(), p.alt(), p.meta(), related, dt);
        switch (type) {
            case "dragstart", "drag", "dragend" -> events.tell(to, ev); // 引いている要素は、木から外れていてもよい（並べ替える頁がある）
            default -> events.send(to, ev);
        }
        dt.disassociate();
        return ev;
    }

    /** 今の点の下の要素（描いた所でなければ body か文書の根）。 */
    @Nullable
    private HtmlNode hit() {
        if (!isHere()) return null;
        SceneHit hit = view.hitTest(x, y);
        HtmlNode n = view.target(hit); // 文字は持つ要素へ上ってある
        if (n != null && !view.interactionState().isInert(n)) return n;
        if (!(document instanceof HtmlDocument doc)) return null;
        return doc.getBody() instanceof HtmlNode body ? body : doc.getDocumentElement() instanceof HtmlNode root ? root : null;
    }
}

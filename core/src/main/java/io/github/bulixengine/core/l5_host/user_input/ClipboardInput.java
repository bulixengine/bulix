package io.github.bulixengine.core.l5_host.user_input;

import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.ClipboardContents;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputFocus;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.Keys;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor;
import io.github.bulixengine.core.l5_host.user_input.text_editing.TextEditController;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreClipboardEvent;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreDataTransfer;
import io.github.bulixengine.core.l2_document.dom.event_objects.DragDataStore;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.HtmlSelection;
import io.github.bulixengine.platform.window.KeyCodes;
import org.jetbrains.annotations.Nullable;

/**
 * 利用者のコピー・切り取り・貼り付け（Clipboard API and events。BX-376）: 頁へイベントを 1 つ送り、止められなければ既定の動作を行う。
 *
 * <ul>
 *   <li>受け手はフォーカスも選択も替えられるので、既定の動作は、送り終わった後の、今のフォーカスと選択に行う（Chrome と同じ。{@code chrome-clipboard.txt}）。</li>
 *   <li>コピーは、文字の欄ではその選択、ほかでは文書の選択（編集できない文字も）。切り取りと貼り付けは、書き込める編集の対象だけ。</li>
 *   <li>パスワードの欄からは何も出さない（イベントも起きない。貼り付けはできる）。</li>
 * </ul>
 */
public final class ClipboardInput {
    /** 操作（名前はイベントの種類）。 */
    public enum Operation {
        COPY, CUT, PASTE;

        final String type = name().toLowerCase(java.util.Locale.ROOT);
    }

    private final EngineView view;
    private final TextEditController edit;
    private final InputFocus focus;
    private final ClipboardContents contents;

    ClipboardInput(EngineView view, TextEditController edit, InputFocus focus, ClipboardContents contents) {
        this.view = view;
        this.edit = edit;
        this.focus = focus;
        this.contents = contents;
    }

    /** キーの表す操作（Ctrl か Cmd と C・X・V。ほかは null）。 */
    @Nullable
    static Operation of(int key, int mods) {
        if (!Keys.isCommand(mods)) return null;
        return switch (key) {
            case KeyCodes.C -> Operation.COPY;
            case KeyCodes.X -> Operation.CUT;
            case KeyCodes.V -> Operation.PASTE;
            default -> null;
        };
    }

    /** 操作を 1 回行う。{@code plain} なら文字だけを貼る。ビューが使ったか（頁が止めた・何かを写したか入れた・編集の対象にフォーカスがある）。 */
    public boolean run(Operation op, boolean plain) {
        HtmlNode focused = focus.focused();
        boolean editing = TextEditController.isEditableTarget(focused);
        if (!(view.rootNode() instanceof HtmlDocument document) || op != Operation.PASTE && isSecret(focused)) return editing;
        DragDataStore data = op == Operation.PASTE ? contents.read(plain) : new DragDataStore(DragDataStore.Mode.READ_WRITE);
        CoreDataTransfer transfer = new CoreDataTransfer(data, document.window()::queueMicrotask, "none");
        CoreClipboardEvent event = new CoreClipboardEvent(op.type, transfer);
        view.inputState().events.send(targetOf(document, focused), event);
        transfer.disassociate();
        if (event.isDefaultPrevented()) {
            if (op != Operation.PASTE && !data.entries().isEmpty()) contents.put(data);
            return true;
        }
        if (view.rootNode() != document) return editing;
        HtmlNode now = focus.focused(); // 受け手が移していれば、その先
        boolean done = op == Operation.PASTE ? paste(document, now, data) : copy(document, now, op == Operation.CUT);
        return done || editing;
    }

    /** イベントの的: 文字の欄の中なら欄、でなければ選択の始まりを含む要素。選択が無ければ、フォーカスのある要素か {@code body}（仕様の「focused node」）。 */
    @Nullable
    private static HtmlNode targetOf(HtmlDocument document, @Nullable HtmlNode focused) {
        if (TextEditController.isTextField(focused)) return focused;
        HtmlSelection selection = (HtmlSelection) document.getSelection();
        if (selection.getRangeCount() > 0) {
            for (HtmlNode n = DomSelectionNav.startPoint(selection).node(); n != null; n = n.parent()) if (n instanceof HtmlElement) return n;
        }
        if (focused != null) return focused;
        return document.getBody() instanceof HtmlNode body ? body : document;
    }

    /** 今の選択をクリップボードへ写し、{@code cut} なら写した物だけを消す。写したか。 */
    private boolean copy(HtmlDocument document, @Nullable HtmlNode now, boolean cut) {
        if (!cut && !TextEditController.isTextField(now)) { // 編集の根の外の選択も写せる
            String text = document.getSelection().toString().replace('\u00A0', ' ');
            if (text.isEmpty()) return false;
            contents.put(text);
            return true;
        }
        if (!TextEditController.isEditableTarget(now) || isSecret(now) || cut && !edit.writable(now)) return false;
        TargetEditor.Taken taken = edit.editor(now).take(now);
        if (taken == null) return false;
        contents.put(taken.text());
        if (cut) edit.cut(taken);
        return true;
    }

    private boolean paste(HtmlDocument document, @Nullable HtmlNode now, DragDataStore data) {
        String text = data.plainText();
        if (!TextEditController.isEditableTarget(now) || text == null || text.isEmpty()) return false;
        edit.paste(now, text, new CoreDataTransfer(data, document.window()::queueMicrotask, "none"));
        return true;
    }

    private static boolean isSecret(@Nullable HtmlNode node) {
        return node != null && node.definition().secret();
    }
}

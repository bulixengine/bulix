package io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditLines.Spot;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

/**
 * 中身を文書の流れに組む編集の対象（編集の根と {@code <textarea>}。BX-345 ⑳）の、今の平文とキャレットの場所を読む口。どちらも行はレイアウトが組んだものなので、
 * 同じ {@link EditText} と {@link EditLines} が答える。覚えるのは最後に読んだ対象 1 つの分だけで、フォーカスが離れたら捨てる。
 */
public final class EditReader {
    /** 最後に置いたキャレットの、境界点では表せない分（折り返しのどちらの行に立つか・上下の移動が目指す位置）。キャレットが動けば効かない。 */
    private record Kept(DomPoint at, Spot spot) { }

    private final EngineView view;
    /** 最後に読んだ平文（箱の同じ部分を次に使う）。 */
    @Nullable
    private EditText text;
    @Nullable
    private Kept kept;

    public EditReader(EngineView view) {
        this.view = view;
    }

    /** {@code target} がこの口で読む対象か。 */
    public static boolean reads(@Nullable HtmlNode target) {
        return target != null && (target.is(ElementRole.TEXTAREA) || EditableDom.isEditingHost(target));
    }

    /** フォーカスが対象から離れた: 覚えたものを捨てる。 */
    public void leave() {
        text = null;
        kept = null;
    }

    /** {@code target} の今の平文（未反映の変更があれば組んでから。描かれていなければ null）。 */
    @Nullable
    public EditText read(HtmlNode target) {
        view.queryFrame();
        return shown(target);
    }

    /** 状態の問いのための {@link #read}: 組むのは、対象の中か祖先に変更があるときだけ。 */
    @Nullable
    public EditText peek(HtmlNode target) {
        view.queryFrame(target);
        return shown(target);
    }

    /** {@code target} の、直近に組んだ平文。 */
    @Nullable
    public EditText shown(HtmlNode target) {
        BoxNode box = view.inputState().events.shows(target) ? view.boxOf(target) : null; // よその文書へ移った対象には触れない
        if (box == null || box.kind == BoxKind.NONE) return null;
        return text = EditText.of(box, text);
    }

    /** 境界点 {@code p} に立つキャレットの場所。 */
    public Spot spot(EditText now, DomPoint p) {
        int at = now.offsetOf(p);
        return kept != null && kept.at.equals(p) && kept.spot.at() == at ? kept.spot : new Spot(at);
    }

    /** 境界点 {@code p} へ置いたキャレットは、場所 {@code spot} に立つ。 */
    public void keep(DomPoint p, Spot spot) {
        kept = new Kept(p, spot);
    }
}

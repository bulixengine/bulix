package io.github.bulixengine.core.l5_host.input.edit;

import io.github.bulixengine.core.l5_host.input.edit.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.input.edit.EditLines.Spot;
import io.github.bulixengine.core.l5_host.view.EngineView;
import io.github.bulixengine.core.l2_document.box.value.BoxKind;
import io.github.bulixengine.core.l2_document.box.BoxNode;
import io.github.bulixengine.core.l2_document.dom.element.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node.EditableDom;
import io.github.bulixengine.core.l2_document.dom.node.HtmlNode;
import org.jetbrains.annotations.Nullable;

/**
 * 中身を文書の流れに組む編集の対象（編集の根と {@code <textarea>}。BX-345 ⑳）の、今の平文とキャレットの場所を読む口。どちらも行はレイアウトが組んだものなので、
 * 同じ {@link EditText} と {@link EditLines} が答える。覚えるのは最後に読んだ対象 1 つの分だけで、フォーカスが離れたら捨てる。
 */
final class EditReader {
    /** 最後に置いたキャレットの、境界点では表せない分（折り返しのどちらの行に立つか・上下の移動が目指す位置）。キャレットが動けば効かない。 */
    private record Kept(DomPoint at, Spot spot) { }

    private final EngineView view;
    /** 最後に読んだ平文（箱の同じ部分を次に使う）。 */
    @Nullable
    private EditText text;
    @Nullable
    private Kept kept;

    EditReader(EngineView view) {
        this.view = view;
    }

    /** {@code target} がこの口で読む対象か。 */
    static boolean reads(@Nullable HtmlNode target) {
        return target != null && (target.is(ElementRole.TEXTAREA) || EditableDom.isEditingHost(target));
    }

    /** フォーカスが対象から離れた: 覚えたものを捨てる。 */
    void leave() {
        text = null;
        kept = null;
    }

    /** {@code target} の今の平文（未反映の変更があれば組んでから。描かれていなければ null）。 */
    @Nullable
    EditText read(HtmlNode target) {
        view.queryFrame();
        return shown(target);
    }

    /** 状態の問いのための {@link #read}: 組むのは、対象の中か祖先に変更があるときだけ。 */
    @Nullable
    EditText peek(HtmlNode target) {
        view.queryFrame(target);
        return shown(target);
    }

    /** {@code target} の、直近に組んだ平文。 */
    @Nullable
    EditText shown(HtmlNode target) {
        BoxNode box = view.inputState().events.shows(target) ? view.boxOf(target) : null; // よその文書へ移った対象には触れない
        if (box == null || box.kind == BoxKind.NONE) return null;
        return text = EditText.of(box, text);
    }

    /** 境界点 {@code p} に立つキャレットの場所。 */
    Spot spot(EditText now, DomPoint p) {
        int at = now.offsetOf(p);
        return kept != null && kept.at.equals(p) && kept.spot.at() == at ? kept.spot : new Spot(at);
    }

    /** 境界点 {@code p} へ置いたキャレットは、場所 {@code spot} に立つ。 */
    void keep(DomPoint p, Spot spot) {
        kept = new Kept(p, spot);
    }
}

package io.github.bulixengine.common.input;

import io.github.bulixengine.core.dom.node.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * 窓の IME の変換の行き先（{@link InputRouter}。M6a-17）。変換 1 回は、始まりの知らせから終わりの知らせまで、始めた時の 1 つの対象のもの。更新や確定のたびに、今フォーカスの
 * ある欄を引き直さない（引き直すと、頁が途中でフォーカスや文書を替えたとき、別の欄の中身を前の変換が書き替える）。
 *
 * <p>寿命の違う 2 つを分けて持つ。IME が変換の途中かは窓の側の事実で、文書が替わっても続く（{@link InputDevice#converting}）。それを受けている対象は文書の物で、
 * 文書ごとに作り直すこの部品が持つ。途中なのに対象が無ければ、始めた対象はもう受けられない（フォーカスが離れた・文書から外れた・文書が替わった）。その変換の続きは、
 * 終わりの知らせか次の始まりまで、どこへも渡さない。</p>
 */
final class ImeInput {
    private final TextEditController edit;
    private final InputDevice device;
    /** 今、変換を始めたら受ける編集の対象（無ければ null）。 */
    private final Supplier<HtmlNode> typing;
    /** 今の変換を受けている対象。 */
    @Nullable
    private HtmlNode target;

    ImeInput(TextEditController edit, InputDevice device, Supplier<HtmlNode> typing) {
        this.edit = edit;
        this.device = device;
        this.typing = typing;
    }

    /** 今の対象に結ぶ。無ければ、変換はまだどこでも始まっていない。 */
    private boolean bind() {
        target = typing.get();
        return device.converting = target != null;
    }

    /** 変換の始まり。前の変換の終わりが来ていなければ、そこで終える。使ったか。 */
    boolean start() {
        leave();
        if (!bind()) return false;
        edit.compositionStart(target);
        return true;
    }

    /** 未確定の文字列の更新（始まりの知らせが無ければ、ここから始める）。使ったか。 */
    boolean update(String data, int cursor) {
        if (!device.converting && !bind()) return false;
        if (target != null) edit.compositionUpdate(target, data, cursor);
        return true;
    }

    /** 確定か取り消し（始まりの知らせが無ければ、未確定の文字を出さない IME の入れた文字）。使ったか。 */
    boolean end(String data) {
        if (!device.converting && !bind()) return false;
        HtmlNode at = target;
        target = null; // 受け手がフォーカスを移しても、2 度は終えない
        device.converting = false;
        if (at != null) edit.compositionEnd(at, data);
        return true;
    }

    /** フォーカスが対象から離れる（まだ離れていない）: 変換は、未確定の文字を確定してここで終わる（Chrome と同じ）。 */
    void leave() {
        HtmlNode at = target;
        target = null;
        if (at != null) edit.compositionEnd(at, null);
    }

    /** 部分木 {@code subtree} が文書から外れた: 中の対象の変換は続かない（対象の側の片付けは {@link TextEditController#removed}）。 */
    void removed(HtmlNode subtree) {
        if (subtree.contains(target)) target = null;
    }

    /** IME は変換の途中だが、受ける対象がもう無いか（窓は、IME の側の変換も終わらせる）。 */
    boolean stranded() {
        return device.converting && target == null;
    }
}

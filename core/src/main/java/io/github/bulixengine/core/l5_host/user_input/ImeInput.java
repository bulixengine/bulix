package io.github.bulixengine.core.l5_host.user_input;

import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputDevice;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputDevice.Converting;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l5_host.user_input.text_editing.TextEditController;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * 窓の IME の変換の行き先（{@link InputRouter}。BX-392・BX-394）。変換 1 回は、始まりの知らせから終わりの知らせまで、始めた時の 1 つの対象のもの。更新や確定のたびに、今
 * フォーカスのある欄を引き直さない（引き直すと、頁が途中でフォーカスや文書を替えたとき、別の欄の中身を前の変換が書き替える）。始まった時に編集の対象が無ければ、その変換は
 * このビューの物ではなく、後で欄がフォーカスを持っても、続きはどこにも入らない。
 *
 * <p>寿命の違う 2 つを分けて持つ。変換の途中かと、始まった時に受けたかは窓の側の事実で、文書が替わっても続く（{@link InputDevice#converting}）。それを受けている変換
 * {@code Composition} は文書の物で、文書ごとに作り直す {@link TextEditController} が持つ。途中なのに変換が無ければ、受ける対象はもう無い（始めから無い・フォーカスが
 * 離れた・文書から外れた・文書が替わった）。その続きは、終わりの知らせか次の始まりまで、どこへも渡さない。</p>
 */
final class ImeInput {
    private final TextEditController edit;
    private final InputDevice device;
    /** 今、変換を始めたら受ける編集の対象（無ければ null）。 */
    private final Supplier<HtmlNode> typing;

    ImeInput(TextEditController edit, InputDevice device, Supplier<HtmlNode> typing) {
        this.edit = edit;
        this.device = device;
        this.typing = typing;
    }

    /** 変換を受ける対象（無ければ null）。途中でなければ、今の対象でここから始まる。 */
    @Nullable
    private HtmlNode bind() {
        if (device.converting() != Converting.NONE) return edit.composing();
        HtmlNode at = typing.get();
        device.converting(at != null ? Converting.HERE : Converting.ELSEWHERE);
        return at;
    }

    /** 変換の始まり。前の変換の終わりが来ていなければ、そこで終える。使ったか。 */
    boolean start() {
        leave();
        device.converting(Converting.NONE);
        HtmlNode at = bind();
        if (at == null) return false;
        edit.compositionStart(at);
        return true;
    }

    /** 未確定の文字列の更新（始まりの知らせが無ければ、ここから始める）。使ったか（受けた対象が途中で無くなった変換の続きも、使って捨てる）。 */
    boolean update(@Nullable String data, int cursor) {
        HtmlNode at = bind();
        if (at != null) edit.compositionUpdate(at, data, cursor);
        return device.converting() == Converting.HERE;
    }

    /** 確定か取り消し（始まりの知らせが無ければ、未確定の文字を出さない IME の入れた文字。取り消す変換も無ければ、何もしない）。使ったか。 */
    boolean end(@Nullable String data) {
        String s = data != null ? data : "";
        if (device.converting() == Converting.NONE && s.isEmpty()) return false;
        HtmlNode at = bind();
        boolean here = device.converting() == Converting.HERE;
        device.converting(Converting.NONE);
        if (at != null) edit.compositionEnd(at, s);
        return here;
    }

    /** フォーカスが対象から離れる（まだ離れていない）: 変換は、未確定の文字を確定してここで終わる（Chrome と同じ）。 */
    void leave() {
        edit.compositionLeave();
    }

    /** IME は変換の途中だが、受ける対象が無いか（窓は、IME の側の変換も終わらせる）。 */
    boolean stranded() {
        return device.converting() != Converting.NONE && edit.composing() == null;
    }
}

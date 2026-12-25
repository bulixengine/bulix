package io.github.bulixengine.common.input;

import io.github.bulixengine.core.dom.node.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * 窓の IME の変換の行き先（{@link InputRouter}。M6a-17）。変換 1 回は、始まりの知らせから終わりの知らせまで、始めた時の 1 つの対象のもの。更新や確定のたびに、今フォーカスの
 * ある欄を引き直さない（引き直すと、頁が途中でフォーカスや文書を替えたとき、別の欄の中身を前の変換が書き替える）。
 *
 * <p>寿命の違う 2 つを分けて持つ。IME が変換の途中かは窓の側の事実で、文書が替わっても続く（{@link InputDevice#converting}）。それを受けている変換 {@link Composition} は
 * 文書の物で、文書ごとに作り直す {@link TextEditController} が持つ。途中なのに変換が無ければ、始めた対象はもう受けられない（フォーカスが離れた・文書から外れた・文書が
 * 替わった）。その続きは、終わりの知らせか次の始まりまで、どこへも渡さない。</p>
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

    /** 変換を受ける対象: 途中なら始めた対象（もう受けられなければ null）、でなければ今の対象で、ここから途中になる。 */
    @Nullable
    private HtmlNode bind() {
        if (device.converting) return edit.composing();
        HtmlNode at = typing.get();
        device.converting = at != null;
        return at;
    }

    /** 変換の始まり。前の変換の終わりが来ていなければ、そこで終える。使ったか。 */
    boolean start() {
        leave();
        device.converting = false;
        HtmlNode at = bind();
        if (at == null) return false;
        edit.compositionStart(at);
        return true;
    }

    /** 未確定の文字列の更新（始まりの知らせが無ければ、ここから始める）。使ったか。 */
    boolean update(@Nullable String data, int cursor) {
        HtmlNode at = bind();
        if (at != null) edit.compositionUpdate(at, data, cursor);
        return device.converting;
    }

    /** 確定か取り消し（始まりの知らせが無ければ、未確定の文字を出さない IME の入れた文字。取り消す変換も無ければ、何もしない）。使ったか。 */
    boolean end(@Nullable String data) {
        String s = data != null ? data : "";
        if (!device.converting && s.isEmpty()) return false;
        HtmlNode at = bind();
        if (!device.converting) return false;
        device.converting = false;
        if (at != null) edit.compositionEnd(at, s);
        return true;
    }

    /** フォーカスが対象から離れる（まだ離れていない）: 変換は、未確定の文字を確定してここで終わる（Chrome と同じ）。 */
    void leave() {
        edit.compositionLeave();
    }

    /** IME は変換の途中だが、受ける対象がもう無いか（窓は、IME の側の変換も終わらせる）。 */
    boolean stranded() {
        return device.converting && edit.composing() == null;
    }
}

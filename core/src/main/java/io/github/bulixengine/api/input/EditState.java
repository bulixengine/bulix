package io.github.bulixengine.api.input;

import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.frame.ElementHandle;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * フォーカスのある編集対象（テキスト欄・{@code contenteditable} の編集の根）の編集の状態（{@link ViewInput#edit}）。
 * 位置は欄の値（編集の根では根の中の平文）の UTF-16 の単位（DOM の {@code selectionStart}・{@code selectionEnd} と同じ）。
 *
 * @param element           欄または編集の根
 * @param selectionStart    選択の始め（選択が無ければキャレットの位置）
 * @param selectionEnd      選択の終わり
 * @param backward          選択の向きが後ろ向き（キャレットが始めの側。DOM の {@code selectionDirection} の {@code "backward"}）
 * @param composition       IME の未確定の文字列（変換中でなければ空）。改行は、欄や編集の根に入る形（{@code \n}。1 行の欄では空白）にそろえてある
 * @param compositionCursor 未確定の文字列の中のカーソル
 * @param caret             キャレット（変換中は未確定の文字列の始め）の矩形。描いたフレームの座標（CSS px）で、IME の候補窓をここへ置く
 * @param textBefore        選択の前の周辺の平文（IME の surrounding text 用。上限あり。{@code <input type="password">} では空）
 * @param textAfter         選択の後の周辺の平文（IME の surrounding text 用。上限あり。{@code <input type="password">} では空）
 */
@ApiStatus.AvailableSince("2.0")
public record EditState(ElementHandle element, int selectionStart, int selectionEnd, boolean backward, String composition,
        int compositionCursor, DOMRect caret, String textBefore, String textAfter) {
    public EditState {
        Objects.requireNonNull(element, "element");
        Objects.requireNonNull(composition, "composition");
        Objects.requireNonNull(caret, "caret");
        Objects.requireNonNull(textBefore, "textBefore");
        Objects.requireNonNull(textAfter, "textAfter");
        if (selectionStart < 0 || selectionEnd < selectionStart) throw new IllegalArgumentException("bad selection " + selectionStart + ".." + selectionEnd);
    }

    /** IME で変換中か。 */
    public boolean composing() {
        return !composition.isEmpty();
    }
}

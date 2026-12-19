package io.github.bulixengine.host;

import io.github.bulixengine.web.DOMRect;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * フォーカスのあるテキスト欄の編集の状態（{@link ViewInput#edit}）。位置は欄の値の UTF-16 の単位（DOM の {@code selectionStart}・
 * {@code selectionEnd} と同じ）。
 *
 * @param element           欄
 * @param selectionStart    選択の始め（選択が無ければキャレットの位置）
 * @param selectionEnd      選択の終わり
 * @param backward          選択の向きが後ろ向き（キャレットが始めの側。DOM の {@code selectionDirection} の {@code "backward"}）
 * @param composition       IME の未確定の文字列（変換中でなければ空）
 * @param compositionCursor 未確定の文字列の中のカーソル
 * @param caret             キャレット（変換中は未確定の文字列の始め）の矩形。描いたフレームの座標（CSS px）で、IME の候補窓をここへ置く
 */
@ApiStatus.AvailableSince("1.0")
public record EditState(ElementHandle element, int selectionStart, int selectionEnd, boolean backward, String composition,
        int compositionCursor, DOMRect caret) {
    public EditState {
        Objects.requireNonNull(element, "element");
        Objects.requireNonNull(composition, "composition");
        Objects.requireNonNull(caret, "caret");
        if (selectionStart < 0 || selectionEnd < selectionStart) throw new IllegalArgumentException("bad selection " + selectionStart + ".." + selectionEnd);
    }

    /** IME で変換中か。 */
    public boolean composing() {
        return !composition.isEmpty();
    }
}

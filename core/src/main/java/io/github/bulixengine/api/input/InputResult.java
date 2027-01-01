package io.github.bulixengine.api.input;

import org.jetbrains.annotations.ApiStatus;

/**
 * 入力 1 つを論理の側で処理した結果（{@link ViewInput#dispatch}）。既定動作の取り消しと、ホストへの消費の知らせを分けて持つ。
 *
 * @param defaultPrevented 文書のリスナーが既定動作を取り消した（{@code preventDefault}。キー・ボタン・ホイール・{@code beforeinput}）
 * @param consumed         ビューが入力を使った: 取り消された、既定動作が動いた（編集・フォーカスの移動・スクロール・押下・選択の一覧）、
 *                         ポインターが文書の描いた所の上にある、ポインターを捕捉している。ホストはゲームへ同じ入力を渡さない
 */
@ApiStatus.AvailableSince("2.0")
public record InputResult(boolean defaultPrevented, boolean consumed) {

    /** 使わなかった入力（閉じたビュー・文書の外のポインター・フォーカスの無いキー）。 */
    public static final InputResult IGNORED = new InputResult(false, false);
}

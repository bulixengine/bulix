package io.github.bulixengine.core.l2_document.dom.form_controls;

import io.github.bulixengine.api.form.FormData;

/** form が送り、リセットする部品（要素の種類ごとに違う所だけ。BX-388）。 */
public interface FormControl {
    /** 送る値を {@code data} へ足す（使える部品だけが呼ばれる。{@code submitter} は押した送信ボタンか。HTML §4.10.22.4）。 */
    void appendEntries(FormData data, boolean submitter);

    /** 初めの状態へ戻す（{@link ControlState} の記録。HTML の reset algorithm）。 */
    void resetState();
}

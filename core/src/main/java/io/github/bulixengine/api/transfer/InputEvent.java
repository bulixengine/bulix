package io.github.bulixengine.api.transfer;

import io.github.bulixengine.api.event.UIEvent;
import io.github.bulixengine.api.selection.StaticRange;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** Edits to editable content (beforeinput, input). W3C Input Events Level 2 §2 Interface InputEvent. */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface InputEvent extends UIEvent {

    @Nullable
    String getData();

    /**
     * 貼り付けたか落とした中身（{@code dataTransfer}。読むだけ）。書式を持てる編集の根（{@code contenteditable}）への {@code insertFromPaste} と {@code insertFromDrop}
     * だけが持ち、そのときの {@link #getData} は null。文字の欄と {@code contenteditable="plaintext-only"} では逆に、文字が {@link #getData} に入り、ここは null。
     */
    @Nullable
    DataTransfer getDataTransfer();

    boolean isComposing();

    String getInputType();

    /** 編集の対象の範囲（{@code beforeinput} のみ。{@code input} や対象外の入力では空）。 */
    List<StaticRange> getTargetRanges();
}

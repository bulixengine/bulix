package io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history;

/**
 * 編集の状態の写し（{@code EditState} と {@code InputFacts} へ渡す）。位置は文字の添字、{@code caret} は画面のキャレットの矩形、{@code textBefore}・
 * {@code textAfter} は選択の前後の、それぞれ {@link #AROUND} 文字まで（値を伏せる欄では空。BX-410）。
 */
public record EditSnapshot(int selectionStart, int selectionEnd, boolean backward, String composition, int compositionCursor, float[] caret,
                    String textBefore, String textAfter) {
    public static final int AROUND = 256;
}

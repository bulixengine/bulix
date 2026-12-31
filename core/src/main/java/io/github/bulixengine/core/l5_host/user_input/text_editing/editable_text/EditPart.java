package io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text;

/** 編集の平文の並びの 1 つ（BX-381）: 段落 {@link EditParagraph} か、段落と子のブロックを並べたブロック {@link EditBlock}。どちらも不変。 */
public interface EditPart {
    /** 平文の文字の数（中の段落の境目の改行を含む）。 */
    int length();
}

package io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

/**
 * IME の変換 1 回（BX-393）: 1 つの対象の、始まりから終わりまで続く 1 つの編集操作。続いている変換は {@code TextEditController} が 1 つだけ持ち、入力欄
 * （{@code FieldComposition}）と編集の根（{@code HostComposition}）の違いは中に閉じる。
 *
 * <p>約束は 1 つ: 変換が消してよいのは、始めた時に利用者が選んでいた物と、自分の入れた文字だけ。どちらも始めた時・入れた時に印を付け、変わるたびに動かして覚える
 * （{@link io.github.bulixengine.core.l2_document.dom.ranges_and_selection.TextMark}・{@code HostTaken}）。変わった後の文字列や今の選択から、後で当てることはしない。</p>
 *
 * <p>印は、どこにあるかしか言わない。同じ節のままでも、頁は中の文字・属性・値を書き替えられる。始めに選んでいた物を消す前には、消すと文書から無くなる物の中身
 * （{@code EditContent}）を、始めた時と比べる（BX-395）。</p>
 * <ul>
 *   <li>空にする・取り消す・対象を離れるのは、前の変換の後始末。自分の文字が分からなければ、頁の文章にも選択にも触れない。</li>
 *   <li>文字のある更新と確定は、利用者の新しい入力。行き先が無くなっていれば、今のキャレットへ、何も消さずに入れる。</li>
 *   <li>イベントを 1 つ送るたびに頁のコードが動く。送った後は、まだ自分が続いているか・書き込めるか・印が残っているかを、確かめ直してから変える。</li>
 * </ul>
 */
public interface Composition {
    HtmlNode target();

    /** 未確定の文字列（無ければ空）。対象の文字列の形（{@code TextEditing#lines}）で、頁へのイベントに載せる IME の文字列とは、改行の数え方が違うことがある。 */
    String text();

    /** 未確定の文字列 {@link #text} の中のキャレットの位置。 */
    int cursor();

    /** 未確定の文字のある所（欄なら入る所）の、対象の文字列（欄の値か、編集の根の平文）の中の範囲。文字が無いか、頁が替えてもう分からなければ null。 */
    int @Nullable [] place();

    /** 未確定の文字を対象の中に見せる（{@code standing} が偽なら外す）。文書に入れてあるか重ねて描くなら、何もしない。 */
    void show(boolean standing);

    /** 始まりを知らせる。 */
    void start();

    /** 未確定の文字列を、IME の文字列 {@code data} に替える。{@code cursor} は {@code data} の中のキャレットの位置。 */
    void update(String data, int cursor);

    /** 利用者が確定した（{@code data} が空なら取り消した）。呼ぶ時には、もう続いている変換ではない。 */
    void end(String data);

    /** 対象を離れる（フォーカスが移る・次の変換が始まる）: 未確定の文字のまま終える。呼ぶ時には、もう続いている変換ではない。 */
    void leave();

    /** 利用者のほかの編集（打鍵・貼り付け・削除・取り消しほか）が間に入る: ここまでの変更を、履歴の 1 つの操作にする。変換は続く。 */
    void pause();

    /** 間に入った編集が済んだ（頁のコードはまだ動いていない）: まだ文字を出していなければ、今の選択から始め直す。利用者が未確定の文字か入る所を消していれば、残りから続ける。 */
    void resume();
}

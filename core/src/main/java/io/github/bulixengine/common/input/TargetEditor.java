package io.github.bulixengine.common.input;

import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.OverlayOps;
import io.github.bulixengine.platform.window.Clipboard;
import org.jetbrains.annotations.Nullable;

/**
 * 編集の対象の 1 つの種類の編集（M6a-9）: 入力欄（{@link FieldEditor}。値の文字列の上）と、編集の根（{@link HostEditor}。平文の上）。
 *
 * <p>位置はどちらも文字の添字 1 つ。DOM の境界点・イベントの順・選択の持ち主の違いは実装の中に閉じるので、クリックの数え・点滅・取り消し
 * （{@code TextEditController}）とドラッグの移動（{@code DragTextEdit}）は、種類を分けない 1 つの手順になる。</p>
 */
interface TargetEditor {

    /** ドラッグの元の選択: 文字列と、元の編集の対象 {@code owner} での範囲。 */
    record SourceSelection(String text, HtmlNode owner, int from, int to) {
        boolean isEditableSource() {
            return to > from;
        }
    }

    /** 書き込める対象か。 */
    boolean writable(HtmlNode target);

    // ---- 編集（どれも {@code beforeinput} → 変更 → {@code input}。変わったか、使ったかを返す） ----

    /** 今の選択へ文字列 {@code s}（空でない）を打つ。 */
    boolean type(HtmlNode target, String s);

    /** 編集のキー（取り消しとやり直しのほか）を使う。 */
    boolean key(HtmlNode target, int key, int mods, Clipboard clipboard);

    /** 位置 {@code at} へ文字列を入れ、入れた文字を選ぶ（ドロップ）。 */
    boolean insert(HtmlNode target, int at, String s, String inputType);

    /** {@code [from, to)} を消す（移動の元）。 */
    boolean delete(HtmlNode target, int from, int to, String inputType);

    /** 文字の数。 */
    int length(HtmlNode target);

    // ---- IME ----

    void compositionStart(HtmlNode target);

    /** 未確定文字列を {@code data} に替える。{@code cursor} はその中のキャレットの位置。 */
    void compositionUpdate(HtmlNode target, @Nullable String data, int cursor);

    /** 変換を終える。{@code data} は確定した文字列（空なら取り消し、null なら今の未確定文字列）。 */
    void compositionEnd(HtmlNode target, @Nullable String data);

    // ---- ポインタ（画面の座標。CSS px） ----

    /** 点に最も近い位置（画面に無ければ -1）。 */
    int hit(HtmlNode target, double x, double y);

    /** 点を {@code count} 回続けて押した: キャレットを置く（2 回なら単語、3 回からは行を選ぶ）。置けたか。 */
    boolean press(HtmlNode target, double x, double y, int count);

    /** 押したまま点へ動いた: 選択を広げる。変わったか。 */
    boolean drag(HtmlNode target, double x, double y);

    /** 点の下にある、空でない選択（無ければ null）。 */
    @Nullable
    SourceSelection selectionAt(HtmlNode target, double x, double y);

    // ---- 取り消し・やり直し ----

    /** 今の選択。 */
    EditHistory.Selected selected(HtmlNode target);

    /** 取り消しかやり直しの前の {@code beforeinput} を送る（選択は動かさない）。行ってよいか。 */
    boolean allows(HtmlNode target, String inputType);

    /** 選択を {@code to} に戻す。 */
    void select(EditHistory.Selected to);

    /** 変更を戻したことを知らせる {@code input} を送る。 */
    void sendInput(HtmlNode target, String inputType);

    // ---- 描画と状態 ----

    /** フォーカスのある {@code target} の選択を用意し、キャレットを点滅させるかを返す。 */
    boolean focus(HtmlNode target);

    /** 選択・変換中の文字・キャレット（{@code caret} なら）を重ね描きに足す（{@code target} のある面の座標）。 */
    void overlay(OverlayOps out, HtmlNode target, boolean caret);

    /** キャレットの矩形 {x, y, w, h}（{@code target} のある面の座標。画面に無ければ null）。 */
    float @Nullable [] caret(HtmlNode target);

    /** 編集の状態の写し。{@code caret} は画面のキャレットの矩形。 */
    EditSnapshot snapshot(HtmlNode target, float[] caret);
}

package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.TextControls;
import io.github.bulixengine.core.paint.OverlayOps;
import org.jetbrains.annotations.Nullable;

/**
 * 編集の対象の 1 つの種類の編集（M6a-9）: 入力欄（{@link FieldEditor}。値の文字列の上）と、編集の根（{@link HostEditor}。平文の上）。
 *
 * <p>編集は、いつも今の選択に行う（打つ・貼る・切り取る・ドラッグで消す・落とす）。選択の正本は 1 つで（欄なら要素、編集の根なら文書）、呼び手は範囲を覚えない。DOM の
 * 境界点・イベントの順・選択の持ち主の違いは実装の中に閉じるので、クリックの数え・点滅・取り消し・クリップボード（{@code TextEditController}）とドラッグの移動
 * （{@code DragTextEdit}）は、種類を分けない 1 つの手順になる。</p>
 */
interface TargetEditor {

    /** 点から決めた、文字を入れる所。イベントの受け手が中身を変えるので、使う時に確かめる。 */
    interface Place {
        /** 決めた時のまま、文字を入れられる所か。 */
        boolean stands();

        /** 選択をここへ移す（畳む）。移せたか。 */
        boolean select();
    }

    /** 利用者の入力が今 書き替えてよい対象か: ビューの今の文書にある、編集の根か、{@code readonly}・{@code disabled} でない文字の欄。 */
    static boolean writable(EngineView view, HtmlNode target) {
        return target.isConnected() && target.getOwnerDocument() == view.domDocument()
                && (target.definition().textEntry() ? TextControls.isMutable(target) : EditableDom.isEditingHost(target));
    }

    // ---- 編集（どれも {@code beforeinput} → 変更 → {@code input}。変わったか、使ったかを返す） ----

    /** 今の選択へ文字列 {@code s}（空でない）を打つ。 */
    boolean type(HtmlNode target, String s);

    /** 編集のキー（取り消し・やり直しとクリップボードのほか）を使う。 */
    boolean key(HtmlNode target, int key, int mods);

    /** 今の選択を、外から来た文字列 {@code s} に替える（貼り付けとドロップ）。{@code select} なら、入れた文字を選んだままにする。 */
    boolean insert(HtmlNode target, String s, String inputType, boolean select);

    /**
     * 今の選択の文字が {@code only} のままなら、それを消す（切り取りとドラッグの元）。違えば、選んでいるのは渡した文字ではないので触らない（消さなければ null）。
     * キャレットは {@code goal}（同じ対象の中の置き場所。null なら消した所）へ移り、消した後の文字の上でのその置き場所を返す。
     */
    @Nullable
    Place delete(HtmlNode target, String only, String inputType, @Nullable Place goal);

    /** 今選んでいる文字（選んでいなければ空）。 */
    String selectedText(HtmlNode target);

    // ---- IME ----

    /** 変換の途中か。 */
    boolean composing(HtmlNode target);

    void compositionStart(HtmlNode target);

    /** 未確定文字列を {@code data} に替える。{@code cursor} はその中のキャレットの位置。 */
    void compositionUpdate(HtmlNode target, @Nullable String data, int cursor);

    /** 変換を終える。{@code data} は確定した文字列（空なら取り消し、null なら今の未確定文字列）。 */
    void compositionEnd(HtmlNode target, @Nullable String data);

    // ---- ポインタ（画面の座標。CSS px） ----

    /** 点に最も近い文字の位置（画面に無ければ -1）。 */
    int hit(HtmlNode target, double x, double y);

    /** 点が、今の空でない選択の上（端を含む）か。 */
    boolean covers(HtmlNode target, double x, double y);

    /** 点に最も近い置き場所（点の下に文字が無ければ終わり。中身を読めなければ null）。 */
    @Nullable
    Place placeAt(HtmlNode target, double x, double y);

    /** 点を {@code count} 回続けて押した: キャレットを置く（2 回なら単語、3 回からは行を選ぶ）。置けたか。 */
    boolean press(HtmlNode target, double x, double y, int count);

    /** 押したまま点へ動いた: 選択を広げる。変わったか。 */
    boolean drag(HtmlNode target, double x, double y);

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

package io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControls;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.api.transfer.DataTransfer;
import org.jetbrains.annotations.Nullable;

/**
 * 編集の対象の 1 つの種類の編集（BX-381）: 入力欄（{@code FieldEditor}。値の文字列の上）と、編集の根（{@code HostEditor}。平文の上）。
 *
 * <p>編集は、いつも今の選択に行う（打つ・貼る・切り取る・ドラッグで消す。落とすときだけは、点から決めた {@link Place}）。選択の正本は 1 つで（欄なら要素、編集の
 * 根なら文書）、呼び手は範囲を覚えない。DOM の境界点・イベントの順・選択の持ち主の違いは実装の中に閉じるので、クリックの数え・点滅・取り消し・クリップボード（{@code TextEditController}）とドラッグの移動
 * （{@code DragTextEdit}）は、種類を分けない 1 つの手順になる。</p>
 */
public interface TargetEditor {

    /** 対象の選択（入力欄なら、節が欄で、位置が値の文字の添字）。 */
    record Selected(HtmlNode target, DomPoint anchor, DomPoint focus) { }

    /** 点から決めた、文字を入れる所。中身が変わるのに付いて動き、使う時に確かめる。 */
    interface Place {
        /** 決めた時のまま、文字を入れられる所か。 */
        boolean stands();
    }

    /**
     * 選択から取った物（写してから消す: 切り取りとドラッグ）。頁は途中で選択も中身も替えられるので、消してよいのは、今選んでいるのが取った物そのもの
     * （同じ所の同じ中身）のときだけ。文字が同じでも、別の所や別の中身なら、消すと頁の別の物が失われる（BX-390）。
     */
    interface Taken {
        /** 取った対象。 */
        HtmlNode owner();

        /** 取った時の文字。 */
        String text();

        /** 今の選択が、取った物のままか。 */
        boolean stands();
    }

    /**
     * 編集 1 つ。頁へ聞くこと・変えること・知らせることを分ける: 頁のコードが動くのは {@link #ask} と {@link #tell} の中だけで、{@link #make} の中では動かない。
     * 1 つずつなら {@link EditHistory#perform} が続けて行い、移動は消す編集と入れる編集を、両方へ聞いてから続けて行う（{@code DragTextEdit}。BX-387）。
     */
    interface Edit {
        /** 今の文書で行えるなら {@code beforeinput} を送る。行ってよいか。 */
        boolean ask();

        /** 今の文書で行えるか（範囲は、その時の選択か置き場所から決め直す）。 */
        boolean stands();

        /** 今の文書で行えるなら、変えて、選択を置き、履歴に記録する。行ったか。 */
        boolean make();

        /** 変わったことを {@code input} で知らせる。 */
        void tell();

        /** 変える対象の、今の選択。 */
        Selected selected();
    }

    /** 利用者の入力が今 書き替えてよい対象か: ビューの今の文書にある、編集の根か、{@code readonly}・{@code disabled} でない文字の欄。 */
    static boolean writable(EngineView view, HtmlNode target) {
        return target.isConnected() && target.getOwnerDocument() == view.domDocument()
                && (target.definition().textEntry() ? TextControls.isMutable(target) : EditableDom.isEditingHost(target));
    }

    // ---- 編集（{@code beforeinput} → 変更 → {@code input}） ----

    /** 今の選択へ文字列 {@code s}（空でない）を打つ。変わったか。 */
    boolean type(HtmlNode target, String s);

    /** 編集のキー（取り消し・やり直しとクリップボードのほか）を使う。 */
    boolean key(HtmlNode target, int key, int mods);

    /**
     * 今の選択を、外から来た文字列 {@code s} に替える編集（貼り付け）。{@code at} があれば（ドロップ）、選択ではなくそこへ入れ、入れた文字を選ぶ。{@code from} は
     * {@code s} を含む中身の全てで、書式を持てる対象の {@code beforeinput} と {@code input} に添える（{@code dataTransfer}）。
     */
    Edit insertion(HtmlNode target, String s, String inputType, @Nullable Place at, DataTransfer from);

    /** 今の選択を取る（選んでいなければ null）。 */
    @Nullable
    Taken take(HtmlNode target);

    /**
     * 取った物を消す編集（切り取りとドラッグの元）。今の選択が取った物のままでなければ、行えない。{@code goal}（同じ対象の中の置き場所）は、消した後の文字の上での
     * 場所へ動く。
     */
    Edit deletion(Taken taken, String inputType, @Nullable Place goal);

    // ---- IME ----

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
    Selected selected(HtmlNode target);

    /** 取り消しかやり直しの前の {@code beforeinput} を送る（選択は動かさない）。行ってよいか。 */
    boolean allows(HtmlNode target, String inputType);

    /** 選択を {@code to} に戻す。 */
    void select(Selected to);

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

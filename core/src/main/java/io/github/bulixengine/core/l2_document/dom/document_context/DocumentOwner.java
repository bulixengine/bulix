package io.github.bulixengine.core.l2_document.dom.document_context;

import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.core.l1_base.media.image_request.ImageAnswer;
import io.github.bulixengine.core.l1_base.media.image_request.ImageChoice;
import io.github.bulixengine.core.l1_base.media.image_request.ImageRequest;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/**
 * 生きている文書が、持ち主のビューに頼む事（BX-382）: DOM の変更と {@code :target} の変化の知らせ・インラインの属性のアクション・レイアウト結果の問い・
 * 資源の読み口。どれも空の既定を持つ。
 *
 * <p>文書からビューへの道はこれ（{@code HtmlDocument#owner}）と対話状態（{@code setInteractionState}）の 2 つだけで、
 * 寿命の終わり（{@code endLifetime}）に文書が両方を外す。利用者が前の文書の要素を持ち続けても、ビューの状態には届かない。</p>
 */
public interface DocumentOwner extends EventScope.InlineRunner {
    /** ビューに入っていない文書。 */
    DocumentOwner NONE = new DocumentOwner() { };

    /**
     * DOM の操作で文書の中身が変わった。
     *
     * @param node          変わった節（子の並びの変化なら親）
     * @param attributeName 属性の変化ならその名前、子の並び・文字の変化なら null
     */
    default void domChanged(HtmlNode node, @Nullable String attributeName) {
    }

    /**
     * フォーカスのある要素から、フォーカスが離れる（まだ離れていない。{@code focusout} と {@code blur} の前）。その要素で続いていた入力（IME の変換）を終えるので、
     * 頁のコードが動く。
     */
    default void focusLeaves() {
    }

    /** ビューが見えるか（Page Visibility。ビューに入っていない文書は見えない）。 */
    default boolean visible() {
        return false;
    }

    /** {@code :target} の要素が変わった。 */
    default void targetChanged() {
    }

    /**
     * {@code onclick="アクション名"} のような属性ハンドラを動かす。イベントの伝播が終わり、{@code preventDefault} されていなければ、伝播経路の節の
     * {@code on*} 属性のアクション名が順に渡る。アクション名の意味は文書の外（描画やネットワーク）が決めるので、DOM の側は名前と宣言を渡すだけにする。
     */
    @Override
    default void runInlineAction(HtmlNode node, Event event, String action) {
    }

    /**
     * {@code <img>} の候補（属性の値。無ければ null）から、この文書の画面の大きさと DPR で 1 つを選び、読むのを始める（箱と同じ選び方と同じ画像の表）。
     *
     * @param unless 選んだのがこの候補なら、要求しない（画面の大きさだけが変わった。null なら必ず要求する）
     * @return 候補が無い・{@code unless} と同じなら null
     */
    @Nullable
    default ImageRequest image(@Nullable String src, @Nullable String srcset, @Nullable String sizes, @Nullable ImageChoice unless) {
        return null;
    }

    /**
     * ホストが画像の中身を替えた後に、画像 {@code url} を聞き直す。ホストが答えず、前もホストの画像（{@code fromHost}）でなかったなら null（結果は変わらない）。
     */
    @Nullable
    default ImageAnswer imageAgain(String url, boolean fromHost) {
        return null;
    }

    /** {@code <img>} が使う画像を数えるか（使い終えた画像の知らせをホストが受ける。{@code ResourceLoads#countUses}。BX-404）。 */
    default boolean countsImages() {
        return false;
    }

    /** この文書の {@code <video>}・{@code <audio>} に書かれた {@code src} の、開く中身の名前（読み替えなければ {@code src} のまま。BX-404）。 */
    default String mediaName(String src) {
        return src;
    }

    /** 画像か動画の結果が {@code element} に届いた（イベントの前。受け手が箱の大きさを問えるよう、次の組み立てが中身の寸法を引き直す）。 */
    default void resourceSettled(HtmlNode element) {
    }

    /** レイアウト結果の読み口。無ければ CSSOM View は 0 を返す。 */
    @Nullable
    default LayoutQuery layoutQuery() {
        return null;
    }

    /** {@code <link rel=stylesheet>} の中身を読む関数。無ければ {@code <link>} はシートを持たない。 */
    @Nullable
    default Function<String, String> resourceText() {
        return null;
    }
}

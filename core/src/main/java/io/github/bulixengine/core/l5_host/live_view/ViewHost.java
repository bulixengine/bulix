package io.github.bulixengine.core.l5_host.live_view;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

/**
 * ホストが {@link EngineView} に差し込むフック（BX-247A。計画書 §3.6）。どれも空の既定を持ち、スタンドアロンのテストは {@link #NONE} のまま使う。
 * ホストはビューを継がず、ビューを持ってこれを渡す（以前は {@code UiView} の {@code protected} のメソッドを継承クラスが上書きしていた）。
 * ホストの状態（Minecraft のサーバー同期・HUD・キャンバス・窓）はホストの側に置き、ビューには入れない。
 */
public interface ViewHost {
    ViewHost NONE = new ViewHost() {};

    /** 再計算が要求された（描画キューへの通知先）。 */
    default void invalidated() {
    }

    /** 文書を結んだ直後（全体を組む前。文書の既定の所有者を決めるなど）。 */
    default void documentAttached(Document document) {
    }

    /** 文字の測定に使うフォント。 */
    default FontResolver fontResolver() {
        return SystemFonts.system();
    }

    /** アニメーションを進める時刻（ms）。既定はビューの時計。時間をホストが握るとき（フレームの時刻）は上書きする。 */
    default double nowMs(Clock clock) {
        return clock.now();
    }

    /** インラインのイベント属性（{@code onclick="..."}）のアクションを実行する。 */
    default void runInlineAction(HtmlNode node, Event event, String action) {
    }

    /**
     * フレームのスクロールの段（減速するスクロールを進め、{@code scroll} イベントを送った）の後、再スタイルの前。スクロール量はこのフレームの値に
     * 決まっている。ポインタを持つホストは、止まったポインタの下を中身が動いたら {@code :hover} を当て直す（BX-353。Chrome もそのフレームの
     * スクロール量で当て直す）。
     */
    default void afterScrollSteps() {
    }

    /** 部分木 {@code subtree} が文書から外れた（外す手順の中。DOM は変えず、イベントも送らない）。ホストも、中の節のために持つ物を放す（BX-386）。 */
    default void removed(HtmlNode subtree) {
    }

    /** フォーカスのある要素から、フォーカスが離れる（まだ離れていない。頁のコードが動いてよい）。ホストは、その要素で続けていた入力を終える（BX-392）。 */
    default void focusLeaves() {
    }

    /** ビューが文書の間だけの状態を手放した（文書を替える・ビューを閉じる）。ホストも、その文書のために持つ物を手放す。 */
    default void closed() {
    }
}

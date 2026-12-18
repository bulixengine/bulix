package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.api.event.Event;
import com.nishiyu.enderframelib.core.dom.node.EventForwardDeclaration;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.text.font.SystemFonts;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

/**
 * ホストが {@link EngineView} に差し込むフック（M4-4a。計画書 §3.6）。どれも空の既定を持ち、スタンドアロンのテストは {@link #NONE} のまま使う。
 * ホストはビューを継がず、ビューを持ってこれを渡す（以前は {@code UiView} の {@code protected} のメソッドを継承クラスが上書きしていた）。
 * ホストの状態（Minecraft のサーバー同期・HUD・キャンバス・窓）はホストの側に置き、ビューには入れない。
 */
public interface ViewHost {
    ViewHost NONE = new ViewHost() {};

    /** 再計算が要求された（描画キューへの通知先）。 */
    default void invalidated() {
    }

    /** 環境変数を使うテンプレート変数を更新する（文書を入れたとき）。 */
    default void tickLocalVariables(HtmlNode root) {
    }

    /** 宣言的バインディング（{@code data-bind} など）を節の部分木から探して結ぶ。 */
    default void initializeBindings(HtmlNode target) {
    }

    /** 文書を結んだ直後（全体を組む前。文書の既定の所有者を決めるなど）。 */
    default void documentAttached(Document document) {
    }

    /** 文字の測定に使うフォント。 */
    default FontResolver fontResolver() {
        return SystemFonts.system();
    }

    /** アニメーションを進める時刻（ms）。既定はビューの時計。時間をホストが握るとき（フレームの時刻）は上書きする。 */
    default long nowMs(Clock clock) {
        return clock.millis();
    }

    /** インラインのイベント属性（{@code onclick="..."}）のアクションを実行する。 */
    default void runInlineAction(HtmlNode node, Event event, String action) {
    }

    /** 宣言的に転送するイベント（サーバーへ送るなど）を処理する。 */
    default void forwardDeclared(HtmlNode node, Event event, EventForwardDeclaration declaration) {
    }

    /**
     * フレームのスクロールの段（減速するスクロールを進め、{@code scroll} イベントを送った）の後、再スタイルの前。スクロール量はこのフレームの値に
     * 決まっている。ポインタを持つホストは、止まったポインタの下を中身が動いたら {@code :hover} を当て直す（M6g-1。Chrome もそのフレームの
     * スクロール量で当て直す）。
     */
    default void afterScrollSteps() {
    }

    /** ビューが文書の状態を全て捨てた（{@link EngineView#close()}）。ホスト固有の状態を捨てる。 */
    default void closed() {
    }
}

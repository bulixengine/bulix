package io.github.bulixengine.core.l5_host.view_surface.standalone_view;

import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputDevice;
import io.github.bulixengine.core.l5_host.user_input.InputFacts;
import io.github.bulixengine.core.l5_host.user_input.InputRouter;
import io.github.bulixengine.core.l5_host.user_input.UiInput;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.api.dom.Element;

/**
 * ホストが今の文書の間だけ持つ物: 入力の部品（編集・一覧・押下・ドラッグ・ツールチップの途中経過）・公開した入力の答え・フレームを確定する歩み。
 * ビューが文書の状態を手放すたびに丸ごと作り直す（BX-382。欄ごとに消さない）。論理のスレッドだけが読み書きし、ほかのスレッドは {@code volatile} の欄だけを
 * 読む。
 */
final class HostedDocument {
    final UiInput input;
    final InputRouter router;
    /** 論理のスレッドの外から聞かれる入力の状態の答え。 */
    volatile InputFacts facts = InputFacts.NONE;
    /** Windows 11 のスナップの配置を出す最大化のボタン（{@link WindowControls}。同じ物かだけを見る。DOM は読まない）。 */
    volatile Element maximizeButton;

    /** 描き直しを頼まれたか（最初のフレームは必ず描く）。 */
    boolean redraw = true;
    /** 1 度でもフレームを確定したか。 */
    boolean committed;
    /** 確定したフレームの絵の版と、そのシーンの根（根が変わったら補間の続く時刻を求め直す）。 */
    int paintVersion = -1;
    Object sceneRoot;
    double compositorUntil = Double.NEGATIVE_INFINITY;
    boolean animating;

    HostedDocument(EngineView ui, InputDevice device) {
        this.input = new UiInput(ui, device);
        this.router = new InputRouter(ui, input);
    }

    /** 入力の状態を、論理のスレッドの外から聞かれる答えに出す（変わったときだけ差し替える）。 */
    void publishFacts(EngineView ui) {
        InputFacts now = InputFacts.of(ui, router);
        if (!now.sameAs(facts)) facts = now;
    }
}

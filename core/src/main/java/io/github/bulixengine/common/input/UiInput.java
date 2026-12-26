package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.common.view.InputSessionState;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.web.KeyboardEvent;
import io.github.bulixengine.web.MouseEvent;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.core.dom.node.HtmlElement;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.CoreUIEvent;
import io.github.bulixengine.core.dom.node.DefaultActionContext;
import io.github.bulixengine.core.dom.node.EventScope;
import io.github.bulixengine.core.dom.node.FormRules;
import io.github.bulixengine.core.dom.node.StandardDefaultActions;
import io.github.bulixengine.core.paint.scene.SceneHit;
import io.github.bulixengine.core.paint.scene.SceneLayer;

import java.util.function.IntFunction;

/**
 * 1 セッション分の入力処理。ホスト（GUI 画面・ワールド内ブロック・アイテム・HUD）は
 * 「ホスト座標 → Web 座標」の変換だけを行い、そこから先のヒットテスト・pointer/mouse/click の合成・
 * キーとテキスト編集・既定動作・サーバーへの転送はすべてここを通す（STRUCTURE_PLAN S4）。
 *
 * <p>GUI 固有の判断（ドロップダウンの開閉・テキストエリアのフォーカス・シーンの操作など）は
 * {@link Host} と {@link ClickSink} にだけ残す。ワールド内は {@link Host#NONE} と
 * {@link ClickSink#NONE} を渡す。</p>
 */
public class UiInput {

    private static final long DOUBLE_CLICK_INTERVAL_MS = 500;
    private static final long MOVE_EVENT_INTERVAL_MS = 50;
    private static final long DRAG_EVENT_INTERVAL_MS = 40;

    private final EngineView session;
    /** 入力の部品（M4-3。スタンドアロンと MOD が同じ部品を使う）: テキスト欄の編集・{@code <select>} の一覧・フォーカスとポインタの捕捉。 */
    private final FieldInput fields;
    private final TextEditController textEdit;
    private final SelectController select;
    private final InputFocus focus;
    private final ScrollInput scrolling;
    private final ClipboardInput clipboard;

    /** クリックの配送中だけ有効な、GUI 側のアクション受け皿。 */
    private ClickSink activeClickSink = ClickSink.NONE;
    private SceneHit activeClickedHit = null;
    private int activeClickButton = 0;
    private final InputDevice device;

    /** 装置を持たないビューの入力（試験・道具）。 */
    public UiInput(EngineView session) {
        this(session, new InputDevice());
    }

    /** 今の文書の入力の部品。{@code device} はビューの装置（文書をまたいで続く）。 */
    public UiInput(EngineView session, InputDevice device) {
        this.session = session;
        this.device = device;
        this.scrolling = new ScrollInput(session, device);
        this.fields = new FieldInput(session);
        this.focus = new InputFocus(session);
        this.textEdit = new TextEditController(session, fields, n -> focus.focus(n, false));
        this.clipboard = new ClipboardInput(session, textEdit, focus, device.clipboard());
        this.select = new SelectController(session, fields);
    }

    /** 欄の値の確定と反映（{@code beforeinput}・{@code input}・{@code change}）。 */
    public FieldInput fields() { return fields; }
    public TextEditController textEdit() { return textEdit; }
    public SelectController select() { return select; }
    public InputFocus focus() { return focus; }
    public ScrollInput scrolling() { return scrolling; }
    ClipboardInput clipboard() { return clipboard; }

    /** このビューの入力の装置。 */
    public InputDevice device() {
        return device;
    }

    /** {@code <input type=range>} のつまみの幅（CSS px）。 */
    public static final float RANGE_THUMB_SIZE = 16f;

    /** 押した位置（要素内の x）を 0〜1 の割合に直す。両端のつまみの半径の分を除いた幅で割る。 */
    public static float rangeRatio(double localX, float width) {
        float travel = Math.max(1f, width - RANGE_THUMB_SIZE);
        return Math.clamp((float) ((localX - RANGE_THUMB_SIZE / 2) / travel), 0f, 1f);
    }

    /** ホスト固有の入力ポリシー。ワールド内は {@link #NONE}。 */
    public interface Host {
        Host NONE = new Host() {};

        /** 共通の押下処理（スクロールバー・press イベント・ドラッグ開始）が終わった後に呼ばれる。 */
        default void pressed(PressResult result) {}
    }

    /**
     * クリックの既定動作から GUI へ戻るための受け皿。{@link #NONE} はワールド内の既定動作
     * （ラベルのクリックを同じ座標へ再配送する）だけを行う。
     */
    public interface ClickSink {
        ClickSink NONE = new ClickSink() {};

        /** {@code on*} 属性のアクション名。GUI の {@code onWebAction} へ渡す。 */
        default void action(String action, SceneHit clicked, int button) {}

        /** チェックボックス・ラジオの値変化。GUI の {@code onInputChanged} へ渡す。 */
        default void inputChanged(String elementId, String value) {}

        /** 既定動作が別の要素のクリックを要求したとき（label など）。 */
        default void clickDelegate(UiInput input, HtmlNode target, double x, double y, int hostButton) {
            input.dispatchClick(target, x, y, hostButton, null, this);
        }
    }

    /** 押下の結果。{@code consumed} はスクロールバーなど、ホスト側の追加処理が不要な操作。 */
    public record PressResult(SceneHit hit, HtmlNode pressedNode, int hostButton, boolean consumed) {
    }

    private InputSessionState state() {
        return session.inputState();
    }

    /** 入力のイベントを送る口（ビューの今の文書のもの。文書が替われば、前の文書の要素には何も続かない）。 */
    private EventScope events() {
        return state().events;
    }

    // ------------------------------------------------------------------
    // ポインタ
    // ------------------------------------------------------------------

    /** ポインターが点 {@code (pixelX, pixelY)} へ来た。描いた所（inert でない）の上か。 */
    public boolean hover(double pixelX, double pixelY) {
        return hover(pixelX, pixelY, session.hitTest(pixelX, pixelY));
    }

    /** 点 {@code (pixelX, pixelY)} を当てた結果 {@code hit} でホバーを進める（呼び手がもう当てたとき。スクロールの後のホバーの問い直し）。 */
    boolean hover(double pixelX, double pixelY, SceneHit hit) {
        InputSessionState state = state();
        state.hoverX = pixelX;
        state.hoverY = pixelY;

        boolean over = hit != null && !hit.baseId().isEmpty();
        HtmlNode previous = session.interactionState().hoveredNode();
        HtmlNode next = session.target(hit);
        if (next != null && session.interactionState().isInert(next)) {
            next = null;
            over = false;
        }
        boolean enteredNewTarget = previous != next;
        session.scene3d().enter(hit, false);
        try {
            hovered(previous, next, enteredNewTarget, pixelX, pixelY);
            return over;
        } finally {
            session.scene3d().leave();
        }
    }

    private void hovered(HtmlNode previous, HtmlNode next, boolean enteredNewTarget, double pixelX, double pixelY) {
        InputSessionState state = state();
        if (enteredNewTarget) {
            HoverTransition.dispatch(events(), previous, next, pixelX, pixelY, state.pointer.current());
            session.edits().hover(next);
        }

        double now = session.clock().now();
        if (next != null && (enteredNewTarget || now - state.lastEventTime > MOVE_EVENT_INTERVAL_MS)) {
            move(next, pixelX, pixelY);
            state.lastEventTime = now;
        }
    }

    /** 移動のイベントを {@code target} へ、前に送ってから動いた量と送る。 */
    void move(HtmlNode target, double x, double y) {
        InputSessionState state = state();
        double dx = state.movedX(), dy = state.movedY();
        state.moveSent();
        HoverTransition.move(events(), target, x, y, dx, dy, state.pointer.current());
    }

    /** ポインタを捕捉した要素 {@code target} へのボタンの押下と解放（当てずに届け、離したら {@code click} も。P6c）。 */
    void lockedButton(HtmlNode target, double x, double y, int hostButton, boolean down, ClickSink clickSink) {
        if (down) {
            dispatchPress(target, x, y, hostButton);
            return;
        }
        if (lift(target, x, y, hostButton)) dispatchClick(target, x, y, hostButton, null, clickSink);
    }

    /** ボタンを離したことを {@code target} へ送る。まだ文書の中にあるか。 */
    private boolean lift(HtmlNode target, double x, double y, int hostButton) {
        int button = domButton(hostButton);
        return events().send(target, CoreEvent.pointer("pointerup", x, y, button, state().pointer.current(), null))
                && events().send(target, CoreEvent.mouse("mouseup", x, y, button, state().pointer.current(), null));
    }

    public PressResult press(double pixelX, double pixelY, int hostButton, Host host) {
        SceneHit hit = session.hitTest(pixelX, pixelY);
        state().press(null, null);
        if (hit == null) {
            session.edits().press(null);
            return null;
        }
        session.scene3d().enter(hit, true);
        try {
            return press(hit, pixelX, pixelY, hostButton, host);
        } finally {
            session.scene3d().leave();
        }
    }

    private PressResult press(SceneHit hit, double pixelX, double pixelY, int hostButton, Host host) {
        InputSessionState state = state();

        if (hit.isScrollbar()) {
            String sbPart = hit.scrollbarPart();
            HtmlNode sbOwner = hit.node();
            if (sbOwner != null && session.interactionState().isInert(sbOwner)) {
                session.edits().press(null);
                return null;
            }
            if (ScrollInput.SB_V_TRACK.equals(sbPart) || ScrollInput.SB_H_TRACK.equals(sbPart)) {
                scrolling.trackClick(hit, pixelX, pixelY);
                PressResult result = new PressResult(hit, null, hostButton, true);
                if (host != null) host.pressed(result);
                return result;
            }
            state.dragging = sbOwner;
            state.draggingScrollbarPart = sbPart;
            state.lastSentX = pixelX;
            state.lastSentY = pixelY;
            PressResult result = new PressResult(hit, null, hostButton, true);
            if (host != null) host.pressed(result);
            return result;
        }

        HtmlNode pressed = session.target(hit);
        if (pressed != null && session.interactionState().isInert(pressed)) {
            session.edits().press(null);
            return null;
        }
        session.edits().press(pressed);
        state.press(pressed, hit); // 受け手が押した要素を外したら、ここから消える

        dispatchPress(pressed, pixelX, pixelY, hostButton);
        startRangeDrag(hit, pixelX, pixelY);
        PressResult result = new PressResult(hit, state().pressed(), hostButton, false);
        if (host != null) host.pressed(result);
        return result;
    }

    public boolean drag(double pixelX, double pixelY) {
        InputSessionState state = state();
        if (state.dragging == null) return false;
        if (scrolling.drag(state.dragging, state.draggingScrollbarPart, pixelX, pixelY)) {
            return true;
        }
        SceneHit dragHit = session.localCoords(state.dragging, pixelX, pixelY);
        double now = session.clock().now();

        if (dragHit != null) {
            state.lastSentX = pixelX;
            state.lastSentY = pixelY;

            if (isRangeNode(dragHit.node(), dragHit.layer())) {
                float ratio = rangeRatio(dragHit.localX(), dragHit.width());
                if (Math.abs(state.lastRatio - ratio) > 0.002f) {
                    boolean send = now - state.lastEventTime > DRAG_EVENT_INTERVAL_MS;
                    enterRange(dragHit, ratio, send);
                    if (send) state.lastEventTime = now;
                }
            } else if (now - state.lastEventTime > DRAG_EVENT_INTERVAL_MS) {
                state.lastEventTime = now;
            }
        }
        return true;
    }

    public void release(double pixelX, double pixelY, int hostButton) {
        release(pixelX, pixelY, hostButton, true, ClickSink.NONE);
    }

    public void release(double pixelX, double pixelY, int hostButton, boolean synthesizeClick, ClickSink clickSink) {
        SceneHit pressedHit = state().pressedHit;
        session.edits().press(null);

        SceneHit hit = session.hitTest(pixelX, pixelY);
        session.scene3d().enter(hit, false);
        try {
            release(hit, pressedHit, pixelX, pixelY, hostButton, synthesizeClick, clickSink);
        } finally {
            session.scene3d().leave();
            state().press(null, null);
        }
    }

    private void release(SceneHit hit, SceneHit pressedHit, double pixelX, double pixelY, int hostButton, boolean synthesizeClick, ClickSink clickSink) {
        HtmlNode released = session.target(hit);
        if (released != null && !session.interactionState().isInert(released)) lift(released, pixelX, pixelY, hostButton);
        finishDrag();
        if (!synthesizeClick) return;

        // 受け手が済んだ今の文書で決める: 押した要素も離した所の要素も、文書に居続けて、不活性でないとき
        HtmlNode pressed = state().pressed();
        if (pressed == null || !events().shows(released) || session.interactionState().isInert(pressed) || session.interactionState().isInert(released)) return;
        dispatchClick(nearestCommonAncestor(pressed, released), pixelX, pixelY, hostButton, pressedHit, clickSink);
    }

    public void dispatchPress(HtmlNode target, double x, double y, int hostButton) {
        if (target == null) return;
        state().pressedButton = hostButton;
        int button = domButton(hostButton);
        if (events().send(target, CoreEvent.pointer("pointerdown", x, y, button, state().pointer.current(), null))) {
            events().send(target, CoreEvent.mouse("mousedown", x, y, button, state().pointer.current(), null));
        }
    }

    /**
     * クリックを 1 か所で合成する。左ボタンは click と dblclick、右・中は contextmenu / auxclick。
     * 呼び出し中だけ {@code clickSink} を文書のインラインアクション受け皿に結び、GUI の
     * {@code onWebAction} にも同じアクション名を届ける。
     */
    public void dispatchClick(HtmlNode target, double x, double y, int hostButton,
                              SceneHit clickedHit, ClickSink clickSink) {
        if (!events().shows(target)) return;
        boolean disabled = FormRules.insideDisabledControl(target); // 利用者の操作の click は無効な部品に届かない（HTML §4.10.19.5）
        if (disabled && domButton(hostButton) == 0) {
            StandardDefaultActions.pressedDisabled(events(), target);
            return;
        }

        ClickSink previousSink = activeClickSink;
        SceneHit previousHit = activeClickedHit;
        int previousButton = activeClickButton;
        activeClickSink = clickSink != null ? clickSink : ClickSink.NONE;
        activeClickedHit = clickedHit;
        activeClickButton = hostButton;
        try {
            int button = domButton(hostButton);
            if (button == 0) {
                MouseEvent click = CoreEvent.click(x, y, 0, state().pointer.current());
                boolean stays = events().send(target, click, StandardDefaultActions.click(createClickDefaults(x, y, clickedHit, hostButton, activeClickSink)));
                if (stays) dispatchDoubleClickIfRepeated(target, x, y);
                return;
            }
            if (button == 2) events().send(target, CoreEvent.mouse("contextmenu", x, y, button, state().pointer.current(), null));
            if (!disabled) events().send(target, CoreEvent.mouse("auxclick", x, y, button, state().pointer.current(), null));
        } finally {
            activeClickSink = previousSink;
            activeClickedHit = previousHit;
            activeClickButton = previousButton;
        }
    }

    // ------------------------------------------------------------------
    // キーとテキスト編集
    // ------------------------------------------------------------------

    public KeyboardEvent keyEvent(String type, HtmlNode target, int keyCode,
                                      boolean ctrl, boolean shift, boolean alt, boolean meta) {
        return keyEvent(type, target, keyCode, null, null, false, ctrl, shift, alt, meta);
    }

    /** DOM の {@code key}・{@code code} を渡す形（null ならキーコードから。公開の {@code View#input} はホストが渡した名前のまま送る）。 */
    public KeyboardEvent keyEvent(String type, HtmlNode target, int keyCode, String domKey, String domCode, boolean repeat,
                                      boolean ctrl, boolean shift, boolean alt, boolean meta) {
        if (target == null) return null;
        String code = domCode != null ? domCode : Keys.domCode(keyCode);
        KeyboardEvent event = CoreEvent.keyboard(type, domKey != null ? domKey : Keys.domKey(keyCode, device.keyNames()), code,
                domCode != null ? Keys.domLocation(code) : Keys.domLocation(keyCode), ctrl, shift, alt, meta, repeat, false);
        events().send(target, event);
        return event;
    }

    // ------------------------------------------------------------------
    // 文書の外へ出るアクション
    // ------------------------------------------------------------------

    public void runInlineAction(HtmlNode node, Event event, String action) {
        ClickSink sink = activeClickSink;
        if (sink != null && sink != ClickSink.NONE) {
            sink.action(action, activeClickedHit, activeClickButton);
        }
    }

    public static int domButton(int hostButton) {
        return switch (hostButton) {
            case 1 -> 2;
            case 2 -> 1;
            default -> hostButton;
        };
    }

    public static int buttonsMask(int domButton) {
        return switch (domButton) {
            case 0 -> 1;
            case 2 -> 2;
            case 1 -> 4;
            default -> 0;
        };
    }

    public static HtmlNode nearestCommonAncestor(HtmlNode first, HtmlNode second) {
        for (HtmlNode candidate = first; candidate != null; candidate = candidate.parent()) {
            if (HoverTransition.isInclusiveAncestor(candidate, second)) return candidate;
        }
        return null;
    }

    private void dispatchDoubleClickIfRepeated(HtmlNode target, double x, double y) {
        InputSessionState state = state();
        double at = state.pointer.current().time(); // ホストが出来事の時刻を渡していれば、届いた時刻ではなく押した間隔で測る
        double now = Double.isNaN(at) ? session.clock().now() : at;
        if (state.lastClickNode == target && now - state.lastClickTime <= DOUBLE_CLICK_INTERVAL_MS) {
            state.lastClickNode = null;
            events().send(target, CoreEvent.doubleClick(x, y, state.pointer.current()));
        } else {
            state.lastClickNode = target;
            state.lastClickTime = now;
        }
    }

    private DefaultActionContext createClickDefaults(double x, double y, SceneHit clickedHit,
                                                     int button, ClickSink clickSink) {
        return new DefaultActionContext() {
            @Override
            public void checkedChanged(HtmlNode node, boolean checked) {
                if (clickSink != null) clickSink.inputChanged(node.key(), Boolean.toString(checked));
            }

            @Override
            public void dispatchClickTo(HtmlNode target) {
                if (target != null && clickSink != null) {
                    clickSink.clickDelegate(UiInput.this, target, x, y, button);
                }
            }

            @Override
            public void navigateTo(String href) {
                if (clickSink != null) clickSink.action(href, clickedHit, button);
            }
        };
    }

    // ------------------------------------------------------------------
    // レンジ・ドラッグ
    // ------------------------------------------------------------------

    private void startRangeDrag(SceneHit hit, double pixelX, double pixelY) {
        InputSessionState state = state();
        HtmlNode slider = isRangeNode(hit.node(), hit.layer()) ? state.pressed() : null;
        if (slider == null || FormRules.isDisabled(slider)) return;

        state.dragging = slider;
        state.draggingScrollbarPart = "";
        state.lastSentX = pixelX;
        state.lastSentY = pixelY;
        enterRange(hit, rangeRatio(hit.localX(), hit.width()), true);
    }

    /** つまみを {@code ratio}（0〜1）の位置へ動かした値を欄へ書く（{@code send} なら {@code input} も送る）。 */
    private void enterRange(SceneHit hit, float ratio, boolean send) {
        InputSessionState state = state();
        state.lastRatio = ratio;
        HtmlNode slider = state.dragging;
        if (slider == null || FormRules.isDisabled(slider)) return;
        float min = rangeBound(hit, "min", 0), max = rangeBound(hit, "max", 100);
        fields.write(slider, String.valueOf(Math.round(min + (max - min) * ratio)));
        if (send) events().tell(slider, new CoreUIEvent("input", true, false, 0));
    }

    private static boolean isRangeNode(HtmlNode node, SceneLayer layer) {
        if ((node != null && node.definition().control() == io.github.bulixengine.core.dom.element.ControlKind.RANGE)) return true;
        return layer != null && layer.node != null
                && layer.node.is(io.github.bulixengine.core.dom.element.ElementRole.INPUT)
                && "range".equalsIgnoreCase(layer.values().attr("type", "").trim());
    }

    private static float rangeBound(SceneHit hit, String name, float otherwise) {
        String v = hit.layer() != null ? hit.layer().values().attr(name, "") : "";
        if (v.isEmpty() && hit.node() != null) v = hit.node().getAttributeOr(name, "");
        try {
            return v.isEmpty() ? otherwise : Float.parseFloat(v);
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    private void finishDrag() {
        InputSessionState state = state();
        HtmlNode slider = state.lastRatio >= 0 ? state.dragging : null;
        state.dragging = null;
        state.lastRatio = -1.0f;
        if (slider != null && events().tell(slider, new CoreUIEvent("input", true, false, 0))) { // 値は動かすたびに書いてある
            events().tell(slider, new CoreUIEvent("change", true, false, 0));
        }
    }

    public static String editingInputType(int keyCode, int modifiers, boolean multiLine) {
        boolean ctrl = (modifiers & KeyCodes.MOD_CONTROL) != 0;
        if (keyCode == KeyCodes.BACKSPACE) return ctrl ? "deleteWordBackward" : "deleteContentBackward";
        if (keyCode == KeyCodes.DELETE) return ctrl ? "deleteWordForward" : "deleteContentForward";
        if (ctrl && keyCode == KeyCodes.V) return "insertFromPaste";
        if (ctrl && keyCode == KeyCodes.X) return "deleteByCut";
        if (multiLine && (keyCode == KeyCodes.ENTER || keyCode == KeyCodes.KP_ENTER)) return "insertLineBreak";
        return null;
    }
}

package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.api.event.Event;
import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.api.event.UIEvents;
import com.nishiyu.enderframelib.core.dom.node.EventForwardDeclaration;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.CoreEvent;
import com.nishiyu.enderframelib.core.dom.node.CoreUIEvent;
import com.nishiyu.enderframelib.core.dom.node.DefaultActionContext;
import com.nishiyu.enderframelib.core.dom.node.StandardDefaultActions;
import com.nishiyu.enderframelib.core.paint.scene.SceneHit;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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
    private final TextEditController textEdit;
    private final SelectController select;
    private final InputFocus focus;
    private final ScrollInput scrolling;
    private final InputRouter router;

    /** クリックの配送中だけ有効な、GUI 側のアクション受け皿。 */
    private ClickSink activeClickSink = ClickSink.NONE;
    private SceneHit activeClickedHit = null;
    private int activeClickButton = 0;

    public UiInput(EngineView session) {
        this.session = session;
        this.scrolling = new ScrollInput(session);
        this.textEdit = new TextEditController(session, this);
        this.select = new SelectController(session, this);
        this.focus = new InputFocus(session);
        this.router = new InputRouter(session, this);
    }

    public TextEditController textEdit() { return textEdit; }
    public SelectController select() { return select; }
    public InputFocus focus() { return focus; }
    public ScrollInput scrolling() { return scrolling; }
    /** 窓の入力の振り分け（M4-4b。スタンドアロンのホストが使う。MOD の画面を寄せるのは M4-6）。 */
    public InputRouter router() { return router; }

    // ------------------------------------------------------------------
    // ホストが差し込むフック（既定は何もしない）
    // ------------------------------------------------------------------

    /** 要素を押したときの効果音。 */
    protected void playElementSound(SceneHit clicked) {
    }

    /** ホバー中の要素へ {@code hover} 属性を書き込む設定か。 */
    protected boolean mutateDomOnHover() {
        return false;
    }

    /** アクション名を持つ DOM イベントをホストへ渡す（GUI のルータ・グローバルハンドラ・サーバー送信など）。 */
    protected void triggerLocalEvent(String elementId, String eventName, String actionName, String value) {
    }

    /** 宣言的に転送するイベントをサーバーなどへ送る。 */
    protected void sendUiEvent(String elementId, String eventName, String actionName, String value) {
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

        /** ホイールを DOM に送った後、ホスト固有のスクロール（シーン・テキストエリア）を処理する。 */
        default boolean scrollHandled(SceneHit hit, double scrollY) {
            return false;
        }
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

    // ------------------------------------------------------------------
    // ポインタ
    // ------------------------------------------------------------------

    public String hover(double pixelX, double pixelY) {
        InputSessionState state = state();
        SceneHit hit = session.hitTest(pixelX, pixelY);
        state.hoverX = pixelX;
        state.hoverY = pixelY;

        String currentHitId = baseIdOf(hit);
        double localX = hit != null ? hit.localX() : 0;
        double localY = hit != null ? hit.localY() : 0;

        HtmlNode previous = session.interactionState().hoveredNode();
        HtmlNode next = !currentHitId.isEmpty() ? session.findInteractiveNode(currentHitId) : null;
        if (next != null && session.interactionState().isInert(next)) {
            next = null;
            currentHitId = "";
        }
        boolean enteredNewTarget = previous != next;
        if (enteredNewTarget) {
            dispatchHoverTransition(previous, next, localX, localY);
            if (mutateDomOnHover()) {
                if (previous != null && !previous.key().isEmpty()) {
                    session.edits().attribute(previous.key(), "hover", null, true);
                }
                if (next != null && !next.key().isEmpty()) {
                    session.edits().attribute(next.key(), "hover", "true", false);
                }
            }
            session.edits().hover(next != null ? next.key() : "");
        }

        long now = session.clock().millis();
        if (next != null && (enteredNewTarget || now - state.lastEventTime > MOVE_EVENT_INTERVAL_MS)) {
            next.dispatchEvent(CoreEvent.pointer("pointermove", localX, localY, 0, 0, false, false, false, false, null));
            next.dispatchEvent(CoreEvent.mouse("mousemove", localX, localY, 0, 0, false, false, false, false, null));
            state.lastEventTime = now;
        }
        return currentHitId;
    }

    public PressResult press(double pixelX, double pixelY, int hostButton, Host host) {
        SceneHit hit = session.hitTest(pixelX, pixelY);
        if (hit == null) {
            session.edits().press("");
            return null;
        }

        InputSessionState state = state();

        if (hit.isScrollbar()) {
            String sbPart = hit.scrollbarPart();
            HtmlNode sbOwner = hit.node() != null ? hit.node() : session.findNode(hit.baseId());
            if (sbOwner != null && session.interactionState().isInert(sbOwner)) {
                session.edits().press("");
                return null;
            }
            if (ScrollInput.SB_V_TRACK.equals(sbPart) || ScrollInput.SB_H_TRACK.equals(sbPart)) {
                scrolling.trackClick(hit, pixelX, pixelY);
                PressResult result = new PressResult(hit, null, hostButton, true);
                if (host != null) host.pressed(result);
                return result;
            }
            state.draggingId = hit.baseId();
            state.draggingScrollbarPart = sbPart;
            state.lastSentX = hit.localX();
            state.lastSentY = hit.localY();
            PressResult result = new PressResult(hit, null, hostButton, true);
            if (host != null) host.pressed(result);
            return result;
        }

        String baseId = baseIdOf(hit);
        HtmlNode pressed = session.findInteractiveNode(baseId);
        if (pressed != null && session.interactionState().isInert(pressed)) {
            session.edits().press("");
            return null;
        }
        session.edits().press(baseId);
        state.pressedHit = hit;
        playElementSound(hit);

        if (pressed != null) {
            dispatchPress(pressed, hit.localX(), hit.localY(), hostButton);
        }

        startDragInteraction(session, hit, pressed);
        PressResult result = new PressResult(hit, pressed, hostButton, false);
        if (host != null) host.pressed(result);
        return result;
    }

    public boolean drag(double pixelX, double pixelY) {
        InputSessionState state = state();
        if (state.draggingId.isEmpty()) return false;
        if (scrolling.drag(state.draggingId, state.draggingScrollbarPart, pixelX, pixelY)) {
            return true;
        }
        SceneHit dragHit = session.localCoords(state.draggingId, pixelX, pixelY);
        long now = session.clock().millis();

        if (dragHit != null) {
            state.lastSentX = dragHit.localX();
            state.lastSentY = dragHit.localY();

            if (isRangeNode(dragHit.node(), dragHit.layer())) {
                float ratio = rangeRatio(dragHit.localX(), dragHit.width());
                if (Math.abs(state.lastRatio - ratio) > 0.002f) {
                    state.lastRatio = ratio;
                    state.lastRangeText = generateRangeText(rangeMinMaxText(dragHit.node(), dragHit.layer()), ratio);
                    updateInputLocally(state.draggingId, state.lastRangeText);
                    if (now - state.lastEventTime > DRAG_EVENT_INTERVAL_MS) {
                        dispatchRangeInput(session, state.draggingId, rangeValue(state.lastRangeText));
                        state.lastEventTime = now;
                    }
                }
            } else if (now - state.lastEventTime > DRAG_EVENT_INTERVAL_MS) {
                HtmlNode dragged = session.findInteractiveNode(state.draggingId);
                if (dragged != null) {
                    dragged.dispatchEvent(CoreEvent.mouse("drag", dragHit.localX(), dragHit.localY(), 0, 1, false, false, false, false, null));
                }
                state.lastEventTime = now;
            }
        }
        return true;
    }

    public void release(double pixelX, double pixelY, int hostButton) {
        release(pixelX, pixelY, hostButton, true, ClickSink.NONE);
    }

    public void release(double pixelX, double pixelY, int hostButton, boolean synthesizeClick, ClickSink clickSink) {
        InputSessionState state = state();
        // 押下中の節は InteractionState が持つ。解除する前に読み、クリック合成に使う。
        HtmlNode pressed = session.interactionState().activeNode();
        SceneHit pressedHit = state.pressedHit;
        session.edits().press("");

        SceneHit hit = session.hitTest(pixelX, pixelY);
        HtmlNode released = hit != null
                ? session.findInteractiveNode(baseIdOf(hit))
                : null;
        if (released != null && session.interactionState().isInert(released)) released = null;
        int button = domButton(hostButton);
        if (released != null) {
            released.dispatchEvent(CoreEvent.pointer("pointerup", hit.localX(), hit.localY(), button, 0, false, false, false, false, null));
            released.dispatchEvent(CoreEvent.mouse("mouseup", hit.localX(), hit.localY(), button, 0, false, false, false, false, null));
        }

        finishDrag(session, state);

        if (synthesizeClick && pressed != null && released != null) {
            HtmlNode target = nearestCommonAncestor(pressed, released);
            if (target != null) {
                dispatchClick(target, hit.localX(), hit.localY(), hostButton, pressedHit, clickSink);
            }
        }
        state.pressedHit = null;
    }

    public void dispatchPress(HtmlNode target, double x, double y, int hostButton) {
        if (target == null) return;
        state().pressedButton = hostButton;
        int button = domButton(hostButton);
        target.dispatchEvent(CoreEvent.pointer("pointerdown", x, y, button, buttonsMask(button), false, false, false, false, null));
        target.dispatchEvent(CoreEvent.mouse("mousedown", x, y, button, buttonsMask(button), false, false, false, false, null));
    }

    /**
     * クリックを 1 か所で合成する。左ボタンは click と dblclick、右・中は contextmenu / auxclick。
     * 呼び出し中だけ {@code clickSink} を文書のインラインアクション受け皿に結び、GUI の
     * {@code onWebAction} にも同じアクション名を届ける。
     */
    public void dispatchClick(HtmlNode target, double x, double y, int hostButton,
                              SceneHit clickedHit, ClickSink clickSink) {
        if (target == null) return;

        ClickSink previousSink = activeClickSink;
        SceneHit previousHit = activeClickedHit;
        int previousButton = activeClickButton;
        activeClickSink = clickSink != null ? clickSink : ClickSink.NONE;
        activeClickedHit = clickedHit;
        activeClickButton = hostButton;
        try {
            int button = domButton(hostButton);
            if (button == 0) {
                UIEvents.Mouse click = CoreEvent.click(x, y, 0);
                target.dispatchEvent(click, event -> StandardDefaultActions.execute(
                        event, createClickDefaults(x, y, clickedHit, hostButton, activeClickSink)));
                dispatchDoubleClickIfRepeated(target, x, y);
                return;
            }
            if (button == 2) {
                target.dispatchEvent(CoreEvent.mouse("contextmenu", x, y, button, 0, false, false, false, false, null));
            }
            target.dispatchEvent(CoreEvent.mouse("auxclick", x, y, button, 0, false, false, false, false, null));
        } finally {
            activeClickSink = previousSink;
            activeClickedHit = previousHit;
            activeClickButton = previousButton;
        }
    }

    public boolean scroll(double pixelX, double pixelY, double deltaX, double deltaY,
                          boolean ctrl, boolean shift, boolean alt, Host host) {
        SceneHit hit = session.hitTest(pixelX, pixelY);
        if (hit != null) {
            String baseId = baseIdOf(hit);
            HtmlNode domNode = session.findInteractiveNode(baseId);
            if (domNode != null && !session.interactionState().isInert(domNode)) {
                var wheelEv = CoreEvent.wheel(hit.localX(), hit.localY(), deltaX, deltaY, ctrl, shift, alt, false);
                domNode.dispatchEvent(wheelEv);
                if (wheelEv.isDefaultPrevented()) {
                    return true;
                }
            }
            if (host != null && host.scrollHandled(hit, deltaY)) {
                return true;
            }
        }
        return scrolling.wheel(pixelX, pixelY, deltaX, deltaY);
    }

    // ------------------------------------------------------------------
    // キーとテキスト編集
    // ------------------------------------------------------------------

    public UIEvents.Keyboard keyEvent(String type, HtmlNode target, int keyCode,
                                      boolean ctrl, boolean shift, boolean alt, boolean meta) {
        if (target == null) return null;
        UIEvents.Keyboard event = CoreEvent.keyboard(type, glfwKeyToDomKey(keyCode), glfwKeyToDomCode(keyCode),
                0, ctrl, shift, alt, meta, false, false);
        target.dispatchEvent(event);
        return event;
    }

    public boolean beginTextEdit(String elementId, String data, String inputType) {
        String baseId = elementId;
        HtmlNode control = session.findNode(baseId);
        if (control == null) return true;
        var beforeInput = CoreEvent.input("beforeinput", data, false, inputType);
        control.dispatchEvent(beforeInput);
        return !beforeInput.isDefaultPrevented();
    }

    public void commitTextEdit(String elementId, String newValue, String data, String inputType) {
        String baseId = elementId;
        HtmlNode control = session.findNode(baseId);
        String safeValue = newValue != null ? newValue : "";
        if (control == null) return;
        String prev = state().lastCommittedValues.get(baseId);
        if (prev == null) {
            prev = control.getAttributeOr("value", "");
        }
        if (safeValue.equals(prev)) return;
        state().lastCommittedValues.put(baseId, safeValue);
        control.setAttribute("value", safeValue);
        control.dispatchEvent(CoreEvent.input("input", data, false, inputType));
    }

    public void submitInput(String elementId, String text) {
        if (elementId == null || elementId.isEmpty()) return;
        String baseId = elementId;
        String safeText = text != null ? text : "";
        HtmlNode control = session.findNode(baseId);
        String prev = state().lastCommittedValues.get(baseId);
        if (prev == null && control != null) {
            prev = control.getAttributeOr("value", "");
        }
        boolean valueChanged = prev != null ? !safeText.equals(prev) : !safeText.isEmpty();
        updateInputLocally(baseId, safeText);

        if (control != null) {
            state().lastCommittedValues.put(baseId, safeText);
            control.setAttribute("value", safeText);
            if (!isCheckable(control)) {
                if (valueChanged) {
                    control.dispatchEvent(CoreEvent.input("input", safeText, false, "insertText"));
                }
                control.dispatchEvent(new CoreUIEvent("change", true, false, 0));
            }
        }
        InputSessionState state = state();
        state.lastSubmittedId = baseId;
        state.lastSubmittedText = safeText;
        state.lastSubmitTime = session.clock().millis();
    }

    public void setLastCommittedValue(String elementId, String value) {
        String baseId = elementId;
        state().lastCommittedValues.put(baseId, value != null ? value : "");
    }

    public void updateInputLocally(String elementId, String text) {
        if (elementId == null || elementId.isEmpty()) return;
        String baseId = elementId;
        String safeText = text != null ? text : "";
        state().localInputCache.put(baseId, safeText);
        session.edits().value(baseId, safeText);
    }

    public void setDraggingId(String draggingId) {
        state().draggingId = (draggingId != null) ? draggingId : "";
    }

    public void beginDrag(double pixelX, double pixelY) {
        SceneHit hit = session.hitTest(pixelX, pixelY);
        if (hit == null) return;
        HtmlNode pressed = session.findInteractiveNode(baseIdOf(hit));
        startDragInteraction(session, hit, pressed);
    }

    /** ヒットした描画層の基底ノード ID。テキスト片やパーツでも持ち主の節へ戻れる。 */
    private static String baseIdOf(SceneHit hit) {
        return hit == null ? "" : hit.baseId();
    }

    // ------------------------------------------------------------------
    // 文書の外へ出るアクション
    // ------------------------------------------------------------------

    public void runInlineAction(HtmlNode node, Event event, String action) {
        ClickSink sink = activeClickSink;
        if (sink != null && sink != ClickSink.NONE) {
            sink.action(action, activeClickedHit, activeClickButton);
        }
        if (action == null || action.isEmpty()) return;
        triggerLocalEvent(node != null ? node.key() : "",
                "on" + event.getType().toLowerCase(Locale.ROOT), action, inlinePayload(node, event));
    }

    public void forwardDeclared(HtmlNode node, Event event, EventForwardDeclaration declaration) {
        sendUiEvent(node != null ? node.key() : "", "on" + declaration.eventType(), declaration.action(),
                declaredPayload(node, event, declaration.payload()));
    }

    private String declaredPayload(HtmlNode declaringNode, Event event, EventForwardDeclaration.Payload payload) {
        HtmlNode target = event.getTarget() instanceof HtmlNode node ? node : declaringNode;
        return switch (payload) {
            case DEFAULT -> inlinePayload(declaringNode, event);
            case VALUE -> controlValue(target);
            case KEY -> event instanceof UIEvents.Keyboard keyboard ? keyboard.getKey() : "";
            case POINT -> pointPayload(event);
            case TARGET -> target.key();
            case NONE -> "";
        };
    }

    private static String pointPayload(Event event) {
        if (event instanceof UIEvents.Wheel wheel) return formatPoint(wheel.getDeltaX(), wheel.getDeltaY());
        if (event instanceof UIEvents.Mouse mouse) return formatPoint(mouse.getClientX(), mouse.getClientY());
        return "";
    }

    public static String inlinePayload(HtmlNode listener, Event event) {
        HtmlNode target = event.getTarget() instanceof HtmlNode node ? node : listener;
        String type = event.getType().toLowerCase(Locale.ROOT);
        if (event instanceof UIEvents.Wheel wheel) return formatPoint(wheel.getDeltaX(), wheel.getDeltaY());
        if (event instanceof UIEvents.Mouse mouse) {
            return switch (type) {
                case "mouseleave", "pointerleave" -> "";
                case "click", "dblclick", "auxclick", "contextmenu" ->
                        target.key() + "|" + formatPoint(mouse.getClientX(), mouse.getClientY());
                default -> formatPoint(mouse.getClientX(), mouse.getClientY());
            };
        }
        if (event instanceof UIEvents.Keyboard keyboard) return keyboard.getKey();
        if (type.equals("input") || type.equals("change")) return controlValue(target);
        return "";
    }

    public static String controlValue(HtmlNode control) {
        return isCheckable(control) ? Boolean.toString(control.hasAttribute("checked")) : control.getAttributeOr("value", "");
    }

    public static boolean isCheckable(HtmlNode node) {
        return ElementTraits.isCheckable(node);
    }

    public static String formatPoint(double x, double y) {
        return String.format(Locale.US, "%.1f,%.1f", x, y);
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

    public static void dispatchHoverTransition(HtmlNode previous, HtmlNode next, double x, double y) {
        if (previous != null) {
            previous.dispatchEvent(CoreEvent.pointer("pointerout", x, y, 0, 0, false, false, false, false, next));
            previous.dispatchEvent(CoreEvent.mouse("mouseout", x, y, 0, 0, false, false, false, false, next));
            for (HtmlNode left = previous; left != null && !isInclusiveAncestor(left, next); left = left.parent()) {
                left.dispatchEvent(CoreEvent.pointer("pointerleave", x, y, 0, 0, false, false, false, false, next));
                left.dispatchEvent(CoreEvent.mouse("mouseleave", x, y, 0, 0, false, false, false, false, next));
            }
        }
        if (next != null) {
            next.dispatchEvent(CoreEvent.pointer("pointerover", x, y, 0, 0, false, false, false, false, previous));
            next.dispatchEvent(CoreEvent.mouse("mouseover", x, y, 0, 0, false, false, false, false, previous));
            List<HtmlNode> entered = new ArrayList<>();
            for (HtmlNode node = next; node != null && !isInclusiveAncestor(node, previous); node = node.parent()) {
                entered.addFirst(node);
            }
            for (HtmlNode node : entered) {
                node.dispatchEvent(CoreEvent.pointer("pointerenter", x, y, 0, 0, false, false, false, false, previous));
                node.dispatchEvent(CoreEvent.mouse("mouseenter", x, y, 0, 0, false, false, false, false, previous));
            }
        }
    }

    public static boolean isInclusiveAncestor(HtmlNode ancestor, HtmlNode node) {
        for (HtmlNode current = node; current != null; current = current.parent()) {
            if (current == ancestor) return true;
        }
        return false;
    }

    public static HtmlNode nearestCommonAncestor(HtmlNode first, HtmlNode second) {
        for (HtmlNode candidate = first; candidate != null; candidate = candidate.parent()) {
            if (isInclusiveAncestor(candidate, second)) return candidate;
        }
        return null;
    }

    private void dispatchDoubleClickIfRepeated(HtmlNode target, double x, double y) {
        InputSessionState state = state();
        long now = session.clock().millis();
        if (state.lastClickNode == target && now - state.lastClickTime <= DOUBLE_CLICK_INTERVAL_MS) {
            state.lastClickNode = null;
            target.dispatchEvent(CoreEvent.doubleClick(x, y, false, false, false, false));
        } else {
            state.lastClickNode = target;
            state.lastClickTime = now;
        }
    }

    private DefaultActionContext createClickDefaults(double x, double y, SceneHit clickedHit,
                                                     int button, ClickSink clickSink) {
        return new DefaultActionContext() {
            @Override
            public void onAttributeChanged(HtmlNode node, String attrName, String attrValue) {
                session.edits().attribute(node.key(), attrName, attrValue, attrValue == null);
                if ("checked".equalsIgnoreCase(attrName)) {
                    String val = Boolean.toString(attrValue != null);
                    submitInput(node.key(), val);
                    if (clickSink != null) clickSink.inputChanged(node.key(), val);
                }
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

            @Override
            public void executeFormAction(HtmlNode form, String actionType) {
                String act = form.getAttribute(actionType);
                if (act != null && clickSink != null) clickSink.action(act, clickedHit, button);
            }
        };
    }

    // ------------------------------------------------------------------
    // レンジ・ドラッグ
    // ------------------------------------------------------------------

    private void startDragInteraction(EngineView session, SceneHit hit, HtmlNode pressed) {
        boolean isRange = isRangeNode(hit.node(), hit.layer());
        if (!isRange && !hasDragHandler(hit.layer(), pressed)) return;

        InputSessionState state = state();
        state.draggingId = hit.baseId();
        state.draggingScrollbarPart = "";
        state.lastSentX = hit.localX();
        state.lastSentY = hit.localY();

        if (isRange) {
            state.lastRatio = rangeRatio(hit.localX(), hit.width());
            state.lastRangeText = generateRangeText(rangeMinMaxText(hit.node(), hit.layer()), state.lastRatio);
            updateInputLocally(state.draggingId, state.lastRangeText);
            dispatchRangeInput(session, state.draggingId, rangeValue(state.lastRangeText));
        } else if (pressed != null) {
            pressed.dispatchEvent(CoreEvent.mouse("dragstart", hit.localX(), hit.localY(), 0, 1, false, false, false, false, null));
        }
    }

    private static boolean isRangeNode(HtmlNode node, SceneLayer layer) {
        if (com.nishiyu.enderframelib.core.dom.node.ElementTraits.isRangeInput(node)) return true;
        return layer != null && layer.node != null
                && com.nishiyu.enderframelib.core.dom.node.ElementTraits.isInputTag(layer.node.tag)
                && "range".equalsIgnoreCase(layer.values().attr("type", "").trim());
    }

    private static String rangeMinMaxText(HtmlNode node, SceneLayer layer) {
        String min = layer != null ? layer.values().attr("min", "") : "";
        if (min.isEmpty() && node != null) min = node.getAttributeOr("min", "0");
        String max = layer != null ? layer.values().attr("max", "") : "";
        if (max.isEmpty() && node != null) max = node.getAttributeOr("max", "100");
        return "0:" + (min.isEmpty() ? "0" : min) + ":" + (max.isEmpty() ? "100" : max);
    }

    private static boolean hasDragHandler(SceneLayer layer, HtmlNode pressed) {
        if (layer != null && layer.values().hasEventHandlers() && hasEvent(layer.values().attrs().keySet(), "ondrag")) return true;
        if (pressed != null && hasEvent(pressed.getAttributeNames(), "ondrag")) return true;
        var custom = layer != null && layer.style != null ? layer.style.typed().custom : null;
        return custom != null && hasEvent(custom.asMap().keySet(), "ondrag");
    }

    private static boolean hasEvent(java.util.Collection<String> names, String eventName) {
        if (names == null || names.isEmpty()) return false;
        for (String key : names) {
            if (key.equalsIgnoreCase(eventName)) return true;
        }
        return false;
    }

    private static void dispatchRangeInput(EngineView session, String baseId, String value) {
        HtmlNode slider = session.findNode(baseId);
        if (slider == null) return;
        slider.setAttribute("value", value);
        slider.dispatchEvent(new CoreUIEvent("input", true, false, 0));
    }

    private static String rangeValue(String rangeText) {
        return rangeText.split(":")[0];
    }

    private static String generateRangeText(String oldText, float ratio) {
        float min = 0, max = 100;
        String[] parts = (oldText != null ? oldText : "").split(":");
        if (parts.length >= 3) {
            try {
                min = Float.parseFloat(parts[1]);
                max = Float.parseFloat(parts[2]);
            } catch (NumberFormatException ignored) {}
        }
        int newVal = Math.round(min + (max - min) * ratio);
        return newVal + ":" + min + ":" + max;
    }

    private void finishDrag(EngineView session, InputSessionState state) {
        if (state.draggingId.isEmpty()) return;

        HtmlNode dragged = session.findInteractiveNode(state.draggingId);
        if (state.lastRatio >= 0 && !state.lastRangeText.isEmpty()) {
            String value = rangeValue(state.lastRangeText);
            if (dragged != null) {
                dispatchRangeInput(session, state.draggingId, value);
                dragged.dispatchEvent(new CoreUIEvent("change", true, false, 0));
            }
            state.lastSubmittedId = state.draggingId;
            state.lastSubmittedText = state.lastRangeText;
            state.lastSubmitTime = session.clock().millis();
        }
        if (dragged != null) {
            dragged.dispatchEvent(CoreEvent.mouse("dragend", state.lastSentX, state.lastSentY, 0, 0, false, false, false, false, null));
        }
        state.draggingId = "";
        state.lastRatio = -1.0f;
        state.lastRangeText = "";
    }

    // ------------------------------------------------------------------
    // ローカル上書き・サーバー値の保持
    // ------------------------------------------------------------------

    public void applyLocalOverrides() {
        InputSessionState state = state();
        for (Map.Entry<String, String> entry : state.localInputCache.entrySet()) {
            session.edits().value(entry.getKey(), entry.getValue());
        }
        if (!state.draggingId.isEmpty() && !state.lastRangeText.isEmpty()) {
            session.edits().value(state.draggingId, state.lastRangeText);
        }
        if (session.clock().millis() - state.lastSubmitTime < 1500 && !state.lastSubmittedId.isEmpty()) {
            session.edits().value(state.lastSubmittedId, state.lastSubmittedText);
        }
        String hoveredId = hoveredId();
        if (mutateDomOnHover() && !hoveredId.isEmpty()) {
            session.edits().attribute(hoveredId, "hover", "true", false);
        }
        // 編集中の欄の文字は TextEditController が打つたびに localInputCache へ書くので、上の繰り返しが戻す（M4-3a）
    }

    public void syncServerValueOverride(String elementId, String newValue) {
        if (elementId == null) return;
        String baseId = elementId;
        InputSessionState state = state();
        if (state.localInputCache.containsKey(baseId)) {
            state.localInputCache.put(baseId, newValue != null ? newValue : "");
        }
    }

    public String hoveredId() {
        HtmlNode hovered = session.interactionState().hoveredNode();
        return hovered != null ? hovered.key() : "";
    }

    // ------------------------------------------------------------------
    // キー名
    // ------------------------------------------------------------------

    public static String glfwKeyToDomKey(int keyCode) {
        return switch (keyCode) {
            case Keys.ENTER, Keys.KP_ENTER -> "Enter";
            case Keys.ESCAPE -> "Escape";
            case Keys.BACKSPACE -> "Backspace";
            case Keys.TAB -> "Tab";
            case Keys.SPACE -> " ";
            case Keys.UP -> "ArrowUp"; case Keys.DOWN -> "ArrowDown";
            case Keys.LEFT -> "ArrowLeft"; case Keys.RIGHT -> "ArrowRight";
            case Keys.PAGE_UP -> "PageUp"; case Keys.PAGE_DOWN -> "PageDown";
            case Keys.HOME -> "Home"; case Keys.END -> "End";
            case Keys.DELETE -> "Delete";
            default -> { String name = Keys.nameOf(keyCode); yield (name != null && !name.isEmpty()) ? name : "Unidentified"; }
        };
    }

    public static String glfwKeyToDomCode(int keyCode) {
        return switch (keyCode) {
            case Keys.ENTER -> "Enter"; case Keys.KP_ENTER -> "NumpadEnter";
            case Keys.ESCAPE -> "Escape"; case Keys.BACKSPACE -> "Backspace";
            case Keys.TAB -> "Tab"; case Keys.SPACE -> "Space";
            case Keys.UP -> "ArrowUp"; case Keys.DOWN -> "ArrowDown";
            case Keys.LEFT -> "ArrowLeft"; case Keys.RIGHT -> "ArrowRight";
            case Keys.PAGE_UP -> "PageUp"; case Keys.PAGE_DOWN -> "PageDown";
            case Keys.HOME -> "Home"; case Keys.END -> "End";
            case Keys.DELETE -> "Delete";
            default -> "Key" + keyCode;
        };
    }

    public static String editingInputType(int keyCode, int modifiers, boolean multiLine) {
        boolean ctrl = (modifiers & Keys.MOD_CONTROL) != 0;
        if (keyCode == Keys.BACKSPACE) return ctrl ? "deleteWordBackward" : "deleteContentBackward";
        if (keyCode == Keys.DELETE) return ctrl ? "deleteWordForward" : "deleteContentForward";
        if (ctrl && keyCode == Keys.V) return "insertFromPaste";
        if (ctrl && keyCode == Keys.X) return "deleteByCut";
        if (multiLine && (keyCode == Keys.ENTER || keyCode == Keys.KP_ENTER)) return "insertLineBreak";
        return null;
    }
}

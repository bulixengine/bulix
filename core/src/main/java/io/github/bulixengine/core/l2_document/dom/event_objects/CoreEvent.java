package io.github.bulixengine.core.l2_document.dom.event_objects;

import io.github.bulixengine.core.l2_document.dom.dom_types.PointerSample;
import io.github.bulixengine.api.event.CompositionEvent;
import io.github.bulixengine.api.event.CustomEvent;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.transfer.DataTransfer;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.event.FocusEvent;
import io.github.bulixengine.api.form.FormDataEvent;
import io.github.bulixengine.api.transfer.InputEvent;
import io.github.bulixengine.api.event.KeyboardEvent;
import io.github.bulixengine.api.event.MouseEvent;
import io.github.bulixengine.api.event.PointerEvent;
import io.github.bulixengine.api.selection.StaticRange;
import io.github.bulixengine.api.form.SubmitEvent;
import io.github.bulixengine.api.event.WheelEvent;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.api.event.EventTarget;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.form.FormData;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.List;

/**
 * WHATWG DOM Standard §2.2 Interface Event の具象実装。
 */
public class CoreEvent implements Event {

    private final String type;
    private final boolean bubbles;
    private final boolean cancelable;
    private boolean composed;
    /** 最初に配送したときの文書の時刻（ビューの時計。注入した時計ならその時刻）。配送の前に読まれたら、そのときの実時計。 */
    private double timeStamp = Double.NaN;

    private EventTarget target;
    private EventTarget currentTarget;
    private short eventPhase = NONE;
    private boolean defaultPrevented = false;
    private boolean isTrusted = false;

    private boolean stopPropagation = false;
    private boolean stopImmediatePropagation = false;
    private boolean inPassiveListener = false;
    /** 配送の途中か（DOM Standard §2.2 の dispatch flag）。 */
    private boolean dispatching;
    private List<EventTarget> composedPath = Collections.emptyList();

    public CoreEvent(String type, boolean bubbles, boolean cancelable, boolean composed) {
        this.type = type != null ? type : "";
        this.bubbles = bubbles;
        this.cancelable = cancelable;
        this.composed = composed;
    }

    public CoreEvent(String type, boolean bubbles, boolean cancelable) {
        this(type, bubbles, cancelable, false);
    }

    public CoreEvent(String type) {
        this(type, false, false, false);
    }

    @Override
    public String getType() {
        return type;
    }

    @Nullable
    @Override
    public EventTarget getTarget() {
        return target;
    }

    /** {@code target} へ配り始める。 */
    public void begin(EventTarget target) {
        requireIdle();
        dispatching = true;
        this.target = target;
    }

    /** 配り終えた（止めた印も戻す。DOM Standard §2.9 の 7〜10）。 */
    public void finish() {
        dispatching = false;
        stopPropagation = stopImmediatePropagation = false;
        eventPhase = NONE;
        currentTarget = null;
    }

    /** 頁のコードが送る（公開の {@code dispatchEvent}。DOM Standard §2.7）: 配送の途中のイベントは送れず、利用者の操作の印は消える。 */
    public static void sentByPage(Event event) {
        if (!(event instanceof CoreEvent e)) return;
        e.requireIdle();
        e.isTrusted = false;
    }

    private void requireIdle() {
        if (dispatching) throw new DOMException("The event is already being dispatched.", "InvalidStateError", DOMException.INVALID_STATE_ERR);
    }

    @Nullable
    @Override
    public EventTarget getCurrentTarget() {
        return currentTarget;
    }

    public void setCurrentTarget(EventTarget currentTarget) {
        this.currentTarget = currentTarget;
    }

    @Override
    public List<EventTarget> composedPath() {
        return Collections.unmodifiableList(composedPath);
    }

    /** 呼び出し側がこれ以上書き換えないリストを、複写せずそのまま保持する。 */
    public void setComposedPathOwned(List<EventTarget> path) {
        this.composedPath = path != null ? path : Collections.emptyList();
    }

    @Override
    public short getEventPhase() {
        return eventPhase;
    }

    public void setEventPhase(short eventPhase) {
        this.eventPhase = eventPhase;
    }

    @Override
    public void stopPropagation() {
        this.stopPropagation = true;
    }

    public boolean isPropagationStopped() {
        return stopPropagation;
    }

    @Override
    public void stopImmediatePropagation() {
        this.stopPropagation = true;
        this.stopImmediatePropagation = true;
    }

    public boolean isImmediatePropagationStopped() {
        return stopImmediatePropagation;
    }

    @Override
    public boolean isBubbles() {
        return bubbles;
    }

    @Override
    public boolean isCancelable() {
        return cancelable;
    }

    @Override
    public void preventDefault() {
        if (cancelable && !inPassiveListener) {
            this.defaultPrevented = true;
        }
    }

    @Override
    public boolean isDefaultPrevented() {
        return defaultPrevented;
    }

    @Override
    public boolean isComposed() {
        return composed;
    }

    @Override
    public boolean isTrusted() {
        return isTrusted;
    }

    /** ユーザーエージェントが生成したイベントとして印を付ける。UI Events では mouseenter / mouseleave 以外は composed。 */
    public void markTrusted(boolean composed) {
        this.isTrusted = true;
        this.composed = composed;
    }

    @Override
    public double getTimeStamp() {
        if (Double.isNaN(timeStamp)) timeStamp = Clock.SYSTEM.now(); // 文書へ配送する前に読まれた（作っただけのイベント）
        return timeStamp;
    }

    /** 配送の入口が、まだ時刻の無いイベントに文書の時刻を付ける（同じイベントを配送し直しても変えない）。 */
    public void stampIfUnset(double docTimeMs) {
        if (Double.isNaN(timeStamp)) timeStamp = docTimeMs;
    }

    public void setInPassiveListener(boolean inPassiveListener) {
        this.inPassiveListener = inPassiveListener;
    }

    // ==========================================
    // UI Events 実装クラス群
    // ==========================================

    public static class CoreMouseEvent extends CoreUIEvent implements MouseEvent {
        private final double screenX;
        private final double screenY;
        private final double clientX;
        private final double clientY;
        private final boolean ctrlKey;
        private final boolean shiftKey;
        private final boolean altKey;
        private final boolean metaKey;
        private final short button;
        private final short buttons;
        private final EventTarget relatedTarget;
        private double movementX, movementY;

        public CoreMouseEvent(String type, boolean bubbles, boolean cancelable, int detail,
                              double screenX, double screenY, double clientX, double clientY,
                              boolean ctrlKey, boolean shiftKey, boolean altKey, boolean metaKey,
                              short button, short buttons, @Nullable EventTarget relatedTarget) {
            super(type, bubbles, cancelable, detail);
            this.screenX = screenX;
            this.screenY = screenY;
            this.clientX = clientX;
            this.clientY = clientY;
            this.ctrlKey = ctrlKey;
            this.shiftKey = shiftKey;
            this.altKey = altKey;
            this.metaKey = metaKey;
            this.button = button;
            this.buttons = buttons;
            this.relatedTarget = relatedTarget;
        }

        @Override public double getScreenX() { return screenX; }
        @Override public double getScreenY() { return screenY; }
        @Override public double getClientX() { return clientX; }
        @Override public double getClientY() { return clientY; }
        @Override public double getMovementX() { return movementX; }
        @Override public double getMovementY() { return movementY; }

        /** 前の移動のイベントからの移動量を付ける（移動のイベントを作った入力だけ）。 */
        public void moved(double dx, double dy) {
            movementX = dx;
            movementY = dy;
        }
        @Override public boolean isCtrlKey() { return ctrlKey; }
        @Override public boolean isShiftKey() { return shiftKey; }
        @Override public boolean isAltKey() { return altKey; }
        @Override public boolean isMetaKey() { return metaKey; }
        @Override public short getButton() { return button; }
        @Override public short getButtons() { return buttons; }
        @Nullable @Override public EventTarget getRelatedTarget() { return relatedTarget; }
    }

    public static class CorePointerEvent extends CoreMouseEvent implements PointerEvent {
        private final int pointerId;
        private final double width;
        private final double height;
        private final float pressure;
        private final String pointerType;
        private final boolean primary;

        public CorePointerEvent(String type, boolean bubbles, boolean cancelable, int detail,
                                double screenX, double screenY, double clientX, double clientY,
                                boolean ctrlKey, boolean shiftKey, boolean altKey, boolean metaKey,
                                short button, short buttons, @Nullable EventTarget relatedTarget,
                                int pointerId, double width, double height, float pressure,
                                String pointerType, boolean primary) {
            super(type, bubbles, cancelable, detail, screenX, screenY, clientX, clientY,
                    ctrlKey, shiftKey, altKey, metaKey, button, buttons, relatedTarget);
            this.pointerId = pointerId;
            this.width = width;
            this.height = height;
            this.pressure = pressure;
            this.pointerType = pointerType != null ? pointerType : "mouse";
            this.primary = primary;
        }

        @Override public int getPointerId() { return pointerId; }
        @Override public double getWidth() { return width; }
        @Override public double getHeight() { return height; }
        @Override public float getPressure() { return pressure; }
        @Override public String getPointerType() { return pointerType; }
        @Override public boolean isPrimary() { return primary; }
    }

    public static class CoreWheelEvent extends CoreMouseEvent implements WheelEvent {
        private final double deltaX;
        private final double deltaY;
        private final double deltaZ;
        private final int deltaMode;

        public CoreWheelEvent(String type, boolean bubbles, boolean cancelable, int detail,
                              double screenX, double screenY, double clientX, double clientY,
                              boolean ctrlKey, boolean shiftKey, boolean altKey, boolean metaKey,
                              short button, short buttons, @Nullable EventTarget relatedTarget,
                              double deltaX, double deltaY, double deltaZ, int deltaMode) {
            super(type, bubbles, cancelable, detail, screenX, screenY, clientX, clientY,
                    ctrlKey, shiftKey, altKey, metaKey, button, buttons, relatedTarget);
            this.deltaX = deltaX;
            this.deltaY = deltaY;
            this.deltaZ = deltaZ;
            this.deltaMode = deltaMode;
        }

        @Override public double getDeltaX() { return deltaX; }
        @Override public double getDeltaY() { return deltaY; }
        @Override public double getDeltaZ() { return deltaZ; }
        @Override public int getDeltaMode() { return deltaMode; }
    }

    public static class CoreKeyboardEvent extends CoreUIEvent implements KeyboardEvent {
        private final String key;
        private final String code;
        private final int location;
        private final boolean ctrlKey;
        private final boolean shiftKey;
        private final boolean altKey;
        private final boolean metaKey;
        private final boolean repeat;
        private final boolean composing;

        public CoreKeyboardEvent(String type, boolean bubbles, boolean cancelable,
                                 String key, String code, int location,
                                 boolean ctrlKey, boolean shiftKey, boolean altKey, boolean metaKey,
                                 boolean repeat, boolean composing) {
            super(type, bubbles, cancelable, 0);
            this.key = key != null ? key : "";
            this.code = code != null ? code : "";
            this.location = location;
            this.ctrlKey = ctrlKey;
            this.shiftKey = shiftKey;
            this.altKey = altKey;
            this.metaKey = metaKey;
            this.repeat = repeat;
            this.composing = composing;
        }

        @Override public String getKey() { return key; }
        @Override public String getCode() { return code; }
        @Override public int getLocation() { return location; }
        @Override public boolean isCtrlKey() { return ctrlKey; }
        @Override public boolean isShiftKey() { return shiftKey; }
        @Override public boolean isAltKey() { return altKey; }
        @Override public boolean isMetaKey() { return metaKey; }
        @Override public boolean isRepeat() { return repeat; }
        @Override public boolean isComposing() { return composing; }
    }

    public static class CoreFocusEvent extends CoreUIEvent implements FocusEvent {
        private final EventTarget relatedTarget;

        public CoreFocusEvent(String type, boolean bubbles, boolean cancelable, @Nullable EventTarget relatedTarget) {
            super(type, bubbles, cancelable, 0);
            this.relatedTarget = relatedTarget;
        }

        @Nullable
        @Override
        public EventTarget getRelatedTarget() {
            return relatedTarget;
        }
    }

    public static class CoreInputEvent extends CoreUIEvent implements InputEvent {
        private final String data;
        private final boolean composing;
        private final String inputType;
        private final List<StaticRange> targetRanges;
        @Nullable
        private final DataTransfer dataTransfer;

        CoreInputEvent(String type, boolean bubbles, boolean cancelable,
                       @Nullable String data, @Nullable DataTransfer dataTransfer, boolean composing, String inputType,
                       List<StaticRange> targetRanges) {
            super(type, bubbles, cancelable, 0);
            this.data = data;
            this.dataTransfer = dataTransfer;
            this.composing = composing;
            this.inputType = inputType != null ? inputType : "";
            this.targetRanges = targetRanges == null || targetRanges.isEmpty() ? List.of() : List.copyOf(targetRanges);
        }

        @Nullable @Override public String getData() { return data; }
        @Nullable @Override public DataTransfer getDataTransfer() { return dataTransfer; }
        @Override public boolean isComposing() { return composing; }
        @Override public String getInputType() { return inputType; }
        @Override public List<StaticRange> getTargetRanges() { return targetRanges; }
    }

    public static class CoreCompositionEvent extends CoreUIEvent implements CompositionEvent {
        private final String data;

        public CoreCompositionEvent(String type, boolean bubbles, boolean cancelable, String data) {
            super(type, bubbles, cancelable, 0);
            this.data = data != null ? data : "";
        }

        @Override
        public String getData() {
            return data;
        }
    }

    public static class CoreCustomEvent extends CoreEvent implements CustomEvent {
        private final Object detail;

        public CoreCustomEvent(String type, boolean bubbles, boolean cancelable, @Nullable Object detail) {
            this(type, bubbles, cancelable, false, detail);
        }

        public CoreCustomEvent(String type, boolean bubbles, boolean cancelable, boolean composed, @Nullable Object detail) {
            super(type, bubbles, cancelable, composed);
            this.detail = detail;
        }

        @Nullable
        @Override
        public Object getDetail() {
            return detail;
        }
    }

    public static class CoreFormDataEvent extends CoreEvent implements FormDataEvent {
        private final FormData formData;

        public CoreFormDataEvent(FormData formData) {
            super("formdata", true, false);
            this.formData = formData != null ? formData : new FormData();
        }

        @Override
        public FormData getFormData() {
            return formData;
        }
    }

    public static class CoreSubmitEvent extends CoreEvent implements SubmitEvent {
        private final HTMLElement submitter;

        public CoreSubmitEvent(@Nullable HTMLElement submitter) {
            super("submit", true, true);
            this.submitter = submitter;
        }

        @Nullable
        @Override
        public HTMLElement getSubmitter() {
            return submitter;
        }
    }

    // ==========================================
    // イベント生成ファクトリ（旧 UiEvents / DomEvent の統合）
    // ==========================================

    /** エンジンが送る、型を持たないイベント（{@code isTrusted}。{@code composed} でない）。 */
    public static CoreEvent trusted(String type, boolean bubbles, boolean cancelable) {
        CoreEvent ev = new CoreEvent(type, bubbles, cancelable);
        ev.markTrusted(false);
        return ev;
    }

    public static PointerEvent pointer(String type, double clientX, double clientY, int button, PointerSample p,
                                           @Nullable EventTarget relatedTarget) {
        boolean bubbles = !"pointerenter".equals(type) && !"pointerleave".equals(type);
        boolean cancelable = !"pointerenter".equals(type) && !"pointerleave".equals(type) && !"pointercancel".equals(type);
        CorePointerEvent ev = new CorePointerEvent(
                type, bubbles, cancelable, 1,
                clientX, clientY, clientX, clientY,
                p.ctrl(), p.shift(), p.alt(), p.meta(),
                (short) button, (short) p.buttons(), relatedTarget,
                p.id(), 1.0, 1.0, 0.5f, p.type(), true
        );
        ev.markTrusted(bubbles);
        ev.stampIfUnset(p.time());
        return ev;
    }

    public static MouseEvent mouse(String type, double clientX, double clientY, int button, PointerSample p,
                                       @Nullable EventTarget relatedTarget) {
        boolean bubbles = !"mouseenter".equals(type) && !"mouseleave".equals(type);
        boolean cancelable = !"mouseenter".equals(type) && !"mouseleave".equals(type);
        CoreMouseEvent ev = new CoreMouseEvent(
                type, bubbles, cancelable, 1,
                clientX, clientY, clientX, clientY,
                p.ctrl(), p.shift(), p.alt(), p.meta(),
                (short) button, (short) p.buttons(), relatedTarget
        );
        ev.markTrusted(bubbles);
        ev.stampIfUnset(p.time());
        return ev;
    }

    /** 2 回目のクリックの後に送る {@code dblclick}（{@code detail} は連続回数 2）。 */
    public static MouseEvent doubleClick(double clientX, double clientY, PointerSample p) {
        CoreMouseEvent ev = new CoreMouseEvent(
                "dblclick", true, true, 2,
                clientX, clientY, clientX, clientY,
                p.ctrl(), p.shift(), p.alt(), p.meta(),
                (short) 0, (short) p.buttons(), null
        );
        ev.markTrusted(true);
        ev.stampIfUnset(p.time());
        return ev;
    }

    public static WheelEvent wheel(double clientX, double clientY, double deltaX, double deltaY, PointerSample p) {
        CoreWheelEvent ev = new CoreWheelEvent(
                "wheel", true, true, 0,
                clientX, clientY, clientX, clientY,
                p.ctrl(), p.shift(), p.alt(), p.meta(),
                (short) 0, (short) p.buttons(), null,
                deltaX, deltaY, 0.0, WheelEvent.DOM_DELTA_PIXEL
        );
        ev.markTrusted(true);
        ev.stampIfUnset(p.time());
        return ev;
    }

    public static KeyboardEvent keyboard(String type, String key, String code, int location,
                                             boolean ctrlKey, boolean shiftKey, boolean altKey, boolean metaKey,
                                             boolean repeat, boolean composing) {
        CoreKeyboardEvent ev = new CoreKeyboardEvent(
                type, true, true,
                key, code, location,
                ctrlKey, shiftKey, altKey, metaKey,
                repeat, composing
        );
        ev.markTrusted(true);
        return ev;
    }

    public static FocusEvent focus(String type, @Nullable EventTarget relatedTarget) {
        boolean bubbles = "focusin".equals(type) || "focusout".equals(type);
        CoreFocusEvent ev = new CoreFocusEvent(type, bubbles, false, relatedTarget);
        ev.markTrusted(true);
        return ev;
    }

    public static InputEvent input(String type, @Nullable String data, boolean composing, String inputType) {
        return input(type, data, null, composing, inputType, List.of());
    }

    /** {@code dataTransfer} は、貼り付けたか落とした中身（{@code data} とどちらか一方）。 */
    public static InputEvent input(String type, @Nullable String data, @Nullable DataTransfer dataTransfer, boolean composing, String inputType,
                                   List<StaticRange> targetRanges) {
        boolean cancelable = "beforeinput".equals(type) && !composing;
        CoreInputEvent ev = new CoreInputEvent(
                type, true, cancelable, data, dataTransfer, composing, inputType, targetRanges
        );
        ev.markTrusted(true);
        return ev;
    }

    public static MouseEvent click(int button) {
        return click(0, 0, button);
    }

    public static MouseEvent click(double clientX, double clientY, int button) {
        return click(clientX, clientY, button, PointerSample.MOUSE);
    }

    /** ポインターの状態 {@code p} で押した {@code click}。 */
    public static MouseEvent click(double clientX, double clientY, int button, PointerSample p) {
        CoreMouseEvent ev = new CoreMouseEvent(
                "click", true, true, 1,
                clientX, clientY, clientX, clientY,
                p.ctrl(), p.shift(), p.alt(), p.meta(),
                (short) button, (short) p.buttons(), null
        );
        ev.markTrusted(true);
        ev.stampIfUnset(p.time());
        return ev;
    }

    public static InputEvent input(String value) {
        return input("input", value, false, "insertText");
    }

    public static CoreEvent change() {
        CoreEvent ev = new CoreEvent("change", true, false);
        ev.markTrusted(true);
        return ev;
    }

    public static CoreCompositionEvent composition(String type, String data) {
        CoreCompositionEvent ev = new CoreCompositionEvent(type, true, false, data);
        ev.markTrusted(true);
        return ev;
    }

    public static CoreSubmitEvent submit() {
        return submit(null);
    }

    public static CoreSubmitEvent submit(@Nullable HTMLElement submitter) {
        CoreSubmitEvent ev = new CoreSubmitEvent(submitter);
        ev.markTrusted(true);
        return ev;
    }
}

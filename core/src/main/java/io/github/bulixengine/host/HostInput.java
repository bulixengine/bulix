package io.github.bulixengine.host;

import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DropEffect;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * ビューへ渡す入力 1 つ（不変の値。{@link ViewInput#dispatch}）。座標はビューの左上を原点にした CSS px。キーは DOM の
 * {@code KeyboardEvent} と同じく、配列で決まる文字の名前 {@code key}（{@code "a"}・{@code "Enter"}・{@code "ArrowUp"}）と、物理の位置の名前
 * {@code code}（{@code "KeyA"}・{@code "Enter"}・{@code "ArrowUp"}）で渡す（UI Events KeyboardEvent key / code の値）。窓の API の
 * キーの番号から名前への変換はアダプターが行う。
 */
@ApiStatus.AvailableSince("2.0")
public sealed interface HostInput {

    /** キーの押下（{@code keydown}）。{@code modifiers} は {@link KeyMods} のビット。 */
    static Key keyDown(String key, String code, int modifiers) {
        return key(true, key, code, modifiers, false);
    }

    /** キーの解放（{@code keyup}）。 */
    static Key keyUp(String key, String code, int modifiers) {
        return key(false, key, code, modifiers, false);
    }

    /**
     * キー（{@code keydown}・{@code keyup}）。
     *
     * @param down      押下なら true
     * @param key       配列で決まる名前（DOM の {@code key}。知らなければ {@code "Unidentified"}）
     * @param code      物理の位置の名前（DOM の {@code code}。知らなければ {@code "Unidentified"}）
     * @param modifiers {@link KeyMods} のビット
     * @param repeat    押し続けた繰り返し
     */
    static Key key(boolean down, String key, String code, int modifiers, boolean repeat) {
        return new Key(down, key, code, modifiers, repeat);
    }

    /** 確定した文字（フォーカスのあるテキスト欄へ入る）。IME の変換の途中なら、未確定の文字とは別に入り、変換は続く（変換の確定は {@link #compositionEnd}）。 */
    static Text text(String text) {
        return new Text(text);
    }

    /** ポインターの移動。修飾キーと押しているボタンは、ビューが押下を受けてまだ離されていないものになる（{@link PointerState#DEFAULT}）。 */
    static PointerMove pointerMove(double x, double y) {
        return pointerMove(x, y, PointerState.DEFAULT);
    }

    /** ポインターの移動（起きたときの状態を添える）。 */
    static PointerMove pointerMove(double x, double y, PointerState state) {
        return new PointerMove(x, y, state);
    }

    /** ポインターのボタンの押下・解放（最後に動かした位置で。{@link #pointerButton(MouseButton, boolean, PointerState)}）。 */
    static PointerButton pointerButton(MouseButton button, boolean down) {
        return pointerButton(button, down, PointerState.DEFAULT);
    }

    /**
     * ポインターのボタンの押下・解放（起きたときの状態を添える）。位置は {@link PointerState#id} のポインターが最後に動いた所
     * （{@link #pointerMove}）で、その識別子がまだ動いていなければ今のポインターの所。押せるポインターは同時に 1 つで、ほかの識別子の
     * 押下・解放は、押しているものが離すかビューの外へ出るまで何もしない。
     */
    static PointerButton pointerButton(MouseButton button, boolean down, PointerState state) {
        return new PointerButton(button, down, state);
    }

    /** ポインターがビューの外へ出た。 */
    static PointerLeave pointerLeave() {
        return pointerLeave(PointerState.DEFAULT);
    }

    /** ポインターがビューの外へ出た（起きたときの状態を添える）。今の位置を決めているのが別の識別子のポインターなら、{@code :hover} は変わらない。 */
    static PointerLeave pointerLeave(PointerState state) {
        return new PointerLeave(state);
    }

    /** ホイール（最後に動かした位置で。目盛りの数。上・左に回すと正）。 */
    static Wheel wheel(double notchesX, double notchesY) {
        return wheel(notchesX, notchesY, PointerState.DEFAULT);
    }

    /** ホイール（起きたときの状態を添える。Ctrl＋ホイールの拡大など）。 */
    static Wheel wheel(double notchesX, double notchesY, PointerState state) {
        return new Wheel(notchesX, notchesY, state);
    }

    /** キー（{@link HostInput#key}）。入力の型は全て、項目が後の版で増えうるので record にしない（BX-373・BX-374）。 */
    final class Key implements HostInput {
        private final boolean down;
        private final String key;
        private final String code;
        private final int modifiers;
        private final boolean repeat;

        private Key(boolean down, String key, String code, int modifiers, boolean repeat) {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(code, "code");
            if (key.isEmpty() || code.isEmpty()) throw new IllegalArgumentException("key and code must not be empty (use \"Unidentified\")");
            this.down = down;
            this.key = key;
            this.code = code;
            this.modifiers = modifiers;
            this.repeat = repeat;
        }

        public boolean down() { return down; }

        public String key() { return key; }

        public String code() { return code; }

        public int modifiers() { return modifiers; }

        public boolean repeat() { return repeat; }

        /** 修飾キー {@code mod}（{@link KeyMods}）を押しているか。 */
        public boolean has(int mod) {
            return (modifiers & mod) != 0;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key e && down == e.down && key.equals(e.key) && code.equals(e.code) && modifiers == e.modifiers && repeat == e.repeat;
        }

        @Override
        public int hashCode() {
            return Objects.hash(down, key, code, modifiers, repeat);
        }

        @Override
        public String toString() {
            return "Key[down=" + down + ", key=" + key + ", code=" + code + ", modifiers=" + modifiers + ", repeat=" + repeat + "]";
        }
    }

    /** 確定した文字列（{@link HostInput#text}。1 文字以上。テキスト欄に入るのは {@code beforeinput} が止められなかったとき）。 */
    final class Text implements HostInput {
        private final String text;

        private Text(String text) {
            Objects.requireNonNull(text, "text");
            if (text.isEmpty()) throw new IllegalArgumentException("text must not be empty");
            this.text = text;
        }

        public String text() { return text; }

        @Override
        public boolean equals(Object o) {
            return o instanceof Text e && text.equals(e.text);
        }

        @Override
        public int hashCode() {
            return Objects.hash(text);
        }

        @Override
        public String toString() {
            return "Text[text=" + text + "]";
        }
    }

    /** ポインターの移動（{@link HostInput#pointerMove(double, double)}）。 */
    final class PointerMove implements HostInput {
        private final double x;
        private final double y;
        private final PointerState state;

        private PointerMove(double x, double y, PointerState state) {
            if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("coordinates must be finite");
            Objects.requireNonNull(state, "state");
            this.x = x;
            this.y = y;
            this.state = state;
        }

        public double x() { return x; }

        public double y() { return y; }

        public PointerState state() { return state; }

        @Override
        public boolean equals(Object o) {
            return o instanceof PointerMove e && Double.compare(x, e.x) == 0 && Double.compare(y, e.y) == 0 && state.equals(e.state);
        }

        @Override
        public int hashCode() {
            return Objects.hash(x, y, state);
        }

        @Override
        public String toString() {
            return "PointerMove[x=" + x + ", y=" + y + ", state=" + state + "]";
        }
    }

    /** ポインターのボタンの押下・解放（{@link HostInput#pointerButton(MouseButton, boolean)}）。 */
    final class PointerButton implements HostInput {
        private final MouseButton button;
        private final boolean down;
        private final PointerState state;

        private PointerButton(MouseButton button, boolean down, PointerState state) {
            Objects.requireNonNull(button, "button");
            Objects.requireNonNull(state, "state");
            this.button = button;
            this.down = down;
            this.state = state;
        }

        public MouseButton button() { return button; }

        public boolean down() { return down; }

        public PointerState state() { return state; }

        @Override
        public boolean equals(Object o) {
            return o instanceof PointerButton e && button.equals(e.button) && down == e.down && state.equals(e.state);
        }

        @Override
        public int hashCode() {
            return Objects.hash(button, down, state);
        }

        @Override
        public String toString() {
            return "PointerButton[button=" + button + ", down=" + down + ", state=" + state + "]";
        }
    }

    /** ポインターがビューの外へ出た（下の要素へ境界の事象を送り、{@code :hover} を外す。{@link HostInput#pointerLeave()}）。 */
    final class PointerLeave implements HostInput {
        private final PointerState state;

        private PointerLeave(PointerState state) {
            Objects.requireNonNull(state, "state");
            this.state = state;
        }

        public PointerState state() { return state; }

        @Override
        public boolean equals(Object o) {
            return o instanceof PointerLeave e && state.equals(e.state);
        }

        @Override
        public int hashCode() {
            return Objects.hash(state);
        }

        @Override
        public String toString() {
            return "PointerLeave[state=" + state + "]";
        }
    }

    /** ホイール（{@link HostInput#wheel(double, double)}）。 */
    final class Wheel implements HostInput {
        private final double notchesX;
        private final double notchesY;
        private final PointerState state;

        private Wheel(double notchesX, double notchesY, PointerState state) {
            if (!Double.isFinite(notchesX) || !Double.isFinite(notchesY)) throw new IllegalArgumentException("notches must be finite");
            Objects.requireNonNull(state, "state");
            this.notchesX = notchesX;
            this.notchesY = notchesY;
            this.state = state;
        }

        public double notchesX() { return notchesX; }

        public double notchesY() { return notchesY; }

        public PointerState state() { return state; }

        @Override
        public boolean equals(Object o) {
            return o instanceof Wheel e && Double.compare(notchesX, e.notchesX) == 0 && Double.compare(notchesY, e.notchesY) == 0 && state.equals(e.state);
        }

        @Override
        public int hashCode() {
            return Objects.hash(notchesX, notchesY, state);
        }

        @Override
        public String toString() {
            return "Wheel[notchesX=" + notchesX + ", notchesY=" + notchesY + ", state=" + state + "]";
        }
    }

    /** IME の変換の開始（{@link HostInput#compositionStart}）。 */
    final class CompositionStart implements HostInput {
        private static final CompositionStart INSTANCE = new CompositionStart();

        private CompositionStart() {}

        @Override
        public String toString() {
            return "CompositionStart[]";
        }
    }

    /** IME の未確定の文字列の更新（{@link HostInput#compositionUpdate}）。 */
    final class CompositionUpdate implements HostInput {
        private final String data;
        private final int cursor;

        private CompositionUpdate(String data, int cursor) {
            Objects.requireNonNull(data, "data");
            if (cursor < 0 || cursor > data.length()) throw new IllegalArgumentException("cursor out of range: " + cursor);
            this.data = data;
            this.cursor = cursor;
        }

        public String data() { return data; }

        public int cursor() { return cursor; }

        @Override
        public boolean equals(Object o) {
            return o instanceof CompositionUpdate e && data.equals(e.data) && cursor == e.cursor;
        }

        @Override
        public int hashCode() {
            return Objects.hash(data, cursor);
        }

        @Override
        public String toString() {
            return "CompositionUpdate[data=" + data + ", cursor=" + cursor + "]";
        }
    }

    /** IME の確定（{@link HostInput#compositionEnd}）。 */
    final class CompositionEnd implements HostInput {
        private final String data;

        private CompositionEnd(String data) {
            Objects.requireNonNull(data, "data");
            this.data = data;
        }

        public String data() { return data; }

        @Override
        public boolean equals(Object o) {
            return o instanceof CompositionEnd e && data.equals(e.data);
        }

        @Override
        public int hashCode() {
            return Objects.hash(data);
        }

        @Override
        public String toString() {
            return "CompositionEnd[data=" + data + "]";
        }
    }

    /**
     * IME の変換の開始（{@code compositionstart}）。変換は、この時フォーカスのある編集の対象のもので、{@link #compositionEnd} まで続く。途中でフォーカスが離れたら、
     * 未確定の文字を確定してそこで終わる。対象が文書から外れるか文書が替わっても終わる。終わった変換の続きは、{@link #compositionEnd} か次の開始まで、どこにも入らない。
     * この時に編集の対象が無かった変換も同じで、後で欄がフォーカスを持っても入らず、使ったとは答えない（{@link InputResult#consumed}）。
     */
    static CompositionStart compositionStart() {
        return CompositionStart.INSTANCE;
    }

    /**
     * IME の未確定の文字列の更新（{@code compositionupdate}）。開始の知らせが無ければ、ここから変換が始まる。
     *
     * @param data   未確定の文字列
     * @param cursor 未確定の文字列の中のカーソルの位置（UTF-16 の単位。0〜{@code data.length()}）
     */
    static CompositionUpdate compositionUpdate(String data, int cursor) {
        return new CompositionUpdate(data, cursor);
    }

    /**
     * IME の確定（{@code compositionend}）。{@code data} が空なら変換の取り消し。始めた変換は、必ずこれで終える（{@link #compositionStart}）。変換の途中でなければ、
     * {@code data} をフォーカスのある編集の対象へ入れる（未確定の文字を出さない IME）。
     */
    static CompositionEnd compositionEnd(String data) {
        return new CompositionEnd(data);
    }

    /** 外からビューへドラッグが入った（{@code dragenter}。BX-361G）。 */
    @ApiStatus.AvailableSince("2.0")
    static DragEnter dragEnter(double x, double y, int modifiers, DragData data) {
        return new DragEnter(x, y, modifiers, data);
    }

    /** 外から入ったドラッグがビューの上を動いた（{@code dragover}。BX-361G）。 */
    @ApiStatus.AvailableSince("2.0")
    static DragOver dragOver(double x, double y, int modifiers, DragData data) {
        return new DragOver(x, y, modifiers, data);
    }

    /** 外から入ったドラッグがビューから出た（{@code dragleave}。BX-361G）。 */
    @ApiStatus.AvailableSince("2.0")
    static DragLeave dragLeave() {
        return DragLeave.INSTANCE;
    }

    /** 外から入ったドラッグがビューの上で落とされた（{@code drop}。BX-361G）。 */
    @ApiStatus.AvailableSince("2.0")
    static DragDrop dragDrop(double x, double y, int modifiers, DragData data) {
        return new DragDrop(x, y, modifiers, data);
    }

    /** ビューから外へ渡したドラッグが終わった（{@code dragend} の {@code dropEffect} を決める。BX-361G）。 */
    @ApiStatus.AvailableSince("2.0")
    static DragComplete dragComplete(DropEffect effect) {
        return new DragComplete(effect);
    }

    /** 外からビューへ入ったドラッグ（保護段階。{@code data} の中身は読まない。BX-361G）。 */
    @ApiStatus.AvailableSince("2.0")
    final class DragEnter implements HostInput {
        private final double x;
        private final double y;
        private final int modifiers;
        private final DragData data;

        private DragEnter(double x, double y, int modifiers, DragData data) {
            if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("coordinates must be finite");
            Objects.requireNonNull(data, "data");
            this.x = x;
            this.y = y;
            this.modifiers = modifiers;
            this.data = data;
        }

        public double x() { return x; }

        public double y() { return y; }

        public int modifiers() { return modifiers; }

        public DragData data() { return data; }

        @Override
        public boolean equals(Object o) {
            return o instanceof DragEnter e && Double.compare(x, e.x) == 0 && Double.compare(y, e.y) == 0 && modifiers == e.modifiers && data.equals(e.data);
        }

        @Override
        public int hashCode() {
            return Objects.hash(x, y, modifiers, data);
        }

        @Override
        public String toString() {
            return "DragEnter[x=" + x + ", y=" + y + ", modifiers=" + modifiers + ", data=" + data + "]";
        }
    }

    /** 外から入ったドラッグの移動（保護段階。{@code data} の中身は読まない。BX-361G）。 */
    @ApiStatus.AvailableSince("2.0")
    final class DragOver implements HostInput {
        private final double x;
        private final double y;
        private final int modifiers;
        private final DragData data;

        private DragOver(double x, double y, int modifiers, DragData data) {
            if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("coordinates must be finite");
            Objects.requireNonNull(data, "data");
            this.x = x;
            this.y = y;
            this.modifiers = modifiers;
            this.data = data;
        }

        public double x() { return x; }

        public double y() { return y; }

        public int modifiers() { return modifiers; }

        public DragData data() { return data; }

        @Override
        public boolean equals(Object o) {
            return o instanceof DragOver e && Double.compare(x, e.x) == 0 && Double.compare(y, e.y) == 0 && modifiers == e.modifiers && data.equals(e.data);
        }

        @Override
        public int hashCode() {
            return Objects.hash(x, y, modifiers, data);
        }

        @Override
        public String toString() {
            return "DragOver[x=" + x + ", y=" + y + ", modifiers=" + modifiers + ", data=" + data + "]";
        }
    }

    /** 外から入ったドラッグがビューから出た（BX-361G）。 */
    @ApiStatus.AvailableSince("2.0")
    final class DragLeave implements HostInput {
        private static final DragLeave INSTANCE = new DragLeave();

        private DragLeave() {}

        @Override
        public String toString() {
            return "DragLeave[]";
        }
    }

    /** 外から入ったドラッグのドロップ（受け入れる場合のみ {@code data} の中身を読む。BX-361G）。 */
    @ApiStatus.AvailableSince("2.0")
    final class DragDrop implements HostInput {
        private final double x;
        private final double y;
        private final int modifiers;
        private final DragData data;

        private DragDrop(double x, double y, int modifiers, DragData data) {
            if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("coordinates must be finite");
            Objects.requireNonNull(data, "data");
            this.x = x;
            this.y = y;
            this.modifiers = modifiers;
            this.data = data;
        }

        public double x() { return x; }

        public double y() { return y; }

        public int modifiers() { return modifiers; }

        public DragData data() { return data; }

        @Override
        public boolean equals(Object o) {
            return o instanceof DragDrop e && Double.compare(x, e.x) == 0 && Double.compare(y, e.y) == 0 && modifiers == e.modifiers && data.equals(e.data);
        }

        @Override
        public int hashCode() {
            return Objects.hash(x, y, modifiers, data);
        }

        @Override
        public String toString() {
            return "DragDrop[x=" + x + ", y=" + y + ", modifiers=" + modifiers + ", data=" + data + "]";
        }
    }

    /** ビューから外へ渡したドラッグの完了通知（BX-361G）。 */
    @ApiStatus.AvailableSince("2.0")
    final class DragComplete implements HostInput {
        private final DropEffect effect;

        private DragComplete(DropEffect effect) {
            Objects.requireNonNull(effect, "effect");
            this.effect = effect;
        }

        public DropEffect effect() { return effect; }

        @Override
        public boolean equals(Object o) {
            return o instanceof DragComplete e && effect.equals(e.effect);
        }

        @Override
        public int hashCode() {
            return Objects.hash(effect);
        }

        @Override
        public String toString() {
            return "DragComplete[effect=" + effect + "]";
        }
    }
}

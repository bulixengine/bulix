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
@ApiStatus.AvailableSince("1.0")
public sealed interface HostInput {

    /** キーの押下（{@code keydown}）。押し続けた繰り返しは {@code repeat}。 */
    static Key keyDown(String key, String code, int modifiers) {
        return new Key(true, key, code, modifiers, false);
    }

    /** キーの解放（{@code keyup}）。 */
    static Key keyUp(String key, String code, int modifiers) {
        return new Key(false, key, code, modifiers, false);
    }

    /** 確定した文字（フォーカスのあるテキスト欄へ入る）。 */
    static Text text(String text) {
        return new Text(text);
    }

    /** ポインターの移動。 */
    static PointerMove pointerMove(double x, double y) {
        return new PointerMove(x, y);
    }

    /** ポインターのボタンの押下・解放（最後に動かした位置で）。 */
    static PointerButton pointerButton(MouseButton button, boolean down) {
        return new PointerButton(button, down);
    }

    /** ポインターがビューの外へ出た。 */
    static PointerLeave pointerLeave() {
        return PointerLeave.INSTANCE;
    }

    /** ホイール（最後に動かした位置で。目盛りの数。上・左に回すと正）。 */
    static Wheel wheel(double notchesX, double notchesY) {
        return new Wheel(notchesX, notchesY);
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
    record Key(boolean down, String key, String code, int modifiers, boolean repeat) implements HostInput {
        public Key {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(code, "code");
            if (key.isEmpty() || code.isEmpty()) throw new IllegalArgumentException("key and code must not be empty (use \"Unidentified\")");
        }

        /** 修飾キー {@code mod}（{@link KeyMods}）を押しているか。 */
        public boolean has(int mod) {
            return (modifiers & mod) != 0;
        }
    }

    /** 確定した文字列（1 文字以上。テキスト欄に入るのは {@code beforeinput} が止められなかったとき）。 */
    record Text(String text) implements HostInput {
        public Text {
            Objects.requireNonNull(text, "text");
            if (text.isEmpty()) throw new IllegalArgumentException("text must not be empty");
        }
    }

    record PointerMove(double x, double y) implements HostInput {
        public PointerMove {
            if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("coordinates must be finite");
        }
    }

    record PointerButton(MouseButton button, boolean down) implements HostInput {
        public PointerButton {
            Objects.requireNonNull(button, "button");
        }
    }

    /** ポインターがビューの外へ出た（下の要素へ境界の事象を送り、{@code :hover} を外す）。 */
    record PointerLeave() implements HostInput {
        static final PointerLeave INSTANCE = new PointerLeave();
    }

    record Wheel(double notchesX, double notchesY) implements HostInput {
        public Wheel {
            if (!Double.isFinite(notchesX) || !Double.isFinite(notchesY)) throw new IllegalArgumentException("notches must be finite");
        }
    }

    /** IME の変換の開始（{@code compositionstart}）。 */
    record CompositionStart() implements HostInput { }

    /**
     * IME の未確定の文字列の更新（{@code compositionupdate}）。
     *
     * @param data   未確定の文字列
     * @param cursor 未確定の文字列の中のカーソルの位置（UTF-16 の単位。0〜{@code data.length()}）
     */
    record CompositionUpdate(String data, int cursor) implements HostInput {
        public CompositionUpdate {
            Objects.requireNonNull(data, "data");
            if (cursor < 0 || cursor > data.length()) throw new IllegalArgumentException("cursor out of range: " + cursor);
        }
    }

    /** IME の確定（{@code compositionend}）。{@code data} が空なら変換の取り消し。 */
    record CompositionEnd(String data) implements HostInput {
        public CompositionEnd {
            Objects.requireNonNull(data, "data");
        }
    }

    /** 外からビューへドラッグが入った（{@code dragenter}。M6f-3G）。 */
    @ApiStatus.AvailableSince("2.0")
    static DragEnter dragEnter(double x, double y, int modifiers, DragData data) {
        return new DragEnter(x, y, modifiers, data);
    }

    /** 外から入ったドラッグがビューの上を動いた（{@code dragover}。M6f-3G）。 */
    @ApiStatus.AvailableSince("2.0")
    static DragOver dragOver(double x, double y, int modifiers, DragData data) {
        return new DragOver(x, y, modifiers, data);
    }

    /** 外から入ったドラッグがビューから出た（{@code dragleave}。M6f-3G）。 */
    @ApiStatus.AvailableSince("2.0")
    static DragLeave dragLeave() {
        return DragLeave.INSTANCE;
    }

    /** 外から入ったドラッグがビューの上で落とされた（{@code drop}。M6f-3G）。 */
    @ApiStatus.AvailableSince("2.0")
    static DragDrop dragDrop(double x, double y, int modifiers, DragData data) {
        return new DragDrop(x, y, modifiers, data);
    }

    /** ビューから外へ渡したドラッグが終わった（{@code dragend} の {@code dropEffect} を決める。M6f-3G）。 */
    @ApiStatus.AvailableSince("2.0")
    static DragComplete dragComplete(DropEffect effect) {
        return new DragComplete(effect);
    }

    /** 外からビューへ入ったドラッグ（保護段階。{@code data} の中身は読まない。M6f-3G）。 */
    @ApiStatus.AvailableSince("2.0")
    record DragEnter(double x, double y, int modifiers, DragData data) implements HostInput {
        public DragEnter {
            if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("coordinates must be finite");
            Objects.requireNonNull(data, "data");
        }
    }

    /** 外から入ったドラッグの移動（保護段階。{@code data} の中身は読まない。M6f-3G）。 */
    @ApiStatus.AvailableSince("2.0")
    record DragOver(double x, double y, int modifiers, DragData data) implements HostInput {
        public DragOver {
            if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("coordinates must be finite");
            Objects.requireNonNull(data, "data");
        }
    }

    /** 外から入ったドラッグがビューから出た（M6f-3G）。 */
    @ApiStatus.AvailableSince("2.0")
    record DragLeave() implements HostInput {
        static final DragLeave INSTANCE = new DragLeave();
    }

    /** 外から入ったドラッグのドロップ（受け入れる場合のみ {@code data} の中身を読む。M6f-3G）。 */
    @ApiStatus.AvailableSince("2.0")
    record DragDrop(double x, double y, int modifiers, DragData data) implements HostInput {
        public DragDrop {
            if (!Double.isFinite(x) || !Double.isFinite(y)) throw new IllegalArgumentException("coordinates must be finite");
            Objects.requireNonNull(data, "data");
        }
    }

    /** ビューから外へ渡したドラッグの完了通知（M6f-3G）。 */
    @ApiStatus.AvailableSince("2.0")
    record DragComplete(DropEffect effect) implements HostInput {
        public DragComplete {
            Objects.requireNonNull(effect, "effect");
        }
    }
}

package io.github.bulixengine.api.input;

import java.util.Objects;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import org.jetbrains.annotations.ApiStatus;

/**
 * ポインターの入力が起きたときの状態（{@link HostInput.PointerMove}・{@link HostInput.PointerButton}・{@link HostInput.Wheel} に添える）:
 * 修飾キー・押しているボタン・種別・識別子・時刻。DOM の {@code ctrlKey}・{@code buttons}・{@code pointerType}・{@code pointerId}・
 * {@code timeStamp} になる。
 *
 * <p>後の版で項目が増える（筆圧・傾き・接触の大きさなど）ので、名前で値を決める {@link #builder} と読み取りのメソッドだけを公開する
 * （BX-373）。決めない項目は {@link #DEFAULT} の値。</p>
 *
 * <pre>{@code
 * view.input().dispatch(HostInput.wheel(0, 1, PointerState.builder().modifiers(KeyMods.CONTROL).build()));
 * }</pre>
 */
@ApiStatus.AvailableSince("2.0")
public final class PointerState {
    /** 決めない項目の値: 修飾キーとボタンは、ビューが押下を受けてまだ離されていないもの、種別はマウス、識別子は 1、時刻はビューの時計。 */
    public static final PointerState DEFAULT = new Builder().build();

    private final int modifiers;
    private final int buttons;
    private final PointerType type;
    private final int id;
    private final double time;

    private PointerState(Builder b) {
        modifiers = b.modifiers;
        buttons = b.buttons;
        type = b.type;
        id = b.id;
        time = b.time;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** この値から始める組み立て（一部だけ変えた値を作る）。 */
    public Builder toBuilder() {
        Builder b = new Builder();
        b.modifiers = modifiers;
        b.buttons = buttons;
        b.type = type;
        b.id = id;
        b.time = time;
        return b;
    }

    /** 押している修飾キー（{@link KeyMods} のビット）。空なら、ビューが修飾キー自身の押下（{@link HostInput#keyDown}）を受けて、まだ離されていないもの。 */
    public OptionalInt modifiers() { return modifiers < 0 ? OptionalInt.empty() : OptionalInt.of(modifiers); }

    /**
     * この入力の後に押しているボタン（DOM の {@code MouseEvent#buttons} のビット: 主 1・副 2・補助 4）。空なら、ビューが受けた
     * {@link HostInput.PointerButton} から数える。
     */
    public OptionalInt buttons() { return buttons < 0 ? OptionalInt.empty() : OptionalInt.of(buttons); }

    /** 種別。 */
    public PointerType type() { return type; }

    /** 識別子（DOM の {@code pointerId}）。 */
    public int id() { return id; }

    /** 入力が起きた時刻（{@link io.github.bulixengine.api.View#now View#now} と同じ時計のミリ秒）。空なら、ビューが処理する時刻。 */
    public OptionalDouble time() { return Double.isNaN(time) ? OptionalDouble.empty() : OptionalDouble.of(time); }

    @Override
    public boolean equals(Object o) {
        return o instanceof PointerState p && modifiers == p.modifiers && buttons == p.buttons && type == p.type && id == p.id
                && Double.compare(time, p.time) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(modifiers, buttons, type, id, time);
    }

    @Override
    public String toString() {
        return "PointerState[modifiers=" + modifiers() + ", buttons=" + buttons() + ", type=" + type + ", id=" + id + ", time=" + time() + "]";
    }

    /** 状態の組み立て（{@link PointerState#builder}）。使い回してよいが、スレッドの間で分け合わない。 */
    @ApiStatus.AvailableSince("2.0")
    public static final class Builder {
        private int modifiers = -1;
        private int buttons = -1;
        private PointerType type = PointerType.MOUSE;
        private int id = 1;
        private double time = Double.NaN;

        private Builder() {}

        /**
         * 押している修飾キー（{@link KeyMods} のビット。何も押していないと分かっていれば 0）。
         *
         * @throws IllegalArgumentException 負
         */
        public Builder modifiers(int modifiers) {
            if (modifiers < 0) throw new IllegalArgumentException("modifiers must be >= 0: " + modifiers);
            this.modifiers = modifiers;
            return this;
        }

        /**
         * この入力の後に押しているボタン（DOM の {@code buttons} のビット）。
         *
         * @throws IllegalArgumentException 負
         */
        public Builder buttons(int buttons) {
            if (buttons < 0) throw new IllegalArgumentException("buttons must be >= 0: " + buttons);
            this.buttons = buttons;
            return this;
        }

        public Builder type(PointerType type) { this.type = Objects.requireNonNull(type, "type"); return this; }

        public Builder id(int id) { this.id = id; return this; }

        /**
         * 入力が起きた時刻（{@link io.github.bulixengine.api.View#now View#now} と同じ時計のミリ秒）。
         *
         * @throws IllegalArgumentException 有限でない
         */
        public Builder time(double ms) {
            if (!Double.isFinite(ms)) throw new IllegalArgumentException("time must be finite: " + ms);
            this.time = ms;
            return this;
        }

        public PointerState build() { return new PointerState(this); }
    }
}

package io.github.bulixengine.core.l2_document.dom.dom_types;

/**
 * マウス・ポインターのイベントに載せるポインターの状態（不変。BX-373）。公開の {@code PointerState} の決めていない項目を、ビューが知っている値で
 * 埋めたもの。
 *
 * @param modifiers 押している修飾キー（1 Shift・2 Ctrl・4 Alt・8 Meta）
 * @param buttons   押しているボタン（DOM の {@code buttons} のビット）
 * @param type      DOM の {@code pointerType}
 * @param id        DOM の {@code pointerId}
 * @param time      起きた時刻（ビューの時計のミリ秒。NaN なら配送したときの文書の時刻）
 */
public record PointerSample(int modifiers, int buttons, String type, int id, double time) {
    public static final int SHIFT = 1, CTRL = 2, ALT = 4, META = 8;
    /** 何も押していないマウス。 */
    public static final PointerSample MOUSE = new PointerSample(0, 0, "mouse", 1, Double.NaN);

    public boolean ctrl() { return (modifiers & CTRL) != 0; }

    public boolean shift() { return (modifiers & SHIFT) != 0; }

    public boolean alt() { return (modifiers & ALT) != 0; }

    public boolean meta() { return (modifiers & META) != 0; }

    /** 全ての項目を替えた状態（同じ値ならこの値を使い回す。入力のたびに呼ぶので）。 */
    public PointerSample with(int modifiers, int buttons, String type, int id, double time) {
        return modifiers == this.modifiers && buttons == this.buttons && type.equals(this.type) && id == this.id
                && Double.compare(time, this.time) == 0 ? this : new PointerSample(modifiers, buttons, type, id, time);
    }

    /** 修飾キーだけを替え、時刻を外した状態（キーの入力・外のドラッグから分かった修飾キー）。 */
    public PointerSample withModifiers(int mods) {
        return mods == modifiers ? untimed() : new PointerSample(mods, buttons, type, id, Double.NaN);
    }

    /** 時刻を外した状態（前の入力の時刻を、後で作るイベントに付けない）。 */
    public PointerSample untimed() {
        return Double.isNaN(time) ? this : new PointerSample(modifiers, buttons, type, id, Double.NaN);
    }
}

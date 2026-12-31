package io.github.bulixengine.core.l5_host.live_view.pointer_state;

import io.github.bulixengine.core.l2_document.dom.dom_types.PointerSample;
import io.github.bulixengine.host.PointerState;
import io.github.bulixengine.platform.window.KeyCodes;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 1 つのビューのポインターの状態（BX-373。{@link InputSessionState#pointer}。論理の側だけが触る）。ホストが決めなかった修飾キーとボタンを、押下を受けて
 * まだ離されていないもので埋め、位置を識別子ごとに持つ（BX-374）。利用者の手の状態なので、文書を替えても残す。
 */
public final class PointerTracker {
    /** 位置を覚える識別子の数の上限（指を置くたびに新しい識別子を使い、離れた知らせを渡さないホストのために、古いものから忘れる）。 */
    private static final int MAX_POINTERS = 32;

    /** 押下を受けて、まだ離されていない修飾キー（キーコード {@link #FIRST_MODIFIER} からの順のビット。左右は別のキー）。 */
    private int heldKeys;
    /** 押下を受けて、まだ離されていないボタン（DOM の {@code buttons} のビット）。押せるポインターは同時に 1 つなので、そのポインターのもの。 */
    private int heldButtons;
    private PointerSample current = PointerSample.MOUSE;
    /** 識別子ごとの最後の位置（{x, y}。最後に使った順）。 */
    private final LinkedHashMap<Integer, double[]> places = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, double[]> eldest) {
            return size() > MAX_POINTERS;
        }
    };
    /** 今の位置（{@code :hover} の元）を決めているポインターと、ボタンを押しているポインター（無ければ null）の識別子。 */
    private int at = PointerSample.MOUSE.id();
    private Integer pressing;

    /** 左 Shift のキーコード（KeyCodes の表: 340〜343 が左の Shift・Ctrl・Alt・Super、344〜347 が右）。 */
    private static final int FIRST_MODIFIER = 340;

    /**
     * 入力の識別子 {@code id} のポインター。位置を知らなければ今のポインターとみなす（移動には状態を添えず、押下にだけ添えるホスト）。
     */
    public int resolve(int id) {
        return places.containsKey(id) ? id : at;
    }

    /** ポインター {@code id} が {@code (x, y)} へ動いた。 */
    public void place(int id, double x, double y) {
        places.put(id, new double[]{x, y});
    }

    /** ポインター {@code id} の最後の位置（知らなければ null）。 */
    public double[] placeOf(int id) {
        return places.get(id);
    }

    /** ポインター {@code id} がビューの外へ出た。 */
    public void forget(int id) {
        places.remove(id);
    }

    /** ほかのポインターが押している間は、ポインター {@code id} の入力を受けない（押したまま外へ出たポインターは数えない）。 */
    public boolean blocked(int id) {
        return pressing != null && pressing != id && places.containsKey(pressing);
    }

    /** 今の位置の持ち主がポインター {@code id} か。 */
    public boolean isAt(int id) {
        return at == id;
    }

    /** ポインター {@code id} を今の位置の持ち主にする。 */
    public void moveTo(int id) {
        at = id;
    }

    /** ボタンを押しているポインター（どのボタンも押していなければ null）。 */
    public void pressing(Integer id) {
        pressing = id;
    }

    /** 最後の入力のときの状態（イベントに載せる値）。 */
    public PointerSample current() {
        return current;
    }

    /**
     * ポインターの入力 1 つの状態 {@code at} を今の状態にする。決めた値はその入力だけに効き、次の入力の決めていない値にはならない。
     *
     * @param button 押した・離したボタン（DOM の {@code buttons} のビット。ボタンの入力でなければ 0）
     */
    public void input(PointerState at, int button, boolean down) {
        heldButtons = down ? heldButtons | button : heldButtons & ~button;
        String type = switch (at.type()) {
            case MOUSE -> "mouse";
            case PEN -> "pen";
            case TOUCH -> "touch";
        };
        current = current.with(at.modifiers().orElse(heldModifiers()), at.buttons().orElse(heldButtons), type, at.id(), at.time().orElse(Double.NaN));
    }

    /**
     * キーの入力 {@code key} の修飾キー {@code mods} を今の状態にする（修飾キー自身の押下・解放では、{@code mods} がまだ前の状態の窓の系がある）。
     * 後の入力まで覚えるのは修飾キー自身の押下だけ: {@code Ctrl+A} だけを渡すホスト（台本・自動の試験）の次のクリックを Ctrl＋クリックにしない。
     */
    public void key(int key, int mods, boolean down) {
        int n = key - FIRST_MODIFIER;
        if (n < 0 || n >= 8) {
            modifiers(mods);
            return;
        }
        heldKeys = down ? heldKeys | 1 << n : heldKeys & ~(1 << n);
        int own = modifierOf(n), stillHeld = heldModifiers() & own; // 反対の側をまだ押していれば残る
        modifiers(down ? mods | own : mods & ~own | stillHeld);
    }

    private static int modifierOf(int n) {
        return switch (n & 3) {
            case 0 -> KeyCodes.MOD_SHIFT;
            case 1 -> KeyCodes.MOD_CONTROL;
            case 2 -> KeyCodes.MOD_ALT;
            default -> KeyCodes.MOD_SUPER;
        };
    }

    /** 押している修飾キー（{@code KeyMods} のビット）。 */
    private int heldModifiers() {
        int mods = 0;
        for (int n = 0; n < 8; n++) if ((heldKeys & 1 << n) != 0) mods |= modifierOf(n);
        return mods;
    }

    /** ほかの入力（キー・外のドラッグ）から分かった修飾キー。 */
    public void modifiers(int mods) {
        current = current.withModifiers(mods);
    }

    /** 入力ではない変化（スクロールで下の要素が替わった）のイベントに、前の入力の時刻を付けない。 */
    public void untimed() {
        current = current.untimed();
    }
}

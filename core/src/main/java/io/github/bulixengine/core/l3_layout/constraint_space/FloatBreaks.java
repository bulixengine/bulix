package io.github.bulixengine.core.l3_layout.constraint_space;

/**
 * 断片化の器の切れ目（BX-309 ⑨。CSS Fragmentation 3 §4.4。float を置く流れの座標）: 最初の切れ目 {@code first}、そこから器の高さ {@code next} ごと。
 * {@code start} は今の器の上端（箱が器の先頭になければ負の無限）。器をまたぐ分けない float（{@code break-inside: avoid} か、最初の分けない中身が
 * またぐ）は、器の先頭でなければ次の器の上端へ送る。横の行は送った位置の float を避けて組み直す（行の再開の入力を作らず、箱の組みで行が決まる）。
 */
public record FloatBreaks(float first, float next, float start) {
    /** 切れ目が無い（塊の鍵で「切れ目を見て、無かった」を表す。{@code FlowEntry#breaks}）。 */
    public static final FloatBreaks NONE = new FloatBreaks(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY);

    /** 座標の原点を {@code dy} だけ下げた同じ切れ目。 */
    public FloatBreaks below(float dy) {
        return dy == 0 ? this : new FloatBreaks(first - dy, next, start - dy);
    }

    /** 上端 {@code y}・外側の高さ {@code outerH}・最初の分けない中身の下端 {@code piece}（上端から）の float を置く上端。 */
    public float push(float y, float outerH, float piece, boolean avoid) {
        float b = first, prev = start;
        for (int guard = 0; b <= y + Fragmentainer.EPS && guard < Fragmentainer.MAX_ROWS; guard++) {
            prev = b;
            b += next;
        }
        if (y + outerH <= b + Fragmentainer.EPS || y <= prev + Fragmentainer.EPS) return y; // 器に収まる・器の先頭（送り続けない）
        return (avoid && outerH <= next + Fragmentainer.EPS) || y + piece > b + Fragmentainer.EPS ? b : y;
    }
}

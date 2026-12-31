package io.github.bulixengine.core.l4_paint.paint_item.layer_effect;

/**
 * マスクの層を下の層の結果へ重ねる演算（{@code mask-composite}。CSS Masking 1 §7.8。Porter-Duff の演算で、上の層が source・下の層の結果が
 * destination）。{@link #ADD} は source-over・{@link #SUBTRACT} は source-out・{@link #INTERSECT} は source-in・{@link #EXCLUDE} は xor。
 */
public enum CompositeOp {
    ADD, SUBTRACT, INTERSECT, EXCLUDE;

    /** source の外の destination を消すか（source-out・source-in。重ねる範囲が下の層の描いた範囲の全部になる）。 */
    public boolean clearsOutside() {
        return this == SUBTRACT || this == INTERSECT;
    }
}

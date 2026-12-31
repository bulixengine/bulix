package io.github.bulixengine.core.l2_document.css.selector_matching;

/**
 * CSS のカスケードの優先順位（重要度・オリジン・レイヤー・詳細度）。
 *
 * 以前は「セレクタ文字列の文字数カウント」と {@code += 10000} のマジック定数だったため、
 * 桁溢れ（クラスが 10 個あると ID 1 個を超える）と {@code ::before} が class より強くなる
 * 逆転が起きていた。ここでは (origin, important, layer, id, class, type) のタプルで比較する。
 *
 * 比較の強さは CSS Cascade 5 §6.1 の順に important → origin → layer → id → class → type。
 * 通常の宣言ではオリジンもレイヤーも後ろの方が強く、層に入っていない宣言が最も強い。
 * {@code !important} ではどちらも反転する（UA が最強、層は先に宣言したものが強く、層に入っていない宣言が最弱）。
 *
 * @param layer レイヤーの順位。{@link LayerTree#UNLAYERED}（最大値）は層に入っていない宣言
 */
public record Specificity(CascadeOrigin origin, boolean important, int layer, int id, int clazz, int type)
        implements Comparable<Specificity> {

    /** 層に入っていない規則の順位。 */
    public static final int UNLAYERED = Integer.MAX_VALUE;

    /** 層に入っていない宣言の詳細度。 */
    public Specificity(CascadeOrigin origin, boolean important, int id, int clazz, int type) {
        this(origin, important, Specificity.UNLAYERED, id, clazz, type);
    }

    /** セレクタ文字列から詳細度を計算する（オリジンは作者スタイル）。 */
    public static Specificity calculate(String selector) {
        return calculate(selector, CascadeOrigin.AUTHOR);
    }

    /** セレクタ文字列から詳細度を計算する。 */
    public static Specificity calculate(String selector, CascadeOrigin origin) {
        return SelectorParser.parse(selector, origin, false).specificity();
    }

    public Specificity withOrigin(CascadeOrigin newOrigin) {
        return new Specificity(newOrigin, important, layer, id, clazz, type);
    }

    public Specificity withImportant(boolean newImportant) {
        return new Specificity(origin, newImportant, layer, id, clazz, type);
    }

    public Specificity withLayer(int newLayer) {
        return new Specificity(origin, important, newLayer, id, clazz, type);
    }

    @Override
    public int compareTo(Specificity other) {
        if (this.important != other.important) return this.important ? 1 : -1;
        if (this.origin != other.origin) {
            // !important 同士ではオリジンの順が反転し、UA の !important が最強になる。
            // style 属性は作者の層に数えるので、作者の !important の中で最強になる。
            if (this.important && this.origin.tier() != other.origin.tier()) {
                return Integer.compare(other.origin.tier(), this.origin.tier());
            }
            return Integer.compare(this.origin.rank(), other.origin.rank());
        }
        if (this.layer != other.layer) {
            return this.important ? Integer.compare(other.layer, this.layer) : Integer.compare(this.layer, other.layer);
        }
        if (this.id != other.id) return Integer.compare(this.id, other.id);
        if (this.clazz != other.clazz) return Integer.compare(this.clazz, other.clazz);
        return Integer.compare(this.type, other.type);
    }

}

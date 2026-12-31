package io.github.bulixengine.core.l2_document.css.property_values;

/**
 * 書いた文字だけで決まる CSS の値（BX-419B）。読んだ中身は {@link #text} から決まるので、等しさ・ハッシュ・書き出しは文字だけで決める
 * （読み方だけを型ごとに書く）。不変。
 */
public abstract class CssText {
    /** 算出値の書き方（宣言のまま）。 */
    protected final String text;

    protected CssText(String text) {
        this.text = text;
    }

    /** 算出値の書き方（宣言のまま）。 */
    public final String cssText() {
        return text;
    }

    @Override
    public final boolean equals(Object o) {
        return this == o || o != null && o.getClass() == getClass() && text.equals(((CssText) o).text);
    }

    @Override
    public final int hashCode() {
        return text.hashCode();
    }

    @Override
    public final String toString() {
        return text;
    }
}

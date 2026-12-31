package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;
import io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block.CompiledDeclarations;

/**
 * 照合の結果（BX-289。計画書 §3.5c・§2.3 の L2）: 要素（か疑似要素）に掛かる規則をカスケード順（弱い順）に並べた列と、style 属性の
 * 宣言の組。カスケード（{@code StyleResolver#cascade}）の入力の全部で、宣言の値は規則と組が持つ不変の前処理（{@link CompiledDeclarations}）
 * なので、同じ親の下で同じ照合の結果なら、宣言の表と算出値は要素に依らない。
 *
 * <p>値の等しさは、規則の列の同一性（{@code ==}）と style 属性の字句（{@code equals}。組の値は字句だけで決まる。§2.3 の L1）で比べる。1 回の箱の木の組み立ての間だけ、算出スタイルを引く鍵の一部に使う
 * （{@code StyleSource}。規則は組み立ての間に変わらない）。要素に依る入力を読むもの（入力欄の UA の枠線色を読む部品・{@code revert}）は
 * {@link #shareable} が偽で、鍵にしない。</p>
 */
public final class MatchedRules {
    private static final StyleRule[] NONE = new StyleRule[0];

    /** 掛かる規則（先頭の {@link #count} 個。カスケード順）。 */
    public final StyleRule[] rules;
    public final int count;
    public final CompiledDeclarations inlineNormal, inlineImportant;
    /** 表現の属性（presentational hints。作者の規則より前に重ねる詳細度 0 の宣言。無ければ null）と、その字句（等しさの鍵）。BX-325 ⑤。 */
    public final CompiledDeclarations hints;
    private final String hintsText;
    /** style 属性の字句（無ければ null）。等しさの鍵（節ごとに組の実体は別でも、字句が同じなら宣言の値は同じ）。 */
    private final String inlineText;
    /** 巻き戻し先（UA・ユーザーのオリジンだけの結果）を写すか（{@code revert} を書いた宣言・入力欄の UA の枠線色）。 */
    public final boolean trackOrigins;
    private final int hash;

    public MatchedRules(StyleRule[] rules, int count, CompiledDeclarations inlineNormal, CompiledDeclarations inlineImportant, String inlineText,
                 CompiledDeclarations hints, String hintsText, boolean trackOrigins) {
        this.hints = hints;
        this.hintsText = hints != null ? hintsText : null;
        this.rules = count == 0 ? NONE : rules;
        this.count = count;
        this.inlineNormal = inlineNormal;
        this.inlineImportant = inlineImportant;
        this.inlineText = inlineText;
        this.trackOrigins = trackOrigins;
        int h = (inlineText != null ? inlineText.hashCode() : 0) * 31 + (this.hintsText != null ? this.hintsText.hashCode() : 0);
        for (int i = 0; i < count; i++) h = h * 31 + System.identityHashCode(rules[i]);
        this.hash = h;
    }

    /** 算出スタイルが要素に依らず、この値（と親・{@code hidden}・容器）だけで決まるか。 */
    public boolean shareable() { return !trackOrigins; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MatchedRules m) || m.hash != hash || m.count != count || m.trackOrigins != trackOrigins
                || !java.util.Objects.equals(m.inlineText, inlineText) || !java.util.Objects.equals(m.hintsText, hintsText)) {
            return false;
        }
        for (int i = 0; i < count; i++) if (m.rules[i] != rules[i]) return false;
        return true;
    }

    @Override
    public int hashCode() { return hash; }
}

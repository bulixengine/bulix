package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l2_document.css.at_rule_types.PositionTryRule;
import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser.MediaEnvironment;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.LayerTree;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;
import io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions.Condition;
import io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions.CounterStyle;
import io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions.CustomPropertyRegistration;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssNames;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * CSS 1 枚を解析した結果（BX-409）。オリジン・名前・字句だけで決まり、文書・ビューポート・ほかの CSS に依らない。解析器（{@link CssParser#sheet}）が
 * 埋めた後は読むだけで、文書のシートへは {@link SheetAssembly} が写しを置く。
 *
 * <p>何が壊れていたか: 以前は頁の CSS を 1 本の字句につないで解析したので、2 枚目の頭の {@code @import} は頭でなくなり、閉じ忘れは次の CSS を
 * 巻き込んだ（不具合 74）。</p>
 *
 * <p>同じ名前・同じ字句の CSS は 1 度だけ解析する（{@link #of}）。1 枚を差し替えても、ほかの CSS は解析し直さない。</p>
 */
public final class ParsedSheet {

    /**
     * {@code @import} の文 1 つ。読む先は、文書のシートを組むときにホストへ聞く（中身が変わり得るので、解析の結果に入れない）。
     *
     * @param before この文より前に名前の出た層（前の {@code @import} の後から。層の順は、読んだ先の層と合わせて、出た順に決まる）
     * @param name   頁から見た名前
     * @param layer  {@code layer}・{@code layer(…)} の道筋（無ければ空）
     * @param media  メディアの条件（無ければ空）
     */
    record Import(List<List<String>> before, String name, List<String> layer, List<Condition<MediaEnvironment>> media) { }

    /** {@code @font-face} の規則の字句と、外側の {@code @media} の条件。 */
    record FontFace(String rule, List<Condition<MediaEnvironment>> media) { }

    final CascadeOrigin origin;
    /** CSS の名前（頁から見た名前。{@code <style>} などは null）。 */
    final @Nullable String name;
    /** 中の名前を数える基準（{@link CssNames#base}）。 */
    final @Nullable String base;
    final List<Import> imports = new ArrayList<>(0);
    /** 書いた順の規則。 */
    final List<StyleRule> rules = new ArrayList<>();
    final List<FontFace> fontFaces = new ArrayList<>(0);
    final Map<String, Keyframes> keyframes = new LinkedHashMap<>();
    final Map<String, CounterStyle> counterStyles = new LinkedHashMap<>();
    final Map<String, CustomPropertyRegistration> registeredProperties = new LinkedHashMap<>();
    final Map<String, PositionTryRule> positionTryRules = new LinkedHashMap<>();
    final LayerTree layers = new LayerTree();

    ParsedSheet(CascadeOrigin origin, @Nullable String name) {
        this.origin = origin;
        this.name = name;
        this.base = name == null ? null : CssNames.base(name);
    }

    /** 控える枚数の上限（{@link #PARSED}）。 */
    private static final int PARSED_MAX = 64;

    /**
     * 解析した CSS の鍵。比べ方を手で書くのは、最初の頁で必ず呼ばれるから（record の自動の物は、初めて呼ぶと JVM がクラスを作り、起動が遅くなる）。
     */
    private record Key(CascadeOrigin origin, @Nullable String name, String text) {
        @Override
        public boolean equals(Object o) {
            return this == o || o instanceof Key k && origin == k.origin && Objects.equals(name, k.name) && text.equals(k.text);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * text.hashCode() + (name == null ? 0 : name.hashCode())) + origin.ordinal();
        }
    }

    private static final Map<Key, ParsedSheet> PARSED = new LinkedHashMap<>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, ParsedSheet> eldest) {
            return size() > PARSED_MAX;
        }
    };

    /** 名前 {@code name}（{@link CssParser#sheet} と同じ）の CSS の字句 {@code text} を解析した結果。文書にもビューにも依らない値なので、分け合う。 */
    public static ParsedSheet of(CascadeOrigin origin, @Nullable String name, String text) {
        Key key = new Key(origin, name, text);
        synchronized (PARSED) {
            ParsedSheet known = PARSED.get(key);
            if (known != null) return known;
        }
        ParsedSheet sheet = CssParser.sheet(text, name, origin);
        synchronized (PARSED) {
            PARSED.put(key, sheet);
        }
        return sheet;
    }

    /** 控えを捨てる（テストの比較の基準用: 次に組むシートは、全ての CSS を解析し直す）。 */
    public static void forgetAll() {
        synchronized (PARSED) {
            PARSED.clear();
        }
    }
}

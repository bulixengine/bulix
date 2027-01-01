import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorParser;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code scripts/documentation/gen-coverage.py} の道具: エンジン自身に、登録済みのプロパティと、セレクタが読めるかを答えさせる。
 *
 * <p>実行: {@code java -cp core/build/classes/java/main scripts/documentation/coverage/CoverageProbe.java}（先に {@code :core:compileJava}）。
 * 標準入力の各行 {@code selector<TAB>見本} の見本を {@link SelectorParser} に通す。出力はタブ区切り:</p>
 * <ul>
 *   <li>{@code P name LH|SH inh|- LAYOUT|PAINT longhands keywords}（キーワードだけを取るプロパティは列挙型の定数の CSS 名）</li>
 *   <li>{@code S name valid|invalid 疑似要素}（疑似要素の無いセレクタは {@code -}）</li>
 * </ul>
 */
public final class CoverageProbe {
    private CoverageProbe() {}

    public static void main(String[] args) throws Exception {
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            List<String> kws = new ArrayList<>();
            if (p.keywords() != null) {
                for (Enum<?> e : p.keywords().getEnumConstants()) kws.add(e.name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'));
            }
            System.out.println(String.join("\t", "P", p.name(), p.isShorthand() ? "SH" : "LH", p.inherited() ? "inh" : "-",
                    p.invalidation().name(), String.join(",", p.longhands()), String.join(",", kws)));
        }
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        for (String line; (line = in.readLine()) != null; ) {
            if (line.isBlank()) continue;
            String[] f = line.split("\t", 2);
            String verdict;
            String pseudo = "-";
            try {
                Selector s = SelectorParser.parse(f[1], CascadeOrigin.AUTHOR, false);
                verdict = s.isValid() ? "valid" : "invalid";
                if (s.pseudoElement() != null) pseudo = s.pseudoElement().name();
                // 描かない擬似要素は「何にも一致しない」条件（BX-312A で SelectorToken の欄からビットへ移った）
                else if (f[1].contains("::") && s.compounds().stream().anyMatch(t -> t.has(Selector.Condition.NEVER))) pseudo = "UNRENDERED";
            } catch (RuntimeException e) {
                verdict = "invalid";
            }
            System.out.println(String.join("\t", "S", f[0], verdict, pseudo));
        }
    }
}

package io.github.bulixengine.core.l2_document.css.property_grammar;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.css.computed_style.BoxGeomStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.FlexGridStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.InheritedPaintStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.InheritedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.LogicalProperties;
import io.github.bulixengine.core.l2_document.css.computed_style.RareStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.TableStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.VisualStyle;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * BX-160: {@code PropertyRegistry} の全プロパティが、型付き 7 群のどれか 1 つだけに所属すること（群は宣言の表から生成する。BX-316。
 * 生成器が群の決め方を誤れば、足し忘れ・二重所属としてここで落ちる）。生成物の行数は {@code ArchitectureHealthTest} が見る。
 */
public class StyleGroupCoverageTest {

    private static final Class<?>[] GROUPS = {InheritedStyle.class, BoxGeomStyle.class, VisualStyle.class,
            FlexGridStyle.class, TableStyle.class, RareStyle.class, InheritedPaintStyle.class};

    private static Set<Integer> idsOf(Class<?> group) {
        return new HashSet<>(fieldIds(group).values());
    }

    /**
     * 群 {@code group} の値のフィールド名 → 添字。登録したプロパティの名前を群のフィールドの名前（キャメルケース。{@code -webkit-} は
     * {@code webkit}、予約語と {@code line-height} は末尾に {@code Value}）にして、群が宣言するインスタンスのフィールドを探す（BX-328 で
     * 群が添字の定数 {@code ID_*} を写さなくなった。生成器の名前の決め方と独立に、宣言の名前から引く）。
     */
    public static Map<String, Integer> fieldIds(Class<?> group) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            String camel = camel(p.name());
            for (String name : new String[]{camel, camel + "Value"}) {
                try {
                    Field f = group.getDeclaredField(name);
                    if (!Modifier.isStatic(f.getModifiers())) out.put(name, PropertyIds.of(p.name()));
                    break;
                } catch (NoSuchFieldException absent) {
                    // 次の名前
                }
            }
        }
        return out;
    }

    private static String camel(String property) {
        String p = property.startsWith("-webkit-") ? "webkit-" + property.substring(8) : property;
        StringBuilder sb = new StringBuilder();
        boolean up = false;
        for (char c : p.toCharArray()) {
            if (c == '-') {
                up = true;
                continue;
            }
            sb.append(up ? Character.toUpperCase(c) : c);
            up = false;
        }
        return sb.toString();
    }

    @Test
    void everyRegisteredPropertyBelongsToExactlyOneGroup() {
        Set<Integer> expected = new HashSet<>();
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (p.isShorthand() && p.expander() != null) continue; // 展開されて算出スタイルには残らない
            int id = PropertyIds.of(p.name());
            assertNotEquals(-1, id, p.name());
            if (LogicalProperties.isLogical(id)) continue; // 論理プロパティは算出の前に物理へ写る（BX-318A）
            expected.add(id);
        }
        Set<Integer> seen = new HashSet<>();
        for (Class<?> g : GROUPS) {
            for (int id : idsOf(g)) {
                assertTrue(seen.add(id), "二重所属: " + PropertyIds.name(id) + " (" + g.getSimpleName() + ")");
            }
        }
        Set<Integer> missing = new HashSet<>(expected);
        missing.removeAll(seen);
        assertTrue(missing.isEmpty(), "どの群にも属さない: " + missing.stream().map(PropertyIds::name).toList());
        seen.removeAll(expected);
        assertTrue(seen.isEmpty(), "レジストリに無い: " + seen);
    }

    /** 論理プロパティ（BX-318A）は算出値を持たない: どの群にも欄が無く、登録の末尾（{@code LOGICAL_FIRST} 以降）にまとまる。 */
    @Test
    void logicalPropertiesHoldNoComputedValue() throws ReflectiveOperationException {
        Set<Integer> grouped = new HashSet<>();
        for (Class<?> g : GROUPS) grouped.addAll(idsOf(g));
        int logical = 0;
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            int id = PropertyIds.of(p.name());
            boolean isLogical = p.name().matches(".*-(inline|block)(-start|-end)?(-.*)?|(min-|max-)?(inline|block)-size|border-(start|end)-(start|end)-radius");
            assertEquals(isLogical, LogicalProperties.isLogical(id), p.name());
            if (isLogical) {
                logical++;
                assertFalse(grouped.contains(id), p.name());
            }
        }
        assertEquals(54, logical, "CSS Logical 1 の論理プロパティ（ロングハンド 36・ショートハンド 18）");
    }

    @Test
    void inheritedGroupHoldsExactlyTheInheritedProperties() throws ReflectiveOperationException {
        for (Class<?> g : new Class<?>[]{InheritedStyle.class, InheritedPaintStyle.class}) {
            for (int id : idsOf(g)) {
                assertTrue(PropertyRegistry.isInherited(PropertyIds.name(id)), PropertyIds.name(id));
            }
        }
        for (Class<?> g : GROUPS) {
            if (g == InheritedStyle.class || g == InheritedPaintStyle.class) continue;
            for (int id : idsOf(g)) {
                assertFalse(PropertyRegistry.isInherited(PropertyIds.name(id)),
                        PropertyIds.name(id) + " は継承するのに " + g.getSimpleName() + " にある");
            }
        }
    }
}

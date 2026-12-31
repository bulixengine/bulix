package io.github.bulixengine.core.l4_paint.box_painting;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l4_paint.paint_item.item_content.CanvasContent;
import io.github.bulixengine.core.l4_paint.paint_item.TextProps;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.VideoContent;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOpsBuilder;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;

/**
 * 部品の付帯情報 {@link ItemProps} は属性の写しの表を持たず（BX-323B ② で {@code events} を消した）、置換の中身の指定（{@code ItemContent}）と
 * 型付きの指定を、写し・作業用の複製・初期化で正しく引き継ぐ・捨てる。
 */
class ItemPropsContentTest {

    @Test
    void contentSurvivesCopyAndCopyFromAndResetClearsIt() {
        ItemProps p = new ItemProps().content(new CanvasContent(64, 32));
        assertEquals(new CanvasContent(64, 32), p.copy().content(), "copy は中身の指定を引き継ぐ");
        ItemProps w = new ItemProps();
        w.copyFrom(p);
        assertEquals(new CanvasContent(64, 32), w.content(), "作業用の複製も引き継ぐ");
        ItemProps c = p.copy().content(VideoContent.LOOPING_SILENT);
        assertEquals(new CanvasContent(64, 32), p.content(), "写しを変えても元は変わらない");
        assertSame(VideoContent.LOOPING_SILENT, c.content());
        assertNull(p.reset().content(), "reset は中身の指定を捨てる（前の要素の動画の指定が次の要素へ漏れない）");
        assertNull(new ItemProps().content());
    }

    @Test
    void typedTextPropsSurviveCopyResetAndHints() {
        TextProps tp = TextProps.font(700, true, 1f, null, 100f);
        ItemProps p = new ItemProps();
        p.text(tp);
        assertSame(tp, p.copy().text(), "copy は型付きの指定を引き継ぐ");
        ItemProps w = new ItemProps();
        w.copyFrom(p);
        assertSame(tp, w.text());
        DrawOpsBuilder.Hints h = new DrawOpsBuilder.Hints();
        p.writeHints(h);
        assertFalse(h.isEmpty(), "型付きの指定だけでも付帯情報は空でない");
        assertNull(p.reset().text());
    }

    /**
     * 全ての欄（画像の敷き詰め・中身の置き場所を含む）が新しい複製・作業用の複製の両方へ写り、写しを変えても元へ漏れず、{@code reset} で
     * 既定へ戻る。写す欄は {@code copyFrom} の 1 か所だけなので（BX-357 A1）、欄を足したらこの検査が写し忘れを落とす。
     */
    @Test
    void everyFieldSurvivesCopyAndCopyFromWithoutLeakingAndResetClearsIt() throws Exception {
        ItemProps p = new ItemProps();
        Field[] fields = instanceFields();
        assertTrue(fields.length >= 15, "欄の一覧が取れている");
        for (Field f : fields) f.set(p, sample(f.getType()));
        ItemProps copy = p.copy();
        ItemProps work = new ItemProps();
        work.copyFrom(p);
        ItemProps fresh = new ItemProps();
        for (Field f : fields) {
            assertEquals(f.get(p), f.get(copy), "copy が欄 " + f.getName() + " を写す");
            assertEquals(f.get(p), f.get(work), "copyFrom が欄 " + f.getName() + " を写す");
            assertNotEquals(f.get(fresh), f.get(p), "見本の値は既定と違う: " + f.getName());
        }
        copy.reset();
        for (Field f : fields) {
            assertEquals(f.get(fresh), f.get(copy), "reset が欄 " + f.getName() + " を既定へ戻す");
            assertEquals(f.get(work), f.get(p), "写しの初期化が元の欄 " + f.getName() + " へ漏れない");
        }
    }

    private static Field[] instanceFields() {
        return java.util.Arrays.stream(ItemProps.class.getDeclaredFields())
                .filter(f -> !Modifier.isStatic(f.getModifiers()))
                .peek(f -> f.setAccessible(true))
                .toArray(Field[]::new);
    }

    /** 既定（0・false・null）と違う見本の値。レコードは各成分に見本を入れて作る。 */
    private static Object sample(Class<?> t) throws Exception {
        if (t == boolean.class) return true;
        if (t == long.class) return 7L;
        if (t == int.class) return 3;
        if (t == float.class) return 1.5f;
        if (t == String.class) return "x";
        if (t.isEnum()) return t.getEnumConstants()[t.getEnumConstants().length - 1];
        if (t == float[].class) return new float[15];
        if (t == int[].class) return new int[6];
        if (t == io.github.bulixengine.core.l4_paint.paint_item.item_content.ItemContent.class) return new CanvasContent(64, 32);
        if (t == io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient.class) {
            return new io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient(1, 0, 0, 1, 1, 0, 0, new float[]{0, 1}, new float[]{0.5f},
                    new int[]{0xff000000, 0xffffffff});
        }
        if (t.isRecord()) {
            RecordComponent[] rc = t.getRecordComponents();
            Class<?>[] types = new Class<?>[rc.length];
            Object[] args = new Object[rc.length];
            for (int i = 0; i < rc.length; i++) {
                types[i] = rc[i].getType();
                args[i] = sample(types[i]);
            }
            Constructor<?> c = t.getDeclaredConstructor(types);
            c.setAccessible(true);
            return c.newInstance(args);
        }
        for (Constructor<?> c : t.getDeclaredConstructors()) {
            Class<?>[] types = c.getParameterTypes();
            Object[] args = new Object[types.length];
            for (int i = 0; i < types.length; i++) args[i] = sample(types[i]);
            c.setAccessible(true);
            return c.newInstance(args);
        }
        throw new AssertionError("見本の値を作れない型: " + t);
    }

    @Test
    void videoContentSharesTheCommonPairs() {
        assertSame(VideoContent.PLAIN, VideoContent.of(false, false));
        assertSame(VideoContent.LOOPING_SILENT, VideoContent.of(true, true));
        assertEquals(new VideoContent(true, false, null), VideoContent.of(true, false));
    }

    @Test
    void canvasSizeFollowsTheHtmlDefaultsAndTheBudget() {
        assertEquals(new CanvasContent(64, 32), CanvasContent.of(64f, 32f));
        assertEquals(new CanvasContent(1, 150), CanvasContent.of(0f, Float.NaN), "0 は 1 画素、数でない辺は既定");
        assertEquals(new CanvasContent(300, 8192), CanvasContent.of(8193f, 8192f), "上限を超える辺は既定");
        assertThrows(IllegalArgumentException.class, () -> new CanvasContent(0, 1));
    }
}

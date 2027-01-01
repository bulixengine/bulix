package io.github.bulixengine.core.l4_paint.scene_building;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.TestDocuments;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 1 箱あたりのシーンの大きさの上限（BX-399C）。シーンの根から、シーンが作った物（{@code core.l4_paint.scene_building}・{@code core.l4_paint.paint_item} の型と、それだけが
 * 持つ配列）をたどり、欄の幅から計算した大きさ（圧縮参照。8 バイト単位に切り上げ）を層の数で割る。箱・断片・DOM・スタイル・書体は前の段の物なので
 * 入らない。ヒープの実測ではないので、機械と GC に依らず同じ値になる。
 *
 * <p>上限は BX-399C で決めた値の 2% 上（同じ物差しの BX-399C の前の値は 458・690・596・699 B）。層に欄を足した・前の段から引ける値を写した・何も描かない命令を足した、のどれでも落ちる。</p>
 */
class SceneSizeTest {
    @Test
    void theScenePerBoxStaysUnderItsCeiling() throws Exception {
        List<String> over = new ArrayList<>();
        check("空の div 1,000 個", "<style>div{height:4px}</style>" + "<div></div>".repeat(1000), 288, over);
        check("カード 300 個", cards(300), 602, over);
        check("guidebook", Files.readString(Path.of("core/src/test/resources/golden/guidebook.html")), 465, over);
        check("showcase", TestDocuments.read("showcase.html"), 579, over);
        assertTrue(over.isEmpty(), "1 箱あたりのシーンが上限を超えた:\n  " + String.join("\n  ", over));
    }

    private static String cards(int n) {
        StringBuilder sb = new StringBuilder("<style>.c{display:inline-block;width:180px;border:1px solid #ccc;border-radius:6px;padding:8px;margin:6px;background:#fff}"
                + ".c h3{margin:0;font-size:16px}.c p{margin:4px 0}</style>");
        for (int i = 0; i < n; i++) sb.append("<div class=c><h3>Card ").append(i).append("</h3><p>Some text in the card body.</p><button>OK</button></div>");
        return sb.toString();
    }

    /** 測る画面の大きさ。画面の外の箱は描画命令を作らないので、文書の全体が入る高さにする。 */
    private static final int W = 1000, H = 8000;

    private static void check(String name, String html, int ceiling, List<String> over) {
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.frame(1000L, new SoftwareRenderBackend(W, H), true);
            Map<String, long[]> byType = new TreeMap<>();
            long bytes = sizeOf(v.ui().scene().root, byType);
            long layers = byType.get("SceneLayer")[0];
            long per = Math.round((double) bytes / layers);
            StringBuilder sb = new StringBuilder("SCENE-SIZE " + name + ": " + per + " B / 層（層 " + layers + "）");
            byType.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue()[1], a.getValue()[1])).limit(12)
                    .forEach(e -> sb.append("  ").append(e.getKey()).append(' ').append(e.getValue()[0]).append("個 ")
                            .append(Math.round(10.0 * e.getValue()[1] / layers) / 10.0).append("B"));
            System.out.println(sb);
            if (per > ceiling) over.add(name + ": " + per + " B > " + ceiling + " B");
        }
    }

    /** {@code root} からシーンの物をたどった大きさの和（型ごとの個数とバイト数を {@code byType} に足す）。 */
    private static long sizeOf(Object root, Map<String, long[]> byType) {
        IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        ArrayDeque<Object> todo = new ArrayDeque<>();
        todo.add(root);
        seen.put(root, true);
        long total = 0;
        try {
            while (!todo.isEmpty()) {
                Object o = todo.poll();
                Class<?> c = o.getClass();
                long size;
                if (c.isArray()) {
                    int n = Array.getLength(o);
                    size = 16L + (long) n * width(c.getComponentType());
                    if (!c.getComponentType().isPrimitive()) for (int i = 0; i < n; i++) visit(Array.get(o, i), seen, todo);
                } else {
                    size = 12;
                    for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
                        for (Field f : k.getDeclaredFields()) {
                            if (Modifier.isStatic(f.getModifiers())) continue;
                            size += width(f.getType());
                            if (f.getType().isPrimitive()) continue;
                            f.setAccessible(true);
                            visit(f.get(o), seen, todo);
                        }
                    }
                }
                size = (size + 7) & ~7L;
                total += size;
                long[] t = byType.computeIfAbsent(c.getSimpleName(), k -> new long[2]);
                t[0]++;
                t[1] += size;
            }
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
        return total;
    }

    private static int width(Class<?> t) {
        if (t == long.class || t == double.class) return 8;
        if (t == byte.class || t == boolean.class) return 1;
        return t == short.class || t == char.class ? 2 : 4;
    }

    private static void visit(Object v, IdentityHashMap<Object, Boolean> seen, ArrayDeque<Object> todo) {
        if (v == null || v instanceof Enum<?> || !ownedByScene(v.getClass()) || seen.put(v, true) != null) return;
        todo.add(v);
    }

    /** シーンが作る型か（配列は中身の型で決める。プリミティブの配列は含む）。 */
    private static boolean ownedByScene(Class<?> c) {
        while (c.isArray()) c = c.getComponentType();
        if (c.isPrimitive() || c == Object.class) return true;
        String n = c.getName();
        return n.startsWith("io.github.bulixengine.core.l4_paint.scene_building.") || n.startsWith("io.github.bulixengine.core.l4_paint.paint_item.")
                || n.equals("io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle");
    }
}

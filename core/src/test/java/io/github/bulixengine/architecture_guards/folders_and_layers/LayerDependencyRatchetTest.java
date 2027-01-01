package io.github.bulixengine.architecture_guards.folders_and_layers;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 5 層の単方向依存（計画書 §2.2）を機械的に固定するラチェット: 層の番号はフォルダーの名前（{@code core/l3_layout} の 3）から読み、
 * 「第 N 層は第 N 層以下の型しか参照してはならない」。{@code import}（ワイルドカード含む）と完全修飾名の直接参照の両方を数える。
 * {@code core} の下には層のフォルダーだけを置くので、どの型も必ず層に属す（表に書き漏らした置き場が番人から漏れない）。
 *
 * <p>{@link #KNOWN_UPWARD} は解消待ちの逆方向参照で、<b>増やしてはならない</b>。解消したら一覧から外すこと
 * （残っていると失敗する）。目標は空集合。
 */
class LayerDependencyRatchetTest {

    private static final String BASE = "io.github.bulixengine.";

    /** 層のフォルダー（下から）。 */
    static final List<String> LAYERS = List.of("l1_base", "l2_document", "l3_layout", "l4_paint", "l5_host");
    private static final Pattern LAYER = Pattern.compile("core\\.(l[1-9]_[a-z]+)(?:\\..*)?");
    /** L1 の中の底（記憶・時計・記録の道具）。L1 のほかの置き場も参照しない。 */
    private static final Pattern BOTTOM = Pattern.compile("core\\.l1_base\\.(?:primitives|stage_timing)(?:\\..*)?");

    /**
     * 既知の逆方向参照（ファイル → 参照先の型）。解消したら外すこと。2026-11-10 時点で全て解消済み（空集合）。
     * 逆転の手段: SPI（{@code dom.BindingHooks}・{@code raster.ColorSyntax}）、型の下層への移設（{@code media.ImageSources}・
     * {@code raster.CanvasPixels}）、上位層へのメソッド移設（{@code l4_paint.box_painting.image_placement.ItemFonts}）。
     */
    private static final Set<String> KNOWN_UPWARD = Set.of();

    private static final Pattern IMPORT = Pattern.compile("^\\s*import\\s+(static\\s+)?(" + Pattern.quote(BASE) + "[\\w.]+?)(\\.\\*)?;", Pattern.MULTILINE);
    private static final Pattern FQN = Pattern.compile(Pattern.quote(BASE) + "([a-z][\\w]*(?:\\.[a-z][\\w]*)*)(?:\\.([A-Z]\\w*))?");
    private static final Pattern COMMENTS = Pattern.compile("/\\*.*?\\*/|//[^\\n]*", Pattern.DOTALL);
    private static final Pattern PACKAGE = Pattern.compile("^\\s*package\\s+([\\w.]+);", Pattern.MULTILINE);

    /** 層の順位（層の番号 × 10。L1 の底は 9）。core の外（公開の面・ほかのモジュール）は空。 */
    static OptionalInt layerOf(String pkgRelativeToBase) {
        Matcher m = LAYER.matcher(pkgRelativeToBase);
        int n = m.matches() ? LAYERS.indexOf(m.group(1)) + 1 : 0;
        if (n == 0) return OptionalInt.empty();
        return OptionalInt.of(BOTTOM.matcher(pkgRelativeToBase).matches() ? 9 : n * 10);
    }

    /** {@code core.l2_document.css.property_values.color.ColorParser} / {@code core.l2_document.css.keyword_types.*} のような名前から、パッケージ部分（大文字始まりの手前まで）を取り出す。 */
    private static String packageOf(String dotted) {
        StringBuilder sb = new StringBuilder();
        for (String part : dotted.split("[.]")) {
            if (Character.isUpperCase(part.charAt(0))) break;
            if (sb.length() > 0) sb.append('.');
            sb.append(part);
        }
        return sb.toString();
    }

    /** 1 ファイルの逆方向参照（"file -> 参照先"）を集める。{@code src} のコメントは除く。 */
    static Set<String> upwardReferences(String file, String src) {
        Set<String> out = new TreeSet<>();
        Matcher pm = PACKAGE.matcher(src);
        if (!pm.find()) return out;
        String ownPkg = pm.group(1).startsWith(BASE) ? pm.group(1).substring(BASE.length()) : pm.group(1);
        OptionalInt own = layerOf(ownPkg);
        if (own.isEmpty()) return out;
        String body = COMMENTS.matcher(src).replaceAll(" ");
        collect(file, own.getAsInt(), body, IMPORT, 2, out);
        Matcher f = FQN.matcher(body.replaceAll("(?m)^\\s*(import|package)\\s[^;]*;", ""));
        while (f.find()) {
            String pkg = f.group(1);
            if (!pkg.startsWith("core")) continue;
            OptionalInt t = layerOf(pkg);
            if (t.isPresent() && t.getAsInt() > own.getAsInt()) {
                out.add(file + " -> " + pkg + (f.group(2) != null ? "." + f.group(2) : ".*"));
            }
        }
        return out;
    }

    private static void collect(String file, int own, String body, Pattern p, int group, Set<String> out) {
        Matcher m = p.matcher(body);
        while (m.find()) {
            String name = m.group(group).substring(BASE.length());
            OptionalInt t = layerOf(packageOf(name));
            if (t.isPresent() && t.getAsInt() > own) {
                out.add(file + " -> " + name + (m.group(3) != null ? ".*" : ""));
            }
        }
    }

    @Test
    void upwardDependenciesOnlyShrink() throws IOException {
        Path root = Path.of("core/src/main/java/io/github/bulixengine");
        if (!Files.isDirectory(root)) root = Path.of("src/main/java/io/github/bulixengine");
        Set<String> found = new TreeSet<>();
        try (Stream<Path> files = Files.walk(root.resolve("core"))) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                String rel = root.relativize(p).toString().replace(java.io.File.separatorChar, '/');
                found.addAll(upwardReferences(rel, Files.readString(p)));
            }
        }
        Set<String> added = new TreeSet<>(found);
        added.removeAll(KNOWN_UPWARD);
        Set<String> removed = new TreeSet<>(KNOWN_UPWARD);
        removed.removeAll(found);
        assertEquals(Set.of(), added, "新たな逆方向（下位層 → 上位層）参照。依存方向を直すこと（計画書 §2.2）");
        assertEquals(Set.of(), removed, "解消した逆方向参照を KNOWN_UPWARD から外すこと（ラチェットを締める）");
    }

    /** {@code core} の直下は 5 つの層のフォルダーだけ（型も、ほかのフォルダーも置かない）。 */
    @Test
    void coreHoldsOnlyTheLayerFolders() throws IOException {
        try (Stream<Path> s = Files.list(Path.of("core/src/main/java/io/github/bulixengine/core"))) {
            // 層のフォルダーの外は、公開 API から入る入口の型と、全体の案内だけ（BX-419D）
            List<String> expected = new ArrayList<>(LAYERS);
            expected.add(0, "BuiltInEnginePlatform.java");
            expected.add("package-info.java");
            assertEquals(expected, s.map(p -> p.getFileName().toString()).sorted().toList());
        }
    }

    // ---- 検査器自身の検証（偽陰性で素通りしないことを固定する） ----

    @Test
    void detectsUpwardImport() {
        String src = "package io.github.bulixengine.core.l2_document.css;\nimport io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;\nclass A {}";
        assertEquals(Set.of("core/l2_document/css/A.java -> core.l3_layout.layout_fragment.LayoutFragment"), upwardReferences("core/l2_document/css/A.java", src));
    }

    @Test
    void detectsWildcardAndFullyQualifiedReferences() {
        String src = "package io.github.bulixengine.core.l3_layout;\n"
                + "import io.github.bulixengine.core.l4_paint.*;\n"
                + "class B { Object o = io.github.bulixengine.core.l4_paint.paint_item.PaintItem.class; }";
        Set<String> got = upwardReferences("core/l3_layout/B.java", src);
        assertTrue(got.contains("core/l3_layout/B.java -> core.l4_paint.*"), got.toString());
        assertTrue(got.contains("core/l3_layout/B.java -> core.l4_paint.paint_item.PaintItem"), got.toString());
    }

    @Test
    void ignoresDownwardSameLayerAndComments() {
        String src = "package io.github.bulixengine.core.l3_layout;\n"
                + "import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;\n"      // 下向き: 可
                + "import io.github.bulixengine.core.l3_layout.scroll_and_viewport.LayoutMetrics;\n" // 同一層: 可
                + "import io.github.bulixengine.core.l1_base.primitives.offheap_memory.AtomTable;\n"
                + "/** {@link io.github.bulixengine.core.l4_paint.paint_item.PaintItem} */\n" // コメント: 無視
                + "// io.github.bulixengine.core.l4_paint.box_painting.ItemProps\nclass C {}";
        assertEquals(Set.of(), upwardReferences("core/l3_layout/C.java", src));
    }

    @Test
    void layersAreReadFromTheFolderNames() {
        assertEquals(9, layerOf("core.l1_base.primitives.offheap_memory").getAsInt());
        assertEquals(10, layerOf("core.l1_base.text.font").getAsInt());
        assertEquals(20, layerOf("core.l2_document.svg").getAsInt());
        assertEquals(20, layerOf("core.l2_document.box_tree").getAsInt(), "箱の木も層に属す（以前の表は書き漏らしていた）");
        assertEquals(30, layerOf("core.l3_layout.scroll_and_viewport").getAsInt());
        assertEquals(40, layerOf("core.l4_paint.gpu_renderer").getAsInt());
        assertEquals(50, layerOf("core.l5_host.live_view").getAsInt());
        for (String p : List.of("core", "host", "web", "core.l6_other", "core.l1_basement")) assertTrue(layerOf(p).isEmpty(), p);
    }
}

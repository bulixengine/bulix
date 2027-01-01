package io.github.bulixengine.architecture_guards.code_shape;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * MOD 時代の構造計画（STRUCTURE_PLAN.md。現存しない）の BX-026 で決めた管理指標（M1〜M8・S1〜S11）のうち、:core の側の番人。
 *
 * <p>以前は MOD の {@code ArchitectureTest} が :core と MOD のソースを 1 つの木として数えていた。BX-339（決定 DL）で、:core の試験は
 * MOD を読まず MOD の試験は :core を読まない形にしたので、:core の側の数はここへ移した。MOD の側の数は MOD の {@code ArchitectureTest}
 * が持つ（同じ指標の上限は、持ち主のある側に今の値を置き、他方は 0）。メッセージの S1〜S11 はその計画の節、Phase 1 / BX-028 は
 * {@code docs/plan/archive/00_mod_refactoring_plan_2026-11-27.md} の番号。</p>
 */
class StructurePlanRatchetTest {
    /** :core の本体の木（{@code io/github/bulixengine}）。 */
    private static final Path MAIN = RatchetSupport.mainRoot();

    /** M2: フォーカス状態の持ち場（InteractionState だけ）。 */
    private static final int M2_MAX_FOCUS_STATE_OWNERS = 1;
    /** M4: テンプレート・バインディングを解釈する所（core/l2_document/dom の 1 か所）。 */
    private static final int M4_MAX_BINDING_INTERPRETERS = 1;
    /**
     * 解釈の 1 か所（core/l2_document/dom の状態の値の束縛）を成すファイル: 字句を読み解く {@code TextTemplate}・{@code BindingCondition}・{@code BindingPlan}、束縛の属性と
     * 雛形を節に覚える {@code NodeBinding}、値を写す {@code ReactiveDomBinder}（BX-382）。
     */
    private static final Set<String> CORE_BINDING_UNIT = Set.of("core/l2_document/dom/BindingPlan.java", "core/l2_document/dom/TextTemplate.java",
            "core/l2_document/dom/BindingCondition.java", "core/l2_document/dom/ReactiveDomBinder.java", "core/l2_document/dom/node_tree/NodeBinding.java");
    /** M5: 箱の木 → 断片木の段を作る所（V3Frame だけ）。 */
    private static final int M5_MAX_PIPELINE_BUILDERS = 1;
    /** M7: 2 つ以上のパッケージから参照される入れ子型（公開の面は公開面のまとまりとして除外）。 */
    private static final int M7_MAX_CROSS_PACKAGE_NESTED_TYPES = 0;
    /** M8: CSS 値を文字列で分割する自前の関数（2026-11-03 のコア分離以降の実測 9）。 */
    private static final int M8_MAX_CSS_SPLIT_HELPERS = 9;
    /** DOM 属性の直接書き換え（node/・パーサだけが構築の口 NodeBuild で書く）。 */
    private static final int DOM_MAX_DIRECT_ATTR_WRITES = 0;
    /** R6: 表示リストを作る一群の Pattern.compile（Phase 3 で 0）。 */
    private static final int R6_MAX_DISPLAY_LIST_BUILDER_REGEX = 0;

    /** 消した型の名前。文書に残ると、利用者が存在しないクラスを探すことになる。 */
    private static final List<String> REMOVED_TYPE_NAMES = List.of(
            "UIRenderer", "UIElement", "WebStateStore", "DomDiffEngine", "InteractionHandler", "DeclarativeBindingManager",
            "WebViewport", "WebActionRouter", "DragDropController", "SelectDropdownWidget", "WebRenderCore", "WebAnimator",
            "WebCanvasContext", "WebTextareaEditor", "IWebActionReceiver", "IWebScreenBlockEntity", "IWebSessionProvider",
            "TemplateEngine", "core.model", "DomEvent", "UiEvents");

    private static final List<Path> DOCUMENTS = List.of(Path.of("README.md"), Path.of("CONTRIBUTING.md"),
            Path.of("docs/COVERAGE.html"), Path.of("docs/ARCHITECTURE.html"), Path.of("docs/BENCHMARK.html"));

    private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)\\s*;");
    private static final Pattern FOCUS_STATE_FIELD =
            Pattern.compile("\\b(?:String|Element|HtmlNode)\\s+(?:focusedElementBaseId|activeElement|focusedNode)\\b(?!\\s*\\()");
    private static final Pattern NESTED_TYPE = Pattern.compile(
            "(?m)^\\s+(?:@[\\w.]+\\s+)*(?:public|protected|private)?\\s*(?:static\\s+)?(?:final\\s+)?"
                    + "(?:abstract\\s+)?(?:sealed\\s+)?(?:non-sealed\\s+)?(?:class|interface|record|enum)\\s+"
                    + "([A-Za-z_$][\\w$]*)");
    private static final Pattern SPLIT_METHOD = Pattern.compile(
            "\\bstatic\\s+(?:final\\s+)?[\\w.$<>\\[\\],? ]+?\\s+(split\\w*)\\s*\\(\\s*(?:final\\s+)?String\\b");
    /** M5 の組み立ての印: 箱の木 → 断片木の段を作る所（BX-188 で経路を 1 本にしてからは {@code V3Frame} だけ）。 */
    private static final Pattern NEW_PIPELINE = Pattern.compile("\\bnew\\s+(?:io\\.github\\.bulixengine\\.core\\.l3_layout\\.layout_fragment\\.)?FragmentPipeline\\s*\\(");
    /** 入力をイベントに合成する印（{@code UiInput} だけが使う）。 */
    static final List<String> INPUT_SYNTHESIS_MARKERS =
            List.of("CoreEvent.pointer", "CoreEvent.mouse", "CoreEvent.click", "core.l2_document.dom.focus_and_activation.StandardDefaultActions");

    @Test
    void domAttributesAreNotWrittenDirectly() throws IOException {
        // 節の欄は core.l2_document.dom.node_tree の外から見えない（BX-221 ①）。知らせを出さない書き込みは構築の口 NodeBuild だけ（BX-164B で節のメソッドから出した）
        Pattern write = Pattern.compile("\\bNodeBuild\\.(?:putAttribute|deleteAttribute)\\(");
        List<String> found = new ArrayList<>();
        for (Path path : javaFiles(MAIN)) {
            String rel = rel(path);
            if (rel.startsWith("core/l2_document/dom/node_tree/") || rel.startsWith("core/l2_document/dom/html_parser/")) continue;
            String[] lines = read(path).split("\n", -1);
            for (int i = 0; i < lines.length; i++) if (write.matcher(lines[i]).find()) found.add(rel + ":" + (i + 1));
        }
        assertAtMost("DOM 属性の直接書き換え", DOM_MAX_DIRECT_ATTR_WRITES, found,
                "setAttribute / removeAttribute（MutationObserver と無効化フックを通る経路）を使ってください（REFACTORING_PLAN Phase 1 / BX-028）。");
    }

    @Test
    void displayListBuilderRegexDoesNotGrow() throws IOException {
        // 表示リストを作る一群（シーンのたどり・シーン生成と、箱 1 つを描く部品）の合計（BX-196 で TreePainter・TreeStacking、BX-206B で一時アダプタを消した）
        List<String> found = new ArrayList<>();
        for (String name : List.of("SceneTraversal", "WalkSupport", "ItemComposer", "SceneEmitter", "SceneLayerProps", "SceneInlineBuilder",
                "PaintSupport", "BoxAnimation", "BoxDecorationPainter", "ControlPainter", "ItemProps", "BoxItemPainter", "TextRunPainter")) {
            Matcher m = Pattern.compile("Pattern\\.compile\\(").matcher(read(RatchetSupport.source(name)));
            while (m.find()) found.add(name);
        }
        assertAtMost("R6 DisplayListBuilder 一群の Pattern.compile", R6_MAX_DISPLAY_LIST_BUILDER_REGEX, found,
                "描画時に CSS 文字列を正規表現で解釈せず、計算済みスタイルの型付き値を使ってください（Phase 3 / BX-021）。");
    }

    @Test
    void focusStateOwnersDoNotGrow() throws IOException {
        List<String> owners = new ArrayList<>();
        for (Path path : javaFiles(MAIN)) if (FOCUS_STATE_FIELD.matcher(read(path)).find()) owners.add(rel(path));
        assertAtMost("M2 フォーカス状態の持ち場", M2_MAX_FOCUS_STATE_OWNERS, owners,
                "ノードをキーにした対話状態は InteractionState に集めてください（STRUCTURE_PLAN S2）。");
    }

    @Test
    void bindingInterpretersDoNotGrow() throws IOException {
        List<String> interpreters = new ArrayList<>();
        for (Path path : javaFiles(MAIN.resolve("core/l2_document/dom"))) {
            String rel = rel(path);
            if (isBindingInterpreter(read(path))) {
                String unit = CORE_BINDING_UNIT.contains(rel) ? "core/l2_document/dom の状態の値の束縛" : rel;
                if (!interpreters.contains(unit)) interpreters.add(unit);
            }
        }
        assertAtMost("M4 テンプレート・バインディングの解釈", M4_MAX_BINDING_INTERPRETERS, interpreters,
                "解釈は core/l2_document/dom の 1 クラスに寄せてください（STRUCTURE_PLAN S6）。");
    }

    /** テンプレート・i18n・仮想リストの印か、バインディングの属性を 2 種類以上読むか（MOD の {@code ArchitectureTest} と同じ判定）。 */
    static boolean isBindingInterpreter(String content) {
        boolean hasTemplate = content.contains("\"{{\"");
        boolean hasI18n = content.contains("data-i18n");
        boolean hasVirtualList = content.contains("data-scroll-y") || content.contains("data-container-width") || content.contains("data-visible-rows");
        int attributes = 0;
        for (String attribute : List.of("\"data-model\"", "\"data-bind\"", "\"data-if\"", "\"data-show\"",
                "\"data-for\"", "\"data-list\"", "\"data-class\"", "\"data-channel\"", "\"data-hud-\"", "\"data-tracker-\"")) {
            if (content.contains(attribute)) attributes++;
        }
        return hasTemplate || hasI18n || hasVirtualList || attributes >= 2;
    }

    @Test
    void pipelineBuildersDoNotGrow() throws IOException {
        List<String> builders = new ArrayList<>();
        for (Path path : javaFiles(MAIN)) if (NEW_PIPELINE.matcher(read(path)).find()) builders.add(rel(path));
        assertAtMost("M5 スタイル→レイアウト→ディスプレイリストの組み立て", M5_MAX_PIPELINE_BUILDERS, builders,
                "組み立ては V3Frame の 1 つにしてください（1 回だけのフレームは FrameRender から V3Frame を使う。STRUCTURE_PLAN S7）。");
    }

    @Test
    void inputSynthesisIsCentralized() throws IOException {
        Path input = RatchetSupport.source("UiInput");
        assertTrue(Files.isRegularFile(input), "入力経路の本体がありません: " + input);
        String inputContent = read(input);
        for (String marker : INPUT_SYNTHESIS_MARKERS) {
            assertTrue(inputContent.contains(marker), "UiInput が " + marker + " を使っていません。入力合成の置き場所が変わった可能性があります");
        }
        // MOD の入力の層がこれらの印を持たないことは MOD の ArchitectureTest が見る
    }

    /**
     * 部品（コンポーネント）単位のパッケージ名: {@code core.l4_paint.paint_item} / {@code core.l4_paint.gpu_renderer} は {@code core.l4_paint} の内側として 1 つに数える
     * （S5: 型の置き場を層の内側のサブパッケージへ分けても、部品の外へ漏れていない入れ子型は漏れとみなさない）。
     */
    private static String componentOf(String pkg) {
        Matcher m = Pattern.compile("^(io\\.github\\.bulixengine\\.core\\.(?:l3_layout|l4_paint|l5_host|l[12]_[a-z]+\\.[a-z0-9_]+))(?:\\..*)?$").matcher(pkg);
        return m.matches() ? m.group(1) : pkg;
    }

    private record NestedType(String component, Pattern reference) {}

    @Test
    void crossPackageNestedTypesDoNotGrow() throws IOException {
        Map<String, NestedType> nested = new LinkedHashMap<>();
        Map<Path, String> sources = new LinkedHashMap<>();
        for (Path path : javaFiles(MAIN)) sources.put(path, read(path));
        for (var e : sources.entrySet()) {
            String pkg = packageOf(e.getValue(), e.getKey());
            if (io.github.bulixengine.architecture_guards.public_surface.PublicFaces.isPublic(pkg + ".X")) continue; // 公開の面（api と BX-360 からの host・web ほか）
            String owner = e.getKey().getFileName().toString().replace(".java", "");
            Matcher matcher = NESTED_TYPE.matcher(e.getValue());
            while (matcher.find()) {
                String name = matcher.group(1);
                if (!name.equals(owner)) {
                    String key = owner + "." + name;
                    nested.putIfAbsent(key, new NestedType(componentOf(pkg), Pattern.compile("\\b" + Pattern.quote(key) + "\\b")));
                }
            }
        }
        Map<String, Set<String>> references = new LinkedHashMap<>();
        nested.keySet().forEach(key -> references.put(key, new LinkedHashSet<>()));
        for (var e : sources.entrySet()) {
            String pkg = componentOf(packageOf(e.getValue(), e.getKey()));
            for (Map.Entry<String, NestedType> entry : nested.entrySet()) {
                NestedType type = entry.getValue();
                if (pkg.equals(type.component)) continue;
                // 完全な名前があるファイルだけ、正規表現で前後の単語境界を確かめる。
                if (e.getValue().contains(entry.getKey()) && type.reference.matcher(e.getValue()).find()) {
                    references.get(entry.getKey()).add(pkg);
                }
            }
        }
        List<String> leaked = new ArrayList<>();
        for (Map.Entry<String, Set<String>> entry : references.entrySet()) {
            if (entry.getValue().size() >= 2) {
                leaked.add(entry.getKey() + " [" + nested.get(entry.getKey()).component + "] ← " + String.join(", ", entry.getValue()));
            }
        }
        assertAtMost("M7 2 つ以上のパッケージから参照される入れ子型", M7_MAX_CROSS_PACKAGE_NESTED_TYPES, leaked,
                "複数の層から使う型はトップレベルへ出してください（STRUCTURE_PLAN S8・CONTRIBUTING）。");
    }

    @Test
    void cssSplitHelpersDoNotGrow() throws IOException {
        List<String> helpers = new ArrayList<>();
        for (Path path : javaFiles(MAIN)) {
            String rel = rel(path);
            String content = read(path);
            if (rel.equals("core/l2_document/css/stylesheet/CssParser.java")) {
                // CssTokenizer は互換のための薄い窓口。中の split* は数えず、窓口自体を 1 つと数える。
                if (content.contains("class CssTokenizer")) helpers.add(rel + "#CssTokenizer");
                continue;
            }
            boolean cssScope = rel.startsWith("core/l2_document/css/") || rel.equals("core/l3_layout/BoxTreeBuilder.java")
                    || rel.equals("core/l3_layout/GridLayoutEngine.java") || rel.equals("core/l4_paint/box_painting/border_and_background/BoxDecorations.java");
            if (!cssScope) continue;
            Matcher matcher = SPLIT_METHOD.matcher(content);
            while (matcher.find()) helpers.add(rel + "#" + matcher.group(1));
        }
        assertAtMost("M8 CSS 値を文字列で分割する関数", M8_MAX_CSS_SPLIT_HELPERS, helpers, "CssSyntax のコンポーネント値に寄せてください（STRUCTURE_PLAN S10）。");
    }

    @Test
    void documentsDoNotMentionRemovedTypes() throws IOException {
        List<String> violations = new ArrayList<>();
        for (Path document : DOCUMENTS) {
            if (!Files.isRegularFile(document)) continue;
            String content = read(document);
            for (String removed : REMOVED_TYPE_NAMES) {
                if (Pattern.compile("\\b" + Pattern.quote(removed) + "\\b").matcher(content).find()) violations.add(document + " → " + removed);
            }
        }
        assertTrue(violations.isEmpty(), "消した型の名前が文書に残っています。現在の名前へ直すか、名前を出さずに説明してください:\n  "
                + String.join("\n  ", violations));
    }

    @Test
    void singleMutationPipelineWithoutDomPatch() throws IOException {
        List<String> violations = new ArrayList<>();
        for (Path path : javaFiles(MAIN)) if (read(path).contains("\"dom_patch\"")) violations.add(rel(path) + " が \"dom_patch\" を参照しています");
        assertTrue(violations.isEmpty(), "差分の送り方は dom_mutations 1 系統にしてください（STRUCTURE_PLAN S11）:\n  " + String.join("\n  ", violations));
    }

    // ---- 道具 ----

    private static List<Path> javaFiles(Path root) throws IOException {
        assertTrue(Files.isDirectory(root), "ソースディレクトリが見つかりません: " + root.toAbsolutePath());
        return RatchetSupport.javaFiles(root);
    }

    private static String read(Path path) throws IOException {
        return Files.readString(path, StandardCharsets.UTF_8);
    }

    /** 本体の木からの相対パス（{@code core/...}）。 */
    private static String rel(Path path) {
        return RatchetSupport.rel(MAIN, path);
    }

    private static String packageOf(String content, Path path) {
        Matcher matcher = PACKAGE.matcher(content);
        if (!matcher.find()) fail("package 宣言がありません: " + path);
        return matcher.group(1);
    }

    private static void assertAtMost(String metric, int limit, Collection<String> found, String advice) {
        if (found.size() > limit) {
            fail("【ラチェット違反】 " + metric + " が上限 " + limit + " を超えました（実測 " + found.size() + "）:\n  "
                    + String.join("\n  ", found) + "\n" + advice);
        }
    }
}

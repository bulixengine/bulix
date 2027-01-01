package io.github.bulixengine.architecture_guards.state_and_lifetime;

import static io.github.bulixengine.architecture_guards.ArchitectureSources.ALL_MODULE_MAIN_ROOTS;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.PURE_JAVA_MAIN_ROOTS;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.allSourceRoots;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.checkCodeLines;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.checkTypeNames;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.repoRoot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 状態の持ち場の番人: 状態は 1 つのビューに閉じ、プロセスに 1 つの可変の状態・切り替えを足さない。DOM と規則の表は汚れの印・版の数を持たず
 * （足切りの入口は変更台帳だけ）、ホストは入力・編集の状態を持たない。
 *
 * <p>名前で見る番人（{@code dirty}・{@code version}・消した口の名前）は、持ち込みたくない考えを名前で止めるもので、型の参照には現れない。どれも
 * 「その名前が無いこと」を見るので、今ある物の改名では落ちない。</p>
 */
public class EngineStateGuardTest {

    static final int MAX_VOLATILE_STATIC = 14; // 不変の表（IMMUTABLE_TABLE）は数えない。下げるだけ（消した欄の経緯は git の履歴）

    static final int MAX_THREAD_LOCAL_STATIC = 3;

    static final int MAX_ATOMIC_STATIC = 3; // BX-261: yt-dlp の取得と動画の中継の番号を MOD へ移して 5 → 3

    static final int MAX_EPOCH_STATIC = 0;

    private static final Pattern STATIC_FIELD_DECL = Pattern.compile(
            "^\\s*(?:(?:public|private|protected)\\s+)?static\\s+(?!class\\b|interface\\b|enum\\b|record\\b|void\\b)([^(=;]+?)\\s+(\\w+)\\s*(?:=|;)");

    private static final Pattern VOLATILE_MOD = Pattern.compile("\\bvolatile\\b");

    private static final Pattern THREAD_LOCAL_TYPE = Pattern.compile("\\bThreadLocal\\b");

    private static final Pattern ATOMIC_TYPE = Pattern.compile(
            "\\b(AtomicInteger|AtomicLong|AtomicReference|AtomicBoolean|AtomicIntegerArray|AtomicLongArray|LongAdder|DoubleAdder)\\b");

    public record StaticCounts(int volatileFields, int threadLocals, int atomics, int epochs) {}

    public static StaticCounts countGlobalMutableStatics(Path dir) throws IOException {
        return countGlobalMutableStatics(dir, Set.of());
    }

    /** {@code immutable}（鍵は {@code dir} からの相対パス#欄）に載る欄は数えない（BX-314: 一度だけ埋めて読むだけの不変の表は可変の状態でない）。 */
    static StaticCounts countGlobalMutableStatics(Path dir, Set<String> immutable) throws IOException {
        int vol = 0, tl = 0, atom = 0, epoch = 0;
        for (Path f : RatchetSupport.javaFiles(dir)) {
            String rel = RatchetSupport.rel(dir, f);
            String stripped = RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false);
            for (String line : stripped.split("\\R")) {
                Matcher m = STATIC_FIELD_DECL.matcher(line);
                if (!m.find()) continue;
                String decl = m.group(1);
                String name = m.group(2);
                if (immutable.contains(rel + "#" + name)) continue;
                if (VOLATILE_MOD.matcher(decl).find()) vol++;
                if (THREAD_LOCAL_TYPE.matcher(decl).find()) tl++;
                if (ATOMIC_TYPE.matcher(decl).find()) atom++;
                if (name.endsWith("EPOCH") && !decl.contains("int")) epoch++;
            }
        }
        return new StaticCounts(vol, tl, atom, epoch);
    }

    @Test
    void globalMutableStaticsAreBounded() throws IOException {
        Path coreMain = repoRoot().resolve("core/src/main/java/io/github/bulixengine");
        Set<String> immutable = new TreeSet<>();
        try (java.io.InputStream in = EngineStateGuardTest.class.getResourceAsStream("/architecture_guards/static-state-classification.txt")) {
            assertTrue(in != null, "static-state-classification.txt がテストのリソースに無い");
            StaticFieldScan.readTable(in).forEach((k, v) -> { if (v[0].equals("IMMUTABLE_TABLE")) immutable.add(k); });
        }
        StaticCounts c = countGlobalMutableStatics(coreMain, immutable);
        System.out.println("STATICS " + c);
        assertTrue(c.volatileFields() >= 10 && c.atomics() >= 2, "検出器が壊れている: " + c);
        assertTrue(c.volatileFields() <= MAX_VOLATILE_STATIC,
                "static volatile が増加: " + c.volatileFields() + " > " + MAX_VOLATILE_STATIC);
        assertTrue(c.threadLocals() <= MAX_THREAD_LOCAL_STATIC,
                "static ThreadLocal が増加: " + c.threadLocals() + " > " + MAX_THREAD_LOCAL_STATIC);
        assertTrue(c.atomics() <= MAX_ATOMIC_STATIC,
                "static Atomic/LongAdder が増加: " + c.atomics() + " > " + MAX_ATOMIC_STATIC);
        assertTrue(c.epochs() <= MAX_EPOCH_STATIC,
                "共有 EPOCH カウンタが増加: " + c.epochs() + " > " + MAX_EPOCH_STATIC);
        // 上限以下なら通す（BX-314・決定 CY。以前は減ったら上限を下げる厳密な一致）。1 つずつの理由は StaticStateRatchetTest の表
    }

    /**
     * プロセスに 1 つの状態・切り替えを持つと決めたファイル（全モジュールの本体からのリポジトリ相対パス）。ここに無いファイルは
     * {@link #newPathDoesNotReadProcessSwitches} が見張る（BX-314・決定 CY: 以前は新経路のソースを手で足す一覧 {@code NEW_PATH_SOURCES} で、
     * 足し忘れたクラスは見張られなかった。今は新しいクラスを足さなくても見張る）。どれも {@code StaticStateRatchetTest}・
     * {@code ModStaticStateRatchetTest} の表に分類と理由がある（文脈の口・書体の目録・計測・MOD のゲームのクライアントとサーバーの登録簿ほか）。
     * 切り替えを読まなくなったファイルは一覧から外す（{@link #newPathDoesNotReadProcessSwitches} が古い行を落とす）。
     */
    static final List<String> PROCESS_SWITCH_HOLDERS = List.of(
            "core/src/main/java/io/github/bulixengine/core/l5_host/engine_context/EngineContext.java",
            "core/src/main/java/io/github/bulixengine/core/l2_document/css/computed_style/GlyphUnits.java",
            "core/src/main/java/io/github/bulixengine/core/l2_document/dom/BindingHooks.java",
            "core/src/main/java/io/github/bulixengine/core/l2_document/dom/html_parser/CharacterReferences.java",
            "core/src/main/java/io/github/bulixengine/core/l2_document/dom/element_definitions/ElementRegistry.java",
            "core/src/main/java/io/github/bulixengine/core/l2_document/dom/html_parser/HtmlParser.java",
            "core/src/main/java/io/github/bulixengine/core/l3_layout/LayoutTaskPool.java",
            "core/src/main/java/io/github/bulixengine/core/l4_paint/box_painting/image_placement/PaintServices.java",
            "core/src/main/java/io/github/bulixengine/core/l4_paint/renderer_ports/GpuCoverage.java",
            "core/src/main/java/io/github/bulixengine/core/l1_base/raster/image_decoding/ImageDecoder.java",
                        "core/src/main/java/io/github/bulixengine/core/l1_base/text/font/FontFaceRules.java",
            "core/src/main/java/io/github/bulixengine/core/l1_base/text/font/SystemFonts.java");

    /**
     * 近道・切り分けの切り替え（{@code Shortcut}・{@code EngineFlags}・文脈の {@code ContextFlags} とその読み口 {@code ctx.flags()}・{@code EngineContext.current().flags()}）・
     * {@code static volatile}・{@code ThreadLocal}。描画命令の {@code flags()}（座標の基準の印）は切り替えではないので数えない。
     */
    public static final Pattern PROCESS_SWITCH_READ = Pattern.compile(
            "\\b(Shortcut|EngineFlags|ContextFlags|ThreadLocal)\\b|\\bstatic\\s+volatile\\b|parentRelativeSource|\\b(ctx|context|current\\(\\))\\.flags\\(\\)");

    @Test
    void newPathDoesNotReadProcessSwitches() throws IOException {
        List<String> bad = new ArrayList<>();
        Set<String> holders = new TreeSet<>();
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            Path dir = repoRoot().resolve(root);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                List<String> hits = checkCodeLines(f, PROCESS_SWITCH_READ);
                if (hits.isEmpty()) continue;
                String rel = RatchetSupport.rel(repoRoot(), f);
                if (PROCESS_SWITCH_HOLDERS.contains(rel)) holders.add(rel);
                else for (String h : hits) bad.add(rel + " " + h);
            }
        }
        for (String h : PROCESS_SWITCH_HOLDERS) if (!holders.contains(h)) bad.add("一覧の行が古い（もう切り替えを読まない・無い。一覧から外す）: " + h);
        assertEquals(List.of(), bad, "プロセス共有の切り替え・可変状態を読んでいる（計画書 §5-4。状態は 1 ビューに閉じる。プロセスに 1 つの状態なら"
                + " static の表に分類して PROCESS_SWITCH_HOLDERS へ）");
    }

    /** {@code disabled} 属性を直に読む呼び出し。 */
    private static final Pattern DISABLED_READ = Pattern.compile("\\b(hasAttribute|getAttribute|getAttributeOr|attr|containsKey|get)\\(\"disabled\"");

    /**
     * 部品が無効かは {@code FormRules#isDisabled} だけが答える（BX-388。以前は 16 か所が属性を直に読み、{@code fieldset} の中の欄を使えるものとして扱った）。
     * 属性を直に読んでよいのは、その規則の 1 か所と、属性そのものを映す {@code isDisabled}、無効の意味が違うシートの {@code disabled}。
     */
    @Test
    void theDisabledAttributeIsReadOnlyByTheFormRules() throws IOException {
        String dom = "core/src/main/java/io/github/bulixengine/core/l2_document/dom/";
        java.util.Map<String, Integer> reads = new java.util.TreeMap<>();
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            Path dir = repoRoot().resolve(root);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                int hits = 0;
                for (String line : Files.readAllLines(f)) if (DISABLED_READ.matcher(line).find()) hits++;
                if (hits > 0) reads.put(RatchetSupport.rel(repoRoot(), f), hits);
            }
        }
        assertEquals(java.util.Map.of(dom + "form_controls/FormRules.java", 1, dom + "html_elements/HtmlElementKinds.java", 3, dom + "document_object/DocumentSheets.java", 2), reads,
                "disabled 属性を直に読んでいる（FormRules#isDisabled に聞く）");
    }

    /** プロセスの文脈（global）の差し込み口を書き換える呼び出し。 */
    private static final Pattern GLOBAL_CONTEXT_WRITE = Pattern.compile("\\bglobal\\(\\)\\s*\\.\\s*updateHost\\b");

    /**
     * エンジンのモジュールはプロセスの文脈（{@code EngineContext.global()}）を書き換えない（計画書 BX-337）: 面の翻訳・資源・{@code @font-face} の
     * 登録簿は面ごとの文脈が持つ（以前は面を作るたびに JVM 全体の翻訳・資源を書き換え、後の面が前の面を上書きした）。global を書き換えるのは
     * プロセスのホスト（MOD の初期化など、エンジンの外）だけ。
     */
    @Test
    void engineModulesDoNotRewriteTheGlobalContext() throws IOException {
        assertTrue(GLOBAL_CONTEXT_WRITE.matcher("EngineContext.global().updateHost(h -> h)").find(), "検査器が書き換えを見つける");
        List<String> bad = new ArrayList<>();
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            Path dir = repoRoot().resolve(root);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                for (String h : checkCodeLines(f, GLOBAL_CONTEXT_WRITE)) bad.add(RatchetSupport.rel(repoRoot(), f) + " " + h);
            }
        }
        assertEquals(List.of(), bad, "エンジンがプロセスの文脈を書き換えている（面ごとの文脈 EngineContext(HostServices) へ渡す。BX-337）");
    }

    /**
     * 節の欄（属性の表・子の並び・親・文字・文書・印・重ね先）は {@code core.l2_document.dom.node_tree} の中だけが触り、外は読む口と構築の口を通す
     * （BX-221 ①。表現を替えられるようにするため）。公開の欄は不変の {@code nodeType}・{@code tag} だけ。
     */
    @Test
    void domNodeFieldsStayHidden() {
        List<String> exposed = new ArrayList<>();
        for (Class<?> c = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.class; c != Object.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                int m = f.getModifiers();
                if (java.lang.reflect.Modifier.isStatic(m) || !java.lang.reflect.Modifier.isPublic(m)) continue;
                if (java.lang.reflect.Modifier.isFinal(m) && Set.of("nodeType", "tag").contains(f.getName())) continue;
                exposed.add(c.getSimpleName() + "#" + f.getName());
            }
        }
        assertEquals(List.of(), exposed, "節の欄が公開に戻った（BX-221 ①。読む口・構築の口を通す。計画書 §3.7）");
    }

    /**
     * BX-244 で {@code UiView} から MOD の {@code SessionContext} へ移した、Minecraft のサーバー同期の状態と口（サーバー所有か・ヘッドレスか・
     * 受けた木の要約・同期要求の間隔・画面の大きさを誰が決めるか・ホストの上書きのフック・再同期の木の採用）。コアのビューは文書を入れる
     * {@code installDocument} だけを持つ（ホストが中身を差し替えた文書を組み直す {@code reloadDocumentInPlace} は BX-365E で消した。MOD は
     * 公開の DOM で同じ文書へ写す）。
     */
    static final Pattern MINECRAFT_SYNC_STATE = Pattern.compile(
            "\\b(serverManaged|ServerManaged|headlessState|HeadlessState|lastSyncRequestTime|shouldRequestSync|domHash|DomHash"
                    + "|explicitSize|ExplicitSize|applyOverrides|ServerTreeAdoption|setRequested|isRequested)\\b");

    @Test
    void minecraftSyncStateStaysOutOfCore() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : PURE_JAVA_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), MINECRAFT_SYNC_STATE)) bad.add(root + "/" + hit);
        }
        assertEquals(List.of(), bad, "Minecraft のサーバー同期の状態がコアに戻った（MOD の SessionContext が持つ。計画書 §3.6 BX-244）");
    }

    /**
     * BX-246A で消した、MOD だけのテキスト欄の編集（Minecraft の隠した入力欄 {@code EditBox} を包んだ {@code WebTextInputHost}・
     * textarea 用の {@code TextareaEditor} とその状態 {@code TextEditState}・ビューの描画 ID ごとのキャレットとスクロールの表）。
     * スタンドアロンと MOD はどちらも {@code TextEditController}（{@code UiInput#textEdit()}）で編集する。
     */
    static final List<String> M4_3A_DELETED_TYPES = List.of("WebTextInputHost", "TextareaEditor", "TextEditState",
            "WebFocusNavigator", "WebSelectDropdownWidget"); // BX-246B: フォーカスの移動と select の一覧も 1 つの部品（InputFocus・SelectController）

    @Test
    void textEditingHasOneImplementation() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        roots.addAll(List.of("core/src/test/java", "core/src/test/fixtures/java", "core-gl/src/test/java"));
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), M4_3A_DELETED_TYPES));
        // MOD の側（EditBox・SelectPopup・UiFocus を直接持たない）は MOD の ModHealthRatchetTest が見る（BX-339）
        for (String hit : checkCodeLines(repoRoot().resolve("core/src/main/java/io/github/bulixengine/core/l5_host"),
                Pattern.compile("\\b(inputScrollOffsets|textareaCursorIndex|textareaScrollRow|clearTextEditState|activeInputText)\\b"))) {
            bad.add("core/l5_host/" + hit);
        }
        assertEquals(List.of(), bad, "テキスト欄の編集の別の実装が戻った（TextEditController だけで編集する。計画書 §3.6 BX-246A）");
    }

    /**
     * BX-247A で消した、ホストが継いでフックを上書きしていたビュー {@code UiView}。1 画面の核は {@code EngineView}（final）で、ホスト
     * （MOD の {@code SessionContext}・{@code StandaloneHost}）はそれを持ち、事情は {@code ViewHost} で渡す。MOD の画面だけが使う状態
     * （編集中の入力欄の ID・範囲選択・テンプレート変数の更新の記録）はコアのビューに置かない（MOD の {@code SessionInput}・{@code SessionContext}）。
     */
    static final Pattern MOD_ONLY_VIEW_STATE = Pattern.compile(
            "\\b(activeInputId|activeInputBaseId|setActiveInputId|activateInput|isFocusedBase|envLastUpdate|envUsedKeys|envApplied)\\b");

    @Test
    void hostsHoldTheViewInsteadOfExtendingIt() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = allSourceRoots();
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), List.of("UiView")));
        for (String root : PURE_JAVA_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), MOD_ONLY_VIEW_STATE)) bad.add(root + "/" + hit);
        }
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), Pattern.compile("\\bextends\\s+EngineView\\b"))) bad.add(root + "/" + hit);
        }
        assertEquals(List.of(), bad, "ビューを継ぐホストか、MOD だけの状態がコアのビューに戻った（ホストは EngineView を持ち ViewHost を渡す。計画書 §3.6 BX-247A）");
    }

    /**
     * BX-247B で {@code StandaloneView} から入力の振り分け {@code InputRouter}へ移した、窓の入力の状態と規則（押下中のボタン・
     * 一覧が使った押下の解放・{@code data-orbit} のドラッグ・要素インスペクタ・ポインタの位置・リンクの受け皿）と、それが直接使っていた入力の部品と
     * 3D のカメラの操作。窓のホスト {@code StandaloneHost} は大きさ・クリップボード・描画ループだけを持ち、入力は {@code InputRouter} へ渡す。
     */
    static final Pattern HOST_INPUT_STATE = Pattern.compile(
            "\\b(SelectController|TextEditController|InputFocus|ScrollInput|SmoothScrolls|Scene3DWorld|CameraOrbit|ElementInspector|ClickSink"
                    + "|mouseDown|otherButton|swallowRelease|orbitWorld|inspector|mouseX|mouseY|navigation|linkSink)\\b");

    @Test
    void standaloneHostHoldsNoInputState() throws IOException {
        Path host = RatchetSupport.source("StandaloneHost");
        String code = RatchetSupport.stripCommentsAndStrings(Files.readString(host, StandardCharsets.UTF_8), false);
        List<String> bad = new ArrayList<>();
        Matcher m = HOST_INPUT_STATE.matcher(code);
        while (m.find()) bad.add(m.group(1));
        assertEquals(List.of(), bad, "窓のホストが入力の状態か入力の部品を直接持った（InputRouter へ渡す。計画書 §3.6 BX-247B）");
    }

    /**
     * BX-245A で消した、セッションの名前で補間の状態を引くプロセス共有の表とその口（ホストが差し込む置き場・ビューが描画器の名前に合わせる口・
     * 描画器の名前と「動いている補間があるか」の問い合わせ）。補間の状態は {@code EngineView#cssAnimations()} がビューごとに持ち、描画は
     * {@code SceneSource#animations()} から読む。描画器はセッションの名前を持たない。
     */
    static final Pattern SESSION_KEYED_ANIMATION = Pattern.compile(
            "\\b(adoptSessionId|hasSessionState|peekNodeState|clearSession|animationStateStore|StateStore|anyActiveAt)\\b|CssAnimator\\.states\\(");

    @Test
    void animationStatesBelongToTheView() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : PURE_JAVA_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), SESSION_KEYED_ANIMATION)) bad.add(root + "/" + hit);
        }
        Pattern backendSession = Pattern.compile("\\bsessionId\\b|\\bSESSIONS\\b|hasActiveAnimation\\(");
        for (String dir : List.of("core/src/main/java/io/github/bulixengine/core/l4_paint", "core-gl/src/main/java", "core-vulkan/src/main/java")) {
            for (String hit : checkCodeLines(repoRoot().resolve(dir), backendSession)) bad.add(dir + "/" + hit);
        }
        assertEquals(List.of(), bad, "補間の状態をセッションの名前で引く共有の表か、描画器のセッションの名前が戻った（ビューが持つ。計画書 §3.6 BX-245A）");
    }

    /**
     * BX-284（計画書 §1.16 の 1・§2.1）: DOM の節とビューが節ごとに持つ状態（{@code StateFlags}）は汚れの印を持たない。変化の入口は変更台帳
     * {@code ChangeLedger} 1 本で、「次のフレームに仕事があるか」も凍結の前の台帳が空か（{@code ChangeLedger#hasPending}）で答える。
     * {@code core.l2_document.dom} の下には {@code dirty} を名に含む識別子（印の欄・ビット・数・立てる口・片付ける口）を置かず、全てのモジュールから
     * 印を数える・問う口を呼ばない。
     */
    static final Pattern DOM_DIRTY_MARK = Pattern.compile("(?<![a-z])dirty|Dirty|DIRTY"); // 小文字の綴りは語の頭だけ（BX-314。小文字に続けば別の語）

    static final Pattern DIRTY_NODE_QUERY = Pattern.compile(
            "\\b(hasDirtyNodes|mayHaveDirtyNodes|styleDirtyOnlyIn|clearAllStyleDirty|clearStyleDirty\\w*|isStyleDirty|markStyleDirty"
                    + "|markSubtreeDirty|markDirtyBelow|subtreeDirty|dirtyBelow|dirtyBits|pruneRestyle)\\b");

    @Test
    void domNodesCarryNoDirtyMarks() throws IOException {
        List<String> bad = new ArrayList<>(checkCodeLines(repoRoot().resolve("core/src/main/java/io/github/bulixengine/core/l2_document/dom"), DOM_DIRTY_MARK));
        for (String root : ALL_MODULE_MAIN_ROOTS) bad.addAll(checkCodeLines(repoRoot().resolve(root), DIRTY_NODE_QUERY));
        assertEquals(List.of(), bad, "DOM の節に汚れの印が戻った（入口は変更台帳だけ。計画書 §1.16 の 1・BX-284）");
    }

    /** 版の数（{@code version} を名に含む識別子）。規則の集合・宣言・DOM の属性は不変の値を {@code ==} で比べる（BX-285）。 */
    static final Pattern VERSION_COUNTER = Pattern.compile("(?<![a-z])version|Version|VERSION"); // 小文字の綴りは語の頭だけ（BX-314。conversion は版の数でない）

    @Test
    void ruleSetsAndDomCarryNoVersionCounters() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String dir : List.of("core/l2_document/css", "core/l2_document/dom", "core/l2_document/box_tree", "core/l5_host/document_loading/Document.java")) {
            bad.addAll(checkCodeLines(repoRoot().resolve("core/src/main/java/io/github/bulixengine/" + dir), VERSION_COUNTER));
        }
        assertEquals(List.of(), bad, "規則の集合・宣言・DOM の属性に版の数が戻った（派生は不変の値の一部で、読み手は == で比べる。計画書 §1.16 の 2・3・BX-285）");
    }

    /**
     * 不変の {@code Style} に掛ける記憶（{@code paintMemo}・{@code paintMemoSelf}）に、空の入れ物を置いて後から書き換える形
     * （{@code s -> new Holder()}）。BX-286 で角の半径・丸めた角・シェーダーのグラデーションの 3 つを消した（計画書 §1.16 の外れ 4）。
     * 記憶に置くのはスタイルだけで決まる不変の値で、寸法に依る値は使う所で純な関数として解く。
     */
    private static final Pattern STYLE_MEMO_HOLDER = Pattern.compile("paintMemo(?:Self)?\\([^;]*->\\s*new\\s+\\w+\\s*\\(\\s*\\)\\s*\\)");

    @Test
    void styleMemosHoldNoMutableHolders() throws IOException {
        List<String> bad = checkCodeLines(repoRoot().resolve("core/src/main/java/io/github/bulixengine"), STYLE_MEMO_HOLDER);
        assertEquals(List.of(), bad, "不変の Style に書き換える入れ物の記憶が戻った（スタイルだけで決まる不変の値を置く。寸法に依る値は純な関数で解く。BX-286）");
    }

    @Test
    void styleMemoHolderDetectorWorks() throws IOException {
        RatchetSupport.withTempSources(Map.of("Painter.java",
                "class Painter {\n  /** paintMemoSelf(K, s -> new Box()) は注釈 */\n  Box a = style.paintMemoSelf(K, s -> new Box());\n"
                        + "  List<X> b = style.paintMemoSelf(K, Painter::layers);\n  C c = style.paintMemo(K, k -> new C(1, 2));\n}"),
                dir -> assertEquals(1, checkCodeLines(dir, STYLE_MEMO_HOLDER).size(), "空の入れ物を置く形だけを数える"));
    }

    @Test
    void versionCounterDetectorWorks() throws IOException {
        RatchetSupport.withTempSources(Map.of("Rules.java",
                "class Rules {\n  /** version は注釈なので数えない */\n  private int indexedVersion = -1;\n  int attrVersion() { return 0; }\n"
                        + "  float conversion = 1;\n  int inversionCount;\n}"),
                dir -> assertEquals(2, checkCodeLines(dir, VERSION_COUNTER).size(), "注釈の外の版の数を数える（conversion・inversion は数えない）"));
    }

    @Test
    void domDirtyMarkDetectorWorks() throws IOException {
        RatchetSupport.withTempSources(Map.of("Flags.java",
                "class Flags {\n  /** dirty は注釈なので数えない */\n  private int dirty = 1;\n  boolean isStyleDirty() { return true; }\n}"),
                dir -> {
                    assertEquals(2, checkCodeLines(dir, DOM_DIRTY_MARK).size(), "注釈の外の dirty を数える");
                    assertEquals(1, checkCodeLines(dir, DIRTY_NODE_QUERY).size(), "印を問う口を数える");
                });
    }
}

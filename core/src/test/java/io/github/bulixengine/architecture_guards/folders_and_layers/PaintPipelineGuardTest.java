package io.github.bulixengine.architecture_guards.folders_and_layers;

import static io.github.bulixengine.architecture_guards.ArchitectureSources.ALL_MODULE_MAIN_ROOTS;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.allSourceRoots;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.checkCodeLines;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.checkTypeNames;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.repoRoot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.architecture_guards.MethodRefs;
import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import io.github.bulixengine.architecture_guards.MethodRefs.Site;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 描画の側の番人: 描画は確定したフレームの値だけを読み、論理の状態に触れない。走査器と描画器は列を前から 1 度だけ読み、項目ごとに物を作らず、
 * シーンは文書の大きさに比例する索引を持たない。
 */
class PaintPipelineGuardTest {

    /**
     * 論理の側（ビュー・レイアウト・入力）が書き換える状態の型。描画の側（{@code core.l4_paint}・core-gl・core-vulkan）はこれらを読まず、
     * {@code EngineView#renderFrame} が作る不変のフレームの値（シーン・スクロール量の写し {@code ScrollOffsets}・平行移動の写し・重ね描き）
     * だけを読む。以前はフレームの動的な値がビューのライブの {@code ScrollState} を持ち、描画器がフレームごとにそれを写していた。
     * 3D のワールドも、論理の側が変形を解いて作る不変の写し {@code Scene3DSnapshot}（{@code SceneSource#scene3d}）だけを読む（BX-248B。以前は
     * ホストが渡すライブのワールドの引き当てを読み、描画器がワールドの変形を解いてカメラの縦横比を書き込んでいた）。
     */
    static final List<String> LOGIC_SIDE_STATE_TYPES = List.of("ScrollState", "EngineView", "InteractionState", "UiTimers", "ChangeLedger",
            "LayoutCache", "V3Frame", "SmoothScrolls", "DomEdits", "FrameRequests", "ViewHost", "UiInput", "Scene3DWorlds", "BoxLayoutQuery",
            // BX-248B: 3D のワールドは写し Scene3DSnapshot（SceneSource#scene3d）で読み、ライブのワールドとその部品は読まない
            "Scene3DWorld", "Scene3DArena", "Transform3DSystem", "MaterialPool", "GeometryPool",
            // BX-382: 文書・ビュー・場面の間だけ要る状態のまとまりと、そこへの道
            "LiveDocument", "HostedDocument", "ViewSettings", "InputDevice", "Leases", "Lease");

    @Test
    void drawSideReadsOnlyTheFrameValues() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : List.of("core/src/main/java/io/github/bulixengine/core/l4_paint", "core-gl/src/main/java", "core-vulkan/src/main/java")) {
            for (String hit : checkTypeNames(repoRoot().resolve(root), LOGIC_SIDE_STATE_TYPES)) bad.add(root + "/" + hit);
        }
        for (Class<?> c : List.of(io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame.class, io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.SceneSource.class,
                io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees.class, io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollTree.class,
                io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.TransformTree.class, io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame.class,
                io.github.bulixengine.core.l2_document.css.animation.MotionCurve.class)) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (LOGIC_SIDE_STATE_TYPES.contains(f.getType().getSimpleName())) bad.add(c.getSimpleName() + "#" + f.getName() + ": " + f.getType().getSimpleName());
            }
        }
        assertEquals(List.of(), bad, "描画の側が論理の側の可変の状態を読んだ（フレームの値の不変の写しだけを読む。計画書 §3.6 BX-248A）");
    }

    private static final String HOST = "io/github/bulixengine/core/l5_host/view_surface/standalone_view/StandaloneHost", DRAW = "io/github/bulixengine/core/l5_host/frame_handoff/DrawSide",
            VIEW = "io/github/bulixengine/core/l5_host/live_view/EngineView";

    /**
     * 窓のホストの描画の側（{@code StandaloneHost} の {@code draw}・{@code drawFrame}・{@code stepMedia} と、描画の側の持ち物 {@code DrawSide} の口。どちらも
     * そこから届くメソッドまで）は、論理の側が確定した
     * フレーム（{@code EngineView#committedFrame}）と自分の描画の状態だけを読む。論理の側をワーカーで動かすと、描画のスレッドで論理が動くのは
     * ここからだけなので、届く命令を全て見る。ビューの口で許すのは、描いた値を知らせる {@code noteDrawn}（書くだけ。当たり判定が描いた時刻で
     * 当てる）と、ビューの計測器 {@code profiler} だけ。
     *
     * <p>以前は {@code draw} の本体の文字だけを読み、本体を {@code drawFrame} へ移した後（BX-365B）は何も見ていなかった（BX-372 で見つけた）。</p>
     */
    @Test
    void standaloneHostDrawSideReadsOnlyTheCommittedFrame() throws IOException {
        Map<String, List<Site>> host = MethodRefs.of(ClassRefs.mainClasses(), HOST);
        List<String> entries = List.of("draw", "drawFrame", "stepMedia");
        assertTrue(host.keySet().containsAll(entries), "描画の側の口が無い: " + entries);
        assertTrue(MethodRefs.reachable(host, HOST, entries).size() > entries.size(), "口から先をたどれていない");
        Set<String> allowed = Set.of("committedFrame", "noteDrawn", "profiler");
        Set<String> logic = Set.of("io/github/bulixengine/core/l5_host/user_input/InputRouter", "io/github/bulixengine/core/l5_host/user_input/UiInput",
                "io/github/bulixengine/core/l5_host/live_view/loop_and_timers/LogicLoop", "io/github/bulixengine/core/l5_host/view_surface/standalone_view/HostedDocument");
        // 描画の側の持ち物。閉じ終えると空の物に替える（volatile）
        assertEquals(List.of(), drawSideViolations(host, HOST, entries, VIEW, allowed, logic, Set.of("L" + DRAW + ";")),
                "窓のホストの描画の側が論理の側を読んだ・呼んだ（確定したフレームだけを読む）");
        Map<String, List<Site>> draw = MethodRefs.of(ClassRefs.mainClasses(), DRAW);
        List<String> uses = List.of("draw", "stepMedia", "noticeImages", "needsFrame", "targetReplaced", "targetsChanged");
        assertTrue(draw.keySet().containsAll(uses), "描画の側の持ち物の口が無い: " + uses);
        // 画像の読み方（取得元つき）。窓が付け替え、描画の側は取得の到着と動画の音のために読む（volatile）
        assertEquals(List.of(), drawSideViolations(draw, DRAW, uses, VIEW, allowed, logic, Set.of("L" + DRAW + "$Images;")),
                "描画の側の持ち物が論理の側を読んだ・呼んだ（確定したフレームだけを読む）");
    }

    /**
     * {@code entries} から届くメソッドの違反: ビュー {@code view} の {@code allowed} でない口・論理の側の部品 {@code logicTypes} の口の呼び出しと、
     * 論理の側のメソッドが書く欄（コンストラクタの外で、描画の側から届かないメソッドが書くもの）の読み。{@code shared} は両側で読み書きしてよい欄の型。
     */
    static List<String> drawSideViolations(Map<String, List<Site>> methods, String type, List<String> entries, String view, Set<String> allowed,
                                           Set<String> logicTypes, Set<String> shared) {
        Set<String> draw = MethodRefs.reachable(methods, type, entries);
        Set<String> logicWritten = new TreeSet<>();
        methods.forEach((name, sites) -> {
            if (draw.contains(name) || name.equals("<init>") || name.equals("<clinit>")) return;
            for (Site s : sites) if (s.kind() == MethodRefs.Kind.WRITE && s.owner().equals(type) && !shared.contains(s.descriptor())) logicWritten.add(s.name());
        });
        Set<String> bad = new TreeSet<>();
        for (String name : draw) {
            for (Site s : methods.get(name)) {
                boolean hit = switch (s.kind()) {
                    case CALL -> s.owner().equals(view) && !allowed.contains(s.name()) || logicTypes.contains(s.owner());
                    case READ -> s.owner().equals(type) && logicWritten.contains(s.name());
                    default -> false;
                };
                if (hit) bad.add(name + ": " + s.brief());
            }
        }
        return List.copyOf(bad);
    }

    /** 上の番人は、別のメソッドとラムダを通した読みを数え、描画の側だけが書く欄は数えない。命令の読み手は配列の大きさと揃えの要る命令も読む。 */
    @Test
    void drawSideGuardFollowsHelpersAndLambdas() throws IOException {
        Map<String, List<Site>> m;
        try (var in = DrawSideFixture.class.getResourceAsStream("DrawSideFixture.class")) {
            m = MethodRefs.read(in);
        }
        String type = "io/github/bulixengine/architecture_guards/folders_and_layers/DrawSideFixture", view = type + "$View";
        Set<String> router = Set.of(type + "$Router");
        assertEquals(List.of(), drawSideViolations(m, type, List.of("drawWell"), view, Set.of("committed"), router, Set.of()));
        assertEquals(List.of("helper: DrawSideFixture#logic", "helper: DrawSideFixture.Router#pointer", "lambda$helper$0: DrawSideFixture.View#live"),
                drawSideViolations(m, type, List.of("drawBadly"), view, Set.of("committed"), router, Set.of()));
        assertEquals(List.of(256), m.get("tick").stream().filter(s -> s.kind() == MethodRefs.Kind.NEW_ARRAY).map(Site::constant).toList());
        assertEquals(4, m.get("tick").stream().filter(s -> s.kind() == MethodRefs.Kind.WRITE).count(), "switch の後の命令も読む");
    }

    /** {@code :core} の本体の、{@code path}（パッケージかファイルの頭。{@code core/l4_paint/X} の形）で始まるソースのうち {@code member} に当たる参照を持つもの（{@code except} を除く）。 */
    private static List<String> usersOf(String path, Predicate<ClassRefs.Member> member, Set<String> except) throws IOException {
        List<String> out = new ArrayList<>();
        int files = 0;
        for (var e : ClassRefs.scan(ClassRefs.mainClasses(), "io/github/bulixengine/" + path.substring(0, Math.max(0, path.lastIndexOf('/')))).entrySet()) {
            if (!e.getKey().startsWith(path)) continue;
            files++;
            if (except.contains(e.getKey())) continue;
            for (ClassRefs.Member m : e.getValue().members()) if (member.test(m)) out.add(e.getKey() + ": " + m.brief());
        }
        assertTrue(files > 0, "番人の見る場所が無い: " + path);
        return out;
    }

    /** {@code core} の下の型 {@code type} の {@code names}（空なら全てのメンバー）への参照。型か名前が無ければ落とす（空振りする番人にしない）。 */
    private static Predicate<ClassRefs.Member> member(String type, String... names) {
        Class<?> c = type("io.github.bulixengine.core." + type.replace('/', '.'));
        Set<String> declared = new TreeSet<>(Set.of("<init>"));
        for (var m : c.getDeclaredMethods()) declared.add(m.getName());
        assertTrue(declared.containsAll(List.of(names)), "番人の見る口が無い（移したなら番人も移す）: " + type + " " + List.of(names));
        return m -> m.owner().equals("io/github/bulixengine/core/" + type) && (names.length == 0 || List.of(names).contains(m.name()));
    }

    /**
     * BX-282・BX-329 ⑦: 補間（不透明度・変形・文字色・背景色の遷移とキーフレーム）の表はビューの {@code MotionTable} の 1 つだけで、書き手は
     * {@code StyleAnimator} の 1 つ。始まりはスタイルの解決の段が解き直した節の新旧の {@code Style}（群の {@code ==}）から決まり、曲線を作る
     * （{@code MotionCurve.next}・{@code MotionCurve.of}）のは書き手の部品 {@code ChannelCurves} だけ。描画の側（走査器とその部品）・当たり判定・
     * CSSOM は property tree の動いている値（{@code MotionFrame} の不変の曲線）を自分の時刻で引くだけ。
     *
     * <p>以前は、描くときに項目ごとの 10 欄を前の目標と比べて補間を始めた（{@code CssAnimator.AnimState#hasTargetChanged}・描画の側の表
     * {@code AnimationStates}・{@code SceneSource#animations}）。論理の側は前後のシーンの層を位置で対にしてたどり（{@code AnchorMotion}・
     * {@code WalkMotion#pair}）、走査器は見えない節の始まりのために描く範囲の外を組んだ（{@code SceneWalker#walkMotionOnly}）。それらの型と口が
     * 戻ったら落ちる。走査器とその部品が補間の書き手・表を呼ぶ形、ビューの側（{@code core/l5_host}・MOD）が補間の値を読む形、本体の
     * {@code ChannelCurves} の外で曲線を作る形（2 本目の持ち手。BX-329 ⑦ で {@code StyleMotion} を消した）も落とす。</p>
     */
    @Test
    void motionStartsAtStyleResolutionAndThePaintSideHoldsNoTable() throws IOException {
        List<String> bad = new ArrayList<>();
        Pattern gone = Pattern.compile("\\b(CssAnimator|AnimationStates|AnchorMotion|AnimState|hasTargetChanged|walkMotionOnly|retainNodes|mayStart"
                + "|sceneMayStartMotion|cssAnimations)\\b");
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), gone)) bad.add(root + "/" + hit);
        }
        Pattern logic = Pattern.compile("\\b(StyleAnimator|MotionTable|ChannelCurves|observeChannels)\\b");
        for (String f : List.of("SceneWalker", "WalkPoses", "WalkAnchor", "WalkMotion", "WalkBox", "MotionDamage", "OutsideSceneRecord", "BackdropRecord",
                "SceneTraversal", "ItemComposer", "SceneSource", "RenderFrame")) {
            bad.addAll(checkCodeLines(RatchetSupport.source(f), logic));
        }
        for (var e : ClassRefs.scan(ClassRefs.mainClasses(), "io/github/bulixengine/core/l5_host").entrySet()) {
            if (e.getValue().classes().contains("io/github/bulixengine/core/l4_paint/box_painting/animated_values/AnimatedValues")) bad.add(e.getKey() + ": AnimatedValues");
        }
        bad.addAll(usersOf("", member("l2_document/css/animation/MotionCurve", "next", "of"), Set.of("core/l2_document/css/animation/ChannelCurves.java", "core/l2_document/css/animation/MotionCurve.java")));
        assertEquals(List.of(), bad, "補間の始まりを描画の出力から推した・描画の側が補間の表を持った（計画書 §3.5a BX-282）");
    }

    /**
     * BX-283: カリングから外す層の列（曲線を持つ節から根まで。{@code MovingLayers}）は、変形の木（{@code TransformTree}）をシーンと曲線から作るときに
     * 1 度だけ作る不変の値で、走査器・当たり判定・描き直す範囲は {@code TransformTree#unculled} を読むだけ。以前は走査器が毎フレーム
     * {@code MovingLayers#of} を求め、当たり判定はシーンの実体を鍵にした表の外の記憶（{@code SceneHitTest.MovingMemo}・{@code Context#moving}）と、
     * それを引き継ぐ前の動いている値の覚え（{@code UiHitSupport#lastMotion}）を持った。列を作る口を呼ぶのが変形の木の外に戻る・記憶が戻ると落ちる。
     */
    @Test
    void unculledLayersAreAValueOfTheTransformTree() throws IOException {
        List<String> bad = new ArrayList<>();
        Pattern gone = Pattern.compile("\\b(MovingMemo|lastMotion|movingNodes|movingMemo)\\b");
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), gone)) bad.add(root + "/" + hit);
        }
        bad.addAll(usersOf("", member("l4_paint/scene_building/scroll_and_motion/MovingLayers", "of"), Set.of("core/l4_paint/scene_building/scroll_and_motion/TransformTree.java")));
        assertEquals(List.of(), bad, "カリングから外す層の列を変形の木の外で求めた・表の外の記憶に持った（計画書 §3.5a BX-283）");
    }

    /**
     * BX-229・BX-206B: 走査器は項目の親・保持層の範囲を、シーンのたどり（{@code SceneTraversal}）が渡す錨と入れ子から読む（以前は列の階層
     * {@code FrameStructure}）。列から鍵・ID で引き直す索引（{@code ScrollContentRanges}・走査器の鍵の表・文字列の鍵 {@code PaintKeys.keyOf}）を戻さない。
     */
    @Test
    void walkerReadsTheTraversalNotKeyIndexes() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = allSourceRoots();
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), List.of("ScrollContentRanges")));
        Path walker = RatchetSupport.source("SceneWalker");
        Path poses = RatchetSupport.source("WalkPoses");
        for (Path p : List.of(walker, poses)) {
            bad.addAll(checkCodeLines(p, Pattern.compile("\\bkeyOf\\(|Long2IntOpenHashMap|\\.parentKey\\(\\)|\\.parentId\\(\\)")));
        }
        // BX-230: グループ・マスクの層も列の範囲（錨から何個）でなく階層から引く
        Path spec = RatchetSupport.source("LayerSpec");
        bad.addAll(checkCodeLines(walker, Pattern.compile("\\.span\\(\\)|maskFrom|fxAnchors")));
        bad.addAll(checkCodeLines(spec, Pattern.compile("\\bint span\\b|\\bmaskFrom\\b|withSpan\\(")));
        assertEquals(List.of(), bad, "走査器が列から鍵・ID・範囲で親・グループ・保持層を引き直している（シーンのたどりが渡す錨を読む。計画書 §3.4 BX-206B）");
    }

    /**
     * BX-237B: シーンは節から層を引く索引を持たない（節 → 層の表・道の表 {@code ScenePaths}。シーンの実体ごとに文書全体をなめて作り、シーンを
     * 組み直すフレームの費用が文書の大きさに比例していた）。問いは根から番号の範囲で下りる（{@code SceneNodeSearch}）。補間を描き続ける時刻は
     * 層の値から読み（{@code SceneAnimations} はシーンをたどらない）、生成器は前回の子を位置から引いて、外れたときだけ表を作る（{@code PrevLayers}）。
     */
    @Test
    void sceneHoldsNoPerSceneNodeIndexes() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = allSourceRoots();
        for (String root : roots) bad.addAll(checkTypeNames(repoRoot().resolve(root), List.of("ScenePaths")));
        bad.addAll(checkCodeLines(RatchetSupport.source("DisplayScene"), Pattern.compile("HashMap|\\bMap<|private\\s+(volatile\\s+)?(List|ScenePaths)")));
        bad.addAll(checkCodeLines(RatchetSupport.source("SceneAnimations"), Pattern.compile("children\\.chunks|\\bfor\\s*\\(")));
        bad.addAll(checkCodeLines(RatchetSupport.source("SceneEmitter"), Pattern.compile("\\bchildIndex\\(")));
        assertEquals(List.of(), bad, "シーンの実体ごとに文書全体をなめる索引が戻った（計画書 §3.4 BX-237B）");
    }

    /**
     * BX-208: 描画側は描く項目を層の命令の語から読む（{@code PaintItem}。シーンの項目は使い回す読み口 {@code OpItem}）。走査・組み立て・描画器・
     * 補間の状態・描き直す範囲は、項目のメタ・付帯情報のオブジェクト（{@code meta()}・{@code hints()}）を読まず、組み立ては値の項目・メタ・付帯情報を
     * 作らない。命令のカーソルはメタを値に戻さない（BX-209D で調べ・テスト用の {@code metaValue} も消した）。項目の実体で覚える表（描画器の項目ごとの
     * クリップ・文字の下ごしらえ）を戻さない（使い回す読み口は実体で引けない）。
     */
    @Test
    void paintersReadItemsFromWordsNotMetaObjects() throws IOException {
        String paint = "core/src/main/java/io/github/bulixengine/core/l4_paint/";
        List<String> bad = new ArrayList<>();
        Pattern metaObjects = Pattern.compile("\\.(meta|hints)\\(\\)");
        for (String f : List.of("SceneWalker", "WalkPoses", "ItemComposer", "SceneTraversal",
                "OutsideSceneRecord", "SceneDamage", "SceneRasterizer", "ItemRaster",
                "TextRaster", "ItemClips", "ShapeGeometry", "GpuAttempt", "GpuCanvas")) {
            bad.addAll(checkCodeLines(RatchetSupport.source(f), metaObjects));
        }
        bad.addAll(checkCodeLines(RatchetSupport.source("ItemComposer"),
                Pattern.compile("\\bnew (DisplayItem|RenderMeta|RenderHints)\\(|\\b(DisplayItem|RenderMeta|RenderHints)\\b")));
        bad.addAll(checkCodeLines(repoRoot().resolve(paint + "software"), Pattern.compile("IdentityHashMap<(DisplayItem|PaintItem)")));
        bad.addAll(checkCodeLines(RatchetSupport.source("DrawOps"), Pattern.compile("MetaWords\\.read\\(|\\bmetaValue\\(")));
        assertEquals(List.of(), bad, "描画側が項目のメタ・付帯情報のオブジェクトを読む・作る（計画書 §3.4 BX-208。語から読む PaintItem で読む）");
    }

    /**
     * BX-209A: 節の錨は描く項目ではない。錨は層の命令の列の錨の記録から、組み立て（{@code ItemComposer}）が使い回す錨へ直接写し、描くフレームで
     * 錨ごとに錨・読み口のオブジェクトを作らない（錨を作るのは組み立ての使い回しの表だけ。読み口を作るのは
     * 組み立ての 1 つと錨の中の 1 つだけ）。描く命令を読む側（描き直す範囲・メディア）は錨の種類で飛ばさない（カーソルが飛ばす）。
     */
    @Test
    void anchorsAreReusedRecordsNotPerFrameItems() throws IOException {
        List<String> bad = new ArrayList<>(usersOf("core/l4_paint", member("l4_paint/scene_traversal/WalkAnchor", "<init>"), Set.of("core/l4_paint/scene_traversal/ItemComposer.java")));
        bad.addAll(usersOf("core/l4_paint", member("l4_paint/scene_building/draw_ops/OpItem", "<init>"), Set.of("core/l4_paint/scene_traversal/ItemComposer.java", "core/l4_paint/scene_traversal/WalkAnchor.java")));
        for (String f : List.of("ItemComposer", "WalkAnchor")) { // 読み口を作るのは、持ち主を作るときの 1 つだけ
            MethodRefs.of(ClassRefs.mainClasses(), RatchetSupport.internalName(f)).forEach((name, sites) -> {
                for (Site s : sites) {
                    if (s.kind() == MethodRefs.Kind.NEW && s.owner().endsWith("/OpItem") && !name.equals("<init>")) bad.add(f + "#" + name + ": new OpItem");
                }
            });
        }
        for (String f : List.of("SceneDamage", "SceneMedia")) {
            bad.addAll(checkCodeLines(RatchetSupport.source(f), Pattern.compile("ElementType\\.NODE")));
        }
        assertEquals(List.of(), bad, "節の錨を描くフレームごとに作るか、描く命令の読み手が錨を見ている（計画書 §3.4 BX-209A）");
    }

    /**
     * BX-209F: 描くフレームは項目ごとの写し・積み直したクリップ・ずらした影の形とグラデーション・字の色の表を作らない。待たせる項目は走査器の
     * 置き場へ写し（{@code OpItem#copyFrom}。写しのオブジェクトを作る口 {@code stable()} は無い）、命令が自分で狭めたクリップは祖先のクリップと別に
     * 渡して描画側のクリップの組み立て（{@code ItemClips}）が積み、影の形とグラデーションの基準のずれは描画側が足す（読み口は形を作らない）。
     * 字の色の表は文字の描画器の置き場から引く。
     */
    @Test
    void walkMakesNoPerItemCopiesOrShiftedValues() throws IOException {
        List<String> bad = new ArrayList<>(usersOf("", m -> m.name().equals("stable") && m.owner().startsWith("io/github/bulixengine/core/l4_paint/"), Set.of()));
        for (String t : List.of("PaintItem", "OpItem")) {
            for (var m : type(RatchetSupport.internalName(t).replace('/', '.')).getDeclaredMethods()) if (m.getName().equals("stable")) bad.add(t + "#stable");
        }
        Predicate<ClassRefs.Member> shift = m -> m.name().equals("offset") && m.owner().startsWith("io/github/bulixengine/core/l4_paint/paint_item/");
        bad.addAll(usersOf("core/l4_paint/scene_building/draw_ops/OpItem", shift.or(member("l4_paint/scene_building/draw_ops/OpItem", "<init>")), Set.of()));
        bad.addAll(usersOf(RatchetSupport.rel(RatchetSupport.mainRoot(), RatchetSupport.source("ItemRaster")), shift, Set.of()));
        bad.addAll(usersOf("core/l4_paint/scene_traversal/ItemComposer", m -> m.owner().endsWith("/ClipRect") && m.name().equals("<init>")
                || Set.of("intersectClipRect", "appendChain", "rebase", "rebased").contains(m.name()), Set.of()));
        // 字の色の表（256 段）を作るのは、置き場の空きを埋めるときと、置き場が足りないときの 2 か所だけ
        long tables = MethodRefs.of(ClassRefs.mainClasses(), RatchetSupport.internalName("TextRaster")).values().stream().flatMap(List::stream)
                .filter(s -> s.kind() == MethodRefs.Kind.NEW_ARRAY && s.constant() == 256).count();
        if (tables != 2) bad.add("TextRaster: 字の色の表を作る所が " + tables + "（置き場の 2 か所）");
        assertEquals(List.of(), bad, "描くフレームが項目ごとの写し・積み直したクリップ・ずらした形・字の色の表を作っている（計画書 §3.4 BX-209F）");
    }

    private static Class<?> type(String name) {
        try {
            return Class.forName(name, false, PaintPipelineGuardTest.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new AssertionError("番人の見る型が無い（移したなら番人も移す）: " + name, e);
        }
    }

    /**
     * BX-206A・BX-206B: 走査器は描く順に 1 回だけたどる（BX-206B からシーンを直接たどる）。描く前に先にたどる処理（グループの部品の数え・
     * 位置ごとに保持層の範囲を全部なめる照合）を戻さない。補間・外の事情の範囲と描く前の判定は前の走査の記録（{@code OutsideSceneRecord}）から求め、
     * 列だけのフレームは BX-209B で消した（走査器は列を読まない）。
     */
    @Test
    void walkerReadsTheListOnceForward() throws IOException {
        Path walker = RatchetSupport.source("SceneWalker");
        List<String> bad = new ArrayList<>(checkCodeLines(walker, Pattern.compile("\\bmembers\\[|extraMembers|\\bretainAt\\(|\\.drawList\\(\\)")));
        assertEquals(List.of(), bad, "走査器が描く前に先にたどっている（描く順に 1 回。計画書 §3.4 BX-206A・BX-206B）");
    }

    /**
     * BX-234: 描画側（{@code Painter} の実装）は項目・保持層の中身を層の文脈（{@code LayerContext}）で受け取り、項目の列の位置で
     * 走査器に姿勢・祖先・範囲を問わない（走査器が列でなくシーンをたどるようになっても描画側が変わらないため）。
     */
    @Test
    void paintersReadTheLayerContextNotListPositions() throws IOException {
        List<String> bad = new ArrayList<>();
        Pattern byPosition = Pattern.compile("\\.(resolveAt|animAt|ancestorById|parentIndex)\\(|\\bwalker\\.items\\(\\)");
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            Path r = repoRoot().resolve(root);
            if (!Files.isDirectory(r)) continue;
            for (String hit : checkCodeLines(r, byPosition)) if (!hit.contains("SceneWalker.java")) bad.add(hit);
        }
        Path painter = RatchetSupport.source("Painter");
        bad.addAll(checkCodeLines(painter, Pattern.compile("\\bint\\s+(index|nodeIndex|from|to)\\b")));
        assertEquals(List.of(), bad, "描画側が列の位置で走査器に問うている（層の文脈 LayerContext を読む。計画書 §3.4 BX-234）");
    }

    /**
     * BX-209B: 描くフレームはシーンと重ね描き（詰めた命令の列 {@code OverlayOps}）だけで、列だけのフレーム（{@code RenderFrame#items}・
     * {@code RenderFrame.of(列)}・{@code drawList}・{@code ListFrames}・走査器の {@code run(列)}・列を渡す {@code hasActiveAnimation}）を戻さない。
     * 値の項目は BX-209C で消した（{@code RemovedTypesGuardTest#valueItemsStayGone}）。
     */
    @Test
    void framesHoldOnlySceneAndPackedOverlays() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> roots = allSourceRoots();
        Pattern listFrames = Pattern.compile("\\bRenderFrame\\.of\\(|\\.drawList\\(\\)|\\bListFrames\\b|hasActiveAnimation\\([^)\"]*,");
        for (String root : roots) {
            Path r = repoRoot().resolve(root);
            if (Files.isDirectory(r)) for (String hit : checkCodeLines(r, listFrames)) bad.add(root + "/" + hit);
        }
        assertEquals(List.of(), bad, "列だけのフレームが戻った（重ね描きは OverlayOps。計画書 §3.4 BX-209B）");
    }

    /**
     * BX-224: ホストは表示項目の列でなくビューのフレームの値（{@code EngineView#renderFrame}。シーン・除く節・重ね描き）を描画器へ渡し、
     * 要素の位置はシーンから引く（{@code EngineView#locate}）。BX-226 からビューは列を持たず、{@code relativeElements()} はその場で組む。
     * BX-231 から本体でそれを呼ぶのはビュー自身だけ（IME の位置は重ね描きから、MOD の面のキャレット・ツールチップはシーンから引く。
     * MOD のメディアはシーンの命令から読む {@code EngineView#videos}）。MOD は描画器の準備した列（{@code PreparedFrame#drawList}）を読まない
     * （Minecraft が描く中身は準備が集めた値 {@code PreparedFrame#hostContents}。BX-232）。BX-233 から本体は列を組む口
     * （{@code relativeElements}・{@code FrameRender.Frame#items}・{@code SoftwareRendering.displayList}・{@code renderDocument}）を持たず、
     * 列はテストの道具（{@code TestItems}）だけが組む。
     */
    static final Set<String> VIEW_LIST_READERS = Set.of();

    private static final Pattern VIEW_LIST_READ = Pattern.compile(
            "\\.(renderCache|relativeElements)\\(\\)|SoftwareRendering\\.displayList\\(|\\.renderDocument\\(|> relativeElements\\(|\\bdisplayList\\(String");

    @Test
    void hostsDrawTheViewFrameNotTheViewList() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String root : ALL_MODULE_MAIN_ROOTS) {
            for (String hit : checkCodeLines(repoRoot().resolve(root), VIEW_LIST_READ)) {
                String file = hit.substring(0, hit.indexOf(':')).replace('\\', '/');
                if (!VIEW_LIST_READERS.contains(file.substring(file.lastIndexOf('/') + 1))) bad.add(root + "/" + hit);
            }
        }
        assertEquals(List.of(), bad, "ホストがビューの表示項目の列を読んだ（描くのは EngineView#renderFrame、位置は EngineView#locate。計画書 §3.4 BX-224・BX-231）");
    }

    /**
     * CPU の描画器 {@code SceneRasterizer} から部品へ移した処理が戻らない（以前は部品ごとのテスト 17 本が同じ形で 1 ファイルを読んでいた）。
     * GpuSink は一切直接呼ばない（図形・層の GPU 試行は {@code GpuAttempt}・{@code GpuLayerAttempt}、経路は {@code GpuRoute}）。型で分かる分は呼び出し先の
     * 型で見る。この表に残すのは式・欄の形で、写して戻した式は型の参照に現れないので綴りで見る（移した先の名前なので、描画器の側の改名では落ちない）。
     */
    static final Map<String, List<String>> SCENE_RASTERIZER_MOVED_OUT = Map.of(
            "GpuAttempt", List.of("GpuClip[] gpuClips(", "boolean drawExternalTexture(", "boolean strokeOnGpu(", "boolean glyphOnGpu(",
                    "boolean glyphTransformedOnGpu("),
            "GpuRoute", List.of("private GpuSink", "rootSink", "sink = "),
            "ShapeGeometry", List.of("SHADOW_REACH * blur", "BorderPath.length(", "BorderPath.pattern(", "float[] sideH", "ObjectFit.place(",
                    "circleBorder()", "SUBPIXEL_STEPS", "Math.abs(pose.b()) < 1e-9", "g.left() / s"),
            "CpuRasterParts", List.of("record ClipPart(", "record Clip(", "class Ring ", "interface Shader ", "class Scratch ", "float maxOf("),
            "GlyphCache", List.of("GLYPH_CACHE_LIMIT", "static float strokeCoverage(", "static float sampleRaw(", "static float sampleCoverage(",
                    "static float quantize(", "static boolean isLight("),
            "PixelOps", List.of("class PaintOp", "class GlyphOp", "static void paintPixels(", "int ringRow(", "static int spanColor(", "ArrayDeque<"),
            "CpuRaster", List.of("new Pixmap(", "new PixmapPool(", "new DirtyRect(", "class Layer", "LayerFx.", "blendPixel(", "ArrayList<Layer>",
                    "private Pixmap target", "private Pixmap rootPixmap", "dirtyX0", "dirtyY1", "layerPool.pollFirst", "layerPool.addFirst"),
            "GradientOp", List.of("class GradientOp", "void axisRow(", "void columns("),
            "StripQueue", List.of("flushPending", "parallel()", "abstract static class Op"));

    @Test
    void sceneRasterizerKeepsItsExtractedPartsOut() throws IOException {
        Path src = RatchetSupport.source("SceneRasterizer");
        String code = RatchetSupport.stripCommentsAndStrings(Files.readString(src, StandardCharsets.UTF_8), false);
        List<String> bad = new ArrayList<>();
        for (String owner : List.of("l4_paint/renderer_ports/GpuSink", "l4_paint/box_painting/border_and_background/BorderPath", "l4_paint/software_renderer/pixel_effects/PixmapPool", "l4_paint/box_painting/image_placement/ObjectFit")) {
            bad.addAll(usersOf("core/l4_paint/software_renderer/layer_raster/SceneRasterizer", member(owner), Set.of()));
        }
        SCENE_RASTERIZER_MOVED_OUT.forEach((part, needles) -> {
            for (String n : needles) if (code.contains(n)) bad.add(n + "（" + part + " へ移した）");
        });
        assertEquals(List.of(), bad, "SceneRasterizer に部品へ移した処理が戻った");
    }
}

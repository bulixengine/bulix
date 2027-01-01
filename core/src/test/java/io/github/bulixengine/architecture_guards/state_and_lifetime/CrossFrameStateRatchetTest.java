package io.github.bulixengine.architecture_guards.state_and_lifetime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 前のフレームから持ち越す状態の表（{@code cross-frame-state.txt}。計画書 §5・§4 の「前のフレームから持ち越す状態」）。
 *
 * <p>増分のエンジンの危うさは、コードの量ではなく「前のフレームの値を持ち越して、作業を飛ばす・描き直す範囲を決める」所の数と、その所が
 * ゼロから作った結果と比べられているかで決まる。以前の番人（増分・キャッシュ専用の型の行数の合計）は、コメント・空行・ファイルの分け方で
 * 値が変わり、一覧の外のクラスへ足した増分の処理を数えなかったので、2026-12-03 にこの表へ置き換えた。</p>
 *
 * <p>表の行（欄は {@code |} で区切る 5 つ）:</p>
 * <ul>
 *   <li>{@code 型#欄[,欄…] | CARRY | 何を持ち越すか | 何と照らして使うか・いつ捨てるか | 比べるテスト}: 前のフレームから持ち越す欄。
 *       比べるテスト（{@code クラス#メソッド} を {@code ,} で区切る）は、増分の結果をゼロから作った結果と比べるもので、1 つ以上要る。</li>
 *   <li>{@code 型#欄[,欄…] | RESOURCE | 何を | 鍵 | 確かめるテスト（無ければ -）}: 値が鍵だけで決まる資源・計算の記憶（書体の字形・
 *       画像のテクスチャ・宣言の解析など。文書の状態を持たず、どのフレームでも同じ鍵には同じ値を返す）。</li>
 *   <li>{@code 型#欄[,欄…] | UNGUARDED | 何を | 鍵 | 受け持つ段}: 持ち越して作業を飛ばすが、比べるテストがまだ無い欄。数は増やさない
 *       （{@link #MAX_UNGUARDED}）。</li>
 *   <li>{@code 型#欄[,欄…] | GENERATION | 何の外の資源の世代か | どこで読むか | -}: DOM の外で書き換わる資源（画像と canvas の画素・
 *       API が書き換える 3D の形・書体の登録）の世代の数と、3D の世界のモデルの内側の汚れの印（BX-286。計画書 §1.16 決定 CA）。読むのは
 *       資源を写す・解く所だけで、DOM・スタイル・箱・レイアウト・シーンの派生を作り直す鍵には使わない。数は {@link #MAX_GENERATION}。</li>
 *   <li>{@code 型#欄[,欄…] | NONE | 持ち越さない理由 | - | -}: 名前は持ち越しに見えるが持ち越さない欄（入力の途中経過・診断・1 フレームの作業用）。</li>
 *   <li>{@code 型 | NONE | 残りの欄を空白で区切る（無ければ -） | 持ち越さない理由 | -}: この型の欄を全部分ける（見張る型にする）。</li>
 * </ul>
 *
 * <p>節に置く状態は、部品の型が持つ {@code NodeSlot} の定数で宣言する（値は節の側にある）。どの定数にも行が要る。</p>
 *
 * <p>落ちる条件: ①型の行のある型（見張る型）の欄が、表のどの行にも無い・表にあるが型に無い ②名前が増分・キャッシュの形の型
 * （{@link #INCREMENTAL_TYPE_NAME}）に型の行が無い ③名前が持ち越しの形の欄（{@link #CARRY_FIELD_NAME}）が、どの行にも無い
 * ④CARRY の比べるテストが無い・見つからない ⑤UNGUARDED の数が {@link #MAX_UNGUARDED}、GENERATION の数が {@link #MAX_GENERATION} と
 * 違う（減ったら下げる）。
 * 欄はリフレクションで最上位の型が宣言するもの（合成の欄と、{@link #NODE_SLOT} でない static は除く）。行数の合計は見ない。</p>
 */
class CrossFrameStateRatchetTest {
    private static final String TABLE = "cross-frame-state.txt";
    private static final String PKG = "io.github.bulixengine.";
    private static final List<String> PURE_JAVA_MAIN_ROOTS = List.of(
            "core/src/main/java", "core-gl/src/main/java", "core-lwjgl/src/main/java");
    /**
     * Java 25 のモジュールの型（この試験〔Java 21〕からはリフレクションで読めない）。同じ表のその行と欄の名前は、そのモジュールの
     * 試験（{@code :core-vulkan} の {@code VkCrossFrameStateTest}）が同じ規則で見る（BX-259 ⑤）。
     */
    static final List<String> JAVA25_TYPE_PREFIXES = List.of("vulkan/");
    /** 比べるテストの置き場（GL の描画器の試験は :core-gl。BX-367D）。 */
    private static final List<String> TEST_ROOTS = List.of("core/src/test/java", "core/src/test/fixtures/java", "core-gl/src/test/java");

    /** 比べるテストの無い持ち越しの数（増やさない。減ったら下げる）。 */
    static final int MAX_UNGUARDED = 0;
    /**
     * 外の資源の世代の数（BX-286。計画書 §1.16 決定 CA。DOM の外で書き換わる資源の変化の知らせで、資源を写す・解く所だけが読む。
     * 増やさない。減ったら下げる）。
     */
    static final int MAX_GENERATION = 3;
    /** 名前が増分・キャッシュの形の型（見張る型にする）。 */
    static final Pattern INCREMENTAL_TYPE_NAME = Pattern.compile(
            "[A-Za-z]*(Cache|Memo(?!ry)|Damage|Retain|Ledger|Invalidation|Reuse|Dirty)[A-Za-z]*|Prev[A-Z][A-Za-z]*");
    /** 名前が持ち越しの形の欄（どの型でも表に載せる）。 */
    static final Pattern CARRY_FIELD_NAME = Pattern.compile(
            "(prev|last|seen|painted|walked|retained)[A-Z0-9_].*|prev|last|.*(Cache|Memo(?!ry)|Damage|Retain|Ledger).*");
    private static final Pattern TEST_REF = Pattern.compile("([A-Z]\\w*)#(\\w+)");

    record Row(String key, String type, List<String> fields, String kind, String what, String key2, String tests) {}

    private static Path root() {
        Path p = Path.of("").toAbsolutePath();
        while (p != null && !Files.exists(p.resolve("settings.gradle"))) p = p.getParent();
        assertTrue(p != null, "リポジトリルートが見つからない");
        return p;
    }

    static List<Row> rows() throws IOException {
        List<Row> out = new ArrayList<>();
        for (Map.Entry<String, String[]> e : RatchetSupport.read(RatchetSupport.table(TABLE), 5).entrySet()) {
            String key = e.getKey();
            String[] v = e.getValue();
            int hash = key.indexOf('#');
            String type = hash < 0 ? key : key.substring(0, hash);
            List<String> fields = hash < 0 ? (v[1].equals("-") ? List.of() : Arrays.asList(v[1].split("\\s+")))
                    : Arrays.asList(key.substring(hash + 1).split(","));
            out.add(new Row(key, type, fields, v[0], v[1], v[2], v[3]));
        }
        return out;
    }

    /** 節ごとの状態の置き場。定数で宣言し、値は節に付く。 */
    private static final String NODE_SLOT = PKG + "core.l2_document.dom.node_tree.NodeSlot";

    private static boolean isNodeSlotConstant(Field f) { return Modifier.isStatic(f.getModifiers()) && f.getType().getName().equals(NODE_SLOT); }

    /** 型 {@code type} が節に置く状態（{@code NodeSlot} の定数の名前）。 */
    static Set<String> nodeSlots(String type) throws ClassNotFoundException {
        Class<?> c = Class.forName(PKG + type.replace('/', '.'), false, CrossFrameStateRatchetTest.class.getClassLoader());
        Set<String> out = new TreeSet<>();
        for (Field f : c.getDeclaredFields()) if (isNodeSlotConstant(f)) out.add(f.getName());
        return out;
    }

    /** 最上位の型 {@code type}（{@code core/l4_paint/scene_traversal/SceneWalker} の形）が宣言する、インスタンスの欄と節に置く状態（ほかの static と合成を除く）。 */
    static Set<String> instanceFields(String type) throws ClassNotFoundException {
        Class<?> c = Class.forName(PKG + type.replace('/', '.'), false, CrossFrameStateRatchetTest.class.getClassLoader());
        Set<String> out = new TreeSet<>();
        for (Field f : c.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) && !isNodeSlotConstant(f) || f.isSynthetic()) continue;
            out.add(f.getName());
        }
        return out;
    }

    /** 純 Java のモジュールの本体の型（{@code core/l4_paint/scene_traversal/SceneWalker} の形。入れ子の型は除く）。 */
    static List<String> mainTypes() throws IOException {
        List<String> out = new ArrayList<>();
        for (String r : PURE_JAVA_MAIN_ROOTS) {
            Path dir = root().resolve(r).resolve("io/github/bulixengine");
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                String rel = RatchetSupport.rel(dir, f).replace(".java", "");
                if (!rel.endsWith("package-info") && !rel.endsWith("module-info")) out.add(rel);
            }
        }
        return out;
    }

    @Test
    void everyCarriedStateIsListedWithItsKeyAndAFromScratchComparison() throws Exception {
        List<Row> rows = rows();
        List<String> bad = new ArrayList<>();
        Map<String, Set<String>> covered = new TreeMap<>(); // 型 → 表のどれかの行が持つ欄
        Set<String> watched = new TreeSet<>();               // 型の行のある型
        for (Row r : rows) {
            covered.computeIfAbsent(r.type(), k -> new TreeSet<>()).addAll(r.fields());
            boolean typeRow = !r.key().contains("#");
            if (typeRow) {
                watched.add(r.type());
                if (!r.kind().equals("NONE")) bad.add(r.key() + ": 型の行は NONE（持ち越さない欄の一覧）。持ち越す欄は 型#欄 の行にする");
                if (r.key2().isBlank() || r.key2().equals("-")) bad.add(r.key() + ": 型の行に持ち越さない理由が無い");
                continue;
            }
            switch (r.kind()) {
                case "CARRY" -> {
                    if (r.what().isBlank() || r.key2().isBlank() || r.key2().equals("-")) bad.add(r.key() + ": 何を持ち越すか・何と照らすかが無い");
                    Matcher m = TEST_REF.matcher(r.tests());
                    int n = 0;
                    while (m.find()) {
                        n++;
                        if (!testExists(m.group(1), m.group(2))) bad.add(r.key() + ": 比べるテストが見つからない: " + m.group());
                    }
                    if (n == 0) bad.add(r.key() + ": 比べるテスト（クラス#メソッド）が無い。無ければ UNGUARDED にして受け持つ段を書く");
                }
                case "RESOURCE" -> {
                    if (r.what().isBlank() || r.key2().isBlank() || r.key2().equals("-")) bad.add(r.key() + ": 何を記憶するか・鍵が無い");
                    Matcher m = TEST_REF.matcher(r.tests());
                    while (m.find()) if (!testExists(m.group(1), m.group(2))) bad.add(r.key() + ": 確かめるテストが見つからない: " + m.group());
                }
                case "GENERATION" -> {
                    if (r.what().isBlank() || r.key2().isBlank() || r.key2().equals("-")) bad.add(r.key() + ": 何の資源の世代か・どこで読むかが無い");
                }
                case "UNGUARDED" -> { if (r.tests().isBlank() || r.tests().equals("-")) bad.add(r.key() + ": 比べるテストを足す段が無い"); }
                case "NONE" -> { if (r.what().isBlank()) bad.add(r.key() + ": 持ち越さない理由が無い"); }
                default -> bad.add(r.key() + ": 種類は CARRY・RESOURCE・GENERATION・UNGUARDED・NONE: " + r.kind());
            }
        }
        // ① 見張る型の欄は全部どれかの行に載る・表の欄は型にある
        for (Map.Entry<String, Set<String>> e : covered.entrySet()) {
            if (JAVA25_TYPE_PREFIXES.stream().anyMatch(e.getKey()::startsWith)) continue; // そのモジュールの試験が見る
            Set<String> actual;
            try {
                actual = instanceFields(e.getKey());
            } catch (ClassNotFoundException ex) {
                bad.add(e.getKey() + ": 表にあるが型が無い（消したら表からも外す）");
                continue;
            }
            for (String f : e.getValue()) if (!actual.contains(f)) bad.add(e.getKey() + "#" + f + ": 表にあるが型に無い欄");
            if (watched.contains(e.getKey())) {
                for (String f : actual) if (!e.getValue().contains(f)) bad.add(e.getKey() + "#" + f + ": 見張る型の欄が表に無い（持ち越すなら CARRY、持ち越さないなら型の行へ）");
            }
        }
        // ②③ 名前が増分の形の型と、持ち越しの形の欄と、節に置く状態
        int slots = 0;
        for (String type : mainTypes()) {
            String simple = type.substring(type.lastIndexOf('/') + 1);
            if (INCREMENTAL_TYPE_NAME.matcher(simple).matches() && !watched.contains(type)) {
                bad.add(type + ": 名前が増分・キャッシュの形の型に型の行が無い");
            }
            Set<String> fields;
            try {
                fields = instanceFields(type);
            } catch (ClassNotFoundException | LinkageError ex) {
                continue; // 読めない型（モジュールの外の依存）は名前の見張りから外す
            }
            Set<String> have = covered.getOrDefault(type, Set.of());
            for (String f : nodeSlots(type)) {
                slots++;
                if (!have.contains(f)) bad.add(type + "#" + f + ": 節に置く状態が表に無い（持ち越すなら CARRY、持ち越さないなら NONE）");
            }
            for (String f : fields) {
                if (CARRY_FIELD_NAME.matcher(f).matches() && !have.contains(f)) bad.add(type + "#" + f + ": 名前が持ち越しの形の欄が表に無い");
            }
        }
        assertTrue(slots > 5, "空振りの合格を防ぐ: 節に置く状態が " + slots);
        assertTrue(bad.isEmpty(), "前のフレームから持ち越す状態の表（" + TABLE + "）と合わない:\n  " + String.join("\n  ", bad));
        // ⑤ 比べるテストの無い持ち越しは増やさない（減ったら下げる）
        long unguarded = rows.stream().filter(r -> r.kind().equals("UNGUARDED")).count();
        long carried = rows.stream().filter(r -> r.kind().equals("CARRY")).count();
        long resources = rows.stream().filter(r -> r.kind().equals("RESOURCE")).count();
        System.out.println("CROSS_FRAME_STATE carry=" + carried + " resource=" + resources + " unguarded=" + unguarded + " watchedTypes=" + watched.size());
        assertEquals(MAX_UNGUARDED, unguarded, "比べるテストの無い持ち越しの数が上限と違う（増やさない。減ったら MAX_UNGUARDED を下げる）");
        long generations = rows.stream().filter(r -> r.kind().equals("GENERATION")).count();
        assertEquals(MAX_GENERATION, generations, "外の資源の世代の数が上限と違う（増やさない。減ったら MAX_GENERATION を下げる。決定 CA）");
    }

    /** テストの本体に {@code クラス.java} があり、{@code メソッド} を {@code @Test} 系の注釈つきで宣言し、{@code @Disabled} でないか。 */
    private static boolean testExists(String cls, String method) throws IOException {
        Pattern decl = Pattern.compile("@(?:Test|ParameterizedTest|RepeatedTest|TestFactory)\\b((?:\\([^)]*\\))?\\s+(?:@\\w+(?:\\([^)]*\\))?\\s+)*)"
                + "(?:(?:public|protected|private|static)\\s+)*(?:void|[\\w.]+(?:<[^()]*?>)?)\\s+" + Pattern.quote(method) + "\\s*\\(");
        for (String r : TEST_ROOTS) {
            Path dir = root().resolve(r);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                if (!f.getFileName().toString().equals(cls + ".java")) continue;
                // 注釈の値の文字列（@Disabled("…") の理由など）は空にして読む。@Disabled なら数えない
                Matcher m = decl.matcher(RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false));
                while (m.find()) if (!m.group(1).contains("@Disabled")) return true;
            }
        }
        return false;
    }

    /** 表を作る道具（{@code -Dratchet.update=true}）: 見張るべきなのに表に無い欄を、型ごとの下書きとして build へ書く（表は書き換えない）。 */
    @Test
    void draftMissingRows() throws Exception {
        if (!RatchetSupport.UPDATE) return;
        List<Row> rows = rows();
        Map<String, Set<String>> covered = new TreeMap<>();
        for (Row r : rows) covered.computeIfAbsent(r.type(), k -> new TreeSet<>()).addAll(r.fields());
        Map<String, List<String>> draft = new LinkedHashMap<>();
        for (String type : mainTypes()) {
            String simple = type.substring(type.lastIndexOf('/') + 1);
            Set<String> fields;
            try {
                fields = instanceFields(type);
            } catch (ClassNotFoundException | LinkageError ex) {
                continue;
            }
            Set<String> have = covered.getOrDefault(type, Set.of());
            boolean watch = INCREMENTAL_TYPE_NAME.matcher(simple).matches() || covered.containsKey(type);
            for (String f : fields) {
                if (have.contains(f)) continue;
                if (watch || CARRY_FIELD_NAME.matcher(f).matches()) draft.computeIfAbsent(type, k -> new ArrayList<>()).add(f);
            }
        }
        StringBuilder sb = new StringBuilder();
        draft.forEach((t, fs) -> sb.append(t).append(" | ").append(String.join(" ", fs)).append('\n'));
        Path out = root().resolve("core/build/cross-frame-state-draft.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, sb.toString(), StandardCharsets.UTF_8);
    }
}

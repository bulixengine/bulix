package io.github.bulixengine.architecture_guards.state_and_lifetime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * {@code :core} の本体（{@code core.*} と公開の面）の、可変になりうる static 欄の振り分け（計画書 §1.9 決定 AG・§3.6 BX-245B）。
 *
 * <p>不変の定数（{@code static final} の基本型・文字列・{@code List.of} など・空配列・配列リテラルの定数表）のほかは、型で安全な欄
 * （{@code volatile}・{@code ThreadLocal}・{@code Concurrent*}・{@code Atomic*}・{@code LongAdder}・{@code CopyOnWrite*}・{@code synchronized*}）も含めて
 * 全件を {@code static-state-classification.txt} に「誰のための状態か」の分類と理由つきで載せる。載っていない欄が増えたら失敗、載っているのに
 * 無くなった欄があっても失敗（表を現状に保つ）。不変の表（{@code IMMUTABLE_TABLE}）を除いた行の数は {@link #MAX_MUTABLE_CLASSIFIED} を
 * 超えない（BX-314・決定 CY: 不変の表は可変の状態でないので数えない。上限以下なら通し、減っても上限を下げることは求めない）。</p>
 *
 * <p>分類（BX-169 の「グローバルな可変の static 0」はこの表で判定する）:</p>
 * <ul>
 *   <li>{@code IMMUTABLE_TABLE}: 静的初期化（または 1 回だけの遅延初期化）で埋めた後は読むだけの表・定数</li>
 *   <li>{@code PURE_MEMO}: 鍵だけで決まる値（解析の結果など）のプロセス共有の記憶。読み手は取り出した値を変えない。上限の有無を理由に書く</li>
 *   <li>{@code PROCESS_RESOURCE}: プロセスに 1 つの資源（書体の目録・開いた書体・スレッドの池・動画の配信・外部のプログラム）とその鍵</li>
 *   <li>{@code HOST_CONFIG}: ホスト（MOD・アプリ）が起動のときに決める設定と差し込み口。エンジンの本体は読むだけ</li>
 *   <li>{@code CONTEXT_SEAM}: {@code EngineContext} が 1 回だけ結ぶ、このスレッドの文脈の値を引く口（値は文脈が持つ）</li>
 *   <li>{@code THREAD_SCOPE}: スレッドごとの作業域・文脈（{@code ThreadLocal}）</li>
 *   <li>{@code LOCKED}: ロック越しにだけ触る、上のどれにも当たらない共有の状態</li>
 *   <li>{@code DIAGNOSTIC}: 計測だけに使う数え。エンジンの判断は読まない</li>
 *   <li>{@code PENDING}: 要対処（0 でなければならない）。ビューに閉じるべき状態はここに置かず、BX-245B のうちに直す</li>
 * </ul>
 *
 * <p>1 スロットの記憶をプロセスで共有する分類 {@code RACY_CACHE} は BX-286 で 5 つとも消して分類ごと外した（ワーカーがビューごとに
 * 並ぶと取り合う。計画書 §1.16 の外れ 5・決定 BV）。戻すと分類の名前が読めずに失敗する。</p>
 */
class StaticStateRatchetTest {

    /**
     * 不変の表（{@code IMMUTABLE_TABLE}）を除いた行の数の上限（BX-314 の実測 63。以前は不変の表を含む全 105 行を厳密に一致させていた。
     * BX-330 ③ でセレクタの記憶を文書へ移した後の実測 59 に締めた。BX-340 で設定の 14 欄〔EnderConfigManager・EnderFrameBuiltInConfig〕を MOD へ移し 45 に締めた。BX-337 で @font-face の登録簿〔WebFonts の 2 欄・FontFaceRules#OUTLINE_SOURCES〕をビューへ、受け手〔CssParser#fontFaceCallback〕を文脈へ移し 41 に締めた）。
     * 増やすなら、本当にプロセス共有の状態が要るか（ビュー〔EngineView〕・描画器・文脈〔EngineContext〕の欄にできないか）を先に考える。
     */
    static final int MAX_MUTABLE_CLASSIFIED = 41;

    static final List<String> CATEGORIES = List.of("IMMUTABLE_TABLE", "PURE_MEMO", "PROCESS_RESOURCE", "HOST_CONFIG",
            "CONTEXT_SEAM", "THREAD_SCOPE", "LOCKED", "DIAGNOSTIC", "PENDING");

    private static Path mainRoot() {
        Path root = Path.of("core/src/main/java/io/github/bulixengine");
        if (!Files.isDirectory(root)) root = Path.of("src/main/java/io/github/bulixengine");
        return root;
    }

    static StaticFieldScan.Scan scan(Path root) throws IOException {
        return StaticFieldScan.scan(root);
    }

    private static Map<String, String[]> readTable() throws IOException {
        try (InputStream in = StaticStateRatchetTest.class.getResourceAsStream("/architecture_guards/static-state-classification.txt")) {
            assertTrue(in != null, "static-state-classification.txt がテストのリソースに無い");
            return StaticFieldScan.readTable(in);
        }
    }

    @Test
    void everyMutableLookingStaticFieldIsClassified() throws IOException {
        StaticFieldScan.Scan scan = scan(mainRoot());
        // 宣言の表から生成した本体のソース（BX-316）も同じ鍵（パッケージからの相対パス）で数える
        Path generated = Path.of(RatchetSupport.GENERATED_CSS_ROOT, "io/github/bulixengine");
        assertTrue(Files.isDirectory(generated), "生成物が無い（:core:generateCssSources）: " + generated);
        scan.needsClass.putAll(scan(generated).needsClass);
        Map<String, String[]> table = readTable();
        List<String> unclassified = new ArrayList<>();
        for (var e : scan.needsClass.entrySet()) if (!table.containsKey(e.getKey())) unclassified.add(e.getKey() + "    // " + e.getValue());
        List<String> stale = new ArrayList<>();
        for (String k : table.keySet()) if (!scan.needsClass.containsKey(k)) stale.add(k);
        assertTrue(unclassified.isEmpty(), "分類の無い static 欄（static-state-classification.txt に「鍵 | 分類 | 理由」を足す。"
                + "ビューの状態ならビューの欄にする）:\n  " + String.join("\n  ", unclassified));
        assertTrue(stale.isEmpty(), "表にあるが無くなった static 欄（表から消す）:\n  " + String.join("\n  ", stale));
    }

    @Test
    void classificationsAreValidAndNothingIsPending() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> pending = new ArrayList<>();
        for (var e : readTable().entrySet()) {
            String cat = e.getValue()[0];
            if (!CATEGORIES.contains(cat)) bad.add(e.getKey() + " → " + cat);
            if (cat.equals("PENDING")) pending.add(e.getKey());
            if (e.getValue()[1].isEmpty()) bad.add(e.getKey() + " → 理由が空");
        }
        assertTrue(bad.isEmpty(), "分類が不正: " + bad);
        assertTrue(pending.isEmpty(), "要対処（PENDING）が残っている: " + pending);
    }

    @Test
    void mutableClassifiedStaticFieldsStayBounded() throws IOException {
        long n = readTable().values().stream().filter(v -> !v[0].equals("IMMUTABLE_TABLE")).count();
        assertTrue(n <= MAX_MUTABLE_CLASSIFIED, "可変になりうる static 欄（不変の表を除く）が増えた: " + n + " > " + MAX_MUTABLE_CLASSIFIED
                + "（プロセス共有の状態を足す前に、ビュー〔EngineView〕や描画器・文脈〔EngineContext〕の欄にできないかを考える）");
    }

    /** 検査器自身の検証: 取りこぼしと取りすぎを防ぐ。 */
    @Test
    void scannerClassifiesSyntheticSources() throws IOException {
        Path dir = Files.createTempDirectory("static-state");
        try {
            Files.writeString(dir.resolve("T.java"), String.join("\n",
                    "class T {",
                    "  static int counter;",                                              // 要分類
                    "  private static final java.util.Map<String,String> M = new java.util.HashMap<>();", // 要分類
                    "  static final int[] TABLE = new int[8];",                           // 要分類
                    "  static final int[] EMPTY = new int[0];",                           // 対象外
                    "  static final int K = 3;",                                          // 対象外
                    "  static final java.util.List<String> L = java.util.List.of(\"a\");", // 対象外
                    "  static volatile boolean flag;",                                    // 型で安全（要分類）
                    "  static final ThreadLocal<int[]> TL = ThreadLocal.withInitial(() -> new int[1]);", // 型で安全（要分類）
                    "  static final java.util.Map<String,String> C = java.util.Collections.synchronizedMap(new java.util.HashMap<>());", // 型で安全（要分類）
                    "  // static int commented;",
                    "  static void m() {}",
                    "  static class Inner {}",
                    "}"), StandardCharsets.UTF_8);
            StaticFieldScan.Scan s = scan(dir);
            assertEquals(List.of("T.java#C", "T.java#M", "T.java#TABLE", "T.java#TL", "T.java#counter", "T.java#flag"), new ArrayList<>(s.needsClass.keySet()));
            assertEquals(3, s.safeByType);
        } finally {
            try (Stream<Path> w = Files.walk(dir)) {
                w.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }
}

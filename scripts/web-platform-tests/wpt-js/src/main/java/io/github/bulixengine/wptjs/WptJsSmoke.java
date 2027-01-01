package io.github.bulixengine.wptjs;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.CSSStyleDeclaration;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.graalvm.polyglot.proxy.ProxyExecutable;

/**
 * BX-361C: 固定した WPT の原文を、利用者と同じ公開 Java API（{@code host}・{@code web}）の上で GraalJS から動かす（計画書 §2.5 の
 * BX-361C。開発用の試験）。一覧は {@code wpt-js/selection.tsv}、WPT の版は夜間の検査と同じ {@code denominator.tsv} の先頭の SHA。
 *
 * <ul>
 *   <li>testharness: 文書を読み込む（{@code <script>} は解析の途中で動く）。{@code testharnessreport.js} は wptrunner と同じく実行環境の
 *       ものに差し替え、完了のコールバックから全サブテストを回収する。期待するサブテストが全て PASS、欠落・余り・タイムアウトが 0 で合格。</li>
 *   <li>reftest: {@code load} の後にルートへ {@code TestRendered} を送り、{@code reftest-wait} が外れてから描いた画素を参照と比べる。</li>
 *   <li>対照: JS を止めた同じ実行（スクリプトのホストを登録しない）が同じ合格にならないこと（testharness は結果が来ない、reftest は不一致）。</li>
 * </ul>
 *
 * <p>失敗は「実行環境・接続層・公開 API 不足・動作差」に分ける。対象を外して合格扱いにしない。</p>
 *
 * <p>エンジンは公開物（Maven の置き場所の JAR。BX-367F）から読み、エンジンのソース・試験の補助を見ない。作業ディレクトリは
 * {@code scripts/web-platform-tests/wpt-js}。分母の版と IDL の対応表はビルドが資源（{@code /wpt-js/denominator.tsv}・{@code /wpt-js/web-idl-mapping.txt}）に写す。</p>
 *
 * <pre>./gradlew :core:wptJsSmoke [-Pwpt.root=&lt;WPT の木&gt;] [-Pwpt.update]   （開発版。既定の木は scripts/web-platform-tests/wpt-js/tree）
 * ./gradlew -p scripts/web-platform-tests/wpt-js wptJsSmoke -Pbulix.version=&lt;版&gt; -Pbulix.repo=&lt;置き場所&gt;   （配布候補）</pre>
 */
public final class WptJsSmoke {

    static final Path DEFAULT_TREE = Path.of("tree");
    static final Path OUT = Path.of("build/wpt-js");
    static final int WIDTH = 800;
    static final int HEIGHT = 600;
    /** 1 文書で進める時計の上限（ms。testharness の既定のタイムアウト 10 秒を越える）。 */
    static final long LIMIT_MS = 15_000;
    static final long STEP_MS = 16;

    /** 一覧の 1 行。 */
    record Entry(String category, String path, String kind, String reference, List<String> resources, List<String> expected,
                 String reason, String api) {}

    /** 1 回の実行の結果。 */
    record Outcome(boolean pass, String detail, String failureClass) {}

    public static void main(String[] args) throws Exception {
        Path root = Path.of(System.getProperty("wpt.root", DEFAULT_TREE.toString()));
        List<String> selectionLines = lines(resource("selection.tsv"));
        String sha = selectionLines.stream().filter(l -> l.startsWith("# SHA ")).findFirst().orElseThrow().substring(6).strip();
        String pinned = lines(resource("denominator.tsv")).getFirst().replaceAll(".*WPT ([0-9a-f]{40}).*", "$1");
        if (!sha.equals(pinned)) throw new IllegalStateException("一覧の WPT の版 " + sha + " が夜間の検査の版 " + pinned + " と違う");
        List<Entry> entries = parse(selectionLines);
        if (Boolean.getBoolean("wpt.update")) {
            copyTree(root, entries);
            root = DEFAULT_TREE;
        }
        String only = System.getProperty("wpt.only", "");
        IdlTable idl = IdlTable.read(lines(resource("web-idl-mapping.txt")));
        String bindings = resource("bindings.js");
        String report = resource("testharnessreport.js");
        List<String> out = new ArrayList<>();
        int failures = 0;
        for (Entry e : entries) {
            if (!only.isEmpty() && !e.path().contains(only)) continue;
            Outcome withJs = run(root, e, idl, bindings, report, true);
            Outcome control = run(root, e, idl, bindings, report, false);
            boolean controlOk = !control.pass();
            boolean ok = withJs.pass() && controlOk;
            if (!ok) failures++;
            String cls = withJs.pass() ? (controlOk ? "-" : "対照も合格（JS を確かめていない）") : withJs.failureClass();
            String line = (ok ? "PASS" : "FAIL") + "\t" + e.category() + "\t" + e.path() + "\t" + cls + "\t" + withJs.detail() + "\t対照: " + control.detail();
            System.out.println(line);
            out.add(line);
        }
        Path results = OUT.resolve("results.tsv");
        Files.createDirectories(results.getParent());
        Files.writeString(results, "# 結果\t区分\tテスト\t失敗の分類\t詳細\t対照\n" + String.join("\n", out) + "\n", StandardCharsets.UTF_8);
        System.out.println("WPT JS: " + (out.size() - failures) + " / " + out.size() + " 合格（WPT " + sha + "、木 " + root + "、エンジン "
                + engineVersion() + "）");
        if (failures > 0 || out.isEmpty()) System.exit(1);
    }

    // ---- 1 つの実行 ----

    static Outcome run(Path root, Entry e, IdlTable idl, String bindings, String report, boolean js) throws IOException {
        if (e.kind().equals("testharness")) return runTestharness(root, e, idl, bindings, report, js);
        return runReftest(root, e, idl, bindings, report, js);
    }

    private static Outcome runTestharness(Path root, Entry e, IdlTable idl, String bindings, String report, boolean js) throws IOException {
        String[] result = new String[1];
        List<String> log = new ArrayList<>();
        JsScriptHost host = new JsScriptHost(idl, bindings, log::add,
                realm -> realm.context.getBindings("js").putMember("__wptjsReport", (ProxyExecutable) a -> {
                    result[0] = a[0].asString();
                    return null;
                }));
        try (View view = open(root, e.path(), report, js ? host : null)) {
            for (long t = 0; t <= LIMIT_MS && result[0] == null; t += STEP_MS) view.frame(t, false);
            if (result[0] == null) {
                return new Outcome(false, js ? "完了の報告が来ない（未実行かタイムアウト）" + uncaught(host, log) : "未実行", "実行環境");
            }
            Outcome o = judge(e, result[0], host, log);
            if (o.pass() && e.category().equals("CSSOM")) {
                String twin = JavaTwin.check(root, e.path());
                if (twin != null) return new Outcome(false, "Java の同じ操作と違う: " + twin, "動作差");
            }
            return o;
        } finally {
            host.close();
        }
    }

    /** harness の結果（{@code testharnessreport.js} が送る JSON）を期待のサブテストと照らす。 */
    private static Outcome judge(Entry e, String json, JsScriptHost host, List<String> log) {
        Map<String, Object> r = MiniJson.object(json);
        int harness = ((Number) r.get("status")).intValue();
        Map<String, String> subtests = new LinkedHashMap<>();
        Map<String, String> messages = new LinkedHashMap<>();
        for (Object o : (List<?>) r.get("tests")) {
            @SuppressWarnings("unchecked") Map<String, Object> t = (Map<String, Object>) o;
            String name = (String) t.get("name");
            subtests.put(name, STATUS[((Number) t.get("status")).intValue()]);
            messages.put(name, Objects.toString(t.get("message"), ""));
        }
        List<String> bad = new ArrayList<>();
        if (harness != 0) bad.add("harness " + HARNESS[harness] + " " + r.get("message"));
        for (String want : e.expected()) {
            String got = subtests.get(want);
            if (got == null) bad.add("欠落: " + want);
            else if (!got.equals("PASS")) bad.add(got + ": " + want + " — " + messages.get(want));
        }
        for (String name : subtests.keySet()) if (!e.expected().contains(name)) bad.add("一覧に無いサブテスト: " + name + " " + subtests.get(name));
        for (JsRealm realm : host.realms()) for (String u : realm.uncaught) bad.add("捕まらない例外: " + u);
        if (bad.isEmpty()) return new Outcome(true, subtests.size() + " サブテスト PASS", "-");
        return new Outcome(false, String.join(" / ", bad), classify(String.join(" ", bad)));
    }

    private static final String[] STATUS = {"PASS", "FAIL", "TIMEOUT", "NOTRUN", "PRECONDITION_FAILED"};
    private static final String[] HARNESS = {"OK", "ERROR", "TIMEOUT", "PRECONDITION_FAILED"};

    /** 失敗の分類（計画書 §2.5 の BX-361C の完了条件の 4 つ）。 */
    static String classify(String text) {
        if (text.contains("Illegal invocation") || text.contains("is not of type") || text.contains("dictionary") || text.contains("公開 API の型でない")) return "接続層";
        if (text.contains("is not a function") || text.contains("undefined") && text.contains("TypeError") || text.contains("is not defined")) return "公開 API 不足";
        if (text.contains("harness") || text.contains("タイムアウト") || text.contains("未実行") || text.contains("捕まらない")) return "実行環境";
        return "動作差";
    }

    private static Outcome runReftest(Path root, Entry e, IdlTable idl, String bindings, String report, boolean js) throws IOException {
        List<String> log = new ArrayList<>();
        JsScriptHost host = new JsScriptHost(idl, bindings, log::add, realm -> { });
        int[] test;
        String waited;
        try (View view = open(root, e.path(), report, js ? host : null)) {
            Capture c = capture(view, js);
            test = c.pixels();
            waited = c.note();
            diag(view, e, js ? "test" : "control");
        } finally {
            host.close();
        }
        if (test == null) return new Outcome(false, "reftest-wait が外れない（" + waited + "）" + uncaught(host, log), "実行環境");
        JsScriptHost refHost = new JsScriptHost(idl, bindings, log::add, realm -> { });
        int[] ref;
        try (View view = open(root, e.reference(), report, js ? refHost : null)) {
            ref = capture(view, true).pixels();
            diag(view, e, "ref");
        } finally {
            refHost.close();
        }
        if (ref == null) return new Outcome(false, "参照の reftest-wait が外れない", "実行環境");
        if (!js) { // 対照: JS を止めると待ちは外れない。待ちを無視して撮っても参照と合わないこと（変更が要る例であること）
            boolean same = Arrays.equals(test, ref);
            return new Outcome(same, same ? "JS なしで参照と一致（変更の要らない例）" : "JS なしでは参照と不一致", "-");
        }
        int diff = 0;
        int first = -1;
        for (int k = 0; k < Math.min(test.length, ref.length); k++) if (test[k] != ref[k]) { diff++; if (first < 0) first = k; }
        String at = first < 0 ? "" : "、最初は (" + first % WIDTH + ", " + first / WIDTH + ") " + Integer.toHexString(test[first]) + " / " + Integer.toHexString(ref[first]);
        if (test.length != ref.length) return new Outcome(false, "画素の数が違う", "実行環境");
        if (!uncaughtOf(host).isEmpty()) return new Outcome(false, "捕まらない例外: " + uncaughtOf(host), "実行環境");
        return diff == 0 ? new Outcome(true, "参照と一致（" + waited + "）", "-") : new Outcome(false, "参照と " + diff + " 画素違う（" + waited + at + "）", "動作差");
    }

    record Capture(int[] pixels, String note) {}

    /**
     * wptrunner の reftest-wait の手順: 読み込み（{@code load} は文書の読み込みの終わりに済む）と最初の描画の後、ルートに
     * {@code reftest-wait} があれば {@code TestRendered} を送り、外れるまでフレームを進め、外れた後のフレームを撮る。
     */
    static Capture capture(View view, boolean honourWait) {
        long t = 0;
        view.frame(t, true);
        boolean waiting = hasReftestWait(view);
        if (waiting) {
            view.post(w -> w.getDocument().getDocumentElement().dispatchEvent(w.newEvent("TestRendered")));
            while (hasReftestWait(view) && t < LIMIT_MS) view.frame(t += STEP_MS, false);
            if (hasReftestWait(view) && honourWait) return new Capture(null, "TestRendered を送って " + t + " ms");
        }
        view.frame(t += STEP_MS, true);
        return new Capture(view.pixels().clone(), waiting ? "reftest-wait を " + t + " ms で解除" : "待ちなし");
    }

    /** {@code -Dwpt.diag=<パスの一部>} の例の画像を {@code build/wpt-js/diag} へ書く。 */
    private static void diag(View view, Entry e, String what) {
        String d = System.getProperty("wpt.diag", "");
        if (d.isEmpty() || !e.path().contains(d)) return;
        try {
            view.writePng(OUT.resolve("diag").resolve(e.path().replace('/', '_') + "-" + what + ".png"));
        } catch (IOException ex) {
            System.out.println("diag: " + ex);
        }
    }

    private static boolean hasReftestWait(View view) {
        boolean[] out = new boolean[1];
        view.post(w -> {
            Element root = w.getDocument().getDocumentElement();
            out[0] = root != null && root.getClassList().contains("reftest-wait");
        }).join();
        return out[0];
    }

    // ---- 文書を開く（公開 API だけ） ----

    static View open(Path root, String path, String report, JsScriptHost scripts) throws IOException {
        Path file = root.resolve(path);
        String html = Files.readString(file, StandardCharsets.UTF_8);
        Path dir = file.getParent();
        Function<String, String> resolver = href -> {
            String h = href.replaceAll("[?#].*$", "");
            if (h.equals("/resources/testharnessreport.js")) return report;
            Path p = h.startsWith("/") ? root.resolve(h.substring(1)) : dir.resolve(h);
            try {
                return Files.isRegularFile(p) ? Files.readString(p, StandardCharsets.UTF_8) : null;
            } catch (IOException ex) {
                return null;
            }
        };
        // 地の色は白（ブラウザの画面の地。撮った画像は不透明）
        View.Builder b = BulixEngine.html(html).size(WIDTH, HEIGHT).clearColor(0xFFFFFFFF).manualTime().resources(resolver);
        if (scripts != null) b.scripts(scripts);
        return b.build();
    }

    private static String uncaught(JsScriptHost host, List<String> log) {
        List<String> u = uncaughtOf(host);
        return u.isEmpty() ? (log.isEmpty() ? "" : " " + log) : " 捕まらない例外: " + u;
    }

    private static List<String> uncaughtOf(JsScriptHost host) {
        List<String> u = new ArrayList<>();
        for (JsRealm r : host.realms()) u.addAll(r.uncaught);
        return u;
    }

    // ---- 一覧と木 ----

    static List<Entry> parse(List<String> lines) {
        List<Entry> out = new ArrayList<>();
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.split("\t", -1);
            if (f.length < 8) throw new IllegalStateException("一覧の行の欄が足りない: " + line);
            out.add(new Entry(f[0], f[1], f[2], f[3].equals("-") ? null : f[3], split(f[4]), split(f[5]), f[6], f[7]));
        }
        return out;
    }

    private static List<String> split(String s) {
        return s.equals("-") ? List.of() : Arrays.stream(s.split(" ; ")).map(String::strip).toList();
    }

    /** 一覧のテスト・参照・依存資源を WPT の木から既定の木へ写す（改変しない）。 */
    static void copyTree(Path from, List<Entry> entries) throws IOException {
        List<String> files = new ArrayList<>(List.of("LICENSE.md"));
        for (Entry e : entries) {
            files.add(e.path());
            if (e.reference() != null) files.add(e.reference());
            files.addAll(e.resources());
        }
        for (String f : files) {
            Path dst = DEFAULT_TREE.resolve(f);
            Files.createDirectories(dst.getParent());
            Files.copy(from.resolve(f), dst, StandardCopyOption.REPLACE_EXISTING);
        }
        System.out.println("既定の木へ " + files.size() + " ファイルを写した: " + DEFAULT_TREE);
    }

    /** 読み込んだエンジンの JAR の版（POM の版。クラスパスの JAR の名前から）。 */
    static String engineVersion() {
        try {
            var src = BulixEngine.class.getProtectionDomain().getCodeSource();
            return src == null ? "?" : Path.of(src.getLocation().toURI()).getFileName().toString();
        } catch (java.net.URISyntaxException | RuntimeException e) {
            return "?";
        }
    }

    static String resource(String name) throws IOException {
        try (InputStream in = WptJsSmoke.class.getResourceAsStream("/wpt-js/" + name)) {
            if (in == null) throw new IOException("資源が無い: wpt-js/" + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<String> lines(String text) {
        return text.lines().toList();
    }

    /** CSSOM の例の Java の同じ操作（JS の結果と比べる。公開 API だけ）。合えば null。 */
    static final class JavaTwin {
        static String check(Path root, String path) throws IOException {
            if (!path.equals("css/cssom/getComputedStyle-live.html")) return null;
            String[] got = new String[2];
            try (View view = open(root, path, "", null)) {
                view.post(w -> {
                    Document d = w.getDocument();
                    Element div = d.getElementById("div");
                    CSSStyleDeclaration cs = w.getComputedStyle(div);
                    got[0] = cs.getPropertyValue("background-color");
                    div.getStyle().setProperty("background-color", "red");
                    got[1] = cs.getPropertyValue("background-color");
                }).join();
            }
            if ("rgba(0, 0, 0, 0)".equals(got[0]) && "rgb(255, 0, 0)".equals(got[1])) return null;
            return Arrays.toString(got);
        }

        private JavaTwin() {}
    }

    private WptJsSmoke() {}
}

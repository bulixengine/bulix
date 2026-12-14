package com.nishiyu.enderframelib.demo.uiwatch;

import com.nishiyu.enderframelib.api.WebViewSurface;
import com.nishiyu.enderframelib.api.testing.InputScript;
import com.nishiyu.enderframelib.api.testing.Sampling;
import com.nishiyu.enderframelib.api.testing.UiCase;
import com.nishiyu.enderframelib.api.testing.UiDiff;
import com.nishiyu.enderframelib.api.testing.UiReport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 保存ごとの前後の比較の本体（監視は {@link UiWatchApp}。エンジンの外の開発用の道具で、コアは時刻とファイルを読まない）。
 * フォルダの HTML・CSS を「比べる元」として覚え（{@link #rebase}）、{@link #check} のたびに今のファイルと台本どおりに流して比べ、
 * {@link UiReport} の報告を書く。振る舞いを Java で書く頁は、配線（開いた直後に 1 回呼ぶ。{@link UiCase#setup}）を台本の {@code wire} か
 * コンストラクタで渡す。台本の {@code wire} のクラスは、フォルダに {@code *.java} があればそれを版ごとにコンパイルして読み（ホットリロード。
 * {@link WiringCompiler}）、比べる元は覚えた時点のソースの配線、今の版は保存した今のソースの配線で流す。フォルダに無ければクラスパスから読む
 * （起動時のクラスのまま）。{@code <link rel="stylesheet" href>} はフォルダの CSS を埋め込んで比べる（元と今で別の中身にするため）。
 *
 * <p>台本（{@code *.script}。1 行 1 つ、{@code #} から後は注釈）:</p>
 * <pre>
 * sampling 50 2500          標本の間隔と終わり（ms）
 * size 800 600              面の大きさ（CSS px）
 * font TestFont font.ttf    書体を渡す（CSS の font-family の名前と、フォルダからのパス。OS をまたいで同じ画素にする）
 * wire com.example.Wiring   Java の配線（{@code Consumer<WebViewSurface>} を実装し、引数の無い公開のコンストラクタを持つクラス。フォルダの *.java かクラスパスから読む）
 * 200 move 140 100          時刻 ms・操作（move x y / click x y / wheel x y notches / key glfwKey / type 文字）
 * </pre>
 */
public final class UiWatch {

    private static final Pattern LINK = Pattern.compile("<link\\b[^>]*\\brel=[\"']?stylesheet[\"']?[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern HREF = Pattern.compile("\\bhref=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);

    private final Path dir;
    private final String page;
    private final String scriptFile;
    private final Path out;
    private final int refreshSeconds;
    /** 比べる元: フォルダの HTML・CSS・Java の中身（名前 → 文字列）。 */
    private Map<String, String> baseline = Map.of();
    /** コンパイルした配線のローダ（Java のソース → ローダ。比べる元と今の版の分だけ持ち、同じソースはコンパイルし直さない）。 */
    private final Map<Map<String, String>, ClassLoader> loaders = new HashMap<>();

    /** 台本の読み取り結果。 */
    record Plan(InputScript script, Sampling sampling, int width, int height, String fontFamily, Path fontFile, String wiring) {}

    /** コンストラクタで渡した配線（無ければ null。台本の {@code wire} より先）。 */
    private final Consumer<WebViewSurface> wiring;

    public UiWatch(Path dir, String page, String scriptFile, Path out, int refreshSeconds) throws IOException {
        this(dir, page, scriptFile, out, refreshSeconds, null);
    }

    /** @param wiring 両方の版に同じく掛ける Java の配線（無ければ null） */
    public UiWatch(Path dir, String page, String scriptFile, Path out, int refreshSeconds, Consumer<WebViewSurface> wiring) throws IOException {
        this.wiring = wiring;
        this.dir = dir;
        this.page = page;
        this.scriptFile = scriptFile;
        this.out = out;
        this.refreshSeconds = refreshSeconds;
        rebase();
    }

    /** 今のファイルを比べる元にする。 */
    public void rebase() throws IOException {
        baseline = readTexts();
    }

    /** 今のファイルを比べる元と比べ、報告を書く。 */
    public UiDiff check() throws IOException {
        Plan plan = plan(Files.readString(dir.resolve(scriptFile), StandardCharsets.UTF_8), dir);
        Map<String, String> now = readTexts();
        UiCase before = uiCase(baseline, plan, "比べる元");
        UiCase after = uiCase(now, plan, "今の版");
        loaders.keySet().retainAll(List.of(javaSources(baseline), javaSources(now)));
        return UiReport.write(out, before, after, plan.script(), plan.sampling(), refreshSeconds);
    }

    /** 報告の {@code index.html}。 */
    public Path report() {
        return out.resolve("index.html");
    }

    /** そのファイルの変更で比べ直すか（HTML・CSS・Java の配線・台本・渡した書体）。 */
    public boolean watches(String fileName) {
        String n = fileName.toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(".html") || n.endsWith(".css") || n.endsWith(".java") || fileName.equals(scriptFile) || n.endsWith(".ttf") || n.endsWith(".otf");
    }

    private UiCase uiCase(Map<String, String> texts, Plan plan, String version) {
        String html = texts.get(page);
        if (html == null) throw new IllegalStateException("頁が無い: " + dir.resolve(page));
        UiCase c = UiCase.of(inlineStyles(html, texts)).size(plan.width(), plan.height());
        Consumer<WebViewSurface> wire = wiring != null ? wiring : plan.wiring() != null ? load(texts, plan.wiring(), version) : null;
        if (wire != null) c = c.setup(wire);
        return plan.fontFile() != null ? c.font(plan.fontFamily(), plan.fontFile()) : c;
    }

    /** 台本の {@code wire} のクラスを作る（フォルダに Java のソースがあれば、その版のソースをコンパイルしたクラス）。 */
    private Consumer<WebViewSurface> load(Map<String, String> texts, String className, String version) {
        Map<String, String> sources = javaSources(texts);
        if (sources.isEmpty()) return WiringCompiler.instantiate(UiWatch.class.getClassLoader(), className);
        ClassLoader loader = loaders.get(sources);
        if (loader == null) {
            loader = WiringCompiler.compile(sources, version);
            loaders.put(sources, loader);
        }
        return WiringCompiler.instantiate(loader, className);
    }

    private static Map<String, String> javaSources(Map<String, String> texts) {
        Map<String, String> m = new HashMap<>();
        texts.forEach((name, text) -> {
            if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".java")) m.put(name, text);
        });
        return Map.copyOf(m);
    }

    /** {@code <link rel="stylesheet" href="x.css">} を、フォルダの {@code x.css} の中身の {@code <style>} に置き換える。 */
    static String inlineStyles(String html, Map<String, String> texts) {
        Matcher m = LINK.matcher(html);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            Matcher h = HREF.matcher(m.group());
            String css = h.find() ? texts.get(h.group(1)) : null;
            m.appendReplacement(sb, Matcher.quoteReplacement(css != null ? "<style>" + css + "</style>" : m.group()));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private Map<String, String> readTexts() throws IOException {
        Map<String, String> m = new HashMap<>();
        try (var files = Files.list(dir)) {
            for (Path p : files.toList()) {
                String n = p.getFileName().toString();
                String lower = n.toLowerCase(java.util.Locale.ROOT);
                if (Files.isRegularFile(p) && (lower.endsWith(".html") || lower.endsWith(".css") || lower.endsWith(".java"))) {
                    m.put(n, Files.readString(p, StandardCharsets.UTF_8));
                }
            }
        }
        return Map.copyOf(m);
    }

    /** 台本を読む。読めない行は行番号つきの {@link IllegalArgumentException}。 */
    static Plan plan(String text, Path dir) {
        InputScript script = InputScript.empty();
        Sampling sampling = Sampling.every(50, 2500);
        int w = 800, h = 600;
        String family = null;
        Path font = null;
        String wiring = null;
        List<String> lines = text.lines().toList();
        for (int n = 0; n < lines.size(); n++) {
            String line = lines.get(n).replaceAll("#.*", "").strip();
            if (line.isEmpty()) continue;
            String[] f = line.split("\\s+");
            try {
                switch (f[0]) {
                    case "sampling" -> sampling = Sampling.every(Integer.parseInt(f[1]), Integer.parseInt(f[2]));
                    case "size" -> {
                        w = Integer.parseInt(f[1]);
                        h = Integer.parseInt(f[2]);
                    }
                    case "font" -> {
                        family = f[1];
                        font = dir.resolve(f[2]);
                    }
                    case "wire" -> wiring = f[1];
                    default -> {
                        long t = Long.parseLong(f[0]);
                        script = switch (f[1]) {
                            case "move" -> script.move(t, Double.parseDouble(f[2]), Double.parseDouble(f[3]));
                            case "click" -> script.click(t, Double.parseDouble(f[2]), Double.parseDouble(f[3]));
                            case "wheel" -> script.wheel(t, Double.parseDouble(f[2]), Double.parseDouble(f[3]), Double.parseDouble(f[4]));
                            case "key" -> script.key(t, Integer.parseInt(f[2]), 0);
                            case "type" -> script.type(t, line.substring(line.indexOf("type") + 5));
                            default -> throw new IllegalArgumentException("知らない操作: " + f[1]);
                        };
                    }
                }
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("台本の " + (n + 1) + " 行目を読めない: " + lines.get(n), e);
            }
        }
        return new Plan(script, sampling, w, h, family, font, wiring);
    }
}

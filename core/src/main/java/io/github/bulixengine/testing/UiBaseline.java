package io.github.bulixengine.testing;

import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMRect;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * 1 つの版を台本どおりに流した全標本の記録（コミットをまたぐ比較の基準）。層の値（DOM の形と文字・計算済みスタイル・境界の矩形）と
 * 画素のハッシュを持ち、テキストのファイルに書いて読み戻せる。今の版との比較は {@link UiDiff#against}。
 *
 * <p>画素のハッシュは書体と OS に依る（{@code systemFonts(false)} でも面に書体を渡さなければ描画は OS の書体を使う）。OS をまたぐ CI では、
 * 面に書体を渡すか、{@link UiDiff#assertUnchanged} で層を選んで確かめる。</p>
 *
 * <pre>{@code
 * Path file = Path.of("src/test/resources/ui/card.baseline");
 * if (!Files.exists(file)) UiBaseline.record(uiCase, script, sampling).write(file); // 基準を作る（更新するときも同じ）
 * UiDiff.against(UiBaseline.read(file), uiCase, script).assertNone();
 * }</pre>
 *
 * <p>ファイルは行ごとにタブ区切り。計算済みスタイルは、最初の標本と新しい要素では親との差、続く標本では前の標本との差だけを書く。
 * スタイルシートの規則は、最初の標本と、前の標本から変わった標本でだけ全部を書く（{@code rules} の行の後に規則ごとの {@code rule} の行）。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
public final class UiBaseline {

    private static final String HEADER = "# Bulix UiBaseline 2";
    /** 規則の層を持たない前の形式（読めるが、規則の層は比べない）。 */
    private static final String HEADER_V1 = "# Bulix UiBaseline 1";

    private final Sampling sampling;
    private final String script;
    private final List<UiSnapshot> samples;

    private UiBaseline(Sampling sampling, String script, List<UiSnapshot> samples) {
        this.sampling = sampling;
        this.script = script;
        this.samples = samples;
    }

    /** {@code uiCase} を台本どおりに流して記録する。 */
    public static UiBaseline record(UiCase uiCase, InputScript script, Sampling sampling) {
        Objects.requireNonNull(uiCase, "uiCase");
        List<UiSnapshot> out = new ArrayList<>();
        try (View s = uiCase.open()) {
            UiReplay.drive(new View[] {s}, script, sampling, false, (t, snaps, last, surfaces) -> out.add(snaps[0]));
        }
        return new UiBaseline(sampling, UiReplay.fingerprint(script), List.copyOf(out));
    }

    /** 標本の時刻の列。 */
    public Sampling sampling() {
        return sampling;
    }

    String script() {
        return script;
    }

    List<UiSnapshot> samples() {
        return samples;
    }

    // ---- 書く ----

    /** ファイルに書く（親のフォルダは作る）。 */
    public void write(Path file) throws IOException {
        StringBuilder sb = new StringBuilder(HEADER).append('\n');
        line(sb, "sampling", Integer.toString(sampling.stepMs()), Integer.toString(sampling.endMs()), Integer.toString(sampling.frameMs()));
        line(sb, "script", script);
        UiSnapshot prev = null;
        for (int i = 0; i < samples.size(); i++) {
            UiSnapshot cur = samples.get(i);
            line(sb, "sample", Long.toString((long) i * sampling.stepMs()), Integer.toString(cur.pixelWidth), Integer.toString(cur.pixelHeight),
                    Long.toHexString(cur.pixelHash));
            if (cur.rules != null && (prev == null || !cur.rules.equals(prev.rules))) {
                line(sb, "rules");
                for (var e : cur.rules.entrySet()) {
                    List<String> f = new ArrayList<>(List.of("rule", e.getKey()));
                    f.addAll(e.getValue());
                    line(sb, f.toArray(String[]::new));
                }
            }
            if (prev == null || !prev.labels.equals(cur.labels)) {
                List<String> f = new ArrayList<>(List.of("order"));
                f.addAll(cur.labels);
                line(sb, f.toArray(String[]::new));
            }
            for (String l : cur.labels) {
                boolean isNew = prev == null || !prev.styles.containsKey(l);
                if (isNew || !Objects.equals(prev.parents.get(l), cur.parents.get(l)) || !Objects.equals(prev.rects.get(l), cur.rects.get(l))
                        || !Objects.equals(prev.texts.get(l), cur.texts.get(l))) {
                    DOMRect r = cur.rects.get(l);
                    String text = cur.texts.get(l);
                    line(sb, "el", l, cur.parents.get(l), Float.toString((float) r.getX()), Float.toString((float) r.getY()), Float.toString((float) r.getWidth()),
                            Float.toString((float) r.getHeight()), text == null ? "-" : "=" + text);
                }
                Map<String, String> ref = isNew ? cur.styles.getOrDefault(cur.parents.get(l), Map.of()) : prev.styles.get(l);
                Map<String, String> st = cur.styles.get(l);
                for (var e : st.entrySet()) if (!Objects.equals(ref.get(e.getKey()), e.getValue())) line(sb, "st", l, e.getKey(), e.getValue());
                for (String p : ref.keySet()) if (!st.containsKey(p)) line(sb, "unset", l, p);
            }
            prev = cur;
        }
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        Files.writeString(file, sb, StandardCharsets.UTF_8);
    }

    private static void line(StringBuilder sb, String... fields) {
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) sb.append('\t');
            String f = fields[i];
            for (int k = 0; k < f.length(); k++) {
                char c = f.charAt(k);
                switch (c) {
                    case '\\' -> sb.append("\\\\");
                    case '\t' -> sb.append("\\t");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    default -> sb.append(c);
                }
            }
        }
        sb.append('\n');
    }

    // ---- 読む ----

    /** {@link #write} で書いたファイルを読む。形式が違えば {@link IOException}。 */
    public static UiBaseline read(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        if (lines.isEmpty() || !(HEADER.equals(lines.get(0)) || HEADER_V1.equals(lines.get(0)))) throw new IOException("UiBaseline のファイルではない: " + file);
        Map<String, List<String>> rules = null; // 前の形式のファイルは規則を持たない（null のまま比べない）
        Sampling sampling = null;
        String script = "";
        List<UiSnapshot> samples = new ArrayList<>();
        UiSnapshot cur = null;
        for (int n = 1; n < lines.size(); n++) {
            String[] f = fields(lines.get(n));
            try {
                switch (f[0]) {
                    case "sampling" -> sampling = new Sampling(Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]));
                    case "script" -> script = f.length > 1 ? f[1] : "";
                    case "sample" -> {
                        UiSnapshot next = new UiSnapshot(null, Integer.parseInt(f[2]), Integer.parseInt(f[3]), Long.parseUnsignedLong(f[4], 16));
                        if (cur != null) carry(cur, next);
                        next.rules = rules;
                        samples.add(cur = next);
                    }
                    case "rules" -> cur.rules = rules = new LinkedHashMap<>();
                    case "rule" -> rules.put(f[1], List.of(java.util.Arrays.copyOfRange(f, 2, f.length)));
                    case "order" -> {
                        cur.labels.clear();
                        for (int i = 1; i < f.length; i++) cur.labels.add(f[i]);
                    }
                    case "el" -> {
                        String l = f[1];
                        if (!cur.styles.containsKey(l)) cur.styles.put(l, new LinkedHashMap<>(cur.styles.getOrDefault(f[2], Map.of())));
                        cur.parents.put(l, f[2]);
                        cur.rects.put(l, new DOMRect(Float.parseFloat(f[3]), Float.parseFloat(f[4]), Float.parseFloat(f[5]), Float.parseFloat(f[6])));
                        if (f[7].startsWith("=")) cur.texts.put(l, f[7].substring(1));
                        else cur.texts.remove(l);
                    }
                    case "st" -> cur.styles.get(f[1]).put(f[2], f.length > 3 ? f[3] : "");
                    case "unset" -> cur.styles.get(f[1]).remove(f[2]);
                    default -> throw new IOException("知らない行: " + f[0]);
                }
            } catch (RuntimeException e) {
                throw new IOException(file + ":" + (n + 1) + ": 読めない行", e);
            }
        }
        if (sampling == null) throw new IOException("sampling の行が無い: " + file);
        return new UiBaseline(sampling, script, List.copyOf(samples));
    }

    /** 前の標本の値を次の標本へ引き継ぐ（次の標本の行は差だけ）。消えた要素は {@code order} の行が落とす。 */
    private static void carry(UiSnapshot prev, UiSnapshot next) {
        next.labels.addAll(prev.labels);
        next.parents.putAll(prev.parents);
        next.rects.putAll(prev.rects);
        next.texts.putAll(prev.texts);
        Map<String, Map<String, String>> styles = new HashMap<>();
        for (var e : prev.styles.entrySet()) styles.put(e.getKey(), new LinkedHashMap<>(e.getValue()));
        next.styles.putAll(styles);
    }

    private static String[] fields(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\t') {
                out.add(sb.toString());
                sb.setLength(0);
            } else if (c == '\\' && i + 1 < line.length()) {
                char e = line.charAt(++i);
                sb.append(switch (e) {
                    case 't' -> '\t';
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    default -> e;
                });
            } else {
                sb.append(c);
            }
        }
        out.add(sb.toString());
        return out.toArray(String[]::new);
    }
}

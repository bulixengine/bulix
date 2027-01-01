package io.github.bulixengine.api.testing;

import io.github.bulixengine.api.View;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import org.jetbrains.annotations.ApiStatus;

/**
 * 前後の比較を、時間の上で読める HTML の報告にする（{@code index.html} と、差が出た標本ごとの前・後・差の PNG）。
 * 上に 5 つの層 × 全標本の帯（どの時刻にどの層が違ったか）、下に差が変わった標本ごとの層の差と、画素が違う標本の 3 枚の画面を並べる
 * （同じ差が続く間は 1 行。画素が同じ標本は画面を書かない）。
 * 差の画像は、後の画面を淡くした上に、違う画素を赤で塗る。比べ方は {@link UiDiff#between} と同じ。
 *
 * <pre>{@code
 * UiDiff d = UiReport.write(Path.of("build/ui-report"), before, after, script, Sampling.every(50, 2500));
 * d.assertNone(); // 違えば、報告を開いて時間の上で読む
 * }</pre>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
public final class UiReport {
    private UiReport() {}

    /** 1 つの標本で層ごとに出す差の行数の上限。 */
    private static final int LINES_PER_LAYER = 8;
    /** 層の色（帯と見出し）。 */
    private static String color(UiDiff.Layer layer) {
        return switch (layer) {
            case DOM -> "#7b4fd6";
            case RULES -> "#2a9d8f";
            case STYLE -> "#1f77b4";
            case GEOMETRY -> "#e8a317";
            case PIXELS -> "#d62839";
        };
    }

    private record Row(double t, String lastInput, Map<UiDiff.Layer, List<String>> diffs, boolean images) {}

    /** {@code before} と {@code after} を比べて報告を {@code dir} に書き、比較の結果を返す。 */
    public static UiDiff write(Path dir, UiCase before, UiCase after, InputScript script, Sampling sampling) throws IOException {
        return write(dir, before, after, script, sampling, 0);
    }

    /**
     * {@code refreshSeconds} が正なら、開いたブラウザがその秒数ごとに読み直す（監視モードで、保存するたびの結果を見続ける）。
     */
    public static UiDiff write(Path dir, UiCase before, UiCase after, InputScript script, Sampling sampling, int refreshSeconds)
            throws IOException {
        Objects.requireNonNull(dir, "dir");
        Files.createDirectories(dir);
        try (var old = Files.list(dir)) { // 前の報告の画像を消す（今の報告に無い標本の画像を残さない）
            for (Path p : old.filter(p -> p.getFileName().toString().endsWith(".png")).toList()) Files.delete(p);
        }
        Map<UiDiff.Layer, UiDiff.Finding> first = new EnumMap<>(UiDiff.Layer.class);
        int[] counts = new int[UiDiff.Layer.values().length];
        Map<UiDiff.Layer, List<Double>> times = new EnumMap<>(UiDiff.Layer.class);
        List<Row> rows = new ArrayList<>();
        boolean[][] marks = new boolean[sampling.count()][UiDiff.Layer.values().length];
        IOException[] failure = new IOException[1];
        try (View a = before.open(); View b = after.open()) {
            int[] index = {0};
            String[] prevKey = {""};
            UiReplay.drive(new View[] {a, b}, script, sampling, true, (t, snaps, last, surfaces) -> {
                Map<UiDiff.Layer, List<String>> at = UiDiff.compare(snaps[0], snaps[1], t, first, counts, last);
                UiDiff.mark(times, t, at);
                boolean any = false;
                for (var e : at.entrySet()) {
                    marks[index[0]][e.getKey().ordinal()] = !e.getValue().isEmpty();
                    any |= !e.getValue().isEmpty();
                }
                index[0]++;
                // 行を出すのは、最初の標本・画素が違う標本・画素以外の差の中身が前の標本から変わった標本（同じ差が続く間は 1 行）
                boolean pixels = !at.get(UiDiff.Layer.PIXELS).isEmpty();
                Map<UiDiff.Layer, List<String>> rest = new EnumMap<>(at);
                rest.remove(UiDiff.Layer.PIXELS);
                String key = rest.toString();
                boolean changed = !key.equals(prevKey[0]);
                prevKey[0] = key;
                if (t != 0 && !pixels && !(changed && any)) return;
                boolean images = t == 0 || pixels;
                rows.add(new Row(t, last, at, images));
                if (!images) return;
                try {
                    Files.write(dir.resolve(Sampling.text(t) + "-before.png"), png(snaps[0].pixelWidth, snaps[0].pixelHeight, snaps[0].pixels));
                    Files.write(dir.resolve(Sampling.text(t) + "-after.png"), png(snaps[1].pixelWidth, snaps[1].pixelHeight, snaps[1].pixels));
                    if (snaps[0].pixelWidth == snaps[1].pixelWidth && snaps[0].pixelHeight == snaps[1].pixelHeight) {
                        Files.write(dir.resolve(Sampling.text(t) + "-diff.png"),
                                png(snaps[1].pixelWidth, snaps[1].pixelHeight, diffImage(snaps[0].pixels, snaps[1].pixels)));
                    }
                } catch (IOException e) {
                    if (failure[0] == null) failure[0] = e;
                }
            });
        }
        if (failure[0] != null) throw failure[0];
        UiDiff diff = UiDiff.result(sampling, first, counts, times);
        Files.writeString(dir.resolve("index.html"), html(diff, sampling, rows, marks, refreshSeconds), StandardCharsets.UTF_8);
        return diff;
    }

    /** 差の画像: 後の画面を白へ 70% 寄せて淡くし、違う画素を赤で塗る。 */
    static int[] diffImage(int[] before, int[] after) {
        int[] out = new int[after.length];
        for (int i = 0; i < after.length; i++) {
            if (before[i] != after[i]) {
                out[i] = 0xFFE0103C;
                continue;
            }
            int p = after[i];
            int r = 255 - ((255 - ((p >> 16) & 0xFF)) * 3 / 10), g = 255 - ((255 - ((p >> 8) & 0xFF)) * 3 / 10), bl = 255 - ((255 - (p & 0xFF)) * 3 / 10);
            out[i] = 0xFF000000 | (r << 16) | (g << 8) | bl;
        }
        return out;
    }

    // ---- HTML ----

    private static String html(UiDiff diff, Sampling sampling, List<Row> rows, boolean[][] marks, int refreshSeconds) {
        StringBuilder h = new StringBuilder("<!doctype html><html lang=\"ja\"><head><meta charset=\"utf-8\"><title>UI の前後の比較</title>");
        if (refreshSeconds > 0) h.append("<meta http-equiv=\"refresh\" content=\"").append(refreshSeconds).append("\">");
        h.append("<style>body{font:14px/1.5 system-ui,sans-serif;margin:24px;color:#222;background:#fff}h1{font-size:20px}"
                + "pre{background:#f6f6f8;padding:12px;white-space:pre-wrap}table.strip{border-collapse:collapse;margin:8px 0 24px}"
                + "table.strip td{width:14px;height:12px;padding:0;border:1px solid #fff}table.strip th{font-weight:normal;font-size:11px;"
                + "text-align:left;padding-right:8px;white-space:nowrap}.row{border-top:1px solid #ddd;padding:12px 0}.imgs{display:flex;gap:8px}"
                + ".imgs figure{margin:0;flex:1;min-width:0}.imgs img{width:100%;border:1px solid #ccc;image-rendering:pixelated}"
                + "figcaption{font-size:12px;color:#555}ul{margin:4px 0 8px;padding-left:20px}.tag{display:inline-block;padding:0 6px;"
                + "border-radius:3px;color:#fff;font-size:12px;margin-right:6px}</style></head><body>");
        h.append("<h1>UI の前後の比較</h1><pre>").append(esc(diff.report())).append("</pre>");
        UiDiff.Layer[] layers = UiDiff.Layer.values();
        h.append("<table class=\"strip\">");
        h.append("<tr><th></th>");
        for (int i = 0; i < marks.length; i++) {
            double t = sampling.at(i);
            h.append("<th>").append(i % 5 == 0 ? Sampling.text(t) : "").append("</th>");
        }
        h.append("</tr>");
        for (UiDiff.Layer layer : layers) {
            h.append("<tr><th>").append(esc(layer.title())).append("</th>");
            for (boolean[] m : marks) {
                String c = m[layer.ordinal()] ? color(layer) : "#eee";
                h.append("<td style=\"background:").append(c).append("\"></td>");
            }
            h.append("</tr>");
        }
        h.append("</table>");
        for (Row r : rows) {
            h.append("<div class=\"row\" id=\"t").append(Sampling.text(r.t())).append("\"><b>").append(Sampling.text(r.t())).append(" ms</b>");
            if (r.lastInput() != null) h.append("（直前の入力: ").append(esc(r.lastInput())).append("）");
            boolean any = false;
            for (UiDiff.Layer layer : layers) {
                List<String> d = r.diffs().getOrDefault(layer, List.of());
                if (d.isEmpty()) continue;
                any = true;
                h.append("<div><span class=\"tag\" style=\"background:").append(color(layer)).append("\">")
                        .append(esc(layer.title())).append("</span><ul>");
                for (int i = 0; i < Math.min(d.size(), LINES_PER_LAYER); i++) h.append("<li>").append(esc(d.get(i))).append("</li>");
                if (d.size() > LINES_PER_LAYER) h.append("<li>… ほか ").append(d.size() - LINES_PER_LAYER).append(" 件</li>");
                h.append("</ul></div>");
            }
            if (!any) h.append("<div>違いなし</div>");
            if (!r.images()) {
                h.append("<div>画素は前後で同じ</div></div>");
                continue;
            }
            h.append("<div class=\"imgs\">");
            for (String[] f : new String[][] {{"before", "前"}, {"after", "後"}, {"diff", "差（赤が違う画素）"}}) {
                h.append("<figure><img src=\"").append(Sampling.text(r.t())).append('-').append(f[0]).append(".png\" alt=\"").append(f[1])
                        .append("\"><figcaption>").append(f[1]).append("</figcaption></figure>");
            }
            h.append("</div></div>");
        }
        return h.append("</body></html>").toString();
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    // ---- PNG（公開 API はエンジンの内部に依らないので、ここに小さく持つ） ----

    /** 事前乗算の ARGB を、非乗算の RGBA の PNG にする。 */
    static byte[] png(int w, int h, int[] premultipliedArgb) throws IOException {
        byte[] raw = new byte[h * (1 + w * 4)];
        int o = 0;
        for (int y = 0; y < h; y++) {
            raw[o++] = 0;
            for (int x = 0; x < w; x++) {
                int p = premultipliedArgb[y * w + x];
                int a = p >>> 24, r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
                if (a != 0 && a != 255) {
                    r = Math.min(255, r * 255 / a);
                    g = Math.min(255, g * 255 / a);
                    b = Math.min(255, b * 255 / a);
                }
                raw[o++] = (byte) r;
                raw[o++] = (byte) g;
                raw[o++] = (byte) b;
                raw[o++] = (byte) a;
            }
        }
        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION);
        deflater.setInput(raw);
        deflater.finish();
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        byte[] buf = new byte[1 << 16];
        while (!deflater.finished()) z.write(buf, 0, deflater.deflate(buf));
        deflater.end();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        int32(ihdr, w);
        int32(ihdr, h);
        ihdr.write(new byte[] {8, 6, 0, 0, 0}); // 8 bit・RGBA・圧縮 0・フィルタ 0・インターレースなし
        chunk(out, "IHDR", ihdr.toByteArray());
        chunk(out, "IDAT", z.toByteArray());
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) throws IOException {
        int32(out, data.length);
        byte[] t = type.getBytes(StandardCharsets.US_ASCII);
        out.write(t);
        out.write(data);
        CRC32 crc = new CRC32();
        crc.update(t);
        crc.update(data);
        int32(out, (int) crc.getValue());
    }

    private static void int32(ByteArrayOutputStream out, int v) {
        out.write(v >>> 24);
        out.write(v >>> 16);
        out.write(v >>> 8);
        out.write(v);
    }
}

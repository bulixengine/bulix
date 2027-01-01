import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * 計画書 BX-345: Unicode の {@code LineBreak.txt}（UAX #14 の行分割クラス）から、{@code core.l1_base.text.LineBreakClasses} が読む
 * 区間の表（{@code core/src/main/resources/io/github/bulixengine/core/l1_base/text/line-break.txt}）を生成する。
 *
 * <p>実行: {@code java scripts/file-generation/GenLineBreakTable.java scripts/file-generation/unicode/LineBreak-15.0.0.txt
 * core/src/main/resources/io/github/bulixengine/core/l1_base/text/line-break.txt}</p>
 *
 * <p>{@code LineBreak-15.0.0.txt} は https://www.unicode.org/Public/15.0.0/ucd/LineBreak.txt（Unicode License v3）。版は
 * 実行時の {@code Character}（JDK 21 は Unicode 15.0）に合わせる。生成物は手で直さない（{@code LineBreakClassesTest} が生成し直して比べる）。</p>
 *
 * <p>行分割の実装（{@code LineBreaker}）が使い分けないクラスは、規則が同じに働くクラスへ畳む: 改行（BK・CR・LF・NL）は空白
 * （改行は先に分けてある）、ZWJ と EM は結合文字、AI・BB・CB・HL・SG・XX は英字（曖昧な幅は持たない）、SA（タイ語・ラオ語・クメール語・
 * ビルマ語・ジャワ語ほか）は LB1 のとおり一般カテゴリが Mn・Mc の字を結合文字、残りを SA のまま（辞書による分かち書きを持たない代わりに
 * {@code LineBreaker} が字のまとまりの間で割る。BX-345 ⑰）、
 * H2・H3・EB は ID、ハングルの字母 JL・JV・JT は英字（音節の連結 LB26・27 を持たない代わりに字母の間で割らない）。CJ（小書きの仮名・
 * 長音）と IN（リーダー）は {@code line-break} の値で扱いが変わるので畳まない。表に無い符号位置は LineBreak.txt の頭書きの既定
 * （CJK の表意文字の領域と絵文字の領域は ID、通貨記号の領域は PR、他は XX）。ASCII は {@code LineBreaker} の表が持つので 0x80 から書く。</p>
 */
public final class GenLineBreakTable {

    private static final Map<String, String> FOLD = Map.ofEntries(
            Map.entry("BK", "SP"), Map.entry("CR", "SP"), Map.entry("LF", "SP"), Map.entry("NL", "SP"),
            Map.entry("ZWJ", "CM"), Map.entry("EM", "CM"),
            Map.entry("AI", "AL"), Map.entry("BB", "AL"), Map.entry("CB", "AL"), Map.entry("HL", "AL"),
            Map.entry("SG", "AL"), Map.entry("XX", "AL"), Map.entry("JL", "AL"), Map.entry("JV", "AL"), Map.entry("JT", "AL"),
            Map.entry("H2", "ID"), Map.entry("H3", "ID"), Map.entry("EB", "ID"));

    /** {@code LineBreaker.Cls} の名前（畳んだ後に残るクラス）。 */
    private static final List<String> KEPT = List.of("AL", "ID", "SP", "ZW", "WJ", "GL", "BA", "HY", "B2", "SY", "IS", "NU", "PR", "PO",
            "OP", "CL", "CP", "QU", "EX", "NS", "CJ", "IN", "CM", "RI", "SA");

    /** LineBreak.txt の頭書きの、表に無い符号位置の既定（ID と PR の領域）。 */
    private static final int[][] DEFAULT_ID = {{0x3400, 0x4DBF}, {0x4E00, 0x9FFF}, {0xF900, 0xFAFF}, {0x20000, 0x2FFFD}, {0x30000, 0x3FFFD},
            {0x1F000, 0x1FAFF}, {0x1FC00, 0x1FFFD}};

    public static void main(String[] args) throws IOException {
        if (args.length != 2) throw new IllegalArgumentException("使い方: GenLineBreakTable <LineBreak.txt> <出力>");
        List<String> src = Files.readAllLines(Path.of(args[0]), StandardCharsets.UTF_8);
        Files.writeString(Path.of(args[1]), generate(src), StandardCharsets.UTF_8);
    }

    /** 表の本文。 */
    static String generate(List<String> src) {
        String[] cls = new String[0x110000];
        for (int[] r : DEFAULT_ID) for (int cp = r[0]; cp <= r[1]; cp++) cls[cp] = "ID";
        for (int cp = 0x20A0; cp <= 0x20CF; cp++) cls[cp] = "PR";
        String version = null;
        for (String line : src) {
            if (version == null && line.startsWith("# LineBreak-")) version = line.substring(2).trim();
            int hash = line.indexOf('#');
            String body = (hash >= 0 ? line.substring(0, hash) : line).trim();
            if (body.isEmpty()) continue;
            String[] f = body.split(";");
            String range = f[0].trim(), value = f[1].trim();
            int dots = range.indexOf("..");
            int a = Integer.parseInt(dots < 0 ? range : range.substring(0, dots), 16);
            int b = dots < 0 ? a : Integer.parseInt(range.substring(dots + 2), 16);
            for (int cp = a; cp <= b; cp++) cls[cp] = value;
        }
        if (version == null) throw new IllegalArgumentException("LineBreak.txt の版の行が無い");
        StringBuilder out = new StringBuilder();
        out.append("# 生成物（scripts/file-generation/GenLineBreakTable.java が ").append(version).append(" から作る。手で直さない）\n");
        out.append("# UAX #14 の行分割クラスの区間: <始まりの符号位置（16 進）> <クラス>。次の行の始まりの手前まで同じクラス。0x80 から。\n");
        out.append("# 使い分けないクラスは畳んである（scripts/file-generation/GenLineBreakTable.java の注釈）。\n");
        String prev = null;
        int runs = 0;
        for (int cp = 0x80; cp < 0x110000; cp++) {
            String raw = cls[cp] == null ? "XX" : cls[cp];
            String c = FOLD.getOrDefault(raw, raw);
            if (c.equals("SA") && (Character.getType(cp) == Character.NON_SPACING_MARK || Character.getType(cp) == Character.COMBINING_SPACING_MARK)) {
                c = "CM"; // LB1: SA のうち Mn・Mc は結合文字
            }
            if (!KEPT.contains(c)) throw new IllegalStateException("畳み方の無いクラス " + raw + " (U+" + Integer.toHexString(cp) + ")");
            if (!c.equals(prev)) {
                out.append(Integer.toHexString(cp).toUpperCase()).append(' ').append(c).append('\n');
                prev = c;
                runs++;
            }
        }
        if (runs == 0) throw new IllegalStateException("表が空");
        return out.toString();
    }
}

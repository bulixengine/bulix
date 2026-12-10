package com.nishiyu.enderframelib.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M8-3（決定 DA・DC。計画書 §1.4 ②③④①）: レイアウトと描画の境界の番人が数える式と、ファイルごとの上限の表
 * （{@code boundary-ceilings.txt}）。どれも M8-5・M8-8・M8-9・M9-3 で 0 にする式で、今ある読み手は上限として残し（増やさない。減ったら
 * 下げる）、表に無いファイル（新しいクラス）は 0 でなければならない。{@code -Dratchet.update=true} で表を今の数へ書き直す。
 * <ul>
 *   <li>{@link Guard#PHYSICAL_STYLE}: レイアウトがスタイルの物理の辺・寸法（{@code BoxGeomStyle} の余白・パディング・枠線・寸法・inset）と
 *       物理の事実（{@code StyleFacts} の {@code widthAuto}・{@code marginLeftAuto} ほか）を読む。論理の読み口 {@code LogicalBox} と、
 *       許した境界（横書きの速い道 {@code BoxGeometry}・アンカーの入口 {@code AnchorLogical}）の外では読まない</li>
 *   <li>{@link Guard#OVERFLOW_BYPASS}: {@code box.overflowX/Y} を直に読む（paint containment を {@code overflow: clip} へ正規化した
 *       {@code facts.overflowX/Y} を迂回する）。境界の内でも数える</li>
 *   <li>{@link Guard#PRIOR_WITHOUT_PSEUDO}: 前の断片を DOM の節の同一性だけで見つける（{@code f.box.node == box.node}）。同じ要素の
 *       {@code ::before}・{@code ::after}・{@code ::marker} の箱を取り違えるので、擬似要素の種類も照らす</li>
 *   <li>{@link Guard#CSS_STRING_PARSE}: レイアウトと描画が CSS の値を文字列から読み直す式（数の解析・分割・正規表現・語の照合・
 *       {@code CssSyntax}・{@code LengthResolver.compile}）。値は型付きの群で持つ（決定 DB）</li>
 *   <li>{@link Guard#DECLARATION_RETOKENIZE}: 宣言の前処理・展開・確かめの経路（M8-4 ①）が字句を読み直す式（{@code CssSyntax} の字句解析・
 *       {@code ParsedValue.parse}・宣言の値の書き戻し {@code valueText()}）。値は解析で読んだ {@code ParsedValue} のまま通す。残るのは
 *       字句しか無い入口（ホストが直に書いた表・{@code var()} を置き換えた値・{@code @supports} と CSSOM）だけ</li>
 * </ul>
 */
final class BoundaryGuards {
    private BoundaryGuards() {}

    static final String TABLE = "boundary-ceilings.txt";

    private static final String PHYS = "(?:(?:margin|padding|border)(?:Top|Right|Bottom|Left)(?:Width|Style|Color)?|width|height|minWidth|maxWidth"
            + "|minHeight|maxHeight|top|right|bottom|left)";
    private static final Pattern BOX_PHYS = Pattern.compile("\\.box\\." + PHYS + "\\b(?!\\s*\\()");
    private static final Pattern FACTS_PHYS = Pattern.compile("\\.facts\\.(?:definiteWidth|definiteHeight|widthAuto|heightAuto|widthPercent"
            + "|heightPercent|marginLeftAuto|marginRightAuto|autoMargin[TRBL])\\b");
    /** 局所の名前に {@code st.box} を受けた式（{@code var b = st.box;}）。その名前の物理の欄も数える。 */
    private static final Pattern BOX_LOCAL = Pattern.compile("(?:var|BoxGeomStyle)\\s+(\\w+)\\s*=\\s*[\\w.()]*\\.box\\s*;");
    private static final Pattern OVERFLOW = Pattern.compile("\\.box\\.overflow[XY]\\b");
    private static final Pattern PRIOR_NODE = Pattern.compile("\\.node\\s*==\\s*[\\w.\\[\\]()]*\\.node\\b");
    private static final Pattern PARSE = Pattern.compile("Float\\.parseFloat|Double\\.parseDouble|Integer\\.parseInt|\\.split\\(|Pattern\\.compile"
            + "|\\.matches\\(|\\.replaceAll\\(|\\.replace\\(\"|LengthResolver\\.compile|\\bCssSyntax\\.|\\.toLowerCase\\(|\\.startsWith\\(\""
            + "|\\.endsWith\\(\"|\\.equals\\(\"|\\.contains\\(\"|\\.indexOf\\(\"|equalsIgnoreCase\\(|\\.trim\\(\\)|\\.strip\\(\\)");

    private static final Pattern RETOKENIZE = Pattern.compile("\\bCssSyntax\\.(?:tokenize|parseComponentValues|parseDeclarationList|words)\\("
            + "|\\bParsedValue\\.parse\\(|\\.valueText\\(\\)");

    /** 宣言の前処理・展開・確かめの経路のファイル（{@link Guard#DECLARATION_RETOKENIZE}）。 */
    private static final List<String> DECLARATION_PATH = List.of("core/css/CompiledDeclarations.java", "core/css/Shorthands.java",
            "core/css/ShorthandExpanders.java", "core/css/ShorthandWords.java", "core/css/LayerShorthands.java",
            "core/css/AlignShorthands.java", "core/css/LogicalProperties.java", "core/css/DeclarationMemo.java", "core/css/CssParser.java",
            "core/css/InlineDeclarations.java", "core/css/PresentationalHints.java");

    enum Guard {
        PHYSICAL_STYLE("physical", List.of("core/layout"), Set.of("core/layout/fragment/LogicalBox.java",
                "core/layout/fragment/BoxGeometry.java", "core/layout/fragment/AnchorLogical.java")),
        OVERFLOW_BYPASS("overflow", List.of("core/layout", "core/box"), Set.of()),
        PRIOR_WITHOUT_PSEUDO("prior-node", List.of("core/layout", "core/box"), Set.of()),
        CSS_STRING_PARSE("css-parse", List.of("core/layout", "core/paint"), Set.of()),
        DECLARATION_RETOKENIZE("retokenize", DECLARATION_PATH, Set.of());

        final String key;
        final List<String> roots;
        final Set<String> allowed;

        Guard(String key, List<String> roots, Set<String> allowed) {
            this.key = key;
            this.roots = roots;
            this.allowed = allowed;
        }

        /** 1 つのファイルの本文（注釈と文字列の中身を除いた）の中の数。 */
        int count(String code) {
            return switch (this) {
                case PHYSICAL_STYLE -> {
                    int n = hits(BOX_PHYS, code) + hits(FACTS_PHYS, code);
                    Set<String> locals = new LinkedHashSet<>();
                    Matcher m = BOX_LOCAL.matcher(code);
                    while (m.find()) locals.add(m.group(1));
                    for (String l : locals) n += hits(Pattern.compile("\\b" + Pattern.quote(l) + "\\." + PHYS + "\\b(?!\\s*\\()"), code);
                    yield n;
                }
                case OVERFLOW_BYPASS -> hits(OVERFLOW, code);
                case PRIOR_WITHOUT_PSEUDO -> {
                    int n = 0;
                    for (String line : code.split("\\R")) if (PRIOR_NODE.matcher(line).find() && !line.contains("pseudo")) n++;
                    yield n;
                }
                case CSS_STRING_PARSE -> hits(PARSE, code);
                case DECLARATION_RETOKENIZE -> hits(RETOKENIZE, code);
            };
        }
    }

    private static int hits(Pattern p, String code) {
        int n = 0;
        Matcher m = p.matcher(code);
        while (m.find()) n++;
        return n;
    }

    /** {@code main}（{@code …/enderframelib}）の下の、番人の範囲のファイルごとの数（0 は除く。鍵は {@code main} からの相対パス）。 */
    static Map<String, Integer> measure(Guard g, Path main) throws IOException {
        Map<String, Integer> out = new TreeMap<>();
        for (String r : g.roots) {
            Path root = main.resolve(r);
            if (!Files.isDirectory(root) && !Files.isRegularFile(root)) continue;
            for (Path f : Files.isRegularFile(root) ? List.of(root) : RatchetSupport.javaFiles(root)) {
                String rel = RatchetSupport.rel(main, f);
                if (g.allowed.contains(rel)) continue;
                int n = g.count(RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false));
                if (n > 0) out.put(rel, n);
            }
        }
        return out;
    }

    /** 表の上限と今の数を比べた違反（増えた・表に無いファイル・減ったのに上限を下げていない）。 */
    static List<String> check(Guard g, Map<String, Integer> now, Map<String, Integer> ceilings) {
        List<String> bad = new ArrayList<>();
        Set<String> files = new LinkedHashSet<>(now.keySet());
        files.addAll(ceilings.keySet());
        for (String f : files) {
            int n = now.getOrDefault(f, 0), c = ceilings.getOrDefault(f, 0);
            if (n > c) bad.add(f + ": " + n + " 件（上限 " + c + "）— 新しい読み手を足さない");
            else if (n < c) bad.add(f + ": " + n + " 件に減った（上限 " + c + " を下げる。-Dratchet.update=true）");
        }
        return bad;
    }

    /** 表の 1 つの番人の上限（{@code 番人/ファイル | 上限}）。 */
    static Map<String, Integer> ceilings(Guard g) throws IOException {
        Map<String, Integer> out = new TreeMap<>();
        for (var e : RatchetSupport.read(RatchetSupport.table(TABLE), 2).entrySet()) {
            String k = e.getKey();
            if (k.startsWith(g.key + "/")) out.put(k.substring(g.key.length() + 1), Integer.parseInt(e.getValue()[0]));
        }
        return out;
    }

    /** 全ての番人の今の数で表を書き直す（{@code -Dratchet.update=true}）。 */
    static void update(Path main) throws IOException {
        List<String> rows = new ArrayList<>();
        for (Guard g : Guard.values()) for (var e : measure(g, main).entrySet()) rows.add(g.key + "/" + e.getKey() + " | " + e.getValue());
        RatchetSupport.write(RatchetSupport.table(TABLE), "# BoundaryGuards の上限（M8-3。形式: 番人/ファイル | 上限）。増やさない。0 にしたら行を消す\n"
                + "# physical: レイアウトの物理のスタイルの読み（M8-5 で 0）・overflow: box.overflowX/Y の直読み（M8-5 で 0）\n"
                + "# prior-node: 擬似要素を照らさない前の断片の照合（M8-5 で 0）・css-parse: レイアウトと描画の CSS の文字列の読み直し（M8-5・M8-8・M8-9・M9-3 で 0）\n"
                + "# retokenize: 宣言の前処理・展開・確かめの経路の字句の読み直し（M8-4 ①。残りは字句しか無い入口と、規則を読む CssParser の構文の段）", rows);
    }
}

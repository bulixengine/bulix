package io.github.bulixengine.cssgen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@link PropertySpecs} から CSS プロパティの知識の生成物を書く（BX-316。計画書 §1.3 決定 CQ）。{@code :core:generateCssSources} が
 * {@code compileJava} の前に走らせ、出力は {@code core/build/generated/sources/css/java/main}（本体のソースの集合に足す）。
 *
 * <p>引数: 出力の根、エンジンのキーワードの列挙のソースのディレクトリ（{@code core/src/main/java/.../core/css/model}）。</p>
 *
 * <p>宣言の食い違い（展開の順に無い展開器つきのショートハンド・知らない初期値のキーワードなど）はここで止める。生成物は 1 ファイル
 * 1,000 行までで、超えるなら群を分ける（計画書 §5 の 1,000 行超クラス 0）。</p>
 */
public final class CssSourceGen {
    private CssSourceGen() {}

    static final int MAX_LINES = 1000;

    public static void main(String[] args) throws IOException {
        Path out = Path.of(args[0]);
        EnumSources enums = new EnumSources(Path.of(args[1]));
        List<PropertySpec> specs = PropertySpecs.all();
        deriveKeywordGrammars(specs, enums);
        check(specs, enums);

        Map<String, String> core = new LinkedHashMap<>();
        RegistryGen.generate(specs, core);
        StyleGroupGen.generate(specs, core);
        Map<String, String> api = new LinkedHashMap<>();
        TypedApiGen.generate(specs, enums, api);

        checkLines(core);
        checkLines(api);
        for (Map.Entry<String, String> e : core.entrySet()) write(out, CssLeaves.packageOf(e.getKey()), Map.of(e.getKey(), e.getValue()));
        write(out, TypedApiGen.PKG, api);
        System.out.println("CSS プロパティ " + specs.size() + " 件から " + (core.size() + api.size()) + " ファイルを生成した");
    }

    /**
     * エンジンの列挙だけを値に取るプロパティで文法を書いていないものは、列挙の値の選択（{@code a | b | c}）を文法にする（BX-317B）。
     * 文法がエンジンの読める値と食い違わない（ショートハンドの文法が {@code <'prop'>} で参照しても読めない値を通さない）。
     */
    static void deriveKeywordGrammars(List<PropertySpec> specs, EnumSources enums) {
        for (PropertySpec p : specs) {
            if (p.syntax == null && p.engineEnum != null) p.syntax = String.join(" | ", enums.cssValues(p.engineEnum));
        }
    }

    /** 宣言どうしの整合（生成したソースのコンパイルでは分からないもの）。 */
    static void check(List<PropertySpec> specs, EnumSources enums) {
        List<String> bad = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (PropertySpec p : specs) names.add(p.name);
        Set<String> ordered = new HashSet<>(PropertySpecs.EXPANSION_ORDER);
        if (ordered.size() != PropertySpecs.EXPANSION_ORDER.size()) bad.add("展開の順に重複がある");
        for (PropertySpec p : specs) {
            if (p.isShorthand() && p.expander != null && !ordered.contains(p.name)) {
                bad.add(p.name + ": 展開器を持つのに展開の順に無い（宣言ごと捨てられる）");
            }
            if (p.engineEnum != null && p.initial != null && !enums.cssValues(p.engineEnum).contains(p.initial)) {
                bad.add(p.name + ": 初期値 " + p.initial + " が " + p.engineEnum + " に無い");
            }
            if (p.engineEnum != null && p.apiEnum != null && !enums.cssValues(p.engineEnum).containsAll(p.apiKeywords)) {
                bad.add(p.name + ": 公開の列挙 " + p.apiEnum + " がエンジンの列挙 " + p.engineEnum + " に無い値を持つ（公開の列挙はプロパティの文法で絞った部分集合）");
            }
            if (p.engineEnum != null && p.animatable) bad.add(p.name + ": キーワードだけのプロパティは補間しない");
            if (p.syntax == null) bad.add(p.name + ": 値の文法（.syntax）が無い（解析のときに値を確かめられない）");
            if (p.channel != null && (!p.animatable || p.isShorthand() || p.logicalRange)) {
                bad.add(p.name + ": 描画のチャネルは補間する物理のロングハンドだけが持つ");
            }
        }
        boolean inLogical = false;
        for (PropertySpec p : specs) {
            if (inLogical && !p.logicalRange) bad.add(p.name + ": 論理プロパティの添字の範囲（登録の末尾）の後に物理のプロパティがある");
            inLogical |= p.logicalRange;
            if (p.logicalRange && !p.isShorthand() && p.logical == null) bad.add(p.name + ": 論理のロングハンドに物理への写像が無い");
            if (p.logical != null && !p.logicalRange) bad.add(p.name + ": 写像を持つのに論理の範囲の外");
            if (p.logicalRange && p.isShorthand() && p.expander == null) bad.add(p.name + ": 論理のショートハンドに展開器が無い");
        }
        for (String n : PropertySpecs.EXPANSION_ORDER) {
            if (!names.contains(n)) bad.add("展開の順の " + n + " が宣言に無い");
        }
        if (!bad.isEmpty()) throw new IllegalStateException("CSS プロパティの宣言の誤り:\n  " + String.join("\n  ", bad));
    }

    /** 生成物はどれも {@link #MAX_LINES} 行まで（超えるなら群・部品を分ける）。 */
    static void checkLines(Map<String, String> files) {
        for (var e : files.entrySet()) {
            long lines = e.getValue().lines().count();
            if (lines > MAX_LINES) {
                throw new IllegalStateException(e.getKey() + ".java が " + lines + " 行（生成物も " + MAX_LINES + " 行まで。群を分ける）");
            }
        }
    }

    private static void write(Path root, String pkg, Map<String, String> files) throws IOException {
        Path dir = root.resolve(pkg.replace('.', '/'));
        Files.createDirectories(dir);
        for (var e : files.entrySet()) Files.writeString(dir.resolve(e.getKey() + ".java"), e.getValue(), StandardCharsets.UTF_8);
    }
}

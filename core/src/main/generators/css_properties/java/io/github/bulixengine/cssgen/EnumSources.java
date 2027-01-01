package io.github.bulixengine.cssgen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * エンジンのキーワードの列挙（{@code core.l2_document.css.keyword_types}）の定数を、ソースから読む。列挙は振る舞い（{@code Overflow#clips} など）を持つので
 * 手書きのまま残し、公開 API の列挙（{@code api.ui.css.Keyword}）はその定数から作る（値の出所を 1 つにする）。読めた定数が実際の
 * 列挙と同じことは {@code TypedCssCoverageTest#keywordEnumsMatchTheEngineEnums} が実行時に確かめる。
 */
final class EnumSources {

    private final Path modelDir;
    private final Map<String, List<String>> cache = new HashMap<>();

    EnumSources(Path modelDir) {
        this.modelDir = modelDir;
    }

    /** {@code CssKeywords.Clear} や {@code BorderStyle} の単純名（公開 API の列挙名）。 */
    static String simpleName(String engineEnum) {
        return engineEnum.substring(engineEnum.lastIndexOf('.') + 1);
    }

    /** 列挙の値の CSS の書き方（定数名を小文字にして {@code _} を {@code -} にしたもの。宣言の順）。 */
    List<String> cssValues(String engineEnum) {
        return cache.computeIfAbsent(engineEnum, this::read);
    }

    private List<String> read(String engineEnum) {
        String file = engineEnum.contains(".") ? engineEnum.substring(0, engineEnum.indexOf('.')) : engineEnum;
        String src;
        try {
            src = Files.readString(modelDir.resolve(file + ".java"), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(engineEnum + " のソースが読めない", e);
        }
        src = src.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\\n]*", " ");
        Matcher m = Pattern.compile("\\benum\\s+" + Pattern.quote(simpleName(engineEnum)) + "\\b[^{]*\\{").matcher(src);
        if (!m.find()) throw new IllegalStateException(engineEnum + " の列挙が " + file + ".java に無い");
        int start = m.end();
        int end = start;
        while (end < src.length() && src.charAt(end) != ';' && src.charAt(end) != '}') end++;
        List<String> out = new ArrayList<>();
        for (String c : src.substring(start, end).split(",")) {
            String name = c.trim();
            int paren = name.indexOf('(');
            if (paren >= 0) name = name.substring(0, paren).trim();
            if (name.isEmpty()) continue;
            if (!name.matches("[A-Z][A-Z0-9_]*")) throw new IllegalStateException(engineEnum + " の定数が読めない: " + name);
            // CssKeywords#cssText と同じ規則（__ は空白。first baseline・last baseline も 2 語）
            String css = name.toLowerCase(Locale.ROOT).replace("__", " ").replace('_', '-');
            out.add(css.equals("first-baseline") || css.equals("last-baseline") ? css.replace('-', ' ') : css);
        }
        if (out.isEmpty()) throw new IllegalStateException(engineEnum + " に定数が無い");
        return List.copyOf(out);
    }
}

package io.github.bulixengine.core.l1_base.text.font;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 要素の言語（BCP 47）から総称ファミリの候補と代替書体の順を決める不変の表（BX-361H）。
 *
 * <p>日本語・簡体字中国語・繁体字中国語・韓国語とそれ以外（既定）を分け、{@link SystemFonts} の書体解決の鍵に載せる。
 * 可変の static 状態を持たない。{@link ScriptLang#JAPANESE} と {@link ScriptLang#DEFAULT} の候補・順は従来の {@link SystemFonts}
 * と一致させる。</p>
 */
final class FontLocales {
    private FontLocales() {}

    /** 総称ファミリと代替書体の並びを分ける書字圏の言語区分。 */
    enum ScriptLang {
        DEFAULT, JAPANESE, ZH_HANS, ZH_HANT, KOREAN
    }

    /** BCP 47 言語タグ文字列を {@code Locale} に直す。未指定（null）は {@code defaultLocale}、空文字は {@code Locale#ROOT}（不明）。 */
    static Locale parse(String language, Locale defaultLocale) {
        if (language == null) return defaultLocale;
        if (language.isEmpty()) return Locale.ROOT;
        return Locale.forLanguageTag(language);
    }

    /**
     * 要素の言語 {@code language} に対する書字圏の言語区分（BX-361H）。
     * CJK（{@code ja}・{@code zh-Hans}・{@code zh-Hant}・{@code ko}）は明示された書字圏へ切り替え、
     * 非 CJK（{@code en} など）や不明（{@code ""}）・未指定（{@code null}）はホストの既定（{@code hostDefault}。Chrome の {@code Zyyy} と同じ）を保つ。
     */
    static ScriptLang resolveScriptLang(String language, ScriptLang hostDefault) {
        if (language == null || language.isEmpty()) return hostDefault;
        ScriptLang explicit = of(Locale.forLanguageTag(language));
        return explicit != ScriptLang.DEFAULT ? explicit : hostDefault;
    }

    /** {@code Locale} の書字圏の言語区分。null・非 CJK は {@link ScriptLang#DEFAULT}。 */
    static ScriptLang of(Locale locale) {
        if (locale == null) return ScriptLang.DEFAULT;
        return switch (locale.getLanguage()) {
            case "ja" -> ScriptLang.JAPANESE;
            case "ko" -> ScriptLang.KOREAN;
            case "zh" -> {
                String script = locale.getScript(), country = locale.getCountry();
                if ("Hans".equals(script)) yield ScriptLang.ZH_HANS;
                if ("Hant".equals(script) || "TW".equals(country) || "HK".equals(country) || "MO".equals(country)) {
                    yield ScriptLang.ZH_HANT;
                }
                yield ScriptLang.ZH_HANS;
            }
            default -> ScriptLang.DEFAULT;
        };
    }

    // ---- 総称ファミリの候補（不変） ----

    private static final List<String> SANS_TAIL = List.of("Helvetica", "Liberation Sans", "DejaVu Sans", "Noto Sans");
    private static final List<String> SERIF_TAIL = List.of("Times", "Liberation Serif", "DejaVu Serif", "Noto Serif");
    private static final List<String> MONO_TAIL = List.of("Courier New", "Menlo", "Liberation Mono", "DejaVu Sans Mono", "Noto Sans Mono");
    private static final List<String> SYSTEM_TAIL = List.of("Segoe UI", "Helvetica Neue", "Cantarell", "Ubuntu", "Noto Sans");

    private static final Map<String, List<String>> JAPANESE = Map.of(
            SystemFonts.STANDARD, join(List.of("Noto Sans JP", "Meiryo", "Yu Gothic", "MS PGothic", "Hiragino Sans"), SANS_TAIL),
            "sans-serif", join(List.of("Noto Sans JP", "Meiryo", "Yu Gothic", "MS PGothic", "Hiragino Sans"), SANS_TAIL),
            "serif", join(List.of("Noto Serif JP", "Yu Mincho", "MS PMincho", "Hiragino Mincho ProN"), SERIF_TAIL),
            "monospace", join(List.of("BIZ UDGothic", "MS Gothic", "Osaka-Mono"), MONO_TAIL),
            "system-ui", join(List.of("Yu Gothic UI", "Meiryo UI"), SYSTEM_TAIL));

    private static final Map<String, List<String>> ZH_HANS = Map.of(
            SystemFonts.STANDARD, join(List.of("Noto Sans SC", "Microsoft YaHei", "SimHei", "PingFang SC", "Noto Sans CJK SC"), SANS_TAIL),
            "sans-serif", join(List.of("Noto Sans SC", "Microsoft YaHei", "SimHei", "PingFang SC", "Noto Sans CJK SC"), SANS_TAIL),
            "serif", join(List.of("Noto Serif SC", "SimSun", "Songti SC", "Noto Serif CJK SC"), SERIF_TAIL),
            "monospace", join(List.of("NSimSun", "SimSun", "Noto Sans Mono CJK SC"), MONO_TAIL),
            "system-ui", join(List.of("Microsoft YaHei UI", "Microsoft YaHei", "PingFang SC"), SYSTEM_TAIL));

    private static final Map<String, List<String>> ZH_HANT = Map.of(
            SystemFonts.STANDARD, join(List.of("Noto Sans TC", "Microsoft JhengHei", "PMingLiU", "PingFang TC", "Noto Sans CJK TC"), SANS_TAIL),
            "sans-serif", join(List.of("Noto Sans TC", "Microsoft JhengHei", "PMingLiU", "PingFang TC", "Noto Sans CJK TC"), SANS_TAIL),
            "serif", join(List.of("Noto Serif TC", "PMingLiU", "MingLiU", "Songti TC", "Noto Serif CJK TC"), SERIF_TAIL),
            "monospace", join(List.of("MingLiU", "Microsoft JhengHei", "Noto Sans Mono CJK TC"), MONO_TAIL),
            "system-ui", join(List.of("Microsoft JhengHei UI", "Microsoft JhengHei", "PingFang TC"), SYSTEM_TAIL));

    private static final Map<String, List<String>> KOREAN = Map.of(
            SystemFonts.STANDARD, join(List.of("Noto Sans KR", "Malgun Gothic", "Apple SD Gothic Neo", "Dotum", "Noto Sans CJK KR"), SANS_TAIL),
            "sans-serif", join(List.of("Noto Sans KR", "Malgun Gothic", "Apple SD Gothic Neo", "Dotum", "Noto Sans CJK KR"), SANS_TAIL),
            "serif", join(List.of("Noto Serif KR", "Batang", "AppleMyungjo", "Noto Serif CJK KR"), SERIF_TAIL),
            "monospace", join(List.of("GulimChe", "DotumChe", "Noto Sans Mono CJK KR"), MONO_TAIL),
            "system-ui", join(List.of("Malgun Gothic", "Apple SD Gothic Neo"), SYSTEM_TAIL));

    private static final Map<String, List<String>> DEFAULT = Map.of(
            SystemFonts.STANDARD, join(List.of("Times New Roman"), SERIF_TAIL),
            "sans-serif", join(List.of("Arial"), SANS_TAIL),
            "serif", join(List.of("Times New Roman"), SERIF_TAIL),
            "monospace", join(List.of("Consolas"), MONO_TAIL),
            "system-ui", join(List.of("Segoe UI"), SYSTEM_TAIL));

    private static final Map<String, List<String>> COMMON = Map.of(
            "cursive", List.of("Comic Sans MS", "Apple Chancery", "URW Chancery L"),
            "fantasy", List.of("Impact", "Papyrus"),
            "emoji", List.of("Segoe UI Emoji", "Apple Color Emoji", "Noto Color Emoji", "Noto Emoji"),
            "math", List.of("Cambria Math", "STIX Two Math", "Latin Modern Math"),
            "fangsong", List.of("FangSong", "STFangsong"));

    // ---- 代替書体グループ ----

    private static final List<String> JAPANESE_FALLBACK = List.of(
            "Noto Sans JP", "Meiryo", "Yu Gothic", "MS Gothic", "Hiragino Sans", "Noto Sans CJK JP");
    private static final List<String> ZH_HANS_FALLBACK = List.of(
            "Noto Sans SC", "Microsoft YaHei", "SimHei", "PingFang SC", "Noto Sans CJK SC");
    private static final List<String> ZH_HANT_FALLBACK = List.of(
            "Noto Sans TC", "Microsoft JhengHei", "PMingLiU", "PingFang TC", "Noto Sans CJK TC");
    private static final List<String> KOREAN_FALLBACK = List.of(
            "Noto Sans KR", "Malgun Gothic", "Apple SD Gothic Neo", "Dotum", "Noto Sans CJK KR");

    /** 記号・他の言語の字の代替。字形を持つものを順に試す。 */
    private static final List<String> COMMON_FALLBACK = List.of(
            "Segoe UI Symbol", "Segoe UI Emoji", "Segoe UI", "Microsoft YaHei", "Microsoft JhengHei", "Malgun Gothic",
            "Nirmala UI", "Leelawadee UI", "Ebrima", "Gadugi", "Segoe UI Historic", "Arial Unicode MS",
            "Noto Sans", "Noto Sans Symbols", "Noto Sans Symbols 2", "DejaVu Sans", "Apple Symbols", "Arial");

    /** 総称ファミリ（または {@link SystemFonts#STANDARD}）の候補。知らない名前は空。 */
    static List<String> genericCandidates(ScriptLang lang, String generic) {
        String key = switch (generic) {
            case "ui-sans-serif" -> "sans-serif";
            case "ui-serif" -> "serif";
            case "ui-monospace" -> "monospace";
            case "ui-rounded" -> "system-ui";
            default -> generic;
        };
        Map<String, List<String>> table = switch (lang) {
            case JAPANESE -> JAPANESE;
            case ZH_HANS -> ZH_HANS;
            case ZH_HANT -> ZH_HANT;
            case KOREAN -> KOREAN;
            case DEFAULT -> DEFAULT;
        };
        List<String> byLocale = table.get(key);
        if (byLocale != null) return byLocale;
        return COMMON.getOrDefault(key, List.of());
    }

    /** 言語区分 {@code lang} に応じた代替書体グループの並び。 */
    static List<List<String>> fallbackGroups(ScriptLang lang) {
        List<List<String>> groups = new ArrayList<>();
        switch (lang) {
            case JAPANESE -> groups.add(JAPANESE_FALLBACK);
            case ZH_HANS -> groups.add(ZH_HANS_FALLBACK);
            case ZH_HANT -> groups.add(ZH_HANT_FALLBACK);
            case KOREAN -> groups.add(KOREAN_FALLBACK);
            case DEFAULT -> { }
        }
        for (String f : COMMON_FALLBACK) groups.add(List.of(f));
        if (lang == ScriptLang.DEFAULT) groups.add(JAPANESE_FALLBACK);
        return groups;
    }

    private static List<String> join(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a);
        for (String s : b) if (!out.contains(s)) out.add(s);
        return List.copyOf(out);
    }
}

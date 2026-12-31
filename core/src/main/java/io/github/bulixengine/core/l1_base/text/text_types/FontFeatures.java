package io.github.bulixengine.core.l1_base.text.text_types;

/**
 * 成形に掛ける OpenType の機能の鍵（BX-308 ③）: {@code "tag=値,..."} を札の順に並べた文字列（{@link FontStyle#features}。既定なら null）。
 * CSS の {@code font-variant}・{@code font-variant-ligatures}・{@code font-feature-settings}・{@code font-kerning} から作る。
 */
public final class FontFeatures {
    private FontFeatures() {
    }

    /** {@code font-variant-ligatures} の語 1 つ（CSS Fonts 4 §6.4）。合字の語でなければ false。 */
    private static boolean ligatures(String w, java.util.Map<String, Object> out) {
        switch (w) {
            case "none" -> { for (String t : new String[]{"liga", "clig", "dlig", "hlig", "calt"}) out.put(t, 0); }
            case "common-ligatures" -> { out.put("liga", 1); out.put("clig", 1); }
            case "no-common-ligatures" -> { out.put("liga", 0); out.put("clig", 0); }
            case "discretionary-ligatures" -> out.put("dlig", 1);
            case "no-discretionary-ligatures" -> out.put("dlig", 0);
            case "historical-ligatures" -> out.put("hlig", 1);
            case "no-historical-ligatures" -> out.put("hlig", 0);
            case "contextual" -> out.put("calt", 1);
            case "no-contextual" -> out.put("calt", 0);
            default -> { return false; }
        }
        return true;
    }

    /**
     * {@code font-variant} の大文字・数字・東アジア・異体字の語と OpenType の機能（CSS Fonts 4 §6.5〜§6.10。位置 sub・super は
     * 合成で描くので機能にしない）。
     */
    private static final java.util.Map<String, String[]> VARIANT = java.util.Map.ofEntries(
            java.util.Map.entry("small-caps", new String[]{"smcp"}), java.util.Map.entry("all-small-caps", new String[]{"c2sc", "smcp"}),
            java.util.Map.entry("petite-caps", new String[]{"pcap"}), java.util.Map.entry("all-petite-caps", new String[]{"c2pc", "pcap"}),
            java.util.Map.entry("unicase", new String[]{"unic"}), java.util.Map.entry("titling-caps", new String[]{"titl"}),
            java.util.Map.entry("historical-forms", new String[]{"hist"}),
            java.util.Map.entry("lining-nums", new String[]{"lnum"}), java.util.Map.entry("oldstyle-nums", new String[]{"onum"}),
            java.util.Map.entry("proportional-nums", new String[]{"pnum"}), java.util.Map.entry("tabular-nums", new String[]{"tnum"}),
            java.util.Map.entry("diagonal-fractions", new String[]{"frac"}), java.util.Map.entry("stacked-fractions", new String[]{"afrc"}),
            java.util.Map.entry("ordinal", new String[]{"ordn"}), java.util.Map.entry("slashed-zero", new String[]{"zero"}),
            java.util.Map.entry("jis78", new String[]{"jp78"}), java.util.Map.entry("jis83", new String[]{"jp83"}),
            java.util.Map.entry("jis90", new String[]{"jp90"}), java.util.Map.entry("jis04", new String[]{"jp04"}),
            java.util.Map.entry("simplified", new String[]{"smpl"}), java.util.Map.entry("traditional", new String[]{"trad"}),
            java.util.Map.entry("full-width", new String[]{"fwid"}), java.util.Map.entry("proportional-width", new String[]{"pwid"}),
            java.util.Map.entry("ruby", new String[]{"ruby"}));

    /**
     * {@code font-variant} の成分（{@code FontVariant#parts}）・{@code font-variant-ligatures}・{@code font-feature-settings}（この順に後が
     * 勝つ。CSS Fonts 4 §7.2）と {@code font-kerning: none}
     * （{@code kern=0}）を、札の順に並べた {@code "tag=値,..."} にする（成形の鍵。既定なら null）。解けない項目は捨てる。
     */
    public static String of(java.util.List<String> variant, String variantLigatures, String featureSettings, boolean noKerning) {
        return of(variant, variantLigatures, featureSettings, noKerning, null);
    }

    /**
     * {@link #of(java.util.List, String, String, boolean)} に {@code font-language-override}（{@code <string>}。OpenType の言語の札を
     * 4 字に空白で詰めて {@code "}{@value #LANGUAGE}{@code =TRK "} として持つ。CSS Fonts 4 §6.13）を足したもの。
     */
    public static String of(java.util.List<String> variant, String variantLigatures, String featureSettings, boolean noKerning,
                            String languageOverride) {
        // 要素ごとに継承する群を作るたびに呼ぶので、全部が既定なら何も作らずに返す
        if (!noKerning && isNormal(variantLigatures) && isNormal(featureSettings) && isNormal(languageOverride)
                && (variant == null || variant.size() == 1 && "normal".equals(variant.get(0)))) return null;
        java.util.TreeMap<String, Object> out = new java.util.TreeMap<>();
        if (noKerning) out.put("kern", 0);
        String lang = languageTag(languageOverride);
        if (lang != null) out.put(LANGUAGE, lang);
        if (variant != null) {
            for (String w : variant) {
                if (ligatures(w, out)) continue;
                String[] tags = VARIANT.get(w);
                if (tags != null) for (String t : tags) out.put(t, 1);
            }
        }
        if (variantLigatures != null) {
            for (String w : variantLigatures.trim().toLowerCase(java.util.Locale.ROOT).split("\\s+")) ligatures(w, out);
        }
        if (featureSettings != null && !featureSettings.isBlank() && !featureSettings.trim().equalsIgnoreCase("normal")) {
            for (String item : featureSettings.split(",")) {
                String v = item.trim();
                if (v.length() < 6 || (v.charAt(0) != '"' && v.charAt(0) != '\'') || v.charAt(5) != v.charAt(0)) continue;
                String tag = v.substring(1, 5);
                boolean printable = true;
                for (int i = 0; i < 4; i++) printable &= tag.charAt(i) >= 0x20 && tag.charAt(i) <= 0x7E;
                if (!printable) continue;
                String rest = v.substring(6).trim();
                int value;
                if (rest.isEmpty() || rest.equalsIgnoreCase("on")) value = 1;
                else if (rest.equalsIgnoreCase("off")) value = 0;
                else {
                    try {
                        value = Integer.parseInt(rest);
                    } catch (NumberFormatException e) {
                        continue;
                    }
                    if (value < 0) continue;
                }
                out.put(tag, value);
            }
        }
        if (out.isEmpty()) return null;
        StringBuilder b = new StringBuilder();
        for (var e : out.entrySet()) {
            if (b.length() > 0) b.append(',');
            b.append(e.getKey()).append('=').append(e.getValue());
        }
        return b.toString();
    }

    private static boolean isNormal(String value) {
        return value == null || value.equalsIgnoreCase("normal");
    }

    /** 言語の札を置く項目の名前（OpenType の機能の札に無い字 {@code @} で始める）。 */
    public static final String LANGUAGE = "@lng";

    /** {@code font-language-override} の値（{@code normal} か引用符つきの文字列）から OpenType の言語の札（1〜4 字を空白で 4 字に）。 */
    private static String languageTag(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.length() < 3 || (v.charAt(0) != '"' && v.charAt(0) != '\'') || v.charAt(v.length() - 1) != v.charAt(0)) return null;
        String tag = v.substring(1, v.length() - 1);
        if (tag.isEmpty() || tag.length() > 4 || tag.indexOf(',') >= 0 || tag.indexOf('=') >= 0) return null;
        for (int i = 0; i < tag.length(); i++) if (tag.charAt(i) < 0x20 || tag.charAt(i) > 0x7E) return null;
        return (tag + "    ").substring(0, 4);
    }

    /**
     * 言語環境 {@code locale} の OpenType の言語の札（4 字。{@link #LANGUAGE} の値。地域で字形の違う言語〔中国語・セルビア語ほか〕と、
     * 字形の置き換えを言語で変える主な言語だけ。HarfBuzz の BCP 47 からの写しと同じ札）。対応の無い言語・null は null。
     */
    public static String languageTagOf(java.util.Locale locale) {
        if (locale == null) return null;
        String lang = locale.getLanguage(), script = locale.getScript(), country = locale.getCountry();
        return switch (lang) {
            case "ja" -> "JAN ";
            case "ko" -> "KOR ";
            case "zh" -> "Hans".equals(script) ? "ZHS "
                    : "HK".equals(country) ? "ZHH "
                    : "Hant".equals(script) || "TW".equals(country) || "MO".equals(country) ? "ZHT " : "ZHS ";
            case "tr" -> "TRK ";
            case "az" -> "AZE ";
            case "nl" -> "NLD ";
            case "ro" -> "ROM ";
            case "pl" -> "PLK ";
            case "sr" -> "SRB ";
            case "mk" -> "MKD ";
            case "bg" -> "BGR ";
            case "ru" -> "RUS ";
            case "uk" -> "UKR ";
            case "vi" -> "VIT ";
            default -> null;
        };
    }

    /** BCP 47 言語タグ文字列（{@code null}・空文字は null）から OpenType の言語の札（4 字）を得る（BX-361H）。 */
    public static String languageTagOf(String language) {
        if (language == null || language.isEmpty()) return null;
        return languageTagOf(java.util.Locale.forLanguageTag(language));
    }

    /** 縦書きで正立させる字の機能（{@code vert}。CSS Writing Modes 4 §5.1。{@code vrt2} は横倒しの字形を含むので掛けない）を足した {@link FontStyle#features} の値。 */
    public static String vertical(String features) {
        java.util.TreeMap<String, String> out = new java.util.TreeMap<>();
        if (features != null) {
            for (String item : features.split(",")) {
                int eq = item.indexOf('=');
                if (eq > 0) out.put(item.substring(0, eq), item.substring(eq + 1));
            }
        }
        out.putIfAbsent("vert", "1");
        StringBuilder b = new StringBuilder();
        for (var e : out.entrySet()) {
            if (b.length() > 0) b.append(',');
            b.append(e.getKey()).append('=').append(e.getValue());
        }
        return b.toString();
    }

    /** {@code features}（{@link #of} の値。null 可）が項目 {@code item}（{@code "tag=値"}）を持つ。 */
    public static boolean has(String features, String item) {
        if (features == null) return false;
        int at = features.indexOf(item);
        return at >= 0 && (at == 0 || features.charAt(at - 1) == ',')
                && (at + item.length() == features.length() || features.charAt(at + item.length()) == ',');
    }
}

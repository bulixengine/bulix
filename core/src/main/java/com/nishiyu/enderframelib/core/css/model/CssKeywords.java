package com.nishiyu.enderframelib.core.css.model;


import com.nishiyu.enderframelib.core.text.model.*;

import java.util.Locale;

/**
 * 算出スタイルでキーワードを値に持つプロパティの、解決後の値を表す型。
 *
 * enum の定数名は CSS のキーワードを大文字にして {@code -} を {@code _} にしたもの（{@code flex-start} は
 * {@code FLEX_START}）。
 */
public final class CssKeywords {

    private CssKeywords() {}

    /** CSS のキーワード 1 つ。 */
    public interface Keyword {
        /** CSS の書き方（小文字、{@code -} 区切り）。列挙型ごとに 1 回だけ作る。 */
        default String cssName() {
            Enum<?> e = (Enum<?>) this;
            return CSS_NAMES.get(e.getDeclaringClass())[e.ordinal()];
        }
    }

    /** 型ごとの、定数の序数 → CSS の書き方の表。 */
    private static final ClassValue<String[]> CSS_NAMES = new ClassValue<>() {
        @Override
        protected String[] computeValue(Class<?> type) {
            Object[] constants = type.getEnumConstants();
            String[] names = new String[constants.length];
            for (int i = 0; i < names.length; i++) {
                names[i] = cssText(((Enum<?>) constants[i]).name());
            }
            return names;
        }
    };

    /**
     * 定数名の CSS の書き方: 小文字にして {@code __} を空白、{@code _} を {@code -} にする（{@code COLUMN__DENSE} は {@code column dense}）。
     * {@code FIRST_BASELINE}・{@code LAST_BASELINE} も 2 語の値 {@code first baseline}・{@code last baseline}（CSS Box Alignment 3 §9.3。
     * 生成器 {@code EnumSources} も同じ規則）。
     */
    public static String cssText(String constant) {
        String css = constant.toLowerCase(Locale.ROOT).replace("__", " ").replace('_', '-');
        return css.equals("first-baseline") || css.equals("last-baseline") ? css.replace('-', ' ') : css;
    }

    /** 型ごとの「CSS の書き方（小文字・{@code -} 区切り）→ 定数」の表。型ごとに 1 回だけ作る（読み取り専用）。 */
    private static final ClassValue<java.util.Map<String, Enum<?>>> BY_CSS_NAME = new ClassValue<>() {
        @Override
        protected java.util.Map<String, Enum<?>> computeValue(Class<?> type) {
            java.util.Map<String, Enum<?>> m = new java.util.HashMap<>();
            for (Object c : type.getEnumConstants()) {
                Enum<?> e = (Enum<?>) c;
                m.put(cssText(e.name()), e);
            }
            return java.util.Collections.unmodifiableMap(m);
        }
    };

    /** 値の文字列を {@code type} の定数にする。前後の空白と大文字小文字は無視する。知らない値は null。 */
    @SuppressWarnings("unchecked")
    public static <E extends Enum<E> & Keyword> E parse(Class<E> type, String value) {
        if (value == null) return null;
        // 近道: すでに「小文字・英数字・区切りは単独の -」だけの普通の書き方なら、表を引くだけ（確保なし）。
        // 当たらなければ、空白・大文字・safe/unsafe などを含む書き方かもしれないので、従来の正規化で調べ直す
        if (isPlainKeyword(value)) {
            Enum<?> hit = BY_CSS_NAME.get(type).get(value);
            if (hit != null) return (E) hit;
        }
        return parseNormalized(type, value);
    }

    /** 小文字の英数字と、単独の {@code -}（先頭・末尾・連続でない）だけか。 */
    private static boolean isPlainKeyword(String v) {
        int n = v.length();
        if (n == 0) return false;
        char prev = '-';
        for (int i = 0; i < n; i++) {
            char c = v.charAt(i);
            boolean alnum = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
            if (c == '-') {
                if (prev == '-') return false; // 先頭か連続
            } else if (!alnum) {
                return false;
            }
            prev = c;
        }
        return prev != '-';
    }

    private static <E extends Enum<E> & Keyword> E parseNormalized(Class<E> type, String value) {
        String text = value.trim().toLowerCase(Locale.ROOT);
        // 揃えの safe / unsafe は位置の扱いの違いで、レイアウトは区別しない（safe center は center）
        if (text.startsWith("safe ")) text = text.substring(5).trim();
        else if (text.startsWith("unsafe ")) text = text.substring(7).trim();
        // flow-start / flow-end は流れの向きの始めと終わり（揃えの軸では start / end と同じ。CSS Box Alignment 3 §4.2）
        if (text.equals("flow-start") || text.equals("flow-end")) text = text.substring(5);
        text = PropertyKeywords.canonical(type, String.join(" ", text.split("\\s+")));
        java.util.Map<String, Enum<?>> names = BY_CSS_NAME.get(type);
        Enum<?> hit = names.get(text);
        int space = text.indexOf(' ');
        if (hit == null && space > 0 && text.indexOf(' ', space + 1) < 0) {
            // 2 語は順不同（justify-items: right legacy は legacy right、object-fit: scale-down cover は cover scale-down）
            hit = names.get(PropertyKeywords.canonical(type, text.substring(space + 1) + " " + text.substring(0, space)));
        }
        return (E) hit;
    }

    /** {@code float}。 */
    public enum FloatSide implements Keyword { NONE, LEFT, RIGHT, INLINE_START, INLINE_END }

    public enum Clear implements Keyword { NONE, LEFT, RIGHT, BOTH, INLINE_START, INLINE_END }

    public enum BoxSizing implements Keyword { CONTENT_BOX, BORDER_BOX }


    public enum TextTransform implements Keyword { NONE, CAPITALIZE, UPPERCASE, LOWERCASE }

    public enum TextOverflow implements Keyword { CLIP, ELLIPSIS }

    public enum OverflowWrap implements Keyword { NORMAL, ANYWHERE, BREAK_WORD }

    public enum FontStyle implements Keyword { NORMAL, ITALIC, OBLIQUE }

    public enum FlexDirection implements Keyword {
        ROW, ROW_REVERSE, COLUMN, COLUMN_REVERSE;

        public boolean isRow() {
            return this == ROW || this == ROW_REVERSE;
        }

        public boolean isReverse() {
            return this == ROW_REVERSE || this == COLUMN_REVERSE;
        }
    }

    /** {@code BALANCE} は flexbox-2 の値で未対応。折り返しの扱いは {@code NOWRAP} と同じだが、旧文字列版は別の語として区別していた（固有サイズの判定）ため値として持つ。 */
    public enum FlexWrap implements Keyword { NOWRAP, WRAP, WRAP_REVERSE, BALANCE }

    /**
     * 揃え（{@code justify-content} / {@code align-content} / {@code align-items} / {@code align-self} と
     * グリッドの {@code justify-*}）。軸ごとに使えない値は読み手が既定に倒す。
     */
    public enum Alignment implements Keyword {
        NORMAL, AUTO, STRETCH, CENTER, START, END, FLEX_START, FLEX_END, SELF_START, SELF_END, LEFT, RIGHT,
        BASELINE, FIRST_BASELINE, LAST_BASELINE, SPACE_BETWEEN, SPACE_AROUND, SPACE_EVENLY, LEGACY,
        /** {@code justify-items: legacy left} など（§6.3。子の {@code justify-self: auto} はこの位置に揃い、子へ継ぐ）。 */
        LEGACY__LEFT, LEGACY__RIGHT, LEGACY__CENTER;

        /** {@code legacy} の付いた位置は位置そのもの（{@code legacy left} は {@code left}）。それ以外はそのまま。 */
        public Alignment positional() {
            return switch (this) {
                case LEGACY__LEFT -> LEFT;
                case LEGACY__RIGHT -> RIGHT;
                case LEGACY__CENTER -> CENTER;
                default -> this;
            };
        }
    }


    public enum BorderCollapse implements Keyword { SEPARATE, COLLAPSE }

    public enum TableLayout implements Keyword { AUTO, FIXED }

    public enum CaptionSide implements Keyword { TOP, BOTTOM }

    public enum ListStylePosition implements Keyword { OUTSIDE, INSIDE }

    public enum PointerEvents implements Keyword { AUTO, NONE }

    /**
     * {@code app-region}（CSS の作業草案。Chrome の {@code -webkit-app-region}）。{@code drag} の箱は窓のホストが題の棒として扱い
     * （掴んで窓を動かす）、その中の {@code no-drag} の箱は普通の入力を受ける。継承しない（決めるのは点の下で最も手前の、値を持つ箱）。
     */
    public enum AppRegion implements Keyword { NONE, DRAG, NO_DRAG }

    public enum Isolation implements Keyword { AUTO, ISOLATE }

    public enum ScrollbarWidth implements Keyword { AUTO, THIN, NONE }

    /** {@code content-visibility}。{@code hidden} は中身を描かず測らない（size / layout / paint containment を伴う）。 */
    public enum ContentVisibility implements Keyword { VISIBLE, AUTO, HIDDEN }

    /** {@code container-type}。{@code size} は両軸、{@code inline-size} は横軸の containment を伴う。 */
    public enum ContainerType implements Keyword {
        NORMAL, SIZE, INLINE_SIZE;

        /** 横軸の寸法が内容で決まらない（containment がある）か。 */
        public boolean containsInlineSize() {
            return this != NORMAL;
        }

        /** 縦軸の寸法が内容で決まらないか。 */
        public boolean containsBlockSize() {
            return this == SIZE;
        }
    }
}

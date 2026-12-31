package io.github.bulixengine.core.l1_base.text;

import io.github.bulixengine.core.l1_base.text.text_types.WhiteSpace;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * {@code white-space} による空白の処理（CSS Text 3 §4.1.1 の改行と空白の畳み込み）。文字の節の中身を作るとき
 * （{@code TextContent}）に 1 度だけ通し、行を組む側はこの結果だけを見る。純粋な関数で、記憶を持たない。
 *
 * <p>整えた文字列と、その各文字の元の位置（{@link #sources}）は同じ 1 回の走査（{@link #rewrite}）から出す（BX-381。編集の位置は、描いた文字と
 * 節の文字列の対応をこれで行き来し、描いた文字列から元の位置を推し量らない）。</p>
 */
public final class WhiteSpaceProcessing {
    private WhiteSpaceProcessing() {}

    /** {@code white-space} に従ってテキストを整える。書き換えが要らなければ同じ文字列を返す。 */
    public static String normalize(@Nullable String text, WhiteSpace whiteSpace) {
        if (text == null || text.isEmpty()) return "";
        return isNormal(text, whiteSpace) ? text : rewrite(text, whiteSpace, null);
    }

    /**
     * {@link #normalize} の結果の文字の元の位置: {@code i} 番目の文字は元の {@code [at[i], at[i + 1])} から来た（まとめた空白は元の並びの全体）。
     * 書き換えが要らない文字列なら null（同じ位置）。
     */
    public static int @Nullable [] sources(@Nullable String text, WhiteSpace whiteSpace) {
        if (text == null || text.isEmpty() || isNormal(text, whiteSpace)) return null;
        int[] at = new int[text.length() + 1];
        int n = rewrite(text, whiteSpace, at).length();
        at[n] = text.length();
        return Arrays.copyOf(at, n + 1);
    }

    /**
     * 1 回の走査で整える: まとめる文字（畳む {@code white-space} の空白とタブ・保たない改行）の並びは空白 1 つに、保つ改行は {@code \n} に
     * （{@code \r\n}・{@code \r} も。CSS Text 3 §4.1）。{@code sources} が null でなければ、出した文字ごとに元の並びの始めを書く。
     */
    private static String rewrite(String text, WhiteSpace ws, int @Nullable [] sources) {
        boolean spaces = ws.collapses(), newlines = !ws.preservesNewlines();
        int n = text.length();
        StringBuilder out = new StringBuilder(n);
        for (int i = 0; i < n; ) {
            char c = text.charAt(i);
            if (sources != null) sources[out.length()] = i;
            i++;
            if (collapsible(c, spaces, newlines)) {
                while (i < n && collapsible(text.charAt(i), spaces, newlines)) i++;
                c = ' ';
            } else if (c == '\r') {
                if (i < n && text.charAt(i) == '\n') i++;
                c = '\n';
            }
            out.append(c);
        }
        return out.toString();
    }

    private static boolean collapsible(char c, boolean spaces, boolean newlines) {
        return c == ' ' || c == '\t' ? spaces : (c == '\n' || c == '\r') && newlines;
    }

    /** 何も書き換わらない文字列か（まとめる文字は空白 1 つずつだけで、{@code \r} が無い）。 */
    private static boolean isNormal(String text, WhiteSpace ws) {
        boolean spaces = ws.collapses(), newlines = !ws.preservesNewlines(), after = false;
        for (int i = 0, n = text.length(); i < n; i++) {
            char c = text.charAt(i);
            boolean run = collapsible(c, spaces, newlines);
            if (c == '\r' || run && (after || c != ' ')) return false;
            after = run;
        }
        return true;
    }
}

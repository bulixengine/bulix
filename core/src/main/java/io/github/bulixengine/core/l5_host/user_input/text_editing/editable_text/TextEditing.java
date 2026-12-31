package io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text;

import io.github.bulixengine.core.l2_document.dom.dom_types.MaskedText;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControlSelection;
import io.github.bulixengine.platform.window.KeyCodes;

/**
 * テキスト欄（{@code input} / {@code textarea}）の編集規則（Minecraft の {@code EditBox} に依存しない純 Java）。
 * キャレットと選択範囲・単語単位の移動・行頭／行末・上下移動を、文字列とキーから計算して返す。
 * DOM もクリップボードも触らない。結果を適用する側（{@code FieldEditor}）が {@code beforeinput} / {@code input} を送る。
 *
 * <p>位置は UTF-16 の添字で、サロゲートペアの途中には止まらない。
 */
public final class TextEditing {
    private TextEditing() {}

    /** 1 つの欄のキャレット（{@code caret}）と選択の反対端（{@code anchor}）。両者が等しければ選択なし。 */
    public static final class State {
        /** キャレットと選択（欄の状態なら要素が持つもの）。 */
        private final TextControlSelection selection;

        // IME 未確定文字列と内部カーソル
        public String compositionText = null;
        public int compositionCursor = 0;

        public State(int caret) {
            this(new TextControlSelection(caret, caret, false));
        }

        public State(TextControlSelection selection) {
            this.selection = selection;
        }

        /** 今の選択から始める別の状態（キーの結果を求める間に動かしてよい。要素の選択は動かない）。 */
        public State detached() {
            return new State(new TextControlSelection(anchor(), caret(), false));
        }

        public int caret() {
            return selection.caret();
        }

        public int anchor() {
            return selection.anchor();
        }

        public void select(int anchor, int caret) {
            selection.set(anchor, caret, false);
        }

        public boolean isComposing() {
            return compositionText != null;
        }

        public void updateComposition(String text, int cursor) {
            compositionText = text != null ? text : "";
            compositionCursor = Math.max(0, Math.min(compositionText.length(), cursor));
        }

        public boolean hasSelection() {
            return caret() != anchor();
        }

        public int start() {
            return selection.start();
        }

        public int end() {
            return selection.end();
        }

        public String selected(String text) {
            return hasSelection() ? text.substring(clamp(start(), text), clamp(end(), text)) : "";
        }

        /** 文字列が外から変わっても範囲に収める。 */
        public void clampTo(String text) {
            selection.clampTo(text.length());
        }

        public void set(int caret, boolean extend) {
            select(extend ? anchor() : caret, caret);
        }
    }

    /**
     * 編集の結果。{@code handled} はキーを使ったか、{@code changed} は文字列が変わるか（変わるなら
     * {@code text} が新しい値、{@code inputType} / {@code data} は {@code input} イベント用）。
     * キャレットと選択は {@code caret} / {@code anchor} で、{@code changed} のときは適用が成功してから反映する。{@code from} は、前の文字列の、替えた所の始め
     * （そこからの {@link #removed} 文字が、{@code data} になった）。
     */
    public record Result(boolean handled, boolean changed, String text, int caret, int anchor,
                         String inputType, String data, int from) {
        public static final Result IGNORED = new Result(false, false, null, 0, 0, null, null, 0);

        static Result moved(State s) {
            return new Result(true, false, null, s.caret(), s.anchor(), null, null, 0);
        }

        /** 入れた文字（無ければ空）。 */
        public String inserted() {
            return data == null ? "" : data;
        }

        /** 前の文字列 {@code was} から消えた文字の数。 */
        public int removed(String was) {
            return was.length() - (text.length() - inserted().length());
        }

        /** 同じ編集の、後の選択だけを {@code anchor}〜{@code caret} にしたもの。 */
        public Result select(int anchor, int caret) {
            return new Result(handled, changed, text, caret, anchor, inputType, data, from);
        }
    }

    /** 修飾キー {@code mods} が、移動と削除を単語ごと（{@code Home}・{@code End} なら全体）にするか。 */
    public static boolean byWord(int mods) {
        return (mods & (KeyCodes.MOD_CONTROL | KeyCodes.MOD_ALT)) != 0;
    }

    /** キャレットを {@code to} へ動かす（{@code extend} なら選択を広げる）。 */
    public static Result moved(State s, int to, boolean extend) {
        s.set(to, extend);
        return Result.moved(s);
    }

    /** 文字（コードポイント）の入力。選択があれば置き換える。 */
    public static Result type(State s, String text, String insertion) {
        s.clampTo(text);
        return replace(s, text, insertion, "insertText");
    }

    /**
     * キー（GLFW）の押下。矢印・Home / End・Backspace / Delete・Enter（複数行のみ）・Ctrl+A を扱う。値を 1 行として数えるので、折り返した行の間の移動と行の端は
     * {@code AreaLines} が先に決める。
     * {@code Tab} などここで扱わないキーは {@link Result#handled()} が false。
     */
    public static Result key(State s, String text, int key, int mods, boolean multiline) {
        return key(s, text, key, mods, multiline, false);
    }

    /** {@link #key} の、値を伏せているかを選ぶもの。{@code secret} なら、1 文字は伏せ字 1 つで、語は見えないので値の全体（Chrome と同じ。BX-410）。 */
    public static Result key(State s, String text, int key, int mods, boolean multiline, boolean secret) {
        s.clampTo(text);
        boolean shift = (mods & KeyCodes.MOD_SHIFT) != 0;
        boolean word = byWord(mods);
        if (key == KeyCodes.A && Keys.isCommand(mods)) {
            s.select(0, text.length());
            return Result.moved(s);
        }
        switch (key) {
            case KeyCodes.LEFT -> {
                if (s.hasSelection() && !shift) s.set(s.start(), false);
                else s.set(target(text, s.caret(), -1, word, secret), shift);
                return Result.moved(s);
            }
            case KeyCodes.RIGHT -> {
                if (s.hasSelection() && !shift) s.set(s.end(), false);
                else s.set(target(text, s.caret(), 1, word, secret), shift);
                return Result.moved(s);
            }
            case KeyCodes.HOME, KeyCodes.UP -> {
                return moved(s, 0, shift);
            }
            case KeyCodes.END, KeyCodes.DOWN -> {
                return moved(s, text.length(), shift);
            }
            case KeyCodes.BACKSPACE, KeyCodes.DELETE -> {
                boolean back = key == KeyCodes.BACKSPACE;
                String type = back ? "deleteContentBackward" : "deleteContentForward";
                if (s.hasSelection()) return replace(s, text, "", type);
                int target = back && secret && !word ? erased(text, s.caret()) : target(text, s.caret(), back ? -1 : 1, word, secret);
                if (target == s.caret()) return Result.moved(s);
                s.select(target, s.caret());
                return replace(s, text, "", type);
            }
            case KeyCodes.ENTER, KeyCodes.KP_ENTER -> {
                return multiline ? replace(s, text, "\n", "insertLineBreak") : Result.IGNORED;
            }
            default -> {
                return Result.IGNORED;
            }
        }
    }

    /** {@code at} から前（{@code dir} が負）か後ろへ、1 文字か 1 語（{@code word}）動いた先。 */
    private static int target(String text, int at, int dir, boolean word, boolean secret) {
        if (secret) return !word ? mark(text, at, dir) : dir < 0 ? 0 : text.length();
        return !word ? step(text, at, dir) : dir < 0 ? wordStart(text, at) : wordEnd(text, at);
    }

    /** 伏せ字 1 つぶん前後へ（書記素の途中からは、その端へ）。 */
    private static int mark(String text, int at, int dir) {
        MaskedText m = MaskedText.of(text);
        int i = m.shown(at);
        return m.index(dir < 0 ? i - 1 : m.index(i) > at ? i : i + 1);
    }

    /** 伏せた値の {@code Backspace} で消える始め: 絵文字（つないだ物・国旗・囲んだ数字）は伏せ字 1 つの全体、ほかの結合した文字は最後の 1 字（Chrome と同じ）。 */
    private static int erased(String text, int at) {
        int from = mark(text, at, -1);
        boolean emoji = text.substring(from, at).codePoints().anyMatch(cp -> cp == 0x200D || cp == 0x20E3 || cp == 0xFE0F
                || cp >= 0x1F1E6 && cp <= 0x1F1FF || cp >= 0x1F3FB && cp <= 0x1F3FF);
        return emoji ? from : step(text, at, -1);
    }

    /** 選択を {@code insertion} に替える（空なら消す）。 */
    public static Result replace(State s, String text, String insertion, String inputType) {
        int from = s.start(), to = s.end();
        String next = text.substring(0, from) + insertion + text.substring(to);
        int caret = from + insertion.length();
        return new Result(true, true, next, caret, caret, inputType, insertion.isEmpty() ? null : insertion, from);
    }

    // ------------------------------------------------------------------
    // 外から来た文字列
    // ------------------------------------------------------------------

    /** 外から来た文字列 {@code s}（打つ・貼る・変換する）の改行を、値と平文の形の {@code \n} 1 つずつにそろえる。編集の中の位置は、全てこの後の文字列で数える。 */
    public static String lines(String s) {
        return s.replace("\r\n", "\n").replace('\r', '\n');
    }

    /** {@code s} の中の位置 {@code at} に当たる、{@link #lines} の中の位置（範囲の外は端に収める）。 */
    public static int linesTo(String s, int at) {
        return lines(s.substring(0, Math.clamp(at, 0, s.length()))).length();
    }

    // ------------------------------------------------------------------
    // 位置の計算
    // ------------------------------------------------------------------

    private static int clamp(int i, String text) {
        return Math.max(0, Math.min(text.length(), i));
    }

    /** コードポイント 1 つぶん前後へ。 */
    static int step(String text, int at, int dir) {
        if (dir < 0) return at <= 0 ? 0 : text.offsetByCodePoints(at, -1);
        return at >= text.length() ? text.length() : text.offsetByCodePoints(at, 1);
    }

    private static boolean isWordChar(int cp) {
        return Character.isLetterOrDigit(cp) || cp == '_';
    }

    /** 1 つ前の単語の先頭（単語でない文字を飛ばしてから単語の先頭まで）。 */
    static int wordStart(String text, int at) {
        int i = at;
        while (i > 0 && !isWordChar(text.codePointBefore(i))) i = step(text, i, -1);
        while (i > 0 && isWordChar(text.codePointBefore(i))) i = step(text, i, -1);
        return i;
    }

    /** 次の単語の末尾（単語でない文字を飛ばしてから単語の末尾まで）。 */
    static int wordEnd(String text, int at) {
        int i = at, n = text.length();
        while (i < n && !isWordChar(text.codePointAt(i))) i = step(text, i, 1);
        while (i < n && isWordChar(text.codePointAt(i))) i = step(text, i, 1);
        return i;
    }

    /**
     * {@code at} を含む単語の範囲 {@code [start, end]}（ダブルクリックの選択）。単語の上でなければ、同じ種類（空白・記号）の連なり。
     */
    public static int[] wordRange(String text, int at) {
        int n = text.length();
        at = Math.max(0, Math.min(n, at));
        if (n == 0) return new int[]{0, 0};
        // 境界上のキャレットは右側の文字を見る（末尾だけは左側）
        int probe = at < n ? at : step(text, at, -1);
        int cp = text.codePointAt(probe);
        int kind = kindOf(cp);
        int s = probe, e = step(text, probe, 1);
        while (s > 0 && kindOf(text.codePointBefore(s)) == kind) s = step(text, s, -1);
        while (e < n && kindOf(text.codePointAt(e)) == kind) e = step(text, e, 1);
        return new int[]{s, e};
    }

    /** 0: 単語の文字、1: 空白、2: 改行、3: 記号。 */
    private static int kindOf(int cp) {
        if (cp == '\n') return 2;
        if (isWordChar(cp)) return 0;
        return Character.isWhitespace(cp) ? 1 : 3;
    }

    /** {@code at} がある行の範囲 {@code [start, end]}（トリプルクリックの選択。改行は含まない）。 */
    public static int[] lineRange(String text, int at) {
        at = Math.max(0, Math.min(text.length(), at));
        int end = text.indexOf('\n', at);
        return new int[]{at == 0 ? 0 : text.lastIndexOf('\n', at - 1) + 1, end < 0 ? text.length() : end};
    }
}

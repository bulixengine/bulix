package io.github.bulixengine.demo.blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * ブロックの命令の並びと、その文字の形（1 行 1 命令。{@code move 30}・{@code right 90}・{@code left 90}・
 * {@code repeat 4} … {@code end}・{@code pen}）。ブロックの見本（{@link BlocksApp}）の読み込みと書き出しが使う。
 */
final class Program {
    private Program() {}

    /** 1 つの命令。{@code arg} は歩数・角度・回数（使わない命令は 0）。 */
    record Command(String op, int arg) {
        Command {
            if (!isOp(op)) throw new IllegalArgumentException("知らない命令: " + op);
        }

        /** 文字の形（{@link #parse} で戻る）。 */
        String text() {
            return switch (op) {
                case "end", "pen" -> op;
                default -> op + " " + arg;
            };
        }

        /** ブロックに出す名前。 */
        String label() {
            return switch (op) {
                case "move" -> arg + " 歩うごく";
                case "right" -> "右へ " + arg + "° まわる";
                case "left" -> "左へ " + arg + "° まわる";
                case "repeat" -> arg + " 回くりかえす";
                case "end" -> "ここまで";
                default -> "ペンの色を変える";
            };
        }
    }

    /** 文字を読んだ結果（読めなかった行の数も返す）。 */
    record Parsed(List<Command> commands, int skipped) {}

    /** 1 回の実行で動かす手の上限（くりかえしの入れ子で手が膨らみすぎないように）。 */
    static final int MAX_STEPS = 5000;

    static boolean isOp(String op) {
        return switch (op) {
            case "move", "right", "left", "repeat", "end", "pen" -> true;
            default -> false;
        };
    }

    /** 1 行 1 命令の文字を読む。空行と {@code #} で始まる行は飛ばし、読めない行は数える。 */
    static Parsed parse(String text) {
        List<Command> out = new ArrayList<>();
        int skipped = 0;
        for (String raw : text.split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] w = line.split("\\s+");
            String op = w[0].toLowerCase(Locale.ROOT);
            if (!isOp(op)) {
                skipped++;
                continue;
            }
            int arg = 0;
            if (!op.equals("end") && !op.equals("pen")) {
                if (w.length < 2) {
                    skipped++;
                    continue;
                }
                try {
                    arg = Integer.parseInt(w[1]);
                } catch (NumberFormatException e) {
                    skipped++;
                    continue;
                }
            }
            out.add(new Command(op, arg));
        }
        return new Parsed(out, skipped);
    }

    /** 命令の並びを文字にする（末尾に改行）。 */
    static String format(List<Command> commands) {
        StringBuilder sb = new StringBuilder();
        for (Command c : commands) sb.append(c.text()).append('\n');
        return sb.toString();
    }

    /**
     * くりかえしを開いた実行の順（並びの添字の列）。{@code end} の無い {@code repeat} は最後までを繰り返し、
     * 対の無い {@code end} は無視する。手が {@link #MAX_STEPS} を超えたら打ち切る。
     */
    static List<Integer> expand(List<Command> commands) {
        List<Integer> out = new ArrayList<>();
        expand(commands, 0, commands.size(), out);
        return out;
    }

    private static void expand(List<Command> cs, int from, int to, List<Integer> out) {
        int i = from;
        while (i < to && out.size() < MAX_STEPS) {
            Command c = cs.get(i);
            if (c.op().equals("repeat")) {
                int close = matchingEnd(cs, i, to);
                for (int n = 0; n < c.arg() && out.size() < MAX_STEPS; n++) expand(cs, i + 1, close, out);
                i = close + 1;
            } else {
                if (!c.op().equals("end")) out.add(i);
                i++;
            }
        }
    }

    /** {@code repeat} の対になる {@code end} の位置（無ければ {@code to}）。 */
    private static int matchingEnd(List<Command> cs, int repeat, int to) {
        int depth = 0;
        for (int i = repeat + 1; i < to; i++) {
            String op = cs.get(i).op();
            if (op.equals("repeat")) depth++;
            else if (op.equals("end") && depth-- == 0) return i;
        }
        return to;
    }
}

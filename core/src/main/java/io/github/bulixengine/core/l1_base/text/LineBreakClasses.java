package io.github.bulixengine.core.l1_base.text;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * UAX #14 の行分割クラスの全表（ASCII の外。BX-345）。{@code line-break.txt} は {@code scripts/file-generation/GenLineBreakTable.java} が Unicode の
 * {@code LineBreak.txt} から作る生成物で、{@link LineBreaker.Cls} が使い分けないクラスは畳んである（生成器の注釈）。
 *
 * <p>以前は和文の括弧・約物を数十字だけ手で並べ、他の括弧（{@code ⟨}・{@code ⦅}・{@code ﹙}・半角の {@code ｢} ほか）や閉じの約物を
 * 英字として扱ったので、開き括弧の後ろ・閉じ括弧の手前で折り返した（WPT css-text/i18n の line-break-opclns）。</p>
 *
 * <p>表は初めて引いたときに 1 回だけ読み、その後は読むだけ（クラスの初期化の保証で、別のスレッドからも同じ表を見る）。</p>
 */
final class LineBreakClasses {
    private static final String RESOURCE = "line-break.txt";

    private LineBreakClasses() {}

    /** {@code cp}（0x80 以上）の行分割クラス。 */
    static LineBreaker.Cls of(int cp) {
        int i = Arrays.binarySearch(Table.STARTS, cp);
        return Table.CLASSES[i >= 0 ? i : -i - 2];
    }

    /** 区間の表（初めて使うときに読む）。 */
    private static final class Table {
        static final int[] STARTS;
        static final LineBreaker.Cls[] CLASSES;

        static {
            int[] starts = new int[2048];
            LineBreaker.Cls[] classes = new LineBreaker.Cls[2048];
            int n = 0;
            try (InputStream in = LineBreakClasses.class.getResourceAsStream(RESOURCE)) {
                if (in == null) throw new IllegalStateException("行分割クラスの表が無い: " + RESOURCE);
                BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                for (String line; (line = r.readLine()) != null; ) {
                    if (line.isEmpty() || line.charAt(0) == '#') continue;
                    int sp = line.indexOf(' ');
                    if (n == starts.length) {
                        starts = Arrays.copyOf(starts, n * 2);
                        classes = Arrays.copyOf(classes, n * 2);
                    }
                    starts[n] = Integer.parseInt(line, 0, sp, 16);
                    classes[n] = LineBreaker.Cls.valueOf(line.substring(sp + 1));
                    n++;
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            if (n == 0 || starts[0] != 0x80) throw new IllegalStateException("行分割クラスの表が 0x80 から始まらない");
            STARTS = Arrays.copyOf(starts, n);
            CLASSES = Arrays.copyOf(classes, n);
        }
    }
}

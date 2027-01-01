package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * プログラム 1 つの、定数の塊（{@code PassParams}）を入れる GL のバッファの組（BX-405B）。パスごとに、GPU が使い終えたバッファへ書く: フレームごとに
 * {@link GlFences} の次の面の組を頭から使い、装置は、その面へ戻る前に、前に使ったフレームの印を待つ。パスの中でほかのプログラムと行き来しても、
 * そのパスで書いたバッファを結び直し、違う範囲だけを送る（BX-405C）。バッファは初めて要るときに作り、中身を {@code glBufferData} で入れ直さない（GPU の仕事がたまっていると、内蔵 GPU のドライバが空くまで 1 回 23〜24 ms 待つことがある）。
 *
 * <p>塊ごとに別のバッファにするのは、ほかの形が遅いため（NVIDIA での地形の場面の GPU の時間）: 1 本の大きいバッファの区間へ、描く命令の間に
 * {@code glBufferSubData} で書くと約 9 倍、永続マップへ塊を書いて命令ごとに結び直すと約 7% 増えた。</p>
 */
final class GlConstants {
    private final GlApi gl;
    private final OwnedResources names;
    private final GlFences fences;
    /** 最後に書いた中身（塊の大きさ。使わない後ろは 0）。 */
    private final ByteBuffer last;
    /** 面ごとのバッファ（作った分だけ）。 */
    private final int[][] buffers;
    /** 今のフレームと、そこで使ったバッファの数。 */
    private int frame = -1, used;
    /** 最後に書いたバッファと、書いたパス（{@link #write}。1 から。0 = 無い）。 */
    private int filled;
    private long pass;

    /** @param names 作ったバッファの持ち主 */
    GlConstants(GlApi gl, OwnedResources names, GlFences fences, int bytes) {
        this.gl = gl;
        this.names = names;
        this.fences = fences;
        this.last = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        this.buffers = new int[fences.size()][0];
    }

    /**
     * {@code src} の位置から {@code bytes} バイトを、0 番に結んだ塊にする。{@code pass} 番目のパスで書いたバッファがあれば、中身と違う範囲だけを
     * 送る（描いた命令の分は GL が順を守る）。{@code bound} なら、それがまだ結んである。フレームの間だけ呼ぶ（結び付けはフレームの終わりが戻す）。
     * 描く命令ごとに通るので、何も確保しない。
     */
    void write(ByteBuffer src, int bytes, long pass, boolean bound) {
        last.clear(); // 前の送りが途中で失敗していれば、範囲が残っている
        boolean same = this.pass == pass;
        this.pass = 0; // 途中で失敗したら、次は全て送る
        if (!same) filled = unused();
        if (!same || !bound) gl.glBindBufferBase(GL_UNIFORM_BUFFER, 0, filled); // GL_UNIFORM_BUFFER にも結ぶ
        send(src, bytes, same);
        this.pass = pass;
    }

    private void send(ByteBuffer src, int bytes, boolean same) {
        int at = src.position(), from = 0, to = bytes;
        if (same && src.order() == last.order()) {
            while (from < to && last.getInt(from) == src.getInt(at + from)) from += Integer.BYTES;
            if (from == to) return;
            while (last.getInt(to - Integer.BYTES) == src.getInt(at + to - Integer.BYTES)) to -= Integer.BYTES;
        }
        last.put(from, src, at + from, to - from);
        if (same) last.limit(to).position(from);
        gl.glBufferSubData(GL_UNIFORM_BUFFER, last.position(), last);
    }

    /** GPU が使っていないバッファ（今のフレームでも、まだ使っていない）。 */
    private int unused() {
        if (frame != fences.placed()) { // 終えたフレームの数で見る: 終われなかったフレームの分は、次も使わない
            frame = fences.placed();
            used = 0;
        }
        int seg = fences.current();
        int[] ids = buffers[seg];
        if (used == ids.length) ids = buffers[seg] = Arrays.copyOf(ids, Math.max(2, used * 2));
        if (ids[used] == 0) ids[used] = make();
        return ids[used++];
    }

    private int make() {
        OwnedResources made = new OwnedResources();
        try {
            int id = GlNames.buffer(gl, made);
            gl.glBindBuffer(GL_UNIFORM_BUFFER, id);
            gl.glBufferData(GL_UNIFORM_BUFFER, last.capacity(), GL_STREAM_DRAW);
            names.own(made);
            return id;
        } catch (RuntimeException | Error e) {
            made.closeAfter(e);
            throw e;
        }
    }
}

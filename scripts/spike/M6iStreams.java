import java.io.IOException;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * M6i ① のスパイクの共通部分: ffmpeg が書いた生の流れ（Annex B・IVF・ADTS・MP3・Ogg）の分け方と、Java の NV12 → ARGB の色変換と、その計測。
 * Windows（{@code MfDecodeSpike}）と Linux（{@code GstDecodeSpike}）が同じ入力と同じ変換を使う（JDK 25 の複数ファイルの起動。JEP 458）。
 * 分け方はスパイクだけのもので、M6i ② で MP4・WebM の分離器に替える。
 */
final class M6iStreams {
    private M6iStreams() {}

    /** Annex B を、アクセスユニットの区切り（AUD。NAL 型 9）ごとに分ける。 */
    static List<byte[]> annexBAccessUnits(byte[] b) {
        List<Integer> aud = new ArrayList<>();
        for (int i = 0; i + 3 < b.length; i++) {
            if (b[i] == 0 && b[i + 1] == 0 && b[i + 2] == 1 && (b[i + 3] & 0x1F) == 9) aud.add(i > 0 && b[i - 1] == 0 ? i - 1 : i);
        }
        List<byte[]> out = new ArrayList<>();
        for (int k = 0; k < aud.size(); k++) out.add(Arrays.copyOfRange(b, aud.get(k), k + 1 < aud.size() ? aud.get(k + 1) : b.length));
        return out;
    }

    record Ivf(int width, int height, List<byte[]> frames) {
        static Ivf read(byte[] b) {
            var bb = java.nio.ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
            int hl = bb.getShort(6) & 0xFFFF, w = bb.getShort(12) & 0xFFFF, h = bb.getShort(14) & 0xFFFF;
            List<byte[]> f = new ArrayList<>();
            for (int p = hl; p + 12 <= b.length; ) {
                int n = bb.getInt(p);
                f.add(Arrays.copyOfRange(b, p + 12, p + 12 + n));
                p += 12 + n;
            }
            return new Ivf(w, h, f);
        }
    }

    static List<byte[]> adtsFrames(byte[] b) {
        List<byte[]> out = new ArrayList<>();
        for (int p = 0; p + 7 <= b.length; ) {
            if ((b[p] & 0xFF) != 0xFF || (b[p + 1] & 0xF0) != 0xF0) throw new IllegalStateException("ADTS の同期が外れた: " + p);
            int len = ((b[p + 3] & 3) << 11) | ((b[p + 4] & 0xFF) << 3) | ((b[p + 5] & 0xE0) >> 5);
            out.add(Arrays.copyOfRange(b, p, p + len));
            p += len;
        }
        return out;
    }

    static List<byte[]> mp3Frames(byte[] b) {
        int p = 0;
        if (b.length > 10 && b[0] == 'I' && b[1] == 'D' && b[2] == '3') p = 10 + ((b[6] & 0x7F) << 21 | (b[7] & 0x7F) << 14 | (b[8] & 0x7F) << 7 | (b[9] & 0x7F));
        int[] kbps = {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320};
        int[] rates = {44100, 48000, 32000};
        List<byte[]> out = new ArrayList<>();
        while (p + 4 <= b.length) {
            if ((b[p] & 0xFF) != 0xFF || (b[p + 1] & 0xFE) != 0xFA) { p++; continue; }
            int bi = (b[p + 2] & 0xF0) >> 4, si = (b[p + 2] & 0x0C) >> 2, pad = (b[p + 2] & 2) >> 1;
            if (bi == 0 || bi == 15 || si == 3) { p++; continue; }
            int len = 144000 * kbps[bi] / rates[si] + pad;
            if (p + len > b.length) break;
            out.add(Arrays.copyOfRange(b, p, p + len));
            p += len;
        }
        return out;
    }

    static List<byte[]> oggPackets(byte[] b) {
        List<byte[]> out = new ArrayList<>();
        var cur = new java.io.ByteArrayOutputStream();
        for (int p = 0; p + 27 <= b.length; ) {
            if (b[p] != 'O' || b[p + 1] != 'g' || b[p + 2] != 'g' || b[p + 3] != 'S') throw new IllegalStateException("Ogg の同期が外れた");
            int segs = b[p + 26] & 0xFF, q = p + 27 + segs;
            for (int i = 0; i < segs; i++) {
                int n = b[p + 27 + i] & 0xFF;
                cur.write(b, q, n);
                q += n;
                if (n < 255) {
                    out.add(cur.toByteArray());
                    cur.reset();
                }
            }
            p = q;
        }
        return out;
    }

    // ---------------- NV12 → ARGB ----------------

    static void nv12Bench() throws IOException {
        int w = 1920, h = 1080;
        byte[] nv12 = new byte[w * h * 3 / 2];
        new java.util.Random(1).nextBytes(nv12);
        int[] argb = new int[w * h];
        int[] ref = new int[w * h];
        nv12ToArgb(nv12, w, w, h, ref);
        nv12ToArgbFast(nv12, w, w, h, argb, 0, h);
        if (!Arrays.equals(ref, argb)) throw new IllegalStateException("表の版が素朴な版と一致しない");
        double[] t = new double[60], f = new double[60], p = new double[60];
        var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        for (int r = 0; r < 80; r++) {
            long t0 = System.nanoTime();
            nv12ToArgb(nv12, w, w, h, argb);
            long t1 = System.nanoTime();
            nv12ToArgbFast(nv12, w, w, h, argb, 0, h);
            long t2 = System.nanoTime();
            List<java.util.concurrent.Future<?>> fs = new ArrayList<>();
            for (int k = 0; k < 4; k++) {
                int y0 = h * k / 4 & ~1, y1 = k == 3 ? h : h * (k + 1) / 4 & ~1;
                fs.add(pool.submit(() -> nv12ToArgbFast(nv12, w, w, h, argb, y0, y1)));
            }
            for (var x : fs) try { x.get(); } catch (Exception e) { throw new IllegalStateException(e); }
            long t3 = System.nanoTime();
            if (r >= 20) {
                t[r - 20] = (t1 - t0) / 1e6;
                f[r - 20] = (t2 - t1) / 1e6;
                p[r - 20] = (t3 - t2) / 1e6;
            }
        }
        pool.shutdown();
        System.out.printf("素朴な版 %.2f ms・表と 2 画素ずつの版 %.2f ms・それを 4 スレッドで行に分けて %.2f ms（1 フレーム。中央値。60 回。JIT の後。表の版は素朴な版と全画素一致）%n", median(t), median(f), median(p));
    }

    /** BT.709 の狭い範囲の NV12 を不透明の ARGB へ（16.16 の固定小数点）。 */
    static void nv12ToArgb(byte[] s, int stride, int w, int h, int[] out) {
        int uv0 = stride * h;
        for (int y = 0; y < h; y++) {
            int yRow = y * stride, uvRow = uv0 + (y >> 1) * stride, o = y * w;
            for (int x = 0; x < w; x++) {
                int Y = ((s[yRow + x] & 0xFF) - 16) * 76309;
                int U = (s[uvRow + (x & ~1)] & 0xFF) - 128, V = (s[uvRow + (x | 1)] & 0xFF) - 128;
                int r = (Y + 117489 * V) >> 16, g = (Y - 13975 * U - 34925 * V) >> 16, b = (Y + 138438 * U) >> 16;
                r = r < 0 ? 0 : r > 255 ? 255 : r;
                g = g < 0 ? 0 : g > 255 ? 255 : g;
                b = b < 0 ? 0 : b > 255 ? 255 : b;
                out[o + x] = 0xFF000000 | r << 16 | g << 8 | b;
            }
        }
    }

    static final int[] YT = new int[256], RV = new int[256], GU = new int[256], GV = new int[256], BU = new int[256];
    static final byte[] CLAMP = new byte[1024];

    static {
        for (int i = 0; i < 256; i++) {
            YT[i] = (i - 16) * 76309;
            RV[i] = 117489 * (i - 128);
            GU[i] = -13975 * (i - 128);
            GV[i] = -34925 * (i - 128);
            BU[i] = 138438 * (i - 128);
        }
        for (int i = 0; i < 1024; i++) CLAMP[i] = (byte) Math.max(0, Math.min(255, i - 384));
    }

    /** 表を引き、UV を 2 画素で 1 回だけ読む版（行の範囲 [y0, y1) だけ。行で分けて並列にできる）。 */
    static void nv12ToArgbFast(byte[] s, int stride, int w, int h, int[] out, int y0, int y1) {
        int uv0 = stride * h;
        for (int y = y0; y < y1; y++) {
            int yRow = y * stride, uvRow = uv0 + (y >> 1) * stride, o = y * w;
            for (int x = 0; x < w; x += 2) {
                int u = s[uvRow + x] & 0xFF, v = s[uvRow + x + 1] & 0xFF;
                int rv = RV[v], guv = GU[u] + GV[v], bu = BU[u];
                int ya = YT[s[yRow + x] & 0xFF], yb = YT[s[yRow + x + 1] & 0xFF];
                out[o + x] = 0xFF000000 | (CLAMP[((ya + rv) >> 16) + 384] & 0xFF) << 16 | (CLAMP[((ya + guv) >> 16) + 384] & 0xFF) << 8 | (CLAMP[((ya + bu) >> 16) + 384] & 0xFF);
                out[o + x + 1] = 0xFF000000 | (CLAMP[((yb + rv) >> 16) + 384] & 0xFF) << 16 | (CLAMP[((yb + guv) >> 16) + 384] & 0xFF) << 8 | (CLAMP[((yb + bu) >> 16) + 384] & 0xFF);
            }
        }
    }

    static void writePpm(Path p, byte[] nv12, int w, int h) throws IOException {
        int dh = Math.min(h, 1080);
        int[] argb = new int[w * dh];
        // 出力の高さが 1088 のとき、UV 面は 1088 行の後にある
        byte[] crop = new byte[w * dh * 3 / 2];
        System.arraycopy(nv12, 0, crop, 0, w * dh);
        System.arraycopy(nv12, w * h, crop, w * dh, w * dh / 2);
        nv12ToArgb(crop, w, w, dh, argb);
        var o = new java.io.ByteArrayOutputStream();
        o.writeBytes(("P6\n" + w + " " + dh + "\n255\n").getBytes());
        for (int v : argb) {
            o.write(v >> 16);
            o.write(v >> 8);
            o.write(v);
        }
        Files.write(p, o.toByteArray());
    }

    static double median(double[] v) {
        double[] c = v.clone();
        Arrays.sort(c);
        return c.length % 2 == 1 ? c[c.length / 2] : (c[c.length / 2 - 1] + c[c.length / 2]) / 2;
    }
}

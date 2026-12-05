import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.management.ManagementFactory;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

/**
 * M6i ① のスパイク（Windows）: 分離した圧縮フレームを Java から Media Foundation のデコーダ（MFT `IMFTransform`）へ直接渡し、
 * 1080p30 の H.264・VP9 を 1 フレームの時間（33.3 ms）の内に解けるか、CPU をどれだけ使うか、AAC・MP3・Opus のデコーダが OS にあるかを測る。
 * 呼び方は最終の形（Java の分離器 → OS のデコーダ → NV12 → Java の色変換）と同じで、分離だけを ffmpeg が書いた生の流れ（Annex B・IVF・ADTS・Ogg）で代える。
 *
 * <p>JDK 25 の単一ファイルの起動で動かす（ビルドに入れない。`dev` だけの道具）:
 * {@code java --enable-native-access=ALL-UNNAMED scripts/spike/MfDecodeSpike.java <見本のディレクトリ> [回数]}。
 * 見本は {@code scripts/spike/make-m6i-samples.sh} が ffmpeg で作る（10 秒・1080p30・試験の模様にノイズ）。
 */
public final class MfDecodeSpike {
    static final Linker L = Linker.nativeLinker();
    static final Arena G = Arena.global();
    static final MemoryLayout GUID = MemoryLayout.structLayout(JAVA_INT, JAVA_SHORT, JAVA_SHORT, MemoryLayout.sequenceLayout(8, JAVA_BYTE));
    static final SymbolLookup MFPLAT = SymbolLookup.libraryLookup("mfplat.dll", G);
    static final SymbolLookup OLE = SymbolLookup.libraryLookup("ole32.dll", G);

    static final MethodHandle CoInitializeEx = fn(OLE, "CoInitializeEx", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
    static final MethodHandle CoTaskMemFree = L.downcallHandle(OLE.find("CoTaskMemFree").orElseThrow(), FunctionDescriptor.ofVoid(ADDRESS));
    static final MethodHandle MFStartup = fn(MFPLAT, "MFStartup", FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT));
    static final MethodHandle MFCreateMediaType = fn(MFPLAT, "MFCreateMediaType", FunctionDescriptor.of(JAVA_INT, ADDRESS));
    static final MethodHandle MFCreateSample = fn(MFPLAT, "MFCreateSample", FunctionDescriptor.of(JAVA_INT, ADDRESS));
    static final MethodHandle MFCreateMemoryBuffer = fn(MFPLAT, "MFCreateMemoryBuffer", FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS));
    static final MethodHandle MFTEnumEx = fn(MFPLAT, "MFTEnumEx", FunctionDescriptor.of(JAVA_INT, GUID, JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS));

    // GUID
    static final MemorySegment CAT_VIDEO_DECODER = guid("d6c02d4b-6833-45b4-971a-05a4b04bab91");
    static final MemorySegment CAT_AUDIO_DECODER = guid("9ea73fb4-ef7a-4559-8d5d-719d8f0426c7");
    static final MemorySegment MT_VIDEO = fourcc(0x73646976);
    static final MemorySegment MT_AUDIO = fourcc(0x73647561);
    static final MemorySegment MF_MT_MAJOR_TYPE = guid("48eba18e-f8c9-4687-bf11-0a74c9f96a8f");
    static final MemorySegment MF_MT_SUBTYPE = guid("f7e34c9a-42e8-4714-b74b-cb29d72c35e5");
    static final MemorySegment MF_MT_FRAME_SIZE = guid("1652c33d-d6b2-4012-b834-72030849a37d");
    static final MemorySegment MF_MT_FRAME_RATE = guid("c459a2e8-3d2c-4e44-b132-fee5156c7bb0");
    static final MemorySegment MF_MT_INTERLACE_MODE = guid("e2724bb8-e676-4806-b4b2-a8d6efb44ccd");
    static final MemorySegment MF_MT_AUDIO_SAMPLES_PER_SECOND = guid("5faeeae7-0290-4c31-9e8a-c534f68d9dba");
    static final MemorySegment MF_MT_AUDIO_NUM_CHANNELS = guid("37e48bf5-645e-4c5b-89de-ada9e29b696a");
    static final MemorySegment MF_MT_AAC_PAYLOAD_TYPE = guid("bfbabe79-7434-4d1c-94f0-72a3b9e17188");
    static final MemorySegment MF_MT_USER_DATA = guid("b6bc765f-4c3b-40a4-bd51-2535b66fe09d");
    static final MemorySegment MFT_FRIENDLY_NAME = guid("314ffbae-5b41-4c95-9c19-4e7d586face3");
    static final MemorySegment IID_IMFTransform = guid("bf94c121-5b05-4e6f-8000-ba598961414d");

    static final int H264 = 0x34363248, VP90 = 0x30395056, VP80 = 0x30385056, AV01 = 0x31305641, HEVC = 0x43564548, NV12 = 0x3231564E;
    static final int AAC = 0x1610, MP3 = 0x0055, OPUS = 0x704F, FLAC = 0xF1AC, PCM = 0x0001, FLOAT = 0x0003;
    static final int SYNC_LOCAL_SORTED = 0x1 | 0x10 | 0x40, HARDWARE = 0x4 | 0x40;
    static final int MF_E_NOTACCEPTING = 0xC00D36B5, MF_E_NEED_MORE_INPUT = 0xC00D6D72, MF_E_STREAM_CHANGE = 0xC00D6D61;

    // COM の関数の形（先頭は this）
    static final FunctionDescriptor F_A = FunctionDescriptor.of(JAVA_INT, ADDRESS);
    static final FunctionDescriptor F_AA = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS);
    static final FunctionDescriptor F_AAA = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS);
    static final FunctionDescriptor F_AAAA = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS);
    static final FunctionDescriptor F_AAI = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT);
    static final FunctionDescriptor F_AAL = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_LONG);
    static final FunctionDescriptor F_AAAI = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT);
    static final FunctionDescriptor F_AI = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT);
    static final FunctionDescriptor F_AL = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_LONG);
    static final FunctionDescriptor F_AIA = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS);
    static final FunctionDescriptor F_AIAI = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT);
    static final FunctionDescriptor F_AIIA = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS);
    static final FunctionDescriptor F_AIL = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_LONG);
    static final FunctionDescriptor F_AIIAA = FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS);
    static final Map<FunctionDescriptor, MethodHandle> VT = new HashMap<>();

    // vtable の番号
    static final int RELEASE = 2;
    static final int A_GET_UINT32 = 7, A_GET_UINT64 = 8, A_GET_GUID = 10, A_GET_ALLOC_STRING = 13, A_SET_UINT32 = 21, A_SET_UINT64 = 22, A_SET_GUID = 24, A_SET_BLOB = 26;
    static final int ACT_ACTIVATE = 33, ACT_SHUTDOWN = 34;
    static final int T_GET_OUT_STREAM_INFO = 7, T_GET_OUT_AVAIL_TYPE = 14, T_SET_IN_TYPE = 15, T_SET_OUT_TYPE = 16, T_PROCESS_MESSAGE = 23, T_PROCESS_INPUT = 24, T_PROCESS_OUTPUT = 25;
    static final int S_SET_TIME = 36, S_SET_DURATION = 38, S_CONTIGUOUS = 41, S_ADD_BUFFER = 42;
    static final int B_LOCK = 3, B_UNLOCK = 4, B_SET_LENGTH = 6;

    public static void main(String[] args) throws Throwable {
        Path dir = Path.of(args.length > 0 ? args[0] : ".");
        int rounds = args.length > 1 ? Integer.parseInt(args[1]) : 3;
        ok((int) CoInitializeEx.invoke(MemorySegment.NULL, 0), "CoInitializeEx");
        ok((int) MFStartup.invoke(0x20070, 0), "MFStartup");
        System.out.println("JDK " + Runtime.version() + " / " + System.getProperty("os.name") + " / cores " + Runtime.getRuntime().availableProcessors());

        System.out.println("\n== デコーダの有無（同期・ソフトウェア / ハードウェア）==");
        for (int[] t : new int[][]{{H264}, {VP90}, {VP80}, {AV01}, {HEVC}}) {
            System.out.printf("video %-4s  sw %s  hw %s%n", fcc(t[0]), names(CAT_VIDEO_DECODER, SYNC_LOCAL_SORTED, MT_VIDEO, t[0]), names(CAT_VIDEO_DECODER, HARDWARE, MT_VIDEO, t[0]));
        }
        for (int[] t : new int[][]{{AAC}, {MP3}, {OPUS}, {FLAC}}) {
            System.out.printf("audio 0x%04X  sw %s%n", t[0], names(CAT_AUDIO_DECODER, SYNC_LOCAL_SORTED, MT_AUDIO, t[0]));
        }

        System.out.println("\n== 映像: 1080p30 を同期のソフトウェアの MFT で、待たずに全フレーム解く（中央値 / " + rounds + " 回。1 回目は捨てる）==");
        byte[] h264 = Files.readAllBytes(dir.resolve("h264_1080p30.h264"));
        List<byte[]> h264Units = M6iStreams.annexBAccessUnits(h264);
        video("H.264 8 Mbps", H264, 1920, 1080, h264Units, rounds, dir.resolve("frame_h264.ppm"));
        M6iStreams.Ivf ivf = M6iStreams.Ivf.read(Files.readAllBytes(dir.resolve("vp9_1080p30.ivf")));
        video("VP9 5 Mbps", VP90, ivf.width(), ivf.height(), ivf.frames(), rounds, dir.resolve("frame_vp9.ppm"));

        System.out.println("\n== Java の NV12 → ARGB（1920x1080・BT.709 の狭い範囲・整数）==");
        M6iStreams.nv12Bench();

        System.out.println("\n== 音声 ==");
        audio("AAC (ADTS) 48k", AAC, 48000, 2, M6iStreams.adtsFrames(Files.readAllBytes(dir.resolve("aac_48k.adts"))), aacUserData(), true);
        audio("MP3 44.1k", MP3, 44100, 2, M6iStreams.mp3Frames(Files.readAllBytes(dir.resolve("sample_44k.mp3"))), null, false);
        List<byte[]> opus = M6iStreams.oggPackets(Files.readAllBytes(dir.resolve("sample_48k.opus")));
        byte[] opusHead = opus.get(0);
        audio("Opus 48k (OpusHead を user data に)", OPUS, 48000, 2, opus.subList(2, opus.size()), opusHead, false);
    }

    // ---------------- 映像 ----------------

    static void video(String label, int fourcc, int w, int h, List<byte[]> units, int rounds, Path ppm) throws Throwable {
        MemorySegment act = first(CAT_VIDEO_DECODER, SYNC_LOCAL_SORTED, MT_VIDEO, fourcc);
        if (act == null) {
            System.out.printf("%-14s 同期のソフトウェアの MFT が無い%n", label);
            return;
        }
        double[] wall = new double[rounds], cpu = new double[rounds], copy = new double[rounds];
        int frames = 0;
        String outInfo = "";
        for (int r = 0; r <= rounds; r++) {
            VideoRun run = decodeVideo(act, fourcc, w, h, units, r == rounds ? ppm : null);
            frames = run.frames;
            outInfo = run.outW + "x" + run.outH;
            if (r > 0) {
                wall[r - 1] = run.wallMs;
                cpu[r - 1] = run.cpuMs;
                copy[r - 1] = run.copyMs;
            }
        }
        double mw = M6iStreams.median(wall), mc = M6iStreams.median(cpu), mcopy = M6iStreams.median(copy);
        System.out.printf("%-14s 入力 %d → 出力 %d（NV12 %s）。1 フレームの壁時計 %.2f ms（%.0f fps）・CPU %.2f ms/フレーム（30fps で %.2f コア）・読み出しの写し %.2f ms/フレーム%n",
                label, units.size(), frames, outInfo, mw / frames, frames * 1000 / mw, mc / frames, mc / frames * 30 / 1000, mcopy / frames);
    }

    record VideoRun(int frames, double wallMs, double cpuMs, double copyMs, int outW, int outH) {}

    static VideoRun decodeVideo(MemorySegment act, int fourcc, int w, int h, List<byte[]> units, Path ppm) throws Throwable {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment pp = a.allocate(ADDRESS);
            ok(com(act, ACT_ACTIVATE, F_AAA, IID_IMFTransform, pp), "ActivateObject");
            MemorySegment mft = deref(pp);
            MemorySegment in = mediaType(a, MT_VIDEO, fourcc(fourcc));
            ok(com(in, A_SET_UINT64, F_AAL, MF_MT_FRAME_SIZE, ((long) w << 32) | h), "frame size");
            ok(com(in, A_SET_UINT64, F_AAL, MF_MT_FRAME_RATE, (30L << 32) | 1), "frame rate");
            ok(com(in, A_SET_UINT32, F_AAI, MF_MT_INTERLACE_MODE, 2), "interlace");
            ok(com(mft, T_SET_IN_TYPE, F_AIAI, 0, in, 0), "SetInputType");
            release(in);
            Out out = new Out(a, mft);
            out.selectNv12();
            ok(com(mft, T_PROCESS_MESSAGE, F_AIL, 0x10000000, 0L), "BEGIN_STREAMING");
            ok(com(mft, T_PROCESS_MESSAGE, F_AIL, 0x10000003, 0L), "START_OF_STREAM");
            var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            long cpu0 = os.getProcessCpuTime(), t0 = System.nanoTime();
            long pts = 0;
            for (byte[] u : units) {
                MemorySegment s = sample(a, u, pts, 333_333);
                pts += 333_333;
                int hr;
                while ((hr = com(mft, T_PROCESS_INPUT, F_AIAI, 0, s, 0)) == MF_E_NOTACCEPTING) out.drain();
                ok(hr, "ProcessInput");
                release(s);
                out.drain();
            }
            ok(com(mft, T_PROCESS_MESSAGE, F_AIL, 0x10000002, 0L), "END_OF_STREAM");
            ok(com(mft, T_PROCESS_MESSAGE, F_AIL, 1, 0L), "DRAIN");
            out.drain();
            double wall = (System.nanoTime() - t0) / 1e6, cpu = (os.getProcessCpuTime() - cpu0) / 1e6;
            if (ppm != null && out.kept != null) M6iStreams.writePpm(ppm, out.kept, out.w, out.h);
            out.close();
            release(mft);
            com(act, ACT_SHUTDOWN, F_A);
            return new VideoRun(out.frames, wall, cpu, out.copyNs / 1e6, out.w, out.h);
        }
    }

    /** 出力の側: NV12 を選び、出力の標本を（MFT が用意しなければ）こちらで持ち、取り出したフレームを Java の配列へ写す。 */
    static final class Out {
        final Arena a;
        final MemorySegment mft, buf, status, info, pp, pLen, pMax;
        MemorySegment own;
        int frames, w, h;
        long copyNs;
        byte[] frame, kept;

        Out(Arena a, MemorySegment mft) {
            this.a = a;
            this.mft = mft;
            buf = a.allocate(32);
            status = a.allocate(JAVA_INT);
            info = a.allocate(12);
            pp = a.allocate(ADDRESS);
            pLen = a.allocate(JAVA_INT);
            pMax = a.allocate(JAVA_INT);
        }

        void selectNv12() throws Throwable {
            for (int i = 0; ; i++) {
                int hr = com(mft, T_GET_OUT_AVAIL_TYPE, F_AIIA, 0, i, pp);
                if (hr < 0) throw new IllegalStateException("NV12 の出力が無い: " + Integer.toHexString(hr));
                MemorySegment t = deref(pp);
                MemorySegment g = a.allocate(16);
                com(t, A_GET_GUID, F_AAA, MF_MT_SUBTYPE, g);
                if (g.get(JAVA_INT, 0) == NV12) {
                    ok(com(mft, T_SET_OUT_TYPE, F_AIAI, 0, t, 0), "SetOutputType");
                    MemorySegment v = a.allocate(JAVA_LONG);
                    com(t, A_GET_UINT64, F_AAA, MF_MT_FRAME_SIZE, v);
                    w = (int) (v.get(JAVA_LONG, 0) >>> 32);
                    h = (int) v.get(JAVA_LONG, 0);
                    release(t);
                    break;
                }
                release(t);
            }
            ok(com(mft, T_GET_OUT_STREAM_INFO, F_AIA, 0, info), "GetOutputStreamInfo");
            int flags = info.get(JAVA_INT, 0), size = info.get(JAVA_INT, 4);
            if (own != null) release(own);
            own = null;
            if ((flags & 0x300) == 0) own = sample(a, null, 0, 0, Math.max(size, w * h * 3 / 2));
        }

        void drain() throws Throwable {
            while (true) {
                buf.fill((byte) 0);
                if (own != null) {
                    // 使い回す出力の標本は、前のフレームの長さと時刻を残したままだと MFT が E_FAIL を返す
                    ok(com(own, S_CONTIGUOUS, F_AA, pp), "ConvertToContiguousBuffer");
                    MemorySegment ob = deref(pp);
                    com(ob, B_SET_LENGTH, F_AI, 0);
                    release(ob);
                    buf.set(ADDRESS, 8, own);
                }
                int hr = com(mft, T_PROCESS_OUTPUT, F_AIIAA, 0, 1, buf, status);
                MemorySegment events = buf.get(ADDRESS, 24);
                if (!events.equals(MemorySegment.NULL)) release(events);
                if (hr == MF_E_NEED_MORE_INPUT) return;
                if (hr == MF_E_STREAM_CHANGE) {
                    selectNv12();
                    continue;
                }
                if (hr < 0) throw new IllegalStateException(String.format("ProcessOutput 0x%08X（%d 枚目・出力 %dx%d・流れの印 0x%X・大きさ %d・自前の標本 %s）",
                        hr, frames, w, h, info.get(JAVA_INT, 0), info.get(JAVA_INT, 4), own != null));
                MemorySegment s = buf.get(ADDRESS, 8);
                long c0 = System.nanoTime();
                ok(com(s, S_CONTIGUOUS, F_AA, pp), "ConvertToContiguousBuffer");
                MemorySegment mb = deref(pp);
                ok(com(mb, B_LOCK, F_AAAA, pp, pMax, pLen), "Lock");
                int len = pLen.get(JAVA_INT, 0);
                if (frame == null || frame.length != len) frame = new byte[len];
                MemorySegment.copy(deref(pp).reinterpret(len), JAVA_BYTE, 0, frame, 0, len);
                com(mb, B_UNLOCK, F_A);
                release(mb);
                copyNs += System.nanoTime() - c0;
                frames++;
                if (frames == 150) kept = frame.clone();
                if (own == null) release(s);
            }
        }

        void close() throws Throwable {
            if (own != null) release(own);
        }
    }

    // ---------------- 音声 ----------------

    static void audio(String label, int format, int rate, int ch, List<byte[]> packets, byte[] userData, boolean adts) throws Throwable {
        MemorySegment act = first(CAT_AUDIO_DECODER, SYNC_LOCAL_SORTED, MT_AUDIO, format);
        if (act == null) {
            System.out.printf("%-34s デコーダが無い%n", label);
            return;
        }
        try (Arena a = Arena.ofConfined()) {
            MemorySegment pp = a.allocate(ADDRESS);
            ok(com(act, ACT_ACTIVATE, F_AAA, IID_IMFTransform, pp), "ActivateObject");
            MemorySegment mft = deref(pp);
            MemorySegment in = mediaType(a, MT_AUDIO, fourcc(format));
            com(in, A_SET_UINT32, F_AAI, MF_MT_AUDIO_SAMPLES_PER_SECOND, rate);
            com(in, A_SET_UINT32, F_AAI, MF_MT_AUDIO_NUM_CHANNELS, ch);
            if (adts) com(in, A_SET_UINT32, F_AAI, MF_MT_AAC_PAYLOAD_TYPE, 1);
            if (userData != null) {
                MemorySegment ud = a.allocate(userData.length);
                MemorySegment.copy(userData, 0, ud, JAVA_BYTE, 0, userData.length);
                com(in, A_SET_BLOB, F_AAAI, MF_MT_USER_DATA, ud, userData.length);
            }
            int hr = com(mft, T_SET_IN_TYPE, F_AIAI, 0, in, 0);
            release(in);
            if (hr < 0) {
                System.out.printf("%-34s デコーダはあるが入力の型を受けない（0x%08X）%n", label, hr);
                return;
            }
            String outFmt = "?";
            for (int i = 0; ; i++) {
                if (com(mft, T_GET_OUT_AVAIL_TYPE, F_AIIA, 0, i, pp) < 0) break;
                MemorySegment t = deref(pp);
                MemorySegment g = a.allocate(16);
                com(t, A_GET_GUID, F_AAA, MF_MT_SUBTYPE, g);
                int sub = g.get(JAVA_INT, 0);
                if (sub == FLOAT || sub == PCM) {
                    ok(com(mft, T_SET_OUT_TYPE, F_AIAI, 0, t, 0), "SetOutputType");
                    outFmt = sub == FLOAT ? "float" : "PCM";
                    release(t);
                    break;
                }
                release(t);
            }
            MemorySegment info = a.allocate(12);
            ok(com(mft, T_GET_OUT_STREAM_INFO, F_AIA, 0, info), "GetOutputStreamInfo");
            MemorySegment own = (info.get(JAVA_INT, 0) & 0x300) == 0 ? sample(a, null, 0, 0, Math.max(info.get(JAVA_INT, 4), 1 << 16)) : null;
            com(mft, T_PROCESS_MESSAGE, F_AIL, 0x10000000, 0L);
            com(mft, T_PROCESS_MESSAGE, F_AIL, 0x10000003, 0L);
            MemorySegment buf = a.allocate(32), status = a.allocate(JAVA_INT), pLen = a.allocate(JAVA_INT);
            long bytes = 0, t0 = System.nanoTime();
            for (int i = 0; i <= packets.size(); i++) {
                if (i < packets.size()) {
                    MemorySegment s = sample(a, packets.get(i), 0, 0);
                    hr = com(mft, T_PROCESS_INPUT, F_AIAI, 0, s, 0);
                    if (hr == MF_E_NOTACCEPTING) {
                        i--; // 出力を取り出してから同じ包みを入れ直す
                    }
                    release(s);
                    if (hr < 0 && hr != MF_E_NOTACCEPTING) {
                        System.out.printf("%-34s ProcessInput 0x%08X（%d 個目）%n", label, hr, i);
                        return;
                    }
                } else {
                    com(mft, T_PROCESS_MESSAGE, F_AIL, 1, 0L);
                }
                while (true) {
                    buf.fill((byte) 0);
                    if (own != null) {
                        ok(com(own, S_CONTIGUOUS, F_AA, pp), "ConvertToContiguousBuffer");
                        MemorySegment ob = deref(pp);
                        com(ob, B_SET_LENGTH, F_AI, 0);
                        release(ob);
                        buf.set(ADDRESS, 8, own);
                    }
                    hr = com(mft, T_PROCESS_OUTPUT, F_AIIAA, 0, 1, buf, status);
                    if (hr < 0) break;
                    MemorySegment s = buf.get(ADDRESS, 8);
                    ok(com(s, S_CONTIGUOUS, F_AA, pp), "ConvertToContiguousBuffer");
                    MemorySegment mb = deref(pp);
                    com(mb, 5, F_AA, pLen);
                    bytes += pLen.get(JAVA_INT, 0);
                    release(mb);
                    if (own == null) release(s);
                }
            }
            double ms = (System.nanoTime() - t0) / 1e6;
            int bytesPerSample = outFmt.equals("float") ? 4 : 2;
            double seconds = (double) bytes / bytesPerSample / ch / rate;
            System.out.printf("%-34s %d 個 → %s %.2f 秒分（%.1f ms で）%n", label, packets.size(), outFmt, seconds, ms);
            if (own != null) release(own);
            release(mft);
            com(act, ACT_SHUTDOWN, F_A);
        }
    }

    static byte[] aacUserData() {
        // HEAACWAVEINFO の WAVEFORMATEX より後: wPayloadType=1（ADTS）・wAudioProfileLevelIndication=0xFE・wStructType=0・予約
        return new byte[]{1, 0, (byte) 0xFE, 0, 0, 0, 0, 0, 0, 0, 0, 0};
    }

    // ---------------- MF と COM の補助 ----------------

    static String names(MemorySegment cat, int flags, MemorySegment major, int sub) throws Throwable {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment[] acts = enumerate(a, cat, flags, major, sub);
            List<String> n = new ArrayList<>();
            for (MemorySegment act : acts) {
                MemorySegment ps = a.allocate(ADDRESS), len = a.allocate(JAVA_INT);
                if (com(act, A_GET_ALLOC_STRING, F_AAAA, MFT_FRIENDLY_NAME, ps, len) >= 0) {
                    MemorySegment str = deref(ps);
                    n.add(new String(str.reinterpret(len.get(JAVA_INT, 0) * 2L).toArray(JAVA_BYTE), java.nio.charset.StandardCharsets.UTF_16LE));
                    CoTaskMemFree.invoke(str);
                }
                release(act);
            }
            return n.isEmpty() ? "なし" : n.toString();
        }
    }

    static MemorySegment first(MemorySegment cat, int flags, MemorySegment major, int sub) throws Throwable {
        try (Arena a = Arena.ofConfined()) {
            MemorySegment[] acts = enumerate(a, cat, flags, major, sub);
            for (int i = 1; i < acts.length; i++) release(acts[i]);
            return acts.length == 0 ? null : acts[0];
        }
    }

    static MemorySegment[] enumerate(Arena a, MemorySegment cat, int flags, MemorySegment major, int sub) throws Throwable {
        MemorySegment info = a.allocate(32);
        MemorySegment.copy(major, 0, info, 0, 16);
        MemorySegment.copy(fourcc(sub), 0, info, 16, 16);
        MemorySegment ppp = a.allocate(ADDRESS), count = a.allocate(JAVA_INT);
        ok((int) MFTEnumEx.invoke(cat, flags, info, MemorySegment.NULL, ppp, count), "MFTEnumEx");
        int n = count.get(JAVA_INT, 0);
        MemorySegment arr = deref(ppp);
        MemorySegment[] out = new MemorySegment[n];
        if (n == 0) return out;
        MemorySegment list = arr.reinterpret(8L * n);
        for (int i = 0; i < n; i++) out[i] = list.getAtIndex(ADDRESS, i);
        CoTaskMemFree.invoke(arr);
        return out;
    }

    static MemorySegment mediaType(Arena a, MemorySegment major, MemorySegment sub) throws Throwable {
        MemorySegment pp = a.allocate(ADDRESS);
        ok((int) MFCreateMediaType.invoke(pp), "MFCreateMediaType");
        MemorySegment t = deref(pp);
        ok(com(t, A_SET_GUID, F_AAA, MF_MT_MAJOR_TYPE, major), "major");
        ok(com(t, A_SET_GUID, F_AAA, MF_MT_SUBTYPE, sub), "subtype");
        return t;
    }

    static MemorySegment sample(Arena a, byte[] data, long pts, long dur) throws Throwable {
        return sample(a, data, pts, dur, data.length);
    }

    static MemorySegment sample(Arena a, byte[] data, long pts, long dur, int capacity) throws Throwable {
        MemorySegment pp = a.allocate(ADDRESS);
        ok((int) MFCreateMemoryBuffer.invoke(capacity, pp), "MFCreateMemoryBuffer");
        MemorySegment mb = deref(pp);
        if (data != null) {
            ok(com(mb, B_LOCK, F_AAAA, pp, MemorySegment.NULL, MemorySegment.NULL), "Lock");
            MemorySegment.copy(data, 0, deref(pp).reinterpret(data.length), JAVA_BYTE, 0, data.length);
            com(mb, B_UNLOCK, F_A);
            ok(com(mb, B_SET_LENGTH, F_AI, data.length), "SetCurrentLength");
        }
        ok((int) MFCreateSample.invoke(pp), "MFCreateSample");
        MemorySegment s = deref(pp);
        ok(com(s, S_ADD_BUFFER, F_AA, mb), "AddBuffer");
        release(mb);
        if (data != null) {
            com(s, S_SET_TIME, F_AL, pts);
            com(s, S_SET_DURATION, F_AL, dur);
        }
        return s;
    }

    static int com(MemorySegment obj, int index, FunctionDescriptor fd, Object... args) throws Throwable {
        MemorySegment vtbl = obj.reinterpret(8).get(ADDRESS, 0).reinterpret(8L * 64);
        MethodHandle mh = VT.computeIfAbsent(fd, L::downcallHandle);
        Object[] all = new Object[args.length + 2];
        all[0] = vtbl.getAtIndex(ADDRESS, index);
        all[1] = obj;
        System.arraycopy(args, 0, all, 2, args.length);
        return (int) mh.invokeWithArguments(all);
    }

    static void release(MemorySegment obj) throws Throwable {
        com(obj, RELEASE, F_A);
    }

    static MemorySegment deref(MemorySegment pp) {
        return pp.get(ADDRESS, 0);
    }

    static MethodHandle fn(SymbolLookup lib, String name, FunctionDescriptor fd) {
        return L.downcallHandle(lib.find(name).orElseThrow(() -> new IllegalStateException(name)), fd);
    }

    static void ok(int hr, String what) {
        if (hr < 0) throw new IllegalStateException(what + " が失敗: 0x" + Integer.toHexString(hr));
    }

    static MemorySegment guid(String s) {
        String h = s.replace("-", "");
        MemorySegment g = G.allocate(16);
        g.set(JAVA_INT, 0, (int) Long.parseLong(h.substring(0, 8), 16));
        g.set(JAVA_SHORT, 4, (short) Integer.parseInt(h.substring(8, 12), 16));
        g.set(JAVA_SHORT, 6, (short) Integer.parseInt(h.substring(12, 16), 16));
        for (int i = 0; i < 8; i++) g.set(JAVA_BYTE, 8 + i, (byte) Integer.parseInt(h.substring(16 + 2 * i, 18 + 2 * i), 16));
        return g;
    }

    static MemorySegment fourcc(int code) {
        MemorySegment g = guid("00000000-0000-0010-8000-00AA00389B71");
        g.set(JAVA_INT, 0, code);
        return g;
    }

    static String fcc(int c) {
        return new String(new char[]{(char) (c & 0xFF), (char) (c >> 8 & 0xFF), (char) (c >> 16 & 0xFF), (char) (c >>> 24)});
    }

}

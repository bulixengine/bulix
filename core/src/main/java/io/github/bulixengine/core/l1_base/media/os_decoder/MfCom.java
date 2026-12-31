package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.media.NativeCall;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Media Foundation と COM の呼び出しの補助（計画書 §3.8 BX-216 ③。Windows）。1 つのデコーダが 1 つ持ち、GUID と出力の引数の置き場を
 * ネイティブのメモリに持つ（プロセスで共有しない）。COM の関数は vtable の番号で呼ぶ（先頭の引数は this）。
 *
 * <p>始めるのと終えるのは同じスレッド。始めた物（COM・Media Foundation・確保したメモリ）は {@link #mine} が持つ。</p>
 */
final class MfCom implements AutoCloseable {
    // vtable の番号
    static final int RELEASE = 2;
    static final int A_GET_UINT32 = 7, A_GET_UINT64 = 8, A_GET_GUID = 10, A_SET_UINT32 = 21, A_SET_UINT64 = 22, A_SET_GUID = 24, A_SET_BLOB = 26;
    static final int ACT_ACTIVATE = 33, ACT_SHUTDOWN = 34;
    static final int T_GET_OUT_STREAM_INFO = 7, T_GET_OUT_AVAIL_TYPE = 14, T_SET_IN_TYPE = 15, T_SET_OUT_TYPE = 16, T_GET_OUT_CURRENT_TYPE = 18,
            T_PROCESS_MESSAGE = 23, T_PROCESS_INPUT = 24, T_PROCESS_OUTPUT = 25;
    static final int S_GET_TIME = 35, S_SET_TIME = 36, S_SET_DURATION = 38, S_CONTIGUOUS = 41, S_ADD_BUFFER = 42;
    static final int B_LOCK = 3, B_UNLOCK = 4, B_SET_LENGTH = 6;

    static final String CAT_VIDEO_DECODER = "d6c02d4b-6833-45b4-971a-05a4b04bab91", CAT_AUDIO_DECODER = "9ea73fb4-ef7a-4559-8d5d-719d8f0426c7",
            MF_MT_MAJOR_TYPE = "48eba18e-f8c9-4687-bf11-0a74c9f96a8f", MF_MT_SUBTYPE = "f7e34c9a-42e8-4714-b74b-cb29d72c35e5",
            MF_MT_FRAME_SIZE = "1652c33d-d6b2-4012-b834-72030849a37d", MF_MT_FRAME_RATE = "c459a2e8-3d2c-4e44-b132-fee5156c7bb0",
            MF_MT_INTERLACE_MODE = "e2724bb8-e676-4806-b4b2-a8d6efb44ccd", MF_MT_DEFAULT_STRIDE = "644b4e48-1e02-4516-b0eb-c01ca9d49ac6",
            MF_MT_YUV_MATRIX = "3e23d450-2c75-4d25-a00e-b91670d12327", MF_MT_VIDEO_NOMINAL_RANGE = "c21b8ee5-b956-4071-8daf-325edf5cab11",
            MF_MT_AUDIO_SAMPLES_PER_SECOND = "5faeeae7-0290-4c31-9e8a-c534f68d9dba", MF_MT_AUDIO_NUM_CHANNELS = "37e48bf5-645e-4c5b-89de-ada9e29b696a",
            MF_MT_AUDIO_BITS_PER_SAMPLE = "f2deb57f-40fa-4764-aa33-ed4f2d1ff669", MF_MT_AAC_PAYLOAD_TYPE = "bfbabe79-7434-4d1c-94f0-72a3b9e17188",
            MF_MT_USER_DATA = "b6bc765f-4c3b-40a4-bd51-2535b66fe09d", IID_IMF_TRANSFORM = "bf94c121-5b05-4e6f-8000-ba598961414d",
            MF_AUDIO_FORMAT_VORBIS = "8d2fd10b-5841-4a6b-8905-588fec1aded9", BASE = "00000000-0000-0010-8000-00aa00389b71";
    static final int MT_VIDEO = 0x73646976, MT_AUDIO = 0x73647561;
    static final int ENUM_SYNC_LOCAL_SORTED = 0x1 | 0x10 | 0x40;
    static final int MF_E_NOTACCEPTING = 0xC00D36B5, MF_E_NEED_MORE_INPUT = 0xC00D6D72, MF_E_STREAM_CHANGE = 0xC00D6D61;
    static final int RPC_E_CHANGED_MODE = 0x80010106;

    final NativeCall n;
    private final OwnedResources mine = new OwnedResources();
    private final long fCoInit, fCoUninit, fCoTaskMemFree, fStartup, fShutdown, fCreateMediaType, fCreateSample, fCreateMemoryBuffer, fEnum;
    private final Map<String, Long> guids = new HashMap<>();
    /** 出力の引数の置き場（ポインタ 4 つ分）。 */
    final long out;

    private MfCom(NativeCall n, NativeFunctions f, long ole, long mf) throws IOException {
        this.n = n;
        fCoInit = f.need(ole, "CoInitializeEx");
        fCoUninit = f.need(ole, "CoUninitialize");
        fCoTaskMemFree = f.need(ole, "CoTaskMemFree");
        fStartup = f.need(mf, "MFStartup");
        fShutdown = f.need(mf, "MFShutdown");
        fCreateMediaType = f.need(mf, "MFCreateMediaType");
        fCreateSample = f.need(mf, "MFCreateSample");
        fCreateMemoryBuffer = f.need(mf, "MFCreateMemoryBuffer");
        fEnum = f.need(mf, "MFTEnumEx");
        if (f.missing() != null) {
            out = 0;
            return;
        }
        try {
            out = memory(32);
            int hr = (int) n.call(fCoInit, "i:pi", 0, 0); // COINIT_MULTITHREADED
            if (hr >= 0) mine.own(() -> n.call(fCoUninit, "v:")); // S_OK・S_FALSE は対にして閉じる
            else if (hr != RPC_E_CHANGED_MODE) throw new IOException("CoInitializeEx 0x" + Integer.toHexString(hr)); // それはこのスレッドの持ち主に任せる
            ok((int) n.call(fStartup, "i:ii", 0x20070, 0), "MFStartup");
            mine.own(() -> n.call(fShutdown, "i:"));
        } catch (IOException | RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    /** このスレッドで COM と Media Foundation を始める。Media Foundation が無ければ null。 */
    static MfCom start(NativeCall n) throws IOException {
        long ole = n.open("ole32.dll"), mf = n.open("mfplat.dll");
        if (ole == 0 || mf == 0) return null;
        NativeFunctions functions = new NativeFunctions(n);
        MfCom c = new MfCom(n, functions, ole, mf);
        return functions.missing() == null ? c : null;
    }

    /** 終わるまで持つメモリ。 */
    private long memory(long bytes) {
        long p = NativeFunctions.alloc(n, bytes);
        mine.own(() -> n.free(p));
        return p;
    }

    long guid(String s) {
        Long p = guids.get(s);
        if (p != null) return p;
        String h = s.replace("-", "");
        long g = memory(16);
        n.putInt(g, (int) Long.parseLong(h.substring(0, 8), 16));
        n.putInt(g + 4, Integer.parseInt(h.substring(8, 12), 16) | Integer.parseInt(h.substring(12, 16), 16) << 16);
        byte[] tail = new byte[8];
        for (int i = 0; i < 8; i++) tail[i] = (byte) Integer.parseInt(h.substring(16 + 2 * i, 18 + 2 * i), 16);
        n.write(g + 8, tail, 0, 8);
        guids.put(s, g);
        return g;
    }

    /** {@code XXXXXXXX-0000-0010-8000-00AA00389B71}（FourCC・WAVE の形式の番号から作る GUID）。 */
    long fourcc(int code) {
        return guid(String.format("%08x", code) + BASE.substring(8));
    }

    int com(long obj, int index, String args, long... values) {
        long vtbl = n.getAddress(obj), fn = n.getAddress(vtbl + 8L * index);
        long[] all = new long[values.length + 1];
        all[0] = obj;
        System.arraycopy(values, 0, all, 1, values.length);
        return (int) n.call(fn, "i:p" + args, all);
    }

    void release(long obj) {
        if (obj != 0) com(obj, RELEASE, "");
    }

    void ok(int hr, String what) throws IOException {
        if (hr < 0) throw new IOException(what + " 0x" + Integer.toHexString(hr));
    }

    /** 置き場の {@code i} 番目のポインタ。 */
    long outAddress(int i) {
        return n.getAddress(out + 8L * i);
    }

    /** 種類 {@code major}・{@code sub} の最初の同期のソフトウェアの MFT（{@code IMFActivate}。{@code owner} が持つ）。無ければ 0。 */
    long firstDecoder(String category, int major, long subGuid, OwnedResources owner) {
        try (OwnedResources temporary = new OwnedResources()) {
            long info = NativeFunctions.alloc(n, 32);
            temporary.own(() -> n.free(info));
            copyGuid(fourcc(major), info);
            copyGuid(subGuid, info + 16);
            if ((int) n.call(fEnum, "i:pipppp", guid(category), ENUM_SYNC_LOCAL_SORTED, info, 0, out, out + 8) < 0) return 0;
            long arr = n.getAddress(out);
            int count = n.getInt(out + 8);
            if (arr != 0) temporary.own(() -> n.call(fCoTaskMemFree, "v:p", arr));
            for (int i = 0; i < count; i++) {
                long a = n.getAddress(arr + 8L * i);
                (i == 0 ? owner : temporary).own(() -> release(a));
            }
            return count == 0 ? 0 : n.getAddress(arr);
        }
    }

    private void copyGuid(long from, long to) {
        byte[] b = new byte[16];
        n.read(from, b, 0, 16);
        n.write(to, b, 0, 16);
    }

    /** 種類 {@code major}・副種類 {@code subGuid} の型（{@code owner} が持つ）。 */
    long mediaType(int major, long subGuid, OwnedResources owner) throws IOException {
        ok((int) n.call(fCreateMediaType, "i:p", out), "MFCreateMediaType");
        long t = n.getAddress(out);
        owner.own(() -> release(t));
        ok(com(t, A_SET_GUID, "pp", guid(MF_MT_MAJOR_TYPE), fourcc(major)), "major");
        ok(com(t, A_SET_GUID, "pp", guid(MF_MT_SUBTYPE), subGuid), "subtype");
        return t;
    }

    int getUint32(long attrs, String key, int fallback) {
        return com(attrs, A_GET_UINT32, "pp", guid(key), out + 24) < 0 ? fallback : n.getInt(out + 24);
    }

    long getUint64(long attrs, String key, long fallback) {
        return com(attrs, A_GET_UINT64, "pp", guid(key), out + 24) < 0 ? fallback : n.getLong(out + 24);
    }

    /** 型の副種類の GUID の先頭 4 バイト（FourCC・WAVE の形式の番号）。読めなければ 0。 */
    int subtypeCode(long type) {
        long g = NativeFunctions.alloc(n, 16);
        try {
            return com(type, A_GET_GUID, "pp", guid(MF_MT_SUBTYPE), g) < 0 ? 0 : n.getInt(g);
        } finally {
            n.free(g);
        }
    }

    void setBlob(long attrs, String key, byte[] data) throws IOException {
        long p = NativeFunctions.alloc(n, Math.max(1, data.length));
        try {
            n.write(p, data, 0, data.length);
            ok(com(attrs, A_SET_BLOB, "ppi", guid(key), p, data.length), "SetBlob");
        } finally {
            n.free(p);
        }
    }

    /** 中身 {@code data[0, len)}（null なら空で {@code capacity} バイト）の標本を作る（呼び手が {@link #release} する）。時刻は 100 ns の単位。 */
    long sample(byte[] data, int len, int capacity, long time, long duration) throws IOException {
        ok((int) n.call(fCreateSample, "i:p", out), "MFCreateSample");
        long s = n.getAddress(out);
        boolean filled = false;
        try {
            addBuffer(s, data, len, capacity);
            if (data != null) {
                com(s, S_SET_TIME, "j", time);
                com(s, S_SET_DURATION, "j", duration);
            }
            filled = true;
            return s;
        } finally {
            if (!filled) release(s);
        }
    }

    private void addBuffer(long sample, byte[] data, int len, int capacity) throws IOException {
        ok((int) n.call(fCreateMemoryBuffer, "i:ip", Math.max(capacity, Math.max(len, 1)), out), "MFCreateMemoryBuffer");
        long mb = n.getAddress(out);
        try {
            if (data != null) {
                ok(com(mb, B_LOCK, "ppp", out, 0, 0), "Lock");
                try {
                    n.write(n.getAddress(out), data, 0, len);
                } finally {
                    com(mb, B_UNLOCK, "");
                }
                ok(com(mb, B_SET_LENGTH, "i", len), "SetCurrentLength");
            }
            ok(com(sample, S_ADD_BUFFER, "p", mb), "AddBuffer");
        } finally {
            release(mb);
        }
    }

    /** 標本の中身を {@code into} の先頭から写し、長さを返す（{@code into} が短ければ大きくして {@code grow} に入れる）。 */
    int copyOut(long sample, Copy into) throws IOException {
        ok(com(sample, S_CONTIGUOUS, "p", out), "ConvertToContiguousBuffer");
        long mb = n.getAddress(out);
        try {
            ok(com(mb, B_LOCK, "ppp", out, out + 8, out + 16), "Lock");
            try {
                int len = n.getInt(out + 16);
                n.read(n.getAddress(out), into.reserve(len), 0, len);
                return len;
            } finally {
                com(mb, B_UNLOCK, "");
            }
        } finally {
            release(mb);
        }
    }

    /** 使い回す出力の標本の長さを 0 に戻す（戻さないと 2 枚目で E_FAIL。BX-216 ① の知見）。 */
    void resetLength(long sample) throws IOException {
        ok(com(sample, S_CONTIGUOUS, "p", out), "ConvertToContiguousBuffer");
        long mb = n.getAddress(out);
        try {
            com(mb, B_SET_LENGTH, "i", 0);
        } finally {
            release(mb);
        }
    }

    @FunctionalInterface
    interface Copy {
        byte[] reserve(int n);
    }

    @Override
    public void close() {
        mine.close();
    }
}

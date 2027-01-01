package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.test_support.Faults;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * 失敗を注入できる Media Foundation（BX-389。どの OS でも走る）。COM の参照 1 つを 1 つの物として数え（同じ物の 2 つ目の参照は別の番地）、
 * 入れた包みを同じ数の出力にして返す MFT を持つ。失敗は HRESULT で知らせ、戻り値の無い関数は済ませてから投げる。
 */
final class FaultyMediaFoundation extends FaultyNative {
    private static final int E_FAIL = 0x80004005, NO_MORE_TYPES = 0xC00D36B9, NO_SUCH_ATTRIBUTE = 0xC00D36E6;
    private static final int NV12 = 0x3231564E, PCM = 0x0001;

    private final boolean video, givesSamples;
    private final long vtable = block(64 * 8);
    private final Map<Long, Ref> refs = new HashMap<>();
    private final ArrayDeque<Integer> queued = new ArrayDeque<>();
    private int com, startup;
    private boolean changed;

    /** 参照 1 つ。{@code of} は指す物（写しの参照で共有する）。 */
    private static final class Ref {
        final String kind;
        final int id;
        final Thing of;

        Ref(String kind, int id, Thing of) {
            this.kind = kind;
            this.id = id;
            this.of = of;
        }
    }

    /** 参照が指す物の中身: 標本は中のバッファ、型は種類、バッファは内容の番地と長さと、開いている錠。起動した MFT は起動の番号。 */
    private static final class Thing {
        Thing buffer;
        int subtype;
        long data;
        int capacity, length, lock, activation;
    }

    /** @param givesSamples MFT が出力の標本を自分で用意するか */
    FaultyMediaFoundation(Faults faults, boolean video, boolean givesSamples) {
        super(faults);
        this.video = video;
        this.givesSamples = givesSamples;
        for (int i = 0; i < 64; i++) putLong(vtable + 8L * i, function("com:" + i));
    }

    private long ref(String kind, Thing of) {
        long at = block(8);
        putLong(at, vtable);
        refs.put(at, new Ref(kind, faults.made(kind), of));
        return at;
    }

    @Override
    long invoke(String function, long[] a) {
        if (function.startsWith("com:")) return method(Integer.parseInt(function.substring(4)), a);
        return switch (function) {
            case "CoInitializeEx" -> made(function, () -> com = faults.made("COM"));
            case "CoUninitialize" -> done(function, () -> faults.gone("COM", com));
            case "MFStartup" -> made(function, () -> startup = faults.made("Media Foundation"));
            case "MFShutdown" -> done(function, () -> {
                if (!faults.alive("COM", com)) faults.misuse("COM を終えた後で Media Foundation を終えた");
                faults.gone("Media Foundation", startup);
            });
            case "CoTaskMemFree" -> done(function, () -> {
                faults.gone("配列", getInt(a[0] + 8 * 3));
                drop(a[0]);
            });
            case "MFCreateMediaType" -> made(function, () -> putLong(a[0], ref("型", new Thing())));
            case "MFCreateSample" -> made(function, () -> putLong(a[0], ref("標本", new Thing())));
            case "MFCreateMemoryBuffer" -> made(function, () -> putLong(a[1], ref("バッファ", buffer((int) a[0]))));
            case "MFTEnumEx" -> made(function, () -> {
                long list = block(8 * 4);
                for (int i = 0; i < 3; i++) putLong(list + 8L * i, ref("起動の口", new Thing()));
                putInt(list + 8 * 3, faults.made("配列"));
                putLong(a[4], list);
                putInt(a[5], 3);
            });
            default -> throw new AssertionError(function);
        };
    }

    private Thing buffer(int capacity) {
        Thing b = new Thing();
        b.capacity = capacity;
        b.data = block(capacity);
        return b;
    }

    /** HRESULT で失敗を知らせる呼び出し。 */
    private long made(String call, Runnable does) {
        if (faults.fails(call)) return E_FAIL;
        does.run();
        return 0;
    }

    /** 戻り値の無い（失敗を見ない）呼び出し: 済ませてから投げる。 */
    private long done(String call, Runnable does) {
        faults.step(call, false, does);
        return 0;
    }

    private long method(int index, long[] a) {
        Ref self = refs.get(a[0]);
        if (self == null) {
            faults.misuse("返した参照を呼んだ: " + index);
            throw new IllegalStateException("返した参照");
        }
        String call = self.kind + "#" + index;
        if (index == MfCom.RELEASE) {
            return done("Release " + self.kind, () -> {
                refs.remove(a[0]);
                drop(a[0]);
                faults.gone(self.kind, self.id);
            });
        }
        return switch (self.kind) {
            case "起動の口" -> index == MfCom.ACT_ACTIVATE
                    ? made(call, () -> {
                        self.of.activation = faults.made("起動");
                        putLong(a[2], ref("MFT", new Thing()));
                    })
                    : done("ShutdownObject", () -> faults.gone("起動", self.of.activation));
            case "型" -> type(call, index, self.of, a);
            case "MFT" -> transform(call, index, a);
            case "標本" -> switch (index) {
                case MfCom.S_GET_TIME -> made(call, () -> putLong(a[1], 0));
                case MfCom.S_CONTIGUOUS -> made(call, () -> putLong(a[1], ref("バッファ", self.of.buffer)));
                case MfCom.S_ADD_BUFFER -> made(call, () -> self.of.buffer = refs.get(a[1]).of);
                default -> made(call, () -> { });
            };
            case "バッファ" -> bufferCall(call, index, self.of, a);
            case "出来事" -> throw new AssertionError(call);
            default -> throw new AssertionError(self.kind);
        };
    }

    private long type(String call, int index, Thing type, long[] a) {
        if (index == MfCom.A_GET_GUID) return made(call, () -> putInt(a[2], type.subtype));
        if (index == MfCom.A_GET_UINT32 || index == MfCom.A_GET_UINT64) return faults.fails(call) ? E_FAIL : NO_SUCH_ATTRIBUTE; // 書いていない属性
        return made(call, () -> { });
    }

    private long bufferCall(String call, int index, Thing b, long[] a) {
        return switch (index) {
            case MfCom.B_LOCK -> made(call, () -> {
                if (b.lock != 0) faults.misuse("バッファの錠を 2 度取った");
                b.lock = faults.made("錠");
                putLong(a[1], b.data);
                if (a[2] != 0) putInt(a[2], b.capacity);
                if (a[3] != 0) putInt(a[3], b.length);
            });
            case MfCom.B_UNLOCK -> done("Unlock", () -> {
                faults.gone("錠", b.lock);
                b.lock = 0;
            });
            case MfCom.B_SET_LENGTH -> made(call, () -> b.length = (int) a[1]);
            default -> throw new AssertionError(call);
        };
    }

    private long transform(String call, int index, long[] a) {
        switch (index) {
            case MfCom.T_GET_OUT_STREAM_INFO -> {
                return made(call, () -> {
                    putInt(a[2], givesSamples ? 0x100 : 0);
                    putInt(a[2] + 4, 64);
                });
            }
            case MfCom.T_GET_OUT_AVAIL_TYPE -> { // 1 つ目は望まない型
                if (a[2] >= 2) return NO_MORE_TYPES;
                return made(call, () -> {
                    Thing t = new Thing();
                    t.subtype = a[2] == 0 ? 0x55AA : video ? NV12 : PCM;
                    putLong(a[3], ref("型", t));
                });
            }
            case MfCom.T_PROCESS_INPUT -> {
                if (queued.size() >= 2) return MfCom.MF_E_NOTACCEPTING;
                return made(call, () -> queued.add(refs.get(a[2]).of.buffer.length));
            }
            case MfCom.T_PROCESS_OUTPUT -> {
                return output(call, a);
            }
            default -> {
                return made(call, () -> { });
            }
        }
    }

    private long output(String call, long[] a) {
        if (queued.isEmpty()) return MfCom.MF_E_NEED_MORE_INPUT;
        if (!changed) {
            changed = true;
            return MfCom.MF_E_STREAM_CHANGE;
        }
        return made(call, () -> {
            queued.remove();
            int size = video ? 16 * 16 * 3 / 2 : 64;
            if (givesSamples) {
                Thing sample = new Thing();
                sample.buffer = buffer(size);
                putLong(a[3] + 8, ref("標本", sample));
                putLong(a[3] + 24, ref("出来事", new Thing()));
            }
            refs.get(getLong(a[3] + 8)).of.buffer.length = size;
        });
    }
}

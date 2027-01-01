package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.test_support.Faults;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 失敗を注入できる GStreamer（BX-389。どの OS でも走る）。参照 1 つを 1 つの物として数え、入れた包みを 1 つの標本にして返す管を持つ。
 * 物を作る関数の失敗は 0、戻り値で知らせる関数の失敗は戻り値、それ以外は済ませてから投げる。
 */
final class FaultyGStreamer extends FaultyNative {
    private static final int FRAME = 16 * 16 * 3 / 2;

    private final Map<Long, Ref> refs = new HashMap<>();
    private final boolean video;
    /** 今の管（0 なら無い）と、その中の物。 */
    private long pipeline, caps, frame;
    private boolean playing, ended;
    private int queued;

    private record Ref(String kind, int id) { }

    FaultyGStreamer(Faults faults, boolean video) {
        super(faults);
        this.video = video;
    }

    private long ref(String kind, int bytes) {
        long at = block(bytes);
        refs.put(at, new Ref(kind, faults.made(kind)));
        return at;
    }

    private void unref(String how, long at, String... kinds) {
        Ref r = refs.remove(at);
        if (r == null) {
            faults.misuse(how + ": 持っていない参照を返した");
            return;
        }
        if (!java.util.List.of(kinds).contains(r.kind)) faults.misuse(how + " で " + r.kind + " を返した");
        faults.gone(r.kind, r.id);
        drop(at);
    }

    private long string(String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        long at = ref("文字列", b.length + 1);
        write(at, b, 0, b.length);
        return at;
    }

    private long error() {
        long at = ref("誤り", 16);
        long text = block(8);
        write(text, "だめ".getBytes(StandardCharsets.UTF_8), 0, 6);
        putLong(at + 8, text);
        return at;
    }

    private long live(long at, String what) {
        if (!refs.containsKey(at)) {
            faults.misuse(what + " に持っていない参照を渡した");
            throw new IllegalStateException(what);
        }
        return at;
    }

    @Override
    long invoke(String f, long[] a) {
        return switch (f) {
            case "gst_init_check" -> faults.fails(f) ? 0 : 1;
            case "gst_caps_from_string" -> make(f, "caps", 16);
            case "gst_element_factory_list_get_elements", "gst_element_factory_list_filter" -> make(f, "一覧", 16);
            case "gst_plugin_feature_list_free" -> done(f, () -> {
                if (a[0] != 0) unref(f, a[0], "一覧");
            });
            case "gst_parse_launch" -> {
                if (faults.fails(f)) {
                    putLong(a[1], error());
                    yield 0;
                }
                playing = ended = false;
                queued = 0;
                caps = block(16);
                frame = block(FRAME);
                yield pipeline = ref("管", 16);
            }
            case "gst_bin_get_by_name" -> make(f, "要素", 16);
            case "gst_element_get_bus" -> make(f, "要素", 16);
            case "gst_element_set_state" -> {
                live(a[0], f);
                yield done(f, () -> playing = a[1] == 4);
            }
            case "gst_object_unref" -> done(f, () -> {
                if (a[0] == pipeline) {
                    if (playing) faults.misuse("流したままの管を消した");
                    pipeline = 0;
                }
                unref(f, a[0], "管", "要素");
            });
            case "gst_mini_object_unref" -> done(f, () -> {
                if (a[0] == capsRef) capsRef = 0;
                unref(f, a[0], "caps", "標本", "知らせ", "バッファ", "形");
            });
            case "gst_mini_object_ref" -> { // caps の 2 つ目の参照は同じ番地
                if (faults.fails(f)) throw new Faults.Injected(f);
                if (a[0] != caps) faults.misuse("caps でない物の参照を足した");
                refs.put(a[0], new Ref("形", faults.made("形")));
                capsRef = a[0];
                yield a[0];
            }
            case "gst_buffer_new_allocate" -> make(f, "バッファ", 128);
            case "gst_buffer_fill" -> faults.fails(f) ? 0 : a[3];
            case "gst_app_src_push_buffer" -> { // 失敗しても受け取った物は返す
                live(a[0], f);
                boolean fails = faults.fails(f);
                unref(f, a[1], "バッファ");
                if (!fails) queued++;
                yield fails ? -2 : 0;
            }
            case "gst_app_src_end_of_stream" -> done(f, () -> ended = true);
            case "gst_app_src_get_current_level_bytes" -> 0;
            case "gst_app_sink_is_eos" -> ended && queued == 0 ? 1 : 0;
            case "gst_app_sink_try_pull_sample" -> {
                live(a[0], f);
                if (queued == 0) yield 0;
                queued--; // 失敗: 1 枚を失う
                yield make(f, "標本", 16);
            }
            case "gst_sample_get_caps" -> live(a[0], f) == 0 ? 0 : caps;
            case "gst_sample_get_buffer" -> {
                live(a[0], f);
                yield buffer == 0 ? buffer = block(128) : buffer;
            }
            case "gst_caps_to_string" -> faults.fails(f) ? 0 : string("video/x-raw, width=(int)16, height=(int)16, rate=(int)48000, channels=(int)2");
            case "g_free" -> done(f, () -> {
                if (a[0] != 0) unref(f, a[0], "文字列");
            });
            case "g_error_free" -> done(f, () -> unref(f, a[0], "誤り"));
            case "gst_buffer_map" -> {
                if (faults.fails(f)) yield 0;
                map = faults.made("写し");
                putLong(a[1] + 16, frame);
                putLong(a[1] + 24, video ? FRAME : 64);
                yield 1;
            }
            case "gst_buffer_unmap" -> done(f, () -> faults.gone("写し", map));
            case "gst_bus_timed_pop_filtered" -> { // 失敗: 誤りの知らせが届いた
                live(a[0], f);
                yield faults.fails(f) ? ref("知らせ", 16) : 0;
            }
            case "gst_message_parse_error" -> done(f, () -> {
                putLong(a[1], error());
                putLong(a[2], string("詳しく"));
            });
            default -> throw new AssertionError(f);
        };
    }

    private long buffer, capsRef;
    private int map;

    private long make(String call, String kind, int bytes) {
        return faults.fails(call) ? 0 : ref(kind, bytes);
    }

    private long done(String call, Runnable does) {
        faults.step(call, false, does);
        return 0;
    }
}

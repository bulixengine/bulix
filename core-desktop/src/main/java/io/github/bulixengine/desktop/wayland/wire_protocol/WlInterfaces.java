package io.github.bulixengine.desktop.wayland.wire_protocol;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 生成物 {@link WlProtocol} の表を {@code libwayland-client} の読む {@code struct wl_interface}・{@code struct wl_message} の形へ写す
 * （計画書 §3.8 BX-258。{@code wayland-scanner} が C で吐く表と同じ中身）。接続 1 つが 1 つ持ち、接続と一緒に消える（物を作るたびに
 * interface の番地を渡し、出来事の新しい物は {@code types} から作られるので、接続の間は動かさない）。
 *
 * <p>64 ビットの配置: {@code wl_message} は {name, signature, types} の 24 バイト、{@code wl_interface} は
 * {name, version, method_count, methods, event_count, events} の 40 バイト（{@code event_count} の後に 4 バイトの詰め）。</p>
 */
final class WlInterfaces {
    static final long MESSAGE_SIZE = 24, INTERFACE_SIZE = 40;

    private final Map<String, MemorySegment> byName = new HashMap<>();

    WlInterfaces(List<WlInterface> all, Arena arena) {
        for (WlInterface i : all) byName.put(i.name(), arena.allocate(INTERFACE_SIZE, 8));
        for (WlInterface i : all) {
            MemorySegment s = byName.get(i.name());
            s.set(JAVA_LONG, 0, arena.allocateFrom(i.name()).address());
            s.set(JAVA_INT, 8, i.version());
            s.set(JAVA_INT, 12, i.requests().size());
            s.set(JAVA_LONG, 16, messages(i.requests(), arena).address());
            s.set(JAVA_INT, 24, i.events().size());
            s.set(JAVA_LONG, 32, messages(i.events(), arena).address());
        }
    }

    private MemorySegment messages(List<WlMessage> ms, Arena arena) {
        if (ms.isEmpty()) return MemorySegment.NULL;
        MemorySegment out = arena.allocate(MESSAGE_SIZE * ms.size(), 8);
        for (int k = 0; k < ms.size(); k++) {
            WlMessage m = ms.get(k);
            long at = MESSAGE_SIZE * k;
            out.set(JAVA_LONG, at, arena.allocateFrom(m.name()).address());
            out.set(JAVA_LONG, at + 8, arena.allocateFrom(m.signature()).address());
            MemorySegment types = arena.allocate(8L * Math.max(1, m.types().size()), 8);
            for (int t = 0; t < m.types().size(); t++) {
                String name = m.types().get(t);
                types.set(JAVA_LONG, 8L * t, name == null || !byName.containsKey(name) ? 0L : byName.get(name).address());
            }
            out.set(JAVA_LONG, at + 16, types.address());
        }
        return out;
    }

    /** interface の表の番地。 */
    long address(WlInterface i) {
        MemorySegment s = byName.get(i.name());
        if (s == null) throw new IllegalArgumentException("表に無い interface: " + i.name());
        return s.address();
    }
}

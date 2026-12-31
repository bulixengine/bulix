package io.github.bulixengine.desktop.wayland.wire_protocol;

import java.util.List;

/**
 * Wayland の interface 1 つ（計画書 §3.8 BX-258。{@code struct wl_interface} の中身）: 名前・このホストが知る最も新しい版・要求と出来事
 * （番号は並びの位置）。生成物 {@link WlProtocol} が作り、{@link WlInterfaces} が native の表へ写す。
 */
public record WlInterface(String name, int version, List<WlMessage> requests, List<WlMessage> events) {

    WlInterface(String name, int version, WlMessage[] requests, WlMessage[] events) {
        this(name, version, List.of(requests), List.of(events));
    }

    public WlMessage request(int opcode) {
        return requests.get(opcode);
    }

    public WlMessage event(int opcode) {
        return events.get(opcode);
    }

    @Override
    public String toString() {
        return name + " v" + version;
    }
}

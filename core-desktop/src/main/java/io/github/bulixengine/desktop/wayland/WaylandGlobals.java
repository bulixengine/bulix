package io.github.bulixengine.desktop.wayland;

import io.github.bulixengine.desktop.wayland.wire_protocol.WlConnection;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlEvent;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlInterface;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlProtocol;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * コンポジタが出すグローバル（計画書 §3.8 BX-258）: {@code wl_registry} で知らせを受け、このホストが使うものを知る版と出された版の
 * 小さい方で結ぶ（コンポジタごとに使えるプロトコルは起動時の知らせで決まる）。画面（{@code wl_output}）は倍率を追い、席
 * （{@code wl_seat}）の出来事は {@code seatListener} へ渡す。使わないものは名前と版だけ覚える（診断用）。
 */
final class WaylandGlobals {
    /** 画面 1 つ: レジストリの名前・物・整数の倍率（{@code wl_output.scale}。既定 1）。 */
    static final class Output {
        final int name;
        long proxy;
        int scale = 1;

        Output(int name) {
            this.name = name;
        }
    }

    private final WlConnection connection;
    private final WlConnection.Listener seatListener;
    private final Runnable outputsChanged;
    /** 出されたグローバルの名前 → interface の名前と版（診断用）。 */
    final Map<String, Integer> advertised = new LinkedHashMap<>();
    final List<Output> outputs = new ArrayList<>();
    long compositor, subcompositor, shm, wmBase, seat, dataDeviceManager, decorationManager, viewporter, fractionalScaleManager,
            cursorShapeManager, textInputManager, relativePointerManager, pointerConstraints;

    WaylandGlobals(WlConnection connection, WlConnection.Listener seatListener, Runnable outputsChanged) {
        this.connection = connection;
        this.seatListener = seatListener;
        this.outputsChanged = outputsChanged;
        connection.registry(this::onRegistry);
    }

    private void onRegistry(long registry, int opcode, WlEvent e) {
        if (opcode == WlProtocol.WL_REGISTRY_EV_GLOBAL_REMOVE) {
            int gone = e.i(0);
            for (Output o : List.copyOf(outputs)) {
                if (o.name != gone) continue;
                outputs.remove(o);
                connection.destroyProxy(o.proxy); // 画面を外した: 窓の倍率は残った画面で決まる
                outputsChanged.run();
            }
            return;
        }
        int name = e.i(0);
        String iface = e.s(1);
        int version = e.i(2);
        advertised.put(iface, version);
        switch (iface) {
            case "wl_compositor" -> compositor = bind(registry, name, WlProtocol.WL_COMPOSITOR, version, null);
            case "wl_subcompositor" -> subcompositor = bind(registry, name, WlProtocol.WL_SUBCOMPOSITOR, version, null);
            case "wl_shm" -> shm = bind(registry, name, WlProtocol.WL_SHM, version, null);
            case "xdg_wm_base" -> wmBase = bind(registry, name, WlProtocol.XDG_WM_BASE, version, (p, op, ev) -> {
                if (op == WlProtocol.XDG_WM_BASE_EV_PING) connection.req(p, WlProtocol.XDG_WM_BASE_PONG).u(ev.i(0)).send();
            });
            case "wl_seat" -> {
                if (seat == 0L) { // 席は 1 つ目だけ使う（複数の席は GA の範囲の外）
                    seat = bind(registry, name, WlProtocol.WL_SEAT, version, seatListener);
                }
            }
            case "wl_output" -> {
                Output o = new Output(name);
                o.proxy = bind(registry, name, WlProtocol.WL_OUTPUT, version, (px, op, ev) -> {
                    if (op == WlProtocol.WL_OUTPUT_EV_SCALE && Math.max(1, ev.i(0)) != o.scale) {
                        o.scale = Math.max(1, ev.i(0));
                        outputsChanged.run();
                    }
                });
                outputs.add(o);
            }
            case "wl_data_device_manager" -> dataDeviceManager = bind(registry, name, WlProtocol.WL_DATA_DEVICE_MANAGER, version, null);
            case "zxdg_decoration_manager_v1" -> decorationManager = bind(registry, name, WlProtocol.ZXDG_DECORATION_MANAGER_V1, version, null);
            case "wp_viewporter" -> viewporter = bind(registry, name, WlProtocol.WP_VIEWPORTER, version, null);
            case "wp_fractional_scale_manager_v1" ->
                    fractionalScaleManager = bind(registry, name, WlProtocol.WP_FRACTIONAL_SCALE_MANAGER_V1, version, null);
            case "wp_cursor_shape_manager_v1" -> cursorShapeManager = bind(registry, name, WlProtocol.WP_CURSOR_SHAPE_MANAGER_V1, version, null);
            case "zwp_text_input_manager_v3" -> textInputManager = bind(registry, name, WlProtocol.ZWP_TEXT_INPUT_MANAGER_V3, version, null);
            case "zwp_relative_pointer_manager_v1" ->
                    relativePointerManager = bind(registry, name, WlProtocol.ZWP_RELATIVE_POINTER_MANAGER_V1, version, null);
            case "zwp_pointer_constraints_v1" -> pointerConstraints = bind(registry, name, WlProtocol.ZWP_POINTER_CONSTRAINTS_V1, version, null);
            default -> {
            }
        }
    }

    /** 知る版と出された版の小さい方で結ぶ。 */
    private long bind(long registry, int name, WlInterface iface, int advertisedVersion, WlConnection.Listener listener) {
        int v = Math.min(iface.version(), advertisedVersion);
        return connection.req(registry, WlProtocol.WL_REGISTRY_BIND).u(name).s(iface.name()).u(v).n()
                .create(iface, v, listener != null ? listener : (p, op, e) -> {});
    }

    /** 画面の倍率の最大（どの画面にも入っていない窓の倍率）。 */
    int maxScale() {
        int s = 1;
        for (Output o : outputs) s = Math.max(s, o.scale);
        return s;
    }

    /** 物 {@code proxy} の画面（無ければ null）。 */
    Output output(long proxy) {
        for (Output o : outputs) if (o.proxy == proxy) return o;
        return null;
    }
}

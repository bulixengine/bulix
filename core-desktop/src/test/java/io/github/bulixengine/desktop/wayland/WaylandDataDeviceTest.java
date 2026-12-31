package io.github.bulixengine.desktop.wayland;

import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.desktop.wayland.wire_protocol.WlConnection;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlEvent;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlMessage;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlProtocol;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DragFile;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.WindowEvents;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 偽の {@link WaylandDataDevice.Wire} を使った Wayland ドラッグ＆ドロップの単体試験（BX-361G）。
 * OS やコンポジタに依存せず Windows/Linux 両方で動作する。
 */
class WaylandDataDeviceTest {

    private static final class FakeWire implements WaylandDataDevice.Wire {
        final List<String> requests = new ArrayList<>();
        final Map<Long, WlConnection.Listener> offerListeners = new HashMap<>();
        final Map<Long, WlConnection.Listener> sourceListeners = new HashMap<>();
        final Map<String, byte[]> receivePayloads = new HashMap<>();
        byte[] lastSentBytes = new byte[0];
        long nextId = 500L;
        WlConnection.Listener deviceListener;

        @Override public long createDataDevice(long manager, long seat, WlConnection.Listener listener) {
            this.deviceListener = listener;
            requests.add("get_data_device");
            return 100L;
        }
        @Override public void releaseDataDevice(long dataDevice) { requests.add("release_data_device"); }
        @Override public void listenOffer(long offer, WlConnection.Listener listener) { offerListeners.put(offer, listener); }
        @Override public int offerVersion(long offer) { return 3; }
        @Override public void offerAccept(long offer, int serial, String mime) { requests.add("accept:" + serial + ":" + mime); }
        @Override public void offerSetActions(long offer, int mask, int preferred) { requests.add("set_actions:" + mask + ":" + preferred); }
        @Override public byte[] offerReceive(long offer, String mime) {
            requests.add("receive:" + mime);
            return receivePayloads.getOrDefault(mime, new byte[0]);
        }
        @Override public void offerFinish(long offer) { requests.add("finish"); }
        @Override public void offerDestroy(long offer) { requests.add("offer_destroy:" + offer); }
        @Override public long createDataSource(long manager, WlConnection.Listener listener) {
            long id = nextId++;
            sourceListeners.put(id, listener);
            requests.add("create_data_source:" + id);
            return id;
        }
        @Override public int sourceVersion(long source) { return 3; }
        @Override public void sourceOffer(long source, String mime) { requests.add("source_offer:" + mime); }
        @Override public void sourceSetActions(long source, int mask) { requests.add("source_set_actions:" + mask); }
        @Override public void startDrag(long dd, long src, long origin, long icon, int serial) {
            requests.add("start_drag:" + src + ":" + origin + ":" + serial);
        }
        @Override public void sourceDestroy(long source) { requests.add("source_destroy:" + source); }
        @Override public void writeSourceBytes(int fd, java.util.function.Supplier<byte[]> bytes) {
            lastSentBytes = bytes.get();
            requests.add("send_bytes:" + lastSentBytes.length);
        }
    }

    private static WlEvent event(Arena a, WlMessage msg, long... args) {
        MemorySegment seg = a.allocate(8L * Math.max(1, args.length), 8);
        for (int i = 0; i < args.length; i++) seg.set(JAVA_LONG, 8L * i, args[i]);
        return new WlEvent().at(msg, seg.address());
    }

    private static long fx(double v) { return Math.round(v * 256.0); }

    @Test
    void incomingOfferEnterMotionDropSendsAcceptSetActionsReceiveFinishAndDestroy(@TempDir Path dir) throws Throwable {
        Path tmp = dir.resolve("drop.txt");
        byte[] fileBytes = "wayland file".getBytes(StandardCharsets.UTF_8);
        Files.write(tmp, fileBytes);

        FakeWire wire = new FakeWire();
        String uriList = tmp.toUri() + "\r\n";
        wire.receivePayloads.put("text/uri-list", uriList.getBytes(StandardCharsets.UTF_8));
        wire.receivePayloads.put("text/plain;charset=utf-8", "wl text".getBytes(StandardCharsets.UTF_8));

        List<String> eventsLog = new ArrayList<>();
        AtomicReference<byte[]> droppedFileBytes = new AtomicReference<>();
        WindowEvents events = new WindowEvents() {
            @Override public DropEffect dragEnter(double x, double y, int mods, DragData data) {
                eventsLog.add("enter:" + x + "," + y + ":" + String.join(",", data.formats()));
                return DropEffect.COPY;
            }
            @Override public DropEffect dragOver(double x, double y, int mods, DragData data) {
                eventsLog.add("over:" + x + "," + y);
                return DropEffect.MOVE;
            }
            @Override public void dragLeave() { eventsLog.add("leave"); }
            @Override public DropEffect dragDrop(double x, double y, int mods, DragData data) {
                eventsLog.add("drop:" + data.readString("text/plain") + ":" + data.files().get(0).name());
                droppedFileBytes.set(read(data.files().get(0)));
                return DropEffect.MOVE;
            }
        };

        WaylandDataDevice.TargetSurface target = new WaylandDataDevice.TargetSurface() {
            @Override public WindowEvents events() { return events; }
            @Override public long surface() { return 42L; }
            @Override public int bufferScale() { return 2; }
            @Override public int contentY() { return 10; }
        };

        try (WaylandDataDevice dd = new WaylandDataDevice(wire, 1L, 2L, s -> s == 42L ? target : null, () -> 0, () -> 77);
             Arena a = Arena.ofConfined()) {
            long offer = 300L;
            wire.deviceListener.event(100L, WlProtocol.WL_DATA_DEVICE_EV_DATA_OFFER,
                    event(a, WlProtocol.WL_DATA_DEVICE.event(WlProtocol.WL_DATA_DEVICE_EV_DATA_OFFER), offer));
            WlConnection.Listener ol = wire.offerListeners.get(offer);
            ol.event(offer, WlProtocol.WL_DATA_OFFER_EV_OFFER,
                    event(a, WlProtocol.WL_DATA_OFFER.event(WlProtocol.WL_DATA_OFFER_EV_OFFER),
                            a.allocateFrom("text/uri-list").address()));
            ol.event(offer, WlProtocol.WL_DATA_OFFER_EV_OFFER,
                    event(a, WlProtocol.WL_DATA_OFFER.event(WlProtocol.WL_DATA_OFFER_EV_OFFER),
                            a.allocateFrom("text/plain;charset=utf-8").address()));
            ol.event(offer, WlProtocol.WL_DATA_OFFER_EV_SOURCE_ACTIONS,
                    event(a, WlProtocol.WL_DATA_OFFER.event(WlProtocol.WL_DATA_OFFER_EV_SOURCE_ACTIONS), 3));

            wire.deviceListener.event(100L, WlProtocol.WL_DATA_DEVICE_EV_ENTER,
                    event(a, WlProtocol.WL_DATA_DEVICE.event(WlProtocol.WL_DATA_DEVICE_EV_ENTER),
                            99, 42L, fx(20), fx(30), offer));
            assertTrue(wire.requests.stream().noneMatch(r -> r.startsWith("receive:")), "enter では receive しない");

            wire.deviceListener.event(100L, WlProtocol.WL_DATA_DEVICE_EV_MOTION,
                    event(a, WlProtocol.WL_DATA_DEVICE.event(WlProtocol.WL_DATA_DEVICE_EV_MOTION),
                            1000, fx(25), fx(35)));
            assertTrue(wire.requests.stream().noneMatch(r -> r.startsWith("receive:")), "motion では receive しない");

            wire.deviceListener.event(100L, WlProtocol.WL_DATA_DEVICE_EV_DROP,
                    event(a, WlProtocol.WL_DATA_DEVICE.event(WlProtocol.WL_DATA_DEVICE_EV_DROP)));

            assertEquals(List.of(
                    "enter:40.0,40.0:text/plain,text/uri-list",
                    "over:50.0,50.0",
                    "drop:wl text:drop.txt"), eventsLog);
            assertArrayEquals(fileBytes, droppedFileBytes.get());
            assertTrue(wire.requests.contains("accept:99:text/uri-list"));
            assertTrue(wire.requests.contains("set_actions:3:1"));
            assertTrue(wire.requests.contains("set_actions:3:2"));
            assertTrue(wire.requests.contains("receive:text/uri-list"));
            assertTrue(wire.requests.contains("receive:text/plain;charset=utf-8"));
            assertTrue(wire.requests.contains("finish"));
            assertTrue(wire.requests.contains("offer_destroy:300"));
        }
    }

    @Test
    void outgoingSourceHandlesSendFinishedAndCancelled() throws Throwable {
        FakeWire wire = new FakeWire();
        List<DropEffect> outcomes = new ArrayList<>();
        try (WaylandDataDevice dd = new WaylandDataDevice(wire, 1L, 2L, s -> null, () -> 0, () -> 88);
             Arena a = Arena.ofConfined()) {
            DragData data = DragData.builder()
                    .allowedEffects(EnumSet.of(DropEffect.COPY, DropEffect.MOVE))
                    .string("text/plain", "hello wayland")
                    .build();
            assertTrue(dd.startDragSurface(42L, data, outcomes::add));
            assertTrue(wire.requests.contains("create_data_source:500"));
            assertTrue(wire.requests.contains("source_offer:text/plain;charset=utf-8"));
            assertTrue(wire.requests.contains("source_offer:text/plain"));
            assertTrue(wire.requests.contains("source_set_actions:3"));
            assertTrue(wire.requests.contains("start_drag:500:42:88"));

            WlConnection.Listener sl = wire.sourceListeners.get(500L);
            sl.event(500L, WlProtocol.WL_DATA_SOURCE_EV_SEND,
                    event(a, WlProtocol.WL_DATA_SOURCE.event(WlProtocol.WL_DATA_SOURCE_EV_SEND),
                            a.allocateFrom("text/plain;charset=utf-8").address(), 12));
            assertEquals("hello wayland", new String(wire.lastSentBytes, StandardCharsets.UTF_8));
            sl.event(500L, WlProtocol.WL_DATA_SOURCE_EV_ACTION,
                    event(a, WlProtocol.WL_DATA_SOURCE.event(WlProtocol.WL_DATA_SOURCE_EV_ACTION),
                            WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_MOVE));
            sl.event(500L, WlProtocol.WL_DATA_SOURCE_EV_DND_FINISHED,
                    event(a, WlProtocol.WL_DATA_SOURCE.event(WlProtocol.WL_DATA_SOURCE_EV_DND_FINISHED)));
            assertEquals(List.of(DropEffect.MOVE), outcomes);
            assertTrue(wire.requests.contains("source_destroy:500"));

            // キャンセル経路
            assertTrue(dd.startDragSurface(42L, data, outcomes::add));
            WlConnection.Listener sl2 = wire.sourceListeners.get(501L);
            sl2.event(501L, WlProtocol.WL_DATA_SOURCE_EV_CANCELLED,
                    event(a, WlProtocol.WL_DATA_SOURCE.event(WlProtocol.WL_DATA_SOURCE_EV_CANCELLED)));
            assertEquals(List.of(DropEffect.MOVE, DropEffect.NONE), outcomes);
            assertTrue(wire.requests.contains("source_destroy:501"));
        }
    }

    private static byte[] read(io.github.bulixengine.platform.window.DragFile file) {
        try {
            return file.readBytes();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}

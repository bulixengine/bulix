package io.github.bulixengine.desktop.wayland;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.desktop.wayland.native_calls.WaylandHandles;
import io.github.bulixengine.desktop.wayland.native_calls.Wl;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlConnection;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlEvent;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlProtocol;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DragFile;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.WindowEvents;
import java.io.ByteArrayOutputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.LongFunction;
import java.util.function.Supplier;

/**
 * Wayland の {@code wl_data_device}・{@code wl_data_offer}・{@code wl_data_source} による
 * ドラッグ＆ドロップ（BX-361G）。
 *
 * <p>通信口を {@link Wire} に切り出し、実接続（{@link RealWire}）と偽の接続（試験）で同じ処理を通す。
 * {@code enter} / {@code motion} では {@code receive} を呼ばずメタデータだけを使い、{@code drop} のときだけ
 * {@code receive} で中身を読んで {@code finish} → {@code destroy} の順で返す。</p>
 */
final class WaylandDataDevice implements AutoCloseable {

    interface TargetSurface {
        WindowEvents events();
        long surface();
        int bufferScale();
        int contentY();
    }

    interface Wire {
        long createDataDevice(long manager, long seat, WlConnection.Listener listener);
        void releaseDataDevice(long dataDevice);
        void listenOffer(long offer, WlConnection.Listener listener);
        int offerVersion(long offer);
        void offerAccept(long offer, int serial, String mime);
        void offerSetActions(long offer, int dndActions, int preferredAction);
        byte[] offerReceive(long offer, String mime);
        void offerFinish(long offer);
        void offerDestroy(long offer);
        long createDataSource(long manager, WlConnection.Listener listener);
        int sourceVersion(long source);
        void sourceOffer(long source, String mime);
        void sourceSetActions(long source, int dndActions);
        void startDrag(long dataDevice, long source, long originSurface, long iconSurface, int serial);
        void sourceDestroy(long source);
        /** {@code bytes} を受け手へ書いて {@code fd} を閉じる（{@code bytes} が投げても閉じる）。 */
        void writeSourceBytes(int fd, Supplier<byte[]> bytes);
    }

    /** 届いたドラッグ 1 つ（{@link #mine} が持つ）。 */
    private final class OfferState implements AutoCloseable {
        final long proxy;
        final Set<String> mimes = new LinkedHashSet<>();
        int sourceActions = WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_COPY;
        int selectedAction = WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_NONE;
        int enterSerial;
        double lastX, lastY;
        TargetSurface target;
        boolean accepted;

        OfferState(long proxy) {
            this.proxy = proxy;
        }

        @Override
        public void close() {
            offers.remove(proxy);
            if (activeOffer == this) activeOffer = null;
            wire.offerDestroy(proxy);
        }
    }

    /** 始めたドラッグ 1 つ（{@link #mine} が持つ）。閉じると、結果 {@link #effect} を 1 度だけ知らせる。 */
    private final class SourceState implements AutoCloseable {
        final long proxy;
        final DragData data;
        final Consumer<DropEffect> onComplete;
        int selectedAction = WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_NONE;
        DropEffect effect = DropEffect.NONE;

        SourceState(long proxy, DragData data, Consumer<DropEffect> onComplete) {
            this.proxy = proxy;
            this.data = data;
            this.onComplete = onComplete;
        }

        @Override
        public void close() {
            if (activeSource == this) activeSource = null;
            OwnedResources end = new OwnedResources();
            end.own(() -> onComplete.accept(effect));
            end.own(() -> wire.sourceDestroy(proxy));
            end.close();
        }
    }

    private final Wire wire;
    private final OwnedResources mine = new OwnedResources();
    private final long manager;
    private final long dataDevice;
    private final LongFunction<TargetSurface> targets;
    private final IntSupplier mods;
    private final IntSupplier buttonSerial;
    private final Map<Long, OfferState> offers = new HashMap<>();
    private OfferState activeOffer;
    private SourceState activeSource;

    WaylandDataDevice(Wire wire, long manager, long seat,
                      LongFunction<TargetSurface> targets, IntSupplier mods, IntSupplier buttonSerial) {
        this.wire = wire;
        this.manager = manager;
        this.targets = targets;
        this.mods = mods;
        this.buttonSerial = buttonSerial;
        this.dataDevice = wire.createDataDevice(manager, seat, this::onDataDevice);
        mine.own(() -> wire.releaseDataDevice(dataDevice));
    }

    static WaylandDataDevice attach(WlConnection connection, WaylandGlobals globals, WaylandSeat seat,
                                    LongFunction<WaylandWindow> windows) {
        if (globals.dataDeviceManager == 0L || globals.seat == 0L) return null;
        return new WaylandDataDevice(
                new RealWire(connection),
                globals.dataDeviceManager,
                globals.seat,
                surface -> {
                    WaylandWindow w = windows.apply(surface);
                    return w == null ? null : new WindowTarget(w);
                },
                seat::mods,
                seat::buttonSerial);
    }

    void onDataDevice(long proxy, int opcode, WlEvent e) {
        switch (opcode) {
            case WlProtocol.WL_DATA_DEVICE_EV_DATA_OFFER -> {
                long offerProxy = e.o(0);
                OfferState st = new OfferState(offerProxy);
                wire.listenOffer(offerProxy, (p, op, ev) -> onOffer(st, op, ev));
                offers.put(offerProxy, mine.own(st));
            }
            case WlProtocol.WL_DATA_DEVICE_EV_ENTER -> {
                int serial = e.i(0);
                TargetSurface target = targets.apply(e.o(1));
                double x = e.f(2);
                double y = e.f(3);
                long offerProxy = e.o(4);
                OfferState st = offers.get(offerProxy);
                if (activeOffer != st) mine.release(activeOffer);
                activeOffer = st;
                if (st == null || target == null) return;
                st.enterSerial = serial;
                st.target = target;
                st.lastX = x;
                st.lastY = y;
                DragData meta = buildMeta(st);
                DropEffect eff = target.events().dragEnter(px(target, x), py(target, y), mods.getAsInt(), meta);
                respond(st, eff);
            }
            case WlProtocol.WL_DATA_DEVICE_EV_MOTION -> {
                OfferState st = activeOffer;
                if (st == null || st.target == null) return;
                double x = e.f(1);
                double y = e.f(2);
                st.lastX = x;
                st.lastY = y;
                DragData meta = buildMeta(st);
                DropEffect eff = st.target.events().dragOver(px(st.target, x), py(st.target, y), mods.getAsInt(), meta);
                respond(st, eff);
            }
            case WlProtocol.WL_DATA_DEVICE_EV_LEAVE -> {
                OfferState st = activeOffer;
                activeOffer = null;
                if (st == null) return;
                lastly(st, () -> {
                    if (st.target != null) st.target.events().dragLeave();
                });
            }
            case WlProtocol.WL_DATA_DEVICE_EV_DROP -> {
                OfferState st = activeOffer;
                activeOffer = null;
                if (st != null) lastly(st, () -> drop(st));
            }
            case WlProtocol.WL_DATA_DEVICE_EV_SELECTION -> {
                OfferState st = offers.get(e.o(0));
                if (st != activeOffer) mine.release(st);
            }
            default -> {
            }
        }
    }

    /** {@code last} をして（投げても）、済んだドラッグ {@code st} を返す（返さないと、渡す側が待ち続ける）。 */
    private void lastly(OfferState st, Runnable last) {
        OwnedResources end = new OwnedResources();
        end.own(() -> mine.release(st));
        end.own(last::run);
        end.close();
    }

    private void drop(OfferState st) {
        if (st.target == null) return;
        if (!st.accepted) {
            st.target.events().dragLeave();
            return;
        }
        DropEffect result = st.target.events().dragDrop(px(st.target, st.lastX), py(st.target, st.lastY), mods.getAsInt(), readFullData(st));
        if (result != DropEffect.NONE && wire.offerVersion(st.proxy) >= 3) wire.offerFinish(st.proxy);
    }

    private void onOffer(OfferState st, int opcode, WlEvent e) {
        switch (opcode) {
            case WlProtocol.WL_DATA_OFFER_EV_OFFER -> {
                String mime = e.s(0);
                if (mime != null && !mime.isEmpty()) st.mimes.add(mime);
            }
            case WlProtocol.WL_DATA_OFFER_EV_SOURCE_ACTIONS -> st.sourceActions = e.i(0);
            case WlProtocol.WL_DATA_OFFER_EV_ACTION -> st.selectedAction = e.i(0);
            default -> {
            }
        }
    }

    private void respond(OfferState st, DropEffect eff) {
        int mask = wlActions(buildAllowed(st.sourceActions));
        int preferred = toWlAction(eff);
        String mime = eff != DropEffect.NONE ? pickMime(st.mimes) : null;
        st.accepted = mime != null && eff != DropEffect.NONE;
        wire.offerAccept(st.proxy, st.enterSerial, st.accepted ? mime : null);
        if (wire.offerVersion(st.proxy) >= 3) {
            int chosen = st.accepted ? preferred : WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_NONE;
            wire.offerSetActions(st.proxy, mask, chosen);
        }
    }

    private DragData buildMeta(OfferState st) {
        DragData.Builder b = DragData.builder().allowedEffects(buildAllowed(st.sourceActions));
        String textMime = pickTextMime(st.mimes);
        if (textMime != null) b.lazyString("text/plain", () -> "");
        if (st.mimes.contains("text/uri-list")) b.lazyString("text/uri-list", () -> "");
        if (st.mimes.contains("text/html")) b.lazyString("text/html", () -> "");
        return b.build();
    }

    private DragData readFullData(OfferState st) {
        DragData.Builder b = DragData.builder().allowedEffects(buildAllowed(st.sourceActions));
        if (st.mimes.contains("text/uri-list")) {
            byte[] raw = wire.offerReceive(st.proxy, "text/uri-list");
            String uriList = new String(raw, StandardCharsets.UTF_8);
            b.string("text/uri-list", uriList);
            for (Path p : parseFileUris(uriList)) {
                b.file(DragFile.ofPath(p));
            }
        }
        String textMime = pickTextMime(st.mimes);
        if (textMime != null) {
            byte[] raw = wire.offerReceive(st.proxy, textMime);
            b.string("text/plain", new String(raw, StandardCharsets.UTF_8));
        }
        if (st.mimes.contains("text/html")) {
            byte[] raw = wire.offerReceive(st.proxy, "text/html");
            b.string("text/html", new String(raw, StandardCharsets.UTF_8));
        }
        return b.build();
    }

    boolean startDrag(WaylandWindow origin, DragData data, Consumer<DropEffect> onComplete) {
        return origin != null && startDragSurface(origin.surface(), data, onComplete);
    }

    boolean startDragSurface(long originSurface, DragData data, Consumer<DropEffect> onComplete) {
        if (mine.isClosed() || originSurface == 0L || data == null) return false;
        mine.release(activeSource); // 前のドラッグは、受け取られずに終わる
        SourceState[] holder = new SourceState[1];
        long proxy = wire.createDataSource(manager, (p, op, ev) -> {
            SourceState st = holder[0];
            if (st != null) onSource(st, op, ev);
        });
        try {
            for (String mime : outgoingMimes(data)) wire.sourceOffer(proxy, mime);
            if (wire.sourceVersion(proxy) >= 3) wire.sourceSetActions(proxy, wlActions(data.allowedEffects()));
            wire.startDrag(dataDevice, proxy, originSurface, 0L, buttonSerial.getAsInt());
        } catch (RuntimeException | Error e) { // 始まっていないので、結果は知らせない
            OwnedResources made = new OwnedResources();
            made.own(() -> wire.sourceDestroy(proxy));
            made.closeAfter(e);
            throw e;
        }
        activeSource = holder[0] = mine.own(new SourceState(proxy, data, onComplete));
        return true;
    }

    private void onSource(SourceState st, int opcode, WlEvent e) {
        switch (opcode) {
            case WlProtocol.WL_DATA_SOURCE_EV_SEND -> {
                String mime = e.s(0);
                int fd = e.i(1);
                wire.writeSourceBytes(fd, () -> encodeOutgoing(st.data, mime));
            }
            case WlProtocol.WL_DATA_SOURCE_EV_ACTION -> st.selectedAction = e.i(0);
            case WlProtocol.WL_DATA_SOURCE_EV_DND_FINISHED -> finishSource(st, fromWlAction(st.selectedAction));
            case WlProtocol.WL_DATA_SOURCE_EV_CANCELLED -> finishSource(st, DropEffect.NONE);
            default -> {
            }
        }
    }

    private void finishSource(SourceState st, DropEffect effect) {
        st.effect = effect;
        mine.release(st);
    }

    void windowClosed(WaylandWindow w) {
        if (activeOffer != null && activeOffer.target instanceof WindowTarget wt && wt.window == w) mine.release(activeOffer);
    }

    @Override
    public void close() {
        mine.close();
    }

    private static double px(TargetSurface t, double sx) { return sx * t.bufferScale(); }
    private static double py(TargetSurface t, double sy) { return (sy - t.contentY()) * t.bufferScale(); }

    private static String pickTextMime(Set<String> mimes) {
        if (mimes.contains("text/plain;charset=utf-8")) return "text/plain;charset=utf-8";
        if (mimes.contains("text/plain")) return "text/plain";
        return null;
    }

    private static String pickMime(Set<String> mimes) {
        if (mimes.contains("text/uri-list")) return "text/uri-list";
        String text = pickTextMime(mimes);
        if (text != null) return text;
        if (mimes.contains("text/html")) return "text/html";
        return mimes.isEmpty() ? null : mimes.iterator().next();
    }

    private static List<String> outgoingMimes(DragData data) {
        Set<String> out = new LinkedHashSet<>();
        if (data.hasFormat("text/plain")) {
            out.add("text/plain;charset=utf-8");
            out.add("text/plain");
        }
        boolean hasFilePaths = data.files().stream().anyMatch(f -> f.path() != null);
        if (data.hasFormat("text/uri-list") || hasFilePaths) {
            out.add("text/uri-list");
        }
        if (data.hasFormat("text/html")) {
            out.add("text/html");
        }
        return List.copyOf(out);
    }

    private static byte[] encodeOutgoing(DragData data, String mime) {
        if (mime == null) return new byte[0];
        if ("text/uri-list".equals(mime)) {
            String existing = data.readString("text/uri-list");
            if (existing != null && !existing.isEmpty()) return existing.getBytes(StandardCharsets.UTF_8);
            StringBuilder sb = new StringBuilder();
            for (DragFile f : data.files()) {
                if (f.path() != null) sb.append(f.path().toUri()).append("\r\n");
            }
            return sb.toString().getBytes(StandardCharsets.UTF_8);
        }
        if (mime.startsWith("text/plain")) {
            String text = data.readString("text/plain");
            return text != null ? text.getBytes(StandardCharsets.UTF_8) : new byte[0];
        }
        String other = data.readString(mime);
        return other != null ? other.getBytes(StandardCharsets.UTF_8) : new byte[0];
    }

    static List<Path> parseFileUris(String uriList) {
        List<Path> out = new ArrayList<>();
        if (uriList == null || uriList.isEmpty()) return out;
        for (String raw : uriList.replace("\r\n", "\n").replace('\r', '\n').split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (!line.startsWith("file:")) continue;
            try {
                out.add(Path.of(URI.create(line)));
            } catch (IllegalArgumentException ignored) {
                // 不正な URI は無視する
            }
        }
        return out;
    }

    static Set<DropEffect> buildAllowed(int wlMask) {
        EnumSet<DropEffect> set = EnumSet.noneOf(DropEffect.class);
        if ((wlMask & WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_COPY) != 0) set.add(DropEffect.COPY);
        if ((wlMask & WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_MOVE) != 0) set.add(DropEffect.MOVE);
        if ((wlMask & WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_ASK) != 0) set.add(DropEffect.COPY);
        return set;
    }

    static int wlActions(Set<DropEffect> effects) {
        int mask = WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_NONE;
        if (effects.contains(DropEffect.COPY)) mask |= WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_COPY;
        if (effects.contains(DropEffect.MOVE)) mask |= WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_MOVE;
        return mask;
    }

    static int toWlAction(DropEffect eff) {
        if (eff == DropEffect.COPY) return WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_COPY;
        if (eff == DropEffect.MOVE) return WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_MOVE;
        return WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_NONE;
    }

    static DropEffect fromWlAction(int action) {
        if (action == WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_COPY) return DropEffect.COPY;
        if (action == WlProtocol.WL_DATA_DEVICE_MANAGER_DND_ACTION_MOVE) return DropEffect.MOVE;
        return DropEffect.NONE;
    }

    private record WindowTarget(WaylandWindow window) implements TargetSurface {
        @Override public WindowEvents events() { return window.events(); }
        @Override public long surface() { return window.surface(); }
        @Override public int bufferScale() { return window.bufferScale(); }
        @Override public int contentY() { return window.contentY(); }
    }

    private static final class RealWire implements Wire {
        private final WlConnection c;

        RealWire(WlConnection c) {
            this.c = c;
        }

        @Override public long createDataDevice(long manager, long seat, WlConnection.Listener listener) {
            return c.req(manager, WlProtocol.WL_DATA_DEVICE_MANAGER_GET_DATA_DEVICE).n().o(seat)
                    .create(WlProtocol.WL_DATA_DEVICE, c.version(manager), listener);
        }
        @Override public void releaseDataDevice(long dataDevice) {
            if (c.version(dataDevice) >= 2) c.req(dataDevice, WlProtocol.WL_DATA_DEVICE_RELEASE).destroy();
            else c.destroyProxy(dataDevice);
        }
        @Override public void listenOffer(long offer, WlConnection.Listener listener) { c.listen(offer, WlProtocol.WL_DATA_OFFER, listener); }
        @Override public int offerVersion(long offer) { return c.version(offer); }
        @Override public void offerAccept(long offer, int serial, String mime) { c.req(offer, WlProtocol.WL_DATA_OFFER_ACCEPT).u(serial).s(mime).send(); }
        @Override public void offerSetActions(long offer, int mask, int preferred) { c.req(offer, WlProtocol.WL_DATA_OFFER_SET_ACTIONS).u(mask).u(preferred).send(); }
        @Override public void offerFinish(long offer) { c.req(offer, WlProtocol.WL_DATA_OFFER_FINISH).send(); }
        @Override public void offerDestroy(long offer) { c.req(offer, WlProtocol.WL_DATA_OFFER_DESTROY).destroy(); }
        @Override public long createDataSource(long manager, WlConnection.Listener listener) {
            return c.req(manager, WlProtocol.WL_DATA_DEVICE_MANAGER_CREATE_DATA_SOURCE).n()
                    .create(WlProtocol.WL_DATA_SOURCE, c.version(manager), listener);
        }
        @Override public int sourceVersion(long source) { return c.version(source); }
        @Override public void sourceOffer(long source, String mime) { c.req(source, WlProtocol.WL_DATA_SOURCE_OFFER).s(mime).send(); }
        @Override public void sourceSetActions(long source, int mask) { c.req(source, WlProtocol.WL_DATA_SOURCE_SET_ACTIONS).u(mask).send(); }
        @Override public void startDrag(long dd, long src, long origin, long icon, int serial) {
            c.req(dd, WlProtocol.WL_DATA_DEVICE_START_DRAG).o(src).o(origin).o(icon).u(serial).send();
        }
        @Override public void sourceDestroy(long source) { c.req(source, WlProtocol.WL_DATA_SOURCE_DESTROY).destroy(); }

        @Override
        public byte[] offerReceive(long offer, String mime) {
            WaylandHandles h = c.handles();
            OwnedResources ends = new OwnedResources(); // 管の両端
            byte[] all;
            try (Arena a = Arena.ofConfined()) {
                MemorySegment pair = a.allocate(8, 4);
                if (!h.pipe(pair.address())) return new byte[0];
                int readFd = pair.get(JAVA_INT, 0), writeFd = pair.get(JAVA_INT, 4);
                ends.own(() -> h.closeDescriptor(readFd));
                AutoCloseable writer = ends.own(() -> h.closeDescriptor(writeFd));
                c.req(offer, WlProtocol.WL_DATA_OFFER_RECEIVE).s(mime).h(writeFd).send();
                ends.release(writer); // こちらの書く側を閉じないと、読む側が終わりを知れない
                h.flush(c.display());
                all = readAll(h, readFd, a);
            } catch (RuntimeException | Error e) {
                ends.closeAfter(e);
                throw e;
            }
            ends.close();
            return all;
        }

        private static byte[] readAll(WaylandHandles h, int fd, Arena a) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MemorySegment buf = a.allocate(4096, 1), poll = a.allocate(8, 4);
            poll.set(JAVA_INT, 0, fd);
            poll.set(java.lang.foreign.ValueLayout.JAVA_SHORT, 4, Wl.POLLIN);
            while (h.poll(poll.address(), 1L, 500) > 0) {
                long n = h.read(fd, buf.address(), buf.byteSize());
                if (n <= 0) break;
                out.writeBytes(buf.asSlice(0, n).toArray(JAVA_BYTE));
            }
            return out.toByteArray();
        }

        @Override
        public void writeSourceBytes(int fd, Supplier<byte[]> bytes) {
            WaylandHandles h = c.handles();
            OwnedResources given = new OwnedResources();
            given.own(() -> h.closeDescriptor(fd));
            try (Arena a = Arena.ofConfined()) {
                MemorySegment all = a.allocateFrom(JAVA_BYTE, bytes.get());
                for (long at = 0; at < all.byteSize(); ) {
                    long n = h.write(fd, all.address() + at, all.byteSize() - at);
                    if (n <= 0) break;
                    at += n;
                }
            } catch (RuntimeException | Error e) {
                given.closeAfter(e);
                throw e;
            }
            given.close();
        }
    }
}

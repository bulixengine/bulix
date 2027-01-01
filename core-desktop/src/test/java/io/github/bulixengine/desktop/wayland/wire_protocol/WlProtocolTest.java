package io.github.bulixengine.desktop.wayland.wire_protocol;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Wayland の呼び出しの表（BX-258 ①）: {@code WlProtocol} は {@code scripts/file-generation/GenWaylandProtocols.java} がプロトコルの XML と使う interface の
 * 一覧から作った生成物のままで、手で直していないこと（生成し直して比べる）。署名は {@code wayland-scanner} が C で吐く表と同じ形で、
 * 引数の interface は表の中にあるものだけを指す。ネイティブは使わない（どの OS でも回る）。
 */
class WlProtocolTest {
    private static final Path GENERATED = Path.of("core-desktop/src/main/java/io/github/bulixengine/desktop/wayland/wire_protocol/WlProtocol.java");

    @Test
    void generatedTableIsUpToDateWithTheXml() throws IOException, InterruptedException {
        Path out = Files.createTempFile("WlProtocol", ".java");
        try {
            String java = ProcessHandle.current().info().command().orElseThrow();
            Process p = new ProcessBuilder(java, "scripts/file-generation/GenWaylandProtocols.java", "scripts/file-generation/wayland", "scripts/file-generation/wayland/wayland-interfaces.txt",
                    out.toString()).redirectErrorStream(true).start();
            String log = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(p.waitFor(2, TimeUnit.MINUTES), "生成が終わらない");
            assertEquals(0, p.exitValue(), log);
            assertEquals(Files.readString(out).replace("\r\n", "\n"), Files.readString(GENERATED).replace("\r\n", "\n"),
                    "WlProtocol.java が生成物と違う（手で直さない。wayland-interfaces.txt を変えたら scripts/file-generation/GenWaylandProtocols.java で生成し直す）");
        } finally {
            Files.deleteIfExists(out);
        }
    }

    @Test
    void theListIsWhatTheTableHolds() throws IOException {
        List<String> listed = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of("scripts/file-generation/wayland/wayland-interfaces.txt"), StandardCharsets.UTF_8)) {
            String s = line.strip();
            if (s.isEmpty() || s.startsWith("#")) continue;
            listed.addAll(Arrays.asList(s.substring(s.indexOf(':') + 1).strip().split("\\s+")));
        }
        assertEquals(listed, WlProtocol.ALL.stream().map(WlInterface::name).toList());
    }

    @Test
    void signaturesMatchWaylandScanner() {
        // wayland-scanner の吐く表（wayland-client-protocol.c ほか）と同じ値
        assertEquals("usun", WlProtocol.WL_REGISTRY.request(WlProtocol.WL_REGISTRY_BIND).signature(), "interface を決めない新しい物");
        assertEquals("?oii", WlProtocol.WL_SURFACE.request(WlProtocol.WL_SURFACE_ATTACH).signature(), "null を許す物");
        assertEquals("3i", WlProtocol.WL_SURFACE.request(WlProtocol.WL_SURFACE_SET_BUFFER_SCALE).signature(), "版 3 から");
        assertEquals("4iiii", WlProtocol.WL_SURFACE.request(WlProtocol.WL_SURFACE_DAMAGE_BUFFER).signature());
        assertEquals("nhi", WlProtocol.WL_SHM.request(WlProtocol.WL_SHM_CREATE_POOL).signature(), "ファイル記述子");
        assertEquals("iia", WlProtocol.XDG_TOPLEVEL.event(WlProtocol.XDG_TOPLEVEL_EV_CONFIGURE).signature(), "配列");
        assertEquals("uff", WlProtocol.WL_POINTER.event(WlProtocol.WL_POINTER_EV_MOTION).signature(), "固定小数");
        assertEquals("8ui", WlProtocol.WL_POINTER.event(WlProtocol.WL_POINTER_EV_AXIS_VALUE120).signature());
        assertEquals(Arrays.asList("wl_buffer", null, null), WlProtocol.WL_SURFACE.request(WlProtocol.WL_SURFACE_ATTACH).types());
        assertEquals(Arrays.asList(null, null, null, null), WlProtocol.WL_REGISTRY.request(WlProtocol.WL_REGISTRY_BIND).types());
        assertTrue(WlProtocol.WL_SURFACE.request(WlProtocol.WL_SURFACE_DESTROY).destructor());
        assertFalse(WlProtocol.WL_SURFACE.request(WlProtocol.WL_SURFACE_COMMIT).destructor());
        assertEquals(3, WlProtocol.WL_SURFACE.request(WlProtocol.WL_SURFACE_SET_BUFFER_SCALE).since());
        assertEquals('a', WlProtocol.XDG_TOPLEVEL.event(WlProtocol.XDG_TOPLEVEL_EV_CONFIGURE).argType(2));
        assertEquals(1, WlProtocol.WL_SHM_FORMAT_XRGB8888);
        assertEquals(4, WlProtocol.XDG_TOPLEVEL_STATE_ACTIVATED);
    }

    @Test
    void argumentInterfacesPointInsideTheTable() {
        Set<String> names = WlProtocol.ALL.stream().map(WlInterface::name).collect(Collectors.toSet());
        for (WlInterface i : WlProtocol.ALL) {
            for (List<WlMessage> ms : List.of(i.requests(), i.events())) {
                for (WlMessage m : ms) {
                    assertEquals(m.argCount(), m.types().size(), i.name() + "." + m.name());
                    for (int k = 0; k < m.argCount(); k++) {
                        String t = m.types().get(k);
                        if (t != null) assertTrue(names.contains(t), i.name() + "." + m.name() + " が表に無い " + t + " を指す");
                        char c = m.argType(k);
                        if (t != null) assertTrue(c == 'o' || c == 'n', i.name() + "." + m.name() + " の物でない引数に interface");
                    }
                }
            }
        }
        // 一覧の外の interface を指す引数は持たない（cursor-shape の zwp_tablet_tool_v2）
        assertNull(WlProtocol.WP_CURSOR_SHAPE_MANAGER_V1.request(WlProtocol.WP_CURSOR_SHAPE_MANAGER_V1_GET_TABLET_TOOL_V2).types().get(1));
    }

    @Test
    void messagesRefuseMismatchedTypes() {
        assertThrows(IllegalArgumentException.class, () -> WlMessage.list("x", "oi", "wl_surface", ""), "引数の interface の数が署名と合わない");
        assertThrows(IllegalArgumentException.class, () -> WlMessage.list("x", "o"), "4 つ組でない");
    }
}

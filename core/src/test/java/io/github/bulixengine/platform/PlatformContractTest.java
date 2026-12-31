package io.github.bulixengine.platform;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.Keys;
import io.github.bulixengine.platform.gpu.CullMode;
import io.github.bulixengine.platform.gpu.FilterMode;
import io.github.bulixengine.platform.gpu.ForwardingGpuSurface;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuSurface;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.TextureDesc;
import io.github.bulixengine.platform.gpu.TextureFormat;
import io.github.bulixengine.platform.gpu.VertexAttr;
import io.github.bulixengine.platform.gpu.VertexFormat;
import io.github.bulixengine.platform.gpu.VertexLayout;
import io.github.bulixengine.platform.gpu.ViewFormat;
import io.github.bulixengine.platform.window.Clipboard;
import io.github.bulixengine.platform.window.KeyCodes;
import io.github.bulixengine.platform.window.PresentTarget;
import io.github.bulixengine.platform.window.WindowSpec;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-365A: 装置の契約（{@code platform}）の振る舞い。公式のモジュールと外の実装者が頼る既定の動き（面の包み・CPU の描画先・キーの値・
 * クリップボード）と、窓の求めがエンジンの内部を運ばないこと。
 */
class PlatformContractTest {

    @Test
    void forwardingSurfaceHandsEveryCallToItsDelegate() {
        List<String> calls = new ArrayList<>();
        GpuSurface inner = (GpuSurface) Proxy.newProxyInstance(GpuSurface.class.getClassLoader(), new Class<?>[]{GpuSurface.class},
                (proxy, m, args) -> {
                    calls.add(m.getName());
                    return switch (m.getReturnType().getName()) {
                        case "boolean" -> true;
                        case "double" -> 2.5;
                        case "long" -> 42L;
                        default -> null;
                    };
                });
        GpuSurface f = new ForwardingGpuSurface(inner) {};
        f.device();
        f.enter();
        f.exit();
        assertTrue(f.enableGpuTiming());
        assertEquals(2.5, f.lastGpuMillis());
        f.onGpuTime(ns -> {});
        f.beginTiming();
        f.endTiming();
        f.waitForHost(7L);
        f.finish();
        f.present(null, 1, 1);
        assertTrue(f.shouldClose());
        f.pollEvents();
        assertEquals(42L, f.windowHandle());
        f.close();
        List<String> all = Arrays.stream(GpuSurface.class.getMethods()).map(java.lang.reflect.Method::getName).distinct().sorted().toList();
        assertEquals(all, calls.stream().distinct().sorted().toList(), "契約の全ての口を中の面へ渡す（足した口を包みが落とさない）");
        assertThrows(IllegalArgumentException.class, () -> new ForwardingGpuSurface(null) {});
    }

    @Test
    void forwardingSurfaceOverridesOnlyWhatItChanges() {
        List<String> closed = new ArrayList<>();
        GpuSurface inner = new GpuSurface() {
            @Override public GpuDevice device() { return null; }
            @Override public void close() { closed.add("inner"); }
        };
        GpuSurface window = new ForwardingGpuSurface(inner) {
            @Override public void close() {
                closed.add("window");
                super.close();
            }
        };
        window.close();
        assertEquals(List.of("window", "inner"), closed);
    }

    @Test
    void softwareTargetBlitsAndHasNoSurface() {
        int[][] got = new int[1][];
        PresentTarget t = PresentTarget.software((argb, w, h) -> got[0] = new int[]{argb[0], w, h});
        assertEquals(PresentTarget.Kind.SOFTWARE, t.kind());
        assertNull(t.surface(), "CPU の描画先は GPU の面を持たない");
        t.blit(new int[]{0xFF00FF00}, 1, 1);
        assertArrayEquals(new int[]{0xFF00FF00, 1, 1}, got[0]);
        t.close();
    }

    @Test
    void gpuTargetsDoNotAcceptPixels() {
        PresentTarget gpu = new PresentTarget() {
            @Override public Kind kind() { return Kind.GPU; }
            @Override public GpuSurface surface() { return null; }
            @Override public void close() { }
        };
        assertThrows(UnsupportedOperationException.class, () -> gpu.blit(new int[1], 1, 1));
    }

    @Test
    void keyCodesAreTheValuesTheEngineMapsToDomKeys() {
        assertEquals("Enter", Keys.domKey(KeyCodes.ENTER, k -> null));
        assertEquals("ArrowLeft", Keys.domKey(KeyCodes.LEFT, k -> null));
        assertEquals("NumpadEnter", Keys.domCode(KeyCodes.KP_ENTER));
        assertEquals(KeyCodes.PAGE_DOWN, Keys.fromDom("PageDown", "PageDown"));
        assertEquals(15, KeyCodes.MOD_SHIFT | KeyCodes.MOD_CONTROL | KeyCodes.MOD_ALT | KeyCodes.MOD_SUPER, "修飾は別々のビット");
    }

    @Test
    void inMemoryClipboardKeepsTheLastText() {
        Clipboard c = Clipboard.inMemory();
        assertEquals("", c.get());
        c.set("こんにちは");
        assertEquals("こんにちは", c.get());
    }

    @Test
    void windowRequestsCarryNoEngineTypes() {
        List<Class<?>> carried = new ArrayList<>();
        for (var f : WindowSpec.class.getDeclaredFields()) carried.add(f.getType());
        for (var m : WindowSpec.class.getMethods()) {
            carried.add(m.getReturnType());
            carried.addAll(List.of(m.getParameterTypes()));
        }
        assertTrue(carried.contains(WindowSpec.Render.class), "型を拾えている");
        for (Class<?> t : carried) {
            assertFalse(t.getName().startsWith("io.github.bulixengine.core.") || t.getName().startsWith("io.github.bulixengine.common."),
                    "窓の求めはエンジンの内部を運ばない（画像の読み方はビューのもの。BX-365A）: " + t.getName());
        }
    }

    @Test
    void vertexLayoutsDescribeTheirAttributes() {
        VertexAttr pos = VertexLayout.SCENE3D.attrs()[0];
        assertEquals(new VertexAttr(0, "aPos", 3, 0), pos);
        assertEquals(32, VertexLayout.SCENE3D.strideBytes());
        assertEquals(VertexFormat.FLOAT32, pos.format());
        assertEquals(new VertexAttr(3, "aColor", 4, 24, VertexFormat.UNORM8), VertexLayout.SCENE3D.attrs()[3]);
        assertEquals(new VertexAttr(1, "aNorm", 2, 12, VertexFormat.UNORM16), VertexLayout.SCENE3D.attrs()[1]);
        assertEquals(List.of(4, 1, 2), Arrays.stream(VertexFormat.values()).map(f -> f.bytesPerComponent).toList());
        for (VertexFormat f : List.of(VertexFormat.UNORM8, VertexFormat.UNORM16)) for (int n : new int[] {1, 3}) {
            assertThrows(IllegalArgumentException.class, () -> new VertexAttr(0, "a", n, 0, f), f + " の成分の数は 2 か 4");
        }
        assertThrows(IllegalArgumentException.class, () -> new TextureDesc(1, 1, TextureFormat.RGBA8_SRGB, true, 1, FilterMode.LINEAR), "描画先にできない");
        assertEquals(0, VertexLayout.NONE.attrs().length);
    }

    /**
     * 装置の記述の列挙は、装置の実装（:core-gl・:core-vulkan）と利用者の拡張が同じ値で話す契約。描画で確かめる契約の試験
     * （GpuDeviceContract を回す GlDeviceContractTest・VkDeviceContractTest）は装置のモジュールにある（BX-367D）ので、値はここで固める。
     */
    @Test
    void deviceDescriptionEnumsKeepTheirValues() {
        assertEquals(List.of(CullMode.NONE, CullMode.BACK), List.of(CullMode.values()));
        assertEquals(List.of(4, 4, 1, 8, 4), Arrays.stream(TextureFormat.values()).map(f -> f.bytesPerPixel).toList(), "RGBA8・RGBA8_SRGB・R8・RGBA16F・DEPTH24 の画素の大きさ");
        assertEquals(List.of(ViewFormat.FLOAT32, ViewFormat.INT32, ViewFormat.HALF16, ViewFormat.RGBA_FLOAT32, ViewFormat.RGBA_INT32),
                List.of(ViewFormat.values()));
    }
}

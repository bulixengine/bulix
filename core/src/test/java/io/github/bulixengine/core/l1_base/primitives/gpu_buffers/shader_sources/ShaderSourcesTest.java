package io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources;

import io.github.bulixengine.spi.gpu.description.Glsl;
import io.github.bulixengine.spi.gpu.description.ShaderProgram;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

/** BX-127: シェーダーの源は版の行を持たず、前置き（{@link Glsl}）が付けるだけ。API ごとの違いは前置きに閉じ、ビルド時に SPIR-V を検証する。 */
class ShaderSourcesTest {
    /** GLSL の源を持つ型（BX-242 で ShaderSources を役割で 3 つに分けた）。 */
    private static final java.util.List<Class<?>> SOURCES = java.util.List.of(ShaderSources.class, LayerShaderSources.class, Scene3DShaderSources.class);

    private static final String SPIRV_DIR = "io/github/bulixengine/spi/gpu/description/spirv/";

    @Test
    void sourcesCarryNoVersionLineAndThePreambleAddsExactlyOne() throws Exception {
        int n = 0;
        for (Field f : SOURCES.stream().flatMap(c -> java.util.Arrays.stream(c.getDeclaredFields())).toList()) {
            if (!Modifier.isStatic(f.getModifiers()) || !Modifier.isPublic(f.getModifiers()) || f.getType() != String.class) continue;
            String src = (String) f.get(null);
            n++;
            assertFalse(src.contains("#version"), f.getName() + ": 源に版の行を書かない");
            String gl = Glsl.gl150(src);
            assertTrue(gl.startsWith("#version 150\n"), f.getName());
            assertEquals(1, gl.split("#version", -1).length - 1, f.getName() + ": GL 版の行は前置きの 1 つだけ");
            String vk = Glsl.vk450(src);
            assertTrue(vk.startsWith("#version 450\n"), f.getName());
            assertEquals(1, vk.split("#version", -1).length - 1, f.getName() + ": VK 版の行は前置きの 1 つだけ");
        }
        assertEquals(12, n, "ANIMATION・矩形 2・テクスチャ 2・貼るだけ 2・合成・3D 2・3D の影 1・3D の仕上げ 1");
    }

    /** 3D のシェーダーは、どの種類でも同じ名前の定数が同じ位置にあり、描画器は 1 つの塊を書けばよい（BX-405C）。 */
    @Test
    void everyKindOf3dShaderReadsTheSameConstants() {
        assertEquals(Scene3DKind.values().length * 2, Scene3DPrograms.all().size());
        for (var program : Scene3DPrograms.all()) {
            int[] at = program.std140Offsets();
            for (int i = 0; i < at.length; i++) assertEquals(Scene3DPrograms.offset(program.uniforms().get(i).name()), at[i], program.id() + " " + program.uniforms().get(i).name());
            assertTrue(program.uniformBytes() <= Scene3DPrograms.uniformBytes(), program.id());
        }
    }

    @Test
    void everyEntryPointIsDeclaredOnce() throws Exception {
        for (String name : new String[]{"RECT_VERTEX", "RECT_FRAGMENT", "TEX_VERT", "TEX_FRAG", "FX_FRAG", "SCENE3D_VERTEX", "SCENE3D_FRAGMENT", "SCENE3D_DEPTH_FRAGMENT", "POST_FRAGMENT"}) {
            String src = null;
            for (Class<?> c : SOURCES) {
                try {
                    src = (String) c.getField(name).get(null);
                } catch (NoSuchFieldException e) {
                    continue;
                }
            }
            assertEquals(1, src.split("void\\s+main\\s*\\(\\s*\\)", -1).length - 1, name);
        }
    }

    @Test
    void everyProgramHasValidStd140LayoutAndBuildTimeSpirvWithoutShadercAtRuntime() throws Exception {
        // runtime / test クラスパスに lwjgl-shaderc が混入していないこと（ビルド時専用）
        assertThrows(ClassNotFoundException.class, () -> Class.forName("org.lwjgl.util.shaderc.Shaderc"));

        ClassLoader cl = ShaderSourcesTest.class.getClassLoader();
        for (ShaderProgram p : ShaderPrograms.all()) {
            // std140 UBO レイアウト検証
            int[] offsets = p.std140Offsets();
            assertEquals(p.uniforms().size(), offsets.length, p.id());
            int prevEnd = 0;
            for (int i = 0; i < offsets.length; i++) {
                ShaderProgram.Uniform u = p.uniforms().get(i);
                assertEquals(0, offsets[i] % u.type().std140Align, p.id() + "." + u.name() + " align");
                assertTrue(offsets[i] >= prevEnd, p.id() + "." + u.name() + " non-overlap");
                prevEnd = offsets[i] + u.bytes();
            }
            if (!p.uniforms().isEmpty()) {
                assertTrue(p.uniformBlockBytes() >= prevEnd, p.id() + " blockBytes");
                assertEquals(0, p.uniformBlockBytes() % 16, p.id() + " 16B padded");
            }

            // GL / VK 双方で PassParams と SPIR-V バイナリが揃っていること
            for (String stage : new String[]{"vert", "frag"}) {
                String body = stage.equals("vert") ? p.vertexBody() : p.fragmentBody();
                assertTrue(Glsl.gl150(body).contains("PassParams"), p.id() + "." + stage + " gl PassParams");
                assertTrue(Glsl.vk450(body).contains("PassParams"), p.id() + "." + stage + " vk PassParams");

                String spvPath = SPIRV_DIR + p.id() + "." + stage + ".spv";
                byte[] spv;
                try (InputStream in = cl.getResourceAsStream(spvPath)) {
                    assertNotNull(in, "SPIR-V リソースが見つからない: " + spvPath);
                    spv = in.readAllBytes();
                }
                assertTrue(spv.length >= 20 && (spv.length % 4) == 0, spvPath + " size=" + spv.length);
                ByteBuffer hdr = ByteBuffer.wrap(spv, 0, 20).order(ByteOrder.LITTLE_ENDIAN);
                assertEquals(0x07230203, hdr.getInt(0), spvPath + " magic");
                assertTrue(hdr.getInt(4) >= 0x00010000, spvPath + " version");
            }
        }
    }
}

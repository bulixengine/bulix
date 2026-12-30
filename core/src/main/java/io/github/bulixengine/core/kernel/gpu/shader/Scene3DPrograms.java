package io.github.bulixengine.core.kernel.gpu.shader;

import io.github.bulixengine.platform.gpu.RecordView;
import io.github.bulixengine.platform.gpu.ShaderProgram;
import io.github.bulixengine.platform.gpu.ShaderProgram.Uniform;
import io.github.bulixengine.platform.gpu.ShaderProgram.UniformType;
import io.github.bulixengine.platform.gpu.ViewFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * 3D の物を描くシェーダー（M9-13C）: 1 つの源（{@link Scene3DShaderSources}）から、種類 {@link Scene3DKind} × 骨の有無だけを作り分ける。その種類の材質が
 * 使わない計算と、頂点から画素へ渡す値を持たない。画像・霧・切り抜きの有無は、種類を増やさず、定数で分ける。
 */
public final class Scene3DPrograms {
    private Scene3DPrograms() {}

    /** どの種類も使う定数。vec3 は std140 の 16 B 整列を明示するため vec4 で渡す。 */
    private static final List<Uniform> COMMON = List.of(new Uniform("uViewProj", UniformType.MAT4), new Uniform("uCameraPos", UniformType.VEC4),
            new Uniform("uFog", UniformType.VEC4), new Uniform("uFogColor", UniformType.VEC4), new Uniform("uDisplay", UniformType.INT),
            new Uniform("uFlags", UniformType.INT), new Uniform("uCutoff", UniformType.FLOAT), new Uniform("uSkinBase", UniformType.INT));
    /** 続けて、照明を受ける種類だけが使う定数。 */
    private static final List<Uniform> LIGHTING = List.of(new Uniform("uLightDir", UniformType.VEC4), new Uniform("uLightColor", UniformType.VEC4),
            new Uniform("uAmbientColor", UniformType.VEC4), new Uniform("uBlockLight", UniformType.VEC4), new Uniform("uShadow", UniformType.VEC4_ARRAY, 3),
            new Uniform("uShadowInfo", UniformType.VEC4), new Uniform("uExtra", UniformType.VEC4_ARRAY, 24), new Uniform("uExtraCount", UniformType.INT));

    private static final List<ShaderProgram> ALL = programs();

    private static List<ShaderProgram> programs() {
        List<ShaderProgram> out = new ArrayList<>();
        for (Scene3DKind kind : Scene3DKind.values()) {
            for (int skin = 0; skin < 2; skin++) {
                String defines = (kind == Scene3DKind.UNLIT ? "" : "#define EF_" + kind + "\n") + (skin == 0 ? "" : "#define EF_SKIN\n");
                List<Uniform> uniforms = new ArrayList<>(COMMON);
                if (kind == Scene3DKind.LIT) uniforms.addAll(LIGHTING);
                List<RecordView> records = new ArrayList<>(List.of(new RecordView("uInstanceTboF", 0, ViewFormat.RGBA_FLOAT32, 8),
                        new RecordView("uInstanceTboI", 0, ViewFormat.RGBA_INT32, 9)));
                if (skin != 0) records.add(new RecordView("uSkin", 1, ViewFormat.RGBA_INT32, 10));
                out.add(new ShaderProgram("scene3d_" + kind.name().toLowerCase(java.util.Locale.ROOT) + (skin == 0 ? "" : "_skin"),
                        defines + inputs(kind) + Scene3DShaderSources.SCENE3D_VERTEX,
                        defines + (kind == Scene3DKind.DEPTH ? Scene3DShaderSources.SCENE3D_DEPTH_FRAGMENT : Scene3DShaderSources.SCENE3D_FRAGMENT), List.copyOf(uniforms),
                        List.of("uBaseTex", "uLightMap", "uShadowMap").subList(0, kind == Scene3DKind.LIT ? 3 : kind == Scene3DKind.UNLIT ? 2 : 1), 1, List.copyOf(records)));
            }
        }
        return List.copyOf(out);
    }

    /** 種類によっては読まない頂点の入力の宣言（読まないものは宣言しない: Vulkan は、宣言した入力だけを頂点の並びから渡す）。 */
    private static String inputs(Scene3DKind kind) {
        return (kind == Scene3DKind.LIT ? "EF_LOC(1) in vec3 aNorm;\n" : "") + (kind == Scene3DKind.LIT || kind == Scene3DKind.UNLIT ? "EF_LOC(4) in vec2 aLight;\n" : "");
    }

    /** 種類 {@code kind} の、骨で動く形を描ける（{@code skin}）か、描けないシェーダー。 */
    public static ShaderProgram of(Scene3DKind kind, boolean skin) { return ALL.get(kind.ordinal() * 2 + (skin ? 1 : 0)); }

    /** 作り分けた全て（並びは {@link #of} の番号）。 */
    public static List<ShaderProgram> all() { return ALL; }

    /** 定数 {@code name} の、塊の中の位置（バイト。どの種類でも同じ）。 */
    public static int offset(String name) {
        ShaderProgram whole = of(Scene3DKind.LIT, true);
        for (int i = 0; i < whole.uniforms().size(); i++) if (whole.uniforms().get(i).name().equals(name)) return whole.std140Offsets()[i];
        throw new IllegalArgumentException(name);
    }

    /** 最も大きい塊のバイト数（ほかの種類は、その頭の一部を使う）。 */
    public static int uniformBytes() { return of(Scene3DKind.LIT, true).uniformBytes(); }
}

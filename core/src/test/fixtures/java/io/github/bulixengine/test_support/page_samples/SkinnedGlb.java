package io.github.bulixengine.test_support.page_samples;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.function.UnaryOperator;

/**
 * 試験用の骨つきの {@code .glb}: 高さ 2 の四角（2 つの形に分かれている）を、根元と先の 2 本の骨が動かす。動きは {@code wave}（先の骨が 1 秒で z の
 * まわりに 90° 回る・根の節が x へ 4 進む）と、名前の無い動き（先の骨の拡大を 0.5 秒で 2 へ飛ばす）。
 */
public final class SkinnedGlb {
    private SkinnedGlb() { }

    /** 節: 0 = 根（子 1・2）、1 = 骨で動く形、2 = 根元の骨（子 3）、3 = 先の骨。1 と 3 は同じ名前、2 は名前が無い。 */
    public static final String JSON = """
            {"asset":{"version":"2.0"},"buffers":[{"byteLength":364}],
            "bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":48},{"buffer":0,"byteOffset":48,"byteLength":16},{"buffer":0,"byteOffset":64,"byteLength":64},
              {"buffer":0,"byteOffset":128,"byteLength":12},{"buffer":0,"byteOffset":140,"byteLength":128},{"buffer":0,"byteOffset":268,"byteLength":8},
              {"buffer":0,"byteOffset":276,"byteLength":32},{"buffer":0,"byteOffset":308,"byteLength":24},{"buffer":0,"byteOffset":332,"byteLength":8},
              {"buffer":0,"byteOffset":340,"byteLength":24}],
            "accessors":[{"bufferView":0,"componentType":5126,"count":4,"type":"VEC3"},{"bufferView":1,"componentType":5121,"count":4,"type":"VEC4"},
              {"bufferView":2,"componentType":5126,"count":4,"type":"VEC4"},{"bufferView":3,"componentType":5123,"count":3,"type":"SCALAR"},
              {"bufferView":3,"byteOffset":6,"componentType":5123,"count":3,"type":"SCALAR"},{"bufferView":4,"componentType":5126,"count":2,"type":"MAT4"},
              {"bufferView":5,"componentType":5126,"count":2,"type":"SCALAR"},{"bufferView":6,"componentType":5126,"count":2,"type":"VEC4"},
              {"bufferView":7,"componentType":5126,"count":2,"type":"VEC3"},{"bufferView":8,"componentType":5126,"count":2,"type":"SCALAR"},
              {"bufferView":9,"componentType":5126,"count":2,"type":"VEC3"}],
            "materials":[{"doubleSided":true,"extensions":{"KHR_materials_unlit":{}}}],
            "meshes":[{"primitives":[{"attributes":{"POSITION":0,"JOINTS_0":1,"WEIGHTS_0":2},"indices":3,"material":0},
              {"attributes":{"POSITION":0,"JOINTS_0":1,"WEIGHTS_0":2},"indices":4,"material":0}]}],
            "nodes":[{"name":"body","children":[1,2]},{"name":"part","mesh":0,"skin":0},{"children":[3]},{"name":"part","translation":[0,1,0]}],
            "scenes":[{"nodes":[0]}],
            "skins":[{"joints":[2,3],"inverseBindMatrices":5}],
            "animations":[{"name":"wave","samplers":[{"input":6,"output":7},{"input":6,"output":8}],
                "channels":[{"sampler":0,"target":{"node":3,"path":"rotation"}},{"sampler":1,"target":{"node":0,"path":"translation"}}]},
              {"samplers":[{"input":9,"output":10,"interpolation":"STEP"}],
                "channels":[{"sampler":0,"target":{"node":3,"path":"scale"}},{"sampler":0,"target":{"node":1,"path":"weights"}}]}]}
            """;

    public static byte[] bytes() { return bytes(j -> j); }

    /** {@link #JSON} を {@code edit} で変えた物。 */
    public static byte[] bytes(UnaryOperator<String> edit) {
        float s = (float) Math.sqrt(0.5);
        ByteBuffer b = ByteBuffer.allocate(364).order(ByteOrder.LITTLE_ENDIAN);
        put(b, -0.5f, 0, 0, 0.5f, 0, 0, 0.5f, 2, 0, -0.5f, 2, 0);
        b.put(new byte[] {0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0});
        put(b, 1, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0);
        for (int i : new int[] {0, 1, 2, 0, 2, 3}) b.putShort((short) i);
        put(b, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1);
        put(b, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, -1, 0, 1); // 先の骨は (0, 1, 0)
        put(b, 0, 1);
        put(b, 0, 0, 0, 1, 0, 0, s, s);
        put(b, 0, 0, 0, 4, 0, 0);
        put(b, 0, 0.5f);
        put(b, 1, 1, 1, 2, 2, 2);
        byte[] json = edit.apply(JSON).getBytes(StandardCharsets.UTF_8);
        int jl = json.length + 3 & ~3;
        ByteBuffer out = ByteBuffer.allocate(28 + jl + b.capacity()).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(0x46546C67).putInt(2).putInt(out.capacity()).putInt(jl).putInt(0x4E4F534A).put(json);
        while (out.position() < 20 + jl) out.put((byte) ' ');
        return out.putInt(b.capacity()).putInt(0x004E4942).put(b.array()).array();
    }

    private static void put(ByteBuffer b, float... v) { for (float f : v) b.putFloat(f); }
}

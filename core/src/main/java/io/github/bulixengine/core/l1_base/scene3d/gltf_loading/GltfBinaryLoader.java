package io.github.bulixengine.core.l1_base.scene3d.gltf_loading;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshSource;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialDesc;
import io.github.bulixengine.core.l1_base.scene3d.material.Texture3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ClipsPart;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DArena;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Skeleton3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.SkinPart;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.BlendMode3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.LinearColor;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionClip;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * glTF 2.0 の読み込み（{@code .glb} と、{@code data:} URI で埋め込んだ {@code .gltf}）。gson と {@code ByteBuffer} だけで、
 * {@code GeometryPool}・{@code MaterialPool}・{@link Scene3DArena} へ登録する（GL・AWT・paint に依存しない）。
 *
 * <p>対応: 三角形（TRIANGLES・STRIP・FAN）・{@code POSITION}/{@code NORMAL}/{@code TEXCOORD_0}/{@code COLOR_0}・
 * 8/16/32 bit インデックス・{@code byteStride}・シーンのノード階層（TRS と {@code matrix}）・
 * {@code pbrMetallicRoughness}・{@code emissiveFactor}・{@code baseColorTexture}・{@code alphaMode}（{@code alphaCutoff}）・{@code doubleSided}・{@code KHR_materials_unlit}・
 * {@code KHR_materials_emissive_strength}・スキン（{@code JOINTS_0}/{@code WEIGHTS_0}）と節の動き（{@link GltfMotion}）。法線が無ければ面の法線を平均して作る。
 * 未対応（読むと {@link GltfException}）: 外部ファイル参照の URI・sparse accessor・Draco 等の必須拡張。
 * 接線（{@code TANGENT}）と、ベースカラー以外のテクスチャ、形のモーフ（{@code targets}・{@code weights}）は使わないので読まない。
 *
 * <p>色は glTF の線形値を sRGB へ符号化して {@link MaterialDesc#baseColorArgb()} にする（レンダラーが線形へ戻して計算する）。
 * 解析と検証を終えてから登録し、登録の途中で失敗したら（形の置き場のメモリが無いほか）登録した分を捨てるので、失敗したときに
 * {@link Scene3DWorld} は変わらない。
 * 解析用の一時領域はヒープ配列だけで、ダイレクトメモリは {@code GeometryPool}・{@link Scene3DArena} が持つ分だけ増える。
 */
public final class GltfBinaryLoader {
    private GltfBinaryLoader() {}

    /** 読み込めなかった理由（形式の誤り・未対応・上限超え）。 */
    public static final class GltfException extends IllegalArgumentException {
        public GltfException(String message) {
            super(message);
        }
    }

    /** 登録した結果。{@code rootNodes} はシーンの根（{@code parent} 直下）、{@code allNodes} は作ったノード全部。 */
    public record Result(int[] rootNodes, int[] allNodes, int[] meshIds, int[] materialIds, int skippedPrimitives) {}

    private static final int GLB_MAGIC = 0x46546C67; // "glTF"
    private static final int CHUNK_JSON = 0x4E4F534A, CHUNK_BIN = 0x004E4942;
    private static final int MAX_NODES = 1 << 20;
    private static final int MAX_DEPTH = 256;

    /** {@code world} の根に置く。 */
    public static Result load(byte[] data, Scene3DWorld world) {
        return load(data, world, Scene3DArena.NULL_NODE);
    }

    /** {@code parent} の子として置く（{@link Scene3DArena#NULL_NODE} なら根）。 */
    public static Result load(byte[] data, Scene3DWorld world, int parent) {
        if (data == null) throw new GltfException("data is null");
        Parsed p;
        try {
            p = parse(data);
        } catch (GltfException e) {
            throw e;
        } catch (RuntimeException e) {
            // JSON の型の食い違い（数値のはずが文字列など）・配列の欠けは、読めない文書として一括して扱う
            throw new GltfException("malformed glTF: " + e);
        }
        return commit(p, world, parent);
    }

    // ------------------------------------------------------------------ 解析（world には触れない）

    private static final class Prim {
        MeshSource shape;
        int material;     // glTF の材質の番号（-1 = 既定）
    }

    private static final class Node {
        float[] trs = {0, 0, 0, 0, 0, 0, 1, 1, 1, 1}; // pos3 quat4 scale3
        int[] children = new int[0];
        int mesh = -1, skin = -1; String name;
    }

    private static final class Mat {
        int argb = 0xFFFFFFFF;
        float metallic = 1f, roughness = 1f, emissiveStrength;
        int emissiveRgb;
        BlendMode3D blend = BlendMode3D.OPAQUE;
        float cutoff;
        boolean doubleSided, unlit;
        Texture3D map;      // baseColorTexture（無い・読めないときは null）
        boolean mapRepeat = true;
    }

    private static final class Parsed {
        final List<Node> nodes = new ArrayList<>();
        final List<List<Prim>> meshes = new ArrayList<>();
        final List<Mat> materials = new ArrayList<>();
        int[] sceneRoots = new int[0];
        List<GltfMotion.Skin> skins = List.of();
        List<MotionClip> clips = List.of();
        /** 場面に置く節。 */
        boolean[] placed;
        int skipped;
    }

    private static Parsed parse(byte[] data) {
        byte[] bin = null;
        String json;
        if (data.length >= 12 && ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).getInt(0) == GLB_MAGIC) {
            ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            if (b.getInt(4) != 2) throw new GltfException("unsupported glb version " + b.getInt(4));
            long total = b.getInt(8) & 0xFFFFFFFFL;
            if (total > data.length || total < 12) throw new GltfException("glb length " + total + " exceeds data " + data.length);
            int pos = 12;
            String j = null;
            while (pos + 8 <= total) {
                long len = b.getInt(pos) & 0xFFFFFFFFL;
                int type = b.getInt(pos + 4);
                int start = pos + 8;
                if (len > total - start) throw new GltfException("glb chunk overruns the file");
                if (type == CHUNK_JSON && j == null) {
                    j = new String(data, start, (int) len, StandardCharsets.UTF_8);
                } else if (type == CHUNK_BIN && bin == null) {
                    bin = java.util.Arrays.copyOfRange(data, start, start + (int) len);
                }
                pos = start + (int) ((len + 3) & ~3L);
            }
            if (j == null) throw new GltfException("glb has no JSON chunk");
            json = j;
        } else {
            json = new String(data, StandardCharsets.UTF_8);
        }
        JsonObject root;
        try {
            JsonElement e = JsonParser.parseString(json);
            if (!e.isJsonObject()) throw new GltfException("glTF root is not an object");
            root = e.getAsJsonObject();
        } catch (com.google.gson.JsonParseException e) {
            throw new GltfException("invalid glTF JSON: " + e.getMessage());
        }
        JsonObject asset = GltfBuffers.obj(root, "asset");
        if (asset == null || !"2.0".equals(GltfBuffers.str(asset, "version"))) throw new GltfException("glTF asset.version must be 2.0");
        JsonArray required = GltfBuffers.arr(root, "extensionsRequired");
        if (required != null) {
            for (JsonElement e : required) {
                String name = e.getAsString();
                if (!name.equals("KHR_materials_unlit") && !name.equals("KHR_materials_emissive_strength")) {
                    throw new GltfException("unsupported required extension " + name);
                }
            }
        }

        GltfBuffers c = new GltfBuffers(root, bin);
        Parsed out = new Parsed();
        JsonArray mats = GltfBuffers.arr(root, "materials");
        if (mats != null) for (JsonElement m : mats) out.materials.add(material(c, m.getAsJsonObject()));
        JsonArray meshes = GltfBuffers.arr(root, "meshes");
        if (meshes != null) {
            for (JsonElement m : meshes) out.meshes.add(mesh(c, m.getAsJsonObject(), out));
        }
        JsonArray nodes = GltfBuffers.arr(root, "nodes");
        if (nodes != null) {
            if (nodes.size() > MAX_NODES) throw new GltfException("too many nodes: " + nodes.size());
            for (JsonElement n : nodes) out.nodes.add(node(n.getAsJsonObject(), out));
        }
        for (Node n : out.nodes) {
            for (int ch : n.children) GltfBuffers.check(ch, out.nodes.size(), "node child");
            if (n.mesh >= out.meshes.size()) throw new GltfException("node.mesh out of range: " + n.mesh);
        }
        out.sceneRoots = sceneRoots(root, out.nodes.size());
        boolean[] placed = out.placed = checkAcyclic(out);
        out.skins = GltfMotion.skins(c, placed);
        for (int i = 0; i < placed.length; i++) if (placed[i]) checkSkin(out, out.nodes.get(i));
        String[] names = new String[placed.length];
        for (int i = 0; i < names.length; i++) names[i] = out.nodes.get(i).name;
        out.clips = GltfMotion.clips(c, names, placed);
        for (int i = 0; i < names.length; i++) out.nodes.get(i).name = names[i];
        return out;
    }

    private static int[] sceneRoots(JsonObject root, int nodeCount) {
        JsonArray scenes = GltfBuffers.arr(root, "scenes");
        if (scenes != null && scenes.size() > 0) {
            int idx = root.has("scene") ? root.get("scene").getAsInt() : 0;
            GltfBuffers.check(idx, scenes.size(), "scene");
            JsonArray ns = GltfBuffers.arr(scenes.get(idx).getAsJsonObject(), "nodes");
            if (ns == null) return new int[0];
            int[] r = new int[ns.size()];
            for (int i = 0; i < r.length; i++) {
                r[i] = ns.get(i).getAsInt();
                GltfBuffers.check(r[i], nodeCount, "scene node");
            }
            return r;
        }
        // シーンが無ければ、他のノードの子になっていないノードを根にする
        boolean[] child = new boolean[nodeCount];
        JsonArray nodes = GltfBuffers.arr(root, "nodes");
        if (nodes != null) {
            for (JsonElement n : nodes) {
                JsonArray ch = GltfBuffers.arr(n.getAsJsonObject(), "children");
                if (ch != null) for (JsonElement e : ch) {
                    int i = e.getAsInt();
                    if (i >= 0 && i < nodeCount) child[i] = true;
                }
            }
        }
        List<Integer> r = new ArrayList<>();
        for (int i = 0; i < nodeCount; i++) if (!child[i]) r.add(i);
        return r.stream().mapToInt(Integer::intValue).toArray();
    }

    /** 場面の木に閉路と共有が無いことを確かめ、場面に置く節を返す。 */
    private static boolean[] checkAcyclic(Parsed p) {
        int[] state = new int[p.nodes.size()]; // 0 未訪問 1 訪問中 2 済
        for (int r : p.sceneRoots) visit(p, r, state, 0);
        boolean[] placed = new boolean[state.length];
        for (int i = 0; i < placed.length; i++) placed[i] = state[i] == 2;
        return placed;
    }

    /** 骨で動く節の形が、骨組みに無い骨を指していないことを確かめる。 */
    private static void checkSkin(Parsed p, Node n) {
        if (n.skin < 0 || n.mesh < 0) return;
        GltfBuffers.check(n.skin, p.skins.size(), "skin");
        int joints = p.skins.get(n.skin).joints().length;
        for (Prim prim : p.meshes.get(n.mesh)) {
            float[] joint = prim.shape.joint();
            if (joint == null) continue;
            for (int i = 0; i < joint.length; i++) {
                if (prim.shape.weight()[i] > 0f && joint[i] >= joints) throw new GltfException("JOINTS_0 " + (int) joint[i] + " is not in the skin (" + joints + ")");
            }
        }
    }

    private static void visit(Parsed p, int n, int[] state, int depth) {
        if (depth > MAX_DEPTH) throw new GltfException("node hierarchy deeper than " + MAX_DEPTH);
        if (state[n] == 1) throw new GltfException("node hierarchy has a cycle at node " + n);
        if (state[n] == 2) throw new GltfException("node " + n + " is referenced by more than one parent");
        state[n] = 1;
        for (int c : p.nodes.get(n).children) visit(p, c, state, depth + 1);
        state[n] = 2;
    }

    private static Node node(JsonObject o, Parsed out) {
        Node n = new Node();
        n.name = GltfBuffers.str(o, "name");
        if (o.has("mesh")) n.mesh = o.get("mesh").getAsInt();
        if (o.has("skin")) n.skin = o.get("skin").getAsInt();
        JsonArray ch = GltfBuffers.arr(o, "children");
        if (ch != null) {
            n.children = new int[ch.size()];
            for (int i = 0; i < n.children.length; i++) n.children[i] = ch.get(i).getAsInt();
        }
        JsonArray m = GltfBuffers.arr(o, "matrix");
        if (m != null) {
            if (m.size() != 16) throw new GltfException("node.matrix must have 16 elements");
            float[] f = new float[16];
            for (int i = 0; i < 16; i++) f[i] = m.get(i).getAsFloat();
            decompose(f, n.trs);
        } else {
            JsonArray t = GltfBuffers.arr(o, "translation"), r = GltfBuffers.arr(o, "rotation"), s = GltfBuffers.arr(o, "scale");
            if (t != null) fill(t, 3, n.trs, 0, "translation");
            if (r != null) fill(r, 4, n.trs, 3, "rotation");
            if (s != null) fill(s, 3, n.trs, 7, "scale");
        }
        return n;
    }

    private static void fill(JsonArray a, int n, float[] dst, int off, String what) {
        if (a.size() != n) throw new GltfException("node." + what + " must have " + n + " elements");
        for (int i = 0; i < n; i++) dst[off + i] = a.get(i).getAsFloat();
    }

    /** 列優先 4×4 を 平行移動・回転（四元数）・拡大縮小へ分ける（せん断は捨てる）。 */
    static void decompose(float[] m, float[] trs) {
        System.arraycopy(m, 12, trs, 0, 3);
        float sx = len(m[0], m[1], m[2]), sy = len(m[4], m[5], m[6]), sz = len(m[8], m[9], m[10]);
        float det = m[0] * (m[5] * m[10] - m[9] * m[6]) - m[4] * (m[1] * m[10] - m[9] * m[2]) + m[8] * (m[1] * m[6] - m[5] * m[2]);
        if (det < 0) sx = -sx;
        trs[7] = sx;
        trs[8] = sy;
        trs[9] = sz;
        if (sx == 0 || sy == 0 || sz == 0) {
            trs[3] = trs[4] = trs[5] = 0;
            trs[6] = 1;
            return;
        }
        float r00 = m[0] / sx, r10 = m[1] / sx, r20 = m[2] / sx;
        float r01 = m[4] / sy, r11 = m[5] / sy, r21 = m[6] / sy;
        float r02 = m[8] / sz, r12 = m[9] / sz, r22 = m[10] / sz;
        float tr = r00 + r11 + r22, qx, qy, qz, qw;
        if (tr > 0) {
            float s = (float) Math.sqrt(tr + 1f) * 2f;
            qw = 0.25f * s;
            qx = (r21 - r12) / s;
            qy = (r02 - r20) / s;
            qz = (r10 - r01) / s;
        } else if (r00 > r11 && r00 > r22) {
            float s = (float) Math.sqrt(1f + r00 - r11 - r22) * 2f;
            qw = (r21 - r12) / s;
            qx = 0.25f * s;
            qy = (r01 + r10) / s;
            qz = (r02 + r20) / s;
        } else if (r11 > r22) {
            float s = (float) Math.sqrt(1f + r11 - r00 - r22) * 2f;
            qw = (r02 - r20) / s;
            qx = (r01 + r10) / s;
            qy = 0.25f * s;
            qz = (r12 + r21) / s;
        } else {
            float s = (float) Math.sqrt(1f + r22 - r00 - r11) * 2f;
            qw = (r10 - r01) / s;
            qx = (r02 + r20) / s;
            qy = (r12 + r21) / s;
            qz = 0.25f * s;
        }
        trs[3] = qx;
        trs[4] = qy;
        trs[5] = qz;
        trs[6] = qw;
    }

    private static float len(float x, float y, float z) {
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

    /**
     * {@code textures[index]} の画像を {@link Texture3D} にする（同じ画像は 1 回だけ復号して共有）。{@code m.mapRepeat} へ
     * sampler の wrap を写し（既定は REPEAT。S・T の片方でも REPEAT でなければ張り付き）、{@code magFilter} が NEAREST なら補間しない。復号できない・大きすぎる画像は
     * null（モデルは画像なしで読む）。
     */
    private static Texture3D baseColorImage(GltfBuffers c, int textureIndex, Mat m) {
        JsonArray texs = GltfBuffers.arr(c.root, "textures");
        if (texs == null) throw new GltfException("no textures");
        GltfBuffers.check(textureIndex, texs.size(), "texture");
        JsonObject t = texs.get(textureIndex).getAsJsonObject();
        m.mapRepeat = true;
        boolean nearest = false;
        if (t.has("sampler")) {
            JsonArray ss = GltfBuffers.arr(c.root, "samplers");
            int si = t.get("sampler").getAsInt();
            if (ss == null) throw new GltfException("no samplers");
            GltfBuffers.check(si, ss.size(), "sampler");
            JsonObject s = ss.get(si).getAsJsonObject();
            int ws = s.has("wrapS") ? s.get("wrapS").getAsInt() : 10497;
            int wt = s.has("wrapT") ? s.get("wrapT").getAsInt() : 10497;
            m.mapRepeat = ws == 10497 && wt == 10497;
            nearest = s.has("magFilter") && s.get("magFilter").getAsInt() == 9728;
        }
        if (!t.has("source")) return null;
        Texture3D image = c.image(t.get("source").getAsInt());
        return image == null ? null : image.nearest(nearest);
    }

    private static Mat material(GltfBuffers c, JsonObject o) {
        Mat m = new Mat();
        JsonObject pbr = GltfBuffers.obj(o, "pbrMetallicRoughness");
        float[] base = {1, 1, 1, 1};
        if (pbr != null) {
            JsonArray bc = GltfBuffers.arr(pbr, "baseColorFactor");
            if (bc != null) {
                if (bc.size() != 4) throw new GltfException("baseColorFactor must have 4 elements");
                for (int i = 0; i < 4; i++) base[i] = bc.get(i).getAsFloat();
            }
            if (pbr.has("metallicFactor")) m.metallic = clamp01(pbr.get("metallicFactor").getAsFloat());
            if (pbr.has("roughnessFactor")) m.roughness = clamp01(pbr.get("roughnessFactor").getAsFloat());
            JsonObject bt = GltfBuffers.obj(pbr, "baseColorTexture");
            // TEXCOORD_0 だけ読む（texCoord が 1 以上の材質は画像なしで読み込む）
            if (bt != null && bt.has("index") && (!bt.has("texCoord") || bt.get("texCoord").getAsInt() == 0)) {
                m.map = baseColorImage(c, bt.get("index").getAsInt(), m);
            }
        }
        m.argb = (byteOf(base[3]) << 24) | (byteOf(srgb(base[0])) << 16) | (byteOf(srgb(base[1])) << 8) | byteOf(srgb(base[2]));
        JsonObject ext = GltfBuffers.obj(o, "extensions");
        float strength = 1f;
        if (ext != null) {
            m.unlit = ext.has("KHR_materials_unlit");
            JsonObject es = GltfBuffers.obj(ext, "KHR_materials_emissive_strength");
            if (es != null && es.has("emissiveStrength")) strength = Math.max(0f, es.get("emissiveStrength").getAsFloat());
        }
        JsonArray em = GltfBuffers.arr(o, "emissiveFactor");
        if (em != null) {
            if (em.size() != 3) throw new GltfException("emissiveFactor must have 3 elements");
            float r = em.get(0).getAsFloat() * strength, g = em.get(1).getAsFloat() * strength, b = em.get(2).getAsFloat() * strength;
            float mx = Math.max(r, Math.max(g, b));
            if (mx > 0f) {
                // 色は最大成分で正規化し、強さ（0..4）へ分ける（MaterialDesc の emissive は「色 × 強さ」）
                m.emissiveStrength = Math.min(4f, mx);
                float k = 1f / Math.max(mx, 1e-6f);
                m.emissiveRgb = (byteOf(srgb(r * k)) << 16) | (byteOf(srgb(g * k)) << 8) | byteOf(srgb(b * k));
            }
        }
        String mode = GltfBuffers.str(o, "alphaMode");
        if ("MASK".equals(mode)) {
            m.blend = BlendMode3D.MASK;
            m.cutoff = o.has("alphaCutoff") ? clamp01(o.get("alphaCutoff").getAsFloat()) : MaterialDesc.DEFAULT_CUTOFF;
        }
        else if ("BLEND".equals(mode)) m.blend = BlendMode3D.TRANSPARENT;
        else if (mode != null && !"OPAQUE".equals(mode)) throw new GltfException("unknown alphaMode " + mode);
        m.doubleSided = o.has("doubleSided") && o.get("doubleSided").getAsBoolean();
        return m;
    }

    private static List<Prim> mesh(GltfBuffers c, JsonObject o, Parsed out) {
        List<Prim> prims = new ArrayList<>();
        JsonArray ps = GltfBuffers.arr(o, "primitives");
        if (ps == null) return prims;
        for (JsonElement pe : ps) {
            JsonObject p = pe.getAsJsonObject();
            int mode = p.has("mode") ? p.get("mode").getAsInt() : 4;
            if (mode != 4 && mode != 5 && mode != 6) {
                out.skipped++; // 点・線は描かない
                continue;
            }
            JsonObject attrs = GltfBuffers.obj(p, "attributes");
            if (attrs == null || !attrs.has("POSITION")) throw new GltfException("primitive has no POSITION");
            float[] pos = c.floats(attrs.get("POSITION").getAsInt(), 3);
            int n = pos.length / 3;
            float[] nor = attrs.has("NORMAL") ? c.floats(attrs.get("NORMAL").getAsInt(), 3) : null;
            float[] uv = attrs.has("TEXCOORD_0") ? c.floats(attrs.get("TEXCOORD_0").getAsInt(), 2) : null;
            int channels = attrs.has("COLOR_0") ? c.acc(attrs.get("COLOR_0").getAsInt()).components : 3;
            if (channels != 3 && channels != 4) throw new GltfException("COLOR_0 must be VEC3 or VEC4");
            float[] joints = attrs.has("JOINTS_0") && attrs.has("WEIGHTS_0") ? c.floats(attrs.get("JOINTS_0").getAsInt(), 4) : null;
            float[] weights = joints == null ? null : c.floats(attrs.get("WEIGHTS_0").getAsInt(), 4);
            float[] color = attrs.has("COLOR_0") ? c.floats(attrs.get("COLOR_0").getAsInt(), channels) : null;
            if ((nor != null && nor.length / 3 != n) || (uv != null && uv.length / 2 != n) || (color != null && color.length / channels != n)
                    || (joints != null && (joints.length / 4 != n || weights.length / 4 != n))) {
                throw new GltfException("attribute counts differ from POSITION");
            }
            int[] idx;
            if (p.has("indices")) idx = c.indices(p.get("indices").getAsInt());
            else {
                idx = new int[n];
                for (int i = 0; i < n; i++) idx[i] = i;
            }
            idx = toTriangles(idx, mode);
            for (int i : idx) if (i < 0 || i >= n) throw new GltfException("index " + i + " out of vertex range " + n);
            if (color != null) for (int i = 0; i < color.length; i++) if (i % channels != 3) color[i] = LinearColor.toSrgb(clamp01(color[i]));
            Prim prim = new Prim();
            prim.shape = new MeshSource(pos, nor, uv, color, channels, null, idx, n, idx.length, joints, weights);
            prim.shape.check(); // 登録を始める前に断る
            prim.material = p.has("material") ? p.get("material").getAsInt() : -1;
            if (prim.material >= out.materials.size() && prim.material >= 0) throw new GltfException("material out of range: " + prim.material);
            if (idx.length == 0) continue;
            prims.add(prim);
        }
        return prims;
    }

    private static int[] toTriangles(int[] idx, int mode) {
        if (mode == 4) {
            if (idx.length % 3 != 0) throw new GltfException("TRIANGLES index count is not a multiple of 3");
            return idx;
        }
        if (idx.length < 3) return new int[0];
        int tris = idx.length - 2;
        int[] out = new int[tris * 3];
        for (int i = 0; i < tris; i++) {
            if (mode == 5) { // STRIP: 奇数番目は向きを揃えるため入れ替える
                out[i * 3] = idx[i + (i & 1)];
                out[i * 3 + 1] = idx[i + 1 - (i & 1)];
                out[i * 3 + 2] = idx[i + 2];
            } else { // FAN
                out[i * 3] = idx[0];
                out[i * 3 + 1] = idx[i + 1];
                out[i * 3 + 2] = idx[i + 2];
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ 登録

    private static Result commit(Parsed p, Scene3DWorld world, int parent) {
        Scene3DArena arena = world.arena();
        if (parent != Scene3DArena.NULL_NODE && !arena.isAlive(parent)) throw new GltfException("parent node is not alive");
        List<Integer> nodes = new ArrayList<>(), meshes = new ArrayList<>(), materials = new ArrayList<>();
        try {
            return commit(p, world, parent, nodes, meshes, materials);
        } catch (RuntimeException | Error e) {
            for (int id : nodes) if (arena.isAlive(id)) arena.freeNode(id); // 子孫は親と一緒に消えている
            for (int id : meshes) world.disposeGeometry(id);
            for (int id : materials) world.disposeMaterial(id);
            throw e;
        }
    }

    /** 登録する。作った物の番号は、作るそばから {@code all}・{@code meshIds}・{@code materialIds} へ足す。 */
    private static Result commit(Parsed p, Scene3DWorld world, int parent, List<Integer> all, List<Integer> meshIds, List<Integer> materialIds) {
        MaterialDesc[] mats = new MaterialDesc[p.materials.size()];
        for (int i = 0; i < mats.length; i++) {
            Mat m = p.materials.get(i);
            mats[i] = world.materials().register(new MaterialDesc(0, m.argb, m.metallic, m.roughness, m.emissiveRgb, m.emissiveStrength,
                    m.blend, m.cutoff, m.doubleSided, m.unlit, m.map, m.mapRepeat, true));
            materialIds.add(mats[i].materialId());
        }
        MaterialDesc[] defaultMat = new MaterialDesc[1];
        MeshHandle[][] handles = new MeshHandle[p.meshes.size()][];
        for (int mi = 0; mi < handles.length; mi++) {
            List<Prim> ps = p.meshes.get(mi);
            handles[mi] = new MeshHandle[ps.size()];
            for (int k = 0; k < ps.size(); k++) {
                handles[mi][k] = world.geometry().register(ps.get(k).shape);
                meshIds.add(handles[mi][k].meshId());
            }
        }
        List<Integer> roots = new ArrayList<>();
        int[] ids = new int[p.nodes.size()];
        for (int r : p.sceneRoots) roots.add(place(p, world, r, parent, mats, defaultMat, handles, all, ids, materialIds));
        bindSkins(p, world, ids);
        if (parent != Scene3DArena.NULL_NODE && !p.clips.isEmpty()) world.setPart(parent, new ClipsPart(p.clips));
        return new Result(ints(roots), ints(all), ints(meshIds), ints(materialIds), p.skipped);
    }

    private static int[] ints(List<Integer> l) { return l.stream().mapToInt(Integer::intValue).toArray(); }

    private static int place(Parsed p, Scene3DWorld world, int nodeIdx, int parent, MaterialDesc[] mats,
                             MaterialDesc[] defaultMat, MeshHandle[][] handles, List<Integer> all, int[] ids, List<Integer> materialIds) {
        Scene3DArena arena = world.arena();
        Node n = p.nodes.get(nodeIdx);
        int id = parent == Scene3DArena.NULL_NODE ? arena.allocateNode() : arena.allocateNode(parent);
        all.add(id);
        ids[nodeIdx] = id;
        arena.setName(id, n.name);
        arena.setPosition(id, n.trs[0], n.trs[1], n.trs[2]);
        arena.setRotationQuat(id, n.trs[3], n.trs[4], n.trs[5], n.trs[6]);
        arena.setScale(id, n.trs[7], n.trs[8], n.trs[9]);
        if (n.mesh >= 0) {
            List<Prim> ps = p.meshes.get(n.mesh);
            for (int k = 0; k < ps.size(); k++) {
                // 1 つ目の形は節自身へ、2 つ目以降は同じ姿勢の子の節へ
                int target = id;
                if (k > 0) {
                    target = arena.allocateNode(id);
                    all.add(target);
                }
                arena.setMesh(target, handles[n.mesh][k].meshId());
                int mi = ps.get(k).material;
                MaterialDesc md;
                if (mi >= 0) md = mats[mi];
                else {
                    if (defaultMat[0] == null) {
                        defaultMat[0] = world.materials().register(0xFFFFFFFF, 1f, 1f, 0, 0f, null, false, false);
                        materialIds.add(defaultMat[0].materialId());
                    }
                    md = defaultMat[0];
                }
                arena.setMaterial(target, md.materialId());
            }
        }
        for (int c : n.children) place(p, world, c, id, mats, defaultMat, handles, all, ids, materialIds);
        return id;
    }

    /** 骨で動く節（とその 2 つ目以降の形の節）へ骨組みを付ける。{@code ids} は glTF の節ごとの世界のノード。 */
    private static void bindSkins(Parsed p, Scene3DWorld world, int[] ids) {
        Skeleton3D[] made = new Skeleton3D[p.skins.size()];
        for (int i = 0; i < ids.length; i++) {
            Node n = p.nodes.get(i);
            if (n.skin < 0 || n.mesh < 0 || !p.placed[i]) continue;
            if (made[n.skin] == null) {
                GltfMotion.Skin s = p.skins.get(n.skin);
                int[] joints = new int[s.joints().length];
                for (int k = 0; k < joints.length; k++) joints[k] = ids[s.joints()[k]];
                made[n.skin] = new Skeleton3D(world, joints, s.inverse());
            }
            SkinPart part = new SkinPart(made[n.skin]);
            // 2 つ目以降の形の節は、節の最初の子として続けて足してある（place）
            int target = ids[i];
            for (int k = 0, prims = p.meshes.get(n.mesh).size(); k < prims; k++) {
                if (k > 0) target = k == 1 ? world.arena().firstChild(ids[i]) : world.arena().nextSibling(target);
                world.setPart(target, part);
            }
        }
    }

    // ------------------------------------------------------------------ 小道具

    private static float clamp01(float v) {
        return v < 0f ? 0f : Math.min(v, 1f);
    }

    private static int byteOf(float v) {
        return Math.round(clamp01(v) * 255f);
    }

    private static float srgb(float lin) { return LinearColor.toSrgb(clamp01(lin)); }
}

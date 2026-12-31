package io.github.bulixengine.core.l1_base.scene3d.gltf_loading;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.bulixengine.core.l1_base.resource_access.DataUri;
import io.github.bulixengine.core.l1_base.scene3d.gltf_loading.GltfBinaryLoader.GltfException;
import io.github.bulixengine.core.l1_base.scene3d.material.Texture3D;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;

/** glTF の JSON の、バッファ・accessor・画像の読み口（{@link GltfBinaryLoader}・{@link GltfMotion} の部品。範囲は全て読む前に確かめる）。 */
final class GltfBuffers {
    /** 復号した画像の画素数の上限（これを超える画像は画像なしで読み込む）。 */
    private static final long MAX_IMAGE_PIXELS = 4096L * 4096L;

    final JsonObject root;
    final byte[] glbBin;
    final Map<Integer, byte[]> buffers = new HashMap<>();

    GltfBuffers(JsonObject root, byte[] glbBin) {
        this.root = root;
        this.glbBin = glbBin;
    }

    private final Map<Integer, Texture3D> images = new HashMap<>();
    private final java.util.Set<Integer> failedImages = new java.util.HashSet<>();

    /** {@code images[i]}（復号できない・大きすぎる画像は null）。同じ画像は 1 回だけ復号して共有する。 */
    Texture3D image(int i) {
        Texture3D cached = images.get(i);
        if (cached != null) return cached;
        if (failedImages.contains(i)) return null;
        JsonArray imgs = arr(root, "images");
        if (imgs == null) throw new GltfException("no images");
        check(i, imgs.size(), "image");
        JsonObject o = imgs.get(i).getAsJsonObject();
        byte[] bytes = null;
        String uri = str(o, "uri");
        if (uri != null) {
            if (!DataUri.is(uri)) throw new GltfException("external image files are not supported: " + uri);
            bytes = dataUri(uri, "image " + i);
        } else if (o.has("bufferView")) {
            JsonArray bvs = arr(root, "bufferViews");
            int bvi = o.get("bufferView").getAsInt();
            if (bvs == null) throw new GltfException("no bufferViews");
            check(bvi, bvs.size(), "bufferView");
            JsonObject bv = bvs.get(bvi).getAsJsonObject();
            byte[] buf = buffer(bv.get("buffer").getAsInt());
            long off = bv.has("byteOffset") ? bv.get("byteOffset").getAsLong() : 0;
            long len = bv.get("byteLength").getAsLong();
            if (off < 0 || len < 0 || off + len > buf.length) throw new GltfException("image " + i + " reads outside its buffer");
            bytes = java.util.Arrays.copyOfRange(buf, (int) off, (int) (off + len));
        }
        Texture3D tex = null;
        if (bytes != null) {
            try {
                io.github.bulixengine.core.l1_base.raster.image_decoding.DecodedBitmap bmp =
                        io.github.bulixengine.core.l1_base.raster.image_decoding.ImageDecoder.standard().decode(bytes);
                if (bmp != null && (long) bmp.width() * bmp.height() <= MAX_IMAGE_PIXELS) {
                    tex = new Texture3D(bmp.width(), bmp.height(), bmp.argb());
                }
            } catch (java.io.IOException | RuntimeException e) {
                tex = null; // 読めない画像は無いものとして扱う
            }
        }
        if (tex == null) failedImages.add(i);
        else images.put(i, tex);
        return tex;
    }

    byte[] buffer(int i) {
        byte[] cached = buffers.get(i);
        if (cached != null) return cached;
        JsonArray bs = arr(root, "buffers");
        if (bs == null) throw new GltfException("no buffers");
        check(i, bs.size(), "buffer");
        JsonObject b = bs.get(i).getAsJsonObject();
        long byteLength = b.has("byteLength") ? b.get("byteLength").getAsLong() : -1;
        byte[] data;
        String uri = str(b, "uri");
        if (uri == null) {
            if (i != 0 || glbBin == null) throw new GltfException("buffer " + i + " has no uri and no GLB binary chunk");
            data = glbBin;
        } else if (DataUri.is(uri)) {
            data = dataUri(uri, "buffer " + i);
        } else {
            throw new GltfException("external buffer files are not supported: " + uri);
        }
        if (byteLength > data.length) throw new GltfException("buffer " + i + " is shorter than byteLength");
        buffers.put(i, data);
        return data;
    }

    /** accessor の要素を float の平坦な配列で（normalized 整数は 0..1 / -1..1 へ）。 */
    float[] floats(int accessor, int expectedComponents) {
        Acc a = acc(accessor);
        if (a.components != expectedComponents) {
            throw new GltfException("accessor " + accessor + " has " + a.components + " components, expected " + expectedComponents);
        }
        float[] out = new float[a.count * a.components];
        ByteBuffer bb = a.view.order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < a.count; i++) {
            for (int k = 0; k < a.components; k++) {
                out[i * a.components + k] = a.read(bb, i, k);
            }
        }
        return out;
    }

    int[] indices(int accessor) {
        Acc a = acc(accessor);
        if (a.components != 1) throw new GltfException("index accessor must be SCALAR");
        if (a.ctype != 5121 && a.ctype != 5123 && a.ctype != 5125) throw new GltfException("index componentType must be unsigned");
        int[] out = new int[a.count];
        ByteBuffer bb = a.view.order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < a.count; i++) {
            int pos = a.offset(i, 0);
            out[i] = switch (a.ctype) {
                case 5121 -> bb.get(pos) & 0xFF;
                case 5123 -> bb.getShort(pos) & 0xFFFF;
                default -> {
                    int v = bb.getInt(pos);
                    if (v < 0) throw new GltfException("index above 2^31");
                    yield v;
                }
            };
        }
        return out;
    }

    Acc acc(int i) {
        JsonArray as = arr(root, "accessors");
        if (as == null) throw new GltfException("no accessors");
        check(i, as.size(), "accessor");
        JsonObject o = as.get(i).getAsJsonObject();
        if (o.has("sparse")) throw new GltfException("sparse accessors are not supported");
        if (!o.has("bufferView")) throw new GltfException("accessor " + i + " has no bufferView");
        Acc a = new Acc();
        a.ctype = o.get("componentType").getAsInt();
        a.normalized = o.has("normalized") && o.get("normalized").getAsBoolean();
        a.count = o.get("count").getAsInt();
        if (a.count < 0 || a.count > (1 << 26)) throw new GltfException("accessor count out of range: " + a.count);
        a.components = switch (str(o, "type")) {
            case "SCALAR" -> 1;
            case "VEC2" -> 2;
            case "VEC3" -> 3;
            case "VEC4" -> 4;
            case "MAT4" -> 16;
            default -> throw new GltfException("unsupported accessor type " + str(o, "type"));
        };
        int csize = switch (a.ctype) {
            case 5120, 5121 -> 1;
            case 5122, 5123 -> 2;
            case 5125, 5126 -> 4;
            default -> throw new GltfException("unsupported componentType " + a.ctype);
        };
        JsonArray bvs = arr(root, "bufferViews");
        int bvi = o.get("bufferView").getAsInt();
        if (bvs == null) throw new GltfException("no bufferViews");
        check(bvi, bvs.size(), "bufferView");
        JsonObject bv = bvs.get(bvi).getAsJsonObject();
        byte[] buf = buffer(bv.get("buffer").getAsInt());
        long viewOff = bv.has("byteOffset") ? bv.get("byteOffset").getAsLong() : 0;
        long viewLen = bv.get("byteLength").getAsLong();
        long accOff = o.has("byteOffset") ? o.get("byteOffset").getAsLong() : 0;
        a.stride = bv.has("byteStride") ? bv.get("byteStride").getAsInt() : a.components * csize;
        a.csize = csize;
        long start = viewOff + accOff;
        long need = a.count == 0 ? 0 : (long) (a.count - 1) * a.stride + (long) a.components * csize;
        if (viewOff < 0 || accOff < 0 || viewOff + viewLen > buf.length || accOff + need > viewLen) {
            throw new GltfException("accessor " + i + " reads outside its bufferView/buffer");
        }
        a.view = ByteBuffer.wrap(buf, (int) start, (int) Math.max(need, 0)).slice();
        return a;
    }

    static final class Acc {
        int ctype, count, components, stride, csize;
        boolean normalized;
        ByteBuffer view;

        int offset(int i, int k) {
            return i * stride + k * csize;
        }

        float read(ByteBuffer bb, int i, int k) {
            int pos = offset(i, k);
            return switch (ctype) {
                case 5126 -> bb.getFloat(pos);
                case 5120 -> normalized ? Math.max(bb.get(pos) / 127f, -1f) : bb.get(pos);
                case 5121 -> normalized ? (bb.get(pos) & 0xFF) / 255f : bb.get(pos) & 0xFF;
                case 5122 -> normalized ? Math.max(bb.getShort(pos) / 32767f, -1f) : bb.getShort(pos);
                case 5123 -> normalized ? (bb.getShort(pos) & 0xFFFF) / 65535f : bb.getShort(pos) & 0xFFFF;
                default -> bb.getInt(pos);
            };
        }
    }

    // ------------------------------------------------------------------ JSON の小道具

    static JsonObject obj(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    static JsonArray arr(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : null;
    }

    /** base64 の {@code data:} の本文（復号の前に長さで断る。BX-263 ⑤）。 */
    private static byte[] dataUri(String uri, String what) {
        if (!DataUri.isBase64(uri)) throw new GltfException("only base64 data URIs are supported");
        byte[] bytes = DataUri.decode(uri);
        if (bytes == null) throw new GltfException("invalid or too large base64 in " + what);
        return bytes;
    }

    static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    static void check(int i, int size, String what) {
        if (i < 0 || i >= size) throw new GltfException(what + " index out of range: " + i + " (size " + size + ")");
    }
}

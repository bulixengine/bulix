package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.core.scene3d.GeometryPool;
import io.github.bulixengine.core.scene3d.MeshHandle;
import io.github.bulixengine.core.scene3d.MeshSource;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.core.scene3d.SkinRange;
import io.github.bulixengine.extension.scene3d.BufferAttribute;
import io.github.bulixengine.extension.scene3d.BufferGeometry;
import java.nio.ByteBuffer;

/**
 * {@link BufferGeometry} の実装: 利用者の配列と、世界の形の番号だけを持つ（取り込んだ中身は世界の {@link GeometryPool} だけにある）。
 * 書き換えられない形（{@code frozen}）は配列を持たず、値は聞かれたときに世界から読む。
 */
final class GeometryImpl implements BufferGeometry {
    private static final int POSITION = 0, NORMAL = 1, UV = 2, COLOR = 3, LIGHT = 4, SKIN_INDEX = 5, SKIN_WEIGHT = 6;
    private static final String[] NAMES = {"position", "normal", "uv", "color", "light", "skinIndex", "skinWeight"};
    private static final int[] SIZES = {3, 3, 2, 4, 2, 4, 4};
    /** 世界の頂点の中のバイト位置。 */
    private static final int[] OFFSETS = {0, 12, 24, 32, 36};

    final Scene3DWorld world;
    private final boolean frozen;
    private final BufferAttribute[] attributes = new BufferAttribute[NAMES.length];
    private int[] index;
    /** 世界の形の番号（まだ取り込んでいなければ -1）。 */
    private int meshId;
    private boolean disposed;

    /** まだ世界に無い、書き換えられる形。 */
    GeometryImpl(Scene3DWorld world) {
        this.world = world;
        this.frozen = false;
        this.meshId = -1;
    }

    /** 世界にもうある、書き換えられない形。 */
    GeometryImpl(Scene3DWorld world, int meshId) {
        this.world = world;
        this.frozen = true;
        this.meshId = meshId;
    }

    private static int slot(String name) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(name)) return i;
        throw new IllegalArgumentException("知らない頂点の値: " + name);
    }

    @Override public boolean isFrozen() { return frozen; }

    private void alive() {
        // 文書のモデルの形は、属性が変わると文書の側が捨てる（番号の取っ手が外れる）
        if (disposed || meshId >= 0 && world.geometry().facade(meshId) != this) throw new IllegalStateException("捨てた形");
    }

    private void open() {
        alive();
        if (frozen) throw new IllegalStateException("書き換えられない形（箱・球・板・glTF・文書の形）");
    }

    @Override
    public BufferGeometry setAttribute(String name, BufferAttribute attribute) {
        open();
        int s = slot(name);
        if (attribute != null && attribute.getItemSize() != SIZES[s] && !(s == COLOR && attribute.getItemSize() == 3)) {
            throw new IllegalArgumentException(name + " は " + SIZES[s] + " つずつ: " + attribute.getItemSize());
        }
        attributes[s] = attribute;
        return this;
    }

    @Override
    public BufferAttribute getAttribute(String name) {
        alive();
        int s = slot(name);
        if (!frozen) return attributes[s];
        MeshHandle mesh = world.geometry().meshOrNull(meshId);
        if (s >= SKIN_INDEX) return skin(mesh, s == SKIN_INDEX);
        int size = SIZES[s];
        float[] out = new float[mesh.vertexCount() * size];
        for (int v = 0; v < mesh.vertexCount(); v++) {
            ByteBuffer from = mesh.vertices().data();
            int at = mesh.vertexAt(v) + OFFSETS[s];
            for (int k = 0; k < size; k++) out[v * size + k] = s >= COLOR ? (from.get(at + k) & 0xFF) / 255f : from.getFloat(at + k * Float.BYTES);
        }
        return new BufferAttribute(out, size);
    }

    private static BufferAttribute skin(MeshHandle mesh, boolean index) {
        if (mesh.skin() == null) return null;
        float[] out = new float[mesh.vertexCount() * 4];
        ByteBuffer from = mesh.skin().page().data();
        for (int i = 0; i < out.length; i++) {
            int at = (mesh.skin().first() + i / 4) * SkinRange.STRIDE_BYTES + (index ? 0 : 8) + i % 4 * Short.BYTES, v = from.getShort(at) & 0xFFFF;
            out[i] = index ? v : v / 65535f;
        }
        return new BufferAttribute(out, 4);
    }

    @Override
    public BufferGeometry setIndex(int[] indices) {
        open();
        index = indices;
        return this;
    }

    @Override
    public int[] getIndex() {
        alive();
        if (!frozen) return index;
        MeshHandle mesh = world.geometry().meshOrNull(meshId);
        int[] out = new int[mesh.indexCount()];
        for (int i = 0; i < out.length; i++) out[i] = mesh.index(i);
        return out;
    }

    @Override
    public void update() {
        open();
        BufferAttribute position = position();
        for (int s = 0; s < NAMES.length; s++) {
            if (attributes[s] != null && attributes[s].getCount() != position.getCount()) {
                throw new IllegalArgumentException(NAMES[s] + " の頂点の数が position と違う: " + attributes[s].getCount() + " と " + position.getCount());
            }
        }
        update(position.getCount(), index == null ? position.getCount() : index.length);
    }

    private BufferAttribute position() {
        if (attributes[POSITION] == null) throw new IllegalStateException("形に position が無い");
        return attributes[POSITION];
    }

    private float[] array(int slot) { return attributes[slot] == null ? null : attributes[slot].getArray(); }

    @Override
    public void update(int vertexCount, int indexCount) {
        open();
        MeshSource source = new MeshSource(position().getArray(), array(NORMAL), array(UV), array(COLOR),
                attributes[COLOR] == null ? 4 : attributes[COLOR].getItemSize(), array(LIGHT), index, vertexCount, indexCount,
                array(SKIN_INDEX), array(SKIN_WEIGHT));
        GeometryPool pool = world.geometry();
        if (meshId >= 0) {
            pool.replace(meshId, source);
        } else {
            meshId = pool.register(source).meshId();
            pool.facade(meshId, this);
        }
    }

    /** 物に使う番号（まだ取り込んでいなければ取り込む）。 */
    int use() {
        alive();
        if (meshId < 0) update();
        return meshId;
    }

    @Override
    public void dispose() {
        if (disposed) return;
        if (meshId >= 0 && world.geometry().facade(meshId) == this) {
            if (world.geometry().ownedByDocument(meshId)) throw new IllegalStateException("文書の形は捨てられない");
            world.disposeGeometry(meshId);
        }
        disposed = true;
        index = null;
        java.util.Arrays.fill(attributes, null);
    }
}

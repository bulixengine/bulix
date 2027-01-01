package io.github.bulixengine.core.l5_host.scene3d_api.scene_assets;

import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.geometry.GeometryPool;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshSource;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.PackedNormal;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.geometry.SkinRange;
import io.github.bulixengine.api.scene3d.material.BufferAttribute;
import io.github.bulixengine.api.scene3d.material.BufferGeometry;
import java.nio.ByteBuffer;

/**
 * {@link BufferGeometry} の実装: 世界への道と、形の番号だけを持つ（取り込んだ中身は世界の {@link GeometryPool} に、取り込む前の利用者の配列は場面に
 * 借りた {@link Draft} にある）。書き換えられない形（{@code frozen}）は配列を持たず、値は聞かれたときに世界から読む。
 */
public final class GeometryImpl implements BufferGeometry {
    private static final int POSITION = 0, NORMAL = 1, UV = 2, COLOR = 3, LIGHT = 4, SKIN_INDEX = 5, SKIN_WEIGHT = 6;
    private static final String[] NAMES = {"position", "normal", "uv", "color", "light", "skinIndex", "skinWeight"};
    private static final int[] SIZES = {3, 3, 2, 4, 2, 4, 4};
    /** 世界の頂点の中のバイト位置。 */
    private static final int[] OFFSETS = {0, MeshHandle.NORMAL_AT, MeshHandle.UV_AT, MeshHandle.COLOR_AT, MeshHandle.LIGHT_AT};

    /** 取り込む前の、利用者の配列（写さない）。 */
    private static final class Draft {
        final BufferAttribute[] attributes = new BufferAttribute[NAMES.length];
        int[] index;
    }

    final Lease<Scene3DWorld> world;
    private final boolean frozen;
    /** 取り込む前の配列（書き換えられない形・捨てた形なら null）。 */
    private Lease<Draft> draft;
    /** 世界の形の番号（まだ取り込んでいなければ -1）。 */
    private int meshId;
    private boolean disposed;

    /** まだ世界に無い、書き換えられる形。 */
    public GeometryImpl(Lease<Scene3DWorld> world) {
        this.world = world;
        this.draft = world.get().lend(new Draft());
        this.frozen = false;
        this.meshId = -1;
    }

    /** 世界にもうある、書き換えられない形。 */
    GeometryImpl(Lease<Scene3DWorld> world, int meshId) {
        this.world = world;
        this.frozen = true;
        this.meshId = meshId;
    }

    private static int slot(String name) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(name)) return i;
        throw new IllegalArgumentException("知らない頂点の値: " + name);
    }

    @Override public boolean isFrozen() { return frozen; }

    /** 形のある世界（捨てた形・終わった場面なら断る）。 */
    private Scene3DWorld alive() {
        Scene3DWorld w = world.get();
        if (disposed || meshId >= 0 && w.geometry().facade(meshId) != this) throw new IllegalStateException("捨てた形");
        return w;
    }

    private Draft open() {
        alive();
        if (frozen) throw new IllegalStateException("書き換えられない形（箱・球・板・glTF）");
        return draft.get();
    }

    @Override
    public BufferGeometry setAttribute(String name, BufferAttribute attribute) {
        Draft d = open();
        int s = slot(name);
        if (attribute != null && attribute.getItemSize() != SIZES[s] && !(s == COLOR && attribute.getItemSize() == 3)) {
            throw new IllegalArgumentException(name + " は " + SIZES[s] + " つずつ: " + attribute.getItemSize());
        }
        d.attributes[s] = attribute;
        return this;
    }

    @Override
    public BufferAttribute getAttribute(String name) {
        Scene3DWorld w = alive();
        int s = slot(name);
        if (!frozen) return draft.get().attributes[s];
        MeshHandle mesh = w.geometry().meshOrNull(meshId);
        if (s >= SKIN_INDEX) return skin(mesh, s == SKIN_INDEX);
        int size = SIZES[s];
        float[] out = new float[mesh.vertexCount() * size];
        for (int v = 0; v < mesh.vertexCount(); v++) {
            ByteBuffer from = mesh.vertices().data();
            int at = mesh.vertexAt(v) + OFFSETS[s];
            if (s == NORMAL) PackedNormal.read(from, at, out, v * size);
            else for (int k = 0; k < size; k++) out[v * size + k] = s >= COLOR ? (from.get(at + k) & 0xFF) / 255f : from.getFloat(at + k * Float.BYTES);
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
        open().index = indices;
        return this;
    }

    @Override
    public int[] getIndex() {
        Scene3DWorld w = alive();
        if (!frozen) return draft.get().index;
        MeshHandle mesh = w.geometry().meshOrNull(meshId);
        int[] out = new int[mesh.indexCount()];
        for (int i = 0; i < out.length; i++) out[i] = mesh.index(i);
        return out;
    }

    @Override
    public void update() {
        Draft d = open();
        BufferAttribute position = position(d);
        for (int s = 0; s < NAMES.length; s++) {
            if (d.attributes[s] != null && d.attributes[s].getCount() != position.getCount()) {
                throw new IllegalArgumentException(NAMES[s] + " の頂点の数が position と違う: " + d.attributes[s].getCount() + " と " + position.getCount());
            }
        }
        update(position.getCount(), d.index == null ? position.getCount() : d.index.length);
    }

    private static BufferAttribute position(Draft d) {
        if (d.attributes[POSITION] == null) throw new IllegalStateException("形に position が無い");
        return d.attributes[POSITION];
    }

    private static float[] array(Draft d, int slot) { return d.attributes[slot] == null ? null : d.attributes[slot].getArray(); }

    @Override
    public void update(int vertexCount, int indexCount) {
        Draft d = open();
        MeshSource source = new MeshSource(position(d).getArray(), array(d, NORMAL), array(d, UV), array(d, COLOR),
                d.attributes[COLOR] == null ? 4 : d.attributes[COLOR].getItemSize(), array(d, LIGHT), d.index, vertexCount, indexCount,
                array(d, SKIN_INDEX), array(d, SKIN_WEIGHT));
        GeometryPool pool = world.get().geometry();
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
        disposed = true;
        draft = null;
        if (!world.isClosed() && meshId >= 0 && world.get().geometry().facade(meshId) == this) world.get().disposeGeometry(meshId);
    }
}

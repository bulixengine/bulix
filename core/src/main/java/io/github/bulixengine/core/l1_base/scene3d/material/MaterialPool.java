package io.github.bulixengine.core.l1_base.scene3d.material;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.Scene3DKind;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.BlendMode3D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 3D マテリアルプール。ID 0 にはデフォルト白色マテリアルを事前登録する。
 */
public final class MaterialPool {
    private static final MaterialDesc WHITE = MaterialDesc.ofColor(0, 0xFFFFFFFF);

    private final List<MaterialDesc> materials = new ArrayList<>();
    /** 捨てて空いた番号。 */
    private int[] freeIds = new int[8];
    private int freeCount;
    /** 公開 API の取っ手（番号ごとに 1 つ。捨てると外れる）。 */
    private Object[] facades = new Object[16];
    /** 番号順の材質の表の、今の不変の写し（登録・差し替えのたびに捨てる）。 */
    private MaterialDesc[] table;
    /** 表と一緒に求める、透ける物を描く種類（{@link #glass}）。 */
    private Scene3DKind glass;
    /** 差し替えの知らせ先（{@code Scene3DWorld}）。 */
    private final Runnable changed;

    public MaterialPool() {
        this(() -> { });
    }

    public MaterialPool(Runnable changed) {
        this.changed = changed;
        materials.add(WHITE);
    }

    /** {@code look} を空いた番号で登録する（{@code look} の番号は使わない）。 */
    public synchronized MaterialDesc register(MaterialDesc look) {
        table = null; // 登録しただけでは絵は変わらない（使うノードが知らせる）
        if (freeCount > 0) {
            MaterialDesc desc = look.withId(freeIds[--freeCount]);
            materials.set(desc.materialId(), desc);
            return desc;
        }
        MaterialDesc desc = look.withId(materials.size());
        materials.add(desc);
        return desc;
    }

    public MaterialDesc register(int baseColorArgb, float metallic, float roughness, int emissiveRgb, float emissiveStrength,
                                 BlendMode3D blendMode, boolean doubleSided, boolean unlit) {
        return register(baseColorArgb, metallic, roughness, emissiveRgb, emissiveStrength, blendMode, doubleSided, unlit, null, false);
    }

    /**
     * ベースカラー画像つき。{@code repeat} は UV が 0〜1 の外でタイル状に繰り返すか（false は端の色が伸びる）。
     * {@link BlendMode3D#MASK} は既定のしきい値（{@link MaterialDesc#DEFAULT_CUTOFF}）で切り抜く。
     */
    public MaterialDesc register(int baseColorArgb, float metallic, float roughness, int emissiveRgb, float emissiveStrength,
                                 BlendMode3D blendMode, boolean doubleSided, boolean unlit, Texture3D baseColorMap, boolean repeat) {
        return register(new MaterialDesc(0, baseColorArgb, metallic, roughness, emissiveRgb, emissiveStrength,
                blendMode == null ? BlendMode3D.OPAQUE : blendMode, blendMode == BlendMode3D.MASK ? MaterialDesc.DEFAULT_CUTOFF : 0f,
                doubleSided, unlit, baseColorMap, repeat, true));
    }

    public MaterialDesc registerColor(int baseColorArgb) { return register(MaterialDesc.ofColor(0, baseColorArgb)); }

    public MaterialDesc get(int materialId) {
        if (materialId < 0 || materialId >= materials.size()) {
            return materials.get(0);
        }
        return materials.get(materialId);
    }

    /**
     * 登録済みの材質を同じ番号のまま差し替える（その番号を使う全ノードの見た目が変わる）。{@code desc.materialId()} は
     * {@code materialId} と同じでなければならない。
     */
    public synchronized void replace(int materialId, MaterialDesc desc) {
        if (materialId < 0 || materialId >= materials.size()) throw new IllegalArgumentException("no such material: " + materialId);
        if (desc.materialId() != materialId) throw new IllegalArgumentException("materialId mismatch");
        materials.set(materialId, desc);
        table = null;
        changed.run();
    }

    /** 画像 {@code image} を使っている材質を、その版 {@code next}（null なら画像なし）に替える。 */
    public synchronized void showMap(TextureSlot image, Texture3D next) {
        for (int id = 0, n = materials.size(); id < n; id++) {
            MaterialDesc m = materials.get(id);
            if (m.uses(image)) replace(id, m.showing(image, next));
        }
    }

    /** 材質を捨てる（番号は次の材質が使う。使っているノードを外すのは {@code Scene3DWorld#disposeMaterial}）。 */
    public synchronized void dispose(int materialId) {
        if (materialId <= 0 || materialId >= materials.size()) throw new IllegalArgumentException("no such material: " + materialId);
        materials.set(materialId, WHITE.withId(materialId)); // 貼っていた画像を手放す
        table = null;
        if (materialId < facades.length) facades[materialId] = null;
        if (freeCount == freeIds.length) freeIds = Arrays.copyOf(freeIds, freeCount * 2);
        freeIds[freeCount++] = materialId;
    }

    public Object facade(int materialId) { return materialId < facades.length ? facades[materialId] : null; }

    public void facade(int materialId, Object facade) {
        if (materialId >= facades.length) facades = Arrays.copyOf(facades, Math.max(materialId + 1, facades.length * 2));
        facades[materialId] = facade;
    }

    /** 番号順の材質の表（変わっていなければ同じ実体。書き換えない）。 */
    public synchronized MaterialDesc[] table() {
        if (table == null) {
            table = materials.toArray(new MaterialDesc[0]);
            glass = Scene3DKind.MATTE;
            for (MaterialDesc m : table) if (m.blended() && !m.unlit() && m.kind(false).compareTo(glass) > 0) glass = m.kind(false);
        }
        return table;
    }

    /**
     * 直射の光の無い世界で、照明を受けて透ける材質の全てを描くシェーダーの種類: どれか 1 つでも要るなら、重い方。透ける物は奥から描くので、種類の順には
     * 並べられず、材質ごとに分けると、1 つおきに切り替わりうる。
     */
    public synchronized Scene3DKind glass() {
        table();
        return glass;
    }

    /** 番号の数（捨てて空いた番号も数える）。 */
    public int count() {
        return materials.size();
    }
}

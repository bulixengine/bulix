package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshShapes;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialDesc;
import io.github.bulixengine.core.l1_base.scene3d.material.Texture3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.BlendMode3D;
import java.util.Arrays;

/**
 * 1 つの 3D ワールドの、文書の部分木を貼った板（BX-213J）の表。板は照らさない半透明の四角形のメッシュで、貼る画像は
 * {@link Texture3D#ofPanel}（描画器が文書の絵を引く）。大きさは文書のレイアウトが決めるので、組んだ後に {@link #fit} で写す。板の値
 * （{@link PanelPart}）はノードと画像が同じ実体を持つ。
 *
 * <p>板は数個なので線形に引く。形と材質は板ごとに 1 つずつ持ち、{@link #remove} で捨てる。</p>
 */
public final class PanelNodes {
    /** ワールドの長さ 1 に入る CSS px の既定。 */
    public static final float PIXELS_PER_UNIT = 100f;
    private static final int[] NONE = {};

    private record Entry(int node, int generation, int mesh, int material, Object element, PanelPart panel) { }

    private final Scene3DWorld world;
    private Entry[] entries = {};

    PanelNodes(Scene3DWorld world) {
        this.world = world;
    }

    public int count() { return entries.length; }

    /** {@code i} 番目の板の、文書の節の番号。 */
    public int number(int i) { return entries[i].panel.number(); }

    /** {@code i} 番目の板のノード。 */
    public int node(int i) { return entries[i].node; }

    /** {@code i} 番目の板の中身を入れる要素（足した側が渡したもの。世界は中を見ない）。 */
    public Object element(int i) { return entries[i].element; }

    /** {@code i} 番目の板のノードが生きているか（番号を別のノードが使い回していれば偽）。 */
    public boolean isAlive(int i) { return alive(entries[i]); }

    /** 文書の節 {@code number} の板の要素（無ければ null）。 */
    public Object elementOf(int number) {
        for (Entry e : entries) if (e.panel.number() == number) return e.element;
        return null;
    }

    private boolean alive(Entry e) {
        return world.arena().isAlive(e.node) && world.arena().generation(e.node) == e.generation;
    }

    /** ノード {@code node} を、文書の節 {@code number}（要素 {@code element}）を貼る板にする（{@link #fit} が大きさを決めるまで描かない）。 */
    public void add(int node, int number, Object element) {
        PanelPart panel = new PanelPart(number, PIXELS_PER_UNIT, 0, 0);
        int mesh = world.geometry().register(MeshShapes.panel(1f, 1f)).meshId();
        int material = world.materials().register(look(0, panel)).materialId();
        entries = Arrays.copyOf(entries, entries.length + 1);
        entries[entries.length - 1] = new Entry(node, world.arena().generation(node), mesh, material, element, panel);
        world.arena().setPart(node, panel);
        world.arena().setMaterial(node, material);
    }

    private static MaterialDesc look(int id, PanelPart panel) {
        return new MaterialDesc(id, 0xFFFFFFFF, 0f, 1f, 0, 0f, BlendMode3D.TRANSPARENT, 0f, true, true, Texture3D.ofPanel(panel), false, true);
    }

    /** 板 {@code node} の、ワールドの長さ 1 に入る CSS px を替える。 */
    public void pixelsPerUnit(int node, float pixels) {
        for (int i = 0; i < entries.length; i++) {
            Entry e = entries[i];
            if (e.node == node && alive(e)) become(i, new PanelPart(e.panel.number(), pixels, e.panel.width(), e.panel.height()));
        }
    }

    /** {@code i} 番目の板の、組んだ大きさ（CSS px。箱が無ければ 0）を写す。画素の升目に合わせて切り上げる。 */
    public void fit(int i, float width, float height) {
        PanelPart p = entries[i].panel;
        int w = width > 0f && height > 0f ? (int) Math.ceil(width) : 0, h = w > 0 ? (int) Math.ceil(height) : 0;
        if (p.width() != w || p.height() != h) become(i, new PanelPart(p.number(), p.pixelsPerUnit(), w, h));
    }

    private void become(int i, PanelPart panel) {
        Entry e = entries[i];
        if (panel.equals(e.panel) || !alive(e)) return;
        entries[i] = new Entry(e.node, e.generation, e.mesh, e.material, e.element, panel);
        world.arena().setPart(e.node, panel);
        world.materials().replace(e.material, look(e.material, panel));
        boolean shown = panel.width() > 0;
        if (shown) world.geometry().replace(e.mesh, MeshShapes.panel(panel.width() / panel.pixelsPerUnit(), panel.height() / panel.pixelsPerUnit()));
        world.arena().setMesh(e.node, shown ? e.mesh : -1);
    }

    /** 文書の節 {@code number} の板の、形と材質を捨てる（ノードの寿命は呼び手が決める）。無ければ何もしない。 */
    public void remove(int number) {
        for (int i = 0; i < entries.length; i++) {
            Entry e = entries[i];
            if (e.panel.number() != number) continue;
            Entry[] rest = new Entry[entries.length - 1];
            System.arraycopy(entries, 0, rest, 0, i);
            System.arraycopy(entries, i + 1, rest, i, rest.length - i);
            entries = rest;
            world.disposeGeometry(e.mesh);
            world.disposeMaterial(e.material);
            return;
        }
    }

    /** 捨てたノードの板を 1 枚選び、形と材質を捨てて、その要素を返す（無ければ null）。 */
    public Object takeDead() {
        for (Entry e : entries) {
            if (alive(e)) continue;
            remove(e.panel.number());
            return e.element;
        }
        return null;
    }

    /** 絵に出る板のノードの番号（変形は解いてあること）。 */
    int[] shown() {
        int[] out = NONE;
        for (Entry e : entries) {
            if (e.panel.width() == 0 || !alive(e) || !world.arena().isShown(e.node)) continue;
            out = Arrays.copyOf(out, out.length + 1);
            out[out.length - 1] = e.node;
        }
        return out;
    }
}

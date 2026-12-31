package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.primitives.Leases;
import io.github.bulixengine.core.l1_base.scene3d.geometry.GeometryPool;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialPool;
import io.github.bulixengine.core.l1_base.scene3d.material.Texture3D;
import io.github.bulixengine.core.l1_base.scene3d.material.TextureSlot;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraOrbit;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.Fog3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.LightDesc;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.SceneLook;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.WorkingColor;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.function.IntFunction;

/**
 * 1 つの 3D の世界（GPU にも文書にも依らない）。Java の API と glTF はどれもここへ書く。どこにどう映すかは窓 {@code ViewportState} が持ち、
 * 1 つの世界を何枚の窓で映しても、変形・骨・形・板は 1 回だけ解いて写す。
 *
 * <p>見た目に効く変更は全て {@link #touch} を通り、直近の写しを捨てて、写しの後の最初の 1 回だけを {@link #onChange} の口へ知らせる
 * （ビューは変更台帳へ「この世界が変わった」と書く）。変更の回数は数えない。</p>
 *
 * <p>この物が世界の中身の全部で、利用者の取っ手は {@link #ref} だけを持つ（BX-382）。終わると道が切れて、中身は丸ごと消える。</p>
 */
public final class Scene3DWorld {
    private static final NodeChunk[] NO_NODES = {};

    private final long worldId;
    /** 取っ手に貸した中身（世界そのものを含む）。終わると全て切れる。 */
    private final Leases leases = new Leases("場面は終わった");
    private final Lease<Scene3DWorld> ref = leases.lend(this);
    private Runnable onChange = () -> { };
    private final Scene3DArena arena = new Scene3DArena(this::touch);
    private final GeometryPool geometry;
    private final MaterialPool materials = new MaterialPool(this::touch);
    private final LightDesc light = new LightDesc(this::lightChanged);
    private final PanelNodes panels = new PanelNodes(this);
    private final SkinnedNodes skinned = new SkinnedNodes();
    private final Raycaster3D caster = new Raycaster3D();
    private SceneLook look = SceneLook.DEFAULT;
    /** 番号を振った骨組みの数（{@link Skeleton3D#number}）。 */
    private int skeletons;
    /** 板の中の入力の元にした窓の番号（{@link #inputViewport}。まだ無ければ 0）。 */
    private long inputViewport;

    /** ライトのノードと、その世代（足した順。消えたものは次に写すときに詰める）。 */
    private int[] lightNodes = new int[8], lightGenerations = new int[8];
    private int lightCount;

    /** 直近の写し（変わったら null）と、次の写しへ共有できる部分。 */
    private Scene3DSnapshot snapshot;
    private NodeChunk[] nodeChunks = NO_NODES;
    private LightDesc lightPart;

    public Scene3DWorld() {
        this(0L);
    }

    public Scene3DWorld(long worldId) {
        this(worldId, ByteBuffer::allocateDirect);
    }

    /** {@code memory} は形の置き場のメモリの出所（バイト数 → ヒープの外のバッファ）。 */
    Scene3DWorld(long worldId, IntFunction<ByteBuffer> memory) {
        this.worldId = worldId;
        this.geometry = new GeometryPool(this::touch, memory);
    }

    public long worldId() { return worldId; }
    /** この世界への道（利用者の取っ手が、世界の代わりに持つ。いつも同じ実体）。 */
    public Lease<Scene3DWorld> ref() { return ref; }
    public Scene3DArena arena() { return arena; }
    public GeometryPool geometry() { return geometry; }
    public MaterialPool materials() { return materials; }
    /** 文書の部分木を貼った板。 */
    public PanelNodes panels() { return panels; }
    /** 世界に置いたライト（1 つも無ければ既定のライト）。ライトのノードは、写すときにこの後ろへ足す。 */
    public LightDesc light() { return light; }
    /** レイキャスト（イベントの当たりと公開の {@code Raycaster} が、同じ境界箱の木を使う）。 */
    public Raycaster3D caster() { return caster; }

    int nextSkeleton() { return ++skeletons; }

    /** 中身 {@code content} を、世界が終わるまで貸す（利用者の取っ手が、中身の代わりに持つ）。 */
    public <T> Lease<T> lend(T content) { return leases.lend(content); }

    // ------------------------------------------------------------------ 変更の知らせ

    /** 写しを取った後の最初の変更を {@code action} へ知らせる（ビューが変更台帳へ書く）。 */
    public void onChange(Runnable action) { this.onChange = action; }

    private void touch() {
        if (snapshot == null) return; // 前の写しの後の変更は、もう知らせた
        snapshot = null;
        onChange.run();
    }

    private void lightChanged() {
        lightPart = null;
        touch();
    }

    /** 世界を終える（場面を終えた・文書を替えた・ビューを閉じた）。渡した写しは自分の分を持つので、描いている途中のフレームはそのまま読める。 */
    public void close() {
        onChange = () -> { };
        leases.close();
    }

    public boolean isClosed() { return leases.isClosed(); }

    private Object facade;

    /** 公開の {@code Scene} の側の中身（取っ手の表・受け手ほか。まだ無ければ null。寿命を世界とそろえるために、世界の中身としてここで持つ）。 */
    public Object facade() { return facade; }

    public void facade(Object facade) { this.facade = facade; }

    // ------------------------------------------------------------------ 設定

    /** 世界の見た目（背景・霧・ブロックの光）。 */
    public SceneLook look() { return look; }

    private Scene3DWorld look(SceneLook next) {
        if (next.equals(look)) return this;
        if (next.working() != look.working()) lightPart = null; // ライトの色も計算の値で持つ
        look = next;
        touch();
        return this;
    }

    public Scene3DWorld clearColorArgb(int argb) { return look(look.withClearColor(argb)); }

    /** 霧: 視点からの距離 {@code near} から {@code far} へ向けて、物の色を {@code rgb} へ寄せる（背景には掛けない）。 */
    public Scene3DWorld fog(int rgb, float near, float far) { return fog(rgb, near, far, Fog3D.SPHERE); }

    public Scene3DWorld fog(int rgb, float near, float far, Fog3D shape) { return look(look.withFog(shape, rgb & 0xFFFFFF, near, far)); }

    public Scene3DWorld clearFog() { return look(look.withFog(Fog3D.NONE, 0, 0f, 1f)); }

    /** 頂点のブロックの光が 1 の所に届く光。 */
    public Scene3DWorld blockLight(int rgb, float intensity) { return look(look.withBlockLight(rgb & 0xFFFFFF, intensity)); }

    /** 色を計算するときの値を選ぶ。 */
    public Scene3DWorld working(WorkingColor next) { return look(look.withWorking(next)); }

    /**
     * 板の中の入力の元にした窓の番号（まだ無ければ 0）。1 枚の板を何枚の窓で映しても、フォーカスと入力の状態は文書に 1 つなので、板の中の位置は
     * この窓で写す（文字の選択・IME の候補の位置・一覧）。
     */
    public long inputViewport() { return inputViewport; }

    public void inputViewport(long id) { this.inputViewport = id; }

    /** 形を捨てる。使っているノードは形の無いノードになる。 */
    public void disposeGeometry(int meshId) {
        for (int id = 0, n = arena.highWater(); id < n; id++) if (arena.isAlive(id) && arena.meshId(id) == meshId) arena.setMesh(id, -1);
        geometry.dispose(meshId);
    }

    /** 材質を捨てる。使っているノードは既定の材質（白）になる。 */
    public void disposeMaterial(int materialId) {
        for (int id = 0, n = arena.highWater(); id < n; id++) if (arena.isAlive(id) && arena.materialId(id) == materialId) arena.setMaterial(id, 0);
        materials.dispose(materialId);
    }

    /** 画像を捨てる。貼っている（{@code MaterialDesc#lightMap} にしている）材質は、画像の無い材質になる。貼っている材質が無くても、描画の側が放せるように次の写しを取らせる。 */
    public void disposeTexture(TextureSlot image) {
        image.dispose();
        materials.showMap(image, null);
        touch();
    }

    /** 画像の範囲を {@code argb}（詰めた {@code w × h} 個）に書き換える。貼っている材質が無ければ、絵は変わらない。 */
    public void updateTexture(TextureSlot image, int x, int y, int w, int h, int[] argb) {
        Texture3D before = image.now(), next = before.with(x, y, w, h, argb);
        if (next == before) return;
        image.now(next);
        materials.showMap(image, next);
    }

    // ------------------------------------------------------------------ カメラとライトのノード

    /** ノード {@code id} をカメラ・ライト・骨で動く物・モデルの根にする（設定を替えるのも同じ口）。 */
    public void setPart(int id, NodePart part) {
        boolean known = arena.part(id) instanceof NodePart.Light, skin = arena.part(id) instanceof SkinPart;
        arena.setPart(id, part);
        if (part instanceof NodePart.Light) {
            if (!known) {
                if (lightCount == lightNodes.length) {
                    lightNodes = Arrays.copyOf(lightNodes, lightCount * 2);
                    lightGenerations = Arrays.copyOf(lightGenerations, lightCount * 2);
                }
                lightNodes[lightCount] = id;
                lightGenerations[lightCount++] = arena.generation(id);
            }
            lightChanged();
        } else if (part instanceof NodePart.Camera) {
            touch();
        } else if (part instanceof SkinPart) {
            if (!skin) skinned.add(arena, id);
            arena.setMesh(id, arena.meshId(id)); // 箱を解き直す
        }
    }

    /** カメラのノード {@code id} を、その注視点のまわりで回す。 */
    public void orbit(int id, float dYaw, float dPitch) {
        CameraSpec c = aimed(id);
        CameraOrbit.orbit(c, dYaw, dPitch);
        aim(id, c);
    }

    /** カメラのノード {@code id} を、その注視点へ寄せる・離す。 */
    public void zoom(int id, float factor) {
        NodePart.Camera p = (NodePart.Camera) arena.part(id);
        if (p.orthographic()) {
            if (!(factor > 0f) || Float.isInfinite(factor)) return;
            setPart(id, new NodePart.Camera(true, p.fovYRadians(), Math.max(1e-6f, p.height() * factor), p.near(), p.far(),
                    p.targetX(), p.targetY(), p.targetZ()));
            return;
        }
        CameraSpec c = aimed(id);
        CameraOrbit.zoom(c, factor);
        aim(id, c);
    }

    private CameraSpec aimed(int id) {
        solve();
        NodePart.Camera p = (NodePart.Camera) arena.part(id);
        int m = id * Scene3DArena.MAT_STRIDE;
        CameraSpec c = new CameraSpec();
        c.lookAt(arena.worldMat().get(m + 12), arena.worldMat().get(m + 13), arena.worldMat().get(m + 14),
                p.targetX(), p.targetY(), p.targetZ(), 0f, 1f, 0f);
        return c;
    }

    private void aim(int id, CameraSpec c) {
        NodeAim.moveTo(arena, id, c.eyeX(), c.eyeY(), c.eyeZ());
        NodeAim.lookAt(arena, id, c.eyeX(), c.eyeY(), c.eyeZ(), c.targetX(), c.targetY(), c.targetZ(), true);
    }

    /** 変わったノードの変形を今解く（ワールドの行列を読む前に呼ぶ）。 */
    public void solve() {
        if (geometry.anyRewritten()) {
            arena.queueRewritten(geometry);
            geometry.settle();
        }
        Transform3DSystem.update(arena, geometry);
        skinned.refresh(arena, geometry);
    }

    // ------------------------------------------------------------------ 写し

    /**
     * 今のワールドの不変の写し（論理の側で変形を解いて作り、描画の側はこれだけを読む）。変わっていなければ前と同じ実体を返すので、
     * フレームの値は参照で比べられる。変わった部分（ノードの塊・ライト・材質・ジオメトリ）だけを作り直す。
     */
    public Scene3DSnapshot snapshot() {
        if (snapshot == null) {
            solve();
            boolean moved = foldNodes();
            if (lightPart == null || (moved && lightCount > 0)) lightPart = resolveLights();
            snapshot = new Scene3DSnapshot(this, lightPart, nodeChunks);
        }
        return snapshot;
    }

    /** 変わった塊を作り直す。解き直したノードがあったか。描ける物の無い塊どうしは変わっていないとみなす（列の実体を保つ）。 */
    private boolean foldNodes() {
        int n = Scene3DArena.chunks(arena.highWater());
        NodeChunk[] now = nodeChunks;
        boolean moved = false;
        for (int c = 0; c < n; c++) {
            if (!arena.takeStale(c)) continue;
            moved = true;
            NodeChunk was = c < now.length ? now[c] : NodeChunk.EMPTY, next = NodeChunk.of(arena, geometry, c);
            if (next == NodeChunk.EMPTY && was == NodeChunk.EMPTY) continue;
            if (now == nodeChunks) {
                now = Arrays.copyOf(nodeChunks, n);
                for (int k = nodeChunks.length; k < n; k++) now[k] = NodeChunk.EMPTY;
            }
            now[c] = next;
        }
        nodeChunks = now;
        return moved;
    }

    /** カメラのノード {@code node} の、今の姿勢で写すカメラ（変形は解いてあること）。 */
    public CameraSpec cameraAt(int node) {
        CameraSpec c = new CameraSpec();
        NodePart.Camera p = (NodePart.Camera) arena.part(node);
        int m = node * Scene3DArena.MAT_STRIDE;
        var w = arena.worldMat();
        float x = w.get(m + 12), y = w.get(m + 13), z = w.get(m + 14);
        c.lookAt(x, y, z, x - w.get(m + 8), y - w.get(m + 9), z - w.get(m + 10), w.get(m + 4), w.get(m + 5), w.get(m + 6));
        if (p.orthographic()) c.setOrthographic(p.height(), 1f, p.near(), p.far());
        else c.setPerspective(p.fovYRadians(), 1f, p.near(), p.far());
        return c;
    }

    /**
     * 世界に置いたライトの後ろへ、絵に出るライトのノードを足した組。ノードが 1 つでも絵に出れば既定のライトは使わない。主ライト（指向性）は最初の
     * 1 灯だけで、環境光は足し合わせ、ポイントとスポットは {@link LightDesc#MAX_EXTRA} 灯まで（描画器のシェーダの上限）。
     */
    private LightDesc resolveLights() {
        WorkingColor working = look.working();
        LightDesc out = light.copy();
        if (light.isDefault()) out.work(working);
        boolean cleared = !light.isDefault(), main = cleared && light.intensity() > 0f;
        int kept = 0;
        for (int i = 0; i < lightCount; i++) {
            int id = lightNodes[i];
            if (!arena.isAlive(id) || arena.generation(id) != lightGenerations[i]) continue;
            lightNodes[kept] = id;
            lightGenerations[kept++] = lightGenerations[i];
            if (!(arena.part(id) instanceof NodePart.Light l)) continue;
            if (l.kind() != NodePart.LightKind.AMBIENT) out.switchable(true);
            if (!arena.isShown(id)) continue;
            if (!cleared) {
                out.setColor(0f, 0f, 0f, 0f);
                out.setAmbient(0f, 0f, 0f);
                cleared = true;
            }
            int m = id * Scene3DArena.MAT_STRIDE;
            var w = arena.worldMat();
            float x = w.get(m + 12), y = w.get(m + 13), z = w.get(m + 14), dx = -w.get(m + 8), dy = -w.get(m + 9), dz = -w.get(m + 10);
            float r = working.channel(l.rgb(), 16), g = working.channel(l.rgb(), 8), b = working.channel(l.rgb(), 0), k = l.intensity();
            switch (l.kind()) {
                case AMBIENT -> out.setAmbient(out.ambientR() + r * k, out.ambientG() + g * k, out.ambientB() + b * k);
                case POINT -> out.addPoint(x, y, z, r, g, b, k, l.range());
                case SPOT -> out.addSpot(x, y, z, dx, dy, dz, r, g, b, k, l.range(), l.innerDegrees(), l.outerDegrees());
                case DIRECTIONAL -> {
                    if (main) continue;
                    main = true;
                    out.setDirection(dx, dy, dz);
                    out.setColor(r, g, b, k);
                    out.setShadow(l.castShadow(), l.shadowDistance());
                }
            }
        }
        lightCount = kept;
        return out;
    }
}

package io.github.bulixengine.common.view;

import io.github.bulixengine.core.net.ResourceUrls;

import io.github.bulixengine.core.css.ColorParser;
import io.github.bulixengine.core.dom.node.ChangeKind;
import io.github.bulixengine.core.dom.node.ChangeLedger;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.SelectorIndex;
import io.github.bulixengine.core.net.DataUri;
import io.github.bulixengine.core.raster.DecodedBitmap;
import io.github.bulixengine.core.raster.ImageDecoder;
import io.github.bulixengine.core.scene3d.BlendMode3D;
import io.github.bulixengine.core.scene3d.GltfBinaryLoader;
import io.github.bulixengine.core.scene3d.LightDesc;
import io.github.bulixengine.core.scene3d.LinearColor;
import io.github.bulixengine.core.scene3d.MaterialDesc;
import io.github.bulixengine.core.scene3d.MeshHandle;
import io.github.bulixengine.core.scene3d.Scene3DArena;
import io.github.bulixengine.core.scene3d.Scene3DTags;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.core.scene3d.Texture3D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongConsumer;
import java.util.function.LongFunction;

/**
 * 宣言的 3D（X3-3）: {@code <scene-3d>} の子 {@code <camera-3d>}・{@code <light-3d>}・{@code <mesh-3d>}・{@code <group-3d>} の属性を
 * {@link Scene3DWorld} へ写す。DOM は 2D の箱を作らないので、ここが記述の唯一の読み手。{@code data-bind="rotation:heroRot"} のような
 * 属性への束縛（{@link Bindings}）は属性を書き換えるだけなので、次の同期でそのまま反映される。
 *
 * <p>差分更新: どのシーンを読み直すかは変更台帳から決め（{@link #syncChanges}。文書の全部はたどらない）、読み直したシーンでも
 * 各要素の属性の署名が変わったときだけ世界へ書く（静止した文書では世界の変更回数が増えない = 描き直されない）。
 * 消えた要素のノードは解放し、文書から外れたシーンの世界は捨てる（世界はシーンの要素のもの）。形（箱・球・板）と材質と画像は {@code <scene-3d>} ごとに同じ記述を共有するので、記述を変え続けても
 * プールは増えない。</p>
 *
 * <p>属性（数値は空白かカンマ区切り。角度は度）:</p>
 * <ul>
 *   <li>{@code <scene-3d>}: {@code data-background}（色）・{@code data-bloom}（{@code true}）・{@code data-bloom-threshold}・
 *       {@code data-bloom-intensity}・{@code data-bloom-sigma}・{@code data-msaa}・{@code data-fov}（{@code <camera-3d>} が無いときの既定）</li>
 *   <li>{@code <camera-3d>}: {@code position}・{@code look-at}・{@code up}・{@code fov}・{@code near}・{@code far}</li>
 *   <li>{@code <light-3d>}: {@code type}（{@code directional}・{@code ambient}・{@code point}・{@code spot}）・{@code direction}・
 *       {@code position}・{@code color}・{@code intensity}・{@code range}・{@code inner}・{@code outer}</li>
 *   <li>{@code <group-3d>} / {@code <mesh-3d>}: {@code position}・{@code rotation}・{@code scale}・{@code hidden}。{@code <mesh-3d>} は
 *       {@code shape}（{@code box}・{@code sphere}・{@code plane}）と {@code size}・{@code radius}、または {@code src}（{@code data:} か
 *       {@code classpath:} の glTF）、材質 {@code color}・{@code metallic}・{@code roughness}・{@code emissive}・
 *       {@code emissive-strength}・{@code unlit}・{@code double-sided}・{@code texture}（{@code data:} か {@code classpath:} の画像）・
 *       {@code texture-repeat}</li>
 *   <li>{@code <ui-panel-3d>}: {@code position}・{@code rotation}・{@code scale}・{@code hidden}（中身と大きさは HTML と CSS。100 CSS px が長さ 1）</li>
 * </ul>
 */
public final class Scene3DDomSync {
    /** {@code <scene-3d>} のタグの Bloom のビット（子孫の Bloom がこれを含まない部分木にシーンは無い）。 */
    private static final long SCENE_BITS = SelectorIndex.nameBits(Scene3DTags.SCENE);

    private final LongFunction<Scene3DWorld> worlds;
    /** シーンが文書から外れたときに、その世界を捨てる口（世界はシーンの要素のもの。同じ番号を後で別のシーンが使っても前の記述が残らない）。 */
    private final LongConsumer dropWorld;
    /** 文書の中の、祖先にシーンを持たない {@code <scene-3d>}（節の番号 → 状態）。 */
    private final Map<Long, SceneState> scenes = new HashMap<>();
    private final List<HtmlNode> foundScratch = new ArrayList<>(2);

    public Scene3DDomSync(LongFunction<Scene3DWorld> worlds, LongConsumer dropWorld) {
        this.worlds = worlds;
        this.dropWorld = dropWorld;
    }

    private void drop(SceneState st) {
        dropWorld.accept(st.id);
    }

    /**
     * 文書の中の全 {@code <scene-3d>} を最初から同期する（文書を入れたときと、台帳を読まずに全体を組み直すフレーム）。消えたシーンの
     * 世界は捨てる。
     */
    public void syncAll(HtmlNode root) {
        if (root == null) return;
        foundScratch.clear();
        collect(root, foundScratch);
        Map<Long, SceneState> kept = new HashMap<>();
        for (int i = 0, fn = foundScratch.size(); i < fn; i++) {
            HtmlNode scene = foundScratch.get(i);
            adopt(scene, kept).sync(scene);
        }
        for (SceneState gone : scenes.values()) if (!kept.containsValue(gone)) drop(gone); // シーンの数は小さい
        scenes.clear();
        scenes.putAll(kept);
        foundScratch.clear();
    }

    /**
     * 凍結した変更台帳の分だけ同期する（M5-4 ⑤。以前は DOM の変わったフレームごとに文書の全部をたどってシーンを探した）。
     * 新しいシーンは子の並びが変わった親の下だけを探し（セレクタの索引の子孫の Bloom がシーンのタグを含まない部分木は降りない）、
     * 既知のシーンは子の並びが変わった世代にだけ接続を確かめ（祖先を辿るだけ）、中身は台帳がそのシーンの下に変更を持つときだけ
     * 読み直す。あふれた世代は {@link #syncAll} へ退く。
     */
    public void syncChanges(HtmlNode root, ChangeLedger ledger) {
        if (root == null) return;
        if (ledger.frozenOverflow()) {
            syncAll(root);
            return;
        }
        int n = ledger.frozenSize();
        if (n == 0) return;
        boolean structural = false;
        foundScratch.clear();
        for (int i = 0; i < n; i++) {
            if (!ledger.frozenIs(i, ChangeKind.CHILDREN)) continue;
            structural = true;
            HtmlNode parent = ledger.frozenNode(i);
            if (parent == null || SelectorIndex.rejectsDescendants(parent, SCENE_BITS) || !outsideScenes(parent, root)) continue;
            List<HtmlNode> ch = parent.children();
            for (int c = 0, cn = ch.size(); c < cn; c++) collect(ch.get(c), foundScratch);
        }
        if (structural && !scenes.isEmpty()) { // 外れた・別のシーンの中へ移った・番号が替わったシーンを捨てる（シーンの数 × 深さ）
            Iterator<SceneState> it = scenes.values().iterator();
            while (it.hasNext()) {
                SceneState st = it.next();
                HtmlNode p = st.node.parent();
                if (p == null || !outsideScenes(p, root) || st.node.nodeId() != st.id) {
                    drop(st);
                    it.remove();
                }
            }
        }
        Set<SceneState> fresh = null;
        for (int i = 0, fn = foundScratch.size(); i < fn; i++) {
            HtmlNode scene = foundScratch.get(i);
            SceneState known = scenes.get(scene.nodeId());
            if (known != null && known.node == scene) continue; // 既知のシーンの祖先が子の並びを変えただけ
            SceneState st = adopt(scene, scenes);
            if (fresh == null) fresh = Collections.newSetFromMap(new IdentityHashMap<>());
            fresh.add(st);
            st.sync(scene);
        }
        foundScratch.clear();
        for (SceneState st : scenes.values()) {
            if ((fresh == null || !fresh.contains(st)) && ledger.touches(st.node)) st.sync(st.node);
        }
    }

    /** 見つけたシーンの状態を {@code into} へ入れる（番号が同じで節が替わったなら、前の節の世界を捨てて作り直す）。 */
    private SceneState adopt(HtmlNode scene, Map<Long, SceneState> into) {
        long id = scene.nodeId();
        SceneState st = scenes.get(id);
        if (st != null && st.node != scene) {
            drop(st);
            scenes.remove(id);
            st = null;
        }
        if (st == null) st = new SceneState(id, worlds.apply(id), scene);
        into.put(id, st);
        return st;
    }

    /**
     * {@code n} が 3D のビューポートか: 名前が {@code scene-3d} で、ビューの語彙が公式の 3D 拡張の定義（役割 {@code SCENE}）を持つ（M6f-5C。拡張を
     * 入れないビューの {@code <scene-3d>} は名前の知られていない要素で、世界を作らない）。
     */
    static boolean scene(HtmlNode n) {
        return Scene3DTags.isScene(n.tag) && n.is(io.github.bulixengine.core.dom.element.ElementRole.SCENE);
    }

    /** {@code n} とその祖先にシーンが無く、{@code root} へ届くか。 */
    private static boolean outsideScenes(HtmlNode n, HtmlNode root) {
        for (HtmlNode cur = n; cur != null; cur = cur.parent()) {
            if (scene(cur)) return false;
            if (cur == root) return true;
        }
        return false;
    }

    /** {@code n} の部分木の、祖先にシーンを持たないシーン（シーンの中と、子孫の Bloom がシーンのタグを含まない部分木へは降りない）。 */
    private static void collect(HtmlNode n, List<HtmlNode> out) {
        if (scene(n)) {
            out.add(n);
            return;
        }
        if (SelectorIndex.rejectsDescendants(n, SCENE_BITS)) return;
        List<HtmlNode> ch = n.children();
        for (int i = 0, cn = ch.size(); i < cn; i++) collect(ch.get(i), out);
    }

    // ------------------------------------------------------------------ 1 つのシーン

    private static final class Elem {
        int anchor = Scene3DArena.NULL_NODE;
        Elem parent;
        int sig;
        boolean seen;
        String src;
        /** {@code src} のモデルの根のノード（読み込み直すときに外す。Java が足した子は外さない）。 */
        int[] model = {};
        /** そのモデルの形と材質（一緒に捨てる）。 */
        int[] modelMeshes = {}, modelMaterials = {};
        boolean hasShape;
        /** 板（{@code <ui-panel-3d>}）なら要素の節の番号と、ノードの世代。 */
        int panel, generation;
        /** ノードを文書が作ったか（偽なら Java が作った板で、並びも姿勢も Java が決める）。 */
        boolean owned = true;
    }

    private static final class SceneState {
        /** 世界の番号（見つけたときのシーンの節の番号）。 */
        final long id;
        final Scene3DWorld world;
        final HtmlNode node;
        final Map<HtmlNode, Elem> elems = new IdentityHashMap<>();
        final Map<String, MeshHandle> meshes = new HashMap<>();
        final Map<String, MaterialDesc> materials = new HashMap<>();
        final Map<String, Texture3D> textures = new HashMap<>();
        int sceneSig = Integer.MIN_VALUE, cameraSig = Integer.MIN_VALUE, lightsSig = Integer.MIN_VALUE;
        boolean hadCamera;
        // 1 回の同期の作業用
        HtmlNode camera;
        final List<HtmlNode> lights = new ArrayList<>();

        SceneState(long id, Scene3DWorld world, HtmlNode node) {
            this.id = id;
            this.world = world;
            this.node = node;
        }

        void sync(HtmlNode scene) {
            int ss = hash(scene);
            if (ss != sceneSig) {
                sceneSig = ss;
                applyScene(scene);
            }
            camera = null;
            lights.clear();
            for (Elem e : elems.values()) e.seen = false;
            walk(scene, Scene3DArena.NULL_NODE, null);
            removeUnseen();
            applyCamera(scene);
            applyLights();
        }

        private void walk(HtmlNode parent, int parentNode, Elem parentElem) {
            for (HtmlNode c : parent.children()) {
                String tag = c.tag;
                if (tag == null) continue;
                switch (tag) {
                    case "camera-3d" -> { if (camera == null) camera = c; }
                    case "light-3d" -> lights.add(c);
                    case "ui-panel-3d" -> {
                        if (c.is(io.github.bulixengine.core.dom.element.ElementRole.SCENE_PANEL)) panel(c, parentNode, parentElem);
                    }
                    case "group-3d", "mesh-3d" -> {
                        Elem e = elems.get(c);
                        int sig = hash(c);
                        if (e == null) {
                            e = new Elem();
                            e.anchor = world.arena().allocateNode(parentNode);
                            world.arena().claimForDocument(e.anchor);
                            e.parent = parentElem;
                            elems.put(c, e);
                            e.sig = sig + 1; // 初回は必ず適用
                        } else if (e.parent != parentElem) {
                            world.arena().setParent(e.anchor, parentNode);
                            e.parent = parentElem;
                        }
                        e.seen = true;
                        if (e.sig != sig) {
                            e.sig = sig;
                            apply(c, e);
                        }
                        if ("group-3d".equals(tag)) walk(c, e.anchor, e);
                    }
                    default -> { }
                }
            }
        }

        /**
         * 文書の部分木を貼る板（中身はふつうの箱として組む。大きさは組んだ後に {@link Scene3DWorlds#snapshots} が写す）。Java が作った板
         * （{@code Scene#createPanel}）はもうノードを持つので、並びも属性も写さない。
         */
        private void panel(HtmlNode c, int parentNode, Elem parentElem) {
            int number = c.nodeId(), sig = hash(c);
            Elem e = elems.get(c);
            if (e != null && e.panel != number) { // 外して入れ直した要素は番号が替わる: 前の板は消えたものとして外す
                drop(e, true);
                elems.remove(c);
                e = null;
            }
            if (e == null) {
                e = new Elem();
                e.panel = number;
                e.anchor = world.panels().nodeOf(number);
                e.owned = e.anchor == Scene3DArena.NULL_NODE;
                if (e.owned) {
                    e.anchor = world.arena().allocateNode(parentNode);
                    world.arena().claimForDocument(e.anchor);
                    world.panels().add(e.anchor, number);
                }
                e.generation = world.arena().generation(e.anchor);
                e.parent = parentElem;
                e.sig = sig + 1;
                elems.put(c, e);
            } else if (e.owned && e.parent != parentElem) {
                world.arena().setParent(e.anchor, parentNode);
                e.parent = parentElem;
            }
            e.seen = true;
            if (e.owned && e.sig != sig) apply(c, e);
            e.sig = sig;
        }

        /** 消えた要素 {@code e} のノードと資源を捨てる（{@code free} でなければノードは祖先と一緒に解放される）。 */
        private void drop(Elem e, boolean free) {
            Scene3DArena arena = world.arena();
            if (free && arena.isAlive(e.anchor) && (e.panel == 0 || arena.generation(e.anchor) == e.generation)) arena.freeNode(e.anchor);
            if (e.panel != 0) world.panels().remove(e.panel);
            freeModelAssets(e);
        }

        private void removeUnseen() {
            List<Map.Entry<HtmlNode, Elem>> gone = new ArrayList<>();
            // 項目の写しを持つ（IdentityHashMap の項目は表の位置を指す見え方で、先の remove が衝突した項目を詰めると別の要素を指す。
            // 以前はそれで消えていない要素の記録を外し、生きたままの節を次の同期が二重に作っていた）
            for (Map.Entry<HtmlNode, Elem> en : elems.entrySet()) if (!en.getValue().seen) gone.add(Map.entry(en.getKey(), en.getValue()));
            if (gone.isEmpty()) return;
            // 祖先も消えた要素は、祖先のサブツリーの解放で一緒に解放される（二重に解放しない）
            for (Map.Entry<HtmlNode, Elem> en : gone) {
                Elem e = en.getValue();
                boolean ancestorGone = false;
                for (Elem p = e.owned ? e.parent : null; p != null; p = p.parent) if (!p.seen) { ancestorGone = true; break; }
                drop(e, !ancestorGone);
            }
            for (Map.Entry<HtmlNode, Elem> en : gone) elems.remove(en.getKey());
        }

        // ---------------------------------------------------------------- 属性 → 世界

        private void applyScene(HtmlNode scene) {
            HtmlNode a = scene;
            String bg = a.getAttribute("data-background");
            world.clearColorArgb(bg != null && ColorParser.isColor(bg) ? ColorParser.parseColor(bg) : 0x00000000);
            boolean bloom = isTrue(a.getAttribute("data-bloom"));
            world.bloom(bloom, num(a.getAttribute("data-bloom-threshold"), 1f), num(a.getAttribute("data-bloom-intensity"), 0.8f),
                    num(a.getAttribute("data-bloom-sigma"), 12f));
            world.msaaSamples((int) num(a.getAttribute("data-msaa"), 0f));
        }

        private void applyCamera(HtmlNode scene) {
            int sig = camera != null ? hash(camera) : 31 * hash(scene) + 7;
            if (hadCamera == (camera != null) && sig == cameraSig) return;
            hadCamera = camera != null;
            cameraSig = sig;
            HtmlNode a = camera;
            float[] pos = vec(attr(a, "position"), 3, new float[]{0f, 0f, 5f});
            float[] at = vec(attr(a, "look-at"), 3, new float[]{0f, 0f, 0f});
            float[] up = vec(attr(a, "up"), 3, new float[]{0f, 1f, 0f});
            float fov = num(camera != null ? attr(a, "fov") : scene.getAttribute("data-fov"), 45f);
            world.camera().lookAt(pos[0], pos[1], pos[2], at[0], at[1], at[2], up[0], up[1], up[2]);
            world.camera().setPerspective((float) Math.toRadians(fov), 1f,
                    num(attr(a, "near"), 0.1f), num(attr(a, "far"), 100f));
        }

        private void applyLights() {
            int sig = lights.size();
            for (HtmlNode l : lights) sig = 31 * sig + hash(l);
            if (sig == lightsSig) return;
            lightsSig = sig;
            LightDesc ld = world.light();
            // 記述の集合が変わったら既定から組み直す（最後のライトを消したら既定のライトへ戻る。以前は消えた記述の値が残り暗いままだった）
            ld.resetToDefaults();
            if (lights.isEmpty()) return; // 記述が無ければ既定のライト
            boolean directional = false;
            ld.setColor(0f, 0f, 0f, 0f); // 記述したライトだけにする
            ld.setAmbient(0f, 0f, 0f);
            for (HtmlNode l : lights) {
                HtmlNode a = l;
                String type = a.getAttributeOr("type", "directional").trim().toLowerCase(java.util.Locale.ROOT);
                int argb = color(a.getAttribute("color"), 0xFFFFFFFF);
                float r = LinearColor.channel(argb, 16), g = LinearColor.channel(argb, 8), b = LinearColor.channel(argb, 0);
                float inten = num(a.getAttribute("intensity"), 1f);
                float[] pos = vec(a.getAttribute("position"), 3, new float[]{0f, 3f, 0f});
                switch (type) {
                    case "ambient" -> ld.setAmbient(r * inten, g * inten, b * inten);
                    case "point" -> ld.addPoint(pos[0], pos[1], pos[2], r, g, b, inten, num(a.getAttribute("range"), 10f));
                    case "spot" -> {
                        float[] dir = vec(a.getAttribute("direction"), 3, new float[]{0f, -1f, 0f});
                        ld.addSpot(pos[0], pos[1], pos[2], dir[0], dir[1], dir[2], r, g, b, inten, num(a.getAttribute("range"), 10f),
                                num(a.getAttribute("inner"), 20f), num(a.getAttribute("outer"), 30f));
                    }
                    default -> { // directional: 最初の 1 灯だけが主ライト
                        if (!directional) {
                            directional = true;
                            float[] dir = vec(a.getAttribute("direction"), 3, new float[]{-0.4f, -0.8f, -0.45f});
                            ld.setDirection(dir[0], dir[1], dir[2]);
                            ld.setColor(r, g, b, inten);
                        }
                    }
                }
            }
        }

        private void apply(HtmlNode el, Elem e) {
            Scene3DArena arena = world.arena();
            HtmlNode a = el;
            arena.setName(e.anchor, a.getAttribute("id"));
            float[] p = vec(a.getAttribute("position"), 3, new float[]{0f, 0f, 0f});
            float[] r = vec(a.getAttribute("rotation"), 3, new float[]{0f, 0f, 0f});
            float[] s = vec(a.getAttribute("scale"), 3, null);
            if (s == null) {
                float u = num(a.getAttribute("scale"), 1f);
                s = new float[]{u, u, u};
            }
            arena.setPosition(e.anchor, p[0], p[1], p[2]);
            arena.setRotationEulerRadians(e.anchor, (float) Math.toRadians(r[0]), (float) Math.toRadians(r[1]), (float) Math.toRadians(r[2]));
            arena.setScale(e.anchor, s[0], s[1], s[2]);
            arena.setVisible(e.anchor, !a.hasAttribute("hidden"));
            if (!"mesh-3d".equals(el.tag)) return;

            String src = a.getAttribute("src");
            if (src != null && !src.isBlank()) {
                if (!src.equals(e.src)) { // 読み込み直し: 前の glTF の子ノードを外す
                    freeModel(e);
                    e.src = src;
                    byte[] bytes = bytes(src);
                    if (bytes != null) {
                        try {
                            GltfBinaryLoader.Result r3d = GltfBinaryLoader.load(bytes, world, e.anchor);
                            e.model = r3d.rootNodes();
                            e.modelMeshes = r3d.meshIds();
                            e.modelMaterials = r3d.materialIds();
                            for (int id : r3d.allNodes()) arena.claimForDocument(id);
                            for (int id : e.modelMeshes) world.geometry().claimForDocument(id);
                            for (int id : e.modelMaterials) world.materials().claimForDocument(id);
                        } catch (RuntimeException ex) {
                            // 読めないモデルは何も出さない（文書は壊さない）
                        }
                    }
                }
                if (e.hasShape) { arena.setMesh(e.anchor, -1); e.hasShape = false; }
                return;
            }
            if (e.src != null) { freeModel(e); e.src = null; }
            MeshHandle mesh = shape(a);
            arena.setMesh(e.anchor, mesh.meshId());
            arena.setMaterial(e.anchor, material(a).materialId());
            e.hasShape = true;
        }

        private void freeModel(Elem e) {
            for (int root : e.model) world.arena().freeNode(root); // 文書のノードは Java から外せないので、必ず生きている
            e.model = new int[0];
            world.setPart(e.anchor, null); // モデルの動き
            freeModelAssets(e);
        }

        private void freeModelAssets(Elem e) {
            for (int id : e.modelMeshes) world.disposeGeometry(id);
            for (int id : e.modelMaterials) world.disposeMaterial(id);
            e.modelMeshes = e.modelMaterials = new int[0];
        }

        private MeshHandle shape(HtmlNode a) {
            MeshHandle mesh = shared(a);
            world.geometry().claimForDocument(mesh.meshId());
            return mesh;
        }

        private MeshHandle shared(HtmlNode a) {
            String shape = a.getAttributeOr("shape", "box").trim().toLowerCase(java.util.Locale.ROOT);
            String key;
            switch (shape) {
                case "sphere" -> {
                    float rad = Math.max(1e-3f, num(a.getAttribute("radius"), 0.5f));
                    key = "sphere:" + rad;
                    MeshHandle h = meshes.get(key);
                    if (h == null) meshes.put(key, h = world.geometry().createSphere(rad, 16, 24));
                    return h;
                }
                case "plane" -> {
                    float[] sz = vec(a.getAttribute("size"), 2, new float[]{1f, 1f});
                    key = "plane:" + sz[0] + "," + sz[1];
                    MeshHandle h = meshes.get(key);
                    if (h == null) meshes.put(key, h = world.geometry().createPlane(sz[0], sz[1]));
                    return h;
                }
                default -> {
                    float[] sz = vec(a.getAttribute("size"), 3, null);
                    if (sz == null) {
                        float u = num(a.getAttribute("size"), 1f);
                        sz = new float[]{u, u, u};
                    }
                    key = "box:" + sz[0] + "," + sz[1] + "," + sz[2];
                    MeshHandle h = meshes.get(key);
                    if (h == null) meshes.put(key, h = world.geometry().createBox(sz[0], sz[1], sz[2]));
                    return h;
                }
            }
        }

        private MaterialDesc material(HtmlNode a) {
            int argb = color(a.getAttribute("color"), 0xFFFFFFFF);
            float metallic = clamp01(num(a.getAttribute("metallic"), 0f)), rough = clamp01(num(a.getAttribute("roughness"), 0.55f));
            int emissive = color(a.getAttribute("emissive"), 0xFF000000) & 0xFFFFFF;
            float es = Math.max(0f, num(a.getAttribute("emissive-strength"), emissive != 0 ? 1f : 0f));
            boolean unlit = isTrue(a.getAttribute("unlit")), dbl = isTrue(a.getAttribute("double-sided"));
            String tex = a.getAttribute("texture");
            boolean rep = isTrue(a.getAttribute("texture-repeat"));
            String key = argb + "|" + metallic + "|" + rough + "|" + emissive + "|" + es + "|" + unlit + "|" + dbl + "|" + tex + "|" + rep;
            MaterialDesc m = materials.get(key);
            if (m != null) return m;
            Texture3D map = tex == null || tex.isBlank() ? null : texture(tex);
            BlendMode3D mode = (argb >>> 24) < 255 ? BlendMode3D.TRANSPARENT : BlendMode3D.OPAQUE;
            m = world.materials().register(argb, metallic, rough, emissive, es, mode, dbl, unlit, map, rep);
            world.materials().claimForDocument(m.materialId());
            materials.put(key, m);
            return m;
        }

        private Texture3D texture(String src) {
            if (textures.containsKey(src)) return textures.get(src);
            Texture3D t = null;
            byte[] bytes = bytes(src);
            if (bytes != null) {
                try {
                    DecodedBitmap bmp = ImageDecoder.standard().decode(bytes);
                    if (bmp != null && (long) bmp.width() * bmp.height() <= 4096L * 4096L) t = new Texture3D(bmp.width(), bmp.height(), bmp.argb());
                } catch (IOException | RuntimeException ex) {
                    t = null;
                }
            }
            textures.put(src, t);
            return t;
        }
    }

    // ------------------------------------------------------------------ 小道具

    /** 1 つのモデル・テクスチャの資源の上限（バイト）。 */
    private static final int MAX_RESOURCE_BYTES = 64 * 1024 * 1024;

    /**
     * {@code data:…;base64,…} か {@code classpath:}・{@code /} から始まるクラスパス資源（ビューの資源の範囲。M6f-7H-6）。それ以外
     * （ネットワーク・ファイル）は読まない。
     */
    static byte[] bytes(String src) {
        try {
            if (DataUri.is(src)) return DataUri.isBase64(src) ? DataUri.decode(src) : null; // 復号の前に長さで断る（M6g ⑤）
            String resource = ResourceUrls.classpathResource(src);
            if (resource != null) {
                return io.github.bulixengine.core.EngineContext.current().host().classpath().read(resource, MAX_RESOURCE_BYTES);
            }
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
        return null;
    }

    /** 属性の名前と値から作る印（順に依らない。表を作らない）。 */
    private static int hash(HtmlNode n) {
        int c = n.attributeCount(), h = c;
        for (int i = 0; i < c; i++) {
            String v = n.attributeValue(i);
            h += n.attributeName(i).hashCode() * 31 + (v == null ? 0 : v.hashCode()) * 17;
        }
        return h;
    }

    /** 節 {@code n}（null なら無い）の属性。 */
    private static String attr(HtmlNode n, String name) {
        return n != null ? n.getAttribute(name) : null;
    }

    private static boolean isTrue(String v) {
        return v != null && (v.isEmpty() || v.equalsIgnoreCase("true") || v.equals("1") || v.equalsIgnoreCase("on"));
    }

    private static float clamp01(float v) { return v < 0f ? 0f : Math.min(v, 1f); }

    private static float num(String v, float def) {
        if (v == null) return def;
        try {
            float f = Float.parseFloat(v.trim());
            return Float.isFinite(f) ? f : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** {@code n} 個の数。個数が合わない・数でないときは {@code def}。 */
    private static float[] vec(String v, int n, float[] def) {
        if (v == null) return def;
        String[] parts = v.trim().split("[\\s,]+");
        if (parts.length != n) return def;
        float[] out = new float[n];
        for (int i = 0; i < n; i++) {
            try {
                out[i] = Float.parseFloat(parts[i]);
            } catch (NumberFormatException e) {
                return def;
            }
            if (!Float.isFinite(out[i])) return def;
        }
        return out;
    }

    private static int color(String v, int def) {
        return v != null && ColorParser.isColor(v) ? ColorParser.parseColor(v) : def;
    }
}

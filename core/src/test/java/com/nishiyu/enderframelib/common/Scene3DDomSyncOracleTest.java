package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.node.NodeBuild;
import static org.junit.jupiter.api.Assertions.*;

import com.nishiyu.enderframelib.core.dom.node.HtmlElement;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.scene3d.MaterialDesc;
import com.nishiyu.enderframelib.core.scene3d.MeshHandle;
import com.nishiyu.enderframelib.core.scene3d.Scene3DArena;
import com.nishiyu.enderframelib.core.scene3d.Scene3DTags;
import com.nishiyu.enderframelib.core.scene3d.Scene3DWorld;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * 宣言的 3D の同期を台帳で絞った結果（M5-4 ⑤: 子の並びが変わった親の下だけを探し、台帳が触れたシーンだけを読み直す）が、
 * 同じ DOM を書き出して最初から作った文書の 3D の世界と一致するか。乱数の DOM の変更（シーンの挿入・削除・移動・入れ子・属性・
 * 子要素の増減・行の差し替え・外したシーンの戻し）を重ね、フレームごとに、祖先にシーンを持たない全シーンの世界を文書順に比べる。
 */
class Scene3DDomSyncOracleTest {
    private static final int W = 240, H = 240;
    private static final String[] SHAPES = {"box", "sphere", "plane"};

    @Test
    void ledgerDrivenSyncMatchesAFreshDocument() {
        for (long seed = 1; seed <= 30; seed++) run(seed, 14);
    }

    /** 子の並びの変わった親の外に知らせずに足したシーンは、台帳を読むフレームでは拾わない（文書の全部をたどらない）。全体を組むフレームで拾う。 */
    @Test
    void framesReadOnlyTheParentsTheLedgerNamed() {
        StandaloneHost v = host(new Random(7));
        HtmlNode list = v.ui().findNode("list");
        HtmlElement quiet = scene(new Random(3));
        NodeBuild.appendChild(list.parent(), quiet); // 知らせない構築の口（台帳に載らない）で、一覧の外へ
        HtmlElement row = new HtmlElement("div");
        row.setAttribute("class", "row");
        list.appendChild(row); // 別の親の子の並びだけが変わる
        v.ui().flushInvalidation();
        assertNull(v.ui().scene3d().world(quiet.nodeId()), "台帳が名指ししない部分木は読まない");

        v.ui().recomputeLayout(W, H); // 同じ大きさ: 台帳を読まずに全体を組む
        assertNotNull(v.ui().scene3d().world(quiet.nodeId()), "全体を組むフレームは文書の全部から探す");
    }

    /** 外したシーンの世界は捨てる。同じ番号を後で別のシーンが使っても、前のシーンのライト・ノードは残らない。 */
    @Test
    void aRemovedScenesWorldIsDropped() {
        StandaloneHost v = new StandaloneHost("<div id='list'><scene-3d id='s' style='width:20px;height:20px'>"
                + "<light-3d type='point' position='1 2 3'></light-3d><mesh-3d shape='box'></mesh-3d></scene-3d></div>", W, H, FontResolver.FALLBACK);
        v.ui().flushInvalidation();
        HtmlNode s = v.ui().findNode("s");
        long id = s.nodeId();
        assertNotNull(v.ui().scene3d().world(id));
        s.parent().removeChild(s);
        v.ui().flushInvalidation();
        assertNull(v.ui().scene3d().world(id), "外したシーンの世界は無い");
    }

    /**
     * 1 フレームで多くの要素を外しても、外していない要素の記録を失わない。以前は外す要素を {@code IdentityHashMap} の項目の見え方のまま
     * 集めてから 1 つずつ外したので、衝突した項目が詰められると別の要素の記録を外し、生きたままの節を次の同期が二重に作った（乱数の試験では
     * 同一性のハッシュの並び次第で、全件の実行の中でだけ落ちた）。要素が多いと衝突と詰め直しがほぼ必ず起きる。
     */
    @Test
    void removingManyPartsInOneFrameKeepsTheRemainingParts() {
        StringBuilder html = new StringBuilder("<div id='list'><div class='row'><scene-3d style='width:20px;height:20px;display:block'>");
        for (int i = 0; i < 400; i++) html.append("<mesh-3d shape='box' position='").append(i).append(" 0 0'></mesh-3d>");
        StandaloneHost v = new StandaloneHost(html.append("</scene-3d></div></div>").toString(), W, H, FontResolver.FALLBACK);
        v.ui().flushInvalidation();
        HtmlNode scene = v.ui().findNode("list").children().get(0).children().get(0);
        List<HtmlNode> meshes = new ArrayList<>(scene.children());
        for (int i = 0; i < meshes.size(); i += 3) scene.removeChild(meshes.get(i));
        v.ui().flushInvalidation();
        assertMatchesFresh(v, 0, "多くの要素を外した");
        ((HtmlElement) scene).setAttribute("data-background", "#123456"); // シーンを読み直す
        v.ui().flushInvalidation();
        assertMatchesFresh(v, 0, "外した後に読み直した");
    }

    // ------------------------------------------------------------------ 乱数の変更

    private static void run(long seed, int steps) {
        Random r = new Random(seed);
        StandaloneHost v = host(r);
        assertMatchesFresh(v, seed, "初期");
        List<HtmlNode> detached = new ArrayList<>();
        for (int s = 0; s < steps; s++) {
            StringBuilder log = new StringBuilder("seed=" + seed + " step=" + s + ":");
            for (int k = 0, ops = 1 + r.nextInt(3); k < ops; k++) log.append(' ').append(mutate(v, r, detached));
            v.ui().flushInvalidation();
            assertMatchesFresh(v, seed, log.toString());
        }
    }

    private static StandaloneHost host(Random r) {
        StringBuilder html = new StringBuilder("<div id='list'>");
        for (int i = 0; i < 16; i++) html.append(rowHtml(r, i));
        html.append("</div>");
        StandaloneHost v = new StandaloneHost(html.toString(), W, H, FontResolver.FALLBACK);
        v.ui().flushInvalidation();
        return v;
    }

    private static String mutate(StandaloneHost v, Random r, List<HtmlNode> detached) {
        HtmlNode list = v.ui().findNode("list");
        List<HtmlNode> rows = new ArrayList<>(list.children());
        List<HtmlNode> scenes = topScenes(list);
        List<HtmlNode> parts = sceneParts(list);
        switch (r.nextInt(11)) {
            case 0 -> { // シーンを持つ行を足す
                HtmlElement row = new HtmlElement("div");
                row.setAttribute("class", "row");
                row.appendChild(scene(r));
                list.insertBefore(row, rows.isEmpty() ? null : rows.get(r.nextInt(rows.size())));
                return "addRowWithScene";
            }
            case 1 -> { // 既存の行の奥へシーンを足す
                if (rows.isEmpty()) return "noop";
                HtmlNode row = rows.get(r.nextInt(rows.size()));
                HtmlNode at = row.children().isEmpty() || r.nextBoolean() ? row : row.children().get(0);
                if (Scene3DTags.isScene(at.tag)) at = row;
                at.appendChild(scene(r));
                return "addSceneInRow";
            }
            case 2 -> { // シーンを外す（後で戻すことがある）
                if (scenes.isEmpty()) return "noop";
                HtmlNode s = scenes.get(r.nextInt(scenes.size()));
                s.parent().removeChild(s);
                detached.add(s);
                return "removeScene";
            }
            case 3 -> { // 行を外す
                if (rows.isEmpty()) return "noop";
                list.removeChild(rows.get(r.nextInt(rows.size())));
                return "removeRow";
            }
            case 4 -> { // シーンを別の行へ移す
                if (scenes.isEmpty() || rows.isEmpty()) return "noop";
                rows.get(r.nextInt(rows.size())).appendChild(scenes.get(r.nextInt(scenes.size())));
                return "moveScene";
            }
            case 5 -> { // シーンかその子要素の属性を変える
                if (parts.isEmpty()) return "noop";
                HtmlNode p = parts.get(r.nextInt(parts.size()));
                switch (p.tag) {
                    case "scene-3d" -> p.setAttribute("data-background", color(r));
                    case "camera-3d" -> p.setAttribute("position", vec(r));
                    case "light-3d" -> p.setAttribute(r.nextBoolean() ? "color" : "intensity", r.nextBoolean() ? color(r) : "0.5");
                    default -> {
                        int a = r.nextInt(4);
                        if (a == 0) p.setAttribute("position", vec(r));
                        else if (a == 1) p.setAttribute("color", color(r));
                        else if (a == 2) p.setAttribute("shape", SHAPES[r.nextInt(SHAPES.length)]);
                        else if (p.hasAttribute("hidden")) p.removeAttribute("hidden");
                        else p.setAttribute("hidden", "");
                    }
                }
                return "attr:" + p.tag;
            }
            case 6 -> { // シーンかグループへ要素を足す
                List<HtmlNode> holders = new ArrayList<>();
                for (HtmlNode p : parts) if ("scene-3d".equals(p.tag) || "group-3d".equals(p.tag)) holders.add(p);
                if (holders.isEmpty()) return "noop";
                holders.get(r.nextInt(holders.size())).appendChild(r.nextInt(3) == 0 ? light(r) : mesh(r));
                return "addPart";
            }
            case 7 -> { // シーンの子要素を外す
                List<HtmlNode> removable = new ArrayList<>();
                for (HtmlNode p : parts) if (!"scene-3d".equals(p.tag) || !scenes.contains(p)) removable.add(p);
                if (removable.isEmpty()) return "noop";
                HtmlNode p = removable.get(r.nextInt(removable.size()));
                p.parent().removeChild(p);
                return "removePart:" + p.tag;
            }
            case 8 -> { // 行の中身を差し替える
                if (rows.isEmpty()) return "noop";
                HtmlNode row = rows.get(r.nextInt(rows.size()));
                if (!(row instanceof HtmlElement el)) return "noop";
                el.setInnerHTML("<span>x</span>" + (r.nextBoolean() ? sceneHtml(r) : ""));
                return "innerHTML";
            }
            case 9 -> { // シーンの中へシーンを入れる（入れ子のシーンは世界を持たない）
                List<HtmlNode> holders = new ArrayList<>();
                for (HtmlNode p : parts) if ("scene-3d".equals(p.tag) || "group-3d".equals(p.tag)) holders.add(p);
                if (holders.isEmpty()) return "noop";
                HtmlNode into = holders.get(r.nextInt(holders.size()));
                if (!detached.isEmpty() && r.nextBoolean()) into.appendChild(detached.remove(detached.size() - 1));
                else if (!scenes.isEmpty() && r.nextBoolean()) {
                    HtmlNode s = scenes.get(r.nextInt(scenes.size()));
                    if (!isInside(into, s)) into.appendChild(s);
                } else into.appendChild(scene(r));
                return "nestScene";
            }
            default -> { // 外したシーンを戻す・文字だけを変える
                if (!detached.isEmpty() && !rows.isEmpty()) {
                    rows.get(r.nextInt(rows.size())).appendChild(detached.remove(r.nextInt(detached.size())));
                    return "reattachScene";
                }
                if (rows.isEmpty() || rows.get(0).children().isEmpty()) return "noop";
                rows.get(0).children().get(0).setTextContent("t" + r.nextInt(100));
                return "text";
            }
        }
    }

    private static boolean isInside(HtmlNode n, HtmlNode ancestor) {
        for (HtmlNode c = n; c != null; c = c.parent()) if (c == ancestor) return true;
        return false;
    }

    // ------------------------------------------------------------------ 突き合わせ

    private static void assertMatchesFresh(StandaloneHost v, long seed, String log) {
        HtmlNode list = v.ui().findNode("list");
        String html = list.getOuterHTML();
        StandaloneHost fresh = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        fresh.ui().flushInvalidation();
        List<String> got = describeAll(v, list), want = describeAll(fresh, fresh.ui().findNode("list"));
        assertEquals(want, got, log + "\n文書: " + html);
    }

    private static List<String> describeAll(StandaloneHost h, HtmlNode list) {
        List<String> out = new ArrayList<>();
        for (HtmlNode s : topScenes(list)) {
            Scene3DWorld w = h.ui().scene3d().world(s.nodeId());
            out.add(w == null ? "(世界なし)" : describe(w));
            List<HtmlNode> nested = new ArrayList<>();
            for (HtmlNode c : s.children()) collect(c, nested);
            for (HtmlNode n : nested) if (h.ui().scene3d().world(n.nodeId()) != null) out.add("入れ子のシーンに世界がある");
        }
        return out;
    }

    /** 世界の記述（ノードの木は割り当ての順に依らない正規形。メッシュは形の大きさ、材質は色で表す）。 */
    private static String describe(Scene3DWorld w) {
        StringBuilder sb = new StringBuilder();
        sb.append(Integer.toHexString(w.clearColorArgb()));
        sb.append(" cam ").append(f(w.camera().eyeX())).append(',').append(f(w.camera().eyeY())).append(',').append(f(w.camera().eyeZ()))
                .append(" fov ").append(f(w.camera().fovYRadians()));
        sb.append(" light ").append(f(w.light().ambientR())).append(',').append(f(w.light().dirZ())).append(',')
                .append(f(w.light().intensity())).append(" extras ").append(w.light().extraCount());
        Scene3DArena a = w.arena();
        List<String> roots = new ArrayList<>();
        for (int i = 0; i < a.highWater(); i++) if (a.isAlive(i) && a.parentOf(i) < 0) roots.add(node(w, i));
        roots.sort(null);
        sb.append(" nodes ").append(a.aliveCount()).append(' ').append(roots);
        return sb.toString();
    }

    private static String node(Scene3DWorld w, int id) {
        Scene3DArena a = w.arena();
        StringBuilder sb = new StringBuilder("(");
        for (int k = 0; k < Scene3DArena.TRS_STRIDE; k++) sb.append(f(a.localTrs().get(id * Scene3DArena.TRS_STRIDE + k))).append(' ');
        sb.append(a.isVisible(id) ? "v" : "h");
        int mesh = a.meshId(id);
        if (mesh >= 0) {
            MeshHandle m = w.geometry().mesh(mesh);
            sb.append(" mesh ").append(m.vertexCount()).append(':').append(f(m.maxX() - m.minX())).append(',').append(f(m.maxY() - m.minY()));
        }
        int mat = a.materialId(id);
        if (mat >= 0) {
            MaterialDesc d = w.materials().get(mat);
            sb.append(" mat ").append(Integer.toHexString(d.baseColorArgb()));
        }
        List<String> kids = new ArrayList<>();
        for (int i = 0; i < a.highWater(); i++) if (a.isAlive(i) && a.parentOf(i) == id) kids.add(node(w, i));
        kids.sort(null);
        return sb.append(' ').append(kids).append(')').toString();
    }

    private static String f(float x) {
        return String.format(Locale.ROOT, "%.3f", x);
    }

    // ------------------------------------------------------------------ 文書の部品

    /** 祖先にシーンを持たないシーン（文書順）。 */
    private static List<HtmlNode> topScenes(HtmlNode n) {
        List<HtmlNode> out = new ArrayList<>();
        collect(n, out);
        return out;
    }

    private static void collect(HtmlNode n, List<HtmlNode> out) {
        if (Scene3DTags.isScene(n.tag)) {
            out.add(n);
            return;
        }
        for (HtmlNode c : n.children()) collect(c, out);
    }

    /** シーンとその中の全ての要素（入れ子のシーンも含む）。 */
    private static List<HtmlNode> sceneParts(HtmlNode list) {
        List<HtmlNode> out = new ArrayList<>();
        for (HtmlNode s : topScenes(list)) addParts(s, out);
        return out;
    }

    private static void addParts(HtmlNode n, List<HtmlNode> out) {
        if (n.tag == null || n.tag.startsWith("#")) return;
        out.add(n);
        for (HtmlNode c : n.children()) addParts(c, out);
    }

    private static String rowHtml(Random r, int i) {
        return "<div class='row'><span>row " + i + "</span>" + (r.nextInt(3) == 0 ? sceneHtml(r) : "") + "</div>";
    }

    private static String sceneHtml(Random r) {
        return scene(r).getOuterHTML();
    }

    private static HtmlElement scene(Random r) {
        HtmlElement s = new HtmlElement("scene-3d");
        s.setAttribute("style", "width:20px;height:20px;display:block");
        s.setAttribute("data-background", color(r));
        if (r.nextBoolean()) {
            HtmlElement cam = new HtmlElement("camera-3d");
            cam.setAttribute("position", vec(r));
            s.appendChild(cam);
        }
        for (int i = 0, n = r.nextInt(2); i < n; i++) s.appendChild(light(r));
        for (int i = 0, n = 1 + r.nextInt(3); i < n; i++) {
            if (r.nextInt(3) == 0) {
                HtmlElement g = new HtmlElement("group-3d");
                g.setAttribute("position", vec(r));
                for (int k = 0, m = 1 + r.nextInt(2); k < m; k++) g.appendChild(mesh(r));
                s.appendChild(g);
            } else {
                s.appendChild(mesh(r));
            }
        }
        return s;
    }

    private static HtmlElement mesh(Random r) {
        HtmlElement m = new HtmlElement("mesh-3d");
        m.setAttribute("shape", SHAPES[r.nextInt(SHAPES.length)]);
        m.setAttribute("color", color(r));
        m.setAttribute("position", vec(r));
        if (r.nextInt(4) == 0) m.setAttribute("hidden", "");
        return m;
    }

    private static HtmlElement light(Random r) {
        HtmlElement l = new HtmlElement("light-3d");
        String[] types = {"directional", "ambient", "point", "spot"};
        l.setAttribute("type", types[r.nextInt(types.length)]);
        l.setAttribute("color", color(r));
        l.setAttribute("position", vec(r));
        return l;
    }

    private static String color(Random r) {
        return String.format(Locale.ROOT, "#%06x", r.nextInt(0x1000000));
    }

    private static String vec(Random r) {
        return String.format(Locale.ROOT, "%d %d %d", r.nextInt(5) - 2, r.nextInt(5) - 2, r.nextInt(5) - 2);
    }
}

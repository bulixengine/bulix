package io.github.bulixengine.demo.voxel;

import static io.github.bulixengine.demo.voxel.Block.*;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.event.MouseEvent;

/** 持ち物（36 個の升。初めの 9 個は画面の下の列）と、その画面: 升をクリックして持ち上げる・置く・混ぜる、材料から作る。 */
final class Bag {
    static final int ROW = 9, SLOTS = 36, STACK = 64;

    /** 作り方: 材料（種類と数の組）→ できる物。 */
    private record Recipe(int out, int count, int... needs) {}

    private static final Recipe[] RECIPES = {
            new Recipe(PLANK, 4, LOG, 1), new Recipe(PLANK, 4, BIRCH, 1), new Recipe(TORCH, 4, COAL, 1, PLANK, 1), new Recipe(STONE_BRICK, 4, COBBLE, 4),
            new Recipe(GLASS, 2, SAND, 2), new Recipe(SANDSTONE, 1, SAND, 4), new Recipe(BRICK, 4, DIRT, 2, GRAVEL, 2), new Recipe(BOOKSHELF, 1, PLANK, 6),
            new Recipe(GLOWSTONE, 2, COAL, 2, GLASS, 1), new Recipe(TNT, 1, SAND, 4, COAL, 1)};

    private final Document doc;
    private final int[] kinds = new int[SLOTS], counts = new int[SLOTS];
    private final Element[][] cells = new Element[SLOTS][];
    private final Element[] recipes = new Element[RECIPES.length];
    private final String[] icons = new String[KINDS];
    private int picked;
    /** 画面の中で持ち上げている物。 */
    private int liftedKind, liftedCount;

    Bag(Document doc) {
        this.doc = doc;
        int[] start = {GRASS, 64, COBBLE, 64, PLANK, 64, LOG, 32, GLASS, 32, BRICK, 64, STONE_BRICK, 64, TORCH, 32, TNT, 8, SAND, 32, BOOKSHELF, 16, GLOWSTONE, 16, COAL, 8, MEAT, 6};
        for (int i = 0; i < start.length / 2; i++) {
            kinds[i] = start[i * 2];
            counts[i] = start[i * 2 + 1];
        }
        for (int i = 0; i < SLOTS; i++) {
            Element cell = cell(i);
            if (i < ROW) {
                Element bar = doc.createElement("div");
                bar.setAttribute("class", "slot");
                doc.getElementById("hotbar").appendChild(bar);
                doc.getElementById("belt").appendChild(cell);
                cells[i] = new Element[] {bar, cell};
            } else {
                doc.getElementById("items").appendChild(cell);
                cells[i] = new Element[] {cell};
            }
            show(i);
        }
        for (int i = 0; i < RECIPES.length; i++) doc.getElementById("recipes").appendChild(recipes[i] = recipe(RECIPES[i]));
        doc.getElementById("bag").addEventListener("mousemove", e -> follow((MouseEvent) e));
        select(0);
        refresh();
    }

    private Element cell(int i) {
        Element cell = doc.createElement("div");
        cell.setAttribute("class", "slot");
        cell.addEventListener("mousedown", e -> {
            MouseEvent m = (MouseEvent) e;
            if (m.getButton() == 0) press(i);
            else if (m.getButton() == 2) one(i);
            follow(m);
        });
        cell.addEventListener("mouseenter", e -> doc.getElementById("what").setTextContent(kinds[i] == AIR ? "" : Block.of(kinds[i]).name()));
        return cell;
    }

    private Element recipe(Recipe r) {
        Element row = doc.createElement("div");
        StringBuilder html = new StringBuilder();
        for (int k = 0; k < r.needs.length; k += 2) html.append(stack(r.needs[k], r.needs[k + 1]));
        row.setInnerHTML("<div class='needs'>" + html + "</div><i>→</i><div class='made'>" + stack(r.out, r.count) + "</div><em>" + Block.of(r.out).name() + "</em>");
        row.addEventListener("click", e -> make(r));
        return row;
    }

    // ------------------------------------------------------------------ 絵

    private String icon(int kind) { return icons[kind] == null ? icons[kind] = Tiles.icon(kind) : icons[kind]; }

    private String stack(int kind, int count) { return kind == AIR ? "" : "<b><img src='" + icon(kind) + "' width='32' height='32' alt=''>" + (count > 1 ? "<span>" + count + "</span>" : "") + "</b>"; }

    private void show(int i) {
        for (Element e : cells[i]) e.setInnerHTML(stack(kinds[i], counts[i]));
    }

    private void lifted() { doc.getElementById("lifted").setInnerHTML(stack(liftedKind, liftedCount)); }

    private void follow(MouseEvent m) {
        if (liftedKind != AIR) doc.getElementById("lifted").setAttribute("style", "left:" + (m.getClientX() - 16) + "px;top:" + (m.getClientY() - 16) + "px");
    }

    /** 今の材料で作れる物だけを明るくする。 */
    private void refresh() {
        for (int i = 0; i < RECIPES.length; i++) recipes[i].setAttribute("class", can(RECIPES[i]) ? "recipe can" : "recipe");
    }

    // ------------------------------------------------------------------ 出し入れ

    int slot() { return picked; }

    /** 手に持っている種類（無ければ {@link Block#AIR}）。 */
    int hand() { return kinds[picked]; }

    void select(int slot) {
        cells[picked][0].getClassList().remove("on");
        picked = Math.floorMod(slot, ROW);
        cells[picked][0].getClassList().add("on");
    }

    /** 列の中の {@code kind} を手に持つ（無ければ何もしない）。 */
    void pick(int kind) {
        for (int i = 0; i < ROW; i++) if (kinds[i] == kind) {
            select(i);
            return;
        }
    }

    private void put(int i, int kind, int count) {
        kinds[i] = count == 0 ? AIR : kind;
        counts[i] = count;
        show(i);
    }

    /** 手の物を 1 つ使う。 */
    void use() { put(picked, kinds[picked], counts[picked] - 1); }

    /** 入れる（入りきらなければ偽。何も変えない）。 */
    boolean add(int kind, int count) {
        for (int i = 0; i < SLOTS; i++) if (kinds[i] == kind && counts[i] + count <= STACK) {
            put(i, kind, counts[i] + count);
            refresh();
            return true;
        }
        for (int i = 0; i < SLOTS; i++) if (kinds[i] == AIR) {
            put(i, kind, count);
            refresh();
            return true;
        }
        return false;
    }

    private int total(int kind) {
        int n = 0;
        for (int i = 0; i < SLOTS; i++) if (kinds[i] == kind) n += counts[i];
        return n;
    }

    private boolean can(Recipe r) {
        for (int k = 0; k < r.needs.length; k += 2) if (total(r.needs[k]) < r.needs[k + 1]) return false;
        return true;
    }

    private void make(Recipe r) {
        if (!can(r) || !add(r.out, r.count)) return;
        for (int k = 0; k < r.needs.length; k += 2) {
            for (int i = SLOTS - 1, left = r.needs[k + 1]; left > 0; i--) {
                if (kinds[i] != r.needs[k]) continue;
                int take = Math.min(left, counts[i]);
                left -= take;
                put(i, kinds[i], counts[i] - take);
            }
        }
        refresh();
    }

    private void lift(int kind, int count) {
        liftedKind = count == 0 ? AIR : kind;
        liftedCount = count;
        lifted();
        refresh();
    }

    /** 左クリック: 持ち上げる・全部置く・同じ物なら混ぜる・違えば入れ替える。 */
    private void press(int i) {
        int kind = kinds[i], count = counts[i];
        if (liftedKind != AIR && kind == liftedKind) {
            int move = Math.min(liftedCount, STACK - count);
            put(i, kind, count + move);
            lift(liftedKind, liftedCount - move);
        } else {
            put(i, liftedKind, liftedCount);
            lift(kind, count);
        }
    }

    /** 右クリック: 半分だけ持ち上げる・1 つだけ置く。 */
    private void one(int i) {
        int kind = kinds[i], count = counts[i];
        if (liftedKind == AIR) {
            put(i, kind, count / 2);
            lift(kind, count - count / 2);
        } else if (kind == AIR || kind == liftedKind && count < STACK) {
            put(i, liftedKind, count + 1);
            lift(liftedKind, liftedCount - 1);
        }
    }

    /** 画面を閉じる: 持ち上げていた物を戻す。 */
    void close() {
        if (liftedKind == AIR) return;
        int kind = liftedKind, count = liftedCount;
        lift(AIR, 0);
        for (int i = 0; i < count; i++) add(kind, 1);
    }
}

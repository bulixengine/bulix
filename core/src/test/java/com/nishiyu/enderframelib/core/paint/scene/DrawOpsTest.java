package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.BlendMode;
import com.nishiyu.enderframelib.core.paint.model.ImageFitMode;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.PaintKeys;
import com.nishiyu.enderframelib.core.paint.model.PaintParts;
import com.nishiyu.enderframelib.core.paint.model.RenderMeta;
import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.paint.model.ShadowShape;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 層の描画の中身を詰めた列（M3b-4c-1b。{@link DrawOps}・{@link DrawOpsBuilder}）。
 *
 * <ul>
 *   <li>全ての欄が既定値でも既定でない値でも、詰めてカーソルで読むと同じ値に戻る（無い欄は既定値）。</li>
 *   <li>描画 ID の綴りの語を持たない（M3b-4.30e）: 命令の同一性は鍵だけで、描く項目の ID は組み立てが渡す持ち主の節の鍵と鍵の部品の番号から組む。</li>
 *   <li>断片と同じ文字の命令は断片の番号だけを持ち、違う命令（影のずれ・-0）は自分の値を持つ。</li>
 *   <li>錨に後から載せるメタは語を差し込み、後ろの命令を壊さない。</li>
 *   <li>同じ列かは語の列と参照の表の値で答える。</li>
 *   <li>メタと付帯情報は列の末尾の表に語で持ち（M3b-4c-1c。M3b-4.30d から付帯情報もオブジェクトでなく語）、語から写した項目の欄は書いた値と同じ。
 *       メタ・付帯情報のオブジェクトは参照の表に無く、語の等しいメタは別のメタのオブジェクトからでも 1 つの欄を共有する。</li>
 *   <li>錨に後から載せる層の指定は、ほかのメタ・付帯情報の欄を変えない（無かったメタは既定値のメタになる）。</li>
 *   <li>層の持ち主の節の番号の鍵は部品の番号の 1 語で持つ。違う節・文字列の鍵はそのまま戻る。</li>
 * </ul>
 */
class DrawOpsTest {
    /**
     * 語から写した項目 {@code item} のメタ・付帯情報の欄が、メタ {@code m}（null なら {@link RenderMeta#EMPTY}）と付帯情報 {@code h}（null なら空）の
     * 欄と同じ値（M3b-4.29。4.30c からメタを値に戻さずに欄で比べ、4.30d から付帯情報は生成器の欄 {@link DrawOpsBuilder.Hints}）。
     */
    private static void assertLoadedLike(RenderMeta m, DrawOpsBuilder.Hints h, OpItem item) {
        if (m == null) m = RenderMeta.EMPTY;
        if (h == null) h = new DrawOpsBuilder.Hints();
        String what = "語から写した項目のメタの欄がメタの値と違う: ";
        assertTrue(item.hasMeta(), what + "hasMeta");
        assertEquals(m.clipRect(), item.clipRect(), what + "clip");
        assertEquals(m.borderRadii(), item.borderRadii(), what + "radii");
        assertEquals(m.circleBorder(), item.circleBorder(), what + "circle");
        assertEquals(m.roundedBorder(), item.roundedBorder(), what + "rounded");
        assertEquals(Float.floatToRawIntBits(m.fontHeight()), Float.floatToRawIntBits(item.fontHeight()), what + "fontHeight");
        assertEquals(m.baseline(), item.baseline(), what + "baseline");
        assertEquals(m.lineHeight(), item.lineHeight(), what + "lineHeight");
        assertEquals(m.originX(), item.originX(), what + "originX");
        assertEquals(m.originY(), item.originY(), what + "originY");
        assertEquals(m.interactiveState(), item.interactiveState(), what + "interactive");
        assertEquals(m.itemCount(), item.itemCount, what + "itemCount");
        assertEquals(h.parentId(), item.parentId(), what + "parentId");
        assertEquals(h.parentKey(), item.parentKey(), what + "parentKey");
        assertEquals(h.fontFamily(), item.fontFamily(), what + "fontFamily");
        assertEquals(h.text(), item.textProps(), what + "textProps");
        assertEquals(h.figure(), item.figure(), what + "figure");
        assertEquals(h.relativeOrigin(), item.relativeOrigin(), what + "relativeOrigin");
        assertEquals(Float.floatToRawIntBits(h.skew()), Float.floatToRawIntBits(item.skew()), what + "skew");
        assertEquals(Float.floatToRawIntBits(h.shadowBlur()), Float.floatToRawIntBits(item.shadowBlur()), what + "shadowBlur");
        assertSame(h.shadowShape(), item.shadowShape(), what + "shadowShape");
        assertSame(h.shaderGradient(), item.shaderGradient(), what + "gradient");
        assertEquals(h.transitionDelayMs(), item.transitionDelayMs(), what + "delay");
        assertEquals(h.transitionEasing(), item.transitionEasing(), what + "easing");
        assertEquals(h.transitionProperty(), item.transitionProperty(), what + "property");
        assertEquals(h.pointerEventsNone(), item.pointerEventsNone(), what + "pointerEventsNone");
    }

    /** 今の命令を語から写した項目（組み立ての文脈を足さない。命令のクリップのまま）。 */
    private static OpItem loaded(DrawOps.Cursor c) {
        return loaded(c, null);
    }

    /** 今の命令を、持ち主の節の鍵 {@code owner} の項目として語から写したもの（ID は持ち主と鍵から組む）。 */
    private static OpItem loaded(DrawOps.Cursor c, String owner) {
        OpItem item = new OpItem();
        c.load(item);
        item.place(0, 0, 0, 0, item.metaClip(), null, 0f, 0f, 0, 0, null, owner, 0);
        return item;
    }

    private static final RenderMeta META = new RenderMeta(null, null, null, 13f, 0f, 0f, 2f, 3f, 1, false, null);
    /** 付帯情報も参照も持たないメタ 1 つの表: 個数 1・位置 1・固定の 7 語。 */
    private static final int META_TABLE = 1 + 1 + 7;

    private static void add(DrawOpsBuilder b, ElementType type, long key, float x, String text, int color,
                            RenderMeta meta, boolean line, float baseline, float lineH, int run) {
        b.add(type, 0, ImageFitMode.FILL, key, x, 2f, 30f, 12f, text, color, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f, 0f, 0,
                AnimationSpec.NONE, meta, null, line, baseline, lineH, run);
    }

    @Test
    void everyFieldRoundTripsAndMissingFieldsReadAsDefaults() {
        DrawOpsBuilder b = new DrawOpsBuilder();
        Map<String, String> events = Map.of("onclick", "go()");
        AnimationSpec anim = new AnimationSpec(1, 0, 1.0f, AnimationSpec.Direction.NORMAL, AnimationSpec.FillMode.NONE, "ease", 0, List.of());
        b.add(ElementType.IMAGE, DrawOps.ORIGIN_SELF | DrawOps.BASE_ORIGIN_PARENT, ImageFitMode.COVER, 0x1234_0000_5678L,
                1.5f, -2.25f, 30f, 40f, "a.png", 0xFF112233, 0x80FFFFFF, events, 4, 0.5f, 3f, -4f, 1.5f, -1f, 45f, 250, anim, META,
                null, false, 0f, 0f, -1);
        b.add(ElementType.RECT, 0, ImageFitMode.FILL, 0L, 0f, 0f, 0f, 0f, "", 0, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f, 0f, 0,
                AnimationSpec.NONE, null, null, false, 0f, 0f, -1);
        DrawOps ops = b.freeze();
        assertEquals(2, ops.count());

        DrawOps.Cursor c = new DrawOps.Cursor().reset(ops);
        assertTrue(c.next());
        assertEquals(ElementType.IMAGE, c.type());
        assertEquals(DrawOps.ORIGIN_SELF, c.origin());
        assertEquals(DrawOps.ORIGIN_SELF | DrawOps.BASE_ORIGIN_PARENT, c.flags());
        assertEquals(ImageFitMode.COVER, c.fitMode());
        assertEquals(0x1234_0000_5678L, c.key());
        assertEquals(1.5f, c.x());
        assertEquals(-2.25f, c.y());
        assertEquals(30f, c.w());
        assertEquals(40f, c.h());
        assertEquals("a.png", c.text());
        assertEquals(0xFF112233, c.color());
        assertEquals(0x80FFFFFF, c.bgColor());
        assertSame(events, c.events());
        assertEquals(4, c.radius());
        assertEquals(0.5f, c.opacity());
        assertEquals(3f, c.tx());
        assertEquals(-4f, c.ty());
        assertEquals(1.5f, c.sx());
        assertEquals(-1f, c.sy());
        assertEquals(45f, c.rot());
        assertEquals(250, c.transitionDuration());
        assertSame(anim, c.animDef());
        assertTrue(c.hasMeta());
        assertLoadedLike(META, null, loaded(c));
        assertFalse(c.hasLine());

        assertTrue(c.next());
        assertEquals(ElementType.RECT, c.type());
        assertNull(loaded(c, "n1").id(), "鍵の無い命令は ID を持たない");
        assertEquals(0L, c.key());
        assertEquals("", c.text());
        assertEquals(Map.of(), c.events());
        assertEquals(1f, c.opacity());
        assertEquals(1f, c.sx());
        assertEquals(1f, c.sy());
        assertSame(AnimationSpec.NONE, c.animDef());
        assertFalse(c.hasMeta());
        assertFalse(loaded(c).hasMeta());
        assertFalse(c.next());
        assertEquals(2 + 4, ops.words() - wordsOfFirst(ops), "既定値だけの命令は頭の 2 語と座標の 4 語だけ");
    }

    private static int wordsOfFirst(DrawOps ops) {
        DrawOpsBuilder b = new DrawOpsBuilder();
        DrawOps.Cursor c = new DrawOps.Cursor().reset(ops);
        c.next();
        b.add(c.type(), c.flags(), c.fitMode(), c.key(), c.x(), c.y(), c.w(), c.h(), c.text(), c.color(), c.bgColor(),
                c.events(), c.radius(), c.opacity(), c.tx(), c.ty(), c.sx(), c.sy(), c.rot(), c.transitionDuration(), c.animDef(),
                c.hasMeta() ? META : null, null, false, 0f, 0f, -1);
        return b.freeze().words();
    }

    @Test
    void idsAreBuiltFromTheOwnerAndTheKeyPartWithoutSpellingWords() {
        String base = "item-7";
        int node = 7;
        int[] parts = {PaintKeys.PART_NODE, PaintParts.text(0), PaintParts.text(12), PaintParts.backgroundTile(3, 0), PaintKeys.PART_CIRCLE_BORDER,
                PaintParts.borderSide(2, 5), PaintParts.shadow(1)};
        String[] ids = {base, base + "_txt_0", base + "_txt_12", base + "_bgl3_0", base + "_cb", base + "_b_bottom_5", base + "_shadow_1"};
        DrawOpsBuilder b = new DrawOpsBuilder();
        for (int part : parts) add(b, ElementType.RECT, PaintKeys.keyOf(node, part), 0f, "", 0, null, false, 0f, 0f, -1);
        long canvas = PaintKeys.keyOf(node, PaintParts.CANVAS_BG);
        add(b, ElementType.RECT, canvas, 0f, "", 0, null, false, 0f, 0f, -1);
        String detached = "detached-7_txt_4";
        long stringKey = PaintKeys.keyOf(detached); // 文書の外の木の節は ID を綴った文字列の鍵
        add(b, ElementType.RECT, stringKey, 0f, "", 0, null, false, 0f, 0f, -1);
        DrawOps ops = b.freeze();
        DrawOps.Cursor c = new DrawOps.Cursor().reset(ops);
        for (int i = 0; i < parts.length; i++) {
            assertTrue(c.next());
            OpItem item = loaded(c, base);
            assertEquals(ids[i], item.id(), "ID は持ち主と部品の番号から組む #" + i);
            assertTrue(item.idIs(ids[i]));
            assertFalse(item.idIs(ids[i] + "0"));
            assertTrue(item.isPart(ids[i].substring(base.length())));
            assertEquals(base, item.baseNodeId());
            assertEquals(base, item.baseId());
        }
        assertTrue(c.next());
        assertEquals("bg_root", loaded(c, null).id(), "キャンバスの背景は持ち主に依らない");
        assertTrue(c.next());
        assertEquals(detached, loaded(c, "other").id(), "文字列の鍵の ID は鍵の原子の名前");
        assertEquals(0, ops.refCount(), "ID・持ち主の文字列を参照の表に持たない");
        assertEquals((parts.length + 1) * (2 + 4 + 1) + (2 + 4 + 2), ops.words(),
                "命令は頭 2・座標 4・部品の番号 1 語（文字列の鍵は 2 語）だけで、ID の綴りの語を持たない");

        DrawOpsBuilder many = new DrawOpsBuilder();
        for (int i = 0; i < 50; i++) {
            add(many, ElementType.TEXT, PaintKeys.keyOf(node, PaintParts.text(i)), i, "w" + (i % 3), 0, null, false, 0f, 0f, -1);
        }
        assertEquals(3, many.freeze().refCount(), "語 3 つだけ（同じ値の文字列は 1 欄を共有する。ID の文字列は無い）");
    }

    @Test
    void textOpsPointAtTheirRunWhenPositionTextAndLineMatch() {
        String word = "hello";
        SceneRun[] runs = {
                new SceneRun(5f, 6f, 30f, 12f, word, 9.5f, true, true),
                new SceneRun(-0.0f, 6f, 10f, 12f, "x", 9.5f, true, true),
                new SceneRun(40f, 6f, 20f, 12f, null, 0f, true, false)
        };
        DrawOps runOnly = DrawOps.ofRuns(runs);
        assertEquals(3, runOnly.runCount());
        assertTrue(runOnly.isEmpty(), "断片だけで命令は無い");

        DrawOpsBuilder same = new DrawOpsBuilder();
        same.beginRuns(runOnly);
        same.add(ElementType.TEXT, 0, ImageFitMode.FILL, 0L, 5f, 6f, 30f, 12f, word, 1, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f,
                0f, 0, AnimationSpec.NONE, META, null, true, 9.5f, 12f, 0);
        DrawOpsBuilder own = new DrawOpsBuilder();
        own.beginRuns(runOnly);
        // 影（ずれた位置）・-0 と +0（ビットが違う）・行の高さ・ベースラインの違いは断片を指さない
        own.add(ElementType.TEXT, 0, ImageFitMode.FILL, 0L, 6f, 7f, 30f, 12f, word, 1, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f,
                0f, 0, AnimationSpec.NONE, META, null, true, 9.5f, 12f, 0);
        own.add(ElementType.TEXT, 0, ImageFitMode.FILL, 0L, 0.0f, 6f, 10f, 12f, "x", 1, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f,
                0f, 0, AnimationSpec.NONE, META, null, true, 9.5f, 12f, 1);
        own.add(ElementType.TEXT, 0, ImageFitMode.FILL, 0L, 5f, 6f, 30f, 12f, word, 1, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f,
                0f, 0, AnimationSpec.NONE, META, null, true, 9.5f, 14f, 0);
        own.add(ElementType.TEXT, 0, ImageFitMode.FILL, 0L, 5f, 6f, 30f, 12f, word, 1, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f,
                0f, 0, AnimationSpec.NONE, META, null, true, 8f, 12f, 0);
        DrawOps a = same.freeze(), b = own.freeze();
        assertEquals(3 * DrawOps.RUN_WORDS + 2 + 1 + 1 + 1 + META_TABLE, a.words(),
                "断片と同じ文字の命令は、頭 2・断片の番号 1・色 1・メタ 1 語（ID の綴りの語は無い。とメタの表）");

        DrawOps.Cursor c = new DrawOps.Cursor().reset(a);
        assertTrue(c.next());
        assertEquals(5f, c.x());
        assertEquals(6f, c.y());
        assertEquals(30f, c.w());
        assertEquals(12f, c.h());
        assertEquals(word, c.text());
        assertTrue(c.hasLine());
        assertEquals(9.5f, c.baseline());
        assertEquals(12f, c.lineHeight());
        OpItem item = new OpItem();
        c.load(item); // 描く項目は語から写す（M3b-4.29）
        assertEquals(9.5f, item.baseline());
        assertEquals(12f, item.lineHeight());
        assertEquals(13f, item.fontHeight(), "行の値のほかは共有のメタのまま");
        assertFalse(c.next());

        c.reset(b);
        float[][] expect = {{6f, 7f, 9.5f, 12f}, {0.0f, 6f, 9.5f, 12f}, {5f, 6f, 9.5f, 14f}, {5f, 6f, 8f, 12f}};
        for (float[] e : expect) {
            assertTrue(c.next());
            assertEquals(Float.floatToRawIntBits(e[0]), Float.floatToRawIntBits(c.x()));
            assertEquals(e[1], c.y());
            assertEquals(e[2], c.baseline());
            assertEquals(e[3], c.lineHeight());
        }
        assertEquals(3 * DrawOps.RUN_WORDS + 4 * (2 + 4 + 1 + 1 + 1 + 2) + META_TABLE, b.words(),
                "断片を指さない命令は座標・中身・行の値を持つ（4 つの命令のメタは 1 つの表の欄を共有する）");

        assertEquals(List.of(word, "x"), b.runList().stream().filter(SceneRun::isText).map(SceneRun::text).toList(), "断片は写した列にも残る");
        assertFalse(b.runIsText(2));
        assertTrue(b.runStartEdge(2));
        assertFalse(b.runEndEdge(2));
        assertEquals(Float.floatToRawIntBits(-0.0f), Float.floatToRawIntBits(b.runX(1)));
    }

    @Test
    void layerAddedLaterKeepsTheOtherMetaFieldsAndDoesNotDisturbLaterOps() {
        DrawOpsBuilder b = new DrawOpsBuilder();
        b.beginRuns(DrawOps.ofRuns(new SceneRun[]{new SceneRun(1f, 2f, 3f, 4f, "w", 3f, true, true)}));
        add(b, ElementType.NODE, PaintKeys.keyOf(5, PaintParts.textShadowAnchor(0)), 1f, "", 0, null, false, 0f, 0f, -1);
        DrawOpsBuilder.Hints h = new DrawOpsBuilder.Hints().parent("p", 0x55L).fontFamily("Serif");
        b.add(ElementType.TEXT, 0, ImageFitMode.FILL, PaintKeys.keyOf(5, PaintParts.text(1)), 1f, 2f, 3f, 4f, "w", 5, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f,
                0f, 0, AnimationSpec.NONE, META, h, true, 3f, 4f, 0);
        add(b, ElementType.RECT, PaintKeys.keyOf(5, PaintKeys.PART_BG), 7f, "", 9, META, false, 0f, 0f, -1);
        LayerSpec blur = new LayerSpec(0.5f, List.of(), BlendMode.NORMAL, false);
        LayerSpec other = new LayerSpec(0.25f, List.of(), BlendMode.NORMAL, false);
        b.setLayer(0, blur);   // メタの無い錨: 既定値のメタに載せて語を差し込む
        b.setLayer(1, other);
        b.setLayer(1, blur);   // 2 度目は置き換える（語は増えない。断片を指す命令のまま）

        assertEquals(2, b.size(), "錨の記録は描く命令に数えない（M3b-4.30a）");
        assertEquals(3, b.entries());
        for (DrawOps.Cursor c : List.of(new DrawOps.Cursor().reset(b), new DrawOps.Cursor().reset(b.freeze()))) {
            assertTrue(c.nextEntry());
            assertTrue(c.isAnchor());
            OpItem anchor = loaded(c);
            assertSame(blur, anchor.layer());
            assertEquals(RenderMeta.EMPTY.fontHeight(), anchor.fontHeight(), "無かったメタは既定値のメタ");
            assertNull(anchor.parentId());
            assertEquals("n_tsh0", loaded(c, "n").id());
            assertTrue(c.nextEntry());
            assertFalse(c.isAnchor());
            OpItem text = loaded(c);
            assertSame(blur, text.layer(), "層の指定は置き換えた後のもの");
            assertEquals(13f, text.fontHeight(), "ほかのメタの欄はそのまま");
            assertEquals("p", text.parentId());
            assertEquals(0x55L, text.parentKey());
            assertEquals("Serif", text.fontFamily());
            assertEquals("w", c.text());
            assertEquals(3f, c.baseline());
            assertEquals("n_txt_1", loaded(c, "n").id());
            assertTrue(c.next());
            assertEquals(7f, c.x());
            assertEquals(9, c.color());
            assertLoadedLike(META, null, loaded(c));
            assertNull(loaded(c).layer(), "層の指定は載せた記録だけ");
            assertEquals("n_bg", loaded(c, "n").id());
            assertFalse(c.next());
        }

        DrawOps.Cursor c = new DrawOps.Cursor().reset(b);
        assertTrue(c.next());
        assertEquals("n_txt_1", loaded(c, "n").id(), "描く命令だけを読むカーソルは錨の記録を飛ばす");

        b.addFlags(2, DrawOps.ANCHOR);
        c.reset(b);
        c.nextEntry();
        c.nextEntry();
        c.nextEntry();
        assertEquals(DrawOps.ANCHOR, c.flags() & DrawOps.ANCHOR);
    }

    /** 全ての付帯情報の欄を既定値でない値にしたもの（{@code seed} で値を変える）。 */
    private static DrawOpsBuilder.Hints fullHints(int seed) {
        return new DrawOpsBuilder.Hints().parent("owner-" + seed, 0x1234_0000_0000L + seed).title("tip " + seed)
                .shadow(2.5f + seed, new ShadowShape(false, 1f, 2f, 3f, 4f, 0f, 0f, 0f, 0f))
                .shaderGradient(new ShaderGradient(ShaderGradient.LINEAR, 1f, 0f, 0f, 0f, 0f, 0f,
                        new float[]{0f, 1f}, new float[]{1f}, new int[]{0xFF000000, 0xFFFFFFFF}))
                .pointerEventsNone(true).transition(40 + seed, "ease-in", "opacity").skew(-7f).relativeOrigin(true).fontFamily("Mono")
                .text(new com.nishiyu.enderframelib.core.paint.model.TextProps(300 + seed, true, 1.5f + seed, "kern=0", 87.5f,
                        3, true, 2f, 0xFF112233, com.nishiyu.enderframelib.core.paint.model.TextBlock.FIELD))
                .figure(com.nishiyu.enderframelib.core.paint.model.ItemFigure.builder()
                        .pill(com.nishiyu.enderframelib.core.paint.model.ItemFigure.Len.px(seed), com.nishiyu.enderframelib.core.paint.model.ItemFigure.Len.ZERO,
                                com.nishiyu.enderframelib.core.paint.model.ItemFigure.Len.ofW(0.5f), com.nishiyu.enderframelib.core.paint.model.ItemFigure.Len.ofH(1f),
                                com.nishiyu.enderframelib.core.paint.model.ItemFigure.Ink.ITEM_COLOR).build());
    }

    @Test
    void typedTextPropsRoundTripThroughTheMetaWordsAndDefaultsCarryNoWord() {
        var tp = new com.nishiyu.enderframelib.core.paint.model.TextProps(700, false, 0f, null, 100f, 1, false, 0f, 0,
                com.nishiyu.enderframelib.core.paint.model.TextBlock.LINES);
        DrawOpsBuilder b = new DrawOpsBuilder();
        DrawOpsBuilder.Hints with = new DrawOpsBuilder.Hints().parent("p", 0x5L).text(tp);
        b.add(ElementType.TEXT, 0, ImageFitMode.FILL, PaintKeys.keyOf(5, PaintParts.text(0)), 1f, 2f, 3f, 4f, "a", 5, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f,
                0f, 0, AnimationSpec.NONE, META, with, true, 3f, 4f, 0);
        // 全て既定値の指定は語を持たない（読む側は null を既定値として扱う）
        DrawOpsBuilder.Hints dflt = new DrawOpsBuilder.Hints().parent("p", 0x5L).text(com.nishiyu.enderframelib.core.paint.model.TextProps.DEFAULT);
        assertNull(dflt.text());
        b.add(ElementType.TEXT, 0, ImageFitMode.FILL, PaintKeys.keyOf(5, PaintParts.text(1)), 1f, 2f, 3f, 4f, "b", 5, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f,
                0f, 0, AnimationSpec.NONE, META, dflt, true, 3f, 4f, 0);
        b.setLayer(0, new LayerSpec(0.5f, List.of(), BlendMode.NORMAL, false)); // 層の指定は文字の語の後ろへ付く
        for (DrawOps.Cursor c : List.of(new DrawOps.Cursor().reset(b), new DrawOps.Cursor().reset(b.freeze()))) {
            assertTrue(c.next());
            OpItem first = loaded(c);
            assertEquals(tp, first.textProps());
            assertTrue(first.textProps().bold() && first.textProps().underline() && !first.textProps().lineThrough());
            assertEquals("p", first.parentId());
            assertNotNull(first.layer());
            assertTrue(c.next());
            assertNull(loaded(c).textProps(), "既定値の指定は null");
        }
    }

    @Test
    void metasAndHintsAreStoredAsWordsAndLoadedBackAsTheWrittenValues() {
        String base = "card-3";
        com.nishiyu.enderframelib.core.paint.model.ClipRect clip = new com.nishiyu.enderframelib.core.paint.model.ClipRect(1f, 2f, 30f, 40f, 0f, 0f, 0f, 0f);
        com.nishiyu.enderframelib.core.paint.model.Corners radii = new com.nishiyu.enderframelib.core.paint.model.Corners(4, 4, 4, 4);
        DrawOpsBuilder.Hints owner = new DrawOpsBuilder.Hints().parent(base, 0x77L).fontFamily("Serif");
        // -0 は値では既定値だが、他の欄があればビットのまま戻る
        DrawOpsBuilder.Hints negZero = new DrawOpsBuilder.Hints().parent(base, 0L).shadow(-0.0f, null);
        DrawOpsBuilder.Hints keyOnly = new DrawOpsBuilder.Hints().parent(null, 0x99L); // ID の無い親の錨の鍵だけ
        RenderMeta[] metas = {
                new RenderMeta(clip, radii, null, 14f, 11f, 18f, 0.25f, 0.75f, 3, true, null),
                new RenderMeta(null, null, null, 12f, 0f, 0f, 0.5f, 0.5f, 1, false, null),
                null,
                new RenderMeta(null, null, null, -0.0f, 0f, 0f, 0.5f, 0.5f, 1, false, null),
                RenderMeta.EMPTY,
                null
        };
        DrawOpsBuilder.Hints[] hints = {owner, fullHints(1), fullHints(2), negZero, null, keyOnly};
        DrawOpsBuilder b = new DrawOpsBuilder();
        for (int i = 0; i < metas.length; i++) {
            b.add(ElementType.RECT, 0, ImageFitMode.FILL, 0L, 0f, 2f, 30f, 12f, "", 1, 0, Map.of(), 0, 1f, 0f, 0f, 1f,
                    1f, 0f, 0, AnimationSpec.NONE, metas[i], hints[i], false, 0f, 0f, -1);
            b.add(ElementType.TEXT, 0, ImageFitMode.FILL, 0L, 0f, 2f, 30f, 12f, "w", 1, 0, Map.of(), 0, 1f, 0f, 0f,
                    1f, 1f, 0f, 0, AnimationSpec.NONE, metas[i], hints[i], false, 0f, 0f, -1);
        }
        DrawOps ops = b.freeze();
        assertEquals(metas.length, ops.metaCount(), "同じメタと付帯情報の命令は表の 1 つの欄を共有する");
        for (DrawOps.Cursor c : List.of(new DrawOps.Cursor().reset(b), new DrawOps.Cursor().reset(ops))) {
            for (int i = 0; i < metas.length; i++) {
                assertTrue(c.next());
                assertTrue(c.hasMeta(), "メタか付帯情報があればメタを持つ #" + i);
                assertLoadedLike(metas[i], hints[i], loaded(c));
                assertEquals(hints[i] != null ? hints[i].title() : null, c.title(), "title #" + i);
                float blur = hints[i] != null ? hints[i].shadowBlur() : 0f;
                assertEquals(DrawOps.inkPad(metas[i] != null ? metas[i].fontHeight() : RenderMeta.EMPTY.fontHeight(), blur, false, 12f),
                        c.inkPad(), "余白は語から求める #" + i);
                assertTrue(c.next());
                assertLoadedLike(metas[i], hints[i], loaded(c));
            }
            assertFalse(c.next());
        }
        for (int i = 0; i < ops.refCount(); i++) {
            Object r = ops.ref(i);
            assertFalse(r instanceof RenderMeta || r instanceof DrawOpsBuilder.Hints, "メタ・付帯情報のオブジェクトは持たない: " + r);
        }
        assertTrue(ops.sameAs(b.freeze()), "同じ中身を詰め直した列は同じ");
    }

    @Test
    void equalMetasShareOneEntryAndEmptyHintsWriteNoMeta() {
        DrawOpsBuilder b = new DrawOpsBuilder();
        DrawOpsBuilder.Hints h = new DrawOpsBuilder.Hints().parent("x", 3L);
        // 別のオブジェクトの値の等しいメタ・別のオブジェクトの値の等しい付帯情報は 1 つの欄（以前はメタの同一性で分けていた）
        for (int i = 0; i < 4; i++) {
            DrawOpsBuilder.Hints copy = new DrawOpsBuilder.Hints().parent(new String("x"), 3L);
            add(b, ElementType.RECT, 0L, i, "", 0, null, false, 0f, 0f, -1);
            b.add(ElementType.RECT, 0, ImageFitMode.FILL, 0L, i, 0f, 1f, 1f, "", 0, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f, 0f, 0,
                    AnimationSpec.NONE, new RenderMeta(null, null, null, 13f, 0f, 0f, 2f, 3f, 1, false, null), i % 2 == 0 ? h : copy,
                    false, 0f, 0f, -1);
        }
        // 空の付帯情報（-0 だけを含む）とメタ無しの命令はメタを持たない
        DrawOpsBuilder.Hints empty = new DrawOpsBuilder.Hints().shadow(-0.0f, null);
        b.add(ElementType.RECT, 0, ImageFitMode.FILL, 0L, 9f, 0f, 1f, 1f, "", 0, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f, 0f, 0,
                AnimationSpec.NONE, null, empty, false, 0f, 0f, -1);
        DrawOps ops = b.freeze();
        assertEquals(1, ops.metaCount(), "値の等しいメタと付帯情報は 1 つの欄");
        DrawOps.Cursor c = new DrawOps.Cursor().reset(ops);
        int withMeta = 0;
        while (c.next()) {
            if (c.hasMeta()) {
                withMeta++;
                assertEquals("x", loaded(c).parentId());
            }
        }
        assertEquals(4, withMeta, "メタ無し・空の付帯情報の命令はメタを持たない");
        assertTrue(empty.isEmpty());
        assertTrue(new DrawOpsBuilder.Hints().isEmpty());
        assertFalse(fullHints(0).isEmpty());
        assertTrue(fullHints(0).clear().isEmpty(), "clear で全ての欄が既定値に戻る");
    }

    @Test
    void nodeKeysOfTheLayerOwnerAreStoredAsThePartOnly() {
        long nodeKey = PaintKeys.keyOf(77, 0x7001);
        long otherNode = PaintKeys.keyOf(78, 0x7001);
        long stringKey = PaintKeys.STRING_KEY_BIT | 12345L;
        long[] keys = {0L, nodeKey, PaintKeys.keyOf(77, 0xC003), otherNode, stringKey, -1L, PaintKeys.keyOf(77, 0)};
        DrawOpsBuilder b = new DrawOpsBuilder();
        for (int i = 0; i < keys.length; i++) {
            b.add(ElementType.RECT, 0, ImageFitMode.FILL, keys[i],
                    i, 0f, 1f, 1f, "", 0, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f, 0f, 0, AnimationSpec.NONE, null, null, false, 0f, 0f, -1);
        }
        DrawOps ops = b.freeze();
        DrawOps.Cursor c = new DrawOps.Cursor().reset(ops);
        for (int i = 0; i < keys.length; i++) {
            assertTrue(c.next());
            assertEquals(keys[i], c.key(), "鍵 #" + i);
        }
        DrawOpsBuilder one = new DrawOpsBuilder();
        one.add(ElementType.RECT, 0, ImageFitMode.FILL, nodeKey, 0f, 0f, 1f, 1f, "", 0, 0, Map.of(), 0, 1f, 0f, 0f, 1f, 1f,
                0f, 0, AnimationSpec.NONE, null, null, false, 0f, 0f, -1);
        assertEquals(2 + 4 + 1, one.freeze().words(), "層の持ち主の節の命令は 頭 2・座標 4・部品の番号 1 語（鍵の上位・ID の綴りを持たない）");
    }

    @Test
    void sameAsComparesTheWordsAndTheReferenceValues() {
        DrawOps a = one(new HashMap<>(Map.of("k", "v")), 1, "word");
        assertTrue(a.sameAs(one(new HashMap<>(Map.of("k", "v")), 1, "word")), "値の等しい別の参照は同じ列");
        assertTrue(a.sameAs(one(Map.of("k", "v"), 1, new String("word"))));
        assertFalse(a.sameAs(one(Map.of("k", "w"), 1, "word")), "参照の表の値が違う");
        assertFalse(a.sameAs(one(Map.of("k", "v"), 2, "word")), "語が違う");
        assertFalse(a.sameAs(one(Map.of("k", "v"), 1, "other")), "文字の中身が違う");
        assertFalse(DrawOps.ofRuns(new SceneRun[]{new SceneRun(0f, 0f, 1f, 1f, "a", 0f, true, true)})
                .sameAs(DrawOps.ofRuns(new SceneRun[]{new SceneRun(0f, 0f, 1f, 1f, "b", 0f, true, true)})), "断片の中身が違う");
        assertTrue(DrawOps.EMPTY.sameAs(new DrawOpsBuilder().freeze()));
    }

    private static DrawOps one(Map<String, String> events, int color, String text) {
        DrawOpsBuilder b = new DrawOpsBuilder();
        b.add(ElementType.TEXT, 0, ImageFitMode.FILL, 0L, 0f, 0f, 5f, 5f, text, color, 0, events, 0, 1f, 0f, 0f, 1f, 1f,
                0f, 0, AnimationSpec.NONE, null, null, false, 0f, 0f, -1);
        return b.freeze();
    }

    @Test
    void builderIsReusableAcrossLayers() {
        DrawOpsBuilder b = new DrawOpsBuilder();
        for (int round = 0; round < 3; round++) {
            b.clear();
            for (int i = 0; i < 300; i++) {
                add(b, ElementType.TEXT, PaintKeys.keyOf(round + 1, PaintParts.text(i)), i, "w" + i, i, META, false, 0f, 0f, -1);
            }
            DrawOps ops = b.freeze();
            assertEquals(300, ops.count());
            DrawOps.Cursor c = new DrawOps.Cursor().reset(ops);
            for (int i = 0; i < 300; i++) {
                assertTrue(c.next());
                assertEquals("p" + round + "_txt_" + i, loaded(c, "p" + round).id());
                assertEquals("w" + i, c.text());
                assertEquals(i, c.color());
                assertEquals((float) i, c.x());
            }
            assertEquals(300, ops.refCount(), "語 300 だけ（ID の文字列を持たず、メタは語の表。前の層の参照は残らない）");
            assertEquals(1, ops.metaCount());
        }
    }
}

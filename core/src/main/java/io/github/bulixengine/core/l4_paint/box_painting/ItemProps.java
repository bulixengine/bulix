package io.github.bulixengine.core.l4_paint.box_painting;

import io.github.bulixengine.core.l4_paint.paint_item.TextProps;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ItemContent;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ItemFigure;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ShadowShape;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.BoxPaint;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOpsBuilder;

import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;

/**
 * 項目の生成器が 1 つの要素の部品群に共通して付ける情報: 型付きの描画の付帯情報（親の錨・影・グラデーション・遷移など）と置換の中身の指定
 * （{@link ItemContent}）。部品を出すときに付帯情報は命令のメタの語へ直接入り（{@link #writeHints}。BX-209D で付帯情報のオブジェクト
 * {@code RenderHints} を消した）、中身の指定は命令の参照の欄へ入る。
 *
 * <p>以前は DOM の属性の写し（{@code on*}・素通しの {@code data-*}・ホストの中身の入力）を項目の属性の表 {@code events} に持たせていた。
 * 当たり判定・ホストの入力は要素の写し（{@code SceneLayer#values}）を読み、描画器とホストの中身は型の値を読むので、BX-323B ② で消した
 * （属性だけの変化が項目の命令を変えて描き直させることも無くなった）。</p>
 */
public final class ItemProps {

        private ItemContent content;
        private String parentId;
        private long parentKey;
        private float shadowBlur;
        private ShadowShape shadowShape;
        private ShaderGradient shaderGradient;
        private boolean shaderGradientLocal;
        private float skew;
        private boolean relativeOrigin;
        private String fontFamily;
        private TextProps text;
        private ItemFigure figure;
        private io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling imageTiling;
        private io.github.bulixengine.core.l4_paint.paint_item.item_content.ObjectPosition objectPosition;
        private boolean pixelated;
        public ItemProps() {
        }

        ItemProps reset() {
            this.content = null;
            this.parentId = null;
            this.parentKey = 0L;
            this.shadowBlur = 0f;
            this.shadowShape = null;
            this.shaderGradient = null;
            this.shaderGradientLocal = false;
            this.skew = 0f;
            this.relativeOrigin = false;
            this.fontFamily = null;
            this.text = null;
            this.figure = null;
            this.imageTiling = null;
            this.objectPosition = null;
            this.pixelated = false;
            return this;
        }

        static ItemProps parent(String parentId) {
            return new ItemProps().parentId(parentId);
        }

        /** 同じ中身の指定・ヒントを持つ新しい複製（写す欄は {@link #copyFrom} の 1 か所だけ。BX-357 A1）。 */
        ItemProps copy() {
            ItemProps c = new ItemProps();
            c.copyFrom(this);
            return c;
        }

        /** {@code src} と同じ中身の指定・ヒントを写した作業用複製。 */
        void copyFrom(ItemProps src) {
            this.content = src.content;
            this.parentId = src.parentId;
            this.parentKey = src.parentKey;
            this.shadowBlur = src.shadowBlur;
            this.shadowShape = src.shadowShape;
            this.shaderGradient = src.shaderGradient;
            this.shaderGradientLocal = src.shaderGradientLocal;
            this.skew = src.skew;
            this.relativeOrigin = src.relativeOrigin;
            this.fontFamily = src.fontFamily;
            this.text = src.text;
            this.figure = src.figure;
            this.imageTiling = src.imageTiling;
            this.objectPosition = src.objectPosition;
            this.pixelated = src.pixelated;
        }

        // --- 置換の中身の指定 ---

        /** 置換の中身の指定（動画・キャンバス・3D の世界・ホストの場面。無ければ null。BX-323B ②）。 */
        public ItemProps content(ItemContent c) {
            this.content = c;
            return this;
        }

        ItemContent content() {
            return content;
        }

        // --- 型付きの描画の付帯情報 ---

        /**
         * 付帯情報を命令の語へ書く組み立て器の欄 {@code h} へ写す（{@code h} の前の値は消す）。鍵を渡さなかった親の錨は ID から鍵を求める
         * （以前の付帯情報のオブジェクトを作るときと同じ規則）。
         */
        void writeHints(DrawOpsBuilder.Hints h) {
            long key = parentKey == 0L && parentId != null && !parentId.isEmpty() ? PaintKeys.keyOf(parentId) : parentKey;
            h.clear().parent(parentId, key).shadow(shadowBlur, shadowShape).shaderGradient(shaderGradient)
                    .skew(skew).relativeOrigin(relativeOrigin).fontFamily(fontFamily).text(text).figure(figure).imageTiling(imageTiling)
                    .objectPosition(objectPosition).pixelated(pixelated);
        }

        /** 変形・不透明度を引き継ぐ親の錨の ID（無ければ null）。 */
        String parentId() {
            return parentId;
        }

        public ItemProps fontFamily(String family) {
            if (!java.util.Objects.equals(this.fontFamily, family)) {
                this.fontFamily = family;
            }
            return this;
        }

        /** 文字の型付きの指定（無ければ null）。 */
        TextProps text() {
            return text;
        }

        public ItemProps text(TextProps props) {
            this.text = props;
            return this;
        }

        /** 部品の図形（項目の箱に相対。BX-323C ②）。 */
        ItemProps figure(ItemFigure f) {
            this.figure = f;
            return this;
        }

        /** 画像を格子に並べた 1 枚として描く（敷き詰めの背景。無ければ null。BX-323B）。 */
        ItemProps imageTiling(io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling r) {
            this.imageTiling = r;
            return this;
        }

        /** 画像・キャンバス・動画の中身の置き場所（{@code object-position}。初期値なら null。BX-323B ②）。 */
        ItemProps objectPosition(io.github.bulixengine.core.l4_paint.paint_item.item_content.ObjectPosition p) {
            this.objectPosition = p == io.github.bulixengine.core.l4_paint.paint_item.item_content.ObjectPosition.CENTER ? null : p;
            return this;
        }

        /** 画像の画素を混ぜずに、最も近い画素で描く（{@code image-rendering}。BX-397）。 */
        ItemProps pixelated(boolean nearest) {
            this.pixelated = nearest;
            return this;
        }

        ItemProps parentId(String id) {
            if (!java.util.Objects.equals(this.parentId, id)) {
                this.parentId = id;
                this.parentKey = 0L;
            }
            return this;
        }

        public ItemProps parentId(String id, long key) {
            if (!java.util.Objects.equals(this.parentId, id) || this.parentKey != key) {
                this.parentId = id;
                this.parentKey = key;
            }
            return this;
        }

        ItemProps shadowBlur(float blur) {
            if (this.shadowBlur != blur) {
                this.shadowBlur = blur;
            }
            return this;
        }

        ItemProps shadowShape(ShadowShape shape) {
            if (!java.util.Objects.equals(this.shadowShape, shape)) {
                this.shadowShape = shape;
            }
            return this;
        }

        ItemProps shaderGradient(ShaderGradient gradient) {
            return shaderGradient(gradient, false);
        }

        ItemProps shaderGradient(ShaderGradient gradient, boolean local) {
            if (!java.util.Objects.equals(this.shaderGradient, gradient)) {
                this.shaderGradient = gradient;
            }
            this.shaderGradientLocal = local;
            return this;
        }

        boolean isShaderGradientLocal() {
            return shaderGradientLocal;
        }

        ItemProps relativeOrigin() {
            if (!this.relativeOrigin) {
                this.relativeOrigin = true;
            }
            return this;
        }

        ItemProps skew(float degrees) {
            if (this.skew != degrees) {
                this.skew = degrees;
            }
            return this;
        }

    static ItemProps populateForParts(ItemProps partsEvents, BoxPaint box, String id) {
        partsEvents.reset();
        long nodeKey = box.paintHandle() > 0 ? PaintKeys.nodeKeyOf(box.paintHandle()) : 0L; // 生成した箱は節を持たない（鍵は文字列から）
        partsEvents.parentId(id, nodeKey);
        String fontFamily = box.style.typed().inherited.fontFamily;
        if (fontFamily != null) partsEvents.fontFamily(fontFamily);
        partsEvents.text(PaintSupport.fontProps(box.style));
        return partsEvents;
    }

    static ItemProps populateForPassiveBorder(ItemProps passive, String id, long parentKey) {
        passive.reset();
        passive.parentId(id, parentKey);
        return passive;
    }
}

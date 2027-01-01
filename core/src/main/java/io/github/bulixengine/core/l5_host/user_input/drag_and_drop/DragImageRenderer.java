package io.github.bulixengine.core.l5_host.user_input.drag_and_drop;

import io.github.bulixengine.core.l5_host.live_view.PanelSpace;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.SceneSource;
import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.RasterImage;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.raster.image_decoding.RasterImageEntry;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Element;
import org.jetbrains.annotations.Nullable;

/**
 * ドラッグ開始時に 1 度だけドラッグ像の画素を生成する部品（HTML §6.11.5。BX-361F）。
 * 描画フレームごとに走るのは {@link OverlayOps#raster} の 1 項目だけで、文書の大きさに比例しない。
 */
final class DragImageRenderer {

    static final int MAX_SIDE = 512;
    private static final float IMAGE_OPACITY = 0.7f;
    private static final int MAX_LABEL_CHARS = 40;
    private static final float LABEL_FONT_PX = 13f;

    /** 生成されたドラッグ像（CSS 寸法とポインターからのホットスポット位置）。 */
    record DragVisual(RasterImage image, int cssW, int cssH, int hotspotX, int hotspotY) {
        void overlay(OverlayOps out, double pointerX, double pointerY) {
            int x = (int) Math.round(pointerX - hotspotX);
            int y = (int) Math.round(pointerY - hotspotY);
            out.raster("__drag_image", x, y, cssW, cssH, image, IMAGE_OPACITY);
        }
    }

    private final EngineView view;
    private long nextVersion = 1;

    DragImageRenderer(EngineView view) {
        this.view = view;
    }

    /**
     * ドラッグ像を生成する（{@code setDragImage} の要素が優先、無ければドラッグ元要素または選択文字）。
     */
    @Nullable
    DragVisual capture(@Nullable Element customElement, int customX, int customY,
                       @Nullable HtmlNode sourceNode, @Nullable String selectionText,
                       double pressX, double pressY) {
        if (customElement != null) {
            return captureCustom(customElement, customX, customY);
        }
        if (selectionText != null && !selectionText.isEmpty()) {
            return renderSelectionBadge(selectionText);
        }
        if (sourceNode != null) {
            return captureNode(sourceNode, pressX, pressY, false, 0, 0);
        }
        return null;
    }

    @Nullable
    private DragVisual captureCustom(Element element, int x, int y) {
        if (element instanceof HtmlNode node) {
            DragVisual rendered = captureNode(node, 0, 0, true, x, y);
            if (rendered != null) return rendered;
            String src = node.getAttribute("src");
            if (src != null && !src.isEmpty()) {
                return captureImageSrc(src, x, y);
            }
        }
        return null;
    }

    @Nullable
    private DragVisual captureNode(HtmlNode node, double pressX, double pressY,
                                   boolean useCustomHotspot, int customX, int customY) {
        SceneLocation loc = view.locate(node);
        if (loc != null && loc.w() >= 1f && loc.h() >= 1f) {
            int cssW = clampSide(Math.round(loc.w()));
            int cssH = clampSide(Math.round(loc.h()));
            double[] at = useCustomHotspot ? null : PanelSpace.toLayout(view, node, pressX, pressY);
            int hx = at == null ? customX : (int) Math.round(at[0] - loc.x());
            int hy = at == null ? customY : (int) Math.round(at[1] - loc.y());
            return renderLayer(loc.layer(), cssW, cssH, hx, hy);
        }
        if (useCustomHotspot) return null;
        if (node instanceof Element el) {
            DOMRect rect = el.getBoundingClientRect();
            String text = el.getTextContent();
            if (text != null && !text.isBlank()) {
                int hx = rect.getWidth() > 0 ? (int) Math.round(pressX - rect.getX()) : 0;
                int hy = rect.getHeight() > 0 ? (int) Math.round(pressY - rect.getY()) : 8;
                DragVisual badge = renderSelectionBadge(text.trim());
                return badge == null ? null : new DragVisual(badge.image(), badge.cssW(), badge.cssH(),
                        Math.max(0, Math.min(hx, badge.cssW())), Math.max(0, Math.min(hy, badge.cssH())));
            }
        }
        return null;
    }

    @Nullable
    private DragVisual renderLayer(SceneLayer layer, int cssW, int cssH, int hx, int hy) {
        float dpr = Math.max(1f, Math.min(4f, view.devicePixelRatio()));
        DisplayScene sub = new DisplayScene(layer, false);
        PropertyTrees props = PropertyTrees.of(null, cssW, cssH);
        SceneSource src = new SceneSource(sub, props, java.util.Map.of(), dpr);
        RenderFrame rf = new RenderFrame(null, PaintOffsets.EMPTY, src, null, view.clock().now());
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(cssW, cssH, dpr)) {
            sw.fonts(view.host().fontResolver())
                    .images(view.images())
                    .clearColor(0x00000000)
                    .retainLayers(false)
                    .partialRepaint(false);
            sw.render(sw.prepare(rf));
            Pixmap copy = sw.pixmap().copy();
            RasterImage image = new RasterImage(new RasterImageEntry(copy, nextVersion++), cssW, cssH);
            return new DragVisual(image, cssW, cssH, hx, hy);
        }
    }

    @Nullable
    private DragVisual captureImageSrc(String src, int hx, int hy) {
        ImageProvider.Image img = view.images().load(src, MAX_SIDE, MAX_SIDE);
        if (img == null || img.pixmap() == null || img.pixmap().width() <= 0 || img.pixmap().height() <= 0) {
            return null;
        }
        int cssW = clampSide(img.cssW() > 0 ? Math.round(img.cssW()) : img.pixmap().width());
        int cssH = clampSide(img.cssH() > 0 ? Math.round(img.cssH()) : img.pixmap().height());
        Pixmap copy = img.pixmap().copy();
        RasterImage image = new RasterImage(new RasterImageEntry(copy, nextVersion++), cssW, cssH);
        return new DragVisual(image, cssW, cssH, hx, hy);
    }

    @Nullable
    private DragVisual renderSelectionBadge(String raw) {
        String single = raw.replace('\r', ' ').replace('\n', ' ').trim();
        if (single.isEmpty()) return null;
        if (single.length() > MAX_LABEL_CHARS) {
            single = single.substring(0, MAX_LABEL_CHARS) + "…";
        }
        int cssW = clampSide(Math.max(24, (int) Math.ceil(single.codePointCount(0, single.length()) * LABEL_FONT_PX * 0.65f) + 12));
        int cssH = 22;
        float dpr = Math.max(1f, Math.min(4f, view.devicePixelRatio()));
        OverlayOps ops = new OverlayOps();
        ops.rect("__drag_badge_border", 0, 0, cssW, cssH, 0xFF336699);
        ops.rect("__drag_badge_bg", 1, 1, cssW - 2, cssH - 2, 0xEEF0F6FF);
        ops.text("__drag_badge_txt", 6, 4, cssW - 12, cssH - 6, single, 0xFF112233, LABEL_FONT_PX);
        RenderFrame rf = new RenderFrame(ops.build(), PaintOffsets.EMPTY, null, null, view.clock().now());
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(cssW, cssH, dpr)) {
            sw.fonts(view.host().fontResolver())
                    .clearColor(0x00000000)
                    .retainLayers(false)
                    .partialRepaint(false);
            sw.render(sw.prepare(rf));
            Pixmap copy = sw.pixmap().copy();
            RasterImage image = new RasterImage(new RasterImageEntry(copy, nextVersion++), cssW, cssH);
            return new DragVisual(image, cssW, cssH, 0, cssH / 2);
        }
    }

    private static int clampSide(int px) {
        return Math.max(1, Math.min(MAX_SIDE, px));
    }
}

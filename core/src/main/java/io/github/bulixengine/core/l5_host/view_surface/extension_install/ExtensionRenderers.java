package io.github.bulixengine.core.l5_host.view_surface.extension_install;

import io.github.bulixengine.core.l2_document.dom.element_definitions.CustomElementPainter;
import io.github.bulixengine.core.l2_document.dom.element_definitions.HostDrawer;
import io.github.bulixengine.core.l2_document.dom.element_definitions.HostSize;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedKind;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.SceneDrawer;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.spi.element.ElementRenderer;
import io.github.bulixengine.spi.element.HostDrawSlot;
import io.github.bulixengine.spi.element.HostDrawing;
import io.github.bulixengine.spi.element.IntrinsicSize;
import io.github.bulixengine.spi.element.IntrinsicSizer;
import io.github.bulixengine.spi.image.SurfaceImage;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 拡張の置換要素の採寸と描き手（{@code ElementSpec#intrinsicSize}・{@code #renderer}。BX-363C）を内部の口（{@link CustomElementPainter} の
 * 場面の大きさと、要素ごとの描き手 {@link HostDrawer}・{@link SceneDrawer}）へ写す。ビューごとに 1 つ（{@link ExtensionInstaller#install} が
 * 作る）で、持つのは内容の版（{@link HostDrawSlot#version}）の数だけ: 描いた画素は要素の描き手 {@link Drawer} の中にあり、要素か文書と一緒に消える
 * （BX-382）。
 *
 * <p>版はビューの中で増えるだけの数: 要素の属性の写しが前に描いたものと違うか、ホストが {@code view.invalidate().paint(handle)} で
 * 知らせた（{@link HostDrawer#changed}）ら、その要素に次の値を振る。描き手が返した画素は、同じ {@link SurfaceImage} の参照なら前に変換した画素を
 * そのまま使い、違う参照でも大きさが同じなら要素の画素の器へ書き直す（GPU の描画器は器ごとにテクスチャを 1 枚持ち、版が進めば同じ
 * テクスチャへ上げ直す。更新のたびにテクスチャを作らない）。</p>
 */
public final class ExtensionRenderers {
    private final AtomicLong versions = new AtomicLong();
    private final UserErrors errors;

    /** @param errors 描き手の例外の受け口（描画の側から届く） */
    public ExtensionRenderers(UserErrors errors) {
        this.errors = errors;
    }

    /** {@code tag} の定義の差し込み（{@code sizer}・{@code renderer} のどちらかは null でよい）。 */
    CustomElementPainter painter(String tag, IntrinsicSizer sizer, ElementRenderer renderer) {
        return new Definition(tag, sizer, renderer);
    }

    /** 拡張が決めた固有の大きさ（無い・null なら {@code <canvas>} と同じ 300 x 150）。 */
    private static HostSize size(IntrinsicSizer sizer, Map<String, String> attributes) {
        IntrinsicSize s = sizer == null ? null : sizer.measure(attributes);
        if (s == null) return CANVAS;
        return new HostSize(s.width(), s.height(), s.aspectRatio(), s.fillsAvailableWidth());
    }

    private static final HostSize CANVAS = new HostSize(300, 150, 2f, false);

    /** 1 つの定義（公開の描き手は全ての要素に 1 つなので、呼ぶのは 1 度に 1 要素ずつ。この物の錠で守る）。 */
    private final class Definition implements CustomElementPainter {
        private final String tag;
        private final IntrinsicSizer sizer;
        private final ElementRenderer renderer;
        private boolean reported;

        Definition(String tag, IntrinsicSizer sizer, ElementRenderer renderer) {
            this.tag = tag;
            this.sizer = sizer;
            this.renderer = renderer;
        }

        @Override public ReplacedKind kind() { return ReplacedKind.SCENE; }
        @Override public HostSize sceneSize(Map<String, String> attributes) { return size(sizer, attributes); }
        @Override public HostDrawer drawer() { return renderer == null ? null : new Drawer(this); }

        /** 公開の描き手を呼ぶ（例外は知らせて null。毎フレーム呼ぶので、知らせるのは定義ごとに最初の 1 度だけ）。 */
        private HostDrawing call(HostDrawSlot slot) {
            try {
                return renderer.draw(slot);
            } catch (RuntimeException e) {
                if (!reported) {
                    reported = true;
                    errors.report(io.github.bulixengine.api.ErrorReport.Source.RENDERER, tag, e);
                }
                return null;
            }
        }
    }

    /** 要素 1 つの描き手と、描いた状態（描画の側だけが {@link Definition} の錠の中で読み書きする。{@link #changed} だけは論理の側から届く）。 */
    private final class Drawer implements HostDrawer, SceneDrawer {
        private final Definition definition;
        private volatile boolean changed;
        private String id;
        private Map<String, String> attributes;
        private long version;
        private SurfaceImage image;
        private Pixmap pixmap;

        Drawer(Definition definition) {
            this.definition = definition;
        }

        @Override public void changed() { changed = true; }

        @Override
        public Drawn draw(long element, String id, Map<String, String> attributes, float cssWidth, float cssHeight, int pixelWidth, int pixelHeight) {
            synchronized (definition) {
                if (this.attributes == null || changed || !this.attributes.equals(attributes) || !this.id.equals(id)) {
                    changed = false; // 描き手を呼ぶ前に下ろす（呼ぶ間に届いた知らせは次に描くときに効く）
                    this.id = id;
                    this.attributes = Map.copyOf(attributes); // 版が変わるときだけ写す（枠は同じ写しを毎フレーム分け合う。BX-367C）
                    version = versions.incrementAndGet();
                }
                HostDrawing d = definition.call(HostDrawSlot.builder(element).id(id).contentSize(cssWidth, cssHeight).pixelSize(pixelWidth, pixelHeight)
                        .version(version).attributes(this.attributes).build());
                return switch (d) {
                    case null -> null;
                    case HostDrawing.Pixels p -> new Pixels(converted(p.image()));
                    case HostDrawing.Texture t -> new Texture(t.handle(), t.width(), t.height(), t.fence(), t.bottomUp());
                };
            }
        }

        /** 描き手の画素 {@code img} を描画器の形にした物（同じ参照なら前の物）。 */
        private Pixmap converted(SurfaceImage img) {
            if (img == image) return pixmap;
            image = img;
            if (pixmap == null || pixmap.width() != img.width() || pixmap.height() != img.height()) {
                return pixmap = Pixmap.fromStraightArgb(img.width(), img.height(), img.argb());
            }
            // 同じ大きさなら同じ画素の器へ書き直す（GPU は同じテクスチャへ上げ直し、更新のたびに新しく作らない）
            int[] dst = pixmap.pixels(), src = img.argb();
            for (int i = 0; i < dst.length; i++) dst[i] = Pixmap.premultiply(src[i]);
            pixmap.markChanged();
            return pixmap;
        }
    }
}

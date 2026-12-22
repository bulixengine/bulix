package io.github.bulixengine.common.host;

import io.github.bulixengine.core.dom.element.CustomElementPainter;
import io.github.bulixengine.core.dom.element.HostDrawer;
import io.github.bulixengine.core.dom.element.HostSize;
import io.github.bulixengine.core.dom.element.ReplacedKind;
import io.github.bulixengine.core.dom.node.UserErrors;
import io.github.bulixengine.core.paint.model.SceneDrawer;
import io.github.bulixengine.core.raster.Pixmap;
import io.github.bulixengine.extension.ElementRenderer;
import io.github.bulixengine.extension.HostDrawSlot;
import io.github.bulixengine.extension.HostDrawing;
import io.github.bulixengine.extension.IntrinsicSize;
import io.github.bulixengine.extension.IntrinsicSizer;
import io.github.bulixengine.extension.SurfaceImage;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 拡張の置換要素の採寸と描き手（{@code ElementSpec#intrinsicSize}・{@code #renderer}。M6f-5C）を内部の口（{@link CustomElementPainter} の
 * 場面の大きさと描き手 {@link HostDrawer}・{@link SceneDrawer}）へ写す。ビューごとに 1 つ（{@link ExtensionInstaller#install} が作り、入れた結果が持つ）で、
 * 内容の版（{@link HostDrawSlot#version}）を数える。
 *
 * <p>版はビューの中で増えるだけの数: 要素の属性の写しが前に描いたものと違うか、ホストが {@code view.invalidate().paint(handle)} で
 * 知らせた（{@link #bump}）ら、その要素に次の値を振る。描き手が返した画素は、同じ {@link SurfaceImage} の参照なら前に変換した画素を
 * そのまま使い、違う参照でも大きさが同じなら要素の画素の器へ書き直す（GPU の描画器は器ごとにテクスチャを 1 枚持ち、版が進めば同じ
 * テクスチャへ上げ直す。更新のたびにテクスチャを作らない）。</p>
 */
public final class ExtensionRenderers {
    /** 要素の状態を覚える上限（超えたら忘れる。版はビューの数から振り直すので戻らない）。 */
    private static final int MAX_STATES = 4096;

    private final AtomicLong versions = new AtomicLong();
    private final UserErrors errors;

    /** @param errors 描き手の例外の受け口（描画の側から届く） */
    public ExtensionRenderers(UserErrors errors) {
        this.errors = errors;
    }

    /** ホストが描き直しを知らせた回数（要素の番号 → 回数。論理の側が書き、描画の側が読む）。 */
    private final Map<Long, Long> bumps = new ConcurrentHashMap<>();

    /** 要素 {@code element} の中身が外の事情で変わった（{@code view.invalidate().paint}）。次に描くときに版を進める。 */
    public void bump(long element) {
        bumps.merge(element, 1L, Long::sum);
    }

    /** {@code tag} の定義の差し込み（{@code sizer}・{@code renderer} のどちらかは null でよい）。 */
    CustomElementPainter painter(String tag, IntrinsicSizer sizer, ElementRenderer renderer) {
        HostDrawer drawer = renderer == null ? null : new Drawer(tag, renderer);
        return new CustomElementPainter() {
            @Override public ReplacedKind kind() { return ReplacedKind.SCENE; }
            @Override public HostSize sceneSize(Map<String, String> attributes) { return size(sizer, attributes); }
            @Override public HostDrawer drawer() { return drawer; }
        };
    }

    /** 拡張が決めた固有の大きさ（無い・null なら {@code <canvas>} と同じ 300 x 150）。 */
    private static HostSize size(IntrinsicSizer sizer, Map<String, String> attributes) {
        IntrinsicSize s = sizer == null ? null : sizer.measure(attributes);
        if (s == null) return CANVAS;
        return new HostSize(s.width(), s.height(), s.aspectRatio(), s.fillsAvailableWidth());
    }

    private static final HostSize CANVAS = new HostSize(300, 150, 2f, false);

    /** 要素 1 つの描いた状態（描画の側だけが読み書きする）。 */
    private static final class State {
        String id;
        Map<String, String> attributes;
        long bumps;
        long version;
        SurfaceImage image;
        Pixmap pixmap;
    }

    /** 公開の描き手を内部の口へ。 */
    private final class Drawer implements HostDrawer, SceneDrawer {
        final String tag;
        final ElementRenderer renderer;
        final Map<Long, State> states = new HashMap<>();
        boolean reported;

        Drawer(String tag, ElementRenderer renderer) {
            this.tag = tag;
            this.renderer = renderer;
        }

        @Override
        public synchronized Drawn draw(long element, String id, Map<String, String> attributes, float cssWidth, float cssHeight, int pixelWidth, int pixelHeight) {
            State st = states.get(element);
            if (st == null) {
                if (states.size() >= MAX_STATES) states.clear();
                states.put(element, st = new State());
            }
            long b = bumps.getOrDefault(element, 0L);
            if (st.attributes == null || st.bumps != b || !st.attributes.equals(attributes) || !st.id.equals(id)) {
                st.id = id;
                st.attributes = Map.copyOf(attributes); // 版が変わるときだけ写す（枠は同じ写しを毎フレーム分け合う。M6f-7H-3）
                st.bumps = b;
                st.version = versions.incrementAndGet();
            }
            HostDrawing d;
            try {
                d = renderer.draw(HostDrawSlot.builder(element).id(id).contentSize(cssWidth, cssHeight).pixelSize(pixelWidth, pixelHeight)
                        .version(st.version).attributes(st.attributes).build());
            } catch (RuntimeException e) {
                if (!reported) { // 毎フレーム呼ぶので、知らせるのは描き手ごとに最初の 1 度だけ
                    reported = true;
                    errors.report(io.github.bulixengine.host.ErrorReport.Source.RENDERER, tag, e);
                }
                return null;
            }
            return switch (d) {
                case null -> null;
                case HostDrawing.Pixels p -> {
                    if (p.image() != st.image) {
                        SurfaceImage img = p.image();
                        st.image = img;
                        if (st.pixmap != null && st.pixmap.width() == img.width() && st.pixmap.height() == img.height()) {
                            // 同じ大きさなら同じ画素の器へ書き直す（GPU は同じテクスチャへ上げ直し、更新のたびに新しく作らない）
                            int[] dst = st.pixmap.pixels(), src = img.argb();
                            for (int i = 0; i < dst.length; i++) dst[i] = Pixmap.premultiply(src[i]);
                            st.pixmap.markChanged();
                        } else {
                            st.pixmap = Pixmap.fromStraightArgb(img.width(), img.height(), img.argb());
                        }
                    }
                    yield new Pixels(st.pixmap);
                }
                case HostDrawing.Texture t -> new Texture(t.handle(), t.width(), t.height(), t.fence(), t.bottomUp());
            };
        }
    }
}

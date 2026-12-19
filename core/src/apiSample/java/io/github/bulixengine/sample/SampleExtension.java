package io.github.bulixengine.sample;

import io.github.bulixengine.extension.ElementBehavior;
import io.github.bulixengine.extension.ElementTemplate;
import io.github.bulixengine.extension.Extension;
import io.github.bulixengine.extension.ExtensionContext;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.Element;

/**
 * 外部の利用者が公開の面（{@code extension}・{@code host}・{@code web}）だけで書く拡張のサンプル（M6f-5A）。このファイルは公開の
 * パッケージと JDK しか参照しない。エンジン内部のパッケージに触れずに、独自タグ・振る舞い・既定のスタイル・ホストの値を差し込める。
 *
 * <p>使い方: {@code View.Builder#extension(new SampleExtension())} でビューに入れる（クラスパスにあるだけでは効かない）。文書では
 * {@code <x-badge color="#ff0000">本文</x-badge>} が色つきの箱に展開され、{@code <x-avatar user="bob">} は画像の参照先
 * {@code avatar:bob} の置換要素になり、{@code data-sample-count} を持つ要素は付け外しの回数を数える。</p>
 */
public final class SampleExtension implements Extension {

    /** 拡張がビューへ置くホストの値（{@code view.extensions().require(Counter.class)}）。 */
    public static final class Counter {
        private int connected;

        public int connected() {
            return connected;
        }
    }

    private final Counter counter = new Counter();

    @Override
    public void install(ExtensionContext ctx) {
        ctx.styles().addUserSheet(".x-badge { display: block }");
        ctx.elements().define("x-badge").expand((attrs, inner) ->
                "<div class=\"x-badge\" style=\"width:30px;height:20px;background:"
                        + ElementTemplate.escape(attrs.getOrDefault("color", "#336699")) + "\">" + inner + "</div>").register();
        ctx.elements().define("x-avatar").image((attrs, src) -> "avatar:" + attrs.getOrDefault("user", "anonymous")).register();
        ctx.behaviors().register("data-sample-count", CountingBehavior::new);
        ctx.services().provide(Counter.class, counter);
    }

    /** 要素の付け外しを数える振る舞い。 */
    private final class CountingBehavior implements ElementBehavior {
        CountingBehavior(Element element) {}

        @Override
        public void connected() {
            counter.connected++;
        }
    }

    /** 利用者のコードからビューを作る最小の例。拡張を入れ、タグを使った文書を描いて画素を返す。 */
    public static int[] renderBadge(String color, int width, int height) {
        String html = "<html><body style='margin:0'><x-badge color='" + ElementTemplate.escape(color) + "'></x-badge></body></html>";
        try (View view = BulixEngine.html(html)
                .size(width, height)
                .clearColor(0xFFFFFFFF)
                .extension(new SampleExtension())
                .build()) {
            view.frame(0, true);
            return view.pixels();
        }
    }
}

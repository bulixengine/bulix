package io.github.bulixengine.core.l5_host.native_window;

import io.github.bulixengine.core.l1_base.resource_access.ResourceUrls;

import io.github.bulixengine.core.l5_host.host_media.JavaSoundSink;
import io.github.bulixengine.core.l5_host.host_media.VideoDecoderBridge;
import io.github.bulixengine.host.NetworkPolicy;
import io.github.bulixengine.core.l1_base.resource_access.SafeHttpClient;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l1_base.text.font.FontFaceRules;
import io.github.bulixengine.core.l1_base.text.font.FontSources;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

/**
 * 単体の窓のホストが共有する、開くページの準備（計画書 §3.8 BX-259 ②）: 文書の読み込み・{@code @font-face}・画像の読み方・動画の再生。
 * GLFW の窓（{@code :core-lwjgl} の {@code StandaloneViewer}）と Win32 の窓（{@code :core-desktop}）が同じ規則で開く。
 */
public final class ViewerPage {
    private ViewerPage() {}

    /** ファイル・URL・{@code about:blank} の文書の HTML。 */
    public static String load(String source) throws Exception {
        if ("about:blank".equalsIgnoreCase(source) || source.isEmpty()) {
            return "";
        }
        if (ResourceUrls.isHttp(source)) {
            HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(10)).build();
            HttpResponse<String> res = client.send(HttpRequest.newBuilder(URI.create(source))
                            .timeout(Duration.ofSeconds(20)).header("User-Agent", "Bulix").GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return res.body();
        }
        return Files.readString(Path.of(source), StandardCharsets.UTF_8);
    }

    /**
     * {@code @font-face} を窓でも効かせる: CSS の解析から登録へつなぎ、書体の出所（ファイル・HTTP・data:）を引く。
     * 文書を作る前に呼ぶ。
     */
    public static FontSources installFonts(String source) {
        FontSources fonts = new FontSources(new SafeHttpClient(NetworkPolicy.publicOnly())).setBase(source);
        // 書体の読み手と @font-face の受け手は今の文脈へ（窓のビューアはプロセスの文脈。面は面ごとの文脈を持つ。BX-337）
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.current().updateHost(h -> h.base(b -> b.withFontReader(fonts)
                .withFontFaceRules(css -> FontFaceRules.extractAndRegister(css, null))));
        return fonts;
    }

    /**
     * 画像の読み方。開いたのがローカルの HTML なら、そのディレクトリの下のファイルの画像を読む（相対パスはそこからの相対）。
     * それ以外はローカルのファイルを読まない（BX-263 ⑥・決定 BO）。
     */
    public static ImageProvider.Web imagesFor(String source) {
        if (source.isEmpty() || "about:blank".equalsIgnoreCase(source) || ResourceUrls.isHttp(source)) {
            return ImageProvider.web();
        }
        Path dir = Path.of(source).toAbsolutePath().getParent();
        return dir == null ? ImageProvider.web() : ImageProvider.web(dir);
    }

    /**
     * {@code <video>} を再生する: クラスパスにある復号の口（デスクトップのモジュールの Java の分離器と OS のデコーダ。無ければ
     * 「再生できない」と描く）で開き、音は JDK の {@code javax.sound.sampled}（{@link JavaSoundSink}）で鳴らす。ページの
     * {@code Element#play}・{@code #pause} ほかの操作は要素の再生の状態が描画の命令に載って届く（BX-216・BX-367B）。
     */
    public static void playVideos(ImageProvider.Web images) {
        images.videoSource(VideoDecoderBridge.adapt(VideoDecoderBridge.installed()))
                .audio(video -> JavaSoundSink::new);
    }
}

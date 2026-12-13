package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.net.HttpPolicy;
import com.nishiyu.enderframelib.core.net.SafeHttpClient;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.text.font.FontFaceRules;
import com.nishiyu.enderframelib.core.text.font.FontSources;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

/**
 * 単体の窓のホストが共有する、開くページの準備（計画書 §3.8 M6c ②）: 文書の読み込み・{@code @font-face}・画像の読み方・動画の再生。
 * GLFW の窓（{@code :core-lwjgl} の {@code StandaloneViewer}）と Win32 の窓（{@code :core-desktop}）が同じ規則で開く。
 */
public final class ViewerPage {
    private ViewerPage() {}

    /** ファイル・URL・{@code about:blank} の文書の HTML。 */
    public static String load(String source) throws Exception {
        if ("about:blank".equalsIgnoreCase(source) || source.isEmpty()) {
            return "";
        }
        if (source.startsWith("http://") || source.startsWith("https://")) {
            HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(10)).build();
            HttpResponse<String> res = client.send(HttpRequest.newBuilder(URI.create(source))
                            .timeout(Duration.ofSeconds(20)).header("User-Agent", "EnderFrameLib").GET().build(),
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
        FontSources fonts = new FontSources(new SafeHttpClient(HttpPolicy.publicOnly())).setBase(source);
        // 書体の読み手と @font-face の受け手は今の文脈へ（窓のビューアはプロセスの文脈。面は面ごとの文脈を持つ。M6a-0）
        com.nishiyu.enderframelib.core.EngineContext.current().updateHost(h -> h.withFontReader(fonts)
                .withFontFaceRules(css -> FontFaceRules.extractAndRegister(css, null)));
        return fonts;
    }

    /**
     * 画像の読み方。開いたのがローカルの HTML なら、そのディレクトリの下のファイルの画像を読む（相対パスはそこからの相対）。
     * それ以外はローカルのファイルを読まない（M6g ⑥・決定 BO）。
     */
    public static ImageProvider.Web imagesFor(String source) {
        if (source.isEmpty() || "about:blank".equalsIgnoreCase(source) || source.startsWith("http://") || source.startsWith("https://")) {
            return ImageProvider.web();
        }
        Path dir = Path.of(source).toAbsolutePath().getParent();
        return dir == null ? ImageProvider.web() : ImageProvider.web(dir);
    }

    /**
     * {@code <video>} を再生する: クラスパスにある復号の口（デスクトップのモジュールの Java の分離器と OS のデコーダ。無ければ
     * 「再生できない」と描く）で開き、音は JDK の {@code javax.sound.sampled}（{@link JavaSoundSink}）で鳴らし、ページの
     * {@code Element#play}・{@code #pause} ほかの操作をビューの表から写す（M6i）。
     */
    public static void playVideos(ImageProvider.Web images, StandaloneHost view) {
        images.videoSource(VideoDecoderBridge.adapt(VideoDecoderBridge.installed()))
                .audio(JavaSoundSink::new)
                .mediaControls(view.ui().interactionState().media());
    }
}

package io.github.bulixengine.desktop;

import io.github.bulixengine.host.HttpFetcher;
import io.github.bulixengine.host.NetworkPolicy;
import io.github.bulixengine.host.OfficialDecoders;
import io.github.bulixengine.platform.media.VideoDecoder;
import io.github.bulixengine.platform.media.VideoStream;
import java.io.IOException;

/**
 * デスクトップの動画の口（{@code ServiceLoader} が作る）: エンジンの分離器と OS のデコーダ（{@link OfficialDecoders#osVideo}）を FFM の
 * {@link FfmNativeCall} の上で使う。OS の関数を呼ぶ口そのものはサービスに出さない（クラスパスのどのコードからも、確かめずに番地を読み書き
 * できてしまうため。M6f-10）。
 */
public final class SystemVideoDecoder implements VideoDecoder {
    private final VideoDecoder os = OfficialDecoders.osVideo(new FfmNativeCall(), HttpFetcher.create(NetworkPolicy.publicOnly()),
            () -> OfficialDecoders.DEFAULT_MAX_VIDEO_BYTES);

    @Override
    public VideoStream open(String src) throws IOException {
        return os.open(src);
    }

    @Override
    public boolean supported() {
        return os.supported();
    }
}

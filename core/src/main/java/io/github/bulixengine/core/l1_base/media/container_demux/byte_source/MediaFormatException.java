package io.github.bulixengine.core.l1_base.media.container_demux.byte_source;

import java.io.IOException;

/**
 * 入れ物（MP4・WebM・MP3）が壊れているか、資源の上限（{@code DemuxLimits}）を越えた。分離器が外から来る入力に投げるのは
 * これと {@code IOException}（読み取りの失敗・途中で切れた）だけで、ほかの例外を投げない（計画書 §3.8 BX-216 ②・BX-263 ④⑤）。
 */
public final class MediaFormatException extends IOException {

    public MediaFormatException(String message) {
        super(message);
    }
}

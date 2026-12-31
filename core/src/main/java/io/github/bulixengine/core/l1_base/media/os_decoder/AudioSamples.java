package io.github.bulixengine.core.l1_base.media.os_decoder;

/**
 * デコーダの音の出力を、エンジンが渡す形（符号つき 16 ビット・リトルエンディアン・1 か 2 チャンネルを交互に）へ直す（計画書 §3.8 BX-216 ③）。
 * 3 チャンネル以上は前の左右だけにする（中央と後ろを混ぜない簡単な形。多チャンネルの動画は稀）。
 */
final class AudioSamples {
    private AudioSamples() {}

    /**
     * {@code src}（{@code inChannels} チャンネルを交互に、16 ビットの整数か 32 ビットの浮動小数点、リトルエンディアン）の {@code frames} 個を
     * {@code dst} へ書く（{@code min(2, inChannels)} チャンネル）。
     */
    static void toS16(byte[] src, boolean floatIn, int inChannels, int frames, byte[] dst) {
        int in = Math.max(1, inChannels), outCh = Math.min(2, in), width = floatIn ? 4 : 2;
        int o = 0;
        for (int f = 0; f < frames; f++) {
            int base = f * in * width;
            for (int ch = 0; ch < outCh; ch++) {
                int p = base + ch * width;
                int v;
                if (floatIn) {
                    float x = Float.intBitsToFloat(src[p] & 0xFF | (src[p + 1] & 0xFF) << 8 | (src[p + 2] & 0xFF) << 16 | src[p + 3] << 24);
                    v = Math.round(Math.max(-1f, Math.min(1f, x)) * 32767f);
                } else {
                    v = (short) (src[p] & 0xFF | src[p + 1] << 8);
                }
                dst[o++] = (byte) v;
                dst[o++] = (byte) (v >> 8);
            }
        }
    }
}

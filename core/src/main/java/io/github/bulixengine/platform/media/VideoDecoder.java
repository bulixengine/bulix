package io.github.bulixengine.platform.media;

import org.jetbrains.annotations.ApiStatus;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * 動画の復号の口。ホストが {@code BulixEngine.Builder#videoDecoder} で渡し、エンジンは {@code <video>} の {@code src} をここで開く
 * （計画書 §3.8 BX-261・決定 AW）。渡す {@code src} は {@code http(s)://} と、ホストがローカルのディレクトリを許した面
 * （{@code View.Builder#localImages}・単体アプリが開いたファイルのディレクトリ）のその下の実在のファイルの {@code file:} の URI
 * （BX-216。基準の外・シンボリックリンクで外へ出るパスは渡さない）と、エンジンが定めない形のホストの資源の名前（{@code 名前空間:パス}。
 * 例 {@code mymod:media/intro.mp4}。{@code data:}・{@code javascript:} などエンジンの扱う形は渡さない）だけ。名前はそのまま渡すので、
 * 開くか（null を返して開かないか）は実装が決める。頁からの相対の名前は、ホストが {@code View.Builder#mediaNames} でこのどれかの形にする。
 *
 * <p>実装は {@link java.util.ServiceLoader} で出してもよく、{@code videoDecoder} を渡さない面は、クラスパスにある実装のうち最初に
 * {@link #supported} が真のものを使う（デスクトップのモジュールが Java の分離器と OS のデコーダの口を出す）。無ければ {@link #UNSUPPORTED}: どの動画も開かず、要素には
 * 「この環境では再生できない」と描く。エンジンが画像を取得する面では GIF はこの口を通らず、エンジンが純 Java で全ての環境で動かす。
 * 画像の取得をホストに任せた面（{@code View.Builder#videos}）では遠くの GIF（{@code <img src="https://….gif">}）も動画としてここへ渡る
 * ので、実装は GIF も流す（{@code OfficialDecoders#osVideo} は先頭が GIF なら OS のデコーダを呼ばず純 Java で流す。BX-368）。ホストの資源の名前の中身を
 * 渡すだけなら、実装を書かずに {@code OfficialDecoders#osVideo} へ中身を探す口を渡せる（{@code host.MediaResource}。BX-404）。
 */
@FunctionalInterface
@ApiStatus.AvailableSince("2.0")
public interface VideoDecoder {

    /** 動画を再生できない環境。{@link #open} を呼ばず、要素には「再生できない」と描く。 */
    VideoDecoder UNSUPPORTED = new VideoDecoder() {
        @Override
        public VideoStream open(String src) {
            return null;
        }

        @Override
        public boolean supported() {
            return false;
        }
    };

    /**
     * {@code src} を開く。取得と復号の準備（ネットワークの I/O）を含むので、エンジンは描画と論理のスレッドの外で呼ぶ。
     *
     * @return 開いた流れ。開けなければ null（要素は何も描かない）
     * @throws UnsupportedVideoException 取得できたがこの環境で解けない形式（要素に「再生できない」と描く）
     * @throws IOException 取得・復号の失敗（null と同じ扱い）
     */
    @Nullable VideoStream open(String src) throws IOException;

    /** この環境で動画を再生できるか。false なら {@link #open} を呼ばず、要素に「再生できない」と描く。 */
    default boolean supported() {
        return true;
    }
}

package io.github.bulixengine.platform.media;

import org.jetbrains.annotations.ApiStatus;

/**
 * 動画の音を鳴らすホストの出口（M6f-7G-3）。ビューに {@code View.Builder#audio} で作り手を渡すと、エンジンは音を持つ {@code <video>} ごとに
 * 1 つ作り、復号した音を渡す（渡さなければ読み捨てる）。単体のアプリは JDK の {@code javax.sound.sampled}、Minecraft の MOD は OpenAL の
 * 音源（画面の 2D の音・世界の中の位置の音）で鳴らす。
 *
 * <p>渡す音は符号つき 16 bit の PCM（チャンネルを交互に、ネイティブのバイト順）。音は再生の時刻に合わせて少し先まで渡されるので、出口は
 * 届いた順に鳴らすだけでよい。呼ぶのはビューの描画の側の 1 本のスレッドだけ（{@code View#render} を呼ぶスレッド）で、描くフレームごとに
 * {@link #available} と {@link #write} を呼ぶ。{@code muted} の要素・一時停止・位置の移動・長く描かれなかった後の扱いはエンジンが決め、
 * 出口へは {@link #pause}・{@link #flush} で知らせる。</p>
 */
@ApiStatus.AvailableSince("2.0")
public interface AudioOutput extends AutoCloseable {

    /** 形を決めて開く（最初の音を渡す前に 1 度）。鳴らせない（機器が無い・形を受けない）なら false（エンジンは音を読み捨てる）。 */
    boolean open(int sampleRate, int channels);

    /** 待たずに書ける量（バイト）。 */
    int available();

    /**
     * {@code pcm[off…]} の {@code len} バイトを書く（{@link #available} 以下で、標本の組の大きさの倍数）。待たない。
     *
     * @return 書いたバイト数
     */
    int write(byte[] pcm, int off, int len);

    /** 一時停止（止めている間は鳴らさず、渡した音は残す）。 */
    void pause(boolean paused);

    /** 渡したがまだ鳴らしていない音を捨てる（位置の移動・消音・長く描かれなかった後）。 */
    void flush();

    /**
     * 閉じる（要素が文書から消えた・文書を替えた・ビューを閉じた）。何度呼んでもよい。ビューを閉じたときは、{@code View#close} を呼んだ
     * スレッドで、描画の側の仕事（{@link #available}・{@link #write} を呼ぶフレーム）が終わってから呼ぶ（同時には呼ばない。描画の側の
     * スレッドで閉じれば、そのスレッドで呼ぶ）。
     */
    @Override
    void close();
}

package com.nishiyu.enderframelib.core.media;

/**
 * 動画の音を鳴らすホストの出口（計画書 §3.8 M6i。単体アプリは {@code javax.sound.sampled}、MOD は自分の OpenAL で鳴らすので使わない）。
 * 渡す音は符号つき 16 bit の PCM（チャンネルを交互に、ネイティブのバイト順）。音は再生の時刻に合わせて少し先まで渡される
 * （{@code DemuxFeed} の先渡し）ので、出口は届いた順に鳴らすだけでよい。呼ぶのは描画のスレッドの 1 本だけ。
 */
public interface AudioSink extends AutoCloseable {

    /** 形を決めて開く。鳴らせない（出力の機器が無い・形を受けない）なら false（呼び手は音を読み捨てる）。 */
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

    /** 渡したがまだ鳴らしていない音を捨てる（位置の移動）。 */
    void flush();

    /** 閉じる。何度呼んでもよい。 */
    @Override
    void close();
}

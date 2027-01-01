package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoFeed;
import io.github.bulixengine.core.l1_base.media.video_frames.YuvToArgb;
import io.github.bulixengine.core.l1_base.media.container_demux.mp4.AvcAnnexB;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaPacket;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Java の分離器と OS のデコーダで流す 1 本の動画（計画書 §3.8 BX-216 ③）。復号の 1 本のスレッドが包みを分けてトラックごとの列
 * {@link PacketQueue} へ先読みし、映像と音声の復号器（{@link TrackDecoder}。開く・使う・閉じるのはこのスレッド）へ渡して、
 * 映像は ARGB にして {@link FrameRing} へ、音声は {@link AudioQueue} へ入れる。
 *
 * <p><b>同期</b>: 再生の時刻は注入された {@link Clock} で進め、最初のフレームが揃って初めて読まれたときを 0 にする。映像はその時刻の
 * フレームの間隔の半分先までで最後のフレームを見せる（読む拍がフレームの時刻の直前に来ても 1 拍待たせず、次の拍で 2 枚を外して 1 枚を
 * 飛ばさない）。音声はその時刻より {@link #LEAD_MICROS} 先までだけを渡す。ホストは渡された音を続けて鳴らすので、時刻 0 に鳴らし始めた音は
 * 以後も時刻どおりに鳴り、先に渡す分はホストの音の列の深さになる（描画の拍の乱れ〈Minecraft の数十 ms の引っかかり〉で列を空にしない量）。
 * 読まれないまま {@link #LATE_AUDIO_MICROS} 遅れた音は捨てて合わせ直す。
 * 復号が追いつかずフレームが尽きたら、最後に見せたフレームの 1 フレームの間隔の後で時刻を止めて待つ。音が尽きたときも、溜まった音の
 * 終わりの {@link #STALL_MICROS} 後で止めて待つ（映像のある動画でも。ブラウザも音が尽きると待つ）。
 * 遅れたフレームは色を変換せずに捨てて追いつく。{@code loop} のときは終わりで同じ流れの頭へ戻り、時刻は長さの分だけ足して続ける。
 *
 * <p><b>再生の操作</b>（BX-216 ⑤）: 時刻は {@link PlaybackClock}。一時停止の間は時刻を止めて音を渡さない。位置の移動は復号のスレッドが
 * 次の回りで分離器をシークし、先読みの列と復号器を流し直して、目当ての時刻より前のフレームを色を変換せずに捨てる（移動が終わるまで
 * 見せる側はフレームも音も渡さない）。速さは時刻の進みに掛け、音は {@link TimeStretch} で実時間の長さにして渡す（1 倍では通さない）。
 */
final class DemuxFeed implements VideoFeed {
    /** トラックの復号器を開く口（本番は {@link OsDecoders}。テストは偽の復号器）。 */
    @FunctionalInterface
    interface DecoderFactory {
        TrackDecoder open(MediaTrack track) throws IOException;
    }

    static final long LEAD_MICROS = 200_000, STALL_MICROS = 100_000, LATE_AUDIO_MICROS = 200_000;
    private static final int VIDEO_SLOTS = 4, PACKETS = 512, LOW_VIDEO = 8, LOW_AUDIO = 16;
    private static final long MAX_QUEUED_BYTES = 16L << 20, IDLE_WAIT_MS = 20;

    private final Object lock = new Object();
    /** この流れが持つ物（分離器と復号器）と、最後に「終わった」と知らせる手順。復号のスレッドが閉じる。 */
    private final OwnedResources mine = new OwnedResources();
    private final Demuxer demux;
    private final DecoderFactory factory;
    private final MediaTrack videoTrack, audioTrack;
    private final Thread thread;

    // 復号のスレッドだけが触る
    private final PacketQueue videoPackets = new PacketQueue(PACKETS), audioPackets = new PacketQueue(PACKETS);
    private final MediaPacket packet = new MediaPacket(), annexB = new MediaPacket();
    private final TrackDecoder.Decoded videoOut = new TrackDecoder.Decoded(), audioOut = new TrackDecoder.Decoded();
    private AvcAnnexB avc;
    private TrackDecoder videoDecoder, audioDecoder;
    private YuvToArgb yuv;
    private YuvToArgb.Matrix yuvMatrix;
    private boolean yuvFullRange;
    private boolean eof, videoDrained, audioDrained, videoPending;
    private long offsetMicros, endMicros, asked; // asked は、今の回りを始めたときの demand
    /** 位置の移動の後、これより前に終わるフレームは捨てる。 */
    private long floorMicros = Long.MIN_VALUE;
    /** 映像の包みの長さ（復号のスレッドが書き、見せる側が読む）。 */
    private volatile long videoFrameMicros = 33_333;
    /** 流れの長さ（分からなければ −1）と、繰り返しの 1 回りの長さ（まだ回っていなければ 0）。復号のスレッドが書く。 */
    private volatile long duration = -1, passLength;

    // lock で守る
    private int width, height;
    private FrameRing frames;
    private volatile AudioQueue audio;
    private boolean opened, failed, videoDone, audioDone, closed, loop, idle, seekPending;
    /**
     * 音の復号が遅れている: 分けたが渡していない音の包みがあるか、復号器へ渡した包みの終わりが復号した音の終わりより
     * {@link #LATE_AUDIO_MICROS} を越えて先にある（GStreamer のように包みを全て受け取る復号器）。復号のスレッドが回りの終わりに書く。
     * 音のトラックが先に終わった流れは、どちらも立たない（復号器が抱える数十 ms は越えない）。
     */
    private boolean audioBacklog;
    /** 音の復号器へ渡した包みの終わり（流れの時刻。復号のスレッドだけが触る）。 */
    private long audioSentEndMicros = Long.MIN_VALUE;
    private long lastShown = Long.MIN_VALUE, demand, idleAt = -1, seekTarget;
    private int seekEpoch;
    private final long[] shown = new long[1];
    private final PlaybackClock playback;

    /** 音を渡す口（音を読む側だけが触る）。 */
    private final AudioOut release = new AudioOut();

    private DemuxFeed(Demuxer demux, DecoderFactory factory, Clock clock) {
        this.demux = demux;
        this.factory = factory;
        this.playback = new PlaybackClock(clock);
        mine.own(this::finished);
        mine.own(demux);
        try {
            MediaTrack v = null, a = null;
            for (MediaTrack t : demux.tracks()) {
                if (t.codec() == MediaTrack.Codec.UNSUPPORTED) continue;
                if (t.video() && v == null && t.width() > 0 && t.height() > 0) v = t;
                if (!t.video() && a == null && t.sampleRate() > 0) a = t;
            }
            videoTrack = v;
            audioTrack = a;
            thread = new Thread(this::run, "bulix-video-decode");
            thread.setDaemon(true);
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    /**
     * 復号のスレッドを始め、復号器が開いて音の形が分かるまで待つ（呼ぶのは描画と論理のスレッドの外）。映像も音声も解けなければ null。分離器はこの呼び出しから流れのもので（失敗しても閉じる）、始めた後は復号のスレッドだけが使い、閉じる。
     */
    static DemuxFeed open(Demuxer demux, DecoderFactory factory, Clock clock) throws IOException {
        DemuxFeed f = new DemuxFeed(demux, factory, clock);
        if (f.videoTrack == null && f.audioTrack == null) {
            f.mine.close();
            return null;
        }
        try {
            f.thread.start();
        } catch (Error e) { // スレッドを作れない
            f.mine.closeAfter(e);
            throw e;
        }
        synchronized (f.lock) {
            while (!f.opened && !f.failed) {
                try {
                    f.lock.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    f.close();
                    throw new IOException("開くのを待つ間に割り込まれた", e);
                }
            }
            if (f.failed) return null;
        }
        return f;
    }

    // ---- 復号のスレッド ----

    private void run() {
        try {
            decode();
        } catch (IOException | RuntimeException e) {
            // 復号できない流れ: ここまでで止める（見せたフレームは残る）
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            mine.close();
        }
    }

    private void decode() throws IOException, InterruptedException {
        videoDecoder = openDecoder(videoTrack);
        audioDecoder = openDecoder(audioTrack);
        if (videoDecoder == null && audioDecoder == null) return; // どれも解けない
        long d = demux.durationMicros();
        duration = d > 0 ? d : -1;
        synchronized (lock) {
            if (videoDecoder != null) {
                width = videoTrack.width();
                height = videoTrack.height();
                frames = new FrameRing(VIDEO_SLOTS, width * height);
            } else videoDone = true;
            if (audioDecoder == null) audioDone = true;
        }
        if (videoDecoder != null && videoTrack.codec() == MediaTrack.Codec.H264) avc = new AvcAnnexB(videoTrack.config());
        for (int r; (r = step()) != CLOSED; ) {
            if (r == PROGRESS) continue;
            // 進まなかった: 見せる側か音を読む側が空きを作るまで待つ（非同期の復号器〈GStreamer〉の出力も、時間を区切って見に行く）
            synchronized (lock) {
                if (closed) break;
                if (demand != asked) continue; // 回りの途中に頼まれた（知らせは待つ前に鳴り終えている）: 待たずにもう 1 回りする
                idle = true;
                idleAt = demand;
                lock.notifyAll();
                lock.wait(IDLE_WAIT_MS);
                idle = false;
            }
        }
    }

    /** 復号のスレッドが全て閉じた後: 待っているスレッド（{@link #open}）を起こす。 */
    private void finished() {
        synchronized (lock) {
            videoDone = audioDone = true;
            if (!opened) failed = true;
            idle = true;
            idleAt = Long.MAX_VALUE;
            lock.notifyAll();
        }
    }

    private TrackDecoder openDecoder(MediaTrack t) {
        if (t == null) return null;
        TrackDecoder d;
        try {
            d = factory.open(t);
        } catch (IOException | RuntimeException e) {
            return null; // この形式を解けない: そのトラックは無いものとする
        }
        return d == null ? null : mine.own(d);
    }

    private static final int CLOSED = 0, PROGRESS = 1, IDLE = 2;

    /** 1 回り進める。{@link #PROGRESS}・{@link #IDLE}（何も進まない。待つ）・{@link #CLOSED}。 */
    private int step() throws IOException {
        synchronized (lock) {
            if (closed) return CLOSED;
            asked = demand;
        }
        if (seekIfAsked()) return PROGRESS;
        boolean progress = stepVideo() | stepAudio() | stepDemux();
        if (!progress && finishedPass()) progress = restartOrEnd();
        synchronized (lock) {
            if (closed) return CLOSED;
            audioBacklog = audioPackets.count() > 0 || audioDecoderLags();
            if (!opened && (audioDecoder == null || audio != null || audioDone)) {
                opened = true;
                lock.notifyAll();
            }
        }
        return progress ? PROGRESS : IDLE;
    }

    private boolean stepVideo() throws IOException {
        if (videoDecoder == null || videoDone()) return false;
        if (videoPending) return placeFrame();
        if (videoDecoder.receive(videoOut)) {
            videoPending = true;
            placeFrame();
            return true;
        }
        if (videoPackets.count() > 0) {
            if (!videoDecoder.send(videoPackets.headData(), videoPackets.headSize(), videoPackets.headPts(), videoPackets.headDuration())) return false;
            videoPackets.pop();
            return true;
        }
        if (eof && !videoDrained) {
            videoDecoder.drain();
            videoDrained = true;
            return true;
        }
        if (videoDrained) {
            synchronized (lock) {
                videoDone = true;
            }
        }
        return false;
    }

    /** 復号した絵を輪へ入れる（遅れていれば捨てる）。入れた・捨てたら true、輪が満ちていれば false（次の回りで入れ直す）。 */
    private boolean placeFrame() {
        long pts = videoOut.ptsMicros + offsetMicros;
        int[] slot;
        int w, h;
        if (pts + videoFrameMicros <= floorMicros) {
            videoPending = false; // 位置の移動の目当てより前: 変換せずに捨てる
            return true;
        }
        synchronized (lock) {
            if (playback.started() && pts + 2 * videoFrameMicros < mediaMicros()) {
                videoPending = false; // 遅れた: 変換せずに捨てる
                return true;
            }
            slot = frames.reserve();
            if (slot == null) return false;
            w = width;
            h = height;
        }
        try {
            if (yuv == null || yuvMatrix != videoOut.matrix || yuvFullRange != videoOut.fullRange) {
                yuv = new YuvToArgb(videoOut.matrix, videoOut.fullRange);
                yuvMatrix = videoOut.matrix;
                yuvFullRange = videoOut.fullRange;
            }
            yuv.convert(videoOut.data, videoOut.planes, Math.min(w, videoOut.width), Math.min(h, videoOut.height), slot, w, 0, Math.min(h, videoOut.height));
        } catch (RuntimeException e) {
            synchronized (lock) {
                frames.cancel();
            }
            throw e;
        }
        synchronized (lock) {
            frames.commit(pts);
        }
        videoPending = false;
        return true;
    }

    private boolean stepAudio() throws IOException {
        if (audioDecoder == null || audioDone()) return false;
        AudioQueue q = audio;
        if (q != null && q.full()) return false;
        if (audioDecoder.receive(audioOut)) {
            if (q == null) {
                q = new AudioQueue(audioOut.sampleRate, Math.min(2, Math.max(1, audioOut.channels)), 2.0);
                synchronized (lock) {
                    audio = q;
                }
            }
            q.append(audioOut.data, audioOut.size, audioOut.channels, audioOut.sampleRate, audioOut.ptsMicros + offsetMicros);
            return true;
        }
        if (audioPackets.count() > 0) {
            if (!audioDecoder.send(audioPackets.headData(), audioPackets.headSize(), audioPackets.headPts(), audioPackets.headDuration())) return false;
            audioSentEndMicros = Math.max(audioSentEndMicros, audioPackets.headPts() + Math.max(0, audioPackets.headDuration()) + offsetMicros);
            audioPackets.pop();
            return true;
        }
        if (eof && !audioDrained) {
            audioDecoder.drain();
            audioDrained = true;
            return true;
        }
        if (audioDrained) {
            synchronized (lock) {
                audioDone = true;
            }
        }
        return false;
    }

    /** 先読みの足りないトラックがあれば 1 つ分ける。 */
    private boolean stepDemux() throws IOException {
        if (eof) return false;
        boolean wantVideo = videoDecoder != null && !videoDone() && videoPackets.count() < LOW_VIDEO;
        boolean wantAudio = audioDecoder != null && !audioDone() && audioPackets.count() < LOW_AUDIO;
        if (!wantVideo && !wantAudio) return false;
        if (videoPackets.full() || audioPackets.full() || videoPackets.bytes() + audioPackets.bytes() > MAX_QUEUED_BYTES) return false;
        boolean more;
        try {
            more = demux.next(packet);
        } catch (IOException e) {
            more = false; // 取得の失敗・壊れた続き: そこで終わる
        }
        if (!more) {
            eof = true;
            if (duration <= 0 && endMicros > 0) duration = endMicros;
            return true;
        }
        MediaTrack t = packet.track() == (videoTrack == null ? -1 : videoTrack.id()) ? videoTrack
                : packet.track() == (audioTrack == null ? -1 : audioTrack.id()) ? audioTrack : null;
        if (t == null) return true;
        long pts = t.toMicros(packet.pts()), dur = t.toMicros(packet.duration());
        endMicros = Math.max(endMicros, pts + Math.max(0, dur));
        if (t == videoTrack) {
            if (videoDecoder == null) return true;
            if (dur > 0) videoFrameMicros = dur;
            if (avc != null) {
                avc.convert(packet.data(), packet.size(), annexB);
                videoPackets.push(annexB.data(), annexB.size(), pts, dur);
            } else videoPackets.push(packet.data(), packet.size(), pts, dur);
        } else if (audioDecoder != null) audioPackets.push(packet.data(), packet.size(), pts, dur);
        return true;
    }

    private boolean finishedPass() {
        synchronized (lock) {
            return eof && videoDone && audioDone && !closed;
        }
    }

    /** 流れの終わり: {@code loop} なら頭へ戻って true、そうでなければ false（待つ。後で {@code loop} が立てば戻る）。 */
    private boolean restartOrEnd() throws IOException {
        synchronized (lock) {
            if (!loop) return false;
        }
        long length = demux.durationMicros();
        passLength = length > 0 ? length : endMicros;
        offsetMicros += passLength;
        rewind(0);
        synchronized (lock) {
            videoDone = videoDecoder == null;
            audioDone = audioDecoder == null;
        }
        return true;
    }

    /** 分離器を {@code micros} へシークし、先読みの列と復号器を流し直す（復号のスレッド）。 */
    private void rewind(long micros) throws IOException {
        try {
            demux.seek(micros);
            eof = false;
        } catch (IOException e) {
            eof = true; // シークできない流れ: そこで終わる
        }
        videoDrained = audioDrained = videoPending = false;
        audioSentEndMicros = Long.MIN_VALUE;
        videoPackets.clear();
        audioPackets.clear();
        if (videoDecoder != null) videoDecoder.flush();
        if (audioDecoder != null) audioDecoder.flush();
    }

    /** 位置の移動を頼まれていれば行う（復号のスレッド。輪に書きかけの枠が無い回りの頭で呼ぶ）。行ったら true。 */
    private boolean seekIfAsked() throws IOException {
        long target;
        synchronized (lock) {
            if (!seekPending) return false;
            target = seekTarget;
        }
        rewind(target);
        offsetMicros = passLength = 0; // 移った先は 1 回り目（終わりに着いた位置を頭へ折り返さない）
        floorMicros = target;
        synchronized (lock) {
            if (seekTarget != target) return true; // 動かしている間に次の移動を頼まれた: 次の回りでやり直す
            seekPending = false;
            seekEpoch++;
            if (frames != null) frames.clear();
            AudioQueue q = audio;
            if (q != null) q.restartAt(Math.floorDiv(target * q.rate(), 1_000_000L));
            videoDone = videoDecoder == null;
            audioDone = audioDecoder == null;
            lastShown = Long.MIN_VALUE;
            playback.restartAt(target);
            lock.notifyAll();
        }
        return true;
    }

    private boolean videoDone() {
        synchronized (lock) {
            return videoDone;
        }
    }

    private boolean audioDone() {
        synchronized (lock) {
            return audioDone;
        }
    }

    // ---- 見せる側（lock の中） ----

    /** 再生の時刻（µs）。始まる前と位置の移動の後は錨の時刻。映像が尽きて復号を待つ間は止める。 */
    private long mediaMicros() {
        if (!playback.started()) return playback.micros();
        return playback.clampTo(holdLimit());
    }

    /**
     * 時刻を止める上限（両方なら早い方）: 映像が尽きたら最後に見せたフレームの 1 間隔後（次のフレームだけが見せる範囲に入る）。音の復号が
     * 遅れたら（復号していない音の包みが残っている間）、復号した音の終わりの少し後（映像のある動画でも。音の復号だけが遅れたときに時刻を
     * 進めると、遅れて届いた音を捨てて途中が抜ける）。音のトラックが映像より先に終わったときは包みが残らないので止めない。
     * 音声だけの流れは、包みが残っていなくても溜まった音が尽きたら止める。
     */
    /** 復号器へ渡した音が、復号して出た音より {@link #LATE_AUDIO_MICROS} を越えて先にあるか（復号のスレッド）。 */
    private boolean audioDecoderLags() {
        AudioQueue q = audio;
        if (q == null || audioSentEndMicros == Long.MIN_VALUE || q.endSample() == Long.MIN_VALUE) return false;
        return audioSentEndMicros - q.endSample() * 1_000_000L / q.rate() > LATE_AUDIO_MICROS;
    }

    private long holdLimit() {
        long limit = Long.MAX_VALUE;
        if (frames != null && frames.isEmpty() && !videoDone && lastShown != Long.MIN_VALUE) limit = lastShown + videoFrameMicros;
        AudioQueue q = audio;
        boolean audioBehind = frames != null ? audioBacklog : q != null && q.bufferedFrames() == 0;
        if (q != null && !audioDone && audioBehind && q.endSample() != Long.MIN_VALUE) {
            limit = Math.min(limit, q.endSample() * 1_000_000L / q.rate() + STALL_MICROS);
        }
        return limit;
    }

    /** 最初のフレーム（音声だけなら最初の音）が揃っていれば時刻を始める。 */
    private void startIfReady() {
        if (playback.started() || seekPending) return;
        AudioQueue q = audio;
        boolean ready = frames != null ? !frames.isEmpty() || videoDone : q != null && q.bufferedFrames() > 0 || audioDone;
        if (ready) playback.start();
    }

    @Override
    public int width() {
        synchronized (lock) {
            return width;
        }
    }

    @Override
    public int height() {
        synchronized (lock) {
            return height;
        }
    }

    @Override
    public boolean readFrame(int[] argb) {
        synchronized (lock) {
            if (frames == null || closed || seekPending) return false;
            startIfReady();
            demand++; // 見せる拍ごとに復号のスレッドを起こす（遅れたフレームを捨てる判断も新しい時刻でさせる）
            lock.notifyAll();
            if (!frames.present(mediaMicros() + videoFrameMicros / 2, argb, shown)) return false;
            lastShown = shown[0];
            return true;
        }
    }

    @Override
    public boolean hasAudio() {
        return audio != null;
    }

    @Override
    public int audioSampleRate() {
        AudioQueue q = audio;
        return q == null ? 0 : q.rate();
    }

    @Override
    public int audioChannels() {
        AudioQueue q = audio;
        return q == null ? 0 : q.channels();
    }

    @Override
    public int readAudio(ByteBuffer dst, int maxBytes) {
        AudioQueue q = audio;
        if (q == null) return 0;
        long now;
        double speed;
        int epoch;
        synchronized (lock) {
            if (closed || seekPending) return 0;
            startIfReady();
            demand++;
            lock.notifyAll();
            if (!playback.started() || playback.paused()) return 0;
            now = mediaMicros();
            speed = playback.speed();
            epoch = seekEpoch;
        }
        return release.read(q, dst, maxBytes, now, speed, epoch);
    }

    @Override
    public void clearAudio() {
        AudioQueue q = audio;
        if (q != null) q.clear();
        release.clear();
        synchronized (lock) {
            demand++;
            lock.notifyAll();
        }
    }

    @Override
    public void setLoop(boolean loop) {
        synchronized (lock) {
            this.loop = loop;
            lock.notifyAll();
        }
    }

    @Override
    public void setPaused(boolean paused) {
        synchronized (lock) {
            playback.setPaused(paused);
            lock.notifyAll();
        }
    }

    @Override
    public void seek(long micros) {
        synchronized (lock) {
            long d = duration;
            seekTarget = Math.max(0, d > 0 ? Math.min(micros, d) : micros);
            seekPending = true;
            playback.restartAt(seekTarget);
            lastShown = Long.MIN_VALUE;
            demand++;
            lock.notifyAll();
        }
    }

    @Override
    public void setSpeed(double speed) {
        synchronized (lock) {
            playback.setSpeed(TimeStretch.clampSpeed(speed));
        }
    }

    /** 今の再生の位置（流れの頭からの µs。繰り返しの回りの分を除く）。 */
    @Override
    public long positionMicros() {
        synchronized (lock) {
            long t = Math.max(0, mediaMicros()), pass = passLength, d = duration;
            if (pass > 0) t = Math.floorMod(t, pass);
            return d > 0 ? Math.min(t, d) : t;
        }
    }

    @Override
    public long durationMicros() {
        return duration;
    }

    /** 繰り返さずに終わりまで見せ、音も渡し切った。 */
    @Override
    public boolean isEnded() {
        synchronized (lock) {
            AudioQueue q = audio;
            return !loop && !seekPending && videoDone && audioDone && (frames == null || frames.isEmpty())
                    && (q == null || q.bufferedFrames() == 0);
        }
    }

    /** 閉じる。復号のスレッドが復号器と分離器を閉じて終わる（呼び手は待たない）。 */
    @Override
    public void close() {
        synchronized (lock) {
            closed = true;
            lock.notifyAll();
        }
    }

    /** テスト: 復号のスレッドが、最後の読み出しの後で進めることが無くなるまで待つ。 */
    void awaitIdle() throws InterruptedException {
        synchronized (lock) {
            while (!(idle && idleAt >= demand)) lock.wait();
        }
    }
}

package com.nishiyu.enderframelib.core.media.os;

import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.media.VideoFeed;
import com.nishiyu.enderframelib.core.media.demux.ByteSource;
import com.nishiyu.enderframelib.core.media.demux.Demuxers;
import com.nishiyu.enderframelib.core.media.demux.MediaReader;
import com.nishiyu.enderframelib.core.net.HttpPolicy;
import com.nishiyu.enderframelib.core.net.SafeHttpClient;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 計画書 §3.8 M6i ④ の計測: 本番の管（{@link DemuxFeed}・OS のデコーダ・色変換）で 1080p30 の CPU を実時計で測り、外の URL を本番の取得
 * （{@link OsVideoSource}）で流す。ビルドに入れない（{@code :core} の本体とテストのクラス〈JNA 版の口 {@code JnaTestCall}〉を借りる）。
 *
 * <pre>
 * ./gradlew :core:testClasses
 * CP="core/build/classes/java/main;core/build/classes/java/test;&lt;jna-5.14.0.jar&gt;"   (Linux は : で区切る)
 * javac -cp "$CP" -d build/m6i-bench scripts/spike/m6i-pipeline/com/nishiyu/enderframelib/core/media/os/M6iPipelineBench.java
 * java -cp "build/m6i-bench;$CP" com.nishiyu.enderframelib.core.media.os.M6iPipelineBench realtime h264_1080p30.mp4 vp9_1080p30.webm
 * java -cp "build/m6i-bench;$CP" com.nishiyu.enderframelib.core.media.os.M6iPipelineBench net https://.../file.webm 3
 * </pre>
 * 見本の 1080p30 は {@code scripts/spike/make-m6i-samples.sh} が作る（コミットしない）。
 */
public final class M6iPipelineBench {
    private static final com.sun.management.OperatingSystemMXBean OS =
            (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();

    public static void main(String[] a) throws Exception {
        if (a[0].equals("realtime")) {
            for (int round = 0; round < 3; round++) for (int i = 1; i < a.length; i++) realtime(a[i]);
        } else {
            net(a[1], Integer.parseInt(a[2]));
        }
    }

    /** 60 Hz の描画のように実時計で読み、見せたフレームの数と、プロセスの CPU（OS のデコーダのスレッドを含む）を 1 フレームあたりで出す。 */
    static void realtime(String file) throws Exception {
        byte[] data = Files.readAllBytes(Path.of(file));
        long cpu0 = OS.getProcessCpuTime();
        DemuxFeed feed = DemuxFeed.open(Demuxers.open(new MediaReader(ByteSource.of(data), 1 << 20, 8)),
                t -> OsDecoders.open(new JnaTestCall(), t), Clock.SYSTEM);
        int[] argb = new int[feed.width() * feed.height()];
        ByteBuffer buf = ByteBuffer.allocateDirect(1 << 16);
        int frames = 0;
        long s0 = System.nanoTime(), readNanos = 0, seconds = 10;
        while (System.nanoTime() - s0 < (seconds * 1000 + 300) * 1_000_000L) {
            long r0 = System.nanoTime();
            if (feed.readFrame(argb)) frames++;
            readNanos += System.nanoTime() - r0;
            while (feed.readAudio(buf, buf.capacity()) > 0) {
                // 音は読み捨てる（鳴らすのはホスト）
            }
            Thread.sleep(16);
        }
        long cpu = OS.getProcessCpuTime() - cpu0;
        feed.close();
        System.out.printf("%s: 見せた %d 枚  プロセスの CPU %.2f ms/フレーム（%.0f%% コア）  readFrame %.2f ms%n", Path.of(file).getFileName(), frames,
                cpu / 1e6 / (seconds * 30), cpu / 1e7 / (seconds + 0.3), readNanos / 1e6 / Math.max(1, frames));
    }

    /** {@code url} を本番の取得（公開のアドレスだけ）で開き、{@code seconds} 秒流す。 */
    static void net(String url, int seconds) throws Exception {
        SafeHttpClient http = new SafeHttpClient(HttpPolicy.publicOnly());
        long t0 = System.nanoTime();
        VideoFeed f = new OsVideoSource(new JnaTestCall(), http::streamRange, Clock.SYSTEM).open(url);
        System.out.printf("開く %.0f ms  %dx%d  音 %b %d Hz %d ch%n", (System.nanoTime() - t0) / 1e6, f.width(), f.height(), f.hasAudio(),
                f.audioSampleRate(), f.audioChannels());
        int[] argb = new int[Math.max(1, f.width() * f.height())];
        ByteBuffer buf = ByteBuffer.allocateDirect(1 << 16);
        int frames = 0;
        long audio = 0, s0 = System.nanoTime();
        while (System.nanoTime() - s0 < seconds * 1_000_000_000L) {
            if (f.readFrame(argb)) frames++;
            for (int n; (n = f.readAudio(buf, buf.capacity())) > 0; ) audio += n;
            Thread.sleep(16);
        }
        f.close();
        System.out.printf("フレーム %d・音 %.2f 秒%n", frames, audio / (2.0 * Math.max(1, f.audioChannels()) * Math.max(1, f.audioSampleRate())));
    }
}

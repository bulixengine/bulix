package io.github.bulixengine.vulkan.gpu_device;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putFloat;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putInt;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putLong;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.spi.gpu.GpuBuffer;
import io.github.bulixengine.spi.gpu.GpuCaps;
import io.github.bulixengine.spi.gpu.GpuDevice;
import io.github.bulixengine.spi.gpu.GpuFrame;
import io.github.bulixengine.spi.gpu.GpuPipeline;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.vulkan.native_calls.VkFunctions;
import io.github.bulixengine.vulkan.native_calls.VkStack;
import io.github.bulixengine.vulkan.native_calls.VkStructs.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

/**
 * {@link GpuDevice} の Vulkan 1.1 実装（BX-077。計画書 §3.8 BX-259 ⑤ で LWJGL から FFM へ移し、役割で分けた: 資源は {@link VkTexture}・
 * {@link VkBuffer}・{@link VkMappedBuffer}、記録は {@link VkFrame}・{@link VkPass}・{@link VkCommands}、パイプラインは {@link VkPipelines}）。
 *
 * <ul>
 *   <li><b>座標規約</b>: RHI の左上原点・事前乗算アルファを Vulkan の左上原点（{@code y=0, height=+H},
 *       {@link GpuCaps#zeroToOneDepth()} = {@code true}）へそのまま対応。</li>
 *   <li><b>永続 3 面リング</b>: 記録列・頂点・インデックスとフレーム単位の動的 UBO アリーナは 3 面リング＋{@code VkFence} で同期し、
 *       フレーム内のキュー待ちを排除する。</li>
 * </ul>
 */
public final class VkDevice implements GpuDevice {
    public static final int DEFAULT_RING = 3;
    public static final long FENCE_TIMEOUT_NS = 10_000_000_000L;
    private static final int INITIAL_UBO_BYTES = 256 * 1024;
    private static final int INITIAL_UPLOAD_BYTES = 4 * 1024 * 1024;
    /** 構造体の作業領域の大きさ（1 つの呼び出しが置く構造体の合計より十分大きい）。 */
    private static final long STACK_BYTES = 256 * 1024;

    private final OwnedResources mine = new OwnedResources();
    /**
     * テクスチャ・バッファ・転送の段。GPU が使い終わるのを待つ物（{@link #retired}）も、実際に壊すまでここが持つので、装置を閉じれば
     * 待ちの途中の物も残らない。
     */
    private final OwnedResources live = new OwnedResources();
    private final VkContext ctx;
    private final VkFunctions vk;
    private final VkStack stack;
    private final VkCommands commands;
    private final GpuCaps caps;
    private final VkPipelines pipelines;
    private final int ringSize;
    private final long minUboAlign;
    private final long samplerNearest;
    private final long samplerLinear;

    private final long[] commandPools;
    private final long[] commandBuffers;
    private final long[] fences;
    private final long[] fenceSubmitSeq;
    private final boolean[] fenceSubmitted;
    private long submitSeq;
    private long completedSeq;

    // 動的 UBO リング・転送の段のリング（フレームごと）と読み戻しの段
    private final VkMappedBuffer[] uboArenas;
    private final int[] uboCursors;
    private final VkMappedBuffer[] uploadArenas;
    private final int[] uploadCursors;
    private VkMappedBuffer readbackStaging;
    private final VkImageUploads images;

    // タイムスタンプ計測
    private final long timestampPool;
    private final boolean[] timestampWritten;
    private final float timestampPeriodNs;
    private boolean timingEnabled;
    private double lastGpuMillis = -1.0;

    /** 資源の通し番号（記述子の記憶の鍵。デバイスごと）。 */
    private long nextUid = 1L;
    private final List<VkTexture> allTextures = new ArrayList<>();
    private final ArrayDeque<VkTexture> pendingInits = new ArrayDeque<>();
    private final List<Retired> retired = new ArrayList<>();

    private int currentSeg;
    private boolean inFrame;
    private boolean closed;

    /** 提出 {@code after} が終わったら {@code release} で壊す（それまでも、物は持ち主の一覧に残っている）。 */
    private record Retired(long after, Runnable release) {}

    /** 検証レイヤ無効のヘッドレス {@link VkDevice} を作る。 */
    public static VkDevice createHeadless() {
        return createHeadless(false);
    }

    /** 検証レイヤの有効化を指定してヘッドレス {@link VkDevice} を作る。 */
    public static VkDevice createHeadless(boolean validation) {
        return new VkDevice(VkContext.createHeadless(validation), true, DEFAULT_RING);
    }

    public VkDevice(VkContext ctx, boolean ownsContext) {
        this(ctx, ownsContext, DEFAULT_RING);
    }

    /** {@code ownsContext} なら {@code ctx} の持ち主になる（作れなかったときも閉じる）。 */
    public VkDevice(VkContext ctx, boolean ownsContext, int ringSize) {
        this.ctx = ctx;
        this.vk = ctx.vk;
        this.ringSize = ringSize;
        if (ownsContext) mine.own(ctx);
        try {
            if (ringSize < 1) throw new IllegalArgumentException("ringSize: " + ringSize);
            this.stack = new VkStack(STACK_BYTES);
            mine.own(stack::free);
            this.commands = new VkCommands(ctx, stack);
            this.pipelines = mine.own(new VkPipelines(ctx, stack, this::retire));

            this.minUboAlign = Math.max(16L, ctx.minUniformBufferOffsetAlignment);
            int colorMask = ctx.framebufferColorSampleCounts & ctx.framebufferDepthSampleCounts;
            int maxSamples = 1;
            for (int s : new int[]{4, 2}) {
                if ((colorMask & VkPipelines.sampleCountFlag(s)) != 0) {
                    maxSamples = s;
                    break;
                }
            }
            boolean tsSupported = ctx.timestampComputeAndGraphics && ctx.timestampPeriod > 0f;
            this.caps = new GpuCaps(true, true, true, tsSupported, ctx.maxImageDimension2D, maxSamples > 1, maxSamples, true);
            this.timestampPeriodNs = ctx.timestampPeriod;

            this.samplerNearest = pipelines.sampler(VK_FILTER_NEAREST);
            this.samplerLinear = pipelines.sampler(VK_FILTER_LINEAR);
            mine.own(live);

            this.commandPools = new long[ringSize];
            this.commandBuffers = new long[ringSize];
            this.images = new VkImageUploads(this, commandPools);
            this.fences = new long[ringSize];
            this.fenceSubmitSeq = new long[ringSize];
            this.fenceSubmitted = new boolean[ringSize];
            this.uboArenas = new VkMappedBuffer[ringSize];
            this.uboCursors = new int[ringSize];
            this.uploadArenas = new VkMappedBuffer[ringSize];
            this.uploadCursors = new int[ringSize];
            this.timestampWritten = new boolean[ringSize];

            try (VkStack s = stack.push()) {
                for (int i = 0; i < ringSize; i++) {
                    commandPools[i] = commands.pool(mine);
                    commandBuffers[i] = VkImageUploads.commandBuffer(ctx, stack, commandPools[i]);
                    fences[i] = commands.fence(mine);
                    uboArenas[i] = uboArena(INITIAL_UBO_BYTES);
                    uploadArenas[i] = mapped(INITIAL_UPLOAD_BYTES, VK_BUFFER_USAGE_TRANSFER_SRC_BIT);
                }
                if (tsSupported) {
                    MemorySegment qpCi = s.calloc(VkQueryPoolCreateInfo.SIZEOF);
                    putInt(qpCi, VkQueryPoolCreateInfo.sType, VK_STRUCTURE_TYPE_QUERY_POOL_CREATE_INFO);
                    putInt(qpCi, VkQueryPoolCreateInfo.queryType, VK_QUERY_TYPE_TIMESTAMP);
                    putInt(qpCi, VkQueryPoolCreateInfo.queryCount, ringSize * 2);
                    this.timestampPool = VkNames.create(stack, mine, "vkCreateQueryPool", p -> vk.vkCreateQueryPool(ctx.device, qpCi.address(), 0L, p),
                            h -> vk.vkDestroyQueryPool(ctx.device, h, 0L));
                } else {
                    this.timestampPool = 0L;
                }
            }
            mine.own(ctx::deviceWaitIdle);
        } catch (RuntimeException | Error e) {
            closed = true;
            mine.closeAfter(e);
            throw e;
        }
    }

    public VkContext context() { return ctx; }
    public int validationErrorCount() { return ctx.validationErrorCount(); }
    public void setTimingEnabled(boolean enabled) { this.timingEnabled = enabled && caps.timestampQuery(); }
    public double lastGpuMillis() { return lastGpuMillis; }

    public VkStack stack() { return stack; }
    public VkCommands commands() { return commands; }
    VkPipelines pipelines() { return pipelines; }
    long samplerNearest() { return samplerNearest; }
    long samplerLinear() { return samplerLinear; }

    public void waitIdle() {
        if (closed) return;
        ctx.deviceWaitIdle();
        completedSeq = submitSeq;
        for (int s = 0; s < ringSize; s++) {
            fenceSubmitted[s] = false;
            harvestTimestamp(s);
        }
        drainRetired();
    }

    private void harvestTimestamp(int seg) {
        if (!timestampWritten[seg] || timestampPool == 0L) return;
        timestampWritten[seg] = false;
        try (VkStack s = stack.push()) {
            MemorySegment vals = s.calloc(16);
            int err = vk.vkGetQueryPoolResults(ctx.device, timestampPool, seg * 2, 2, 16L, vals.address(), 8L, VK_QUERY_RESULT_64_BIT);
            if (err == VK_SUCCESS) {
                long delta = vals.getAtIndex(JAVA_LONG, 1) - vals.getAtIndex(JAVA_LONG, 0);
                if (delta >= 0) lastGpuMillis = (delta * (double) timestampPeriodNs) / 1_000_000.0;
            }
        }
    }

    @Override
    public GpuCaps caps() {
        return caps;
    }

    @Override
    public int framesInFlight() {
        return ringSize;
    }

    @Override
    public long maxBufferBytes() {
        long elems = Integer.toUnsignedLong(ctx.maxTexelBufferElements);
        return Math.min(64L * 1024 * 1024, elems * 2L);
    }

    @Override
    public GpuBuffer createBuffer(BufferDesc desc) {
        if (closed) throw new IllegalStateException("closed");
        return new VkBuffer(this, nextUid++, desc, null, ringSize);
    }

    @Override
    public GpuBuffer createBuffer(BufferDesc desc, ByteBuffer memory) {
        if (closed) throw new IllegalStateException("closed");
        return new VkBuffer(this, nextUid++, desc, desc.checked(memory), ringSize);
    }

    @Override
    public GpuTexture createTexture(TextureDesc desc) {
        if (closed) throw new IllegalStateException("closed");
        if (desc.width() > caps.maxTextureSize() || desc.height() > caps.maxTextureSize()) {
            throw new IllegalArgumentException("texture too large: " + desc);
        }
        int samples = desc.samples() <= 1 ? 1 : Math.min(desc.samples(), caps.maxSamples());
        if (samples > 1 && !desc.renderTarget()) throw new IllegalArgumentException("MSAA texture must be a renderTarget: " + desc);
        return new VkTexture(this, nextUid++, new VkSharedImage(ctx, stack, desc, samples, false));
    }

    @Override
    public GpuTexture wrapExternal(long nativeHandle, int width, int height) {
        if (closed) throw new IllegalStateException("closed");
        if (nativeHandle == 0L || width <= 0 || height <= 0) {
            throw new IllegalArgumentException("invalid external texture: handle=" + nativeHandle + " " + width + "x" + height);
        }
        return new VkTexture(this, nextUid++, nativeHandle, width, height);
    }

    @Override
    public GpuTexture createImage(TextureDesc desc, ByteBuffer pixels) {
        if (closed) throw new IllegalStateException("closed");
        if (!inFrame) throw new IllegalStateException("フレームの外で画像を作った");
        if (desc.width() > caps.maxTextureSize() || desc.height() > caps.maxTextureSize()) throw new IllegalArgumentException("texture too large: " + desc);
        int bytes = GpuTexture.checkImage(desc, pixels);
        return new VkTexture(this, nextUid++, images.send(currentSeg, desc, pixels, bytes));
    }

    @Override
    public GpuTexture shareTexture(GpuTexture texture) {
        if (closed) throw new IllegalStateException("closed");
        VkSharedImage of = ((VkTexture) texture).sharable();
        of.share();
        return new VkTexture(this, nextUid++, of);
    }

    /** 同じ {@code VkDevice} とキューの上の装置の組（1 つのキューなので、先に出した中身を後の提出が読める。プログラムも分け合う）。 */
    private record ShareGroup(long device, long queue) {}

    @Override
    public Object shareGroup() {
        return new ShareGroup(ctx.device, ctx.graphicsQueue);
    }

    @Override
    public GpuPipeline createPipeline(PipelineDesc desc) {
        if (closed) throw new IllegalStateException("closed");
        return new PipelineImpl(desc, pipelines.program(desc.shader(), desc.vertexLayout()));
    }

    @Override
    public GpuPipeline sharePipeline(PipelineDesc desc, GpuPipeline of) {
        if (closed) throw new IllegalStateException("closed");
        GpuPipeline.checkSharable(desc, of);
        return new PipelineImpl(desc, pipelines.share(((PipelineImpl) of).program));
    }

    @Override
    public long nativeHandle(GpuTexture texture) {
        return ((VkTexture) texture).image;
    }

    @Override
    public GpuFrame beginFrame() {
        if (closed) throw new IllegalStateException("closed");
        if (inFrame) throw new IllegalStateException("フレームが開いたまま");
        int seg = currentSeg;
        awaitSegment(seg);
        long cmd = commandBuffers[seg];
        restartSegment(seg, cmd);
        if (timingEnabled && timestampPool != 0L) {
            vk.vkCmdResetQueryPool(cmd, timestampPool, seg * 2, 2);
            vk.vkCmdWriteTimestamp(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, timestampPool, seg * 2);
            timestampWritten[seg] = true;
        }
        flushPendingInits(cmd);
        inFrame = true; // 待ち・記録の始めに失敗したフレームは開かない（次の呼び出しでまた始められる）
        return new VkFrame(this, seg, cmd);
    }

    /** 面 {@code seg} に出した仕事を待ち（出していなければ何もしない）、使い終わった物を壊す。 */
    void awaitSegment(int seg) {
        if (fenceSubmitted[seg]) {
            commands.waitFence(fences[seg], FENCE_TIMEOUT_NS, "vkWaitForFences");
            fenceSubmitted[seg] = false;
            completedSeq = Math.max(completedSeq, fenceSubmitSeq[seg]);
            images.finished(seg);
            harvestTimestamp(seg);
        }
        drainRetired();
    }

    /** 面 {@code seg} の記録 {@code cmd} を閉じて出す。出せなければ（記録したことは 1 つも起きていない）、記録しながら進めた画像の配置を忘れる。 */
    private void submitFrame(int seg, long cmd) {
        try {
            commands.endAndSubmit(cmd, fences[seg], 0L, 0, 0L);
            fenceSubmitSeq[seg] = submitted();
            fenceSubmitted[seg] = true;
        } catch (RuntimeException | Error e) {
            forgetRecorded(seg);
            throw e;
        }
    }

    /** 今の記録の番号（出すたびに変わる）。 */
    long recording() { return submitSeq; }

    /** 記録が実行されなかった: その中で移した画像の配置も中身も分からないので、次に使うときに中身を捨てて使える配置へ移す。 */
    private void forgetRecorded(int seg) {
        timestampWritten[seg] = false;
        for (VkTexture t : allTextures) {
            if (!t.movedIn(recording())) continue;
            t.layout(VK_IMAGE_LAYOUT_UNDEFINED);
            pendingInits.add(t);
        }
    }

    /** 面 {@code seg} のコマンドプールと UBO・転送の位置を戻し、記録を始め直す。 */
    void restartSegment(int seg, long cmd) {
        images.restart(seg);
        VkContext.vkCheck(vk.vkResetCommandPool(ctx.device, commandPools[seg], 0), "vkResetCommandPool");
        uboCursors[seg] = 0;
        uploadCursors[seg] = 0;
        commands.begin(cmd);
    }

    /** フレーム {@code f} を提出し、次の面へ進める（{@link VkFrame#end}）。 */
    void endFrame(VkFrame f) {
        int seg = f.seg;
        inFrame = false;
        if (!f.recording) { // 読み戻しの途中で失敗した: 続きの記録は無い
            forgetRecorded(seg);
            return;
        }
        if (timestampWritten[seg] && timestampPool != 0L) {
            vk.vkCmdWriteTimestamp(f.cmd, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, timestampPool, seg * 2 + 1);
        }
        submitFrame(seg, f.cmd);
        currentSeg = (seg + 1) % ringSize;
    }

    /** ここまでの記録を提出して完了を待つ（同じフレームの読み戻し。{@link VkFrame#readback}）。 */
    void submitAndWait(int seg, long cmd) {
        submitFrame(seg, cmd);
        awaitSegment(seg);
    }

    /** フレームの外でキューへ出した仕事に番号を付ける（{@code VkPresentRing}。{@link #retire} は、この仕事の終わりも待つ）。 */
    public long submitted() { return ++submitSeq; }

    /** {@link #submitted} の番号 {@code seq} の仕事が終わった（1 つのキューなので、先に出した仕事も全て終わっている）。 */
    public void finished(long seq) {
        completedSeq = Math.max(completedSeq, seq);
        drainRetired();
    }

    /** 作ったばかりのテクスチャを使える配置へ移す（フレームの始めとパス・転送の前）。 */
    void flushPendingInits(long cmd) {
        while (!pendingInits.isEmpty()) {
            VkTexture t = pendingInits.poll();
            if (t.closed || t.layout() != VK_IMAGE_LAYOUT_UNDEFINED) continue;
            if (t.format == TextureFormat.DEPTH24) {
                commands.barrier(cmd, t.image, VkCommands.depthAspectMask(t.vkFormat),
                        VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL,
                        VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT,
                        0, VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT);
                t.layout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
            } else if (t.samples > 1) {
                commands.barrier(cmd, t.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                        VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
                        0, VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT);
                t.layout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
            } else {
                commands.barrier(cmd, t.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                        VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, 0, VK_ACCESS_SHADER_READ_BIT);
                t.layout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            }
        }
    }

    /** 作り終えた資源の持ち主になる。 */
    void made(OwnedResources names) { live.own(names); }

    void made(VkTexture t, OwnedResources names) {
        made(names);
        allTextures.add(t);
        pendingInits.add(t);
    }

    /** 使い手が閉じた資源を、GPU が使い終えた後に壊す。 */
    void closed(OwnedResources names) { retire(() -> live.release(names)); }

    void closed(VkTexture t, OwnedResources names) {
        allTextures.remove(t);
        pendingInits.remove(t);
        closed(names);
    }

    /** GPU が使い終えた後に {@code release} を呼ぶ（今すぐ壊せるなら今）。壊す物は、それまで持ち主の一覧に残しておく。 */
    void retire(Runnable release) {
        if (!inFrame) poll();
        if (completedSeq >= submitSeq && !inFrame) release.run();
        else retired.add(new Retired(inFrame ? submitSeq + 1 : submitSeq, release)); // 記録中のフレームも使うので、その提出の完了まで待つ
    }

    /** GPU がもう終えた提出を、待たずに数える（このビューが次に描くのを待たずに壊せる。ほかのビューが閉じた作業用の層など。BX-403）。 */
    private void poll() {
        for (int seg = 0; seg < ringSize; seg++) if (fenceSubmitted[seg] && commands.done(fences[seg])) awaitSegment(seg);
    }

    /** 使い終わった物を壊す（先に全て一覧から外す。1 つの失敗で残りを止めない）。 */
    private void drainRetired() {
        OwnedResources done = null;
        for (Iterator<Retired> it = retired.iterator(); it.hasNext(); ) {
            Retired r = it.next();
            if (completedSeq < r.after) continue;
            it.remove();
            if (done == null) done = new OwnedResources();
            done.own(r.release::run);
        }
        if (done != null) done.close();
    }

    /** CPU から書けるバッファ（装置が持つ。使い終えたら {@link #retire(VkMappedBuffer)}）。 */
    public VkMappedBuffer mapped(int bytes, int usage) {
        return live.own(VkMappedBuffer.create(ctx, stack, bytes, usage, 0));
    }

    private VkMappedBuffer uboArena(int bytes) {
        return live.own(VkMappedBuffer.create(ctx, stack, bytes, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT));
    }

    /** {@link #mapped} のバッファを、GPU が使い終えた後に壊す（{@code null} なら何もしない）。 */
    public void retire(VkMappedBuffer b) {
        if (b != null) retire(() -> live.release(b));
    }

    VkMappedBuffer uboOf(int seg) {
        return uboArenas[seg];
    }

    VkMappedBuffer uploadArena(int seg) {
        return uploadArenas[seg];
    }

    /** 面 {@code seg} の UBO アリーナに {@code neededBytes} を置ける余地を作る（足りなければ倍に作り直し、記述子の記憶を捨てる）。 */
    VkMappedBuffer ensureUboCapacity(int seg, int neededBytes) {
        int cursor = (int) ((uboCursors[seg] + minUboAlign - 1) & ~(minUboAlign - 1));
        VkMappedBuffer cur = uboArenas[seg];
        if (cursor + neededBytes <= cur.capacity) return cur;
        int newCap = Math.max(cur.capacity * 2, cursor + neededBytes);
        VkMappedBuffer next = uboArena(newCap);
        uboArenas[seg] = next;
        pipelines.invalidateCache();
        retire(cur);
        return next;
    }

    /** 面 {@code seg} の UBO アリーナから揃えた {@code blockBytes} を取り、その位置を返す。 */
    int takeUboSlice(int seg, int blockBytes) {
        int at = (int) ((uboCursors[seg] + minUboAlign - 1) & ~(minUboAlign - 1));
        uboCursors[seg] = (int) ((at + blockBytes + minUboAlign - 1) & ~(minUboAlign - 1));
        return at;
    }

    /** 面 {@code seg} の転送の段から {@code bytes} を取り、その位置を返す（足りなければ倍に作り直す）。 */
    int allocUploadSlice(int seg, int bytes) {
        int curOff = (uploadCursors[seg] + 63) & ~63;
        VkMappedBuffer cur = uploadArenas[seg];
        if (curOff + bytes > cur.capacity) {
            int newCap = Math.max(cur.capacity * 2, curOff + bytes);
            uploadArenas[seg] = mapped(newCap, VK_BUFFER_USAGE_TRANSFER_SRC_BIT);
            retire(cur);
        }
        uploadCursors[seg] = curOff + bytes;
        return curOff;
    }

    VkMappedBuffer ensureReadbackCapacity(int bytes) {
        if (readbackStaging != null && readbackStaging.capacity >= bytes) return readbackStaging;
        VkMappedBuffer old = readbackStaging;
        readbackStaging = mapped(Math.max(65536, bytes), VK_BUFFER_USAGE_TRANSFER_DST_BIT);
        retire(old);
        return readbackStaging;
    }

    /** パイプラインの記述と、それが使うプログラム（{@link VkPipelines} が、装置を閉じるまで使い続ける）。 */
    static final class PipelineImpl implements GpuPipeline {
        final PipelineDesc desc;
        final VkProgram program;

        PipelineImpl(PipelineDesc desc, VkProgram program) {
            this.desc = desc;
            this.program = program;
        }

        @Override public PipelineDesc desc() { return desc; }
        @Override public void close() {}
    }

    /** 全ての仕事を待ち、作った物を全て壊す（待ちに失敗しても、残りは壊す）。 */
    @Override
    public void close() {
        closed = true;
        retired.clear();
        mine.close();
    }
}

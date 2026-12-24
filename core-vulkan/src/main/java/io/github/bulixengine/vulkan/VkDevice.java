package io.github.bulixengine.vulkan;

import static io.github.bulixengine.vulkan.VkConst.*;
import static io.github.bulixengine.vulkan.VkStack.putFloat;
import static io.github.bulixengine.vulkan.VkStack.putInt;
import static io.github.bulixengine.vulkan.VkStack.putLong;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.BufferDesc;
import io.github.bulixengine.platform.gpu.GpuBuffer;
import io.github.bulixengine.platform.gpu.GpuCaps;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.platform.gpu.TextureDesc;
import io.github.bulixengine.platform.gpu.TextureFormat;
import io.github.bulixengine.platform.gpu.ShaderProgram;
import io.github.bulixengine.vulkan.VkStructs.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

/**
 * {@link GpuDevice} の Vulkan 1.1 実装（G3。計画書 §3.8 M6c ⑤ で LWJGL から FFM へ移し、役割で分けた: 資源は {@link VkTexture}・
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
    private static final long FENCE_TIMEOUT_NS = 10_000_000_000L;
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
                    MemorySegment cpCi = s.calloc(VkCommandPoolCreateInfo.SIZEOF);
                    putInt(cpCi, VkCommandPoolCreateInfo.sType, VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO);
                    putInt(cpCi, VkCommandPoolCreateInfo.flags, VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT);
                    putInt(cpCi, VkCommandPoolCreateInfo.queueFamilyIndex, ctx.graphicsQueueFamily);
                    commandPools[i] = VkNames.create(stack, mine, "vkCreateCommandPool", p -> vk.vkCreateCommandPool(ctx.device, cpCi.address(), 0L, p),
                            h -> vk.vkDestroyCommandPool(ctx.device, h, 0L));

                    MemorySegment cbAi = s.calloc(VkCommandBufferAllocateInfo.SIZEOF);
                    putInt(cbAi, VkCommandBufferAllocateInfo.sType, VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO);
                    putLong(cbAi, VkCommandBufferAllocateInfo.commandPool, commandPools[i]);
                    putInt(cbAi, VkCommandBufferAllocateInfo.level, VK_COMMAND_BUFFER_LEVEL_PRIMARY);
                    putInt(cbAi, VkCommandBufferAllocateInfo.commandBufferCount, 1);
                    MemorySegment cb = s.calloc(8);
                    VkContext.vkCheck(vk.vkAllocateCommandBuffers(ctx.device, cbAi.address(), cb.address()), "vkAllocateCommandBuffers"); // 池と一緒に消える
                    commandBuffers[i] = cb.get(JAVA_LONG, 0);

                    MemorySegment fCi = s.calloc(VkFenceCreateInfo.SIZEOF);
                    putInt(fCi, VkFenceCreateInfo.sType, VK_STRUCTURE_TYPE_FENCE_CREATE_INFO);
                    fences[i] = VkNames.create(stack, mine, "vkCreateFence", p -> vk.vkCreateFence(ctx.device, fCi.address(), 0L, p),
                            h -> vk.vkDestroyFence(ctx.device, h, 0L));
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

    VkStack stack() { return stack; }
    VkCommands commands() { return commands; }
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
        return new VkTexture(this, nextUid++, desc.width(), desc.height(), desc.format(), samples, desc.renderTarget(), desc.filter());
    }

    @Override
    public GpuTexture wrapExternal(long nativeHandle, int width, int height) {
        if (closed) throw new IllegalStateException("closed");
        if (nativeHandle == 0L || width <= 0 || height <= 0) {
            throw new IllegalArgumentException("invalid external texture: handle=" + nativeHandle + " " + width + "x" + height);
        }
        return new ExternalTexture(nativeHandle, width, height);
    }

    @Override
    public GpuPipeline createPipeline(PipelineDesc desc) {
        if (closed) throw new IllegalStateException("closed");
        return new PipelineImpl(desc, desc.shader());
    }

    @Override
    public long nativeHandle(GpuTexture texture) {
        if (texture instanceof ExternalTexture ext) return ext.handle;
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
            harvestTimestamp(seg);
        }
        drainRetired();
    }

    /** 面 {@code seg} の記録 {@code cmd} を閉じて出す（投げたら、記録したことは 1 つも起きていない）。 */
    private void submit(int seg, long cmd, long waitSem, int waitStage, long signalSem) {
        commands.endAndSubmit(cmd, fences[seg], waitSem, waitStage, signalSem);
        fenceSubmitSeq[seg] = ++submitSeq;
        fenceSubmitted[seg] = true;
    }

    /** フレームの記録を出す。出せなければ、記録しながら進めた画像の配置を忘れる。 */
    private void submitFrame(int seg, long cmd) {
        try {
            submit(seg, cmd, 0L, 0, 0L);
        } catch (RuntimeException | Error e) {
            forgetRecorded(seg);
            throw e;
        }
    }

    /** 記録が実行されなかった: 画像の配置も中身も分からないので、次に使うときに中身を捨てて使える配置へ移す。 */
    private void forgetRecorded(int seg) {
        timestampWritten[seg] = false;
        pendingInits.clear();
        for (VkTexture t : allTextures) {
            t.layout = VK_IMAGE_LAYOUT_UNDEFINED;
            pendingInits.add(t);
        }
    }

    /** 面 {@code seg} のコマンドプールと UBO・転送の位置を戻し、記録を始め直す。 */
    void restartSegment(int seg, long cmd) {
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

    /**
     * フレームの外から、絵をスワップチェーンの画像へ写す命令を出す（{@link VkSwapchain} 用）。使った面の番号を返す（写し終わりは
     * {@link #awaitSegment} で待つ。待ちに失敗しても、その面を次に使うフレームが待ち直す）。
     */
    int blitTextureToSwapchain(VkTexture srcTex, long swapchainImage, int srcW, int srcH, int dstTop,
                                int dstW, int dstH, VkSwapchain.Band band, long capture, long waitSem, long signalSem) {
        int seg = currentSeg; // 呼び出し時点でフレームが閉じているため、作業用コマンドを実行できる
        awaitSegment(seg);
        long cmd = commandBuffers[seg];
        restartSegment(seg, cmd);
        commands.barrier(cmd, srcTex.image, VK_IMAGE_ASPECT_COLOR_BIT, srcTex.layout, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK_ACCESS_MEMORY_WRITE_BIT | VK_ACCESS_SHADER_READ_BIT, VK_ACCESS_TRANSFER_READ_BIT);
        commands.barrier(cmd, swapchainImage, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, VK_ACCESS_TRANSFER_WRITE_BIT);
        try (VkStack s = stack.push()) {
            MemorySegment blit = s.calloc(VkImageBlit.SIZEOF);
            VkCommands.colorLayers(blit, VkImageBlit.srcSubresource);
            VkCommands.xyz(blit, VkImageBlit.srcOffsets + VkOffset3D.SIZEOF, srcW, srcH, 1);
            VkCommands.colorLayers(blit, VkImageBlit.dstSubresource);
            VkCommands.xyz(blit, VkImageBlit.dstOffsets, 0, dstTop, 0);
            VkCommands.xyz(blit, VkImageBlit.dstOffsets + VkOffset3D.SIZEOF, dstW, dstH, 1);
            vk.vkCmdBlitImage(cmd, srcTex.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    swapchainImage, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, blit.address(), VK_FILTER_NEAREST);
            if (band != null) { // 上の帯（窓の自前の枠の題の棒）は画素をそのまま写す
                MemorySegment region = VkFrame.bufferImageCopy(s, 0L, 0, 0, Math.min(band.width(), dstW), Math.min(band.height(), dstTop));
                putInt(region, VkBufferImageCopy.bufferRowLength, band.width());
                vk.vkCmdCopyBufferToImage(cmd, band.buffer(), swapchainImage, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, region.address());
            }
            if (capture != 0L) { // 試験: 出す画像をそのまま読む
                commands.barrier(cmd, swapchainImage, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                        VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_TRANSFER_READ_BIT);
                vk.vkCmdCopyImageToBuffer(cmd, swapchainImage, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, capture, 1,
                        VkFrame.bufferImageCopy(s, 0L, 0, 0, dstW, dstH).address());
            }
        }
        commands.barrier(cmd, srcTex.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK_ACCESS_TRANSFER_READ_BIT, VK_ACCESS_SHADER_READ_BIT);
        commands.barrier(cmd, swapchainImage, VK_IMAGE_ASPECT_COLOR_BIT,
                capture != 0L ? VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL : VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, VK_ACCESS_TRANSFER_WRITE_BIT, 0);
        submit(seg, cmd, waitSem, VK_PIPELINE_STAGE_TRANSFER_BIT, signalSem);
        srcTex.layout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL; // 出せたときだけ移る
        return seg;
    }

    /** 作ったばかりのテクスチャを使える配置へ移す（フレームの始めとパス・転送の前）。 */
    void flushPendingInits(long cmd) {
        while (!pendingInits.isEmpty()) {
            VkTexture t = pendingInits.poll();
            if (t.closed || t.layout != VK_IMAGE_LAYOUT_UNDEFINED) continue;
            if (t.format == TextureFormat.DEPTH24) {
                commands.barrier(cmd, t.image, VkCommands.depthAspectMask(t.vkFormat),
                        VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL,
                        VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT,
                        0, VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT);
                t.layout = VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL;
            } else if (t.samples > 1) {
                commands.barrier(cmd, t.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                        VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
                        0, VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT);
                t.layout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
            } else {
                commands.barrier(cmd, t.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                        VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, 0, VK_ACCESS_SHADER_READ_BIT);
                t.layout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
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
        if (completedSeq >= submitSeq && !inFrame) release.run();
        else retired.add(new Retired(inFrame ? submitSeq + 1 : submitSeq, release)); // 記録中のフレームも使うので、その提出の完了まで待つ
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
    VkMappedBuffer mapped(int bytes, int usage) {
        return live.own(VkMappedBuffer.create(ctx, stack, bytes, usage, 0));
    }

    private VkMappedBuffer uboArena(int bytes) {
        return live.own(VkMappedBuffer.create(ctx, stack, bytes, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT));
    }

    /** {@link #mapped} のバッファを、GPU が使い終えた後に壊す（{@code null} なら何もしない）。 */
    void retire(VkMappedBuffer b) {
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

    private static final class ExternalTexture implements GpuTexture {
        final long handle;
        final int w;
        final int h;

        ExternalTexture(long handle, int w, int h) {
            this.handle = handle;
            this.w = w;
            this.h = h;
        }

        @Override public int width() { return w; }
        @Override public int height() { return h; }
        @Override public TextureFormat format() { return TextureFormat.RGBA8; }
        @Override public void close() { /* 呼び出し元所有の外部ハンドルのため破棄しない */ }
    }

    /** パイプラインの記述と、それが使うシェーダー（実体は {@link VkPipelines} がデバイス破棄まで保持して共有する）。 */
    static final class PipelineImpl implements GpuPipeline {
        final PipelineDesc desc;
        final ShaderProgram shader;

        PipelineImpl(PipelineDesc desc, ShaderProgram shader) {
            this.desc = desc;
            this.shader = shader;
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

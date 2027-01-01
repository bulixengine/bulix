package io.github.bulixengine.vulkan.gpu_device;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;

import io.github.bulixengine.spi.gpu.GpuBindings;
import io.github.bulixengine.spi.gpu.GpuBuffer;
import io.github.bulixengine.spi.gpu.GpuPass;
import io.github.bulixengine.spi.gpu.GpuPipeline;
import io.github.bulixengine.spi.gpu.description.BufferUsage;
import io.github.bulixengine.spi.gpu.description.FilterMode;
import io.github.bulixengine.spi.gpu.description.ShaderProgram;
import io.github.bulixengine.vulkan.native_calls.VkFunctions;
import io.github.bulixengine.vulkan.native_calls.VkStack;
import java.nio.ByteBuffer;

/**
 * {@link VkFrame} の中の 1 つの描画パス（パイプラインと記述子を結び、鋏の矩形ごとに描く）。計画書 §3.8 BX-259 ⑤ で {@link VkDevice} の
 * 内側の型から分けた。
 */
final class VkPass implements GpuPass {
    private final VkDevice dev;
    private final VkFunctions vk;
    private final VkFrame frame;
    private final VkTexture colorTarget;
    private final VkTexture depthTarget;
    private final VkTexture[] boundTexturesScratch = new VkTexture[VkPipelines.MAX_TEXTURES];
    private final long[] boundSamplersScratch = new long[VkPipelines.MAX_TEXTURES];
    private final VkBuffer[] boundBuffersScratch = new VkBuffer[8];
    private boolean bound;
    private boolean done;
    /** 奥行きのずらし（どちらも 0 なら、ずらさないパイプラインを使う）。 */
    private float biasFactor, biasUnits;
    /** パスの鋏（BX-276。矩形が 2 つ以上なら描く命令を矩形ごとに繰り返す）。 */
    private final VkScissor scissor;

    VkPass(VkDevice dev, VkFrame frame, VkTexture colorTarget, VkTexture depthTarget, VkScissor scissor) {
        this.dev = dev;
        this.vk = dev.context().vk;
        this.frame = frame;
        this.colorTarget = colorTarget;
        this.depthTarget = depthTarget;
        this.scissor = scissor;
    }

    @Override
    public void depthBias(float factor, float units) {
        biasFactor = factor;
        biasUnits = units;
    }

    @Override
    public void bind(GpuPipeline pipeline, GpuBindings bindings) {
        if (done) throw new IllegalStateException("終えたパス");
        VkDevice.PipelineImpl pl = (VkDevice.PipelineImpl) pipeline;
        ShaderProgram sh = pl.program.shader;
        if (bindings.textures().length < sh.samplers().size()) throw new IllegalArgumentException("テクスチャが足りない: " + sh.id());
        if (bindings.records().length < sh.recordBuffers()) throw new IllegalArgumentException("記録列のバッファが足りない: " + sh.id());
        int activeUbo = sh.uniformBytes();
        if (activeUbo > 0 && (bindings.uniforms() == null || bindings.uniforms().remaining() < activeUbo)) {
            throw new IllegalArgumentException("定数が足りない: " + sh.id() + " は " + activeUbo + " バイト");
        }

        int seg = frame.seg;
        for (int i = 0; i < bindings.records().length; i++) {
            if (bindings.records()[i] instanceof VkBuffer b) b.flushSegment(seg);
        }

        int blockBytes = sh.uniformBlockBytes();
        int uboOffset = 0;
        VkMappedBuffer uboArena = dev.uboOf(seg);
        if (blockBytes > 0) {
            uboArena = dev.ensureUboCapacity(seg, blockBytes);
            uboOffset = dev.takeUboSlice(seg, blockBytes);
            ByteBuffer src = bindings.uniforms();
            uboArena.map.put(uboOffset, src, src.position(), activeUbo);
            for (int p = activeUbo; p < blockBytes; p++) uboArena.map.put(uboOffset + p, (byte) 0);
        }

        int nt = sh.samplers().size();
        for (int i = 0; i < nt; i++) {
            VkTexture tx = (VkTexture) bindings.textures()[i];
            boundTexturesScratch[i] = tx;
            boundSamplersScratch[i] = tx.filter == FilterMode.LINEAR ? dev.samplerLinear() : dev.samplerNearest();
        }
        int nb = sh.recordBuffers();
        for (int i = 0; i < nb; i++) boundBuffersScratch[i] = (VkBuffer) bindings.records()[i];

        VkPipelines pipelines = dev.pipelines();
        boolean biased = pl.desc.depthCompare() != null && (biasFactor != 0f || biasUnits != 0f);
        long vkPl = pipelines.graphicsPipeline(pl.program, pl.desc, colorTarget.vkFormat,
                depthTarget == null ? 0 : depthTarget.vkFormat, colorTarget.samples, biased);
        long plLayout = pl.program.pipelineLayout;
        long descSet = pipelines.descriptorSet(pl.program, seg, uboArena.buffer, blockBytes,
                boundTexturesScratch, boundSamplersScratch, boundBuffersScratch);

        vk.vkCmdBindPipeline(frame.cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, vkPl);
        if (biased) vk.vkCmdSetDepthBias(frame.cmd, biasUnits, 0f, biasFactor);
        try (VkStack s = dev.stack().push()) {
            long pSet = s.longAt(descSet);
            if (blockBytes > 0) {
                vk.vkCmdBindDescriptorSets(frame.cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, plLayout, 0, 1, pSet, 1, s.intAt(uboOffset));
            } else {
                vk.vkCmdBindDescriptorSets(frame.cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, plLayout, 0, 1, pSet, 0, 0L);
            }
        }
        this.bound = true;
    }

    @Override
    public void bindMesh(GpuBuffer vertices, GpuBuffer indices) {
        if (done) throw new IllegalStateException("終えたパス");
        if (!bound) throw new IllegalStateException("パイプラインを結んでいない");
        if (vertices.usage() != BufferUsage.VERTEX || indices.usage() != BufferUsage.INDEX) {
            throw new IllegalArgumentException("頂点・インデックスバッファの種別が違う");
        }
        VkBuffer vb = (VkBuffer) vertices;
        VkBuffer ib = (VkBuffer) indices;
        int seg = frame.seg;
        vb.flushSegment(seg);
        ib.flushSegment(seg);
        try (VkStack s = dev.stack().push()) {
            vk.vkCmdBindVertexBuffers(frame.cmd, 0, 1, s.longAt(vb.segs[seg].buffer), s.longAt(0L));
        }
        vk.vkCmdBindIndexBuffer(frame.cmd, ib.segs[seg].buffer, 0L, VK_INDEX_TYPE_UINT32);
    }

    @Override
    public void drawInstanced(int vertexCount, int instanceCount, int baseInstance) {
        if (done) throw new IllegalStateException("終えたパス");
        if (!bound) throw new IllegalStateException("パイプラインを結んでいない");
        if (vertexCount <= 0 || instanceCount <= 0) return;
        for (int k = 0, n = scissor.repeats(); k < n; k++) {
            scissor.apply(frame.cmd, k);
            vk.vkCmdDraw(frame.cmd, vertexCount, instanceCount, 0, baseInstance);
        }
    }

    @Override
    public void drawIndexedInstanced(int indexCount, long indexOffsetBytes, int instanceCount, int baseVertex, int baseInstance) {
        if (done) throw new IllegalStateException("終えたパス");
        if (!bound) throw new IllegalStateException("パイプラインを結んでいない");
        if (indexCount <= 0 || instanceCount <= 0) return;
        for (int k = 0, n = scissor.repeats(); k < n; k++) {
            scissor.apply(frame.cmd, k);
            vk.vkCmdDrawIndexed(frame.cmd, indexCount, instanceCount, (int) (indexOffsetBytes >>> 2), baseVertex, baseInstance);
        }
    }

    @Override
    public void end() {
        if (done) throw new IllegalStateException("終えたパス");
        done = true;
        frame.open = null;
        vk.vkCmdEndRenderPass(frame.cmd);
        dev.commands().barrier(frame.cmd, colorTarget.image, VK_IMAGE_ASPECT_COLOR_BIT,
                VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_TRANSFER_READ_BIT);
        colorTarget.layout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
    }
}

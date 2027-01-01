package io.github.bulixengine.vulkan.gpu_device;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putFloat;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putInt;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putLong;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putPtr;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import io.github.bulixengine.spi.gpu.description.VertexLayout;
import io.github.bulixengine.spi.gpu.description.RecordView;
import io.github.bulixengine.spi.gpu.description.ShaderProgram;
import io.github.bulixengine.spi.gpu.description.ViewFormat;
import io.github.bulixengine.vulkan.native_calls.VkFunctions;
import io.github.bulixengine.vulkan.native_calls.VkStack;
import io.github.bulixengine.vulkan.native_calls.VkStructs.*;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * {@link VkDevice} が描くのに使う物: プログラム（{@link VkProgram}。同じ組の装置で分け合う。BX-403）と、装置ごとのレンダーパス・記述子・サンプラー。
 * 構造体は {@link VkStack} に置く（計画書 §3.8 BX-259 ⑤ で LWJGL から FFM へ移した）。
 */
final class VkPipelines implements AutoCloseable {
    private static final int MAX_CACHED_SETS = 4096;
    /** 1 つのプログラムが読むテクスチャの数の上限（字形アトラスと、図形が貼る 8 枚の画像）。 */
    static final int MAX_TEXTURES = 9;

    record RenderPassKey(int colorFormat, int depthFormat, int samples, LoadOp loadOp) {}

    private static final class DescKey {
        String shaderId;
        int seg;
        int nTex;
        int nBuf;
        final long[] texIds = new long[MAX_TEXTURES];
        final long[] bufIds = new long[8];
        int hash;

        void set(String shaderId, int seg, long[] tIds, int nt, long[] bIds, int nb) {
            this.shaderId = shaderId;
            this.seg = seg;
            this.nTex = nt;
            this.nBuf = nb;
            System.arraycopy(tIds, 0, texIds, 0, nt);
            System.arraycopy(bIds, 0, bufIds, 0, nb);
            int h = shaderId.hashCode() * 31 + seg;
            for (int i = 0; i < nt; i++) h = h * 31 + Long.hashCode(texIds[i]);
            for (int i = 0; i < nb; i++) h = h * 31 + Long.hashCode(bufIds[i]);
            this.hash = h;
        }

        DescKey copy() {
            DescKey c = new DescKey();
            c.set(shaderId, seg, texIds, nTex, bufIds, nBuf);
            return c;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof DescKey o)) return false;
            if (hash != o.hash || seg != o.seg || nTex != o.nTex || nBuf != o.nBuf) return false;
            if (!shaderId.equals(o.shaderId)) return false;
            for (int i = 0; i < nTex; i++) if (texIds[i] != o.texIds[i]) return false;
            for (int i = 0; i < nBuf; i++) if (bufIds[i] != o.bufIds[i]) return false;
            return true;
        }
    }

    private final VkContext ctx;
    private final VkFunctions vk;
    private final VkStack stack;
    private final Consumer<Runnable> retire;
    private final OwnedResources mine = new OwnedResources();
    /** この装置の描く口が使うプログラム（装置を閉じるまで使い続ける: 出した命令が読む）。 */
    private final List<VkProgram> programs = new ArrayList<>();
    private final Map<RenderPassKey, Long> renderPasses = new HashMap<>();
    /** 使っている記述子の池（使い終わりを待つ古い組は {@link #mine} だけが持つ）。 */
    private OwnedResources descriptorPools = mine.own(new OwnedResources());
    private final Map<DescKey, Long> descriptorSets = new HashMap<>();
    private final DescKey probeKey = new DescKey();
    private final long[] scratchTexIds = new long[MAX_TEXTURES];
    private final long[] scratchBufIds = new long[8];

    private long activePool;

    /** @param retire GPU が使い終わってから壊す口（{@link VkDevice#retire}） */
    VkPipelines(VkContext ctx, VkStack stack, Consumer<Runnable> retire) {
        this.retire = retire;
        this.ctx = ctx;
        this.vk = ctx.vk;
        this.stack = stack;
    }

    long sampler(int vkFilter) {
        try (VkStack s = stack.push()) {
            MemorySegment ci = s.calloc(VkSamplerCreateInfo.SIZEOF);
            putInt(ci, VkSamplerCreateInfo.sType, VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO);
            putInt(ci, VkSamplerCreateInfo.magFilter, vkFilter);
            putInt(ci, VkSamplerCreateInfo.minFilter, vkFilter);
            putInt(ci, VkSamplerCreateInfo.mipmapMode, VK_SAMPLER_MIPMAP_MODE_LINEAR);
            putFloat(ci, VkSamplerCreateInfo.maxLod, 1000f); // 画像にある全ての段（1 段の画像では、いつもその段）
            putInt(ci, VkSamplerCreateInfo.addressModeU, VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE);
            putInt(ci, VkSamplerCreateInfo.addressModeV, VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE);
            putInt(ci, VkSamplerCreateInfo.addressModeW, VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE);
            putFloat(ci, VkSamplerCreateInfo.maxAnisotropy, 1.0f);
            return VkNames.create(stack, mine, "vkCreateSampler", p -> vk.vkCreateSampler(ctx.device, ci.address(), 0L, p),
                    h -> vk.vkDestroySampler(ctx.device, h, 0L));
        }
    }

    long renderPass(int colorFormat, int depthFormat, int samples, LoadOp loadOp) {
        RenderPassKey key = new RenderPassKey(colorFormat, depthFormat, samples, loadOp);
        Long existing = renderPasses.get(key);
        if (existing != null) return existing;

        boolean hasDepth = depthFormat != 0;
        int vkSamples = sampleCountFlag(samples);
        int vkLoadOp = loadOp == LoadOp.CLEAR ? VK_ATTACHMENT_LOAD_OP_CLEAR : VK_ATTACHMENT_LOAD_OP_LOAD;
        try (VkStack s = stack.push()) {
            MemorySegment atts = s.calloc(VkAttachmentDescription.SIZEOF, hasDepth ? 2 : 1);
            attachment(atts, 0, colorFormat, vkSamples, vkLoadOp, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
            MemorySegment colorRef = s.calloc(VkAttachmentReference.SIZEOF);
            putInt(colorRef, VkAttachmentReference.attachment, 0);
            putInt(colorRef, VkAttachmentReference.layout, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
            MemorySegment depthRef = null;
            if (hasDepth) {
                attachment(atts, VkAttachmentDescription.SIZEOF, depthFormat, vkSamples, vkLoadOp, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
                depthRef = s.calloc(VkAttachmentReference.SIZEOF);
                putInt(depthRef, VkAttachmentReference.attachment, 1);
                putInt(depthRef, VkAttachmentReference.layout, VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
            }
            MemorySegment subpass = s.calloc(VkSubpassDescription.SIZEOF);
            putInt(subpass, VkSubpassDescription.pipelineBindPoint, VK_PIPELINE_BIND_POINT_GRAPHICS);
            putInt(subpass, VkSubpassDescription.colorAttachmentCount, 1);
            putPtr(subpass, VkSubpassDescription.pColorAttachments, colorRef);
            putPtr(subpass, VkSubpassDescription.pDepthStencilAttachment, depthRef);

            int depthStages = hasDepth ? VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT : 0;
            MemorySegment dep = s.calloc(VkSubpassDependency.SIZEOF);
            putInt(dep, VkSubpassDependency.srcSubpass, VK_SUBPASS_EXTERNAL);
            putInt(dep, VkSubpassDependency.dstSubpass, 0);
            putInt(dep, VkSubpassDependency.srcStageMask, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | depthStages);
            putInt(dep, VkSubpassDependency.dstStageMask, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | depthStages);
            putInt(dep, VkSubpassDependency.dstAccessMask, VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT
                    | (hasDepth ? VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT : 0));

            MemorySegment rpCi = s.calloc(VkRenderPassCreateInfo.SIZEOF);
            putInt(rpCi, VkRenderPassCreateInfo.sType, VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO);
            putInt(rpCi, VkRenderPassCreateInfo.attachmentCount, hasDepth ? 2 : 1);
            putPtr(rpCi, VkRenderPassCreateInfo.pAttachments, atts);
            putInt(rpCi, VkRenderPassCreateInfo.subpassCount, 1);
            putPtr(rpCi, VkRenderPassCreateInfo.pSubpasses, subpass);
            putInt(rpCi, VkRenderPassCreateInfo.dependencyCount, 1);
            putPtr(rpCi, VkRenderPassCreateInfo.pDependencies, dep);
            long rp = VkNames.create(stack, mine, "vkCreateRenderPass", p -> vk.vkCreateRenderPass(ctx.device, rpCi.address(), 0L, p),
                    h -> vk.vkDestroyRenderPass(ctx.device, h, 0L));
            renderPasses.put(key, rp);
            return rp;
        }
    }

    private static void attachment(MemorySegment atts, long at, int format, int samples, int loadOp, int layout) {
        putInt(atts, at + VkAttachmentDescription.format, format);
        putInt(atts, at + VkAttachmentDescription.samples, samples);
        putInt(atts, at + VkAttachmentDescription.loadOp, loadOp);
        putInt(atts, at + VkAttachmentDescription.storeOp, VK_ATTACHMENT_STORE_OP_STORE);
        putInt(atts, at + VkAttachmentDescription.stencilLoadOp, VK_ATTACHMENT_LOAD_OP_DONT_CARE);
        putInt(atts, at + VkAttachmentDescription.stencilStoreOp, VK_ATTACHMENT_STORE_OP_DONT_CARE);
        putInt(atts, at + VkAttachmentDescription.initialLayout, layout);
        putInt(atts, at + VkAttachmentDescription.finalLayout, layout);
    }

    /** この装置が使っている、{@code shader} と頂点の並び {@code layout} のプログラム（無ければ null）。 */
    @Nullable
    private VkProgram programOf(ShaderProgram shader, VertexLayout layout) {
        for (VkProgram p : programs) if (p.shader.equals(shader) && p.layout.equals(layout)) return p;
        return null;
    }

    /** {@code shader} と頂点の並び {@code layout} のプログラム（この装置が使っていなければ組み立てる）。 */
    VkProgram program(ShaderProgram shader, VertexLayout layout) {
        VkProgram p = programOf(shader, layout);
        return p != null ? p : using(new VkProgram(ctx, stack, shader, layout));
    }

    /** 同じ組の別の装置が使っている {@code of} を、この装置でも使う。 */
    VkProgram share(VkProgram of) {
        VkProgram p = programOf(of.shader, of.layout);
        if (p != null) return p;
        of.share();
        return using(of);
    }

    private VkProgram using(VkProgram p) {
        mine.own(() -> p.release(ctx));
        programs.add(p);
        return p;
    }

    /** {@code desc} の描き方で、これらの形式の描画先へ描くパイプライン（最初に使うときに組み立てる。同じ組の装置で分け合う）。 */
    long graphicsPipeline(VkProgram program, PipelineDesc desc, int colorFormat, int depthFormat, int samples, boolean biased) {
        long found = program.pipeline(desc, colorFormat, depthFormat, samples, biased);
        return found != 0L ? found : program.build(ctx, stack, desc, colorFormat, depthFormat, samples, biased, renderPass(colorFormat, depthFormat, samples, LoadOp.LOAD));
    }

    long descriptorSet(VkProgram program, int seg, long uboBuffer, int uboBlockBytes,
                       VkTexture[] textures, long[] samps, VkBuffer[] records) {
        ShaderProgram shader = program.shader;
        int nt = shader.samplers().size();
        int nb = shader.recordBuffers();
        for (int i = 0; i < nt; i++) scratchTexIds[i] = textures[i].uid;
        for (int i = 0; i < nb; i++) scratchBufIds[i] = records[i].uid;
        probeKey.set(shader.id(), seg, scratchTexIds, nt, scratchBufIds, nb);
        Long cached = descriptorSets.get(probeKey);
        if (cached != null) return cached;

        if (descriptorSets.size() >= MAX_CACHED_SETS) invalidateCache();

        long set = allocateSet(program.setLayout);
        try (VkStack s = stack.push()) {
            boolean hasUbo = uboBlockBytes > 0;
            int writeCount = (hasUbo ? 1 : 0) + nt + shader.records().size();
            MemorySegment writes = s.calloc(VkWriteDescriptorSet.SIZEOF, writeCount);
            int wi = 0;
            if (hasUbo) {
                MemorySegment bi = s.calloc(VkDescriptorBufferInfo.SIZEOF);
                putLong(bi, VkDescriptorBufferInfo.buffer, uboBuffer);
                putLong(bi, VkDescriptorBufferInfo.range, uboBlockBytes);
                long at = write(writes, wi++, set, 0, VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC);
                putPtr(writes, at + VkWriteDescriptorSet.pBufferInfo, bi);
            }
            for (int i = 0; i < nt; i++) {
                MemorySegment ii = s.calloc(VkDescriptorImageInfo.SIZEOF);
                putLong(ii, VkDescriptorImageInfo.sampler, samps[i]);
                putLong(ii, VkDescriptorImageInfo.imageView, textures[i].imageView);
                putInt(ii, VkDescriptorImageInfo.imageLayout, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
                long at = write(writes, wi++, set, shader.firstTextureUnit() + i, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER);
                putPtr(writes, at + VkWriteDescriptorSet.pImageInfo, ii);
            }
            for (RecordView rv : shader.records()) {
                long view = records[rv.bufferIndex()].bufferView(rv.format(), seg);
                long at = write(writes, wi++, set, rv.unit(), VK_DESCRIPTOR_TYPE_UNIFORM_TEXEL_BUFFER);
                putPtr(writes, at + VkWriteDescriptorSet.pTexelBufferView, s.longs(view));
            }
            vk.vkUpdateDescriptorSets(ctx.device, writeCount, writes.address(), 0, 0L);
        }
        descriptorSets.put(probeKey.copy(), set);
        return set;
    }

    /** {@code i} 番目の {@code VkWriteDescriptorSet} の共通の欄を書き、その位置を返す。 */
    private static long write(MemorySegment writes, int i, long set, int binding, int type) {
        long at = i * VkWriteDescriptorSet.SIZEOF;
        putInt(writes, at + VkWriteDescriptorSet.sType, VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET);
        putLong(writes, at + VkWriteDescriptorSet.dstSet, set);
        putInt(writes, at + VkWriteDescriptorSet.dstBinding, binding);
        putInt(writes, at + VkWriteDescriptorSet.descriptorCount, 1);
        putInt(writes, at + VkWriteDescriptorSet.descriptorType, type);
        return at;
    }

    /** 覚えた記述子を全て忘れる。記録中・実行中のフレームが結んでいるので、池はその場で空にせず、使い終わってから壊す。 */
    void invalidateCache() {
        descriptorSets.clear();
        OwnedResources old = descriptorPools;
        descriptorPools = mine.own(new OwnedResources());
        activePool = 0L;
        retire.accept(() -> mine.release(old));
    }

    private long allocateSet(long setLayout) {
        if (activePool == 0L) activePool = createPool();
        try (VkStack s = stack.push()) {
            MemorySegment ai = s.calloc(VkDescriptorSetAllocateInfo.SIZEOF);
            putInt(ai, VkDescriptorSetAllocateInfo.sType, VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO);
            putLong(ai, VkDescriptorSetAllocateInfo.descriptorPool, activePool);
            putInt(ai, VkDescriptorSetAllocateInfo.descriptorSetCount, 1);
            putPtr(ai, VkDescriptorSetAllocateInfo.pSetLayouts, s.longs(setLayout));
            MemorySegment pSet = s.calloc(8);
            int err = vk.vkAllocateDescriptorSets(ctx.device, ai.address(), pSet.address());
            if (err == VK_ERROR_FRAGMENTED_POOL || err == VK_ERROR_OUT_OF_POOL_MEMORY) {
                activePool = createPool();
                putLong(ai, VkDescriptorSetAllocateInfo.descriptorPool, activePool);
                err = vk.vkAllocateDescriptorSets(ctx.device, ai.address(), pSet.address());
            }
            VkContext.vkCheck(err, "vkAllocateDescriptorSets");
            return pSet.get(JAVA_LONG, 0);
        }
    }

    private long createPool() {
        try (VkStack s = stack.push()) {
            MemorySegment sizes = s.calloc(VkDescriptorPoolSize.SIZEOF, 3);
            poolSize(sizes, 0, VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC, 512);
            poolSize(sizes, 1, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 512 * MAX_TEXTURES);
            poolSize(sizes, 2, VK_DESCRIPTOR_TYPE_UNIFORM_TEXEL_BUFFER, 4096);
            MemorySegment ci = s.calloc(VkDescriptorPoolCreateInfo.SIZEOF);
            putInt(ci, VkDescriptorPoolCreateInfo.sType, VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO);
            putInt(ci, VkDescriptorPoolCreateInfo.maxSets, 512);
            putInt(ci, VkDescriptorPoolCreateInfo.poolSizeCount, 3);
            putPtr(ci, VkDescriptorPoolCreateInfo.pPoolSizes, sizes);
            return VkNames.create(stack, descriptorPools, "vkCreateDescriptorPool", p -> vk.vkCreateDescriptorPool(ctx.device, ci.address(), 0L, p),
                    h -> vk.vkDestroyDescriptorPool(ctx.device, h, 0L));
        }
    }

    private static void poolSize(MemorySegment sizes, int i, int type, int count) {
        putInt(sizes, i * VkDescriptorPoolSize.SIZEOF + VkDescriptorPoolSize.type, type);
        putInt(sizes, i * VkDescriptorPoolSize.SIZEOF + VkDescriptorPoolSize.descriptorCount, count);
    }

    static int vkFormat(TextureFormat fmt, int depthFormat) {
        return switch (fmt) {
            case RGBA8 -> VK_FORMAT_R8G8B8A8_UNORM;
            case RGBA8_SRGB -> VK_FORMAT_R8G8B8A8_SRGB;
            case R8 -> VK_FORMAT_R8_UNORM;
            case RGBA16F -> VK_FORMAT_R16G16B16A16_SFLOAT;
            case DEPTH24 -> depthFormat;
        };
    }

    static int viewFormat(ViewFormat fmt) {
        return switch (fmt) {
            case FLOAT32 -> VK_FORMAT_R32_SFLOAT;
            case INT32 -> VK_FORMAT_R32_SINT;
            case HALF16 -> VK_FORMAT_R16_SFLOAT;
            case RGBA_FLOAT32 -> VK_FORMAT_R32G32B32A32_SFLOAT;
            case RGBA_INT32 -> VK_FORMAT_R32G32B32A32_SINT;
        };
    }

    static int sampleCountFlag(int samples) {
        if (samples <= 1) return VK_SAMPLE_COUNT_1_BIT;
        if (samples <= 2) return VK_SAMPLE_COUNT_2_BIT;
        if (samples <= 4) return VK_SAMPLE_COUNT_4_BIT;
        if (samples <= 8) return VK_SAMPLE_COUNT_8_BIT;
        return VK_SAMPLE_COUNT_1_BIT;
    }

    @Override
    public void close() {
        mine.close();
    }
}

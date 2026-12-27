package io.github.bulixengine.vulkan;

import static io.github.bulixengine.vulkan.VkConst.*;
import static io.github.bulixengine.vulkan.VkStack.putFloat;
import static io.github.bulixengine.vulkan.VkStack.putInt;
import static io.github.bulixengine.vulkan.VkStack.putLong;
import static io.github.bulixengine.vulkan.VkStack.putPtr;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.BlendOp;
import io.github.bulixengine.platform.gpu.CullMode;
import io.github.bulixengine.platform.gpu.LoadOp;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.platform.gpu.TextureFormat;
import io.github.bulixengine.platform.gpu.VertexAttr;
import io.github.bulixengine.platform.gpu.VertexFormat;
import io.github.bulixengine.platform.gpu.VertexLayout;
import io.github.bulixengine.platform.gpu.RecordView;
import io.github.bulixengine.platform.gpu.ShaderProgram;
import io.github.bulixengine.platform.gpu.ViewFormat;
import io.github.bulixengine.vulkan.VkStructs.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * {@link VkDevice} 向けの SPIR-V モジュール・ディスクリプタセットレイアウト/プール・レンダーパス・グラフィックスパイプライン管理。
 * 構造体は {@link VkStack} に置く（計画書 §3.8 M6c ⑤ で LWJGL から FFM へ移した）。
 */
final class VkPipelines implements AutoCloseable {
    private static final int MAX_CACHED_SETS = 4096;
    /** 1 つのプログラムが読むテクスチャの数の上限（字形アトラスと、図形が貼る 8 枚の画像）。 */
    static final int MAX_TEXTURES = 9;

    record RenderPassKey(int colorFormat, int depthFormat, int samples, LoadOp loadOp) {}

    /** パイプラインの鍵。描く命令ごとに引くので、引くときは 1 つ（{@link #probePipeline}）を使い回し、足すときだけ写す。 */
    private static final class PipelineKey {
        PipelineDesc desc;
        int colorFormat, depthFormat, samples;
        boolean biased;

        PipelineKey set(PipelineDesc desc, int colorFormat, int depthFormat, int samples, boolean biased) {
            this.desc = desc;
            this.colorFormat = colorFormat;
            this.depthFormat = depthFormat;
            this.samples = samples;
            this.biased = biased;
            return this;
        }

        @Override
        public int hashCode() {
            return (((desc.hashCode() * 31 + colorFormat) * 31 + depthFormat) * 31 + samples) * 31 + (biased ? 1 : 0);
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof PipelineKey o && colorFormat == o.colorFormat && depthFormat == o.depthFormat && samples == o.samples
                    && biased == o.biased && desc.equals(o.desc);
        }
    }

    private record ShaderLayout(long setLayout, long pipelineLayout, long vertModule, long fragModule) {}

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
    private final Map<String, ShaderLayout> shaderLayouts = new HashMap<>();
    private final Map<RenderPassKey, Long> renderPasses = new HashMap<>();
    private final Map<PipelineKey, Long> pipelines = new HashMap<>();
    /** 使っている記述子の池（使い終わりを待つ古い組は {@link #mine} だけが持つ）。 */
    private OwnedResources descriptorPools = mine.own(new OwnedResources());
    private final Map<DescKey, Long> descriptorSets = new HashMap<>();
    private final DescKey probeKey = new DescKey();
    private final PipelineKey probePipeline = new PipelineKey();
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

    long pipelineLayout(ShaderProgram shader) {
        return getOrCreateShaderLayout(shader).pipelineLayout();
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

    long graphicsPipeline(PipelineDesc desc, ShaderProgram shader, int colorFormat, int depthFormat, int samples, boolean biased) {
        Long existing = pipelines.get(probePipeline.set(desc, colorFormat, depthFormat, samples, biased));
        if (existing != null) return existing;

        ShaderLayout sl = getOrCreateShaderLayout(shader);
        long compatRp = renderPass(colorFormat, depthFormat, samples, LoadOp.LOAD);
        try (VkStack s = stack.push()) {
            MemorySegment main = s.utf8("main");
            MemorySegment stages = s.calloc(VkPipelineShaderStageCreateInfo.SIZEOF, 2);
            stage(stages, 0, VK_SHADER_STAGE_VERTEX_BIT, sl.vertModule(), main);
            stage(stages, VkPipelineShaderStageCreateInfo.SIZEOF, VK_SHADER_STAGE_FRAGMENT_BIT, sl.fragModule(), main);

            VertexLayout vl = desc.vertexLayout();
            VertexAttr[] attrs = vl.attrs();
            MemorySegment vertexInput = s.calloc(VkPipelineVertexInputStateCreateInfo.SIZEOF);
            putInt(vertexInput, VkPipelineVertexInputStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO);
            if (attrs.length > 0) {
                MemorySegment binding = s.calloc(VkVertexInputBindingDescription.SIZEOF);
                putInt(binding, VkVertexInputBindingDescription.stride, vl.strideBytes());
                putInt(binding, VkVertexInputBindingDescription.inputRate, VK_VERTEX_INPUT_RATE_VERTEX);
                MemorySegment attrDescs = s.calloc(VkVertexInputAttributeDescription.SIZEOF, attrs.length);
                for (int i = 0; i < attrs.length; i++) {
                    long at = i * VkVertexInputAttributeDescription.SIZEOF;
                    putInt(attrDescs, at + VkVertexInputAttributeDescription.location, attrs[i].location());
                    putInt(attrDescs, at + VkVertexInputAttributeDescription.format, vertexAttrFormat(attrs[i]));
                    putInt(attrDescs, at + VkVertexInputAttributeDescription.offset, attrs[i].offsetBytes());
                }
                putInt(vertexInput, VkPipelineVertexInputStateCreateInfo.vertexBindingDescriptionCount, 1);
                putPtr(vertexInput, VkPipelineVertexInputStateCreateInfo.pVertexBindingDescriptions, binding);
                putInt(vertexInput, VkPipelineVertexInputStateCreateInfo.vertexAttributeDescriptionCount, attrs.length);
                putPtr(vertexInput, VkPipelineVertexInputStateCreateInfo.pVertexAttributeDescriptions, attrDescs);
            }

            MemorySegment inputAsm = s.calloc(VkPipelineInputAssemblyStateCreateInfo.SIZEOF);
            putInt(inputAsm, VkPipelineInputAssemblyStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO);
            putInt(inputAsm, VkPipelineInputAssemblyStateCreateInfo.topology,
                    attrs.length == 0 ? VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP : VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST);

            MemorySegment viewportState = s.calloc(VkPipelineViewportStateCreateInfo.SIZEOF);
            putInt(viewportState, VkPipelineViewportStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO);
            putInt(viewportState, VkPipelineViewportStateCreateInfo.viewportCount, 1);
            putInt(viewportState, VkPipelineViewportStateCreateInfo.scissorCount, 1);

            MemorySegment raster = s.calloc(VkPipelineRasterizationStateCreateInfo.SIZEOF);
            putInt(raster, VkPipelineRasterizationStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO);
            putInt(raster, VkPipelineRasterizationStateCreateInfo.polygonMode, VK_POLYGON_MODE_FILL);
            putFloat(raster, VkPipelineRasterizationStateCreateInfo.lineWidth, 1.0f);
            putInt(raster, VkPipelineRasterizationStateCreateInfo.cullMode,
                    desc.cullMode() == CullMode.BACK ? VK_CULL_MODE_BACK_BIT : VK_CULL_MODE_NONE);
            putInt(raster, VkPipelineRasterizationStateCreateInfo.frontFace, VK_FRONT_FACE_COUNTER_CLOCKWISE);
            putInt(raster, VkPipelineRasterizationStateCreateInfo.depthBiasEnable, biased ? VK_TRUE : VK_FALSE);

            MemorySegment msaa = s.calloc(VkPipelineMultisampleStateCreateInfo.SIZEOF);
            putInt(msaa, VkPipelineMultisampleStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO);
            putInt(msaa, VkPipelineMultisampleStateCreateInfo.rasterizationSamples, sampleCountFlag(samples));

            MemorySegment depth = s.calloc(VkPipelineDepthStencilStateCreateInfo.SIZEOF);
            putInt(depth, VkPipelineDepthStencilStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO);
            putInt(depth, VkPipelineDepthStencilStateCreateInfo.depthTestEnable, desc.depthCompare() != null && depthFormat != 0 ? VK_TRUE : VK_FALSE);
            putInt(depth, VkPipelineDepthStencilStateCreateInfo.depthWriteEnable, desc.depthWrite() && depthFormat != 0 ? VK_TRUE : VK_FALSE);
            putInt(depth, VkPipelineDepthStencilStateCreateInfo.depthCompareOp,
                    VK_COMPARE_OP_NEVER + (desc.depthCompare() == null ? 0 : desc.depthCompare().ordinal())); // 並びは同じ

            MemorySegment blendAtt = s.calloc(VkPipelineColorBlendAttachmentState.SIZEOF);
            BlendOp blend = desc.blend();
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.colorWriteMask, !desc.colorWrite() ? 0
                    : VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT | VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.blendEnable, blend != BlendOp.NONE ? VK_TRUE : VK_FALSE);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.srcColorBlendFactor, blend == BlendOp.MULTIPLY ? VK_BLEND_FACTOR_DST_COLOR : VK_BLEND_FACTOR_ONE);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.dstColorBlendFactor, blend == BlendOp.ADDITIVE ? VK_BLEND_FACTOR_ONE : VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.colorBlendOp, VK_BLEND_OP_ADD);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.srcAlphaBlendFactor, blend == BlendOp.MULTIPLY ? VK_BLEND_FACTOR_ZERO : VK_BLEND_FACTOR_ONE);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.dstAlphaBlendFactor, blend == BlendOp.MULTIPLY ? VK_BLEND_FACTOR_ONE : VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.alphaBlendOp, VK_BLEND_OP_ADD);
            MemorySegment colorBlend = s.calloc(VkPipelineColorBlendStateCreateInfo.SIZEOF);
            putInt(colorBlend, VkPipelineColorBlendStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO);
            putInt(colorBlend, VkPipelineColorBlendStateCreateInfo.attachmentCount, 1);
            putPtr(colorBlend, VkPipelineColorBlendStateCreateInfo.pAttachments, blendAtt);

            MemorySegment dynamicState = s.calloc(VkPipelineDynamicStateCreateInfo.SIZEOF);
            putInt(dynamicState, VkPipelineDynamicStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO);
            putInt(dynamicState, VkPipelineDynamicStateCreateInfo.dynamicStateCount, biased ? 3 : 2);
            putPtr(dynamicState, VkPipelineDynamicStateCreateInfo.pDynamicStates,
                    s.ints(VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR, VK_DYNAMIC_STATE_DEPTH_BIAS));

            MemorySegment gp = s.calloc(VkGraphicsPipelineCreateInfo.SIZEOF);
            putInt(gp, VkGraphicsPipelineCreateInfo.sType, VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO);
            putInt(gp, VkGraphicsPipelineCreateInfo.stageCount, 2);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pStages, stages);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pVertexInputState, vertexInput);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pInputAssemblyState, inputAsm);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pViewportState, viewportState);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pRasterizationState, raster);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pMultisampleState, msaa);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pDepthStencilState, depth);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pColorBlendState, colorBlend);
            putPtr(gp, VkGraphicsPipelineCreateInfo.pDynamicState, dynamicState);
            putLong(gp, VkGraphicsPipelineCreateInfo.layout, sl.pipelineLayout());
            putLong(gp, VkGraphicsPipelineCreateInfo.renderPass, compatRp);
            long pl = VkNames.create(stack, mine, "vkCreateGraphicsPipelines", p -> vk.vkCreateGraphicsPipelines(ctx.device, 0L, 1, gp.address(), 0L, p),
                    h -> vk.vkDestroyPipeline(ctx.device, h, 0L));
            pipelines.put(new PipelineKey().set(desc, colorFormat, depthFormat, samples, biased), pl);
            return pl;
        }
    }

    private static void stage(MemorySegment stages, long at, int stage, long module, MemorySegment name) {
        putInt(stages, at + VkPipelineShaderStageCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO);
        putInt(stages, at + VkPipelineShaderStageCreateInfo.stage, stage);
        putLong(stages, at + VkPipelineShaderStageCreateInfo.module, module);
        putPtr(stages, at + VkPipelineShaderStageCreateInfo.pName, name);
    }

    long descriptorSet(ShaderProgram shader, int seg, long uboBuffer, int uboBlockBytes,
                       VkTexture[] textures, long[] samps, VkBuffer[] records) {
        int nt = shader.samplers().size();
        int nb = shader.recordBuffers();
        for (int i = 0; i < nt; i++) scratchTexIds[i] = textures[i].uid;
        for (int i = 0; i < nb; i++) scratchBufIds[i] = records[i].uid;
        probeKey.set(shader.id(), seg, scratchTexIds, nt, scratchBufIds, nb);
        Long cached = descriptorSets.get(probeKey);
        if (cached != null) return cached;

        if (descriptorSets.size() >= MAX_CACHED_SETS) invalidateCache();

        ShaderLayout sl = getOrCreateShaderLayout(shader);
        long set = allocateSet(sl.setLayout());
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

    private ShaderLayout getOrCreateShaderLayout(ShaderProgram shader) {
        ShaderLayout sl = shaderLayouts.get(shader.id());
        if (sl != null) return sl;
        OwnedResources parts = mine.own(new OwnedResources()); // 4 つそろわなければ残さない
        try (VkStack s = stack.push()) {
            boolean hasUbo = shader.uniformBlockBytes() > 0;
            int nt = shader.samplers().size();
            int nBindings = (hasUbo ? 1 : 0) + nt + shader.records().size();
            MemorySegment bindings = s.calloc(VkDescriptorSetLayoutBinding.SIZEOF, nBindings);
            int bi = 0;
            int both = VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT;
            if (hasUbo) layoutBinding(bindings, bi++, 0, VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER_DYNAMIC, both);
            for (int i = 0; i < nt; i++) {
                layoutBinding(bindings, bi++, shader.firstTextureUnit() + i, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, VK_SHADER_STAGE_FRAGMENT_BIT);
            }
            for (RecordView rv : shader.records()) layoutBinding(bindings, bi++, rv.unit(), VK_DESCRIPTOR_TYPE_UNIFORM_TEXEL_BUFFER, both);

            MemorySegment dslCi = s.calloc(VkDescriptorSetLayoutCreateInfo.SIZEOF);
            putInt(dslCi, VkDescriptorSetLayoutCreateInfo.sType, VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO);
            putInt(dslCi, VkDescriptorSetLayoutCreateInfo.bindingCount, nBindings);
            putPtr(dslCi, VkDescriptorSetLayoutCreateInfo.pBindings, bindings);
            long dsl = VkNames.create(stack, parts, "vkCreateDescriptorSetLayout", p -> vk.vkCreateDescriptorSetLayout(ctx.device, dslCi.address(), 0L, p),
                    h -> vk.vkDestroyDescriptorSetLayout(ctx.device, h, 0L));

            MemorySegment plCi = s.calloc(VkPipelineLayoutCreateInfo.SIZEOF);
            putInt(plCi, VkPipelineLayoutCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO);
            putInt(plCi, VkPipelineLayoutCreateInfo.setLayoutCount, 1);
            putPtr(plCi, VkPipelineLayoutCreateInfo.pSetLayouts, s.longs(dsl));
            long pl = VkNames.create(stack, parts, "vkCreatePipelineLayout", p -> vk.vkCreatePipelineLayout(ctx.device, plCi.address(), 0L, p),
                    h -> vk.vkDestroyPipelineLayout(ctx.device, h, 0L));

            sl = new ShaderLayout(dsl, pl, loadShaderModule(parts, shader, "vert"), loadShaderModule(parts, shader, "frag"));
            shaderLayouts.put(shader.id(), sl);
            return sl;
        } catch (RuntimeException | Error e) {
            OwnedResources undo = new OwnedResources();
            undo.own(() -> mine.release(parts));
            undo.closeAfter(e);
            throw e;
        }
    }

    private static void layoutBinding(MemorySegment bindings, int i, int binding, int type, int stages) {
        long at = i * VkDescriptorSetLayoutBinding.SIZEOF;
        putInt(bindings, at + VkDescriptorSetLayoutBinding.binding, binding);
        putInt(bindings, at + VkDescriptorSetLayoutBinding.descriptorType, type);
        putInt(bindings, at + VkDescriptorSetLayoutBinding.descriptorCount, 1);
        putInt(bindings, at + VkDescriptorSetLayoutBinding.stageFlags, stages);
    }

    private long loadShaderModule(OwnedResources owner, ShaderProgram shader, String stage) {
        byte[] bytes = shader.spirv(stage);
        try (Arena a = Arena.ofConfined(); VkStack s = stack.push()) {
            MemorySegment code = a.allocate(bytes.length, 4);
            MemorySegment.copy(bytes, 0, code, JAVA_BYTE, 0, bytes.length);
            MemorySegment ci = s.calloc(VkShaderModuleCreateInfo.SIZEOF);
            putInt(ci, VkShaderModuleCreateInfo.sType, VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO);
            putLong(ci, VkShaderModuleCreateInfo.codeSize, bytes.length);
            putPtr(ci, VkShaderModuleCreateInfo.pCode, code);
            return VkNames.create(stack, owner, "vkCreateShaderModule", p -> vk.vkCreateShaderModule(ctx.device, ci.address(), 0L, p),
                    h -> vk.vkDestroyShaderModule(ctx.device, h, 0L));
        }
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

    private static int vertexAttrFormat(VertexAttr attr) {
        if (attr.format() == VertexFormat.UNORM8) return attr.components() == 2 ? VK_FORMAT_R8G8_UNORM : VK_FORMAT_R8G8B8A8_UNORM;
        return switch (attr.components()) {
            case 1 -> VK_FORMAT_R32_SFLOAT;
            case 2 -> VK_FORMAT_R32G32_SFLOAT;
            case 3 -> VK_FORMAT_R32G32B32_SFLOAT;
            case 4 -> VK_FORMAT_R32G32B32A32_SFLOAT;
            default -> throw new IllegalArgumentException("components: " + attr.components());
        };
    }

    @Override
    public void close() {
        mine.close();
    }
}

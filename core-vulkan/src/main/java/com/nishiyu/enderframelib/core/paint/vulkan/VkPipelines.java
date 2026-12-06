package com.nishiyu.enderframelib.core.paint.vulkan;

import static com.nishiyu.enderframelib.core.paint.vulkan.VkConst.*;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.putFloat;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.putInt;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.putLong;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.putPtr;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import com.nishiyu.enderframelib.core.kernel.gpu.rhi.CullMode;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.LoadOp;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.PipelineDesc;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.TextureFormat;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.VertexAttr;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.VertexLayout;
import com.nishiyu.enderframelib.core.kernel.gpu.shader.RecordView;
import com.nishiyu.enderframelib.core.kernel.gpu.shader.ShaderProgram;
import com.nishiyu.enderframelib.core.kernel.gpu.shader.ViewFormat;
import com.nishiyu.enderframelib.core.paint.vulkan.VkStructs.*;
import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link VkDevice} 向けの SPIR-V モジュール・ディスクリプタセットレイアウト/プール・レンダーパス・グラフィックスパイプライン管理。
 * 構造体は {@link VkStack} に置く（計画書 §3.8 M6c ⑤ で LWJGL から FFM へ移した）。
 */
final class VkPipelines implements AutoCloseable {
    private static final String SPIRV_DIR = "com/nishiyu/enderframelib/core/kernel/gpu/shader/spirv/";
    private static final int MAX_CACHED_SETS = 4096;

    record RenderPassKey(int colorFormat, int depthFormat, int samples, LoadOp loadOp) {}
    record PipelineKey(PipelineDesc desc, int colorFormat, int depthFormat, int samples) {}

    private record ShaderLayout(long setLayout, long pipelineLayout, long vertModule, long fragModule) {}

    private static final class DescKey {
        String shaderId;
        int seg;
        int nTex;
        int nBuf;
        final long[] texIds = new long[4];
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
    private final Map<String, ShaderLayout> shaderLayouts = new HashMap<>();
    private final Map<RenderPassKey, Long> renderPasses = new HashMap<>();
    private final Map<PipelineKey, Long> pipelines = new HashMap<>();
    private final List<Long> descriptorPools = new ArrayList<>();
    private final Map<DescKey, Long> descriptorSets = new HashMap<>();
    private final DescKey probeKey = new DescKey();
    private final long[] scratchTexIds = new long[4];
    private final long[] scratchBufIds = new long[8];
    private final List<Long> samplers = new ArrayList<>();

    private long activePool;
    private boolean closed;

    VkPipelines(VkContext ctx, VkStack stack) {
        this.ctx = ctx;
        this.vk = ctx.vk;
        this.stack = stack;
    }

    void trackSampler(long sampler) {
        samplers.add(sampler);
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
            long rp = create(s, p -> vk.vkCreateRenderPass(ctx.device, rpCi.address(), 0L, p), "vkCreateRenderPass");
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

    long graphicsPipeline(PipelineDesc desc, ShaderProgram shader, int colorFormat, int depthFormat, int samples) {
        PipelineKey key = new PipelineKey(desc, colorFormat, depthFormat, samples);
        Long existing = pipelines.get(key);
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
                    putInt(attrDescs, at + VkVertexInputAttributeDescription.format, vertexAttrFormat(attrs[i].components()));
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

            MemorySegment msaa = s.calloc(VkPipelineMultisampleStateCreateInfo.SIZEOF);
            putInt(msaa, VkPipelineMultisampleStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO);
            putInt(msaa, VkPipelineMultisampleStateCreateInfo.rasterizationSamples, sampleCountFlag(samples));

            MemorySegment depth = s.calloc(VkPipelineDepthStencilStateCreateInfo.SIZEOF);
            putInt(depth, VkPipelineDepthStencilStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO);
            putInt(depth, VkPipelineDepthStencilStateCreateInfo.depthTestEnable, desc.depthTest() && depthFormat != 0 ? VK_TRUE : VK_FALSE);
            putInt(depth, VkPipelineDepthStencilStateCreateInfo.depthWriteEnable, desc.depthWrite() && depthFormat != 0 ? VK_TRUE : VK_FALSE);
            putInt(depth, VkPipelineDepthStencilStateCreateInfo.depthCompareOp, VK_COMPARE_OP_LESS);

            MemorySegment blendAtt = s.calloc(VkPipelineColorBlendAttachmentState.SIZEOF);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.colorWriteMask,
                    VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT | VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.blendEnable, desc.premultipliedBlend() ? VK_TRUE : VK_FALSE);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.srcColorBlendFactor, VK_BLEND_FACTOR_ONE);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.dstColorBlendFactor, VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.colorBlendOp, VK_BLEND_OP_ADD);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.srcAlphaBlendFactor, VK_BLEND_FACTOR_ONE);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.dstAlphaBlendFactor, VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA);
            putInt(blendAtt, VkPipelineColorBlendAttachmentState.alphaBlendOp, VK_BLEND_OP_ADD);
            MemorySegment colorBlend = s.calloc(VkPipelineColorBlendStateCreateInfo.SIZEOF);
            putInt(colorBlend, VkPipelineColorBlendStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO);
            putInt(colorBlend, VkPipelineColorBlendStateCreateInfo.attachmentCount, 1);
            putPtr(colorBlend, VkPipelineColorBlendStateCreateInfo.pAttachments, blendAtt);

            MemorySegment dynamicState = s.calloc(VkPipelineDynamicStateCreateInfo.SIZEOF);
            putInt(dynamicState, VkPipelineDynamicStateCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO);
            putInt(dynamicState, VkPipelineDynamicStateCreateInfo.dynamicStateCount, 2);
            putPtr(dynamicState, VkPipelineDynamicStateCreateInfo.pDynamicStates, s.ints(VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR));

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
            long pl = create(s, p -> vk.vkCreateGraphicsPipelines(ctx.device, 0L, 1, gp.address(), 0L, p), "vkCreateGraphicsPipelines");
            pipelines.put(key, pl);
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
                       VkTexture[] textures, long[] samps, VkBuffer[] records, Runnable flushIdleOnReset) {
        int nt = shader.samplers().size();
        int nb = shader.recordBuffers();
        for (int i = 0; i < nt; i++) scratchTexIds[i] = textures[i].uid;
        for (int i = 0; i < nb; i++) scratchBufIds[i] = records[i].uid;
        probeKey.set(shader.id(), seg, scratchTexIds, nt, scratchBufIds, nb);
        Long cached = descriptorSets.get(probeKey);
        if (cached != null) return cached;

        if (descriptorSets.size() >= MAX_CACHED_SETS) {
            flushIdleOnReset.run();
            for (long p : descriptorPools) vk.vkResetDescriptorPool(ctx.device, p, 0);
            descriptorSets.clear();
            activePool = descriptorPools.isEmpty() ? 0L : descriptorPools.get(0);
        }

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

    void invalidateCache() {
        descriptorSets.clear();
        for (long p : descriptorPools) vk.vkResetDescriptorPool(ctx.device, p, 0);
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
            poolSize(sizes, 1, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1536);
            poolSize(sizes, 2, VK_DESCRIPTOR_TYPE_UNIFORM_TEXEL_BUFFER, 4096);
            MemorySegment ci = s.calloc(VkDescriptorPoolCreateInfo.SIZEOF);
            putInt(ci, VkDescriptorPoolCreateInfo.sType, VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO);
            putInt(ci, VkDescriptorPoolCreateInfo.maxSets, 512);
            putInt(ci, VkDescriptorPoolCreateInfo.poolSizeCount, 3);
            putPtr(ci, VkDescriptorPoolCreateInfo.pPoolSizes, sizes);
            long pool = create(s, p -> vk.vkCreateDescriptorPool(ctx.device, ci.address(), 0L, p), "vkCreateDescriptorPool");
            descriptorPools.add(pool);
            return pool;
        }
    }

    private static void poolSize(MemorySegment sizes, int i, int type, int count) {
        putInt(sizes, i * VkDescriptorPoolSize.SIZEOF + VkDescriptorPoolSize.type, type);
        putInt(sizes, i * VkDescriptorPoolSize.SIZEOF + VkDescriptorPoolSize.descriptorCount, count);
    }

    private ShaderLayout getOrCreateShaderLayout(ShaderProgram shader) {
        ShaderLayout sl = shaderLayouts.get(shader.id());
        if (sl != null) return sl;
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
            long dsl = create(s, p -> vk.vkCreateDescriptorSetLayout(ctx.device, dslCi.address(), 0L, p), "vkCreateDescriptorSetLayout");

            MemorySegment plCi = s.calloc(VkPipelineLayoutCreateInfo.SIZEOF);
            putInt(plCi, VkPipelineLayoutCreateInfo.sType, VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO);
            putInt(plCi, VkPipelineLayoutCreateInfo.setLayoutCount, 1);
            putPtr(plCi, VkPipelineLayoutCreateInfo.pSetLayouts, s.longs(dsl));
            long pl = create(s, p -> vk.vkCreatePipelineLayout(ctx.device, plCi.address(), 0L, p), "vkCreatePipelineLayout");

            sl = new ShaderLayout(dsl, pl, loadShaderModule(shader.id() + ".vert.spv"), loadShaderModule(shader.id() + ".frag.spv"));
            shaderLayouts.put(shader.id(), sl);
            return sl;
        }
    }

    private static void layoutBinding(MemorySegment bindings, int i, int binding, int type, int stages) {
        long at = i * VkDescriptorSetLayoutBinding.SIZEOF;
        putInt(bindings, at + VkDescriptorSetLayoutBinding.binding, binding);
        putInt(bindings, at + VkDescriptorSetLayoutBinding.descriptorType, type);
        putInt(bindings, at + VkDescriptorSetLayoutBinding.descriptorCount, 1);
        putInt(bindings, at + VkDescriptorSetLayoutBinding.stageFlags, stages);
    }

    private long loadShaderModule(String fileName) {
        String path = SPIRV_DIR + fileName;
        byte[] bytes;
        try (InputStream in = VkPipelines.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) throw new IllegalStateException("SPIR-V リソースが見つからない: " + path);
            bytes = in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("SPIR-V 読込失敗: " + path, e);
        }
        try (Arena a = Arena.ofConfined(); VkStack s = stack.push()) {
            MemorySegment code = a.allocate(bytes.length, 4);
            MemorySegment.copy(bytes, 0, code, JAVA_BYTE, 0, bytes.length);
            MemorySegment ci = s.calloc(VkShaderModuleCreateInfo.SIZEOF);
            putInt(ci, VkShaderModuleCreateInfo.sType, VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO);
            putLong(ci, VkShaderModuleCreateInfo.codeSize, bytes.length);
            putPtr(ci, VkShaderModuleCreateInfo.pCode, code);
            return create(s, p -> vk.vkCreateShaderModule(ctx.device, ci.address(), 0L, p), "vkCreateShaderModule");
        }
    }

    /** 作る関数 {@code call}（出力のハンドルの番地を受ける）を呼び、確かめてハンドルを返す。 */
    private static long create(VkStack s, java.util.function.LongToIntFunction call, String op) {
        MemorySegment p = s.calloc(8);
        VkContext.vkCheck(call.applyAsInt(p.address()), op);
        return p.get(JAVA_LONG, 0);
    }

    static int vkFormat(TextureFormat fmt, int depthFormat) {
        return switch (fmt) {
            case RGBA8 -> VK_FORMAT_R8G8B8A8_UNORM;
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

    private static int vertexAttrFormat(int components) {
        return switch (components) {
            case 1 -> VK_FORMAT_R32_SFLOAT;
            case 2 -> VK_FORMAT_R32G32_SFLOAT;
            case 3 -> VK_FORMAT_R32G32B32_SFLOAT;
            case 4 -> VK_FORMAT_R32G32B32A32_SFLOAT;
            default -> throw new IllegalArgumentException("components: " + components);
        };
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        descriptorSets.clear();
        for (long p : descriptorPools) vk.vkDestroyDescriptorPool(ctx.device, p, 0L);
        descriptorPools.clear();
        for (long pl : pipelines.values()) vk.vkDestroyPipeline(ctx.device, pl, 0L);
        pipelines.clear();
        for (long rp : renderPasses.values()) vk.vkDestroyRenderPass(ctx.device, rp, 0L);
        renderPasses.clear();
        for (ShaderLayout sl : shaderLayouts.values()) {
            vk.vkDestroyPipelineLayout(ctx.device, sl.pipelineLayout(), 0L);
            vk.vkDestroyDescriptorSetLayout(ctx.device, sl.setLayout(), 0L);
            vk.vkDestroyShaderModule(ctx.device, sl.vertModule(), 0L);
            vk.vkDestroyShaderModule(ctx.device, sl.fragModule(), 0L);
        }
        shaderLayouts.clear();
        for (long s : samplers) vk.vkDestroySampler(ctx.device, s, 0L);
        samplers.clear();
    }
}

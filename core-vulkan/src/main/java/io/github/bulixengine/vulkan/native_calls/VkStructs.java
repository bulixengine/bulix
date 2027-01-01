// 生成物: scripts/file-generation/GenVkBindings.java が scripts/file-generation/khronos/vk.xml（KhronosGroup/Vulkan-Headers v1.3.296（29f979ee））と
// scripts/file-generation/khronos/vk-bindings.txt の [structs] から作った。手で直さない（VkBindingsTest が生成し直して比べる）。
package io.github.bulixengine.vulkan.native_calls;

/**
 * Vulkan の描画器が使う構造体・共用体 86 個の大きさ（{@code SIZEOF}）・揃え（{@code ALIGNOF}）と欄の位置（バイト。欄の名前は
 * {@code vk.xml} のまま）。64 ビットの環境の C の並べ方。番地へは {@link VkStack} の呼び出し・{@code MemorySegment#set} で書く。
 */
public final class VkStructs {
    private VkStructs() {}

    /** {@code struct VkApplicationInfo}: VkStructureType sType; const void* pNext; const char* pApplicationName; uint32_t applicationVersion; const char* pEngineName; uint32_t engineVersion; uint32_t apiVersion。 */
    public static final class VkApplicationInfo {
        public static final long SIZEOF = 48, ALIGNOF = 8,
                sType = 0, pNext = 8, pApplicationName = 16, applicationVersion = 24, pEngineName = 32,
                engineVersion = 40, apiVersion = 44;
    }

    /** {@code struct VkAttachmentDescription}: VkAttachmentDescriptionFlags flags; VkFormat format; VkSampleCountFlagBits samples; VkAttachmentLoadOp loadOp; VkAttachmentStoreOp storeOp; VkAttachmentLoadOp stencilLoadOp; VkAttachmentStoreOp stencilStoreOp; VkImageLayout initialLayout; VkImageLayout finalLayout。 */
    public static final class VkAttachmentDescription {
        public static final long SIZEOF = 36, ALIGNOF = 4,
                flags = 0, format = 4, samples = 8, loadOp = 12, storeOp = 16,
                stencilLoadOp = 20, stencilStoreOp = 24, initialLayout = 28, finalLayout = 32;
    }

    /** {@code struct VkAttachmentReference}: uint32_t attachment; VkImageLayout layout。 */
    public static final class VkAttachmentReference {
        public static final long SIZEOF = 8, ALIGNOF = 4,
                attachment = 0, layout = 4;
    }

    /** {@code struct VkBufferCreateInfo}: VkStructureType sType; const void* pNext; VkBufferCreateFlags flags; VkDeviceSize size; VkBufferUsageFlags usage; VkSharingMode sharingMode; uint32_t queueFamilyIndexCount; const uint32_t* pQueueFamilyIndices。 */
    public static final class VkBufferCreateInfo {
        public static final long SIZEOF = 56, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, size = 24, usage = 32,
                sharingMode = 36, queueFamilyIndexCount = 40, pQueueFamilyIndices = 48;
    }

    /** {@code struct VkBufferImageCopy}: VkDeviceSize bufferOffset; uint32_t bufferRowLength; uint32_t bufferImageHeight; VkImageSubresourceLayers imageSubresource; VkOffset3D imageOffset; VkExtent3D imageExtent。 */
    public static final class VkBufferImageCopy {
        public static final long SIZEOF = 56, ALIGNOF = 8,
                bufferOffset = 0, bufferRowLength = 8, bufferImageHeight = 12, imageSubresource = 16, imageOffset = 32,
                imageExtent = 44;
    }

    /** {@code struct VkBufferViewCreateInfo}: VkStructureType sType; const void* pNext; VkBufferViewCreateFlags flags; VkBuffer buffer; VkFormat format; VkDeviceSize offset; VkDeviceSize range。 */
    public static final class VkBufferViewCreateInfo {
        public static final long SIZEOF = 56, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, buffer = 24, format = 32,
                offset = 40, range = 48;
    }

    /** {@code struct VkClearAttachment}: VkImageAspectFlags aspectMask; uint32_t colorAttachment; VkClearValue clearValue。 */
    public static final class VkClearAttachment {
        public static final long SIZEOF = 24, ALIGNOF = 4,
                aspectMask = 0, colorAttachment = 4, clearValue = 8;
    }

    /** {@code union VkClearColorValue}: float float32[4]; int32_t int32[4]; uint32_t uint32[4]。 */
    public static final class VkClearColorValue {
        public static final long SIZEOF = 16, ALIGNOF = 4,
                float32 = 0, int32 = 0, uint32 = 0;
    }

    /** {@code struct VkClearDepthStencilValue}: float depth; uint32_t stencil。 */
    public static final class VkClearDepthStencilValue {
        public static final long SIZEOF = 8, ALIGNOF = 4,
                depth = 0, stencil = 4;
    }

    /** {@code struct VkClearRect}: VkRect2D rect; uint32_t baseArrayLayer; uint32_t layerCount。 */
    public static final class VkClearRect {
        public static final long SIZEOF = 24, ALIGNOF = 4,
                rect = 0, baseArrayLayer = 16, layerCount = 20;
    }

    /** {@code union VkClearValue}: VkClearColorValue color; VkClearDepthStencilValue depthStencil。 */
    public static final class VkClearValue {
        public static final long SIZEOF = 16, ALIGNOF = 4,
                color = 0, depthStencil = 0;
    }

    /** {@code struct VkCommandBufferAllocateInfo}: VkStructureType sType; const void* pNext; VkCommandPool commandPool; VkCommandBufferLevel level; uint32_t commandBufferCount。 */
    public static final class VkCommandBufferAllocateInfo {
        public static final long SIZEOF = 32, ALIGNOF = 8,
                sType = 0, pNext = 8, commandPool = 16, level = 24, commandBufferCount = 28;
    }

    /** {@code struct VkCommandBufferBeginInfo}: VkStructureType sType; const void* pNext; VkCommandBufferUsageFlags flags; const VkCommandBufferInheritanceInfo* pInheritanceInfo。 */
    public static final class VkCommandBufferBeginInfo {
        public static final long SIZEOF = 32, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, pInheritanceInfo = 24;
    }

    /** {@code struct VkCommandPoolCreateInfo}: VkStructureType sType; const void* pNext; VkCommandPoolCreateFlags flags; uint32_t queueFamilyIndex。 */
    public static final class VkCommandPoolCreateInfo {
        public static final long SIZEOF = 24, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, queueFamilyIndex = 20;
    }

    /** {@code struct VkComponentMapping}: VkComponentSwizzle r; VkComponentSwizzle g; VkComponentSwizzle b; VkComponentSwizzle a。 */
    public static final class VkComponentMapping {
        public static final long SIZEOF = 16, ALIGNOF = 4,
                r = 0, g = 4, b = 8, a = 12;
    }

    /** {@code struct VkDebugUtilsMessengerCallbackDataEXT}: VkStructureType sType; const void* pNext; VkDebugUtilsMessengerCallbackDataFlagsEXT flags; const char* pMessageIdName; int32_t messageIdNumber; const char* pMessage; uint32_t queueLabelCount; const VkDebugUtilsLabelEXT* pQueueLabels; uint32_t cmdBufLabelCount; const VkDebugUtilsLabelEXT* pCmdBufLabels; uint32_t objectCount; const VkDebugUtilsObjectNameInfoEXT* pObjects。 */
    public static final class VkDebugUtilsMessengerCallbackDataEXT {
        public static final long SIZEOF = 96, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, pMessageIdName = 24, messageIdNumber = 32,
                pMessage = 40, queueLabelCount = 48, pQueueLabels = 56, cmdBufLabelCount = 64, pCmdBufLabels = 72,
                objectCount = 80, pObjects = 88;
    }

    /** {@code struct VkDebugUtilsMessengerCreateInfoEXT}: VkStructureType sType; const void* pNext; VkDebugUtilsMessengerCreateFlagsEXT flags; VkDebugUtilsMessageSeverityFlagsEXT messageSeverity; VkDebugUtilsMessageTypeFlagsEXT messageType; PFN_vkDebugUtilsMessengerCallbackEXT pfnUserCallback; void* pUserData。 */
    public static final class VkDebugUtilsMessengerCreateInfoEXT {
        public static final long SIZEOF = 48, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, messageSeverity = 20, messageType = 24,
                pfnUserCallback = 32, pUserData = 40;
    }

    /** {@code struct VkDescriptorBufferInfo}: VkBuffer buffer; VkDeviceSize offset; VkDeviceSize range。 */
    public static final class VkDescriptorBufferInfo {
        public static final long SIZEOF = 24, ALIGNOF = 8,
                buffer = 0, offset = 8, range = 16;
    }

    /** {@code struct VkDescriptorImageInfo}: VkSampler sampler; VkImageView imageView; VkImageLayout imageLayout。 */
    public static final class VkDescriptorImageInfo {
        public static final long SIZEOF = 24, ALIGNOF = 8,
                sampler = 0, imageView = 8, imageLayout = 16;
    }

    /** {@code struct VkDescriptorPoolCreateInfo}: VkStructureType sType; const void* pNext; VkDescriptorPoolCreateFlags flags; uint32_t maxSets; uint32_t poolSizeCount; const VkDescriptorPoolSize* pPoolSizes。 */
    public static final class VkDescriptorPoolCreateInfo {
        public static final long SIZEOF = 40, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, maxSets = 20, poolSizeCount = 24,
                pPoolSizes = 32;
    }

    /** {@code struct VkDescriptorPoolSize}: VkDescriptorType type; uint32_t descriptorCount。 */
    public static final class VkDescriptorPoolSize {
        public static final long SIZEOF = 8, ALIGNOF = 4,
                type = 0, descriptorCount = 4;
    }

    /** {@code struct VkDescriptorSetAllocateInfo}: VkStructureType sType; const void* pNext; VkDescriptorPool descriptorPool; uint32_t descriptorSetCount; const VkDescriptorSetLayout* pSetLayouts。 */
    public static final class VkDescriptorSetAllocateInfo {
        public static final long SIZEOF = 40, ALIGNOF = 8,
                sType = 0, pNext = 8, descriptorPool = 16, descriptorSetCount = 24, pSetLayouts = 32;
    }

    /** {@code struct VkDescriptorSetLayoutBinding}: uint32_t binding; VkDescriptorType descriptorType; uint32_t descriptorCount; VkShaderStageFlags stageFlags; const VkSampler* pImmutableSamplers。 */
    public static final class VkDescriptorSetLayoutBinding {
        public static final long SIZEOF = 24, ALIGNOF = 8,
                binding = 0, descriptorType = 4, descriptorCount = 8, stageFlags = 12, pImmutableSamplers = 16;
    }

    /** {@code struct VkDescriptorSetLayoutCreateInfo}: VkStructureType sType; const void* pNext; VkDescriptorSetLayoutCreateFlags flags; uint32_t bindingCount; const VkDescriptorSetLayoutBinding* pBindings。 */
    public static final class VkDescriptorSetLayoutCreateInfo {
        public static final long SIZEOF = 32, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, bindingCount = 20, pBindings = 24;
    }

    /** {@code struct VkDeviceCreateInfo}: VkStructureType sType; const void* pNext; VkDeviceCreateFlags flags; uint32_t queueCreateInfoCount; const VkDeviceQueueCreateInfo* pQueueCreateInfos; uint32_t enabledLayerCount; const char* const* ppEnabledLayerNames; uint32_t enabledExtensionCount; const char* const* ppEnabledExtensionNames; const VkPhysicalDeviceFeatures* pEnabledFeatures。 */
    public static final class VkDeviceCreateInfo {
        public static final long SIZEOF = 72, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, queueCreateInfoCount = 20, pQueueCreateInfos = 24,
                enabledLayerCount = 32, ppEnabledLayerNames = 40, enabledExtensionCount = 48, ppEnabledExtensionNames = 56, pEnabledFeatures = 64;
    }

    /** {@code struct VkDeviceQueueCreateInfo}: VkStructureType sType; const void* pNext; VkDeviceQueueCreateFlags flags; uint32_t queueFamilyIndex; uint32_t queueCount; const float* pQueuePriorities。 */
    public static final class VkDeviceQueueCreateInfo {
        public static final long SIZEOF = 40, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, queueFamilyIndex = 20, queueCount = 24,
                pQueuePriorities = 32;
    }

    /** {@code struct VkExtensionProperties}: char extensionName[VK_MAX_EXTENSION_NAME_SIZE]; uint32_t specVersion。 */
    public static final class VkExtensionProperties {
        public static final long SIZEOF = 260, ALIGNOF = 4,
                extensionName = 0, specVersion = 256;
    }

    /** {@code struct VkExtent2D}: uint32_t width; uint32_t height。 */
    public static final class VkExtent2D {
        public static final long SIZEOF = 8, ALIGNOF = 4,
                width = 0, height = 4;
    }

    /** {@code struct VkExtent3D}: uint32_t width; uint32_t height; uint32_t depth。 */
    public static final class VkExtent3D {
        public static final long SIZEOF = 12, ALIGNOF = 4,
                width = 0, height = 4, depth = 8;
    }

    /** {@code struct VkFenceCreateInfo}: VkStructureType sType; const void* pNext; VkFenceCreateFlags flags。 */
    public static final class VkFenceCreateInfo {
        public static final long SIZEOF = 24, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16;
    }

    /** {@code struct VkFormatProperties}: VkFormatFeatureFlags linearTilingFeatures; VkFormatFeatureFlags optimalTilingFeatures; VkFormatFeatureFlags bufferFeatures。 */
    public static final class VkFormatProperties {
        public static final long SIZEOF = 12, ALIGNOF = 4,
                linearTilingFeatures = 0, optimalTilingFeatures = 4, bufferFeatures = 8;
    }

    /** {@code struct VkFramebufferCreateInfo}: VkStructureType sType; const void* pNext; VkFramebufferCreateFlags flags; VkRenderPass renderPass; uint32_t attachmentCount; const VkImageView* pAttachments; uint32_t width; uint32_t height; uint32_t layers。 */
    public static final class VkFramebufferCreateInfo {
        public static final long SIZEOF = 64, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, renderPass = 24, attachmentCount = 32,
                pAttachments = 40, width = 48, height = 52, layers = 56;
    }

    /** {@code struct VkGraphicsPipelineCreateInfo}: VkStructureType sType; const void* pNext; VkPipelineCreateFlags flags; uint32_t stageCount; const VkPipelineShaderStageCreateInfo* pStages; const VkPipelineVertexInputStateCreateInfo* pVertexInputState; const VkPipelineInputAssemblyStateCreateInfo* pInputAssemblyState; const VkPipelineTessellationStateCreateInfo* pTessellationState; const VkPipelineViewportStateCreateInfo* pViewportState; const VkPipelineRasterizationStateCreateInfo* pRasterizationState; const VkPipelineMultisampleStateCreateInfo* pMultisampleState; const VkPipelineDepthStencilStateCreateInfo* pDepthStencilState; const VkPipelineColorBlendStateCreateInfo* pColorBlendState; const VkPipelineDynamicStateCreateInfo* pDynamicState; VkPipelineLayout layout; VkRenderPass renderPass; uint32_t subpass; VkPipeline basePipelineHandle; int32_t basePipelineIndex。 */
    public static final class VkGraphicsPipelineCreateInfo {
        public static final long SIZEOF = 144, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, stageCount = 20, pStages = 24,
                pVertexInputState = 32, pInputAssemblyState = 40, pTessellationState = 48, pViewportState = 56, pRasterizationState = 64,
                pMultisampleState = 72, pDepthStencilState = 80, pColorBlendState = 88, pDynamicState = 96, layout = 104,
                renderPass = 112, subpass = 120, basePipelineHandle = 128, basePipelineIndex = 136;
    }

    /** {@code struct VkImageBlit}: VkImageSubresourceLayers srcSubresource; VkOffset3D srcOffsets[2]; VkImageSubresourceLayers dstSubresource; VkOffset3D dstOffsets[2]。 */
    public static final class VkImageBlit {
        public static final long SIZEOF = 80, ALIGNOF = 4,
                srcSubresource = 0, srcOffsets = 16, dstSubresource = 40, dstOffsets = 56;
    }

    /** {@code struct VkImageCopy}: VkImageSubresourceLayers srcSubresource; VkOffset3D srcOffset; VkImageSubresourceLayers dstSubresource; VkOffset3D dstOffset; VkExtent3D extent。 */
    public static final class VkImageCopy {
        public static final long SIZEOF = 68, ALIGNOF = 4,
                srcSubresource = 0, srcOffset = 16, dstSubresource = 28, dstOffset = 44, extent = 56;
    }

    /** {@code struct VkImageCreateInfo}: VkStructureType sType; const void* pNext; VkImageCreateFlags flags; VkImageType imageType; VkFormat format; VkExtent3D extent; uint32_t mipLevels; uint32_t arrayLayers; VkSampleCountFlagBits samples; VkImageTiling tiling; VkImageUsageFlags usage; VkSharingMode sharingMode; uint32_t queueFamilyIndexCount; const uint32_t* pQueueFamilyIndices; VkImageLayout initialLayout。 */
    public static final class VkImageCreateInfo {
        public static final long SIZEOF = 88, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, imageType = 20, format = 24,
                extent = 28, mipLevels = 40, arrayLayers = 44, samples = 48, tiling = 52,
                usage = 56, sharingMode = 60, queueFamilyIndexCount = 64, pQueueFamilyIndices = 72, initialLayout = 80;
    }

    /** {@code struct VkImageMemoryBarrier}: VkStructureType sType; const void* pNext; VkAccessFlags srcAccessMask; VkAccessFlags dstAccessMask; VkImageLayout oldLayout; VkImageLayout newLayout; uint32_t srcQueueFamilyIndex; uint32_t dstQueueFamilyIndex; VkImage image; VkImageSubresourceRange subresourceRange。 */
    public static final class VkImageMemoryBarrier {
        public static final long SIZEOF = 72, ALIGNOF = 8,
                sType = 0, pNext = 8, srcAccessMask = 16, dstAccessMask = 20, oldLayout = 24,
                newLayout = 28, srcQueueFamilyIndex = 32, dstQueueFamilyIndex = 36, image = 40, subresourceRange = 48;
    }

    /** {@code struct VkImageResolve}: VkImageSubresourceLayers srcSubresource; VkOffset3D srcOffset; VkImageSubresourceLayers dstSubresource; VkOffset3D dstOffset; VkExtent3D extent。 */
    public static final class VkImageResolve {
        public static final long SIZEOF = 68, ALIGNOF = 4,
                srcSubresource = 0, srcOffset = 16, dstSubresource = 28, dstOffset = 44, extent = 56;
    }

    /** {@code struct VkImageSubresourceLayers}: VkImageAspectFlags aspectMask; uint32_t mipLevel; uint32_t baseArrayLayer; uint32_t layerCount。 */
    public static final class VkImageSubresourceLayers {
        public static final long SIZEOF = 16, ALIGNOF = 4,
                aspectMask = 0, mipLevel = 4, baseArrayLayer = 8, layerCount = 12;
    }

    /** {@code struct VkImageSubresourceRange}: VkImageAspectFlags aspectMask; uint32_t baseMipLevel; uint32_t levelCount; uint32_t baseArrayLayer; uint32_t layerCount。 */
    public static final class VkImageSubresourceRange {
        public static final long SIZEOF = 20, ALIGNOF = 4,
                aspectMask = 0, baseMipLevel = 4, levelCount = 8, baseArrayLayer = 12, layerCount = 16;
    }

    /** {@code struct VkImageViewCreateInfo}: VkStructureType sType; const void* pNext; VkImageViewCreateFlags flags; VkImage image; VkImageViewType viewType; VkFormat format; VkComponentMapping components; VkImageSubresourceRange subresourceRange。 */
    public static final class VkImageViewCreateInfo {
        public static final long SIZEOF = 80, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, image = 24, viewType = 32,
                format = 36, components = 40, subresourceRange = 56;
    }

    /** {@code struct VkInstanceCreateInfo}: VkStructureType sType; const void* pNext; VkInstanceCreateFlags flags; const VkApplicationInfo* pApplicationInfo; uint32_t enabledLayerCount; const char* const* ppEnabledLayerNames; uint32_t enabledExtensionCount; const char* const* ppEnabledExtensionNames。 */
    public static final class VkInstanceCreateInfo {
        public static final long SIZEOF = 64, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, pApplicationInfo = 24, enabledLayerCount = 32,
                ppEnabledLayerNames = 40, enabledExtensionCount = 48, ppEnabledExtensionNames = 56;
    }

    /** {@code struct VkLayerProperties}: char layerName[VK_MAX_EXTENSION_NAME_SIZE]; uint32_t specVersion; uint32_t implementationVersion; char description[VK_MAX_DESCRIPTION_SIZE]。 */
    public static final class VkLayerProperties {
        public static final long SIZEOF = 520, ALIGNOF = 4,
                layerName = 0, specVersion = 256, implementationVersion = 260, description = 264;
    }

    /** {@code struct VkMemoryAllocateInfo}: VkStructureType sType; const void* pNext; VkDeviceSize allocationSize; uint32_t memoryTypeIndex。 */
    public static final class VkMemoryAllocateInfo {
        public static final long SIZEOF = 32, ALIGNOF = 8,
                sType = 0, pNext = 8, allocationSize = 16, memoryTypeIndex = 24;
    }

    /** {@code struct VkMemoryHeap}: VkDeviceSize size; VkMemoryHeapFlags flags。 */
    public static final class VkMemoryHeap {
        public static final long SIZEOF = 16, ALIGNOF = 8,
                size = 0, flags = 8;
    }

    /** {@code struct VkMemoryRequirements}: VkDeviceSize size; VkDeviceSize alignment; uint32_t memoryTypeBits。 */
    public static final class VkMemoryRequirements {
        public static final long SIZEOF = 24, ALIGNOF = 8,
                size = 0, alignment = 8, memoryTypeBits = 16;
    }

    /** {@code struct VkMemoryType}: VkMemoryPropertyFlags propertyFlags; uint32_t heapIndex。 */
    public static final class VkMemoryType {
        public static final long SIZEOF = 8, ALIGNOF = 4,
                propertyFlags = 0, heapIndex = 4;
    }

    /** {@code struct VkOffset2D}: int32_t x; int32_t y。 */
    public static final class VkOffset2D {
        public static final long SIZEOF = 8, ALIGNOF = 4,
                x = 0, y = 4;
    }

    /** {@code struct VkOffset3D}: int32_t x; int32_t y; int32_t z。 */
    public static final class VkOffset3D {
        public static final long SIZEOF = 12, ALIGNOF = 4,
                x = 0, y = 4, z = 8;
    }

    /** {@code struct VkPhysicalDeviceLimits}: uint32_t maxImageDimension1D; uint32_t maxImageDimension2D; uint32_t maxImageDimension3D; uint32_t maxImageDimensionCube; uint32_t maxImageArrayLayers; uint32_t maxTexelBufferElements; uint32_t maxUniformBufferRange; uint32_t maxStorageBufferRange; uint32_t maxPushConstantsSize; uint32_t maxMemoryAllocationCount; uint32_t maxSamplerAllocationCount; VkDeviceSize bufferImageGranularity; VkDeviceSize sparseAddressSpaceSize; uint32_t maxBoundDescriptorSets; uint32_t maxPerStageDescriptorSamplers; uint32_t maxPerStageDescriptorUniformBuffers; uint32_t maxPerStageDescriptorStorageBuffers; uint32_t maxPerStageDescriptorSampledImages; uint32_t maxPerStageDescriptorStorageImages; uint32_t maxPerStageDescriptorInputAttachments; uint32_t maxPerStageResources; uint32_t maxDescriptorSetSamplers; uint32_t maxDescriptorSetUniformBuffers; uint32_t maxDescriptorSetUniformBuffersDynamic; uint32_t maxDescriptorSetStorageBuffers; uint32_t maxDescriptorSetStorageBuffersDynamic; uint32_t maxDescriptorSetSampledImages; uint32_t maxDescriptorSetStorageImages; uint32_t maxDescriptorSetInputAttachments; uint32_t maxVertexInputAttributes; uint32_t maxVertexInputBindings; uint32_t maxVertexInputAttributeOffset; uint32_t maxVertexInputBindingStride; uint32_t maxVertexOutputComponents; uint32_t maxTessellationGenerationLevel; uint32_t maxTessellationPatchSize; uint32_t maxTessellationControlPerVertexInputComponents; uint32_t maxTessellationControlPerVertexOutputComponents; uint32_t maxTessellationControlPerPatchOutputComponents; uint32_t maxTessellationControlTotalOutputComponents; uint32_t maxTessellationEvaluationInputComponents; uint32_t maxTessellationEvaluationOutputComponents; uint32_t maxGeometryShaderInvocations; uint32_t maxGeometryInputComponents; uint32_t maxGeometryOutputComponents; uint32_t maxGeometryOutputVertices; uint32_t maxGeometryTotalOutputComponents; uint32_t maxFragmentInputComponents; uint32_t maxFragmentOutputAttachments; uint32_t maxFragmentDualSrcAttachments; uint32_t maxFragmentCombinedOutputResources; uint32_t maxComputeSharedMemorySize; uint32_t maxComputeWorkGroupCount[3]; uint32_t maxComputeWorkGroupInvocations; uint32_t maxComputeWorkGroupSize[3]; uint32_t subPixelPrecisionBits; uint32_t subTexelPrecisionBits; uint32_t mipmapPrecisionBits; uint32_t maxDrawIndexedIndexValue; uint32_t maxDrawIndirectCount; float maxSamplerLodBias; float maxSamplerAnisotropy; uint32_t maxViewports; uint32_t maxViewportDimensions[2]; float viewportBoundsRange[2]; uint32_t viewportSubPixelBits; size_t minMemoryMapAlignment; VkDeviceSize minTexelBufferOffsetAlignment; VkDeviceSize minUniformBufferOffsetAlignment; VkDeviceSize minStorageBufferOffsetAlignment; int32_t minTexelOffset; uint32_t maxTexelOffset; int32_t minTexelGatherOffset; uint32_t maxTexelGatherOffset; float minInterpolationOffset; float maxInterpolationOffset; uint32_t subPixelInterpolationOffsetBits; uint32_t maxFramebufferWidth; uint32_t maxFramebufferHeight; uint32_t maxFramebufferLayers; VkSampleCountFlags framebufferColorSampleCounts; VkSampleCountFlags framebufferDepthSampleCounts; VkSampleCountFlags framebufferStencilSampleCounts; VkSampleCountFlags framebufferNoAttachmentsSampleCounts; uint32_t maxColorAttachments; VkSampleCountFlags sampledImageColorSampleCounts; VkSampleCountFlags sampledImageIntegerSampleCounts; VkSampleCountFlags sampledImageDepthSampleCounts; VkSampleCountFlags sampledImageStencilSampleCounts; VkSampleCountFlags storageImageSampleCounts; uint32_t maxSampleMaskWords; VkBool32 timestampComputeAndGraphics; float timestampPeriod; uint32_t maxClipDistances; uint32_t maxCullDistances; uint32_t maxCombinedClipAndCullDistances; uint32_t discreteQueuePriorities; float pointSizeRange[2]; float lineWidthRange[2]; float pointSizeGranularity; float lineWidthGranularity; VkBool32 strictLines; VkBool32 standardSampleLocations; VkDeviceSize optimalBufferCopyOffsetAlignment; VkDeviceSize optimalBufferCopyRowPitchAlignment; VkDeviceSize nonCoherentAtomSize。 */
    public static final class VkPhysicalDeviceLimits {
        public static final long SIZEOF = 504, ALIGNOF = 8,
                maxImageDimension1D = 0, maxImageDimension2D = 4, maxImageDimension3D = 8, maxImageDimensionCube = 12, maxImageArrayLayers = 16,
                maxTexelBufferElements = 20, maxUniformBufferRange = 24, maxStorageBufferRange = 28, maxPushConstantsSize = 32, maxMemoryAllocationCount = 36,
                maxSamplerAllocationCount = 40, bufferImageGranularity = 48, sparseAddressSpaceSize = 56, maxBoundDescriptorSets = 64, maxPerStageDescriptorSamplers = 68,
                maxPerStageDescriptorUniformBuffers = 72, maxPerStageDescriptorStorageBuffers = 76, maxPerStageDescriptorSampledImages = 80, maxPerStageDescriptorStorageImages = 84, maxPerStageDescriptorInputAttachments = 88,
                maxPerStageResources = 92, maxDescriptorSetSamplers = 96, maxDescriptorSetUniformBuffers = 100, maxDescriptorSetUniformBuffersDynamic = 104, maxDescriptorSetStorageBuffers = 108,
                maxDescriptorSetStorageBuffersDynamic = 112, maxDescriptorSetSampledImages = 116, maxDescriptorSetStorageImages = 120, maxDescriptorSetInputAttachments = 124, maxVertexInputAttributes = 128,
                maxVertexInputBindings = 132, maxVertexInputAttributeOffset = 136, maxVertexInputBindingStride = 140, maxVertexOutputComponents = 144, maxTessellationGenerationLevel = 148,
                maxTessellationPatchSize = 152, maxTessellationControlPerVertexInputComponents = 156, maxTessellationControlPerVertexOutputComponents = 160, maxTessellationControlPerPatchOutputComponents = 164, maxTessellationControlTotalOutputComponents = 168,
                maxTessellationEvaluationInputComponents = 172, maxTessellationEvaluationOutputComponents = 176, maxGeometryShaderInvocations = 180, maxGeometryInputComponents = 184, maxGeometryOutputComponents = 188,
                maxGeometryOutputVertices = 192, maxGeometryTotalOutputComponents = 196, maxFragmentInputComponents = 200, maxFragmentOutputAttachments = 204, maxFragmentDualSrcAttachments = 208,
                maxFragmentCombinedOutputResources = 212, maxComputeSharedMemorySize = 216, maxComputeWorkGroupCount = 220, maxComputeWorkGroupInvocations = 232, maxComputeWorkGroupSize = 236,
                subPixelPrecisionBits = 248, subTexelPrecisionBits = 252, mipmapPrecisionBits = 256, maxDrawIndexedIndexValue = 260, maxDrawIndirectCount = 264,
                maxSamplerLodBias = 268, maxSamplerAnisotropy = 272, maxViewports = 276, maxViewportDimensions = 280, viewportBoundsRange = 288,
                viewportSubPixelBits = 296, minMemoryMapAlignment = 304, minTexelBufferOffsetAlignment = 312, minUniformBufferOffsetAlignment = 320, minStorageBufferOffsetAlignment = 328,
                minTexelOffset = 336, maxTexelOffset = 340, minTexelGatherOffset = 344, maxTexelGatherOffset = 348, minInterpolationOffset = 352,
                maxInterpolationOffset = 356, subPixelInterpolationOffsetBits = 360, maxFramebufferWidth = 364, maxFramebufferHeight = 368, maxFramebufferLayers = 372,
                framebufferColorSampleCounts = 376, framebufferDepthSampleCounts = 380, framebufferStencilSampleCounts = 384, framebufferNoAttachmentsSampleCounts = 388, maxColorAttachments = 392,
                sampledImageColorSampleCounts = 396, sampledImageIntegerSampleCounts = 400, sampledImageDepthSampleCounts = 404, sampledImageStencilSampleCounts = 408, storageImageSampleCounts = 412,
                maxSampleMaskWords = 416, timestampComputeAndGraphics = 420, timestampPeriod = 424, maxClipDistances = 428, maxCullDistances = 432,
                maxCombinedClipAndCullDistances = 436, discreteQueuePriorities = 440, pointSizeRange = 444, lineWidthRange = 452, pointSizeGranularity = 460,
                lineWidthGranularity = 464, strictLines = 468, standardSampleLocations = 472, optimalBufferCopyOffsetAlignment = 480, optimalBufferCopyRowPitchAlignment = 488,
                nonCoherentAtomSize = 496;
    }

    /** {@code struct VkPhysicalDeviceMemoryProperties}: uint32_t memoryTypeCount; VkMemoryType memoryTypes[VK_MAX_MEMORY_TYPES]; uint32_t memoryHeapCount; VkMemoryHeap memoryHeaps[VK_MAX_MEMORY_HEAPS]。 */
    public static final class VkPhysicalDeviceMemoryProperties {
        public static final long SIZEOF = 520, ALIGNOF = 8,
                memoryTypeCount = 0, memoryTypes = 4, memoryHeapCount = 260, memoryHeaps = 264;
    }

    /** {@code struct VkPhysicalDeviceProperties}: uint32_t apiVersion; uint32_t driverVersion; uint32_t vendorID; uint32_t deviceID; VkPhysicalDeviceType deviceType; char deviceName[VK_MAX_PHYSICAL_DEVICE_NAME_SIZE]; uint8_t pipelineCacheUUID[VK_UUID_SIZE]; VkPhysicalDeviceLimits limits; VkPhysicalDeviceSparseProperties sparseProperties。 */
    public static final class VkPhysicalDeviceProperties {
        public static final long SIZEOF = 824, ALIGNOF = 8,
                apiVersion = 0, driverVersion = 4, vendorID = 8, deviceID = 12, deviceType = 16,
                deviceName = 20, pipelineCacheUUID = 276, limits = 296, sparseProperties = 800;
    }

    /** {@code struct VkPhysicalDeviceSparseProperties}: VkBool32 residencyStandard2DBlockShape; VkBool32 residencyStandard2DMultisampleBlockShape; VkBool32 residencyStandard3DBlockShape; VkBool32 residencyAlignedMipSize; VkBool32 residencyNonResidentStrict。 */
    public static final class VkPhysicalDeviceSparseProperties {
        public static final long SIZEOF = 20, ALIGNOF = 4,
                residencyStandard2DBlockShape = 0, residencyStandard2DMultisampleBlockShape = 4, residencyStandard3DBlockShape = 8, residencyAlignedMipSize = 12, residencyNonResidentStrict = 16;
    }

    /** {@code struct VkPipelineColorBlendAttachmentState}: VkBool32 blendEnable; VkBlendFactor srcColorBlendFactor; VkBlendFactor dstColorBlendFactor; VkBlendOp colorBlendOp; VkBlendFactor srcAlphaBlendFactor; VkBlendFactor dstAlphaBlendFactor; VkBlendOp alphaBlendOp; VkColorComponentFlags colorWriteMask。 */
    public static final class VkPipelineColorBlendAttachmentState {
        public static final long SIZEOF = 32, ALIGNOF = 4,
                blendEnable = 0, srcColorBlendFactor = 4, dstColorBlendFactor = 8, colorBlendOp = 12, srcAlphaBlendFactor = 16,
                dstAlphaBlendFactor = 20, alphaBlendOp = 24, colorWriteMask = 28;
    }

    /** {@code struct VkPipelineColorBlendStateCreateInfo}: VkStructureType sType; const void* pNext; VkPipelineColorBlendStateCreateFlags flags; VkBool32 logicOpEnable; VkLogicOp logicOp; uint32_t attachmentCount; const VkPipelineColorBlendAttachmentState* pAttachments; float blendConstants[4]。 */
    public static final class VkPipelineColorBlendStateCreateInfo {
        public static final long SIZEOF = 56, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, logicOpEnable = 20, logicOp = 24,
                attachmentCount = 28, pAttachments = 32, blendConstants = 40;
    }

    /** {@code struct VkPipelineDepthStencilStateCreateInfo}: VkStructureType sType; const void* pNext; VkPipelineDepthStencilStateCreateFlags flags; VkBool32 depthTestEnable; VkBool32 depthWriteEnable; VkCompareOp depthCompareOp; VkBool32 depthBoundsTestEnable; VkBool32 stencilTestEnable; VkStencilOpState front; VkStencilOpState back; float minDepthBounds; float maxDepthBounds。 */
    public static final class VkPipelineDepthStencilStateCreateInfo {
        public static final long SIZEOF = 104, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, depthTestEnable = 20, depthWriteEnable = 24,
                depthCompareOp = 28, depthBoundsTestEnable = 32, stencilTestEnable = 36, front = 40, back = 68,
                minDepthBounds = 96, maxDepthBounds = 100;
    }

    /** {@code struct VkPipelineDynamicStateCreateInfo}: VkStructureType sType; const void* pNext; VkPipelineDynamicStateCreateFlags flags; uint32_t dynamicStateCount; const VkDynamicState* pDynamicStates。 */
    public static final class VkPipelineDynamicStateCreateInfo {
        public static final long SIZEOF = 32, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, dynamicStateCount = 20, pDynamicStates = 24;
    }

    /** {@code struct VkPipelineInputAssemblyStateCreateInfo}: VkStructureType sType; const void* pNext; VkPipelineInputAssemblyStateCreateFlags flags; VkPrimitiveTopology topology; VkBool32 primitiveRestartEnable。 */
    public static final class VkPipelineInputAssemblyStateCreateInfo {
        public static final long SIZEOF = 32, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, topology = 20, primitiveRestartEnable = 24;
    }

    /** {@code struct VkPipelineLayoutCreateInfo}: VkStructureType sType; const void* pNext; VkPipelineLayoutCreateFlags flags; uint32_t setLayoutCount; const VkDescriptorSetLayout* pSetLayouts; uint32_t pushConstantRangeCount; const VkPushConstantRange* pPushConstantRanges。 */
    public static final class VkPipelineLayoutCreateInfo {
        public static final long SIZEOF = 48, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, setLayoutCount = 20, pSetLayouts = 24,
                pushConstantRangeCount = 32, pPushConstantRanges = 40;
    }

    /** {@code struct VkPipelineMultisampleStateCreateInfo}: VkStructureType sType; const void* pNext; VkPipelineMultisampleStateCreateFlags flags; VkSampleCountFlagBits rasterizationSamples; VkBool32 sampleShadingEnable; float minSampleShading; const VkSampleMask* pSampleMask; VkBool32 alphaToCoverageEnable; VkBool32 alphaToOneEnable。 */
    public static final class VkPipelineMultisampleStateCreateInfo {
        public static final long SIZEOF = 48, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, rasterizationSamples = 20, sampleShadingEnable = 24,
                minSampleShading = 28, pSampleMask = 32, alphaToCoverageEnable = 40, alphaToOneEnable = 44;
    }

    /** {@code struct VkPipelineRasterizationStateCreateInfo}: VkStructureType sType; const void* pNext; VkPipelineRasterizationStateCreateFlags flags; VkBool32 depthClampEnable; VkBool32 rasterizerDiscardEnable; VkPolygonMode polygonMode; VkCullModeFlags cullMode; VkFrontFace frontFace; VkBool32 depthBiasEnable; float depthBiasConstantFactor; float depthBiasClamp; float depthBiasSlopeFactor; float lineWidth。 */
    public static final class VkPipelineRasterizationStateCreateInfo {
        public static final long SIZEOF = 64, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, depthClampEnable = 20, rasterizerDiscardEnable = 24,
                polygonMode = 28, cullMode = 32, frontFace = 36, depthBiasEnable = 40, depthBiasConstantFactor = 44,
                depthBiasClamp = 48, depthBiasSlopeFactor = 52, lineWidth = 56;
    }

    /** {@code struct VkPipelineShaderStageCreateInfo}: VkStructureType sType; const void* pNext; VkPipelineShaderStageCreateFlags flags; VkShaderStageFlagBits stage; VkShaderModule module; const char* pName; const VkSpecializationInfo* pSpecializationInfo。 */
    public static final class VkPipelineShaderStageCreateInfo {
        public static final long SIZEOF = 48, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, stage = 20, module = 24,
                pName = 32, pSpecializationInfo = 40;
    }

    /** {@code struct VkPipelineVertexInputStateCreateInfo}: VkStructureType sType; const void* pNext; VkPipelineVertexInputStateCreateFlags flags; uint32_t vertexBindingDescriptionCount; const VkVertexInputBindingDescription* pVertexBindingDescriptions; uint32_t vertexAttributeDescriptionCount; const VkVertexInputAttributeDescription* pVertexAttributeDescriptions。 */
    public static final class VkPipelineVertexInputStateCreateInfo {
        public static final long SIZEOF = 48, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, vertexBindingDescriptionCount = 20, pVertexBindingDescriptions = 24,
                vertexAttributeDescriptionCount = 32, pVertexAttributeDescriptions = 40;
    }

    /** {@code struct VkPipelineViewportStateCreateInfo}: VkStructureType sType; const void* pNext; VkPipelineViewportStateCreateFlags flags; uint32_t viewportCount; const VkViewport* pViewports; uint32_t scissorCount; const VkRect2D* pScissors。 */
    public static final class VkPipelineViewportStateCreateInfo {
        public static final long SIZEOF = 48, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, viewportCount = 20, pViewports = 24,
                scissorCount = 32, pScissors = 40;
    }

    /** {@code struct VkPresentInfoKHR}: VkStructureType sType; const void* pNext; uint32_t waitSemaphoreCount; const VkSemaphore* pWaitSemaphores; uint32_t swapchainCount; const VkSwapchainKHR* pSwapchains; const uint32_t* pImageIndices; VkResult* pResults。 */
    public static final class VkPresentInfoKHR {
        public static final long SIZEOF = 64, ALIGNOF = 8,
                sType = 0, pNext = 8, waitSemaphoreCount = 16, pWaitSemaphores = 24, swapchainCount = 32,
                pSwapchains = 40, pImageIndices = 48, pResults = 56;
    }

    /** {@code struct VkQueryPoolCreateInfo}: VkStructureType sType; const void* pNext; VkQueryPoolCreateFlags flags; VkQueryType queryType; uint32_t queryCount; VkQueryPipelineStatisticFlags pipelineStatistics。 */
    public static final class VkQueryPoolCreateInfo {
        public static final long SIZEOF = 32, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, queryType = 20, queryCount = 24,
                pipelineStatistics = 28;
    }

    /** {@code struct VkQueueFamilyProperties}: VkQueueFlags queueFlags; uint32_t queueCount; uint32_t timestampValidBits; VkExtent3D minImageTransferGranularity。 */
    public static final class VkQueueFamilyProperties {
        public static final long SIZEOF = 24, ALIGNOF = 4,
                queueFlags = 0, queueCount = 4, timestampValidBits = 8, minImageTransferGranularity = 12;
    }

    /** {@code struct VkRect2D}: VkOffset2D offset; VkExtent2D extent。 */
    public static final class VkRect2D {
        public static final long SIZEOF = 16, ALIGNOF = 4,
                offset = 0, extent = 8;
    }

    /** {@code struct VkRenderPassBeginInfo}: VkStructureType sType; const void* pNext; VkRenderPass renderPass; VkFramebuffer framebuffer; VkRect2D renderArea; uint32_t clearValueCount; const VkClearValue* pClearValues。 */
    public static final class VkRenderPassBeginInfo {
        public static final long SIZEOF = 64, ALIGNOF = 8,
                sType = 0, pNext = 8, renderPass = 16, framebuffer = 24, renderArea = 32,
                clearValueCount = 48, pClearValues = 56;
    }

    /** {@code struct VkRenderPassCreateInfo}: VkStructureType sType; const void* pNext; VkRenderPassCreateFlags flags; uint32_t attachmentCount; const VkAttachmentDescription* pAttachments; uint32_t subpassCount; const VkSubpassDescription* pSubpasses; uint32_t dependencyCount; const VkSubpassDependency* pDependencies。 */
    public static final class VkRenderPassCreateInfo {
        public static final long SIZEOF = 64, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, attachmentCount = 20, pAttachments = 24,
                subpassCount = 32, pSubpasses = 40, dependencyCount = 48, pDependencies = 56;
    }

    /** {@code struct VkSamplerCreateInfo}: VkStructureType sType; const void* pNext; VkSamplerCreateFlags flags; VkFilter magFilter; VkFilter minFilter; VkSamplerMipmapMode mipmapMode; VkSamplerAddressMode addressModeU; VkSamplerAddressMode addressModeV; VkSamplerAddressMode addressModeW; float mipLodBias; VkBool32 anisotropyEnable; float maxAnisotropy; VkBool32 compareEnable; VkCompareOp compareOp; float minLod; float maxLod; VkBorderColor borderColor; VkBool32 unnormalizedCoordinates。 */
    public static final class VkSamplerCreateInfo {
        public static final long SIZEOF = 80, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, magFilter = 20, minFilter = 24,
                mipmapMode = 28, addressModeU = 32, addressModeV = 36, addressModeW = 40, mipLodBias = 44,
                anisotropyEnable = 48, maxAnisotropy = 52, compareEnable = 56, compareOp = 60, minLod = 64,
                maxLod = 68, borderColor = 72, unnormalizedCoordinates = 76;
    }

    /** {@code struct VkSemaphoreCreateInfo}: VkStructureType sType; const void* pNext; VkSemaphoreCreateFlags flags。 */
    public static final class VkSemaphoreCreateInfo {
        public static final long SIZEOF = 24, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16;
    }

    /** {@code struct VkShaderModuleCreateInfo}: VkStructureType sType; const void* pNext; VkShaderModuleCreateFlags flags; size_t codeSize; const uint32_t* pCode。 */
    public static final class VkShaderModuleCreateInfo {
        public static final long SIZEOF = 40, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, codeSize = 24, pCode = 32;
    }

    /** {@code struct VkStencilOpState}: VkStencilOp failOp; VkStencilOp passOp; VkStencilOp depthFailOp; VkCompareOp compareOp; uint32_t compareMask; uint32_t writeMask; uint32_t reference。 */
    public static final class VkStencilOpState {
        public static final long SIZEOF = 28, ALIGNOF = 4,
                failOp = 0, passOp = 4, depthFailOp = 8, compareOp = 12, compareMask = 16,
                writeMask = 20, reference = 24;
    }

    /** {@code struct VkSubmitInfo}: VkStructureType sType; const void* pNext; uint32_t waitSemaphoreCount; const VkSemaphore* pWaitSemaphores; const VkPipelineStageFlags* pWaitDstStageMask; uint32_t commandBufferCount; const VkCommandBuffer* pCommandBuffers; uint32_t signalSemaphoreCount; const VkSemaphore* pSignalSemaphores。 */
    public static final class VkSubmitInfo {
        public static final long SIZEOF = 72, ALIGNOF = 8,
                sType = 0, pNext = 8, waitSemaphoreCount = 16, pWaitSemaphores = 24, pWaitDstStageMask = 32,
                commandBufferCount = 40, pCommandBuffers = 48, signalSemaphoreCount = 56, pSignalSemaphores = 64;
    }

    /** {@code struct VkSubpassDependency}: uint32_t srcSubpass; uint32_t dstSubpass; VkPipelineStageFlags srcStageMask; VkPipelineStageFlags dstStageMask; VkAccessFlags srcAccessMask; VkAccessFlags dstAccessMask; VkDependencyFlags dependencyFlags。 */
    public static final class VkSubpassDependency {
        public static final long SIZEOF = 28, ALIGNOF = 4,
                srcSubpass = 0, dstSubpass = 4, srcStageMask = 8, dstStageMask = 12, srcAccessMask = 16,
                dstAccessMask = 20, dependencyFlags = 24;
    }

    /** {@code struct VkSubpassDescription}: VkSubpassDescriptionFlags flags; VkPipelineBindPoint pipelineBindPoint; uint32_t inputAttachmentCount; const VkAttachmentReference* pInputAttachments; uint32_t colorAttachmentCount; const VkAttachmentReference* pColorAttachments; const VkAttachmentReference* pResolveAttachments; const VkAttachmentReference* pDepthStencilAttachment; uint32_t preserveAttachmentCount; const uint32_t* pPreserveAttachments。 */
    public static final class VkSubpassDescription {
        public static final long SIZEOF = 72, ALIGNOF = 8,
                flags = 0, pipelineBindPoint = 4, inputAttachmentCount = 8, pInputAttachments = 16, colorAttachmentCount = 24,
                pColorAttachments = 32, pResolveAttachments = 40, pDepthStencilAttachment = 48, preserveAttachmentCount = 56, pPreserveAttachments = 64;
    }

    /** {@code struct VkSurfaceCapabilitiesKHR}: uint32_t minImageCount; uint32_t maxImageCount; VkExtent2D currentExtent; VkExtent2D minImageExtent; VkExtent2D maxImageExtent; uint32_t maxImageArrayLayers; VkSurfaceTransformFlagsKHR supportedTransforms; VkSurfaceTransformFlagBitsKHR currentTransform; VkCompositeAlphaFlagsKHR supportedCompositeAlpha; VkImageUsageFlags supportedUsageFlags。 */
    public static final class VkSurfaceCapabilitiesKHR {
        public static final long SIZEOF = 52, ALIGNOF = 4,
                minImageCount = 0, maxImageCount = 4, currentExtent = 8, minImageExtent = 16, maxImageExtent = 24,
                maxImageArrayLayers = 32, supportedTransforms = 36, currentTransform = 40, supportedCompositeAlpha = 44, supportedUsageFlags = 48;
    }

    /** {@code struct VkSurfaceFormatKHR}: VkFormat format; VkColorSpaceKHR colorSpace。 */
    public static final class VkSurfaceFormatKHR {
        public static final long SIZEOF = 8, ALIGNOF = 4,
                format = 0, colorSpace = 4;
    }

    /** {@code struct VkSwapchainCreateInfoKHR}: VkStructureType sType; const void* pNext; VkSwapchainCreateFlagsKHR flags; VkSurfaceKHR surface; uint32_t minImageCount; VkFormat imageFormat; VkColorSpaceKHR imageColorSpace; VkExtent2D imageExtent; uint32_t imageArrayLayers; VkImageUsageFlags imageUsage; VkSharingMode imageSharingMode; uint32_t queueFamilyIndexCount; const uint32_t* pQueueFamilyIndices; VkSurfaceTransformFlagBitsKHR preTransform; VkCompositeAlphaFlagBitsKHR compositeAlpha; VkPresentModeKHR presentMode; VkBool32 clipped; VkSwapchainKHR oldSwapchain。 */
    public static final class VkSwapchainCreateInfoKHR {
        public static final long SIZEOF = 104, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, surface = 24, minImageCount = 32,
                imageFormat = 36, imageColorSpace = 40, imageExtent = 44, imageArrayLayers = 52, imageUsage = 56,
                imageSharingMode = 60, queueFamilyIndexCount = 64, pQueueFamilyIndices = 72, preTransform = 80, compositeAlpha = 84,
                presentMode = 88, clipped = 92, oldSwapchain = 96;
    }

    /** {@code struct VkVertexInputAttributeDescription}: uint32_t location; uint32_t binding; VkFormat format; uint32_t offset。 */
    public static final class VkVertexInputAttributeDescription {
        public static final long SIZEOF = 16, ALIGNOF = 4,
                location = 0, binding = 4, format = 8, offset = 12;
    }

    /** {@code struct VkVertexInputBindingDescription}: uint32_t binding; uint32_t stride; VkVertexInputRate inputRate。 */
    public static final class VkVertexInputBindingDescription {
        public static final long SIZEOF = 12, ALIGNOF = 4,
                binding = 0, stride = 4, inputRate = 8;
    }

    /** {@code struct VkViewport}: float x; float y; float width; float height; float minDepth; float maxDepth。 */
    public static final class VkViewport {
        public static final long SIZEOF = 24, ALIGNOF = 4,
                x = 0, y = 4, width = 8, height = 12, minDepth = 16,
                maxDepth = 20;
    }

    /** {@code struct VkWaylandSurfaceCreateInfoKHR}: VkStructureType sType; const void* pNext; VkWaylandSurfaceCreateFlagsKHR flags; struct wl_display* display; struct wl_surface* surface。 */
    public static final class VkWaylandSurfaceCreateInfoKHR {
        public static final long SIZEOF = 40, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, display = 24, surface = 32;
    }

    /** {@code struct VkWin32SurfaceCreateInfoKHR}: VkStructureType sType; const void* pNext; VkWin32SurfaceCreateFlagsKHR flags; HINSTANCE hinstance; HWND hwnd。 */
    public static final class VkWin32SurfaceCreateInfoKHR {
        public static final long SIZEOF = 40, ALIGNOF = 8,
                sType = 0, pNext = 8, flags = 16, hinstance = 24, hwnd = 32;
    }

    /** {@code struct VkWriteDescriptorSet}: VkStructureType sType; const void* pNext; VkDescriptorSet dstSet; uint32_t dstBinding; uint32_t dstArrayElement; uint32_t descriptorCount; VkDescriptorType descriptorType; const VkDescriptorImageInfo* pImageInfo; const VkDescriptorBufferInfo* pBufferInfo; const VkBufferView* pTexelBufferView。 */
    public static final class VkWriteDescriptorSet {
        public static final long SIZEOF = 64, ALIGNOF = 8,
                sType = 0, pNext = 8, dstSet = 16, dstBinding = 24, dstArrayElement = 28,
                descriptorCount = 32, descriptorType = 36, pImageInfo = 40, pBufferInfo = 48, pTexelBufferView = 56;
    }
}

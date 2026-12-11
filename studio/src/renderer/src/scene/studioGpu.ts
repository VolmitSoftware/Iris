/** The GPU device every viewport draws with; asked for once, and again after the driver loses it. */
let shared: Promise<GPUDevice> | null = null

/**
 * The fast GPU's WebGPU device, with the largest buffers it allows: the terrain's quads are bound as one buffer that
 * outgrows WebGPU's default of 128 MB. Rejects where the machine offers no WebGPU.
 */
export function studioGpu(): Promise<GPUDevice> {
  shared ??= requestDevice().catch((failure: unknown) => {
    shared = null
    throw failure
  })
  return shared
}

async function requestDevice(): Promise<GPUDevice> {
  const adapter = await navigator.gpu?.requestAdapter({ powerPreference: 'high-performance' })
  if (adapter === undefined || adapter === null) {
    throw new Error('This machine offers no WebGPU')
  }
  const device = await adapter.requestDevice({
    requiredFeatures: [...adapter.features] as GPUFeatureName[],
    requiredLimits: { maxStorageBufferBindingSize: adapter.limits.maxStorageBufferBindingSize, maxBufferSize: adapter.limits.maxBufferSize }
  })
  void device.lost.then(() => {
    shared = null
  })
  return device
}

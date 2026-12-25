<template>
  <k-layout>
    <template #header>AI 识别与入库</template>
    <template #menu>
      <div class="tc-header-actions">
        <span v-if="aiStatus" class="tc-badge" :class="aiStatus.configured ? 'tc-badge-success' : 'tc-badge-warning'">
          {{ aiStatus.provider }} · {{ aiStatus.model }}
        </span>
      </div>
    </template>

    <div class="tc-page">
      <div class="tc-container">
        <div v-if="errorMsg" class="tc-alert tc-alert-error">
          <span>{{ errorMsg }}</span>
          <button type="button" class="tc-btn tc-btn-ghost tc-btn-sm" @click="errorMsg = ''">关闭</button>
        </div>

        <div v-if="successMsg" class="tc-alert tc-alert-success">
          <span>{{ successMsg }}</span>
          <button type="button" class="tc-btn tc-btn-sm" @click="router.push('/items')">查看物品列表</button>
        </div>

        <div class="tc-grid-2">
          <div class="tc-card">
            <h2 class="tc-card-title"><span>上传订单截图或物品照片</span></h2>

            <label
              class="dropzone"
              :class="{ dragging }"
              @dragover.prevent="dragging = true"
              @dragleave.prevent="dragging = false"
              @drop.prevent="onDrop"
            >
              <input type="file" accept="image/*" class="hidden-input" @change="onFileChange" />
              <img v-if="previewUrl" :src="previewUrl" alt="待识别图片" class="preview-img" />
              <div v-else class="drop-empty">
                <strong>点击选择或拖拽图片到此处</strong>
                <span class="tc-muted">支持 PNG / JPG / WebP，自动 EXIF 纠偏并缩放到 1536px</span>
              </div>
            </label>

            <div class="options-row">
              <div class="tc-field">
                <label>抠图策略（1+2 管线）</label>
                <select v-model="cutoutStrategy" class="tc-select">
                  <option value="auto">auto（推荐：rembg → Gemini 掩码 → BBox 裁剪）</option>
                  <option value="rembg">rembg（优先本地透明抠图）</option>
                  <option value="mask">mask（Gemini 原生分割掩码）</option>
                  <option value="crop">crop（单次 BBox 裁剪，零额外 token）</option>
                  <option value="none">none（跳过抠图）</option>
                </select>
              </div>
              <div class="tc-field">
                <label>多商品抠图范围</label>
                <select v-model="segmentScope" class="tc-select">
                  <option value="first">仅首件商品</option>
                  <option value="all">全部商品（最多 5 件）</option>
                  <option value="none">不抠图</option>
                </select>
              </div>
            </div>

            <div class="action-row">
              <button type="button" class="tc-btn" :disabled="!selectedFile || busy" @click="runPreview">
                {{ busyMode === 'preview' ? '识别中...' : '仅预览识别与抠图' }}
              </button>
              <button type="button" class="tc-btn tc-btn-primary" :disabled="!selectedFile || busy" @click="runIntake">
                {{ busyMode === 'intake' ? '识别入库中...' : '一键识别并入库' }}
              </button>
            </div>
          </div>

          <div class="tc-card">
            <h2 class="tc-card-title">
              <span>识别结果</span>
              <span v-if="lastUsage" class="tc-badge tc-mono">
                {{ lastUsage.model }} · {{ lastUsage.totalMs }}ms
              </span>
            </h2>

            <div v-if="!previewResult && intakeCreated.length === 0" class="result-empty tc-muted">
              上传图片后点击「仅预览识别与抠图」或「一键识别并入库」，这里会显示识别出的商品字段、参考估价与透明抠图效果。
            </div>

            <div v-if="cutoutUrl" class="cutout-stage tc-checkerboard">
              <img :src="cutoutUrl" alt="抠图结果" class="cutout-img" />
              <span class="tc-badge cutout-tag">mode: {{ cutoutMode }}</span>
            </div>

            <div v-if="previewResult" class="result-list">
              <div class="meta-strip">
                <span class="tc-badge tc-badge-accent">模式: {{ previewResult.mode }}</span>
                <span v-if="previewResult.channel" class="tc-badge">渠道: {{ previewResult.channel }}</span>
                <span v-if="previewResult.orderTime" class="tc-badge">时间: {{ previewResult.orderTime }}</span>
              </div>

              <div v-for="(it, idx) in previewResult.items" :key="idx" class="parsed-item">
                <div class="parsed-head">
                  <strong>{{ it.name }}</strong>
                  <span class="parsed-price">
                    {{ formatMoney(it.paidPrice ?? it.estimatedPrice, previewResult.currency ?? 'CNY') }}
                  </span>
                </div>
                <div class="parsed-tags">
                  <span v-if="it.category" class="tc-badge">{{ it.category }}</span>
                  <span v-if="it.brand" class="tc-badge">{{ it.brand }}</span>
                  <span v-if="it.model" class="tc-badge">{{ it.model }}</span>
                  <span class="tc-badge">置信度 {{ Math.round(it.confidence * 100) }}%</span>
                </div>
                <p v-if="it.description" class="tc-muted parsed-desc">{{ it.description }}</p>
              </div>
            </div>

            <div v-if="intakeCreated.length > 0" class="result-list">
              <div v-for="(row, idx) in intakeCreated" :key="idx" class="parsed-item">
                <div class="parsed-head">
                  <strong>{{ row.name }}</strong>
                  <span
                    class="tc-badge"
                    :class="row.status === 'created' ? 'tc-badge-success' : 'tc-badge-error'"
                  >
                    {{ row.status === 'created' ? `已入库 (${row.cutout?.mode ?? 'none'})` : row.reason }}
                  </span>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  </k-layout>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from '@cordisjs/client'
import { apiRequest, formatMoney } from '../api'

interface AiStatusDto {
  provider: string
  model: string
  configured: boolean
  cutoutStrategy: string
  rembgConfigured: boolean
}

interface ParsedItemDto {
  name: string
  paidPrice: number | null
  estimatedPrice: number | null
  category: string | null
  brand: string | null
  model: string | null
  description: string | null
  confidence: number
}

interface ParseResponse {
  result: {
    mode: string
    channel: string | null
    orderTime: string | null
    currency: string | null
    items: ParsedItemDto[]
  }
  cutout: {
    mode: string
    pngBase64: string | null
  }
  usage: {
    model: string
    totalMs: number
  }
}

interface IntakeResponse {
  created: Array<{
    uuid?: string
    name: string
    status: string
    reason?: string
    cutout?: { mode: string; hash?: string }
  }>
  usage: {
    parse: { model: string }
    totalMs: number
  }
}

const router = useRouter()
const aiStatus = ref<AiStatusDto | null>(null)
const selectedFile = ref<File | null>(null)
const previewUrl = ref('')
const dragging = ref(false)
const cutoutStrategy = ref('auto')
const segmentScope = ref('first')
const busyMode = ref<'idle' | 'preview' | 'intake'>('idle')
const errorMsg = ref('')
const successMsg = ref('')
const previewResult = ref<ParseResponse['result'] | null>(null)
const cutoutUrl = ref('')
const cutoutMode = ref('')
const intakeCreated = ref<IntakeResponse['created']>([])
const lastUsage = ref<{ model: string; totalMs: number } | null>(null)

const busy = computed(() => busyMode.value !== 'idle')

function setFile(file: File | null) {
  if (previewUrl.value) URL.revokeObjectURL(previewUrl.value)
  selectedFile.value = file
  previewUrl.value = file ? URL.createObjectURL(file) : ''
  errorMsg.value = ''
  successMsg.value = ''
}

function onFileChange(e: Event) {
  const input = e.target as HTMLInputElement
  setFile(input.files?.[0] ?? null)
}

function onDrop(e: DragEvent) {
  dragging.value = false
  const file = e.dataTransfer?.files?.[0]
  if (file && file.type.startsWith('image/')) setFile(file)
}

async function runPreview() {
  if (!selectedFile.value) return
  busyMode.value = 'preview'
  errorMsg.value = ''
  successMsg.value = ''
  intakeCreated.value = []
  try {
    const buf = await selectedFile.value.arrayBuffer()
    const res = await apiRequest<ParseResponse>('/api/v1/ai/parse-receipt', {
      method: 'POST',
      headers: {
        'Content-Type': selectedFile.value.type || 'image/png',
        'x-thingory-ai-cutout': cutoutStrategy.value,
      },
      body: buf,
    })
    previewResult.value = res.result
    cutoutMode.value = res.cutout.mode
    cutoutUrl.value = res.cutout.pngBase64 ? `data:image/png;base64,${res.cutout.pngBase64}` : ''
    lastUsage.value = res.usage
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : '识别失败'
  } finally {
    busyMode.value = 'idle'
  }
}

async function runIntake() {
  if (!selectedFile.value) return
  busyMode.value = 'intake'
  errorMsg.value = ''
  successMsg.value = ''
  previewResult.value = null
  cutoutUrl.value = ''
  try {
    const buf = await selectedFile.value.arrayBuffer()
    const res = await apiRequest<IntakeResponse>('/api/v1/ai/intake', {
      method: 'POST',
      headers: {
        'Content-Type': selectedFile.value.type || 'image/png',
        'x-thingory-ai-cutout': cutoutStrategy.value,
        'x-thingory-ai-segment': segmentScope.value,
      },
      body: buf,
    })
    intakeCreated.value = res.created
    lastUsage.value = { model: res.usage.parse.model, totalMs: res.usage.totalMs }
    const okCount = res.created.filter((r) => r.status === 'created').length
    successMsg.value = `成功识别并入库 ${okCount} 件物品`
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : '入库失败'
  } finally {
    busyMode.value = 'idle'
  }
}

onMounted(async () => {
  try {
    aiStatus.value = await apiRequest<AiStatusDto>('/api/v1/ai/status')
    cutoutStrategy.value = aiStatus.value.cutoutStrategy || 'auto'
  } catch {
    // ignore
  }
})

onBeforeUnmount(() => {
  if (previewUrl.value) URL.revokeObjectURL(previewUrl.value)
})
</script>

<style scoped>
.dropzone {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 220px;
  border: 2px dashed var(--border-secondary);
  border-radius: var(--radius-lg);
  background: var(--bg-secondary);
  cursor: pointer;
  padding: 16px;
  box-sizing: border-box;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.dropzone.dragging,
.dropzone:hover {
  border-color: var(--accent);
  background: var(--bg-hover);
}

.hidden-input {
  display: none;
}

.preview-img {
  max-width: 100%;
  max-height: 280px;
  object-fit: contain;
  border-radius: var(--radius-md);
}

.drop-empty {
  text-align: center;
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 13px;
}

.options-row {
  margin-top: 14px;
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.action-row {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.result-empty {
  padding: 36px 12px;
  text-align: center;
  font-size: 13px;
  line-height: 1.6;
}

.cutout-stage {
  position: relative;
  height: 180px;
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-primary);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 14px;
  margin-bottom: 14px;
}

.cutout-img {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
}

.cutout-tag {
  position: absolute;
  right: 10px;
  bottom: 10px;
}

.meta-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 10px;
}

.result-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.parsed-item {
  padding: 12px;
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-primary);
  background: var(--bg-secondary);
}

.parsed-head {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  align-items: center;
}

.parsed-price {
  font-weight: 700;
  color: var(--accent);
}

.parsed-tags {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.parsed-desc {
  margin: 8px 0 0;
  font-size: 12px;
}
</style>

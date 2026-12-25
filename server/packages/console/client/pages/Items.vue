<template>
  <k-layout>
    <template #header>物品管理</template>
    <template #menu>
      <div class="tc-header-actions">
        <button type="button" class="tc-btn tc-btn-sm" :disabled="loading" @click="loadAll">
          {{ loading ? '加载中...' : '刷新' }}
        </button>
        <button type="button" class="tc-btn tc-btn-primary tc-btn-sm" @click="openCreate">
          新增物品
        </button>
      </div>
    </template>

    <div class="tc-page">
      <div class="tc-container">
        <div v-if="errorMsg" class="tc-alert tc-alert-error">
          <span>{{ errorMsg }}</span>
          <button type="button" class="tc-btn tc-btn-ghost tc-btn-sm" @click="errorMsg = ''">关闭</button>
        </div>

        <div class="tc-card toolbar-card">
          <div class="toolbar-top">
            <input
              v-model.trim="keyword"
              class="tc-input search-input"
              type="search"
              placeholder="搜索物品名称、渠道或备注..."
            />
            <div class="summary-chip">
              共 <strong>{{ filteredItems.length }}</strong> 件 · 合计
              <strong>{{ formatMoney(totalValueMinor, 'CNY') }}</strong>
            </div>
          </div>

          <div class="cat-pills">
            <button
              type="button"
              class="pill"
              :class="{ active: selectedCategory === null }"
              @click="selectedCategory = null"
            >
              全部
            </button>
            <button
              v-for="cat in categories"
              :key="cat.id"
              type="button"
              class="pill"
              :class="{ active: selectedCategory === cat.id }"
              @click="selectedCategory = cat.id"
            >
              {{ cat.name }}
            </button>
          </div>
        </div>

        <div v-if="!loading && filteredItems.length === 0" class="tc-card empty-box">
          <p class="empty-title">{{ items.length === 0 ? '还没有任何物品' : '没有匹配的物品' }}</p>
          <p class="tc-muted">你可以手动新增物品，或前往「AI 入库」上传订单截图 / 实拍图一键识别。</p>
          <div class="empty-actions">
            <button type="button" class="tc-btn tc-btn-primary" @click="openCreate">手动新增</button>
            <button type="button" class="tc-btn" @click="router.push('/intake')">前往 AI 入库</button>
          </div>
        </div>

        <div v-else class="items-grid">
          <article v-for="item in filteredItems" :key="item.uuid" class="tc-card item-card">
            <div class="item-thumb tc-checkerboard">
              <img
                v-if="item.coverImageHash && thumbUrls[item.coverImageHash]"
                :src="thumbUrls[item.coverImageHash]"
                :alt="item.name"
                class="thumb-img"
              />
              <span v-else class="thumb-placeholder">{{ item.name.slice(0, 1) }}</span>
            </div>

            <div class="item-body">
              <div class="item-head">
                <h3 class="item-name" :title="item.name">{{ item.name }}</h3>
                <span class="item-price">{{ formatMoney(item.purchasePrice, item.currency) }}</span>
              </div>

              <div class="item-meta">
                <span v-if="categoryName(item.categoryId)" class="tc-badge tc-badge-accent">
                  {{ categoryName(item.categoryId) }}
                </span>
                <span v-if="item.channel" class="tc-badge">{{ item.channel }}</span>
                <span v-if="item.purchaseAt" class="tc-muted meta-date">
                  {{ formatDate(item.purchaseAt) }}
                </span>
              </div>

              <p v-if="item.notes" class="item-notes">{{ item.notes }}</p>

              <div class="item-actions">
                <button type="button" class="tc-btn tc-btn-sm" @click="openEdit(item)">编辑</button>
                <button type="button" class="tc-btn tc-btn-danger tc-btn-sm" @click="confirmDelete(item)">
                  删除
                </button>
              </div>
            </div>
          </article>
        </div>
      </div>
    </div>

    <!-- Create / Edit Modal -->
    <div v-if="editorOpen" class="tc-modal-mask" @click.self="editorOpen = false">
      <div class="tc-modal">
        <h2 class="tc-card-title">
          <span>{{ editing ? '编辑物品' : '新增物品' }}</span>
        </h2>

        <form class="modal-form" @submit.prevent="saveItem">
          <div class="tc-field">
            <label>名称 *</label>
            <input v-model.trim="form.name" class="tc-input" required maxlength="200" placeholder="例如：Sony WH-1000XM5" />
          </div>

          <div class="form-row-2">
            <div class="tc-field">
              <label>分类</label>
              <select v-model="form.categoryId" class="tc-select">
                <option :value="null">未分类</option>
                <option v-for="c in categories" :key="c.id" :value="c.id">{{ c.name }}</option>
              </select>
            </div>
            <div class="tc-field">
              <label>价格（元）</label>
              <input v-model.trim="form.priceYuan" class="tc-input" type="number" step="0.01" min="0" placeholder="例如：1899.00" />
            </div>
          </div>

          <div class="form-row-2">
            <div class="tc-field">
              <label>购入日期</label>
              <input v-model="form.purchaseDate" class="tc-input" type="date" />
            </div>
            <div class="tc-field">
              <label>渠道 / 店铺</label>
              <input v-model.trim="form.channel" class="tc-input" maxlength="100" placeholder="京东 / 淘宝 / 线下" />
            </div>
          </div>

          <div class="tc-field">
            <label>备注</label>
            <textarea v-model.trim="form.notes" class="tc-textarea" placeholder="型号、配置、保修信息等..." />
          </div>

          <div class="modal-actions">
            <button type="button" class="tc-btn" @click="editorOpen = false">取消</button>
            <button type="submit" class="tc-btn tc-btn-primary" :disabled="saving">
              {{ saving ? '保存中...' : '保存' }}
            </button>
          </div>
        </form>
      </div>
    </div>

    <!-- Delete Confirmation Modal -->
    <div v-if="deletingTarget" class="tc-modal-mask" @click.self="deletingTarget = null">
      <div class="tc-modal confirm-modal">
        <h2 class="tc-card-title"><span>确认删除物品</span></h2>
        <p class="tc-muted">
          将软删除「<strong>{{ deletingTarget.name }}</strong>」，并同步墓碑到多端客户端。
        </p>
        <div class="modal-actions">
          <button type="button" class="tc-btn" @click="deletingTarget = null">取消</button>
          <button type="button" class="tc-btn tc-btn-danger" :disabled="deleting" @click="executeDelete">
            {{ deleting ? '删除中...' : '确认删除' }}
          </button>
        </div>
      </div>
    </div>
  </k-layout>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from '@cordisjs/client'
import { apiRequest, fetchBlobObjectUrl, formatDate, formatMoney } from '../api'

interface ItemDto {
  uuid: string
  name: string
  categoryId: number | null
  purchasePrice: number | null
  currency: string
  purchaseAt: number | null
  channel: string | null
  coverImageHash: string | null
  notes: string | null
  updatedAt: string
}

interface CategoryDto {
  id: number
  name: string
}

const router = useRouter()
const items = ref<ItemDto[]>([])
const categories = ref<CategoryDto[]>([])
const loading = ref(false)
const errorMsg = ref('')
const keyword = ref('')
const selectedCategory = ref<number | null>(null)
const thumbUrls = reactive<Record<string, string>>({})

const editorOpen = ref(false)
const editing = ref<ItemDto | null>(null)
const saving = ref(false)
const form = reactive({
  name: '',
  categoryId: null as number | null,
  priceYuan: '',
  purchaseDate: '',
  channel: '',
  notes: '',
})

const deletingTarget = ref<ItemDto | null>(null)
const deleting = ref(false)

const filteredItems = computed(() => {
  const kw = keyword.value.toLowerCase()
  return items.value.filter((it) => {
    if (selectedCategory.value !== null && it.categoryId !== selectedCategory.value) return false
    if (!kw) return true
    return (
      it.name.toLowerCase().includes(kw) ||
      (it.channel?.toLowerCase().includes(kw) ?? false) ||
      (it.notes?.toLowerCase().includes(kw) ?? false)
    )
  })
})

const totalValueMinor = computed(() =>
  filteredItems.value.reduce((sum, it) => sum + (it.purchasePrice ?? 0), 0),
)

function categoryName(id: number | null): string {
  if (id === null) return ''
  return categories.value.find((c) => c.id === id)?.name ?? ''
}

async function hydrateThumbs(list: ItemDto[]) {
  for (const it of list) {
    const hash = it.coverImageHash
    if (!hash || thumbUrls[hash]) continue
    try {
      thumbUrls[hash] = await fetchBlobObjectUrl(hash)
    } catch {
      // ignore missing blob
    }
  }
}

async function loadAll() {
  loading.value = true
  errorMsg.value = ''
  try {
    const [itemRes, catRes] = await Promise.all([
      apiRequest<{ items: ItemDto[] }>('/api/v1/items'),
      apiRequest<{ categories: CategoryDto[] }>('/api/v1/categories'),
    ])
    items.value = itemRes.items ?? []
    categories.value = catRes.categories ?? []
    void hydrateThumbs(items.value)
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : '加载物品列表失败'
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editing.value = null
  form.name = ''
  form.categoryId = null
  form.priceYuan = ''
  form.purchaseDate = new Date().toISOString().slice(0, 10)
  form.channel = ''
  form.notes = ''
  editorOpen.value = true
}

function openEdit(it: ItemDto) {
  editing.value = it
  form.name = it.name
  form.categoryId = it.categoryId
  form.priceYuan = it.purchasePrice !== null ? (it.purchasePrice / 100).toFixed(2) : ''
  form.purchaseDate = it.purchaseAt ? formatDate(it.purchaseAt) : ''
  form.channel = it.channel ?? ''
  form.notes = it.notes ?? ''
  editorOpen.value = true
}

async function saveItem() {
  if (!form.name) return
  saving.value = true
  errorMsg.value = ''
  try {
    const priceMinor = form.priceYuan !== '' ? Math.round(Number(form.priceYuan) * 100) : null
    const purchaseAt = form.purchaseDate ? Date.parse(`${form.purchaseDate}T00:00:00Z`) : null
    const payload = {
      name: form.name,
      categoryId: form.categoryId,
      purchasePrice: priceMinor !== null && Number.isFinite(priceMinor) && priceMinor >= 0 ? priceMinor : null,
      currency: editing.value?.currency ?? 'CNY',
      purchaseAt: purchaseAt !== null && Number.isFinite(purchaseAt) ? purchaseAt : null,
      channel: form.channel || null,
      notes: form.notes || null,
    }
    if (editing.value) {
      const prevMs = Date.parse(editing.value.updatedAt) || 0
      const updatedAt = Math.max(Date.now(), prevMs + 1000)
      await apiRequest(`/api/v1/items/${encodeURIComponent(editing.value.uuid)}`, {
        method: 'PUT',
        body: JSON.stringify({ ...payload, updatedAt }),
      })
    } else {
      await apiRequest('/api/v1/items', {
        method: 'POST',
        body: JSON.stringify(payload),
      })
    }
    editorOpen.value = false
    await loadAll()
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : '保存失败'
  } finally {
    saving.value = false
  }
}

function confirmDelete(it: ItemDto) {
  deletingTarget.value = it
}

async function executeDelete() {
  if (!deletingTarget.value) return
  deleting.value = true
  errorMsg.value = ''
  try {
    await apiRequest(`/api/v1/items/${encodeURIComponent(deletingTarget.value.uuid)}`, {
      method: 'DELETE',
    })
    deletingTarget.value = null
    await loadAll()
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : '删除失败'
  } finally {
    deleting.value = false
  }
}

onMounted(() => {
  void loadAll()
})

onBeforeUnmount(() => {
  for (const url of Object.values(thumbUrls)) {
    URL.revokeObjectURL(url)
  }
})
</script>

<style scoped>
.toolbar-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px 18px;
}

.toolbar-top {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.search-input {
  flex: 1;
  min-width: 220px;
}

.summary-chip {
  font-size: 13px;
  color: var(--text-secondary);
  white-space: nowrap;
}

.cat-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.pill {
  height: 28px;
  padding: 0 12px;
  border-radius: 999px;
  border: 1px solid var(--border-primary);
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 12px;
  cursor: pointer;
}

.pill.active {
  background: var(--accent);
  border-color: var(--accent);
  color: #fff;
}

.items-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 14px;
}

.item-card {
  padding: 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.item-thumb {
  height: 150px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-bottom: 1px solid var(--border-primary);
  padding: 12px;
  box-sizing: border-box;
}

.thumb-img {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
}

.thumb-placeholder {
  width: 52px;
  height: 52px;
  border-radius: 14px;
  background: var(--accent-muted);
  color: var(--accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
  font-weight: 700;
}

.item-body {
  padding: 14px 16px 16px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex: 1;
}

.item-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}

.item-name {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  line-height: 1.35;
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.item-price {
  font-size: 14px;
  font-weight: 700;
  color: var(--accent);
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

.item-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.meta-date {
  font-size: 12px;
}

.item-notes {
  margin: 0;
  font-size: 12px;
  color: var(--text-secondary);
  line-height: 1.45;
  overflow: hidden;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.item-actions {
  margin-top: auto;
  padding-top: 8px;
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

.empty-box {
  text-align: center;
  padding: 44px 24px;
}

.empty-title {
  margin: 0 0 6px;
  font-size: 16px;
  font-weight: 600;
}

.empty-actions {
  margin-top: 16px;
  display: flex;
  justify-content: center;
  gap: 10px;
}

.modal-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.form-row-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.modal-actions {
  margin-top: 8px;
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

.confirm-modal {
  max-width: 400px;
}
</style>

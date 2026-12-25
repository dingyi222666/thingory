<template>
  <k-layout>
    <template #header>总览</template>
    <template #menu>
      <div class="tc-header-actions">
        <span v-if="emailRef" class="tc-badge">{{ emailRef }}</span>
        <button type="button" class="tc-btn tc-btn-sm" :disabled="refreshing" @click="refresh">
          {{ refreshing ? '刷新中...' : '刷新' }}
        </button>
        <button type="button" class="tc-btn tc-btn-ghost tc-btn-sm" @click="logout">退出登录</button>
      </div>
    </template>

    <div class="tc-page">
      <div class="tc-container">
        <div v-if="notice" class="tc-alert tc-alert-info">
          <span>{{ notice }}</span>
          <button type="button" class="tc-btn tc-btn-ghost tc-btn-sm" @click="notice = ''">关闭</button>
        </div>

        <section class="tc-grid-4">
          <div class="tc-stat-card">
            <span class="tc-stat-label">在库物品</span>
            <span class="tc-stat-value">{{ stats?.items ?? '—' }}</span>
            <span class="tc-stat-sub">不含软删记录</span>
          </div>
          <div class="tc-stat-card">
            <span class="tc-stat-label">生命周期事件</span>
            <span class="tc-stat-value">{{ stats?.events ?? '—' }}</span>
            <span class="tc-stat-sub">购入 / 维护 / 卖出等</span>
          </div>
          <div class="tc-stat-card">
            <span class="tc-stat-label">图片与附件</span>
            <span class="tc-stat-value">{{ stats?.blobs ?? '—' }}</span>
            <span class="tc-stat-sub">SHA-256 内容寻址</span>
          </div>
          <div class="tc-stat-card">
            <span class="tc-stat-label">SQLite 快照备份</span>
            <span class="tc-stat-value">{{ stats?.backups ?? '—' }}</span>
            <span class="tc-stat-sub">
              {{ stats?.atMs ? `同步于 ${formatDateTime(stats.atMs)}` : '等待同步' }}
            </span>
          </div>
        </section>

        <section class="tc-grid-2">
          <div class="tc-card">
            <h2 class="tc-card-title">
              <span>AI 识别与抠图引擎</span>
              <span
                class="tc-badge"
                :class="ai?.configured ? 'tc-badge-success' : 'tc-badge-warning'"
              >
                {{ ai?.configured ? '已配置' : '未配置密钥' }}
              </span>
            </h2>

            <div class="kv-list">
              <div class="kv-row">
                <span class="tc-muted">Provider</span>
                <span class="tc-mono">{{ ai?.provider ?? '—' }}</span>
              </div>
              <div class="kv-row">
                <span class="tc-muted">默认模型</span>
                <span class="tc-mono">{{ ai?.model ?? '—' }}</span>
              </div>
              <div class="kv-row">
                <span class="tc-muted">抠图管线（1+2）</span>
                <span class="tc-mono">{{ ai?.cutoutStrategy ?? 'auto' }}</span>
              </div>
              <div class="kv-row">
                <span class="tc-muted">本地 rembg 服务</span>
                <span
                  class="tc-badge"
                  :class="ai?.rembgConfigured ? 'tc-badge-success' : ''"
                >
                  {{ ai?.rembgConfigured ? '已接入（零额外 token）' : '未配置（走模型/裁剪回退）' }}
                </span>
              </div>
            </div>

            <div class="card-footer">
              <button type="button" class="tc-btn tc-btn-primary" @click="go('/intake')">
                打开 AI 识别入库工作台
              </button>
            </div>
          </div>

          <div class="tc-card">
            <h2 class="tc-card-title"><span>常用入口</span></h2>
            <div class="quick-grid">
              <button type="button" class="quick-tile" @click="go('/items')">
                <span class="quick-name">物品管理</span>
                <span class="quick-desc">搜索、按分类筛选、增删改物品与封面</span>
              </button>
              <button type="button" class="quick-tile" @click="go('/intake')">
                <span class="quick-name">截图 / 拍照 AI 入库</span>
                <span class="quick-desc">上传订单截图或实拍图，自动识别并抠图入库</span>
              </button>
              <button type="button" class="quick-tile" @click="go('/backup')">
                <span class="quick-name">备份与附件清理</span>
                <span class="quick-desc">手动 SQLite 快照、孤立附件 GC 预演与清理</span>
              </button>
              <button type="button" class="quick-tile" :disabled="exporting" @click="exportAll">
                <span class="quick-name">{{ exporting ? '正在打包...' : '导出 .thingory.zip' }}</span>
                <span class="quick-desc">下载完整物品、事件与原图压缩包</span>
              </button>
            </div>
          </div>
        </section>
      </div>
    </div>
  </k-layout>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter, useRpc } from '@cordisjs/client'
import { apiRequest, downloadExportZip, formatDateTime, type ConsoleRpc } from '../api'
import { clearSession, emailRef, getToken } from '../auth'

const router = useRouter()
const rpc = useRpc<ConsoleRpc>()

const refreshing = ref(false)
const exporting = ref(false)
const notice = ref('')
const fallbackStats = ref<ConsoleRpc['stats']>(null)

const stats = computed(() => rpc.value?.stats ?? fallbackStats.value)
const ai = computed(() => stats.value?.ai ?? null)

function go(path: string) {
  void router.push(path)
}

function logout() {
  clearSession()
  void router.replace('/login')
}

async function refresh() {
  refreshing.value = true
  try {
    if (rpc.value?.refreshStats) {
      await rpc.value.refreshStats(getToken())
    } else {
      const [s, aiStatus] = await Promise.all([
        apiRequest<{ items: number; events: number; blobs: number; backups: number }>('/api/v1/admin/stats'),
        apiRequest<NonNullable<ConsoleRpc['stats']>['ai']>('/api/v1/ai/status'),
      ])
      fallbackStats.value = { ...s, ai: aiStatus, atMs: Date.now() }
    }
  } catch (err) {
    notice.value = err instanceof Error ? err.message : '刷新失败'
  } finally {
    refreshing.value = false
  }
}

async function exportAll() {
  exporting.value = true
  try {
    await downloadExportZip()
  } catch (err) {
    notice.value = err instanceof Error ? err.message : '导出失败'
  } finally {
    exporting.value = false
  }
}

onMounted(() => {
  if (!rpc.value?.stats) {
    void refresh()
  }
})
</script>

<style scoped>
.kv-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.kv-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  font-size: 13px;
  padding-bottom: 8px;
  border-bottom: 1px dashed var(--border-primary);
}

.kv-row:last-child {
  border-bottom: none;
  padding-bottom: 0;
}

.card-footer {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.quick-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 10px;
}

.quick-tile {
  text-align: left;
  padding: 14px;
  border-radius: var(--radius-lg);
  border: 1px solid var(--border-primary);
  background: var(--bg-secondary);
  color: var(--text-primary);
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 5px;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.quick-tile:hover:not(:disabled) {
  border-color: var(--accent);
  background: var(--bg-hover);
}

.quick-name {
  font-size: 14px;
  font-weight: 600;
}

.quick-desc {
  font-size: 12px;
  color: var(--text-secondary);
  line-height: 1.45;
}
</style>

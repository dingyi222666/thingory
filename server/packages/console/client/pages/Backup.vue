<template>
  <k-layout>
    <template #header>备份与导出</template>
    <template #menu>
      <div class="tc-header-actions">
        <button type="button" class="tc-btn tc-btn-sm" :disabled="loading" @click="loadBackups">
          {{ loading ? '刷新中...' : '刷新' }}
        </button>
        <button type="button" class="tc-btn tc-btn-sm" :disabled="exporting" @click="handleExport">
          {{ exporting ? '打包中...' : '导出 .thingory.zip' }}
        </button>
        <button type="button" class="tc-btn tc-btn-primary tc-btn-sm" :disabled="backingUp" @click="handleBackup">
          {{ backingUp ? '备份中...' : '立即备份' }}
        </button>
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
          <button type="button" class="tc-btn tc-btn-ghost tc-btn-sm" @click="successMsg = ''">关闭</button>
        </div>

        <section class="tc-card">
          <h2 class="tc-card-title">
            <span>SQLite 快照备份（VACUUM INTO）</span>
            <span class="tc-badge">{{ backups.length }} 份</span>
          </h2>

          <div v-if="backups.length === 0" class="tc-muted empty-row">
            暂无快照文件，点击右上角「立即备份」生成一份一致性快照。
          </div>

          <div v-else class="tc-table-wrap">
            <table class="tc-table">
              <thead>
                <tr>
                  <th>文件名</th>
                  <th>大小</th>
                  <th>创建时间</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="b in backups" :key="b.file">
                  <td class="tc-mono">{{ b.file }}</td>
                  <td>{{ formatBytes(b.size) }}</td>
                  <td class="tc-muted">{{ formatDateTime(b.at) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <section class="tc-card">
          <h2 class="tc-card-title">
            <span>孤立附件清理（Blob GC）</span>
            <div class="tc-header-actions">
              <button type="button" class="tc-btn tc-btn-sm" :disabled="gcBusy" @click="runGc(true)">
                {{ gcBusy ? '扫描中...' : '预演扫描（Dry-Run）' }}
              </button>
              <button
                type="button"
                class="tc-btn tc-btn-danger tc-btn-sm"
                :disabled="gcBusy || !gcPreview || gcPreview.removed === 0"
                @click="gcConfirmOpen = true"
              >
                执行物理清理
              </button>
            </div>
          </h2>

          <p class="tc-muted gc-hint">
            仅清理超过 7 天保护期且未被任何物品（含软删记录）引用的附件文件。建议先执行预演扫描确认释放空间。
          </p>

          <div v-if="gcPreview" class="gc-result">
            <div class="gc-stat">
              <span class="tc-muted">扫描附件数</span>
              <strong>{{ gcPreview.scanned }}</strong>
            </div>
            <div class="gc-stat">
              <span class="tc-muted">{{ gcPreview.dryRun ? '可回收文件' : '已删除文件' }}</span>
              <strong>{{ gcPreview.removed }}</strong>
            </div>
            <div class="gc-stat">
              <span class="tc-muted">{{ gcPreview.dryRun ? '预计释放' : '实际释放' }}</span>
              <strong>{{ formatBytes(gcPreview.freedBytes) }}</strong>
            </div>
          </div>
        </section>
      </div>
    </div>

    <div v-if="gcConfirmOpen" class="tc-modal-mask" @click.self="gcConfirmOpen = false">
      <div class="tc-modal confirm-modal">
        <h2 class="tc-card-title"><span>确认清理孤立附件</span></h2>
        <p class="tc-muted">
          将永久删除 <strong>{{ gcPreview?.removed ?? 0 }}</strong> 个未引用文件，释放约
          <strong>{{ formatBytes(gcPreview?.freedBytes ?? 0) }}</strong> 磁盘空间。此操作不可撤销。
        </p>
        <div class="modal-actions">
          <button type="button" class="tc-btn" @click="gcConfirmOpen = false">取消</button>
          <button type="button" class="tc-btn tc-btn-danger" :disabled="gcBusy" @click="confirmGc">
            {{ gcBusy ? '清理中...' : '确认清理' }}
          </button>
        </div>
      </div>
    </div>
  </k-layout>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRpc } from '@cordisjs/client'
import { apiRequest, downloadExportZip, formatBytes, formatDateTime, type ConsoleRpc } from '../api'
import { getToken } from '../auth'

interface BackupItem {
  file: string
  size: number
  at: string
}

interface GcSummary {
  scanned: number
  removed: number
  freedBytes: number
  dryRun: boolean
}

const rpc = useRpc<ConsoleRpc>()
const backups = ref<BackupItem[]>([])
const loading = ref(false)
const backingUp = ref(false)
const exporting = ref(false)
const gcBusy = ref(false)
const gcConfirmOpen = ref(false)
const gcPreview = ref<GcSummary | null>(null)
const errorMsg = ref('')
const successMsg = ref('')

async function loadBackups() {
  loading.value = true
  errorMsg.value = ''
  try {
    const res = rpc.value?.listBackups
      ? await rpc.value.listBackups(getToken())
      : await apiRequest<{ backups: BackupItem[] }>('/api/v1/admin/backups')
    backups.value = res.backups ?? []
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : '加载备份清单失败'
  } finally {
    loading.value = false
  }
}

async function handleBackup() {
  backingUp.value = true
  errorMsg.value = ''
  successMsg.value = ''
  try {
    const res = rpc.value?.createBackup
      ? await rpc.value.createBackup(getToken())
      : await apiRequest<{ file: string; size: number }>('/api/v1/admin/backup', { method: 'POST' })
    successMsg.value = `快照创建成功：${res.file}（${formatBytes(res.size)}）`
    await loadBackups()
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : '备份失败'
  } finally {
    backingUp.value = false
  }
}

async function runGc(dryRun: boolean) {
  gcBusy.value = true
  errorMsg.value = ''
  successMsg.value = ''
  try {
    const res = rpc.value?.runGc
      ? await rpc.value.runGc(getToken(), dryRun)
      : await apiRequest<GcSummary>(`/api/v1/admin/gc-blobs?dryRun=${dryRun ? 'true' : 'false'}`, {
          method: 'POST',
        })
    gcPreview.value = res
    if (!dryRun) {
      successMsg.value = `已清理 ${res.removed} 个孤立附件，释放 ${formatBytes(res.freedBytes)}`
    }
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : 'Blob GC 失败'
  } finally {
    gcBusy.value = false
  }
}

async function confirmGc() {
  gcConfirmOpen.value = false
  await runGc(false)
}

async function handleExport() {
  exporting.value = true
  errorMsg.value = ''
  try {
    await downloadExportZip()
  } catch (err) {
    errorMsg.value = err instanceof Error ? err.message : '导出失败'
  } finally {
    exporting.value = false
  }
}

onMounted(() => {
  void loadBackups()
})
</script>

<style scoped>
.empty-row {
  padding: 20px 0;
  font-size: 13px;
}

.gc-hint {
  margin: 0 0 14px;
  font-size: 13px;
}

.gc-result {
  display: grid;
  grid-template-columns: repeat(3, minmax(120px, 1fr));
  gap: 12px;
}

.gc-stat {
  padding: 12px 14px;
  border-radius: var(--radius-lg);
  background: var(--bg-secondary);
  border: 1px solid var(--border-primary);
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12px;
}

.gc-stat strong {
  font-size: 20px;
  color: var(--text-primary);
}

.confirm-modal {
  max-width: 420px;
}

.modal-actions {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>

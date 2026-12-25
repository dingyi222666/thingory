<template>
  <k-layout>
    <template #header>物志 · 控制台登录</template>
    <div class="login-stage">
      <div class="tc-card login-box">
        <div class="login-brand">
          <div class="login-logo">物</div>
          <div>
            <h1 class="login-title">物志 Thingory</h1>
            <p class="login-sub">自托管个人物品账本控制台</p>
          </div>
        </div>

        <div class="login-tabs">
          <button
            type="button"
            class="login-tab"
            :class="{ active: mode === 'login' }"
            @click="switchMode('login')"
          >
            登录账号
          </button>
          <button
            type="button"
            class="login-tab"
            :class="{ active: mode === 'register' }"
            @click="switchMode('register')"
          >
            首次注册
          </button>
        </div>

        <form class="login-form" @submit.prevent="submit">
          <div class="tc-field">
            <label for="tc-email">邮箱</label>
            <input
              id="tc-email"
              v-model.trim="email"
              class="tc-input"
              type="email"
              autocomplete="email"
              placeholder="you@example.com"
              required
            />
          </div>

          <div class="tc-field">
            <label for="tc-password">密码</label>
            <input
              id="tc-password"
              v-model="password"
              class="tc-input"
              type="password"
              :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
              placeholder="至少 6 位字符"
              required
            />
          </div>

          <div v-if="errorMsg" class="tc-alert tc-alert-error">
            <span>{{ errorMsg }}</span>
          </div>

          <button type="submit" class="tc-btn tc-btn-primary login-submit" :disabled="loading">
            {{ loading ? '提交中...' : mode === 'login' ? '进入控制台' : '创建账号并登录' }}
          </button>
        </form>
      </div>
    </div>
  </k-layout>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from '@cordisjs/client'
import { ApiError, apiRequest } from '../api'
import { isAuthed, setSession } from '../auth'

const router = useRouter()
const mode = ref<'login' | 'register'>('login')
const email = ref('')
const password = ref('')
const loading = ref(false)
const errorMsg = ref('')

onMounted(() => {
  if (isAuthed.value) {
    void router.replace('/dashboard')
  }
})

function switchMode(next: 'login' | 'register') {
  mode.value = next
  errorMsg.value = ''
}

function friendlyError(err: unknown): string {
  if (err instanceof ApiError) {
    if (err.code === 'invalid_credentials') return '邮箱或密码不正确'
    if (err.code === 'email_exists') return '该邮箱已注册，请直接登录'
    if (err.code === 'invalid_body') return '请检查邮箱格式且密码不少于 6 位'
    return err.message
  }
  return err instanceof Error ? err.message : '请求失败，请检查服务状态'
}

async function submit() {
  if (!email.value || !password.value) return
  loading.value = true
  errorMsg.value = ''
  try {
    const endpoint = mode.value === 'login' ? '/api/v1/auth/login' : '/api/v1/auth/register'
    const res = await apiRequest<{ token: string; user?: { email?: string } }>(endpoint, {
      method: 'POST',
      skipAuth: true,
      body: JSON.stringify({ email: email.value, password: password.value }),
    })
    setSession(res.token, res.user?.email ?? email.value)
    await router.replace('/dashboard')
  } catch (err) {
    errorMsg.value = friendlyError(err)
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-stage {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  box-sizing: border-box;
  background: var(--bg-secondary);
}

.login-box {
  width: 100%;
  max-width: 390px;
  padding: 28px;
}

.login-brand {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 22px;
}

.login-logo {
  width: 44px;
  height: 44px;
  border-radius: 12px;
  background: var(--accent);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 20px;
  font-weight: 700;
  flex-shrink: 0;
}

.login-title {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
}

.login-sub {
  margin: 2px 0 0;
  font-size: 12px;
  color: var(--text-secondary);
}

.login-tabs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 4px;
  padding: 4px;
  border-radius: var(--radius-lg);
  background: var(--bg-tertiary);
  margin-bottom: 18px;
}

.login-tab {
  height: 32px;
  border: none;
  border-radius: var(--radius-md);
  background: transparent;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease;
}

.login-tab.active {
  background: var(--bg-elevated);
  color: var(--text-primary);
  box-shadow: var(--shadow-sm);
}

.login-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.login-submit {
  width: 100%;
  height: 38px;
  margin-top: 4px;
}
</style>

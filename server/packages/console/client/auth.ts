import { computed, ref } from 'vue'

const TOKEN_KEY = 'thingory.console.token'
const EMAIL_KEY = 'thingory.console.email'

function readStorage(key: string): string {
  try {
    return window.localStorage.getItem(key) ?? ''
  } catch {
    return ''
  }
}

export const tokenRef = ref<string>(readStorage(TOKEN_KEY))
export const emailRef = ref<string>(readStorage(EMAIL_KEY))
export const isAuthed = computed(() => tokenRef.value.length > 0)

export function getToken(): string {
  return tokenRef.value
}

export function setSession(token: string, email?: string): void {
  tokenRef.value = token
  try {
    window.localStorage.setItem(TOKEN_KEY, token)
    if (email !== undefined) {
      emailRef.value = email
      window.localStorage.setItem(EMAIL_KEY, email)
    }
  } catch {
    // ignore storage quota errors
  }
}

export function clearSession(): void {
  tokenRef.value = ''
  emailRef.value = ''
  try {
    window.localStorage.removeItem(TOKEN_KEY)
    window.localStorage.removeItem(EMAIL_KEY)
  } catch {
    // ignore
  }
}

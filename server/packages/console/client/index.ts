import type { Context } from '@cordisjs/client'
import './styles.css'
import { isAuthed } from './auth'
import { BackupIcon, DashboardIcon, ItemsIcon, KeyIcon, SparklesIcon } from './icons'
import Login from './pages/Login.vue'
import Dashboard from './pages/Dashboard.vue'
import Items from './pages/Items.vue'
import Intake from './pages/Intake.vue'
import Backup from './pages/Backup.vue'

export default function (ctx: Context) {
  const router = ctx.client.router.router

  router.beforeEach((to) => {
    if (to.path !== '/login' && !isAuthed.value) return '/login'
    if (to.path === '/login' && isAuthed.value) return '/dashboard'
  })

  // Replace Cordis built-in home route so `/` and the top activity item point cleanly to Thingory Dashboard
  const builtinHomeIdx = router.records.findIndex(
    (record) => record.path === '/' && record.name === 'home',
  )
  const [builtinHome] = builtinHomeIdx >= 0 ? router.records.splice(builtinHomeIdx, 1) : []

  ctx.client.router.page({
    id: 'home',
    path: '/dashboard',
    name: '总览',
    order: 1000,
    icon: DashboardIcon,
    component: Dashboard,
    disabled: () => !isAuthed.value,
  })

  ctx.client.router.page({
    id: 'thingory-items',
    path: '/items',
    name: '物品',
    order: 900,
    icon: ItemsIcon,
    component: Items,
    disabled: () => !isAuthed.value,
  })

  ctx.client.router.page({
    id: 'thingory-intake',
    path: '/intake',
    name: 'AI 入库',
    order: 850,
    icon: SparklesIcon,
    component: Intake,
    disabled: () => !isAuthed.value,
  })

  ctx.client.router.page({
    id: 'thingory-backup',
    path: '/backup',
    name: '备份与导出',
    order: 800,
    icon: BackupIcon,
    component: Backup,
    disabled: () => !isAuthed.value,
  })

  ctx.client.router.page({
    id: 'thingory-login',
    path: '/login',
    name: '登录',
    order: 950,
    icon: KeyIcon,
    component: Login,
    disabled: () => isAuthed.value,
  })

  const current = router.currentRoute.value
  if (current.path === '/' || (builtinHome && current.matched[0] === builtinHome)) {
    void router.replace(isAuthed.value ? '/dashboard' : '/login')
  }
}

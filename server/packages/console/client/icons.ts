import { defineComponent, h } from 'vue'

function makeIcon(paths: Array<{ d: string }>) {
  return defineComponent({
    name: 'ConsoleIcon',
    render() {
      return h(
        'svg',
        {
          viewBox: '0 0 24 24',
          width: '1em',
          height: '1em',
          fill: 'none',
          stroke: 'currentColor',
          'stroke-width': '1.8',
          'stroke-linecap': 'round',
          'stroke-linejoin': 'round',
        },
        paths.map((p) => h('path', { d: p.d })),
      )
    },
  })
}

export const DashboardIcon = makeIcon([
  { d: 'M3 13h8V3H3v10zm10 8h8V11h-8v10zM3 21h8v-6H3v6zm10-18v6h8V3h-8z' },
])

export const ItemsIcon = makeIcon([
  { d: 'M21 8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16Z' },
  { d: 'm3.3 7 8.7 5 8.7-5' },
  { d: 'M12 22V12' },
])

export const SparklesIcon = makeIcon([
  { d: 'm12 3-1.9 5.8a2 2 0 0 1-1.3 1.3L3 12l5.8 1.9a2 2 0 0 1 1.3 1.3L12 21l1.9-5.8a2 2 0 0 1 1.3-1.3L21 12l-5.8-1.9a2 2 0 0 1-1.3-1.3Z' },
])

export const BackupIcon = makeIcon([
  { d: 'M12 3a9 9 0 1 0 9 9' },
  { d: 'M12 7v5l3 2' },
  { d: 'M21 3v5h-5' },
])

export const KeyIcon = makeIcon([
  { d: 'M15 7a4 4 0 1 1-7.75 1.35L3 12.6V17h4v-2h2v-2h2l1.65-1.65A4 4 0 0 1 15 7Z' },
])

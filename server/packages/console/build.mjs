import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = dirname(fileURLToPath(import.meta.url))
const { build } = await import('@cordisjs/client/lib')

await build(resolve(root))
console.log('[console] client entry built to packages/console/dist')

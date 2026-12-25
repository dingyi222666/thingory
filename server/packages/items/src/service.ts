/**
 * items 插件 — ItemService（ctx.items）。
 *
 * items 写路径的领域核心：REST（items 路由）、sync.push、AI intake 都经这层写入，
 * 保证「新条目 + change_log 同事务」的语义只有一份实现。
 * 服务面（其它插件只经 ctx.items 消费，禁止 import 本文件）：
 *  - newUuid() / columns(input) / serverStateOf(row)：纯辅助；
 *  - insert(row)：插入 items 行并写 change_log（同事务），返回 rev。
 */
import { randomUUID } from 'node:crypto'
import type { Context } from 'cordis'
import { Service } from 'cordis'
import type { Database } from 'minato'
import type { ItemInput, ItemRow } from '@thingory/shared'
import { toMs } from '@thingory/shared'
import { commitChange } from '@thingory/shared'

// ItemInput 类型定义收进 @thingory/shared（sync 的 push LWW 按类型复用）；转发导出保兼容
export type { ItemInput }

declare module 'cordis' {
  interface Context {
    items: ItemService
  }
}

export class ItemService extends Service {
  static provide = 'items'
  static inject = ['db']

  constructor(ctx: Context) {
    super(ctx, 'items')
  }

  private get db(): Database {
    return this.ctx.db
  }

  newUuid(): string {
    return randomUUID()
  }

  /** 校验后的输入 → items 列（只覆盖调用方给出的字段；undefined = 不修改） */
  columns(input: ItemInput): Partial<ItemRow> {
    const cols: Partial<ItemRow> = {}
    if (input.name !== undefined) cols.name = input.name
    if (input.categoryId !== undefined) cols.categoryId = input.categoryId
    if (input.roomId !== undefined) cols.roomId = input.roomId
    if (input.tagIds !== undefined) cols.tagIds = input.tagIds
    if (input.purchasePrice !== undefined) cols.purchasePrice = input.purchasePrice
    if (input.currency !== undefined) cols.currency = input.currency
    if (input.purchaseAt !== undefined) {
      cols.purchaseAt = input.purchaseAt === null ? null : BigInt(Math.round(input.purchaseAt))
    }
    if (input.channel !== undefined) cols.channel = input.channel
    if (input.coverImageHash !== undefined) cols.coverImageHash = input.coverImageHash
    if (input.notes !== undefined) cols.notes = input.notes
    if (input.updatedAt !== undefined) cols.updatedAt = new Date(input.updatedAt)
    return cols
  }

  serverStateOf(row: ItemRow | undefined): { updatedAt: number; deletedAt: number | null } | null {
    if (!row) return null
    return {
      updatedAt: toMs(row.updatedAt) ?? 0,
      deletedAt: toMs(row.deletedAt),
    }
  }

  /** 新建（插入）一条 item 并写 change_log（row.userId 即归属用户），返回 rev */
  insert(row: ItemRow): Promise<number> {
    return commitChange(this.db, 'item', row.uuid, 'upsert', row.userId, async (tx) => {
      await tx.create('items', row as never)
    })
  }
}

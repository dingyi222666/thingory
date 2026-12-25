/**
 * Thingory — HTTP 路由层共享辅助（插件间共享的纯工具库，不属于任何插件）。
 *
 * 原身是 src/routes/helpers.ts 的 parseBody/sendError；鉴权相关辅助（authOf/uidOf/
 * requireUid）随鉴权域一起移入 auth 插件的 AuthService（插件间经 ctx.auth 服务
 * 调用，不共享 req 魔法属性的读取逻辑）。
 */
import type { Request, Response } from '@cordisjs/plugin-server'
import type { z } from 'zod'

export function sendError(res: Response, status: number, code: string, extra?: Record<string, unknown>): void {
  res.status = status
  res.json({ error: code, ...extra })
}

/** 解析并校验 JSON body；失败时已写好 4xx 响应并返回 undefined */
export async function parseBody<T extends z.ZodType>(
  req: Request, res: Response, schema: T,
): Promise<z.output<T> | undefined> {
  let raw: unknown
  try {
    raw = await req.json()
  } catch {
    sendError(res, 400, 'invalid_json')
    return undefined
  }
  const parsed = schema.safeParse(raw)
  if (!parsed.success) {
    sendError(res, 400, 'invalid_body', {
      issues: parsed.error.issues.map((i) => ({ path: i.path.join('.'), message: i.message })),
    })
    return undefined
  }
  return parsed.data
}

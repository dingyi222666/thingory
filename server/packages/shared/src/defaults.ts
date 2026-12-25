/**
 * Thingory 共享库 — 跨插件共享的运行时常量。
 *
 * DEFAULT_CATEGORIES 原居 database/models.ts：seed（database）与
 * 「小小记物」导入分类映射（export）两个插件都要消费，按「插件间只经 ctx 服务、
 * 不跨包深路径 import」的口径收进共享库；database/models.ts 转发导出以保兼容。
 */
export const DEFAULT_CATEGORIES = ['数码', '服饰', '家居', '户外', '其他'] as const

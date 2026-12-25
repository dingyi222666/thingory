// packages/shared/src/config.ts
import fs from "node:fs";
import path from "node:path";
var envFile = path.join(process.cwd(), ".env");
if (fs.existsSync(envFile)) {
  for (const line of fs.readFileSync(envFile, "utf8").split("\n")) {
    const m = line.match(/^\s*([A-Za-z0-9_]+)\s*=\s*(.*)\s*$/);
    if (m && process.env[m[1]] === void 0) {
      process.env[m[1]] = m[2].replace(/^["']|["']$/g, "");
    }
  }
}
var config = {
  host: process.env.HOST ?? "127.0.0.1",
  port: Number(process.env.PORT ?? 8787),
  /** HMAC 签名密钥 */
  secret: process.env.THINGORY_SECRET ?? "dev-secret",
  /** SQLite 相对路径（相对 cwd，由 ctx.baseUrl 解析） */
  dbPath: process.env.THINGS_DB ?? "./data/app.db",
  /** blobs 与 db 的根目录 */
  dataDir: process.env.THINGS_DATA ?? "./data"
};
var API = "/api/v1";

// packages/shared/src/defaults.ts
var DEFAULT_CATEGORIES = ["\u6570\u7801", "\u670D\u9970", "\u5BB6\u5C45", "\u6237\u5916", "\u5176\u4ED6"];

// packages/shared/src/validation.ts
import { z } from "zod";
var epochMs = z.union([z.number(), z.string()]).transform((v, ctx) => {
  if (typeof v === "number" && Number.isFinite(v)) return Math.round(v);
  if (typeof v === "string") {
    if (/^\d+$/.test(v)) return Number(v);
    const t = Date.parse(v);
    if (!Number.isNaN(t)) return t;
  }
  ctx.addIssue({ code: "custom", message: "invalid datetime (expect ISO string or epoch ms)" });
  return z.NEVER;
});
var registerSchema = z.object({
  email: z.string().email().max(255),
  password: z.string().min(6).max(128)
});
var loginSchema = z.object({
  email: z.string().max(255),
  password: z.string().min(1).max(128)
});
var itemInputSchema = z.object({
  name: z.string().min(1).max(200),
  categoryId: z.number().int().nullable().optional(),
  roomId: z.string().max(36).nullable().optional(),
  tagIds: z.array(z.number().int()).optional(),
  purchasePrice: z.number().int().min(0).nullable().optional(),
  currency: z.enum(["CNY", "USD"]).optional(),
  purchaseAt: epochMs.nullable().optional(),
  channel: z.string().max(100).nullable().optional(),
  coverImageHash: z.string().length(64).nullable().optional(),
  notes: z.string().max(1e4).nullable().optional(),
  /** LWW 时钟：POST 可省（服务端 now）；PUT / sync.push 必带 */
  updatedAt: epochMs.optional()
});
var pushItemChangeSchema = z.object({
  entity: z.literal("item"),
  op: z.enum(["upsert", "delete"]),
  data: z.object({
    uuid: z.string().min(1).max(36),
    name: z.string().min(1).max(200).optional(),
    categoryId: z.number().int().nullable().optional(),
    roomId: z.string().max(36).nullable().optional(),
    tagIds: z.array(z.number().int()).optional(),
    purchasePrice: z.number().int().min(0).nullable().optional(),
    currency: z.enum(["CNY", "USD"]).optional(),
    purchaseAt: epochMs.nullable().optional(),
    channel: z.string().max(100).nullable().optional(),
    coverImageHash: z.string().length(64).nullable().optional(),
    notes: z.string().max(1e4).nullable().optional(),
    updatedAt: epochMs
  })
});
var EVENT_TYPES = ["buy", "maintenance", "repair", "accessory", "sell"];
var eventInputSchema = z.object({
  type: z.enum(EVENT_TYPES),
  amount: z.number().int().min(0),
  /** 缺省 = 服务端 now */
  occurredAt: epochMs.optional(),
  note: z.string().max(1e3).nullable().optional()
});
var pushEventChangeSchema = z.object({
  entity: z.literal("item_event"),
  op: z.enum(["upsert", "delete"]),
  data: z.object({
    uuid: z.string().min(1).max(36),
    itemUuid: z.string().min(1).max(36).optional(),
    type: z.enum(EVENT_TYPES).optional(),
    amount: z.number().int().min(0).optional(),
    occurredAt: epochMs,
    note: z.string().max(1e3).nullable().optional()
  })
});
var pushSchema = z.object({
  changes: z.array(z.discriminatedUnion("entity", [pushItemChangeSchema, pushEventChangeSchema])).max(1e3)
});
var blobCheckSchema = z.object({
  hashes: z.array(z.string().regex(/^[0-9a-f]{64}$/)).max(1e3)
});
var sha256Pattern = /^[0-9a-f]{64}$/;

// packages/shared/src/serialize.ts
function toMs(value) {
  if (value === null || value === void 0) return null;
  if (value instanceof Date) {
    const t = value.getTime();
    return Number.isFinite(t) ? t : null;
  }
  if (typeof value === "bigint") return Number(value);
  if (typeof value === "number" && Number.isFinite(value)) return Math.round(value);
  if (typeof value === "string") {
    if (/^\d+$/.test(value)) return Number(value);
    const t = Date.parse(value);
    return Number.isNaN(t) ? null : t;
  }
  return null;
}
function msToIso(value) {
  const t = toMs(value);
  return t === null ? null : new Date(t).toISOString();
}
function serializeItem(row) {
  return {
    uuid: row.uuid,
    name: row.name,
    categoryId: row.categoryId ?? null,
    roomId: row.roomId ?? null,
    tagIds: Array.isArray(row.tagIds) ? row.tagIds : [],
    purchasePrice: row.purchasePrice ?? null,
    currency: row.currency ?? "CNY",
    purchaseAt: toMs(row.purchaseAt),
    channel: row.channel ?? null,
    coverImageHash: row.coverImageHash ?? null,
    notes: row.notes ?? null,
    createdAt: msToIso(row.createdAt),
    updatedAt: msToIso(row.updatedAt),
    deletedAt: msToIso(row.deletedAt)
  };
}
function serializeItemEvent(row) {
  return {
    uuid: row.uuid,
    itemUuid: row.itemUuid,
    type: row.type,
    /** 最小货币单位，恒为非负正数；方向（支出/收入）由 type 表达 */
    amount: row.amount ?? 0,
    occurredAt: toMs(row.occurredAt),
    note: row.note ?? null
  };
}

// packages/shared/src/lww.ts
function lwwDecide(op, incomingUpdatedAt, server) {
  if (!Number.isFinite(incomingUpdatedAt)) {
    return { accepted: false, write: "none", reason: "invalid" };
  }
  if (op !== "upsert" && op !== "delete") {
    return { accepted: false, write: "none", reason: "unknown_entity" };
  }
  if (server === null) {
    if (op === "upsert") return { accepted: true, write: "insert" };
    return { accepted: true, write: "log" };
  }
  if (op === "delete") {
    if (server.deletedAt !== null) return { accepted: true, write: "none" };
    if (incomingUpdatedAt >= server.updatedAt) {
      return { accepted: true, write: "tombstone" };
    }
    return { accepted: false, write: "none", reason: "stale" };
  }
  if (incomingUpdatedAt > server.updatedAt) {
    return { accepted: true, write: server.deletedAt !== null ? "resurrect" : "update" };
  }
  return { accepted: false, write: "none", reason: "stale" };
}

// packages/shared/src/lib/http.ts
function sendError(res, status, code, extra) {
  res.status = status;
  res.json({ error: code, ...extra });
}
async function parseBody(req, res, schema) {
  let raw;
  try {
    raw = await req.json();
  } catch {
    sendError(res, 400, "invalid_json");
    return void 0;
  }
  const parsed = schema.safeParse(raw);
  if (!parsed.success) {
    sendError(res, 400, "invalid_body", {
      issues: parsed.error.issues.map((i) => ({ path: i.path.join("."), message: i.message }))
    });
    return void 0;
  }
  return parsed.data;
}

// packages/shared/src/lib/changelog.ts
async function maxRev(db) {
  const [last] = await db.get("change_log", {}, { sort: { rev: "desc" }, limit: 1 });
  return last ? last.rev : 0;
}
async function latestRevOf(db, uuid, userId) {
  const [last] = await db.get("change_log", { uuid, userId }, { sort: { rev: "desc" }, limit: 1 });
  return last ? last.rev : 0;
}
async function commitChange(db, entity, uuid, op, userId, write) {
  let rev = 0;
  await db.transact(async (tx) => {
    await write(tx);
    const log = await tx.create("change_log", { entity, uuid, op, at: /* @__PURE__ */ new Date(), userId });
    rev = log.rev;
  });
  return rev;
}

// packages/shared/src/lib/mask.ts
import sharp from "sharp";
function decodeDataUrl(mask) {
  const i = mask.indexOf("base64,");
  const b64 = i >= 0 ? mask.slice(i + "base64,".length) : mask;
  return Buffer.from(b64, "base64");
}
async function applyMask(src, maskPng, opts = {}) {
  const meta = await sharp(src).metadata();
  const width = meta.width;
  const height = meta.height;
  if (!width || !height) throw new Error("applyMask: \u65E0\u6CD5\u8BFB\u53D6\u6E90\u56FE\u5C3A\u5BF8");
  const alpha = await sharp(maskPng, { failOn: "none" }).flatten({ background: { r: 0, g: 0, b: 0 } }).greyscale().resize(width, height, { fit: "fill" }).blur(1.2).raw().toBuffer();
  const base = await sharp(src).removeAlpha().png().toBuffer();
  let joined = await sharp(base).joinChannel(alpha, { raw: { width, height, channels: 1 } }).png().toBuffer();
  if (opts.trim) {
    joined = await sharp(joined).trim({ background: { r: 0, g: 0, b: 0, alpha: 0 }, threshold: 8 }).png().toBuffer();
  }
  return joined;
}
function clamp(n, lo, hi) {
  return Math.min(hi, Math.max(lo, n));
}
async function cropByBox(src, box2d) {
  const meta = await sharp(src).metadata();
  const W = meta.width;
  const H = meta.height;
  if (!W || !H) throw new Error("cropByBox: \u65E0\u6CD5\u8BFB\u53D6\u6E90\u56FE\u5C3A\u5BF8");
  const [ymin, xmin, ymax, xmax] = box2d;
  const left = clamp(Math.round(xmin / 1e3 * W), 0, W - 1);
  const top = clamp(Math.round(ymin / 1e3 * H), 0, H - 1);
  const right = clamp(Math.round(xmax / 1e3 * W), left + 1, W);
  const bottom = clamp(Math.round(ymax / 1e3 * H), top + 1, H);
  return sharp(src).extract({ left, top, width: right - left, height: bottom - top }).png().toBuffer();
}
export {
  API,
  DEFAULT_CATEGORIES,
  EVENT_TYPES,
  applyMask,
  blobCheckSchema,
  commitChange,
  config,
  cropByBox,
  decodeDataUrl,
  eventInputSchema,
  itemInputSchema,
  latestRevOf,
  loginSchema,
  lwwDecide,
  maxRev,
  msToIso,
  parseBody,
  pushEventChangeSchema,
  pushItemChangeSchema,
  pushSchema,
  registerSchema,
  sendError,
  serializeItem,
  serializeItemEvent,
  sha256Pattern,
  toMs
};
//# sourceMappingURL=index.js.map

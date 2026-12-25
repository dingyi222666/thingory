// packages/database/src/index.ts
import Minato from "minato";
import SQLiteDriver from "@minatojs/driver-sqlite";

// packages/database/src/models.ts
import { DEFAULT_CATEGORIES } from "@thingory/shared";
function defineModels(ctx) {
  const model = ctx.get("model", false);
  model.extend("users", {
    id: { type: "integer", initial: 1 },
    email: { type: "string", length: 255 },
    passHash: { type: "string", length: 128 },
    salt: { type: "string", length: 32 },
    createdAt: "timestamp"
  }, { primary: "id", autoInc: true, unique: ["email"] });
  model.extend("items", {
    uuid: { type: "string", length: 36 },
    userId: { type: "integer" },
    name: { type: "string", length: 200 },
    categoryId: { type: "integer", nullable: true },
    roomId: { type: "string", length: 36, nullable: true },
    tagIds: { type: "json", initial: [] },
    purchasePrice: { type: "integer", nullable: true },
    currency: { type: "string", length: 8, initial: "CNY" },
    purchaseAt: { type: "bigint", nullable: true },
    channel: { type: "string", length: 100, nullable: true },
    coverImageHash: { type: "string", length: 64, nullable: true },
    notes: { type: "text", nullable: true },
    createdAt: "timestamp",
    updatedAt: "timestamp",
    deletedAt: { type: "timestamp", nullable: true }
  }, { primary: "uuid", autoInc: false });
  model.extend("item_events", {
    uuid: { type: "string", length: 36 },
    itemUuid: { type: "string", length: 36 },
    userId: { type: "integer" },
    type: { type: "string", length: 32 },
    amount: { type: "integer", initial: 0 },
    occurredAt: "timestamp",
    note: { type: "text", nullable: true }
  }, { primary: "uuid", autoInc: false });
  model.extend("change_log", {
    rev: { type: "integer", initial: 1 },
    entity: { type: "string", length: 32 },
    uuid: { type: "string", length: 36 },
    op: { type: "string", length: 8 },
    at: "timestamp",
    userId: { type: "integer" }
  }, { primary: "rev", autoInc: true });
  model.extend("blobs_meta", {
    hash: { type: "string", length: 64 },
    size: { type: "integer", initial: 0 },
    mime: { type: "string", length: 100, initial: "application/octet-stream" },
    // W1.2：blob GC 判龄依据。可空：旧库经 ALTER 补列后旧行为 NULL；
    // 新上传路径（blobs 插件 BlobService.put）已写入该列。
    createdAt: { type: "timestamp", nullable: true }
  }, { primary: "hash", autoInc: false });
  model.extend("refresh_revocations", {
    tokenHash: { type: "string", length: 64 },
    revokedAt: "timestamp"
  }, { primary: "tokenHash", autoInc: false });
  model.extend("categories", {
    id: { type: "integer", initial: 1 },
    name: { type: "string", length: 100 },
    createdAt: "timestamp"
  }, { primary: "id", autoInc: true, unique: ["name"] });
}
async function seedCategories(ctx) {
  const db = ctx.get("database", false);
  const existing = await db.get("categories", {});
  if (existing.length > 0) return;
  for (const name2 of DEFAULT_CATEGORIES) {
    await db.create("categories", { name: name2, createdAt: /* @__PURE__ */ new Date() });
  }
  ctx.logger("core-database").info("seeded default categories: %s", DEFAULT_CATEGORIES.join("/"));
}

// packages/database/src/index.ts
var name = "core-database";
var inject = [];
function apply(ctx, config) {
  void bootstrap(ctx, config).catch((err) => {
    ctx.logger("core-database").error(err);
  });
}
async function bootstrap(ctx, config) {
  const dbPath = config.path ?? process.env.THINGS_DB ?? "./data/app.db";
  await ctx.plugin(Minato);
  await ctx.plugin(SQLiteDriver, { path: dbPath });
  defineModels(ctx);
  if (config.seed !== false) await seedCategories(ctx);
  ctx.provide("db", ctx.get("database"));
  ctx.logger("core-database").info("sqlite ready: %s", dbPath);
}
export {
  apply,
  defineModels,
  inject,
  name,
  seedCategories
};
//# sourceMappingURL=index.js.map

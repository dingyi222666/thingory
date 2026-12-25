// packages/items/src/service.ts
import { randomUUID } from "node:crypto";
import { Service } from "cordis";
import { toMs } from "@thingory/shared";
import { commitChange } from "@thingory/shared";
var ItemService = class extends Service {
  static provide = "items";
  static inject = ["db"];
  constructor(ctx) {
    super(ctx, "items");
  }
  get db() {
    return this.ctx.db;
  }
  newUuid() {
    return randomUUID();
  }
  /** 校验后的输入 → items 列（只覆盖调用方给出的字段；undefined = 不修改） */
  columns(input) {
    const cols = {};
    if (input.name !== void 0) cols.name = input.name;
    if (input.categoryId !== void 0) cols.categoryId = input.categoryId;
    if (input.roomId !== void 0) cols.roomId = input.roomId;
    if (input.tagIds !== void 0) cols.tagIds = input.tagIds;
    if (input.purchasePrice !== void 0) cols.purchasePrice = input.purchasePrice;
    if (input.currency !== void 0) cols.currency = input.currency;
    if (input.purchaseAt !== void 0) {
      cols.purchaseAt = input.purchaseAt === null ? null : BigInt(Math.round(input.purchaseAt));
    }
    if (input.channel !== void 0) cols.channel = input.channel;
    if (input.coverImageHash !== void 0) cols.coverImageHash = input.coverImageHash;
    if (input.notes !== void 0) cols.notes = input.notes;
    if (input.updatedAt !== void 0) cols.updatedAt = new Date(input.updatedAt);
    return cols;
  }
  serverStateOf(row) {
    if (!row) return null;
    return {
      updatedAt: toMs(row.updatedAt) ?? 0,
      deletedAt: toMs(row.deletedAt)
    };
  }
  /** 新建（插入）一条 item 并写 change_log（row.userId 即归属用户），返回 rev */
  insert(row) {
    return commitChange(this.db, "item", row.uuid, "upsert", row.userId, async (tx) => {
      await tx.create("items", row);
    });
  }
};

// packages/items/src/routes.ts
import { serializeItem } from "@thingory/shared";
import { lwwDecide } from "@thingory/shared";
import { parseBody, sendError } from "@thingory/shared";
import { itemInputSchema } from "@thingory/shared";
function registerItemRoutes(ctx) {
  const db = () => ctx.db;
  const auth = () => ctx.auth;
  const items = () => ctx.items;
  ctx.server.get("/api/v1/items", async (req, res) => {
    const uid = auth().requireUid(req, res);
    if (uid === void 0) return;
    const since = Number(req.query.get("since") ?? "0") || 0;
    const logs = await db().get("change_log", { rev: { $gt: since }, userId: uid });
    const uuids = [...new Set(logs.map((l) => l.uuid))];
    const rows = uuids.length ? await db().get("items", { uuid: { $in: uuids }, userId: uid }) : [];
    const list = rows.filter((r) => r.deletedAt === null).map(serializeItem);
    const [last] = await db().get("change_log", {}, { sort: { rev: "desc" }, limit: 1 });
    res.json({ items: list, cursor: last ? last.rev : 0 });
  });
  ctx.server.post("/api/v1/items", async (req, res) => {
    const uid = auth().requireUid(req, res);
    if (uid === void 0) return;
    const body = await parseBody(req, res, itemInputSchema);
    if (!body) return;
    const input = body;
    const now = Date.now();
    const row = {
      uuid: items().newUuid(),
      userId: uid,
      name: input.name,
      categoryId: input.categoryId ?? null,
      roomId: input.roomId ?? null,
      tagIds: input.tagIds ?? [],
      purchasePrice: input.purchasePrice ?? null,
      currency: input.currency ?? "CNY",
      purchaseAt: input.purchaseAt == null ? null : BigInt(Math.round(input.purchaseAt)),
      channel: input.channel ?? null,
      coverImageHash: input.coverImageHash ?? null,
      notes: input.notes ?? null,
      createdAt: new Date(now),
      updatedAt: new Date(input.updatedAt ?? now),
      deletedAt: null
    };
    await items().insert(row);
    res.status = 201;
    res.json(serializeItem(row));
  });
  ctx.server.get("/api/v1/items/:uuid", async (req, res) => {
    const uid = auth().requireUid(req, res);
    if (uid === void 0) return;
    const { uuid } = req.params;
    const [row] = await db().get("items", { uuid, userId: uid });
    if (!row || row.deletedAt !== null) {
      sendError(res, 404, "not_found");
      return;
    }
    res.json(serializeItem(row));
  });
  ctx.server.put("/api/v1/items/:uuid", async (req, res) => {
    const uid = auth().requireUid(req, res);
    if (uid === void 0) return;
    const { uuid } = req.params;
    const body = await parseBody(req, res, itemInputSchema);
    if (!body) return;
    const input = body;
    if (input.updatedAt === void 0) {
      sendError(res, 400, "updatedAt_required", { detail: "PUT must carry updatedAt for LWW" });
      return;
    }
    const [row] = await db().get("items", { uuid, userId: uid });
    if (!row || row.deletedAt !== null) {
      sendError(res, 404, "not_found");
      return;
    }
    const decision = lwwDecide("upsert", input.updatedAt, items().serverStateOf(row));
    if (!decision.accepted) {
      sendError(res, 409, "stale_update", { server: serializeItem(row) });
      return;
    }
    const cols = { ...items().columns(input), updatedAt: new Date(input.updatedAt) };
    await db().transact(async (tx) => {
      await tx.set("items", { uuid, userId: uid }, cols);
      await tx.create("change_log", { entity: "item", uuid, op: "upsert", userId: uid });
    });
    res.json(serializeItem({ ...row, ...cols }));
  });
  ctx.server.delete("/api/v1/items/:uuid", async (req, res) => {
    const uid = auth().requireUid(req, res);
    if (uid === void 0) return;
    const { uuid } = req.params;
    const [row] = await db().get("items", { uuid, userId: uid });
    if (!row) {
      sendError(res, 404, "not_found");
      return;
    }
    if (row.deletedAt !== null) {
      res.json({ uuid, deletedAt: serializeItem(row).deletedAt });
      return;
    }
    const now = /* @__PURE__ */ new Date();
    await db().transact(async (tx) => {
      await tx.set("items", { uuid, userId: uid }, { deletedAt: now, updatedAt: now });
      await tx.create("change_log", { entity: "item", uuid, op: "delete", userId: uid });
    });
    res.json({ uuid, deletedAt: now.toISOString() });
  });
  ctx.server.get("/api/v1/categories", async (_req, res) => {
    const rows = await db().get("categories", {}, { sort: { id: "asc" } });
    res.json({ categories: rows.map((r) => ({ id: r.id, name: r.name })) });
  });
}

// packages/items/src/events.ts
import { randomUUID as randomUUID2 } from "node:crypto";
import { serializeItemEvent } from "@thingory/shared";
import { commitChange as commitChange2 } from "@thingory/shared";
import { parseBody as parseBody2, sendError as sendError2 } from "@thingory/shared";
import { eventInputSchema } from "@thingory/shared";
function registerEventRoutes(ctx) {
  const db = () => ctx.db;
  const auth = () => ctx.auth;
  async function ownedLiveItem(uuid, userId) {
    const [item] = await db().get("items", { uuid, userId });
    if (!item || item.deletedAt !== null) {
      return void 0;
    }
    return item;
  }
  ctx.server.post("/api/v1/items/:uuid/events", async (req, res) => {
    const uid = auth().requireUid(req, res);
    if (uid === void 0) return;
    const { uuid } = req.params;
    const item = await ownedLiveItem(uuid, uid);
    if (!item) {
      sendError2(res, 404, "not_found");
      return;
    }
    const body = await parseBody2(req, res, eventInputSchema);
    if (!body) return;
    const now = Date.now();
    const row = {
      uuid: randomUUID2(),
      itemUuid: uuid,
      userId: uid,
      type: body.type,
      amount: body.amount,
      occurredAt: new Date(body.occurredAt ?? now),
      note: body.note ?? null
    };
    await commitChange2(db(), "item_event", row.uuid, "upsert", uid, async (tx) => {
      await tx.create("item_events", row);
    });
    res.status = 201;
    res.json(serializeItemEvent(row));
  });
  ctx.server.get("/api/v1/items/:uuid/events", async (req, res) => {
    const uid = auth().requireUid(req, res);
    if (uid === void 0) return;
    const { uuid } = req.params;
    const item = await ownedLiveItem(uuid, uid);
    if (!item) {
      sendError2(res, 404, "not_found");
      return;
    }
    const rows = await db().get("item_events", { itemUuid: uuid, userId: uid }, {
      sort: { occurredAt: "asc" }
    });
    res.json({ events: rows.map(serializeItemEvent) });
  });
  ctx.server.delete("/api/v1/events/:uuid", async (req, res) => {
    const uid = auth().requireUid(req, res);
    if (uid === void 0) return;
    const { uuid } = req.params;
    const [row] = await db().get("item_events", { uuid, userId: uid });
    if (!row) {
      sendError2(res, 404, "not_found");
      return;
    }
    await commitChange2(db(), "item_event", uuid, "delete", uid, async (tx) => {
      await tx.remove("item_events", { uuid, userId: uid });
    });
    res.json({ uuid, itemUuid: row.itemUuid, deleted: true });
  });
}

// packages/items/src/index.ts
var name = "items";
var inject = ["db", "server", "auth"];
function apply(ctx) {
  new ItemService(ctx);
  registerItemRoutes(ctx);
  registerEventRoutes(ctx);
  ctx.logger("items").info("items routes ready");
}
export {
  ItemService,
  apply,
  inject,
  name
};
//# sourceMappingURL=index.js.map

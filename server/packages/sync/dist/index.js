// packages/sync/src/index.ts
import { lwwDecide } from "@thingory/shared";
import { msToIso, serializeItem, serializeItemEvent, toMs } from "@thingory/shared";
import { latestRevOf, maxRev, commitChange } from "@thingory/shared";
import { parseBody } from "@thingory/shared";
import { pushSchema } from "@thingory/shared";
var name = "sync";
var inject = ["db", "server", "auth", "items"];
async function pushEventChange(db, uid, change) {
  const { uuid } = change.data;
  const [row] = await db.get("item_events", { uuid, userId: uid });
  const serverState = row ? { updatedAt: toMs(row.occurredAt) ?? 0, deletedAt: null } : null;
  const decision = lwwDecide(change.op, change.data.occurredAt, serverState);
  if (!decision.accepted) {
    return {
      uuid,
      accepted: false,
      reason: decision.reason,
      serverRev: row ? await latestRevOf(db, uuid, uid) : await maxRev(db)
    };
  }
  switch (decision.write) {
    case "insert": {
      const { itemUuid, type, amount } = change.data;
      if (!itemUuid || !type || amount === void 0) {
        return { uuid, accepted: false, reason: "invalid", serverRev: await maxRev(db) };
      }
      const [item] = await db.get("items", { uuid: itemUuid, userId: uid });
      if (!item) {
        return { uuid, accepted: false, reason: "invalid", serverRev: await maxRev(db) };
      }
      const rev = await commitChange(db, "item_event", uuid, "upsert", uid, async (tx) => {
        await tx.create("item_events", {
          uuid,
          itemUuid,
          userId: uid,
          type,
          amount,
          occurredAt: new Date(change.data.occurredAt),
          note: change.data.note ?? null
        });
      });
      return { uuid, accepted: true, serverRev: rev };
    }
    case "update": {
      const cols = {
        type: change.data.type ?? row.type,
        amount: change.data.amount ?? row.amount,
        occurredAt: new Date(change.data.occurredAt),
        note: change.data.note !== void 0 ? change.data.note : row.note
      };
      const rev = await commitChange(db, "item_event", uuid, "upsert", uid, async (tx) => {
        await tx.set("item_events", { uuid, userId: uid }, cols);
      });
      return { uuid, accepted: true, serverRev: rev };
    }
    case "tombstone":
    case "log": {
      const rev = await commitChange(db, "item_event", uuid, "delete", uid, async (tx) => {
        if (decision.write === "tombstone") {
          await tx.remove("item_events", { uuid, userId: uid });
        }
      });
      return { uuid, accepted: true, serverRev: rev };
    }
    default: {
      return { uuid, accepted: true, serverRev: row ? await latestRevOf(db, uuid, uid) : await maxRev(db) };
    }
  }
}
function apply(ctx) {
  const db = () => ctx.db;
  const auth = () => ctx.auth;
  const items = () => ctx.items;
  ctx.server.post("/api/v1/sync/push", async (req, res) => {
    const uid = auth().requireUid(req, res);
    if (uid === void 0) return;
    const body = await parseBody(req, res, pushSchema);
    if (!body) return;
    const results = [];
    for (const change of body.changes) {
      const { uuid } = change.data;
      if (change.entity === "item_event") {
        results.push(await pushEventChange(db(), uid, change));
        continue;
      }
      if (change.entity !== "item") {
        results.push({ uuid, accepted: false, reason: "unknown_entity", serverRev: await maxRev(db()) });
        continue;
      }
      const [row] = await db().get("items", { uuid, userId: uid });
      const decision = lwwDecide(change.op, change.data.updatedAt, items().serverStateOf(row));
      if (!decision.accepted) {
        results.push({
          uuid,
          accepted: false,
          reason: decision.reason,
          serverRev: row ? await latestRevOf(db(), uuid, uid) : await maxRev(db())
        });
        continue;
      }
      const input = change.data;
      let rev;
      switch (decision.write) {
        case "insert": {
          if (!input.name) {
            results.push({ uuid, accepted: false, reason: "invalid", serverRev: await maxRev(db()) });
            break;
          }
          const [occupied] = await db().get("items", { uuid });
          if (occupied) {
            results.push({ uuid, accepted: false, reason: "uuid_conflict", serverRev: await maxRev(db()) });
            break;
          }
          const now = Date.now();
          const newRow = {
            uuid,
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
            createdAt: new Date(change.data.updatedAt || now),
            updatedAt: new Date(change.data.updatedAt),
            deletedAt: null
          };
          rev = await items().insert(newRow);
          results.push({ uuid, accepted: true, serverRev: rev });
          break;
        }
        case "update":
        case "resurrect": {
          const cols = {
            ...items().columns(input),
            updatedAt: new Date(change.data.updatedAt),
            deletedAt: null
          };
          rev = await commitChange(db(), "item", uuid, "upsert", uid, async (tx) => {
            await tx.set("items", { uuid, userId: uid }, cols);
          });
          results.push({ uuid, accepted: true, serverRev: rev });
          break;
        }
        case "tombstone": {
          const at = new Date(change.data.updatedAt);
          rev = await commitChange(db(), "item", uuid, "delete", uid, async (tx) => {
            await tx.set("items", { uuid, userId: uid }, { deletedAt: at, updatedAt: at });
          });
          results.push({ uuid, accepted: true, serverRev: rev });
          break;
        }
        case "log": {
          rev = await commitChange(db(), "item", uuid, "delete", uid, async () => {
          });
          results.push({ uuid, accepted: true, serverRev: rev });
          break;
        }
        default: {
          rev = row ? await latestRevOf(db(), uuid, uid) : await maxRev(db());
          results.push({ uuid, accepted: true, serverRev: rev });
        }
      }
    }
    res.json({ results });
  });
  ctx.server.get("/api/v1/sync/pull", async (req, res) => {
    const uid = auth().requireUid(req, res);
    if (uid === void 0) return;
    const since = Number(req.query.get("since") ?? "0") || 0;
    const limitRaw = Number(req.query.get("limit") ?? "500") || 500;
    const limit = Math.min(Math.max(Math.trunc(limitRaw), 1), 1e3);
    const logs = await db().get("change_log", { rev: { $gt: since } }, {
      sort: { rev: "asc" },
      limit
    });
    const mine = logs.filter((l) => l.userId === uid);
    const changes = [];
    for (const log of mine) {
      if (log.entity === "item_event") {
        if (log.op === "delete") {
          const [ev2] = await db().get("item_events", { uuid: log.uuid, userId: uid });
          changes.push({
            rev: log.rev,
            entity: log.entity,
            uuid: log.uuid,
            op: "delete",
            data: { uuid: log.uuid, itemUuid: ev2?.itemUuid ?? null, deletedAt: msToIso(log.at) }
          });
          continue;
        }
        const [ev] = await db().get("item_events", { uuid: log.uuid, userId: uid });
        if (!ev) continue;
        changes.push({ rev: log.rev, entity: log.entity, uuid: log.uuid, op: "upsert", data: serializeItemEvent(ev) });
        continue;
      }
      if (log.op === "delete") {
        const [row2] = await db().get("items", { uuid: log.uuid, userId: uid });
        changes.push({
          rev: log.rev,
          entity: log.entity,
          uuid: log.uuid,
          op: "delete",
          data: { uuid: log.uuid, deletedAt: msToIso(row2?.deletedAt ?? log.at) }
        });
        continue;
      }
      const [row] = await db().get("items", { uuid: log.uuid, userId: uid });
      if (!row) continue;
      changes.push({ rev: log.rev, entity: log.entity, uuid: log.uuid, op: "upsert", data: serializeItem(row) });
    }
    const scannedRev = logs.length > 0 ? logs[logs.length - 1].rev : await maxRev(db());
    const cursor = Math.max(scannedRev, since);
    res.json({ changes, cursor });
  });
  ctx.logger("sync").info("sync routes ready");
}
export {
  apply,
  inject,
  name
};
//# sourceMappingURL=index.js.map

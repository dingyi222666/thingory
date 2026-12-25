// packages/console/src/index.ts
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { getAiStatus } from "@thingory/ai";
import { BACKUP_KEEP, backupDir, listBackups, runBackup, runBlobGc } from "@thingory/backup";
var name = "console";
var inject = ["webui", "db", "auth"];
var STATS_INTERVAL_MS = 3e4;
var STATS_CHANGED_EVENT = "thingory:stats-changed";
var PKG_ROOT = fileURLToPath(new URL("..", import.meta.url));
function ensureAdmin(ctx, token) {
  const result = typeof token === "string" && token !== "" ? ctx.auth.verify(token) : { ok: false };
  if (!result.ok || result.payload.typ !== "access") {
    throw new Error("unauthorized");
  }
  return result.payload;
}
function apply(ctx, config = {}) {
  const logger = ctx.logger("thingory:console");
  const dataDir = path.resolve(process.cwd(), config.dataDir ?? process.env.THINGS_DATA ?? "./data");
  const dir = backupDir(dataDir);
  const keep = config.keep ?? BACKUP_KEEP;
  async function readStats() {
    const [items, events, blobs, backups] = await Promise.all([
      ctx.db.get("items", {}, { fields: ["uuid", "deletedAt"] }),
      ctx.db.get("item_events", {}, { fields: ["uuid"] }),
      ctx.db.get("blobs_meta", {}, { fields: ["hash"] }),
      listBackups(dir)
    ]);
    return {
      items: items.filter((r) => !r.deletedAt).length,
      events: events.length,
      blobs: blobs.length,
      backups: backups.length,
      ai: getAiStatus(),
      atMs: Date.now()
    };
  }
  const entry = ctx.webui.addEntry(
    {
      baseUrl: import.meta.url,
      source: pathToFileURL(path.join(PKG_ROOT, "client/index.ts")).href,
      manifest: pathToFileURL(path.join(PKG_ROOT, "dist/manifest.json")).href,
      modulePath: "thingory-console",
      routes: ["/login", "/dashboard", "/items{/*path}", "/intake", "/backup{/*path}"]
    },
    {
      app: "thingory-console",
      stats: null,
      async refreshStats(token) {
        ensureAdmin(ctx, token);
        const s = await readStats();
        entry.mutate((d) => {
          d.stats = s;
        });
        return s;
      },
      async listBackups(token) {
        ensureAdmin(ctx, token);
        return { backups: await listBackups(dir) };
      },
      async createBackup(token) {
        ensureAdmin(ctx, token);
        const result = await runBackup(ctx, "manual", dir, /* @__PURE__ */ new Date(), keep);
        ctx.emit(STATS_CHANGED_EVENT);
        return result;
      },
      async runGc(token, dryRun) {
        ensureAdmin(ctx, token);
        const result = await runBlobGc(ctx, { dryRun: dryRun === true, dataDir });
        ctx.emit(STATS_CHANGED_EVENT);
        return result;
      }
    }
  );
  const pushStats = () => readStats().then((stats) => {
    entry.mutate((d) => {
      d.stats = stats;
    });
  }).catch((err) => {
    logger.warn("stats refresh failed: %s", err);
  });
  void pushStats();
  const timer = setInterval(() => void pushStats(), STATS_INTERVAL_MS);
  timer.unref?.();
  ctx.on("dispose", () => clearInterval(timer));
  ctx.on(STATS_CHANGED_EVENT, () => void pushStats());
  logger.info("console webui entry ready (modulePath=thingory-console)");
}
export {
  apply,
  inject,
  name
};
//# sourceMappingURL=index.js.map

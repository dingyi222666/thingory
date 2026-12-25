// packages/backup/src/index.ts
import path3 from "node:path";

// packages/backup/src/core.ts
import fs from "node:fs";
import fsp from "node:fs/promises";
import path from "node:path";
import { config } from "@thingory/shared";
var BACKUP_KEEP = 14;
var BACKUP_INTERVAL_MS = 24 * 60 * 60 * 1e3;
function dbOf(ctx) {
  const db = ctx.get("db", false);
  return db ?? ctx.database;
}
function backupDir(dataDir = config.dataDir) {
  return path.resolve(process.cwd(), dataDir, "backups");
}
function backupFileName(d) {
  const p = (n) => (n < 10 ? "0" : "") + n;
  return `thingory-${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}-${p(d.getHours())}${p(d.getMinutes())}${p(d.getSeconds())}.db`;
}
var BACKUP_FILE_RE = /^thingory-\d{8}-\d{6}\.db$/;
function isBackupFileName(name2) {
  return BACKUP_FILE_RE.test(name2);
}
function parseNameDate(name2) {
  const m = /^thingory-(\d{4})(\d{2})(\d{2})-(\d{2})(\d{2})(\d{2})\.db$/.exec(name2);
  if (!m) return null;
  return new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]), Number(m[4]), Number(m[5]), Number(m[6]));
}
async function listBackups(dir = backupDir()) {
  let names;
  try {
    names = await fsp.readdir(dir);
  } catch {
    return [];
  }
  const entries = [];
  for (const name2 of names) {
    if (!isBackupFileName(name2)) continue;
    const d = parseNameDate(name2);
    if (!d) continue;
    let size = 0;
    try {
      size = (await fsp.stat(path.join(dir, name2))).size;
    } catch {
      continue;
    }
    entries.push({ file: name2, size, at: d.toISOString(), ts: d.getTime() });
  }
  entries.sort((a, b) => b.ts - a.ts);
  return entries.map(({ ts, ...e }) => e);
}
function pruneBackups(entries, keep = BACKUP_KEEP) {
  return { keep: entries.slice(0, keep), remove: entries.slice(keep) };
}
function sqliteDriverOf(db) {
  const driver = db.drivers[0];
  if (!driver || typeof driver._run !== "function") {
    throw new Error("sqlite driver with raw _run() not available");
  }
  return driver;
}
function sqlLiteral(s) {
  return `'${s.replace(/'/g, "''")}'`;
}
async function runBackup(ctx, reason, dir = backupDir(), now = /* @__PURE__ */ new Date(), keep = BACKUP_KEEP) {
  await fsp.mkdir(dir, { recursive: true });
  const file = backupFileName(now);
  const target = path.join(dir, file);
  if (fs.existsSync(target)) {
    const size2 = (await fsp.stat(target)).size;
    return { file, size: size2, at: now.toISOString(), pruned: [], reason };
  }
  sqliteDriverOf(dbOf(ctx))._run(`VACUUM INTO ${sqlLiteral(target)}`);
  const size = (await fsp.stat(target)).size;
  const { remove } = pruneBackups(await listBackups(dir), keep);
  const pruned = [];
  for (const entry of remove) {
    try {
      await fsp.unlink(path.join(dir, entry.file));
      pruned.push(entry.file);
    } catch (err) {
      ctx.logger("thingory:backup").warn("prune backup %s failed: %s", entry.file, err);
    }
  }
  ctx.logger("thingory:backup").info("backup(%s) -> %s (%d bytes), pruned %d", reason, file, size, pruned.length);
  return { file, size, at: now.toISOString(), pruned, reason };
}

// packages/backup/src/routes.ts
import { sendError } from "@thingory/shared";

// packages/backup/src/gc.ts
import fsp2 from "node:fs/promises";
import path2 from "node:path";
import { config as config2 } from "@thingory/shared";
var BLOB_GC_MAX_AGE_MS = 7 * 24 * 60 * 60 * 1e3;
function gcAuditFile(dataDir = config2.dataDir) {
  return path2.resolve(process.cwd(), dataDir, "gc-last-run.json");
}
function blobFilePath(hash, dataDir = config2.dataDir) {
  return path2.resolve(process.cwd(), dataDir, "blobs", hash.slice(0, 2), hash);
}
function blobEffectiveAt(row) {
  if (row.createdAt && Number.isFinite(row.createdAt.getTime())) {
    return { at: row.createdAt.getTime(), source: "meta" };
  }
  if (row.mtimeMs != null && Number.isFinite(row.mtimeMs)) {
    return { at: row.mtimeMs, source: "file" };
  }
  return null;
}
function gcCandidates(rows, referencedHashes, now, maxAgeMs = BLOB_GC_MAX_AGE_MS) {
  const out = [];
  for (const row of rows) {
    if (referencedHashes.has(row.hash)) continue;
    const eff = blobEffectiveAt(row);
    if (!eff) continue;
    if (now - eff.at < maxAgeMs) continue;
    out.push({ hash: row.hash, size: row.size, at: eff.at, atSource: eff.source });
  }
  return out;
}
async function runBlobGc(ctx, opts = {}) {
  const dryRun = opts.dryRun === true;
  const dataDir = opts.dataDir ?? config2.dataDir;
  const db = dbOf(ctx);
  const now = Date.now();
  const items = await db.get("items", {}, { fields: ["coverImageHash"] });
  const referenced = /* @__PURE__ */ new Set();
  for (const it of items) {
    if (it.coverImageHash) referenced.add(it.coverImageHash);
  }
  const metas = await db.get("blobs_meta", {});
  const rows = [];
  for (const meta of metas) {
    let mtimeMs = null;
    try {
      mtimeMs = (await fsp2.stat(blobFilePath(meta.hash, dataDir))).mtimeMs;
    } catch {
      mtimeMs = null;
    }
    rows.push({ hash: meta.hash, size: meta.size, createdAt: meta.createdAt ?? null, mtimeMs });
  }
  const candidates = gcCandidates(rows, referenced, now);
  const audit = {
    at: new Date(now).toISOString(),
    dryRun,
    maxAgeMs: BLOB_GC_MAX_AGE_MS,
    stats: { scanned: metas.length, removed: 0, freedBytes: 0 },
    candidates
  };
  const auditFile = gcAuditFile(dataDir);
  const writeAudit = async () => {
    await fsp2.mkdir(path2.dirname(auditFile), { recursive: true });
    await fsp2.writeFile(auditFile, JSON.stringify(audit, null, 2));
  };
  try {
    await writeAudit();
  } catch (err) {
    ctx.logger("thingory:gc").warn("write gc audit file failed: %s", err);
  }
  if (!dryRun) {
    for (const c of candidates) {
      const file = blobFilePath(c.hash, dataDir);
      let freed = false;
      try {
        await fsp2.unlink(file);
        freed = true;
      } catch {
      }
      await db.remove("blobs_meta", { hash: c.hash });
      audit.stats.removed += 1;
      if (freed) audit.stats.freedBytes += c.size;
    }
    try {
      await writeAudit();
    } catch (err) {
      ctx.logger("thingory:gc").warn("update gc audit file failed: %s", err);
    }
  }
  ctx.logger("thingory:gc").info(
    "blob gc %s: scanned=%d candidates=%d removed=%d freedBytes=%d",
    dryRun ? "(dryRun)" : "",
    audit.stats.scanned,
    candidates.length,
    audit.stats.removed,
    audit.stats.freedBytes
  );
  return { ...audit.stats, dryRun, auditFile, candidates };
}

// packages/backup/src/routes.ts
function registerBackupRoutes(ctx, options) {
  const db = () => ctx.db;
  ctx.server.get("/api/v1/admin/backups", async (_req, res) => {
    res.json({ backups: await listBackups(options.dir) });
  });
  ctx.server.post("/api/v1/admin/backup", async (_req, res) => {
    let result;
    try {
      result = await runBackup(ctx, "manual", options.dir, /* @__PURE__ */ new Date(), options.keep);
    } catch (err) {
      sendError(res, 500, "backup_failed", { reason: String(err) });
      return;
    }
    res.status = 201;
    res.json(result);
  });
  ctx.server.post("/api/v1/admin/gc-blobs", async (req, res) => {
    const dry = req.query.get("dryRun");
    const dryRun = dry === "true" || dry === "1";
    try {
      res.json(await runBlobGc(ctx, { dryRun, dataDir: options.dataDir }));
    } catch (err) {
      sendError(res, 500, "gc_failed", { reason: String(err) });
    }
  });
  ctx.server.get("/api/v1/admin/stats", async (_req, res) => {
    const [items, events, blobs, backups] = await Promise.all([
      db().get("items", {}, { fields: ["uuid"] }),
      db().get("item_events", {}, { fields: ["uuid"] }),
      db().get("blobs_meta", {}, { fields: ["hash"] }),
      listBackups(options.dir)
    ]);
    res.json({
      items: items.length,
      events: events.length,
      blobs: blobs.length,
      backups: backups.length
    });
  });
}

// packages/backup/src/index.ts
var name = "backup";
var inject = ["db", "server", "auth", "blobs"];
function apply(ctx, config3) {
  const dataDir = path3.resolve(process.cwd(), config3.dataDir ?? process.env.THINGS_DATA ?? "./data");
  const dir = backupDir(dataDir);
  const keep = config3.keep ?? BACKUP_KEEP;
  const intervalMs = config3.intervalMs ?? BACKUP_INTERVAL_MS;
  registerBackupRoutes(ctx, { dataDir, dir, keep });
  if (config3.startup !== false) {
    runBackup(ctx, "startup", dir, /* @__PURE__ */ new Date(), keep).catch((err) => {
      ctx.logger("thingory:backup").warn("startup backup failed: %s", err);
    });
  }
  const timer = setInterval(() => {
    runBackup(ctx, "schedule", dir, /* @__PURE__ */ new Date(), keep).catch((err) => {
      ctx.logger("thingory:backup").warn("scheduled backup failed: %s", err);
    });
  }, intervalMs);
  timer.unref?.();
  ctx.logger("thingory:backup").info("backup jobs ready: dir=%s interval=%dms keep=%d", dir, intervalMs, keep);
}
export {
  BACKUP_INTERVAL_MS,
  BACKUP_KEEP,
  BLOB_GC_MAX_AGE_MS,
  apply,
  backupDir,
  backupFileName,
  blobEffectiveAt,
  blobFilePath,
  dbOf,
  gcAuditFile,
  gcCandidates,
  inject,
  isBackupFileName,
  listBackups,
  name,
  pruneBackups,
  registerBackupRoutes,
  runBackup,
  runBlobGc,
  sqlLiteral,
  sqliteDriverOf
};
//# sourceMappingURL=index.js.map

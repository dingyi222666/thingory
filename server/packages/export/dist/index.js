// packages/export/src/routes.ts
import { sendError } from "@thingory/shared";

// packages/export/src/xiaoxiaojiwu.ts
import { DEFAULT_CATEGORIES } from "@thingory/shared";

// packages/export/src/model.ts
var EXPORT_APP = "thingory";
var EXPORT_SCHEMA_VERSION = 1;
function isSerializedItem(value) {
  if (typeof value !== "object" || value === null) return false;
  const v = value;
  return typeof v.uuid === "string" && typeof v.name === "string";
}
var ITEMS_CSV_COLUMNS = [
  "uuid",
  "name",
  "categoryId",
  "roomId",
  "tagIds",
  "purchasePrice",
  "currency",
  "purchaseAt",
  "channel",
  "coverImageHash",
  "notes",
  "createdAt",
  "updatedAt",
  "deletedAt"
];

// packages/export/src/csv.ts
function parseCsv(text) {
  const rows = [];
  let row = [];
  let field = "";
  let inQuotes = false;
  let i = 0;
  const pushField = () => {
    row.push(field);
    field = "";
  };
  const pushRow = () => {
    pushField();
    rows.push(row);
    row = [];
  };
  while (i < text.length) {
    const ch = text[i];
    if (inQuotes) {
      if (ch === '"') {
        if (text[i + 1] === '"') {
          field += '"';
          i += 2;
          continue;
        }
        inQuotes = false;
        i++;
        continue;
      }
      field += ch;
      i++;
      continue;
    }
    if (ch === '"' && field === "") {
      inQuotes = true;
      i++;
      continue;
    }
    if (ch === ",") {
      pushField();
      i++;
      continue;
    }
    if (ch === "\r") {
      if (text[i + 1] === "\n") i++;
      pushRow();
      i++;
      continue;
    }
    if (ch === "\n") {
      pushRow();
      i++;
      continue;
    }
    field += ch;
    i++;
  }
  if (field !== "" || row.length > 0) pushRow();
  return rows;
}
function csvEscape(value) {
  return /[",\r\n]/.test(value) ? '"' + value.replace(/"/g, '""') + '"' : value;
}
function buildItemsCsv(items) {
  const lines = [ITEMS_CSV_COLUMNS.join(",")];
  for (const it of items) {
    const cells = [
      it.uuid,
      it.name,
      it.categoryId ?? "",
      it.roomId ?? "",
      (it.tagIds ?? []).join(";"),
      it.purchasePrice ?? "",
      it.currency ?? "",
      it.purchaseAt == null ? "" : new Date(it.purchaseAt).toISOString(),
      it.channel ?? "",
      it.coverImageHash ?? "",
      it.notes ?? "",
      it.createdAt ?? "",
      it.updatedAt ?? "",
      it.deletedAt ?? ""
    ];
    lines.push(cells.map((c) => csvEscape(String(c))).join(","));
  }
  return Buffer.from("\uFEFF" + lines.join("\r\n") + "\r\n", "utf8");
}

// packages/export/src/xiaoxiaojiwu.ts
var COLUMN_ALIASES = {
  name: ["\u5546\u54C1\u540D\u79F0", "\u5546\u54C1\u540D", "\u540D\u79F0", "\u54C1\u540D", "\u7269\u54C1\u540D\u79F0", "\u7269\u54C1\u540D", "\u6807\u9898", "\u5546\u54C1", "name", "itemname", "productname", "product", "item", "title"],
  price: ["\u5B9E\u4ED8\u4EF7\u683C", "\u5B9E\u4ED8\u91D1\u989D", "\u5B9E\u4ED8", "\u4ED8\u6B3E\u91D1\u989D", "\u82B1\u8D39\u91D1\u989D", "\u82B1\u8D39", "\u91D1\u989D", "\u4EF7\u683C", "\u603B\u4EF7", "\u5C0F\u8BA1", "paidprice", "paidamount", "totalprice", "price", "paid", "amount", "cost"],
  date: ["\u8D2D\u4E70\u65F6\u95F4", "\u4E0B\u5355\u65F6\u95F4", "\u8D2D\u4E70\u65E5\u671F", "\u4E0B\u5355\u65E5\u671F", "\u65E5\u671F", "\u65F6\u95F4", "purchasetime", "purchasedate", "buytime", "ordertime", "date", "time"],
  shop: ["\u5E97\u94FA", "\u5E97\u94FA\u540D", "\u5546\u5BB6", "\u5546\u5BB6\u540D", "\u6E20\u9053", "\u8D2D\u4E70\u6E20\u9053", "\u5E73\u53F0", "shopname", "shop", "store", "merchant", "channel", "platform"],
  category: ["\u5206\u7C7B", "\u7C7B\u522B", "\u7C7B\u76EE", "\u5206\u7C7B\u540D", "\u7C7B\u522B\u540D", "\u7C7B\u578B", "category", "type"]
};
var FIELD_ORDER = ["name", "price", "date", "shop", "category"];
function normalizeHeader(header) {
  return header.trim().toLowerCase().replace(/[\s_\-—~()（）[\]【】：:、.·，,？?#*/]/g, "");
}
function matchField(header) {
  const n = normalizeHeader(header);
  if (n === "") return null;
  for (const field of FIELD_ORDER) {
    if (COLUMN_ALIASES[field].some((a) => a === n)) return field;
  }
  for (const field of FIELD_ORDER) {
    if (COLUMN_ALIASES[field].some((a) => a.length >= 2 && n.includes(a))) return field;
  }
  return null;
}
function matchColumns(header) {
  const cols = {};
  header.forEach((cell, idx) => {
    const field = matchField(cell);
    if (field && cols[field] === void 0) cols[field] = idx;
  });
  return cols;
}
function parseMoney(raw) {
  const s = raw == null ? "" : String(raw).trim();
  if (s === "") return { amount: null, currency: "CNY", warning: null };
  let currency = "CNY";
  if (/\$|usd/i.test(s)) currency = "USD";
  else if (/¥|￥|rmb|cny/i.test(s) || s.endsWith("\u5143")) currency = "CNY";
  const cleaned = s.replace(/[¥￥$，,\s元]/g, "");
  if (!/^\d+(\.\d+)?$/.test(cleaned)) {
    return { amount: null, currency, warning: `\u65E0\u6CD5\u89E3\u6790\u91D1\u989D\u300C${s}\u300D` };
  }
  if (cleaned.includes(".")) {
    return { amount: Math.round(Number.parseFloat(cleaned) * 100), currency, warning: null };
  }
  const n = Number.parseInt(cleaned, 10);
  if (n >= 1e4) {
    return { amount: n, currency, warning: `\u91D1\u989D\u300C${s}\u300D\u226510000\uFF0C\u6309\u6700\u5C0F\u8D27\u5E01\u5355\u4F4D\uFF08\u5206\uFF09\u5904\u7406` };
  }
  return { amount: n * 100, currency, warning: null };
}
function parsePurchaseAt(raw) {
  if (raw == null) return null;
  if (raw instanceof Date) {
    const t2 = raw.getTime();
    return Number.isFinite(t2) ? t2 : null;
  }
  const s = String(raw).trim();
  if (s === "") return null;
  if (/^\d{13}$/.test(s)) return Number(s);
  if (/^\d{10}$/.test(s)) return Number(s) * 1e3;
  const m = /^(\d{4})[年\-/.](\d{1,2})[月\-/.](\d{1,2})日?(?:[T\s](\d{1,2}):(\d{1,2})(?::(\d{1,2}))?)?$/.exec(s);
  if (m && !/[zZ]$|[+-]\d{2}:?\d{2}$/.test(s)) {
    const [, y, mo, d, h, mi, se] = m;
    return Date.UTC(Number(y), Number(mo) - 1, Number(d), Number(h ?? 0), Number(mi ?? 0), Number(se ?? 0));
  }
  const t = Date.parse(s);
  return Number.isNaN(t) ? null : t;
}
var CATEGORY_KEYWORDS = {
  \u6570\u7801: ["\u6570\u7801", "\u7535\u5B50", "\u624B\u673A", "\u7535\u8111", "\u7B14\u8BB0\u672C", "\u5E73\u677F", "\u76F8\u673A", "\u8033\u673A", "\u97F3\u7BB1", "\u952E\u76D8", "\u9F20\u6807", "\u5C4F\u5E55", "\u663E\u793A\u5668", "\u786C\u76D8", "\u5145\u7535", "\u667A\u80FD", "3c"],
  \u670D\u9970: ["\u670D\u9970", "\u670D\u88C5", "\u8863", "\u88E4", "\u978B", "\u5E3D", "\u889C", "\u6064", "\u886B", "\u88D9", "\u56F4\u5DFE", "\u624B\u5957", "\u914D\u9970", "\u9996\u9970"],
  \u5BB6\u5C45: ["\u5BB6\u5C45", "\u5BB6\u5177", "\u53A8", "\u5BDD", "\u5E8A", "\u6C99\u53D1", "\u684C", "\u6905", "\u706F", "\u6536\u7EB3", "\u6E05\u6D01", "\u5BB6\u7EBA", "\u676F", "\u9505", "\u6BDB\u5DFE"],
  \u6237\u5916: ["\u6237\u5916", "\u9732\u8425", "\u767B\u5C71", "\u5F92\u6B65", "\u9A91\u884C", "\u8FD0\u52A8", "\u5065\u8EAB", "\u91CE\u8425", "\u5E10\u7BF7", "\u7403"],
  \u5176\u4ED6: ["\u5176\u4ED6", "\u5176\u5B83", "\u6742\u9879", "other", "misc"]
};
function mapCategory(text) {
  const n = text.trim().toLowerCase();
  if (n === "") return null;
  for (const cat of DEFAULT_CATEGORIES) {
    const keywords = CATEGORY_KEYWORDS[cat] ?? [cat.toLowerCase()];
    if (keywords.some((k) => n.includes(k))) return cat;
  }
  return null;
}
var MAX_UNMAPPED = 20;
var RECORD_LIST_KEYS = ["items", "data", "list", "records", "rows", "orders"];
function isRecord(v) {
  return typeof v === "object" && v !== null && !Array.isArray(v);
}
function toRecordList(parsed) {
  if (Array.isArray(parsed)) return parsed.filter(isRecord);
  if (isRecord(parsed)) {
    for (const key of RECORD_LIST_KEYS) {
      const v = parsed[key];
      if (Array.isArray(v)) return v.filter(isRecord);
    }
    return [parsed];
  }
  return [];
}
function pickField(record, field) {
  const keys = Object.keys(record);
  const find = (pred) => {
    for (const alias of COLUMN_ALIASES[field]) {
      const hit = keys.find((k) => pred(normalizeHeader(k), alias));
      if (hit !== void 0) {
        const v = record[hit];
        if (v != null && String(v).trim() !== "") return v;
      }
    }
    return void 0;
  };
  return find((n, a) => n === a) ?? find((n, a) => a.length >= 2 && n.includes(a));
}
function convertOne(sink, row, name2, priceRaw, dateRaw, shopRaw, categoryRaw) {
  if (name2 === "") {
    sink.unmappedRows.push({ row, reason: "missing_name" });
    return;
  }
  let amount = null;
  let currency = "CNY";
  if (priceRaw !== "") {
    const money = parseMoney(priceRaw);
    currency = money.currency;
    if (money.amount == null) sink.warnings.push(`row ${row}: ${money.warning}`);
    else {
      amount = money.amount;
      if (money.warning) sink.warnings.push(`row ${row}: ${money.warning}`);
    }
  }
  let purchaseAt = null;
  if (dateRaw !== "") {
    purchaseAt = parsePurchaseAt(dateRaw);
    if (purchaseAt == null) sink.warnings.push(`row ${row}: \u65E0\u6CD5\u89E3\u6790\u65F6\u95F4\u300C${dateRaw}\u300D`);
  }
  sink.mapped.push({
    name: name2,
    purchasePrice: amount,
    currency,
    purchaseAt,
    channel: shopRaw || null,
    category: mapCategory(categoryRaw)
  });
}
function convertXiaoxiaojiwu(text) {
  const sink = { mapped: [], unmappedRows: [], warnings: [] };
  const bare = text.replace(/^\uFEFF/, "");
  const trimmed = bare.trim();
  if (trimmed === "") {
    sink.warnings.push("\u8F93\u5165\u4E3A\u7A7A");
    return { mapped: [], unmappedRows: [], warnings: sink.warnings };
  }
  let records = null;
  if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
    try {
      records = toRecordList(JSON.parse(trimmed));
    } catch {
      sink.warnings.push("\u8F93\u5165\u7591\u4F3C JSON \u4F46\u89E3\u6790\u5931\u8D25\uFF0C\u5DF2\u56DE\u9000\u6309 CSV \u89E3\u6790");
    }
  }
  if (records) {
    records.forEach((record, idx) => {
      const str = (field) => {
        const v = pickField(record, field);
        return v == null ? "" : String(v).trim();
      };
      convertOne(sink, idx + 1, str("name"), str("price"), str("date"), str("shop"), str("category"));
    });
    return { mapped: sink.mapped, unmappedRows: sink.unmappedRows.slice(0, MAX_UNMAPPED), warnings: sink.warnings };
  }
  const rows = parseCsv(bare);
  if (rows.length < 2) {
    sink.warnings.push("CSV \u53EA\u6709\u8868\u5934\uFF08\u6216\u4E3A\u7A7A\uFF09\uFF0C\u6CA1\u6709\u6570\u636E\u884C");
    return { mapped: [], unmappedRows: [], warnings: sink.warnings };
  }
  const cols = matchColumns(rows[0]);
  if (cols.name === void 0) sink.warnings.push("\u672A\u8BC6\u522B\u5230\u540D\u79F0\u5217\uFF08\u53EF\u7528\u5217\u540D\u89C1\u6620\u5C04\u8868\uFF09");
  const cell = (cells, field) => {
    const idx = cols[field];
    return idx === void 0 ? "" : (cells[idx] ?? "").trim();
  };
  for (let i = 1; i < rows.length; i++) {
    const cells = rows[i];
    if (cells.every((c) => c.trim() === "")) continue;
    convertOne(
      sink,
      i + 1,
      cell(cells, "name"),
      cell(cells, "price"),
      cell(cells, "date"),
      cell(cells, "shop"),
      cell(cells, "category")
    );
  }
  return { mapped: sink.mapped, unmappedRows: sink.unmappedRows.slice(0, MAX_UNMAPPED), warnings: sink.warnings };
}

// packages/export/src/service.ts
import { createHash } from "node:crypto";
import fs from "node:fs/promises";
import path from "node:path";
import { config } from "@thingory/shared";
import { serializeItem, toMs } from "@thingory/shared";

// packages/export/src/zip.ts
import yazl from "yazl";
import yauzl from "yauzl";
function buildZip(entries) {
  return new Promise((resolve, reject) => {
    try {
      const zip = new yazl.ZipFile();
      for (const { name: name2, data } of entries) {
        zip.addBuffer(data, name2);
      }
      const chunks = [];
      zip.outputStream.on("data", (chunk) => chunks.push(chunk));
      zip.outputStream.on("error", reject);
      zip.outputStream.on("end", () => resolve(Buffer.concat(chunks)));
      zip.end();
    } catch (err) {
      reject(err);
    }
  });
}
function readZipEntries(data) {
  return new Promise((resolve, reject) => {
    yauzl.fromBufferPromise(data, { lazyEntries: true }).then((zip) => {
      const out = /* @__PURE__ */ new Map();
      const fail = (err) => {
        try {
          zip.close();
        } catch {
        }
        reject(err);
      };
      zip.on("error", fail);
      zip.on("entry", (entry) => {
        if (entry.fileName.endsWith("/")) {
          zip.readEntry();
          return;
        }
        zip.openReadStreamPromise(entry).then((rs) => {
          const chunks = [];
          rs.on("data", (c) => chunks.push(c));
          rs.on("error", fail);
          rs.on("end", () => {
            out.set(entry.fileName, Buffer.concat(chunks));
            zip.readEntry();
          });
        }).catch(fail);
      });
      zip.on("end", () => {
        zip.close();
        resolve(out);
      });
      zip.readEntry();
    }, reject);
  });
}
function parseImageEntryName(name2) {
  const m = /^images\/([0-9a-f]{64})$/i.exec(name2);
  return m ? m[1].toLowerCase() : null;
}

// packages/export/src/service.ts
var ImportError = class extends Error {
  constructor(code, message) {
    super(message);
    this.code = code;
    this.name = "ImportError";
  }
};
function defaultBlobDir() {
  return path.resolve(process.cwd(), config.dataDir, "blobs");
}
async function exportData(db, options = {}) {
  const rows = options.userId === void 0 ? await db.get("items", {}) : await db.get("items", { userId: options.userId });
  const items = rows.map(serializeItem);
  let events = 0;
  try {
    events = options.userId === void 0 ? (await db.get("item_events", {})).length : (await db.get("item_events", { userId: options.userId })).length;
  } catch {
    events = 0;
  }
  const blobDir = options.blobDir ?? defaultBlobDir();
  const imageEntries = [];
  const referenced = new Set(
    items.map((it) => it.coverImageHash).filter((h) => typeof h === "string" && h !== "")
  );
  for (const hash of referenced) {
    try {
      const data = await fs.readFile(path.join(blobDir, hash.slice(0, 2), hash));
      imageEntries.push({ name: `images/${hash}`, data });
    } catch {
    }
  }
  const manifest = {
    app: EXPORT_APP,
    schema: EXPORT_SCHEMA_VERSION,
    exportedAt: (/* @__PURE__ */ new Date()).toISOString(),
    counts: { items: items.length, events, blobs: imageEntries.length }
  };
  const entries = [
    { name: "manifest.json", data: Buffer.from(JSON.stringify(manifest, null, 2), "utf8") },
    { name: "items.json", data: Buffer.from(JSON.stringify(items, null, 2), "utf8") },
    { name: "items.csv", data: buildItemsCsv(items) },
    ...imageEntries
  ];
  return buildZip(entries);
}
function toDateOrNull(iso, fallback) {
  if (iso == null) return fallback;
  const t = Date.parse(iso);
  return Number.isNaN(t) ? fallback : new Date(t);
}
function rowFromSerialized(s, now, userId) {
  return {
    ...userId === void 0 ? {} : { userId },
    uuid: s.uuid,
    name: s.name,
    categoryId: s.categoryId ?? null,
    roomId: s.roomId ?? null,
    tagIds: Array.isArray(s.tagIds) ? s.tagIds : [],
    purchasePrice: s.purchasePrice ?? null,
    currency: s.currency || "CNY",
    purchaseAt: s.purchaseAt == null ? null : BigInt(Math.round(s.purchaseAt)),
    channel: s.channel ?? null,
    coverImageHash: s.coverImageHash ?? null,
    notes: s.notes ?? null,
    createdAt: toDateOrNull(s.createdAt, now),
    updatedAt: toDateOrNull(s.updatedAt, now),
    deletedAt: s.deletedAt == null ? null : toDateOrNull(s.deletedAt, now)
  };
}
async function commitItemUpsert(db, s, mode, userId) {
  const now = /* @__PURE__ */ new Date();
  const row = rowFromSerialized(s, now, userId);
  const cols = { ...row };
  delete cols.uuid;
  await db.transact(async (tx) => {
    if (mode === "insert") {
      await tx.create("items", row);
    } else {
      await tx.set("items", { uuid: s.uuid }, cols);
    }
    await tx.create("change_log", {
      entity: "item",
      uuid: s.uuid,
      op: "upsert",
      at: now,
      ...userId === void 0 ? {} : { userId }
    });
  });
}
async function importData(db, zipBytes, options = {}) {
  let entries;
  try {
    entries = await readZipEntries(zipBytes);
  } catch {
    throw new ImportError("invalid_zip", "body is not a readable zip file");
  }
  const manifestRaw = entries.get("manifest.json");
  if (!manifestRaw) throw new ImportError("missing_manifest", "manifest.json not found in zip");
  let manifest;
  try {
    manifest = JSON.parse(manifestRaw.toString("utf8"));
  } catch {
    throw new ImportError("invalid_manifest", "manifest.json is not valid JSON");
  }
  if (manifest?.app !== EXPORT_APP) {
    throw new ImportError("invalid_manifest", `manifest.app must be "${EXPORT_APP}"`);
  }
  const itemsRaw = entries.get("items.json");
  if (!itemsRaw) throw new ImportError("missing_items", "items.json not found in zip");
  let importedItems;
  try {
    importedItems = JSON.parse(itemsRaw.toString("utf8"));
  } catch {
    throw new ImportError("invalid_items", "items.json is not valid JSON");
  }
  if (!Array.isArray(importedItems)) throw new ImportError("invalid_items", "items.json must be an array");
  const blobDir = options.blobDir ?? defaultBlobDir();
  let imagesImported = 0;
  for (const [name2, data] of entries) {
    const hash = parseImageEntryName(name2);
    if (!hash) continue;
    const actual = createHash("sha256").update(data).digest("hex");
    if (actual !== hash) {
      throw new ImportError("image_hash_mismatch", `images/${hash} content sha256=${actual}`);
    }
    const [meta] = await db.get("blobs_meta", { hash });
    if (meta) continue;
    const file = path.join(blobDir, hash.slice(0, 2), hash);
    await fs.mkdir(path.dirname(file), { recursive: true });
    await fs.writeFile(file, data);
    await db.create("blobs_meta", { hash, size: data.byteLength, mime: "application/octet-stream" });
    imagesImported++;
  }
  let added = 0;
  let skipped = 0;
  let updated = 0;
  let conflicts = 0;
  for (const raw of importedItems) {
    if (!isSerializedItem(raw)) {
      skipped++;
      continue;
    }
    const existing = options.userId === void 0 ? await db.get("items", { uuid: raw.uuid }) : await db.get("items", { uuid: raw.uuid, userId: options.userId });
    const [mine] = existing;
    if (!mine) {
      if (options.userId !== void 0) {
        const [occupied] = await db.get("items", { uuid: raw.uuid });
        if (occupied) {
          conflicts++;
          continue;
        }
      }
      await commitItemUpsert(db, raw, "insert", options.userId);
      added++;
      continue;
    }
    const incomingMs = toMs(raw.updatedAt) ?? 0;
    if (incomingMs > (toMs(mine.updatedAt) ?? 0)) {
      await commitItemUpsert(db, raw, "update", options.userId);
      updated++;
    } else {
      skipped++;
    }
  }
  return { added, skipped, updated, imagesImported, conflicts };
}

// packages/export/src/routes.ts
function registerExportRoutes(ctx) {
  const db = () => ctx.db;
  ctx.server.get("/api/v1/export", async (req, res) => {
    try {
      const zip = await exportData(db(), { userId: ctx.auth.uidOf(req), blobDir: ctx.blobs.dir });
      const day = (/* @__PURE__ */ new Date()).toISOString().slice(0, 10);
      res.headers.set("content-type", "application/zip");
      res.headers.set("content-disposition", `attachment; filename="thingory-export-${day}.zip"`);
      res.bytes(zip);
    } catch (err) {
      sendError(res, 500, "export_failed", { reason: String(err) });
    }
  });
  ctx.server.post("/api/v1/import", async (req, res) => {
    const bytes = await req.bytes();
    if (bytes.byteLength === 0) {
      sendError(res, 400, "empty_body");
      return;
    }
    try {
      res.json(await importData(db(), Buffer.from(bytes), { userId: ctx.auth.uidOf(req), blobDir: ctx.blobs.dir }));
    } catch (err) {
      if (err instanceof ImportError) sendError(res, 400, err.code, { reason: err.message });
      else sendError(res, 500, "import_failed", { reason: String(err) });
    }
  });
  ctx.server.post("/api/v1/import/xiaoxiaojiwu", async (req, res) => {
    const bytes = await req.bytes();
    if (bytes.byteLength === 0) {
      sendError(res, 400, "empty_body");
      return;
    }
    const text = Buffer.from(bytes).toString("utf8").replace(/^\uFEFF/, "");
    try {
      res.json(convertXiaoxiaojiwu(text));
    } catch (err) {
      sendError(res, 500, "convert_failed", { reason: String(err) });
    }
  });
}

// packages/export/src/index.ts
var name = "export";
var inject = ["db", "server", "auth", "blobs"];
function apply(ctx) {
  registerExportRoutes(ctx);
  ctx.logger("export").info("export/import routes ready");
}
export {
  EXPORT_APP,
  EXPORT_SCHEMA_VERSION,
  ITEMS_CSV_COLUMNS,
  ImportError,
  apply,
  buildItemsCsv,
  buildZip,
  convertXiaoxiaojiwu,
  csvEscape,
  exportData,
  importData,
  inject,
  isSerializedItem,
  mapCategory,
  matchColumns,
  name,
  normalizeHeader,
  parseCsv,
  parseImageEntryName,
  parseMoney,
  parsePurchaseAt,
  readZipEntries,
  registerExportRoutes
};
//# sourceMappingURL=index.js.map

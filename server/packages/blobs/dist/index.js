// packages/blobs/src/index.ts
import { createHash as createHash2 } from "node:crypto";
import fs2 from "node:fs/promises";
import { sendError, parseBody } from "@thingory/shared";
import { blobCheckSchema, sha256Pattern } from "@thingory/shared";

// packages/blobs/src/service.ts
import { Service } from "cordis";
import { createHash } from "node:crypto";
import fs from "node:fs/promises";
import path from "node:path";
var BlobService = class extends Service {
  static provide = "blobs";
  static inject = ["db"];
  dataDir;
  constructor(ctx, config = {}) {
    super(ctx, "blobs");
    this.dataDir = path.resolve(process.cwd(), config.dataDir ?? process.env.THINGS_DATA ?? "./data");
  }
  /** blobs 根目录：{dataDir}/blobs */
  get dir() {
    return path.join(this.dataDir, "blobs");
  }
  /** hash → 文件路径（{dir}/{前2位}/{hash}） */
  pathOf(hash) {
    return path.join(this.dir, hash.slice(0, 2), hash);
  }
  /**
   * 内容寻址写 blob：sha256 校验由调用方保证（HTTP 层已校验；AI 抠图产物天然一致），
   * 文件 + blobs_meta upsert。meta 创建即写 createdAt（GC 判龄主依据，W1.2 修复点）。
   * 返回 created=false 表示命中已有 meta（秒传/重复上传，HTTP 层据此回 200 而非 201）。
   */
  async put(bytes, mime) {
    const hash = createHash("sha256").update(bytes).digest("hex");
    const file = this.pathOf(hash);
    await fs.mkdir(path.dirname(file), { recursive: true });
    await fs.writeFile(file, bytes);
    const [existing] = await this.ctx.db.get("blobs_meta", { hash });
    if (existing) {
      await this.ctx.db.set("blobs_meta", { hash }, { size: bytes.byteLength, mime });
      return { hash, size: bytes.byteLength, created: false };
    }
    await this.ctx.db.create("blobs_meta", { hash, size: bytes.byteLength, mime, createdAt: /* @__PURE__ */ new Date() });
    return { hash, size: bytes.byteLength, created: true };
  }
};

// packages/blobs/src/index.ts
var name = "blobs";
var inject = ["db", "server", "auth"];
function apply(ctx, config) {
  const blobs = new BlobService(ctx, config);
  const db = () => ctx.db;
  ctx.server.post("/api/v1/blobs/check", async (req, res) => {
    const body = await parseBody(req, res, blobCheckSchema);
    if (!body) return;
    const found = await db().get("blobs_meta", { hash: { $in: body.hashes } });
    const have = new Set(found.map((b) => b.hash));
    res.json({ missing: body.hashes.filter((h) => !have.has(h)) });
  });
  ctx.server.put("/api/v1/blobs/:hash", async (req, res) => {
    const { hash } = req.params;
    if (!sha256Pattern.test(hash)) {
      sendError(res, 400, "invalid_hash");
      return;
    }
    const bytes = await req.bytes();
    const actual = createHash2("sha256").update(bytes).digest("hex");
    if (actual !== hash) {
      sendError(res, 400, "hash_mismatch", { expected: hash, actual });
      return;
    }
    const mime = req.headers.get("content-type")?.split(";")[0]?.trim() || "application/octet-stream";
    const result = await blobs.put(Buffer.from(bytes), mime);
    res.status = result.created ? 201 : 200;
    res.json({ hash: result.hash, size: result.size });
  });
  ctx.server.get("/api/v1/blobs/:hash", async (req, res) => {
    const { hash } = req.params;
    if (!sha256Pattern.test(hash)) {
      sendError(res, 400, "invalid_hash");
      return;
    }
    const [meta] = await db().get("blobs_meta", { hash });
    if (!meta) {
      sendError(res, 404, "not_found");
      return;
    }
    try {
      const buf = await fs2.readFile(blobs.pathOf(hash));
      res.headers.set("content-type", meta.mime || "application/octet-stream");
      res.bytes(buf);
    } catch {
      sendError(res, 404, "not_found");
    }
  });
  ctx.logger("blobs").info("blobs ready: %s", blobs.dir);
}
export {
  BlobService,
  apply,
  inject,
  name
};
//# sourceMappingURL=index.js.map

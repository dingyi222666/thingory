// packages/web/src/index.ts
import fs from "node:fs";
import path from "node:path";
import "@thingory/shared";
import Server from "@cordisjs/plugin-server";
var name = "web";
var inject = [];
function apply(ctx, config) {
  const host = config.host ?? process.env.HOST ?? "127.0.0.1";
  const envPort = Number(process.env.PORT);
  const port = config.port ?? (Number.isInteger(envPort) && envPort > 0 ? envPort : 8787);
  const publicDir = path.resolve(process.cwd(), config.publicDir ?? "./public");
  void bootstrap(ctx, { host, port, publicDir }).catch((err) => {
    ctx.logger("web").error(err);
  });
}
async function bootstrap(ctx, opts) {
  const server = await ctx.plugin(Server, { host: opts.host, port: opts.port }).then(() => ctx.get("server"));
  const MIME = {
    ".html": "text/html; charset=utf-8",
    ".js": "text/javascript; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".json": "application/json; charset=utf-8",
    ".svg": "image/svg+xml",
    ".png": "image/png",
    ".jpg": "image/jpeg",
    ".jpeg": "image/jpeg",
    ".gif": "image/gif",
    ".ico": "image/x-icon",
    ".txt": "text/plain; charset=utf-8"
  };
  server.get("/healthz", async (_req, res) => {
    res.json({ ok: true });
  });
  server.get("/readyz", async (_req, res) => {
    const db = ctx.get("db", false);
    if (!db) {
      res.status = 503;
      res.json({ ok: false, db: "down" });
      return;
    }
    try {
      await db.get("categories", {}, { limit: 1 });
      res.json({ ok: true, db: "up" });
    } catch {
      res.status = 503;
      res.json({ ok: false, db: "down" });
    }
  });
  server.get("/", async (_req, res) => {
    res.status = 302;
    res.headers.set("location", "/dashboard");
  });
  server.use(async (req, res, next) => {
    if (req.method !== "GET") return next();
    if (req.path.startsWith("/api/") || req.path === "/healthz" || req.path === "/readyz") return next();
    let rel;
    try {
      rel = decodeURIComponent(req.path.replace(/^\/+/, ""));
    } catch {
      return next();
    }
    if (!rel) return next();
    let file = path.resolve(opts.publicDir, rel);
    if (file !== opts.publicDir && !file.startsWith(opts.publicDir + path.sep)) return next();
    if (!path.extname(file)) file = path.join(file, "index.html");
    try {
      const data = await fs.promises.readFile(file);
      res.status = 200;
      res.headers.set("Content-Type", MIME[path.extname(file).toLowerCase()] ?? "application/octet-stream");
      res.bytes(data);
    } catch {
      await next();
    }
  });
  ctx.logger("web").info("http ready on http://%s:%d (public=%s)", opts.host, server.port, opts.publicDir);
}
export {
  apply,
  inject,
  name
};
//# sourceMappingURL=index.js.map

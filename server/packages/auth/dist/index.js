// packages/auth/src/service.ts
import { Service } from "cordis";

// packages/auth/src/auth/tokens.ts
import { createHmac, timingSafeEqual } from "node:crypto";
function b64url(input) {
  return Buffer.from(input).toString("base64url");
}
function hmacHex(data, secret) {
  return createHmac("sha256", secret).update(data).digest("hex");
}
var DEFAULT_ACCESS_TTL_MS = 2 * 60 * 60 * 1e3;
var DEFAULT_REFRESH_TTL_MS = 30 * 24 * 60 * 60 * 1e3;
function signToken(base, secret, now = Date.now(), ttlMs = DEFAULT_ACCESS_TTL_MS) {
  const payload = { ...base, iat: now, exp: now + ttlMs };
  const body = b64url(JSON.stringify(payload));
  return `${body}.${hmacHex(body, secret)}`;
}
function verifyToken(token, secret, now = Date.now()) {
  const dot = token.lastIndexOf(".");
  if (dot <= 0) return { ok: false, reason: "malformed" };
  const body = token.slice(0, dot);
  const sig = token.slice(dot + 1);
  let expected;
  try {
    expected = hmacHex(body, secret);
  } catch {
    return { ok: false, reason: "malformed" };
  }
  const a = Buffer.from(sig);
  const b = Buffer.from(expected);
  if (a.length !== b.length || !timingSafeEqual(a, b)) {
    return { ok: false, reason: "bad_signature" };
  }
  let payload;
  try {
    payload = JSON.parse(Buffer.from(body, "base64url").toString("utf8"));
  } catch {
    return { ok: false, reason: "malformed" };
  }
  if (typeof payload?.sub !== "number" || typeof payload?.email !== "string" || payload.typ !== "access" && payload.typ !== "refresh" || typeof payload?.exp !== "number") {
    return { ok: false, reason: "malformed" };
  }
  if (payload.exp <= now) return { ok: false, reason: "expired" };
  return { ok: true, payload };
}

// packages/auth/src/service.ts
var AuthService = class extends Service {
  static provide = "auth";
  static inject = ["db"];
  secret;
  constructor(ctx, config = {}) {
    super(ctx, "auth");
    this.secret = config.secret ?? process.env.THINGORY_SECRET ?? "dev-secret";
  }
  verify(token) {
    return verifyToken(token, this.secret);
  }
  issue(user) {
    const now = Date.now();
    return {
      user: { id: user.id, email: user.email },
      token: signToken({ sub: user.id, email: user.email, typ: "access" }, this.secret, now),
      refreshToken: signToken(
        { sub: user.id, email: user.email, typ: "refresh" },
        this.secret,
        now,
        DEFAULT_REFRESH_TTL_MS
      )
    };
  }
  /** 鉴权门禁挂到 req 上的 payload（auth/routes.ts 的 use 中间件写入） */
  authOf(req) {
    return req.auth;
  }
  /** 当前请求的用户 id（租户隔离主键 = payload.sub），未过门禁时 undefined */
  uidOf(req) {
    return this.authOf(req)?.sub;
  }
  /** 取 uid，缺失（理论上不会发生：中间件已门禁）时写好 401 并返回 undefined */
  requireUid(req, res) {
    const uid = this.uidOf(req);
    if (uid === void 0) {
      res.status = 401;
      res.json({ error: "unauthorized" });
      return void 0;
    }
    return uid;
  }
  /**
   * 清理已不可能再被重放的吊销记录（revokedAt + 30d < now，expires 口径见 routes.ts）。
   */
  async pruneRevocations(now = Date.now()) {
    const cutoff = new Date(now - DEFAULT_REFRESH_TTL_MS);
    const result = await this.ctx.db.remove("refresh_revocations", { revokedAt: { $lt: cutoff } });
    return result.removed ?? 0;
  }
};

// packages/auth/src/routes.ts
import { createHash } from "node:crypto";

// packages/auth/src/auth/passwords.ts
import { randomBytes, scryptSync, timingSafeEqual as timingSafeEqual2 } from "node:crypto";
var KEY_LEN = 64;
function hashPassword(password, saltHex) {
  const salt = saltHex ?? randomBytes(16).toString("hex");
  const passHash = scryptSync(password, salt, KEY_LEN).toString("hex");
  return { passHash, salt };
}
function verifyPassword(password, saltHex, passHashHex) {
  const candidate = scryptSync(password, saltHex, KEY_LEN);
  const expected = Buffer.from(passHashHex, "hex");
  if (candidate.length !== expected.length) return false;
  return timingSafeEqual2(candidate, expected);
}

// packages/auth/src/routes.ts
import { sendError, parseBody } from "@thingory/shared";
import { loginSchema, registerSchema } from "@thingory/shared";
function refreshHash(raw) {
  return createHash("sha256").update(raw).digest("hex");
}
function authGate(ctx) {
  return async (req, res, next) => {
    if (!req.path.startsWith("/api/v1/")) return next();
    if (req.path.startsWith("/api/v1/auth/")) return next();
    if (req.path === "/api/v1/categories") return next();
    const header = req.headers.get("authorization") ?? "";
    const m = /^Bearer\s+(.+)$/i.exec(header);
    const result = m ? ctx.auth.verify(m[1].trim()) : { ok: false, reason: "malformed" };
    if (!result.ok || result.payload.typ !== "access") {
      res.status = 401;
      res.json({ error: "unauthorized" });
      return;
    }
    ;
    req.auth = result.payload;
    await next();
  };
}
function registerAuthRoutes(ctx) {
  const db = () => ctx.db;
  ctx.auth.pruneRevocations().then((n) => {
    if (n > 0) ctx.logger("core-auth").info("pruned %d expired refresh revocations", n);
  }).catch((err) => {
    ctx.logger("core-auth").warn("prune refresh_revocations failed: %s", err);
  });
  ctx.server.post("/api/v1/auth/register", async (req, res) => {
    const body = await parseBody(req, res, registerSchema);
    if (!body) return;
    const [existing] = await db().get("users", { email: body.email });
    if (existing) {
      sendError(res, 409, "email_exists");
      return;
    }
    const { passHash, salt } = hashPassword(body.password);
    const user = await db().create("users", { email: body.email, passHash, salt, createdAt: /* @__PURE__ */ new Date() });
    res.status = 201;
    res.json(ctx.auth.issue(user));
  });
  ctx.server.post("/api/v1/auth/login", async (req, res) => {
    const body = await parseBody(req, res, loginSchema);
    if (!body) return;
    const [user] = await db().get("users", { email: body.email });
    if (!user || !verifyPassword(body.password, user.salt, user.passHash)) {
      sendError(res, 401, "invalid_credentials");
      return;
    }
    res.json(ctx.auth.issue(user));
  });
  ctx.server.post("/api/v1/auth/refresh", async (req, res) => {
    let raw;
    try {
      raw = await req.json();
    } catch {
      sendError(res, 400, "invalid_json");
      return;
    }
    if (typeof raw?.refreshToken !== "string") {
      sendError(res, 400, "invalid_body");
      return;
    }
    const result = ctx.auth.verify(raw.refreshToken);
    if (!result.ok || result.payload.typ !== "refresh") {
      sendError(res, 401, "invalid_refresh_token");
      return;
    }
    const hash = refreshHash(raw.refreshToken);
    const [revoked] = await db().get("refresh_revocations", { tokenHash: hash });
    if (revoked) {
      sendError(res, 401, "invalid_refresh_token");
      return;
    }
    const [user] = await db().get("users", { id: result.payload.sub });
    if (!user) {
      sendError(res, 401, "invalid_refresh_token");
      return;
    }
    await db().create("refresh_revocations", { tokenHash: hash, revokedAt: /* @__PURE__ */ new Date() });
    res.json(ctx.auth.issue(user));
  });
}

// packages/auth/src/index.ts
var name = "core-auth";
var inject = ["db", "server"];
function apply(ctx, config) {
  new AuthService(ctx, config);
  ctx.server.use(authGate(ctx));
  registerAuthRoutes(ctx);
  ctx.logger("core-auth").info("auth service ready (secret=%s)", ctx.auth.secret === "dev-secret" ? "dev-secret(default)" : "(set)");
}
export {
  AuthService,
  DEFAULT_ACCESS_TTL_MS,
  DEFAULT_REFRESH_TTL_MS,
  apply,
  hashPassword,
  inject,
  name,
  signToken,
  verifyPassword,
  verifyToken
};
//# sourceMappingURL=index.js.map

// packages/ai/src/gemini.ts
import { GoogleGenAI, Type } from "@google/genai";

// packages/ai/src/prompt.ts
import { z } from "zod";
var PHOTO_CATEGORIES = ["\u6570\u7801", "\u670D\u9970", "\u5BB6\u5C45", "\u6237\u5916", "\u5176\u4ED6"];
var box2dSchema = z.tuple([z.number(), z.number(), z.number(), z.number()]).nullable().optional().default(null);
var rawReceiptResultSchema = z.object({
  mode: z.enum(["order", "photo"]).nullable().optional().transform((m) => m ?? "order"),
  channel: z.string().nullable().optional().default(null),
  orderTime: z.string().nullable().optional().default(null),
  currency: z.enum(["CNY", "USD"]).nullable().optional().default(null),
  orderPaidAmount: z.number().nullable().optional().default(null),
  orderPaid: z.number().nullable().optional().default(null),
  items: z.array(
    z.object({
      name: z.string(),
      paidAmount: z.number().nullable().optional().default(null),
      paidPrice: z.number().nullable().optional().default(null),
      quantity: z.number().nullable().optional().default(1),
      shop: z.string().nullable().optional().default(null),
      purchasedAt: z.string().nullable().optional().default(null),
      confidence: z.number().optional().default(0.8),
      brand: z.string().nullable().optional().default(null),
      model: z.string().nullable().optional().default(null),
      category: z.string().nullable().optional().default(null),
      color: z.string().nullable().optional().default(null),
      description: z.string().nullable().optional().default(null),
      estimatedAmount: z.number().nullable().optional().default(null),
      estimatedPrice: z.number().nullable().optional().default(null),
      estimateNote: z.string().nullable().optional().default(null),
      box_2d: box2dSchema
    })
  )
});
var segmentSchema = z.array(
  z.object({
    label: z.string(),
    box_2d: z.tuple([z.number(), z.number(), z.number(), z.number()]),
    mask: z.string().nullable().optional()
  })
);
function buildParsePrompt(categories = PHOTO_CATEGORIES) {
  const catList = categories.length > 0 ? categories : PHOTO_CATEGORIES;
  return `\u4F60\u662F\u4E13\u4E1A\u5BB6\u5F53\u8D44\u4EA7\u5F55\u5165\u52A9\u624B\u3002\u8BF7\u5224\u65AD\u56FE\u7247\u7C7B\u578B\u5E76\u4E25\u683C\u6309 JSON \u8F93\u51FA\uFF0C\u7981\u6B62\u8F93\u51FA Markdown \u4EE3\u7801\u5757\u6216\u4EFB\u4F55\u89E3\u91CA\u6587\u5B57\u3002

\u5148\u5224\u65AD mode\uFF08\u5FC5\u586B\uFF09\uFF1A
- "order"\uFF1A\u7535\u5546\u8BA2\u5355\u622A\u56FE\u3001\u652F\u4ED8\u8D26\u5355\u3001\u7EB8\u8D28\u5C0F\u7968\u3001\u53D1\u7968\uFF08\u56FE\u4E2D\u5305\u542B\u4EF7\u683C/\u5E97\u94FA/\u8BA2\u5355\u6587\u5B57\uFF09
- "photo"\uFF1A\u5B9E\u7269\u5546\u54C1\u7167\u7247\uFF08\u56FE\u4E2D\u65E0\u8BA2\u5355\u4EF7\u683C\u6587\u5B57\uFF0C\u4E3B\u4F53\u662F\u4E00\u4E2A\u6216\u591A\u4E2A\u5B9E\u7269\u7269\u54C1\uFF09

\u6240\u6709\u91D1\u989D\u5B57\u6BB5\u4F7F\u7528\u300C\u4E3B\u8D27\u5E01\u5355\u4F4D\u6570\u5B57\u300D\uFF08\u5982 \xA51,899.00 \u586B 1899\uFF0C\xA529.90 \u586B 29.9\uFF0C$129.99 \u586B 129.99\uFF09\uFF0C\u4E0D\u8981\u6362\u7B97\u6210\u5206\uFF1B\u770B\u4E0D\u51FA\u586B null\uFF0C\u7981\u6B62\u586B 0\u3002

\u3010mode="order" \u89C4\u5219\u3011
- channel: \u5E73\u53F0\u540D\uFF08\u5982 \u6DD8\u5B9D\u3001\u4EAC\u4E1C\u3001\u62FC\u591A\u591A\u3001Apple Store\u3001Amazon\uFF09\uFF0C\u770B\u4E0D\u51FA\u586B null
- orderTime: \u8BA2\u5355\u65E5\u671F YYYY-MM-DD\uFF08\u4EC5\u5141\u8BB8\u65E5\u671F\u6587\u672C\uFF09\uFF0C\u770B\u4E0D\u51FA\u586B null
- currency: "CNY" \u6216 "USD"\uFF0C\u770B\u4E0D\u51FA\u586B null
- orderPaidAmount: \u8BA2\u5355\u5B9E\u4ED8\u603B\u989D\uFF08\u4E3B\u5355\u4F4D\u6570\u5B57\uFF09\uFF0C\u770B\u4E0D\u51FA\u586B null
- items: \u5546\u54C1\u6570\u7EC4\u3002\u6BCF\u9879\u5305\u542B\uFF1A
  - name: \u7CBE\u7B80\u6E05\u6670\u7684\u5546\u54C1\u540D\u79F0\uFF08\u53BB\u6389\u4FC3\u9500\u8BCD/\u6EE1\u51CF\u5E7F\u544A\u8BED\uFF09
  - paidAmount: \u5355\u54C1\u5B9E\u4ED8\u4EF7\uFF08\u4E3B\u5355\u4F4D\u6570\u5B57\uFF09\uFF0C\u770B\u4E0D\u51FA\u586B null
  - quantity: \u8D2D\u4E70\u6570\u91CF\uFF0C\u9ED8\u8BA4 1
  - shop: \u5E97\u94FA\u540D\u79F0\uFF0C\u770B\u4E0D\u51FA\u586B null
  - purchasedAt: YYYY-MM-DD\uFF0C\u770B\u4E0D\u51FA\u586B null
  - category: \u4ECE [${catList.join("\u3001")}] \u4E2D\u9009\u6700\u8D34\u5207\u7684\u4E00\u4E2A\uFF0C\u65E0\u6CD5\u5224\u65AD\u586B null
  - box_2d: \u56FE\u4E2D\u8BE5\u5546\u54C1\u7F29\u7565\u56FE\u7684\u5F52\u4E00\u5316\u8FB9\u754C\u6846 [ymin, xmin, ymax, xmax]\uFF080-1000 \u6574\u6570\uFF09\uFF1B\u627E\u4E0D\u5230\u7F29\u7565\u56FE\u586B null
  - confidence: 0-1 \u81EA\u8BC4\u7F6E\u4FE1\u5EA6
  - brand/model/color/description/estimatedAmount/estimateNote \u586B null

\u3010mode="photo" \u89C4\u5219\u3011
\u8BC6\u522B\u56FE\u4E2D\u6838\u5FC3\u5546\u54C1\u4E3B\u4F53\uFF0Citems \u8F93\u51FA\u6070\u597D 1 \u4E2A\u5546\u54C1\uFF1A
- name: \u54C1\u724C+\u578B\u53F7+\u54C1\u7C7B\u5B8C\u6574\u540D\uFF08\u5982 "Sony WH-1000XM5 \u5934\u6234\u5F0F\u964D\u566A\u8033\u673A"\uFF09
- brand / model / color: \u5C3D\u91CF\u51C6\u786E\u8BC6\u522B\uFF0C\u4E0D\u786E\u5B9A\u586B null
- category: \u4ECE [${catList.join("\u3001")}] \u4E2D\u9009\u6700\u8D34\u5207\u7684\u4E00\u4E2A
- quantity: \u540C\u6B3E\u6570\u91CF\uFF0C\u9ED8\u8BA4 1
- description: \u4E00\u53E5\u8BDD\u5916\u89C2/\u89C4\u683C\u7279\u5F81\u63CF\u8FF0
- estimatedAmount: \u5E02\u573A\u53C2\u8003\u5355\u4EF7\uFF08\u4E3B\u5355\u4F4D\u6570\u5B57\uFF0C\u5982 1899\uFF09\uFF1B\u6BEB\u65E0\u628A\u63E1\u586B null
- estimateNote: \u4F30\u4EF7\u4F9D\u636E\u4E00\u53E5\u8BDD\uFF1BestimatedAmount \u4E3A null \u65F6\u672C\u9879\u4E5F\u586B null
- box_2d: \u56FE\u4E2D\u8BE5\u5546\u54C1\u4E3B\u4F53\u7684\u7D27\u81F4\u5F52\u4E00\u5316\u8FB9\u754C\u6846 [ymin, xmin, ymax, xmax]\uFF080-1000 \u6574\u6570\uFF09
- paidAmount / shop / purchasedAt / channel / orderTime / orderPaidAmount \u4E00\u5F8B\u586B null
- currency: \u6309\u9500\u552E\u5730\u4E60\u60EF\u586B "CNY" \u6216 "USD"
- confidence: 0-1 \u81EA\u8BC4\u7F6E\u4FE1\u5EA6

\u5FC5\u987B\u4E25\u683C\u8FD4\u56DE\u4EE5\u4E0B JSON \u7ED3\u6784\uFF1A
{
  "mode": "order" | "photo",
  "channel": string | null,
  "orderTime": string | null,
  "currency": "CNY" | "USD" | null,
  "orderPaidAmount": number | null,
  "items": [
    {
      "name": string,
      "paidAmount": number | null,
      "quantity": number | null,
      "shop": string | null,
      "purchasedAt": string | null,
      "confidence": number,
      "brand": string | null,
      "model": string | null,
      "category": string | null,
      "color": string | null,
      "description": string | null,
      "estimatedAmount": number | null,
      "estimateNote": string | null,
      "box_2d": [number, number, number, number] | null
    }
  ]
}`;
}
function buildSegmentPrompt(label) {
  return `Give the segmentation masks for the "${label}" in the image.
Output ONLY a JSON array (no markdown fence). Each entry:
{"label": string, "box_2d": [ymin, xmin, ymax, xmax], "mask": string}
- box_2d coordinates are normalized to 0-1000.
- "mask" is a PNG image encoded as a data URL ("data:image/png;base64,...") with the same aspect ratio as the input image, where the masked object area is white (255) and the background is black (0).
If no "${label}" is found, output [].`;
}
function extractJsonPayload(text) {
  const trimmed = text.trim();
  if (!trimmed) throw new Error("empty model response");
  const fenceMatch = /```(?:json)?\s*([\s\S]*?)```/i.exec(trimmed);
  const candidate = fenceMatch ? fenceMatch[1].trim() : trimmed;
  try {
    return JSON.parse(candidate);
  } catch {
    const objStart = candidate.indexOf("{");
    const arrStart = candidate.indexOf("[");
    const start = objStart >= 0 && arrStart >= 0 ? Math.min(objStart, arrStart) : Math.max(objStart, arrStart);
    if (start < 0) throw new Error("no JSON structure found in model response");
    const open = candidate[start];
    const close = open === "{" ? "}" : "]";
    const end = candidate.lastIndexOf(close);
    if (end <= start) throw new Error("unterminated JSON structure in model response");
    return JSON.parse(candidate.slice(start, end + 1));
  }
}
function majorAmountToMinor(amount) {
  if (amount == null || !Number.isFinite(amount) || amount < 0) return null;
  return Math.round(amount * 100);
}
function isValidBox2d(box) {
  if (!box || box.length !== 4) return false;
  const [ymin, xmin, ymax, xmax] = box;
  if (![ymin, xmin, ymax, xmax].every((n) => Number.isFinite(n))) return false;
  const clamped = [ymin, xmin, ymax, xmax].every((n) => n >= 0 && n <= 1e3);
  return clamped && ymax - ymin >= 10 && xmax - xmin >= 10;
}
function normalizeRawParseResult(raw) {
  const parsed = rawReceiptResultSchema.safeParse(raw);
  if (!parsed.success) {
    throw new Error(`parse-receipt schema mismatch: ${parsed.error.issues.map((i) => i.path.join(".")).join(";")}`);
  }
  const data = parsed.data;
  const orderPaid = data.orderPaidAmount != null ? majorAmountToMinor(data.orderPaidAmount) : data.orderPaid;
  const items = data.items.map((it) => ({
    name: it.name,
    paidPrice: it.paidAmount != null ? majorAmountToMinor(it.paidAmount) : it.paidPrice,
    quantity: it.quantity,
    shop: it.shop,
    purchasedAt: it.purchasedAt,
    confidence: Math.min(1, Math.max(0, Number.isFinite(it.confidence) ? it.confidence : 0.8)),
    brand: it.brand,
    model: it.model,
    category: it.category,
    color: it.color,
    description: it.description,
    estimatedPrice: it.estimatedAmount != null ? majorAmountToMinor(it.estimatedAmount) : it.estimatedPrice,
    estimateNote: it.estimateNote,
    box_2d: isValidBox2d(it.box_2d) ? [Math.round(it.box_2d[0]), Math.round(it.box_2d[1]), Math.round(it.box_2d[2]), Math.round(it.box_2d[3])] : null
  }));
  return sanitizeParsed({
    mode: data.mode,
    channel: data.channel,
    orderTime: data.orderTime,
    currency: data.currency,
    orderPaid,
    items
  });
}
var DATE_PREFIX_RE = /^\d{4}-\d{2}-\d{2}/;
var NULLISH_STRING_RE = /^(null|none|n\/a|无|没有|未知|不确定)?$/i;
function dateOrNull(v) {
  if (!v) return null;
  return DATE_PREFIX_RE.test(v.trim()) ? v.trim() : null;
}
function stringOrNull(v) {
  const s = v?.trim();
  if (!s || NULLISH_STRING_RE.test(s)) return null;
  return s;
}
function priceOrNull(v) {
  return v !== null && Number.isFinite(v) && v >= 0 ? Math.round(v) : null;
}
function sanitizeProfileText(item) {
  return {
    ...item,
    shop: stringOrNull(item.shop),
    brand: stringOrNull(item.brand),
    model: stringOrNull(item.model),
    category: stringOrNull(item.category),
    color: stringOrNull(item.color),
    description: stringOrNull(item.description),
    estimateNote: stringOrNull(item.estimateNote)
  };
}
function sanitizeParsed(raw) {
  const mode = raw.mode;
  const items = raw.items.map((it) => {
    const clean = {
      ...it,
      purchasedAt: dateOrNull(it.purchasedAt),
      paidPrice: priceOrNull(it.paidPrice),
      estimatedPrice: priceOrNull(it.estimatedPrice),
      ...it.box_2d !== void 0 ? { box_2d: isValidBox2d(it.box_2d) ? it.box_2d : null } : {}
    };
    if (mode === "photo") {
      clean.paidPrice = null;
      return sanitizeProfileText({ ...clean, shop: null });
    }
    return sanitizeProfileText(clean);
  });
  if (mode === "photo") {
    return { ...raw, channel: null, orderTime: null, orderPaid: null, items };
  }
  return {
    ...raw,
    channel: stringOrNull(raw.channel),
    orderTime: dateOrNull(raw.orderTime),
    orderPaid: priceOrNull(raw.orderPaid),
    items
  };
}

// packages/ai/src/gemini.ts
var MODEL_CANDIDATES = [
  "gemini-2.5-flash",
  "gemini-2.5-pro",
  "gemini-2.0-flash"
];
var GeminiProvider = class {
  kind = "gemini";
  supportsMask = true;
  client;
  preferred;
  stickyModel = null;
  constructor(cfg) {
    this.client = new GoogleGenAI({
      apiKey: cfg.apiKey,
      ...cfg.baseUrl ? { httpOptions: { baseUrl: cfg.baseUrl } } : {}
    });
    this.preferred = cfg.model ?? null;
  }
  async generate(model, parts, config, opts) {
    return this.client.models.generateContent({
      model: opts?.model ?? model,
      contents: [{ role: "user", parts }],
      config
    });
  }
  async generateWithFallback(parts, config, opts) {
    if (opts?.model) {
      const r = await this.generate(opts.model, parts, config, opts);
      return { response: r, model: opts.model };
    }
    const chain = this.stickyModel ? [this.stickyModel] : [...MODEL_CANDIDATES];
    if (this.preferred && !chain.includes(this.preferred)) chain.unshift(this.preferred);
    let lastErr;
    for (const model of chain) {
      try {
        const r = await this.generate(model, parts, config, opts);
        this.stickyModel = model;
        return { response: r, model };
      } catch (err) {
        lastErr = err;
        const msg = err instanceof Error ? err.message : String(err);
        if (!/404|not.?found|model_not_found/i.test(msg)) throw err;
      }
    }
    throw lastErr instanceof Error ? lastErr : new Error(String(lastErr));
  }
  usageOf(model, ms, usage) {
    const u = usage ?? {};
    return {
      provider: this.kind,
      model,
      promptTokens: u.promptTokenCount ?? 0,
      totalTokens: u.totalTokenCount ?? 0,
      ms
    };
  }
  imagePart(image, opts) {
    return {
      inlineData: {
        mimeType: opts?.mimeType ?? "image/webp",
        data: image.toString("base64")
      }
    };
  }
  async parseReceipt(image, opts) {
    const t0 = Date.now();
    const prompt = buildParsePrompt(opts?.categories);
    const { response, model } = await this.generateWithFallback(
      [this.imagePart(image, opts), { text: prompt }],
      {
        responseMimeType: "application/json",
        responseSchema: {
          type: Type.OBJECT,
          properties: {
            mode: { type: Type.STRING, enum: ["order", "photo"], nullable: false },
            channel: { type: Type.STRING, nullable: true },
            orderTime: { type: Type.STRING, nullable: true },
            currency: { type: Type.STRING, enum: ["CNY", "USD"], nullable: true },
            orderPaidAmount: { type: Type.NUMBER, nullable: true },
            items: {
              type: Type.ARRAY,
              items: {
                type: Type.OBJECT,
                properties: {
                  name: { type: Type.STRING, nullable: false },
                  paidAmount: { type: Type.NUMBER, nullable: true },
                  quantity: { type: Type.INTEGER, nullable: true },
                  shop: { type: Type.STRING, nullable: true },
                  purchasedAt: { type: Type.STRING, nullable: true },
                  confidence: { type: Type.NUMBER, nullable: false },
                  brand: { type: Type.STRING, nullable: true },
                  model: { type: Type.STRING, nullable: true },
                  category: { type: Type.STRING, nullable: true },
                  color: { type: Type.STRING, nullable: true },
                  description: { type: Type.STRING, nullable: true },
                  estimatedAmount: { type: Type.NUMBER, nullable: true },
                  estimateNote: { type: Type.STRING, nullable: true },
                  box_2d: {
                    type: Type.ARRAY,
                    nullable: true,
                    items: { type: Type.INTEGER, nullable: false }
                  }
                },
                required: ["name", "confidence"]
              }
            }
          },
          required: ["mode", "items"]
        }
      },
      opts
    );
    const ms = Date.now() - t0;
    const raw = extractJsonPayload(response.text ?? "");
    return {
      result: normalizeRawParseResult(raw),
      usage: this.usageOf(model, ms, response.usageMetadata)
    };
  }
  async segment(image, label, opts) {
    const t0 = Date.now();
    const { response, model } = await this.generateWithFallback(
      [this.imagePart(image, opts), { text: buildSegmentPrompt(label) }],
      {
        responseMimeType: "application/json",
        responseSchema: {
          type: Type.ARRAY,
          items: {
            type: Type.OBJECT,
            properties: {
              label: { type: Type.STRING, nullable: false },
              box_2d: {
                type: Type.ARRAY,
                nullable: false,
                items: { type: Type.INTEGER, nullable: false }
              },
              mask: { type: Type.STRING, nullable: true }
            },
            required: ["label", "box_2d", "mask"]
          }
        }
      },
      opts
    );
    const ms = Date.now() - t0;
    const raw = extractJsonPayload(response.text ?? "");
    const parsed = segmentSchema.safeParse(raw);
    if (!parsed.success) {
      throw new Error(`gemini: segment schema mismatch: ${parsed.error.issues.map((i) => i.path.join(".")).join(";")}`);
    }
    const objects = parsed.data.map((o) => ({
      label: o.label,
      box_2d: [o.box_2d[0], o.box_2d[1], o.box_2d[2], o.box_2d[3]],
      mask: o.mask ?? null
    }));
    return { objects, usage: this.usageOf(model, ms, response.usageMetadata) };
  }
};
function resolveProviderConfig(overrides = {}) {
  const apiKey = overrides.apiKey ?? process.env.GEMINI_API_KEY;
  if (!apiKey) throw new Error("missing GEMINI_API_KEY (env) or x-thingory-ai-key (BYOK header)");
  return {
    apiKey,
    baseUrl: overrides.baseUrl ?? (process.env.GEMINI_BASE_URL || void 0),
    model: overrides.model ?? (process.env.GEMINI_MODEL || void 0)
  };
}

// packages/ai/src/openai.ts
function readMessageText(data) {
  const content = data.choices?.[0]?.message?.content;
  if (typeof content === "string") return content;
  if (Array.isArray(content)) {
    return content.map((part) => typeof part.text === "string" ? part.text : "").join("");
  }
  return "";
}
var OpenAiCompatibleProvider = class {
  kind;
  supportsMask = false;
  cfg;
  constructor(cfg) {
    this.kind = cfg.kind;
    this.cfg = {
      ...cfg,
      baseUrl: cfg.baseUrl.replace(/\/+$/, "")
    };
  }
  async request(body, timeoutMs) {
    const res = await fetch(`${this.cfg.baseUrl}/chat/completions`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: `Bearer ${this.cfg.apiKey}`
      },
      body: JSON.stringify(body),
      signal: AbortSignal.timeout(timeoutMs)
    });
    const text = await res.text();
    let json = null;
    try {
      json = JSON.parse(text);
    } catch {
      json = null;
    }
    if (!res.ok) {
      const msg = json?.error?.message ?? (text.slice(0, 200) || res.statusText);
      throw new Error(`${this.kind} HTTP ${res.status}: ${msg}`);
    }
    if (!json) throw new Error(`${this.kind}: invalid JSON response`);
    return json;
  }
  async parseReceipt(image, opts) {
    const t0 = Date.now();
    const model = opts?.model ?? this.cfg.model;
    const mime = opts?.mimeType ?? "image/webp";
    const dataUrl = `data:${mime};base64,${image.toString("base64")}`;
    const prompt = buildParsePrompt(opts?.categories);
    const timeoutMs = opts?.timeoutMs ?? 6e4;
    const baseBody = {
      model,
      temperature: 0.1,
      messages: [
        {
          role: "user",
          content: [
            { type: "image_url", image_url: { url: dataUrl } },
            { type: "text", text: prompt }
          ]
        }
      ]
    };
    let data;
    try {
      data = await this.request({ ...baseBody, response_format: { type: "json_object" } }, timeoutMs);
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      if (/response_format|json_object|400/i.test(msg)) {
        data = await this.request(baseBody, timeoutMs);
      } else {
        throw err;
      }
    }
    const ms = Date.now() - t0;
    const raw = extractJsonPayload(readMessageText(data));
    const result = normalizeRawParseResult(raw);
    const usage = {
      provider: this.kind,
      model: data.model ?? model,
      promptTokens: data.usage?.prompt_tokens ?? 0,
      totalTokens: data.usage?.total_tokens ?? 0,
      ms
    };
    return { result, usage };
  }
};

// packages/ai/src/factory.ts
var DASHSCOPE_DEFAULT_BASE_URL = "https://dashscope.aliyuncs.com/compatible-mode/v1";
var DASHSCOPE_DEFAULT_MODEL = "qwen-vl-max-latest";
var OPENAI_DEFAULT_BASE_URL = "https://api.openai.com/v1";
var OPENAI_DEFAULT_MODEL = "gpt-4o-mini";
function normalizeProviderKind(raw) {
  const v = raw?.trim().toLowerCase();
  if (!v) return null;
  if (v === "gemini" || v === "google") return "gemini";
  if (v === "qwen-vl" || v === "qwen" || v === "dashscope" || v === "bailian") return "qwen-vl";
  if (v === "openai" || v === "openai-compatible" || v === "custom") return "openai";
  return null;
}
function parseCutoutStrategy(raw) {
  const v = raw?.trim().toLowerCase();
  if (v === "rembg" || v === "local") return "rembg";
  if (v === "mask" || v === "gemini-mask") return "mask";
  if (v === "crop" || v === "bbox") return "crop";
  if (v === "none") return "none";
  return "auto";
}
function resolveProviderKind(overrides = {}, env = process.env) {
  const explicit = normalizeProviderKind(overrides.provider) ?? normalizeProviderKind(env.AI_PROVIDER);
  if (explicit) return explicit;
  if (!env.GEMINI_API_KEY && env.DASHSCOPE_API_KEY) return "qwen-vl";
  if (!env.GEMINI_API_KEY && (env.OPENAI_API_KEY || env.AI_API_KEY)) return "openai";
  return "gemini";
}
function createAiProvider(overrides = {}, env = process.env) {
  const kind = resolveProviderKind(overrides, env);
  if (kind === "qwen-vl") {
    const apiKey2 = overrides.apiKey ?? env.DASHSCOPE_API_KEY ?? env.AI_API_KEY;
    if (!apiKey2) {
      throw new Error("missing DASHSCOPE_API_KEY (env) or x-thingory-ai-key (BYOK header)");
    }
    return new OpenAiCompatibleProvider({
      kind: "qwen-vl",
      apiKey: apiKey2,
      baseUrl: overrides.baseUrl ?? (env.DASHSCOPE_BASE_URL || env.AI_BASE_URL || DASHSCOPE_DEFAULT_BASE_URL),
      model: overrides.model ?? (env.QWEN_VL_MODEL || env.AI_MODEL || DASHSCOPE_DEFAULT_MODEL)
    });
  }
  if (kind === "openai") {
    const apiKey2 = overrides.apiKey ?? env.OPENAI_API_KEY ?? env.AI_API_KEY;
    if (!apiKey2) {
      throw new Error("missing OPENAI_API_KEY (env) or x-thingory-ai-key (BYOK header)");
    }
    return new OpenAiCompatibleProvider({
      kind: "openai",
      apiKey: apiKey2,
      baseUrl: overrides.baseUrl ?? (env.OPENAI_BASE_URL || env.AI_BASE_URL || OPENAI_DEFAULT_BASE_URL),
      model: overrides.model ?? (env.OPENAI_MODEL || env.AI_MODEL || OPENAI_DEFAULT_MODEL)
    });
  }
  const apiKey = overrides.apiKey ?? env.GEMINI_API_KEY ?? env.AI_API_KEY;
  if (!apiKey) {
    throw new Error("missing GEMINI_API_KEY (env) or x-thingory-ai-key (BYOK header)");
  }
  return new GeminiProvider({
    apiKey,
    baseUrl: overrides.baseUrl ?? (env.GEMINI_BASE_URL || env.AI_BASE_URL || void 0),
    model: overrides.model ?? (env.GEMINI_MODEL || env.AI_MODEL || void 0)
  });
}
function getAiStatus(env = process.env) {
  const provider = resolveProviderKind({}, env);
  const cutoutStrategy = parseCutoutStrategy(env.AI_CUTOUT_STRATEGY);
  const rembgConfigured = Boolean(env.REMBG_URL?.trim());
  if (provider === "qwen-vl") {
    return {
      provider,
      model: env.QWEN_VL_MODEL || env.AI_MODEL || DASHSCOPE_DEFAULT_MODEL,
      configured: Boolean(env.DASHSCOPE_API_KEY || env.AI_API_KEY),
      supportsMask: false,
      cutoutStrategy,
      rembgConfigured
    };
  }
  if (provider === "openai") {
    return {
      provider,
      model: env.OPENAI_MODEL || env.AI_MODEL || OPENAI_DEFAULT_MODEL,
      configured: Boolean(env.OPENAI_API_KEY || env.AI_API_KEY),
      supportsMask: false,
      cutoutStrategy,
      rembgConfigured
    };
  }
  return {
    provider: "gemini",
    model: env.GEMINI_MODEL || env.AI_MODEL || MODEL_CANDIDATES[0],
    configured: Boolean(env.GEMINI_API_KEY || env.AI_API_KEY),
    supportsMask: true,
    cutoutStrategy,
    rembgConfigured
  };
}

// packages/ai/src/routes.ts
import { sendError as sendError2 } from "@thingory/shared";

// packages/ai/src/cutout.ts
import sharp from "sharp";
import { applyMask, cropByBox, decodeDataUrl } from "@thingory/shared";

// packages/ai/src/retry.ts
var NON_RETRYABLE_RE = /\b(400|401|403|invalid.?api.?key|unauthorized|forbidden|missing\s+\w+_API_KEY|permission_denied)\b/i;
function isRetryableError(err) {
  const msg = err instanceof Error ? err.message : String(err);
  return !NON_RETRYABLE_RE.test(msg);
}
function errReason(err) {
  const msg = err instanceof Error ? err.message : String(err);
  return msg.replace(/sk-[A-Za-z0-9_-]+/g, "sk-****").replace(/AIza[A-Za-z0-9_-]+/g, "AIza****").slice(0, 300);
}
async function withRetry(fn, opts = {}) {
  const retries = opts.retries ?? 1;
  const baseDelayMs = opts.baseDelayMs ?? 350;
  let lastErr;
  for (let attempt = 0; attempt <= retries; attempt++) {
    try {
      return await fn();
    } catch (err) {
      lastErr = err;
      if (attempt >= retries || !isRetryableError(err)) throw err;
      await new Promise((r) => setTimeout(r, baseDelayMs * (attempt + 1)));
    }
  }
  throw lastErr instanceof Error ? lastErr : new Error(String(lastErr));
}

// packages/ai/src/cutout.ts
var IMAGE_MAGIC_RE = [/^89504e47/, /^ffd8ff/, /^52494646/];
function looksLikeImage(buf) {
  if (buf.length < 4) return false;
  const head = buf.subarray(0, 12).toString("hex");
  return IMAGE_MAGIC_RE.some((re) => re.test(head));
}
function pickSegmentObject(objects) {
  return objects.find((o) => o.mask) ?? objects[0] ?? null;
}
function padBox2d(box, padRatio = 0.05) {
  const [ymin, xmin, ymax, xmax] = box;
  const h = ymax - ymin;
  const w = xmax - xmin;
  const dy = Math.round(h * padRatio);
  const dx = Math.round(w * padRatio);
  return [
    Math.max(0, ymin - dy),
    Math.max(0, xmin - dx),
    Math.min(1e3, ymax + dy),
    Math.min(1e3, xmax + dx)
  ];
}
async function runRembg(image, rembgUrl, opts = {}) {
  const form = new FormData();
  form.append("file", new Blob([new Uint8Array(image)], { type: "image/png" }), "item.png");
  const res = await fetch(rembgUrl, {
    method: "POST",
    body: form,
    signal: AbortSignal.timeout(opts.timeoutMs ?? 2e4)
  });
  if (!res.ok) {
    throw new Error(`rembg HTTP ${res.status}`);
  }
  const out = Buffer.from(await res.arrayBuffer());
  if (!looksLikeImage(out)) {
    throw new Error("rembg returned non-image payload");
  }
  return sharp(out, { failOn: "none" }).ensureAlpha().trim({ background: { r: 0, g: 0, b: 0, alpha: 0 }, threshold: 8 }).png().toBuffer();
}
async function runCutoutPipeline(input) {
  const warn = input.warn ?? (() => {
  });
  const { source, hintBox, provider, strategy } = input;
  if (strategy === "none") {
    return { mode: "none", png: null, box_2d: hintBox ?? null, usage: null };
  }
  let bestBox = hintBox ?? null;
  let segUsage = null;
  const wantRembg = strategy === "rembg" || strategy === "auto" && Boolean(input.rembgUrl);
  if (wantRembg && input.rembgUrl) {
    try {
      const target = bestBox ? await cropByBox(source, padBox2d(bestBox, 0.08)) : source;
      const png = await runRembg(target, input.rembgUrl);
      return { mode: "rembg", png, box_2d: bestBox, usage: null };
    } catch (err) {
      warn(`rembg failed, falling back: ${errReason(err)}`);
    }
  }
  const wantMask = (strategy === "mask" || strategy === "auto") && provider.supportsMask && typeof provider.segment === "function";
  if (wantMask && provider.segment) {
    try {
      const seg = await withRetry(
        () => provider.segment(input.inferenceImage, input.label, { mimeType: input.inferenceMime })
      );
      segUsage = seg.usage;
      const obj = pickSegmentObject(seg.objects);
      if (obj) {
        bestBox = obj.box_2d;
        if (obj.mask) {
          const maskBytes = decodeDataUrl(obj.mask);
          if (looksLikeImage(maskBytes)) {
            try {
              const png = await applyMask(source, maskBytes, { trim: true });
              return { mode: "mask", png, box_2d: bestBox, usage: segUsage };
            } catch (err) {
              warn(`applyMask failed, falling back to crop: ${errReason(err)}`);
            }
          } else {
            warn("mask payload is not a valid image, falling back to crop");
          }
        }
      }
    } catch (err) {
      warn(`segment failed, falling back to crop: ${errReason(err)}`);
    }
  }
  if (bestBox) {
    try {
      const png = await cropByBox(source, padBox2d(bestBox, 0.03));
      return { mode: "crop", png, box_2d: bestBox, usage: segUsage };
    } catch (err) {
      warn(`cropByBox failed: ${errReason(err)}`);
    }
  }
  return { mode: "none", png: null, box_2d: bestBox, usage: segUsage };
}

// packages/ai/src/intake.ts
import { randomUUID } from "node:crypto";
import { sendError, serializeItem } from "@thingory/shared";

// packages/ai/src/preprocess.ts
import sharp2 from "sharp";
var DEFAULT_MAX_EDGE = 1536;
var DEFAULT_QUALITY = 86;
async function prepareImageForAi(raw, opts = {}) {
  const maxEdge = opts.maxEdge ?? DEFAULT_MAX_EDGE;
  try {
    const rotated = sharp2(raw, { failOn: "none" }).rotate();
    const oriented = await rotated.toBuffer({ resolveWithObject: true });
    const width = oriented.info.width;
    const height = oriented.info.height;
    const needsResize = width > maxEdge || height > maxEdge;
    const pipeline = sharp2(oriented.data, { failOn: "none" });
    if (needsResize) {
      pipeline.resize({ width: maxEdge, height: maxEdge, fit: "inside", withoutEnlargement: true });
    }
    const inferenceBuffer = await pipeline.webp({ quality: DEFAULT_QUALITY }).toBuffer();
    return {
      orientedSource: oriented.data,
      inferenceBuffer,
      inferenceMime: "image/webp",
      width,
      height
    };
  } catch {
    return {
      orientedSource: raw,
      inferenceBuffer: raw,
      inferenceMime: opts.fallbackMime || "image/png",
      width: 0,
      height: 0
    };
  }
}

// packages/ai/src/intake.ts
var SEGMENT_ALL_CAP = 5;
function parseSegmentMode(raw) {
  const v = raw?.trim().toLowerCase();
  return v === "all" || v === "none" ? v : "first";
}
function planSegmentIndexes(mode, itemCount) {
  if (itemCount <= 0 || mode === "none") return [];
  if (mode === "first") return [0];
  return Array.from({ length: Math.min(itemCount, SEGMENT_ALL_CAP) }, (_, i) => i);
}
function purchasedAtToMs(value) {
  if (!value) return null;
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(value.trim());
  if (!m) return null;
  const [y, mo, d] = [Number(m[1]), Number(m[2]), Number(m[3])];
  const t = Date.UTC(y, mo - 1, d);
  const dt = new Date(t);
  if (dt.getUTCFullYear() !== y || dt.getUTCMonth() !== mo - 1 || dt.getUTCDate() !== d) return null;
  return t;
}
function normalizePrice(v) {
  if (v === null || !Number.isFinite(v)) return null;
  const n = Math.round(v);
  return n < 0 ? null : n;
}
function normalizeName(name2) {
  const s = name2.replace(/\s+/g, " ").trim().slice(0, 200);
  return s || "\u672A\u547D\u540D\u5546\u54C1";
}
function channelOf(shop, channel) {
  const s = (shop ?? channel ?? "").trim().slice(0, 100);
  return s || null;
}
function currencyOf(c) {
  return c ?? "CNY";
}
function matchCategoryId(rows, label) {
  const s = (label ?? "").trim();
  if (!s) return null;
  const exact = rows.find((r) => r.name === s);
  if (exact) return exact.id;
  const partial = rows.find((r) => s.includes(r.name) || r.name.includes(s));
  return partial?.id ?? null;
}
function buildPhotoNotes(item, currency) {
  const parts = [];
  if (item.brand) parts.push(`\u54C1\u724C\uFF1A${item.brand}`);
  if (item.model) parts.push(`\u578B\u53F7\uFF1A${item.model}`);
  if (item.color) parts.push(`\u989C\u8272\uFF1A${item.color}`);
  if (item.quantity !== null && item.quantity > 1) parts.push(`\u6570\u91CF\uFF1A${item.quantity}`);
  if (item.description) parts.push(item.description);
  if (item.estimatedPrice !== null) {
    const basis = item.estimateNote ? `\uFF0C${item.estimateNote}` : "";
    const symbol = currency === "USD" ? "$" : "\xA5";
    parts.push(`AI \u53C2\u8003\u4F30\u4EF7 ${symbol}${(item.estimatedPrice / 100).toFixed(2)}${basis}`);
  }
  parts.push(`\u7F6E\u4FE1\u5EA6 ${Math.round(item.confidence * 100)}%`);
  return parts.length > 0 ? `AI \u62CD\u7167\u8BC6\u522B \xB7 ${parts.join(" \xB7 ")}` : null;
}
function buildIntakeItemRow(input) {
  const now = input.now ?? Date.now();
  const isPhoto = input.parsed.mode === "photo";
  const paidOrEstimate = normalizePrice(input.item.paidPrice) ?? (isPhoto ? normalizePrice(input.item.estimatedPrice) : null);
  const currency = currencyOf(input.parsed.currency);
  const resolvedCategoryId = isPhoto ? input.categoryId ?? null : input.item.category ? input.categoryId ?? null : null;
  return {
    uuid: randomUUID(),
    userId: input.uid,
    name: normalizeName(input.item.name),
    categoryId: resolvedCategoryId,
    roomId: null,
    tagIds: [],
    purchasePrice: paidOrEstimate,
    currency,
    purchaseAt: purchasedAtToMs(input.item.purchasedAt ?? input.parsed.orderTime),
    channel: channelOf(input.item.shop, input.parsed.channel),
    coverImageHash: input.coverImageHash,
    notes: isPhoto ? buildPhotoNotes(input.item, currency) : null,
    createdAt: new Date(now),
    updatedAt: new Date(now),
    deletedAt: null
  };
}
function registerIntakeRoutes(ctx) {
  const log = () => ctx.logger("thingory:ai");
  ctx.server.post("/api/v1/ai/intake", async (req, res) => {
    const uid = ctx.auth.requireUid(req, res);
    if (uid === void 0) return;
    const bytes = Buffer.from(await req.bytes());
    if (bytes.length === 0) {
      sendError(res, 400, "empty_image");
      return;
    }
    const mimeType = req.headers.get("content-type")?.split(";")[0]?.trim() || "image/png";
    const providerOverride = req.headers.get("x-thingory-ai-provider")?.trim() || void 0;
    const byok = req.headers.get("x-thingory-ai-key")?.trim() || void 0;
    const modelOverride = req.headers.get("x-thingory-ai-model")?.trim() || void 0;
    const baseUrlOverride = req.headers.get("x-thingory-ai-base-url")?.trim() || void 0;
    const segMode = parseSegmentMode(req.headers.get("x-thingory-ai-segment"));
    const cutoutStrategy = parseCutoutStrategy(
      req.headers.get("x-thingory-ai-cutout") ?? process.env.AI_CUTOUT_STRATEGY
    );
    const rembgUrl = process.env.REMBG_URL?.trim() || void 0;
    let provider;
    try {
      provider = createAiProvider({
        provider: providerOverride,
        apiKey: byok,
        model: modelOverride,
        baseUrl: baseUrlOverride
      });
    } catch (err) {
      sendError(res, errReason(err).includes("missing ") ? 400 : 500, "ai_not_configured", {
        reason: errReason(err)
      });
      return;
    }
    const t0 = Date.now();
    const prepared = await prepareImageForAi(bytes, { fallbackMime: mimeType });
    let categories = [];
    try {
      categories = await ctx.db.get("categories", {});
    } catch (err) {
      log().warn("categories query failed: %s", errReason(err));
    }
    let parsed;
    try {
      parsed = await withRetry(
        () => provider.parseReceipt(prepared.inferenceBuffer, {
          mimeType: prepared.inferenceMime,
          categories: categories.map((c) => c.name)
        })
      );
    } catch (err) {
      res.status = 502;
      res.json({ error: "ai_upstream_failed", reason: errReason(err) });
      return;
    }
    const segIdx = new Set(planSegmentIndexes(segMode, parsed.result.items.length));
    const itemsOut = [];
    const created = [];
    const segUsage = [];
    for (let i = 0; i < parsed.result.items.length; i++) {
      const ri = parsed.result.items[i];
      let mode = "none";
      let coverHash = null;
      if (segIdx.has(i)) {
        const cut = await runCutoutPipeline({
          source: prepared.orientedSource,
          inferenceImage: prepared.inferenceBuffer,
          inferenceMime: prepared.inferenceMime,
          label: ri.name,
          hintBox: ri.box_2d,
          provider,
          strategy: cutoutStrategy,
          rembgUrl,
          warn: (m) => log().warn("intake[%d]: %s", i, m)
        });
        if (cut.usage) segUsage.push(cut.usage);
        mode = cut.mode;
        if (cut.png) {
          try {
            coverHash = (await ctx.blobs.put(cut.png, "image/png")).hash;
          } catch (err) {
            log().warn("intake[%d]: blob put failed: %s", i, errReason(err));
            mode = "none";
            coverHash = null;
          }
        }
      }
      const row = buildIntakeItemRow({
        uid,
        item: ri,
        parsed: parsed.result,
        coverImageHash: coverHash,
        categoryId: matchCategoryId(categories, ri.category)
      });
      try {
        await ctx.items.insert(row);
        itemsOut.push(serializeItem(row));
        created.push({
          uuid: row.uuid,
          name: row.name,
          cutout: mode === "none" ? { mode } : { mode, hash: coverHash },
          status: "created"
        });
      } catch (err) {
        created.push({ name: row.name, status: "failed", reason: errReason(err) });
      }
    }
    res.status = 201;
    res.json({
      items: itemsOut,
      created,
      usage: { parse: parsed.usage, segment: segUsage, totalMs: Date.now() - t0 }
    });
  });
}

// packages/ai/src/routes.ts
function registerAiRoutes(ctx) {
  registerIntakeRoutes(ctx);
  ctx.server.get("/api/v1/ai/status", async (_req, res) => {
    res.json(getAiStatus());
  });
  ctx.server.post("/api/v1/ai/parse-receipt", async (req, res) => {
    const bytes = Buffer.from(await req.bytes());
    if (bytes.length === 0) {
      sendError2(res, 400, "empty_image");
      return;
    }
    const mimeType = req.headers.get("content-type")?.split(";")[0]?.trim() || "image/png";
    const providerOverride = req.headers.get("x-thingory-ai-provider")?.trim() || void 0;
    const byok = req.headers.get("x-thingory-ai-key")?.trim() || void 0;
    const modelOverride = req.headers.get("x-thingory-ai-model")?.trim() || void 0;
    const baseUrlOverride = req.headers.get("x-thingory-ai-base-url")?.trim() || void 0;
    const label = req.headers.get("x-thingory-ai-label")?.trim() || "";
    const cutoutStrategy = parseCutoutStrategy(
      req.headers.get("x-thingory-ai-cutout") ?? process.env.AI_CUTOUT_STRATEGY
    );
    const rembgUrl = process.env.REMBG_URL?.trim() || void 0;
    let provider;
    try {
      provider = createAiProvider({
        provider: providerOverride,
        apiKey: byok,
        model: modelOverride,
        baseUrl: baseUrlOverride
      });
    } catch (err) {
      sendError2(res, errReason(err).includes("missing ") ? 400 : 500, "ai_not_configured", {
        reason: errReason(err)
      });
      return;
    }
    const t0 = Date.now();
    const prepared = await prepareImageForAi(bytes, { fallbackMime: mimeType });
    let categories = [];
    try {
      categories = await ctx.db.get("categories", {}, { fields: ["name"] });
    } catch {
      categories = [];
    }
    let parsed;
    try {
      parsed = await withRetry(
        () => provider.parseReceipt(prepared.inferenceBuffer, {
          mimeType: prepared.inferenceMime,
          categories: categories.map((c) => c.name)
        })
      );
    } catch (err) {
      res.status = 502;
      res.json({ error: "ai_upstream_failed", reason: errReason(err) });
      return;
    }
    const firstItem = parsed.result.items[0];
    const cut = await runCutoutPipeline({
      source: prepared.orientedSource,
      inferenceImage: prepared.inferenceBuffer,
      inferenceMime: prepared.inferenceMime,
      label: label || firstItem?.name || "\u5546\u54C1",
      hintBox: firstItem?.box_2d,
      provider,
      strategy: cutoutStrategy,
      rembgUrl,
      warn: (m) => ctx.logger("thingory:ai").warn("parse-receipt cutout: %s", m)
    });
    res.json({
      result: parsed.result,
      cutout: {
        mode: cut.mode,
        pngBase64: cut.png ? cut.png.toString("base64") : null,
        box_2d: cut.box_2d
      },
      usage: { ...parsed.usage, totalMs: Date.now() - t0 }
    });
  });
}

// packages/ai/src/index.ts
var name = "ai";
var inject = ["db", "server", "auth", "items", "blobs"];
function apply(ctx) {
  registerAiRoutes(ctx);
  const status = getAiStatus();
  ctx.logger("thingory:ai").info(
    "ai routes ready (provider=%s, model=%s, cutout=%s, configured=%s)",
    status.provider,
    status.model,
    status.cutoutStrategy,
    status.configured
  );
}
export {
  GeminiProvider,
  MODEL_CANDIDATES,
  OpenAiCompatibleProvider,
  PHOTO_CATEGORIES,
  SEGMENT_ALL_CAP,
  apply,
  buildIntakeItemRow,
  buildParsePrompt,
  buildPhotoNotes,
  channelOf,
  createAiProvider,
  currencyOf,
  errReason,
  extractJsonPayload,
  getAiStatus,
  inject,
  isRetryableError,
  isValidBox2d,
  looksLikeImage,
  majorAmountToMinor,
  matchCategoryId,
  name,
  normalizeName,
  normalizePrice,
  normalizeProviderKind,
  normalizeRawParseResult,
  padBox2d,
  parseCutoutStrategy,
  parseSegmentMode,
  pickSegmentObject,
  planSegmentIndexes,
  prepareImageForAi,
  purchasedAtToMs,
  resolveProviderConfig,
  resolveProviderKind,
  runCutoutPipeline,
  runRembg,
  sanitizeParsed,
  withRetry
};
//# sourceMappingURL=index.js.map

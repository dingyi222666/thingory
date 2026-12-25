// packages/core/src/index.ts
import { Logger } from "cordis";
var name = "core-logger";
var inject = [];
function apply(ctx) {
  const native = ctx.logger;
  ctx.reflect.provide("logger", native);
  const exporter = {
    colors: 3,
    export(message) {
      console.error(format(message));
    }
  };
  native.exporter(exporter);
  const buffered = native.buffer;
  for (const message of buffered.splice(0)) console.error(format(message));
  process.on("uncaughtException", (err) => ctx.logger("app").error(err));
  process.on("unhandledRejection", (err) => ctx.logger("app").error(err));
  ctx.logger("core-logger").info("logger service ready (exporter + buffer flush installed)");
}
function format(message) {
  const levels = ["E", "W", "I", "D"];
  const head = `${new Date(message.ts).toISOString()} [${levels[message.level] ?? "?"}] [${message.name}] `;
  return head + Logger.format({ colors: 3, export: () => {
  } }, message);
}
export {
  apply,
  inject,
  name
};
//# sourceMappingURL=index.js.map

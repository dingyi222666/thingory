#!/usr/bin/env bash
# Thingory W1.1 冒烟测试（bash + curl，无需 jq，JSON 解析用 node）
# 覆盖：register → login → 建 item → GET → PUT(LWW 拒绝旧更新) → DELETE
#       → push(含旧 updatedAt 拒绝用例) → pull 增量校验 → blobs(check/上传/秒传/下载比对)
#       → categories → 鉴权失败用例 → healthz/readyz
#  W1.1 新增：租户隔离（用户 B 对用户 A 的 item GET/PUT/DELETE 均 404、pull 互不可见、
#             push 不能占用/写入他人 uuid 与 item）、item_events 增查删+进 pull+push、
#             refresh 一次性轮换（旧 refresh 重放 401）
set -u
cd "$(dirname "$0")/.."
# 本机回环不走代理（环境中可能存在 http_proxy）
export no_proxy='*' NO_PROXY='*'

BASE="http://127.0.0.1:${SMOKE_PORT:-8799}"
DB="./data/smoke.db"
SECRET="smoke-secret-42"
PASS=0; FAIL=0
SERVER_PID=""

cleanup() {
  if [ -n "$SERVER_PID" ]; then kill "$SERVER_PID" 2>/dev/null; wait "$SERVER_PID" 2>/dev/null; fi
  rm -rf "$TMP"
}
TMP="$(mktemp -d)"
trap cleanup EXIT

pass() { PASS=$((PASS+1)); echo "  PASS  $1"; }
fail() { FAIL=$((FAIL+1)); echo "  FAIL  $1 (expected [$2], got [$3])"; }
check() { # check <desc> <expected> <actual>
  if [ "$2" = "$3" ]; then pass "$1"; else fail "$1" "$2" "$3"; fi
}
# jget <json-file> <js-expr over d> —— 用 node 做 JSON 字段提取
jget() { node -e 'const d=JSON.parse(require("fs").readFileSync(process.argv[1],"utf8"));let v;try{v=eval("d."+process.argv[2])}catch(e){v=undefined}process.stdout.write(v===undefined||v===null?"":String(v))' "$1" "$2"; }

sha256() { shasum -a 256 "$@" | awk '{print $1}'; }

echo "== [0] 启动服务（干净库：$DB @ ${BASE}）="
rm -f "$DB" "$DB-wal" "$DB-shm"
mkdir -p data
# 启动方式二选一：
#   缺省（SMOKE_START=tsx） tsx 直跑 TS 源码（开发热路径，等价 yarn dev）
#   SMOKE_START=cli         官方 cordis CLI 链路（yarn build 后 cordis bin 读 cordis.yml
#                           按包名装载 packages/*/dist bundle）——对「官方启动形态」做全量断言
if [ "${SMOKE_START:-tsx}" = "cli" ]; then
  echo "== [0] 启动方式：官方 cordis CLI（先构建 packages/*/dist）=="
  yarn build --silent >"$TMP/build.log" 2>&1 || { echo "BUILD FAILED"; cat "$TMP/build.log"; exit 1; }
  PORT="${BASE##*:}" THINGS_DB="$DB" THINGS_DATA="./data" THINGORY_SECRET="$SECRET" \
    ./node_modules/.bin/cordis >"$TMP/server.log" 2>&1 &
else
  # 与 yarn dev 同口径（NODE_OPTIONS 注入 thingory-src condition → workspace 包命中 TS 源）
  PORT="${BASE##*:}" THINGS_DB="$DB" THINGS_DATA="./data" THINGORY_SECRET="$SECRET" \
    NODE_OPTIONS="--conditions thingory-src" node --import tsx src/index.ts >"$TMP/server.log" 2>&1 &
fi
SERVER_PID=$!
for i in $(seq 1 60); do
  curl -sf "$BASE/healthz" >/dev/null 2>&1 && break
  sleep 0.3
done

echo "== [1] 健康检查 ="
check "GET /healthz -> {\"ok\":true}" '{"ok":true}' "$(curl -sf "$BASE/healthz")"
check "GET /readyz db=up" 'true/up' "$(curl -sf "$BASE/readyz" | tee "$TMP/ready.json" >/dev/null; jget "$TMP/ready.json" 'ok')/$(jget "$TMP/ready.json" 'db')"

echo "== [2] 鉴权 ="
code=$(curl -s -o "$TMP/reg.json" -w '%{http_code}' -X POST "$BASE/api/v1/auth/register" -H 'Content-Type: application/json' -d '{"email":"alice@thingory.dev","password":"secret-123"}')
check "register -> 201" '201' "$code"
TOKEN="$(jget "$TMP/reg.json" 'token')"
REFRESH="$(jget "$TMP/reg.json" 'refreshToken')"
[ -n "$TOKEN" ] && pass "register 返回 token" || fail "register 返回 token" "non-empty" "empty"
check "register 返回 user.email" 'alice@thingory.dev' "$(jget "$TMP/reg.json" 'user.email')"
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE/api/v1/auth/register" -H 'Content-Type: application/json' -d '{"email":"alice@thingory.dev","password":"secret-123"}')
check "重复 register -> 409" '409' "$code"
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE/api/v1/auth/login" -H 'Content-Type: application/json' -d '{"email":"alice@thingory.dev","password":"WRONG"}')
check "错误密码 login -> 401" '401' "$code"
code=$(curl -s -o "$TMP/login.json" -w '%{http_code}' -X POST "$BASE/api/v1/auth/login" -H 'Content-Type: application/json' -d '{"email":"alice@thingory.dev","password":"secret-123"}')
check "login -> 200" '200' "$code"
LTOKEN="$(jget "$TMP/login.json" 'token')"
[ -n "$LTOKEN" ] && pass "login 返回 token" || fail "login 返回 token" "non-empty" "empty"
AUTH="Authorization: Bearer $TOKEN"
code=$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/v1/items")
check "无 token GET /items -> 401" '401' "$code"
code=$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/v1/items" -H "Authorization: Bearer forged.token")
check "伪造 token -> 401" '401' "$code"

echo "== [3] items CRUD + LWW ="
NOW_MS=$(date +%s)000
code=$(curl -s -o "$TMP/item.json" -w '%{http_code}' -X POST "$BASE/api/v1/items" -H "$AUTH" -H 'Content-Type: application/json' \
  -d "{\"name\":\"机械键盘\",\"categoryId\":1,\"tagIds\":[1,2],\"purchasePrice\":39900,\"currency\":\"CNY\",\"purchaseAt\":$NOW_MS,\"channel\":\"京东\",\"notes\":\"青轴\"}")
check "POST /items -> 201" '201' "$code"
UUID="$(jget "$TMP/item.json" 'uuid')"
[ -n "$UUID" ] && pass "服务端生成 uuid" || fail "服务端生成 uuid" "non-empty" "empty"
check "POST 回读 name" '机械键盘' "$(jget "$TMP/item.json" 'name')"
check "POST 回读 purchasePrice" '39900' "$(jget "$TMP/item.json" 'purchasePrice')"
check "POST 回读 purchaseAt(ms)" "$NOW_MS" "$(jget "$TMP/item.json" 'purchaseAt')"
code=$(curl -s -o "$TMP/get1.json" -w '%{http_code}' "$BASE/api/v1/items/$UUID" -H "$AUTH")
check "GET /items/:uuid -> 200" '200' "$code"
SERVER_UPD_MS=$(node -e 'process.stdout.write(String(Date.parse(JSON.parse(require("fs").readFileSync(process.argv[1],"utf8")).updatedAt)))' "$TMP/get1.json")

# LWW：与服务端 updatedAt 平级 → 409 并返回服务端版本
code=$(curl -s -o "$TMP/conflict.json" -w '%{http_code}' -X PUT "$BASE/api/v1/items/$UUID" -H "$AUTH" -H 'Content-Type: application/json' \
  -d "{\"name\":\"旧更新\",\"updatedAt\":$SERVER_UPD_MS}")
check "PUT 平级 updatedAt -> 409" '409' "$code"
check "409 响应带服务端版本" '机械键盘' "$(jget "$TMP/conflict.json" 'server.name')"
# LWW：严格更新 → 200
ACCEPT_MS=$((SERVER_UPD_MS + 60000))
code=$(curl -s -o "$TMP/put2.json" -w '%{http_code}' -X PUT "$BASE/api/v1/items/$UUID" -H "$AUTH" -H 'Content-Type: application/json' \
  -d "{\"name\":\"机械键盘·改\",\"purchasePrice\":45900,\"updatedAt\":$ACCEPT_MS}")
check "PUT 更新 updatedAt -> 200" '200' "$code"
check "PUT 生效 name" '机械键盘·改' "$(jget "$TMP/put2.json" 'name')"
# 软删
code=$(curl -s -o "$TMP/del.json" -w '%{http_code}' -X DELETE "$BASE/api/v1/items/$UUID" -H "$AUTH")
check "DELETE -> 200" '200' "$code"
check "DELETE 返回 deletedAt" 'true' "$(node -e 'process.stdout.write(String(!!JSON.parse(require("fs").readFileSync(process.argv[1],"utf8")).deletedAt))' "$TMP/del.json")"
# 墓碑时间 = 服务端当前版本（软删会推进 updatedAt），后续 push 的 stale 用例以它为基准
TOMB_MS=$(node -e 'process.stdout.write(String(Date.parse(JSON.parse(require("fs").readFileSync(process.argv[1],"utf8")).deletedAt)))' "$TMP/del.json")
code=$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/v1/items/$UUID" -H "$AUTH")
check "软删后 GET -> 404" '404' "$code"
code=$(curl -s -o "$TMP/del2.json" -w '%{http_code}' -X DELETE "$BASE/api/v1/items/$UUID" -H "$AUTH")
check "重复 DELETE 幂等 -> 200" '200' "$code"

echo "== [4] sync push/pull ="
# 记录当前 cursor（删除后）
curl -s "$BASE/api/v1/sync/pull?since=0&limit=1000" -H "$AUTH" > "$TMP/pull_all.json"
CURSOR="$(jget "$TMP/pull_all.json" 'cursor')"
check "pull 全量 cursor>0" 'true' "$(node -e 'process.stdout.write(String(Number(process.argv[1])>0))' "$CURSOR")"
# push：upsert 新条目(接受) + upsert 平级墓碑时间(拒绝 stale) + delete 新条目(接受)
NEW_UUID="11111111-2222-4333-8444-555555555555"
STALE_MS="$TOMB_MS"   # 与墓碑 updatedAt 平级 → upsert 需严格更新 → stale 拒绝
DEL_MS=$((TOMB_MS + 2000))
cat > "$TMP/push.json" <<EOF
{"changes":[
 {"entity":"item","op":"upsert","data":{"uuid":"$NEW_UUID","name":"同步新增","purchasePrice":100,"updatedAt":$DEL_MS}},
 {"entity":"item","op":"upsert","data":{"uuid":"$UUID","name":"过期更新","updatedAt":$STALE_MS}},
 {"entity":"item","op":"delete","data":{"uuid":"$NEW_UUID","updatedAt":$DEL_MS}}
]}
EOF
code=$(curl -s -o "$TMP/push_resp.json" -w '%{http_code}' -X POST "$BASE/api/v1/sync/push" -H "$AUTH" -H 'Content-Type: application/json' --data-binary @"$TMP/push.json")
check "POST /sync/push -> 200" '200' "$code"
check "push results[0] 接受" 'true' "$(jget "$TMP/push_resp.json" 'results[0].accepted')"
check "push results[1] 拒绝(stale)" 'stale' "$(jget "$TMP/push_resp.json" 'results[1].reason')"
check "push results[1].accepted=false" 'false' "$(jget "$TMP/push_resp.json" 'results[1].accepted')"
check "push results[1] 带 serverRev" 'true' "$(node -e 'process.stdout.write(String(Number(process.argv[1])>0))' "$(jget "$TMP/push_resp.json" 'results[1].serverRev')")"
check "push results[2] 删除接受" 'true' "$(jget "$TMP/push_resp.json" 'results[2].accepted')"
# pull 增量：只含本批被接受的 2 条变更（upsert+delete），被拒绝的不产生 change_log
curl -s "$BASE/api/v1/sync/pull?since=$CURSOR&limit=500" -H "$AUTH" > "$TMP/pull2.json"
check "pull 增量条数=2" '2' "$(jget "$TMP/pull2.json" 'changes.length')"
check "pull changes[0].op=upsert" 'upsert' "$(jget "$TMP/pull2.json" 'changes[0].op')"
check "pull changes[0] 是同步新增" '同步新增' "$(jget "$TMP/pull2.json" 'changes[0].data.name')"
check "pull changes[1].op=delete" 'delete' "$(jget "$TMP/pull2.json" 'changes[1].op')"
check "pull cursor 推进" 'true' "$(node -e 'process.stdout.write(String(Number(process.argv[1])>Number(process.argv[2])))' "$(jget "$TMP/pull2.json" 'cursor')" "$CURSOR")"
# GET /items 列表：软删的机械键盘与同步新增（已删）都不出现
check "GET /items 不含软删条目" '0' "$(curl -s "$BASE/api/v1/items" -H "$AUTH" | node -e 'process.stdout.write(String(JSON.parse(require("fs").readFileSync(0,"utf8")).items.length))')"

echo "== [5] blobs 内容寻址 ="
BLOB_BODY="thingory-blob-$(date +%s)-图片字节"
HASH="$(printf '%s' "$BLOB_BODY" | shasum -a 256 | awk '{print $1}')"
# check：未上传时应报 missing
curl -s -X POST "$BASE/api/v1/blobs/check" -H "$AUTH" -H 'Content-Type: application/json' \
  -d "{\"hashes\":[\"$HASH\"]}" > "$TMP/check1.json"
check "check 上传前 missing=[hash]" "$HASH" "$(jget "$TMP/check1.json" 'missing[0]')"
# 上传
printf '%s' "$BLOB_BODY" > "$TMP/blob.bin"
code=$(curl -s -o "$TMP/put_blob.json" -w '%{http_code}' -X PUT "$BASE/api/v1/blobs/$HASH" -H "$AUTH" -H 'Content-Type: image/png' --data-binary @"$TMP/blob.bin")
check "PUT /blobs/:hash -> 201" '201' "$code"
check "PUT 返回 hash" "$HASH" "$(jget "$TMP/put_blob.json" 'hash')"
check "PUT 返回 size" "$(printf '%s' "$BLOB_BODY" | wc -c | tr -d ' ')" "$(jget "$TMP/put_blob.json" 'size')"
# 秒传：check 返回 missing 为空
curl -s -X POST "$BASE/api/v1/blobs/check" -H "$AUTH" -H 'Content-Type: application/json' \
  -d "{\"hashes\":[\"$HASH\"]}" > "$TMP/check2.json"
check "check 上传后 missing=[] " '0' "$(jget "$TMP/check2.json" 'missing.length')"
# sha256 不符 -> 400
code=$(curl -s -o /dev/null -w '%{http_code}' -X PUT "$BASE/api/v1/blobs/$HASH" -H "$AUTH" -H 'Content-Type: text/plain' --data-binary "corrupted")
check "PUT hash 不符 -> 400" '400' "$code"
# 下载并比对 sha256
curl -s "$BASE/api/v1/blobs/$HASH" -H "$AUTH" -o "$TMP/download.bin"
ctype=$(curl -s -o /dev/null -w '%{content_type}' "$BASE/api/v1/blobs/$HASH" -H "$AUTH")
check "下载 Content-Type=image/png" 'image/png' "$ctype"
check "下载 sha256 与上传一致" "$HASH" "$(sha256 "$TMP/download.bin")"

echo "== [6] categories（公开）="
curl -s "$BASE/api/v1/categories" > "$TMP/cats.json"
check "categories 数量=5" '5' "$(jget "$TMP/cats.json" 'categories.length')"
check "categories[0]=数码" '数码' "$(jget "$TMP/cats.json" 'categories[0].name')"
code=$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/v1/categories")
check "categories 无需 token -> 200" '200' "$code"

echo "== [7] 租户隔离（用户 B 看不到也改不了用户 A 的数据）="
# 注册用户 B
code=$(curl -s -o "$TMP/regB.json" -w '%{http_code}' -X POST "$BASE/api/v1/auth/register" -H 'Content-Type: application/json' -d '{"email":"bob@thingory.dev","password":"secret-456"}')
check "register B -> 201" '201' "$code"
TOKEN_B="$(jget "$TMP/regB.json" 'token')"
AUTH_B="Authorization: Bearer $TOKEN_B"
# A 建一个存活条目
NOW_MS=$(date +%s)000
code=$(curl -s -o "$TMP/itemA.json" -w '%{http_code}' -X POST "$BASE/api/v1/items" -H "$AUTH" -H 'Content-Type: application/json' \
  -d "{\"name\":\"A的物品\",\"categoryId\":1,\"purchasePrice\":1000,\"currency\":\"CNY\",\"purchaseAt\":$NOW_MS}")
check "A POST /items -> 201" '201' "$code"
A_UUID="$(jget "$TMP/itemA.json" 'uuid')"
[ -n "$A_UUID" ] && pass "A 条目 uuid 生成" || fail "A 条目 uuid 生成" "non-empty" "empty"
# B 对 A 的条目：GET / PUT / DELETE 均 404（不暴露存在性）
code=$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/v1/items/$A_UUID" -H "$AUTH_B")
check "B GET A 的 item -> 404" '404' "$code"
code=$(curl -s -o /dev/null -w '%{http_code}' -X PUT "$BASE/api/v1/items/$A_UUID" -H "$AUTH_B" -H 'Content-Type: application/json' \
  -d "{\"name\":\"B 篡改\",\"updatedAt\":$((NOW_MS + 999999))}")
check "B PUT A 的 item -> 404" '404' "$code"
code=$(curl -s -o /dev/null -w '%{http_code}' -X DELETE "$BASE/api/v1/items/$A_UUID" -H "$AUTH_B")
check "B DELETE A 的 item -> 404" '404' "$code"
# B 自己的列表与 pull：均为空（不含 A 的任何数据）
check "B GET /items 列表为空" '0' "$(curl -s "$BASE/api/v1/items" -H "$AUTH_B" | node -e 'process.stdout.write(String(JSON.parse(require("fs").readFileSync(0,"utf8")).items.length))')"
curl -s "$BASE/api/v1/sync/pull?since=0&limit=1000" -H "$AUTH_B" > "$TMP/pullB0.json"
check "B pull(since=0) changes=0" '0' "$(jget "$TMP/pullB0.json" 'changes.length')"
# B push：占用 A 的 uuid → 拒绝且不泄漏（uuid_conflict）
curl -s -X POST "$BASE/api/v1/sync/push" -H "$AUTH_B" -H 'Content-Type: application/json' \
  -d "{\"changes\":[{\"entity\":\"item\",\"op\":\"upsert\",\"data\":{\"uuid\":\"$A_UUID\",\"name\":\"B 冒充\",\"updatedAt\":$((NOW_MS + 888888))}}]}" > "$TMP/pushB1.json"
check "B push 占用 A 的 uuid 被拒" 'uuid_conflict' "$(jget "$TMP/pushB1.json" 'results[0].reason')"
# B push：往 A 的 item 上挂事件 → 拒绝（invalid，item 非本人）
curl -s -X POST "$BASE/api/v1/sync/push" -H "$AUTH_B" -H 'Content-Type: application/json' \
  -d "{\"changes\":[{\"entity\":\"item_event\",\"op\":\"upsert\",\"data\":{\"uuid\":\"99999999-9999-4999-8999-999999999999\",\"itemUuid\":\"$A_UUID\",\"type\":\"buy\",\"amount\":1,\"occurredAt\":$NOW_MS}}]}" > "$TMP/pushB2.json"
check "B push 挂事件到 A 的 item 被拒" 'invalid' "$(jget "$TMP/pushB2.json" 'results[0].reason')"
# A 记录当前 cursor（B 创建前）
curl -s "$BASE/api/v1/sync/pull?since=0&limit=1000" -H "$AUTH" > "$TMP/pullA_cur.json"
CURSOR_A="$(jget "$TMP/pullA_cur.json" 'cursor')"
# B 建自己的条目
code=$(curl -s -o "$TMP/itemB.json" -w '%{http_code}' -X POST "$BASE/api/v1/items" -H "$AUTH_B" -H 'Content-Type: application/json' \
  -d "{\"name\":\"B的物品\",\"categoryId\":2,\"purchasePrice\":2000,\"currency\":\"CNY\",\"purchaseAt\":$NOW_MS}")
check "B POST /items -> 201" '201' "$code"
B_UUID="$(jget "$TMP/itemB.json" 'uuid')"
# B 的 pull 只含 B 自己的变更
curl -s "$BASE/api/v1/sync/pull?since=0&limit=1000" -H "$AUTH_B" > "$TMP/pullB1.json"
check "B pull 只含自己的 1 条变更" '1' "$(jget "$TMP/pullB1.json" 'changes.length')"
check "B pull 的变更是 B 的 item" "$B_UUID" "$(jget "$TMP/pullB1.json" 'changes[0].uuid')"
check "B pull 不含 A 的条目名" '0' "$(node -e 'const d=JSON.parse(require("fs").readFileSync(process.argv[1],"utf8"));process.stdout.write(String(d.changes.filter(c=>c.data&&c.data.name==="A的物品").length))' "$TMP/pullB1.json")"
# A 的 pull（since=CURSOR_A）不含 B 的新变更
curl -s "$BASE/api/v1/sync/pull?since=$CURSOR_A&limit=1000" -H "$AUTH" > "$TMP/pullA2.json"
check "A pull 不含 B 的变更" '0' "$(jget "$TMP/pullA2.json" 'changes.length')"
# A 的 items 列表不含 B 的物品
check "A GET /items 不含 B 的物品" '0' "$(curl -s "$BASE/api/v1/items" -H "$AUTH" | node -e 'const d=JSON.parse(require("fs").readFileSync(0,"utf8"));process.stdout.write(String(d.items.filter(i=>i.name==="B的物品").length))')"

echo "== [8] item_events（记一件东西的一生）="
EV_T1=$(( $(date +%s) * 1000 ))
EV_T2=$((EV_T1 + 60000))
EV_T3=$((EV_T1 + 120000))
# 增：buy → sell
code=$(curl -s -o "$TMP/ev1.json" -w '%{http_code}' -X POST "$BASE/api/v1/items/$A_UUID/events" -H "$AUTH" -H 'Content-Type: application/json' \
  -d "{\"type\":\"buy\",\"amount\":9900,\"occurredAt\":$EV_T1,\"note\":\"首发购入\"}")
check "POST buy 事件 -> 201" '201' "$code"
EV1="$(jget "$TMP/ev1.json" 'uuid')"
check "buy 事件回读 amount" '9900' "$(jget "$TMP/ev1.json" 'amount')"
check "buy 事件回读 occurredAt(ms)" "$EV_T1" "$(jget "$TMP/ev1.json" 'occurredAt')"
code=$(curl -s -o "$TMP/ev2.json" -w '%{http_code}' -X POST "$BASE/api/v1/items/$A_UUID/events" -H "$AUTH" -H 'Content-Type: application/json' \
  -d "{\"type\":\"sell\",\"amount\":20000,\"occurredAt\":$EV_T2}")
check "POST sell 事件 -> 201" '201' "$code"
EV2="$(jget "$TMP/ev2.json" 'uuid')"
# 查：升序 + 金额口径（sell 收入也存正数）
code=$(curl -s -o "$TMP/events.json" -w '%{http_code}' "$BASE/api/v1/items/$A_UUID/events" -H "$AUTH")
check "GET events -> 200" '200' "$code"
check "GET events 条数=2" '2' "$(jget "$TMP/events.json" 'events.length')"
check "events 按 occurredAt 升序" "$EV1" "$(jget "$TMP/events.json" 'events[0].uuid')"
check "events[0].type=buy" 'buy' "$(jget "$TMP/events.json" 'events[0].type')"
check "events[1].type=sell" 'sell' "$(jget "$TMP/events.json" 'events[1].type')"
check "sell 收入也存正数" '20000' "$(jget "$TMP/events.json" 'events[1].amount')"
# 非法 type -> 400
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE/api/v1/items/$A_UUID/events" -H "$AUTH" -H 'Content-Type: application/json' \
  -d "{\"type\":\"steal\",\"amount\":1,\"occurredAt\":$EV_T1}")
check "POST 非法 type 事件 -> 400" '400' "$code"
# 隔离：B 对 A 的事件 404
code=$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/v1/items/$A_UUID/events" -H "$AUTH_B")
check "B GET A 的 events -> 404" '404' "$code"
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE/api/v1/items/$A_UUID/events" -H "$AUTH_B" -H 'Content-Type: application/json' -d '{"type":"buy","amount":1}')
check "B POST A 的 events -> 404" '404' "$code"
code=$(curl -s -o /dev/null -w '%{http_code}' -X DELETE "$BASE/api/v1/events/$EV1" -H "$AUTH_B")
check "B DELETE A 的事件 -> 404" '404' "$code"
# 删（物理删）：删 EV1 → 剩 1 条；重复删 -> 404
code=$(curl -s -o "$TMP/evdel.json" -w '%{http_code}' -X DELETE "$BASE/api/v1/events/$EV1" -H "$AUTH")
check "DELETE event -> 200" '200' "$code"
check "删除后 events 条数=1" '1' "$(curl -s "$BASE/api/v1/items/$A_UUID/events" -H "$AUTH" | node -e 'process.stdout.write(String(JSON.parse(require("fs").readFileSync(0,"utf8")).events.length))')"
code=$(curl -s -o /dev/null -w '%{http_code}' -X DELETE "$BASE/api/v1/events/$EV1" -H "$AUTH")
check "重复 DELETE event -> 404" '404' "$code"
# 事件进 pull：EV1 的 upsert 日志因行已物理删而被跳过（与 items pull「缺行跳过」一致），
# 下发的是 EV2 的 upsert + EV1 的 delete 墓碑
curl -s "$BASE/api/v1/sync/pull?since=0&limit=1000" -H "$AUTH" > "$TMP/pullA_ev.json"
check "pull 含 item_event 变更数=2" '2' "$(node -e 'const d=JSON.parse(require("fs").readFileSync(process.argv[1],"utf8"));process.stdout.write(String(d.changes.filter(c=>c.entity==="item_event").length))' "$TMP/pullA_ev.json")"
check "pull item_event upsert 数=1" '1' "$(node -e 'const d=JSON.parse(require("fs").readFileSync(process.argv[1],"utf8"));process.stdout.write(String(d.changes.filter(c=>c.entity==="item_event"&&c.op==="upsert").length))' "$TMP/pullA_ev.json")"
check "pull item_event delete 数=1" '1' "$(node -e 'const d=JSON.parse(require("fs").readFileSync(process.argv[1],"utf8"));process.stdout.write(String(d.changes.filter(c=>c.entity==="item_event"&&c.op==="delete").length))' "$TMP/pullA_ev.json")"
check "pull 的 delete 墓碑是 EV1" "$EV1" "$(node -e 'const d=JSON.parse(require("fs").readFileSync(process.argv[1],"utf8"));const c=d.changes.find(c=>c.entity==="item_event"&&c.op==="delete");process.stdout.write(c?String(c.uuid):"")' "$TMP/pullA_ev.json")"
check "pull 下发 sell 事件全文" 'sell' "$(node -e 'const d=JSON.parse(require("fs").readFileSync(process.argv[1],"utf8"));const c=d.changes.find(c=>c.entity==="item_event"&&c.data&&c.data.uuid===process.argv[2]);process.stdout.write(c?String(c.data.type):"")' "$TMP/pullA_ev.json" "$EV2")"
# push 支持 entity=item_event：upsert EV3 → 再删 EV3
EV3="aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee"
curl -s -X POST "$BASE/api/v1/sync/push" -H "$AUTH" -H 'Content-Type: application/json' \
  -d "{\"changes\":[{\"entity\":\"item_event\",\"op\":\"upsert\",\"data\":{\"uuid\":\"$EV3\",\"itemUuid\":\"$A_UUID\",\"type\":\"maintenance\",\"amount\":5000,\"occurredAt\":$EV_T3}}]}" > "$TMP/pushEv1.json"
check "push item_event upsert 接受" 'true' "$(jget "$TMP/pushEv1.json" 'results[0].accepted')"
check "push 后 events 条数=2" '2' "$(curl -s "$BASE/api/v1/items/$A_UUID/events" -H "$AUTH" | node -e 'process.stdout.write(String(JSON.parse(require("fs").readFileSync(0,"utf8")).events.length))')"
curl -s -X POST "$BASE/api/v1/sync/push" -H "$AUTH" -H 'Content-Type: application/json' \
  -d "{\"changes\":[{\"entity\":\"item_event\",\"op\":\"delete\",\"data\":{\"uuid\":\"$EV3\",\"occurredAt\":$((EV_T3 + 1000))}}]}" > "$TMP/pushEv2.json"
check "push item_event delete 接受" 'true' "$(jget "$TMP/pushEv2.json" 'results[0].accepted')"
check "push 删除后 events 条数=1" '1' "$(curl -s "$BASE/api/v1/items/$A_UUID/events" -H "$AUTH" | node -e 'process.stdout.write(String(JSON.parse(require("fs").readFileSync(0,"utf8")).events.length))')"

echo "== [9] refresh 一次性轮换 ="
# 第一次用 register 发的 REFRESH → 200 新对
code=$(curl -s -o "$TMP/refresh1.json" -w '%{http_code}' -X POST "$BASE/api/v1/auth/refresh" -H 'Content-Type: application/json' -d "{\"refreshToken\":\"$REFRESH\"}")
check "refresh 首用 -> 200" '200' "$code"
check "refresh 返回新 access token" 'true' "$(node -e 'process.stdout.write(String(!!JSON.parse(require("fs").readFileSync(process.argv[1],"utf8")).token))' "$TMP/refresh1.json")"
TOKEN2="$(jget "$TMP/refresh1.json" 'token')"
REFRESH2="$(jget "$TMP/refresh1.json" 'refreshToken')"
check "refresh 返回了不同的新 refreshToken" 'true' "$([ -n "$REFRESH2" ] && [ "$REFRESH2" != "$REFRESH" ] && echo true || echo false)"
# 重放旧 refresh → 401（一次性）
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE/api/v1/auth/refresh" -H 'Content-Type: application/json' -d "{\"refreshToken\":\"$REFRESH\"}")
check "旧 refresh 重放 -> 401" '401' "$code"
# 新 refresh 可继续轮换（链式）
code=$(curl -s -o "$TMP/refresh2.json" -w '%{http_code}' -X POST "$BASE/api/v1/auth/refresh" -H 'Content-Type: application/json' -d "{\"refreshToken\":\"$REFRESH2\"}")
check "新 refreshToken 再轮换 -> 200" '200' "$code"
# 轮换不影响已签发的 access token（TTL 内仍有效）
code=$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/v1/items" -H "Authorization: Bearer $TOKEN2")
check "新 access token 可用 -> 200" '200' "$code"

echo ""
echo "=========================================="
echo "SMOKE RESULT: PASS=$PASS FAIL=$FAIL"
echo "=========================================="
[ "$FAIL" = "0" ]

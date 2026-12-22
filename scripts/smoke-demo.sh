#!/usr/bin/env bash
# 端到端冒烟脚本：登录 → 上传 → 提交 → 轮询 → 结果图 → 注入失败 → 重复失败 → 历史 → 越权
# 用法：bash scripts/smoke-demo.sh [BACKEND_URL] [MOCK_TOKEN]
set -euo pipefail

B="${1:-${BACKEND_URL:-http://localhost:8080}}"
M="${2:-${MOCK_TOKEN:-local-mock-token}}"
AUTH=()
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

say() { printf '\n== %s ==\n' "$1"; }
jsonval() { sed -E "s/.*\"$1\":\"?([^\",}]+)\"?.*/\1/"; }

say "0. 健康检查"
curl -fsS "$B/api/health"; echo

say "1. 登录 demo"
LOGIN=$(curl -fsS -X POST "$B/api/auth/login" -H 'Content-Type: application/json' \
  -d '{"username":"demo","password":"demo123456"}')
TOKEN=$(printf '%s' "$LOGIN" | jsonval token)
AUTH=(-H "Authorization: Bearer $TOKEN")
echo "token length: ${#TOKEN}"

say "2. 模板列表"
curl -fsS "$B/api/templates" | head -c 400; echo

say "3. 下载示例图并上传 2 张（旅行明信片）"
curl -fsS -o "$TMP/a.png" "$B/demo/samples/demo-postcard.png"
A1=$(curl -fsS "${AUTH[@]}" -F "file=@$TMP/a.png;type=image/png" -F templateId=demo-postcard -F slotIndex=0 "$B/api/uploads" | jsonval assetId)
A2=$(curl -fsS "${AUTH[@]}" -F "file=@$TMP/a.png;type=image/png" -F templateId=demo-postcard -F slotIndex=1 "$B/api/uploads" | jsonval assetId)
echo "assets: $A1 $A2"

say "4. 提交任务并轮询到终态"
SUBMIT=$(curl -fsS "${AUTH[@]}" -H 'Content-Type: application/json' \
  -d "{\"templateId\":\"demo-postcard\",\"assets\":[{\"slotIndex\":0,\"assetId\":$A1},{\"slotIndex\":1,\"assetId\":$A2}],\"options\":{\"promptText\":\"海边的夏天\"}}" \
  "$B/api/tasks")
echo "$SUBMIT"
TASK=$(printf '%s' "$SUBMIT" | jsonval taskId)
for i in $(seq 1 60); do
  R=$(curl -fsS "${AUTH[@]}" "$B/api/tasks/$TASK")
  S=$(printf '%s' "$R" | jsonval status)
  ST=$(printf '%s' "$R" | jsonval currentStage)
  echo "  [$i] $S / $ST"
  if [ "$S" = "SUCCEEDED" ] || [ "$S" = "FAILED" ]; then break; fi
  sleep 0.5
done
printf '%s' "$R" | grep -q '"status":"SUCCEEDED"' || { echo "任务未成功: $R"; exit 1; }

say "5. 获取结果图"
curl -fsS -o "$TMP/result.png" "${AUTH[@]}" "$B/api/files/results/$TASK"
ls -l "$TMP/result.png"

say "6. 注入 GENERATE 失败并提交第二个任务（应失败于 GENERATE）"
curl -fsS -X PUT "$B/api/_mock/scenario" -H 'Content-Type: application/json' -H "X-Mock-Token: $M" \
  -d '{"failStage":"GENERATE","failMessage":"显卡驱动异常（模拟）"}' >/dev/null
B1=$(curl -fsS "${AUTH[@]}" -F "file=@$TMP/a.png;type=image/png" -F templateId=demo-xmas-card -F slotIndex=0 "$B/api/uploads" | jsonval assetId)
B2=$(curl -fsS "${AUTH[@]}" -H 'Content-Type: application/json' \
  -d "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":$B1}]}" "$B/api/tasks" | jsonval taskId)
for i in $(seq 1 40); do
  R2=$(curl -fsS "${AUTH[@]}" "$B/api/tasks/$B2")
  S2=$(printf '%s' "$R2" | jsonval status)
  if [ "$S2" = "FAILED" ] || [ "$S2" = "SUCCEEDED" ]; then break; fi
  sleep 0.5
done
echo "$R2" | head -c 600; echo
printf '%s' "$R2" | grep -q '"status":"FAILED"' || { echo "预期失败但实际成功: $R2"; exit 1; }
curl -fsS -X DELETE "$B/api/_mock/scenario" -H "X-Mock-Token: $M" >/dev/null

say "7. 历史分页"
curl -fsS "${AUTH[@]}" "$B/api/tasks?page=0&size=3" | head -c 400; echo

say "8. 越权检查（alice 访问 demo 的任务应 404）"
ALICE=$(curl -fsS -X POST "$B/api/auth/login" -H 'Content-Type: application/json' \
  -d '{"username":"alice","password":"alice123456"}' | jsonval token)
CODE=$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $ALICE" "$B/api/tasks/1001")
echo "alice GET /api/tasks/1001 -> HTTP $CODE"
[ "$CODE" = "404" ] || { echo "越权保护异常"; exit 1; }

say "ALL SMOKE CHECKS PASSED"

#!/usr/bin/env bash
# schedule-sync 服务器端更新脚本
# 用法: 1) 新 jar 上传到 staging/server-all.jar  2) ./update.sh
# 动作: DB备份 -> 旧jar备份 -> 替换 -> 重建 -> 健康检查 -> 失败自动回滚
set -euo pipefail
cd "$(dirname "$0")"

STAGING="staging/server-all.jar"
JAR="build/libs/server-all.jar"
HEALTH="http://127.0.0.1:8080/api/health"
TS="$(date +%Y%m%d-%H%M%S)"

[ -f "$STAGING" ] || { echo "ERROR: 找不到 $STAGING —— 先把新 jar 传到暂存区"; exit 1; }

mkdir -p build/libs backups staging

# 1) 数据库备份（尽力而为，失败不阻塞更新）
if [ -n "$(docker compose ps -q db 2>/dev/null)" ]; then
  echo "==> 备份数据库 -> backups/pg-$TS.sql.gz"
  docker compose exec -T db pg_dump -U sync sync | gzip > "backups/pg-$TS.sql.gz" \
    || echo "WARN: pg_dump 失败（继续更新）"
fi

# 2) 备份当前 jar
if [ -f "$JAR" ]; then
  cp "$JAR" "$JAR.bak-$TS"
  echo "==> 已备份 $JAR.bak-$TS"
fi

# 3) 替换 + 重建容器
mv "$STAGING" "$JAR"
echo "==> docker compose up -d --build ..."
docker compose up -d --build

# 4) 健康检查（30 次 x 2 秒）
echo "==> 健康检查 $HEALTH"
for i in $(seq 1 30); do
  if curl -fsS "$HEALTH" 2>/dev/null | grep -q '"ok"'; then
    echo "OK: 更新成功（第 $i 次探测通过）"
    exit 0
  fi
  sleep 2
done

# 5) 失败回滚
echo "FAIL: 健康检查未通过，回滚到上一版 ..."
BK="$(ls -t "$JAR".bak-* 2>/dev/null | head -1)"
if [ -n "$BK" ]; then
  cp "$BK" "$JAR"
  docker compose up -d --build
  echo "已回滚: $BK"
else
  echo "无历史备份可回滚（首次部署失败）"
fi
echo "排查: docker compose logs --tail 200 app"
exit 1

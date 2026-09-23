# schedule-sync 后期更新步骤（1Panel 环境）

> 日常更新 = 本机出新 jar → 传上去 → 跑一个脚本。脚本自动做：**DB 备份 → 旧 jar 备份 → 替换 → 重建容器 → 健康检查 → 失败自动回滚**。
> 面板只负责看状态和日志；更新不依赖面板按钮。

## 一、标准更新流程（每次发版）

### 1. 本机构建新 jar

```bat
cd /d D:\code\schedule-sync\server
gradlew buildFatJar --rerun-tasks
```

### 2. 上传到服务器暂存区（二选一）

**方式 A — 1Panel 文件管理**：上传到 `/opt/schedule-sync/staging/server-all.jar`
（没有 `staging` 目录就先在面板里新建，或终端 `mkdir -p /opt/schedule-sync/staging`）

**方式 B — scp（有 SSH 的话更快）**：

```bash
scp build/libs/server-all.jar <user>@<server>:/opt/schedule-sync/staging/server-all.jar
```

### 3. 跑更新脚本（1Panel 终端）

```bash
cd /opt/schedule-sync && ./update.sh
```

看到 `OK: 更新成功` 即完成。脚本做的事（全自动，失败每步都有提示）：

1. `backups/` 里落一份 DB dump（`pg-时间戳.sql.gz`，尽力而为，失败不阻塞更新）
2. 旧 jar 备份为 `server-all.jar.bak-时间戳`
3. 暂存 jar 移入 `build/libs/`，`docker compose up -d --build` 重建
4. 轮询 `http://127.0.0.1:8080/api/health`（30 次 × 2 秒）
5. **通过** → 报 OK 收工；**不通过** → 自动恢复最近一次 `.bak-*` 重新构建，并明确告诉你失败

### 4. 面板里扫一眼（可选但建议）

编排 → `schedule-sync` → 两个容器 running；点开 app 日志扫尾部无异常堆栈。
外网抽测：`http://<IP或域名>/api/health`。

## 二、回滚

**自动回滚**已内建（更新失败脚本自己做）。若更新**成功但用起来才发现问题**，手动回：

```bash
cd /opt/schedule-sync
ls -t build/libs/server-all.jar.bak-*   # 找到想回去的时间戳
cp build/libs/server-all.jar.bak-<TS> build/libs/server-all.jar
docker compose up -d --build
curl -s http://127.0.0.1:8080/api/health
```

**镜像层面**：容器镜像是本地按 Dockerfile 现打的，没有远端镜像依赖，回滚=上面换 jar 重建，无额外动作。

## 三、数据库维护

**备份（手动，随时可跑；更新脚本也自动备）：**

```bash
cd /opt/schedule-sync
mkdir -p backups
docker compose exec -T db pg_dump -U sync sync | gzip > backups/pg-$(date +%Y%m%d-%H%M%S).sql.gz
```

**恢复：**

```bash
gunzip -c backups/pg-<TS>.sql.gz | docker compose exec -T db psql -U sync -d sync
```

- 数据存在 Docker 卷 `pgdata` 里，**`docker compose down` 不会删数据**；
  只有显式 `down -v` 才会删卷——**永远不要在有数据时跑 `-v`**。
- 1Panel → 容器 → 卷，也能看到 `pgdata`。

## 四、常用维护命令（1Panel 终端，都在 /opt/schedule-sync 下）

| 要做什么 | 命令 |
|---|---|
| 看后端日志 | `docker compose logs --tail 200 -f app` |
| 看数据库日志 | `docker compose logs --tail 100 db` |
| 停 / 起（不删数据） | `docker compose stop` / `docker compose start` |
| 重启后端（不重建） | `docker compose restart app` |
| 配置改了要生效（改过 .env 才需要） | `docker compose up -d` |
| 磁盘占用 | `docker system df` |

> 日常启停也可以直接用 1Panel「容器 → 编排」页面的按钮，效果等同。

## 五、版本管理约定（代码侧）

- 仓库：`D:\code\schedule-sync`，`main` 为唯一主干，我全权负责提交/分支/合并/tag。
- 每次准备部署的 jar 对应一个 git 提交；发版后我会打 tag（如 `v0.2.0`），
  回滚时「代码回哪个 tag、jar 回哪个 bak」一一对应。
- 升级数据库结构的版本（未来引入 Flyway/`createMissingTablesAndColumns` 前）：
  先跑备份，再更新——终审已记档 `SchemaUtils.create` 不给已有表补列/约束。

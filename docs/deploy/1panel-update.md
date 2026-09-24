# schedule-sync 后期更新步骤（本地编译=你 · 上传=你 · 面板优先）

> **分工**：本地编译**你自己跑**（所需库都已就位，缺什么直接报错我来处理）；上传与服务器操作按本文档走（面板优先）；代码侧问题找我。
> 机制 = 本机出新 jar → 传到暂存区 → 跑一个脚本。脚本自动做：**DB 备份 → 旧 jar 备份 → 替换 → 重建 → 健康检查 → 失败自动回滚**。

## 一、本地编译新 jar（你来，Windows）

```bat
cd /d D:\code\schedule-sync\server
gradlew buildFatJar
```

- 产物：`D:\code\schedule-sync\server\build\libs\server-all.jar`（每次覆盖，文件修改时间=打包时间，看它确认是新的）
- 代码有更新时先 `git pull`（可选）
- **不要加 `--offline`**（依赖元数据需联网校验，离线会失败）
- 若报 `Fetching distribution / gradle-8.14-bin.zip` 网络错误：**重跑一次即可**（wrapper 下载瞬断，实测重跑必过）
- 编译报错、缺库：把报错发我，我本地装好/修好

## 二、上传到服务器暂存区（1Panel 面板）★面板

1Panel → **文件** → 进入 `/opt/schedule-sync/` → 若没有 `staging` 文件夹先**新建** → 进入 `staging/` → **上传** `server-all.jar`。

最终位置必须是：`/opt/schedule-sync/staging/server-all.jar`（文件名保持原样）

> ⌨ scp 备选（更快，但面板够用）：
> `scp build/libs/server-all.jar <user>@<server>:/opt/schedule-sync/staging/server-all.jar`

## 三、跑更新脚本（面板内置终端）⌨

**为什么这步用命令**：脚本要做「备份 DB → 备份旧 jar → 替换 → 重建 → 健康检查 → 失败自动回滚」，1Panel 面板没有等价的一键按钮——属于「实在不行才命令行」的情形。用**面板自带终端**（不是另开 SSH）执行：

```bash
cd /opt/schedule-sync && ./update.sh
```

看到 `OK: 更新成功` 即完成。失败会**自动回滚**到上一版并明确提示，随后按第 5 节排查。

## 四、验收（1Panel 面板）★面板

1. **容器 → 编排 → `schedule-sync`**：两个容器 `running`
2. 点开 `app` → **日志**：尾部无异常堆栈
3. 浏览器抽测：`http://<IP或域名>/api/health` → `{"status":"ok"}`

## 五、回滚

- **更新失败**：脚本已自动回滚（不用管）。
- **更新成功但用起来才发现问题**（手动回，⌨ 终端）：

```bash
cd /opt/schedule-sync
ls -t build/libs/server-all.jar.bak-*      # 选时间戳
cp build/libs/server-all.jar.bak-<TS> build/libs/server-all.jar
docker compose up -d --build
curl -s http://127.0.0.1:8080/api/health
```

- 镜像是本地按 Dockerfile 现打的，无远端镜像依赖：回滚=换 jar 重建，无额外动作。

## 六、数据库维护

**备份（手动随时可跑；更新脚本也自动备）** ⌨：

```bash
cd /opt/schedule-sync
mkdir -p backups
docker compose exec -T db pg_dump -U sync sync | gzip > backups/pg-$(date +%Y%m%d-%H%M%S).sql.gz
```

**恢复** ⌨：

```bash
gunzip -c backups/pg-<TS>.sql.gz | docker compose exec -T db psql -U sync -d sync
```

- 数据在 Docker 卷 `pgdata`：**`docker compose down` 不删数据**；只有显式 `down -v` 才删卷——**有数据时永远不要加 `-v`**
- 面板里：**容器 → 卷** 也能看到 `pgdata`
- 本栈 PG 不对公网开端口，与你现有 mysql 容器（127.0.0.1:3306）互不影响

## 七、常用维护（面板优先，⌨ 兜底）

| 要做什么 | ★面板 | ⌨ 终端备选（在 /opt/schedule-sync 下） |
|---|---|---|
| 看后端日志 | 容器 → `app` → 日志 | `docker compose logs --tail 200 -f app` |
| 看数据库日志 | 容器 → `db` → 日志 | `docker compose logs --tail 100 db` |
| 停 / 起（不删数据） | 编排页 停止 / 启动 按钮 | `docker compose stop` / `start` |
| 重启后端 | 编排页对 app 重启 | `docker compose restart app` |
| 改过 `.env` 要生效 | 编排页 编辑 → 更新 | `docker compose up -d` |
| 磁盘占用 | 面板「概览」页 | `docker system df` |

## 八、版本管理约定（代码侧）

- 仓库：`D:\code\schedule-sync`，`main` 唯一主干；提交/分支/合并/tag 由助手全权负责。
- 每个可部署 jar 对应一个 git 提交；发版打 tag（如 `plan2-android-core-done`、未来 `v0.x.0`），回滚时「代码回哪个 tag、jar 回哪个 bak」一一对应。
- 未来引入数据库结构迁移（Flyway 等）前：**先跑第六节备份，再更新**——终审已记档 `SchemaUtils.create` 不给已有表补列/约束。

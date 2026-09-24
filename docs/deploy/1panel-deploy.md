# schedule-sync 首次部署步骤（从上传开始 · 1Panel 面板优先）

> **分工**：本地构建/打包由助手完成——你手里已有现成文件夹 `D:\code\schedule-sync\deploy-payload\`（5 个文件，含随机生成的 `.env`），**你从第 1 步「上传」开始照做**。
> **原则**：能用 1Panel 面板点的绝不敲命令；标 ⌨ 的是面板确实没有等价功能、才用终端命令（都有面板替代看状态的路径）。
> 架构：一个编排栈 = `app`（后端，Ktor 胖 jar，占 8080）+ `db`（PostgreSQL 16，**不对公网开任何端口**）。
> 与服务器现有服务互不干扰：已有的 `mysql`（127.0.0.1:3306）与 `openresty`（80/443）照常运行——本栈 PG 不占主机端口，app 只占 8080，openresty 要接入时走第 4 步反代（80/443 不动）。

## 0. 前置确认（全在浏览器/面板，1 分钟）

- [x] 1Panel 能登录，「容器」页能看到现有 mysql/openresty 两个容器（说明面板→Docker 通路正常）
- [x] 腾讯云控制台 → 安全组：**放行 8080**（TCP）——这是云控制台网页操作，不是服务器命令；走完第 4 步反代后可关掉
- [x] 磁盘 ≥5GB 空闲（巡检时 40G 用了 38%，够）

## 1. 上传文件（1Panel 文件管理）★面板

1. 1Panel → **文件** → 进入 `/opt/` → **新建文件夹** `schedule-sync` → 点进去 → 再新建 `build` → 点进去 → 再新建 `libs`（要得到 `/opt/schedule-sync/build/libs`）
2. 回到 `/opt/schedule-sync/` → **上传** → 选中 `deploy-payload\` 文件夹里的全部 **5 个文件**，按下表放：

| deploy-payload 里的文件 | 上传到服务器位置 |
|---|---|
| `server-all.jar` | `/opt/schedule-sync/build/libs/server-all.jar`（**必须在 `build/libs/` 子目录**，Dockerfile 按此路径 COPY，放错 `--build` 必失败） |
| `Dockerfile` | `/opt/schedule-sync/Dockerfile` |
| `docker-compose.yml` | `/opt/schedule-sync/docker-compose.yml` |
| `update.sh` | `/opt/schedule-sync/update.sh` |
| `.env` | `/opt/schedule-sync/.env` |

> - `.env` 是隐藏文件：上传后若在面板里看不见，文件管理右上角开「显示隐藏文件」。
> - **`.env` 内容保密**：数据库密码+JWT 密钥（助手在你本机随机生成，从未进 git、从未过聊天）。不要发给任何人；**JWT_SECRET 一经部署永不更换**（换了所有登录态失效）。

## 2. 启动编排（1Panel 面板）★面板

1. **容器 → 编排**（部分版本叫「Compose / 应用编排」）→ **创建编排**
2. 名称：`schedule-sync`；服务器目录：`/opt/schedule-sync`（该目录下已有 `docker-compose.yml`；若你的版本是贴 YAML，就粘贴文件全部内容）
3. 保存 → **启动**。首次会自动：拉取 `postgres:16-alpine` → 按 Dockerfile 本地构建 app 镜像 → 用 `.env` 的密码建库建表
4. 成功标志：编排里两个容器 `running`（`app`、`db`）

## 3. 验证（浏览器）★

打开：`http://<公网IP>:8080/api/health`
看到 `{"status":"ok"}` = **部署完成**。

> 面板里想看也可以：容器页点开 `app` → 日志，尾部应停在 Ktor 启动行、无异常堆栈。
> ⌨ 备选（面板点不动时）：1Panel 终端执行 `curl -s http://127.0.0.1:8080/api/health`

## 4.（当前可跳过）域名 + 反代 + 限流 —— 留到发布/对外分发前再做

**当前决定（2026-09-24）：不申请域名，客户端服务器地址直接填 `http://<公网IP>:8080`。本步整个跳过，走到第 3 步部署即完成。**

发布/对外分发前再回来做本步，原因（已入发布检查单）：

1. **Android release 包默认禁止明文 HTTP**——本次 debug 包已在 `android/app/src/debug/AndroidManifest.xml` 放行（终审修复波 #6），release 未放行：发布版连 `http://IP` 会失败，必须上域名+HTTPS（正解），或届时给主 manifest 加临时明文例外；
2. 明文 HTTP 的口令/令牌在公网路径上理论上可被窃听——两人私用 MVP 可接受，发布后不可接受；
3. 下方限流挂在 openresty 反代上，跳过本步=auth/配对接口暂无限流（8080 暴露公网，风险低但存在；**安全组只放行 8080、其余端口全关**）。

日后要做本步时照下面走：安全组关 8080、只留 80/443，客户端地址改 `https://<域名>`。

<details>
<summary>反代 + 限流完整步骤（点开）</summary>


1. **网站 → 创建网站 → 反向代理**：域名填你的域名，代理地址 `http://127.0.0.1:8080`
2. 证书：面板里一键申请/上传 TLS → 开「强制 HTTPS」
3. **限流**（保护登录/配对接口）：该网站 → 配置 → 自定义配置，`server{}` 内加：

```nginx
limit_req_zone $binary_remote_addr zone=authlimit:10m rate=5r/s;
location /api/auth/ {
    limit_req zone=authlimit burst=10 nodelay;
    proxy_pass http://127.0.0.1:8080;
    proxy_set_header Host $host;
    proxy_set_header X-Real-IP $remote_addr;
}
location /api/pair/ {
    limit_req zone=authlimit burst=10 nodelay;
    proxy_pass http://127.0.0.1:8080;
    proxy_set_header Host $host;
    proxy_set_header X-Real-IP $remote_addr;
}
```

保存 → 重载。生效后：安全组**关 8080**、只留 80/443；客户端服务器地址写 `https://<域名>`（反代前的阶段写 `http://<公网IP>:8080`）。

</details>

## 5. 出问题去哪看（面板优先，⌨ 兜底）

| 症状 | 第一时间看（★面板） | ⌨ 备选命令（1Panel 终端） |
|---|---|---|
| 容器起不来/反复重启 | 编排 → `schedule-sync` → 日志 | `cd /opt/schedule-sync && docker compose logs --tail 200 app` |
| 启动即退出、日志提 `JWT_SECRET` | `.env` 没传好（第 1 步：隐藏文件、无空值） | `cd /opt/schedule-sync && cat .env`（确认两行都有值，**别把内容发出来**） |
| `no such file ... server-all.jar` | jar 没放对位置（必须 `build/libs/`，第 1 步） | 容器页看 app 构建日志 |
| health 通但接口 401/403 | 正常：403=未配对、401=令牌，见 `docs/API.md` | — |
| 页面能开但资源 404/502 | 反代配置（第 4 步）：代理地址是否 `127.0.0.1:8080` | 面板网站 → 配置文件 |

---

配套文档：**《后期更新步骤》**（`docs/deploy/1panel-update.md`）——日常发版照它走（从那以后**本地编译由你自己跑**，库都已就位）。

# schedule-sync 腾讯云部署步骤（1Panel 编排方式）

> 适用：腾讯云 Linux 服务器 + 1Panel 面板（Docker 环境 1Panel 自带）。
> 架构：一个编排栈 = `app`（后端，Ktor 胖 jar）+ `db`（PostgreSQL 16，**不对公网开端口**，仅容器内互通）。
> 首次部署做完后，日常更新走 `update.sh`（见《后期更新步骤》）。

## 0. 前置确认（1 分钟）

- [ ] 1Panel 已安装并登录，其「容器」功能正常（1Panel 自带 Docker）。
- [ ] 腾讯云控制台 → 安全组：**放行 8080**（TCP，来源 0.0.0.0/0 或你的 IP）。
      后面若走反代收敛到 443，可再关掉 8080。
- [ ] 服务器磁盘 ≥ 5GB 空闲。

## 1. 本机构建 jar（Windows）

```bat
cd /d D:\code\schedule-sync\server
gradlew buildFatJar
```

产物：`D:\code\schedule-sync\server\build\libs\server-all.jar`

## 2. 服务器建目录（1Panel 终端）

1Panel → 终端（或 SSH）执行：

```bash
mkdir -p /opt/schedule-sync/build/libs /opt/schedule-sync/staging
```

## 3. 上传文件（1Panel 文件管理）

1Panel → 文件 → 进入 `/opt/schedule-sync/`，上传：

| 本地文件 | 上传到服务器位置 |
|---|---|
| `server\build\libs\server-all.jar` | `/opt/schedule-sync/build/libs/server-all.jar` |
| `server\Dockerfile` | `/opt/schedule-sync/Dockerfile` |
| `server\docker-compose.yml` | `/opt/schedule-sync/docker-compose.yml` |
| `server\update.sh` | `/opt/schedule-sync/update.sh` |

> jar **必须**落在 `build/libs/` 子目录（Dockerfile 按这个路径 COPY，放错位置 `--build` 会失败）。
> 也可以用 scp 一次传齐（`DEPLOY.md` 里的两趟 scp 写法就是等价命令行版）。

## 4. 生成 .env（1Panel 终端，一次性）

```bash
cd /opt/schedule-sync
umask 077
cat > .env <<EOF
DB_PASSWORD=$(openssl rand -hex 16)
JWT_SECRET=$(openssl rand -hex 32)
EOF
chmod 600 .env && cat .env   # 确认两行都有值、行内无注释
```

> - **不要带注释/空值**：compose 对 `.env` 行内注释的解析在版本间有差异，空密码会触发 `${DB_PASSWORD:?}` 拒启。
> - **JWT_SECRET 生成后永不更换**：换了服务器上所有登录态立即失效（两人重新登录即可，但没必要换）。

## 5. 1Panel 编排部署

1. 1Panel → **容器 → 编排**（旧版叫「Compose / 应用编排」，同一功能）。
2. **创建编排**：
   - 名称：`schedule-sync`
   - 服务器目录：`/opt/schedule-sync`（该目录下已有 `docker-compose.yml`；
     若你的版本是直接贴 YAML，就粘贴该文件全部内容）
3. 保存 / **启动**。首次启动会自动执行 `docker compose up -d --build`（构建 app 镜像 + 拉取 postgres:16-alpine + 建库建表）。
4. 状态应为两个容器 `running`（`app`、`db`）。

## 6. 验证（服务器上）

```bash
curl -s http://127.0.0.1:8080/api/health
# 期望: {"status":"ok"}

# 外网验证（安全组已放行 8080）：
curl -s http://<公网IP>:8080/api/health
```

浏览器/手机访问 `http://<公网IP>:8080/api/health` 看到 ok 即部署完成。

## 7. （推荐）域名 + 反代 + 限流

不强制（MVP 用 IP:8080 即可），但有域名就做，安全且以后不用改客户端（地址写域名）：

1. 1Panel → **网站 → 创建网站 → 反向代理**：
   - 域名填你的域名，代理地址 `http://127.0.0.1:8080`
   - 证书：面板里一键申请/上传 TLS → 强制 HTTPS
2. **限流**（终审裁定 R40 的落地点，护住登录/配对接口）：
   该网站 → 配置 → 自定义配置，加：

   ```nginx
   # 放在 server{} 内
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

   保存后重载。反代生效后，安全组可关 8080、只留 80/443。
3. 此时（且仅此时）把计划 2 客户端的服务器地址写成 `https://<域名>`；用 IP 的阶段写 `http://<公网IP>:8080`。

## 8. 出问题去哪看

| 症状 | 看这里 |
|---|---|
| 容器起不来 / 反复重启 | 编排 → 日志（或终端 `cd /opt/schedule-sync && docker compose logs --tail 200 app`） |
| 启动即退出、日志提 JWT_SECRET | `.env` 没配好（第 4 步） |
| `no such file ... server-all.jar` | jar 没放对位置（必须 `build/libs/`，第 3 步） |
| health 通但接口 401/403 | 正常——403=未配对，401=令牌问题，见 `docs/API.md` |

---

配套文档：**《后期更新步骤》**（`docs/deploy/1panel-update.md`）——每次发新版照它走。

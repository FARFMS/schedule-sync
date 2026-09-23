# 部署（腾讯云）
1. 本机: ./gradlew buildFatJar
2. 服务器先建目录: ssh <user>@<server> "mkdir -p /opt/schedule-sync/build/libs"，然后两趟 scp:
   scp build/libs/server-all.jar <user>@<server>:/opt/schedule-sync/build/libs/
   scp Dockerfile docker-compose.yml .env <user>@<server>:/opt/schedule-sync/   （.env 现填真实密码）
3. 服务器: cd /opt/schedule-sync && docker compose up -d --build
4. 验证: curl http://<server>:8080/api/health  → {"status":"ok"}
5. 防火墙/安全组放行 8080（或收敛到 nginx 反代 443，配域名后启用 TLS——MVP 不强制）
6. 回滚: docker compose down && 换回旧 jar 再 up
无 Docker 兜底: 服务器装 JRE21, nohup java -jar server-all.jar & (用 compose 生成的 PG 或本地 H2 仅调试)

# VPS 安全部署加固指南（裸 IP 无域名 · 手机免 Tailscale）

本服务采用 **自签 ECDSA P-256 证书（TLS）+ 客户端 SHA-256 证书指纹锁定（Pinning）**：不需要买域名、手机不需要装 Tailscale，同时彻底免疫 Wi-Fi 劫持和伪造证书（甚至比公共 CA 体系更抗 MITM）。

## 一、VPS 3 步安全启动（裸 IP 直连）

1. **生成随机高位端口（避开 443 / 8443）与双隔离高强度 Token**（均 ≥ 24 字符）：
   ```bash
   cp server/deploy/.env.example server/deploy/.env
   python3 -c "import secrets; print('BRIDGE_PORT=' + str(30000 + secrets.randbelow(31000))); print('BRIDGE_PHONE_TOKEN=' + secrets.token_urlsafe(32)); print('BRIDGE_KIN_TOKEN=' + secrets.token_urlsafe(32))"
   chmod 600 server/deploy/.env
   ```
   将三行粘贴进 `server/deploy/.env`；直连 Uvicorn TLS 时设 `BRIDGE_TRUST_PROXY_HEADERS=0`。

2. **为 VPS 裸 IP 生成 10 年期自签证书并获取 SHA-256 指纹**：
   ```bash
   cd server/deploy
   chmod +x gen-ip-cert.sh
   ./gen-ip-cert.sh <你的VPS公网IP> <你的高位端口>
   ```
   记住终端打印出来的 `sha256/...`（或 64 位十六进制）指纹。

3. **启动非 root 只读加固容器（监听你的高位端口）**：
   ```bash
   docker compose up -d --build
   ```

## 二、宿主机防火墙加固（强烈建议）

```bash
ufw default deny incoming
ufw allow 22/tcp            # 建议在 /etc/ssh/sshd_config 关闭密码登录 PasswordAuthentication no
ufw allow <你的高位端口>/tcp  # 仅放行随机高位 TLS 端口（避开 80/443/8443 全网高频扫描）
ufw enable
```

- **进阶加固（可选）**：如果只有 Mac 连 VPS 时方便开 SSH 隧道或 Tailscale，可以把 `.env` 里的 `BRIDGE_KIN_ALLOW_CIDRS` 设为 `127.0.0.1/32`（或 `100.64.0.0/10`），让公网**完全摸不到 `/mcp/status` 与 `/mcp/control`**，只留手机用 `PHONE_TOKEN` 上报与长轮询。
- 如果 Mac 直接公网访问 `https://<VPS_IP>:<高位端口>/mcp/*`，只需在 Kin 的 `data/mcp-bridges.json` 中填入同一个 `tlsPinSha256` 指纹——Kin 会在**发送 Bearer Token 之前**先校验证书 SHA-256，不匹配立刻断开、零泄露。

## 三、应用层内置防线（默认开启）

- 生产模式默认关闭 `/docs`、`/redoc`、`/openapi.json`（防接口枚举）。
- 零 CORS 响应头（阻止任意恶意网页跨域调用）。
- 单 IP 鉴权失败 10 次 / 5 分钟自动封禁 10 分钟（HTTP `429`）。
- 请求体硬上限 128 KB（HTTP `413`，防内存耗尽）。
- SQLite 数据库文件权限自动设为 `0600`，容器以非 root 用户只读根文件系统 + `cap_drop: ALL` 运行。
- 玩具控制硬底线：手机离线或未开启陪伴连接时立即拒单，绝不缓存滞后指令；10 秒 TTL；25 秒断网死人开关平滑归零。

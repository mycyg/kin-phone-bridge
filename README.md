# Kin Phone Bridge (`kin-phone-bridge`)

面向 **Android 手机 + 蓝牙玩具（FUNF 啵啵贝 / 啵啵贝 Pro `SOSEXY` & VIOTEC V217 / 洛蒂）+ 智能手表心率广播** ↔ **自建 VPS** ↔ **AI MCP 客户端（Kin / Claude / 任意 Streamable HTTP MCP）** 的轻量原生开源实现。

> **特别致谢**：本项目的蓝牙玩具稳定性设计与交互思路深受 **Cu 大大** 开源项目 **[29-Cu/succhia](https://github.com/29-Cu/succhia)**（iOS / Bluefy 方案）的启发与参考！在此基础上，本项目从零编写了一套 **Android 原生（Kotlin + Jetpack Compose）+ 安全加固 VPS 双 MCP 服务端** 实现，摆脱了浏览器后台冻结限制，同时补充了非长连手机状态/应用使用时间感知、裸 IP 自签 TLS 证书指纹锁定、按需连接离线拒单、死人开关与手表实时心率广播联动。

---

## 核心特性

### 1. Android 原生轻量 App（`android/` · Kotlin + Jetpack Compose · Android 10–15+）
- **双通道分离，平时零长连、近零耗电**：
  - **被动状态上报（无长连）**：基于 `WorkManager` 每 15–60 分钟发一次轻量 HTTPS POST 快照即休眠，上报电量/充电方式/锁屏/勿扰/网络/蓝牙音频，以及通过 `UsageStatsManager.queryEvents()` 精确还原的**今日亮屏时长、解锁次数、常用 App 排行、最近 2 小时活跃、当前前台应用与凌晨（00:00–05:00）熬夜时长**。
  - **本地隐私黑名单**：敏感 App（银行、密码管理器等）直接在手机端剔除，绝不上传至 VPS。
- **按需陪伴模式（仅游玩时开启前台服务）**：
  - 支持系统**下拉快捷磁贴（Quick Settings Tile）**与 App 一键启停，锁屏或切去聊天软件不掉 BLE。
  - **支持多款蓝牙玩具一键切换**：
    - **FUNF 啵啵贝 / Pro (`SOSEXY`)**：BLE GATT (`0xEE01`) 三通道（吮吸/震动/微电流）直连，含缓存 MAC 秒连、30ms 串行写泵、3 振僵尸 GATT 击杀、10s 保活帧与 250ms 本地波形；
    - **VIOTEC V217 / 洛蒂 (`viotec_v217`)**：运行于常驻前台服务内的**非连接 128-bit Service UUID BLE 广播**（`connectable=false`，`1A A1` 协议，锁屏/切后台持续可用），支持模式 0–9 + 档位 1–5 + 第二马达 `mode1` + 滑屏强度 0–255，并在急停/死人开关/退出时自动依次广播模式 0 与强度 0 双停止帧。
  - **安全护栏与诊断**：
    - **Wi-Fi ↔ 5G 瞬时重连**（监听 `ConnectivityManager.NetworkCallback` 立即中断旧轮询并指数退避恢复）；
    - **手动永远优先（Human-always-wins）** + 通知栏常驻**一键急停** + 分通道硬件安全上限（微电流默认上限 40）；
    - **25 秒断网死人开关（Dead-man Switch）**：游玩中失联超 25 秒自动平滑归零/发送双停止帧。
  - 内置 **BLE 探测器**（查看 GATT 服务/Notify 帧与 VIOTEC 广播 UUID 日志）及 **Android / HyperOS 权限一键自检页**（含 `BLUETOOTH_ADVERTISE`）。
- **智能手表实时心率广播联动（BLE `0x180D`）**：
  - 陪伴模式开启时，可并行订阅手表标准 BLE Heart Rate Service（如小米 Watch S4/S5 开启「心率广播」），把实时心率附带在心跳中传给 AI，与玩具连接互不干扰。

### 2. 安全加固 VPS 桥接与双 Streamable HTTP MCP 服务端（`server/` · Python FastAPI + SQLite）
- **严格隔离的双 MCP 端点**：
  - `POST /mcp/status`（只读）：`phone_status`、`phone_usage` — 可供 AI 在所有会话中读取。
  - `POST /mcp/control`（控制）：`toy_status`、`toy_set`、`viotec_set`、`toy_pattern`、`toy_stop` — 建议在 AI 侧配置为仅限主人私聊可见。
- **离线绝不存单补发**：手机未开启陪伴模式或心跳超时时，控制指令**直接拒绝**（不缓存滞后指令防重连突袭），且每条指令带 10 秒 TTL。
- **裸 IP 无域名安全方案（免手机装 Tailscale）**：
  - 一键脚本 `server/deploy/gen-ip-cert.sh` 为裸 IP 生成 10 年期 ECDSA P-256 自签证书并打印 SHA-256 指纹；
  - 支持随机高位端口（`30000–61000`），Android 端与 AI 客户端均在 TLS 握手阶段校验叶证书 SHA-256 指纹（Pinning），失配即断开、Bearer Token 零泄露；
  - 默认禁用 `/docs` & `/openapi.json`、零 CORS、双角色 Token 隔离（手机 Token 不可调 MCP，反之亦然）、单 IP 防爆破封禁（10 次/5 分钟 → HTTP `429`）、128 KB 请求体硬上限（HTTP `413`）、可选 CIDR 白名单、非 root 只读容器与 `systemd` 沙箱。

---

## 系统架构

```mermaid
flowchart LR
    subgraph Android["Android 手机（Kotlin + Compose）"]
        WM["WorkManager 定时上报 (15-60m，无长连)"]
        USG["UsageStatsManager + 系统状态 + 本地隐私黑名单"]
        FGS["按需前台服务 (快捷磁贴 + 通知栏急停)"]
        BLE["SOSEXY 12B BLE 引擎 (本地250ms波形 + 死人开关)"]
        HR["可选 BLE 0x180D 手表实时心率"]
        USG --> WM
        FGS <--> BLE
        FGS <--> HR
    end

    Toy["啵啵贝 / Pro (0xEE01)"]
    Watch["支持心率广播的手表 (0x180D)"]
    BLE <--> Toy
    Watch -.-> HR

    subgraph VPS["自建 VPS（随机高位端口 + 自签 ECDSA TLS）"]
        API["Phone HTTP API (/api/v1/...)"]
        DB[("SQLite 快照 + 诊断环形缓冲")]
        MCP_S["Streamable HTTP MCP (/mcp/status)"]
        MCP_C["Streamable HTTP MCP (/mcp/control)"]
        API <--> DB
        DB <--> MCP_S
        DB <--> MCP_C
    end

    WM -->|"HTTPS POST + SHA-256 证书锁定"| API
    FGS <-->|"仅游玩时开启: 20s 长轮询"| API

    AI["AI MCP 客户端 (Kin / Claude / 等)"]
    AI <-->|"SHA-256 证书锁定 + Bearer Token"| MCP_S
    AI <-->|"仅主人私聊作用域"| MCP_C
```

---

## 快速部署

### 1. VPS 部署（裸 IP + 随机高位端口 + 自签 TLS）

详见 [server/deploy/SECURITY.md](server/deploy/SECURITY.md)。

```bash
cd server/deploy
cp .env.example .env

# 生成随机高位端口与双隔离 32 字节强 Token
python3 -c "import secrets; print('BRIDGE_PORT=' + str(30000 + secrets.randbelow(31000))); print('BRIDGE_PHONE_TOKEN=' + secrets.token_urlsafe(32)); print('BRIDGE_KIN_TOKEN=' + secrets.token_urlsafe(32))"
# 把上面三行填入 .env（设 BRIDGE_TRUST_PROXY_HEADERS=0），并执行 chmod 600 .env

# 生成 10 年期裸 IP 自签证书并打印 SHA-256 指纹
./gen-ip-cert.sh <你的VPS_IP> <你的高位端口>

# 启动加固容器（也可按 server/deploy/kin-phone-bridge.service 使用 systemd 部署）
docker compose up -d --build
```

### 2. 构建并安装 Android APK

- **云端零环境构建（推荐）**：Fork 或推送到你的 GitHub 仓库后，GitHub Actions（`.github/workflows/build-android.yml`）会自动跑完全部 JVM 单元测试并产出 `kin-phone-bridge-debug-apk` 供直接下载安装。
- **本地构建**：需 JDK 17 + Android SDK（API 35）：
  ```bash
  cd android
  gradle testDebugUnitTest assembleDebug
  ```
- 安装后在 App「设置与权限」页可直接点击 **「从剪贴板一键导入配置 JSON」**，粘贴如下格式的一行内容即可自动填好并保存：
  ```json
  {"url":"https://<VPS_IP>:<高位端口>","token":"<BRIDGE_PHONE_TOKEN>","pin":"sha256/<你的证书指纹>"}
  ```

### 3. 本地开发与测试

```bash
# 运行 VPS 服务端全部自动化测试（含安全加固与双 MCP 协议测试）
cd server
uv sync --extra dev
uv run pytest -v

# 用本地模拟手机脚本联调
uv run python scripts/mock_phone.py --server http://127.0.0.1:8780 --token <BRIDGE_PHONE_TOKEN>
```

### 4. 可选：搭配小米手表全量睡眠/心率 MCP

如需同步小米手表的全量睡眠分期、全天心率、血氧与步数，可在运行 AI 的本机搭配开源项目 [Jenwein/mifit](https://github.com/Jenwein/mifit)（`mifit login` + `mifit mcp --transport http --host 127.0.0.1 --port 8766`，参考 `server/deploy/local.kin.mifit.plist`），凭证仅留本机、不经 VPS。

---

## 致谢 / Acknowledgements

- 特别感谢 **Cu 大大** 开源的 **[29-Cu/succhia](https://github.com/29-Cu/succhia)**（CC BY-NC 4.0）：本项目在蓝牙玩具长连接稳定性（10s 保活、3 振僵尸 GATT 击杀、本地 250ms 多通道独立波形、人工优先 dirty-set 同步与 `/diag` 诊断缓冲）上大量参考了 `succhia` 宝贵的实战经验，并针对 Android 原生生态与安全加固 VPS 做了全新实现。
- 感谢 **兔兔 (tutu-kitty)** 与 **[51enuxu/sosexy-ble-control](https://github.com/51enuxu/sosexy-ble-control)** 公开记录的 `SOSEXY` 12 字节 BLE GATT 控制协议。
- 感谢 **[Jenwein/mifit](https://github.com/Jenwein/mifit)** 提供的本地优先小米运动健康 MCP 服务方案。

## 免责声明

本项目仅供个人学习、自动化实验与自用研究，代码按 MIT 协议开源；涉及第三方蓝牙设备协议与个人隐私数据，请务必使用强随机 Token、启用 TLS 证书锁定并妥善保管本地设备与密钥，遵守相关法律法规与硬件使用安全规范。

# 22 启动器状态检测与 MySQL 端口修复

## 背景

在 Windows 本机双击 `start.cmd` 时，启动中断并报：

```text
Error response from daemon: ports are not available: exposing port TCP 127.0.0.1:3307 -> 127.0.0.1:0:
listen tcp4 127.0.0.1:3307: bind: An attempt was made to access a socket in a way forbidden by its access permissions.
failed to start containers: smart-web-test-mysql
MySQL 容器启动失败
```

原因是 Windows 将 `3307-3406` 划入 Hyper-V/WinNAT 保留端口区间（`netsh interface ipv4 show excludedportrange protocol=tcp` 可查看），Docker Desktop 无法在宿主机绑定 3307。旧脚本固定使用 `127.0.0.1:3307 -> 3306`，且不做状态判定：

- 只判断容器是否存在，不判断容器是否在运行、3306 是否真正发布到宿主机、宿主机能否连通、应用账号是否可登录；
- 容器已存在就执行 `docker start`，端口映射失效时只得到一行 Docker 错误；
- `docker run` 失败后可能残留“已创建/运行但没有端口映射”的容器，下一次启动仍会复用这个坏状态；
- 后端的数据库地址硬编码为 3307，端口一旦变化就连接失败；
- 前后端复用只依赖命令行特征和健康检查，端口被系统随机分配或旧进程残留时判定不稳。

## 本次改动

### 1. 共享工具库

新增 `scripts/dev-common.ps1` 与 `scripts/mysql-local.ps1`：

- 端口工具：`Test-LocalPortBindable`（真实绑定 127.0.0.1，能识别 Windows 保留端口）、`Test-LocalTcpPort`、`Get-PortOwnerProcessId`、`Get-WindowsExcludedTcpRanges`、`Get-PortConflictReason`（给出“保留区间/被某容器占用/被某进程占用”的具体原因）。
- Docker 工具：容器状态、实际发布端口、容器配置端口、数据卷、Docker 占用的宿主机端口。
- 运行时文件：`data/runtime/*.port`、`*.pid`、`backend.dburl`。
- 进程与日志工具：结束进程树、读取日志末尾、等待条件就绪。
- 兼容性修复：PowerShell 5.1 在环境变量存在仅大小写不同的重名项（如 `no_proxy` 与 `NO_PROXY`）时，`Start-Process` 会报 `Item has already been added`；启动前按名称去重。

### 2. MySQL 容器状态判定与自动修复

`scripts/setup-dev-mysql.ps1` 改为统一入口（`-Action Ensure|Repair|Diagnose|Stop`），核心逻辑在 `Ensure-MySqlContainer`：

1. 读取容器状态、实际发布端口、容器配置端口、数据卷、`.env.local`；
2. 容器运行且端口映射正常、宿主机可连、应用账号可登录 → 直接复用，并写入 `data/runtime/mysql.port`；
3. 容器已停止但端口映射有效 → `docker start` 后复用（保留原容器与数据卷）；
4. 容器在运行但没有发布端口（端口发布失败）、端口映射与配置不一致、宿主机连不上 → 删除容器并用**同一数据卷**重建，宿主机端口从候选列表中选择真正可绑定的端口（3307、23306、13306… 或系统分配），并明确提示“3307 位于 Windows 保留区间”等原因；
5. 端口可访问但应用账号登录失败 → 判定为数据卷与 `.env.local` 不一致，直接给出恢复凭据或 `-ResetVolume` 重建的说明，不会盲目重建；
6. 凭据文件丢失但容器/数据卷仍存在 → 拒绝生成新密码，避免与已有数据不一致。

### 3. 一键启动脚本

`scripts/start-all.ps1` 增加 `-Action`：`Start`（默认）、`Menu`、`Diagnose`、`RepairMysql`、`Stop`、`Logs`。`start.cmd` 双击时进入交互菜单：

```text
1. 一键启动 / 复用已运行的服务
2. 检查运行状态（诊断）
3. 修复 MySQL 容器与端口映射
4. 停止平台服务
5. 查看运行日志
0. 退出
```

启动流程的多次运行判定：

- 后端：优先复用健康检查通过的本项目实例（端口记录、候选端口、本机 Java 监听端口都会检查）；现有后端记录的数据库地址与当前 MySQL 不一致时自动重启后端；PID 文件过期自动清理。
- 前端：要求页面标记与 `/api/v1/health` 代理同时通过才复用；后端端口变化导致代理失效时，自动停止旧前端后重新启动。
- 被测站与 MySQL：容器不存在/未运行/端口映射失效时自动恢复。
- 停止：结束启动器 PID 及其子进程，并对记录端口的本项目服务进程兜底清理；可选择同时停止 MySQL 容器。
- 诊断：逐项输出 Docker、MySQL（状态/发布端口/保留区间原因/账号登录）、被测站、后端、前端和过期运行时文件，并给出下一步建议。

### 4. 后端数据库地址

`run-backend.ps1` 从 `data/runtime/mysql.port` 生成 `DB_URL`（仍是 Spring Boot 的 `DB_URL` 环境变量），不再固定 3307；`start-all.ps1` 启动后端时也会显式传入当前地址并记录到 `data/runtime/backend.dburl`。

## 验证（2026-11-30）

- `-Action Diagnose` 正确识别“容器 running、3307 属于保留区间 3307-3406、未发布端口、无法连接”。
- `setup-dev-mysql.ps1 -Action Repair` 将容器重建到 `127.0.0.1:23306`，数据卷 `smart-web-test-mysql-data` 保留，应用账号登录成功。
- 复现旧故障（容器以 3307 映射创建失败、残留 created 状态）后直接运行一键启动：脚本自动跳过不可用端口并重建容器，随后启动被测站、后端（9000）、前端（5173），退出码 0。
- 停止 MySQL 后再次 `Ensure`：直接 `docker start` 复用同一容器（容器 ID 不变），未重建数据卷。
- 连续两次一键启动：第二次输出“MySQL 已在运行并复用 / 后端已在运行，复用 / 前端已在运行，复用”，不重复启动。
- `-Action Stop` 停止前后端与被测站容器；`-Action Stop -IncludeDatabase` 额外停止 MySQL 容器。
- 手工把 `data/runtime/backend.dburl` 改成旧地址后运行启动：脚本提示“现有后端连接的数据库地址与当前 MySQL 不一致”，重启后端并更新记录。
- 数据卷保留验证：启动后 `smart_web_test` 仍包含 Flyway 迁移与既有业务表，健康接口返回 `{"status":"UP"}`。

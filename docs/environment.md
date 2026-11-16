# RailFlow 开发环境

检查与更新日期：2026 年 11 月 16 日，运行环境为 Windows + PowerShell。设计已定后端为 **Java 17 + Spring Boot 3 + MyBatis + MySQL 8**（[ADR-001](design/architecture.md)、[ADR-002](design/architecture.md)），本文件记录本机当前具备的条件与待补项。

## 1. 选型与本机状态

| 项目 | 设计选型 | 本机检查结果 | 状态 |
| --- | --- | --- | --- |
| JDK | Java 17 LTS | 已装 17.0.10（`C:\Program Files\Java\jdk-17`），另有 21.0.10 | ✅ 满足 |
| `java` 命令 | 须指向 JDK 17 | PATH 上的 `java` 走 Oracle `javapath`，`javac` 为 21.0.10，`JAVA_HOME` 未设置 | ⚠️ 须显式配置 |
| 构建 | Maven 3.9+ | 未安装 | ⬜ 待装 |
| 数据库 | MySQL 8.x | 8.4.13 已解压至 `D:\tools\mysql-8.4.13-winx64`，未注册服务、3306 未监听 | ⚠️ 待初始化 |
| 容器 | Docker（起库备选方案） | CLI 29.5.3，未验证容器引擎 | 备选 |
| Git | — | 2.51.1 | ✅ |
| 静态服务器 | 原型预览（无需额外安装） | JDK 18+ 自带 `jdk.httpserver`；本机默认 `java` 为 21.0.10 | ✅ |
| Node.js | 不引入（前端保持原生 ES Modules，ADR-006） | v24.10.0 | 本阶段不用 |

## 2. 配置步骤

**JDK 17**：设 `JAVA_HOME` 指向 JDK 17，并把其 `bin` 前置到 PATH，确认版本：

```powershell
java -version
# 期望：java version "17.0.10"
```

**Maven（待装）**：解压 apache-maven-3.9.x 后把 `bin` 加入 PATH，用 `mvn -v` 确认其使用 JDK 17。

**MySQL**：按 MySQL 8.4 官方 Windows 步骤初始化 data 目录并注册服务，建库 `railflow`（`utf8mb4`）；连接串、账号与 LLM API Key 一律走环境变量，不入库、不入 Git（NFR-5）。数据库未就绪时可用 Docker 起同版本实例（ADR-002 的最简兜底部署）。

**前端原型**（无需后端，JDK 18+ 自带静态服务器即可）：

```powershell
java -m jdk.httpserver -p 8123 -d "$PWD\src\frontend"
```

打开 `http://127.0.0.1:8123/`。该服务器仅用于本地预览，不进入应用技术栈。

## 3. 与设计文档的对应

- 已装 JDK 17.0.10、MySQL 8.4.13 均落在 ADR-001 / ADR-002 的选型范围内（MySQL 8.4 属 8.x LTS）。
- 待补：Maven 安装、MySQL 实例初始化与建库。原 [Q2](design/open-issues-risks.md)「JDK 版本与 MySQL 可用性」中的版本问题已确认可解，仅剩环境搭建动作。
- 演示兜底：若课程机只有 JDK 17 而无 MySQL，按 ADR-002 的 H2 兼容模式单进程运行。

## 4. 历史记录

2026-11-13 首次检查记录的是前端原型阶段的环境（Python 3.12.4 + uv，尚无业务框架）；设计定稿改 Java 后，本文于 2026-11-16 按 Java 技术栈重写，并移除 Python/uv 工程文件（`.python-version`、`pyproject.toml`、`uv.lock`、`.venv/`）及对应运行说明。

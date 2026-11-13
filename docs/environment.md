# RailFlow 开发环境

## 本次检查

检查日期：2026 年 11 月 13 日，运行环境为 Windows PowerShell。

| 项目 | 检查结果 | 当前用途 |
| --- | --- | --- |
| Python | 3.12.4，通过 `py -3.12` 调用 | 项目隔离环境的基础解释器。 |
| uv | 0.11.30 | 管理虚拟环境与依赖锁文件。 |
| Git | 2.51.1.windows.1 | 使用已有仓库保存变更。 |
| SQLite | Python 标准库可用，版本 3.45.3 | 仅检查可用性，尚未确定或创建业务数据库。 |
| TLS / venv | Python 标准库可导入 | 环境基本能力检查。 |
| Node.js / npm | v24.10.0 / 11.6.1 | 本次不初始化前端工程。 |
| Docker CLI | 29.5.3 | 仅核对 CLI 版本，未检查或启动容器引擎。 |
| PostgreSQL CLI | `psql` 未在 PATH 中发现 | 当前不依赖 PostgreSQL 服务。 |

系统默认 `python` 指向 Anaconda 的 Python 3.13.5。项目通过 `.python-version` 和独立 `.venv/` 使用 Python 3.12，避免混用全局环境。

## 初始化与检查

在项目根目录执行：

```powershell
uv sync --locked
uv run --locked python --version
```

`.venv/` 为本机虚拟环境，不提交 Git。`pyproject.toml` 保存项目元数据与依赖声明，`uv.lock` 保存环境锁定信息。目前依赖列表为空，尚未安装业务框架。

初始化记录保存在 `log/initialization.log`。尚无应用服务，因此目前没有启动应用的命令。

# 20261130-04 后端分包开发交接

- 日期与时区为 2026-11-30 / Asia/Shanghai。对照[当日台账 04](D:/test/RailFlow/tasks/20261130-tasks.md#20261130-04)与 [05](D:/test/RailFlow/tasks/20261130-tasks.md#20261130-05)，由开发交接给独立审核。台账由协调会话维护。
- 开发工作树为 `C:/Users/李/.ao/data/worktrees/railflow/railflow-30`，功能分支 `ao/30-20261130-04/root`。干净分支从 `3ac123d` 快进至用户基线 `005fa860d25fc9f6304cb2b4051fb194727b3461`。暂存树 `eca4b7be40905987bcaeafb43e3dc8bba1bb7c02`，暂存待审，无工作树未暂存源码改动。使用 `git -C <工作树> diff --cached -M` 核对差异。
- 38 个文件变动，包含 35 个 Java 文件迁移。地点、AI 与铁路迁入 `places`、`ai`、`rail`，铁路 DTO、Mapper、查询行分别迁入铁路子包。原测试随包移动。Mapper 扫描指向 `com.railflow.rail.mapper`。静态资源配置与 JSON 字符集过滤器留在 `web`。参数校验迁入 `common.Params`，仅 `trimUnicodeWhitespace` 为地点与 AI 跨包调用提升可见性。铁路和 AI 的原包内成员继续由同包使用。后端 README 同步目录。
- 使用 `git diff --cached --check` 与 `git diff --cached -M --unified=0 -- '*.java'` 核对空白和 Java 差异。Java 变化限于声明、引用、扫描与上述工具方法可见性。路由、错误语义、SQL、前端、资源配置及 profile 均按原版本运行。

## 自测

- 使用本机 JDK 17、Maven 3.9.9 和已有离线依赖，在无 target 的工作树执行 `mvn -o -Dmaven.repo.local=D:/test/RailFlow/output/.m2/repository -f src/backend/pom.xml package`。构建成功，9 个测试类共 99 项，0 失败、错误、跳过。新 JAR 为 `src/backend/target/railflow-backend.jar`，SHA-256 为 `A6C2B0C82AE47245A6E4C00C9CFCE29F05D90325A423B6A0AF580C27608485CE`。
- MySQL 8.4.13 使用系统临时目录 `railflow-30-04-71d69f1c/mysql`、独占端口 `53906`，客户端已经查询校验实例端口与数据目录。新 JAR 分别用 `--spring.profiles.active=schema`、`--spring.profiles.active=import` 运行。导入使用仓库说明中的固定压缩包、版本、SHA-256 和 Connector/J `rewriteBatchedStatements=true`，独立库为 `railflow_04_fast`。首次 schema 创建 14 表，首次 import 成功、激活 datasetId 1，导入固定九文件，核对 3,180 站与 4,612,246 个形状点，记录 193 条已登记源时刻异常。第二次 schema 保留 active 1，第二次 import 返回 `NOOP`。首轮隔离启动探针经修正路径后成功，低速导入在另一独立库中停止并改用批写重跑。CLI、Web 和探针使用临时环境配置。
- Web 运行在 `http://127.0.0.1:53907/`，使用同一个新 JAR、`web` profile、独立库和当前工作树前端。首页和 app.js 返回 200。通过 HTTP 实际调用四个 Mapper，验证 `/api/mvp` 的上下文、车站、直达车次、停站、几何、导入记录及分页非法值 422 `VALIDATION_FAILED`。回放城市、城市详情、全量车站与位置查询为 200，全量目录对账 3,180 站。
- POST `/api/replay/plans` 使用固定版本、出发日 2026-11-30、参考日 2026-11-16、30 分钟换乘以及北京 VNP → 南京 NKH → 上海 AOH。由响应逐列提取 tripId、参考服务日、站码和上下车序号查停站与几何。G531 区间返回 `READY` 与 700 个 WGS84 点，G3059 保留乘车区间并返回 `UNAVAILABLE/NO_SHAPE`。固定几何样例 G7179、G531、T297 分别返回 224、700、1,248 点，T297 到 HBB 为 26:06:00、跨日 1 天。
- Orchestrator 浏览器打开同源主页，显示固定版本。站码搜索选中北京南 VNP、南京南 NKH，填写 30 分钟，显示“北京市 → 南京市”并生成 `.overlay-hit[data-leg-id]` 实际轨迹元素。浏览器未捕获页面错误。地图使用离线模式。
- `GET /api/places` 验证缺配置 503 `PLACE_SEARCH_NOT_CONFIGURED`，全角空白 422 `VALIDATION_FAILED`。现有地点服务和控制器共 20 项测试通过。未访问真实高德 Web 服务或实时底图。
- `POST /api/ai/intent` 验证回环 HTTPS 桩成功返回 Beijing → Nanjing 和 `Cache-Control: no-store`，非法 message 返回 422 `VALIDATION_FAILED`。本机 HTTP 桩先触发预期 `AI_NOT_CONFIGURED`，改用临时 HTTPS 桩后通过。未访问真实 LLM。
- 未进行生产库验证、真实上游服务调用及全量路线的浏览器验收。开发仅完成自测。使用上述暂存树与可用的回环服务进行 05 独立复验，收到通过结论后开发在该功能分支本地提交。

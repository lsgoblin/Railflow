# 20261130-05 后端业务分包独立审核

- 日期与时区为 2026-11-30 / Asia/Shanghai。审核会话为 [railflow-31](ao://sessions/railflow/railflow-31)，未参与实现。交给开发 [railflow-30](ao://sessions/railflow/railflow-30) 与协调 [railflow-2](ao://sessions/railflow/railflow-2)。
- 范围依据为当日台账 [03](../tasks/20261130-tasks.md#20261130-03)、[04](../tasks/20261130-tasks.md#20261130-04)、[05](../tasks/20261130-tasks.md#20261130-05)，及 [04 开发交接](20261130-04-backend-packages-development.md)。核对现行 [MVP 契约](../docs/design/mvp-contract.md)、[城市回放](../docs/design/city-replay.md)、[AI 意图](../docs/design/ai-intent.md) 与 [需求设计](../docs/design/design-spec.md)。
- 开发工作树为 C:/Users/李/.ao/data/worktrees/railflow/railflow-30，分支 ao/30-20261130-04/root，基线 005fa860d25fc9f6304cb2b4051fb194727b3461，审核树 eca4b7be40905987bcaeafb43e3dc8bba1bb7c02。
- 结论为**通过**。未发现后端分包导致的验收缺陷。开发可在再次确认暂存树一致后，对审核树执行本地提交。协调统一回填台账，用户进行最终验收。

## 差异及构建

- 在 PowerShell 设置 GIT_OPTIONAL_LOCKS=0，对开发树执行 git rev-parse HEAD、git diff --cached --exit-code eca4b7be40905987bcaeafb43e3dc8bba1bb7c02、git diff --cached -M 和 git diff --cached --check。基线及暂存身份与交接相符，空白检查通过。38 个文件为 35 个迁移及 3 个更新。运行验证后再次执行 git diff --cached --quiet <审核树> 和 git diff --quiet -- src，两者均返回 0。
- places、ai、rail 分包及 rail 下的 dto、mapper、model 符合方案。WebStaticConfig 和 JsonCharsetFilter 留在 web。common.Params 仅将跨包用到的 trimUnicodeWhitespace 提升为 public，原校验逻辑保持一致。AI 的包可见 parse、铁路目录与回放用到的包可见方法及 RailTimetable 内部类型仍在各自的同包调用范围。
- SpringBootApplication 根包覆盖迁移目标，MapperScan 指向 com.railflow.rail.mapper，四个 Mapper 的注解 SQL 和结果字段保持一致。逐项核对改动中的声明、导入、路由及注解。对 pom.xml、src/main/resources、cli、importer 和 src/frontend 的限定暂存 diff 返回 0。web、schema、import 的 profile 条件、应用类型、数据库与前端配置沿用现行版本。README 同步目录。/api/mvp 更名见台账 01。
- 使用 git archive --format=tar --output=<临时目录>/source.tar <审核树> src/backend src/frontend 与 tar -xf 导出到系统临时目录 railflow-31-review-f844c4ff。在副本使用 JDK 17.0.10、Maven 3.9.9 和复制后的离线 Maven 依赖，执行 mvn -o -Dmaven.repo.local=<临时目录>/m2 -f <临时目录>/src/backend/pom.xml package。BUILD SUCCESS。9 个测试类共 99 项，0 失败、错误、跳过。
- 核对 53907 监听 PID 59172 的 JDK 17、web profile、开发工作树 JAR 路径及开发 JAR SHA-256 A6C2B0C82AE47245A6E4C00C9CFCE29F05D90325A423B6A0AF580C27608485CE。对独立 JAR 和运行进程所用路径的 JAR 解压后，按条目全名和文件内容 SHA-256 比对，272 个条目全部相同。独立 ZIP 容器 SHA-256 为 1A5ED0695045CF932280C13B1165D6C29A5CC0E2F8366FF38F645D0F196694E9。

## 回环 HTTP 和主页

以下请求使用 http://127.0.0.1:53907 ，通过 PowerShell HttpClient 关闭代理复跑。另两组几何用 curl.exe --noproxy '*' -fsS 复跑。V 为 gtfs-20261116-085531，R 为 2026-11-16。JSON 响应使用 UTF-8，422 错误体仅含 error.code 和 error.message。

- GET / 与 GET /app.js 均 200。GET /api/mvp/context 返回 V、参考日 R、WGS84 及九文件记录。
- GET /api/mvp/stations?datasetVersion=V&q=VNP&limit=5 返回北京南 VNP。GET /api/mvp/trips?datasetVersion=V&fromStopId=VNP&toStopId=NKH&referenceServiceDate=R 返回 67 个直达项并含 G531。/api/mvp/stations?datasetVersion=V&limit=0 返回 422 VALIDATION_FAILED。
- GET /api/mvp/datasets/V/imports?limit=3 返回 run 2 NOOP、run 1 SUCCEEDED。首次的 stops.txt/ shapes.txt 已导入行数为 3180/4612246。
- GET /api/replay/cities?datasetVersion=V、/api/replay/cities/110000?datasetVersion=V、/api/replay/stations?datasetVersion=V 均 200，城市目录与全量站点均为 3180 站，北京详情返回 110000。GET /api/replay/locations?datasetVersion=V&q=VNP、NKH、AOH 各返回一个对应车站。
- POST /api/replay/plans 请求正文如下。省略可选停留天数以请求不停留。早先独立探针显式传 0，服务返回 422 VALIDATION_FAILED 并提示须为正整数。

~~~json
{"datasetVersion":"gtfs-20261116-085531","departureDate":"2026-11-30","referenceDate":"2026-11-16","minimumTransferMinutes":30,"nodes":[{"cityId":"110000","departureStopId":"VNP"},{"cityId":"320100","arrivalStopId":"NKH","departureStopId":"NKH"},{"cityId":"310000","arrivalStopId":"AOH"}]}
~~~

- 回放返回 200、两段且日期偏移 14 天。以回放结果逐段提取 tripId、参考服务日、fromStopId、toStopId、boardSequence、alightSequence。GET /api/mvp/trips/{tripId}/stops?datasetVersion=V&referenceServiceDate={服务日} 校验上下车站序，GET 同前缀的 /geometry 加这四个区间参数校验轨迹。
  - G531 240000G53106 用 2026-11-16，VNP/1 至 NKH/10，停站 13，200 READY，700 个 WGS84 点。
  - G3059 5l000G305901 用 2026-11-17，NKH/1 至 AOH/3，停站 20，200 UNAVAILABLE/NO_SHAPE，0 点，回放仍保留乘车区间。
  - 同一几何模板用 2026-11-16 验证 G7179 5l000G717920、NKH/1 至 AOH/5 返回 224 点，T297 240000T2971H、BJP/1 至 HBB/8 返回 1248 点，均为 200 READY/WGS84。T297 停站接口的 HBB 到达 26:06:00，2026-11-17T02:06:00+08:00，arrivalDayOffset=1。
- GET /api/places?q=%E3%80%80 与 POST /api/ai/intent（JSON 为 {"message":"\u3000","context":{}}）均返回 422 VALIDATION_FAILED。另以独立 JAR 启动 web，指定 127.0.0.1:62240、空 AMAP_WEB_SERVICE_KEY 和 DEEPSEEK_API_KEY，数据源指向回环不可达地址。GET /api/places?q=VNP 返回 503 PLACE_SEARCH_NOT_CONFIGURED，POST /api/ai/intent（{"message":"test","context":{}}）返回 503 AI_NOT_CONFIGURED，均带 UTF-8 JSON 错误体。随后关闭临时 Web 实例。
- Orchestrator Browser 使用 ao browser open 'http://127.0.0.1:53907/?map=offline'，以 snapshot、fill、click 和 press 操作搜索结果中的 VNP、NKH，输入 30 并按 Tab 触发更改。以 wait --text '北京市 → 南京市'、wait --selector '.overlay-hit[data-leg-id]' 和 get text 核验可见行程、G531、固定版本与离线等距投影。errors 返回 No browser errors captured。

## schema 和 import

- 在审核专用临时目录使用 MySQL 8.4.13 的 mysqld --no-defaults --initialize-insecure --datadir=./review-mysql 建独立数据目录。仅绑定 127.0.0.1:63977。创建 railflow_31_review 前，用监听 PID 50792、临时目录的 PID 文件和独立实例启动日志、SELECT @@port,HEX(CONVERT(@@datadir USING utf8mb4)),VERSION() 交叉核对身份。MySQL 将 Windows 中文用户名报告成问号，独有目录后缀、实例日志和监听进程均匹配。
- 以独立 JAR 运行 java -Dfile.encoding=UTF-8 -jar <独立JAR> --spring.profiles.active=schema，再以 --spring.profiles.active=import 加 railflow.import.file、railflow.import.version、railflow.import.expected-sha256。导入文件读取本机已有的 D:/test/RailFlow/output/gtfs-20261116-085531.zip，执行前以 Get-FileHash -Algorithm SHA256 核验为 4D60E72512C4595B516A5E13BE41235C87620A1C39D38FD2310E1094A5D9666D。两种 profile 的数据源均明确指向上述独占端口及库，Connector/J 开启 rewriteBatchedStatements=true。
- 首次 schema 退出 0，SCHEMA_READY、14 张应用表、active 为空。首次 import 退出 0，SUCCEEDED、datasetId 1、runId 1，导入九文件、3180 站、4612246 形状点并识别 193 条固定源时刻异常。再执行 schema 退出 0，SCHEMA_READY、14 表、active 1。再导入退出 0，NOOP、datasetId 1、runId 2。随后通过该实例的本机连接正常关闭它。
- 只读复核开发原始 fast-schema.json、fast-schema-repeat.json、fast-import.json 和 fast-import-repeat.json。四份结果与上述独立复跑一致，且开发回环导入历史的 runId、数据版本和行数对得上。

## 审核边界

- 本次未触及生产库、开发隔离库的写入、真实高德与实时底图、真实 LLM，亦未遍历全部路线或复测全部历史导入失败场景。AI 成功的回环 HTTPS 桩来自开发证据，本次独立复跑覆盖错误与缺配置契约及 AI 单元测试。
- 本机仅新写本交接。业务源码、开发和主检出的索引均保持原状。现有数据库仅通过回环 HTTP 读取，远程与 PR 未操作。临时验证中端口识别、中文路径和 PowerShell 别名的修正仅发生在审核探针中。台账与交接索引由协调合入对应记录。


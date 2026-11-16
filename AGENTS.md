# AGENTS.md — RailFlow 智能体协作约束

本文件约束所有在本仓库工作的 AI 编码代理（Codex、Claude Code、DSH 等）。开始任务前先读完；与用户当次指令冲突时以用户指令为准，并在回复中说明偏离了哪条约束。

## 1. 项目与当前阶段

- RailFlow 是课程项目「铁路车票预订与订单管理系统」，单人项目，第 25 组。
- Part I（需求 + 可运行前端原型）与 Part II（系统设计 + 汇报 PPT）已完成。
- 当前阶段是 Part III：按设计实现 Java 后端、前端接入真实接口，并用智能体化开发完成并发与 AI 降级的 PoC 验证。
- 需求与设计以 `docs/design/` 为准。实现与文档冲突时，先改文档或先与用户确认，不要让代码变成第二套事实。
- 开始前建议先读：根 `README.md`、`docs/design/design-summary.md`、`docs/design/architecture.md`、`docs/design/api.md`、`docs/design/requirements.md`。

## 2. 技术栈（不得擅自变更）

- 后端：Java 17 + Spring Boot 3 + MyBatis + MySQL 8（ADR-001、ADR-002）。
- 前端：保持 `src/` 的原生 ES Modules，不引入 Vue/React，不加构建步骤（ADR-006）。
- 鉴权：Servlet Session + Cookie（ADR-007）。
- 库存扣减：单条条件 UPDATE 原子操作（ADR-003）；订单超时：定时扫描 + 惰性校验（ADR-004）；订单活跃唯一性：数据库生成列 + 唯一索引（ADR-008）。
- AI：外部 LLM（OpenAI 兼容接口）结构化输出，只做查询槽位抽取（ADR-005）。
- 不引入 Node.js、npm、Python/uv、前端打包器或新的基础设施。确需新依赖时先说明理由并取得用户同意。
- 需要安装系统级依赖（Maven、MySQL 服务等）时先告知用户，不要静默安装。

## 3. 工作区与目录

- 只在仓库 `D:\test\RailFlow` 内读写。禁止在 `D:\test` 下新建目录（含 worktree、临时目录、构建产物、解压目录）；需要独立工作区先征得用户同意。
- 仓库内可新增后端模块目录，但先确定布局并同步根 README；不要新增第二套前端。
- 中间产物、导出文件、构建缓存、临时脚本放 `output/`（已 gitignore），不要散落在仓库根目录。
- PPT 工程与渲染中间产物放 `PPT/`（已 gitignore）；成品只放 `PPT-final/`。
- 本地笔记放 `Notes/`（已 gitignore），不要提交。
- 智能体技能安装在 `.agents/skills/`，来源记录在 `skills-lock.json`；新增或更新技能需说明来源并同步锁文件。
- 原型预览不依赖 Python/Node 运行时；本机默认 `java` 为 21.0.10，可用 JDK 18+ 自带的 `jdk.httpserver`。

## 4. 代码与接口

- 业务规则 R1–R10 见 `docs/design/requirements.md`，不得删改；需要变更时先更新需求与变更日志（`docs/design/requirements-update.md`）。
- REST 契约以 `docs/design/api.md` 为准：`/api` 前缀、Session 鉴权、统一错误体 `{"error":{"code","message"}}`、409 业务冲突、422 AI 解析失败、金额字符串保留两位小数、时间以服务端为准。
- 并发正确性不能只靠应用层「查—改—写」：扣减用条件 UPDATE，状态迁移用前置状态条件，重复下单由唯一索引兜底。
- 所有用户数据访问必须校验属主；`/api/admin/**` 必须校验 `role = ADMIN`。
- 密码用 BCrypt 哈希；连接串、账号、LLM API Key 一律走环境变量，不入库、不入 Git。
- 前端只通过 API 读写数据，不在页面里复制业务规则。

## 5. AI 功能边界

- AI 仅限「一句话查票」的槽位抽取，接口为 `POST /api/ai/parse`。
- 站名必须命中 `/api/stations` 字典，日期按服务端时间解析；缺槽位或非法值返回 422，绝不猜测补全。
- LLM 调用 5 秒超时；失败、超时、非法返回都静默回退手动表单，主购票流程零影响。
- AI 不得接入下单、支付、退票等交易接口，不得生成票价、余票等业务事实。
- 不实现全站自由对话客服；候选 AI 功能需评审后另行排期（`docs/design/ai-features.md`）。

## 6. 文档与交付物

- 文档用中文 Markdown。设计图正文嵌入 `docs/design/diagrams/svg/*.svg`，可编辑源在 `editable/`。
- 行为、接口、范围变化时同步更新对应文档与索引（根 `README.md`、`docs/README.md`、`docs/design/README.md`）。
- 交付物必须人类可读：不提交 AI 交接文档、开发日志、过程笔记、内部提示词、渲染/校验中间产物、临时脚本。
- `PPT-final/` 是已上传 Canvas 的成品，不要重新生成提交包、合订 PDF 或改动幻灯片，除非用户明确要求。
- 不虚构团队成员、工时或评审记录（见 `docs/design/team-contributions.md`）。

## 7. 验证要求

- 前端改动后必须通过 HTTP 启动并实际操作验证，不能只看代码：
  `java -m jdk.httpserver -p 8123 -d "$PWD\src"`，打开 `http://127.0.0.1:8123/`。
- 演示账户：`chen.yu@railflow.cn` / `railflow123`（购票用户），`admin@railflow.cn` / `admin123`（管理员）；`?reset=1` 重置数据；Alt+点击「确认支付/退票」查看失败态。
- 后端实现后补自动化测试，至少覆盖：并发抢最后一张票仅 1 成功、同乘车人同车次并发下单仅 1 笔、锁座超时释放、重复支付/退票无副作用、AI 三类故障降级（断网/超时/非法返回）。
- 收尾自查：`git status` 只包含预期改动，未误提交日志、笔记或中间产物。

## 8. Git 规则

- 提交信息用 `docs:`、`feat:`、`fix:`、`chore:` 前缀，一句话说明改了什么。
- 不要 `git add -A`：仓库可能有外部进程改写文件，逐项核对后再暂存。
- 不提交 `log/*.log`、`Notes/`、`output/`、`PPT/`；`PPT-final/` 的二进制成品按 `.gitattributes` 处理。
- 不执行 `git push`、改远端或改历史，除非用户明确要求。

## 9. 禁止事项

- 不实现第一版范围外的功能：候补、换乘、改签、多人订单、真实铁路/银行接入、真实支付。
- 不把模拟支付改成真实支付，不接入真实票务系统。
- 不擅自升级/替换技术栈，不新增前端框架或构建工具。
- 不删除或重写既有设计文档来「让实现通过」；有冲突先报告。
- 不创建 `D:\test` 下的新目录，不生成用户未要求的提交包。

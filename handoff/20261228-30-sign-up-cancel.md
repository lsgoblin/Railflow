# 注册取消与焦点修复

- 2026-12-28 / Asia/Shanghai，开发 → 后续复核。接续[注册初版](20261228-26-sign-up.md)，依据[本地复核 27](../tasks/20261228-tasks.md#20261228-27)、用户授权修复的[任务 30](../tasks/20261228-tasks.md#20261228-30)和[前端 §4.3](../docs/design/frontend-spec.md#43-账号登录与身份恢复)。此次仅更新原交接中关闭与焦点的实现和测试结论。
- 工作树 `.local/worktrees/sign-up`，`feat/sign-up` / `d39ac71`，含 26 未提交全套实现和未跟踪测试。仅在本树改前端，主树只增量更新当日台账，不覆盖并行修改。无接口、数据库、依赖或运行配置变化。
- [auth.js](../src/frontend/auth.js) 在关闭按钮或允许的 Esc 上同步取消旧待办、清空密码、关闭弹窗；成功登录走单独路径，保留显式续办。迟到的原生 close 事件不再触碰新弹窗。[行程入口](../src/frontend/saved-itineraries.js) 在控件被禁用前确定原入口，经[身份恢复](../src/frontend/account-recovery.js)传给登录框；取消先解锁再还焦，窄屏入口隐藏则回到“更多”。
- [新增回归断言](../src/frontend/tests/registration-check.html)：`& ./output/check.ps1 -Regression` 在[修复前](../.local/worktrees/sign-up/output/fix-red.log)命中“关闭与 Esc 必须同步取消待办并清密”，[修复后](../.local/worktrees/sign-up/output/fix-regression.log)注册、兼容与智能体页通过。旧收藏与保存两页仍分别停在“打开第二趟行程”“京津候选方案”，同[基线](../.local/worktrees/sign-up/output/base/check.log)，后续步骤未覆盖。
- `& ./output/review-probe.ps1`：[旧版](../.local/worktrees/sign-up/output/session-probe-final.log)立即重开时模拟保存 1 次，[修复后](../.local/worktrees/sign-up/output/fix-probe.log)等待关闭和立即重开均取消 1 次、保存 0 次；主页面从“我的行程”切换到收藏登录未再发出行程请求。此时序对照使用真实 Chrome 和模拟响应，不向业务表写行程。
- `& ./output/fix-check.ps1 -CLI`：[Chrome 159 真实操作](../.local/worktrees/sign-up/output/fix-browser.log)验证“我的行程”和“景点收藏夹”进入注册，Esc 后清密且焦点各归原位；375px 关闭回到“更多”。注册、显式登录、刷新、退出、重名及 CLI 短密码通过，测试账号清理完成。按 26 的八组选择器离线执行 Maven `test`，[32/32](../.local/worktrees/sign-up/output/fix-backend.log) 通过，含 MySQL 实库并发与隔离。
- 本轮为同 Session 开发复验，未独立批准或提交；未重跑全量后端，原 Pi 基线错误不变更结论。未测真机软键盘及其他浏览器。后续复核请同时检查原交接范围及新增的立即重开断言，不将“返回登录”与取消待办混同。

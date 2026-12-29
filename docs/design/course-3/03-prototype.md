# 03　原型与运行说明

## 3.1　从代码仓库启动本机原型

项目仓库 [github.com/lsgoblin/Railflow](https://github.com/lsgoblin/Railflow)。复验基准为本地 main 的 `2a3b296`。以下在含该提交的仓库根目录执行，使用 JDK 17、Maven 3.9+、MySQL 8 和 PowerShell 7。

### 1　构建演示包与准备数据

第 4.4 节有一项已知测试报错。以下命令仅生成本机演示包，跳过测试，不能用于判定验收通过。请另按第 4.4 节复验。

![图 8　从两个数据文件恢复本地铁路库的依赖关系](figures/08-restore.svg)

```powershell
git worktree add --detach .local/course3-run 2a3b296
Set-Location .local/course3-run
mvn -f src/backend/pom.xml package -DskipTests
```

新建专用空库，例如 railflow_mvp_dev，在当前进程安全注入 `DB_URL`（MySQL JDBC 地址）、`DB_USERNAME`、`DB_PASSWORD`。只授权该库，禁止指向生产库。将获授权的 `rail-geometry.ndjson.gz` 放到 `.local/data/data-v1.0.0/`。下载脚本可获取固定 GTFS 并核对摘要；补充包没有公开下载地址，克隆仓库不能替代这一步。

```powershell
./scripts/download-data.ps1
./scripts/import-data.ps1
./scripts/verify-data.ps1
```

导入依次执行建表迁移、整包导入和补轨。检查 `SCHEMA_READY`、迁移版本 7，以及校验结果 `VERIFIED`、11,806 趟和清单内容摘要。不要用空文件代替补充数据。没有补充包时可按第 4.4 节复验规则。

### 2　配置服务并启动

按第 3.2 节配置所需服务，在当前目录启动。访问 [127.0.0.1:8080](http://127.0.0.1:8080/)，在「登录」中选择「注册账号」。注册成功只预填账号，需输入密码登录。访客也可手动查询。

```powershell
$jar = 'src/backend/target/railflow-backend.jar'
java -jar $jar --spring.profiles.active=web --server.address=127.0.0.1
```

> GET /api/rail/context 应返回 dataset.version 为 gtfs-20261116-085531。该检查只验证本地数据。若远端缺少上述提交，须取得对应源码快照，不能用旧版主线复验 Pi。

## 3.2　运行条件、演示路径与替代验证

表 4　原型功能的外部依赖与使用限制

| 要验证的能力 | 需要的配置或数据 | 缺少时的边界 |
| --- | --- | --- |
| 按日查车 | 服务端设置 APIZERO_API_KEY，APIZERO_TRAIN_URL 固定为 https://v1.apizero.cn/api/train | 不能以历史车次代替当天结果。默认每日 20 次、每秒 5 次；一次规划可能发出多次请求。 |
| 底图与地点 | 在 src/frontend 中复制 config.example.js 为 config.local.js，填写 jsApiKey、securityCode 并限制域名；地点检索另用 AMAP_WEB_SERVICE_KEY。 | 浏览器底图与服务端地点检索分开授权。不要把服务端密钥写入页面。 |
| 旅行智能体 | 本机回环访问，服务端设置 DEEPSEEK_API_KEY，使用 deepseek-flash。 | Pi 不可用时改用手动查询。手动查车仍依赖铁路上游。 |
| 三维浏览 | 按 `src/frontend/README.md` 生成地形，设置 terrainSample 为 ./terrain-data/，启用 WebGL 2。 | 地形不随克隆下载，缺失时用普通地图核对。 |

### 单独配置旅行智能体

沿用已验证的 Node.js 24.10.0 和 @earendil-works/pi-coding-agent 1.6.1。将 RAILFLOW_PI_NODE 和 RAILFLOW_PI_CLI 分别设为 node.exe 和包内 dist/bundle/cli.js 的绝对路径。启动 Web 前执行以下命令。服务从 agent/v2 读取提示、技能和扩展，工作目录须在静态目录外。

```powershell
$env:RAILFLOW_AGENT_DIR = (Resolve-Path ./agent).Path
$env:RAILFLOW_PI_WORK = "$PWD/output/pi-work"
```

### 用同一趟旅行核对两个入口

**先问再查。** 输入“从北京到呼和浩特，在张家口住一晚”，检查缺日期时是否先补问。给出可查日期和席别后，核对续程是否为抵达张家口的次日。重开历史会话，确认没有自动保存正式行程。

**手动核对。** 在路线工作区设置相同条件，比较实际乘车站、日期与报价来源。切换候选时检查旧轨迹是否消失。采用完整方案后登录保存，从「我的行程」重开，检查原站对和车次。

> 没有铁路凭据或补轨包时，按第 4.4 节运行离线测试。数据库和模型配置详见固定版本的 src/backend/README.md。当前没有公开部署或共享账号。

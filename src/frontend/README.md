# RailFlow 前端（城市行程历史回放）

原生 HTML、CSS 和 ES Modules，与 Java 后端同源运行。主页使用固定版 GTFS 的全量城市与铁路车站目录。

完成[后端迁移](../backend/README.md)后，访客可在「登录」中选择「注册账号」，注册成功后输入密码登录，也可使用管理员预建账号。无需注册即可继续访客浏览。顶栏「保存行程」保存当前完整路线，移动端从「更多」进入。注册不会保存行程；若由保存入口进入，请检查账号并选择「登录并保存」。「我的行程」可打开、重命名和确认删除。结果待核对时先点「核对结果」。历史时刻不能代表实际开行或可售。

本地启动并激活固定数据后，访问 `/tests/saved-itineraries-check.html` 验证行程交互。该页面使用本机公开的铁路查询接口，账号与写入使用浏览器内的测试数据。`/tests/ai-turn-check.html` 另验 AI 只读候选与已应用方案的保存条件。

## 3D 地形

本地历史铁路接口和地形数据就绪后，打开 `tests/terrain-check.html?simulate` 自动模拟北京至张家口，日期固定为 2026-12-20。仅演示页自动启动，正常入口需手动开启行程浏览。

在普通地图点「3D」，窄屏入口位于路线页签旁。进入后只能浏览当前线路。绿色“起”和红色“终”表示行程两端，白色圆点表示途中停靠站。站名密集时自动避让。拖动平移，滚轮缩放，左右键旋转，上下键俯仰。触屏可双指捏合、旋转和上下滑动。按 R 或点顶部复位重新显示全程。点「行程浏览」沿可用区间以低机位跟随（视线低于水平线 8°），默认每秒 5 公里，可选 0.5、1、2 倍速。可暂停、继续或停止，换乘直接切换，缺段跳过。没有轨迹时显示全国概览。返回普通地图或按 Esc 继续规划。暂停绿色轨迹流光请先在普通地图操作。

### 本地数据准备

使用 Java 17、PowerShell 7 和支持并行请求的 curl，在工作树根目录依次运行以下命令。已有完整数据时无需重复下载。数据目录由 Git 忽略，正式对外分发需另行确认。

~~~powershell
./scripts/terrain-download.ps1
java -Xmx384m scripts/TerrainAtlas.java
~~~

脚本从 [Copernicus DEM](https://registry.opendata.aws/copernicus-dem/) 和 [ESA WorldCover](https://esa-worldcover.org/en/data-access) 的公开 S3 存储读取目录和 GeoTIFF 概览，在 .local/cache/national 缓存原始文件头部。对照 GLO-90 索引校验 GLO-30 陆地文件清单。生成文件位于 src/frontend/terrain-data/national。下载中断时重新执行脚本，生成失败时按错误中的分块名核查缓存。目录数量或 GeoTIFF 布局变化时先复核版本和许可。

在 config.local.js 导出对象中设置 `terrainSample: "./terrain-data/"`。应用使用 WebGL 2 和 DecompressionStream，通过同源静态目录按视野加载。每个 .bin 文件内部为 gzip 流，服务器按二进制文件原样提供，不对该文件额外标记 Content-Encoding。浏览器不向外部数据源发送行程。

- WGS84 范围为东经 72° 至 138°、北纬 3° 至 54°，包含周边区域。矩形为数据窗口，不表达行政边界。使用标准纬线约 40° 的等距圆柱投影，仅用于展示。
- 高程采用 Copernicus DEM GLO-30 2021 的约 450 行/度概览，高纬度从 300 列/度重采样。地表采用 ESA WorldCover 2021 v200 每 3° 区块 562 × 562 的分类概览。源产品的 30 m 和 10 m 分辨率不代表实际显示精度。
- 全国概览每度 25 点，长途视野每度 50 点，分区每度 150 或 450 点，按视野重采样为 450 × 450 网格，高程展示放大 5 倍。按行从西北向东南存放高程低字节、高字节和地类三个平面，高程为有符号米值。无陆地源文件的海区按零米绘制，索引中存在的文件缺失时构建失败。
- 官厅精细层可选，使用 terrain-data 下的 height.bin、land.jpg 和 roads.json。范围为东经 115.5° 至 116°、北纬 40.1° 至 40.6°。高程为自西北角每 1/900 度采样的 450 × 450 小端有符号 16 位米值，配 2000 × 2000 分类阴影图和 WGS84 道路折线数组。仅此区域叠加 2026-12-19 的 [OpenStreetMap 骨干道路](https://www.openstreetmap.org/copyright)。

可访问[分区校验](tests/terrain-data-check.html)核验高程和投影。连接本地铁路后端后使用[双模式检查](tests/terrain-check.html)，参数 mobile、outside、stay 分别用于窄屏、京津和带模拟景点及缺段的行程，from 和 to 可指定起终点城市。

### 全国高清近景

完成基础数据准备后，在工作树根目录按顺序执行。近景为可选的离线层，只在生成数据时访问公开数据源。首次下载约 4.8 GB，复用 .local/cache/national 下的索引和文件头。再次运行 ranges 只列出本地缺失或长度不符的区段。若 build 报某个区段解压失败，先检查对应缓存与源文件版本。

~~~powershell
java scripts/TerrainDetail.java ranges
if ($LASTEXITCODE) { throw "生成区段清单失败" }
if ((Get-Item .local/cache/terrain-near/ranges.txt).Length) {
    curl.exe --parallel --parallel-max 12 --silent --show-error --config .local/cache/terrain-near/ranges.txt
    if ($LASTEXITCODE) { throw "下载中断，请重新生成清单后续传" }
}
java -Xmx384m scripts/TerrainDetail.java build
if ($LASTEXITCODE) { throw "近景分块生成失败" }
java -Xmx384m scripts/TerrainDetail.java verify
~~~

- 视野网格跨度缩小至 145 km 以内时（启用视野地表分块时放宽至 190 km），加载对应的 1° 分块及边界相邻采样。任一近景文件不可用时，外围回退到每度 450 点的基础层，继续平移、缩放或复位即可重试。
- 每个 fine-经度-纬度.bin 以西南角整数度命名，内部为 gzip 流。前两个平面为 900 × 900 米制高程的低、高字节，最后一个平面为 1500 × 1500 的 WorldCover 分类。各平面从西北角向东、向南排列。高程源每度 900 行，北纬 50° 起横向每度 600 列，插值到统一列数。地表只对显示颜色插值。
- 近景仍以 450 × 450 网格绘制。镜头随放大缩小外围余量，高海拔近景以镜头中心地面为高度参照，轨迹和山体共用参照。官厅保留精细纹理与道路。
- 访问[分块与回退检查](tests/terrain-detail-check.html)验证四片交界、缓存、回退、恢复、取消与全国边缘。完整分区检查需要基础层、近景层和官厅数据。

## 铁路图册桌面工作区

在停留或终点点「找景点」，有实际到达站时按站点周边查询。编号图钉可预览详情，确认加入后显示勾选。路线和 AI 助手共用清单，可以追问「第二个附近呢」「换一批」「看看我的旅行计划」。景点只保留在当前页面，保存铁路行程不会保存景点。铁路条件待补或轨迹不完整时，可按草稿中的城市浏览，确认铁路方案后再加入。

浏览器打开 [停留清单检查](tests/attractions-check.html) 和 [AI 回合检查](tests/ai-turn-check.html) 可使用固定响应验证地图、清单、混合请求及失败恢复。实际查询依赖后端高德配置与 AI 服务。

顶栏搜索城市、车站或地点。添加两个城市后自动匹配行程，点击「编辑行程」调整条件，点击「切换或比较方案」查看备选。展开沿途停站可在时间轴与地图之间选站。预览期间无法保存，退出预览可回到原行程。路线和 AI 助手共用摘要，底部历史参考日可展开核对来源。

使用本机历史数据打开 [桌面检查](tests/atlas-check.html)，页面会查询京津车次，用离线投影检查选站和视野，并插入测试消息检查长对话布局。浏览器可用宽度达到 1400 时检查 1440 × 900，否则检查 1280 × 720。通过后结果写入 output 元素，失败直接显示原因。附加 `?route` 可查看时间轴。移动端未纳入本次验收。

## 本地运行

先按[后端说明](../backend/README.md)加载开发库环境并离线打包，然后从仓库根目录启动 Web profile。

```powershell
& 'C:\Program Files\Java\jdk-17\bin\java.exe' -jar `
  src/backend/target/railflow-backend.jar `
  --spring.profiles.active=web --server.port=8080
```

浏览器访问 [本地主页](http://127.0.0.1:8080/)。从其他工作目录启动时传入 `--railflow.frontend.dir`，指向 `src/frontend` 的绝对路径。普通 Web 启动使用已导入的开发库。

## 收藏夹

登录后打开个人中心的景点收藏夹，列表会逐条加载地点信息。重复打开、切换城市或翻页时，当前页面会复用该账号已加载的详情。确认加入行程仍会重新核验。刷新或切换账号后重新加载。访问 /tests/favorites-check.html 可用合成数据验证请求次数和账号隔离。

## 规划与地图

1. 点击高德底图上可匹配的城市或铁路站，即可按顺序加入同一行程。车站对应多个站码时，在列表中选定站码。底图放大后会显示更多可选标注，也可搜索城市、站名和站码。以站码加入会选中相应的到发站，可在节点中分别切回自动选站。
2. 可修改出发日期、参考自然日和最短换乘间隔。两个日期初值都来自数据包的默认参考日。最短换乘间隔选填，留空或清空时默认 30 分钟。
3. 添加、移除、重排城市或编辑站点、停留天数、日期、换乘间隔会自动请求规划。中间城市默认停留一天。较早请求的规划与几何响应无法覆盖较新行程。
4. 列表按行程顺序显示实际到发站、车次、北京时间、停留和系统换乘。无路线时保留输入及已匹配区间。地图绘制有源几何的乘车区间，轨迹缺失时保留车次和原因。

`/api/replay/cities`、`/api/replay/stations`、`/api/replay/locations` 和 `/api/replay/plans` 提供目录与规划。前端按规划给出的车次、参考服务日、站码与停站序号请求 `/api/rail/trips/{tripId}/geometry`。详情见[城市行程历史回放契约](../../docs/design/city-replay.md)。

输入关键词后可点击「搜索高德地点」查询普通地点。本地城市与铁路站联想独立运行。选择高德地点后可在地图上定位，并在详情里查找、选择和确认要加入行程的本地城市或铁路站。普通地点查询由同源 `/api/places` 提供，凭据配置见[后端运行说明](../backend/README.md#4-运行三个-profile)。

高德底图沿用 `config.example.js` 与受忽略的 `config.local.js`。同源部署将 `apiBase` 留空。高德视图复用底图自带标注，并绘制当前行程的点线。指定 `?map=offline` 可用等距投影和本地目录标记检查 GTFS 几何及地图点选。`?mapfail=1` 可验证底图重试。高德适配器将 WGS84 坐标转换一次，源几何保持 WGS84。

地图默认使用「铁路图册」配色。`config.local.js` 中 `amapMapStyleId` 留空时，对高德「远山黛」底图做本地调色。取得已发布的高德地图样式后，可填入其样式 ID 直接加载逐要素定制。色值与标注层级见[前端规范](../../docs/design/frontend-spec.md#611-铁路图册底图)。

打开 [地图同步测试](tests/map-sync-check.html) 可用模拟视图检查拖动、惯性、连续缩放、点击区域和离线绘制。已配置高德时，可打开[实图测试](tests/map-sync-check.html?live=1)，页面自动放大、缩小并变更中心，随后可手动拖动。顶部记录覆盖物与高德投影在事件回调中的最大像素偏差。测试折线只用于核对位置。

### 全国精细近场

使用已有 .local/cache/national 目录和支持 %header{content-range} 的 curl.exe，在主项目根目录执行。plan 仅读本地目录。build 访问公开数据源，范围包括数据窗口内的周边区域。按当前源目录预计下载约 69 GiB，运行片体积随地貌变化。保留原分区和高清近景。

~~~powershell
javac --release 17 -d .local/cache/native scripts/TerrainCorridor.java scripts/TerrainNation.java
java -cp .local/cache/native TerrainNation plan
java -Xmx768m -cp .local/cache/native TerrainNation build
~~~

每个源文件只读取全分辨率块所在字节范围，校验 HTTP 206、Content-Range 和长度。缓存写在 .local/cache/native，创建该目录下的 pause 文件可在区域间暂停，已排队下载可能继续。等进程退出后移走 pause 文件并重新执行 build。已下载的完整范围会复用，部分文件从 .part 末尾续传，.tail 是临时后缀。若解压报错请核对日志中的源文件，隔离损坏的缓存后重试。任务遇到低磁盘空间会退出。不要同时重建京张试点索引。

运行文件 native-经度格-纬度格.bin 采用 0.2° 西南角整数格号和 gzip。各片解压后 6796800 字节，高程为两块连续的 720 行低、高字节平面，北纬 50° 起每行 480 列，其余 720 列。地表 2400 × 2400，固定从字节偏移 1036800 开始。每个 1° 区域完成后原子替换 native.json，已有页面在下次近场加载时按一分钟间隔刷新。索引只列可用片，视野未完全覆盖时回退。使用 ?terrainPilot=off 关闭精细近场。[定点自由浏览](tests/terrain-native-view.html?lng=123.5&lat=50)可指定经纬度，追加 &base 对照原层。[高纬及跨界检查](tests/terrain-native-check.html)需要东经 123°、北纬 49° 和 50° 以及东经 121°、北纬 31° 的区域。

### 视野地表与播放缓冲

- 复用原始 0.2° 分块，不迁移本机数据。每公里至少 10 像素时，优先选取旋转后的可见区域，再按当前速度沿本段逐秒预取未来 5 秒，最多 32 片。起播与换乘先准备后移动，停止可取消；可选精细资源有 4 秒等待预算，不含基础层、计算与 GPU 上传。中心仍保留 10 km 精细网格，外围增强的是地表纹理和地形明暗，不是整屏 10 米高程。
- 每片生成 768 × 768 纹理（约 22 × 29 米/像素），边缘按相邻片覆盖情况过渡。GPU 纹理数组 32 层、5 级 mipmap，理论约 96 MiB，另有原渲染资源及传输缓冲；48 MiB 是解压缓存上限，不是总内存上限。缺片回退，`?terrainPilot=off` 可关闭精细层。
- [窗口回归](tests/terrain-window-check.html)使用本地数据与固定两段轨迹检查旋转、预取、复用、变速、停止和跨段；[行程首帧](tests/terrain-jz.html?still)用于同视角核对前景地块和水岸。

### 地形性能复测

同源启动前端、铁路接口和地形目录后打开[京张性能测试](tests/terrain-jz.html?perf)。页面自动往返拖动各 600 CSS 像素，再播放 5.5 秒，结果写入控制台和 output。追加 &speed=0.5 或 &speed=2 切换倍速。固定窗口、DPR 和渲染器，分开测量新浏览器配置和同页缓存。仅测试页启用采样。

- first 从导航到首个 WebGL clear。response 从合成输入到下一次提交开始。settle 从最后输入到上传后的首次绘制。均以毫秒计，不含屏幕显示延迟。
- play 和 frames 的数组依次为间隔数、中位数、P95、最大值和超过 100 ms 的次数。往返 frames 含停手等待补图的空闲间隔。playStart 单列播放起点等待。bytes 含 RGB 纹理、高度数组及分块上传量（pageBytes），不含页表、mipmap 或驱动开销。
- timings 中 fetch 到响应头，unpack 含流式读取与解压。hit、miss 看首项计数，cacheBytes 看第四项峰值。heap 是页面 JS 堆采样，不含 Worker 和显存。
- [生命周期检查](tests/terrain-jz.html?life)覆盖连续滚轮、复位、上下文丢失重试、模拟后台恢复和十次关闭再进入。Chromium 测试进程可选 --js-flags=--expose-gc 配合 --enable-precise-memory-info 观察回收后页面堆。

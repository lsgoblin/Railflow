# RailFlow 前端（城市行程历史回放）

原生 HTML、CSS 和 ES Modules，与 Java 后端同源运行。主页使用固定版 GTFS 的全量城市与铁路车站目录。

账号行程需先完成[后端迁移和账号预建](../backend/README.md)。顶栏「保存行程」直接保存当前完整路线，移动端从「更多」进入。「我的行程」可打开、重命名和确认删除。结果待核对时先点「核对结果」。历史时刻不能代表实际开行或可售。

本地启动并激活固定数据后，访问 `/tests/saved-itineraries-check.html` 验证行程交互。该页面使用本机公开的铁路查询接口，账号与写入使用浏览器内的测试数据。`/tests/ai-turn-check.html` 另验 AI 只读候选与已应用方案的保存条件。

## 本地运行

先按[后端说明](../backend/README.md)加载开发库环境并离线打包，然后从仓库根目录启动 Web profile。

```powershell
& 'C:\Program Files\Java\jdk-17\bin\java.exe' -jar `
  src/backend/target/railflow-backend.jar `
  --spring.profiles.active=web --server.port=8080
```

浏览器访问 [本地主页](http://127.0.0.1:8080/)。从其他工作目录启动时传入 `--railflow.frontend.dir`，指向 `src/frontend` 的绝对路径。普通 Web 启动使用已导入的开发库。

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

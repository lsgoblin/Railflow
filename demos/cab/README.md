# 丰沙线 · 永定河谷

独立浏览器驾驶演示。Windows 双击 [run.cmd](run.cmd)，或在 RailFlow 根目录执行 `java demos/cab/Serve.java`，保持窗口开启，用支持 WebGL 2 和 DecompressionStream 的桌面浏览器打开 [驾驶室](http://127.0.0.1:18766/)。按 Ctrl+C 停止。若默认端口占用，命令末尾可追加其他端口。仅监听本机。需要 JDK 17 或更高版本。

- W / ↑ 增加牵引，S / ↓ 增加制动，各五挡。切换时先解除原指令，从一挡起。空格回零惰行。也可长按屏幕下方的按钮。
- P 暂停或继续，R 重置，F 全屏。操作菜单提供桥隧等位置的静止起步，声音默认关闭。到达演示区间终点停止，不计分。
- [回归页](http://127.0.0.1:18766/check.html)检查轨迹连续性、驾驶模型、首尾与洞口帧 WebGL 错误以及第二座桥上 50 帧绘制节奏。页面需在前台。该短测不含仪表和操作开销，不代表显示器实际呈现帧率。
- [需求和边界](../../docs/design/cab-demo.md) · [美术素材与生成提示](art.md)

## 数据与复现

程序读取本机 `src/frontend/terrain-data/national/native-{578,579}-{199,200}.bin` 共四块。沿用 [RailFlow 地形库](../../src/frontend/README.md) 的 Copernicus DEM GLO-30 高程平面。地形分片不随 Git 分发，缺失时页面提示失败。场景中的地表材质与植被由演示程序布置，未使用文件中的地类平面。Contains modified Copernicus DEM data. [来源与许可](https://registry.opendata.aws/copernicus-dem/)。

[fengsha.json](fengsha.json) 是独立的 OSM 派生数据文件，© [OpenStreetMap contributors](https://www.openstreetmap.org/copyright)，按 [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/) 提供。2026-12-29 在 [Overpass](https://overpass-api.de/api/interpreter) 获取 WGS84 ways，铁路查询为 `[out:json][timeout:25];way[railway=rail](39.95,115.75,40.08,116.03);out geom;`。按文件中 ways 顺序取同 ID 同方向节点，核对相邻首尾和供电标签。河道取 243770192 与 629831005，裁至 115.78–115.92°E、39.99–40.08°N。重取当前数据可能变化，基线采用随附快照。

模拟里程使用局部米制平面，原点 115.85°E、40.03°N，每经纬度分别用 85370、111035 米。按原折线长度建立里程，以共享切向量的三次 Hermite 曲线平滑前视。22 段合计约 6379 米，不作为运营里程。DEM 仅供表现山体。为避免轨道攀爬山体，按沿线明线高程趋势取起高 268 米、上坡 7.5‰ 的近似纵断面，并局部让出路基与洞内净空。末端视野中的短距离延伸为切线外推，车辆不会越过最后一个节点。

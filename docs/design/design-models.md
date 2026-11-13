# 设计模型

本文档用 UML 类图、状态图与顺序图刻画 RailFlow 的领域结构与关键用例实现。模型与 [requirements.md](requirements.md) 的业务规则一一对应，规则编号在图中以 R1–R10 标注。

## 1. 领域模型（类图）

```mermaid
classDiagram
    class Account {
        +Long id
        +String email
        +String passwordHash
        +Role role
    }
    class Passenger {
        +Long id
        +Long accountId
        +String name
        +String idCardMasked
    }
    class Train {
        +Long id
        +String code
        +String fromStation
        +String toStation
        +LocalTime departTime
        +LocalTime arriveTime
        +BigDecimal price
    }
    class TrainRun {
        +Long id
        +Long trainId
        +LocalDate runDate
        +boolean salesOpen
    }
    class SeatInventory {
        +Long runId
        +int capacity
        +int lockedSeats
        +int confirmedSeats
        +available() int
    }
    class Order {
        +Long id
        +Long accountId
        +Long runId
        +Long passengerId
        +OrderStatus status
        +LocalDateTime expireAt
        +BigDecimal price
        +BigDecimal refundFee
        +int version
    }
    class OperationLog {
        +Long id
        +Long orderId
        +String actor
        +String action
        +String fromStatus
        +String toStatus
        +String reason
        +LocalDateTime at
    }

    Account "1" --> "*" Passenger : 拥有
    Account "1" --> "*" Order : 下单
    Train "1" --> "*" TrainRun : 按日开行
    TrainRun "1" --> "1" SeatInventory : 对应
    Order "*" --> "1" TrainRun : 引用
    Order "*" --> "1" Passenger : 引用
    Order "1" --> "*" OperationLog : 产生
```

设计要点：

- **订单持快照**（R9）：Order 冗余存储下单时刻的出发/到达站、发车时间、乘车人姓名与票价，后续车次或档案变更不影响已有订单（车次产生订单后只允许切换销售开关）。
- **一对多关系**（R1）：每笔订单恰对应一个账户、一个日期车次（TrainRun）、一名成人乘车人、一个席位、一种席别全程票。
- **库存不变式**（R5）：`capacity = available + lockedSeats + confirmedSeats`，任何时刻余票≥0，由 ADR-003 的原子 UPDATE 保证。
- **防重复下单**（R2）：同账户 + 同乘车人 + 同车次组合存在 PENDING/CONFIRMED 订单时，下单请求在服务层前置校验拒绝。

## 2. 订单状态机

状态机即 [architecture.md](architecture.md) §2 中的图；此处补充**迁移条件**与规则映射：

| 迁移 | 触发 | 前置条件（条件 UPDATE 的 WHERE 子句） | 规则 |
| --- | --- | --- | --- |
| → PENDING | 下单锁座 | 库存原子扣减成功；无重复活跃订单 | R2、R3、R5 |
| PENDING→CONFIRMED | 模拟支付成功 | status=PENDING 且 now < expireAt | R4 |
| PENDING→CANCELLED | 用户取消 | status=PENDING | R6 |
| PENDING→EXPIRED | 超时扫描/惰性失效 | status=PENDING 且 expireAt ≤ now | R3、R6 |
| CONFIRMED→REFUNDED | 模拟退款成功 | status=CONFIRMED 且 距发车 > 30 分钟 | R7 |
| （不变） | 支付失败/退款失败 | 条件不满足时状态保持，席位不变 | R6、R8 |

所有迁移同时写 OperationLog（R10：时间、操作者、状态变化、原因），重复请求因前置条件已不满足而天然幂等。

## 3. 关键用例实现（顺序图）

### 3.1 下单锁座（含多人争抢最后一张票）

```mermaid
sequenceDiagram
    actor U as 用户
    participant FE as 前端
    participant API as OrderController
    participant Svc as OrderService
    participant DB as MySQL

    U->>FE: 确认车次与乘车人
    FE->>API: POST /api/orders {runId, passengerId}
    API->>Svc: 下单（会话用户）
    Svc->>DB: 查活跃订单（重复校验 R2）
    alt 已存在同类活跃订单
        Svc-->>FE: 409 重复预订
    else 无重复
        Svc->>DB: UPDATE seat_inventory SET locked+1<br/>WHERE run_id=? AND 余票>0
        alt 影响行数 = 0（无余票，含并发争抢失败方）
            Svc-->>FE: 409 无余票
        else 影响行数 = 1
            Svc->>DB: INSERT order(PENDING, expireAt=min(下单+10min, 发车))
            Svc->>DB: INSERT operation_log
            Note over Svc,DB: 同一事务提交
            Svc-->>FE: 201 订单详情
        end
    end
```

### 3.2 模拟支付 + 超时兜底

```mermaid
sequenceDiagram
    actor U as 用户
    participant FE as 前端
    participant Svc as PaymentService / OrderTimeoutJob
    participant DB as MySQL

    U->>FE: 点击确认支付
    FE->>Svc: POST /api/orders/{id}/pay
    Svc->>DB: UPDATE orders SET status=CONFIRMED<br/>WHERE id=? AND status=PENDING AND expire_at>now
    alt 影响行数 = 0（已过期/已取消/重复支付）
        Svc-->>FE: 409 不允许支付（R4、R8）
    else 影响行数 = 1
        Svc->>DB: UPDATE seat_inventory<br/>SET locked-1, confirmed+1
        Svc->>DB: INSERT operation_log
        Svc-->>FE: 支付成功
    end
    note over Svc: 模拟支付失败（Alt+点击）→ 不改任何状态，可原期限内重试
    ---
    loop 每 30 秒 @Scheduled
        Svc->>DB: UPDATE orders SET status=EXPIRED<br/>WHERE status=PENDING AND expire_at<=now
        Svc->>DB: UPDATE seat_inventory<br/>SET locked-1（对应行，幂等释放 R6）
        Svc->>DB: INSERT operation_log(timeout)
    end
```

### 3.3 一句话查票（AI 只预填，不越权）

```mermaid
sequenceDiagram
    actor U as 用户
    participant FE as 前端
    participant AI as AiQueryService
    participant LLM as 外部 LLM API
    participant Qry as TrainQueryService

    U->>FE: 输入"明天下午去杭州"
    FE->>AI: POST /api/ai/parse {text}
    AI->>LLM: 结构化抽取 from/to/date（带站点字典与日期上下文）
    alt LLM 超时或返回不合法
        AI-->>FE: 422 解析失败
        FE-->>U: toast"没听懂，请手动填写"，聚焦表单
    else 通过 Schema 校验 + 站名白名单
        AI-->>FE: {fromStation, toStation, date}
        FE-->>U: 三个框自动填好（高亮 1.5s，可修改）
        U->>FE: 确认查询（可先修改）
        FE->>Qry: GET /api/trains?from&to&date
        Qry-->>FE: 车次列表
    end
    note over AI,LLM: 日期以服务端时间解析（R4），票价/余票始终以数据库为准
```

## 4. 用例—组件映射

| Part I 用例 | 参与组件 | 规则落点 |
| --- | --- | --- |
| 账户访问 | AuthController / AuthService / BCrypt | R10 角色 |
| 乘车人管理 | PassengerController / PassengerService | R9 快照、R10 属主 |
| 车次查询 | TrainController / TrainQueryService | R3 查询不占库存 |
| 一句话查票（新增） | AiQueryController / AiQueryService + LLM | AI 边界（architecture §7） |
| 下单锁座 | OrderController / OrderService / InventoryService | R2、R3、R5 |
| 模拟支付 | PaymentController / PaymentService | R4、R6、R8 |
| 订单查询 | OrderController / OrderService | R10 属主 |
| 取消与超时 | OrderService / OrderTimeoutJob | R3、R6 |
| 模拟退票 | RefundService | R7、R8 |
| 车次管理 | AdminController / AdminService | R9 不可变更限制 |
| 操作记录 | AuditLogController / AuditLogService（只读） | R10 只读 |

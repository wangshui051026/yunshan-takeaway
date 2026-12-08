# 云膳外卖 · 接口清单（W1 三端闭环）

- Base URL：`http://localhost:8080`（经 Nginx 时用 `http://localhost/api/...`）
- 鉴权：除登录类接口外，一律 `Authorization: Bearer <token>`
- 响应：统一 `{code, msg, data, timestamp}`；`code=200` 成功，401 未登录/串端，600 业务拒绝

## 一、顾客端 `/api/user`

| 方法 | 路径 | 说明 | 鉴权 |
|---|---|---|---|
| GET | `/api/user/auth/sms-code?phone=` | 取验证码（本地模拟，固定 1234） | 否 |
| POST | `/api/user/auth/login` | 手机号 + 验证码登录，首次自动注册 | 否 |
| GET | `/api/user/dish/menu` | 菜单：分类 + 在售菜品与套餐（评分 + `hasFlavor` + 套餐 `dishKinds`） | 是 |
| GET | `/api/user/dish/{id}` | 单个菜品详情（评分 + `flavors` 口味分组） | 是 |
| GET | `/api/user/dish/{id}/reviews` | 菜品评价：均分、分布、评论列表 | 是 |
| GET | `/api/user/dish/shop-location` | 门店位置（模拟） | 是 |
| GET | `/api/user/setmeal/{id}` | 套餐详情（内含清单 + 单品合计 + 省多少） | 是 |
| POST | `/api/user/cart/add` | 加购物车 | 是 |
| GET | `/api/user/cart/list` | 购物车（含合计） | 是 |
| POST | `/api/user/cart/number` | 改某行数量（`{cartId,number}`，≤0 即删） | 是 |
| DELETE | `/api/user/cart/{id}` | 删一条 | 是 |
| DELETE | `/api/user/cart/clear` | 清空 | 是 |
| GET | `/api/user/address/list` | 我的收货地址（默认排最前） | 是 |
| POST | `/api/user/address` | 新增地址（第一条自动设默认） | 是 |
| PUT | `/api/user/address/{id}` | 编辑地址 | 是 |
| DELETE | `/api/user/address/{id}` | 删除地址（删默认会自动补位） | 是 |
| POST | `/api/user/address/{id}/default` | 设为默认 | 是 |
| GET | `/api/user/address/default` | 结算要用的那个地址 | 是 |
| POST | `/api/user/order/submit` | 提交订单（不传 addressBookId 用默认地址） | 是 |
| POST | `/api/user/order/{id}/pay` | 模拟支付 | 是 |
| POST | `/api/user/order/{id}/cancel` | 顾客取消（1→6） | 是 |
| POST | `/api/user/order/{id}/review` | 提交整单评价（仅限已完成订单） | 是 |
| GET | `/api/user/order/list?status=&cursor=&size=` | 我的订单（**游标分页**；status 支持 `3,4` 多状态） | 是 |
| GET | `/api/user/order/{id}` | 订单详情（含明细 + `reviewable` / `reviewed`） | 是 |

## 二、商家端 `/api/shop`

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/shop/auth/login` | 商家登录（username/password，无需 token） |
| GET | `/api/shop/order/list?status=&cursor=&size=` | 订单列表（**游标分页**，size 默认 50） |
| GET | `/api/shop/order/{id}` | 订单详情 |
| POST | `/api/shop/order/{id}/accept` | 接单 `2→3` |
| POST | `/api/shop/order/{id}/reject?reason=` | 拒单退款 `2→7` |
| POST | `/api/shop/order/{id}/deliver` | 派送 `3→4` |
| POST | `/api/shop/order/{id}/complete` | 完成 `4→5` |
| POST | `/api/shop/order/{id}/refund?reason=` | 商家主动退款 `2/3/4→7`（拒单是它在 2 态的特例） |
| GET | `/api/shop/dish/list?keyword=&categoryId=` | 菜品列表（带分类名 / 口味 / 销量 / 在途单数） |
| GET | `/api/shop/dish/{id}` | 菜品详情 |
| POST | `/api/shop/dish` | 新增菜品（口味全量替换） |
| PUT | `/api/shop/dish/{id}` | 编辑菜品（`flavors` 不传则不动） |
| POST | `/api/shop/dish/{id}/status?value=` | 上下架 `1/0` |
| DELETE | `/api/shop/dish/{id}` | 删除菜品（有在途订单拒绝，删完清购物车） |
| GET | `/api/shop/category/list?type=1` | 分类列表（带菜品数） |
| POST | `/api/shop/category?type=1` | 新增分类（同类型不许重名） |
| PUT | `/api/shop/category/{id}` | 编辑分类 |
| DELETE | `/api/shop/category/{id}` | 删除分类（分类下有菜拒绝） |
| GET | `/api/shop/setmeal/list?keyword=&categoryId=` | 套餐列表（带内含件数 / 单品合计 / 优惠额 / 销量 / 在途） |
| GET | `/api/shop/setmeal/{id}` | 套餐详情 |
| POST | `/api/shop/setmeal` | 新增套餐（内含菜品全量提交，至少一道） |
| PUT | `/api/shop/setmeal/{id}` | 编辑套餐（内含菜品全量替换） |
| POST | `/api/shop/setmeal/{id}/status?value=` | 上下架 `1/0` |
| DELETE | `/api/shop/setmeal/{id}` | 删除套餐（有在途订单拒绝，删完清购物车） |
| POST | `/api/shop/upload` | 上传菜品图（multipart，`file` 字段，≤5MB） |
| GET | `/api/shop/stats/overview?days=14` | 经营统计：今日概况 + 趋势 + 菜品排行 + 分类占比 |

## 三、后台端 `/api/admin`

| 方法 | 路径 | 说明 | 需令牌 |
|---|---|---|---|
| POST | `/api/admin/auth/login` | 管理员登录（`{username,password}`，返回 role） | 否 |
| GET | `/api/admin/overview` | 运营总览：4 个 KPI + 7 态分布 + 近 7 日趋势 + 热销 Top5 | 是 |
| GET | `/api/admin/order/list?status=&keyword=&page=&size=` | 全量订单（分页 + 状态/关键字筛选 + 7 态分布） | 是 |
| GET | `/api/admin/order/{id}` | 订单详情（含中文状态与明细） | 是 |
| GET | `/api/admin/dish/list?keyword=&categoryId=` | 菜品审核：全店菜品（含分类名/口味/销量） | 是 |
| GET | `/api/admin/dish/categories` | 分类选项（后台令牌打不了 `/api/shop/**`，所以单独给） | 是 |
| GET | `/api/admin/setmeal/list?keyword=&categoryId=` | 套餐审核：全店套餐（含单品合计/优惠额/销量），**只读** | 是 |
| GET | `/api/admin/setmeal/categories` | 套餐分类选项（type=2） | 是 |
| GET | `/api/admin/account/list` | 账号列表（**仅超管**，永不返回密码字段） | 是 |
| POST | `/api/admin/account` | 新增账号（登录名唯一、密码 ≥6 位） | 是 |
| PUT | `/api/admin/account/{id}` | 编辑资料（不含密码） | 是 |
| POST | `/api/admin/account/{id}/status?value=` | 启用 / 停用（不能停用自己） | 是 |
| POST | `/api/admin/account/{id}/password` | 重置密码（独立接口） | 是 |
| DELETE | `/api/admin/account/{id}` | 删除账号（逻辑删除，不能删自己） | 是 |
| GET | `/api/admin/log/list?module=&keyword=&source=&page=&size=` | 操作日志分页（模块 / 关键字 / **来源**筛选） | 是 |
| GET | `/api/admin/log/modules` | 模块选项（后端给，避免前端写死漏改） | 是 |
| GET | `/api/admin/log/sources` | 来源选项：全部 / `admin` 后台 / `shop` 商家（W6） | 是 |
| GET | `/api/admin/log/summary` | 近 24 小时日志条数 | 是 |

> 总览是只读聚合，全部取自既有 16 张表；服务端缓存 10 秒，避免看板轮询压库。
> 成交额口径：只统计 `status IN (2,3,4,5)`，待付款与已取消不计入。

## 四、curl 全链路示例（可直接粘贴）

```bash
API=http://127.0.0.1:8080

# 1. 顾客登录（验证码固定 1234）
UT=$(curl -s -X POST $API/api/user/auth/login -H "Content-Type: application/json" \
  -d '{"phone":"13800138000","code":"1234"}' | python -c "import sys,json;print(json.load(sys.stdin)['data']['token'])")

# 2. 看菜单
curl -s $API/api/user/dish/menu -H "Authorization: Bearer $UT"

# 3. 加购物车（宫保鸡丁 x2）
curl -s -X POST $API/api/user/cart/add -H "Authorization: Bearer $UT" \
  -H "Content-Type: application/json" -d '{"dishId":1,"number":2}'

# 4. 下单（amount 可传，只作篡改检测；真实金额后端重算）
curl -s -X POST $API/api/user/order/submit -H "Authorization: Bearer $UT" \
  -H "Content-Type: application/json" \
  -d '{"addressBookId":1,"items":[{"dishId":1,"number":2}],"amount":56.00,
       "idempotencyKey":"demo-001","clearCart":true}'

# 5. 支付
curl -s -X POST $API/api/user/order/1/pay -H "Authorization: Bearer $UT" \
  -H "Content-Type: application/json" -d '{"payMethod":1}'

# 6. 商家登录 + 接单/派送/完成
ST=$(curl -s -X POST $API/api/shop/auth/login -H "Content-Type: application/json" \
  -d '{"username":"shop01","password":"123456"}' | python -c "import sys,json;print(json.load(sys.stdin)['data']['token'])")
curl -s -X POST $API/api/shop/order/1/accept   -H "Authorization: Bearer $ST"
curl -s -X POST $API/api/shop/order/1/deliver  -H "Authorization: Bearer $ST"
curl -s -X POST $API/api/shop/order/1/complete -H "Authorization: Bearer $ST"
```

## 五、口味（规格）规则

菜品可有多个口味分组（`dish_flavor`：辣度 / 忌口 / 主食选择），分组值存 JSON 数组。

**详情接口** `GET /api/user/dish/{id}` 返回：

```json
"flavors": [
  { "name": "辣度", "values": ["微辣","中辣","重辣"], "required": true },
  { "name": "忌口", "values": ["不要香菜","不要葱","免蒜"], "required": false }
]
```

**菜单接口** 只返回 `hasFlavor: true/false`（列表不需要分组，省流量）。

**传值格式**：纯值拼接，分隔符 `、`，例如 `微辣、不要葱`（入库到 `shopping_cart.flavor` / `order_detail.flavor`，厨房小票直接可读）。

**服务端校验（`FlavorService`）**：

| 情况 | 结果 |
|---|---|
| 值不在该菜可选范围内 | 400 `口味「变态辣」不可选，请刷新页面后重试` |
| 同一分组选了多个 | 400 `「辣度」只能选一项，当前选了「微辣」和「中辣」` |
| 不传口味 | 放行（口味是偏好，不是交易规则） |
| 下单时非法 | 400 `「水煮肉片」口味「变态辣」…`（带菜名，前端可直接提示） |

> `required` 只下发给界面：详情页据此拦"必选未选"，并把菜单上的「＋」换成「选规格」。
> 服务端不做强制，避免历史购物车与环境调用被一个 UI 细节卡死。

## 六、取消规则

| 当前状态 | 顾客能否取消 | 说明 |
|---|---|---|
| 1 待付款 | 能（→6 已取消） | 写 `cancel_reason = 顾客主动取消` |
| 2 待接单及之后 | 不能 | 已支付，退钱要落 `payment_record` 并反向结算，走商家侧 2→7 退款 |
| 6 / 7 / 5 | 不能 | 终态 |

取消与"超时自动取消"抢同一行，都走 CAS `WHERE id=? AND status=1`，只有一方能成功；
抢输的一方收到「订单状态已变化，请刷新后重试」。

## 七、地址规则

- **默认地址唯一**：新增/编辑/删除/设默认后都会兜底（`ensureDefault`），保证有且只有一条默认；
  删掉默认地址时把剩下最新的一条顶上来，结算页不会取不到地址。
- **第一条自动成默认**：用户不传 `isDefault` 也一样，避免"加了地址却下不了单"。
- **上限 20 条**：挡住批量刷接口。
- **字段校验**：联系人 / 手机号（`^1[3-9]\d{9}$`）/ 详细地址必填，省市区可空（演示数据有只写一句的）。
- **归属校验**：改 / 删 / 设默认都校验 `user_id`，越权返 403 且无副作用。
- 校验错误只回中文提示（不带英文字段名），例如「手机号格式不正确」。

## 八、来单推送（WebSocket）

```
ws://<host>/ws/shop?token=<商家令牌>
```

- 握手时按 **shop 受众**校验令牌：用户令牌、后台令牌、伪造令牌一律以 `4001` 关闭，收不到任何帧。
- 令牌走 query 是因为浏览器无法给 WebSocket 设置 header。**代价是令牌可能进访问日志**，
  本地演示可接受；上线应改成"连上后第一帧发令牌"或短期一次性 ticket。
- 连上先收到 `{"type":"connected","shopId":1,"online":1}`；之后每笔**支付成功**的订单推一条。
- 心跳：客户端每 25s 发文本 `ping`，服务端回 `pong`（nginx 默认 60s 空闲断连）。
- 推送时机在**事务提交之后**（`TransactionSynchronization#afterCommit`），回滚的订单不会误推。
- 推送失败只记日志，绝不影响支付结果。

new-order 帧：

```json
{ "type":"new-order", "orderId":6, "number":"YS202611271249269087", "amount":4.00,
  "consignee":"李小雨", "address":"广东省深圳市…", "remark":null, "status":2,
  "orderTime":"2026-11-27T12:49:26", "online":1 }
```

商家端行为：收到即提示 + 刷列表 + 控制带闪一下；**长连接在线时不再轮询**，
断开才回落到 10 秒轮询（指数退避重连，1s→2s→4s→8s→15s 封顶）。

## 九、菜品与统计规则（W3）

**菜品管理**

- 上下架与删除是两件事：停售只改 `status=0`，顾客菜单立刻看不到，历史订单/评价全留着；
  删除是逻辑删除，**有进行中订单（1/2/3/4）的菜直接拒删**，并提示去改停售。
- 删除菜品会顺手清掉所有用户购物车里的这一行 —— 否则那行数据永远下不了单，是纯脏数据。
- 口味保存是**全量替换**：传 `flavors: []` 等于清空；不传这个字段视为「不改口味」。
- 分类删除只有一条硬规则：分类下还有菜就不许删（不做级联删菜，一次误点整段菜单消失）。

**图片上传**

- 白名单扩展名（jpg/jpeg/png/webp）+ `image/*` content-type + 5MB 上限；
- 文件名重新生成 UUID，**绝不使用客户端文件名**（路径穿越入口）；
- 按 `uploads/dish/yyyyMM/` 分目录，`/images/**` 由后端静态映射提供。

**经营统计口径**

- 营业额只统计 `status IN (2,3,4,5)`：待付款、已取消、**已退款都不算**。这条错了商家对账永远差一截。
- 趋势按天补齐（没单的那天给 0），不做压缩，否则柱子会被拉宽、误读成那天卖得多。
- `/api/shop/stats/*` 不加缓存：商家主动点开才看，加缓存反而看到旧数字。

## 十、账号与操作日志（W4）

**账号权限**

- `/api/admin/account/**` **整组只给超级管理员（role=1）**：前端隐藏菜单只是「看不见」，
  权限判定必须在服务端再做一次，否则拿运营令牌直接打接口照样能改。
- 三条防呆规则，都是「别把最后一个管理员锁在门外」：
  不能停用自己、不能给自己降级、不能删自己；另外停用/删除别的超管时会检查「是否还剩一个启用的超管」。
- 改资料与改密码是两个接口：混在一个表单里容易出现「改个手机号顺手把密码清了」。
- 返回体里**永远没有 password 字段**（连密文都不给），列表接口有测试锁着。

**操作日志**

- **后台与商家共用一张表**（W6 起）。`source` 列区分来源：`admin` / `shop`。
  这是必须的：后台 `admin.id=1` 是「系统管理员」，商家 `employee.id=1` 是「张店长」，
  同一个 #1 不标来源就是猜谜。老数据默认 `admin`，重建库后自动兼容。
- **商家侧用 AOP 切面统一拦截**（`ShopAuditAspect`），拦 `com.yunshan.shop.controller` 下的
  POST/PUT/DELETE。新增写接口自动进日志，不用记得手写一行 log。
  - 登录接口（`POST /api/shop/auth/login`）除外：那时还没有 employee 身份。
  - `GET` 不记：只读查询不该污染审计日志。
  - 业务失败也记（`result=0`）—— 审计要能回答「谁试过做什么，失败了」。
  - `module` 取 URL 路径段（dish / setmeal / order / category），不做中文映射表。
- 写入时**参数脱敏**：字段名含 password / pwd / token 的一律替换为 `***`，其余截断 500 字。
- **写日志绝不影响业务**：任何异常都被吞掉只打 warn。日志把登录搞挂是最荒谬的故障。
  切面里还加了一层兜底 try-catch。
- 姓名存快照：账号改名或员工离职删除后，历史日志仍能读出「当时是谁」，
  并且按 `source` 去对应的表取名字（查错表会得到另一个人）。
- **关键字搜索包含 `params`**（W6）：审计时最常搜的是「我改了哪道菜」，而菜名只在参数里。
- 耗时来自 `RequestTimingInterceptor` 记录的请求开始时间，代表业务处理时间（登录 70~150ms 主要是 BCrypt）。
- 日志**只读**：不提供删除与编辑接口。

## 十一、后台订单监控（W4）

- **只读**：只提供 `GET`。后台不提供「代商家退款」——退款要同时动订单、流水、厨房与骑手，
  后台多一个入口就多一条绕过状态机的路径；真出问题应该走「联系商家处理」。
- 排序按 `order_time DESC, id DESC`，不是按 id：补录或迁移过来的历史单 id 与时间不一致，
  按 id 排会看起来乱序。
- `statusCounts` 固定输出 7 项、缺项补 0，且**不受筛选影响**（分布条反映全局，不是当前页）。
- 关键字同时匹配单号 / 收货人 / 手机号。

## 十二、后台菜品审核（W4）

- **只读**，而且真的没有写接口（没有 `POST /api/admin/dish`，测试断言 405/404）。
  菜品的写权限归商家端独占（N-D04）——后台一旦能改价，商家就会怀疑自己的菜单为什么自己变了。
- 用途是「发现问题」：停售了却还在卖、价格明显异常、某道菜一直没人点。
- 分类选项单独走 `/api/admin/dish/categories`：三端受众隔离，后台令牌打 `/api/shop/**` 一律 401。

## 十三、套餐管理（W5-A）

**为什么套餐要单开一套接口，而不是给菜品加个 type**

菜品和套餐的入参形状不同：菜品有口味分组、有 sort；套餐有内含菜品清单、没有口味、也没有 sort 列。
塞进一个 DTO 会得到一堆互斥的可空字段，service 里满地 `if (type == 2)`。

**菜单是一个数组，不是两个**

`GET /api/user/dish/menu` 返回的分类元素里，`dishes` 与 `setmeals` **都永远非 null**（空数组）。
分类顺序仍由 `category.sort` 单点决定。曾想过返回两套数组让前端合并，但那等于把排序规则复制到 JS 里。

**三条硬规则**

| 规则 | 原因 |
|---|---|
| 套餐价必须 ≤ 内含菜品合计 | 套餐比单点还贵是标错价，顾客一算就走。保存时 400 拒绝，前端也会先给红字预警 |
| 有在途订单（1/2/3/4）的套餐不许删 | 套餐还在厨房里，删了小票对不上；只停售可以 |
| 删除套餐要清购物车里的该行 | 逻辑删除后那行永远下不了单，是纯脏数据 |

**内含菜品是全量替换**（与菜品口味同一语义）。同一道菜不能重复勾选 —— 要两份请改 `copies`。

**快照**：`setmeal_dish.name` / `price` 是保存那一刻的快照。菜品后续调价不会悄悄改变「这个套餐原本值多少」。

**套餐不带口味**：下单时若给套餐行传了 `flavor`，直接 400 拒绝并提示写进订单备注 ——
静默丢掉会让厨房小票少信息。

**购物车合并键**：菜品按 `dish_id + flavor` 合并（微辣和重辣是两行），套餐只按 `setmeal_id` 合并。
少了类型判断会出现「同套餐加两次变两行」。

## 十四、统计口径（W5-B · 最容易搞错的一段）

| 指标 | 口径 | 含套餐单？ |
|---|---|---|
| 营业额 / 今日成交额 | `SUM(orders.amount)` where `status IN (2,3,4,5)` | **是**（订单级聚合，天然含） |
| 菜品排行 `topDishes` | `order_detail.dish_id IS NOT NULL` | **否** |
| 套餐排行 `topSetmeals` | `order_detail.setmeal_id IS NOT NULL`，单独一栏 | 只有套餐 |
| 分类占比 `categoryShare` | `JOIN dish`，**按单品分类** | **否** |
| 后台热销 Top5 | `order_detail.dish_id IS NOT NULL` | **否** |
| 套餐销量 / 在途单 | 按 `setmeal_id` 各一条 SQL | 只有套餐 |

**W5 修掉的真实缺陷**：`topDishes`（商家端与后台各一条）原来按 `name` 分组、**不过滤 `dish_id`**，
套餐行会以「单人工作餐」这样的名字混进菜品榜。菜品和套餐是两种颗粒度，混排之后
「米饭卖了 3 份」和「双人套餐卖了 2 份」会挨在一起，商家读不出「到底哪样卖得好」。
现在菜品榜只看单品，套餐单独成榜，两栏各按自己的最大值缩放柱长。

同样补了 `activeOrderCounts` 的套餐版本（`setmealActiveOrderCounts`）——
少了它，「套餐还在厨房里就被删掉」这条保护对套餐是空的。

> 这些口径差异**必须写进界面**（统计页脚注已写），否则商家会问「套餐那部分营业额去哪了」。

## 十五、顾客评价（W5-C）

**入口**：`POST /api/user/order/{id}/review`，一次提交整单，逐菜打分。
挂在订单路径下而不是 `/dish/{id}/review` —— 评价的合法来源是一笔已完成的订单，
用订单做资源定位天然带着「评的是哪一单」。

**四道闸，任何一道不过都不落库**

1. 订单必须是本人的（越权 403）；
2. 订单必须**已完成**（status=5）—— 没吃到就评是刷分；
3. 只能给该单明细里真实存在的菜打分；
4. 同一单同一道菜只能评一次（先查 + 唯一索引 `uk_review_order_dish` 兜底）。

**表结构变更**：`dish_review` 加了 `order_id` 列与唯一索引 `(order_id, dish_id)`。
MySQL 的唯一索引**不约束 NULL**，所以种子里的 23 条历史评价（`order_id` 为 NULL）不受影响，
只有真实写评被锁住 —— 这正好是想要的语义。**改完必须重建库**，否则 `mvn test` 直接报 Unknown column。

**套餐不参与评价**：`order_detail` 里 `dish_id` 为空的行被跳过。
如果一整单全是套餐，`reviewable=false`，直接打接口返回 600 并给出指引
（要评套餐里的菜，按单品下单后再评）。理由是套餐没有独立评分口径，
把它也纳入会让「宫保鸡丁」出现两套分数。

**内容为空**：`dish_review.content` 是 NOT NULL，空白内容统一落
`该用户没有填写评价内容`，不在列表里留白行。

**昵称快照**：写入时取用户当前昵称。用户改昵称后历史评价仍读得出「当时是谁」，与 `operation_log` 同思路。

**前端不自己拼规则**：订单详情的 `reviewable` / `reviewed` / `reviewedDishIds` 全由后端算，
小程序只是照着显示按钮。

## 十六、后台套餐审核（W5-D）

与 W4 的菜品审核同一把锁：**只读，没有 `POST` / `PUT` / `DELETE`**（测试断言 405/404）。
写权限归商家端独占（N-D04）—— 后台一旦能改套餐价，商家就会怀疑自己的套餐为什么自己变了。

后台这一栏的用途是「发现问题」：

- 优惠额为负（套餐比单点还贵）→ 界面标红「贵 ¥X」；
- 某个套餐一直卖不出去（销量 0）；
- 套餐里还有已停售的菜（`dishes[].dishAvailable=false`）→ 商家端列表标警示点。

## 十七、商家侧审计（W6）

**问题**：W4 的 `operation_log` 只记后台操作。商家改了价、停了售、删了套餐，日志里一片空白。
但直接把商家的写操作塞进同一张表会踩一个坑：**后台 admin.id=1 与商家 employee.id=1 是两个人**，
「#1 是谁」变成猜谜。

**解法**：给表加 `source` 列（`admin` / `shop`），并把姓名快照按来源去不同的表取。
索引也带上它（`idx_log_source_id`），按来源筛选走索引。老数据默认 `admin`，重建库自动兼容。

**用 AOP 切面，而不是在每个 Controller 里手写 log**（`ShopAuditAspect`）：

- 拦 `com.yunshan.shop.controller` 下的 POST / PUT / DELETE；
- 新增写接口自动进日志 —— 测试专门用 W5 才加的套餐接口验证这一点；
- 登录接口除外（那时还没有 employee 身份）；GET 不记（只读查询不污染审计）；
- 业务失败也记 `result=0`；日志异常吞掉，绝不影响业务。

**前端**：后台日志页加「来源」分段（全部 / 后台 / 商家），每条日志的操作人后面带来源标签，
同一个 #1 一眼可分。`module` 用 URL 路径段（dish / setmeal / order），不做中文映射表。

**关键字搜索包含 `params`**：审计时最常搜的是「我改了哪道菜」，而菜名只在参数里。
这是写测试时发现的真实缺陷 —— 日志写对了但搜不到，等于没写。

## 十八、订单列表游标分页（W8）

**原来的问题**：`/api/user/order/list` 和 `/api/shop/order/list` 都是硬编码 `LIMIT 200`。
订单超过 200 笔后，更早的订单在前端**静默消失** —— 不报错、日志里什么都没有。
顾客会以为系统丢了数据；商家找两周前的单会怀疑库坏了。

**为什么用游标而不是 offset 分页**：订单是持续新增的流水。
`LIMIT offset, size` 在翻页途中插入新单时，后面的记录会整体后移，
翻到第 2 页会看到第 1 页已看过的单，甚至漏单。游标（`order_time < 上一页最后一条`）
不受插入影响 —— 这是对流水表唯一正确的做法。

**游标格式**：对前端不透明（Base64URL 编码的自增 id）。前端不要解析它，原样带回来即可。

**为什么用 id 而不是时间**：`orders.order_time` 是秒精度 `datetime`，
而 JDBC 声明了 `serverTimezone=Asia/Shanghai`。当 MySQL 跑在 UTC（CI 的默认情况）时，
时间值会漂移，等值比较失效，同秒记录在翻页时重复 —— 这个 bug 本地复现不出来，
是 CI 抓到的。自增 id 天生单调，一个 `id < cursorId` 就够，不依赖精度与时区。

**响应结构**：

```json
{ "items": [ ... ], "nextCursor": "MTc2ND...", "hasMore": true }
```

- `nextCursor` 缺失（全局 Jackson 配了 `non_null`，没有更多时字段直接省略）＝ 到最后一页
- `hasMore` 给前端决定要不要显示「加载更多」
- `size` 默认 20，上限 100（超了砍到 100 不报错，列表页不值得为参数弹框）

**多状态筛选**：`status` 支持逗号分隔，例如 `status=3,4`。
小程序的「进行中」要同时看已接单和派送中，单个 status 表达不了；
让后端一次查完比前端发两次请求再合并更正确（合并会打乱游标顺序）。

**脏游标**：格式不对返回 400「翻页参数已失效」，**不静默回到第一页** ——
悄悄回到首页会让用户以为翻页丢了数据。

**商家端取 50 条**：商家工作台是实时看板，只需要最近一批订单，
不需要无限翻页。找历史单该去后台的「订单监控」（那边有完整分页与关键字搜索）。

> 这次改动暴露了一个盲区：把 `LIMIT 200` 换掉后，**107 个已有测试一个都没红** ——
> 说明用户端和商家端的 `/order/list` 从来没被覆盖过。补了 6 个用例
> （`OrderCursorPageTest`），其中一条专门验证「翻页途中插入新单不影响后续页」。

## 十九、菜单缓存（W8）

`GET /api/user/dish/menu` 原来每次请求都做五件事：查分类 + 查菜品 + 评分聚合
+ 口味分组 + 查套餐。21 道菜无感，上百道会明显拖慢首屏。

**做法**：60 秒 Redis 缓存（`yunshan:menu:all`），复用「Redis + 30 秒熔断降级」
那套语义（抽成 `CacheAsideReader`，和 `ShopConfigService` 共用同一套熔断计时器 ——
抄两遍会让 Redis 抖动时一个降级、一个还在等超时，故障表现就不可预测了）。

**为什么是 60 秒**：商家改完菜品要「立刻」在顾客菜单上看到。
演示时改一道菜停售再刷新小程序，不能等 10 分钟。60 秒是「省掉绝大多数重复查询」
和「改动能及时生效」之间的折中。

**关键是主动失效**：商家端的任何菜品/套餐写操作（新增/编辑/上下架/删除）
都会调 `evictMenuCache()` 删掉这个键。TTL 只是兜底，不是主要机制。
失效失败不影响写操作本身（最多等 TTL 自然过期）。

**Redis 挂掉会怎样**：读缓存失败立刻回源 DB，并熔断 30 秒不再试 Redis。
所以 Redis 停机时接口只慢一次，不会每个请求都等连接超时。
实测：Redis 停机状态下 113 个用例全绿（缓存测试自动 skip）。

**测试锁住的行为**（`MenuCacheTest` 6 例）：
首次访问写缓存 / 新增菜品后缓存被清空 / 停售后顾客立刻看不到 /
改名后显示新名 / 删除后消失 / 命中缓存与回源结果完全一致。

## 二十、关键约束（实现时不许绕开）

1. **金额只信后端**：单品明细单价从 `dish.price` 取，套餐明细从 `setmeal.price` 取，
   `amount` 与重算结果不一致直接 600 拒绝。
   > 注意套餐是**按套餐价**算，不是按内含菜品合计算 —— 56 元的双人套餐下单就是 56，不是 64。
2. **状态只走 CAS**：`UPDATE ... WHERE id=? AND status=期望态`，影响行数≠1 即失败。
3. **幂等**：下单靠 `orders.idempotency_key` 唯一索引，支付靠 `payment_record.order_id` 唯一索引，
   评价靠 `dish_review` 的 `uk_review_order_dish` 唯一索引。
4. **三端隔离**：user/shop/admin 三套 audience + 三把独立密钥，串端一律 401。
5. **超时兜底**：支付前先判 `order_time + 15min`，超时直接取消；定时任务每 60s 再扫一遍。
6. **一条明细只能是一种东西**：`dishId` 与 `setmealId` 二选一，同时传或都不传都拒。

## 二十一、测试账号

| 端 | 账号 | 口令 |
|---|---|---|
| 顾客 | 手机号 13800138000 | 验证码 1234 |
| 商家 | shop01 | 123456 |
| 后台 | admin | 123456 |

## 二十二、演示数据

- 21 个菜品、7 个分类（6 个 type=1 菜品分类 + 1 个 type=2「超值套餐」）、2 个套餐、23 条菜品评价（`dish_review`）
- 菜品图片在 `uploads/dish/*.jpg`（720×720，平均 105KB），由后端 `/images/**` 直接服务；
  套餐图在 `uploads/setmeal/`（`work.jpg` 单人餐、`double.jpg` 双人餐四宫格，均 720×720）
- **两个套餐都必须真的比单点便宜**：单人工作餐 ¥32（单品合计 ¥38）、双人套餐 ¥56（单品合计 ¥64）。
  W5 之前双人套餐标的是 ¥72，比单点还贵 ¥8 —— 那条种子数据被价格校验抓出来并修正，
  `AdminSetmealReviewTest` 现在断言「所有套餐优惠额 ≥ 0」
- **15 笔订单**：1 待付款 / 1 待接单 / 12 已完成 / 1 已退款；其中 12 笔历史单分布在近 13 天，
  用来撑起「经营统计」与「后台趋势」的曲线（不然图表全是 0）
- 第 3 号单是套餐单（单人工作餐），用来验证「菜品榜不含套餐、套餐单独成榜」这条口径
- 退款的第 15 号单是刻意留的：用来现场验证「已退款不计入营业额」这条口径
- 测试会写库，演示前执行 `scripts\reset-demo-data.cmd` 复位

## 二十三、顾客端小程序

目录 `yunshan-miniprogram`，原生小程序（基础库 2.30），无构建步骤。

- 后端地址在 `utils/request.js` 里写死 `http://localhost:8080/api`（小程序不走 devServer 代理）
- 微信开发者工具导入该目录，`project.config.json` 已设 `urlCheck: false`；若仍被拦，在「详情 → 本地设置」勾「不校验合法域名」
- 页面（W5 后共 10 个）：
  - `pages/login`（手机号 + 固定验证码 1234）
  - `pages/menu`（分类横滑 + 菜品/套餐同列表渲染 + 加购/选规格 + 购物车浮条）
  - `pages/dish`（大图 + 选规格 + 评分 + 评价 + 份数）
  - `pages/setmeal`（**W5 新增**：大图 + 内含清单 + 原价划线 + 省多少 + 份数步进）
  - `pages/address/address`（地址列表 / 选择）、`pages/address/edit`（新增 / 编辑）
  - `pages/cart`（改数量 / 备注 / 提交；**W5 起套餐行标「套餐」且不下发 flavor**）
  - `pages/orders`（列表 + 筛选）
  - `pages/order`（详情 + 模拟支付 + **W5 起「去评价」入口**）
  - `pages/review`（**W5 新增**：逐菜星级 + 文字，一次提交整单）
- tabBar 走原生（点餐 / 购物车 / 订单），无图标依赖图片资源

## 二十四、后台端前端（Vue2 · 自建设计系统）

目录 `yunshan-admin-web`，dev 端口 8082，`/api` 代理到 8080：

```bash
cd yunshan-admin-web
npm install --cache .npm-cache   # 首次
npm run serve                    # http://localhost:8082
```

- 登录：`admin / 123456`，令牌存 `localStorage.yunshan_admin_token`
- 总览：4 个 KPI（今日订单 / 今日成交额 / 待接单 / 今日新增顾客）、近 7 日订单柱图（手写 SVG，未引图表库）、7 态分布、热销 Top5
- 侧栏「订单监控 / 菜品管理 / 账号权限 / 操作日志」标注 W4，点击只给提示，不假装能用
- 30 秒自动刷新可关；页签隐藏时暂停，回来立刻补一次

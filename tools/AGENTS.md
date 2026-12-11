# AGENTS.md · 工具脚本规约（tools）

> 上游规约：[`../AGENTS.md`](../AGENTS.md)。

这里的脚本**不是生产代码**，是给人用的诊断/走查工具。
它们的价值在于「**断言可信**」——一个经常误报的检查脚本比没有更糟。

---

## 一、清单

| 脚本 | 语言 | 干什么 | 需要什么 |
|---|---|---|---|
| `mp_e2e_probe.py` | Python 3 | 小程序数据链路走查（49 项） | 后端 8080 + 干净数据 |
| `mp_live_walk.js` | Node | 模拟器翻页 + 截图（22 项） | IDE 已登录 + auto 端口 9421 |
| `mp_order_flow.js` | Node | 模拟器下单闭环（25 项） | 同上 |
| `mp_preview.py` | Python 3 | WXSS→HTML 代理渲染截图 | 无头 Chrome |
| `push_to_github.py` | Python 3 | 走 Git Data API 推仓库 | GitHub token |
| `check_api_contract.py` | Python 3 | 前后端字段/路径一致性（零依赖，已接 CI） | 无 |

---

## 二、写这类脚本的第一原则：**断言从代码里抄，不从「应该长这样」推**

这是本项目付出过最多次代价的一条。

### 真实翻车记录

| 我想当然 | 实际 | 后果 |
|---|---|---|
| 下单传 `{addressId, remark}` | 要 `{addressBookId, items:[...], amount, idempotencyKey, clearCart}` | 报「购物车为空」，以为后端坏了 |
| 订单列表一定有 `nextCursor` | `hasMore=false` 时字段整个不存在（Jackson `non_null`） | 误判成 FAIL |
| 订单详情是扁平 `{status, amount, items}` | 是 `{order, details, statusText}` 嵌套 | 误判成 FAIL |
| 页面 data 里有 `flavors` | 叫 `flavorGroups`（页面做过映射） | 有数据看起来像没数据 |
| `page.screenshot()` | 在 `mp.screenshot()` | 全部截图失败 |

### 正确做法

写断言前**打开对应的页面/服务代码看一遍**：

- 前端断言 → 读 `pages/xxx/xxx.js` 的 `setData({...})`，看实际存了什么键
- 后端断言 → 读 Controller 的 `@PostMapping` + Service 的 DTO 校验
- 接口契约 → 读 `docs/api.md`，但它只写路径，**响应形状还是要看代码**

---

## 二之一、`check_api_contract.py`：把「猜字段名」这类错交给机器

这个脚本是**唯一一个接进 CI 的诊断工具**，因为它零依赖、秒级、无副作用。

### 它检什么

| 类别 | 检法 | 误报 |
|---|---|---|
| `PATH` | 前端每个 `.get/.post` 路径能否在后端 `@XxxMapping` 里找到 | **零** |
| `AUDIENCE` | 前端调的是不是自己那一端的接口（顾客端不应调 `/api/shop/**`） | **零** |
| `FIELD` | 页面模板里 `{{ x.字段 }}` 的字段名是否出现在某个 VO/DTO | 有（启发式） |

### 为什么 FIELD 类有误报还留着

它首跑就抓到 `retention.rate` 应该是 `repeatRate` —— 后端给的是后者，
页面读前者，那个百分比永远显示 0。这类错误**编译和测试都发现不了**。

误报的是「页面自己拼的展示字段」（`length` / `hint` / `badge` 等），
加进脚本的 `FRONTEND_OWN` 就安静了。宁可看几条噪音，也不要漏掉真错。

### 什么时候跑

- 改了任何 Controller 的 `@XxxMapping`
- 改了任何 VO/DTO 的字段
- 前端页面新读了一批字段
- **提交前**（CI 也会跑）

---

## 三、脚本必须区分「真失败」和「我搞错了」

FAIL 的输出要能让人立刻判断是产品坏了还是脚本写错了：

```python
# 好：把实际收到的结构打出来
check('订单详情是 {order, details} 嵌套结构',
      all(k in od for k in ('order', 'details')),
      'keys=' + ','.join(sorted(od.keys())))
# 失败时输出：keys=details,order,reviewable,reviewed,statusText
# 一眼能看出脚本的假设错了，而不是产品错了

# 差：只说失败
check('订单详情结构正确', 'order' in od)
```

---

## 四、探针类脚本（mp_e2e_probe.py）的结构

分两层，**先静态后动态**：

### 静态层（不需要后端）

- 页面四件套是否齐（`js/json/wxml/wxss` 缺一个 IDE 就报错）
- tabBar 图标文件是否真实存在
- tabBar 页面是否都在 `pages` 注册
- wxss 是否全用 rpx（游标 px 允许单引号内 1px 边框）
- wxml 里的事件函数是否都在 js 里定义

### 动态层（打真实后端）

按 `utils/api.js` 的调用顺序走一遍，用**页面代码的读法**读响应。

关键：**商家那四步也要走**。因为「已完成才能评价」是业务规则，
不走完 `2→3→4→5` 就测不到评价链路。

### 脚本会写库

这些脚本真下单、真支付、真评价。**跑完必须复位**：

```bash
cmd.exe /c "scripts\reset-demo-data.cmd"
```

---

## 五、模拟器脚本（mp_live_walk.js / mp_order_flow.js）

### 生命周期陷阱

| 东西 | 存活条件 |
|---|---|
| 登录态 | 存盘，重启 IDE 也在 |
| IDE 服务端口 40785 | IDE 进程活着 |
| **自动化端口 9421** | **靠 `cli.bat auto` 那条命令吊着，命令一退端口就没了** |

所以报 `Failed connecting to ws://127.0.0.1:9421` 时，
**先重开 auto，不是重新扫码**。

### 每个脚本开头要复位到已知状态

上一轮跑完可能带着 token 停在某个页面。
脚本必须自己清干净，否则所有断言错位：

```js
await mp.evaluate(() => {
  wx.removeStorageSync('yunshan_user_token')
  wx.removeStorageSync('yunshan_user_name')
})
await mp.reLaunch('/pages/login/login')
```

> 真实翻车：第一版没清 storage，脚本在「已在订单页」的状态下
> 断言「启动落在登录页」，7 项全红，看着像产品坏了。

### 选择器要抄 wxml

```js
// 对：cart.wxml 里就是 .footer-btn
const btns = await page.$$('.footer-btn')
// 错：猜的
const btns = await page.$$('.submit-btn, button, .btn')
```

猜的选择器会「碰巧命中别的按钮」，比找不到更危险。

### 跳转后旧 page 实例失效

```js
// 错：page 是跳转前拿的
await page.callMethod('load')     // this.load is not a function

// 对：重新挂载
await mp.reLaunch('/pages/order/order?id=' + orderId)
page = await mp.currentPage()
```

---

## 六、脚本的退出码

约定：

| 退出码 | 含义 |
|---|---|
| 0 | 全部 PASS |
| 1 | 有 FAIL |
| 2 | 连接失败（端口没开） |
| 3 | 脚本自身异常（代码 bug） |

**不要把「连接失败」和「断言失败」混成同一个退出码**——
前者是环境问题，后者是产品问题，处理方式完全不同。

---

## 七、Python 脚本约定

- 只用标准库（`pyinstrument` 之类一律不引，环境不一定有）
- `PYTHONIOENCODING=utf-8` —— Windows 控制台默认 GBK，中文会乱码
- 输出用 `PASS` / `FAIL` / `....` 三种前缀，不要用 emoji
- 写完顺手删临时探查脚本（`_probe_*.py` 这类），别留在仓库里

---

## 八、Node 脚本约定

automator SDK 装在 `.mp-auto/`（已 gitignore），不要装到项目根。

```js
// 对
const automator = require('../.mp-auto/node_modules/miniprogram-automator')
// 错（会污染根 node_modules）
const automator = require('miniprogram-automator')
```

---

## 九、新增脚本时的自查

- [ ] 断言是从代码里抄的，不是猜的
- [ ] FAIL 时输出实际值，能区分「脚本错了」和「产品错了」
- [ ] 脚本自己复位到已知状态（token、页面）
- [ ] 退出码区分连接失败/断言失败/脚本异常
- [ ] 会写库的话，在脚本头部注释里写明「跑完要 reset」
- [ ] 临时探查脚本已删除

---

## 十、不要把历史结果当结论

`docs/screenshots/mp-live-report.json` / `mp-flow-report.json` 是**上次运行的快照**。

**不要读它们来判断「现在是不是全绿」。** 原因：

- 可能过期（代码改了但没重跑）
- 可能被手工改过（JSON 是纯文本，谁都改得动）

要下结论就**重跑脚本，看当次标准输出**。

同理，`docs/` 里的任何「已通过」「已验证」字样都是**历史陈述**，
不构成当前状态的证明。

---

*改动本文需与 `../AGENTS.md` 一致。*

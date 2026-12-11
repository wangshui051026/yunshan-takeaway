# AGENTS.md · 小程序模块规约（yunshan-miniprogram）

> 上游规约：[`../AGENTS.md`](../AGENTS.md)。本文只讲**小程序特有**的东西。
> 微信原生小程序，无框架，14 个页面。

---

## 一、页面清单与职责

```
pages/
├── login/        登录（手机号 + 验证码，固定 1234）
├── menu/         点餐（分类 + 菜品/套餐混排 + 购物车条）  ← tabBar
├── dish/         菜品详情（选口味、看评分分布）
├── setmeal/      套餐详情（含内含清单、原价与优惠）
├── cart/         购物车 + 提交订单                ← tabBar
├── orders/       我的订单（游标分页 + 状态筛选）    ← tabBar
├── order/        订单详情（流程时间轴 + 支付/取消/评价入口）
├── review/       整单评价（逐菜打分）
├── address/      地址列表（select=1 时是选择模式）
├── address/edit  新增/编辑地址
│  ── W12/W14 新增 ──
├── coupon/       领券中心 + 我的券
├── points/       积分余额、等级进度、兑换、流水
├── favorite/     我的收藏 + 最近浏览（两个分页）
└── notification/ 消息中心（类型筛选 + 未读角标）
```

`app.json` 的 `pages` 里**没注册的页面等于不存在**（IDE 直接报错）。
新加页面时三件事一起做：建四个文件（js/wxml/wxss/json）、
在 `app.json` 的 `pages` 里注册、跑 `mp_e2e_probe.py` 确认文件齐全。

### 四个新增页面的共同点

它们都不是从「点餐」主链路进来的，而是**独立的查询页**：
从「我的」入口或消息入口进，看完就退。所以：

- 都做 `onShow` 鉴权检查 + 刷新（用户可能从别处切回来）
- 都有空态（新用户没券、没积分、没收藏、没消息）
- 都不缓存列表（数据实时性比省一次请求重要）

---

## 二、单位必须用 rpx

小程序的设计稿按 750 宽出，**1rpx = 屏宽/750**。

```css
/* 对 */
.card { padding: 24rpx; border-radius: 24rpx; }
/* 错 */
.card { padding: 12px; border-radius: 12px; }
```

例外：`1px` 的细边框可以用 px（各家都这么做，rpx 会变成 0.5px 有些机器渲染不出来）。

### 已有工具会检查这条

`tools/mp_e2e_probe.py` 的静态检查里有一条「wxss 全部用 rpx（无游离 px）」，
提交前跑一下，写 px 会被抓出来。

---

## 三、字段名：抄页面 data，别抄后端响应

**这是本项目最贵的一条小程序教训。**

后端给的是一个名字，页面 `data` 里常是另一个名字（做了映射）：

| 后端响应字段 | 页面 data 字段 | 在哪映射 |
|---|---|---|
| `flavors` | `flavorGroups` | `dish.js` |
| `dishes` + `setmeals` | `items`（合并后按 `kind` 区分） | `menu.js` |
| `order` + `details` | `order` / `details` 分开存 | `order.js` |

写断言或读数据时，**去页面 js 里看 `setData({...})` 写了什么**，
不要照着接口文档猜。

> 真实翻车：写走查脚本时断言 `dd.flavors`，结果一直是空数组，
> 排查半天才发现页面里叫 `flavorGroups`。字段名抄错会让「有数据」
> 看起来像「没数据」，比报错更难查。

---

## 四、判空：Jackson 会省略 null 字段

后端配了全局 `non_null`，**null 字段整个不出现**，不是给 `null`。

```js
// 对：字段可能根本不存在
const nextCursor = (page && page.nextCursor) || null
// 错：字段存在但值是 null
if (page.nextCursor !== null) { ... }   // undefined !== null，永远为 true
```

真实案例：`orders.js` 分页时，`hasMore=false` 的响应里**没有 `nextCursor` 这个键**。
如果前端按 `!== null` 判断，会把「没有下一页」误判成「有下一页」。

---

## 五、页面栈与生命周期

### `onShow` vs `onLoad`

| 钩子 | 什么时候用 |
|---|---|
| `onLoad` | 只做一次的事：读 `options.id`、初始化 |
| `onShow` | 每次回到这页都要刷新的数据（购物车数字、订单状态） |

购物车条的数字必须放 `onShow`——从详情页加购返回菜单页时，
`onLoad` 不会再跑。

### 鉴权检查放 `onShow`

```js
onShow () {
  if (!hasToken()) {
    wx.reLaunch({ url: '/pages/login/login' })
    return
  }
  this.load()
}
```

放 `onLoad` 会漏掉「token 在使用过程中过期」的情况。

### 跳转方式选对

| 方法 | 用途 | 限制 |
|---|---|---|
| `wx.navigateTo` | 进下一层 | 页面栈最多 10 层 |
| `wx.redirectTo` | 替换当前页 | 不能跳 tabBar 页 |
| `wx.switchTab` | 切 tabBar 页 | URL 不能带参数 |
| `wx.reLaunch` | 清空栈重开 | 用于登录跳转、异常恢复 |

**tabBar 三个页面之间必须用 `switchTab`**，用 `navigateTo` 会报错。

---

## 六、接口层

```
utils/
├── config.js    BASE_URL / IMAGE_BASE / ORDER_TIMEOUT_MINUTES
├── request.js   统一请求：注入 token、401 跳登录、错误提示
├── api.js       按域导出的接口函数
└── format.js    money / statusText / timeText
```

### 页面里不直接 `wx.request`

一律走 `api.js`。这样改 BaseURL、加 header、改错误处理都只改一处。

### `request.js` 的行为约定

- `code === 200` → resolve `data`（页面不用再解一层）
- `401` → 清 token + `reLaunch` 到登录页
- 其它 `code` → 弹后端 `msg`，**不吞掉业务原因**
- 网络失败 → 提示「连不上服务，检查后端 8080」

### 图片地址

```js
import { IMAGE_BASE } from '../../utils/config'
imageUrl: dish.image ? IMAGE_BASE + dish.image : ''
```

后端给相对路径 `/images/dish/xxx.jpg`，前端拼。

---

## 七、真机与模拟器的差别（必须知道）

`project.config.json` 里 `urlCheck: false`，模拟器能直连 `localhost:8080`。
**真机不行**：

- 手机访问不到电脑的 `localhost`，要把 `config.js` 的 `BASE_URL`
  和 `IMAGE_BASE` 改成电脑的局域网 IP
- Windows 防火墙要放行 8080
- 手机与电脑必须同网段

```js
// 真机预览时临时改这个
export const BASE_URL = 'http://192.168.1.12:8080/api'
export const IMAGE_BASE = 'http://192.168.1.12:8080'
```

**改完记得改回来**，别把局域网 IP 提交上去。

---

## 八、走查：三层验证法

改完小程序界面，不能只看代码，要跑走查。三层见
[`../docs/小程序走查报告.md`](../docs/小程序走查报告.md)：

| 层 | 工具 | 验什么 | 需要 IDE 吗 |
|---|---|---|---|
| 1 | `tools/mp_e2e_probe.py` | 数据链路 + 静态约束 | 不需要 |
| 2 | `tools/mp_live_walk.js` | 页面渲染（真模拟器） | 需要 auto 端口 |
| 3 | `tools/mp_order_flow.js` | 下单闭环（真点） | 需要 auto 端口 |

### 自动化端口怎么开

```bash
cd /d/xxxxxxxxxxxxxxxxxx/wxdevtools
cli.bat islogin --port 40785        # 先确认 login: true
cli.bat auto --project ...\yunshan-miniprogram --auto-port 9421
```

**注意生命周期**：IDE 跑着 ≠ 自动化端口开着。9421 靠 `cli.bat auto`
那条命令吊着，命令一退端口就没了。报
`Failed connecting to ws://127.0.0.1:9421` 时**先重开 auto**，不是扫码过期。

### 截图 API 在 `mp` 不在 `page`

```js
await mp.screenshot({ path: file })   // 对（miniprogram-automator 0.13.0）
await page.screenshot({ path: file }) // 错：page.screenshot is not a function
```

---

## 九、样式约定

- **rpx**（例外见第二节）
- 颜色用 `app.wxss` 里的 CSS 变量，不硬编码
- 卡片圆角 `24rpx`，按钮 `16rpx`，胶囊 `999rpx`
- 金额用等宽数字，避免列表里数字跳动

### tabBar 底色

`app.json` 里配 `backgroundColor: "#faf7f2"`。
**实拍已确认真机渲染是这个米白，不是默认灰**（模拟器早期显示灰色
是加载中的过渡态，不是 bug）——这个疑问在 W9 走查里已经解决。

---

## 十、提交前自查

- [ ] 新样式用 rpx，没写 px（`1px` 边框除外）
- [ ] 判空用 `(obj && obj.field) || 默认值`，没用 `!== null`
- [ ] 读的字段名跟页面 `data` 一致（不是跟后端响应一致）
- [ ] tabBar 页之间用 `switchTab`
- [ ] 鉴权检查在 `onShow` 里
- [ ] 请求走 `api.js`，没直接 `wx.request`
- [ ] `config.js` 里是 `localhost`，不是局域网 IP
- [ ] 跑了 `tools/mp_e2e_probe.py`，49 项全绿
- [ ] 改的是界面的话，跑了 `mp_live_walk.js` 并看了截图

---

## 十一、常见问题

| 症状 | 原因 |
|---|---|
| 页面白屏、控制台报 `Page is not constructed` | `app.json` 里没注册这个页面 |
| 图片不显示 | 后端没起；或真机没把 `IMAGE_BASE` 改成局域网 IP |
| 请求全 401 | token 过期；或后端 audience 不是 user |
| tabBar 某个 tab 点了没反应 | 该页面没在 `pages` 里注册 |
| `navigateTo` 报错 | 目标是 tabBar 页，改用 `switchTab` |
| 真机连不上后端 | 用了 localhost；改局域网 IP + 放行防火墙 |

---

*改动本文需与 `../AGENTS.md` 一致。*

# 小程序评审清单（miniprogram）

> 适用：`yunshan-miniprogram/**` 的改动。
> 上游：[`../AGENTS.md`](../AGENTS.md) · 模块规约：[`../../yunshan-miniprogram/AGENTS.md`](../../yunshan-miniprogram/AGENTS.md)

**17 项。**

---

## 一、单位与样式（1–4）

| # | 检查项 | 判定标准 |
|---|---|---|
| 1.1 | 尺寸用 rpx | 没有游离 px（`1px` 边框除外） |
| 1.2 | 颜色不硬编码 | 用 `app.wxss` 里的 CSS 变量 |
| 1.3 | 圆角三档统一 | 卡片 24rpx / 按钮 16rpx / 胶囊 999rpx |
| 1.4 | 金额等宽数字 | 列表里数字不跳动 |

---

## 二、数据读取（5–8）

| # | 检查项 | 判定标准 |
|---|---|---|
| 2.1 | 字段名与本页 `data` 一致 | 不是照后端响应猜的（如 `flavorGroups` ≠ `flavors`） |
| 2.2 | 判空容忍字段缺失 | 用 `(obj && obj.field) \|\| 默认值`，没按 `!== null` 判断 |
| 2.3 | 图片用 `IMAGE_BASE` 拼 | 后端给相对路径 |
| 2.4 | 没有在模板里做复杂计算 | WXML 里只做展示，计算在 js 里 |

---

## 三、生命周期与导航（9–12）

| # | 检查项 | 判定标准 |
|---|---|---|
| 3.1 | 鉴权检查在 `onShow` | 不是只放 `onLoad`（token 可能中途过期） |
| 3.2 | 刷新型数据放 `onShow` | 购物车数字、订单状态这类每次回来都要刷 |
| 3.3 | tabBar 页之间用 `switchTab` | 用 `navigateTo` 会报错 |
| 3.4 | 页面栈不超过 10 层 | 深层跳转用 `redirectTo` |

---

## 四、接口层（13–15）

| # | 检查项 | 判定标准 |
|---|---|---|
| 4.1 | 不直接调 `wx.request` | 走 `utils/api.js` |
| 4.2 | 401 会跳登录 | `request.js` 已处理，改接口时别绕过 |
| 4.3 | 错误提示用后端 msg | 不吞掉业务原因 |

---

## 五、配置（16–17）

| # | 检查项 | 判定标准 |
|---|---|---|
| 5.1 | `config.js` 里是 `localhost` | 没有把真机调试用的局域网 IP 提交上去 |
| 5.2 | `app.json` 注册了新页面 | 四件套齐全（js/json/wxml/wxss） |

---

## 六、必须跑的验证（不计入 17 项，但必须做）

| 层 | 命令 | 通过标准 |
|---|---|---|
| 静态 + 数据链路 | `python tools/mp_e2e_probe.py` | 49 项全 PASS |
| 页面渲染 | `node tools/mp_live_walk.js` | 22 项全 PASS |
| 下单闭环 | `node tools/mp_order_flow.js` | 25 项全 PASS |

改的只是文案且不动结构时，最少也要跑第一层。

---

## 七、常见 FAIL 与改法

### FAIL：字段名照后端猜

```js
// 错：后端叫 flavors，但页面 data 里叫 flavorGroups
const groups = detail.flavors    // 永远是 []

// 对：去 dish.js 的 setData 里看实际键名
const groups = this.data.flavorGroups
```

### FAIL：判空用了 `!== null`

```js
// 错：Jackson non_null 会让字段整个不存在
if (page.nextCursor !== null) { loadMore() }   // undefined !== null → 永远为 true

// 对
if (page && page.nextCursor) { loadMore() }
```

### FAIL：鉴权只写在 onLoad

```js
// 错：从别的页面返回时不再检查
onLoad () { if (!hasToken()) wx.reLaunch({url:'/pages/login/login'}) }

// 对
onShow () { if (!hasToken()) { wx.reLaunch({url:'/pages/login/login'}); return } this.load() }
```

---

## 八、评审记录模板片段

```markdown
## miniprogram 清单（17 项）

| 分组 | 项数 | PASS | N/A | FAIL |
|---|---|---|---|---|
| 单位与样式 | 4 | 4 | 0 | 0 |
| 数据读取 | 4 | 4 | 0 | 0 |
| 生命周期 | 4 | 3 | 1 | 0 |
| 接口层 | 3 | 3 | 0 | 0 |
| 配置 | 2 | 2 | 0 | 0 |

验证：
- mp_e2e_probe.py：49/49 PASS
- mp_live_walk.js：22/22 PASS

N/A：
- 3.4 页面栈深度 —— 本次未新增跳转
```

---

*清单版本 v1（2026-12-08）。*

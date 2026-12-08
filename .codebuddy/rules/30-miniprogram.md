---
description: 微信小程序改动规则 —— rpx、字段名、判空、页面栈、走查
globs:
  - "yunshan-miniprogram/**"
alwaysApply: false
---

# 小程序规则

> 完整版：[`yunshan-miniprogram/AGENTS.md`](../../yunshan-miniprogram/AGENTS.md)

## 单位必须 rpx

```css
/* 对 */
.card { padding: 24rpx; border-radius: 24rpx; }
/* 错 */
.card { padding: 12px; }
```

例外：`1px` 细边框可用 px（rpx 会变 0.5px，有些机器渲染不出来）。

`tools/mp_e2e_probe.py` 会静态检查这条。

## 字段名抄页面 data，别抄后端响应

**这是本项目最贵的小程序教训。** 后端字段和页面 `data` 常常不同名：

| 后端响应 | 页面 data | 映射位置 |
|---|---|---|
| `flavors` | `flavorGroups` | `dish.js` |
| `dishes` + `setmeals` | `items`（按 `kind` 区分） | `menu.js` |

写代码或写断言时，**去页面 js 的 `setData({...})` 里看实际键名**。

> 真实翻车：断言 `dd.flavors` 一直是空数组，排查半天才发现叫 `flavorGroups`。
> 字段名抄错会让「有数据」看起来像「没数据」，比报错更难查。

## 判空：Jackson 会省略 null 字段

后端配了全局 `non_null`，null 字段**整个不出现**。

```js
// 对
const nextCursor = (page && page.nextCursor) || null
// 错：undefined !== null 永远为 true
if (page.nextCursor !== null) { loadMore() }
```

真实案例：`orders.js` 里 `hasMore=false` 的响应**没有 `nextCursor` 这个键**。

## 生命周期

| 钩子 | 用途 |
|---|---|
| `onLoad` | 只做一次：读 `options.id`、初始化 |
| `onShow` | 每次回来都要刷：购物车数字、订单状态、**鉴权检查** |

鉴权必须放 `onShow` —— 放 `onLoad` 会漏掉「token 中途过期」。

## 跳转方式

| 方法 | 限制 |
|---|---|
| `navigateTo` | 栈最多 10 层 |
| `switchTab` | **tabBar 三页之间必须用这个** |
| `redirectTo` | 不能跳 tabBar |
| `reLaunch` | 清空栈，用于登录跳转 |

## 接口层

不直接 `wx.request`，走 `utils/api.js`。
`request.js` 已处理：注入 token、401 跳登录、错误提示后端 msg。

图片：后端给 `/images/xxx.jpg` 相对路径，前端用 `IMAGE_BASE` 拼。

## 真机 vs 模拟器

`urlCheck: false` 只对模拟器有效。真机预览要：

1. 把 `config.js` 的 `BASE_URL` / `IMAGE_BASE` 改成电脑局域网 IP
2. Windows 防火墙放行 8080
3. 手机与电脑同网段

**改完记得改回来**，别把局域网 IP 提交上去。

## 改完必须跑走查

```bash
PY="C:\Users\往散\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe"
PYTHONIOENCODING=utf-8 "$PY" tools/mp_e2e_probe.py     # 49 项，不用 IDE
node tools/mp_live_walk.js                              # 22 项，需 auto 端口
node tools/mp_order_flow.js                             # 25 项
```

自动化端口挂了先重开 `cli.bat auto --auto-port 9421`，
**不是扫码过期**。

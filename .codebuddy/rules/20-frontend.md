---
description: 前端 Vue 改动规则 —— 两套 Web 端的分层、设计系统、业务正确性
globs:
  - "yunshan-shop-web/src/**"
  - "yunshan-admin-web/src/**"
alwaysApply: false
---

# 前端规则

> 完整版：[`yunshan-shop-web/AGENTS.md`](../../yunshan-shop-web/AGENTS.md)、
> [`yunshan-admin-web/AGENTS.md`](../../yunshan-admin-web/AGENTS.md)

## 分层硬约束

| 层 | 规则 |
|---|---|
| `views/` | **不许直接写 axios**，一律走 `api/` |
| `components/` | **不许 import `api/`**，只吃 props |
| `utils/` | 只放纯函数，不读 store、不发请求、不碰 DOM |

## 设计系统

```css
--bg: #faf7f2;      --surface: #ffffff;
--ink: #2b2320;     --ink-2: #6b5f56;    --ink-3: #8c8175;
--brand: #c8452b;   --brand-2: #a83820;
--ok: #3f7d4e;      --warn: #b8860b;     --danger: #b23a2e;
```

三条纪律：

1. **不写魔法数字颜色** —— 用 `var(--brand)`，不写 `#c8452b`
2. **间距用 4 的倍数** —— 4 / 8 / 12 / 16 / 24 / 32
3. **圆角三档** —— 卡片 12px、按钮 8px、胶囊 999px

数字列加 `font-variant-numeric: tabular-nums`，否则宽度不齐看着像没对齐。

## 业务正确性

```js
// 错：前端自己拼状态
if (order.status === 2 && !order.refunded) showAcceptBtn()
// 对：用后端返回的布尔
if (order.canAccept) showAcceptBtn()
```

```js
// 错：前端算钱
const total = items.reduce((s, i) => s + i.price * i.number, 0)
// 对
const total = cart.totalAmount
```

后端错误信息是**写给用户看的**，直接弹出来就是最好的提示，
不要在前端另编一套话术覆盖它。

## 后台端特有

**后台端是只读的。** 写权限归商家端独占。

- `AdminDishReviewTest` 断言 `POST /api/admin/dish` 返回 405/404
- 需要下拉数据用 `/api/admin/**`，**不要串到 `/api/shop/**`**（会 401）

## 提交前自查

- [ ] 请求走 `api/`，`views/` 里没有直接 axios
- [ ] `components/` 里没有 `import ... from '../api/'`
- [ ] 颜色用 `var(--*)`
- [ ] 状态判断用后端布尔字段
- [ ] 金额用后端返回值，两位小数
- [ ] `npm run build` 能过（不只看 dev server）
- [ ] dev 代理里 `/api` 和 `/images` 都在（缺 `/images` 会全裂图）

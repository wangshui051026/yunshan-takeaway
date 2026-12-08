---
name: mp-walkthrough
description: 云膳小程序三层走查的执行手册。当用户说「走查小程序」「看看小程序有没有问题」「验证小程序界面」「跑一下小程序测试」，或改完小程序代码要验收时使用。包含环境准备、三层脚本执行、截图判读、六类常见假失败。
license: MIT
allowed-tools: Bash, Read, Glob
metadata:
  version: 1.0.0
  project: yunshan-takeaway
  estimated-time: 5-10 min
---

# mp-walkthrough · 小程序三层走查

小程序不能只跑后端测试就交付——**渲染和交互必须看真模拟器**。
本技能把三层验证串成一条可复现的流程。

---

## 为什么是三层

| 层 | 能验 | 验不了 |
|---|---|---|
| 1. 数据链路 | 接口通、字段对、静态约束 | 渲染、交互 |
| 2. 页面渲染 | 版式、样式、rpx、tabBar | 点击后发生什么 |
| 3. 下单闭环 | 真实点击链路、状态流转 | 长列表性能、真机手感 |

**缺任何一层都有盲区。** 历史上：
- 只有 1 层时，tabBar 底色是灰是白查不出来
- 只有 1、2 层时，「提交订单后真的产生订单了吗」查不出来

---

## 第 0 步：环境

### 0.1 后端 + Redis

```bash
netstat -ano | grep LISTENING | grep -E ":(8080|6379)\s"
```

缺了先起：

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway/yunshan-backend
export JAVA_HOME='D:\xxxxxxxxxxxxxxxxxx\jdk8'
export PATH="/d/xxxxxxxxxxxxxxxxxx/jdk8/bin:/d/xxxxxxxxxxxxxxxxxx/apache-maven-3.8.8/bin:$PATH"
mvn -o spring-boot:run

# Redis
cd /d/xxxxxxxxxxxxxxxxxx/redis && (./redis-server.exe redis.windows.conf &)
```

### 0.2 数据复位

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
cmd.exe /c "scripts\reset-demo-data.cmd"
```

走查会真下单真评价，**开始前和结束后都要复位**。

### 0.3 微信开发者工具登录态（第 2、3 层需要）

```bash
cd /d/xxxxxxxxxxxxxxxxxx/wxdevtools
cli.bat islogin --port 40785
```

- `{"login":true}` → 继续
- `{"login":false}` → 要人扫码：

```bash
cli.bat login --port 40785 --qr-format image --qr-output D:\xxxxxxxxxxxxxxxxxx\wx_qr.png
```

> 写出来的文件**扩展名是 .png 但内容是 JPEG**，改后缀 `.jpg` 才能预览。

### 0.4 自动化端口

```bash
netstat -ano | grep ":9421"
```

没有就开：

```bash
cd /d/xxxxxxxxxxxxxxxxxx/wxdevtools
cli.bat auto --project D:\xxxxxxxxxxxxxxxxxx\yunshan-takeaway\yunshan-miniprogram --auto-port 9421
```

**这条命令是阻塞的，退出则端口关闭。** 别用会在结束时退出的方式跑。

---

## 第 1 层：数据链路（49 项）

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
PY="C:\Users\往散\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe"
PYTHONIOENCODING=utf-8 "$PY" tools/mp_e2e_probe.py
```

期望：`49 项，PASS 49，FAIL 0`

### 它验什么

**静态（5 项）**

- app.json 的 10 个页面四件套齐全
- tabBar 图标文件真实存在
- tabBar 页面都在 pages 注册
- wxss 全用 rpx（无游离 px）
- wxml 事件函数都在 js 里定义

**动态（44 项）**

按 `utils/api.js` 的调用顺序真打后端：
发验证码 → 登录 → 菜单 → 门店 → 菜品详情 → 加购 → 购物车
→ 地址 → 下单 → 支付 → 订单列表 → 订单详情
→ **商家接单/派送/完成** → 评价 → 评分回流菜单 → 未登录 401

> 商家那四步必须走。因为「已完成才能评价」是业务规则，
> 不走完 `2→3→4→5` 就测不到评价链路。

---

## 第 2 层：页面渲染（22 项）

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
node tools/mp_live_walk.js
```

期望：`22 项，PASS 22，FAIL 0`

### 它做什么

清 token → 登录页 → 填手机号/验证码 → 进菜单 → 切分类
→ 套餐详情 → 菜品详情（口味）→ 加购 → 购物车 → 订单列表
→ 订单详情 → 地址页

每步截图存 `docs/screenshots/mp-live-*.png`。

### 跑完必须看截图

脚本只能验数据，**渲染歪了它不知道**。要人眼看的：

| 项 | 看什么 |
|---|---|
| tabBar 底色 | 应是米白 `#faf7f2`，不是默认灰 |
| rpx 换算 | 卡片圆角、间距、字号层级是否协调 |
| 图片裁切 | `aspectFill` 有没有把菜切得难看 |
| 长文本 | 菜名过长时会不会撑破卡片 |
| 空状态 | 没数据的分类有没有给提示 |

---

## 第 3 层：下单闭环（25 项）

```bash
node tools/mp_order_flow.js
```

期望：`25 项，PASS 25，FAIL 0`

### 它做什么

```
点「＋」加购 → 进购物车 → 点「提交订单」→ 自动跳订单详情
→ 点「立即支付」→ 商家接单/派送/完成 → 重新进详情
→ 点「去评价」→ 点第 5 颗星 → 点「提交评价」→ 后端 reviewed=true
```

**这是真点，不是打接口。** 验的是：

1. `onSubmit()` 拼的 payload 后端收得下
2. 提交后 `navigateTo` 跳转和 `data.orderId` 传递正确
3. 点支付后**后端状态真的变成 2**（不是只改前端显示）
4. 商家四步后 `reviewable` 翻 true
5. 点星提交后 `reviewed` **真的落库**

---

## 第 4 步：收尾

```bash
cd /d/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
cmd.exe /c "scripts\reset-demo-data.cmd"
```

必须做。三层脚本都会写库。

---

## 六类常见「假失败」（都是脚本的错，不是产品的错）

按遇到频率排序：

### 1. 字段名抄错（最高频）

| 脚本以为 | 实际 | 在哪 |
|---|---|---|
| `flavors` | `flavorGroups` | `dish.js` 做过映射 |
| `dishes` + `setmeals` | `items`（按 `kind` 区分） | `menu.js` 合并了 |
| 详情是扁平结构 | `{order, details, statusText}` | `order.js` |

**证明方法**：把实际对象 `console.log` 出来，比对页面 js 的 `setData`。

### 2. 判空假设错

Jackson `non_null` 会让 null 字段**整个不出现**。

```js
// 错
if (page.nextCursor !== null)      // undefined !== null → 永远 true
// 对
if (page && page.nextCursor)
```

### 3. 选择器猜错

```js
// 错：猜的，可能命中别的按钮
page.$$('.submit-btn, button, .btn')
// 对：抄 wxml
page.$$('.footer-btn')
```

### 4. 生命周期搞错

| 报错 | 原因 |
|---|---|
| `Failed connecting to ws://127.0.0.1:9421` | auto 命令退了，**重开 auto，不用重扫码** |
| `page.screenshot is not a function` | 在 `mp.screenshot()`，Page 上没有 |
| `this.load is not a function` | 跳转后旧 page 实例失效，用 `mp.reLaunch` |

### 5. 起始状态脏

上一轮跑完带着 token 停在别的页面。
脚本必须自己清：

```js
await mp.evaluate(() => {
  wx.removeStorageSync('yunshan_user_token')
  wx.removeStorageSync('yunshan_user_name')
})
await mp.reLaunch('/pages/login/login')
```

### 6. 业务规则没满足

例：直接对「待接单」的订单提交评价 → 后端拒绝「完成后才能评价」。

**这是业务规则，不是 bug。** 先走完 `2→3→4→5` 再评价。

---

## 判读结论

| 情况 | 结论 |
|---|---|
| 三层全绿 + 截图正常 | 可以交付 |
| 第 1 层红 | 数据链路坏了，先修这个 |
| 第 1 绿 2 红 | 渲染问题（样式/结构） |
| 三层绿但截图丑 | 这是**设计问题**，不是功能问题，单独处理 |
| 只有某层偶发红 | 看是不是起始状态脏（第 5 类假失败） |

---

## 输出格式

```
第 1 层：49/49 PASS
第 2 层：22/22 PASS
第 3 层：25/25 PASS
截图：11 张 mp-live-*，7 张 mp-flow-*（已人眼确认 tabBar 底色米白、rpx 正常）
数据：已复位
结论：可以交付
待验（模拟器不够）：真机 DPR 字体、scroll-view 手势、iPhone 安全区
```

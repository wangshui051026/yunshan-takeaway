# 推送到 GitHub（三条命令）

本地仓库已经准备好：**31 次提交、359 个文件、工作区干净、107 例测试全绿**。
唯一缺的是 GitHub 凭据 —— 这台机器上没有 PAT、没有 SSH key，DSH 的 GitHub MCP
用的是 App 集成（只能读写已有仓库，没有建仓权限，`POST /user/repos` 返回 403）。

## 方式一：网页建仓 + 推送（最快，不用配 token）

1. 打开 https://github.com/new
2. Repository name 填 `yunshan-takeaway`
3. **不要**勾 "Add a README file"（本地已有内容，勾了会冲突）
4. 点 Create repository
5. 回来执行：

```bash
cd D:/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
git push -u origin master
```

浏览器会弹 GitHub 登录窗口，登录后即完成。

> 如果 git 报 `schannel: server closed abruptly`，先执行一次：
> `git config --global http.sslBackend openssl`
> （这台机器的 git 只编了 schannel，若该命令无效则改用方式二）

## 方式二：用 Personal Access Token（最稳，适合脚本）

1. 打开 https://github.com/settings/tokens?type=beta
2. Generate new token → 勾 **Repository access: All repositories**
   权限勾 **Contents: Read and write** + **Administration: Read and write**
3. 复制 token（`github_pat_...`），然后：

```bash
cd D:/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
# 建仓（token 有 administration 权限时才需要这一步）
curl -X POST https://api.github.com/user/repos \
  -H "Authorization: Bearer <YOUR_TOKEN>" \
  -H "Accept: application/vnd.github+json" \
  -d '{"name":"yunshan-takeaway","description":"云膳外卖 · 在线外卖点餐平台","private":false}'

# 推送
git remote set-url origin https://<YOUR_TOKEN>@github.com/wangshui051026/yunshan-takeaway.git
git push -u origin master

# 推完把 token 从 remote 里去掉，别留在 .git/config
git remote set-url origin https://github.com/wangshui051026/yunshan-takeaway.git
```

## 方式三：有 token 但 git 网络有问题时，用 API 逐文件上传

```bash
cd D:/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
python tools/push_to_github.py <YOUR_TOKEN>
```

（脚本按 git 索引顺序调 GitHub Contents API，一次提交推完 359 个文件。
比 `git push` 慢，但完全不依赖 git 的 SSL 栈。）

## 当前状态

```
仓库路径   D:/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
分支       master
提交数     31
文件数     359
remote     origin → https://github.com/wangshui051026/yunshan-takeaway.git
源码包     D:/xxxxxxxxxxxxxxxxxx/yunshan-takeaway-src.zip（6.2MB，可直接拖到网页上传）
```

## 推之前想再确认一次质量

```bash
cd yunshan-backend && mvn test     # 应 107 例全绿，约 40 秒
```

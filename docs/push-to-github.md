# 上传到 GitHub（已完成）

## 结果

**仓库地址：https://github.com/wangshui051026/yunshan-takeaway**

- 33 次提交、377 个文件、master 分支
- 内容：三端源码 + 16 张表 DDL + 演示数据 + 107 例测试 + 文档 + 12 张截图

## 当初为什么连不上（诊断记录）

排查顺序与结论：

| 检查 | 结果 | 结论 |
|---|---|---|
| `curl https://github.com` | 200 | 网络通 |
| `curl https://api.github.com` | 200 | API 通 |
| `git ls-remote https://github.com/git/git.git` | 返回 commit sha | **git 协议也通** |
| `git config credential.helper` | 空 | **根因：没有凭据助手** |
| `ls $(git --exec-path) \| grep credential` | 只有 `git-credential-wincred.exe` | 该 Git 是定制的 niugit，**没打包 Git Credential Manager** |
| `curl /repos/.../yunshan-takeaway` | 404 | 仓库还不存在 |
| MCP `create_repository` | 403 | GitHub App 集成无 `administration` 权限 |

所以报错 `failed to execute prompt script (exit code 1)` / `could not read Username`
不是网络问题，是**没有任何地方能拿到凭据，且无 tty 弹不出认证框**。

## 最终怎么解决的

三步，都不需要交互式输入：

```bash
# 1. 建仓（用 PAT，scope 需要 repo）
curl -X POST https://api.github.com/user/repos \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"name":"yunshan-takeaway","private":false,"auto_init":false}'

# 2. 把 PAT 写进 Windows 凭据管理器（不是明文文件）
printf "protocol=https\nhost=github.com\nusername=<USER>\npassword=<TOKEN>\n" \
  | "$(git --exec-path)/git-credential-wincred.exe" store

# 3. 推送
git push -u origin master
```

`wincred` 把凭据存进「Windows 凭据管理器」而不是 `~/.git-credentials` 明文文件，
比 `credential.helper store` 安全。token 也没写进 remote URL 或 `.git/config`。

## 复现环境（换机器时注意）

- 本机 git 是 **niugit**（`git version 2.56.0.windows.4.niugit`），
  `git --exec-path` 指向 `~/.dsh/dsh-ops/shells/niubash-prepared/<hash>/winuxcmd/opt/niugit/mingw64/libexec/git-core`
- 它**不带 Git Credential Manager**，只有 `git-credential-wincred.exe`
- 标准 Git for Windows 安装包会带 GCM v3.x，那种环境下 `git push` 能自动弹浏览器登录

## 以后要推新提交

```bash
cd D:/xxxxxxxxxxxxxxxxxx/yunshan-takeaway
git add -A && git commit -m "..." && git push
```

凭据已在 Windows 凭据管理器里，不会再问。

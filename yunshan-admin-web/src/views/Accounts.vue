<template>
  <AppShell active="accounts">
    <div class="page">
      <!-- 控制带 -->
      <header class="hero">
        <span class="aura" aria-hidden="true"></span>

        <div class="hero-lead">
          <p class="eyebrow">账号权限</p>
          <div class="hero-num-row">
            <span class="hero-num">{{ accounts.length }}</span>
            <div class="hero-num-side">
              <span class="hero-unit">个后台账号</span>
              <span class="hero-sub">
                超级管理员 {{ superCount }}<span class="dot">·</span>运营 {{ accounts.length - superCount }}
              </span>
            </div>
          </div>
        </div>

        <div class="hero-actions">
          <button class="btn-new ys-pressable" type="button" @click="openCreate">
            <svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor"
                 stroke-width="2" stroke-linecap="round"><path d="M12 5v14M5 12h14" /></svg>
            新增账号
          </button>
        </div>
      </header>

      <p class="note">
        只有超级管理员能进这一页；停用即时生效，已登录的会话下一次请求就会被拒。
      </p>

      <section class="board" aria-label="账号列表">
        <div class="board-head">
          <span class="col-who">账号</span>
          <span class="col-role">角色</span>
          <span class="col-phone">手机号</span>
          <span class="col-login">最后登录</span>
          <span class="col-status">状态</span>
          <span class="col-ops">操作</span>
        </div>

        <div v-if="loading" class="skeleton-rows">
          <div v-for="i in 3" :key="i" class="skeleton-row"></div>
        </div>

        <article
          v-for="(a, i) in accounts"
          v-else
          :key="a.id"
          class="row"
          :class="{ 'is-off': a.status === 0 }"
          :style="{ '--i': i }"
        >
          <div class="cell-who">
            <span class="avatar" :class="{ 'is-super': a.role === 1 }">{{ (a.name || '?').slice(0, 1) }}</span>
            <span class="who-text">
              <strong>{{ a.name }}<em v-if="a.id === myId" class="me">我</em></strong>
              <small>{{ a.username }}</small>
            </span>
          </div>

          <div class="cell-role">
            <span class="role-pill" :class="a.role === 1 ? 'is-super' : 'is-op'">
              {{ a.role === 1 ? '超级管理员' : '运营' }}
            </span>
          </div>

          <div class="cell-phone">{{ a.phone || '—' }}</div>

          <div class="cell-login">{{ loginText(a.lastLoginTime) }}</div>

          <div class="cell-status">
            <button
              type="button"
              class="toggle"
              :class="{ 'is-on': a.status === 1 }"
              :disabled="busyId === a.id || a.id === myId"
              :title="a.id === myId ? '不能停用自己' : ''"
              @click="toggleStatus(a)"
            >
              <span class="track"><span class="knob"></span></span>
              <span class="toggle-text">{{ a.status === 1 ? '启用' : '停用' }}</span>
            </button>
          </div>

          <div class="cell-ops">
            <button type="button" class="op" @click="openEdit(a)">编辑</button>
            <button type="button" class="op" @click="openPassword(a)">改密码</button>
            <button type="button" class="op is-danger" :disabled="a.id === myId" @click="remove(a)">删除</button>
          </div>
        </article>
      </section>
    </div>

    <!-- 新增/编辑 -->
    <transition name="fade">
      <div v-if="formVisible" class="modal" role="dialog" aria-modal="true">
        <div class="backdrop" @click.self="closeForm"></div>
        <div class="card">
          <header class="card-head">
            <h3>{{ form.id ? '编辑账号' : '新增账号' }}</h3>
            <p class="sub">{{ form.id ? '登录名可改，但不能和别的账号重复' : '密码至少 6 位，创建后请让本人首次登录时修改' }}</p>
          </header>

          <div class="card-body">
            <label class="field">
              <span class="label">登录名</span>
              <input v-model.trim="form.username" class="input" maxlength="32" placeholder="字母、数字、下划线" />
            </label>

            <label class="field">
              <span class="label">姓名</span>
              <input v-model.trim="form.name" class="input" maxlength="32" placeholder="真实姓名" />
            </label>

            <label class="field">
              <span class="label">手机号</span>
              <input v-model.trim="form.phone" class="input" maxlength="11" placeholder="选填" />
            </label>

            <label v-if="!form.id" class="field">
              <span class="label">初始密码</span>
              <input v-model="form.password" class="input" type="password" maxlength="32" placeholder="至少 6 位" />
            </label>

            <div class="field">
              <span class="label">角色</span>
              <div class="role-choices">
                <button
                  v-for="opt in roles"
                  :key="opt.value"
                  type="button"
                  class="role-choice"
                  :class="{ 'is-on': form.role === opt.value }"
                  :disabled="form.id === myId && opt.value === 2"
                  @click="form.role = opt.value"
                >
                  <strong>{{ opt.label }}</strong>
                  <small>{{ opt.hint }}</small>
                </button>
              </div>
            </div>
          </div>

          <footer class="card-foot">
            <span v-if="formError" class="form-error">{{ formError }}</span>
            <div class="foot-actions">
              <button class="btn-ghost ys-pressable" type="button" :disabled="saving" @click="closeForm">取消</button>
              <button class="btn-primary ys-pressable" type="button" :disabled="saving" @click="save">
                {{ saving ? '保存中…' : '保存' }}
              </button>
            </div>
          </footer>
        </div>
      </div>
    </transition>

    <!-- 改密码 -->
    <transition name="fade">
      <div v-if="pwdVisible" class="modal" role="dialog" aria-modal="true">
        <div class="backdrop" @click.self="closePwd"></div>
        <div class="card is-narrow">
          <header class="card-head">
            <h3>重置密码</h3>
            <p class="sub">为「{{ pwdTarget ? pwdTarget.name : '' }}」设置新密码，旧密码立即失效。</p>
          </header>
          <div class="card-body">
            <label class="field">
              <span class="label">新密码</span>
              <input v-model="password" class="input" type="password" maxlength="32" placeholder="至少 6 位" />
            </label>
          </div>
          <footer class="card-foot">
            <span v-if="pwdError" class="form-error">{{ pwdError }}</span>
            <div class="foot-actions">
              <button class="btn-ghost ys-pressable" type="button" :disabled="savingPwd" @click="closePwd">取消</button>
              <button class="btn-primary ys-pressable" type="button" :disabled="savingPwd" @click="savePassword">
                {{ savingPwd ? '提交中…' : '确认重置' }}
              </button>
            </div>
          </footer>
        </div>
      </div>
    </transition>
  </AppShell>
</template>

<script>
import AppShell from '../components/AppShell.vue'
import { toastSuccess, toastError } from '../utils/toast'
import {
  listAccounts, createAccount, updateAccount, setAccountStatus, resetAccountPassword, deleteAccount
} from '../api/admin'
import { ID_KEY } from '../api/request'

const emptyForm = () => ({ id: null, username: '', name: '', phone: '', password: '', role: 2, status: 1 })

export default {
  name: 'Accounts',
  components: { AppShell },
  data () {
    return {
      accounts: [],
      loading: true,
      busyId: null,
      formVisible: false,
      saving: false,
      form: emptyForm(),
      formError: '',
      pwdVisible: false,
      pwdTarget: null,
      password: '',
      pwdError: '',
      savingPwd: false,
      roles: [
        { value: 1, label: '超级管理员', hint: '含账号管理' },
        { value: 2, label: '运营', hint: '只能看数据' }
      ]
    }
  },
  computed: {
    myId () {
      return Number(localStorage.getItem(ID_KEY) || 0)
    },
    superCount () {
      return this.accounts.filter(a => a.role === 1).length
    }
  },
  created () {
    this.load()
  },
  methods: {
    /** 后端 LocalDateTime 是 ISO（2026-11-27T14:21:42），直接显示会带个 T */
    loginText (value) {
      if (!value) return '从未登录'
      const text = String(value).replace('T', ' ')
      return text.slice(5, 16)
    },

    async load () {
      this.loading = true
      try {
        this.accounts = await listAccounts()
      } catch (e) {
        // 请求层已提示（403 时会说明只有超管能进）
      } finally {
        this.loading = false
      }
    },

    openCreate () {
      this.form = emptyForm()
      this.formError = ''
      this.formVisible = true
    },

    openEdit (a) {
      this.form = {
        id: a.id, username: a.username, name: a.name, phone: a.phone || '',
        password: '', role: a.role, status: a.status
      }
      this.formError = ''
      this.formVisible = true
    },

    closeForm () {
      if (this.saving) return
      this.formVisible = false
    },

    async save () {
      if (this.saving) return
      this.formError = ''
      if (!this.form.username) return (this.formError = '请填写登录名')
      if (!this.form.name) return (this.formError = '请填写姓名')
      if (!this.form.id && (!this.form.password || this.form.password.length < 6)) {
        return (this.formError = '初始密码至少 6 位')
      }
      const payload = {
        username: this.form.username,
        name: this.form.name,
        phone: this.form.phone || '',
        role: this.form.role,
        status: this.form.status
      }
      if (!this.form.id) payload.password = this.form.password

      this.saving = true
      try {
        if (this.form.id) {
          await updateAccount(this.form.id, payload)
          toastSuccess('已保存')
        } else {
          await createAccount(payload)
          toastSuccess('已新增：' + payload.username)
        }
        this.formVisible = false
        await this.load()
      } catch (e) {
        this.formError = (e && e.message) || '保存失败'
      } finally {
        this.saving = false
      }
    },

    async toggleStatus (a) {
      if (this.busyId) return
      this.busyId = a.id
      const next = a.status === 1 ? 0 : 1
      try {
        const updated = await setAccountStatus(a.id, next)
        a.status = updated.status
        toastSuccess(next === 1 ? '已启用：' + a.name : '已停用：' + a.name)
      } catch (e) {
        // 失败保持原状
      } finally {
        this.busyId = null
      }
    },

    openPassword (a) {
      this.pwdTarget = a
      this.password = ''
      this.pwdError = ''
      this.pwdVisible = true
    },

    closePwd () {
      if (this.savingPwd) return
      this.pwdVisible = false
    },

    async savePassword () {
      if (!this.password || this.password.length < 6) {
        this.pwdError = '密码至少 6 位'
        return
      }
      this.savingPwd = true
      try {
        await resetAccountPassword(this.pwdTarget.id, this.password)
        toastSuccess('密码已重置：' + this.pwdTarget.name)
        this.pwdVisible = false
      } catch (e) {
        this.pwdError = (e && e.message) || '重置失败'
      } finally {
        this.savingPwd = false
      }
    },

    remove (a) {
      if (!window.confirm(`删除账号「${a.name}」（${a.username}）？删除后该账号立即无法登录。`)) return
      deleteAccount(a.id)
        .then(() => {
          this.accounts = this.accounts.filter(x => x.id !== a.id)
          toastSuccess('已删除：' + a.name)
        })
        .catch(() => {})
    }
  }
}
</script>

<style scoped>
.page {
  max-width: 1320px;
  margin: 0 auto;
  padding: var(--space-6);
}

.hero {
  position: relative;
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-6);
  padding: var(--space-6);
  border-radius: var(--r-lg);
  background: linear-gradient(180deg, #1c1712 0%, var(--ink-900) 62%, #100d0a 100%);
  color: #f4efe8;
  box-shadow: var(--sh-lg);
  overflow: hidden;
  isolation: isolate;
}

.aura {
  position: absolute;
  right: -14%;
  top: -50%;
  width: 50%;
  aspect-ratio: 1;
  border-radius: 50%;
  background: radial-gradient(circle at 50% 50%, rgba(200, 69, 43, 0.32), transparent 66%);
  filter: blur(38px);
  z-index: -1;
  pointer-events: none;
}

.eyebrow {
  font-size: var(--fs-micro);
  letter-spacing: 0.14em;
  text-transform: uppercase;
  color: rgba(246, 241, 233, 0.4);
}

.hero-num-row {
  display: flex;
  align-items: baseline;
  gap: var(--space-3);
  margin-top: 10px;
}

.hero-num {
  font-family: var(--font-serif);
  font-size: clamp(44px, 5vw, 62px);
  line-height: 0.92;
  letter-spacing: -0.03em;
  color: #fff;
  font-variant-numeric: tabular-nums;
}

.hero-num-side {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.hero-unit {
  font-size: 13px;
  color: rgba(246, 241, 233, 0.62);
}

.hero-sub {
  font-size: 11.5px;
  color: rgba(246, 241, 233, 0.34);
}

.hero-sub .dot {
  margin: 0 6px;
}

.btn-new {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 36px;
  padding: 0 16px;
  border-radius: var(--r-full);
  background: linear-gradient(180deg, #dc6248, var(--ember-500) 62%, var(--ember-600));
  color: #fff;
  font-size: 12.5px;
  font-weight: 650;
  box-shadow: var(--sh-ember);
}

.note {
  margin-top: var(--space-4);
  font-size: 11.5px;
  color: var(--ink-400);
}

/* 列表 */
.board {
  margin-top: var(--space-3);
  background: var(--card);
  border-radius: var(--r-lg);
  box-shadow: var(--sh-sm), inset 0 0 0 1px var(--line-soft);
  overflow: hidden;
}

.board-head,
.row {
  display: grid;
  grid-template-columns: minmax(0, 1.6fr) 118px 132px minmax(0, 1fr) 96px 172px;
  align-items: center;
  gap: var(--space-3);
  padding: 0 var(--space-4);
}

.board-head {
  height: 38px;
  font-size: 10.5px;
  letter-spacing: 0.1em;
  text-transform: uppercase;
  color: var(--ink-400);
  background: var(--surface-2);
  border-bottom: 1px solid var(--line-soft);
}

.row {
  min-height: 64px;
  padding-top: 10px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--line-soft);
  animation: row-in var(--duration-slow) var(--ease-smooth-out) both;
  animation-delay: calc(var(--i) * 30ms);
}

.row:last-child {
  border-bottom: 0;
}

.row.is-off {
  opacity: 0.62;
}

@keyframes row-in {
  from { opacity: 0; transform: translateY(5px); }
  to { opacity: 1; transform: translateY(0); }
}

.cell-who {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.avatar {
  flex: none;
  width: 34px;
  height: 34px;
  border-radius: var(--r-full);
  display: grid;
  place-items: center;
  background: var(--surface-2);
  box-shadow: inset 0 0 0 1px var(--line);
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-700);
}

.avatar.is-super {
  background: var(--ember-050);
  box-shadow: inset 0 0 0 1px rgba(200, 69, 43, 0.24);
  color: var(--ember-700);
}

.who-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.who-text strong {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13.5px;
  font-weight: 620;
  color: var(--ink-900);
}

.me {
  font-style: normal;
  font-size: 9.5px;
  padding: 1px 5px;
  border-radius: var(--r-full);
  background: var(--ok-100, #e6f2ec);
  color: var(--ok-700);
}

.who-text small {
  font-size: 11.5px;
  color: var(--ink-400);
  font-family: var(--font-mono, ui-monospace, monospace);
}

.role-pill {
  display: inline-block;
  padding: 2px 9px;
  border-radius: var(--r-full);
  font-size: 11px;
}

.role-pill.is-super {
  background: var(--ember-050);
  color: var(--ember-700);
}

.role-pill.is-op {
  background: var(--surface-2);
  color: var(--ink-500);
  box-shadow: inset 0 0 0 1px var(--line-soft);
}

.cell-phone,
.cell-login {
  font-size: 12px;
  color: var(--ink-600);
  font-variant-numeric: tabular-nums;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cell-login {
  color: var(--ink-500);
}

.toggle {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 11.5px;
  color: var(--ink-400);
}

.toggle .track {
  position: relative;
  width: 32px;
  height: 18px;
  border-radius: var(--r-full);
  background: var(--line-strong);
  transition: background-color var(--dur-2) var(--ease-out-quart);
}

.toggle .knob {
  position: absolute;
  top: 2px;
  left: 2px;
  width: 14px;
  height: 14px;
  border-radius: var(--r-full);
  background: #fff;
  box-shadow: 0 1px 2px rgba(20, 17, 14, 0.25);
  transition: transform var(--dur-2) var(--ease-out-expo);
}

.toggle.is-on {
  color: var(--ok-700);
}

.toggle.is-on .track {
  background: var(--ok-600);
}

.toggle.is-on .knob {
  transform: translateX(14px);
}

.toggle:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.cell-ops {
  display: flex;
  align-items: center;
  gap: 2px;
  justify-content: flex-end;
}

.op {
  height: 28px;
  padding: 0 8px;
  border-radius: var(--r-sm);
  font-size: 12px;
  color: var(--ink-600);
}

.op:hover {
  background: var(--surface-2);
  color: var(--ink-900);
}

.op.is-danger:hover {
  background: rgba(200, 69, 43, 0.09);
  color: var(--ember-700);
}

.op:disabled {
  opacity: 0.4;
}

.skeleton-rows {
  padding: var(--space-2) 0;
}

.skeleton-row {
  height: 40px;
  margin: 12px var(--space-4);
  border-radius: var(--r-sm);
  background: linear-gradient(90deg, var(--surface-2) 25%, rgba(240, 232, 220, 0.4) 37%, var(--surface-2) 63%);
  background-size: 400% 100%;
  animation: shimmer 1.4s ease-in-out infinite;
}

@keyframes shimmer {
  from { background-position: 100% 0; }
  to { background-position: 0 0; }
}

/* 弹窗 */
.modal {
  position: fixed;
  inset: 0;
  display: grid;
  place-items: center;
  z-index: var(--z-backdrop);
  padding: var(--space-4);
}

.backdrop {
  position: absolute;
  inset: 0;
  background: rgba(20, 17, 14, 0.44);
  backdrop-filter: blur(2px);
}

.card {
  position: relative;
  width: min(520px, 100%);
  max-height: 92vh;
  overflow-y: auto;
  background: var(--card);
  border-radius: var(--r-lg);
  box-shadow: 0 24px 64px -28px rgba(20, 17, 14, 0.55);
}

.card.is-narrow {
  width: min(420px, 100%);
}

.card-head {
  padding: var(--space-5) var(--space-5) var(--space-3);
  border-bottom: 1px solid var(--line-soft);
}

.card-head h3 {
  font-family: var(--font-serif);
  font-size: 20px;
  color: var(--ink-900);
}

.card-head .sub {
  margin-top: 6px;
  font-size: 11.5px;
  line-height: 1.6;
  color: var(--ink-400);
}

.card-body {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  padding: var(--space-4) var(--space-5);
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.label {
  font-size: 11.5px;
  color: var(--ink-500);
}

.input {
  height: 38px;
  padding: 0 11px;
  border: 0;
  border-radius: var(--r-md);
  background: var(--surface);
  box-shadow: inset 0 0 0 1px var(--line);
  font-size: 13px;
  color: var(--ink-900);
  outline: none;
}

.input:focus {
  background: var(--card);
  box-shadow: inset 0 0 0 1px var(--ember-500), 0 0 0 3px rgba(200, 69, 43, 0.12);
}

.role-choices {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--space-2);
}

.role-choice {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 10px 12px;
  border-radius: var(--r-md);
  background: var(--surface);
  box-shadow: inset 0 0 0 1px var(--line);
  text-align: left;
}

.role-choice strong {
  font-size: 12.5px;
  color: var(--ink-800);
}

.role-choice small {
  font-size: 10.5px;
  color: var(--ink-400);
}

.role-choice.is-on {
  background: var(--ember-050);
  box-shadow: inset 0 0 0 1px var(--ember-500);
}

.role-choice.is-on strong {
  color: var(--ember-700);
}

.role-choice:disabled {
  opacity: 0.5;
}

.card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-5);
  border-top: 1px solid var(--line-soft);
  background: var(--surface);
}

.foot-actions {
  display: flex;
  gap: var(--space-2);
  margin-left: auto;
}

.form-error {
  font-size: 11.5px;
  color: var(--ember-700);
}

.btn-ghost {
  height: 36px;
  padding: 0 14px;
  border-radius: var(--r-md);
  box-shadow: inset 0 0 0 1px var(--line);
  font-size: 12.5px;
  color: var(--ink-600);
}

.btn-primary {
  height: 36px;
  padding: 0 18px;
  border-radius: var(--r-md);
  background: linear-gradient(180deg, #dc6248, var(--ember-500) 62%, var(--ember-600));
  color: #fff;
  font-size: 12.5px;
  font-weight: 650;
  box-shadow: var(--sh-ember);
}

.btn-primary:disabled,
.btn-ghost:disabled {
  opacity: 0.6;
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity var(--dur-2) var(--ease-out-quart);
}

.fade-enter,
.fade-leave-to {
  opacity: 0;
}

@media (max-width: 1040px) {
  .board-head {
    display: none;
  }

  .row {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto;
    gap: 8px 12px;
    padding: var(--space-4);
  }

  .cell-who { grid-column: 1; }
  .cell-status { grid-column: 2; justify-self: end; }
  .cell-role,
  .cell-phone,
  .cell-login { grid-column: 1 / -1; }
  .cell-ops { grid-column: 1 / -1; justify-self: end; }
}

@media (max-width: 640px) {
  .page {
    padding: var(--space-4);
  }

  .hero {
    flex-direction: column;
    align-items: stretch;
    gap: var(--space-4);
  }

  .hero-actions {
    justify-content: flex-end;
  }

  .role-choices {
    grid-template-columns: 1fr;
  }
}
</style>

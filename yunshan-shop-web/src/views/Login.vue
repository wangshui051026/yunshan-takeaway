<template>
  <div class="login">
    <!-- 左侧品牌区：大字号衬线 + 克制的品牌陈述 -->
    <section class="brand-panel" aria-hidden="true">
      <span class="aura" aria-hidden="true"></span>

      <div class="brand-top">
        <span class="wordmark serif">云膳</span>
        <span class="wordmark-sub">YUNSHAN</span>
      </div>

      <div class="brand-mid">
        <h1 class="headline serif">一日三餐<br />值得认真对待</h1>
        <p class="lede">接单、派送、完成 —— 从顾客下单到餐到手上，每一步都在这一屏里。</p>
      </div>

      <ul class="features">
        <li>
          <span class="fnum serif">01</span>
          <span class="ftext">新单实时可见，超时自动关单</span>
        </li>
        <li>
          <span class="fnum serif">02</span>
          <span class="ftext">状态单向流转，不会点错串单</span>
        </li>
        <li>
          <span class="fnum serif">03</span>
          <span class="ftext">金额由服务端重算，改不了价</span>
        </li>
      </ul>

      <div class="brand-foot">
        <span>云膳小馆 · 商家工作台</span>
        <span class="dot" aria-hidden="true"></span>
        <span>v1.0</span>
      </div>
    </section>

    <!-- 右侧登录表单 -->
    <section class="form-panel">
      <div class="form-inner">
        <div class="mobile-brand">
          <span class="wordmark serif">云膳</span>
          <span class="wordmark-sub">YUNSHAN</span>
        </div>

        <div class="form-head">
          <p class="eyebrow">商家登录</p>
          <h2>欢迎回来</h2>
          <p class="sub">登录后开始处理今天的订单</p>
        </div>

        <form class="form" @submit.prevent="submit" novalidate>
          <label class="field-group">
            <span class="f-label">账号</span>
            <input
              v-model.trim="form.username"
              class="field"
              type="text"
              autocomplete="username"
              placeholder="商家账号"
              :aria-invalid="!!errors.username"
              @input="errors.username = ''"
            />
            <span v-if="errors.username" class="f-error">{{ errors.username }}</span>
          </label>

          <label class="field-group">
            <span class="f-label">密码</span>
            <div class="password">
              <input
                v-model="form.password"
                class="field"
                :type="showPassword ? 'text' : 'password'"
                autocomplete="current-password"
                placeholder="登录密码"
                :aria-invalid="!!errors.password"
                @input="errors.password = ''"
              />
              <button
                type="button"
                class="peek"
                :aria-label="showPassword ? '隐藏密码' : '显示密码'"
                @click="showPassword = !showPassword"
              >
                {{ showPassword ? '隐藏' : '显示' }}
              </button>
            </div>
            <span v-if="errors.password" class="f-error">{{ errors.password }}</span>
          </label>

          <button class="btn btn-primary submit" type="submit" :disabled="loading">
            <span v-if="loading" class="spinner" aria-hidden="true"></span>
            {{ loading ? '正在登录' : '进入工作台' }}
          </button>
        </form>

        <div class="demo">
          <span class="demo-tag">演示账号</span>
          <code>shop01</code>
          <span class="slash">/</span>
          <code>123456</code>
          <button class="demo-fill" type="button" @click="fillDemo">一键填入</button>
        </div>
      </div>
    </section>
  </div>
</template>

<script>
import { login } from '../api/shop'
import { TOKEN_KEY, NAME_KEY } from '../api/request'
import { toastSuccess } from '../utils/toast'

export default {
  name: 'LoginView',
  data () {
    return {
      loading: false,
      showPassword: false,
      form: { username: 'shop01', password: '123456' },
      errors: { username: '', password: '' }
    }
  },
  methods: {
    fillDemo () {
      this.form.username = 'shop01'
      this.form.password = '123456'
      this.errors = { username: '', password: '' }
    },
    validate () {
      let ok = true
      if (!this.form.username) {
        this.errors.username = '请输入商家账号'
        ok = false
      }
      if (!this.form.password) {
        this.errors.password = '请输入密码'
        ok = false
      }
      return ok
    },
    submit () {
      if (this.loading || !this.validate()) return
      this.loading = true
      login(this.form.username, this.form.password)
        .then(data => {
          localStorage.setItem(TOKEN_KEY, data.token)
          localStorage.setItem(NAME_KEY, data.name || this.form.username)
          toastSuccess('欢迎回来，' + (data.name || this.form.username))
          this.$router.replace('/orders')
        })
        .catch(() => {})
        .finally(() => {
          this.loading = false
        })
    }
  }
}
</script>

<style scoped>
.login {
  min-height: 100vh;
  display: grid;
  grid-template-columns: minmax(0, 1.05fr) minmax(0, 1fr);
}

/* ---------------- 品牌区 ---------------- */
.brand-panel {
  position: relative;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: var(--space-6);
  padding: var(--space-7) var(--space-7) var(--space-6);
  background: var(--ink-900);
  color: #f4efe8;
  overflow: hidden;
}

/* 点睛：底部一团缓慢漂移的朱橙光，让深色面有温度 */
.aura {
  position: absolute;
  left: -34%;
  bottom: -58%;
  width: 118%;
  aspect-ratio: 1;
  border-radius: 50%;
  background: radial-gradient(
    circle at 50% 50%,
    rgba(200, 69, 43, 0.55),
    rgba(200, 69, 43, 0.16) 44%,
    transparent 68%
  );
  filter: blur(44px);
  animation: glow-drift 22s var(--ease-in-out) infinite;
  z-index: 0;
  pointer-events: none;
}

/* 极细斜线纹理，替代无意义的渐变光斑 */
.brand-panel::after {
  z-index: 0;
  content: '';
  position: absolute;
  inset: 0;
  background-image: repeating-linear-gradient(
    115deg,
    rgba(244, 239, 232, 0.045) 0 1px,
    transparent 1px 14px
  );
  pointer-events: none;
}

.brand-top {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: baseline;
  gap: 10px;
  animation: rise-in var(--duration-slow) var(--ease-smooth-out) both;
  animation-delay: 40ms;
}

.wordmark {
  font-size: 22px;
  letter-spacing: 0.16em;
}

.wordmark-sub {
  font-size: 10px;
  letter-spacing: 0.42em;
  color: rgba(244, 239, 232, 0.45);
}

.brand-mid {
  position: relative;
  z-index: 1;
  max-width: 460px;
  animation: rise-in var(--duration-slow) var(--ease-smooth-out) both;
  animation-delay: 120ms;
}

.headline {
  font-size: clamp(34px, 4.4vw, 56px);
  line-height: 1.14;
  font-weight: 500;
  letter-spacing: 0.01em;
  margin: 0;
}

.lede {
  margin-top: var(--space-5);
  font-size: 13.5px;
  line-height: 1.8;
  color: rgba(244, 239, 232, 0.62);
  max-width: 360px;
}

.features {
  position: relative;
  z-index: 1;
  list-style: none;
  margin: 0;
  padding: var(--space-5) 0 0;
  border-top: 1px solid rgba(244, 239, 232, 0.12);
  display: flex;
  flex-direction: column;
  gap: 12px;
  max-width: 420px;
  animation: rise-in var(--duration-slow) var(--ease-smooth-out) both;
  animation-delay: 200ms;
}

.features li {
  display: flex;
  align-items: baseline;
  gap: 14px;
}

.fnum {
  font-size: 12px;
  color: #ff9d82;
  letter-spacing: 0.08em;
}

.ftext {
  font-size: 13px;
  color: rgba(244, 239, 232, 0.72);
}

.brand-foot {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 11px;
  letter-spacing: 0.06em;
  color: rgba(244, 239, 232, 0.35);
  animation: rise-in var(--duration-slow) var(--ease-smooth-out) both;
  animation-delay: 280ms;
}

.dot {
  width: 3px;
  height: 3px;
  border-radius: var(--r-full);
  background: currentColor;
}

/* ---------------- 表单区 ---------------- */
.form-panel {
  display: grid;
  place-items: center;
  min-width: 0;
  padding: var(--space-6) var(--space-5);
  background: var(--paper);
}

.form-inner {
  width: 100%;
  max-width: 400px;
  min-width: 0;
  animation: rise-in var(--duration-slow) var(--ease-smooth-out) both;
  animation-delay: 160ms;
}

.mobile-brand {
  display: none;
}

.eyebrow {
  font-size: 11px;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--ember-600);
}

.form-head h2 {
  margin-top: 8px;
  font-size: 26px;
  letter-spacing: -0.01em;
  color: var(--ink-900);
}

.sub {
  margin-top: 6px;
  font-size: 13px;
  color: var(--ink-400);
}

.form {
  margin-top: var(--space-6);
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.field-group {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.f-label {
  font-size: 12px;
  font-weight: 600;
  color: var(--ink-600);
  letter-spacing: 0.02em;
}

.field {
  height: 44px;
}

.password {
  position: relative;
}

.password .field {
  padding-right: 58px;
}

.peek {
  position: absolute;
  right: 6px;
  top: 6px;
  height: 32px;
  padding: 0 10px;
  border-radius: var(--r-sm);
  font-size: 12px;
  color: var(--ink-400);
  transition: background-color var(--dur-1) var(--ease-out-quart), color var(--dur-1) var(--ease-out-quart);
}

.peek:hover {
  background: var(--neutral-050);
  color: var(--ink-700);
}

.f-error {
  font-size: 12px;
  color: var(--danger-600);
}

.submit {
  height: 46px;
  margin-top: var(--space-2);
  font-size: 14px;
}

.spinner {
  width: 14px;
  height: 14px;
  border-radius: var(--r-full);
  border: 2px solid rgba(255, 255, 255, 0.4);
  border-top-color: #fff;
  animation: spin 0.7s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

.demo {
  margin-top: var(--space-5);
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 10px 12px;
  border: 1px dashed var(--line-strong);
  border-radius: var(--r-md);
  font-size: 12px;
  color: var(--ink-500);
}

.demo-tag {
  font-size: 10.5px;
  letter-spacing: 0.08em;
  color: var(--ink-400);
}

.demo code {
  font-family: var(--font-mono);
  font-size: 12px;
  color: var(--ink-800);
  background: var(--surface);
  border-radius: var(--r-sm);
  padding: 2px 6px;
  box-shadow: inset 0 0 0 1px var(--line);
}

.slash {
  color: var(--ink-300);
}

.demo-fill {
  margin-left: auto;
  font-size: 12px;
  color: var(--ember-600);
  font-weight: 600;
  padding: 2px 4px;
  border-radius: var(--r-sm);
}

.demo-fill:hover {
  background: var(--ember-050);
}

/* ---------------- 响应式 ---------------- */
@media (max-width: 900px) {
  .login {
    grid-template-columns: minmax(0, 1fr);
  }

  .brand-panel {
    display: none;
  }

  .mobile-brand {
    display: flex;
    align-items: baseline;
    gap: 8px;
    margin-bottom: var(--space-5);
  }

  .mobile-brand .wordmark {
    color: var(--ink-900);
    font-size: 20px;
    letter-spacing: 0.14em;
  }

  .mobile-brand .wordmark-sub {
    font-size: 9px;
    letter-spacing: 0.4em;
    color: var(--ink-400);
  }

  .form-panel {
    min-height: 100vh;
    align-items: center;
    padding: var(--space-5);
    background:
      radial-gradient(900px 420px at 50% -20%, rgba(200, 69, 43, 0.08), transparent 65%),
      var(--paper);
  }

  .form-inner {
    width: min(400px, 100%);
  }
}
</style>

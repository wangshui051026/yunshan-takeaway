<template>
  <transition name="fade">
    <div v-if="visible" class="modal" role="dialog" aria-modal="true" :aria-label="title">
      <div class="backdrop" @click.self="close"></div>
      <div class="card">
        <header class="head">
          <h3>{{ title }}</h3>
          <p class="sub">订单 <span class="mono">{{ number }}</span> {{ hint }}</p>
        </header>

        <div class="body">
          <label class="f-label" for="reject-reason">{{ label }}</label>
          <textarea
            id="reject-reason"
            ref="input"
            v-model.trim="reason"
            class="textarea"
            rows="3"
            maxlength="80"
            :placeholder="placeholder"
            @keydown.esc="close"
          ></textarea>
          <div class="meta">
            <span v-if="error" class="error">{{ error }}</span>
            <span class="count tnum">{{ reason.length }}/80</span>
          </div>
        </div>

        <footer class="foot">
          <button class="btn btn-quiet" :disabled="loading" @click="close">取消</button>
          <button class="btn btn-danger-solid" :disabled="loading" @click="submit">
            <span v-if="loading" class="spinner" aria-hidden="true"></span>
            {{ loading ? '处理中' : confirmText }}
          </button>
        </footer>
      </div>
    </div>
  </transition>
</template>

<script>
export default {
  name: 'ReasonDialog',
  props: {
    visible: { type: Boolean, default: false },
    number: { type: String, default: '' },
    loading: { type: Boolean, default: false },
    title: { type: String, default: '确认拒单' },
    hint: { type: String, default: '将转为「已退款」，顾客会看到原因。' },
    label: { type: String, default: '拒单原因' },
    placeholder: { type: String, default: '例如：该菜品已售完，建议换一份' },
    confirmText: { type: String, default: '确认拒单' }
  },
  data () {
    return {
      reason: '',
      error: ''
    }
  },
  watch: {
    visible (open) {
      if (open) {
        this.reason = ''
        this.error = ''
        this.$nextTick(() => {
          if (this.$refs.input) this.$refs.input.focus()
        })
      }
    }
  },
  methods: {
    close () {
      if (this.loading) return
      this.$emit('update:visible', false)
      this.$emit('close')
    },
    submit () {
      if (!this.reason) {
        this.error = '请填写拒单原因'
        return
      }
      this.error = ''
      this.$emit('confirm', this.reason)
    }
  }
}
</script>

<style scoped>
.modal {
  position: fixed;
  inset: 0;
  z-index: calc(var(--z-drawer) + 5);
  display: grid;
  place-items: center;
  padding: var(--space-4);
}

.backdrop {
  position: absolute;
  inset: 0;
  background: rgba(20, 17, 14, 0.38);
}

.card {
  position: relative;
  width: min(420px, 100%);
  background: var(--surface);
  border-radius: var(--r-lg);
  box-shadow: var(--sh-lg);
  overflow: hidden;
}

.head {
  padding: var(--space-5) var(--space-5) var(--space-3);
}

.head h3 {
  font-size: 17px;
  color: var(--ink-900);
}

.sub {
  margin-top: 6px;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--ink-400);
}

.body {
  padding: 0 var(--space-5) var(--space-4);
}

.f-label {
  display: block;
  font-size: 12px;
  font-weight: 600;
  color: var(--ink-600);
  margin-bottom: 6px;
}

.textarea {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: var(--r-sm);
  background: var(--surface);
  font: inherit;
  font-size: 13px;
  line-height: 1.6;
  color: var(--ink-800);
  resize: vertical;
  transition: border-color var(--dur-1) var(--ease-out-quart), box-shadow var(--dur-2) var(--ease-out-quart);
}

.textarea::placeholder {
  color: var(--ink-300);
}

.textarea:focus {
  outline: none;
  border-color: var(--ember-400);
  box-shadow: 0 0 0 3px var(--ember-050);
}

.meta {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
  margin-top: 6px;
  font-size: 11.5px;
}

.error {
  color: var(--danger-600);
}

.count {
  margin-left: auto;
  color: var(--ink-300);
}

.foot {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  padding: var(--space-4) var(--space-5);
  background: var(--surface-2);
  border-top: 1px solid var(--line);
}

.btn-danger-solid {
  background: var(--danger-600);
  color: #fff;
}

.btn-danger-solid:hover {
  background: var(--danger-700);
}

.spinner {
  width: 13px;
  height: 13px;
  border-radius: var(--r-full);
  border: 2px solid rgba(255, 255, 255, 0.45);
  border-top-color: #fff;
  animation: spin 0.7s linear infinite;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity var(--dur-2) var(--ease-out-quart);
}

.fade-enter,
.fade-leave-to {
  opacity: 0;
}
</style>

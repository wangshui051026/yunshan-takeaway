import Vue from 'vue'

/**
 * 极简 toast：Vue.observable 做状态，ToastHost 负责渲染。
 * 不引第三方，避免为了一个提示把整个组件库打进包里。
 */
export const toastState = Vue.observable({ items: [] })

let seq = 0
const MAX_VISIBLE = 3

export function dismissToast (id) {
  const index = toastState.items.findIndex(item => item.id === id)
  if (index > -1) {
    toastState.items.splice(index, 1)
  }
}

export function toast (message, type = 'info', duration = 2800) {
  const id = ++seq
  toastState.items.push({ id, message, type })
  while (toastState.items.length > MAX_VISIBLE) {
    toastState.items.shift()
  }
  if (duration > 0) {
    setTimeout(() => dismissToast(id), duration)
  }
  return id
}

export const toastSuccess = message => toast(message, 'success')
export const toastError = message => toast(message, 'error', 3400)
export const toastInfo = message => toast(message, 'info')

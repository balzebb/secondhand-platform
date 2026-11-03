import { ref } from 'vue'

export type ToastTone = 'success' | 'error' | 'info'
export type ToastItem = { id: number; message: string; tone: ToastTone }

export const toasts = ref<ToastItem[]>([])
let sequence = 0
const timers = new Map<number, ReturnType<typeof setTimeout>>()

export function dismissToast(id: number) {
  const timer = timers.get(id)
  if (timer) clearTimeout(timer)
  timers.delete(id)
  toasts.value = toasts.value.filter(item => item.id !== id)
}

export function notify(message: string, tone: ToastTone = 'info', duration = 4200) {
  const text = message.trim()
  if (!text) return
  if (toasts.value.some(item => item.message === text)) return
  const id = ++sequence
  toasts.value = [...toasts.value.slice(-3), { id, message: text, tone }]
  timers.set(id, setTimeout(() => dismissToast(id), duration))
}

export function noticeTone(message: string): ToastTone {
  if (/失败|错误|无法|不能|请先|超时|异常|未确认|不一致|无权|未启动|禁止|拦截/.test(message)) return 'error'
  if (/成功|已提交|已完成|已更新|已保存|已恢复|已发送|已发布|已下架|已转人工|欢迎/.test(message)) return 'success'
  return 'info'
}

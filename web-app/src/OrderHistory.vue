<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
const props = defineProps<{ apiBase: string; token: string; orderId: number; staff?: boolean }>()
const emit = defineEmits<{ close: [] }>()
type Entry = { id: number; actor_type: string; actor_id: number; action: string; from_status: string | null; to_status: string; refund_id: number | null; trace_id: string; create_time: string }
const rows = ref<Entry[]>([]), feedback = ref(''), busy = ref(false)
let disposed = false, controller: AbortController | undefined
const actions: Record<string, string> = { CREATE: '创建订单', PAY: '模拟支付', SELLER_CONFIRM:'卖家确认接单', CANCEL: '买家取消', EXPIRE: '超时取消', SHIP: '卖家发货', CONFIRM_RECEIPT: '确认收货', REFUND_REQUEST: '申请退款', SELLER_REFUND_APPROVE: '卖家同意退款', SELLER_REFUND_REJECT: '卖家拒绝并转争议', REFUND_DISPUTE: '买家请求介入', ADMIN_REFUND_APPROVE: '终审批准退款', ADMIN_REFUND_REJECT: '终审拒绝并恢复交易' }
const states: Record<string, string> = { PENDING_PAYMENT: '待付款', PAID: '已付款', SHIPPED: '已发货', COMPLETED: '已成交', CANCELED: '已取消', REFUNDING: '退款中', DISPUTED: '争议处理中', REFUNDED: '已退款' }
async function load() {
  if (disposed || busy.value) return
  busy.value = true; const request = new AbortController(); controller = request
  const timeout = window.setTimeout(() => request.abort(), 8000)
  try {
    const response = await fetch(`${props.apiBase}/${props.staff ? 'admin/' : ''}orders/${props.orderId}/history`, { headers: { Authorization: `Bearer ${props.token}` }, signal: request.signal })
    const result = await response.json()
    if (disposed) return
    if (!response.ok || result.code !== 0) { rows.value = []; feedback.value = result.message || '无法读取订单历史'; return }
    rows.value = result.data; feedback.value = ''
  } catch { if (!disposed) feedback.value = '查询中断，请重试。' }
  finally { clearTimeout(timeout); if (controller === request) controller = undefined; busy.value = false }
}
onMounted(() => void load())
onUnmounted(() => { disposed = true; controller?.abort(); rows.value = [] })
</script>
<template>
  <div class="history-mask" @click.self="emit('close')"><section class="history-panel"><button type="button" @click="emit('close')">关闭</button><h2>订单 #{{ orderId }} · 操作历史</h2><button type="button" :disabled="busy" @click="load">刷新</button><p role="status">{{ busy ? '正在读取…' : feedback }}</p>
    <ol><li v-for="row in rows" :key="row.id"><b>{{ actions[row.action] || row.action }}</b><p>{{ new Date(row.create_time).toLocaleString() }} · {{ row.actor_type === 'SYSTEM' ? '系统' : `${row.actor_type} #${row.actor_id}` }}</p><p>{{ row.from_status ? (states[row.from_status] || row.from_status) : '新建' }} → {{ states[row.to_status] || row.to_status }}<span v-if="row.refund_id"> · 退款 #{{ row.refund_id }}</span></p><small>追踪 ID：{{ row.trace_id }}</small></li></ol>
    <p v-if="!busy && !rows.length">暂无记录。日志启用前的历史订单不会补造操作记录。</p>
  </section></div>
</template>
<style scoped>
.history-mask{position:fixed;inset:0;z-index:90;background:var(--mask);display:grid;place-items:center}.history-panel{width:min(680px,94vw);max-height:90vh;overflow:auto;background:var(--surface);color:var(--ink);padding:24px;border-radius:var(--r-lg)}.history-panel li{padding:12px 4px;border-bottom:1px solid var(--line)}.history-panel small{overflow-wrap:anywhere}.history-panel button{margin:4px;padding:8px 12px}
</style>

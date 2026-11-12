<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
const props = defineProps<{ apiBase: string; token: string }>()

type Statistics = { totals: Record<string,number>; amounts: Record<string,number>; metrics: { paidOrders:number; refundedOrders:number; refundRatePercent:number|null; handledTickets:number; averageHandlingSeconds:number|null }; productStates: Record<string,number>; orderStates: Record<string,number>; refundStates: Record<string,number>; ticketStates: Record<string,number> }
const data = ref<Statistics>(), busy = ref(false), error = ref('')
const totals: Record<string,string> = { members:'会员', products:'商品', orders:'订单', refunds:'退款申请', tickets:'客服工单' }
const amounts: Record<string,string> = { paid:'累计模拟支付', refunded:'累计模拟退款', paidLessRefunded:'支付减退款额', completed:'已完成交易金额' }
const groups = { productStates:'商品状态', orderStates:'订单状态', refundStates:'退款申请状态', ticketStates:'工单状态' } as const
const states: Record<string,string> = { ON_SALE:'在售', LOCKED:'交易锁定', OFF_SHELF:'已下架', SOLD:'已售出', PENDING_PAYMENT:'待支付', PAID:'已支付', SHIPPED:'已发货', COMPLETED:'已完成', CANCELED:'已取消', REFUNDING:'退款中', DISPUTED:'争议中', REFUNDED:'已退款', PENDING_SELLER:'待卖家响应', UNDER_SERVICE_REVIEW:'客服处理中', PENDING_ADMIN_DECISION:'待管理员终审', APPROVED:'已批准', REJECTED:'已驳回', WAITING:'待受理', PROCESSING:'处理中', ESCALATED:'已上报', RESOLVED:'已解决', CLOSED:'已关闭' }
let disposed = false, controller: AbortController | undefined
async function load() {
  if (busy.value || disposed) return
  const request = new AbortController(); controller = request; busy.value = true; error.value = ''
  const timeout = setTimeout(() => request.abort(), 10000)
  try {
    const response = await fetch(`${props.apiBase}/admin/statistics`, { headers:{Authorization:`Bearer ${props.token}`}, signal:request.signal })
    const body = await response.json()
    if (disposed) return
    if (!response.ok || body.code !== 0) throw new Error(body.message || '统计读取失败')
    data.value = body.data
  } catch (err) { if (!disposed) { data.value = undefined; error.value = request.signal.aborted ? '统计查询超时，请重试' : err instanceof Error ? err.message : '统计读取失败' } }
  finally { clearTimeout(timeout); busy.value = false }
}
onMounted(() => { void load() })
onUnmounted(() => { disposed = true; controller?.abort() })
</script>
<template>
  <div class="statistics-page"><section class="statistics-panel" aria-labelledby="statistics-title">
    <header><h2 id="statistics-title">业务数据汇总</h2><button :disabled="busy" @click="load">刷新统计</button></header>
    <p>状态按当前有效业务记录汇总。支付和退款金额累计成功模拟流水；支付减退款额包含未完成订单，不作为收入或利润。已完成交易金额仅统计已确认收货订单。</p>
    <p>退款率按成功退款订单数除以成功支付订单数计算，同一订单仅计一次。平均处理时长从首次受理到首次解决或关闭，包含中间上报等待；仅计有效且已结束、有完整处理历史的工单，无样本显示暂无数据。</p>
    <p v-if="busy">正在查询…</p><p v-if="error" role="alert">{{ error }}</p>
    <template v-if="data"><div class="statistics-cards"><article v-for="(label,key) in totals" :key="key"><span>{{ label }}</span><strong>{{ data.totals[key] }}</strong></article></div><div class="statistics-cards"><article v-for="(label,key) in amounts" :key="key"><span>{{ label }}</span><strong>¥{{ Number(data.amounts[key]).toFixed(2) }}</strong></article></div>
      <div v-if="data.metrics" class="statistics-cards"><article><span>退款率</span><strong>{{ data.metrics.refundRatePercent===null ? '暂无数据' : `${Number(data.metrics.refundRatePercent).toFixed(2)}%` }}</strong><small>{{ data.metrics.refundedOrders }} 个退款订单 / {{ data.metrics.paidOrders }} 个支付订单</small></article><article><span>平均处理时长</span><strong>{{ data.metrics.averageHandlingSeconds===null ? '暂无数据' : `${Number(data.metrics.averageHandlingSeconds).toFixed(2)} 秒` }}</strong><small>{{ data.metrics.handledTickets }} 个已结束工单</small></article></div>
      <div class="statistics-groups"><section v-for="(label,key) in groups" :key="key"><h3>{{ label }}</h3><table><thead><tr><th>状态</th><th>数量</th></tr></thead><tbody><tr v-for="(count,state) in data[key]" :key="state"><td>{{ states[state] || state }}</td><td>{{ count }}</td></tr></tbody></table></section></div>
    </template>
  </section></div>
</template>
<style scoped>
.statistics-page{width:100%;min-width:0}.statistics-panel{width:100%;min-width:0;background:var(--surface);border:1px solid var(--line);border-radius:var(--r-md);padding:24px;box-sizing:border-box;color:var(--ink)}.statistics-panel header{display:flex;align-items:center;gap:12px}.statistics-panel h2{margin-right:auto}.statistics-panel>p{font-size:13px;line-height:1.7;color:var(--text2)}.statistics-panel button{padding:8px 12px;border:1px solid var(--brand);border-radius:var(--r-sm);background:var(--surface);color:var(--brand)}.statistics-cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:12px;margin:18px 0}.statistics-cards article{padding:18px;border:1px solid var(--line);border-radius:var(--r-sm)}.statistics-cards span,.statistics-cards strong{display:block}.statistics-cards strong{font-size:22px;color:var(--brand);margin-top:8px}.statistics-groups{display:grid;grid-template-columns:repeat(auto-fit,minmax(220px,1fr));gap:18px}

.statistics-panel h2{font-size:18px;margin:0 0 14px}
.statistics-panel > p{font-size:12px;line-height:1.75;color:var(--text3)}
@media(max-width:600px){.statistics-panel{padding:18px 14px}.statistics-panel header,.statistics-panel footer{flex-wrap:wrap}}
</style>

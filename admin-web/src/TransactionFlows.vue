<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
const props = defineProps<{ apiBase: string; token: string }>()
defineEmits<{ history: [id: number] }>()
type Flow = { id: number; flow_no: string; order_id: number; type: string; amount: number; status: string; create_time: string;review_status?:string;review_reason?:string;reviewer_id?:number;review_time?:string;review_version?:number }
const filters = ref({ orderId: '', flowNo: '', type: '',reviewStatus:'' })
const rows = ref<Flow[]>([]), total = ref(0), page = ref(1), busy = ref(false), error = ref('')
const size = 25
let version = 0, controller: AbortController | undefined
const reviewEnabled=ref(false),canReview=ref(false),selectedReview=ref<Flow>(),decision=ref('APPROVED'),reason=ref(''),writing=ref(false),feedback=ref('')
let reviewController:AbortController|undefined,disposed=false
const reviewLabels:Record<string,string>={PENDING:'待审核',APPROVED:'通过',EXCEPTION:'异常'}
async function load(nextPage = 1) {
  const current = ++version
  controller?.abort(); const request = new AbortController(); controller = request
  busy.value = true; error.value = ''
  const query = new URLSearchParams({ page: String(nextPage), size: String(size) })
  for (const [key,value] of Object.entries(filters.value)) if (String(value).trim()) query.set(key, String(value).trim())
  const timeout = setTimeout(() => request.abort(), 10000)
  try {
    const response = await fetch(`${props.apiBase}/admin/transaction-flows?${query}`, { headers: { Authorization: `Bearer ${props.token}` }, signal: request.signal })
    const body = await response.json()
    if (current !== version) return
    if (!response.ok || body.code !== 0) throw new Error(body.message || '流水查询失败')
    rows.value = body.data.records; total.value = body.data.total; page.value = body.data.page;reviewEnabled.value=body.data.reviewEnabled===true;canReview.value=body.data.canReview===true;selectedReview.value=undefined
  } catch (err) { if (current === version) { rows.value = []; total.value = 0; error.value = request.signal.aborted ? '查询超时，请重试' : err instanceof Error ? err.message : '流水查询失败' } }
  finally { clearTimeout(timeout); if (current === version) busy.value = false }
}
function reset() { filters.value = { orderId: '', flowNo: '', type: '',reviewStatus:'' }; void load() }
function selectReview(row:Flow){selectedReview.value=row;reason.value='';feedback.value=''}
async function submitReview(){
  const row=selectedReview.value;if(!row||writing.value||busy.value||!canReview.value||!reason.value.trim())return
  if(!window.confirm('确认提交流水审核？保存后不能直接覆盖。标记异常不会修改金额或撤回资金。'))return
  const request=new AbortController();reviewController=request;writing.value=true;feedback.value=''
  const timeout=setTimeout(()=>request.abort(),10000)
  try{
    const response=await fetch(`${props.apiBase}/admin/transaction-flows/${row.id}/review`,{method:'POST',headers:{Authorization:`Bearer ${props.token}`,'Content-Type':'application/json'},body:JSON.stringify({status:decision.value,reason:reason.value.trim(),version:row.review_version??0}),signal:request.signal})
    const result=await response.json();if(disposed)return
    if(!response.ok||result.code!==0)throw new Error(result.message||'审核失败')
    writing.value=false;await load(page.value);feedback.value='审核已保存，原金额和流水保持不变'
  }catch(error){if(!disposed)feedback.value=error instanceof Error&&error.name==='AbortError'?'请求中断，结果可能已保存，请重新查询核对':error instanceof Error?error.message:'审核失败'}
  finally{clearTimeout(timeout);if(reviewController===request){reviewController=undefined;writing.value=false}}
}
onMounted(() => { void load() })
onUnmounted(() => { disposed=true;version++; controller?.abort();reviewController?.abort() })
</script>
<template>
  <div class="flow-page"><section class="flow-panel" aria-label="交易流水">
    
    <form @submit.prevent="load()"><label>订单编号<input v-model="filters.orderId" type="number" min="1" /></label><label>流水编号<input v-model="filters.flowNo" maxlength="64" /></label><label>类型<select v-model="filters.type"><option value="">全部</option><option value="PAY">模拟支付</option><option value="REFUND">模拟退款</option></select></label><label v-if="reviewEnabled">审核状态<select v-model="filters.reviewStatus"><option value="">全部</option><option value="PENDING">待审核</option><option value="APPROVED">通过</option><option value="EXCEPTION">异常</option></select></label><button :disabled="busy||writing">查询</button><button type="button" :disabled="busy||writing" @click="reset">重置</button></form>
    <p v-if="error" role="alert">{{ error }}</p><p v-if="busy">正在查询…</p>
    <div class="flow-table"><table><thead><tr><th>编号</th><th>流水编号</th><th>订单编号</th><th>类型</th><th>金额（元）</th><th>结果</th><th>时间</th><th v-if="reviewEnabled">审核</th><th>查看</th></tr></thead><tbody><tr v-for="row in rows" :key="row.id"><td>{{ row.id }}</td><td :title="row.flow_no">{{ row.flow_no }}</td><td>{{ row.order_id }}</td><td>{{ row.type==='PAY' ? '模拟支付' : row.type==='REFUND' ? '模拟退款' : row.type }}</td><td>{{ Number(row.amount).toFixed(2) }}</td><td>{{ row.status==='SUCCESS' ? '成功' : row.status }}</td><td>{{ new Date(row.create_time).toLocaleString('zh-CN',{hour12:false}) }}</td><td v-if="reviewEnabled"><b>{{ reviewLabels[row.review_status??'PENDING'] }}</b><p v-if="row.review_reason">{{ row.review_reason }}</p><small v-if="row.reviewer_id">总管 #{{ row.reviewer_id }} · {{ row.review_time }}</small></td><td><button @click="$emit('history',row.order_id)">订单历史</button><button v-if="canReview && row.review_status==='PENDING'" :disabled="busy||writing" @click="selectReview(row)">审核此流水</button></td></tr></tbody></table></div>
    <form v-if="canReview && selectedReview" @submit.prevent="submitReview"><b>审核流水 #{{ selectedReview.id }}</b><label>审核结果<select v-model="decision" :disabled="writing"><option value="APPROVED">通过</option><option value="EXCEPTION">异常</option></select></label><label>审核理由<textarea v-model="reason" maxlength="500" required :disabled="writing" /></label><button :disabled="writing||busy||!reason.trim()">提交审核</button><span>仅记录审核决定，不修改原金额。</span></form><p v-if="feedback" role="status">{{ feedback }}</p>
    <p v-if="!busy && !error && !rows.length">没有符合条件的流水。</p><footer><span>共 {{ total }} 条 · 第 {{ page }} 页</span><button :disabled="busy || page<=1" @click="load(page-1)">上一页</button><button :disabled="busy || page*size>=total" @click="load(page+1)">下一页</button></footer>
  </section></div>
</template>
<style scoped>
.flow-page{width:100%;min-width:0}.flow-panel{width:100%;min-width:0;background:var(--surface);border:1px solid var(--line);border-radius:var(--r-md);padding:24px;box-sizing:border-box;color:var(--ink)}.flow-panel header,.flow-panel footer{display:flex;align-items:center;justify-content:space-between;gap:12px}.flow-panel form{display:flex;flex-wrap:wrap;align-items:end;gap:12px;margin-bottom:20px}.flow-panel label{display:grid;gap:6px;font-size:13px}.flow-panel input,.flow-panel select{padding:8px;border:1px solid var(--line2);border-radius:var(--r-sm)}.flow-panel button{padding:8px 12px;border:1px solid var(--brand);border-radius:var(--r-sm);background:var(--surface);color:var(--brand)}.flow-panel button:disabled{opacity:.5}.flow-table{overflow:auto}.flow-panel footer{justify-content:flex-end;margin-top:16px}.flow-panel footer span{margin-right:auto}

.flow-panel h2{font-size:18px;margin:0 0 14px}
.flow-panel > p{font-size:12px;line-height:1.75;color:var(--text3)}
@media(max-width:600px){.flow-panel{padding:18px 14px}.flow-panel header,.flow-panel footer{flex-wrap:wrap}}
</style>

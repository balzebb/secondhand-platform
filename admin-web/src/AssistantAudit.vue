<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'

const props = defineProps<{ apiBase: string; token: string }>()

type AuditRow = { id: number; trace_id: string; member_id?: number; tool: string; result: string; argument_summary: string; remote_ip: string; create_time: string }
const filters = ref({ traceId: '', memberId: '', tool: '', result: '' })
const records = ref<AuditRow[]>([]), total = ref(0), page = ref(1), loading = ref(false), error = ref('')
const size = 25
let controller: AbortController | undefined, version = 0
const tools: Record<string, string> = { FAQ: '常见问题', queryMyOrder: '本人订单查询', queryMyRefund: '本人退款查询', createTicket: '工单草稿', appendTicketMessage: '追加工单材料', transferToHuman: '转人工' }
const results: Record<string, string> = { SUCCESS: '成功', LOGIN_REQUIRED: '需要登录', DENIED_OBJECT: '对象无权访问', REJECTED: '请求被拒绝' }

async function load(nextPage = 1) {
  const current = ++version
  controller?.abort()
  controller = new AbortController()
  const signal = controller.signal
  loading.value = true; error.value = ''
  const query = new URLSearchParams({ page: String(nextPage), size: String(size) })
  for (const [key, value] of Object.entries(filters.value)) {
    const text = String(value).trim()
    if (text) query.set(key, text)
  }
  const timeout = setTimeout(() => controller?.signal === signal && controller.abort(), 10000)
  try {
    const response = await fetch(`${props.apiBase}/admin/assistant-invocations?${query}`, { headers: { Authorization: `Bearer ${props.token}` }, signal })
    const body = await response.json()
    if (current !== version) return
    if (!response.ok || body.code !== 0) throw new Error(body.message || '审计查询失败')
    records.value = body.data.records; total.value = body.data.total; page.value = body.data.page
  } catch (err) {
    if (current === version) { records.value = []; total.value = 0; error.value = signal.aborted ? '查询超时，请重试' : err instanceof Error ? err.message : '审计查询失败' }
  } finally { clearTimeout(timeout); if (current === version) loading.value = false }
}
function reset() { filters.value = { traceId: '', memberId: '', tool: '', result: '' }; void load() }
onMounted(() => { void load() })
onUnmounted(() => { version++; controller?.abort() })
</script>

<template>
  <div class="audit-page">
    <section class="audit-window" aria-label="助手调用审计">
      
      <form class="audit-filters" @submit.prevent="load()">
        <label>追踪 ID<input v-model="filters.traceId" maxlength="36" /></label>
        <label>会员编号<input v-model="filters.memberId" type="number" min="1" /></label>
        <label>工具<select v-model="filters.tool"><option value="">全部工具</option><option v-for="(label,key) in tools" :key="key" :value="key">{{ label }}</option></select></label>
        <label>结果<select v-model="filters.result"><option value="">全部结果</option><option v-for="(label,key) in results" :key="key" :value="key">{{ label }}</option></select></label>
        <button :disabled="loading">查询</button><button type="button" :disabled="loading" @click="reset">重置</button>
      </form>
      <p v-if="error" role="alert">{{ error }}</p><p v-if="loading">正在查询…</p>
      <div class="audit-table"><table><thead><tr><th>编号</th><th>追踪 ID</th><th>会员</th><th>工具</th><th>结果</th><th>参数摘要</th><th>来源 IP</th><th>时间</th></tr></thead>
        <tbody><tr v-for="row in records" :key="row.id"><td>{{ row.id }}</td><td :title="row.trace_id">{{ row.trace_id }}</td><td>{{ row.member_id ?? '游客' }}</td><td>{{ tools[row.tool] || row.tool }}</td><td>{{ results[row.result] || row.result }}</td><td :title="row.argument_summary">{{ row.argument_summary }}</td><td>{{ row.remote_ip }}</td><td>{{ new Date(row.create_time).toLocaleString('zh-CN', {hour12:false}) }}</td></tr></tbody>
      </table></div>
      <p v-if="!loading && !error && !records.length">没有符合条件的调用记录。</p>
      <footer><span>共 {{ total }} 条 · 第 {{ page }} 页</span><button :disabled="loading || page<=1" @click="load(page-1)">上一页</button><button :disabled="loading || page*size>=total" @click="load(page+1)">下一页</button></footer>
    </section>
  </div>
</template>

<style scoped>
.audit-page{width:100%;min-width:0}.audit-window{width:100%;min-width:0;background:var(--surface);border:1px solid var(--line);border-radius:var(--r-md);padding:24px;box-sizing:border-box;color:var(--ink)}.audit-window header,.audit-window footer{display:flex;align-items:center;gap:12px;justify-content:space-between}.audit-filters{display:flex;flex-wrap:wrap;gap:12px;align-items:end;margin-bottom:20px}.audit-filters label{display:grid;gap:6px;font-size:13px}.audit-filters input,.audit-filters select{padding:8px;border:1px solid var(--line2);border-radius:var(--r-sm)}.audit-window button{padding:8px 12px;border:1px solid var(--brand);border-radius:var(--r-sm);background:var(--surface);color:var(--brand);cursor:pointer}.audit-window button:disabled{opacity:.5;cursor:default}.audit-table{overflow:auto}.audit-window footer{justify-content:flex-end;margin-top:16px}.audit-window footer span{margin-right:auto}

.audit-window h2{font-size:18px;margin:0 0 14px}
.audit-window > p{font-size:12px;line-height:1.75;color:var(--text3)}
@media(max-width:600px){.audit-window{padding:18px 14px}.audit-window header,.audit-window footer{flex-wrap:wrap}}
</style>

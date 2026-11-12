<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
const props = defineProps<{ apiBase: string; token: string; ticketId: number; staff?: boolean; status: string }>()
type Material = { id: number; content: string; create_time: string }
type Handoff = { id: number; summary: string; dialogue: string; create_time: string; messages: { role: string; content: string }[] }
const rows = ref<Material[]>([]), content = ref(''), feedback = ref(''), busy = ref(false)
const handoffs = ref<Handoff[]>([])
const writable = computed(() => !props.staff && ['WAITING', 'PROCESSING', 'ESCALATED'].includes(props.status))
let disposed = false, controller: AbortController | undefined
let outgoing: { key: string; content: string } | undefined
const url = () => `${props.apiBase}/${props.staff ? 'admin/' : ''}tickets/${props.ticketId}/materials`
const headers = () => ({ Authorization: `Bearer ${props.token}`, 'Content-Type': 'application/json' })
async function load() {
  if (disposed || busy.value) return
  controller?.abort(); const request = new AbortController(); controller = request
  const timeout = window.setTimeout(() => request.abort(), 8000)
  try {
    const [response, transferResponse] = await Promise.all([
      fetch(url(), { headers: headers(), signal: request.signal }),
      fetch(url().replace(/\/materials$/, '/handoffs'), { headers: headers(), signal: request.signal })
    ])
    const [result, transfers] = await Promise.all([response.json(), transferResponse.json()])
    if (disposed || controller !== request) return
    if (response.ok && result.code === 0) { rows.value = result.data; feedback.value = '' }
    else feedback.value = result.message || '补充材料读取失败或无权访问。'
    if (transferResponse.ok && transfers.code === 0) handoffs.value = transfers.data.map((item: Handoff) => ({ ...item, messages: JSON.parse(item.dialogue) }))
    else { handoffs.value = []; feedback.value = transfers.message || '转接记录读取失败或无权访问。' }
  } catch { if (!disposed && controller === request) feedback.value = '材料读取中断，请刷新重试。' }
  finally { clearTimeout(timeout); if (controller === request) controller = undefined }
}
async function append() {
  if (!writable.value || busy.value || !content.value.trim()) return
  const value = content.value.trim()
  if (!outgoing || outgoing.content !== value) outgoing = { key: crypto.randomUUID(), content: value }
  const request = outgoing
  busy.value = true
  try {
    const response = await fetch(url(), { method: 'POST', headers: headers(), body: JSON.stringify({ content: request.content, requestId: request.key }), signal: AbortSignal.timeout(10000) })
    const result = await response.json()
    if (disposed) return
    if (!response.ok || result.code !== 0) { feedback.value = result.message || '追加失败，工单可能已结束。'; return }
    content.value = ''; outgoing = undefined; busy.value = false; await load()
    feedback.value = '材料已保存。'
  } catch { if (!disposed) feedback.value = '提交结果未确认，请保留窗口并重试；相同内容会使用同一幂等键。' }
  finally { busy.value = false }
}
onMounted(() => void load())
onUnmounted(() => { disposed = true; controller?.abort(); rows.value = []; handoffs.value = []; content.value = '' })
</script>
<template>
  <details class="ticket-materials"><summary>工单补充材料（{{ rows.length }}）</summary>
    <button type="button" :disabled="busy" @click="load">刷新材料</button><p role="status">{{ feedback }}</p>
    <article v-for="row in rows" :key="row.id"><small>{{ new Date(row.create_time).toLocaleString() }}</small><p>{{ row.content }}</p></article>
    <details v-for="record in handoffs" :key="`handoff-${record.id}`"><summary>转人工 #{{ record.id }} · 完整对话（客户端提供，尚未核实）</summary><article v-for="(item,index) in record.messages" :key="index"><b>{{ item.role === 'USER' ? '用户' : '助手建议' }}</b><p>{{ item.content }}</p></article><p v-if="!record.messages.length">此次转接未提供历史对话。</p></details>
    <form v-if="writable" @submit.prevent="append"><label>补充诉求、证据说明或已尝试方案<textarea v-model="content" required maxlength="1000" rows="3" /></label><button :disabled="busy" type="submit">{{ busy ? '保存中…' : '保存材料' }}</button></form>
    <p v-else>材料历史保留；已解决或关闭工单不再接受新材料。</p>
  </details>
</template>
<style scoped>
.ticket-materials{border:1px solid var(--line);border-radius:var(--r-sm);padding:12px;margin:12px 0}.ticket-materials article{border-bottom:1px solid var(--line)}.ticket-materials p{white-space:pre-wrap;overflow-wrap:anywhere}.ticket-materials textarea{display:block;width:100%;box-sizing:border-box}.ticket-materials button{margin:4px;padding:8px}
</style>

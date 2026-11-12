<script lang="ts">
const materialDrafts = new Map<string, { content: string; outgoing?: { key: string; content: string } }>()
</script>
<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
const props = defineProps<{ apiBase: string; token: string; ticketId: number; staff?: boolean; status: string }>()
type Material = { id: number; content: string; create_time: string }
type Handoff = { id: number; summary: string; dialogue: string; create_time: string; messages: { role: string; content: string }[] }
const draftKey = `${props.apiBase}:${props.ticketId}:${props.token}`
const saved = props.staff ? undefined : materialDrafts.get(draftKey)
const rows = ref<Material[]>([]), content = ref(saved?.content ?? ''), feedback = ref(''), busy = ref(false)
const pending = ref(Boolean(saved?.outgoing))
const handoffs = ref<Handoff[]>([])
const writable = computed(() => !props.staff && ['WAITING', 'PROCESSING', 'ESCALATED'].includes(props.status))
let disposed = false, controller: AbortController | undefined
let outgoing: { key: string; content: string } | undefined = saved?.outgoing
function saveDraft() {
  if (props.staff) return
  if (content.value.trim() || outgoing) materialDrafts.set(draftKey, { content: content.value, outgoing })
  else materialDrafts.delete(draftKey)
}
watch(content, saveDraft, { flush: 'sync' })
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
  if ((!writable.value && !outgoing) || busy.value || !content.value.trim()) return
  const value = content.value.trim()
  if (outgoing && outgoing.content !== value) { feedback.value = '请先核对原提交结果，再追加新材料。'; return }
  if (!outgoing) outgoing = { key: crypto.randomUUID(), content: value }
  const request = outgoing
  pending.value = true; saveDraft()
  busy.value = true
  try {
    const response = await fetch(url(), { method: 'POST', headers: headers(), body: JSON.stringify({ content: request.content, requestId: request.key }), signal: AbortSignal.timeout(10000) })
    const result = await response.json()
    if (disposed) return
    if (!response.ok || result.code !== 0) {
      feedback.value = result.message || '追加失败，工单可能已结束。'
      if (response.status < 500 && response.status !== 401) { outgoing = undefined; pending.value = false; saveDraft() }
      return
    }
    outgoing = undefined; pending.value = false; content.value = ''; saveDraft(); busy.value = false; await load()
    feedback.value = '材料已保存。'
  } catch { if (!disposed) feedback.value = '提交结果未确认，可关闭后重新打开并核对原提交；原内容和请求标识会保留。' }
  finally { busy.value = false }
}
onMounted(() => void load())
onUnmounted(() => { saveDraft(); disposed = true; controller?.abort(); rows.value = []; handoffs.value = [] })
</script>
<template>
  <details class="ticket-materials"><summary>工单补充材料（{{ rows.length }}）</summary>
    <button type="button" :disabled="busy" @click="load">刷新材料</button><p role="status">{{ feedback }}</p>
    <article v-for="row in rows" :key="row.id"><small>{{ new Date(row.create_time).toLocaleString() }}</small><p>{{ row.content }}</p></article>
    <details v-for="record in handoffs" :key="`handoff-${record.id}`"><summary>转人工 #{{ record.id }} · 完整对话（客户端提供，尚未核实）</summary><article v-for="(item,index) in record.messages" :key="index"><b>{{ item.role === 'USER' ? '用户' : '助手建议' }}</b><p>{{ item.content }}</p></article><p v-if="!record.messages.length">此次转接未提供历史对话。</p></details>
    <form v-if="writable || pending" @submit.prevent="append"><p v-if="pending">有未确认的材料提交，请先核对原提交结果。</p><label>补充诉求、证据说明或已尝试方案<textarea v-model="content" :readonly="pending || busy" required maxlength="1000" rows="3" /></label><button :disabled="busy" type="submit">{{ busy ? '保存中…' : pending ? '核对原提交' : '保存材料' }}</button></form>
    <p v-else>材料历史保留；已解决或关闭工单不再接受新材料。</p>
  </details>
</template>
<style scoped>
.ticket-materials{border:1px solid var(--line);border-radius:var(--r-sm);padding:12px;margin:12px 0}.ticket-materials article{border-bottom:1px solid var(--line)}.ticket-materials p{white-space:pre-wrap;overflow-wrap:anywhere}.ticket-materials textarea{display:block;width:100%;box-sizing:border-box}.ticket-materials button{margin:4px;padding:8px}
</style>

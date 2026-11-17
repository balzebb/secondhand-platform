<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue'
import TicketMaterials from './TicketMaterials.vue'
import { readTicketChatDraft, saveTicketChatDraft, type TicketChatDraft } from './ticketChatRecovery'
const props = defineProps<{ apiBase: string; token: string; ticketId: number; staffId: number; staff?: boolean; status: string; canOpenEscalated?: boolean; canChat?: boolean }>()
const emit = defineEmits<{ close: [] }>()
type Message = { id: number; sender_type: string; content: string; read_status: boolean; create_time: string }
let savedDraft: TicketChatDraft | undefined, cacheReady = true
try { savedDraft = readTicketChatDraft(props.apiBase, props.staffId, props.ticketId) }
catch { cacheReady = false }
const messages = ref<Message[]>([]), draft = ref(savedDraft?.draft ?? ''), feedback = ref(''), sending = ref(false)
const currentStatus = ref(props.status), started = ref(false), writable = ref(false)
const outgoingRequest = ref<{ id: string; content: string } | undefined>(savedDraft?.outgoing)
if (!cacheReady) feedback.value = '消息缓存不可用，请先核对历史；本次会话暂停发送，退出登录可清理草稿。'
function persistDraft() {
  saveTicketChatDraft(props.apiBase, props.staffId, props.ticketId, { draft: draft.value, outgoing: outgoingRequest.value })
}
watch(draft, () => {
  try { persistDraft() } catch { feedback.value = '草稿缓存无法保存，发送前必须成功保存原请求。' }
}, { flush: 'sync' })
let timer: ReturnType<typeof setInterval> | undefined, pending: AbortController | undefined, disposed = false
const prefix = () => `${props.apiBase}/${props.staff ? 'admin/' : ''}tickets/${props.ticketId}`
const headers = () => ({ Authorization: `Bearer ${props.token}`, 'Content-Type': 'application/json' })
async function refresh() {
  if (disposed || pending || document.hidden) return
  const session = props.token, id = props.ticketId, controller = new AbortController()
  pending = controller
  const timeout = setTimeout(() => controller.abort(), 8000)
  try {
    const [response, stateResponse] = await Promise.all([
      fetch(`${prefix()}/messages`, { headers: headers(), signal: controller.signal }),
      fetch(`${prefix()}/chat-session`, { headers: headers(), signal: controller.signal })
    ])
    const [result, state] = await Promise.all([response.json(), stateResponse.json()])
    if (disposed || props.token !== session || props.ticketId !== id) return
    if (!response.ok || result.code !== 0 || !stateResponse.ok || state.code !== 0) { writable.value = false; feedback.value = result.message || '会话加载失败或无权访问'; return }
    currentStatus.value = state.data.status; started.value = state.data.started; writable.value = state.data.writable && props.canChat !== false
    messages.value = result.data
  } catch { if (!disposed) feedback.value = '连接暂时中断，稍后自动重试。' }
  finally { clearTimeout(timeout); if (pending === controller) pending = undefined }
}
async function start() {
  try {
    const response = await fetch(`${prefix()}/chat-session`, { method: 'POST', headers: headers() })
    const result = await response.json()
    if (disposed) return
    feedback.value = response.ok && result.code === 0 ? '临时会话已开启。' : (result.message || '开启失败，请先受理工单')
    await refresh()
  } catch { if (!disposed) feedback.value = '暂时无法开启会话。' }
}
async function send() {
  if (!cacheReady || sending.value || (!writable.value && !outgoingRequest.value) || !draft.value.trim()) return
  const content = draft.value.trim()
  if (!outgoingRequest.value) outgoingRequest.value = { id: crypto.randomUUID(), content }
  const request = outgoingRequest.value
  try { persistDraft() } catch { feedback.value = '原请求无法缓存，尚未发送；请恢复浏览器存储后重试。'; return }
  sending.value = true
  try {
    const response = await fetch(`${prefix()}/messages`, { method: 'POST', headers: headers(), body: JSON.stringify({ content: request.content, requestId: request.id }), signal: AbortSignal.timeout(10000) })
    const result = await response.json()
    if (disposed) return
    if (!response.ok || result.code !== 0) {
      if (response.status === 400 || response.status === 422) {
        outgoingRequest.value = undefined
        persistDraft()
      }
      feedback.value = result.message || '发送失败，请确认工单仍在处理中且客服已开启会话'
      return
    }
    if (draft.value.trim() === request.content) draft.value = ''
    outgoingRequest.value = undefined; persistDraft(); feedback.value = '已发送'
    await refresh()
  } catch { if (!disposed) feedback.value = '发送结果未确认，请先刷新核对，避免重复发送。' }
  finally { sending.value = false }
}
onMounted(() => { void refresh(); timer = setInterval(() => { void refresh() }, 3000) })
onUnmounted(() => { disposed = true; if (timer) clearInterval(timer); pending?.abort(); messages.value = [] })
</script>
<template>
<div class="ticket-chat-mask" @click.self="emit('close')"><section class="ticket-chat-panel"><button @click="emit('close')">关闭会话</button><h2>工单 #{{ ticketId }} · 客服临时会话</h2><p>工单上报后由管理员在原会话继续回复。工单解决或关闭后可查看历史。</p><button v-if="staff && canChat!==false && (currentStatus==='PROCESSING' || (currentStatus==='ESCALATED' && canOpenEscalated)) && !started" @click="start">开启临时会话</button><button @click="refresh">刷新消息</button><p role="status">{{ feedback }}</p><TicketMaterials :api-base="apiBase" :token="token" :ticket-id="ticketId" :staff="staff" :status="currentStatus" /><div class="ticket-chat-history"><article v-for="item in messages" :key="item.id"><b>{{ item.sender_type==='MEMBER' ? '用户' : '处理人员' }}</b><small> · {{ new Date(item.create_time).toLocaleString() }} · {{ item.read_status ? '已读' : '未读' }}</small><p>{{ item.content }}</p></article><p v-if="!messages.length">暂无消息。</p></div><form v-if="writable || outgoingRequest" @submit.prevent="send"><label>消息<textarea v-model="draft" :readonly="!!outgoingRequest" required maxlength="1000" rows="3" /></label><p v-if="outgoingRequest">原发送结果尚未确认，内容暂不可修改；请使用原请求重试核对。</p><button :disabled="sending" type="submit">{{ sending ? '发送中…' : outgoingRequest && !writable ? '核对原发送结果' : '发送' }}</button></form><p v-else>{{ currentStatus }} · {{ started ? '当前工单会话只读。' : '等待处理人员开启会话。' }}</p></section></div>
</template>
<style scoped>
.ticket-chat-mask{position:fixed;inset:0;z-index:80;background:var(--mask);display:grid;place-items:center}.ticket-chat-panel{background:var(--surface);color:var(--ink);width:min(680px,94vw);max-height:90vh;overflow:auto;padding:24px;border-radius:var(--r-lg)}.ticket-chat-history{max-height:42vh;overflow:auto}.ticket-chat-history article{border-bottom:1px solid var(--line);padding:10px 0}.ticket-chat-history p{white-space:pre-wrap;overflow-wrap:anywhere}textarea{display:block;width:100%;box-sizing:border-box}button{margin:4px;padding:8px 12px;cursor:pointer}
</style>

<script setup lang="ts">
import AdminLogin from './components/AdminLogin.vue'
import AdminOverview from './components/AdminOverview.vue'
import AppIcon from './components/AppIcon.vue'
import TicketChat from './TicketChat.vue'
import TicketPriority from './TicketPriority.vue'
import StaffLifecycle from './StaffLifecycle.vue'
import StaffPersonalPermissions from './StaffPersonalPermissions.vue'
import AssistantAudit from './AssistantAudit.vue'
import TransactionFlows from './TransactionFlows.vue'
import OperationsStatistics from './OperationsStatistics.vue'
import RolePermissions from './RolePermissions.vue'
import ApiDocument from './ApiDocument.vue'
import ProductSpotCheck from './ProductSpotCheck.vue'
import {spotCheckStorageKey} from './spotCheckRecovery'
import {clearTicketChatDrafts} from './ticketChatRecovery'
const staffId=ref(0)
const apiDocumentOpen=ref(false)
const moduleRevision=ref(0)
const grantedPermissions=ref<string[]>([]), grantedMenus=ref<string[]>([])
const staffLifecycleEnabled=ref(false)
const staffPersonalEnabled=ref(false)
const ticketPriorityEnabled=ref(false)
const can=(permission:string)=>grantedPermissions.value.includes(permission)
async function syncPermissions(){const [data,account]=await Promise.all([request('/admin/auth/permissions'),request('/admin/auth/me')]);staffId.value=Number(account.id);grantedPermissions.value=data.permissions;grantedMenus.value=data.menus;staffLifecycleEnabled.value=data.features?.staffLifecycle===true;staffPersonalEnabled.value=data.features?.staffPersonalPermissions===true;ticketPriorityEnabled.value=data.features?.ticketPriority===true}
import OrderHistory from './OrderHistory.vue'
const activeOrderHistory = ref<number | null>(null)
const activeTicketChat = ref<{ id: number; status: string } | null>(null)
import { computed, onMounted, onUnmounted, ref, shallowRef, watch } from 'vue'
type Row = Record<string, unknown>
const evidenceOpen = ref(false), evidenceUrls = ref<string[]>([])
let evidenceVersion = 0
function closeEvidence() { evidenceVersion++; evidenceOpen.value = false; evidenceUrls.value.forEach(url => URL.revokeObjectURL(url)); evidenceUrls.value = [] }
async function viewEvidence(row: Row) {
  closeEvidence(); evidenceOpen.value = true
  const version = evidenceVersion, session = token.value
  const isTicket = page.value === 'tickets'
  const path = isTicket ? `/admin/tickets/${row.id}/evidence` : `/admin/evidence/${page.value === 'reports' ? 'REPORT' : 'REFUND'}/${row.id}`
  try {
    const list = await request(path)
    for (const item of list as Row[]) {
      const imagePath = isTicket ? `${path}/${item.id}` : `/admin/evidence-files/${item.id}`
      const response = await fetch(`${base}${imagePath}`, { headers: { Authorization: `Bearer ${session}` } })
      if (!response.ok) throw new Error('凭证读取失败或无权访问')
      const blob = await response.blob()
      if (version !== evidenceVersion || session !== token.value) return
      evidenceUrls.value.push(URL.createObjectURL(blob))
    }
  } catch (err) { if (version === evidenceVersion) message.value = err instanceof Error ? err.message : '加载失败' }
}
onUnmounted(closeEvidence)
const base = import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:48080/api'
const token = ref(localStorage.getItem('secondhand-admin-token') || '')
watch(token, () => { apiDocumentOpen.value=false; grantedPermissions.value=[]; grantedMenus.value=[] })
const ticketUnread = ref<Record<number, number>>({})
let unreadTimer: ReturnType<typeof setInterval> | undefined, unreadRequest: AbortController | undefined
let unreadDisposed = false
async function syncTicketUnread() {
  if (unreadDisposed || !token.value || document.hidden || unreadRequest) return
  const session = token.value, controller = new AbortController()
  unreadRequest = controller
  const timeout = setTimeout(() => controller.abort(), 8000)
  try {
    const response = await fetch(`${base}/admin/tickets/unread`, { headers: { Authorization: `Bearer ${session}` }, signal: controller.signal })
    const result = await response.json()
    if (unreadDisposed || token.value !== session) return
    if (response.status === 401) { clearAdminSession(); message.value = '登录已失效，请重新登录。'; return }
    if (response.ok && result.code === 0) ticketUnread.value = Object.fromEntries(result.data.map((item: { ticket_id: number; unread_count: number }) => [item.ticket_id, Number(item.unread_count)]))
  } catch { } finally { clearTimeout(timeout); if (unreadRequest === controller) unreadRequest = undefined }
}
function resumeUnread() { if (!document.hidden) void syncTicketUnread() }
watch(token, () => { activeOrderHistory.value = null; unreadRequest?.abort(); unreadRequest = undefined; ticketUnread.value = {}; void syncTicketUnread() })
onMounted(() => { void syncTicketUnread(); unreadTimer = setInterval(() => { void syncTicketUnread() }, 3000) })
onMounted(() => { document.addEventListener('visibilitychange', resumeUnread); window.addEventListener('focus', resumeUnread) })
onUnmounted(() => { unreadDisposed = true; if (unreadTimer) clearInterval(unreadTimer); unreadRequest?.abort(); document.removeEventListener('visibilitychange', resumeUnread); window.removeEventListener('focus', resumeUnread) })
const role = ref('')
const loginBusy = shallowRef(false)
const roleLabel = computed(() => ({ SUPER_ADMIN: '系统总管', ADMIN: '管理员', SERVICE: '客服' }[role.value] || '工作人员'))
const navIcons: Record<string,string> = { overview:'grid', members:'users', products:'box', reports:'shield', refunds:'wallet', tickets:'support', appeals:'file', audits:'file', staff:'users', 'assistant-audits':'message', 'transaction-flows':'wallet', statistics:'chart', permissions:'settings' }
const displayName = ref(localStorage.getItem('secondhand-admin-name') || '')
const page = ref<'overview' | 'members' | 'products' | 'reports' | 'refunds' | 'tickets' | 'appeals' | 'audits' | 'staff' | 'assistant-audits' | 'transaction-flows' | 'statistics' | 'permissions'>('overview')
const overview = ref<Record<string, number>>({}), rows = ref<Row[]>([]), message = ref(''), loading = ref(false)
const labels = { overview: '运营概览', members: '用户管理', products: '商品治理', reports: '举报复核', refunds: '退款终审', tickets: '客服工单', appeals: '申诉终审', audits: '操作审计', staff: '工作人员管理', 'assistant-audits': '助手调用审计', 'transaction-flows': '交易流水', statistics:'运营统计', permissions:'角色权限' }
const staffColumns: Record<string, string> = { id: '编号', username: '账号', display_name: '显示名称', role: '角色', status: '状态', create_time: '创建时间', accepted_count: '累计受理', resolved_count: '累计解决', escalated_count: '累计上报', active_count: '当前处理中' }
const ticketColumns:Record<string,string>={priority:'保存优先级',suggested_priority:'规则建议',suggestion_reason:'建议理由',manually_adjusted:'人工调整',priority_updated_by:'调整人编号',priority_update_time:'调整时间'}
function tableCell(key: string, value: unknown) {
  if(page.value==='tickets'&&['priority','suggested_priority'].includes(key))return ({HIGH:'高',NORMAL:'普通',LOW:'低'} as Record<string,string>)[String(value)]||'暂无'
  if(page.value==='tickets'&&key==='manually_adjusted')return Number(value)?'是':'否'
  if(key==='source')return ({MEMBER_REPORT:'会员举报',STAFF_CHECK:'管理员抽检',RULE_HIT:'规则提示'} as Record<string,string>)[String(value)]||value
  if (page.value === 'staff' && key === 'status') return ({0:'启用',1:'停用',2:'已退休'} as Record<number,string>)[Number(value)] || '未知状态'
  if (page.value === 'staff' && key === 'role') return ({ SUPER_ADMIN: '系统总管', ADMIN: '管理员', SERVICE: '客服' } as Record<string, string>)[String(value)] || value
  return key.includes('time') ? date(value) : (value ?? '—')
}
const visibleLabels = computed(() => Object.fromEntries(Object.entries(labels).filter(([key]) => grantedMenus.value.includes(key)).map(([key,label])=>[key,key==='staff'&&role.value==='ADMIN'?'客服管理':label])))
const title = computed(() => page.value==='staff'&&role.value==='ADMIN'?'客服管理':labels[page.value])
function headers(json = false) { return { ...(json ? { 'Content-Type': 'application/json' } : {}), Authorization: `Bearer ${token.value}` } }
async function request(path: string, options: RequestInit = {}) { const session = token.value; const response = await fetch(`${base}${path}`, { ...options, headers: { ...headers(Boolean(options.body)), ...(options.headers || {}) } }); const body = await response.json().catch(() => ({ message: '服务返回异常' })); if (session !== token.value) throw new Error('登录会话已变化，请重新操作'); if (response.status === 401) clearAdminSession(); if (!response.ok || body.code !== 0) throw new Error(body.message || body.msg || '操作失败'); return body.data }
async function login(e: Event) { if(loginBusy.value)return; loginBusy.value=true; const f = new FormData(e.target as HTMLFormElement); try { const data = await fetch(`${base}/admin/auth/login`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username: f.get('username'), password: f.get('password') }) }).then(r => r.json()); if (data.code !== 0) throw new Error(data.message); token.value = data.data.token; displayName.value = data.data.displayName; role.value = data.data.role; page.value = role.value === 'SERVICE' ? 'tickets' : 'overview'; localStorage.setItem('secondhand-admin-token', token.value); localStorage.setItem('secondhand-admin-name', displayName.value); await load() } catch (err) { message.value = err instanceof Error ? err.message : '登录失败' } finally { loginBusy.value=false } }
async function load(target = page.value) { if (!token.value) return; loading.value=true; message.value=''; try { await syncPermissions(); if (!grantedMenus.value.includes(target)) { target=Object.keys(labels).find(key=>grantedMenus.value.includes(key)) as typeof page.value; if(!target){rows.value=[];overview.value={};message.value='当前角色暂无业务菜单权限，可修改密码或退出登录。';return} }; page.value=target; if(['permissions','assistant-audits','transaction-flows','statistics'].includes(target)){rows.value=[];moduleRevision.value++;return}; if(target==='overview')overview.value=await request('/admin/overview');else rows.value=await request(`/admin/${target}`) } catch(err){rows.value=[];message.value=err instanceof Error?err.message:'加载失败'} finally{loading.value=false} }
async function review(row: Row, action: 'START_REVIEW' | 'OFF_SHELF' | 'WARN' | 'REJECT') { const note = window.prompt(action === 'OFF_SHELF' ? '说明下架原因（必填）' : action === 'WARN' ? '说明用户警示原因（必填）' : '填写复核备注（用户举报必填）'); if (note === null || (row.target_type === 'USER' && !note.trim())) return; try { const target = row.target_type === 'USER' ? `/admin/members/${row.target_id}/review` : `/admin/products/${row.target_id}/review`; await request(target, { method: 'POST', body: JSON.stringify({ action, reportId: row.id, reviewNote: note.trim() }) }); message.value = '复核结果已保存'; await load('reports') } catch (err) { message.value = err instanceof Error ? err.message : '操作失败' } }
async function refund(row: Row, decision: 'APPROVE' | 'REJECT') { const note = window.prompt(decision === 'APPROVE' ? '退款说明（可选）' : '拒绝原因（可选）'); try { await request(`/admin/refunds/${row.id}/decision`, { method: 'POST', body: JSON.stringify({ decision, decisionNote: note || '' }) }); message.value = '退款终审已完成，并已通知用户'; await load('refunds') } catch (err) { message.value = err instanceof Error ? err.message : '操作失败' } }
async function ticket(row: Row, action: 'START_PROCESSING' | 'ESCALATE' | 'RESOLVE' | 'CLOSE') { const note = window.prompt('请输入处理说明（必填）'); if (!note?.trim()) return; try { await request(`/admin/tickets/${row.id}/handle`, { method: 'POST', body: JSON.stringify({ action, handlingNote: note.trim() }) }); await load('tickets') } catch (err) { message.value = err instanceof Error ? err.message : '操作失败' } }
async function ticketHistory(row: Row) { try { const history = await request(`/admin/tickets/${row.id}/history`); window.alert(history.map((item: Row) => `${date(item.create_time)} · ${item.actor_type} #${item.actor_id} · ${item.from_status || '提交'} → ${item.to_status}\n${item.note}`).join('\n\n') || '暂无历史记录') } catch (err) { message.value = err instanceof Error ? err.message : '加载失败' } }
async function appeal(row: Row, decision: 'APPROVE' | 'REJECT') { const note = window.prompt(decision === 'APPROVE' ? '填写通过说明（必填）' : '填写驳回原因（必填）'); if (!note?.trim()) return; try { await request(`/admin/appeals/${row.id}/decision`, { method: 'POST', body: JSON.stringify({ decision, decisionNote: note || '' }) }); message.value = '申诉终审已完成，并已通知用户'; await load('appeals') } catch (err) { message.value = err instanceof Error ? err.message : '操作失败' } }
async function memberStatus(row: Row, status: 0 | 1) { const action = status === 0 ? '恢复' : '停用'; if (!window.confirm(`确认${action}会员“${row.nickname || row.username}”吗？`)) return; try { await request(`/admin/members/${row.id}/status`, { method: 'POST', body: JSON.stringify({ status }) }); message.value = `会员账户已${action}。`; await load('members') } catch (err) { message.value = err instanceof Error ? err.message : '操作失败' } }
async function changePassword() { const currentPassword=window.prompt('请输入当前管理员密码'); if(!currentPassword)return; const newPassword=window.prompt('请输入至少 10 位的新密码'); if(!newPassword)return; const confirmPassword=window.prompt('请再次输入新密码'); if(newPassword!==confirmPassword){message.value='两次输入的新密码不一致';return} try { await request('/admin/auth/change-password',{method:'POST',body:JSON.stringify({currentPassword,newPassword})}); message.value='管理员密码已修改，请妥善保管'; } catch(err) { message.value=err instanceof Error?err.message:'密码修改失败' } }
function logout() { try{if(staffId.value>0){sessionStorage.removeItem(spotCheckStorageKey(base,staffId.value));clearTicketChatDrafts(base,staffId.value)}}catch{message.value='浏览器缓存清理失败，请关闭此标签页。'}finally{clearAdminSession()} }
function clearAdminSession() { staffId.value=0; ticketUnread.value = {}; activeTicketChat.value = null; closeEvidence(); const previousHeaders = headers(); void fetch(`${base}/admin/auth/logout`, { method: 'POST', headers: previousHeaders }).catch(() => undefined); rows.value = []; overview.value = {}; role.value = ''; token.value = ''; displayName.value = ''; localStorage.removeItem('secondhand-admin-token'); localStorage.removeItem('secondhand-admin-name') }
function date(v: unknown) { return v ? new Date(String(v)).toLocaleString('zh-CN', { hour12: false }) : '—' }
async function createStaff() {
  const username = window.prompt('新工作人员账号（至少 3 位）'); if (!username) return
  const displayName = window.prompt('姓名或显示名称'); if (!displayName) return
  const newRole = role.value==='SUPER_ADMIN'?window.prompt('角色：ADMIN 为管理员，SERVICE 为客服', 'SERVICE'):'SERVICE'; if (!newRole) return
  const password = window.prompt('初始密码（至少 10 位）'); if (!password) return
  if(!window.confirm(`确认创建${newRole==='SERVICE'?'客服':'管理员'}账号“${username}”？`))return
  try { await request('/admin/staff', { method: 'POST', body: JSON.stringify({ username, displayName, role:newRole, password }) }); await load('staff') }
  catch (err) { message.value = err instanceof Error ? err.message : '创建失败' }
}
async function staffStatus(row: Row, status: number) {
  if(Number(row.status)===2){message.value='已退休账户不能恢复，请创建新账户';return}
  if (!window.confirm(status === 1 ? '确认停用此工作人员账户？' : '确认恢复此工作人员账户？')) return
  try { await request(`/admin/staff/${row.id}/status`, { method: 'POST', body: JSON.stringify({ status }) }); await load('staff') }
  catch (err) { message.value = err instanceof Error ? err.message : '操作失败' }
}
onMounted(async () => {
  if (!token.value) return
  try { const account = await request('/admin/auth/me'); role.value = account.role; displayName.value = account.display_name; await load(role.value === 'SERVICE' ? 'tickets' : 'overview') }
  catch (err) { message.value = err instanceof Error ? err.message : '会话校验失败' }
})
</script>

<template>
  <ApiDocument v-if="apiDocumentOpen && token" :key="token" :api-base="base" :token="token" @close="apiDocumentOpen=false" />
  <OrderHistory v-if="activeOrderHistory !== null && token" :key="activeOrderHistory" :api-base="base" :token="token" :order-id="activeOrderHistory" staff @close="activeOrderHistory=null" />
  <TicketChat v-if="activeTicketChat && token && staffId>0" :key="`${activeTicketChat.id}:${staffId}:${token}`" :api-base="base" :token="token" :staff-id="staffId" :ticket-id="activeTicketChat.id" :status="activeTicketChat.status" :can-chat="can('ticket:chat')" staff @close="activeTicketChat=null" />
  <div v-if="evidenceOpen" style="position:fixed;inset:0;background:#0009;z-index:50;display:grid;place-items:center" @click.self="closeEvidence"><section class="panel" style="max-width:800px;max-height:90vh;overflow:auto"><button @click="closeEvidence">关闭凭证</button><h2>私有图片凭证</h2><p v-if="!evidenceUrls.length">暂无已加载凭证；客服需先受理相关工单。</p><img v-for="url in evidenceUrls" :key="url" :src="url" alt="业务凭证" style="max-width:100%;max-height:400px;object-fit:contain" /></section></div>
  <AdminLogin v-if="!token" :message="message" :busy="loginBusy" @submit="login" />
  <div v-else class="layout"><aside><a class="brand" href="http://127.0.0.1:5173"><span class="brand-symbol"><AppIcon name="exchange" :size="23" /></span><span>校园闲置<small>管理工作台</small></span></a><p class="sidebar-label">工作空间</p><nav aria-label="工作台导航"><button v-for="(label,key) in visibleLabels" :key="key" :class="{active:page===key}" @click="load(key as typeof page)"><AppIcon :name="navIcons[key] || 'box'" :size="19" /><span>{{ label }}</span></button></nav><div class="operator"><div class="operator-identity"><span class="operator-avatar">{{ displayName.slice(0,1) }}</span><span><b>{{ displayName }}</b><small>{{ roleLabel }}</small></span></div><button v-if="can('audit:read')" @click="apiDocumentOpen=true">接口文档</button><button @click="changePassword">修改密码</button><button @click="logout">退出登录</button></div></aside><main><header><div><p class="eyebrow">校园闲置 / 工作空间</p><h1>{{ title }}</h1></div><button v-if="page==='staff' && can('staff:manage')" class="outline" @click="createStaff">新增工作人员</button><button class="outline" :disabled="loading" @click="load()">{{loading ? '加载中…' : '刷新数据'}}</button></header><ProductSpotCheck v-if="token && staffId>0 && page==='products' && can('product:read') && can('report:review')" :key="token" :api-base="base" :token="token" :staff-id="staffId" :products="rows" @updated="load('products')" @unauthorized="clearAdminSession" /><p v-if="message" class="feedback">{{ message }} <button @click="message=''">×</button></p><StaffLifecycle v-if="page==='staff' && can('staff:manage') && staffLifecycleEnabled" :api-base="base" :token="token" :actor-id="staffId" :actor-role="role" :rows="rows" @changed="load('staff')" /><StaffPersonalPermissions v-if="page==='staff' && can('staff:manage') && staffPersonalEnabled" :api-base="base" :token="token" :rows="rows" /><TicketPriority v-if="page==='tickets' && can('ticket:resolve') && ticketPriorityEnabled" :api-base="base" :token="token" :rows="rows" :actor-id="staffId" :actor-role="role" @changed="load('tickets')" /><AdminOverview v-if="page==='overview'" :overview="overview" :menus="grantedMenus" @navigate="load" /><AssistantAudit v-else-if="page==='assistant-audits' && can('assistant-audit:read')" :key="`${token}:${moduleRevision}`" :api-base="base" :token="token" />
<TransactionFlows v-else-if="page==='transaction-flows' && can('flow:read')" :key="`${token}:${moduleRevision}`" :api-base="base" :token="token" @history="activeOrderHistory=$event" />
<OperationsStatistics v-else-if="page==='statistics' && can('statistics:read')" :key="`${token}:${moduleRevision}`" :api-base="base" :token="token" />
<RolePermissions v-else-if="page==='permissions' && can('rbac:manage')" :key="`${token}:${moduleRevision}`" :api-base="base" :token="token" @updated="syncPermissions" />
<section v-else class="panel"><p v-if="loading">正在加载…</p><table v-else><thead><tr><th v-for="key in Object.keys(rows[0] || {})" :key="key">{{ page==='staff' ? (staffColumns[key] || key) : page==='tickets' ? (ticketColumns[key] || key) : key }}</th><th>操作</th></tr></thead><tbody><tr v-for="row in rows" :key="String(row.id)"><td v-for="key in Object.keys(rows[0] || {})" :key="key">{{ tableCell(key,row[key]) }}</td><td class="actions"><button v-if="page==='refunds' && can('flow:read')" @click="activeOrderHistory=Number(row.order_id)">订单操作历史</button><button v-if="(page==='reports' || page==='refunds') ? can('evidence:read') : page==='tickets' && can('ticket:evidence')" @click="viewEvidence(row)">查看凭证</button><template v-if="page==='staff' && row.role!=='SUPER_ADMIN' && can('staff:manage') && Number(row.status)!==2"><button @click="staffStatus(row,Number(row.status)===0?1:0)">{{ Number(row.status)===0 ? '停用' : '恢复' }}</button></template><template v-else-if="page==='members' && can('member:status')"><button v-if="Number(row.status)===0" class="danger" @click="memberStatus(row,1)">停用</button><button v-else @click="memberStatus(row,0)">恢复</button></template><template v-else-if="page==='reports' && can('report:review') && (row.status==='SUBMITTED' || row.status==='REVIEWING')"><button v-if="row.status==='SUBMITTED'" @click="review(row,'START_REVIEW')">开始复核</button><button v-if="row.target_type==='PRODUCT'" class="danger" @click="review(row,'OFF_SHELF')">下架商品</button><button v-else-if="row.target_type==='USER'" class="danger" @click="review(row,'WARN')">发出账户警示</button><button @click="review(row,'REJECT')">驳回举报</button></template><template v-else-if="page==='refunds' && can('refund:decide') && row.status==='PENDING_ADMIN_DECISION'"><button @click="refund(row,'APPROVE')">批准退款</button><button class="danger" @click="refund(row,'REJECT')">拒绝退款</button></template><template v-else-if="page==='tickets'"><button @click="activeTicketChat={id:Number(row.id),status:String(row.status)}">工单会话<span v-if="ticketUnread[Number(row.id)]">（{{ ticketUnread[Number(row.id)] }} 未读）</span></button><button @click="ticketHistory(row)">处理历史</button><button v-if="row.status==='WAITING' && can('ticket:accept')" @click="ticket(row,'START_PROCESSING')">受理</button><button v-if="row.status==='PROCESSING' && can('ticket:escalate')" @click="ticket(row,'ESCALATE')">上报管理员</button><button v-if="can('ticket:resolve') && (row.status==='PROCESSING' || (row.status==='ESCALATED' && role!=='SERVICE'))" @click="ticket(row,'RESOLVE')">标记解决</button><button v-if="row.status==='RESOLVED' && can('ticket:close')" @click="ticket(row,'CLOSE')">关闭工单</button><span v-if="row.status==='CLOSED'">已关闭</span></template><template v-else-if="page==='appeals' && can('appeal:decide') && row.status==='PENDING'"><button @click="appeal(row,'APPROVE')">通过申诉</button><button class="danger" @click="appeal(row,'REJECT')">驳回申诉</button></template><span v-else>—</span></td></tr></tbody></table><p v-if="!rows.length" class="empty">暂无数据</p></section></main></div>
</template>


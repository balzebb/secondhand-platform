<script setup lang="ts">
import ProductCard from './components/ProductCard.vue'
import PageGuide from './components/PageGuide.vue'
import AppIcon from './components/AppIcon.vue'
import CountUp from './components/CountUp.vue'
import TicketChat from './TicketChat.vue'
import PlatformInformation from './PlatformInformation.vue'
import MemberRecovery from './MemberRecovery.vue'
import MemberPasswordChange from './MemberPasswordChange.vue'
const showPasswordChange = ref(false)
import AddressBook from './AddressBook.vue'
import OrderHistory from './OrderHistory.vue'
import OrderReviews from './OrderReviews.vue'
import OrderSubmission from './OrderSubmission.vue'
import StatusBadge from './components/StatusBadge.vue'
import ToastStack from './components/ToastStack.vue'
import { statusLabel, statusMeta } from './status'
import { noticeTone, notify } from './toast'
const activeOrderHistory = ref<number | null>(null)
const activeTicketChat = ref<{ id: number; status: string } | null>(null)
import { computed, nextTick, onMounted, onUnmounted, ref, useTemplateRef, watch } from 'vue'
const pageIds = ['market', 'favorites', 'my-products', 'orders', 'messages', 'chats', 'support', 'governance', 'refunds'] as const
type PageId = typeof pageIds[number]
const activePage = ref<PageId>('market')
const isNavActive = (id: 'market' | 'favorites' | 'my-products' | 'orders' | 'messages' | 'support') => {
  if (id === 'my-products') return activePage.value === 'my-products' || activePage.value === 'governance'
  if (id === 'orders') return activePage.value === 'orders' || activePage.value === 'refunds'
  if (id === 'messages') return activePage.value === 'messages' || activePage.value === 'chats'
  return activePage.value === id
}
function pageFromHash(): PageId {
  const hash = location.hash.slice(1)
  if (!token.value && hash === 'governance') {
    history.replaceState(null, '', '#my-products')
    return 'my-products'
  }
  return (pageIds as readonly string[]).includes(hash) ? hash as PageId : 'market'
}
function loadPage(page: PageId) {
  if (!token.value) return
  if (page === 'my-products') void loadMyProducts()
  else if (page === 'favorites') void loadFavorites(1)
  else if (page === 'governance') void refreshGovernance()
  else if (page === 'orders') void loadOrders()
  else if (page === 'refunds') void loadRefunds()
  else if (page === 'messages') { void loadMessages(); void loadChats() }
  else if (page === 'chats') void loadChats()
  else if (page === 'support') void loadTickets()
}
function navigate(page: PageId, event?: Event) {
  event?.preventDefault()
  if (activePage.value === page) { window.scrollTo(0, 0); return }
  activePage.value = page
  history.pushState({ page }, '', `#${page}`)
  window.scrollTo(0, 0)
  void loadPage(page)
}
function syncPageFromLocation() {
  const page = pageFromHash()
  if (activePage.value === page) return
  activePage.value = page
  void loadPage(page)
  void nextTick(() => window.scrollTo(0, 0))
}
onMounted(() => {
  activePage.value = pageFromHash()
  void loadPage(activePage.value)
  void loadFavoriteIds()
  window.addEventListener('popstate', syncPageFromLocation)
  window.addEventListener('hashchange', syncPageFromLocation)
})
onUnmounted(() => {
  window.removeEventListener('popstate', syncPageFromLocation)
  window.removeEventListener('hashchange', syncPageFromLocation)
})
type Product = { id: number; sellerId: number; title: string; price: number; category: string; condition: string; seller: string; campus: string; description: string; status: string; createTime?: string; wantCount?: number }
type ApiProduct = { id: number; seller_id: number; seller_nickname?: string; title: string; category: string; price: number; condition_level: number; description?: string; status: string; create_time?: string; want_count?: number }
type Order = { id: number; orderNo: string; buyerId: number; sellerId: number; amount: number; status: string; logisticsNo?: string; confirmationRequired?: boolean; sellerConfirmed?: boolean; confirmationUnknown?:boolean; reviewed?:boolean; addressSnapshot?: { recipientName: string; phone: string; detail: string } }
const activeOrderReviews=ref<Order|null>(null),tradeCompletionEnabled=ref(false)
const selectedAddressId = ref<number | null>(null)
const priorityLabel=(value:string)=>({HIGH:'高',NORMAL:'普通',LOW:'低'} as Record<string,string>)[value]||value
type Ticket = { priority?:string; suggestion_reason?:string; manually_adjusted?:number; id: number; subject: string; content: string; status: string; handling_note?: string; create_time?: string }
type Notice = { id: number; title: string; content: string; type: string; read_status: boolean; create_time?: string }
type Chat = { peer_nickname?: string | null; id: number; sender_id: number; receiver_id: number; product_id?: number; content: string; read_status: boolean; create_time?: string }
type Report = { id: number; reason: string; status: string; review_note?: string; source?: string; target_type?: string; target_id?: number }
type Appeal = { id: number; report_id: number; reason: string; status: string; decision_note?: string }
const categories = ['全部', '数码', '教材', '生活用品', '运动户外', '服饰鞋包']
const categoryIcons: Record<string, string> = {
  全部: 'grid', 数码: 'camera', 教材: 'book', 生活用品: 'lamp',
  运动户外: 'leaf', 服饰鞋包: 'bag',
}
const filtersOpen = ref(false)
const activeCategory = ref('全部'), keyword = ref(''), minPrice = ref<number | null>(null), maxPrice = ref<number | null>(null), minCondition = ref(0), sortMode = ref<'default' | 'price-asc' | 'price-desc'>('default'), notice = ref(''), selected = ref<Product | null>(null), showPublish = ref(false), showAuth = ref(false), showTicket = ref(false), showChat = ref(false), authMode = ref<'login' | 'register'>('login')
const token = ref(localStorage.getItem('secondhand-token') || ''), nickname = ref(localStorage.getItem('secondhand-nickname') || ''), memberId = ref(Number(localStorage.getItem('secondhand-member-id') || '0'))
watch(token, value => {
  if (!value && activePage.value === 'governance') {
    activePage.value = 'my-products'
    history.replaceState(null, '', '#my-products')
    void nextTick(() => window.scrollTo(0, 0))
  }
})
watch(notice, value => {
  if (!value) return
  notify(value, noticeTone(value))
  notice.value = ''
})
const apiBase = import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:48080/api'
const orderSubmission = ref<InstanceType<typeof OrderSubmission>|null>(null)
watch(token, () => { selectedAddressId.value = null; activeOrderHistory.value = null; activeOrderReviews.value=null;tradeCompletionEnabled.value=false })
watch(selected, () => { selectedAddressId.value = null })
const products = ref<Product[]>([])
const marketPage=ref(1),marketTotal=ref(0),marketBusy=ref(false),marketSize=12
let marketRequest=0,marketFilterTimer:ReturnType<typeof setTimeout>|undefined
const productImages = ref<Record<number, string[]>>({})
/* 详情页图片画廊：当前看图序号、当前商品图片列表、上/下一张 */
const detailImageIndex = ref(0)
const detailImages = computed(() => {
  const id = selected.value?.id
  if (id === undefined) return []
  return productImages.value[id] || []
})
const detailImageCurrent = computed(() => detailImages.value[Math.min(detailImageIndex.value, detailImages.value.length - 1)] || '')
function shiftDetailImage(step: number) {
  const total = detailImages.value.length
  if (!total) return
  detailImageIndex.value = (detailImageIndex.value + step + total) % total
}
watch(selected, () => { detailImageIndex.value = 0 })
async function loadProductImages(id: number) {
  try { const result = await fetch(`${apiBase}/products/${id}/images`).then(response => response.json()); if (result.code === 0) productImages.value[id] = result.data.map((image: { url: string }) => new URL(image.url, apiBase).href) }
  catch { productImages.value[id] = [] }
}
async function uploadProductImage(product: Product, event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file || !requireLogin()) return
  if (file.size > 5 * 1024 * 1024) { notice.value = '图片不能超过 5 MB'; input.value = ''; return }
  const form = new FormData(); form.append('file', file)
  try { const response = await fetch(`${apiBase}/products/${product.id}/images`, { method: 'POST', headers: headers(), body: form }); const result = await response.json(); notice.value = response.ok && result.code === 0 ? '商品图片上传成功。' : (result.message || '上传失败，请检查图片格式、尺寸或数量'); await loadProductImages(product.id) }
  catch { notice.value = '图片上传失败，请稍后重试。' }
  finally { input.value = '' }
}
async function deleteProductImage(product: Product, url: string) {
  if (!requireLogin() || !window.confirm('确认移除此商品图片？')) return
  const id = url.substring(url.lastIndexOf('/') + 1)
  try { const response = await fetch(`${apiBase}/products/${product.id}/images/${id}`, { method: 'DELETE', headers: headers() }); const result = await response.json(); notice.value = response.ok && result.code === 0 ? '图片已从商品展示中移除。' : (result.message || '移除失败'); await loadProductImages(product.id) }
  catch { notice.value = '暂时无法移除图片。' }
}
const myProducts = ref<Product[]>([])
const myProductsPage=ref(1),myProductsTotal=ref(0),myProductsStatus=ref(''),myProductsBusy=ref(false)
const myProductsSize=12
let myProductsRequest=0
const orders = ref<Order[]>([])
const ordersPage=ref(1),ordersTotal=ref(0),ordersStatus=ref(''),ordersDirection=ref('ALL'),ordersBusy=ref(false),ordersSize=12
const orderStatuses=['PENDING_PAYMENT','PAID','SHIPPED','COMPLETED','CANCELED','REFUNDING','DISPUTED','REFUNDED']
let ordersRequest=0
const tickets = ref<Ticket[]>([])
const ticketUnread = ref<Record<number, number>>({})
const messages = ref<Notice[]>([])
const chats = ref<Chat[]>([])
const reports = ref<Report[]>([])
const penalties = ref<Report[]>([])
async function loadPenalties() {
  if (!requireLogin()) return
  const session=token.value,identity=memberId.value
  try {
    const response=await fetch(`${apiBase}/reports/penalties`,{headers:headers(),signal:AbortSignal.timeout(8000)}),result=await response.json()
    if(session!==token.value||identity!==memberId.value)return
    if(response.status===401){clearSession();notice.value='登录已失效，请重新登录。';return}
    if(!response.ok||result.code!==0)throw new Error(result.message||'处罚记录加载失败。')
    penalties.value=result.data
  }catch(error){if(session===token.value&&identity===memberId.value)notice.value=error instanceof Error?error.message:'处罚记录加载失败。'}
}
const appeals = ref<Appeal[]>([])
const appealSubmitting = ref<number | null>(null)
const pendingAppeal = (reportId: number) => appeals.value.some(item => item.report_id === reportId && item.status === 'PENDING')
const appealStatusLabel = (status: string) => ({PENDING:'等待管理员复核',APPROVED:'已通过',REJECTED:'未通过'} as Record<string,string>)[status] || status
async function refreshGovernance() {
  if (!requireLogin()) return
  await Promise.all([loadPenalties(), loadAppeals(), loadMyProducts(), loadProducts()])
}
onMounted(() => { if (token.value) void refreshGovernance() })
watch(token, () => { if (token.value) void refreshGovernance() })
const chatPeer = ref<{ id?: number; sellerId: number; seller: string } | null>(null)
type AssistantRecord = { id: number; order_no?: string; order_id?: number; amount?: number; status: string; create_time?: string }
type AssistantEntry = {
  role: 'USER' | 'ASSISTANT'
  content: string
  at?: string
  intent?: string
  traceId?: string
  matched?: boolean
  suggestHandoff?: boolean
  records?: AssistantRecord[]
  loginRequired?: boolean
  draft?: { subject: string; content: string; orderId?: number; priority?: string; priorityReason?: string }
  feedback?: 'up' | 'down'
}
const ticketDraft = ref<{ subject: string; content: string; orderId?: number; priority?:string; priorityReason?:string } | null>(null)
const assistantHistory = ref<AssistantEntry[]>([])
const assistantQuestion = ref(''), ticketSubmitting = ref(false), assistantBusy = ref(false)
const assistantLog = useTemplateRef<HTMLElement>('assistantLog')
let handoffRetry: { payload: string; requestId: string } | undefined
const pendingHandoff = ref(false)
const handoffContext = ref({ evidenceSummary: '', attemptedSolutions: '' })
function handoffCacheKey() { return `secondhand-handoff:${apiBase}:${memberId.value}` }
function clearHandoffRetry() {
  try { sessionStorage.removeItem(handoffCacheKey()) } catch { }
  handoffRetry = undefined; pendingHandoff.value = false
}
function loadHandoffRetry() {
  handoffRetry = undefined; pendingHandoff.value = false
  if (!token.value || !memberId.value) return
  try {
    const cached = sessionStorage.getItem(handoffCacheKey())
    if (!cached) return
    const saved = JSON.parse(cached)
    if (typeof saved.payload !== 'string' || saved.payload.length > 50000 || typeof saved.requestId !== 'string' || !/^[0-9a-f-]{36}$/.test(saved.requestId)) throw new Error('invalid recovery record')
    const payload = JSON.parse(saved.payload)
    if (typeof payload.subject !== 'string' || typeof payload.content !== 'string' || typeof payload.question !== 'string' || !Array.isArray(payload.messages)) throw new Error('invalid recovery payload')
    handoffRetry = { payload: saved.payload, requestId: saved.requestId }; pendingHandoff.value = true
  } catch { clearHandoffRetry() }
}
loadHandoffRetry()
function restoreHandoff() {
  if (!handoffRetry) return
  const saved = JSON.parse(handoffRetry.payload)
  ticketDraft.value = { subject: saved.subject, content: saved.content, orderId: saved.orderId }
  assistantQuestion.value = saved.question; assistantHistory.value = saved.messages
  handoffContext.value = { evidenceSummary: saved.evidenceSummary, attemptedSolutions: saved.attemptedSolutions }
  showTicket.value = true
  notice.value = '已恢复未确认转接。请保持原内容并重试，以核对原请求结果。'
}
let assistantRequest: AbortController | undefined
watch(token, () => { assistantRequest?.abort(); assistantRequest = undefined; assistantBusy.value = false; ticketDraft.value = null; showTicket.value = false; assistantHistory.value = []; assistantQuestion.value = ''; loadHandoffRetry(); handoffContext.value = { evidenceSummary: '', attemptedSolutions: '' } })
watch(showTicket, (open) => { if (!open) ticketDraft.value = null })
const evidenceTarget = ref<{ kind: 'REPORT' | 'REFUND'; id: number; canUpload: boolean } | null>(null)
const evidenceUrls = ref<string[]>([]), evidenceBusy = ref(false)
let evidenceVersion = 0
function closeEvidence() {
  evidenceVersion++
  evidenceUrls.value.forEach(url => URL.revokeObjectURL(url))
  evidenceUrls.value = []; evidenceTarget.value = null
}
async function openEvidence(kind: 'REPORT' | 'REFUND', id: number, canUpload: boolean) {
  if (!requireLogin()) return
  closeEvidence(); evidenceTarget.value = { kind, id, canUpload }
  const version = evidenceVersion, session = token.value
  try {
    const response = await fetch(`${apiBase}/evidence/${kind}/${id}`, { headers: headers() })
    const result = await response.json()
    if (!response.ok || result.code !== 0) throw new Error(result.message || '凭证加载失败')
    for (const item of result.data as { id: string }[]) {
      const image = await fetch(`${apiBase}/evidence-files/${item.id}`, { headers: { Authorization: `Bearer ${session}` } })
      if (!image.ok) throw new Error('凭证图片读取失败')
      const blob = await image.blob()
      if (version !== evidenceVersion || token.value !== session) return
      evidenceUrls.value.push(URL.createObjectURL(blob))
    }
  } catch (error) { if (version === evidenceVersion && token.value === session) notice.value = error instanceof Error ? error.message : '凭证加载失败' }
}
async function uploadEvidence(event: Event) {
  const input = event.target as HTMLInputElement, file = input.files?.[0], target = evidenceTarget.value
  if (!file || !target?.canUpload || evidenceBusy.value || !requireLogin()) return
  if (file.size > 5 * 1024 * 1024) { notice.value = '凭证不能超过 5 MB'; input.value = ''; return }
  const session = token.value
  evidenceBusy.value = true
  const form = new FormData(); form.append('file', file)
  try {
    const response = await fetch(`${apiBase}/evidence/${target.kind}/${target.id}`, { method: 'POST', headers: headers(), body: form })
    const result = await response.json()
    if (token.value !== session) return
    notice.value = response.ok && result.code === 0 ? '私有凭证已上传。' : (result.message || '上传失败，请检查图片或数量限制')
    if (evidenceTarget.value?.id === target.id && evidenceTarget.value.kind === target.kind) await openEvidence(target.kind, target.id, target.canUpload)
  } catch { if (token.value === session) notice.value = '凭证上传失败，请稍后重试。' }
  finally { evidenceBusy.value = false; input.value = '' }
}
const refunds = ref<{ id: number; order_id: number; applicant_id: number; seller_id: number; reason: string; status: string; ticket_id?: number }[]>([])
async function requestRefundDispute(id: number) {
  const note = window.prompt('请说明需要客服介入的原因，提交后转为争议工单')
  if (!note?.trim() || !requireLogin() || !window.confirm('确认提交退款争议并请求客服介入吗？')) return
  try { const response = await fetch(`${apiBase}/refunds/${id}/dispute`, { method: 'POST', headers: headers({ 'Content-Type': 'application/json' }), body: JSON.stringify({ note: note.trim() }) }); const result = await response.json(); notice.value = result.code === 0 ? '争议工单已创建。' : (result.message || '请求失败'); await Promise.all([loadRefunds(), loadOrders(), loadTickets()]) }
  catch { notice.value = '暂时无法请求客服介入。' }
}
async function loadRefunds() {
  if (!requireLogin()) return
  try { const response = await fetch(`${apiBase}/refunds/mine`, { headers: headers() }); const result = await response.json(); if (result.code === 0) refunds.value = result.data; else notice.value = result.message || '售后加载失败' }
  catch { notice.value = '暂时无法加载售后申请。' }
}
async function viewOrderFlows(order: Order) {
  if (!requireLogin()) return
  try {
    const response = await fetch(`${apiBase}/orders/${order.id}/flows`, { headers: headers() })
    const result = await response.json()
    if (!response.ok || result.code !== 0) { notice.value = result.message || '流水加载失败'; return }
    window.alert(result.data.map((flow: { flow_no: string; type: string; amount: number; status: string; create_time: string }) => `${flow.flow_no}\n${flow.type === 'PAY' ? '模拟支付' : '模拟退款'} ¥${flow.amount} · ${flow.status}\n${new Date(flow.create_time).toLocaleString()}`).join('\n\n') || '此订单尚无交易流水')
  } catch { notice.value = '暂时无法查询交易流水。' }
}
async function viewRefundHistory(id: number) {
  if (!requireLogin()) return
  try {
    const response = await fetch(`${apiBase}/refunds/${id}/history`, { headers: headers() })
    const result = await response.json()
    if (!response.ok || result.code !== 0) { notice.value = result.message || '处理历史加载失败'; return }
    window.alert(result.data.map((entry: { create_time: string; actor_type: string; action: string; to_status: string; note: string }) => `${new Date(entry.create_time).toLocaleString()} · ${entry.actor_type} · ${entry.action} → ${entry.to_status}\n${entry.note}`).join('\n\n') || '暂无历史；旧退款不补造处理记录')
  } catch { notice.value = '暂时无法查询退款处理历史。' }
}
async function respondRefund(id: number, decision: 'APPROVE' | 'REJECT') {
  const note = window.prompt(decision === 'APPROVE' ? '请输入同意退款说明' : '请输入拒绝原因，拒绝后自动创建争议工单')
  if (!note?.trim()) return
  if (!window.confirm(decision === 'APPROVE' ? '确认同意退款吗？' : '确认拒绝退款并转为争议工单吗？')) return
  try { const response = await fetch(`${apiBase}/refunds/${id}/seller-response`, { method: 'POST', headers: headers({ 'Content-Type': 'application/json' }), body: JSON.stringify({ decision, note: note.trim() }) }); const result = await response.json(); notice.value = result.code === 0 ? '卖家响应已保存。' : (result.message || '响应失败'); await Promise.all([loadRefunds(), loadOrders(), loadTickets()]) }
  catch { notice.value = '暂时无法处理退款。' }
}
function toProduct(raw: ApiProduct): Product {
  const condition = raw.condition_level >= 9 ? '九成新' : raw.condition_level >= 8 ? '八成新' : '七成新'
  return { id: raw.id, sellerId: raw.seller_id, title: raw.title, price: raw.price, category: raw.category || '生活用品', condition, seller: raw.seller_nickname || `同学 #${raw.seller_id}`, campus: '校内自提', description: raw.description || '卖家暂未补充商品描述。', status: raw.status, createTime: raw.create_time, wantCount: raw.want_count ?? 0 }
}
let productDetailVersion = 0
async function openProduct(product: Product) {
  const version = ++productDetailVersion
  try {
    const response = await fetch(`${apiBase}/products/${product.id}`, { signal: AbortSignal.timeout(8000) })
    const result = await response.json()
    if (version !== productDetailVersion) return
    if (response.ok && result.code === 0) { selected.value = toProduct(result.data); await loadProductImages(product.id) }
    else { selected.value = null; notice.value = result.message || '商品已不可交易，请刷新列表。'; await loadProducts() }
  } catch { if (version === productDetailVersion) notice.value = '商品详情读取失败，请稍后重试。' }
}
async function loadProducts(page:number=marketPage.value) {
  const version=++marketRequest
  marketBusy.value=true
  try {
    const query=new URLSearchParams({page:String(page),size:String(marketSize),sort:sortMode.value,minCondition:String(minCondition.value)})
    if(keyword.value.trim())query.set('keyword',keyword.value.trim())
    if(activeCategory.value!=='全部')query.set('category',activeCategory.value)
    if(minPrice.value!==null&&String(minPrice.value)!=='')query.set('minPrice',String(minPrice.value))
    if(maxPrice.value!==null&&String(maxPrice.value)!=='')query.set('maxPrice',String(maxPrice.value))
    const response = await fetch(`${apiBase}/products?${query}`,{signal:AbortSignal.timeout(8000)})
    const result = await response.json()
    if(version!==marketRequest)return
    if(response.ok&&result.code===0){
      const last=Math.max(1,Math.ceil(result.data.total/marketSize))
      if(page>last){await loadProducts(last);return}
      marketPage.value=result.data.page;marketTotal.value=result.data.total
      products.value=result.data.records.map(toProduct)
      await Promise.all(products.value.map(product=>loadProductImages(product.id)))
    }else{products.value=[];marketTotal.value=0;notice.value=result.message||'市场查询失败'}
  } catch { if(version===marketRequest)notice.value = '无法连接后端，请稍后刷新重试。' }
  finally{if(version===marketRequest)marketBusy.value=false}
}
watch([keyword,activeCategory,minPrice,maxPrice,minCondition,sortMode],()=>{
  marketRequest++;marketPage.value=1;marketBusy.value=true
  clearTimeout(marketFilterTimer);marketFilterTimer=setTimeout(()=>void loadProducts(1),250)
})
onUnmounted(()=>{marketRequest++;clearTimeout(marketFilterTimer)})
/* 空结果出口：一把清掉筛选与关键词，回到初始市场列表 */
function clearMarketFilters() {
  keyword.value = ''
  activeCategory.value = '全部'
  minPrice.value = null
  maxPrice.value = null
  minCondition.value = 0
  sortMode.value = 'default'
  filtersOpen.value = false
}
/* 收藏：卡片心跳、收藏页与乐观更新 */
type ApiFavorite = ApiProduct & { product_id: number; favorite_time?: string; seller_nickname?: string }
const favoriteIds = ref<number[]>([])
const favoritePulse = ref(0)
const favoritePending = ref<number[]>([])
const favorites = ref<Product[]>([])
const favoritesPage = ref(1), favoritesTotal = ref(0), favoritesBusy = ref(false)
const favoritesSize = 12
const favPageStats = computed(() => {
  const onSale = favorites.value.filter(product => product.status === 'ON_SALE').length
  return { onSale, inactive: favorites.value.length - onSale }
})
function toFavoriteProduct(raw: ApiFavorite): Product {
  return toProduct({ ...raw, id: raw.product_id ?? raw.id })
}
async function loadFavoriteIds() {
  if (!token.value) { favoriteIds.value = []; return }
  try {
    const response = await fetch(`${apiBase}/favorites/ids`, { headers: headers(), signal: AbortSignal.timeout(8000) })
    const result = await response.json()
    if (response.ok && result.code === 0) favoriteIds.value = (result.data || []).map(Number)
  } catch { /* 收藏标记加载失败不影响浏览 */ }
}
async function loadFavorites(page = favoritesPage.value) {
  if (!token.value) { favorites.value = []; favoritesTotal.value = 0; return }
  favoritesBusy.value = true
  try {
    const response = await fetch(`${apiBase}/favorites?page=${page}&size=${favoritesSize}`, { headers: headers(), signal: AbortSignal.timeout(8000) })
    const result = await response.json()
    if (response.ok && result.code === 0) {
      favoritesPage.value = result.data.page
      favoritesTotal.value = result.data.total
      favorites.value = result.data.records.map(toFavoriteProduct)
      favoriteIds.value = Array.from(new Set([...favoriteIds.value, ...favorites.value.map(product => product.id)]))
      await Promise.all(favorites.value.map(product => loadProductImages(product.id)))
    } else { favorites.value = []; favoritesTotal.value = 0; notice.value = result.message || '收藏列表加载失败' }
  } catch { notice.value = '收藏列表加载失败，请检查连接后重试。' }
  finally { favoritesBusy.value = false }
}
async function toggleFavorite(product: Product) {
  if (!requireLogin()) return
  if (favoritePending.value.includes(product.id)) return
  if (product.sellerId === memberId.value) { notice.value = '不能收藏自己发布的商品。'; return }
  const wasFavorite = favoriteIds.value.includes(product.id)
  if (!wasFavorite && product.status !== 'ON_SALE') { notice.value = '商品当前不可收藏，可能已下架或售出。'; return }
  favoritePending.value = [...favoritePending.value, product.id]
  favoriteIds.value = wasFavorite ? favoriteIds.value.filter(id => id !== product.id) : [product.id, ...favoriteIds.value]
  if (!wasFavorite) {
    favoritePulse.value = product.id
    window.setTimeout(() => { if (favoritePulse.value === product.id) favoritePulse.value = 0 }, 460)
  }
  try {
    const response = await fetch(`${apiBase}/favorites/${product.id}`, { method: wasFavorite ? 'DELETE' : 'POST', headers: headers(), signal: AbortSignal.timeout(8000) })
    const result = await response.json()
    if (!response.ok || result.code !== 0) throw new Error(result.message || '收藏操作失败')
    if (wasFavorite) {
      favorites.value = favorites.value.filter(item => item.id !== product.id)
      favoritesTotal.value = Math.max(0, favoritesTotal.value - 1)
      notice.value = '已取消收藏。'
    } else notice.value = '已加入收藏，可在“收藏”页查看。'
  } catch (error) {
    favoriteIds.value = wasFavorite ? [product.id, ...favoriteIds.value] : favoriteIds.value.filter(id => id !== product.id)
    notice.value = error instanceof Error ? error.message : '收藏操作失败，请稍后重试。'
  } finally { favoritePending.value = favoritePending.value.filter(id => id !== product.id) }
}
watch(token, value => {
  favoriteIds.value = []
  if (!value) return
  void loadFavoriteIds()
  if (activePage.value === 'favorites') void loadFavorites(1)
})
async function loadMyProducts(page:number|Event=myProductsPage.value) {
  if (!requireLogin()) return
  if(typeof page!=='number')page=myProductsPage.value
  const version=++myProductsRequest,session=token.value,identity=memberId.value
  myProductsBusy.value=true
  try {
    const query=new URLSearchParams({page:String(page),size:String(myProductsSize)})
    if(myProductsStatus.value)query.set('status',myProductsStatus.value)
    const response = await fetch(`${apiBase}/products/mine?${query}`, { headers: headers(),signal:AbortSignal.timeout(8000) })
    const result = await response.json()
    if(version!==myProductsRequest||session!==token.value||identity!==memberId.value)return
    if (response.ok && result.code === 0) {
      const last=Math.max(1,Math.ceil(result.data.total/myProductsSize))
      if(page>last){await loadMyProducts(last);return}
      myProductsTotal.value=result.data.total;myProductsPage.value=result.data.page
      myProducts.value = result.data.records.map(toProduct)
      await Promise.all(myProducts.value.filter(product=>product.status==='ON_SALE').map(product => loadProductImages(product.id)))
      void loadMineStats()
    }
    else notice.value = result.message || '加载我的发布失败'
  } catch { if(version===myProductsRequest&&session===token.value)notice.value = '加载我的发布失败，请检查连接后重试。' }
  finally{if(version===myProductsRequest)myProductsBusy.value=false}
}
watch(myProductsStatus,()=>{myProductsPage.value=1;if(token.value)void loadMyProducts(1)})
type CountMap = Record<string, number>
const mineStats = ref<CountMap>({ ON_SALE: 0, LOCKED: 0, OFF_SHELF: 0, SOLD: 0 })
const mineStatsReady = ref(false)
const mineTotal = computed(() => Object.values(mineStats.value).reduce((sum, n) => sum + n, 0))
async function loadMineStats() {
  if (!token.value) { mineStatsReady.value = false; return }
  const session = token.value, identity = memberId.value, statuses = ['ON_SALE', 'LOCKED', 'OFF_SHELF', 'SOLD']
  const next: CountMap = {}
  await Promise.all(statuses.map(async status => {
    try {
      const result = await fetch(`${apiBase}/products/mine?page=1&size=1&status=${status}`, { headers: headers(), signal: AbortSignal.timeout(8000) }).then(r => r.json())
      next[status] = result.code === 0 ? Number(result.data.total || 0) : 0
    } catch { next[status] = 0 }
  }))
  if (session !== token.value || identity !== memberId.value) return
  mineStats.value = next
  mineStatsReady.value = true
}
const orderStats = ref<CountMap>({ PENDING_PAYMENT: 0, PAID: 0, SHIPPED: 0, COMPLETED: 0 })
const orderStatsReady = ref(false)
async function loadOrderStats() {
  if (!token.value) { orderStatsReady.value = false; return }
  const session = token.value, identity = memberId.value, statuses = ['PENDING_PAYMENT', 'PAID', 'SHIPPED', 'COMPLETED']
  const next: CountMap = {}
  await Promise.all(statuses.map(async status => {
    try {
      const result = await fetch(`${apiBase}/orders/mine?page=1&size=1&direction=ALL&status=${status}`, { headers: headers(), signal: AbortSignal.timeout(8000) }).then(r => r.json())
      next[status] = result.code === 0 ? Number(result.data.total || 0) : 0
    } catch { next[status] = 0 }
  }))
  if (session !== token.value || identity !== memberId.value) return
  orderStats.value = next
  orderStatsReady.value = true
}
const pickOrderStatus = (status: string) => {
  if (ordersStatus.value === status) { ordersStatus.value = ''; return }
  ordersDirection.value = 'ALL'
  ordersStatus.value = status
}
const noticeFilter = ref<'ALL' | 'UNREAD'>('ALL')
const filteredMessages = computed(() => noticeFilter.value === 'UNREAD' ? messages.value.filter(item => !item.read_status) : messages.value)
const ticketFilter = ref<'ALL' | 'WAITING' | 'PROCESSING' | 'DONE'>('ALL')
const filteredTickets = computed(() => {
  if (ticketFilter.value === 'WAITING') return tickets.value.filter(item => item.status === 'WAITING')
  if (ticketFilter.value === 'PROCESSING') return tickets.value.filter(item => item.status === 'PROCESSING' || item.status === 'ESCALATED')
  if (ticketFilter.value === 'DONE') return tickets.value.filter(item => item.status === 'RESOLVED' || item.status === 'CLOSED')
  return tickets.value
})
const ticketStats = computed(() => {
  const stats = { waiting: 0, processing: 0, done: 0, unread: 0 }
  for (const item of tickets.value) {
    if (item.status === 'WAITING') stats.waiting++
    else if (item.status === 'PROCESSING' || item.status === 'ESCALATED') stats.processing++
    else if (item.status === 'RESOLVED' || item.status === 'CLOSED') stats.done++
    stats.unread += Number(ticketUnread.value[item.id] || 0)
  }
  return stats
})
async function editProduct(product: Product) {
  if (!requireLogin()) return
  const title = window.prompt('商品标题', product.title)
  if (!title?.trim()) return
  const priceText = window.prompt('售价（元）', String(product.price))
  const price = Number(priceText)
  if (!Number.isFinite(price) || price <= 0) { notice.value = '请输入有效售价。'; return }
  const description = window.prompt('商品描述', product.description)
  if (description === null || !window.confirm('确认保存商品信息和售价的修改吗？')) return
  try {
    const response = await fetch(`${apiBase}/products/${product.id}`, { method: 'PUT', headers: headers({ 'Content-Type': 'application/json' }), body: JSON.stringify({ title: title.trim(), price, category: product.category, conditionLevel: product.condition === '九成新' ? 9 : product.condition === '八成新' ? 8 : 7, description: description.trim() }) })
    const result = await response.json()
    if (result.code !== 0) { notice.value = result.message || '修改失败'; return }
    notice.value = '商品信息已更新。'; await Promise.all([loadProducts(), loadMyProducts()])
  } catch { notice.value = '后端暂未启动，暂不能修改商品。' }
}
async function offShelfProduct(product: Product) {
  if (!requireLogin() || !window.confirm(`确认下架“${product.title}”吗？`)) return
  try {
    const response = await fetch(`${apiBase}/products/${product.id}/off-shelf`, { method: 'POST', headers: headers() })
    const result = await response.json()
    if (result.code !== 0) { notice.value = result.message || '下架失败'; return }
    notice.value = '商品已下架。'; await Promise.all([loadProducts(), loadMyProducts()])
  } catch { notice.value = '后端暂未启动，暂不能下架商品。' }
}
onMounted(()=>void loadProducts())
const visibleProducts=computed(()=>products.value)

/* 推荐轨道：按分类轮流取，最多 8 件，避免整条都是同一类 */
const recommendations = computed(() => {
  const pool = products.value.filter(product => product.status === 'ON_SALE')
  if (!pool.length) return []
  const grouped = new Map<string, Product[]>()
  pool.forEach(product => {
    const list = grouped.get(product.category)
    if (list) list.push(product)
    else grouped.set(product.category, [product])
  })
  const picked: Product[] = []
  for (let round = 0; round < 8 && picked.length < 8; round++) {
    for (const list of grouped.values()) {
      const item = list[round]
      if (item && picked.length < 8) picked.push(item)
    }
  }
  return picked
})
const unreadNoticeCount = computed(() => messages.value.filter((item) => !item.read_status).length)
const unreadChatCount = computed(() => chats.value.filter((item) => item.receiver_id === memberId.value && !item.read_status).length)
let messageTimer: ReturnType<typeof setInterval> | undefined
let messageRequest: AbortController | undefined
function clearSession() {
  showPasswordChange.value = false
  activeTicketChat.value = null
  closeEvidence()
  token.value = ''; nickname.value = ''; memberId.value = 0
  for (const key of ['secondhand-token', 'secondhand-nickname', 'secondhand-member-id']) localStorage.removeItem(key)
  ordersRequest++;ordersPage.value=1;ordersTotal.value=0;ordersStatus.value='';ordersDirection.value='ALL';ordersBusy.value=false
  orders.value = []; myProducts.value = []; tickets.value = []; messages.value = []; chats.value = []; reports.value = []; appeals.value = []
  myProductsRequest++;myProductsPage.value=1;myProductsTotal.value=0;myProductsStatus.value='';myProductsBusy.value=false
  refunds.value = []
  penalties.value = []
  ticketUnread.value = {}
  showChat.value = false; showTicket.value = false; showPublish.value = false; chatPeer.value = null
}
async function syncMessages() {
  if (!token.value || document.hidden || messageRequest) return
  const sessionToken = token.value
  const controller = new AbortController()
  messageRequest = controller
  const timeout = setTimeout(() => controller.abort(), 8000)
  try {
    const responses = await Promise.all(['/notices', '/chats/mine', '/ticket-chat/unread'].map(path => fetch(`${apiBase}${path}`, {
      headers: { Authorization: `Bearer ${sessionToken}` }, signal: controller.signal
    })))
    if (token.value !== sessionToken) return
    if (responses.some(response => response.status === 401)) {
      clearSession(); notice.value = '登录已失效，请重新登录。'; return
    }
    const [noticeResult, chatResult, ticketResult] = await Promise.all(responses.map(response => response.json()))
    if (token.value !== sessionToken) return
    if (noticeResult.code === 0) messages.value = noticeResult.data
    if (chatResult.code === 0) chats.value = chatResult.data
    if (ticketResult.code === 0) ticketUnread.value = Object.fromEntries(ticketResult.data.map((item: { ticket_id: number; unread_count: number }) => [item.ticket_id, Number(item.unread_count)]))
  } catch {
    // A temporary connection failure keeps the last successfully loaded messages.
  } finally {
    clearTimeout(timeout)
    if (messageRequest === controller) messageRequest = undefined
  }
}
function resumeMessages() { if (!document.hidden) void syncMessages() }
watch(token, () => { messageRequest?.abort(); messageRequest = undefined; void syncMessages() })
onMounted(() => {
  void syncMessages()
  messageTimer = setInterval(() => { void syncMessages() }, 3000)
  document.addEventListener('visibilitychange', resumeMessages)
  window.addEventListener('focus', resumeMessages)
})
onUnmounted(() => {
  closeEvidence()
  if (messageTimer) clearInterval(messageTimer)
  messageRequest?.abort()
  document.removeEventListener('visibilitychange', resumeMessages)
  window.removeEventListener('focus', resumeMessages)
})
function headers(extra: Record<string, string> = {}) { return { ...extra, ...(token.value ? { Authorization: `Bearer ${token.value}` } : {}) } }
function requireLogin() { if (token.value) return true; showAuth.value = true; notice.value = '请先登录后再进行交易操作。'; return false }
async function buyNow(product: Product) {
  if (!requireLogin()) return
  await orderSubmission.value?.buy(product.id,product.title,selectedAddressId.value)
}
async function onOrderCreated(orderNo:string) {
  notice.value=`订单 ${orderNo} 已确认，请继续模拟支付。`
  selected.value=null
  await loadOrders()
}
async function loadOrders(page:number|Event=ordersPage.value) {
  if(!requireLogin())return
  if(typeof page!=='number')page=ordersPage.value
  const version=++ordersRequest,session=token.value,identity=memberId.value
  ordersBusy.value=true
  try{
    const query=new URLSearchParams({page:String(page),size:String(ordersSize),direction:ordersDirection.value})
    if(ordersStatus.value)query.set('status',ordersStatus.value)
    const response=await fetch(`${apiBase}/orders/mine?${query}`,{headers:headers(),signal:AbortSignal.timeout(8000)})
    const result=await response.json()
    if(version!==ordersRequest||session!==token.value||identity!==memberId.value)return
    if(response.ok&&result.code===0){
      const last=Math.max(1,Math.ceil(result.data.total/ordersSize))
      if(page>last){await loadOrders(last);return}
      ordersPage.value=result.data.page;ordersTotal.value=result.data.total
      void loadOrderStats()
      orders.value=result.data.records.map((o: Record<string, unknown>)=>({id:o.id,orderNo:o.order_no,buyerId:o.buyer_id,sellerId:o.seller_id,amount:o.amount,status:o.status,logisticsNo:o.logistics_no,addressSnapshot:o.address_snapshot?JSON.parse(String(o.address_snapshot)):undefined}))
      await loadTradeCompletion(version,session,identity)
    }else notice.value=result.message||'订单加载失败'
  }catch{if(version===ordersRequest&&session===token.value)notice.value='订单加载失败，请重试。'}
  finally{if(version===ordersRequest)ordersBusy.value=false}
}
watch([ordersStatus,ordersDirection],()=>{ordersPage.value=1;if(token.value)void loadOrders(1)})
async function loadTradeCompletion(version:number,session:string,identity:number){
  try{
    const response=await fetch(`${apiBase}/orders/completion-features`,{headers:{Authorization:`Bearer ${session}`},signal:AbortSignal.timeout(8000)})
    if(version!==ordersRequest||session!==token.value||identity!==memberId.value)return
    if(response.status===404){tradeCompletionEnabled.value=false;return}
    if(!response.ok)throw new Error('无法确认交易扩展能力，请刷新订单')
    const feature=await response.json()
    tradeCompletionEnabled.value=feature.code===0&&feature.data.sellerConfirmation===true&&feature.data.orderReviews===true
    if(!tradeCompletionEnabled.value||!orders.value.length)return
    orders.value=orders.value.map(order=>({...order,confirmationUnknown:true}))
    const summaryResponse=await fetch(`${apiBase}/orders/completion-summary?orderIds=${orders.value.map(order=>order.id).join(',')}`,{headers:{Authorization:`Bearer ${session}`},signal:AbortSignal.timeout(8000)})
    const result=await summaryResponse.json()
    if(version!==ordersRequest||session!==token.value||identity!==memberId.value)return
    if(!summaryResponse.ok||result.code!==0)throw new Error(result.message||'确认状态读取失败，请刷新订单')
    const summary=new Map<number,Record<string,unknown>>(result.data.map((row:Record<string,unknown>)=>[Number(row.order_id),row]))
    orders.value=orders.value.map(order=>{const row=summary.get(order.id);return {...order,confirmationUnknown:!row,confirmationRequired:row?Number(row.required)!==0:undefined,sellerConfirmed:row?.confirmed_at!=null,reviewed:row?.reviewed===true}})
  }catch(error){if(version===ordersRequest&&session===token.value){orders.value=orders.value.map(order=>({...order,confirmationUnknown:true}));notice.value=error instanceof Error?error.message:'交易扩展读取失败，请刷新订单'}}
}
async function orderAction(order: Order, action: 'seller-confirm' | 'pay' | 'ship' | 'confirm-receipt' | 'cancel' | 'refund') { if (!requireLogin()) return; let url = `${apiBase}/orders/${order.id}/${action}`; let options: RequestInit = { method: 'POST', headers: headers({ 'Content-Type': 'application/json' }) }; if (action === 'refund') { const reason = window.prompt('请说明退款原因（最多 500 字）'); if (!reason?.trim()) return; url = `${apiBase}/refunds`; options.body = JSON.stringify({ orderId: order.id, reason: reason.trim() }); } if (action === 'ship') { const logisticsNo = window.prompt('请输入物流单号或校内交接说明'); if (!logisticsNo?.trim()) return; options.body = JSON.stringify({ logisticsNo: logisticsNo.trim() }); } const confirmation = {
    'seller-confirm': '确认接受此已支付订单并履约？确认后才可发货。',
    pay: '确认支付该订单吗？',
    ship: '确认已发货或安排交接，并提交填写的交接信息吗？',
    'confirm-receipt': '确认已收到商品并完成交易吗？',
    cancel: '确认取消该待支付订单吗？商品将恢复在售。',
    refund: '确认向卖家提交退款申请吗？',
  }[action]
  if (!window.confirm(confirmation)) return; try { const response = await fetch(url, options); const result = await response.json(); notice.value = result.code === 0 ? (action === 'refund' ? '退款申请已提交，等待卖家响应。' : action === 'cancel' ? '订单已取消，商品已恢复在售。' : '订单状态已更新。') : (result.message || '操作失败'); await loadOrders(); await loadMessages(); await loadRefunds(); } catch { notice.value = '后端暂未启动，暂不能处理订单。' } }
async function reportProduct(product: Product) { if (!requireLogin()) return; const reason = window.prompt('请简要说明举报原因（最多 500 字）'); if (!reason?.trim()) return; try { const response = await fetch(`${apiBase}/reports`, { method: 'POST', headers: headers({ 'Content-Type': 'application/json' }), body: JSON.stringify({ targetType: 'PRODUCT', targetId: product.id, reason: reason.trim() }) }); const result = await response.json(); notice.value = result.code === 0 ? '举报已提交，管理员将按流程复核。' : (result.message || '举报提交失败'); } catch { notice.value = '后端暂未启动，暂不能提交举报。' } }
async function reportUser(product: Product) { if (!requireLogin()) return; const reason = window.prompt('请说明举报该卖家的原因（最多 500 字）'); if (!reason?.trim()) return; try { const response = await fetch(`${apiBase}/reports`, { method: 'POST', headers: headers({ 'Content-Type': 'application/json' }), body: JSON.stringify({ targetType: 'USER', targetId: product.sellerId, reason: reason.trim() }) }); const result = await response.json(); notice.value = result.code === 0 ? '用户举报已提交，可在我的举报中查看进度。' : (result.message || '举报提交失败'); } catch { notice.value = '网络异常，暂不能提交举报。' } }
const publishing = ref(false)

/* 价格双滑块：0 表示“不限”，上限 2000，与数字输入框双向同步 */
const PRICE_CEILING = 2000
const sliderMin = computed<number>({
  get: () => minPrice.value ?? 0,
  set: (value) => {
    const next = Math.round(Number(value) || 0)
    const upper = maxPrice.value ?? PRICE_CEILING
    minPrice.value = next <= 0 ? null : Math.min(next, upper)
  },
})
const sliderMax = computed<number>({
  get: () => maxPrice.value ?? PRICE_CEILING,
  set: (value) => {
    const next = Math.round(Number(value) || 0)
    const lower = minPrice.value ?? 0
    maxPrice.value = next >= PRICE_CEILING ? null : Math.max(next, lower)
  },
})

/* 发布图片：拖拽上传 + 本地预览，文件同步进表单的 images 字段 */
type PublishImage = { file: File; url: string }
const publishImages = ref<PublishImage[]>([])
const publishDragging = ref(false)
const publishInput = useTemplateRef<HTMLInputElement>('publishInput')
function clearPublishImages() {
  publishImages.value.forEach(item => URL.revokeObjectURL(item.url))
  publishImages.value = []
}
function syncPublishInput() {
  const input = publishInput.value
  if (!input) return
  const transfer = new DataTransfer()
  publishImages.value.forEach(item => transfer.items.add(item.file))
  input.files = transfer.files
}
function acceptPublishImages(list: FileList | null) {
  if (!list || !list.length) return
  let rejected = ''
  for (const file of Array.from(list)) {
    if (publishImages.value.length >= 4) { rejected = '最多选择 4 张图片，多余的已忽略。'; break }
    if (!['image/png', 'image/jpeg'].includes(file.type)) { rejected = '仅支持 PNG/JPEG 图片。'; continue }
    if (file.size > 5 * 1024 * 1024) { rejected = '单张图片不能超过 5 MB。'; continue }
    publishImages.value.push({ file, url: URL.createObjectURL(file) })
  }
  if (rejected) notice.value = rejected
  syncPublishInput()
}
function pickPublishImages(event: Event) { acceptPublishImages((event.target as HTMLInputElement).files) }
function removePublishImage(index: number) {
  const removed = publishImages.value.splice(index, 1)[0]
  if (removed) URL.revokeObjectURL(removed.url)
  syncPublishInput()
}
function dropPublishImages(event: DragEvent) {
  publishDragging.value = false
  acceptPublishImages(event.dataTransfer?.files ?? null)
}
watch(showPublish, open => { if (!open) { publishDragging.value = false; clearPublishImages() } })

/* 发布时的同类参考价：按所选分类取在售均价，帮卖家判断"我该卖多少钱" */
const publishCategory = ref('教材')
const publishPrice = ref('')
const categoryAverage = ref<number | null>(null)
const categorySample = ref(0)
let categoryAverageRequest = 0
async function loadCategoryAverage(category: string) {
  const version = ++categoryAverageRequest
  try {
    const result = await fetch(`${apiBase}/products?category=${encodeURIComponent(category)}&size=50&page=1`).then(response => response.json())
    if (version !== categoryAverageRequest) return
    const records: Product[] = result.code === 0 ? result.data?.records ?? [] : []
    const prices = records.filter(item => item.status === 'ON_SALE').map(item => Number(item.price)).filter(price => price > 0)
    categorySample.value = prices.length
    categoryAverage.value = prices.length ? Math.round(prices.reduce((sum, price) => sum + price, 0) / prices.length) : null
  } catch {
    if (version !== categoryAverageRequest) return
    categoryAverage.value = null
    categorySample.value = 0
  }
}
const publishPriceHint = computed(() => {
  if (categoryAverage.value === null) {
    return categorySample.value === 0 ? `「${publishCategory.value}」暂时没有在售商品，价格可以先按心理价填写` : ''
  }
  const base = `同类均价 ¥${categoryAverage.value} · ${categorySample.value} 件在售`
  const price = Number(publishPrice.value)
  if (!Number.isFinite(price) || price <= 0) return base
  const delta = Math.round((price - categoryAverage.value) / categoryAverage.value * 100)
  if (delta === 0) return `${base} · 与均价持平`
  return `${base} · 你比均价${delta > 0 ? '高' : '低'} ${Math.abs(delta)}%`
})
watch(publishCategory, category => { if (showPublish.value) void loadCategoryAverage(category) })
watch(showPublish, open => { if (open) { publishPrice.value = ''; void loadCategoryAverage(publishCategory.value) } })

async function publish(event: Event) {
  if (publishing.value || !requireLogin()) return
  const form = new FormData(event.target as HTMLFormElement)
  const title = String(form.get('title') || '').trim(), price = Number(form.get('price'))
  const files = form.getAll('images').filter((value): value is File => value instanceof File && value.size > 0)
  if (!title || !Number.isFinite(price) || price <= 0) { notice.value = '请填写标题及有效价格。'; return }
  if (files.length > 4 || files.some(file => file.size > 5 * 1024 * 1024 || !['image/png', 'image/jpeg'].includes(file.type))) { notice.value = '最多选择 4 张 PNG/JPEG，每张不超过 5 MB。'; return }
  if (!window.confirm(`确认发布“${title}”，售价 ¥${price} 吗？`)) return
  publishing.value = true
  try {
    const condition = String(form.get('condition'))
    const response = await fetch(`${apiBase}/products`, { method: 'POST', headers: headers({ 'Content-Type': 'application/json' }), body: JSON.stringify({ title, price, category: String(form.get('category')), conditionLevel: condition === '九成新' ? 9 : condition === '八成新' ? 8 : 7, description: String(form.get('description') || '') }) })
    const result = await response.json()
    if (!response.ok || result.code !== 0) { notice.value = result.message || '发布失败'; return }
    const product = toProduct(result.data)
    product.seller = nickname.value || product.seller
    showPublish.value = false
    let failed = 0
    for (const file of files) {
      const upload = new FormData(); upload.append('file', file)
      try {
        const uploadResponse = await fetch(`${apiBase}/products/${product.id}/images`, { method: 'POST', headers: headers(), body: upload })
        const uploadResult = await uploadResponse.json()
        if (!uploadResponse.ok || uploadResult.code !== 0) failed++
      } catch { failed++ }
    }
    await loadProductImages(product.id)
    notice.value = failed ? `商品已发布，但 ${failed} 张图片上传失败，可在“我的发布”补传，请勿重复发布。` : '商品及所选图片已发布。'
    await Promise.all([loadMyProducts(),loadProducts()])
  } catch { notice.value = '发布请求未成功确认，请刷新“我的发布”核对后再重试。' }
  finally { publishing.value = false }
}
async function loadTickets() { if (!requireLogin()) return; const result = await fetch(`${apiBase}/tickets/mine`, { headers: headers() }).then(r => r.json()); if (result.code === 0) tickets.value = result.data }
async function viewTicketHistory(item: Ticket) {
  if (!requireLogin()) return
  try {
    const response = await fetch(`${apiBase}/tickets/${item.id}/history`, { headers: headers() })
    const result = await response.json()
    if (!response.ok || result.code !== 0) { notice.value = result.message || '无法加载处理历史'; return }
    window.alert(result.data.map((entry: { create_time: string; from_status?: string; to_status: string; note: string }) => `${new Date(entry.create_time).toLocaleString()} · ${entry.from_status || '提交'} → ${entry.to_status}\n${entry.note}`).join('\n\n') || '暂无处理历史')
  } catch { notice.value = '暂时无法连接服务，请稍后重试。' }
}
async function loadMessages() { if (!requireLogin()) return; const result = await fetch(`${apiBase}/notices`, { headers: headers() }).then(r => r.json()); if (result.code === 0) messages.value = result.data }
async function createTicket(event: Event) {
  if (!requireLogin() || ticketSubmitting.value) return
  const form = new FormData(event.target as HTMLFormElement), session = token.value
  const isHandoff = !!ticketDraft.value
  const body = { subject: form.get('subject'), content: form.get('content'), orderId: ticketDraft.value?.orderId }
  let payload: string
  if (isHandoff) {
    const transfer = { ...body, question: assistantQuestion.value || String(form.get('content')).slice(0, 1000), confirmed: true, reason: '用户核对草稿后确认转人工', evidenceSummary: form.get('evidenceSummary') || '', attemptedSolutions: form.get('attemptedSolutions') || '', messages: assistantHistory.value }
    const normalized = JSON.stringify(transfer)
    if (handoffRetry && handoffRetry.payload !== normalized) { notice.value = '有未确认的转接，请先点击恢复未确认转接并核对原请求，暂不创建新的转接。'; return }
    if (!handoffRetry) handoffRetry = { payload: normalized, requestId: crypto.randomUUID() }
    try { sessionStorage.setItem(handoffCacheKey(), JSON.stringify(handoffRetry)) }
    catch { clearHandoffRetry(); notice.value = '无法保存转接恢复信息，请允许浏览器使用当前标签页存储后重试。'; return }
    pendingHandoff.value = true
    payload = JSON.stringify({ ...transfer, requestId: handoffRetry.requestId })
  } else payload = JSON.stringify(body)
  ticketSubmitting.value = true
  try {
    const response = await fetch(`${apiBase}/${isHandoff ? 'assistant/handoff' : 'tickets'}`, { method: 'POST', headers: headers({ 'Content-Type': 'application/json' }), body: payload, signal: AbortSignal.timeout(10000) })
    const result = await response.json()
    if (session !== token.value) return
    if (!response.ok || result.code !== 0) { notice.value = result.message || '提交失败，请检查登录和关联订单。'; if (response.status < 500 && response.status !== 401 && isHandoff) clearHandoffRetry(); return }
    notice.value = isHandoff ? `已转人工，工单 #${result.data.ticketId} 及对话摘要已保存。` : '工单已提交，客服会尽快处理。'
    if (isHandoff) clearHandoffRetry(); showTicket.value = false; ticketDraft.value = null; await loadTickets()
  } catch { if (session === token.value) notice.value = isHandoff ? '转接结果未确认，请保持内容不变并重试；将使用相同幂等键。' : '工单提交结果未确认，请先刷新工单列表核对。' }
  finally { ticketSubmitting.value = false }
}
async function markRead(item: Notice) { const result = await fetch(`${apiBase}/notices/${item.id}/read`, {method:'POST',headers:headers()}).then(r=>r.json()); if(result.code===0)item.read_status=true }
async function markChatRead(item: Chat) { if (item.receiver_id !== memberId.value || item.read_status) return; const result = await fetch(`${apiBase}/chats/${item.id}/read`, {method:'POST',headers:headers()}).then(r=>r.json()); if(result.code===0)item.read_status=true }
async function loadAppeals() {
  if (!requireLogin()) return
  const session=token.value,identity=memberId.value
  try{
    const results=await Promise.all(['/reports/mine','/appeals/mine'].map(async path=>{
      const response=await fetch(`${apiBase}${path}`,{headers:headers(),signal:AbortSignal.timeout(8000)})
      return {status:response.status,ok:response.ok,body:await response.json()}
    }))
    if(session!==token.value||identity!==memberId.value)return
    if(results.some(result=>result.status===401)){clearSession();notice.value='登录已失效，请重新登录。';return}
    const failed=results.find(result=>!result.ok||result.body.code!==0)
    if(failed)throw new Error(failed.body.message||'举报与申诉加载失败。')
    reports.value=results[0]!.body.data;appeals.value=results[1]!.body.data
  }catch(error){if(session===token.value&&identity===memberId.value)notice.value=error instanceof Error?error.message:'举报与申诉加载失败。'}
}
async function createAppeal(report: Report) {
  if(!requireLogin() || appealSubmitting.value !== null)return
  if(pendingAppeal(report.id)){notice.value='这条处罚已有待审申诉，请等待管理员复核。';return}
  const reason=window.prompt(`对处理记录 #${report.id} 提出申诉：请说明异议或整改情况（最多 1000 字）。通过复核且无其他有效处罚时，已下架商品将自动恢复在售。`);if(!reason?.trim())return
  if(reason.trim().length>1000){notice.value='申诉说明不能超过 1000 字。';return}
  if (!window.confirm('确认提交申诉并交由管理员复核吗？')) return
  const session=token.value,identity=memberId.value
  appealSubmitting.value=report.id
  try{
    const response=await fetch(`${apiBase}/appeals`,{method:'POST',headers:headers({'Content-Type':'application/json'}),body:JSON.stringify({reportId:report.id,reason:reason.trim()}),signal:AbortSignal.timeout(8000)}),result=await response.json()
    if(session!==token.value||identity!==memberId.value)return
    if(response.status===401){clearSession();notice.value='登录已失效，请重新登录。';return}
    if(!response.ok||result.code!==0)throw new Error(result.message||'申诉提交失败')
    notice.value='申诉已提交，等待管理员终审。可在“下架申诉与处理进度”查看结果；通过且无其他有效处罚时自动恢复在售。';await Promise.all([loadAppeals(),loadPenalties()])
  }catch(error){if(session===token.value&&identity===memberId.value)notice.value=`${error instanceof Error?error.message:'申诉结果未确认'}；可刷新申诉列表核对，避免重复提交。`}
  finally { appealSubmitting.value=null }
}
async function loadChats() { if (!requireLogin()) return; const result = await fetch(`${apiBase}/chats/mine`, { headers: headers() }).then(r => r.json()); if (result.code === 0) chats.value = result.data }
function openChat(product: Product) { if (!requireLogin()) return; chatPeer.value = product; showChat.value = true; loadChats(); }
function replyChat(item: Chat) {
  if (!requireLogin()) return
  const peerId = item.sender_id === memberId.value ? item.receiver_id : item.sender_id
  chatPeer.value = { id: item.product_id, sellerId: peerId, seller: item.peer_nickname || `用户 #${peerId}` }
  showChat.value = true
  markChatRead(item).catch(() => { notice.value = '暂时无法更新已读状态。' })
}
async function sendChat(event: Event) { if (!chatPeer.value || !requireLogin()) return; const form = new FormData(event.target as HTMLFormElement); const result = await fetch(`${apiBase}/chats`, { method:'POST',headers:headers({'Content-Type':'application/json'}),body:JSON.stringify({receiverId:chatPeer.value.sellerId,productId:chatPeer.value.id,content:form.get('content')}) }).then(r=>r.json()); notice.value=result.code===0?'消息已发送。':(result.message||'发送失败'); if(result.code===0){(event.target as HTMLFormElement).reset();await loadChats()} }
function scrollAssistant() {
  nextTick(() => {
    const log = assistantLog.value
    if (log) log.scrollTop = log.scrollHeight
  })
}
function pushAssistant(entry: AssistantEntry) {
  assistantHistory.value = [...assistantHistory.value, entry].slice(-12)
  scrollAssistant()
}
function assistantEntry(content: string, extra: Partial<AssistantEntry> = {}): AssistantEntry {
  return { role: 'ASSISTANT', content: content.slice(0, 2000), at: new Date().toISOString(), ...extra }
}
async function askAssistant(question: string, tool?: string, recordUser = true) {
  const text = question.trim()
  if (!text || assistantBusy.value) return
  assistantRequest?.abort()
  const controller = new AbortController(); assistantRequest = controller
  const session = token.value
  const timeout = window.setTimeout(() => controller.abort(), 10000)
  assistantBusy.value = true
  if (recordUser) pushAssistant({ role: 'USER', content: text, at: new Date().toISOString() })
  try {
    const body: Record<string, string> = { question: text }
    if (tool) body.tool = tool
    const response = await fetch(`${apiBase}/assistant/ask`, { method: 'POST', headers: headers({ 'Content-Type': 'application/json' }), body: JSON.stringify(body), signal: controller.signal })
    const result = await response.json()
    if (session !== token.value || assistantRequest !== controller) return
    if (response.status === 401) { clearSession(); notice.value = '登录已失效，请重新登录。'; return }
    if (!response.ok || result.code !== 0) {
      pushAssistant(assistantEntry(result.message || '查询失败，请稍后重试。', { intent: 'ERROR' }))
      return
    }
    const data = result.data || {}
    pushAssistant(assistantEntry(String(data.answer || '已收到你的问题。'), {
      intent: data.intent ? String(data.intent) : undefined,
      traceId: data.traceId ? String(data.traceId) : (response.headers.get('X-Trace-Id') || undefined),
      matched: typeof data.matched === 'boolean' ? data.matched : undefined,
      suggestHandoff: data.suggestHandoff === true,
      records: Array.isArray(data.records) ? data.records as AssistantRecord[] : undefined,
      loginRequired: data.intent === 'LOGIN_REQUIRED',
      draft: data.draft as AssistantEntry['draft'],
    }))
    if (data.draft) {
      ticketDraft.value = data.draft
      handoffContext.value = { evidenceSummary: '', attemptedSolutions: '' }
      showTicket.value = true
    }
  } catch {
    if (session === token.value && assistantRequest === controller) pushAssistant(assistantEntry('查询中断或超时，请重试。', { intent: 'ERROR' }))
  } finally {
    window.clearTimeout(timeout)
    if (assistantRequest === controller) { assistantRequest = undefined; assistantBusy.value = false }
  }
}
function askFaq(event: Event) {
  event.preventDefault()
  const question = assistantQuestion.value.trim()
  if (!question || assistantBusy.value) return
  assistantQuestion.value = ''
  void askAssistant(question)
}
function quickAsk(question: string) {
  if (assistantBusy.value) return
  void askAssistant(question)
}
function questionBefore(entry: AssistantEntry) {
  const index = assistantHistory.value.indexOf(entry)
  for (let cursor = index - 1; cursor >= 0; cursor--) {
    if (assistantHistory.value[cursor].role === 'USER') return assistantHistory.value[cursor].content
  }
  return assistantQuestion.value
}
async function escalateEntry(entry: AssistantEntry) {
  if (assistantBusy.value) return
  if (!token.value) { showAuth.value = true; notice.value = '请先登录后再转人工。'; return }
  await askAssistant(questionBefore(entry), 'createTicket', false)
}
function canGiveFeedback(entry: AssistantEntry) {
  return entry.role === 'ASSISTANT' && ['FAQ', 'queryMyOrder', 'queryMyRefund'].includes(entry.intent || '')
}
function markAssistantFeedback(entry: AssistantEntry, value: 'up' | 'down') {
  entry.feedback = value
  if (value === 'up') { notice.value = '已记录：这个问题已解决。'; return }
  void escalateEntry(entry)
}
function openTicketForm() {
  if (!requireLogin()) return
  ticketDraft.value = null
  showTicket.value = true
}
function goLogin() {
  authMode.value = 'login'
  showAuth.value = true
}
onUnmounted(() => assistantRequest?.abort())
const registrationError = ref('')
async function auth(event: Event) { const form = new FormData(event.target as HTMLFormElement); const body: Record<string, string> = { username: String(form.get('username')), password: String(form.get('password')) }; if (authMode.value === 'register') {
    if (body.password !== form.get('confirmPassword')) {
      registrationError.value = '两次输入的密码不一致，请重新确认。'
      return
    }
    body.nickname = String(form.get('nickname'))
  }
  registrationError.value = ''; try { const response = await fetch(`${apiBase}/auth/${authMode.value === 'login' ? 'login' : 'register'}`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }); const result = await response.json(); if (result.code !== 0) { notice.value = result.message || '认证失败'; return } token.value = result.data.token; nickname.value = result.data.nickname; memberId.value = Number(result.data.memberId); localStorage.setItem('secondhand-token', token.value); localStorage.setItem('secondhand-nickname', nickname.value); localStorage.setItem('secondhand-member-id', String(memberId.value)); showAuth.value = false; notice.value = `欢迎回来，${nickname.value}。`; await Promise.all([loadOrders(),loadTickets(),loadMessages(),loadChats(),loadAppeals(),loadMyProducts()]) } catch { notice.value = '后端暂未启动，暂不能登录。' } }
function changePassword() { if (requireLogin()) showPasswordChange.value = true }
function passwordChanged() { clearSession(); notice.value = '登录密码已修改，请重新登录。' }
async function changeNickname() { if (!requireLogin()) return; const next = window.prompt('请输入新的昵称（最多 64 个字符）', nickname.value); if (!next?.trim()) return; try { const result = await fetch(`${apiBase}/profile`, { method: 'PUT', headers: headers({ 'Content-Type': 'application/json' }), body: JSON.stringify({ nickname: next.trim() }) }).then(r => r.json()); if (result.code !== 0) { notice.value = result.message || '昵称修改失败'; return } nickname.value = result.data.nickname; localStorage.setItem('secondhand-nickname', nickname.value); notice.value = '昵称已更新。'; } catch { notice.value = '后端暂未启动，暂不能修改昵称。' } }
async function logout() { const sessionHeaders = headers(); orderSubmission.value?.clear(); clearHandoffRetry(); clearSession(); await fetch(`${apiBase}/auth/logout`, { method: 'POST', headers: sessionHeaders }).catch(() => undefined) }
</script>

<template>
<OrderHistory v-if="activeOrderHistory !== null && token" :key="activeOrderHistory" :api-base="apiBase" :token="token" :order-id="activeOrderHistory" @close="activeOrderHistory=null" />
<OrderReviews v-if="activeOrderReviews && token" :key="`${token}:${activeOrderReviews.id}`" :api-base="apiBase" :token="token" :order-id="activeOrderReviews.id" :member-id="memberId" :status="activeOrderReviews.status" @close="activeOrderReviews=null" @updated="loadOrders()" />
  <TicketChat v-if="activeTicketChat && token" :key="activeTicketChat.id" :api-base="apiBase" :token="token" :ticket-id="activeTicketChat.id" :status="activeTicketChat.status" @close="activeTicketChat=null" />
  <ToastStack />
  <div v-if="evidenceTarget" class="mask" @click.self="closeEvidence"><section class="publish-dialog"><button class="close" @click="closeEvidence">×</button><h2>私有图片凭证</h2><p>仅相关用户及有权限的工作人员可读取，最多 4 张 PNG/JPEG，每张 5 MB。</p><label v-if="evidenceTarget.canUpload">补充凭证<input type="file" accept="image/png,image/jpeg" :disabled="evidenceBusy" @change="uploadEvidence" /></label><p v-if="!evidenceUrls.length">暂无已加载凭证。</p><img v-for="url in evidenceUrls" :key="url" :src="url" alt="私有凭证" style="max-width:100%;max-height:300px;object-fit:contain" /></section></div>
  <header class="topbar">
    <a class="brand" href="#market" @click="navigate('market', $event)"><span class="brand-symbol"><AppIcon name="exchange" :size="18" /></span>校园闲置</a>
    <nav aria-label="主导航">
      <a href="#market" :class="{ active: isNavActive('market') }" :aria-current="isNavActive('market') ? 'location' : undefined" @click="navigate('market', $event)"><AppIcon name="market" :size="15" />市场</a>
        <a href="#favorites" :class="{ active: isNavActive('favorites') }" :aria-current="isNavActive('favorites') ? 'location' : undefined" @click="navigate('favorites', $event)"><AppIcon name="heart" :size="15" />收藏<span v-if="favoriteIds.length">{{ favoriteIds.length }}</span></a>
      <a href="#my-products" :class="{ active: isNavActive('my-products') }" :aria-current="isNavActive('my-products') ? 'location' : undefined" @click="navigate('my-products', $event)"><AppIcon name="box" :size="15" />我的</a>
      <a href="#orders" :class="{ active: isNavActive('orders') }" :aria-current="isNavActive('orders') ? 'location' : undefined" @click="navigate('orders', $event)"><AppIcon name="orders" :size="15" />订单</a>
      <a href="#messages" :class="{ active: isNavActive('messages') }" :aria-current="isNavActive('messages') ? 'location' : undefined" @click="navigate('messages', $event)"><AppIcon name="message" :size="15" />消息<span v-if="unreadNoticeCount + unreadChatCount">{{ unreadNoticeCount + unreadChatCount }}</span></a>
      <a href="#support" :class="{ active: isNavActive('support') }" :aria-current="isNavActive('support') ? 'location' : undefined" @click="navigate('support', $event)"><AppIcon name="support" :size="15" />客服</a>
    </nav>
    <button class="primary publish-entry" type="button" @click="requireLogin() && (showPublish = true)"><AppIcon name="plus" :size="15" />发布</button>
    <div class="user"><template v-if="token"><span class="avatar">{{ nickname.slice(0, 1) }}</span><span class="user-name">{{ nickname }}</span></template><button v-else class="login-entry" type="button" @click="showAuth = true">登录</button></div>
  </header>
  <nav class="tabbar" aria-label="移动端导航">
    <a href="#market" :class="{ on: isNavActive('market') }" @click="navigate('market', $event)"><AppIcon name="market" :size="20" /><span>市场</span></a>
    <a href="#favorites" :class="{ on: isNavActive('favorites') }" @click="navigate('favorites', $event)"><AppIcon name="heart" :size="20" /><span>收藏</span><em v-if="favoriteIds.length">{{ favoriteIds.length }}</em></a>
    <button class="tabbar-publish" type="button" @click="requireLogin() && (showPublish = true)"><span class="tabbar-plus"><AppIcon name="plus" :size="18" /></span><span>发布</span></button>
    <a href="#orders" :class="{ on: isNavActive('orders') }" @click="navigate('orders', $event)"><AppIcon name="orders" :size="20" /><span>订单</span></a>
    <a href="#messages" :class="{ on: isNavActive('messages') }" @click="navigate('messages', $event)"><AppIcon name="message" :size="20" /><span>消息</span><em v-if="unreadNoticeCount + unreadChatCount">{{ unreadNoticeCount + unreadChatCount }}</em></a>
    <a href="#my-products" :class="{ on: isNavActive('my-products') }" @click="navigate('my-products', $event)"><AppIcon name="box" :size="20" /><span>我的</span></a>
  </nav>
  <main :class="{ 'has-page-rail': activePage !== 'market' }">
    <section v-if="activePage === 'market'" id="market" class="market page-view">
      <div class="market-hero">
        <div class="market-hero-intro">
          <div class="market-hero-copy">
            <p class="market-kicker"><span class="market-kicker-dot"></span>电子科技大学</p>
            <h1>校园二手，<br>校内自提</h1>
            <p class="market-lead">淘同校同学的教材、数码和生活用品，私信约时间，在校园里当面交接。</p>
          </div>
          <div class="market-illustration" aria-hidden="true">
            <span class="illustration-note illustration-note--book"><AppIcon name="book" /></span>
            <span class="illustration-note illustration-note--lamp"><AppIcon name="lamp" /></span>
            <span class="illustration-note illustration-note--bag"><AppIcon name="bag" /></span>
            <span class="illustration-pin"></span>
          </div>
        </div>
        <div class="market-hero-side">
          <label class="market-hero-search"><AppIcon name="search" :size="18" /><input v-model="keyword" type="search" aria-label="搜索商品" placeholder="搜教材、台灯、自行车"></label>
          <p class="market-side-label"><AppIcon name="grid" :size="14" />按分类逛</p>
          <div class="market-cats" role="group" aria-label="商品分类">
            <button v-for="category in categories" :key="category" type="button"
              :class="{ selected: activeCategory === category }" :aria-pressed="activeCategory === category"
              @click="activeCategory = category">
              <AppIcon :name="categoryIcons[category] || 'box'" :size="16" />
              {{ category }}
            </button>
          </div>
        </div>
      </div>
      <section v-if="recommendations.length > 2" class="recommend" aria-labelledby="recommend-title">
        <div class="recommend-head">
          <div>
            <p class="recommend-kicker">同学都在看</p>
            <h2 id="recommend-title">顺着这条轨道逛一圈</h2>
          </div>
          <span class="recommend-count">{{ recommendations.length }} 件轮播展示 · 鼠标悬停暂停</span>
        </div>
        <div class="recommend-viewport">
          <div class="recommend-track">
            <div v-for="copy in 2" :key="copy" class="recommend-group" :aria-hidden="copy === 2" :inert="copy === 2">
              <div v-for="product in recommendations" :key="product.id" class="recommend-item">
                <ProductCard :product="product" :image-url="productImages[product.id]?.[0]" @open="openProduct(product)" />
              </div>
            </div>
          </div>
        </div>
      </section>
      <div class="feed-bar">
        <div class="feed-heading">
          <h2><AppIcon :name="activeCategory === '全部' ? 'box' : (categoryIcons[activeCategory] || 'box')" :size="16" />{{ activeCategory === '全部' ? '在售闲置' : activeCategory }}</h2>
          <span class="feed-count" role="status">{{ marketBusy ? '正在加载…' : `共 ${marketTotal} 件` }}</span>
        </div>
        <button class="filter-toggle" :class="{ on: filtersOpen }" type="button"
          :aria-expanded="filtersOpen" aria-controls="market-filters" @click="filtersOpen = !filtersOpen">
          <AppIcon name="settings" :size="16" />
          {{ filtersOpen ? '收起筛选' : '筛选' }}
        </button>
      </div>

      <div v-show="filtersOpen" id="market-filters" class="market-filters"><label>最低价<input v-model.number="minPrice" min="0" type="number" placeholder="不限"></label><label>最高价<input v-model.number="maxPrice" min="0" type="number" placeholder="不限"></label><label>成色<select v-model.number="minCondition"><option :value="0">不限</option><option :value="9">九成新及以上</option><option :value="8">八成新及以上</option><option :value="7">七成新及以上</option></select></label><label>排序<select v-model="sortMode"><option value="default">默认排序</option><option value="price-asc">价格从低到高</option><option value="price-desc">价格从高到低</option></select></label><button class="secondary" @click="minPrice=null;maxPrice=null;minCondition=0;sortMode='default'">重置筛选</button><div class="price-range"><div class="price-range-head"><span class="price-range-label">价格区间</span><span class="price-range-value">{{ minPrice === null ? '¥0' : '¥' + minPrice }} – {{ maxPrice === null ? '不限' : '¥' + maxPrice }}</span></div><div class="price-range-row"><span class="price-range-tag">最低</span><input v-model.number="sliderMin" type="range" min="0" :max="PRICE_CEILING" step="10" aria-label="价格区间下限"></div><div class="price-range-row"><span class="price-range-tag">最高</span><input v-model.number="sliderMax" type="range" min="0" :max="PRICE_CEILING" step="10" aria-label="价格区间上限"></div></div></div>
      <div v-if="marketBusy && !visibleProducts.length" class="product-grid" aria-hidden="true"><div v-for="n in 12" :key="n" class="product-skeleton"><span class="skeleton-cover"></span><span class="skeleton-line"></span><span class="skeleton-line short"></span><span class="skeleton-line price"></span></div></div><div v-else class="product-grid"><div v-for="product in visibleProducts" :key="product.id" class="card-shell"><ProductCard :product="product" :image-url="productImages[product.id]?.[0]" @open="openProduct(product)" /><button class="card-fav" :class="{ on: favoriteIds.includes(product.id), pulse: favoritePulse === product.id }" type="button" :aria-pressed="favoriteIds.includes(product.id)" :aria-label="`${favoriteIds.includes(product.id) ? '取消收藏' : '收藏'}${product.title}`" @click.stop="toggleFavorite(product)"><AppIcon name="heart" :size="16" :filled="favoriteIds.includes(product.id)" /></button></div></div>
      <div v-if="!marketBusy && !visibleProducts.length" class="empty market-empty"><AppIcon name="search" :size="22" /><p>暂未找到相关商品，试试其他关键词或调整筛选条件。</p><div class="empty-actions"><button class="secondary" type="button" @click="clearMarketFilters">清除筛选条件</button><button class="secondary" type="button" @click="loadProducts(1)">刷新列表</button></div></div>
      <div class="order-actions market-pagination"><button :disabled="marketBusy||marketPage<=1" @click="loadProducts(marketPage-1)">上一页</button><span>第 {{ marketPage }} / {{ Math.max(1,Math.ceil(marketTotal/marketSize)) }} 页</span><button :disabled="marketBusy||marketPage*marketSize>=marketTotal" @click="loadProducts(marketPage+1)">下一页</button><button :disabled="marketBusy" @click="loadProducts()">刷新市场</button></div>
    </section>

    <section v-if="activePage === 'favorites'" id="favorites" class="market orders page-view dash-page">
      <header class="dash-head page-head">
        <div class="dash-head-main">
          <span class="dash-badge"><AppIcon name="heart" :size="24" /></span>
          <div>
            <p class="eyebrow">心愿清单</p>
            <h2>我的收藏</h2>
            <p class="page-sub">把想再看一眼的闲置收在这里，售出或下架后仍会保留，方便你回头核对。</p>
          </div>
        </div>
        <div class="head-tools"><button class="secondary" :disabled="favoritesBusy" @click="loadFavorites()">刷新</button></div>
      </header>
      <div class="page-content">
        <div v-if="!token" class="dash-empty"><span class="dash-empty-icon"><AppIcon name="heart" :size="30" /></span><strong>登录后查看收藏</strong><p>看到喜欢的闲置点一下爱心，卖出前随时回来看看。</p><button class="primary" type="button" @click="goLogin">去登录</button></div>
        <template v-else>
          <div class="dash-kpis">
            <div class="kpi info static"><span class="kpi-icon"><AppIcon name="heart" :size="16" /></span><strong><CountUp :value="favoritesTotal" /></strong><span class="kpi-label">收藏总数</span></div>
            <div class="kpi success static"><span class="kpi-icon"><AppIcon name="check" :size="16" /></span><strong><CountUp :value="favPageStats.onSale" /></strong><span class="kpi-label">本页在售</span></div>
            <div class="kpi neutral static"><span class="kpi-icon"><AppIcon name="eye" :size="16" /></span><strong><CountUp :value="favPageStats.inactive" /></strong><span class="kpi-label">本页已失效</span></div>
          </div>
          <div class="dash-toolbar">
            <span class="dash-lede">共 {{ favoritesTotal }} 件收藏</span>
            <div class="order-actions dash-pager"><button :disabled="favoritesBusy||favoritesPage<=1" @click="loadFavorites(favoritesPage-1)">上一页</button><span>第 {{ favoritesPage }} / {{ Math.max(1,Math.ceil(favoritesTotal/favoritesSize)) }} 页</span><button :disabled="favoritesBusy||favoritesPage*favoritesSize>=favoritesTotal" @click="loadFavorites(favoritesPage+1)">下一页</button></div>
          </div>
          <div v-if="favoritesBusy && !favorites.length" class="product-grid" aria-hidden="true"><div v-for="n in 6" :key="n" class="product-skeleton"><span class="skeleton-cover"></span><span class="skeleton-line"></span><span class="skeleton-line short"></span><span class="skeleton-line price"></span></div></div>
          <div v-else-if="favorites.length" class="product-grid">
            <div v-for="product in favorites" :key="product.id" class="card-shell">
              <ProductCard :product="product" :image-url="productImages[product.id]?.[0]" @open="openProduct(product)" />
              <button class="card-fav on" type="button" aria-pressed="true" :aria-label="`取消收藏${product.title}`" @click.stop="toggleFavorite(product)"><AppIcon name="heart" :size="16" filled /></button>
              <span v-if="product.status !== 'ON_SALE'" class="card-state">已不可交易</span>
            </div>
          </div>
          <div v-else class="dash-empty"><span class="dash-empty-icon"><AppIcon name="heart" :size="30" /></span><strong>还没有收藏</strong><p>去市场逛逛，看到喜欢的就点一下爱心。</p><button class="primary" type="button" @click="navigate('market', $event)">去市场看看</button></div>
        </template>
      </div>
    </section>

    <section v-if="activePage === 'my-products'" id="my-products" class="market orders page-view dash-page">
      <header class="dash-head page-head">
        <div class="dash-head-main">
          <span class="dash-badge"><AppIcon name="box" :size="24" /></span>
          <div>
            <p class="eyebrow">发布管理</p>
            <h2>我的发布</h2>
            <p class="page-sub">管理你发布的每一件闲置，处理图片、状态与下架。</p>
          </div>
        </div>
        <div class="head-tools"><template v-if="token"><a class="head-link" href="#governance" @click="navigate('governance', $event)">申诉与处罚</a><a class="head-link" href="#support" @click="navigate('support', $event)">客服工单</a><button class="text-button" @click="changeNickname">改昵称</button><button class="text-button" @click="changePassword">改密码</button><button class="text-button" @click="logout">退出</button></template><button class="secondary" :disabled="myProductsBusy" @click="loadMyProducts()">刷新</button></div>
      </header>
      <div class="page-content">
      <div v-if="token" class="dash-kpis">
        <button type="button" class="kpi success" :class="{ active: myProductsStatus === 'ON_SALE' }" @click="myProductsStatus = myProductsStatus === 'ON_SALE' ? '' : 'ON_SALE'">
          <span class="kpi-icon"><AppIcon name="box" :size="16" /></span>
          <strong><CountUp :value="mineStats.ON_SALE" /></strong>
          <span class="kpi-label">在售中</span>
        </button>
        <button type="button" class="kpi warning" :class="{ active: myProductsStatus === 'LOCKED' }" @click="myProductsStatus = myProductsStatus === 'LOCKED' ? '' : 'LOCKED'">
          <span class="kpi-icon"><AppIcon name="shield" :size="16" /></span>
          <strong><CountUp :value="mineStats.LOCKED" /></strong>
          <span class="kpi-label">交易锁定</span>
        </button>
        <button type="button" class="kpi danger" :class="{ active: myProductsStatus === 'OFF_SHELF' }" @click="myProductsStatus = myProductsStatus === 'OFF_SHELF' ? '' : 'OFF_SHELF'">
          <span class="kpi-icon"><AppIcon name="file" :size="16" /></span>
          <strong><CountUp :value="mineStats.OFF_SHELF" /></strong>
          <span class="kpi-label">已下架</span>
        </button>
        <button type="button" class="kpi neutral" :class="{ active: myProductsStatus === 'SOLD' }" @click="myProductsStatus = myProductsStatus === 'SOLD' ? '' : 'SOLD'">
          <span class="kpi-icon"><AppIcon name="check" :size="16" /></span>
          <strong><CountUp :value="mineStats.SOLD" /></strong>
          <span class="kpi-label">已售出</span>
        </button>
      </div>
      <div v-if="token" class="dash-toolbar">
        <label class="dash-select">状态
          <select v-model="myProductsStatus"><option value="">全部</option><option value="ON_SALE">在售中</option><option value="LOCKED">交易锁定</option><option value="OFF_SHELF">已下架</option><option value="SOLD">已售出</option></select>
        </label>
        <span class="dash-count">共 {{ mineTotal }} 件闲置</span>
      </div>
      <div v-if="!token" class="empty listing-empty">
        <span class="listing-empty-icon"><AppIcon name="box" :size="25" /></span>
        <strong>登录后管理我的发布</strong>
        <button class="primary" type="button" @click="goLogin">去登录</button>
      </div>
      <div v-else class="order-list">
<article v-for="product in myProducts" :key="product.id" class="order-card" :class="'tone-' + statusMeta(product.status).tone">
          <div class="order-main">
            <div class="order-media">
              <img v-if="productImages[product.id]?.[0]" :src="productImages[product.id]?.[0] || ''" alt="商品缩略图" loading="lazy" />
              <span v-else class="order-media-fallback"><AppIcon name="box" :size="18" /></span>
            </div>
            <div class="order-body">
              <div class="order-top"><b>{{ product.title }}</b><StatusBadge :status="product.status" /><span class="order-price">¥{{ product.price }}</span></div>
              <p>商品 #{{product.id}} · {{ product.category }} · {{ product.condition }}</p>
              <p v-if="product.status==='OFF_SHELF'">审核下架须由卖家申诉；管理员通过申诉且无其他有效处罚时自动恢复在售。自行下架或退款下架不属于处罚申诉。</p>
              <a v-if="product.status==='OFF_SHELF'" href="#governance" @click="navigate('governance', $event)">查看下架原因／申诉恢复上架</a>
            </div>
          </div>
          <div v-if="product.status==='ON_SALE'" class="order-actions">
            <div class="order-images" v-for="url in productImages[product.id] || []" :key="url">
              <img :src="url" alt="商品图片" />
              <button class="text-button" @click="deleteProductImage(product,url)">移除图片</button>
            </div>
            <label class="secondary upload-label">上传图片<input type="file" accept="image/png,image/jpeg" @change="uploadProductImage(product,$event)" /></label>
            <button class="secondary" @click="editProduct(product)">编辑</button>
            <button class="danger" @click="offShelfProduct(product)">下架</button>
          </div>
        </article>
        <p v-if="myProductsBusy && !myProducts.length" class="empty" role="status">正在加载发布记录…</p>
        <div v-else-if="!myProducts.length" class="empty listing-empty">
          <span class="listing-empty-icon"><AppIcon name="box" :size="25" /></span>
          <strong>{{ myProductsStatus ? '这个状态下暂无商品' : '还没有发布过闲置' }}</strong>
          <button v-if="myProductsStatus" class="secondary" type="button" @click="myProductsStatus = ''">查看全部状态</button>
          <button v-else class="primary" type="button" @click="showPublish = true">发布闲置</button>
        </div>
        <div v-if="myProductsTotal > myProductsSize" class="order-actions"><button :disabled="myProductsBusy||myProductsPage<=1" @click="loadMyProducts(myProductsPage-1)">上一页</button><span>第 {{ myProductsPage }} / {{ Math.max(1,Math.ceil(myProductsTotal/myProductsSize)) }} 页 · 共 {{ myProductsTotal }} 件</span><button :disabled="myProductsBusy||myProductsPage*myProductsSize>=myProductsTotal" @click="loadMyProducts(myProductsPage+1)">下一页</button></div>
      </div>
    </div>
      <PageGuide icon="book" title="发布前检查">
        <p>上传实拍图，写清使用痕迹和瑕疵。补充方便自提的校区或地点，让买家更容易约交接。</p>
      </PageGuide>
    </section>
    <section v-if="token && activePage === 'governance'" id="governance" class="market orders page-view">
      <div class="section-head page-head"><div><p class="eyebrow">治理申诉</p><h2>下架申诉与处理进度</h2><p class="page-sub">查看下架原因与处罚，提交申诉并跟踪复核进度。</p><a class="head-link" href="#my-products" @click="navigate('my-products', $event)">返回我的发布</a></div><button class="secondary" @click="refreshGovernance">查询处罚</button></div>
      <div class="page-content">
      <p>刷新本区会同步商品状态。存在多条有效处罚时，需逐条处理；抽检“通过”不能替代撤销处罚。</p>
      <h3>我的治理处罚</h3>
      <article v-for="item in penalties" :key="item.id" class="order-card"><div><b>{{item.source==='STAFF_CHECK'?'管理员抽检处罚':item.source==='RULE_HIT'?'规则复核处罚':'举报复核处罚'}} #{{ item.id }}</b><p>{{item.target_type==='PRODUCT'?'商品':'用户'}} #{{item.target_id}} · {{ item.review_note || item.reason }}</p><p v-if="pendingAppeal(item.id)">申诉已提交，等待管理员复核；原处理结果在复核前仍有效。</p></div><button class="secondary" :disabled="appealSubmitting!==null || pendingAppeal(item.id)" @click="createAppeal(item)">{{pendingAppeal(item.id)?'申诉待审':appealSubmitting===item.id?'提交中…':'对处理结果提出申诉'}}</button></article>
      <p v-if="!penalties.length" class="empty">暂无已加载的有效处罚。若刚收到下架通知，请点击“查询处罚”；自行下架或退款下架不会产生处罚记录。</p>
      <div class="section-head sub-head"><h3>申诉处理进度</h3><button class="secondary" @click="refreshGovernance">刷新申诉进度</button></div>
      <article v-for="item in appeals" :key="`governance-appeal-${item.id}`" class="order-card"><div><b>申诉 #{{item.id}} · {{item.status}}（{{appealStatusLabel(item.status)}}）</b><p>关联处理记录 #{{item.report_id}} · {{item.reason}}</p><p v-if="item.decision_note">终审说明：{{item.decision_note}}</p><p v-if="item.status==='APPROVED'">本次申诉已通过。若涉及商品下架，处罚撤销后，无其他有效处罚的已下架商品自动恢复在售；可在“我的发布”核对状态。</p><p v-else-if="item.status==='REJECTED'">本次申诉未通过，原处理结论仍有效，请查看终审说明。</p></div></article>
      <p v-if="!appeals.length" class="empty">暂无已加载的申诉记录。</p>
    </div>
      <PageGuide icon="shield" title="审核下架后如何申诉">
        <ol><li>查看处罚记录里的下架原因。</li><li>提交申诉，说明异议或整改情况。</li><li>申诉通过且没有其他有效处罚时，商品自动恢复在售。</li></ol>
      </PageGuide>
    </section>
<section v-if="activePage === 'orders'" id="orders" class="market orders page-view dash-page">
      <header class="dash-head page-head">
        <div class="dash-head-main">
          <span class="dash-badge"><AppIcon name="orders" :size="24" /></span>
          <div>
            <p class="eyebrow">交易中心</p>
            <h2>我的订单</h2>
            <p class="page-sub">买入与卖出的全部交易，支付、发货、收货都在这里完成。</p>
          </div>
        </div>
        <div class="head-tools"><a class="head-link" href="#refunds" @click="navigate('refunds', $event)">退款与售后</a><button class="secondary" :disabled="ordersBusy" @click="loadOrders()">刷新</button></div>
      </header>
      <div class="page-content">
        <div v-if="token" class="dash-kpis">
          <button type="button" class="kpi warning" :class="{ active: ordersStatus === 'PENDING_PAYMENT' }" @click="pickOrderStatus('PENDING_PAYMENT')"><span class="kpi-icon"><AppIcon name="wallet" :size="16" /></span><strong><CountUp :value="orderStats.PENDING_PAYMENT" /></strong><span class="kpi-label">待付款</span></button>
          <button type="button" class="kpi info" :class="{ active: ordersStatus === 'PAID' }" @click="pickOrderStatus('PAID')"><span class="kpi-icon"><AppIcon name="box" :size="16" /></span><strong><CountUp :value="orderStats.PAID" /></strong><span class="kpi-label">待发货</span></button>
          <button type="button" class="kpi info" :class="{ active: ordersStatus === 'SHIPPED' }" @click="pickOrderStatus('SHIPPED')"><span class="kpi-icon"><AppIcon name="truck" :size="16" /></span><strong><CountUp :value="orderStats.SHIPPED" /></strong><span class="kpi-label">待收货</span></button>
          <button type="button" class="kpi success" :class="{ active: ordersStatus === 'COMPLETED' }" @click="pickOrderStatus('COMPLETED')"><span class="kpi-icon"><AppIcon name="check" :size="16" /></span><strong><CountUp :value="orderStats.COMPLETED" /></strong><span class="kpi-label">已成交</span></button>
        </div>
        <div v-if="token" class="dash-toolbar">
          <label class="dash-select">方向<select v-model="ordersDirection"><option value="ALL">全部交易</option><option value="BUY">我买入的</option><option value="SELL">我卖出的</option></select></label>
          <label class="dash-select">状态<select v-model="ordersStatus"><option value="">全部状态</option><option v-for="status in orderStatuses" :key="status" :value="status">{{ statusLabel(status) }}</option></select></label>
          <div class="order-actions dash-pager"><button :disabled="ordersBusy||ordersPage<=1" @click="loadOrders(ordersPage-1)">上一页</button><span>第 {{ ordersPage }} / {{ Math.max(1,Math.ceil(ordersTotal/ordersSize)) }} 页 · 共 {{ ordersTotal }} 单</span><button :disabled="ordersBusy||ordersPage*ordersSize>=ordersTotal" @click="loadOrders(ordersPage+1)">下一页</button></div>
        </div><p v-if="!token" class="empty">登录后可查看买入和卖出的订单。</p><div v-else class="order-list"><article v-for="order in orders" :key="order.id" class="order-card" :class="'tone-' + statusMeta(order.status).tone"><div class="order-main"><div class="order-body"><div class="order-top"><b>{{ order.orderNo }}</b><StatusBadge :status="order.status" /><span class="order-price">¥{{ order.amount }}</span></div><p>{{ order.buyerId === memberId ? '我是买家' : '我是卖家' }}<span v-if="order.logisticsNo"> · 物流 {{ order.logisticsNo }}</span></p><p v-if="order.addressSnapshot">收货：{{ order.addressSnapshot.recipientName }} · {{ order.addressSnapshot.phone }} · {{ order.addressSnapshot.detail }}</p></div></div><div class="order-actions"><button class="secondary" @click="viewOrderFlows(order)">交易流水</button><button class="secondary" @click="activeOrderHistory=order.id">操作历史</button><button v-if="tradeCompletionEnabled && order.status==='COMPLETED'" class="secondary" @click="activeOrderReviews=order">{{ order.reviewed?'查看双方评价':'评价交易' }}</button><button v-if="order.buyerId === memberId && order.status === 'PENDING_PAYMENT'" class="primary" @click="orderAction(order, 'pay')">模拟支付</button><button v-if="order.buyerId === memberId && order.status === 'PENDING_PAYMENT'" class="secondary" @click="orderAction(order, 'cancel')">取消订单</button><button v-if="tradeCompletionEnabled && order.sellerId === memberId && order.status === 'PAID' && order.confirmationRequired && !order.sellerConfirmed && !order.confirmationUnknown" class="primary" @click="orderAction(order, 'seller-confirm')">确认接单</button><span v-if="tradeCompletionEnabled && order.sellerId===memberId && order.status==='PAID' && order.confirmationUnknown">确认状态未能读取，请刷新后再操作。</span><button v-if="order.sellerId === memberId && order.status === 'PAID' && (!tradeCompletionEnabled || (!order.confirmationUnknown && (!order.confirmationRequired || order.sellerConfirmed)))" class="primary" @click="orderAction(order, 'ship')">确认发货</button><button v-if="order.buyerId === memberId && order.status === 'SHIPPED'" class="primary" @click="orderAction(order, 'confirm-receipt')">确认收货</button><button v-if="order.buyerId === memberId && (order.status === 'PAID' || order.status === 'SHIPPED')" class="secondary" @click="orderAction(order, 'refund')">申请退款</button></div></article>          <div v-if="!orders.length" class="dash-empty"><span class="dash-empty-icon"><AppIcon name="orders" :size="30" /></span><strong>暂时没有订单</strong><p>去市场逛逛，或者等买家下单后再回来。</p><button class="primary" type="button" @click="navigate('market', $event)">去市场逛逛</button></div></div></div>
      <PageGuide icon="orders" title="当面交接提醒">
        <p>通过私信约时间和地点。拿到商品并检查成色后，再到订单里确认收货。</p>
      </PageGuide>
    </section>
    <section v-if="activePage === 'messages'" id="messages" class="market orders page-view dash-page">
      <header class="dash-head page-head">
        <div class="dash-head-main">
          <span class="dash-badge"><AppIcon name="bell" :size="24" /></span>
          <div>
            <p class="eyebrow">站内通知</p>
            <h2>消息</h2>
            <p class="page-sub">订单、退款与客服的处理通知会汇总到这里。</p>
          </div>
        </div>
        <div class="head-tools"><a class="head-link" href="#chats" @click="navigate('chats', $event)">私信</a><button class="secondary" @click="loadMessages">刷新</button></div>
      </header>
      <div class="page-content">
        <div v-if="token" class="dash-kpis">
          <button type="button" class="kpi warning" :class="{ active: noticeFilter === 'UNREAD' }" @click="noticeFilter = noticeFilter === 'UNREAD' ? 'ALL' : 'UNREAD'"><span class="kpi-icon"><AppIcon name="bell" :size="16" /></span><strong><CountUp :value="unreadNoticeCount" /></strong><span class="kpi-label">未读通知</span></button>
          <div class="kpi neutral static"><span class="kpi-icon"><AppIcon name="file" :size="16" /></span><strong><CountUp :value="messages.length" /></strong><span class="kpi-label">全部通知</span></div>
          <button type="button" class="kpi info" @click="navigate('chats', $event)"><span class="kpi-icon"><AppIcon name="message" :size="16" /></span><strong><CountUp :value="unreadChatCount" /></strong><span class="kpi-label">未读私信</span></button>
        </div>
        <div v-if="token" class="dash-toolbar">
          <button type="button" class="chip" :class="{ on: noticeFilter === 'ALL' }" @click="noticeFilter = 'ALL'">全部通知</button>
          <button type="button" class="chip" :class="{ on: noticeFilter === 'UNREAD' }" @click="noticeFilter = 'UNREAD'">只看未读</button>
          <a class="head-link dash-toolbar-link" href="#chats" @click="navigate('chats', $event)">去私信 →</a>
        </div>
        <div v-if="!token" class="dash-empty"><span class="dash-empty-icon"><AppIcon name="bell" :size="30" /></span><strong>登录后查看消息</strong><p>订单、退款和客服的处理结果会推送到这里。</p><button class="primary" type="button" @click="goLogin">去登录</button></div>
        <div v-else class="order-list">
          <article v-for="item in filteredMessages" :key="item.id" class="order-card note-card" :class="[{ unread: !item.read_status }, 'tone-' + (item.read_status ? 'neutral' : 'warning')]" @click="markRead(item)">
            <span class="note-icon"><AppIcon :name="item.read_status ? 'file' : 'bell'" :size="16" /></span>
            <div class="note-body">
              <div class="order-top"><b>{{ item.title }}</b><span class="note-time">{{ item.create_time ? new Date(item.create_time).toLocaleString() : '' }}</span></div>
              <p>{{ item.content }}</p>
            </div>
            <span class="note-state" :class="{ on: !item.read_status }">{{ item.read_status ? '已读' : '未读' }}</span>
          </article>
          <div v-if="!filteredMessages.length" class="dash-empty"><span class="dash-empty-icon"><AppIcon name="bell" :size="30" /></span><strong>{{ noticeFilter === 'UNREAD' ? '没有未读通知' : '暂无通知' }}</strong><p>订单、退款和客服的处理结果会推送到这里。</p></div>
        </div>
      </div>
      <PageGuide icon="bell" title="通知和私信">
        <p>订单状态和客服处理结果会发到这里。要和买家或卖家约交接，请打开私信。</p>
      </PageGuide>
    </section>
<section v-if="activePage === 'chats'" id="chats" class="market orders page-view"><div class="section-head page-head"><div><p class="eyebrow">交易沟通</p><h2>我的私信</h2><p class="page-sub">和买家卖家约时间、约地点，谈妥再下单。</p><a class="head-link" href="#messages" @click="navigate('messages', $event)">返回消息</a></div><button class="secondary" @click="loadChats">刷新私信</button></div>
      <div class="page-content"><p v-if="!token" class="empty">登录后可在商品详情中联系卖家。</p><div v-else class="order-list"><article v-for="item in chats" :key="item.id" class="order-card" :class="{ unread: item.receiver_id === memberId && !item.read_status }" @click="markChatRead(item)"><div><b>{{ item.sender_id === item.receiver_id ? '系统消息' : (item.peer_nickname || `用户 #${item.sender_id === memberId ? item.receiver_id : item.sender_id}`) }}</b><p>{{ item.content }} · {{ item.create_time ? new Date(item.create_time).toLocaleString() : '' }}</p></div><div class="order-actions"><span>{{ item.read_status ? '已读' : '未读' }}</span><button class="secondary" @click.stop="replyChat(item)">回复</button></div></article><p v-if="!chats.length" class="empty">暂无私信，在商品详情中可以联系卖家。</p></div></div>
      <PageGuide icon="message" title="约个方便的交接地点">
        <p>建议约在校内公共区域，提前确认时间和商品。请勿在私信里分享验证码或密码。</p>
      </PageGuide>
    </section>
<section v-if="activePage === 'refunds'" id="refunds" class="market orders page-view"><div class="section-head page-head"><div><p class="eyebrow">售后支持</p><h2>退款与售后</h2><p class="page-sub">查看退款进度、补充凭证，必要时请客服介入。</p><a class="head-link" href="#orders" @click="navigate('orders', $event)">返回订单</a></div><button class="secondary" @click="loadRefunds">刷新售后</button></div>
      <div class="page-content"><article v-for="item in refunds" :key="item.id" class="order-card"><div><b>退款 #{{ item.id }} · 订单 #{{ item.order_id }}</b><p>{{ item.reason }} · <StatusBadge :status="item.status" /><span v-if="item.ticket_id"> · 关联工单 #{{ item.ticket_id }}</span></p></div><button class="secondary" @click="openEvidence('REFUND',item.id,item.applicant_id===memberId && ['PENDING_SELLER','UNDER_SERVICE_REVIEW','PENDING_ADMIN_DECISION'].includes(item.status))">图片凭证</button><button v-if="item.applicant_id===memberId && item.status==='PENDING_SELLER'" class="secondary" @click="requestRefundDispute(item.id)">请求客服介入</button><button class="secondary" @click="viewRefundHistory(item.id)">处理历史</button><div v-if="item.seller_id===memberId && item.status==='PENDING_SELLER'" class="order-actions"><button class="secondary" @click="respondRefund(item.id,'APPROVE')">同意退款</button><button class="secondary" @click="respondRefund(item.id,'REJECT')">拒绝并转争议</button></div></article><p v-if="!token" class="empty">登录后可查看退款与售后进度。</p><p v-else-if="!refunds.length" class="empty">暂无售后申请。需要退款时，可在对应订单中申请。</p></div>
      <PageGuide icon="wallet" title="在哪里申请退款">
        <p>找到对应订单，点击「申请退款」。已经提交的申请可在这里看进度、补充凭证。</p>
      </PageGuide>
    </section>
<section v-if="activePage === 'support'" id="support" class="market orders page-view dash-page">
      <header class="dash-head page-head">
        <div class="dash-head-main">
          <span class="dash-badge"><AppIcon name="support" :size="24" /></span>
          <div>
            <p class="eyebrow">交易支持</p>
            <h2>客服工单</h2>
            <p class="page-sub">先问助手，复杂问题再转人工。</p>
          </div>
        </div>
        <div class="head-tools"><button class="primary" @click="openTicketForm">提交工单</button></div>
      </header>
      <div class="page-content">
        <div v-if="token" class="dash-kpis">
          <button type="button" class="kpi warning" :class="{ active: ticketFilter === 'WAITING' }" @click="ticketFilter = ticketFilter === 'WAITING' ? 'ALL' : 'WAITING'"><span class="kpi-icon"><AppIcon name="clock" :size="16" /></span><strong><CountUp :value="ticketStats.waiting" /></strong><span class="kpi-label">待受理</span></button>
          <button type="button" class="kpi info" :class="{ active: ticketFilter === 'PROCESSING' }" @click="ticketFilter = ticketFilter === 'PROCESSING' ? 'ALL' : 'PROCESSING'"><span class="kpi-icon"><AppIcon name="message" :size="16" /></span><strong><CountUp :value="ticketStats.processing" /></strong><span class="kpi-label">处理中</span></button>
          <button type="button" class="kpi success" :class="{ active: ticketFilter === 'DONE' }" @click="ticketFilter = ticketFilter === 'DONE' ? 'ALL' : 'DONE'"><span class="kpi-icon"><AppIcon name="check" :size="16" /></span><strong><CountUp :value="ticketStats.done" /></strong><span class="kpi-label">已解决</span></button>
          <div class="kpi danger static"><span class="kpi-icon"><AppIcon name="bell" :size="16" /></span><strong><CountUp :value="ticketStats.unread" /></strong><span class="kpi-label">客服未读</span></div>
        </div>
        <div v-if="token" class="dash-toolbar">
          <button type="button" class="chip" :class="{ on: ticketFilter === 'ALL' }" @click="ticketFilter = 'ALL'">全部工单</button>
          <button type="button" class="chip" :class="{ on: ticketFilter === 'WAITING' }" @click="ticketFilter = 'WAITING'">待受理</button>
          <button type="button" class="chip" :class="{ on: ticketFilter === 'PROCESSING' }" @click="ticketFilter = 'PROCESSING'">处理中</button>
          <button type="button" class="chip" :class="{ on: ticketFilter === 'DONE' }" @click="ticketFilter = 'DONE'">已解决</button>
        </div>
        <button v-if="pendingHandoff" class="secondary" @click="restoreHandoff">恢复未确认转接</button>
  <section class="assistant-panel" aria-label="受限客服助手">
    <div class="assistant-head">
      <div><p class="eyebrow">受限客服助手</p><h3>先问助手，复杂问题再转人工</h3></div>
      <span class="assistant-mode">本地规则 · 不调用外部模型</span>
    </div>
    <div ref="assistantLog" class="assistant-log" aria-live="polite">
      <div v-if="!assistantHistory.length" class="assistant-welcome">
        <p>我可以查询你的订单和退款进度、回答常见规则，也可以帮你整理转人工草稿。</p>
        <p class="assistant-disclaimer">助手不会审批、支付、处罚或读取他人数据；所有写操作都需要你确认。</p>
      </div>
      <article v-for="(item, index) in assistantHistory" :key="`${item.at || ''}-${index}`" class="assistant-row" :class="item.role === 'USER' ? 'from-user' : 'from-assistant'">
        <div class="assistant-bubble">
          <p>{{ item.content }}</p>
          <div v-if="item.records?.length" class="assistant-records">
            <a v-for="record in item.records" :key="`${item.intent}-${record.id}`" class="assistant-record" :href="item.intent === 'queryMyOrder' ? '#orders' : '#refunds'" @click="navigate(item.intent === 'queryMyOrder' ? 'orders' : 'refunds', $event)">
              <span class="assistant-record-title">
                {{ item.intent === 'queryMyOrder' ? `订单 #${record.id}` : `退款 #${record.id}` }}
                <small v-if="record.order_no">{{ record.order_no }}</small>
                <small v-else-if="record.order_id">关联订单 #{{ record.order_id }}</small>
              </span>
              <StatusBadge :status="record.status" />
              <span v-if="record.amount != null" class="assistant-record-amount">¥{{ record.amount }}</span>
              <small v-if="record.create_time">{{ new Date(record.create_time).toLocaleString() }}</small>
            </a>
          </div>
          <div v-if="item.loginRequired" class="assistant-inline-actions">
            <button class="primary" type="button" @click="goLogin">去登录</button>
          </div>
          <div v-else-if="item.suggestHandoff" class="assistant-inline-actions">
            <button class="primary" type="button" @click="openTicketForm">提交工单</button>
            <button class="secondary" type="button" :disabled="assistantBusy" @click="escalateEntry(item)">转人工</button>
          </div>
          <div v-else-if="canGiveFeedback(item)" class="assistant-feedback">
            <span v-if="item.feedback">{{ item.feedback === 'up' ? '已标记为已解决' : '已为你整理转人工' }}</span>
            <template v-else>
              <button type="button" @click="markAssistantFeedback(item, 'up')">已解决</button>
              <button type="button" :disabled="assistantBusy" @click="markAssistantFeedback(item, 'down')">未解决，转人工</button>
            </template>
          </div>
          <small v-if="item.traceId" class="assistant-trace" :title="item.traceId">查询编号 {{ item.traceId.slice(0, 8) }}</small>
        </div>
      </article>
      <p v-if="assistantBusy" class="assistant-typing" role="status">助手正在查询…</p>
    </div>
    <div class="assistant-chips" aria-label="快捷提问">
      <button type="button" class="secondary" @click="quickAsk('查询我的订单')">查询我的订单</button>
      <button type="button" class="secondary" @click="quickAsk('查询我的退款')">查询我的退款</button>
      <button type="button" class="secondary" @click="quickAsk('如何申请退款？')">如何申请退款</button>
      <button type="button" class="secondary" @click="quickAsk('我需要转人工')">转人工</button>
    </div>
    <form class="faq-box" @submit.prevent="askFaq">
      <label>输入问题<input v-model="assistantQuestion" name="question" required maxlength="1000" placeholder="例如：查询订单 #12 状态，或如何申请退款"></label>
      <button class="primary" type="submit" :disabled="assistantBusy">{{ assistantBusy ? '查询中…' : '发送' }}</button>
    </form>
  </section><p v-if="!token" class="empty">登录后可提交问题并查询处理进度。</p><div v-else class="order-list"><article v-for="item in filteredTickets" :key="item.id" class="order-card" :class="'tone-' + statusMeta(item.status).tone"><div class="order-main"><div class="order-body"><div class="order-top"><b>{{ item.subject }}</b><StatusBadge :status="item.status" /><span v-if="item.priority" class="ticket-priority">{{ priorityLabel(item.priority) }}</span></div><p>{{ item.content }}</p><p v-if="item.handling_note">处理备注：{{ item.handling_note }}</p><p v-if="item.priority" class="order-hint">{{ item.suggestion_reason }}<span v-if="Number(item.manually_adjusted)">（优先级经人工调整）</span></p></div></div><div class="order-actions"><button class="secondary" @click="activeTicketChat={id:item.id,status:item.status}">联系客服<span v-if="ticketUnread[item.id]">（{{ ticketUnread[item.id] }} 未读）</span></button><button class="secondary" @click="viewTicketHistory(item)">处理历史</button></div></article><div v-if="!tickets.length" class="dash-empty"><span class="dash-empty-icon"><AppIcon name="support" :size="30" /></span><strong>还没有工单</strong><p>先在上面的助手面板问问，没解决再提交工单转人工。</p><button class="primary" type="button" @click="openTicketForm">提交工单</button></div><div class="section-head sub-head"><div><p class="eyebrow">治理申诉</p><h2>我的举报记录</h2><a href="#governance" @click="navigate('governance', $event)">查看下架申诉与处理进度</a></div><button class="secondary" @click="refreshGovernance">刷新申诉</button></div><p v-if="!reports.length" class="empty dash-inline-empty">暂无举报记录，如有问题可先提交工单。</p><article v-for="item in reports" :key="item.id" class="order-card"><div><b>举报 #{{ item.id }} · <StatusBadge :status="item.status" /></b><p>{{ item.reason }}<span v-if="item.review_note"> · 复核备注：{{ item.review_note }}</span></p></div><button class="secondary" @click="openEvidence('REPORT',item.id,['SUBMITTED','REVIEWING'].includes(item.status))">图片凭证</button><button v-if="item.status === 'REJECTED'" class="secondary" :disabled="appealSubmitting!==null || pendingAppeal(item.id)" @click="createAppeal(item)">{{pendingAppeal(item.id)?'申诉待审':'提出申诉'}}</button></article></div></div>
      <PageGuide icon="support" title="提交工单前准备好">
        <p>写明关联订单、遇到的问题和希望如何处理。有相关截图时，可在工单里补充说明。</p>
      </PageGuide>
    </section>
    <PlatformInformation :api-base="apiBase" />
    <MemberRecovery :api-base="apiBase" :token="token" @unauthorized="clearSession" @reset="notice='密码已重置，请使用新密码登录。'" />
    <MemberPasswordChange :api-base="apiBase" :token="token" :open="showPasswordChange" @close="showPasswordChange=false" @success="passwordChanged" @unauthorized="clearSession" />
    <OrderSubmission ref="orderSubmission" :api-base="apiBase" :token="token" :member-id="memberId" @notice="notice=$event" @created="onOrderCreated" @unauthorized="clearSession" />
    <footer class="site-footer"><a class="footer-brand" href="#">校园闲置</a><span>让闲置流动，让好物延续。</span><a href="http://127.0.0.1:5186">工作人员入口</a></footer>
  </main>
  <div v-if="selected" class="mask" @click.self="selected = null"><aside class="detail">
    <button class="close" @click="selected = null">×</button>
    <div v-if="detailImages.length" class="detail-gallery">
      <div class="gallery-stage">
        <img :src="detailImageCurrent" :alt="`${selected.title} 图片 ${detailImageIndex + 1}`">
        <span v-if="detailImages.length > 1" class="gallery-count">{{ detailImageIndex + 1 }} / {{ detailImages.length }}</span>
        <template v-if="detailImages.length > 1">
          <button class="gallery-nav prev" type="button" aria-label="上一张图片" @click="shiftDetailImage(-1)">‹</button>
          <button class="gallery-nav next" type="button" aria-label="下一张图片" @click="shiftDetailImage(1)">›</button>
        </template>
      </div>
      <div v-if="detailImages.length > 1" class="gallery-thumbs">
        <button v-for="(url, index) in detailImages" :key="url" class="gallery-thumb" :class="{ active: index === detailImageIndex }" type="button"
          :aria-label="`查看第 ${index + 1} 张图片`" :aria-current="index === detailImageIndex" @click="detailImageIndex = index">
          <img :src="url" alt="" loading="lazy">
        </button>
      </div>
    </div>
    <div v-else class="detail-cover" :class="`cover-${selected.category}`">{{ selected.category }}</div>
    <p class="condition">{{ selected.condition }} · {{ selected.campus }} · 在售（打开详情时核对）</p>
    <h2>{{ selected.title }}</h2><p class="detail-price">¥{{ selected.price }}</p><p class="description">{{ selected.description }}</p>
    <div class="seller"><span class="avatar">{{ selected.seller.slice(0, 1) }}</span><span><b>{{ selected.seller }}</b><small>公开昵称，不代表身份或信用认证</small></span></div>
    <p class="notice">交易提醒：本平台仅模拟支付和物流，请勿进行站外转账；交接前核对商品情况，保留沟通与凭证。商品状态可能变化，下单时由服务器再次校验。</p>
    <AddressBook v-if="token" :api-base="apiBase" :token="token" @selected="selectedAddressId=$event" />
    <div class="detail-actions"><button class="secondary fav-button" :class="{ on: favoriteIds.includes(selected.id) }" type="button" @click="toggleFavorite(selected)"><AppIcon name="heart" :size="15" :filled="favoriteIds.includes(selected.id)" />{{ favoriteIds.includes(selected.id) ? '已收藏' : '收藏' }}</button><button class="secondary" @click="openChat(selected)">联系卖家</button><button class="secondary" @click="reportProduct(selected)">举报商品</button><button class="secondary" @click="reportUser(selected)">举报卖家</button><button class="primary" @click="buyNow(selected)">立即下单</button></div>
  </aside></div>
  <div v-if="showPublish" class="mask" @click.self="showPublish = false"><form class="publish-dialog" @submit.prevent="publish"><button type="button" class="close" @click="showPublish = false">×</button><p class="eyebrow">发布闲置</p><h2>把闲置分享给同学</h2><label>商品标题<input name="title" required placeholder="如：九成新高数教材"></label><div class="form-row"><label>售价（元）<input v-model="publishPrice" name="price" required min="0.01" step="0.01" type="number"><small class="price-hint">{{ publishPriceHint }}</small></label><label>分类<select v-model="publishCategory" name="category"><option>教材</option><option>数码</option><option>生活用品</option><option>运动户外</option><option>服饰鞋包</option></select></label></div><label>成色<select name="condition"><option>九成新</option><option>八成新</option><option>七成新</option></select></label><label class="upload-field">商品图片（最多 4 张，每张不超过 5 MB）<span class="upload-box" :class="{ dragging: publishDragging }" @dragenter.prevent="publishDragging = true" @dragover.prevent="publishDragging = true" @dragleave.prevent="publishDragging = false" @drop.prevent="dropPublishImages"><input ref="publishInput" name="images" type="file" accept="image/png,image/jpeg" multiple @change="pickPublishImages"><span class="upload-hint">拖拽图片到这里，或点击选择</span></span></label><div v-if="publishImages.length" class="upload-previews"><figure v-for="(item, index) in publishImages" :key="item.url"><img :src="item.url" :alt="`待发布图片 ${index + 1}`"><button type="button" @click="removePublishImage(index)">移除</button></figure></div><label>补充描述<textarea name="description" rows="3" placeholder="说明商品情况、交易地点等"></textarea></label><button class="primary submit" type="submit" :disabled="publishing">{{ publishing ? '发布中…' : '确认发布' }}</button></form></div>
  <div v-if="showAuth" class="mask" @click.self="showAuth = false"><form :key="authMode" class="publish-dialog auth-dialog" @submit.prevent="auth" @input="registrationError = ''"><button type="button" class="close" @click="showAuth = false">×</button><p class="eyebrow">会员账户</p><h2>{{ authMode === 'login' ? '登录校园闲置' : '注册校园闲置' }}</h2><label>用户名<input name="username" required minlength="3" maxlength="32"></label><label v-if="authMode === 'register'">昵称<input name="nickname" required maxlength="64"></label><label>密码<input name="password" required minlength="6" maxlength="64" type="password" :autocomplete="authMode === 'register' ? 'new-password' : 'current-password'"></label><label v-if="authMode === 'register'">确认密码<input name="confirmPassword" type="password" required minlength="6" maxlength="64" autocomplete="new-password"></label><p v-if="authMode === 'register' && registrationError" role="alert">{{ registrationError }}</p><button class="primary submit" type="submit">{{ authMode === 'login' ? '登录' : '注册并登录' }}</button><button type="button" class="switch-auth" @click="registrationError = ''; authMode = authMode === 'login' ? 'register' : 'login'">{{ authMode === 'login' ? '没有账户？立即注册' : '已有账户？返回登录' }}</button></form></div>
  <div v-if="showTicket" class="mask" @click.self="showTicket = false"><form class="publish-dialog" @submit.prevent="createTicket"><button type="button" class="close" @click="showTicket = false">×</button><p class="eyebrow">客服支持</p><h2>{{ ticketDraft ? '核对草稿并转人工' : '提交客服工单' }}</h2><p v-if="ticketDraft">本地规则已整理诉求和转接摘要，尚未提交。请核对并补充证据、已尝试方案。<span v-if="ticketDraft.orderId">关联订单 #{{ ticketDraft.orderId }}</span></p><p v-if="ticketDraft?.priority">规则建议优先级：{{priorityLabel(ticketDraft.priority)}} · {{ticketDraft.priorityReason}}（提交后按实际工单保存，人工可以调整）</p><label>问题主题<input name="subject" :value="ticketDraft?.subject || ''" required maxlength="120" placeholder="如：订单状态异常"></label><label>问题详情<textarea name="content" :value="ticketDraft?.content || ''" required maxlength="1000" rows="8" placeholder="请描述遇到的问题，客服会通过站内消息回复。"></textarea></label><template v-if="ticketDraft"><label>证据摘要（可选）<input name="evidenceSummary" :value="handoffContext.evidenceSummary" maxlength="200" placeholder="例如：已保存商品描述截图"></label><label>已尝试方案（可选）<input name="attemptedSolutions" :value="handoffContext.attemptedSolutions" maxlength="200" placeholder="只填写实际尝试过的方案"></label></template><button class="primary submit" type="submit" :disabled="ticketSubmitting">{{ ticketSubmitting ? '提交中…' : '确认提交工单' }}</button></form></div>
  <div v-if="showChat && chatPeer" class="mask" @click.self="showChat = false"><form class="publish-dialog" @submit.prevent="sendChat"><button type="button" class="close" @click="showChat = false">×</button><p class="eyebrow">交易私信</p><h2>联系 {{ chatPeer.seller }}</h2><label>消息内容<textarea name="content" required maxlength="1000" rows="4" placeholder="请礼貌说明咨询内容"></textarea></label><button class="primary submit" type="submit">发送消息</button></form></div>
</template>

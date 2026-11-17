<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
const props = defineProps<{ apiBase: string; token: string }>()
const emit = defineEmits<{ unauthorized: []; reset: [] }>()
type RecoveryStatus = { configured: boolean; generation: number; expiresAt?: string; used: boolean; expired: boolean }
const available = ref(false), opened = ref(false), busy = ref(false), message = ref('')
const dialog = ref<HTMLDialogElement | null>(null), entry = ref<HTMLButtonElement | null>(null)
const currentPassword = ref(''), username = ref(''), recoveryCode = ref(''), newPassword = ref(''), confirmation = ref('')
const issued = ref(''), expires = ref(''), status = ref<RecoveryStatus | null>(null), saved = ref(false)
let request: AbortController | undefined, generation = 0, alive = true
function clearSecrets() {
  currentPassword.value = ''; recoveryCode.value = ''; newPassword.value = ''; confirmation.value = ''
  issued.value = ''; expires.value = ''; saved.value = false
}
function close() {
  generation++; request?.abort(); request = undefined; busy.value = false
  opened.value = false; clearSecrets(); username.value = ''; status.value = null; message.value = ''
  dialog.value?.close(); void nextTick(() => entry.value?.focus())
}
async function call(path: string, method: string, body: unknown, authenticated: boolean): Promise<unknown> {
  const controller = new AbortController(), selected = generation; request = controller
  const timeout = window.setTimeout(() => controller.abort(), 10000)
  try {
    const response = await fetch(`${props.apiBase}/auth/${path}`, { method, credentials: 'omit', cache: 'no-store',
      headers: { ...(body ? { 'Content-Type': 'application/json' } : {}), ...(authenticated ? { Authorization: `Bearer ${props.token}` } : {}) },
      ...(body ? { body: JSON.stringify(body) } : {}), signal: controller.signal })
    const result = await response.json()
    if (!alive || selected !== generation) throw new Error('Request closed')
    if (response.status === 401 && authenticated) { emit('unauthorized'); throw new Error('登录已失效，请重新登录。') }
    if (!response.ok || result.code !== 0) throw new Error(typeof result.message === 'string' ? result.message : '操作失败，请稍后重试。')
    return result.data
  } finally { clearTimeout(timeout); if (selected === generation) request = undefined }
}
async function operation(action: () => Promise<void>) {
  if (busy.value) return
  const selected = generation; busy.value = true; message.value = ''
  try { await action() }
  catch (error) { if (selected === generation && opened.value) message.value = error instanceof Error && error.name !== 'AbortError' ? error.message : '请求结果未确认，请登录核实；不会自动重复提交。' }
  finally { if (selected === generation) busy.value = false }
}
async function loadStatus() {
  const data = await call('recovery-code', 'GET', undefined, true) as Partial<RecoveryStatus> | undefined
  if (!data || typeof data.configured !== 'boolean' || typeof data.used !== 'boolean' || typeof data.expired !== 'boolean' || !Number.isSafeInteger(data.generation)) throw new Error('账户安全状态无法确认，请稍后重试。')
  status.value = data as RecoveryStatus
}
async function show() {
  generation++; clearSecrets(); message.value = ''; opened.value = true
  await nextTick(); dialog.value?.showModal()
  if (props.token) void operation(loadStatus)
}
async function issue() {
  const password = currentPassword.value.trim()
  if (!password) { message.value = '请填写当前密码。'; return }
  if (status.value?.configured && !window.confirm('生成新恢复码会使旧恢复码立即失效，是否继续？')) return
  await operation(async () => {
    clearSecrets()
    const data = await call('recovery-code', 'POST', { currentPassword: password }, true) as { recoveryCode?: unknown; expiresAt?: unknown; generation?: unknown }
    if (!data || typeof data.recoveryCode !== 'string' || !/^[A-Za-z0-9_-]{43}$/.test(data.recoveryCode) || typeof data.expiresAt !== 'string' || !Number.isFinite(Date.parse(data.expiresAt))) throw new Error('恢复码响应未确认，请用当前密码重新生成；旧码可能已失效。')
    issued.value = data.recoveryCode; expires.value = data.expiresAt
    status.value = { configured: true, used: false, expired: false, generation: Number(data.generation), expiresAt: data.expiresAt }
    message.value = '新恢复码仅显示本次，请立即保存。'
  })
}
async function revoke() {
  const password = currentPassword.value.trim()
  if (!password) { message.value = '请填写当前密码。'; return }
  if (!window.confirm('撤销后无法再使用此恢复码找回密码，是否继续？')) return
  await operation(async () => {
    clearSecrets(); await call('recovery-code', 'DELETE', { currentPassword: password }, true)
    await loadStatus(); message.value = '恢复码已撤销。'
  })
}
async function reset() {
  const name = username.value.trim(), code = recoveryCode.value.trim(), password = newPassword.value.trim()
  if (!name || name.length > 32 || !/^[A-Za-z0-9_-]{43}$/.test(code)) { message.value = '请填写用户名及43位恢复码。'; return }
  if (password.length < 6 || password.length > 64 || new TextEncoder().encode(password).length > 72) { message.value = '新密码须6–64位，UTF-8编码最多72字节。'; return }
  if (password !== confirmation.value.trim()) { message.value = '两次输入的新密码不一致。'; return }
  if (!window.confirm('确认重置密码吗？提交成功后，此恢复码将失效。')) return
  await operation(async () => {
    clearSecrets(); await call('recover-password', 'POST', { username: name, recoveryCode: code, newPassword: password }, false)
    message.value = '密码已重置，请关闭此窗口，用新密码登录。恢复码已失效，登录后请生成新的恢复码。'; emit('reset')
  })
}
watch(() => props.token, () => { if (opened.value) close(); else clearSecrets() })
onMounted(async () => {
  try {
    const data = await call('recovery-availability', 'GET', undefined, false) as { enabled?: unknown }
    if (alive) available.value = data?.enabled === true
  } catch { available.value = false }
})
onUnmounted(() => { alive = false; generation++; request?.abort(); clearSecrets(); dialog.value?.close() })
</script>

<template>
  <div v-if="available" class="recovery-entry"><span>{{ token ? '提前保存恢复码，避免忘记密码后无法登录' : '已保存恢复码？可以安全重置密码' }}</span><button ref="entry" class="secondary" @click="show">{{ token ? '账户安全 · 恢复码' : '忘记密码' }}</button></div>
  <Teleport to="body">
    <dialog ref="dialog" class="recovery-dialog" aria-labelledby="member-recovery-title" @cancel.prevent="close" @click="($event.target === dialog) && close()">
      <header><h2 id="member-recovery-title">{{ token ? '账户安全与恢复码' : '找回密码' }}</h2><button type="button" aria-label="关闭账户恢复" @click="close">关闭</button></header>
      <template v-if="opened">
        <p>本平台使用离线恢复码，不发送短信或邮件。恢复码只能使用一次，有效期180天，请像密码一样保管，不要发送给客服或交易对方。</p>
        <p v-if="!token">没有预先保存恢复码时，不能仅凭用户名、收货电话或地址重置密码。请先尝试原密码登录；不要向他人提供账户凭证。</p>
        <p v-if="busy" role="status">正在核验，请勿重复提交…</p>
        <p v-if="message" role="status" class="feedback">{{ message }}</p>
        <template v-if="token">
          <p v-if="status">{{ !status.configured ? '尚未配置恢复码。' : status.used ? '上次恢复码已使用或撤销。' : status.expired ? '恢复码已过期。' : `已配置第${status.generation}代恢复码，有效期至${status.expiresAt}。` }}</p>
          <form v-if="!issued" @submit.prevent="issue">
            <label>当前密码<input v-model="currentPassword" type="password" autocomplete="current-password" required maxlength="64" :disabled="busy"></label>
            <div class="actions"><button type="submit" :disabled="busy">生成新恢复码</button><button v-if="status?.configured && !status.used" type="button" :disabled="busy" @click="revoke">撤销恢复码</button><button type="button" :disabled="busy" @click="operation(loadStatus)">刷新安全状态</button></div>
          </form>
          <section v-else class="issued-code">
            <label>本次恢复码<textarea :value="issued" readonly rows="2" spellcheck="false" aria-label="本次恢复码"></textarea></label>
            <p>有效期至 {{ expires }}。选中恢复码并保存到离线安全位置；关闭、退出或刷新后无法再次查看。页面不将恢复码写入浏览器本地存储。</p>
            <label class="ack"><input v-model="saved" type="checkbox">我已妥善保存恢复码</label><button :disabled="!saved" @click="close">已保存，关闭</button>
          </section>
        </template>
        <form v-else @submit.prevent="reset">
          <label>用户名<input v-model="username" autocomplete="username" required minlength="3" maxlength="32" :disabled="busy"></label>
          <label>已保存的恢复码<input v-model="recoveryCode" type="password" autocomplete="off" required minlength="43" maxlength="43" :disabled="busy"></label>
          <label>新密码<input v-model="newPassword" type="password" autocomplete="new-password" required minlength="6" maxlength="64" :disabled="busy"></label>
          <label>确认新密码<input v-model="confirmation" type="password" autocomplete="new-password" required minlength="6" maxlength="64" :disabled="busy"></label>
          <p>连续错误5次将限制恢复尝试15分钟，不影响原密码登录。重置成功后，旧登录会话全部失效。</p><button type="submit" :disabled="busy">重置密码</button>
        </form>
      </template>
    </dialog>
  </Teleport>
</template>

<style scoped>
.recovery-entry{display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap;padding:12px 0;color:var(--muted)}
.recovery-dialog{width:min(560px,calc(100vw - 32px));max-height:90vh;box-sizing:border-box;border:1px solid var(--line2);border-radius:var(--r-lg);background:var(--surface);color:var(--ink);padding:24px;overflow-y:auto;overflow-wrap:anywhere}.recovery-dialog::backdrop{background:var(--mask)}header,.actions{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap}h2{margin:0;font-size:23px}p{line-height:1.65}form,label{display:grid;gap:8px}form{gap:16px}input,textarea{width:100%;box-sizing:border-box;border:1px solid var(--line2);border-radius:var(--r-sm);padding:10px;font:inherit}textarea{font-family:monospace}.ack{display:flex;align-items:center;margin:16px 0}.ack input{width:auto}button{cursor:pointer;border:1px solid var(--line2);background:var(--brand-50);color:var(--ink);padding:10px 14px;border-radius:var(--r-sm)}button:disabled{opacity:.55;cursor:not-allowed}button:focus-visible,input:focus-visible,textarea:focus-visible{outline:3px solid var(--brand);outline-offset:2px}.feedback{border-left:3px solid var(--brand);padding-left:12px}@media(max-width:480px){.recovery-dialog{padding:18px}h2{font-size:18px}}
</style>

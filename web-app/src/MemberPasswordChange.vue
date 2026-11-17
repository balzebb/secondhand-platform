<script setup lang="ts">
import { nextTick, onUnmounted, ref, watch } from 'vue'
const props = defineProps<{ apiBase: string; token: string; open: boolean }>()
const emit = defineEmits<{ close: []; success: []; unauthorized: [] }>()
const dialog = ref<HTMLDialogElement | null>(null), busy = ref(false), feedback = ref('')
const current = ref(''), next = ref(''), confirmation = ref('')
let request: AbortController | undefined, generation = 0
function clear() { current.value = ''; next.value = ''; confirmation.value = '' }
function close() { generation++; request?.abort(); request = undefined; busy.value = false; clear(); feedback.value = ''; dialog.value?.close(); emit('close') }
watch(() => props.open, async value => {
  if (!value) { close(); return }
  generation++; clear(); feedback.value = ''; await nextTick(); if (props.open) dialog.value?.showModal()
})
watch(() => props.token, () => { if (props.open) close(); else clear() })
async function submit() {
  if (busy.value) return
  const currentPassword = current.value.trim(), newPassword = next.value.trim()
  if (!currentPassword) { feedback.value = '请填写当前密码。'; return }
  if (newPassword.length < 6 || newPassword.length > 64 || new TextEncoder().encode(newPassword).length > 72) { feedback.value = '新密码须6–64位，UTF-8编码最多72字节。'; return }
  if (newPassword !== confirmation.value.trim()) { feedback.value = '两次输入的新密码不一致。'; return }
  if (!window.confirm('确认修改密码吗？修改后需要重新登录。')) return
  const selected = generation, controller = new AbortController(); request = controller
  busy.value = true; feedback.value = ''; clear()
  const timeout = window.setTimeout(() => controller.abort(), 10000)
  try {
    const response = await fetch(`${props.apiBase}/auth/change-password`, { method: 'POST', credentials: 'omit', cache: 'no-store', signal: controller.signal,
      headers: { Authorization: `Bearer ${props.token}`, 'Content-Type': 'application/json' }, body: JSON.stringify({ currentPassword, newPassword }) })
    const result = await response.json()
    if (selected !== generation || !props.open) return
    if (response.status === 401) { close(); emit('unauthorized'); return }
    if (!response.ok || result.code !== 0 || result.data !== true) { feedback.value = typeof result.message === 'string' ? result.message : '密码修改未确认，请稍后核实。'; return }
    close(); emit('success')
  } catch { if (selected === generation && props.open) feedback.value = '请求结果未确认，请尝试登录核实；页面不会自动重复提交。' }
  finally { clearTimeout(timeout); if (selected === generation) { busy.value = false; request = undefined } }
}
onUnmounted(() => { generation++; request?.abort(); clear(); dialog.value?.close() })
</script>

<template>
  <Teleport to="body"><dialog ref="dialog" class="password-dialog" aria-labelledby="member-password-title" @cancel.prevent="close">
    <header><h2 id="member-password-title">修改登录密码</h2><button type="button" aria-label="关闭修改密码" @click="close">关闭</button></header>
    <form v-if="open" @submit.prevent="submit">
      <p>修改成功后需重新登录。新版本同时使旧登录会话和原恢复码失效，请登录后重新生成并保存恢复码。关闭窗口不能撤销服务器已提交的修改。</p>
      <p v-if="feedback" role="status">{{ feedback }}</p>
      <label>当前密码<input v-model="current" type="password" autocomplete="current-password" required maxlength="64" :disabled="busy"></label>
      <label>新密码<input v-model="next" type="password" autocomplete="new-password" required minlength="6" maxlength="64" :disabled="busy"></label>
      <label>确认新密码<input v-model="confirmation" type="password" autocomplete="new-password" required minlength="6" maxlength="64" :disabled="busy"></label>
      <button type="submit" :disabled="busy">{{ busy ? '正在修改…' : '确认修改密码' }}</button>
    </form>
  </dialog></Teleport>
</template>

<style scoped>
.password-dialog{width:min(520px,calc(100vw - 32px));box-sizing:border-box;max-height:90vh;overflow-y:auto;border:1px solid var(--line2);border-radius:var(--r-lg);padding:24px;color:var(--ink);background:var(--surface)}.password-dialog::backdrop{background:var(--mask)}header{display:flex;justify-content:space-between;align-items:center;gap:12px}h2{margin:0;font-size:22px}form,label{display:grid;gap:10px}form{gap:16px}p{line-height:1.6}input{width:100%;box-sizing:border-box;border:1px solid var(--line2);border-radius:var(--r-sm);padding:10px;font:inherit}button{border:1px solid var(--line2);border-radius:var(--r-sm);padding:10px 14px;background:var(--brand-50);color:var(--ink);cursor:pointer}button:disabled{opacity:.55}button:focus-visible,input:focus-visible{outline:3px solid var(--brand);outline-offset:2px}@media(max-width:480px){.password-dialog{padding:18px}}
</style>

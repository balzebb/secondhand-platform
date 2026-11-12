<script setup lang="ts">
import { onUnmounted, ref, watch } from 'vue'
const props = defineProps<{ apiBase: string; token: string }>()
const emit = defineEmits<{ selected: [id: number | null] }>()
type Address = { id: number; recipient_name: string; phone: string; detail: string; is_default: boolean }
const rows = ref<Address[]>([]), selected = ref<number | null>(null), feedback = ref(''), busy = ref(false)
const editing = ref<number | null>(null), name = ref(''), phone = ref(''), detail = ref(''), isDefault = ref(false)
let disposed = false, request: AbortController | undefined
let readRequest: AbortController | undefined
function choose(id: number | null) { selected.value = id; emit('selected', id) }
function reset() { editing.value = null; name.value = ''; phone.value = ''; detail.value = ''; isDefault.value = false }
function edit(row: Address) { editing.value = row.id; name.value = row.recipient_name; phone.value = row.phone; detail.value = row.detail; isDefault.value = row.is_default }
async function load() {
  if (!props.token || disposed) return
  const session = props.token
  readRequest?.abort(); const controller = new AbortController(); readRequest = controller
  const timeout = window.setTimeout(() => controller.abort(), 8000)
  try {
    const response = await fetch(`${props.apiBase}/addresses`, { headers: { Authorization: `Bearer ${session}` }, signal: controller.signal })
    const result = await response.json()
    if (disposed || props.token !== session || readRequest !== controller) return
    if (!response.ok || result.code !== 0) { rows.value = []; choose(null); feedback.value = result.message || '地址读取失败'; return }
    rows.value = result.data
    if (!rows.value.some(row => row.id === selected.value)) choose(rows.value.find(row => row.is_default)?.id ?? rows.value[0]?.id ?? null)
  } catch { if (!disposed && props.token === session && readRequest === controller) feedback.value = '地址读取失败，请重试。' }
  finally { clearTimeout(timeout); if (readRequest === controller) readRequest = undefined }
}
async function mutate(path: string, method: string, body?: object) {
  if (busy.value || !props.token) return
  busy.value = true; const session = props.token, controller = new AbortController(); request = controller
  const timeout = window.setTimeout(() => controller.abort(), 10000)
  try {
    const response = await fetch(`${props.apiBase}/addresses${path}`, { method, headers: { Authorization: `Bearer ${session}`, 'Content-Type': 'application/json' }, body: body ? JSON.stringify(body) : undefined, signal: controller.signal })
    const result = await response.json()
    if (disposed || session !== props.token) return
    if (!response.ok || result.code !== 0) { feedback.value = result.message || '地址保存失败'; return }
    reset(); await load(); feedback.value = '地址已更新；已有订单的地址快照不会改变。'
  } catch { if (!disposed && session === props.token) feedback.value = '结果未确认，请先刷新地址列表核对，再决定是否重试。' }
  finally { clearTimeout(timeout); if (request === controller) request = undefined; busy.value = false }
}
function save() { return mutate(editing.value ? `/${editing.value}` : '', editing.value ? 'PUT' : 'POST', { recipientName: name.value, phone: phone.value, detail: detail.value, isDefault: isDefault.value }) }
function remove(row: Address) { if (window.confirm('删除此收货地址？已有订单的地址快照仍会保留。')) void mutate(`/${row.id}`, 'DELETE') }
watch(() => props.token, () => { request?.abort(); readRequest?.abort(); rows.value = []; choose(null); reset(); feedback.value = ''; void load() }, { immediate: true })
onUnmounted(() => { disposed = true; request?.abort(); readRequest?.abort(); rows.value = []; reset() })
</script>
<template>
  <section class="address-book"><h3>选择收货地址</h3><p>用于实际收货或校内交接；下单后地址以快照保存。</p><p v-if="!token">登录后可管理地址。</p><template v-else>
    <button type="button" :disabled="busy" @click="load">刷新地址</button><p role="status">{{ feedback }}</p>
    <article v-for="row in rows" :key="row.id"><label><input type="radio" :checked="selected === row.id" @change="choose(row.id)">{{ row.recipient_name }} · {{ row.phone }} <span v-if="row.is_default">（默认）</span></label><p>{{ row.detail }}</p><button type="button" :disabled="busy" @click="edit(row)">编辑</button><button v-if="!row.is_default" type="button" :disabled="busy" @click="mutate(`/${row.id}/default`, 'POST')">设为默认</button><button type="button" :disabled="busy" @click="remove(row)">删除</button></article>
    <details :open="editing !== null || !rows.length"><summary>{{ editing ? '编辑收货地址' : '新增收货地址' }}</summary><form @submit.prevent="save"><label>收货人<input v-model="name" required maxlength="64" autocomplete="name"></label><label>联系电话<input v-model="phone" required maxlength="20" autocomplete="tel"></label><label>详细地址 / 校内交接地点<textarea v-model="detail" required maxlength="500" rows="3" autocomplete="street-address" /></label><label><input v-model="isDefault" type="checkbox">设为默认地址</label><button type="submit" :disabled="busy">{{ busy ? '保存中…' : '保存地址' }}</button><button type="button" :disabled="busy" @click="reset">清空编辑</button></form></details>
    <p v-if="!rows.length">请先保存并选择地址，再下单。</p></template>
  </section>
</template>
<style scoped>
.address-book{border:1px solid var(--line);border-radius:var(--r-md);padding:14px;margin:16px 0}.address-book article{border-bottom:1px solid var(--line);padding:10px 0}.address-book p{white-space:pre-wrap;overflow-wrap:anywhere}.address-book form label{display:block;margin:8px 0}.address-book textarea{display:block;width:100%;box-sizing:border-box}.address-book button{margin:4px;padding:6px 10px}.address-book input[type=radio],.address-book input[type=checkbox]{width:auto}
</style>

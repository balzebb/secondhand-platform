<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref } from 'vue'
const props = defineProps<{ apiBase: string }>()
type Entry = { id: string; title: string; publishedOn: string; paragraphs: string[] }
type Information = { revision: string; title: string; publisher: string; rules: Entry[]; announcements: Entry[] }
const open = ref(false), busy = ref(false), feedback = ref(''), information = ref<Information | null>(null)
const launchButton = ref<HTMLButtonElement | null>(null), closeButton = ref<HTMLButtonElement | null>(null)
const dialogElement = ref<HTMLElement | null>(null)
let request: AbortController | undefined, generation = 0
function validEntry(value: unknown): value is Entry {
  if (!value || typeof value !== 'object') return false
  const entry = value as Partial<Entry>
  return typeof entry.id === 'string' && typeof entry.title === 'string' && typeof entry.publishedOn === 'string'
    && Array.isArray(entry.paragraphs) && entry.paragraphs.length > 0 && entry.paragraphs.every(text => typeof text === 'string')
}
function validInformation(value: unknown): value is Information {
  if (!value || typeof value !== 'object') return false
  const data = value as Partial<Information>
  return typeof data.revision === 'string' && typeof data.title === 'string' && typeof data.publisher === 'string'
    && Array.isArray(data.rules) && data.rules.length > 0 && data.rules.every(validEntry)
    && Array.isArray(data.announcements) && data.announcements.length > 0 && data.announcements.every(validEntry)
}
async function load() {
  if (busy.value || !open.value) return
  const current = ++generation, controller = new AbortController(); request = controller
  busy.value = true; feedback.value = ''; information.value = null
  const timeout = window.setTimeout(() => controller.abort(), 8000)
  try {
    const response = await fetch(`${props.apiBase}/platform-information`, { signal: controller.signal, credentials: 'omit', cache: 'no-cache' })
    const result = await response.json()
    if (current !== generation || !open.value) return
    if (!response.ok || result.code !== 0 || !validInformation(result.data)) throw new Error('Invalid public information response')
    information.value = result.data
  } catch {
    if (current === generation && open.value) feedback.value = '平台规则与公告暂时无法加载，请重试。'
  } finally {
    clearTimeout(timeout)
    if (current === generation) {
      busy.value = false; request = undefined
      void nextTick(() => { if (current === generation && open.value && document.activeElement === document.body) closeButton.value?.focus() })
    }
  }
}
async function show() { open.value = true; await nextTick(); closeButton.value?.focus(); void load() }
function close() { generation++; request?.abort(); request = undefined; busy.value = false; open.value = false; information.value = null; feedback.value = ''; void nextTick(() => launchButton.value?.focus()) }
function trapFocus(event: KeyboardEvent) {
  if (!open.value) return
  if (event.key === 'Escape') { event.preventDefault(); close(); return }
  if (event.key !== 'Tab') return
  const buttons = Array.from(dialogElement.value?.querySelectorAll<HTMLButtonElement>('button:not(:disabled)') || [])
  const first = buttons[0], last = buttons[buttons.length - 1]
  if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last?.focus() }
  else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first?.focus() }
}
onMounted(() => window.addEventListener('keydown', trapFocus))
onUnmounted(() => { generation++; request?.abort(); window.removeEventListener('keydown', trapFocus) })
</script>

<template>
  <div class="public-information-entry"><span>交易前请了解平台规范</span><button ref="launchButton" class="secondary" @click="show">平台规则与公告</button></div>
  <Teleport to="body">
    <div v-if="open" class="public-information-overlay" @click.self="close">
      <section ref="dialogElement" role="dialog" aria-modal="true" aria-labelledby="platform-information-title" class="public-information-dialog">
        <header><h2 id="platform-information-title">平台规则与公告</h2><button ref="closeButton" aria-label="关闭平台规则与公告" @click="close">关闭</button></header>
        <p v-if="busy" role="status">正在加载平台规则与公告…</p>
        <div v-else-if="feedback" role="alert"><p>{{ feedback }}</p><button @click="load">重试加载</button></div>
        <template v-else-if="information">
          <p class="publication-meta">{{ information.publisher }} · 内容版本 {{ information.revision }} · 无需登录即可查看</p>
          <section><h3>平台公告</h3><article v-for="entry in information.announcements" :key="entry.id"><h4>{{ entry.title }}</h4><time :datetime="entry.publishedOn">发布于 {{ entry.publishedOn }}</time><p v-for="(text,index) in entry.paragraphs" :key="index">{{ text }}</p></article></section>
          <section><h3>平台规则</h3><article v-for="entry in information.rules" :key="entry.id"><h4>{{ entry.title }}</h4><time :datetime="entry.publishedOn">发布于 {{ entry.publishedOn }}</time><p v-for="(text,index) in entry.paragraphs" :key="index">{{ text }}</p></article></section>
        </template>
      </section>
    </div>
  </Teleport>
</template>

<style scoped>
.public-information-entry{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:16px 0;flex-wrap:wrap;color:var(--muted)}
.public-information-overlay{position:fixed;inset:0;z-index:1000;background:var(--mask);display:flex;align-items:center;justify-content:center;padding:16px}
.public-information-dialog{background:var(--surface);color:var(--ink);border-radius:var(--r-lg);width:min(760px,100%);max-height:90vh;overflow-y:auto;padding:24px;overflow-wrap:anywhere}
header{display:flex;align-items:center;justify-content:space-between;gap:12px}h2{margin:0}h3{margin-top:28px}h4{margin-bottom:8px}article{border-top:1px solid var(--line);padding-top:8px;margin-top:18px}p{line-height:1.7}.publication-meta,time{font-size:13px;color:var(--muted)}
button{cursor:pointer;border:1px solid var(--line2);background:var(--brand-50);color:var(--ink);border-radius:var(--r-sm);padding:8px 14px}button:focus-visible{outline:3px solid var(--brand);outline-offset:2px}
@media(max-width:480px){.public-information-dialog{padding:18px;max-height:92vh}h2{font-size:18px}}
</style>

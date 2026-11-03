<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import type { DialogField } from '../actionDialog'

const props = defineProps<{
  open: boolean
  title: string
  description?: string
  fields?: DialogField[]
  lines?: string[]
  confirmText?: string
  busy?: boolean
  danger?: boolean
  error?: string
}>()
const emit = defineEmits<{ confirm: [Record<string, string>]; cancel: [] }>()

const values = ref<Record<string, string>>({})
const localError = ref(''), form = ref<HTMLFormElement>()

function reset() {
  values.value = Object.fromEntries((props.fields || []).map(field => [field.key, field.defaultValue ?? '']))
  localError.value = ''
}

watch(() => [props.open, props.fields] as const, async ([open]) => {
  if (!open) return
  reset()
  await nextTick()
  form.value?.querySelector<HTMLElement>('input, textarea, select')?.focus()
}, { immediate: true })

watch(values, () => { localError.value = '' }, { deep: true })

function cancel() {
  if (!props.busy) emit('cancel')
}

function submit() {
  localError.value = ''
  const missing = (props.fields || []).find(field => field.required && !values.value[field.key]?.trim())
  if (missing) {
    localError.value = `请填写${missing.label}`
    return
  }
  emit('confirm', { ...values.value })
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && props.open) cancel()
}

onMounted(() => window.addEventListener('keydown', onKeydown))
onUnmounted(() => window.removeEventListener('keydown', onKeydown))
</script>

<template>
  <div v-if="open" class="dialog-mask" @click.self="cancel">
    <section class="action-dialog" role="dialog" aria-modal="true" aria-labelledby="action-dialog-title">
      <button class="close" type="button" aria-label="关闭" @click="cancel">×</button>
      <h2 id="action-dialog-title">{{ title }}</h2>
      <p v-if="description" class="dialog-description">{{ description }}</p>
      <pre v-if="lines?.length" class="dialog-lines">{{ lines.join('\n\n') }}</pre>
      <form v-if="fields?.length" ref="form" @submit.prevent="submit">
        <label v-for="field in fields" :key="field.key">
          <span>{{ field.label }}<span v-if="field.required" class="dialog-required">*</span></span>
          <textarea
            v-if="field.type === 'textarea'"
            v-model="values[field.key]"
            :required="field.required"
            :maxlength="field.maxlength"
            :rows="field.rows || 4"
            :placeholder="field.placeholder"
          />
          <select v-else-if="field.type === 'select'" v-model="values[field.key]" :required="field.required">
            <option v-for="option in field.options" :key="option.value" :value="option.value">{{ option.label }}</option>
          </select>
          <input
            v-else
            v-model="values[field.key]"
            :type="field.type === 'password' ? 'password' : field.type === 'number' ? 'number' : 'text'"
            :required="field.required"
            :maxlength="field.maxlength"
            :placeholder="field.placeholder"
          >
          <small v-if="field.help">{{ field.help }}</small>
        </label>
        <p v-if="localError || error" class="dialog-error" role="alert">{{ localError || error }}</p>
        <div class="dialog-actions">
          <button type="button" :disabled="busy" @click="cancel">取消</button>
          <button :class="danger ? 'danger' : 'primary'" type="submit" :disabled="busy">{{ busy ? '处理中…' : (confirmText || '确认') }}</button>
        </div>
      </form>
      <div v-else class="dialog-actions">
        <button type="button" :disabled="busy" @click="cancel">{{ confirmText || '关闭' }}</button>
      </div>
    </section>
  </div>
</template>

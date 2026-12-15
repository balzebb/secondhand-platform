<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'

const props = defineProps<{ value: number }>()
const shown = ref(0)
let frame = 0

const reduced = typeof window !== 'undefined' && window.matchMedia
  ? window.matchMedia('(prefers-reduced-motion: reduce)').matches
  : false

function animate(target: number) {
  const goal = Number.isFinite(target) ? target : 0
  if (reduced) { shown.value = goal; return }
  cancelAnimationFrame(frame)
  const from = shown.value
  const started = performance.now()
  const duration = 320
  const tick = (now: number) => {
    const progress = Math.min(1, (now - started) / duration)
    const eased = 1 - Math.pow(1 - progress, 3)
    shown.value = Math.round(from + (goal - from) * eased)
    if (progress < 1) frame = requestAnimationFrame(tick)
  }
  frame = requestAnimationFrame(tick)
}

watch(() => props.value, next => animate(next))
onMounted(() => animate(props.value))
onBeforeUnmount(() => cancelAnimationFrame(frame))
</script>

<template>
  <span class="count-up">{{ shown }}</span>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { statusMeta } from '../status'

const props = defineProps<{ status: string; label?: string }>()
const meta = computed(() => statusMeta(props.status))
</script>

<template>
  <span class="status-badge" :class="`tone-${meta.tone}`">{{ label || meta.label }}</span>
</template>

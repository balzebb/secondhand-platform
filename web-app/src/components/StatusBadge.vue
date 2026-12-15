<script setup lang="ts">
import { computed } from 'vue'
import AppIcon from './AppIcon.vue'
import { statusMeta } from '../status'

const props = defineProps<{ status: string; label?: string }>()
const meta = computed(() => statusMeta(props.status))
const ICONS: Record<string, string> = {
  PENDING_PAYMENT: 'wallet',
  PAID: 'check',
  SHIPPED: 'truck',
  COMPLETED: 'check',
  CANCELED: 'x',
  REFUNDING: 'wallet',
  DISPUTED: 'shield',
  REFUNDED: 'check',
  PENDING_SELLER: 'clock',
  UNDER_SERVICE_REVIEW: 'support',
  PENDING_ADMIN_DECISION: 'clock',
  APPROVED: 'check',
  REJECTED: 'x',
  WAITING: 'clock',
  PROCESSING: 'clock',
  ESCALATED: 'arrow',
  RESOLVED: 'check',
  CLOSED: 'x',
  SUBMITTED: 'clock',
  REVIEWING: 'eye',
  PENDING: 'clock',
  ON_SALE: 'check',
  LOCKED: 'lock',
  OFF_SHELF: 'x',
  SOLD: 'check',
}
const icon = computed(() => ICONS[props.status] || 'box')
</script>

<template>
  <span class="status-badge" :class="`tone-${meta.tone}`"><AppIcon :name="icon" :size="12" />{{ label || meta.label }}</span>
</template>

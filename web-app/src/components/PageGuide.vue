<script setup lang="ts">
import AppIcon from './AppIcon.vue'

defineProps<{ icon: string; title: string }>()
</script>

<template>
  <aside class="page-guide" :aria-label="title">
    <span class="guide-icon"><AppIcon :name="icon" :size="20" /></span>
    <div class="guide-copy">
      <h3>{{ title }}</h3>
      <slot />
    </div>
  </aside>
</template>

<style scoped>
.page-guide {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  padding: 16px;
  overflow-wrap: anywhere;
  background: #f0f4fa;
  border: 1px solid #e0e7f1;
  border-radius: 14px;
}
.guide-icon {
  display: grid;
  flex: 0 0 36px;
  height: 36px;
  place-items: center;
  color: #37547c;
  background: #e1eaf6;
  border-radius: 9px;
}
.guide-copy { min-width: 0; }
h3 { margin: 0 0 5px; color: var(--brand); font-size: 14px; line-height: 1.5; }
.guide-copy :slotted(p) { margin: 0; color: #465673; font-size: 13px; line-height: 1.7; }
.guide-copy :slotted(ol) { margin: 0; padding-left: 1.3em; color: #465673; font-size: 13px; line-height: 1.7; }
</style>

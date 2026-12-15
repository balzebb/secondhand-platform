<script setup lang="ts">
defineProps<{ name: string; size?: number; filled?: boolean }>()
const paths: Record<string, string> = {
  heart: 'M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.6l-1-1a5.5 5.5 0 0 0-7.8 7.8l8.8 8.8 8.8-8.8a5.5 5.5 0 0 0 0-7.8Z',
  exchange: 'M5 7h14l-4-4M19 17H5l4 4M19 7l-4 4M5 17l4-4',
  market: 'M3 10h18M5 10v10h14V10M3 10l2-6h14l2 6M9 20v-6h6v6',
  box: 'M12 3l9 5-9 5-9-5 9-5ZM3 8v10l9 5 9-5V8M12 13v10',
  orders: 'M7 3h10v3h3v15H4V6h3M7 3v5h10V3M8 12h8M8 16h5',
  message: 'M21 11a8 8 0 0 1-8 8H5l-4 3V11a8 8 0 0 1 8-8h4a8 8 0 0 1 8 8ZM6 10h10M6 14h6',
  bell: 'M18 8a6 6 0 0 0-12 0c0 7-3 7-3 9h18c0-2-3-2-3-9M9 21h6',
  support: 'M4 13V10a8 8 0 0 1 16 0v3M4 11H2v7h4v-7H4ZM20 11h2v7h-4v-7h2ZM20 18c0 3-4 3-8 3',
  search: 'M10 18a8 8 0 1 0 0-16 8 8 0 0 0 0 16ZM16 16l6 6',
  plus: 'M12 5v14M5 12h14',
  arrow: 'M4 12h16M14 6l6 6-6 6',
  shield: 'M12 2l8 3v7c0 5-8 10-8 10S4 17 4 12V5l8-3ZM8 12l3 3 5-6',
  users: 'M9 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8ZM2 21v-2a7 7 0 0 1 14 0v2M16 4a4 4 0 0 1 0 8M18 15a6 6 0 0 1 4 6',
  grid: 'M3 3h7v7H3ZM14 3h7v7h-7ZM3 14h7v7H3ZM14 14h7v7h-7Z',
  chart: 'M4 3v18h18M9 16v-5M14 16V7M19 16v-9',
  file: 'M14 2H5v20h14V7l-5-5ZM14 2v6h5M8 12h8M8 16h8',
  wallet: 'M3 6h17v15H3V6ZM3 6V3h14v3M15 11h7v6h-7v-6ZM18 14h1',
  settings: 'M4 7h16M4 17h16M8 4v6M16 14v6',
  book: 'M3 4h7l2 2 2-2h7v16h-7l-2 2-2-2H3V4ZM12 6v16M6 8h3M15 8h3',
  camera: 'M3 7h5l2-3h4l2 3h5v14H3V7ZM12 18a4 4 0 1 0 0-8 4 4 0 0 0 0 8Z',
  lamp: 'M4 21h16M10 21v-5l4-4M11 5l4-2 5 5-2 4-7-7ZM7 20v1M16 13l-2 2M20 14v2M22 11h1',
  bag: 'M6 7h12l2 14H4L6 7ZM9 9V6a3 3 0 0 1 6 0v3M8 16h8',
  leaf: 'M20 3C8 2 2 7 5 16c9 4 15-3 15-13ZM5 20L16 8',
  eye: 'M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12ZM12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6Z',
  check: 'M20 6 9 17l-5-5',
  truck: 'M3 7h11v10H3V7ZM14 10h4l3 3v4h-7M6.5 20a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3ZM17.5 20a1.5 1.5 0 1 0 0-3 1.5 1.5 0 0 0 0 3Z',
  clock: 'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18ZM12 7v5l3 2',
  x: 'M6 6l12 12M18 6L6 18',
  lock: 'M5 11h14v10H5V11ZM8 11V7a4 4 0 0 1 8 0v4',
}
</script>
<template>
  <svg class="app-icon" :width="size || 20" :height="size || 20" viewBox="0 0 24 24" :fill="filled ? 'currentColor' : 'none'" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path :d="paths[name] || paths.box" /></svg>
</template>
<style scoped>.app-icon{display:inline-block;flex-shrink:0;vertical-align:middle}</style>

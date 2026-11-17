<script setup lang="ts">
import { computed, shallowRef, watch } from 'vue'
import AppIcon from './AppIcon.vue'
const props = defineProps<{ product: { title: string; price: number; category: string; condition: string; campus: string; seller: string }; imageUrl?: string }>()
defineEmits<{ open: [] }>()
const categoryIcon = computed(() => ({ 教材: 'book', 数码: 'camera', 生活用品: 'lamp', 运动户外: 'leaf', 服饰鞋包: 'bag' }[props.product.category] || 'box'))
const imageFailed = shallowRef(false)
watch(() => props.imageUrl, () => { imageFailed.value = false })
const sellerInitial = computed(() => props.product.seller.slice(0, 1) || '同')
</script>
<template>
  <button class="product-card" type="button" :aria-label="`查看${product.title}`" @click="$emit('open')">
    <span class="product-cover" :class="`cover-${product.category}`">
      <img v-if="imageUrl && !imageFailed" :src="imageUrl" alt="" loading="lazy" decoding="async" @error="imageFailed = true">
      <span v-else class="product-placeholder"><span class="placeholder-mark"><AppIcon :name="categoryIcon" :size="32" /></span><span>暂无图片</span></span>
      <span class="condition-tag">{{ product.condition }}</span>
    </span>
    <span class="product-body">
      <span class="product-title">{{ product.title }}</span>
      <span class="price-row"><strong><small>¥</small>{{ product.price }}</strong></span>
      <span class="product-meta"><span class="seller-avatar">{{ sellerInitial }}</span><span class="seller-name">{{ product.seller }}</span><span class="dot">·</span><span class="seller-location">{{ product.campus }}</span></span>
    </span>
  </button>
</template>

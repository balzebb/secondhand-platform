<script setup lang="ts">
import { computed } from 'vue'
import AppIcon from './AppIcon.vue'
const props = defineProps<{ product: { title: string; price: number; category: string; condition: string; campus: string; seller: string }; imageUrl?: string }>()
defineEmits<{ open: [] }>()
const categoryIcon = computed(() => ({ 教材: 'book', 数码: 'camera', 生活用品: 'box', 运动户外: 'leaf', 服饰鞋包: 'box' }[props.product.category] || 'box'))
const sellerInitial = computed(() => props.product.seller.slice(0, 1) || '同')
</script>
<template>
  <button class="product-card" type="button" :aria-label="`查看${product.title}`" @click="$emit('open')">
    <span class="product-cover" :class="`cover-${product.category}`">
      <img v-if="imageUrl" :src="imageUrl" :alt="product.title" loading="lazy">
      <span v-else class="product-placeholder"><AppIcon :name="categoryIcon" :size="48" /><span>{{ product.category }}</span></span>
      <span class="condition-tag">{{ product.condition }}</span>
      <span class="category-chip">{{ product.category }}</span>
    </span>
    <span class="product-body">
      <span class="product-location">{{ product.campus }}</span>
      <span class="product-title">{{ product.title }}</span>
      <span class="product-meta"><span class="seller-avatar">{{ sellerInitial }}</span><span class="seller-name">{{ product.seller }}</span></span>
      <span class="price-row"><strong><small>¥</small>{{ product.price }}</strong><span class="card-cta">查看详情</span></span>
    </span>
  </button>
</template>

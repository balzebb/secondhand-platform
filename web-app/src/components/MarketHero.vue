<script setup lang="ts">
import AppIcon from './AppIcon.vue'
defineEmits<{ publish: [] }>()
</script>
<template>
  <section class="hero" aria-labelledby="market-welcome">
    <div class="hero-copy">
      <p class="hero-note"><span></span>闲置好物，在校园里继续流动</p>
      <h1 id="market-welcome">你的闲置，<br>别人的心头好。</h1>
      <p class="subtitle">一本读过的书，一副用过的耳机。<br>把好物留给需要它的同学，也给自己腾点空间。</p>
      <div class="hero-actions"><button class="primary" @click="$emit('publish')"><AppIcon name="plus" :size="18" />发布闲置</button><a class="hero-explore" href="#market">去逛逛<AppIcon name="arrow" :size="18" /></a></div>
      <div class="hero-benefits"><span><AppIcon name="exchange" :size="16" />校内交流</span><span><AppIcon name="shield" :size="16" />售后有记录</span><span><AppIcon name="leaf" :size="16" />好物再利用</span></div>
    </div>
    <div class="hero-art" aria-hidden="true"><img src="/campus-exchange.svg" alt="" width="600" height="430"><span class="hero-sticker">好物有下一站</span></div>
  </section>
</template>

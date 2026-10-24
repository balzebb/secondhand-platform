<script setup lang="ts">
import { shallowRef } from 'vue'
import AppIcon from './AppIcon.vue'
defineProps<{ message: string; busy: boolean }>()
defineEmits<{ submit: [event: Event] }>()
const showPassword = shallowRef(false)
</script>
<template>
  <div class="login-shell">
    <section class="login-story" aria-labelledby="login-story-title">
      <a class="login-brand" href="http://127.0.0.1:5173"><span class="brand-symbol"><AppIcon name="exchange" :size="25" /></span>校园闲置<span class="brand-divider"></span><span class="brand-caption">管理工作台</span></a>
      <div class="login-story-copy"><p class="login-context">每一件好物，都值得被认真对待</p><h1 id="login-story-title">让校园里的<br>每一次交换，<br>都有回应。</h1><p>从商品发布到交易售后，<br>一起维护有序、友好的校园市场。</p></div>
      <img class="login-illustration" src="/campus-exchange.svg" alt="书本、耳机与相机组成的校园闲置物品插画" width="600" height="430">
      <p class="login-story-footer"><AppIcon name="leaf" :size="17" />让闲置流动，让好物延续</p>
    </section>
    <section class="login-form-area">
      <a class="back-market" href="http://127.0.0.1:5173">返回校园市场<AppIcon name="arrow" :size="17" /></a>
      <form class="login-card" @submit.prevent="$emit('submit', $event)">
        <span class="login-form-symbol"><AppIcon name="shield" :size="27" /></span>
        <h2>欢迎回到工作台</h2><p class="login-description">登录你的工作人员账号，开始处理校园事务。</p>
        <label for="staff-username">工作人员账号<input id="staff-username" name="username" autocomplete="username" placeholder="输入账号" required :disabled="busy"></label>
        <label for="staff-password">登录密码<span class="password-field"><input id="staff-password" name="password" :type="showPassword ? 'text' : 'password'" autocomplete="current-password" placeholder="输入密码" required :disabled="busy"><button type="button" class="password-toggle" :aria-label="showPassword ? '隐藏密码' : '显示密码'" :aria-pressed="showPassword" @click="showPassword = !showPassword"><AppIcon name="eye" :size="19" /></button></span></label>
        <p v-if="message" class="login-error" role="alert">{{ message }}</p>
        <button class="login-submit" type="submit" :disabled="busy">{{ busy ? '正在登录…' : '登录工作台' }}<AppIcon name="arrow" :size="19" /></button>
        <div class="login-help"><AppIcon name="users" :size="19" /><p>总管、管理员和客服共用此入口。<br><span>登录后，将显示你有权限使用的功能。</span></p></div>
        <details class="login-account-help"><summary>首次使用或忘记密码？</summary><p>工作人员账号由总管创建。总管初始密码在首次部署时生成；如未保存，请联系项目维护者重置。</p></details>
      </form>
      <p class="login-footnote">校园闲置交易平台 · 工作人员专用</p>
    </section>
  </div>
</template>

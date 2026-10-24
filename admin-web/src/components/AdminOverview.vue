<script setup lang="ts">
import AppIcon from './AppIcon.vue'
defineProps<{ overview: Record<string, number>; menus: string[] }>()
defineEmits<{ navigate: [page: 'tickets' | 'reports' | 'refunds' | 'staff'] }>()
const metrics = [
  { key: 'products', label: '商品总数', icon: 'box', hint: '平台商品记录', tone: 'blue' },
  { key: 'orders', label: '交易订单', icon: 'orders', hint: '累计交易订单', tone: 'violet' },
  { key: 'members', label: '会员总数', icon: 'users', hint: '校园市场成员', tone: 'green' },
  { key: 'pendingReports', label: '待复核举报', icon: 'shield', hint: '等待核对与处理', tone: 'amber' },
  { key: 'openTickets', label: '处理中工单', icon: 'support', hint: '尚未关闭的工单', tone: 'blue' },
  { key: 'pendingRefunds', label: '待审退款', icon: 'wallet', hint: '等待管理员终审', tone: 'rose' },
]
const shortcuts = [
  { page: 'tickets' as const, title: '处理客服工单', text: '查看诉求，跟进处理进度', icon: 'support' },
  { page: 'reports' as const, title: '复核举报内容', text: '核对材料，维护市场秩序', icon: 'shield' },
  { page: 'refunds' as const, title: '查看退款申请', text: '审阅争议，完成售后终审', icon: 'wallet' },
  { page: 'staff' as const, title: '工作人员管理', text: '管理成员与工作职责', icon: 'users' },
]
</script>
<template>
  <div class="overview-content"><section class="dashboard" aria-label="运营数据"><article v-for="metric in metrics" :key="metric.key" class="metric-card"><span class="metric-icon" :class="`tone-${metric.tone}`"><AppIcon :name="metric.icon" :size="21" /></span><span>{{ metric.label }}</span><strong>{{ overview[metric.key] ?? '—' }}</strong><small>{{ metric.hint }}</small></article></section>
    <section class="workbench-shortcuts"><div class="section-title"><h2>从这里开始</h2><p>跟进待办，让每一次交易有序进行。</p></div><div class="shortcut-grid"><template v-for="item in shortcuts" :key="item.page"><button v-if="menus.includes(item.page)" @click="$emit('navigate', item.page)"><AppIcon :name="item.icon" :size="23" /><span><b>{{ item.title }}</b><small>{{ item.text }}</small></span><AppIcon name="arrow" :size="18" /></button></template></div></section>
    <section class="workbench-note"><AppIcon name="file" :size="24" /><div><h3>处理有依据，记录可追溯</h3><p>复核商品与售后时，先查看相关材料和处理历史；重要操作填写清楚原因。</p></div></section>
  </div>
</template>

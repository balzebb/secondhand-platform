<script setup lang="ts">
import {computed,ref,watch} from 'vue'
const props=defineProps<{apiBase:string;token:string;rows:Record<string,unknown>[];actorId:number;actorRole:string}>()
const emit=defineEmits<{changed:[]}>()
const selected=ref(''),priority=ref('NORMAL'),reason=ref(''),message=ref(''),busy=ref(false)
const labels:Record<string,string>={HIGH:'高',NORMAL:'普通',LOW:'低'}
const eligible=computed(()=>props.rows.filter(row=>['WAITING','PROCESSING','ESCALATED'].includes(String(row.status))&&(props.actorRole!=='SERVICE'||(Number(row.handler_id)===props.actorId&&row.status!=='ESCALATED'))))
const current=computed(()=>eligible.value.find(row=>String(row.id)===selected.value))
watch(selected,()=>{priority.value=String(current.value?.priority||'NORMAL');reason.value='';message.value=''})
watch(()=>props.token,()=>{selected.value='';message.value=''})
async function save(){
  if(!current.value||busy.value)return
  if (!window.confirm(`确认将工单 #${selected.value} 的优先级设为“${labels[priority.value]}”吗？`)) return
  busy.value=true;message.value='';const session=props.token,id=selected.value
  try{
    const response=await fetch(`${props.apiBase}/admin/tickets/${id}/priority`,{method:'POST',headers:{Authorization:`Bearer ${session}`,'Content-Type':'application/json'},body:JSON.stringify({priority:priority.value,reason:reason.value.trim()}),signal:AbortSignal.timeout(10000)})
    const result=await response.json();if(session!==props.token)return
    if(!response.ok||result.code!==0)throw new Error(result.message||'调整失败')
    message.value='优先级已保存，人工决定不会被助手覆盖';emit('changed')
  }catch(error){if(session===props.token)message.value=error instanceof Error?error.message:'结果未确认，请刷新处理历史核对'}finally{busy.value=false}
}
</script>
<template>
  <section class="panel priority-panel"><h2>工单优先级调整</h2><p>仅调整负责范围内的未终结工单；列表按保存优先级排序。规则建议不等于风险事实。</p>
    <form @submit.prevent="save"><label>选择工单<select v-model="selected" aria-label="选择工单" required><option value="" disabled>请选择可处理的工单</option><option v-for="row in eligible" :key="String(row.id)" :value="String(row.id)">#{{row.id}} {{row.subject}}</option></select></label>
      <template v-if="current"><p>保存优先级：{{labels[String(current.priority)]||current.priority}}；建议：{{labels[String(current.suggested_priority)]||'暂无'}}。{{current.suggestion_reason}}<span v-if="Number(current.manually_adjusted)">（已由人工调整）</span></p>
        <label>调整优先级<select v-model="priority" aria-label="调整优先级"><option value="HIGH">高</option><option value="NORMAL">普通</option><option value="LOW">低</option></select></label>
        <label>调整理由<input v-model="reason" required maxlength="500" placeholder="记录实际判断依据" /></label><button :disabled="busy||!reason.trim()">保存优先级</button>
      </template>
    </form><p v-if="message" role="status">{{message}}</p>
  </section>
</template>
<style scoped>.priority-panel{margin-bottom:16px;padding:20px 22px}.priority-panel form{display:flex;gap:12px;flex-wrap:wrap;align-items:end}.priority-panel label{display:grid;gap:6px}.priority-panel p{width:100%;overflow-wrap:anywhere}.priority-panel input,.priority-panel select{max-width:100%;padding:8px}@media(max-width:600px){.priority-panel label{width:100%}}</style>

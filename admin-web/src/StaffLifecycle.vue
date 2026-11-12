<script setup lang="ts">
import {computed,onUnmounted,ref,watch} from 'vue'
type Row=Record<string,unknown>
const props=defineProps<{apiBase:string;token:string;actorId:number;actorRole:string;rows:Row[]}>()
const emit=defineEmits<{changed:[]}>()
const selected=ref(''),recipient=ref(''),reason=ref(''),busy=ref(false),message=ref('')
let request:AbortController|undefined
const eligible=computed(()=>props.rows.filter(row=>Number(row.id)!==props.actorId&&Number(row.status)!==2&&(props.actorRole==='SUPER_ADMIN'?['ADMIN','SERVICE'].includes(String(row.role)):row.role==='SERVICE')))
const target=computed(()=>eligible.value.find(row=>String(row.id)===selected.value))
const recipients=computed(()=>props.rows.filter(row=>Number(row.id)!==Number(selected.value)&&Number(row.status)===0&&['ADMIN','SERVICE'].includes(String(row.role))))
watch(()=>props.token,()=>{request?.abort();selected.value='';recipient.value='';reason.value='';message.value=''})
watch(selected,()=>{recipient.value='';message.value=''})
onUnmounted(()=>request?.abort())
async function submit(action:'retire'|'transfer-tickets'){
  if(busy.value||!target.value)return
  const note=reason.value.trim()
  if(!note||note.length>500){message.value='请填写1至500字的操作原因';return}
  if(action==='transfer-tickets'&&(!Number.isSafeInteger(Number(recipient.value))||Number(recipient.value)<=0)){message.value='请选择接手人员';return}
  if(!window.confirm(action==='retire'?'确认退休 / 删除此账户？该账户将永久停止登录，历史记录保留，不能通过恢复按钮重新启用。':'确认转交此人员的全部未完成工单？已完成工单及历史记录不会改动。'))return
  const session=props.token,id=selected.value,controller=new AbortController();request=controller;busy.value=true;message.value=''
  const timeout=setTimeout(()=>controller.abort(),10000)
  try{
    const response=await fetch(`${props.apiBase}/admin/staff/${id}/${action}`,{method:'POST',headers:{Authorization:`Bearer ${session}`,'Content-Type':'application/json'},body:JSON.stringify(action==='retire'?{reason:note}:{reason:note,targetStaffId:Number(recipient.value)}),signal:controller.signal})
    const result=await response.json()
    if(session!==props.token)return
    if(!response.ok||result.code!==0)throw new Error(result.message||'操作失败')
    message.value=action==='retire'?'账户已退休，历史工单和审计保留':`已转交 ${result.data.transferred} 个未完成工单`
    reason.value='';emit('changed')
  }catch(error){if(session===props.token)message.value=error instanceof Error&&error.name==='AbortError'?'请求中断，结果可能已保存，请刷新核对后再操作':error instanceof Error?error.message:'操作失败'}
  finally{clearTimeout(timeout);if(request===controller){busy.value=false;request=undefined}}
}
</script>

<template>
  <section class="staff-lifecycle" aria-labelledby="staff-lifecycle-title">
    <h2 id="staff-lifecycle-title">人员退休与工单转交</h2>
    <p>退休 / 删除永久禁止登录，保留历史引用；有未完成工单时须先转交。已上报工单只能由管理员接手，可选择当前管理员。</p>
    <div class="lifecycle-fields">
      <label>待管理人员<select v-model="selected" :disabled="busy"><option value="">请选择人员</option><option v-for="row in eligible" :key="String(row.id)" :value="String(row.id)">{{ row.display_name }}（{{ row.username }}，#{{ row.id }}）</option></select></label>
      <label>接手人员<select v-model="recipient" :disabled="busy||!target"><option value="">请选择接手人员</option><option :value="String(actorId)">当前管理员（#{{ actorId }}）</option><option v-for="row in recipients" :key="String(row.id)" :value="String(row.id)">{{ row.display_name }}（#{{ row.id }}）</option></select></label>
      <label>操作原因<textarea v-model="reason" maxlength="500" rows="2" :disabled="busy" placeholder="说明退休或转交原因" /></label>
    </div>
    <div class="lifecycle-actions"><button :disabled="busy||!target" @click="submit('transfer-tickets')">转交未完成工单</button><button class="retire" :disabled="busy||!target" @click="submit('retire')">退休 / 删除</button></div>
    <p v-if="message" role="status">{{ message }}</p>
  </section>
</template>

<style scoped>
.staff-lifecycle{margin:18px 0;padding:20px;background:var(--surface);border:1px solid var(--line);border-radius:var(--r-md);color:var(--ink)}.staff-lifecycle h2{margin:0 0 10px;font-size:18px}.staff-lifecycle p{line-height:1.6}.lifecycle-fields{display:grid;grid-template-columns:1fr 1fr;gap:14px}.lifecycle-fields label{display:grid;gap:7px}.lifecycle-fields label:last-child{grid-column:1/-1}.lifecycle-fields select,.lifecycle-fields textarea{box-sizing:border-box;width:100%;padding:9px;border:1px solid var(--line2);border-radius:var(--r-sm);font:inherit}.lifecycle-actions{display:flex;flex-wrap:wrap;gap:10px;margin-top:12px}.lifecycle-actions button{padding:9px 14px;cursor:pointer;border:1px solid var(--line2);border-radius:var(--r-sm);background:var(--brand-50)}.lifecycle-actions .retire{color:var(--danger)}.lifecycle-actions button:disabled{opacity:.5;cursor:not-allowed}@media(max-width:600px){.lifecycle-fields{grid-template-columns:1fr}}
</style>

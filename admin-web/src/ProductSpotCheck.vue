<script setup lang="ts">
import { onUnmounted,ref,watch } from 'vue'
import {readSpotCheck,spotCheckStorageKey,type PendingSpotCheck} from './spotCheckRecovery'
const props=defineProps<{apiBase:string;token:string;staffId:number;products:Record<string,unknown>[]}>()
const emit=defineEmits<{updated:[];unauthorized:[]}>()
const selected=ref(''),action=ref('APPROVE'),note=ref(''),message=ref(''),busy=ref(false)
const pending=ref<PendingSpotCheck|null>(null)
let disposed=false,controller:AbortController|undefined
watch(()=>[props.apiBase,props.staffId],()=>{
  pending.value=readSpotCheck(props.apiBase,props.staffId)
  if(pending.value){selected.value=pending.value.id;action.value=pending.value.action;note.value=pending.value.reviewNote;message.value='发现未确认抽检，请核对原抽检结果。'}
}, {immediate:true})
onUnmounted(()=>{disposed=true;controller?.abort()})
function clearPending(){sessionStorage.removeItem(spotCheckStorageKey(props.apiBase,props.staffId));pending.value=null}
async function submit(){
  if(busy.value||!props.token||props.staffId<=0)return
  if(!pending.value){
    if(!selected.value||!note.value.trim()){message.value='请选择商品并填写抽检说明。';return}
    const product = props.products.find(row => String(row.id) === selected.value)
    const title = String(product?.title || `#${selected.value}`)
    const confirmation = action.value === 'OFF_SHELF'
      ? `确认下架“${title}”并记录处罚吗？`
      : `确认记录“${title}”的抽检通过结论吗？`
    if (!window.confirm(confirmation)) return
    const record:PendingSpotCheck={id:selected.value,action:action.value==='OFF_SHELF'?'OFF_SHELF':'APPROVE',reviewNote:note.value.trim(),requestId:crypto.randomUUID()}
    try{sessionStorage.setItem(spotCheckStorageKey(props.apiBase,props.staffId),JSON.stringify(record))}
    catch{message.value='无法保存未确认请求，暂不提交；请检查浏览器存储设置。';return}
    pending.value=record
  }
  const session=props.token,identity=props.staffId,apiBase=props.apiBase,record={...pending.value}
  busy.value=true
  controller=new AbortController();const timeout=setTimeout(()=>controller?.abort(),10000)
  const current=()=>!disposed&&session===props.token&&identity===props.staffId&&apiBase===props.apiBase
  try{
    const response=await fetch(`${apiBase}/admin/products/${record.id}/spot-check`,{method:'POST',headers:{Authorization:`Bearer ${session}`,'Content-Type':'application/json'},body:JSON.stringify(record),signal:controller.signal})
    const result=await response.json()
    if(!current())return
    if(response.status===401){message.value='登录已失效，原抽检保留，请重新登录后核对。';emit('unauthorized');return}
    if(!response.ok||result.code!==0){if(response.status>=400&&response.status<500&&response.status!==409)clearPending();throw new Error(result.message||'抽检提交失败')}
    clearPending();note.value='';message.value='抽检结果已记录。下架处罚可由卖家申诉。';emit('updated')
  }catch(error){if(current())message.value=(error instanceof Error?error.message:'请求失败')+(pending.value?'；结果未确认，再次提交将使用原请求。':'')}
  finally{clearTimeout(timeout);if(current())busy.value=false;controller=undefined}
}
</script>
<template>
  <section class="spot-check"><h2>商品抽检</h2><p>不需要会员举报。“通过（不撤销处罚）”只确认当前在售商品；交易中商品不可直接下架。</p><p>恢复审核下架商品：卖家在客户端“我的发布 → 查看下架原因／申诉恢复上架”提交申诉，再到本工作台“申诉终审”通过复核。无其他有效处罚时自动恢复在售；重复抽检通过不能恢复。</p>
    <p v-if="pending" class="pending-spot-check">未确认商品 #{{pending.id}} · {{pending.action==='OFF_SHELF'?'违规下架':'通过'}}。刷新或切换菜单不会更换原请求。</p>
    <form @submit.prevent="submit"><label>抽检商品<select v-model="selected" :disabled="busy||!!pending" required><option value="">请选择</option><option v-for="product in products" :key="String(product.id)" :value="String(product.id)">#{{product.id}} {{product.title}} · {{product.status}}</option></select></label>
    <label>结论<select v-model="action" :disabled="busy||!!pending"><option value="APPROVE">通过（不撤销处罚）</option><option value="OFF_SHELF">违规下架</option></select></label>
    <label>抽检说明／下架原因<textarea v-model="note" :disabled="busy||!!pending" required maxlength="500" /></label><button :disabled="busy">{{busy?'提交中…':pending?'核对原抽检结果':'记录抽检结论'}}</button></form><p role="status">{{message}}</p>
  </section>
</template>
<style scoped>
.spot-check { width:100%; margin:0 0 24px; padding:20px 22px; background:var(--surface); border:1px solid var(--line); border-radius:var(--r-md); box-sizing:border-box; }
.spot-check h2 { margin:0 0 12px; font-size:18px; font-weight:650; color:var(--ink); }
.spot-check p { margin:8px 0; font-size:12px; line-height:1.75; color:var(--text3); overflow-wrap:anywhere; }
.spot-check form { display:grid; grid-template-columns:minmax(130px,1fr) minmax(150px,1fr) minmax(180px,2fr) auto; gap:14px; align-items:end; margin-top:18px; }
.spot-check label { display:flex; flex-direction:column; gap:8px; min-width:0; font-size:12px; color:var(--text2); }
.spot-check select,.spot-check textarea { width:100%; min-width:0; padding:9px 11px; border:1px solid var(--line2); border-radius:var(--r-sm); font:inherit; color:var(--ink); }
.spot-check textarea { min-height:68px; resize:vertical; }
.spot-check form > button { min-height:38px; white-space:nowrap; font-size:12px; }
.spot-check p[role="status"]:empty { display:none; }
@media(max-width:1100px) { .spot-check form { grid-template-columns:repeat(2,minmax(0,1fr)); } }
@media(max-width:560px) { .spot-check { padding:18px 16px; } .spot-check form { grid-template-columns:1fr; } }
</style>


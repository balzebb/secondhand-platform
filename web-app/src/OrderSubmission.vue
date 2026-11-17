<script setup lang="ts">
import {ref,watch} from 'vue'

const props=defineProps<{apiBase:string;token:string;memberId:number}>()
const emit=defineEmits<{notice:[message:string];created:[orderNo:string];unauthorized:[]}>()
type Pending={key:string;productId:number;addressId:number;title:string}
const pending=ref<Pending|null>(null),busy=ref(false)
const storageKey=()=>`secondhand-pending-order:${encodeURIComponent(props.apiBase)}:${props.memberId}`
function restore(){
  pending.value=null
  if(!props.memberId)return
  try{
    const value=JSON.parse(sessionStorage.getItem(storageKey())||'null')
    if(value&&typeof value.key==='string'&&/^[0-9a-f-]{36}$/.test(value.key)&&Number.isSafeInteger(value.productId)&&value.productId>0&&Number.isSafeInteger(value.addressId)&&value.addressId>0&&typeof value.title==='string')pending.value=value
  }catch{}
}
function clear(){pending.value=null;try{sessionStorage.removeItem(storageKey())}catch{}}
watch(()=>[props.apiBase,props.memberId],restore,{immediate:true})
async function send(){
  if(busy.value||!pending.value||!props.token)return
  const original={...pending.value},token=props.token,member=props.memberId,key=storageKey()
  busy.value=true
  try{
    const response=await fetch(`${props.apiBase}/orders`,{method:'POST',headers:{Authorization:`Bearer ${token}`,'Content-Type':'application/json','Idempotency-Key':original.key},body:JSON.stringify({productId:original.productId,addressId:original.addressId}),signal:AbortSignal.timeout(10000)})
    const result=await response.json()
    if(props.token!==token||props.memberId!==member||storageKey()!==key)return
    if(response.ok&&result.code===0){clear();emit('created',result.data.order_no)}
    else if(response.status===401){emit('notice','登录已失效；原下单请求已保留，重新登录后核对。');emit('unauthorized')}
    else{
      if(response.status>=400&&response.status<500&&response.status!==409)clear()
      emit('notice',result.message||'下单结果未确认，请使用原请求核对。')
    }
  }catch{
    if(props.token===token&&props.memberId===member)emit('notice','下单结果未确认，原商品、地址和请求标识已保留，请核对下单结果。')
  }finally{busy.value=false}
}
async function buy(productId:number,title:string,addressId:number|null){
  if(pending.value){
    if(pending.value.productId!==productId){emit('notice','请先核对已有的未确认下单，再购买其他商品。');return}
    await send();return
  }
  if(!addressId){emit('notice','请先保存并选择本人的收货地址。');return}
  if (!window.confirm(`确认用所选地址下单购买“${title}”吗？`)) return
  pending.value={key:crypto.randomUUID(),productId,addressId,title}
  try{sessionStorage.setItem(storageKey(),JSON.stringify(pending.value))}
  catch{emit('notice','浏览器无法保存恢复信息；请在当前页面核对结果，勿刷新。')}
  await send()
}
defineExpose({buy,clear})
</script>

<template>
  <section v-if="token&&pending" class="market pending-order" aria-label="未确认下单">
    <h2>有一笔下单需要核对</h2>
    <p>{{ pending.title }} · 商品 #{{ pending.productId }} · 原收货地址 #{{ pending.addressId }}</p>
    <p>核对使用原商品、原地址和原请求标识，不会替换为当前选择。请先确认结果，再提交其他下单。</p>
    <button class="primary" :disabled="busy" @click="send">{{ busy?'正在核对…':'核对下单结果' }}</button>
  </section>
</template>

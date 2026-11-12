<script setup lang="ts">
import {computed,onMounted,onUnmounted,ref} from 'vue'
type Review={id:number;author_id:number;target_id:number;rating:number;content:string;create_time:string;author_name:string}
const props=defineProps<{apiBase:string;token:string;orderId:number;memberId:number;status:string}>()
const emit=defineEmits<{close:[];updated:[]}>()
const rows=ref<Review[]>([]),rating=ref(5),content=ref(''),message=ref(''),busy=ref(false),loaded=ref(false)
const reviewed=computed(()=>rows.value.some(row=>row.author_id===props.memberId))
let disposed=false,controller:AbortController|undefined
async function request(method:'GET'|'POST'){
  if(disposed||busy.value)return
  const abort=new AbortController();controller=abort;busy.value=true;message.value=''
  const timeout=setTimeout(()=>abort.abort(),10000)
  try{
    const response=await fetch(`${props.apiBase}/orders/${props.orderId}/reviews`,{method,headers:{Authorization:`Bearer ${props.token}`,'Content-Type':'application/json'},body:method==='POST'?JSON.stringify({rating:rating.value,content:content.value.trim()}):undefined,signal:abort.signal})
    const result=await response.json();if(disposed)return
    if(!response.ok||result.code!==0)throw new Error(result.message||'评价请求失败')
    if(method==='GET'){rows.value=result.data;loaded.value=true}
    else{message.value=result.data.alreadyReviewed?'这条评价已保存，未重复提交':'评价已保存，不能覆盖或追加';emit('updated')}
    return true
  }catch(error){if(!disposed)message.value=error instanceof Error&&error.name==='AbortError'?'请求中断，请刷新核对；重复提交同一评价不会新增记录':error instanceof Error?error.message:'评价请求失败'}
  finally{clearTimeout(timeout);if(controller===abort){busy.value=false;controller=undefined}}
}
async function save(){
  if(busy.value||reviewed.value||!loaded.value)return
  if(!window.confirm('确认提交评价？每方每单仅能评价一次，保存后不能修改。'))return
  if(await request('POST')){const feedback=message.value;await request('GET');message.value=feedback}
}
function close(){emit('close')}
function keydown(event:KeyboardEvent){if(event.key==='Escape')close()}
onMounted(()=>{document.addEventListener('keydown',keydown);void request('GET')})
onUnmounted(()=>{disposed=true;controller?.abort();rows.value=[];content.value='';document.removeEventListener('keydown',keydown)})
</script>

<template>
  <div class="review-mask" @click.self="close"><section class="review-panel" role="dialog" aria-modal="true" aria-labelledby="order-review-title">
    <button type="button" @click="close">关闭评价</button><h2 id="order-review-title">订单 #{{ orderId }} · 双方评价</h2>
    <p>仅完成的交易可评价对方，每方一次；不展示收货地址或电话。</p>
    <button type="button" :disabled="busy" @click="request('GET')">刷新评价</button>
    <p v-if="busy" role="status">正在处理…</p><p v-if="message" role="status">{{ message }}</p>
    <ul><li v-for="row in rows" :key="row.id"><b>{{ row.author_id===memberId?'我的评价':'对方评价' }} · {{ row.rating }}/5分</b><p>{{ row.content||'仅评分，无文字评价' }}</p><small>{{ row.author_name }} · {{ new Date(row.create_time).toLocaleString() }}</small></li></ul>
    <p v-if="loaded&&!rows.length">暂无评价。</p><p v-if="reviewed">你已评价，不可修改。</p>
    <form v-if="loaded&&!reviewed&&status==='COMPLETED'" @submit.prevent="save"><label>交易评分<select v-model.number="rating" :disabled="busy"><option v-for="score in 5" :key="score" :value="score">{{ score }}分</option></select></label><label>评价内容<textarea v-model="content" maxlength="500" rows="4" :disabled="busy" placeholder="描述交易体验（选填，最多500字）" /></label><button type="submit" :disabled="busy">提交评价</button></form>
  </section></div>
</template>

<style scoped>
.review-mask{position:fixed;inset:0;z-index:95;background:var(--mask);display:grid;place-items:center}.review-panel{width:min(620px,94vw);box-sizing:border-box;max-height:90vh;overflow:auto;background:var(--surface);color:var(--ink);padding:24px;border-radius:var(--r-lg)}.review-panel h2{font-size:18px}.review-panel li{padding:12px 0;border-bottom:1px solid var(--line);overflow-wrap:anywhere;white-space:pre-wrap}.review-panel ul{padding-left:18px}.review-panel label{display:flex;flex-direction:column;gap:8px;margin:12px 0}.review-panel select,.review-panel textarea,.review-panel button{padding:8px}.review-panel textarea{resize:vertical}.review-panel button{margin-right:8px;cursor:pointer}.review-panel button:disabled{opacity:.5;cursor:default}.review-panel small{color:var(--text3)}
</style>

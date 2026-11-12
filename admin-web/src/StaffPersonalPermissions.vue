<script setup lang="ts">
import {computed,onUnmounted,ref,watch} from 'vue'
type Row=Record<string,unknown>
type Permission={code:string;label:string;kind:string}
type Profile={version:number;permissions:string[];allowed:string[];effective:string[];catalog:Permission[]}
const props=defineProps<{apiBase:string;token:string;rows:Row[]}>()
const selected=ref(''),profile=ref<Profile>(),grants=ref<string[]>([]),reason=ref(''),message=ref(''),busy=ref(false)
const services=computed(()=>props.rows.filter(row=>row.role==='SERVICE'&&Number(row.status)!==2))
let controller:AbortController|undefined,sequence=0
function clear(){sequence++;controller?.abort();profile.value=undefined;grants.value=[];reason.value='';message.value='';busy.value=false}
watch(()=>props.token,()=>{clear();selected.value=''})
onUnmounted(clear)
async function call(method:'GET'|'PUT',body?:unknown){
  const id=selected.value,token=props.token,requestId=++sequence,abort=new AbortController();controller?.abort();controller=abort;busy.value=true;message.value=''
  const timeout=setTimeout(()=>abort.abort(),10000)
  try{
    const response=await fetch(`${props.apiBase}/admin/staff/${id}/permissions`,{method,headers:{Authorization:`Bearer ${token}`,'Content-Type':'application/json'},body:body===undefined?undefined:JSON.stringify(body),signal:abort.signal})
    const result=await response.json()
    if(requestId!==sequence||id!==selected.value||token!==props.token)return
    if(!response.ok||result.code!==0)throw new Error(result.message||'权限操作失败')
    return result.data
  }catch(error){if(requestId===sequence)message.value=error instanceof Error&&error.name==='AbortError'?'请求中断，请重新读取核对，保存结果可能已生效':error instanceof Error?error.message:'权限操作失败'}
  finally{clearTimeout(timeout);if(requestId===sequence){busy.value=false;controller=undefined}}
}
async function load(){
  clear();if(!selected.value)return
  const result=await call('GET')
  if(result){profile.value=result;grants.value=result.permissions.filter((code:string)=>result.allowed.includes(code))}
}
watch(selected,load)
function toggle(code:string,checked:boolean){
  if(checked&&!grants.value.includes(code))grants.value.push(code)
  else if(!checked)grants.value=grants.value.filter(item=>item!==code)
  if(code==='ticket:read'&&!checked)grants.value=[]
}
async function save(){
  if(!profile.value||busy.value)return
  if(!reason.value.trim()){message.value='请填写授权变更原因';return}
  if(!window.confirm('确认保存此客服的个人权限？撤销的权限会立即生效，不需要重新登录。'))return
  const result=await call('PUT',{version:profile.value.version,permissions:grants.value,reason:reason.value.trim()})
  if(result){await load();message.value='个人权限已保存；实际能力仍受当前角色授权限制'}
}
</script>

<template>
  <section class="personal-permissions" aria-labelledby="personal-permissions-title">
    <h2 id="personal-permissions-title">客服个人权限</h2>
    <p>只能配置客服职责；个人授权与角色授权取交集。全部取消会停止业务操作，但账户仍可登录、修改密码和退出。</p>
    <label>授权客服<select v-model="selected" :disabled="busy"><option value="">请选择客服</option><option v-for="row in services" :key="String(row.id)" :value="String(row.id)">{{ row.display_name }}（{{ row.username }}）</option></select></label>
    <button :disabled="busy||!selected" @click="load">重新读取权限</button>
    <fieldset v-if="profile" :disabled="busy"><legend>权限清单（版本 {{ profile.version }}）</legend>
      <label v-for="permission in profile.catalog" :key="permission.code"><input type="checkbox" :aria-label="permission.label" :checked="grants.includes(permission.code)" :disabled="!profile.allowed.includes(permission.code)||(permission.kind==='BUTTON'&&!grants.includes('ticket:read'))" @change="toggle(permission.code,($event.target as HTMLInputElement).checked)" />{{ permission.label }}<span v-if="!profile.allowed.includes(permission.code)">（角色未授权）</span></label>
      <label class="reason">授权变更原因<textarea v-model="reason" rows="2" maxlength="500" /></label>
      <button :disabled="!reason.trim()" @click="save">保存个人权限</button>
    </fieldset>
    <p v-if="busy" role="status">正在处理…</p><p v-if="message" role="status">{{ message }}</p>
  </section>
</template>

<style scoped>
.personal-permissions{margin:0 0 20px;padding:20px;border:1px solid var(--line);border-radius:var(--r-md);background:var(--surface)}.personal-permissions h2{font-size:18px;margin:0 0 10px}.personal-permissions p{line-height:1.6;color:var(--muted)}.personal-permissions select{margin:0 10px;padding:8px;max-width:100%}.personal-permissions fieldset{margin-top:16px;padding:12px;border:1px solid var(--line)}.personal-permissions fieldset>label{display:flex;align-items:center;gap:8px;margin:10px 0}.personal-permissions .reason{flex-direction:column;align-items:flex-start}.personal-permissions textarea{width:100%;box-sizing:border-box;padding:8px}.personal-permissions button{padding:8px 12px;cursor:pointer}.personal-permissions button:disabled{cursor:default;opacity:.5}@media(max-width:600px){.personal-permissions select{display:block;margin:10px 0}.personal-permissions{padding:14px}}
</style>

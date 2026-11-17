<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
const props=defineProps<{apiBase:string;token:string}>()
const emit=defineEmits<{updated:[]}>()
type Permission={code:string;label:string;menu:string;kind:string}
type Role={role:string;version:number;permissions:string[];allowed:string[];editable:boolean}
const catalog=ref<Permission[]>([]),roles=ref<Role[]>([]),selected=ref('ADMIN'),grants=ref<string[]>([]),feedback=ref(''),busy=ref(false)
const current=computed(()=>roles.value.find(role=>role.role===selected.value))
const labels:Record<string,string>={SUPER_ADMIN:'系统总管',ADMIN:'管理员',SERVICE:'客服'}
async function call(path:string,options:RequestInit={}) {
  const token=props.token
  const response=await fetch(`${props.apiBase}/admin${path}`,{...options,headers:{Authorization:`Bearer ${token}`,'Content-Type':'application/json'},signal:AbortSignal.timeout(10000)})
  const body=await response.json()
  if(token!==props.token)throw new Error('登录已变化，请重新打开')
  if(!response.ok||body.code!==0)throw new Error(body.message||'权限操作失败')
  return body.data
}
function choose(role:string){selected.value=role;grants.value=[...(current.value?.permissions||[])];feedback.value=''}
async function load(){busy.value=true;try{const data=await call('/rbac');catalog.value=data.catalog;roles.value=data.roles;choose(selected.value)}catch(error){feedback.value=error instanceof Error?error.message:'加载失败'}finally{busy.value=false}}
function toggle(permission:Permission,checked:boolean) {
  const next=new Set(grants.value)
  if(checked){next.add(permission.code);if(permission.kind==='BUTTON'&&permission.menu){const parent=catalog.value.find(p=>p.kind==='MENU'&&p.menu===permission.menu);if(parent)next.add(parent.code)}}
  else {next.delete(permission.code);if(permission.kind==='MENU')catalog.value.filter(p=>p.menu===permission.menu).forEach(p=>next.delete(p.code))}
  grants.value=[...next]
}
async function save(){if(!current.value?.editable||busy.value)return;
  if (!window.confirm('确认保存所选角色的权限吗？变更会在该角色下次调用接口时生效。')) return
  busy.value=true;try{const data=await call(`/rbac/roles/${selected.value}`,{method:'PUT',body:JSON.stringify({version:current.value.version,permissions:grants.value})});current.value.version=data.version;current.value.permissions=[...grants.value];feedback.value='权限已保存，已有登录会话的下一次接口调用立即按新权限校验。';emit('updated')}catch(error){feedback.value=error instanceof Error?error.message:'保存失败'}finally{busy.value=false}}
onMounted(load)
</script>
<template>
<div class="permissions-page"><section class="permissions-panel"><h2>角色菜单与操作权限</h2><p>仅配置本平台三类角色。系统总管权限固定；不能突破管理员与客服的职责边界。保存会影响该角色全部账户。</p><label>配置角色<select :value="selected" :disabled="busy" @change="choose(($event.target as HTMLSelectElement).value)"><option v-for="role in roles" :key="role.role" :value="role.role">{{ labels[role.role] }}</option></select></label><button :disabled="busy" @click="load">重新加载</button><p role="status">{{ feedback }}</p><div class="permission-list"><label v-for="permission in catalog" :key="permission.code"><input type="checkbox" :data-permission="permission.code" :checked="grants.includes(permission.code)" :disabled="busy||!current?.editable||!current.allowed.includes(permission.code)" @change="toggle(permission,($event.target as HTMLInputElement).checked)" /><span>{{ permission.kind==='MENU'?'菜单':'操作' }} · {{ permission.label }}<small>{{ permission.code }}</small></span></label></div><button :disabled="busy||!current?.editable" @click="save">保存角色权限</button><p>版本 {{ current?.version ?? '—' }}。发生版本冲突时先重新加载，再确认授权。</p></section></div>
</template>
<style scoped>
.permissions-page{width:100%;min-width:0}.permissions-panel{width:100%;min-width:0;background:var(--surface);border:1px solid var(--line);border-radius:var(--r-md);padding:24px;box-sizing:border-box;color:var(--ink)}.permission-list{display:grid;grid-template-columns:repeat(auto-fit,minmax(240px,1fr));gap:12px;margin:18px 0}.permission-list label{display:flex;align-items:start;gap:8px}.permission-list small{display:block;color:var(--text3)}button,select{padding:8px;margin:4px}

.permissions-panel h2{font-size:18px;margin:0 0 14px}
.permissions-panel > p{font-size:12px;line-height:1.75;color:var(--text3)}
@media(max-width:600px){.permissions-panel{padding:18px 14px}.permissions-panel header,.permissions-panel footer{flex-wrap:wrap}}
</style>

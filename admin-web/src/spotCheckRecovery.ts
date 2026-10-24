export type PendingSpotCheck={id:string;action:'APPROVE'|'OFF_SHELF';reviewNote:string;requestId:string}
export const spotCheckStorageKey=(apiBase:string,staffId:number)=>`secondhand-pending-spot-check:${apiBase}:${staffId}`
export function readSpotCheck(apiBase:string,staffId:number):PendingSpotCheck|null {
  if(!Number.isSafeInteger(staffId)||staffId<=0)return null
  const key=spotCheckStorageKey(apiBase,staffId)
  try{
    const data=JSON.parse(sessionStorage.getItem(key)||'null')
    if(data===null)return null
    if(typeof data==='object'&&typeof data.id==='string'&&/^[1-9]\d*$/.test(data.id)&&Number.isSafeInteger(Number(data.id))&&['APPROVE','OFF_SHELF'].includes(data.action)&&typeof data.reviewNote==='string'&&data.reviewNote.trim().length>0&&data.reviewNote.length<=500&&typeof data.requestId==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(data.requestId))
      return {id:data.id,action:data.action,reviewNote:data.reviewNote,requestId:data.requestId}
    sessionStorage.removeItem(key)
  }catch{return null}
  return null
}

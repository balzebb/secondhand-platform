export type TicketChatDraft = { draft: string; outgoing?: { id: string; content: string } }
type CacheStorage = Pick<Storage, 'getItem' | 'setItem' | 'removeItem' | 'key' | 'length'>
const prefix = (apiBase: string, staffId: number) => {
  if (!Number.isSafeInteger(staffId) || staffId <= 0) throw new Error('工作人员身份尚未确认')
  return `secondhand-ticket-chat:${encodeURIComponent(apiBase)}:${staffId}:`
}
export function ticketChatStorageKey(apiBase: string, staffId: number, ticketId: number) {
  if (!Number.isSafeInteger(ticketId) || ticketId <= 0) throw new Error('工单编号无效')
  return `${prefix(apiBase, staffId)}${ticketId}`
}
function validate(value: unknown): TicketChatDraft {
  if (!value || typeof value !== 'object') throw new Error('消息缓存无效')
  const data = value as Record<string, unknown>
  if (typeof data.draft !== 'string' || !data.draft.trim() || data.draft.length > 1000) throw new Error('消息草稿缓存无效')
  if (data.outgoing !== undefined) {
    const outgoing = data.outgoing as Record<string, unknown>
    if (!outgoing || typeof outgoing !== 'object' || typeof outgoing.id !== 'string'
      || !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(outgoing.id)
      || typeof outgoing.content !== 'string' || outgoing.content !== data.draft.trim()) throw new Error('未确认请求缓存无效')
    return { draft: data.draft, outgoing: { id: outgoing.id, content: outgoing.content } }
  }
  return { draft: data.draft }
}
export function readTicketChatDraft(apiBase: string, staffId: number, ticketId: number, storage: CacheStorage = sessionStorage) {
  const saved = storage.getItem(ticketChatStorageKey(apiBase, staffId, ticketId))
  if (saved === null) return undefined
  const record = JSON.parse(saved)
  if (record?.version !== 1) throw new Error('消息缓存版本无效')
  return validate(record.data)
}
export function saveTicketChatDraft(apiBase: string, staffId: number, ticketId: number, data: TicketChatDraft, storage: CacheStorage = sessionStorage) {
  const key = ticketChatStorageKey(apiBase, staffId, ticketId)
  if (!data.draft.trim()) { storage.removeItem(key); return }
  const encoded = JSON.stringify({ version: 1, data: validate(data) })
  storage.setItem(key, encoded)
  if (storage.getItem(key) !== encoded) throw new Error('消息缓存未保存')
}
export function clearTicketChatDrafts(apiBase: string, staffId: number, storage: CacheStorage = sessionStorage) {
  const scope = prefix(apiBase, staffId), keys: string[] = []
  for (let i = 0; i < storage.length; i++) { const key = storage.key(i); if (key?.startsWith(scope)) keys.push(key) }
  for (const key of keys) storage.removeItem(key)
}

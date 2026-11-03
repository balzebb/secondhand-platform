export type StatusTone = 'neutral' | 'success' | 'warning' | 'danger' | 'info'
export type StatusMeta = { label: string; tone: StatusTone }

const STATUS: Record<string, StatusMeta> = {
  PENDING_PAYMENT: { label: '待付款', tone: 'warning' },
  PAID: { label: '已付款', tone: 'info' },
  SHIPPED: { label: '已发货', tone: 'info' },
  COMPLETED: { label: '已成交', tone: 'success' },
  CANCELED: { label: '已取消', tone: 'neutral' },
  REFUNDING: { label: '退款中', tone: 'warning' },
  DISPUTED: { label: '争议处理中', tone: 'danger' },
  REFUNDED: { label: '已退款', tone: 'success' },
  PENDING_SELLER: { label: '等待卖家响应', tone: 'warning' },
  UNDER_SERVICE_REVIEW: { label: '客服处理中', tone: 'info' },
  PENDING_ADMIN_DECISION: { label: '等待管理员终审', tone: 'warning' },
  APPROVED: { label: '已批准', tone: 'success' },
  REJECTED: { label: '已拒绝', tone: 'danger' },
  WAITING: { label: '待受理', tone: 'warning' },
  PROCESSING: { label: '处理中', tone: 'info' },
  ESCALATED: { label: '已上报', tone: 'warning' },
  RESOLVED: { label: '已解决', tone: 'success' },
  CLOSED: { label: '已关闭', tone: 'neutral' },
  SUBMITTED: { label: '待复核', tone: 'warning' },
  REVIEWING: { label: '复核中', tone: 'info' },
  PENDING: { label: '待终审', tone: 'warning' },
  ON_SALE: { label: '在售中', tone: 'success' },
  LOCKED: { label: '交易锁定', tone: 'warning' },
  OFF_SHELF: { label: '已下架', tone: 'danger' },
  SOLD: { label: '已售出', tone: 'neutral' },
}

export function statusMeta(status: string): StatusMeta {
  return STATUS[status] ?? { label: status || '未知状态', tone: 'neutral' }
}

export function statusLabel(status: string) {
  return statusMeta(status).label
}

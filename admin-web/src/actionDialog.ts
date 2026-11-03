export type DialogField = {
  key: string
  label: string
  type?: 'text' | 'textarea' | 'password' | 'select' | 'number'
  required?: boolean
  placeholder?: string
  defaultValue?: string
  options?: { value: string; label: string }[]
  maxlength?: number
  rows?: number
  help?: string
}

export type AdminAction = {
  title: string
  description?: string
  fields?: DialogField[]
  lines?: string[]
  confirmText?: string
  danger?: boolean
  onConfirm?: (values: Record<string, string>) => Promise<void>
}

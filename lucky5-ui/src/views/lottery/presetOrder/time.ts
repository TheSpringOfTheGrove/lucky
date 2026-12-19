export const formatPresetCreatedAt = (value: unknown): string => {
  const text = String(value ?? '').trim()
  if (!text) return ''
  return text.replace(/^(\d{4}-\d{2}-\d{2})[ T](\d{2}:\d{2}:\d{2})(?:\.\d+)?$/, '$1T$2')
}

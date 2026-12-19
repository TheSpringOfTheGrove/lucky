export const splitOrderCreatedAt = (value: unknown): { date: string; time: string } => {
  const text = String(value ?? '').trim()
  const match = text.match(/^(\d{4}-\d{2}-\d{2})[ T](\d{2}:\d{2}:\d{2})(?:\.\d+)?$/)
  return match ? { date: match[1], time: match[2] } : { date: text, time: '' }
}

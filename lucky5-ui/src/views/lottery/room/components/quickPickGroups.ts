const amountValue = String.raw`(?:\d+(?:\.\d+)?|\.\d+)`
const explicitPrice = new RegExp(`(?:各|=|/|[:：])(${amountValue})$`)
const basicPrice = new RegExp(`^([大小单双龙虎和])(${amountValue})$`)
const commandPrice = new RegExp(`.+(?:各|=|/)${amountValue}$`, 's')
const slashCommand = new RegExp(`^\\d{1,4}/${amountValue}$`)
const pricedFixedBatch = new RegExp(
  `^\\d{4}各${amountValue}(?:[.、/,，@；;\\s]+\\d{4}各${amountValue})+$`
)
const batchAmountStart = String.raw`(?:(?:各|=)|(?:倒[一二三四]定|[二三四]定倒)/)(?:\d|\.\d)`
const batchPrice = new RegExp(
  String.raw`(?:(?:各|=)|(?:倒[一二三四]定|[二三四]定倒)/)(?:\d+?(?:\.\d{1,2}?)?|\.\d{1,2}?)(?=$|[，,、；;/@\s]+|(?=[^，,、；;./@\s].*?${batchAmountStart}))`,
  'g'
)
export function splitQuickPickText(text: string): string[] {
  text = text.trim().replace(/[，,、；;\s]+$/, '')
  const lines = text.split(/[\r\n]+/).map((line) => line.trim())
  const last = lines
    .at(-1)
    ?.match(new RegExp(`^(\\d+)(上奖四(?:字)?定|倒)((?:各|=)${amountValue})$`))
  if (last && lines.length > 1 && lines.slice(0, -1).every((line) => /^\d+$/.test(line))) {
    return [...lines.slice(0, -1), last[1]].map((digits) => digits + last[2] + last[3])
  }

  const separated = text
    .split(/[，,、；;\r\n]+/)
    .map((part) => part.trim())
    .filter(Boolean)
  if (separated.length > 1 && separated.every((part) => commandPrice.test(part))) {
    return separated.flatMap(splitQuickPickText)
  }
  const spaced = text.split(/\s+/)
  if (spaced.length > 1 && spaced.every((part) => slashCommand.test(part))) return spaced
  const basic = [...text.matchAll(new RegExp(`([大小单双龙虎和])${amountValue}`, 'g'))]
  if (basic.length > 1 && basic.map((match) => match[0]).join('') === text.replace(/\s/g, '')) {
    return basic.map((match) => match[0])
  }

  const parts: string[] = []
  // Dots and slashes are separators only in the fixed-pattern batch syntax.
  const fixedPattern = text.includes('*') || pricedFixedBatch.test(text)
  const leadingSeparator = fixedPattern ? /^[，,、；;./@\s]+/ : /^[，,、；;\s]+/
  const trailingSeparator = fixedPattern ? /^[，,、；;./@\s]*$/ : /^[，,、；;\s]*$/
  let start = 0
  for (const match of text.matchAll(batchPrice)) {
    const end = match.index + match[0].length
    parts.push(text.slice(start, end).replace(leadingSeparator, ''))
    start = end
  }
  if (parts.length > 1 && trailingSeparator.test(text.slice(start))) return parts
  return [text]
}

export function quickPickTextAmount(text: string) {
  return explicitPrice.exec(text)?.[1] ?? basicPrice.exec(text)?.[2] ?? ''
}

/** Normalize the displayed quota without rounding. */
export const quotaInputValue = (value: unknown) => String(Number(value) || 0)

/** Keep the existing numeric API payload separate from input display text. */
export const chimaConfigPayload = (form: Record<string, unknown>) =>
  Object.fromEntries(Object.entries(form).map(([key, value]) => [key, Number(value) || 0]))

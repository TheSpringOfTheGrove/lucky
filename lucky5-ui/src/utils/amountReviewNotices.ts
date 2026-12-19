export type AmountReviewNoticeType = '上分' | '下分'

export interface AmountReviewNotice {
  id: string
  type: AmountReviewNoticeType
  createdAt?: string
}

export const unseenAmountReviewNotices = (
  notices: AmountReviewNotice[],
  seenIds: ReadonlySet<string>
) => notices.filter((notice) => notice.id && !seenIds.has(notice.id))

export const amountReviewNoticeTypes = (notices: AmountReviewNotice[]) => {
  const types = new Set<AmountReviewNoticeType>()
  notices.forEach((notice) => {
    if (notice.type === '上分' || notice.type === '下分') types.add(notice.type)
  })
  return [...types]
}

export const recentSeenAmountReviewIds = (ids: Iterable<string>, limit = 300) =>
  [...new Set(ids)].filter(Boolean).slice(-limit)

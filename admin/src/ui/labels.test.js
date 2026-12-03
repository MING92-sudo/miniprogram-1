import { describe, expect, it } from 'vitest'
import { contractStatusLabel, contractStatusTone } from './labels'

describe('contract lifecycle labels', () => {
  it('maps contract statuses to Chinese labels', () => {
    expect(contractStatusLabel('ACTIVE')).toBe('生效中')
    expect(contractStatusLabel('EXPIRED')).toBe('已到期')
    expect(contractStatusLabel('TERMINATED')).toBe('已终止')
  })

  it('maps contract statuses to tag tones', () => {
    expect(contractStatusTone('ACTIVE')).toBe('ok')
    expect(contractStatusTone('EXPIRED')).toBe('dim')
    expect(contractStatusTone('TERMINATED')).toBe('signal')
  })
})

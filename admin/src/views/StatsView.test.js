import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { setActivePinia, createPinia } from 'pinia'
import { createRouter, createWebHashHistory } from 'vue-router'

vi.mock('../api/client', () => ({
  default: {
    get: vi.fn(),
    post: vi.fn(() => Promise.resolve({}))
  },
  onUnauthorized: vi.fn(),
  idempotencyKey: () => 'idem-test',
  API_BASE: '/api',
  resolveEnvelope: (b) => b,
  isAuthError: () => false
}))

import http from '../api/client'
import StatsView from './StatsView.vue'

const router = createRouter({
  history: createWebHashHistory(),
  routes: [{ path: '/', component: { template: '<div/>' } }]
})

function metric(w, label) {
  return w.findAll('.kpi').find((k) => k.find('.kpi-k').text().includes(label))
}

const FULL_STATS = {
  elevators: 12,
  passRate: 92.5,
  dualSignRate: 88,
  pendingReview: 3,
  slaRate: 95,
  expiringContracts: 2,
  statsWindowDays: 90
}

describe('StatsView 后端真实聚合', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    router.push('/')
    http.get.mockReset()
    http.get.mockImplementation((url) => {
      if (url === '/stats') return Promise.resolve(FULL_STATS)
      if (url === '/admin/records') return Promise.resolve({ list: [], total: 30, page: 1, size: 20 })
      return Promise.resolve([])
    })
  })

  it('shows backend aggregate values instead of placeholders', async () => {
    const w = mount(StatsView, { global: { plugins: [router] } })
    await flushPromises()

    expect(metric(w, '一次合格率').find('.kpi-n').text()).toBe('92.5%')
    expect(metric(w, '双签完整率').find('.kpi-n').text()).toBe('88%')
    expect(metric(w, '待复核积压').find('.kpi-n').text()).toBe('3单')
    expect(metric(w, 'SLA 达成率').find('.kpi-n').text()).toBe('95%')
    expect(metric(w, '合同临期数').find('.kpi-n').text()).toBe('2份')
    expect(w.text()).not.toContain('待聚合接口')
    w.unmount()
  })

  it('shows 暂无数据 when aggregate value is null', async () => {
    http.get.mockImplementation((url) => {
      if (url === '/stats') return Promise.resolve({ elevators: 0, passRate: null, slaRate: null })
      if (url === '/admin/records') return Promise.resolve({ list: [], total: 0, page: 1, size: 20 })
      return Promise.resolve([])
    })
    const w = mount(StatsView, { global: { plugins: [router] } })
    await flushPromises()

    expect(metric(w, '一次合格率').find('.kpi-n').text()).toBe('—')
    expect(metric(w, '一次合格率').text()).toContain('暂无数据')
    expect(metric(w, 'SLA 达成率').find('.kpi-n').text()).toBe('—')
    expect(w.text()).not.toContain('待聚合接口')
    w.unmount()
  })
})

import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { setActivePinia, createPinia } from 'pinia'
import { createRouter, createWebHashHistory } from 'vue-router'

vi.mock('../api/ledger', () => ({
  listContractsLedger: vi.fn(),
  getContract: vi.fn(),
  createContract: vi.fn(),
  getBillingSummary: vi.fn(),
  getBillingLedger: vi.fn(),
  generateBillingPlan: vi.fn(),
  addReceipt: vi.fn(),
  voidReceipt: vi.fn()
}))

import * as api from '../api/ledger'
import ContractBillingView from './ContractBillingView.vue'

const router = createRouter({
  history: createWebHashHistory(),
  routes: [{ path: '/', component: { template: '<div/>' } }]
})

describe('ContractBillingView 老板报表', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    router.push('/')
    api.getBillingSummary.mockReset()
    api.listContractsLedger.mockReset()
    api.getBillingLedger.mockReset()
    api.getBillingSummary.mockResolvedValue({
      receivable: 1000, received: 300, owed: 700, overdue: 700,
      overduePlans: [{
        planId: 'bp_1', contractId: 'ct_1', contractNo: 'HT-1', periodNo: 1,
        dueDate: '2026-01-01', amount: 700, applied: 0, unpaid: 700
      }],
      paidPlans: [],
      groups: [{ projectId: 'pj_1', projectName: '世纪大厦', receivable: 1000, received: 300, owed: 700 }]
    })
    api.listContractsLedger.mockResolvedValue([{ id: 'ct_1', contractNo: 'HT-1', projectId: 'pj_1' }])
    api.getBillingLedger.mockResolvedValue({ plans: [], receipts: [], receivable: 1000, received: 300, unapplied: 0 })
  })

  it('展示资金总览、欠费分层与项目收费状态', async () => {
    const w = mount(ContractBillingView, {
      global: {
        plugins: [router],
        stubs: { ViewHead: true, PageMeta: true, PermButton: true, Modal: true, Form: true, FormField: true, RuleNote: true }
      }
    })
    await flushPromises()

    expect(w.find('.kpi-grid').exists()).toBe(true)
    const kpis = w.findAll('.kpi')
    expect(kpis.length).toBe(5)
    for (const k of kpis) {
      expect(k.find('.kpi-k').exists()).toBe(true)
      expect(k.find('.kpi-x').exists()).toBe(true)
    }
    expect(w.findAll('.kpi.k-ok').length).toBe(1)
    expect(w.findAll('.kpi.k-sig').length).toBe(2)
    expect(w.find('select[data-cycle="plan-cycle"]').element.value).toBe('YEAR')
    expect(w.text()).toContain('欠费排行榜')
    expect(w.find('.tier-red').exists()).toBe(true)
    expect(w.text()).toContain('世纪大厦')
    expect(w.text()).toContain('逾期')
    expect(w.findAll('table.tbl').length).toBe(4)
    expect(w.find('.tbl-toolbar select[data-cycle="plan-cycle"]').exists()).toBe(true)
    expect(w.findAll('.tag-sig').length).toBe(0)
    expect(w.find('.tag.tag-signal').exists()).toBe(true)
    w.unmount()
  })

  it('空数据时表格渲染空态', async () => {
    api.getBillingSummary.mockResolvedValue({ overduePlans: [], groups: [] })
    api.listContractsLedger.mockResolvedValue([])
    api.getBillingLedger.mockResolvedValue(null)
    const w = mount(ContractBillingView, {
      global: {
        plugins: [router],
        stubs: { ViewHead: true, PageMeta: true, PermButton: true, Modal: true, Form: true, FormField: true, RuleNote: true }
      }
    })
    await flushPromises()

    expect(w.findAll('table.tbl').length).toBe(2)
    expect(w.findAll('.empty').length).toBeGreaterThanOrEqual(2)
    w.unmount()
  })

  it('金额脱敏时使用后端派生状态', async () => {
    api.getBillingSummary.mockResolvedValue({
      receivable: null, received: null, owed: null, overdue: null,
      overduePlans: [], paidPlans: [],
      groups: [{
        projectId: 'pj_1', projectName: '世纪大厦',
        receivable: null, received: null, owed: null,
        receivableMasked: true, receivedMasked: true, owedMasked: true,
        status: 'OVERDUE', statusText: '逾期'
      }]
    })
    const w = mount(ContractBillingView, {
      global: {
        plugins: [router],
        stubs: { ViewHead: true, PageMeta: true, PermButton: true, Modal: true, Form: true, FormField: true, RuleNote: true }
      }
    })
    await flushPromises()

    expect(w.text()).toContain('世纪大厦')
    expect(w.text()).toContain('逾期')
    expect(w.text()).not.toContain('未收')
    w.unmount()
  })
})

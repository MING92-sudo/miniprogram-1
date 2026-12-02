const admin = require('../../services/admin')
const { uuid } = require('../../../utils/util')
const { definePage } = require('../../../utils/guard')
const { ROUTES } = require('../../../config/routes')
const nav = require('../../../utils/nav')

function money(n, text) {
  if (n == null || n === '') return text || '—'
  return '¥ ' + Number(n).toLocaleString('en-US', { minimumFractionDigits: 2 })
}
function days(value) {
  if (!value) return 0
  return Math.max(0, Math.floor((Date.now() - new Date(String(value).replace(' ', 'T')).getTime()) / 86400000))
}
function tierClass(d) { return d > 90 ? 'tier-red' : d >= 31 ? 'tier-amber' : '' }

definePage(ROUTES['/pkg-admin/pages/billing/index'], {
  data: { loading: true, error: '', tab: 'overdue', summary: {}, overdue: [], paid: [] },
  onShow() { this.load() },
  onBack() { nav.back() },
  switchTab(e) { this.setData({ tab: e.currentTarget.dataset.tab }) },
  load() {
    this.setData({ loading: true, error: '' })
    admin.getBillingSummary().then((s) => {
      const last = (s && s.lastReminders) || {}
      const overdue = ((s && s.overduePlans) || []).map((p) => {
        const d = days(p.dueDate)
        const lastRow = last[p.contractId]
        const lastAt = lastRow && lastRow.source !== 'SCHEDULER' ? lastRow.lastRemindAt : ''
        return Object.assign({}, p, {
          days: d, tierClass: tierClass(d),
          unpaidText: money(p.unpaid, p.unpaidText),
          remindDisabled: !!lastAt && days(lastAt) < 30,
          lastRemindAt: lastAt || ''
        })
      }).sort((a, b) => b.unpaid - a.unpaid)
      const paid = ((s && s.paidPlans) || []).map((p) => Object.assign({}, p, {
        amountText: money(p.amount, p.amountText)
      }))
      this.setData({
        loading: false,
        summary: {
          owed: money(s.owed, s.owedText), overdue: money(s.overdue, s.overdueText),
          received: money(s.received, s.receivedText), receivable: money(s.receivable, s.receivableText)
        },
        overdue: overdue,
        paid: paid
      })
    }).catch((e) => this.setData({ loading: false, error: (e && e.message) || '加载失败' }))
  },
  onRemind(e) {
    const contractId = e.currentTarget.dataset.id
    if (!contractId) return
    wx.showModal({
      title: '提醒客户缴费',
      content: '确认向使用单位管理员发送站内消息？',
      success: (res) => {
        if (!res.confirm) return
        admin.remindContract(contractId, {}, uuid()).then(() => {
          wx.showToast({ title: '已发送催缴提醒', icon: 'success' })
          this.load()
        }).catch((err) => wx.showToast({ title: (err && err.message) || '催缴失败', icon: 'none' }))
      }
    })
  },
  onRetry() { this.load() }
})

// ③批量签字模式（勾选多条 → 批量签署页，同一签名一次确认，≤20 条）。
const unit = require('../../../services/unit')
const { definePage } = require('../../../utils/guard')
const { ROUTES } = require('../../../config/routes')
const { isCustomerPrincipal } = require('../../../utils/auth')
const { parseTime } = require('../../../utils/util')
const nav = require('../../../utils/nav')

const BATCH_LIMIT = 20

function decorate(r) {
  const out = Object.assign({}, r)
  out.overdue = !!r.overdue
  out.deadlineLabel = ''
  out.deadlineClass = ''
  if (r.signDeadline) {
    const ms = parseTime(r.signDeadline) - Date.now()
    if (r.overdue || ms <= 0) {
      out.overdue = true
      out.deadlineLabel = '已超期'
      out.deadlineClass = 'sig'
    } else if (ms < 24 * 3600000) {
      out.deadlineLabel = '剩 ' + Math.max(1, Math.floor(ms / 3600000)) + ' 小时'
      out.deadlineClass = 'amber'
    } else {
      out.deadlineLabel = '剩 ' + Math.floor(ms / 86400000) + ' 天'
      out.deadlineClass = 'dim'
    }
  }
  return out
}

// 紧迫度排序：超期在前，其余按截止时间近远；无截止的排最后
function urgency(a, b) {
  if (!!a.overdue !== !!b.overdue) return a.overdue ? -1 : 1
  const ta = a.signDeadline ? parseTime(a.signDeadline) : Infinity
  const tb = b.signDeadline ? parseTime(b.signDeadline) : Infinity
  return ta - tb
}

definePage(ROUTES['/pkg-client/pages/todo/index'], {
  data: {
    records: [], projectGroups: [], faults: [], loading: true, error: '', showFaults: false,
    messages: [], batchMode: false, selected: {}, selectedCount: 0, batchLimit: BATCH_LIMIT,
    showSubscribe: false,
    subscribe: { enabled: false, templateId: '', subscribed: false, remaining: 0 }
  },
  onShow() { this.load() },
  onBack() { nav.back() },
  load() {
    const customer = isCustomerPrincipal()
    this.setData({
      loading: true, error: '', showFaults: !customer, showSubscribe: customer,
      batchMode: false, selected: {}, selectedCount: 0
    })
    Promise.all([
      unit.getUnitPendingSigns().catch(() => []),
      customer ? Promise.resolve([]) : unit.getUnitFaults().catch(() => []),
      unit.getUnitMessages().catch(() => []),
      customer ? unit.getSubscribeSetting().catch(() => null) : Promise.resolve(null)
    ]).then(([records, faults, messages, subscribe]) => {
      const list = (records || []).map(decorate).sort(urgency)
      const groupMap = Object.create(null)
      const projectGroups = []
      list.forEach((r) => {
        const key = r.projectName || '未分类项目'
        let g = groupMap[key]
        if (!g) {
          g = { key: key, name: key, records: [], ids: [] }
          groupMap[key] = g
          projectGroups.push(g)
        }
        g.records.push(r)
        g.ids.push(r.id)
      })
      this.setData({
        records: list,
        projectGroups: projectGroups,
        faults: (faults || []).filter((f) => f.status === 'PENDING_CONFIRM'),
        messages: (messages || []).filter((m) => !m.readFlag).slice(0, 3),
        subscribe: subscribe || { enabled: false, templateId: '', subscribed: false, remaining: 0 },
        loading: false
      })
    }).catch((e) => this.setData({ loading: false, error: (e && e.message) || '加载失败' }))
  },
  onRetry() { this.load() },
  // 一次性订阅：每次允许只累加一次发送额度，可重复点击
  onSubscribeTap() {
    const subscribe = this.data.subscribe || {}
    if (!subscribe.enabled || !subscribe.templateId) {
      return wx.showToast({ title: '订阅消息未配置', icon: 'none' })
    }
    wx.requestSubscribeMessage({
      tmplIds: [subscribe.templateId],
      success: (res) => {
        const raw = res[subscribe.templateId]
        // filter 表示模板被微信过滤，按拒绝处理，不清空已有额度
        const result = raw === 'accept' ? 'accept' : (raw === 'reject' || raw === 'filter') ? 'reject' : 'ban'
        unit.reportSubscribeAuthorization(result).then((data) => {
          this.setData({ subscribe: Object.assign({}, subscribe, data) })
          wx.showToast({ title: data.subscribed ? '已开启缴费提醒' : '未开启', icon: 'none' })
        }).catch((e) => wx.showToast({ title: (e && e.message) || '操作失败', icon: 'none' }))
      },
      fail: () => wx.showToast({ title: '授权未完成', icon: 'none' })
    })
  },
  // 签字提醒标读（「知道了」）：先本地移除再通知后端，失败不打扰（下次 onShow 会拉回）
  dismissMessage(e) {
    const id = e.currentTarget.dataset.id
    this.setData({ messages: this.data.messages.filter((m) => m.id !== id) })
    unit.readUnitMessage(id).catch(() => {})
  },
  toggleBatch() {
    const on = !this.data.batchMode
    this.setData({ batchMode: on, selected: {}, selectedCount: 0 })
  },
  toggleSelect(e) {
    const id = e.currentTarget.dataset.id
    const selected = Object.assign({}, this.data.selected)
    if (selected[id]) {
      delete selected[id]
    } else {
      if (Object.keys(selected).length >= BATCH_LIMIT) {
        return wx.showToast({ title: '单次最多批量签署 ' + BATCH_LIMIT + ' 条', icon: 'none' })
      }
      selected[id] = true
    }
    this.setData({ selected, selectedCount: Object.keys(selected).length })
  },
  goBatchSign() {
    const ids = Object.keys(this.data.selected)
    if (!ids.length) return wx.showToast({ title: '请先勾选要签署的记录', icon: 'none' })
    nav.open('/pkg-client/pages/sign/index?mode=batch&ids=' + ids.join(','))
  },
  signProject(e) {
    const key = e.currentTarget.dataset.key
    const group = (this.data.projectGroups || []).find((g) => g.key === key)
    if (!group || !group.ids.length) return
    if (group.ids.length > this.data.batchLimit) {
      return wx.showToast({
        title: '本项目待签 ' + group.ids.length + ' 条，超过单次 ' + this.data.batchLimit + ' 条，请分批勾选',
        icon: 'none'
      })
    }
    nav.open('/pkg-client/pages/sign/index?mode=batch&ids=' + group.ids.join(','))
  },
  // 记录卡点击：WXML 事件绑定为静态字符串，按模式在 JS 内分支（批量=勾选，否则=去签字）
  onRecordTap(e) {
    if (this.data.batchMode) return this.toggleSelect(e)
    this.goSign(e)
  },
  goSign(e) {
    const r = e.currentTarget.dataset.item
    nav.open('/pkg-client/pages/sign/index?taskId=' + r.id + '&token=' + (r.shareToken || ''))
  },
  goFault(e) { nav.open('/pages/order/detail/index?id=' + e.currentTarget.dataset.id) }
})

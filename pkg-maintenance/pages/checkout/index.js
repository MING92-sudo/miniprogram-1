// 签退自检：自检项确认 + 签名 + 提交
const { definePage } = require('../../../utils/guard')
const { ROUTES } = require('../../../config/routes')
// 提交后触发记录生成与监管平台上报（后端）
const { getOrderDetail, getChecklist, checkout } = require('../../../services/order')
const { formatDuration, parseTime, uuid } = require('../../../utils/util')
const { TOAST_TEXT, REPORT_UNKNOWN_HINT, REPORT_STUCK_STATUSES } = require('../../../constants/index')
const config = require('../../../config/index')
const offline = require('../../../utils/offline')

definePage(ROUTES['/pkg-maintenance/pages/checkout/index'], {
  data: {
    orderId: '',
    elevatorName: '',
    checkinTime: '',
    minMinutes: config.minWorkDurationMinutes, // 作业时长下限（分钟，测试可经 config 调小）
    elapsedText: '-:--:--', // 已作业时长（24小时制 HH:mm:ss）
    durationOk: false,
    remainMinutes: 0,
    selfChecks: [
      { key: 'tools', label: '工具已清点带离井道', checked: false },
      { key: 'site', label: '现场已清理干净', checked: false },
      { key: 'power', label: '电梯电源已恢复', checked: false },
      { key: 'run', label: '电梯试运行正常', checked: false }
    ],
    hasAssistant: false, // 工单配有配合人员（维保记录上报需两名维保人员，D8）
    pooled: false, // 池化新单：签退前必须已选配合人
    checkDone: 0,
    checkTotal: 0,
    naCount: 0,
    keyIssues: [], // 关键项执行/异常但未拍照（TSG 注A-2，签退拦截）
    safety: [
      { key: 'warning', label: '警示标志', checked: false },
      { key: 'barrier', label: '现场围拦', checked: false },
      { key: 'powerOff', label: '断电挂牌（如需要）', checked: false },
      { key: 'twoPerson', label: '双人作业', checked: false }
    ],
    todoDesc: '', // 待办事项（V20 采集；空=无待办）
    checkBlocked: true, // 检查项未全部填写时灰置提交（docs/03 §5.7）
    rework: false,
    reworkAttemptKey: '',
    submitting: false
  },

  onLoad(query) {
    this.setData({ orderId: query.orderId || '' })
  },

  onShow() {
    if (!this.data.orderId) return
    this.fetchOrder()
    this.refreshCheckState()
  },

  async refreshCheckState() {
    try {
      const cl = await getChecklist(this.data.orderId)
      const items = cl.items || []
      const mustRun = items.filter((i) => !i.notInThisRun)
      const done = mustRun.filter((i) => i.result).length
      const keyIssues = mustRun
        .filter((i) => i.photoRequired && i.result && i.result !== 'NA'
          && !(i.photoFileIds || []).length && !(i.photos || []).length)
        .map((i) => i.name)
      this.setData({
        checkDone: done,
        checkTotal: mustRun.length,
        naCount: items.length - mustRun.length,
        keyIssues,
        checkBlocked: done < mustRun.length || keyIssues.length > 0
      })
    } catch (e) {
      // 预检失败不永久禁用提交，交服务端 1003/422 校验兜底
      this.setData({ checkBlocked: false })
    }
  },

  onUnload() {
    this.stopTicker()
  },

  async fetchOrder() {
    const apply = (order) => {
      this._serverNow = order.serverNow || this._serverNow || ''
      this._fetchDeviceTime = Date.now()
      this.setData({
        elevatorName: (order.elevator && order.elevator.elevatorName) || order.elevatorName || '',
        checkinTime: order.checkinTime || '',
        hasAssistant: !!(order.assistantName && order.assistantName !== '无'),
        pooled: !!(order.regionId || order.duoRequired || order.claimedViaPool),
        rework: !!order.originalRecordId
      })
      this.startTicker()
    }
    try {
      const order = await getOrderDetail(this.data.orderId)
      offline.cacheOrderSnapshot(order)
      apply(order)
    } catch (e) {
      // 离线：用本地缓存的工单详情恢复签到时间/配合人，签退仍可入队
      const cached = offline.getCachedOrder(this.data.orderId)
      if (cached && cached.snapshot) apply(cached.snapshot)
    }
  },

  // 时长实时刷新（每 30 秒）
  startTicker() {
    this.stopTicker()
    this.updateElapsed()
    this._ticker = setInterval(() => this.updateElapsed(), 30 * 1000)
  },

  stopTicker() {
    if (this._ticker) {
      clearInterval(this._ticker)
      this._ticker = null
    }
  },

  updateElapsed() {
    if (!this.data.checkinTime) return
    // 服务端时钟校正：serverNow + 设备经过时间，避免设备时钟漂移误判作业时长
    const serverNowMs = this._serverNow ? parseTime(this._serverNow) : 0
    const now = serverNowMs
      ? serverNowMs + (Date.now() - (this._fetchDeviceTime || Date.now()))
      : Date.now()
    const elapsed = now - parseTime(this.data.checkinTime)
    const minMs = config.minWorkDurationMinutes * 60000
    const ok = elapsed >= minMs
    this.setData({
      elapsedText: formatDuration(elapsed),
      durationOk: ok,
      remainMinutes: ok ? 0 : Math.ceil((minMs - elapsed) / 60000)
    })
  },

  onCheckToggle(e) {
    const key = e.currentTarget.dataset.key
    this.setData({
      selfChecks: this.data.selfChecks.map((c) =>
        c.key === key ? Object.assign({}, c, { checked: !c.checked }) : c
      )
    })
  },

  // 安全防护确认勾选
  onSafetyToggle(e) {
    const key = e.currentTarget.dataset.key
    this.setData({
      safety: this.data.safety.map((c) =>
        c.key === key ? Object.assign({}, c, { checked: !c.checked }) : c
      )
    })
  },

  onTodoInput(e) {
    this.setData({ todoDesc: e.detail.value })
  },

  async onSubmit() {
    if (this._leaving) return
    const allChecked = this.data.selfChecks.every((c) => c.checked)
    if (!allChecked) return wx.showToast({ title: '请完成全部自检项', icon: 'none' })
    // 签字随账号自动套用（后端缺档案 422 双保险）；配合人签到由指定时自动登记
    if (this.data.pooled && !this.data.hasAssistant) {
      return wx.showToast({ title: TOAST_TEXT.PARTNER_REQUIRED, icon: 'none' })
    }
    // 时长下限前端校验（后端 422 双保险）
    if (!this.data.durationOk) {
      return wx.showToast({
        title: `作业时长不足 ${this.data.minMinutes} 分钟，还需约 ${this.data.remainMinutes} 分钟`,
        icon: 'none'
      })
    }
    this.setData({ submitting: true })
    const payload = {
      safetyConfirm: this.data.safety.reduce((m, c) => Object.assign(m, { [c.key]: c.checked }), {}),
      todoDesc: this.data.todoDesc
    }
    if (this.data.rework && !this.data.reworkAttemptKey) {
      this.setData({ reworkAttemptKey: 'co_' + this.data.orderId + '_rework_' + uuid() })
    }
    const idem = this.data.rework ? this.data.reworkAttemptKey : 'co_' + this.data.orderId
    try {
      // 响应：{ duration, originalRecordId, reportStatus, recordId, shareToken }
      const resp = await checkout(this.data.orderId, payload, { idempotencyKey: idem })
      // 签退成功 → 打开记录单，由主维保复制 H5 签署链接发送给使用单位安全管理员
      const toRecord = () => {
        wx.redirectTo({ url: `/pkg-maintenance/pages/record-detail/index?recordId=${resp.recordId}` })
      }
      this._leaving = true
      if (REPORT_STUCK_STATUSES.indexOf(resp.reportStatus) > -1) {
        wx.showModal({
          title: '签退成功', content: REPORT_UNKNOWN_HINT, showCancel: false, confirmText: '知道了',
          success: () => toRecord()
        })
      } else {
        wx.showToast({ title: '签退成功', icon: 'success' })
        setTimeout(toRecord, 800)
      }
    } catch (e) {
      if (e && e.code === -1) {
        const queued = offline.enqueue({
          url: `/work-orders/${this.data.orderId}/checkout`,
          method: 'POST',
          data: payload,
          idempotencyKey: idem,
          desc: '签退提交'
        })
        if (!queued || !queued.ok) {
          wx.showToast({ title: (queued && queued.error) || '离线任务保存失败，请保持页面后重试', icon: 'none' })
          this.setData({ submitting: false })
          return
        }
        wx.showToast({ title: '网络异常，签退已存入离线补传', icon: 'none' })
        this._leaving = true
        setTimeout(() => {
          wx.reLaunch({ url: '/pages/maint/home/index' })
        }, 1200)
      } else {
        const msg = (e && e.message) || '签退失败'
        if (msg.length > 24) {
          wx.showModal({ title: '无法签退', content: msg, showCancel: false, confirmText: '知道了' })
        } else {
          wx.showToast({ title: msg, icon: 'none' })
        }
      }
    }
    this.setData({ submitting: false })
  }
})

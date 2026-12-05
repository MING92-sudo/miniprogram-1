// 签到流程：定位（实时距离三态）→ 水印自拍 → 提交区域抢单池：主维保首次签到未认领工单即原子认领；
// 配合人员不签到：主维保在作业页指定配合人后由后端自动登记签到留痕。
const { definePage } = require('../../../utils/guard')
const { ROUTES } = require('../../../config/routes')
// 错误码约定：1001 定位超阈、1003 状态类拦截；
const { checkin, getOrderDetail } = require('../../../services/order')
const { uploadImage } = require('../../../services/upload')
const { reverseGeocode } = require('../../services/location')
const { getAccountId } = require('../../../utils/auth')
const { formatTime, distanceMeters, uuid } = require('../../../utils/util')
const { POOL_TEXT, GEO_FENCE_ERROR_CODE, STATE_ERROR_CODE } = require('../../../constants/index')

definePage(ROUTES['/pkg-maintenance/pages/checkin/index'], {
  data: {
    orderId: '',
    elevatorName: '',
    identityText: '',   // 按登录账号展示的签到身份
    location: null,
    locationText: '',
    addressText: '',
    locateFailed: false, // 定位失败如实提示（合规：严禁伪造坐标兜底）
    elevatorGeo: null,   // 电梯档案坐标与阈值
    geoState: '',        // OK / NEAR / OVER / UNKNOWN
    geoText: '',
    photo: '',
    submitting: false
  },

  onLoad(query) {
    this.setData({ orderId: query.orderId || '' })
    this.fetchOrder()
    this.getLocation()
  },

  async fetchOrder() {
    try {
      const order = await getOrderDetail(this.data.orderId)
      const el = order.elevator || {}
      this._wasUnclaimed = !order.workerName && !order.workerPlatformId
      this.setData({
        elevatorName: el.elevatorName || '',
        elevatorGeo: {
          lat: Number(el.lat) || null,
          lng: Number(el.lng) || null,
          threshold: Number(el.checkinThreshold) || 200
        },
        identityText: this._wasUnclaimed ? POOL_TEXT.CLAIM_IDENTITY : '主维保人'
      })
      this.updateGeoState()
    } catch (e) {
      // 详情加载失败不阻断签到流程
    }
  },

  // 电梯坐标未登记 → UNKNOWN，只留痕不拦截。
  updateGeoState() {
    const loc = this.data.location
    if (!loc) return
    const geo = this.data.elevatorGeo
    if (!geo || !geo.lat || !geo.lng) {
      this.setData({ geoState: 'UNKNOWN', geoText: '电梯坐标未登记：本次签到仅留痕，不做距离校验' })
      return
    }
    const dist = distanceMeters(loc.latitude, loc.longitude, geo.lat, geo.lng)
    if (dist < 0) {
      this.setData({ geoState: 'UNKNOWN', geoText: '距离暂不可计算，签到以后端校验为准' })
      return
    }
    const d = Math.round(dist * 10) / 10
    const th = geo.threshold
    if (d > th) {
      this.setData({ geoState: 'OVER', geoText: '距电梯 ' + d + ' 米，超出阈值 ' + th + ' 米：请到现场后签到' })
    } else if (d > th * 0.8) {
      this.setData({ geoState: 'NEAR', geoText: '距电梯 ' + d + ' 米，接近阈值 ' + th + ' 米' })
    } else {
      this.setData({ geoState: 'OK', geoText: '距电梯 ' + d + ' 米（阈值 ' + th + ' 米），在允许范围内' })
    }
  },

  getLocation() {
    // 每次定位视为一次新签到尝试：重试同一份定位/照片命中幂等结果，换定位则换幂等键
    this._checkinAttemptId = uuid()
    // 重新定位前清掉上一次坐标，避免定位失败时残留旧坐标被误用
    this.setData({ locateFailed: false, location: null, geoState: '', geoText: '', locationText: '定位获取中...' })
    // 合规约定：定位失败必须如实提示并重试，严禁伪造坐标兜底。
    let settled = false
    const settle = (res) => {
      if (settled) return
      settled = true
      clearTimeout(timer)
      if (res) this.resolveLocation(res)
      else this.locateFail()
    }
    const timer = setTimeout(() => settle(null), 8000)
    wx.getLocation({
      type: 'gcj02',
      success: (res) => settle({
        latitude: res.latitude,
        longitude: res.longitude,
        accuracy: res.accuracy || 0 // 定位精度（米），签到三要素之一
      }),
      fail: () => settle(null)
    })
  },

  locateFail() {
    this.setData({
      locateFailed: true,
      location: null,
      geoState: '',
      geoText: '',
      locationText: '定位失败，请检查定位权限或网络后重试'
    })
    wx.showToast({ title: '定位失败，请重试', icon: 'none' })
  },

  // 定位成功后逆地址解析出具体位置文字（省市区/道路/POI）
  async resolveLocation(location) {
    // 先换掉"定位获取中"文案，避免解析期间界面停留在误导性的中间状态
    this.setData({ location, locationText: '已获取坐标，解析地址中...' })
    // reverseGeocode 永不 reject，失败/超时自动回退坐标
    const address = await reverseGeocode(location.latitude, location.longitude)
    const isCoord = /^[\d.,\s]+$/.test(address)
    this.setData({ addressText: isCoord ? '' : address, locationText: address })
    this.updateGeoState()
  },

  // 水印自拍：跳转水印相机页，回传临时文件路径（附带具体位置用于水印）
  goCamera() {
    const loc = this.data.location
    let qs = ''
    if (this.data.addressText) qs += `&address=${encodeURIComponent(this.data.addressText)}`
    if (loc) qs += `&lat=${loc.latitude}&lng=${loc.longitude}`
    wx.navigateTo({ url: `/pages/common/watermark-camera?from=checkin&orderId=${this.data.orderId}${qs}` })
  },

  // 由水印相机页面回传
  onPhotoReady(photo) {
    this._photoFileId = null
    this._collectedAt = null
    this._checkinAttemptId = uuid()
    this.setData({ photo })
  },

  removePhoto() {
    this._photoFileId = null
    this._collectedAt = null
    this._checkinAttemptId = uuid()
    this.setData({ photo: '' })
  },

  async onSubmit() {
    if (this.data.locateFailed) return wx.showToast({ title: '定位失败，请重试后再签到', icon: 'none' })
    if (!this.data.location) return wx.showToast({ title: '请先获取定位', icon: 'none' })
    if (!this.data.photo) return wx.showToast({ title: '请完成水印自拍', icon: 'none' })
    // 超阈先在前端拦截（服务端仍会返回 1001）：定位失败如实提示，严禁伪造坐标兜底
    if (this.data.geoState === 'OVER') {
      return wx.showModal({
        title: '签到位置超出允许范围',
        content: this.data.geoText + '。请移动到电梯现场后重新定位；严禁伪造坐标。',
        showCancel: false,
        confirmText: '知道了'
      })
    }
    this.setData({ submitting: true })
    try {
      // 重试复用首次上传的 photoFileId/collectedAt，保证同幂等键同体，命中首次结果而非 422
      let photoFileId = this._photoFileId
      let collectedAt = this._collectedAt
      if (!photoFileId) {
        const uploaded = await uploadImage(this.data.photo)
        photoFileId = uploaded.fileId
        collectedAt = formatTime()
        this._photoFileId = photoFileId
        this._collectedAt = collectedAt
      }
      const payload = {
        latitude: this.data.location.latitude,
        longitude: this.data.location.longitude,
        locationAccuracy: this.data.location.accuracy || 0,
        photoFileId: photoFileId,
        role: 'PRINCIPAL',
        collectedAt: collectedAt
      }
      // 幂等键按「账号 + 本次尝试」唯一：重试同一份定位/照片命中首次结果；换定位/重拍则换键
      const idem = 'ci_' + this.data.orderId + '_' + getAccountId() + '_' + (this._checkinAttemptId || '')
      await checkin(this.data.orderId, payload, { idempotencyKey: idem })
      if (this._wasUnclaimed) {
        wx.showModal({
          title: POOL_TEXT.CLAIMED_GUIDE_TITLE,
          content: POOL_TEXT.CLAIMED_GUIDE,
          showCancel: false,
          confirmText: POOL_TEXT.CLAIMED_GUIDE_CONFIRM,
          success: () => wx.redirectTo({ url: `/pkg-maintenance/pages/task/index?orderId=${this.data.orderId}` })
        })
        this.setData({ submitting: false })
        return
      }
      wx.showToast({ title: '签到成功', icon: 'success' })
      wx.redirectTo({ url: `/pkg-maintenance/pages/task/index?orderId=${this.data.orderId}` })
    } catch (e) {
      if (e.code === GEO_FENCE_ERROR_CODE) {
        // 定位超阈（服务端 Haversine 校验）：定位申诉审核流已裁剪，如实提示并引导到现场重试
        wx.showModal({
          title: '签到被拦截',
          content: '服务端判定签到位置超出允许范围：' + (e.message || '') + '。请到现场后重新定位签到。',
          confirmText: '知道了',
          showCancel: false
        })
      } else if (e.code === STATE_ERROR_CODE && String(e.message || '').indexOf('已签到') > -1) {
        // 首次请求已成功但响应丢失：换定位/重拍后用新键重试会得到 1003，按已签到收口
        wx.showToast({ title: '已签到', icon: 'success' })
        wx.redirectTo({ url: `/pkg-maintenance/pages/task/index?orderId=${this.data.orderId}` })
      } else {
        wx.showToast({ title: e.message || '签到失败', icon: 'none' })
      }
    }
    this.setData({ submitting: false })
  }
})

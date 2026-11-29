const auth = require('../../services/auth')
const { clearAuth } = require('../../utils/auth')
const { definePage } = require('../../utils/guard')
const { ROUTES } = require('../../config/routes')
const nav = require('../../utils/nav')

definePage(ROUTES['/pages/profile/password'], {
  data: { oldPassword: '', newPassword: '', confirm: '', submitting: false },
  onOld(e) { this.setData({ oldPassword: e.detail.value }) },
  onNew(e) { this.setData({ newPassword: e.detail.value }) },
  onConfirm(e) { this.setData({ confirm: e.detail.value }) },
  onBack() { nav.back() },
  submit() {
    const { oldPassword, newPassword, confirm, submitting } = this.data
    if (submitting) return
    if (!oldPassword || !newPassword) return wx.showToast({ title: '请填写原密码与新密码', icon: 'none' })
    if (newPassword.length < 6) return wx.showToast({ title: '新密码至少 6 位', icon: 'none' })
    if (newPassword !== confirm) return wx.showToast({ title: '两次新密码不一致', icon: 'none' })
    this.setData({ submitting: true })
    auth.changePassword(oldPassword, newPassword)
      .then(() => {
        // 改密即吊销：客户与员工分支后端均作废旧会话，前端统一清本地登录态并强制重新登录。
        clearAuth()
        wx.showToast({ title: '修改成功，请用新密码重新登录', icon: 'none' })
        setTimeout(() => wx.reLaunch({ url: '/pages/login/index' }), 1200)
      })
      .catch((e) => wx.showToast({ title: (e && e.message) || '修改失败', icon: 'none' }))
      .finally(() => this.setData({ submitting: false }))
  }
})
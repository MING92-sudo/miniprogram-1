const config = require('../config/index')
const { createTransport } = require('../utils/request')
const { getToken } = require('../utils/auth')

function uploadFile(options) {
  if (config.useMock) {
    return Promise.resolve({ fileId: 'mock_file_' + Date.now(), url: options.filePath })
  }
  return createTransport(options, ({ h, timeoutMs, onSuccess, onFail }) => {
    wx.uploadFile({
      url: options.url,
      filePath: options.filePath,
      name: 'file',
      formData: options.formData || {},
      header: h,
      timeout: timeoutMs,
      success(res) {
        let data
        try {
          data = typeof res.data === 'string' ? JSON.parse(res.data) : res.data
        } catch (e) {
          onFail({ errMsg: '上传响应解析失败' })
          return
        }
        onSuccess({ statusCode: res.statusCode, data })
      },
      fail: onFail
    })
  })
}

// token 可选：传入门户令牌时用它，否则取员工令牌
function uploadImage(filePath, formData, token) {
  return uploadFile({
    url: config.apiBaseUrl + '/files/upload',
    filePath,
    formData,
    method: 'POST',
    timeout: config.uploadTimeout,
    token,
    needAuth: true,
    json: false,
    idempotent: false
  })
}

// 免登录分享链签字：只凭 X-Share-Token，401 不按会话失效处理
function uploadSignatureByToken(recordId, token, filePath) {
  return uploadFile({
    url: config.apiBaseUrl + '/unit/records/' + recordId + '/signature-upload',
    filePath,
    method: 'POST',
    timeout: config.uploadTimeout,
    header: { 'X-Share-Token': token || '' },
    needAuth: false,
    json: false,
    idempotent: false
  })
}

module.exports = {
  uploadImage,
  uploadSignatureByToken
}

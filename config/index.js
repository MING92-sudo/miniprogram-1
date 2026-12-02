const ENV = 'prod'

const API_BASE_URL = {
  // dev 固定回环地址：内网 IP 属环境相关信息，不入库（凭证只留后端/环境变量）。
  dev: 'http://127.0.0.1:8080',
  // 生产已迁至自建轻量服务器；当前域名未备案，正式版需待备案 + HTTPS 后把此值换成正式域名，
  // 并在微信后台配置 request / uploadFile 合法域名。体验版可在开发者工具勾选「不校验合法域名」下用 IP 联调。
  prod: 'http://119.27.174.46'
}

const BASE = {
  env: ENV,
  // ★ 前端独立开发开关：true = 全部接口走 mock/ 本地数据（无需后端），services 层接口签名不变
  useMock: false,
  apiBaseUrl: API_BASE_URL[ENV],
  requestTimeout: 15000, // 普通请求 15s（接口文档 A.0 约定）
  uploadTimeout: 120000, // 文件上传 120s
  pageSize: 20, // 分页默认 size
  minWorkDurationMinutes: 30
}

// 非 release 包可从本地 storage 覆盖环境配置，避免为切 mock/本地后端改源码；生产忽略覆盖。
function localOverride() {
  try {
    const version = wx.getAccountInfoSync().miniProgram.envVersion
    if (version === 'release') return {}
    return wx.getStorageSync('em_config_override') || {}
  } catch (e) {
    return {}
  }
}

const override = localOverride()
const config = Object.assign({}, BASE, override)

module.exports = config

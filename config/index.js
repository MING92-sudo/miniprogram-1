const ENV = 'dev'

const API_BASE_URL = {
  // dev 固定回环地址：内网 IP 属环境相关信息，不入库（凭证只留后端/环境变量）。
  dev: 'http://127.0.0.1:8080',
  // 生产指向自建服务器域名（HTTPS）；域名备案完成后在微信后台配置 request / uploadFile 合法域名。
  prod: 'https://www.boweidt.top'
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

// 运行环境版本：release 必须强制生产地址，避免忘记改 ENV 就上传正式包。
function envVersion() {
  try {
    return wx.getAccountInfoSync().miniProgram.envVersion
  } catch (e) {
    return ''
  }
}

// 非 release 包可从本地 storage 覆盖环境配置，避免为切 mock/本地后端改源码；生产忽略覆盖。
function localOverride() {
  if (envVersion() === 'release') return {}
  try {
    return wx.getStorageSync('em_config_override') || {}
  } catch (e) {
    return {}
  }
}

const base = Object.assign({}, BASE)
if (envVersion() === 'release') {
  base.env = 'prod'
  base.apiBaseUrl = API_BASE_URL.prod
}
const config = Object.assign({}, base, localOverride())

module.exports = config

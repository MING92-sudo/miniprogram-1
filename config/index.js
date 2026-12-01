const ENV = 'prod'

const API_BASE_URL = {
  // dev 固定回环地址：内网 IP 属环境相关信息，不入库（envId 已在历史中，凭证只留后端/环境变量）。
  dev: 'http://127.0.0.1:8080',
  prod: 'https://springboot-l1ws-321794-10-1498557567.sh.run.tcloudbase.com'
}

// 上传仍走 wx.uploadFile（callContainer 只收 JSON），该域名需配到「uploadFile 合法域名」。
const CLOUD = {
  enabled: ENV === 'prod', // ★ callContainer 私有链路：免域名、免备案、免配 request 合法域名
  env: 'prod-d3gg6nba2f3160af9',
  service: 'springboot-l1ws'
}

const BASE = {
  env: ENV,
  // ★ 前端独立开发开关：true = 全部接口走 mock/ 本地数据（无需后端），services 层接口签名不变
  useMock: false,
  apiBaseUrl: API_BASE_URL[ENV],
  cloud: CLOUD,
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
if (override.cloud) {
  config.cloud = Object.assign({}, BASE.cloud, override.cloud)
}

module.exports = config

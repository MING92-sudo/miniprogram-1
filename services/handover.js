// 状态机与 3 必传卡点见 backend HandoverService）页面只经本模块调接口：资料/整改照片统一走 services/upload.js，不在页面内发起网络请求（AGENTS §1.1）。
const { get, post } = require('../utils/request')

// 起草选项（使用单位与最终电梯台账共用，handover:create 权限）
function getHandoverOptions() {
  return get('/handovers/options')
}

// 发起移交（三份资料及使用单位齐全，创建即进入 PENDING_INST_REVIEW）
function initHandover(data, options) {
  return post('/handovers', data, options)
}

// 移交单详情（GET /handovers/{id}，越权/不存在由后端 1403/1404 拦截）
function getHandoverDetail(id) {
  return get('/handovers/' + id)
}

// 移交单列表（GET /handovers?status=&page=&size= → {list,total}）
function getHandoverList(params) {
  return get('/handovers', params)
}

// 提交 3 必传资料（监督检验报告/维保说明书/整机质量证明，缺一 422）
function submitHandoverDocs(id, data) {
  return post('/handovers/' + id + '/submit-docs', data)
}

// 分配接收工程师（维保部经理，状态仍 INSPECTING）
function assignHandoverReceiver(id, data) {
  return post('/handovers/' + id + '/assign-receiver', data)
}

// 节点签字（安装移交/维保指派/现场查验/维保确认四节点，后端按权限矩阵校验）
function signHandover(id, data) {
  return post('/handovers/' + id + '/sign', data)
}

// ☆项不适用审批（维保部经理，须先有重要项置 NA）
function approveHandoverNa(id, data) {
  return post('/handovers/' + id + '/na-approve', data)
}

// 经理确认归档（后端同事务写电梯档案 + 预建首保工单，重复确认幂等）
function confirmHandover(id, data) {
  return post('/handovers/' + id + '/confirm', data)
}

function reviewHandover(id, data) {
  return post('/handovers/' + id + '/review', data)
}

function voidHandover(id, data) {
  return post('/handovers/' + id + '/void', data)
}

function getReceiverCandidates() {
  return get('/employees').then(function (list) {
    // 后端返回规范码（MAINT_TECH 等），旧数据为 WORKER/ASSISTANT，两种口径都认
    var RECEIVER_ROLES = ['MAINT_TECH', 'WORKER', 'ASSISTANT']
    return (list || [])
      .filter(function (e) {
        return RECEIVER_ROLES.indexOf(e.role) > -1 && e.enabled !== false
      })
      .map(function (e) {
        return { id: e.id, name: e.name, roleText: e.roleText || '', groupName: e.groupName || '' }
      })
  })
}


// 74 项检查清单（进入查验中生成草稿，幂等）→ {check, items[74]}
function getHandoverChecklist(id) {
  return get('/handovers/' + id + '/checklist')
}

// 提交查验（74 项齐备 + 7.2/7.3 判定 + 1:1 整改，同事务）；data={items, conditional?}
function submitHandoverChecklist(id, data) {
  return post('/handovers/' + id + '/checklist/submit', data)
}

// 整改清单（按 itemNo 升序，1:1 映射检查项，不可增删）
function getHandoverRectifications(id) {
  return get('/handovers/' + id + '/rectifications')
}

// 安装部逐条上传整改（rectMeasure/afterPhotoFileId/rectifierName），状态仍整改中
function rectifyHandoverItem(id, rectId, data) {
  return post('/handovers/' + id + '/rectifications/' + rectId + '/rectify', data)
}

// 逐条复验（全部 PASS 才回待确认）；data={result, recheckerId, recheckerName}
function recheckHandoverItem(id, rectId, data) {
  return post('/handovers/' + id + '/rectifications/' + rectId + '/recheck', data)
}

module.exports = {
  getHandoverOptions,
  initHandover,
  getHandoverDetail,
  getHandoverList,
  submitHandoverDocs,
  assignHandoverReceiver,
  signHandover,
  approveHandoverNa,
  confirmHandover,
  reviewHandover,
  voidHandover,
  getReceiverCandidates,
  getHandoverChecklist,
  submitHandoverChecklist,
  getHandoverRectifications,
  rectifyHandoverItem,
  recheckHandoverItem
}

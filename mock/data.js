// Mock 数据仓库（仅 config.useMock=true 时生效；
const { formatTime, formatDuration, parseTime, distanceMeters } = require('../utils/util')
const {
  APPENDIX_TPLS,
  FREQ_CHAIN,
  FREQ_LABELS,
  CATEGORY_APPENDIX
} = require('./checklist-template')

// 演示用网络图片（正式环境为 COS 文件 url）
const DEMO_PHOTO = 'https://picsum.photos/seed/em-elev/600/450'
const DEMO_SIGNATURE = 'https://picsum.photos/seed/em-sig/480/180'

// 展示名：单位内编号，兜底电梯编码（与后端 Elevator.displayName 同口径）
function elevatorDisplayName(el) {
  return el ? (el.insideNumber || el.elevatorCode || '') : ''
}

function buildChecklist(workTypeCode, categoryCode) {
  const chain = FREQ_CHAIN[workTypeCode] || FREQ_CHAIN.HM
  const appendix = CATEGORY_APPENDIX[categoryCode] || 'A'
  const tplMap = require('./checklist-template').APPENDIX_TPLS[appendix]
  const items = []
  chain.forEach(function (freq) {
    tplMap[freq].forEach(function (tpl) {
      const periodic = !!(tpl.execCycleMonth || tpl.ageCondition || tpl.seasonWindow)
      items.push({
        id: 'ci_' + tpl.itemCode,
        itemCode: tpl.itemCode, // 附件-频次-序号（如 A-1-29）
        seq: tpl.seq,
        freq: tpl.freq,
        freqLabel: FREQ_LABELS[appendix][freq],
        name: tpl.name,
        requirement: tpl.requirement, // TSG 原文"维护保养基本要求"
        judgeType: tpl.judgeType,
        valueMin: tpl.valueMin,
        valueMax: tpl.valueMax,
        valueUnit: tpl.valueUnit,
        isKey: tpl.isKey, // TSG 注A-2：要求含试验/测试/校验/检测
        photoRequired: tpl.photoRequired,
        ageCondition: tpl.ageCondition,
        execCycleMonth: tpl.execCycleMonth,
        seasonWindow: tpl.seasonWindow,
        notInThisRun: periodic, // 周期条目演示默认本次无需执行
        nextRunText: periodic ? '下次执行：2027-03' : '',
        result: null, // NORMAL | ABNORMAL | NA（docs/04 A.2 枚举）
        value: null, // NUMERIC 读数
        valueText: '', // MANUFACTURER 说明书判定文字结论
        abnormalDesc: '', // ABNORMAL 异常描述（必填）
        problemCode: '', // ABNORMAL 隐患码 S1-S7（平台 2.6 problemCode 来源）
        skipReason: '', // NA 跳过原因（必填，TSG 注 A-1）
        photos: [],
        photoFileIds: [],
        recordedAt: ''
      })
    })
  })
  return items
}

// 预填"已完成"演示工单的检查项（关键项附照片留证，周期条目保持"本次无需执行"）
function makeDoneItems(workTypeCode, withAbnormal, categoryCode) {
  const items = buildChecklist(workTypeCode, categoryCode)
  items.forEach(function (it, idx) {
    if (it.notInThisRun) return // 周期条目灰显不填
    if (it.judgeType === 'NUMERIC') {
      it.result = 'NORMAL'
      it.value = it.valueMin != null ? it.valueMin + 1 : 8 // 取"达标值+1"演示
    } else if (it.judgeType === 'MANUFACTURER') {
      it.result = 'NORMAL'
      it.valueText = '符合本机说明书要求'
    } else {
      it.result = 'NORMAL'
    }
    if (it.isKey && it.photoRequired) {
      // 关键项（试验/测试/校验/检测类）强制照片留证（TSG 注A-2）
      it.photos = [DEMO_PHOTO + '?k=' + it.itemCode]
      it.photoFileIds = ['mock_file_' + it.itemCode]
    }
    it.recordedAt = formatTime()
  })
  if (withAbnormal) {
    const item = items.find(function (i) {
      return !i.notInThisRun && (i.itemCode === 'A-1-18' || i.name.indexOf('报警') > -1)
    }) || items.find(function (i) { return !i.notInThisRun })
    item.result = 'ABNORMAL'
    item.abnormalDesc = '轿内报警装置通话杂音大，已清洁触点并复测'
    item.problemCode = 'S5'
    item.photos = [DEMO_PHOTO + '?abn=' + item.itemCode]
    item.photoFileIds = ['mock_file_abn_' + item.itemCode]
  }
  return items
}

function today(t) {
  return formatTime().slice(0, 11) + t
}

// 下次维保日期（按维保类别间隔天数推导，01 §3.6.1）
const WORK_TYPE_INTERVAL_DAYS = { FM: 30, HM: 15, TM: 90, SM: 180, OY: 365 }

function addDays(n) {
  return formatTime(new Date(Date.now() + n * 86400000)).slice(0, 10)
}

const db = {
  company: {
    organizationCode: '91500106MAABU3795M',
    name: '重庆博威电梯有限公司',
    workMenegerName: '赵敏',
    workMenegerPhone: '13723220001'
  },

  // 使用单位档案（平台 2.6 冻结字段来源：unitPrincipal/elevatorAdminister/emergencyPhone）
  useUnits: [
    { id: 'uu_1', unitName: '重庆世纪物业管理有限公司', unitPrincipal: '刘建国', unitPrincipalPhone: '13910001001', elevatorAdminister: '王芳', elevatorAdministerPhone: '13800000003', emergencyPhone: '023-67612345' },
    { id: 'uu_2', unitName: '重庆蓝湾物业服务有限公司', unitPrincipal: '周涛', unitPrincipalPhone: '13930003002', elevatorAdminister: '吴静', elevatorAdministerPhone: '13800003005', emergencyPhone: '023-67991234' }
  ],

  projects: [
    { id: 'pj_1', projectNo: 'PJ-2024-001', name: '世纪大厦', useUnitId: 'uu_1', elevatorCount: 2, status: 'ACTIVE' },
    { id: 'pj_2', projectNo: 'PJ-2024-002', name: '蓝湾国际', useUnitId: 'uu_2', elevatorCount: 2, status: 'ACTIVE' },
    { id: 'pj_3', projectNo: 'PJ-2026-003', name: '待签项目', useUnitId: 'uu_1', elevatorCount: 0, status: 'ACTIVE' }
  ],

  contracts: [
    { id: 'ct_1', contractNo: 'HT-2026-001', projectId: 'pj_1', useUnitId: 'uu_1', startDate: addDays(-120), endDate: addDays(245), status: 'ACTIVE', amount: 120000, elevatorIds: ['el_1', 'el_2'] },
    { id: 'ct_2', contractNo: 'HT-2025-009', projectId: 'pj_1', useUnitId: 'uu_1', startDate: addDays(-600), endDate: addDays(-30), status: 'ACTIVE', amount: 110000, elevatorIds: ['el_1', 'el_2'] },
    { id: 'ct_3', contractNo: 'HT-2026-002', projectId: 'pj_2', useUnitId: 'uu_2', startDate: addDays(-60), endDate: addDays(305), status: 'ACTIVE', amount: 180000, elevatorIds: ['el_3', 'el_4'] }
  ],

  billingPlans: [
    { id: 'bp_1', contractId: 'ct_1', periodNo: 1, periodStart: addDays(-120), periodEnd: addDays(-60), dueDate: addDays(-60), amount: 60000, status: 'ACTIVE' },
    { id: 'bp_2', contractId: 'ct_1', periodNo: 2, periodStart: addDays(-59), periodEnd: addDays(245), dueDate: addDays(245), amount: 60000, status: 'ACTIVE' }
  ],
  receipts: [],
  receiptApplies: [],
  billingReminders: [],

  // password 仅 mock 明文（真实环境 BCrypt），演示密码与员工一致 123456。
  clientAccounts: [
    { id: 'ca_1', useUnitId: 'uu_1', name: '王芳', phone: '13800000003', password: '123456', role: 'CLIENT_ADMIN', roleText: '使用单位管理员', principalType: 'CUSTOMER', status: 'ACTIVE', enabled: 1, graceUntil: '', wechatBound: false, createdBy: '', createdAt: '2026-11-19 10:00:00', lastLoginAt: '', disabledReason: '' },
    { id: 'ca_2', useUnitId: 'uu_2', name: '吴静', phone: '13800003005', password: '123456', role: 'CLIENT_ADMIN', roleText: '使用单位管理员', principalType: 'CUSTOMER', status: 'ACTIVE', enabled: 1, graceUntil: '', wechatBound: false, createdBy: '', createdAt: '2026-11-19 10:05:00', lastLoginAt: '', disabledReason: '' },
    { id: 'ca_3', useUnitId: 'uu_1', name: '张伟', phone: '13800000012', password: '123456', role: 'CLIENT_ADMIN', roleText: '使用单位管理员', principalType: 'CUSTOMER', status: 'ACTIVE', enabled: 1, graceUntil: '', wechatBound: false, createdBy: '', createdAt: '2026-11-19 10:10:00', lastLoginAt: '', disabledReason: '' }
  ],

  // platformId 取自平台同步，派工只接受 workStat=normal。
  employees: {
    WORKER: { id: 'emp_1', name: '张伟', phone: '13800000001', account: '13800000001', password: '123456', role: 'WORKER', roleText: '维保人员', groupName: '维保一班', platformId: '6901282369105174537', regionId: 'rg_yubei', regionIds: ['rg_yubei', 'rg_jiangbei'],
      certificate: 'CQ3601030001', workStartDate: '2024-03-01', workEndDate: addDays(400), workStat: 'normal', syncStatus: 'ACTIVE', signatureFileId: 'mock_sig_emp1' },
    LEADER: { id: 'emp_2', name: '陈刚', phone: '13800000002', account: '13800000002', password: '123456', role: 'LEADER', roles: ['LEADER'], roleText: '班组长', groupName: '维保一班', platformId: '990002', regionId: 'rg_yubei',
      certificate: 'CQ3601030002', workStartDate: '2023-06-01', workEndDate: addDays(250), workStat: 'normal', syncStatus: 'ACTIVE', signatureFileId: 'mock_sig_emp2' },
    WORKER2: { id: 'emp_3', name: '李强', phone: '13800000004', account: '13800000004', password: '123456', role: 'WORKER', roleText: '维保人员', groupName: '维保一班', platformId: '6901284774286860288', regionId: 'rg_jiangbei',
      certificate: 'CQ3601030003', workStartDate: '2024-08-01', workEndDate: addDays(500), workStat: 'normal', syncStatus: 'ACTIVE', signatureFileId: 'mock_sig_emp3' },
    // 旧账号保留兼容） ──
    MAINT_TECH: { id: 'emp_lzg', name: '李振国', phone: '13800000011', account: '13800000011', password: '123456', role: 'MAINT_TECH', roles: ['MAINT_TECH'], roleText: '维保人员', groupName: '维保一组', jobNo: 'T3101', platformId: '6901282369105174537', regionId: 'rg_jiangbei',
      certificate: 'CQ3601030011', workStartDate: '2023-03-01', workEndDate: addDays(400), workStat: 'normal', syncStatus: 'ACTIVE' },
    INST_PM: { id: 'emp_wq', name: '王强', phone: '13800000013', account: '13800000013', password: '123456', role: 'INST_PM', roles: ['INST_PM'], roleText: '安装部项目负责人', groupName: '安装一部', platformId: '',
      certificate: '', workStartDate: '2022-05-01', workEndDate: addDays(500), workStat: 'normal', syncStatus: 'ACTIVE' },
    INST_CLERK: { id: 'emp_lq', name: '刘倩', phone: '13800000014', account: '13800000014', password: '123456', role: 'INST_CLERK', roles: ['INST_CLERK'], roleText: '安装部资料员', groupName: '安装一部', platformId: '',
      certificate: '', workStartDate: '2024-01-01', workEndDate: addDays(500), workStat: 'normal', syncStatus: 'ACTIVE' },
    MAINT_MGR: { id: 'emp_zjl', name: '赵经理', phone: '13800000015', account: '13800000015', password: '123456', role: 'MAINT_MGR', roles: ['MAINT_MGR'], roleText: '维保部经理', groupName: '维保部', platformId: '990015',
      certificate: 'CQ3601030015', workStartDate: '2020-01-01', workEndDate: addDays(600), workStat: 'normal', syncStatus: 'ACTIVE' },
    PLATFORM: { id: 'emp_pt', name: '平台管理员', phone: '13800000016', account: '13800000016', password: '123456', role: 'PLATFORM_ADMIN', roles: ['PLATFORM_ADMIN'], roleText: '平台管理员', groupName: '平台', platformId: '',
      certificate: '', workStartDate: '', workEndDate: '', workStat: '', syncStatus: 'NOT_SYNCED' },
    ADMIN: { id: 'emp_admin', name: '郑浩', phone: '13800000009', account: '13800000009', password: '123456', role: 'ADMIN', roles: ['PLATFORM_ADMIN'], roleText: '平台管理员', groupName: '平台', platformId: '',
      certificate: '', workStartDate: '', workEndDate: '', workStat: '', syncStatus: 'NOT_SYNCED' },
    INST_MGR: { id: 'emp_zhang', name: '张工', phone: '13800000099', account: '13800000099', password: '123456', role: 'INST_MGR', roles: ['INST_MGR'], roleText: '安装部主管', groupName: '安装部', platformId: 'P_ZHANG',
      certificate: '', workStartDate: '2020-01-01', workEndDate: addDays(600), workStat: 'normal', syncStatus: 'ACTIVE' },
    INSTALLER: { id: 'emp_azy', name: '安装员', phone: '13800000017', account: '13800000017', password: '123456', role: 'INSTALLER', roles: ['INSTALLER'], roleText: '安装员', groupName: '安装一部', platformId: '',
      certificate: '', workStartDate: '2023-01-01', workEndDate: addDays(500), workStat: 'normal', syncStatus: 'ACTIVE' },
    CLIENT_SIGNER: { id: 'emp_qzr', name: '签字人', phone: '13800000018', account: '13800000018', password: '123456', role: 'CLIENT_SIGNER', roles: ['CLIENT_SIGNER'], roleText: '使用单位签字人', unitName: '世纪物业', useUnitId: 'uu_1', platformId: '',
      certificate: '', workStartDate: '', workEndDate: '', workStat: '', syncStatus: 'NOT_SYNCED' }
  },

  elevators: [
    { id: 'el_1', elevatorCode: 'EM-2024-001', projectId: 'pj_1', projectName: '世纪大厦', location: '渝北区龙山一路 88 号世纪大厦', regCode: 'TSCQ5001120001', deviceCode: 'DT-CQ-2024-001', insideNumber: 'KT-01', model: 'OTIS 300VF', useUnitId: 'uu_1', category: '曳引与强制驱动电梯', nextCheckDate: addDays(45), regionId: 'rg_yubei',
      // 下次维保日期（上次 addDays(-3) + 半月周期 15 天，与 ensureDueOrders 到期口径一致）
      nextMaintenanceDate: addDays(12),
      // ── 平台 2.7 自动获取字段（8 个，电话未脱敏，可直接回填用于 2.6 上报）──
      factoryNumber: 'SGL20131212-1', useUnitEntityId: '5633318206815862786',
      elevatorAdminister: '王芳', elevatorAdministerPhone: '13800000003', emergencyPhone: '023-67612345',
      platformSyncedAt: '2026-09-29 14:20:00',
      // ── 本地维护字段（平台不提供：地址/经纬度/型号品牌/制造单位/下次年检日期）──
      lng: 106.633520, lat: 29.719210,
      brand: '奥的斯', manufacturer: '奥的斯电梯（中国）有限公司',
      driveMode: '曳引驱动', ratedLoad: 1000, ratedLoadUnit: 'kg', ratedSpeed: 1.75, ratedSpeedUnit: 'm/s', stationsDoors: '11/11',
      // 维保绑定配置：到期自动派单的人员与频次（正式版为维保合同 + 排班表）
      maintenance: { workTypeCode: 'HM', intervalDays: 15, workerName: '张伟', workerPhone: '13800000001', workerPlatformId: '6901282369105174537', assistantName: '李强', assistantPlatformId: '6901284774286860288', lastMaintenanceAt: addDays(-3) } },
    { id: 'el_2', elevatorCode: 'EM-2024-002', projectId: 'pj_1', projectName: '世纪大厦', location: '渝北区龙山一路 88 号世纪大厦', regCode: 'TSCQ5001120002', deviceCode: 'DT-CQ-2024-002', insideNumber: 'KT-02', model: 'OTIS 300VF', useUnitId: 'uu_1', category: '曳引与强制驱动电梯', nextCheckDate: addDays(18), regionId: 'rg_yubei',
      nextMaintenanceDate: addDays(12), // 上次 addDays(-3) + 半月周期 15 天
      factoryNumber: 'SGL20131212-2', useUnitEntityId: '5633318206815862786',
      elevatorAdminister: '王芳', elevatorAdministerPhone: '13800000003', emergencyPhone: '023-67612345',
      platformSyncedAt: '2026-09-29 14:20:00',
      lng: 106.633520, lat: 29.719210,
      brand: '奥的斯', manufacturer: '奥的斯电梯（中国）有限公司',
      driveMode: '曳引驱动', ratedLoad: 1000, ratedLoadUnit: 'kg', ratedSpeed: 1.75, ratedSpeedUnit: 'm/s', stationsDoors: '11/11',
      maintenance: { workTypeCode: 'HM', intervalDays: 15, workerName: '张伟', workerPlatformId: '6901282369105174537', assistantName: '李强', assistantPlatformId: '6901284774286860288', lastMaintenanceAt: addDays(-3) } },
    { id: 'el_3', elevatorCode: 'EM-2024-003', projectId: 'pj_2', projectName: '蓝湾国际', location: '江北区滨江路 6 号蓝湾国际', regCode: 'TSCQ5001120003', deviceCode: 'DT-CQ-2024-003', insideNumber: 'HT-01', model: '三菱 GPS-III', useUnitId: 'uu_2', category: '曳引与强制驱动电梯', nextCheckDate: addDays(200), regionId: 'rg_jiangbei',
      factoryNumber: 'MITS-2018-0331', useUnitEntityId: '5633318206815862790',
      elevatorAdminister: '吴静', elevatorAdministerPhone: '13800003005', emergencyPhone: '023-67991234',
      platformSyncedAt: '2026-09-29 14:25:00',
      lng: 106.574210, lat: 29.588660,
      brand: '三菱', manufacturer: '上海三菱电梯有限公司',
      driveMode: '曳引驱动', ratedLoad: 2000, ratedLoadUnit: 'kg', ratedSpeed: 1.0, ratedSpeedUnit: 'm/s', stationsDoors: '6/6',
      maintenance: { workTypeCode: 'FM', intervalDays: 30, workerName: '张伟', workerPhone: '13800000001', workerPlatformId: '6901282369105174537', assistantName: '', assistantPlatformId: '', lastMaintenanceAt: addDays(-10) } },
    { id: 'el_4', elevatorCode: 'EM-2024-004', projectId: 'pj_2', projectName: '蓝湾国际', location: '江北区滨江路 6 号蓝湾国际', regCode: 'TSCQ5001120004', deviceCode: 'DT-CQ-2024-004', insideNumber: 'KT-01', model: '日立 YK', useUnitId: 'uu_2', category: '曳引与强制驱动电梯', nextCheckDate: addDays(240), regionId: 'rg_jiangbei',
      factoryNumber: 'HIT-2021-1102', useUnitEntityId: '5633318206815862790',
      elevatorAdminister: '吴静', elevatorAdministerPhone: '13800003005', emergencyPhone: '023-67991234',
      platformSyncedAt: '2026-09-29 14:25:00',
      lng: 106.574210, lat: 29.588660,
      brand: '日立', manufacturer: '日立电梯（中国）有限公司',
      driveMode: '曳引驱动', ratedLoad: 1000, ratedLoadUnit: 'kg', ratedSpeed: 1.5, ratedSpeedUnit: 'm/s', stationsDoors: '8/8',
      // 演示到期自动派单：上次维保 16 天前，已超半月周期 → 进入工单台即自动生成并派给李强
      maintenance: { workTypeCode: 'HM', intervalDays: 15, workerName: '李强', workerPhone: '13800000004', workerPlatformId: '6901284774286860288', assistantName: '', assistantPlatformId: '', lastMaintenanceAt: addDays(-16) } }
  ],

  orders: [
    {
      id: 'wo_pool_1', orderNo: 'WO20261120-101', elevatorId: 'el_2',
      workType: '季度维保', workTypeCode: 'TM', planTime: today('09:00:00'), status: 'PENDING',
      workerName: '', assistantName: '', workerPlatformId: '', assistantPlatformId: '',
      regionId: 'rg_yubei', autoDispatched: true,
      checkinTime: '', checkoutTime: '', duration: '', originalRecordId: '', reportStatus: '',
      checklist: buildChecklist('TM', '曳引与强制驱动电梯')
    },
    {
      id: 'wo_1', orderNo: 'WO20260929-001', elevatorId: 'el_1',
      workType: '半月维保', workTypeCode: 'HM', planTime: today('09:00:00'), status: 'PENDING',
      workerName: '张伟', assistantName: '李强', workerPlatformId: '6901282369105174537', assistantPlatformId: '6901284774286860288',
      checkinTime: '', checkoutTime: '', duration: '', originalRecordId: '', reportStatus: '',
      checklist: buildChecklist('HM', '曳引与强制驱动电梯')
    },
    {
      id: 'wo_2', orderNo: 'WO20260929-002', elevatorId: 'el_3',
      workType: '救援后复查', workTypeCode: 'FM', planTime: today('08:30:00'), status: 'PROCESSING',
      workerName: '张伟', assistantName: '', workerPlatformId: '6901282369105174537', assistantPlatformId: '',
      // 签到时间留足 30 分钟作业时长下限（constants MIN_WORK_DURATION_MINUTES），保证演示可直接签退
      checkinTime: today('08:00:00'), checkoutTime: '', duration: '', originalRecordId: '', reportStatus: '',
      checklist: buildChecklist('FM', '曳引与强制驱动电梯')
    },
    {
      id: 'wo_3', orderNo: 'WO20260928-011', elevatorId: 'el_2',
      workType: '半月维保', workTypeCode: 'HM', planTime: today('09:00:00'), status: 'DONE',
      workerName: '张伟', assistantName: '李强', workerPlatformId: '6901282369105174537', assistantPlatformId: '6901284774286860288',
      checkinTime: today('08:52:00'), checkoutTime: today('11:20:00'), duration: '02:28:00',
      originalRecordId: '19480012609000011', reportStatus: 'REPORTED',
      checklist: makeDoneItems('HM', true, '曳引与强制驱动电梯')
    },
    {
      id: 'wo_4', orderNo: 'WO20260927-008', elevatorId: 'el_3',
      workType: '困人救援', workTypeCode: 'FM', planTime: today('16:30:00'), status: 'DONE',
      workerName: '张伟', assistantName: '', workerPlatformId: '6901282369105174537', assistantPlatformId: '',
      checkinTime: today('16:28:00'), checkoutTime: today('18:05:00'), duration: '01:37:00',
      originalRecordId: '19480012609000008', reportStatus: 'REPORTED',
      checklist: makeDoneItems('FM', false, '曳引与强制驱动电梯')
    },
    {
      id: 'wo_5', orderNo: 'WO20260926-005', elevatorId: 'el_1',
      workType: '年度维保', workTypeCode: 'OY', planTime: today('09:00:00'), status: 'DONE',
      workerName: '张伟', assistantName: '李强', workerPlatformId: '6901282369105174537', assistantPlatformId: '6901284774286860288',
      checkinTime: today('09:02:00'), checkoutTime: today('15:40:00'), duration: '06:38:00',
      originalRecordId: '19480012609000005', reportStatus: 'REPORTED',
      checklist: makeDoneItems('OY', false, '曳引与强制驱动电梯')
    }
  ],

  messages: [
    { id: 'msg_1', title: '今日维保任务提醒', content: '您今日有 2 条维保任务，请按时到场扫码签到', createdAt: today('07:30:00'), read: false },
    { id: 'msg_2', title: '排班确认通知', content: '下周排班表已发布，请确认后回复', createdAt: today('06:10:00'), read: false },
    { id: 'msg_3', title: '平台对接公告', content: '监管平台业务接口已开放至 2.7，详见联调记录', createdAt: today('08:00:00'), read: true },
    { id: 'msg_cu_1', title: '签字临期提醒', content: 'KT-01 半月维保记录即将到达签字截止时间，请及时到「待办签字」完成确认。', createdAt: today('09:10:00'), useUnitId: 'uu_1', readFlag: false }
  ],

  rescues: [
    { id: 'rs_1', elevatorCode: 'EM-2024-003', trappedCount: 3, desc: '货梯 3 层与 4 层之间停梯困人，已解救', status: '已解除', createdAt: today('16:40:00') }
  ],

  faults: [
    { id: 'ft_1', elevatorCode: 'EM-2024-002', elevatorName: 'KT-02', desc: '轿厢 3 层停梯困人 2 人，已接警', photos: [], status: 'OPEN', createdAt: today('10:15:00'), result: '', signature: '', confirmedAt: '',
      faultType: '困人（紧急）', trappedCount: 2, useUnitId: 'uu_1',
      priority: 'P1', source: '使用单位电话报修', floor: '3', reporter: '张伟（物业）', expectBefore: '10:45', distanceKm: 1.2 },
    { id: 'ft_2', elevatorCode: 'EM-2024-001', elevatorName: 'KT-01', desc: '门锁回路断开 · 轿厢停于 12F', photos: [DEMO_PHOTO, DEMO_PHOTO, DEMO_PHOTO], status: 'CLOSED', createdAt: today('07:58:00'), result: '门锁触点氧化导致接触不良、门锁回路断开。清洁触点并更换门锁触点 1 只，恢复运行后连续观察 3 次开关门正常。', signature: 'mock_sign_1', confirmedAt: today('08:47:00'),
      priority: 'P1', rescue: true, trappedCount: 2, useUnitId: 'uu_1', floor: '12', source: '使用单位电话报修', reporter: '张伟（物业）',
      reportedAt: today('07:58:00'), arrivedAt: today('08:10:00'), rescuedAt: today('08:22:00'), finishedAt: today('08:47:00'), responseMinutes: 12,
      workerName: '李振国', workerNo: 'T3101', actions: ['清洁触点', '更换配件', '调整门锁'], parts: [{ name: '门锁触点', qty: 1 }],
      clientSigner: '张伟', clientRole: 'CLIENT_SIGNER', slaReport: 12, slaArrive: 24, slaDone: 30 }
  ],

  drills: [
    {
      id: 'dr_1', drillDate: addDays(-20), category: '曳引与强制驱动电梯', scene: '困人救援',
      participants: '张伟、李强、王芳',
      process: '模拟 3 层困人，按预案盘车平层、开门解救，全程 18 分钟',
      problems: '对讲通话音量偏小',
      actions: '已调整对讲音量并复测正常'
    }
  ],

  // 自行检查：每台电梯每年至少 1 次，须在下次定期检验前完成（复用年度维保检查项）
  inspects: [
    {
      id: 'in_1', elevatorId: 'el_1', inspectDate: addDays(-100),
      itemTotal: 76, abnormalCount: 1,
      problems: '层门地坎有杂物，已清理',
      inspectorSign: 'mock_file_ins1', reviewerSign: 'mock_file_ins1r'
    }
  ],

  // 使用单位待确认记录（签退时冻结的维保记录快照）
  unitRecords: [
    {
      id: 'ur_1', elevatorName: 'KT-01', elevatorCode: 'EM-2024-001', shareToken: 'sg-mock-1', recordVersion: 'v1', hashPrefix: '9F3C7A21', frozenAt: today('10:06:00'), assistantSignatureUrl: DEMO_SIGNATURE,
      useUnitName: '重庆世纪物业管理有限公司',
      workType: '半月维保', workTypeCode: 'HM',
      workerName: '张伟', assistantName: '李强', workerPlatformId: '6901282369105174537', assistantPlatformId: '6901284774286860288',
      checkinTime: today('08:52:00'), checkoutTime: today('11:20:00'), duration: '02:28:00',
      items: makeDoneItems('HM', true, '曳引与强制驱动电梯'), photos: [DEMO_PHOTO],
      workerSignatureUrl: DEMO_SIGNATURE,
      problemCodes: ['S5'],
      originalRecordId: '19480012609000011', reportStatus: 'REPORTED', retryCount: 0,
      nextMaintenanceDate: addDays(15),
      confirmStatus: 'PENDING', satisfaction: null, signatureFileId: '', signatureUrl: '',
      lifecycleStatus: 'PENDING_CLIENT_SIGNATURE', version: 1, prevVersionId: '',
      signRequestedAt: formatTime(new Date(Date.now() - 48 * 3600000))
    },
    {
      id: 'ur_2', elevatorName: 'HT-01', elevatorCode: 'EM-2024-003', shareToken: 'sg-mock-2', recordVersion: 'v1', hashPrefix: '9F3C7A21', frozenAt: today('18:10:00'), assistantSignatureUrl: '',
      useUnitName: '重庆蓝湾物业服务有限公司',
      workType: '困人救援', workTypeCode: 'FM',
      workerName: '张伟', assistantName: '', workerPlatformId: '6901282369105174537', assistantPlatformId: '',
      checkinTime: today('16:28:00'), checkoutTime: today('18:05:00'), duration: '01:37:00',
      items: makeDoneItems('FM', false, '曳引与强制驱动电梯'), photos: [],
      workerSignatureUrl: DEMO_SIGNATURE,
      problemCodes: ['S0'], // 无隐患必须填 S0（平台 2.6 约定）
      originalRecordId: '19480012609000008', reportStatus: 'REPORTED', retryCount: 0,
      nextMaintenanceDate: addDays(30),
      confirmStatus: 'CONFIRMED', satisfaction: 5, signatureFileId: 'mock_file_sig1', signatureUrl: DEMO_SIGNATURE,
      // 跨单位（uu_2）已归档记录：客户门户越权 1403 与「只读可见集合」演示件
      lifecycleStatus: 'ARCHIVED', version: 1, prevVersionId: ''
    }
  ],

  knowledge: [
    {
      id: 'kb_0',
      title: '法定合规动作说明',
      tag: '应急处置',
      content: '一、自行检查（TSG 第五条(九)）：每台电梯每年至少 1 次，须在下次定期检验前完成，检查项不少于年度维保项。\n\n二、应急演练（TSG 第五条(三)）：每半年至少 1 轮，覆盖本单位在保的全部电梯品种。\n\n三、困人救援（TSG 第五条(四)）：接报后直辖市 30 分钟内抵达，超时记录不可删除。'
    },
    {
      id: 'kb_1',
      title: '曳引机异响排查手册',
      tag: '维保技巧',
      content: '一、听声辨位：机房内分区静听，区分曳引轮、导向轮、电机轴承声源。\n\n二、轴承磨损：连续"沙沙"声且温升偏高，测量振动值超标时更换轴承。\n\n三、曳引轮绳槽磨损：钢丝绳跳动伴随规律性"咯噔"声，检查绳槽磨损量并评估是否重车绳槽。\n\n四、联轴器对中不良：低频"嗡嗡"声随负载变化，复核同轴度偏差应 ≤0.1mm。\n\n五、抱闸间隙：制动器动作时的撞击声，确认闸瓦间隙均匀且 ≤0.7mm。'
    },
    {
      id: 'kb_2',
      title: '门锁回路故障处理流程',
      tag: '故障处理',
      content: '一、故障现象：运行中急停或无法启动，控制柜报门锁回路断开。\n\n二、排查顺序：先查厅门锁（逐层定位，注意作业时双人监护并挂牌），再查轿门锁触点。\n\n三、常见原因：门锁触点氧化、门刀与门球间隙异常、皮带打滑导致关门不到位。\n\n四、处理：触点打磨或更换，按本机说明书调整门锁啮合深度 ≥7mm。\n\n五、验证：检修运行全程联动试验，确认门锁回路导通后再恢复运行。'
    },
    {
      id: 'kb_3',
      title: '困人救援标准作业程序',
      tag: '应急处置',
      content: '一、接警：3 分钟内响应，确认被困楼层与人数，安抚被困人员切勿扒门。\n\n二、到场：30 分钟红线（TSG T5002 第五条），抵达后先确认轿厢实际位置。\n\n三、盘车：断开主电源、双人配合（一人盘车一人监视），按"就近平层"原则移动轿厢。\n\n四、放人：开门前确认轿厢地坎与层门地坎高差 ≤0.6m，防止踏空坠落。\n\n五、善后：登记救援台账（接警/出动/抵达/解救四时间节点），并安排救援后复查工单。'
    },
    {
      id: 'kb_4',
      title: 'V1.5 平台上报字段对照表',
      tag: '平台对接',
      content: '一、维保记录（2.4）：originalRecordId 为平台侧记录唯一标识，幂等性未经平台书面确认前失败不自动重试，仅 FAILED 可逐条人工重报。\n\n二、人员同步（2.2）：维保人员需先同步获取 platform_id 才可上报（错误码 1004）。\n\n三、存量记录（2.8）：临时接口，平台关闭后停止推送。\n\n四、签到定位（2.4）：坐标系为 WGS84，位置超阈由后端判定（错误码 1001）。\n\n五、上报重试：平台侧自动重试保持关闭，失败转人工处理。'
    }
  ]
}

// ── 数据操作 ────────────────────────────────────────────────

function nextId(prefix) {
  return prefix + '_' + Date.now()
}

// 雪花ID样式演示（正式版由后端雪花算法生成）
function nextRecordId() {
  return '1948' + String(Date.now()) + '01'
}

// 3) **到期前一天**自动把名下全部到期电梯一次性派单；
const WORK_TYPE_LABEL = { HM: '半月维保', TM: '季度维保', SM: '半年维保', OY: '年度维保', FM: '按需维保' }

function ensureDueOrders() {
  const now = Date.now()
  const created = []
  db.elevators.forEach(function (el) {
    const cfg = el.maintenance
    if (!cfg) return
    // 该电梯已有进行中/待办工单（任意类型）→ 一次只派一单
    const hasActive = db.orders.some(function (o) {
      return o.elevatorId === el.id && o.status !== 'DONE'
    })
    if (hasActive) return
    // 上次维保时间（任意类型）：最近一次 DONE 工单的签退时间
    let last = 0
    db.orders.forEach(function (o) {
      if (o.elevatorId === el.id && o.status === 'DONE' && o.checkoutTime) {
        const t = parseTime(o.checkoutTime)
        if (t > last) last = t
      }
    })
    if (!last) last = parseTime(cfg.lastMaintenanceAt)
    if (!last) return
    // 到期日 = 上次维保 + 周期天数；**到期前一天**即自动派单（用户规则）
    const intervalMs = (cfg.intervalDays || WORK_TYPE_INTERVAL_DAYS[cfg.workTypeCode] || 15) * 86400000
    const dueMs = last + intervalMs
    if (now < dueMs - 86400000) return // 未到"到期前一天"，暂不派单
    // 否则半月单（31 项）某类型从未执行时以其"首次维保日期"起算：最早一次 DONE 签退，无任何已完成维保时回退建档基线 lastMaintenanceAt（而非最近一次任意维保，否则只做半月保的电梯永不升级）
    let first = null
    db.orders.forEach(function (o) {
      if (o.elevatorId === el.id && o.status === 'DONE' && o.checkoutTime) {
        const t = parseTime(o.checkoutTime)
        if (first === null || t < first) first = t
      }
    })
    if (first === null) first = parseTime(cfg.lastMaintenanceAt) || 0
    const lastOf = function (c) {
      let t = 0
      db.orders.forEach(function (o) {
        if (o.elevatorId === el.id && o.workTypeCode === c && o.status === 'DONE' && o.checkoutTime) {
          const tt = parseTime(o.checkoutTime)
          if (tt > t) t = tt
        }
      })
      return t || first
    }
    const dueType = function (c, days) {
      return now - lastOf(c) >= days * 86400000
    }
    let code = 'HM'
    if (dueType('OY', 365)) code = 'OY'
    else if (dueType('SM', 180)) code = 'SM'
    else if (dueType('TM', 90)) code = 'TM'
    // 计划时间 = 到期日当天 09:00（已过期则记为今日，前端统计呈"保养超期"）
    const dueDay = formatTime(new Date(dueMs)).slice(0, 10)
    const todayStr = formatTime().slice(0, 10)
    const planDay = dueDay >= todayStr ? dueDay : todayStr
    const planTime = planDay + ' 09:00:00'
    const seq = String(db.orders.length + 1).padStart(3, '0')
    const order = {
      id: nextId('wo'),
      orderNo: 'WO' + formatTime().slice(0, 10).replace(/-/g, '') + '-' + seq,
      elevatorId: el.id,
      workType: WORK_TYPE_LABEL[code] || code,
      workTypeCode: code,
      planTime: planTime,
      status: 'PENDING', // 池化语义 = 待接单
      workerName: '',
      assistantName: '',
      workerPlatformId: '',
      assistantPlatformId: '',
      regionId: el.regionId || null,
      checkinTime: '', checkoutTime: '', duration: '', originalRecordId: '', reportStatus: '',
      autoDispatched: true, // 自动派单标识（管理端/后端可追溯）
      checklist: buildChecklist(code, el.category)
    }
    db.orders.unshift(order)
    db.messages.unshift({
      id: nextId('msg'),
      title: '自动派单通知',
      content: elevatorDisplayName(el) + ' ' + order.workType + '已到维保周期（上次维保 ' +
        formatTime(last).slice(0, 10) + '），已发布到区域池，请维保员到场签到接单。',
      createdAt: formatTime(),
      read: false
    })
    created.push(order)
  })
  return created
}

// ── 首页汇总（对齐无纸化维保首页看板：今日到期/即将到期/保养超期/维保中/未确认/平台对接）──
function getHomeSummary() {
  ensureDueOrders()
  const today = formatTime().slice(0, 10)
  const soonEnd = formatTime(new Date(Date.now() + 3 * 86400000)).slice(0, 10)
  let dueToday = 0
  let dueSoon = 0
  let overdue = 0
  let inProgress = 0
  db.orders.forEach(function (o) {
    const planDay = (o.planTime || '').slice(0, 10)
    if (o.status === 'PROCESSING') inProgress++
    if (o.status !== 'DONE') {
      if (planDay === today) dueToday++
      else if (planDay > today && planDay <= soonEnd) dueSoon++
      else if (planDay && planDay < today) overdue++
    }
  })
  return {
    dueToday: dueToday,
    dueSoon: dueSoon,
    overdue: overdue,
    inProgress: inProgress,
    openOrders: db.orders.filter(function (o) { return o.status !== 'DONE' }).length,
    unconfirmed: db.unitRecords.filter(function (r) {
      return r.confirmStatus === 'PENDING'
    }).length,
    platformTotal: db.elevators.length, // 已对接监管平台的电梯总数
    openFaults: db.faults.filter(function (f) {
      return f.status === 'OPEN'
    }).length,
    overdueInspects: listInspects().filter(function (i) {
      return i.status === '逾期未检'
    }).length,
    warnCount: dueToday + overdue
  }
}

function getElevator(id) {
  return db.elevators.find((e) => e.id === id) || null
}

function getElevatorByCode(code) {
  return db.elevators.find((e) => e.elevatorCode === code) || null
}

function getUseUnit(id) {
  return db.useUnits.find((u) => u.id === id) || null
}

function getElevatorProfile(id) {
  const el = getElevator(id)
  if (!el) return null
  const unit = getUseUnit(el.useUnitId) || {}
  const REGION_NAMES = { rg_yubei: '渝北区', rg_jiangbei: '江北区' }
  return {
    elevatorId: el.id,
    elevatorName: elevatorDisplayName(el),
    category: el.category || '',
    insideNumber: el.insideNumber || '',
    model: el.model || '',
    // 平台 2.7 自动获取
    platform: {
      syncedAt: el.platformSyncedAt || '',
      elevatorCode: el.elevatorCode || '',
      registrationCode: el.regCode || '',
      deviceCode: el.deviceCode || '',
      factoryNumber: el.factoryNumber || '',
      useUnitEntityId: el.useUnitEntityId || '',
      elevatorAdminister: el.elevatorAdminister || '',
      // 梯级为空时退到使用单位档案同名联系人（与后端 profileView 同口径）
      elevatorAdministerPhone: el.elevatorAdministerPhone || unit.elevatorAdministerPhone || '',
      emergencyPhone: el.emergencyPhone || unit.emergencyPhone || ''
    },
    // 本地维护（平台 2.7 不返回：使用单位名称/安装地址/经纬度/型号品牌/制造单位/下次年检日期）
    local: {
      projectName: el.projectName || '',
      unitPrincipal: unit.unitPrincipal || '',
      regionName: REGION_NAMES[el.regionId] || '',
      address: el.location || '',
      lng: el.lng != null ? String(el.lng) : '',
      lat: el.lat != null ? String(el.lat) : '',
      brand: el.brand || '',
      manufacturer: el.manufacturer || '',
      factoryNumber: el.factoryNumber || '',
      driveMode: el.driveMode || '',
      ratedLoad: el.ratedLoad != null ? el.ratedLoad + (el.ratedLoadUnit || 'kg') : '',
      ratedSpeed: el.ratedSpeed != null ? el.ratedSpeed + (el.ratedSpeedUnit || 'm/s') : '',
      stationsDoors: el.stationsDoors || '',
      nextCheckDate: el.nextCheckDate || '',
      nextMaintenanceDate: el.nextMaintenanceDate || ''
    }
  }
}

// 电梯列表（工作台看板/市监局对接卡片下钻）
function listElevators() {
  return db.elevators.filter(function (el) { return el.status !== 'INACTIVE' }).map(function (el) {
    return {
      id: el.id,
      elevatorName: elevatorDisplayName(el),
      elevatorCode: el.elevatorCode || '',
      deviceCode: el.deviceCode || '',
      regCode: el.regCode || '',
      model: el.model || '',
      projectName: el.projectName || '',
      status: el.status || 'ACTIVE',
      workStat: el.workStat || 'normal',
      nextMaintenanceDate: el.nextMaintenanceDate || '',
      maintUnitName: el.maintUnitName || ''
    }
  })
}

// 上报展示态映射（后端 UnitRecordService.uploadStatus 镜像）：在途/停留态统一 UNKNOWN 待核对，不落 PENDING 被当成待上报重试
function uploadStatus(reportStatus) {
  if (reportStatus === 'REPORTED') return 'SUCCESS'
  if (reportStatus === 'FAILED') return 'FAILED'
  if (['REPORTING', 'REUPLOADING', 'LEGACY_UPLOADING', 'UNKNOWN'].indexOf(reportStatus) > -1) return 'UNKNOWN'
  return 'PENDING'
}

// 工单视图：附带电梯信息
function getOrder(id) {
  const o = db.orders.find((x) => x.id === id)
  if (!o) return null
  // 电梯视图补签到阈值缺省值（后端 elevatorView 同口径：电梯级为空则用全局默认 200 米）
  const elView = Object.assign({}, getElevator(o.elevatorId))
  if (elView.checkinThreshold == null) elView.checkinThreshold = 200
  const view = Object.assign({}, o, { elevator: elView })
  view.principalCheckedIn = !!o.checkinExtra
  view.assistantCheckedIn = !!o.assistantCheckinExtra
  view.workerSigned = !!o.workerSignatureFileId
  view.assistantSigned = !!o.assistantSignatureFileId
  if (o.status === 'DONE' && o.originalRecordId) {
    const rec = db.unitRecords.find(function (r) { return r.originalRecordId === o.originalRecordId })
    if (rec) {
      view.recordInfo = {
        id: rec.id,
        shareToken: rec.shareToken || '',
        workerSignatureUrl: rec.workerSignatureUrl || '',
        assistantSignatureUrl: rec.assistantSignatureUrl || '',
        confirmStatus: rec.confirmStatus || '',
        uploadStatus: uploadStatus(rec.reportStatus),
        satisfaction: rec.satisfaction
      }
    }
  }
  return view
}

// 手动重报平台 2.6（mock：仅 FAILED 记录可重报，与真实后端拦截行为一致）
function reuploadRecord(id) {
  const rec = db.unitRecords.find(function (r) { return r.id === id })
  if (!rec) return null
  if (rec.reportStatus !== 'FAILED') throw { code: 1003, message: '仅上报失败的记录可手动重报' }
  rec.reportStatus = 'REPORTED'
  rec.retryCount = (rec.retryCount || 0) + 1
  const order = db.orders.find(function (o) { return o.originalRecordId === rec.originalRecordId })
  if (order) order.reportStatus = 'REPORTED'
  return rec
}

// 逐条人工核对（后端 PlatformReportService.reconcile 镜像）：仅改本地状态，绝不调用平台
const RECONCILABLE_STATUSES = ['REPORTING', 'REUPLOADING', 'LEGACY_UPLOADING', 'UNKNOWN']
function reconcileRecord(id, outcome) {
  const rec = db.unitRecords.find(function (r) { return r.id === id })
  if (!rec) return null
  if (RECONCILABLE_STATUSES.indexOf(rec.reportStatus) < 0) {
    throw { code: 1003, message: '当前状态无需核对（仅上报中/结果待核对的记录可核对）' }
  }
  rec.reportStatus = outcome
  const order = rec.workOrderId
    ? db.orders.find(function (o) { return o.id === rec.workOrderId })
    : db.orders.find(function (o) { return o.originalRecordId === rec.originalRecordId })
  if (order) order.reportStatus = outcome
  return rec
}

function listOrders(query) {
  let list = db.orders.slice()
  // 首页统计卡下钻过滤：今日到期 / 即将到期(3天内) / 保养超期（仅未完成工单）
  if (query && query.due) {
    const today = formatTime().slice(0, 10)
    const soonEnd = formatTime(new Date(Date.now() + 3 * 86400000)).slice(0, 10)
    list = list.filter(function (o) {
      const day = (o.planTime || '').slice(0, 10)
      if (!day || o.status === 'DONE') return false
      if (query.due === 'today') return day === today
      if (query.due === 'soon') return day > today && day <= soonEnd
      if (query.due === 'overdue') return day < today
      return true
    })
  }
  if (query && query.status) {
    // OPEN = 未闭环（工作台「待维保」KPI 下钻口径，排除已完成）
    list = query.status === 'OPEN'
      ? list.filter((o) => o.status !== 'DONE')
      : list.filter((o) => o.status === query.status)
  }
  if (query && query.keyword) {
    const k = String(query.keyword).toLowerCase()
    list = list.filter((o) => {
      const el = getElevator(o.elevatorId) || {}
      return (
        (o.orderNo || '').toLowerCase().indexOf(k) > -1 ||
        (el.elevatorCode || '').toLowerCase().indexOf(k) > -1 ||
        (el.deviceCode || '').toLowerCase().indexOf(k) > -1 ||
        (el.regCode || '').toLowerCase().indexOf(k) > -1 ||
        (el.insideNumber || '').toLowerCase().indexOf(k) > -1
      )
    })
  }
  return list.map((o) => Object.assign({}, o, {
    elevatorName: elevatorDisplayName(getElevator(o.elevatorId))
    // 工单卡片展示字段（对齐无纸化维保工单卡：设备代码/登记证号/内部编号/型号/项目名称）
    , elevatorCode: (getElevator(o.elevatorId) || {}).elevatorCode || ''
    , deviceCode: (getElevator(o.elevatorId) || {}).deviceCode || ''
    , regCode: (getElevator(o.elevatorId) || {}).regCode || ''
    , insideNumber: (getElevator(o.elevatorId) || {}).insideNumber || ''
    , model: (getElevator(o.elevatorId) || {}).model || ''
    , projectName: (getElevator(o.elevatorId) || {}).projectName || ''
  }))
}

function markCheckin(orderId, body, geo) {
  const o = db.orders.find((x) => x.id === orderId)
  if (!o) return null
  o.status = 'PROCESSING'
  // 作业时长只信服务器时钟；客户端采集时间仅留痕（与后端 WorkOrderService.checkin 同口径）
  const serverAt = formatTime()
  if (!o.checkinTime) o.checkinTime = serverAt
  const checkedAt = (body && body.collectedAt) || serverAt
  // 配合人不签到：主维保 assign-partner 时已写入自动登记留痕
  o.checkinExtra = {
    latitude: body && body.latitude,
    longitude: body && body.longitude,
    locationAccuracy: (body && body.locationAccuracy) || 0,
    role: 'PRINCIPAL',
    selfPhotoFileId: (body && body.photoFileId) || '',
    distance: geo && geo.distance != null && geo.distance >= 0 ? String(geo.distance) : '',
    threshold: geo && geo.distance != null && geo.distance >= 0 ? String(geo.threshold) : '',
    geoStatus: (geo && geo.geoStatus) || 'UNKNOWN',
    checkedAt: checkedAt
  }
  return o
}

// 预览上下文用的手机号（按姓名反查演示账号档案）
function phoneByName(name) {
  if (!name) return ''
  const keys = Object.keys(db.employees)
  for (let i = 0; i < keys.length; i++) {
    if (db.employees[keys[i]].name === name) return db.employees[keys[i]].phone || ''
  }
  return ''
}

// 签退：生成维保记录 + 平台 2.6 上报快照（冻结档案字段，后续档案变更不回溯）
function markCheckout(orderId, body) {
  const o = db.orders.find((x) => x.id === orderId)
  if (!o) return null
  const el = getElevator(o.elevatorId) || {}
  const uu = getUseUnit(el.useUnitId) || {}

  o.status = 'DONE'
  o.checkoutTime = formatTime()
  o.originalRecordId = nextRecordId()
  // mock 平台 2.6 转发即时成功（真实后端签退后自动转发，失败不自动重试，AGENTS §2.3）
  o.reportStatus = 'REPORTED'
  o.duration = formatDuration(parseTime(o.checkoutTime) - parseTime(o.checkinTime))

  // 检查项明细与照片冻结
  const items = o.checklist.map((i) => Object.assign({}, i))
  const photos = []
  items.forEach((i) => {
    (i.photos || []).forEach((p) => photos.push(p))
  })
  const abnormalItems = items.filter((i) => i.result === 'ABNORMAL' && i.problemCode)
  const problemCodes = abnormalItems.length
    ? abnormalItems.map((i) => i.problemCode)
    : ['S0'] // 仅当无任何异常项时补 S0 = 未发现严重事故隐患（平台 2.6）

  const record = {
    id: nextId('ur'),
    elevatorName: elevatorDisplayName(el),
    elevatorCode: el.elevatorCode || '',
    workType: o.workType,
    workTypeCode: o.workTypeCode,
    workerName: o.workerName,
    assistantName: o.assistantName,
    workerPlatformId: o.workerPlatformId,
    assistantPlatformId: o.assistantPlatformId,
    checkinTime: o.checkinTime,
    checkoutTime: o.checkoutTime,
    duration: o.duration,
    items,
    photos,
    workerSignatureUrl: o.workerSignatureUrl || o.workerSignatureFileId || (body && body.signatureUrl) || '',
    assistantSignatureUrl: o.assistantSignatureUrl || o.assistantSignatureFileId || (body && body.assistantSignatureUrl) || '',
    problemCodes,
    originalRecordId: o.originalRecordId,
    reportStatus: o.reportStatus,
    retryCount: 0,
    // 电梯自定义周期优先，缺省回退类型默认天数（与后端 WorkOrderService 签退同口径）
    nextMaintenanceDate: addDays((el.maintenance && el.maintenance.intervalDays) || WORK_TYPE_INTERVAL_DAYS[o.workTypeCode] || 15),
    confirmStatus: 'PENDING',
    satisfaction: null,
    signatureFileId: '',
    signatureUrl: '',
    lifecycleStatus: 'PENDING_CLIENT_SIGN',
    version: 1,
    prevVersionId: ''
  }
  const executed = items.filter((i) => i.notInThisRun !== true)
  const pickGeo = (extra) => ({
    latitude: (extra && extra.latitude != null) ? String(extra.latitude) : '',
    longitude: (extra && extra.longitude != null) ? String(extra.longitude) : '',
    distance: (extra && extra.distance) || '',
    threshold: (extra && extra.threshold) || '',
    geoStatus: (extra && extra.geoStatus) || '',
    checkedAt: (extra && extra.checkedAt) || ''
  })
  record.context = {
    address: el.location || '',
    useUnitName: uu.unitName || '',
    companyName: (db.company && db.company.name) || '',
    deviceCode: el.deviceCode || '',
    workDate: (record.checkoutTime || record.checkinTime || '').slice(0, 10),
    workerName: o.workerName || '',
    assistantName: o.assistantName || '',
    workerPhone: phoneByName(o.workerName),
    assistantPhone: phoneByName(o.assistantName),
    workerPlatformId: o.workerPlatformId || '',
    assistantPlatformId: o.assistantPlatformId || '',
    checkin: pickGeo(o.checkinExtra),
    assistantCheckin: pickGeo(o.assistantCheckinExtra),
    itemTotal: items.length,
    itemExecuted: executed.length
  }
  // 安全管理员签名确认链接令牌（链接可经微信分享远程签字，或维保人员本机代签）
  record.shareToken = 'sg' + Date.now().toString(36) + Math.floor(Math.random() * 1e8).toString(36)
  record.reportPayload = buildReportPayload(record, el, uu)
  db.unitRecords.unshift(record)
  return record
}

function buildReportPayload(r, el, uu) {
  el = el || getElevatorByCode(r.elevatorCode) || {}
  uu = uu || getUseUnit(el.useUnitId) || {}
  const c = db.company
  let recorderPhone = ''
  Object.keys(db.employees).forEach(function (k) {
    if (db.employees[k].name === r.workerName) recorderPhone = db.employees[k].phone
  })
  if (!recorderPhone) recorderPhone = (db.employees.WORKER || {}).phone || ''
  return {
    elevatorCode: r.elevatorCode,
    deviceCode: el.deviceCode || '',
    insideNumber: el.insideNumber || '',
    unitPrincipal: uu.unitPrincipal || '',
    unitPrincipalPhone: uu.unitPrincipalPhone || '',
    // 安全管理员/紧急电话：优先取平台 2.7 回填值（实测未脱敏，可直接回填 2.6 上报）
    elevatorAdminister: el.elevatorAdminister || uu.elevatorAdminister || '',
    elevatorAdministerPhone: el.elevatorAdministerPhone || uu.elevatorAdministerPhone || '',
    emergencyPhone: el.emergencyPhone || uu.emergencyPhone || '',
    workMenegerName: c.workMenegerName,
    workMenegerPhone: c.workMenegerPhone,
    workMan1Id: r.workerPlatformId || '',
    workMan2Id: r.assistantPlatformId || '', // 单人作业填法待平台确认（docs/06 #3）
    startTime: r.checkinTime,
    endTime: r.checkoutTime,
    workType: r.workTypeCode,
    recorder: r.workerName,
    recorderPhone: recorderPhone,
    originalRecordId: r.originalRecordId,
    problemCode: r.problemCodes,
    nextMaintenanceDate: r.nextMaintenanceDate
  }
}

function updateChecklistItem(orderId, itemId, patch) {
  const o = db.orders.find((x) => x.id === orderId)
  if (!o) return null
  const item = o.checklist.find((i) => i.id === itemId)
  if (!item) return null
  Object.assign(item, patch)
  return item
}

function createRescue(body) {
  const arriveMin = body.arriveAt && body.alarmAt
    ? Math.round((parseTime(body.arriveAt) - parseTime(body.alarmAt)) / 60000)
    : null
  const rescuedMin = body.rescuedAt && body.alarmAt
    ? Math.round((parseTime(body.rescuedAt) - parseTime(body.alarmAt)) / 60000)
    : null
  const overtime = arriveMin != null && arriveMin > 30
  const r = {
    id: nextId('rs'),
    elevatorCode: body.elevatorCode,
    trappedCount: body.trappedCount || 0,
    desc: body.desc || '',
    alarmAt: body.alarmAt || '',
    departAt: body.departAt || '',
    arriveAt: body.arriveAt || '',
    rescuedAt: body.rescuedAt || '',
    arriveMinutes: arriveMin,
    rescuedMinutes: rescuedMin,
    overtime: overtime, // 超时记录不可删除（法定留痕）
    reason: body.reason || '',
    action: body.action || '',
    status: body.rescuedAt ? '已解除' : '处理中',
    createdAt: formatTime()
  }
  db.rescues.unshift(r)
  return r
}

function createFault(body) {
  if (!body.elevatorCode) throw { code: 422, message: '请选择电梯' }
  if (!body.desc) throw { code: 422, message: '请填写故障描述' }
  const elevator = getElevatorByCode(body.elevatorCode)
  if (!elevator) throw { code: 422, message: '电梯档案不存在，无法报修' }
  // 困人人数：困人类型必须为整数 1-99；非困人恒 0。
  const trappedType = String(body.faultType || '一般故障').includes('困人')
  const raw = Number(body.trappedCount) || 0
  if (!Number.isInteger(raw) || raw < 0 || raw > 99 || (trappedType && raw < 1)) {
    throw { code: 422, message: trappedType ? '困人急修人数须为 1-99 的整数' : '困人人数须为 0-99 的整数' }
  }
  const trapped = trappedType ? raw : 0
  const createdAt = formatTime()
  // 与后端 createFault 同口径：困人 30 分钟、普通 240 分钟；到场时间只由 arrive 写入
  const slaMinutes = trappedType ? 30 : 240
  const f = {
    id: nextId('ft'),
    elevatorCode: body.elevatorCode,
    useUnitId: elevator.useUnitId || '',
    faultNo: 'BWJX' + createdAt.replace(/[-: ]/g, '').slice(0, 12) + '001',
    faultType: body.faultType || '一般故障',
    trappedCount: trapped,
    desc: body.desc || '',
    photos: Array.isArray(body.photos) ? body.photos : [],
    repairPhotos: [],
    workerSignature: '',
    status: 'OPEN',
    createdBy: body.createdBy || '',
    reporterName: body.reporter || '',
    reporterPhone: body.reporterPhone || '',
    createdByName: body.reporter || '',
    result: '',
    signature: '',
    confirmedAt: '',
    createdAt,
    slaMinutes,
    deadline: formatTime(new Date(parseTime(createdAt) + slaMinutes * 60000)),
    arrivedAt: ''
  }
  db.faults.unshift(f)
  return f
}

/** 急修单列表/详情投影：补齐报修人/困人/SLA/响应时长，与后端 faultView 同口径 */
function faultView(f) {
  return Object.assign({}, f, {
    reporterName: f.reporterName || f.reporter || f.createdByName || '',
    reporterPhone: f.reporterPhone || '',
    createdByName: f.createdByName || f.reporterName || f.reporter || '',
    repairPhotos: f.repairPhotos || [],
    workerSignature: f.workerSignature || '',
    rescue: (f.trappedCount || 0) > 0 || String(f.faultType || '').indexOf('困人') > -1,
    arrivedAt: f.arrivedAt || '',
    responseMinutes: f.arrivedAt && f.createdAt
      ? Math.floor((parseTime(f.arrivedAt) - parseTime(f.createdAt)) / 60000) : null,
    slaMinutes: f.slaMinutes || 0,
    deadline: f.deadline || '',
    evaluateScore: f.evaluateScore || 0,
    evaluateText: f.evaluateText || '',
    evaluatedAt: f.evaluatedAt || ''
  })
}

function createProxyFault(body) {
  if (!['PHONE', 'WECHAT', 'ONSITE'].includes(body.proxySource)) {
    throw { code: 422, message: '代报修来源须 PHONE/WECHAT/ONSITE' }
  }
  const f = createFault(body)
  f.proxySource = body.proxySource
  f.recordingNo = body.recordingNo || ''
  f.proxyBy = body.createdBy || ''
  return f
}

function dispatchFault(id, workerId) {
  const f = db.faults.find((x) => x.id === id)
  if (!f) throw { code: 1404, message: '急修单不存在' }
  if (f.status !== 'OPEN') throw { code: 422, message: '仅待接单的急修单可派单' }
  const emp = Object.values(db.employees).find((e) => e.id === workerId)
  if (!emp) throw { code: 1404, message: '维保人员不存在' }
  f.dispatchWorkerId = workerId
  f.dispatchedWorkerName = emp.name
  f.dispatchedAt = formatTime()
  f.status = 'ASSIGNED'
  return f
}

function closeFault(id, body) {
  const f = db.faults.find((x) => x.id === id)
  if (!f) return null
  if (f.status === 'CLOSED') return f
  body = body || {}
  if (!body.result) throw { code: 422, message: '请填写处理结果' }
  if (!body.signature) throw { code: 422, message: '请先由使用单位安全管理员签字确认' }
  f.status = 'CLOSED'
  f.result = body.result
  f.signature = body.signature
  f.confirmedAt = formatTime()
  return f
}

function listDrills() {
  // 覆盖检查：近半年内，本单位在保的每个电梯品种均须有演练记录
  const halfYearAgo = Date.now() - 182 * 86400000
  const covered = []
  db.drills.forEach(function (r) {
    const t = parseTime(r.drillDate)
    if (t >= halfYearAgo && covered.indexOf(r.category) === -1) covered.push(r.category)
  })
  const all = []
  db.elevators.forEach(function (el) {
    if (el.category && all.indexOf(el.category) === -1) all.push(el.category)
  })
  const missing = all.filter(function (c) {
    return covered.indexOf(c) === -1
  })
  return { list: db.drills.slice(), coverage: { covered: covered, missing: missing } }
}

function createDrill(body) {
  if (!body.drillDate) throw { code: 422, message: '请填写演练日期' }
  if (!body.category) throw { code: 422, message: '请选择电梯品种' }
  const r = {
    id: nextId('dr'),
    drillDate: body.drillDate,
    category: body.category,
    scene: body.scene || '',
    participants: body.participants || '',
    process: body.process || '',
    problems: body.problems || '',
    actions: body.actions || '',
    createdAt: formatTime()
  }
  db.drills.unshift(r)
  return r
}

function listInspects() {
  return db.elevators.map(function (el) {
    const record = db.inspects.find(function (i) {
      return i.elevatorId === el.id
    })
    let status = '未检'
    if (record) {
      status = '已完成'
    } else if (el.nextCheckDate && String(el.nextCheckDate).slice(0, 10) <= addDays(29)) {
      // 法定要求：须在下次定期检验之前完成；30 天预警与后端同为天级（nextCheckDate < 今天+30）
      status = '逾期未检'
    }
    return {
      elevatorId: el.id,
      elevatorName: elevatorDisplayName(el),
      elevatorCode: el.elevatorCode,
      category: el.category || '',
      nextCheckDate: el.nextCheckDate || '',
      lastInspectDate: record ? record.inspectDate : '',
      status: status
    }
  })
}

function createInspect(body) {
  const items = body.items || []
  const unmarked = items.filter(function (i) {
    return !i.result
  })
  if (unmarked.length) throw { code: 422, message: '尚有 ' + unmarked.length + ' 项未填写检查结果' }
  const abnormal = items.filter(function (i) {
    return i.result === 'ABNORMAL'
  })
  const noDesc = abnormal.filter(function (i) {
    return !i.abnormalDesc
  })
  if (noDesc.length) throw { code: 422, message: '不合格项请填写问题描述' }
  if (!body.inspectorSign) throw { code: 422, message: '请完成检查人员签字' }
  if (!body.reviewerSign) throw { code: 422, message: '请完成审核人员签字' }
  const r = {
    id: nextId('in'),
    elevatorId: body.elevatorId,
    inspectDate: formatTime().slice(0, 10),
    itemTotal: items.length,
    abnormalCount: abnormal.length,
    problems: abnormal.map(function (i) {
      return i.name + '：' + i.abnormalDesc
    }).join('；'),
    inspectorSign: body.inspectorSign,
    reviewerSign: body.reviewerSign
  }
  db.inspects.unshift(r)
  return r
}

// 初始演示记录补挂平台 2.6 报文快照
db.unitRecords.forEach((r) => {
  const el = getElevatorByCode(r.elevatorCode) || {}
  r.reportPayload = buildReportPayload(r, el, getUseUnit(el.useUnitId))
})

module.exports = {
  db,
  APPENDIX_TPLS,
  FREQ_CHAIN,
  FREQ_LABELS,
  CATEGORY_APPENDIX,
  buildChecklist,
  makeDoneItems,
  nextId,
  nextRecordId,
  ensureDueOrders,
  getHomeSummary,
  listElevators,
  getElevator,
  getElevatorByCode,
  getUseUnit,
  getElevatorProfile,
  getOrder,
  listOrders,
  markCheckin,
  markCheckout,
  reuploadRecord,
  reconcileRecord,
  uploadStatus,
  buildReportPayload,
  updateChecklistItem,
  listDrills,
  createDrill,
  listInspects,
  createInspect,
  createRescue,
  createFault,
  faultView,
  createProxyFault,
  dispatchFault,
  closeFault
}

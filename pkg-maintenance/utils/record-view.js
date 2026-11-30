// 记录单纯函数投影（无 wx 依赖，scripts/verify-review-fixes.js 行为断言）：结论必须反映异常项（不得虚报合格）；
const { RECORD_TEXT } = require('../../constants/index')

/** fixed 恒 0：记录视图暂无逐项整改闭环字段，不得虚报「异常已整改」。 */
function buildRecordSummary(executed) {
  const items = executed || []
  const ok = items.filter((i) => i.result === 'NORMAL').length
  const abItems = items.filter((i) => i.result === 'ABNORMAL')
  const gmap = {}
  const groups = []
  items.forEach((i) => {
    const g = i.freqLabel || '其他'
    if (!gmap[g]) { gmap[g] = { label: g, total: 0, ab: 0 }; groups.push(gmap[g]) }
    gmap[g].total += 1
    if (i.result === 'ABNORMAL') gmap[g].ab += 1
  })
  return {
    stats: { total: items.length, ok: ok, fixed: 0, left: abItems.length },
    groups: groups,
    abnormalDesc: abItems.map((i) => (i.name || '') + (i.abnormalDesc ? '（' + i.abnormalDesc + '）' : '')).join('、'),
    conclusion: abItems.length === 0 ? RECORD_TEXT.CONCLUSION_OK : RECORD_TEXT.CONCLUSION_ABNORMAL
  }
}

module.exports = { buildRecordSummary }
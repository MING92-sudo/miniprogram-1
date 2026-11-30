const { post } = require('../utils/request')

/** 选单位：selectionToken + useUnitId → 正式客户令牌 */
function selectUnit(selectionToken, useUnitId) {
  return post('/auth/client/select-unit', { useUnitId }, {
    needAuth: false,
    header: { Authorization: 'Bearer ' + selectionToken }
  })
}

module.exports = {
  selectUnit
}

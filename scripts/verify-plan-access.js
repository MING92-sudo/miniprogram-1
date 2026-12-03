const assert = require('assert')
const path = require('path')
const ROOT = path.join(__dirname, '..')
const { canAccess } = require(path.join(ROOT, 'utils/guard'))
const { ROUTES } = require(path.join(ROOT, 'config/routes'))

const meta = ROUTES['/pkg-maintenance/pages/plan/index']
assert(meta, '维保计划路由必须存在')
assert(meta.roles.indexOf('MAINT_TECH') > -1, '维保人员应可进维保计划页')
assert.strictEqual(canAccess(meta, { token: 't', roles: ['MAINT_TECH'], perms: ['plan:view'] }), true, 'MAINT_TECH + plan:view 可访问')
assert.strictEqual(canAccess(meta, { token: 't', roles: ['MAINT_TECH'], perms: [] }), false, '无 plan:view 仍拒绝')

console.log('plan-access verify passed: 4 checks')

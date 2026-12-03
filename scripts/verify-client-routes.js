const assert = require('assert')
const path = require('path')
const ROOT = path.join(__dirname, '..')
const { canAccess } = require(path.join(ROOT, 'utils/guard'))
const { ROUTES } = require(path.join(ROOT, 'config/routes'))

const client = { token: 't', roles: ['CLIENT_ADMIN'], perms: [] }
const worker = { token: 't', roles: ['MAINT_TECH'], perms: ['order:view_own'] }

assert.strictEqual(canAccess(ROUTES['/pkg-client/pages/orders/index'], client), true, '客户应可进本单位工单')
assert.strictEqual(canAccess(ROUTES['/pkg-client/pages/orders/index'], worker), false, '维保员不得进客户工单')
assert.strictEqual(canAccess(ROUTES['/pages/order/detail/index'], { ...client, perms: ['client:sign'] }), true, '客户应可进工单详情')
assert.strictEqual(canAccess(ROUTES['/pages/order/detail/index'], { ...worker, perms: ['order:view_pool'] }), true, '维保员应可进工单详情')
assert.strictEqual(canAccess(ROUTES['/pkg-client/pages/evaluate/index'], { ...client, perms: ['client:evaluate'] }), true, '授予 client:evaluate 后客户可进评价页')
assert.strictEqual(canAccess(ROUTES['/pkg-client/pages/evaluate/index'], client), false, '未授予 client:evaluate 时评价页仍关闭')

// 空 roles 数组表示不限角色（曾误写为拒绝全部），由 perm 单独收敛
assert.strictEqual(canAccess({ auth: true, roles: [], perm: 'x' }, { token: 't', roles: ['MAINT_TECH'], perms: ['x'] }), true, '空 roles 不应拒绝全部')
assert.strictEqual(canAccess({ auth: true, roles: [], perm: 'x' }, { token: 't', roles: ['MAINT_TECH'], perms: [] }), false, '空 roles 仍受 perm 约束')

const emptyRoles = Object.keys(ROUTES).filter((p) => Array.isArray(ROUTES[p].roles) && ROUTES[p].roles.length === 0)
assert.deepStrictEqual(emptyRoles, [], '路由不得再出现 roles: []')

console.log('client-routes verify passed: 8 checks')

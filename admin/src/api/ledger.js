import http from './client'

export const listOrg = () => http.get('/org')
export const createOrg = (b) => http.post('/org', b)
export const updateOrg = (id, b) => http.put(`/org/${id}`, b)
export const orgMembers = (id) => http.get(`/org/${id}/members`)
export const moveEmployee = (id, groupName) => http.put(`/employees/${id}`, { groupName })

export const listProjects = () => http.get('/projects')
export const createProject = (b) => http.post('/projects', b)
export const updateProject = (id, b) => http.put(`/projects/${id}`, b)

export const listInvites = () => http.get('/invites')
export const createInvite = (b) => http.post('/invites', b)
export const withdrawInvite = (id) => http.post(`/invites/${id}/withdraw`, {})

export const listChanges = () => http.get('/elevator-changes')
export const confirmChange = (id, b) => http.post(`/elevator-changes/${id}/confirm`, b)

export const rolesMatrix = () => http.get('/roles-matrix')

export const permissionMatrix = () => http.get('/admin/permissions/matrix')
export const updateRoleCapabilities = (role, states) => http.put(`/admin/roles/${role}/capabilities`, { states })

export const listUsers = () => http.get('/users')
export const disableUser = (id) => http.post(`/users/${id}/disable`, {})
export const resignUser = (id, heirId) => http.post(`/users/${id}/resign`, { heirId })
export const assignRoles = (id, b) => http.post(`/users/${id}/roles`, b)
// 员工电子签名上传/替换（fileId 来自 /files/upload；重复上传即替换）
export const uploadUserSignature = (id, fileId) => http.post(`/users/${id}/signature`, { fileId })
export const listUseUnits = () => http.get('/use-units')

export const listContractsLedger = () => http.get('/contracts-ledger')
export const getContract = (id) => http.get(`/contracts/${id}`)
export const createContract = (data, key) => http.post('/contracts', data, key ? { headers: { 'X-Idempotency-Key': key } } : undefined)

const idemConfig = (key) => key ? { headers: { 'X-Idempotency-Key': key } } : undefined

export const updateContract = (id, data, key) => http.put(`/contracts/${id}`, data, idemConfig(key))
export const terminateContract = (id, data, key) => http.post(`/contracts/${id}/terminate`, data, idemConfig(key))
export const renewContract = (id, data, key) => http.post(`/contracts/${id}/renew`, data, idemConfig(key))

export const getBillingPlan = (id) => http.get(`/contracts/${id}/billing-plan`)
export const generateBillingPlan = (id, data, key) => http.post(`/contracts/${id}/billing-plan`, data, idemConfig(key))
export const getBillingLedger = (id) => http.get(`/contracts/${id}/ledger`)
export const addReceipt = (id, data, key) => http.post(`/contracts/${id}/receipts`, data, idemConfig(key))
export const voidReceipt = (id, key) => http.post(`/receipts/${id}/void`, {}, idemConfig(key))
export const getBillingSummary = () => http.get('/billing/summary')
export const getRemindText = (id, planId) => http.get(`/contracts/${id}/remind-text`, planId ? { params: { planId } } : undefined)
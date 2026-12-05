import { describe, it, expect, vi, beforeEach } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { setActivePinia, createPinia } from 'pinia'
import { createRouter, createWebHashHistory } from 'vue-router'

vi.mock('../api/client', () => ({
  default: {
    get: vi.fn(() => Promise.resolve([])),
    post: vi.fn(() => Promise.resolve({})),
    put: vi.fn(() => Promise.resolve({}))
  },
  onUnauthorized: vi.fn()
}))

import http from '../api/client'
import { useAuthStore } from '../stores/auth'
import { useUiStore } from './stores/ui'
import UsersView from '../views/UsersView.vue'

const router = createRouter({ history: createWebHashHistory(), routes: [
  { path: '/', component: { template: '<div/>' } },
  { path: '/users', component: { template: '<div/>' } }
] })

const USERS = [
  { id: 'emp_1', name: '张三', phone: '13800000001', department: 'MAINT', status: 'NORMAL', roles: ['MAINT_TECH'] },
  { id: 'emp_2', name: '李四', phone: '13800000002', department: 'MAINT', status: 'NORMAL', roles: ['MAINT_TECH'] }
]
const EMPLOYEES = [
  { id: 'emp_1', name: '张三', phone: '13800000001', role: 'MAINT_TECH', regionId: 'reg_1', regionName: '渝北区', regionIds: ['reg_1', 'reg_2'], regionNames: ['渝北区', '江北区'], regionText: '渝北区、江北区', enabled: true },
  { id: 'emp_2', name: '李四', phone: '13800000002', role: 'MAINT_TECH', regionId: 'reg_1', regionName: '渝北区', regionIds: ['reg_1'], regionNames: ['渝北区'], regionText: '渝北区', enabled: true }
]
const REGIONS = [
  { id: 'reg_1', name: '渝北区' },
  { id: 'reg_2', name: '江北区' }
]

async function mountUsers() {
  const w = mount(UsersView, { global: { plugins: [router] } })
  await flushPromises()
  return w
}
async function openCreateModal(w) {
  const btn = w.findAll('button').find(b => b.text().includes('新增用户'))
  expect(btn, '工具栏应有「新增用户」按钮').toBeTruthy()
  await btn.trigger('click')
  await flushPromises()
}
function createModal(w) {
  return w.findAll('.modal').find(m => m.text().includes('开通账号'))
}
function regionField(scope) {
  return scope.findAll('.field').find(f => f.find('label').exists() && f.find('label').text().includes('所属区域'))
}

describe('UsersView 所属区域维护（D5）', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    useAuthStore().role = 'ADMIN' // user:create=Y，PermButton 渲染
    router.push('/')
    http.get.mockImplementation((url) => {
      if (url === '/users') return Promise.resolve(USERS)
      if (url === '/employees') return Promise.resolve(EMPLOYEES)
      if (url === '/regions') return Promise.resolve(REGIONS)
      return Promise.resolve([])
    })
    http.post.mockReset()
    http.post.mockResolvedValue({ id: 'emp_new', initialPassword: 'pw12345678' })
    http.put.mockReset()
    http.put.mockResolvedValue({})
  })

  it('create form renders multi-select region checkboxes', async () => {
    const w = await mountUsers()
    await openCreateModal(w)
    const field = regionField(createModal(w))
    expect(field, '开通表单应有「所属区域」字段').toBeTruthy()
    expect(field.find('select').exists(), '所属区域不应再是单选下拉').toBe(false)
    const boxes = field.findAll('input[type="checkbox"]')
    expect(boxes.map(b => b.element.value)).toEqual(['reg_1', 'reg_2'])
    expect(field.text()).toContain('不限区域')
  })

  it('submit carries regionIds array', async () => {
    const w = await mountUsers()
    await openCreateModal(w)
    const modal = createModal(w)
    await modal.find('input[placeholder="真实姓名"]').setValue('李四')
    await modal.find('input[placeholder="11 位手机号"]').setValue('13912345678')
    await modal.find('fieldset .perm-item input[type="checkbox"]').setValue(true)
    const regionBoxes = regionField(modal).findAll('input[type="checkbox"]')
    await regionBoxes[0].setValue(true)
    await regionBoxes[1].setValue(true)
    const ok = modal.findAll('button').find(b => b.text().includes('确认开通'))
    expect(ok, '开通弹窗应有「确认开通」按钮').toBeTruthy()
    await ok.trigger('click')
    await flushPromises()
    expect(http.post).toHaveBeenCalledWith('/employees', expect.objectContaining({
      name: '李四',
      phone: '13912345678',
      regionIds: ['reg_1', 'reg_2']
    }))
  })

  it('no region checked means unlimited', async () => {
    const w = await mountUsers()
    await openCreateModal(w)
    const modal = createModal(w)
    await modal.find('input[placeholder="真实姓名"]').setValue('王五')
    await modal.find('input[placeholder="11 位手机号"]').setValue('13912345679')
    await modal.find('fieldset .perm-item input[type="checkbox"]').setValue(true)
    const ok = modal.findAll('button').find(b => b.text().includes('确认开通'))
    await ok.trigger('click')
    await flushPromises()
    expect(http.post).toHaveBeenCalledWith('/employees', expect.objectContaining({
      regionIds: []
    }))
  })

  it('edit prefills multiple regions', async () => {
    const w = await mountUsers()
    const editBtn = w.findAll('button').find(b => b.text().includes('修改用户'))
    expect(editBtn, '行操作应有「修改用户」按钮').toBeTruthy()
    await editBtn.trigger('click')
    await flushPromises()
    const modal = w.findAll('.modal').find(m => m.text().includes('编辑账号'))
    expect(modal, '应打开编辑账号弹窗').toBeTruthy()
    const checked = regionField(modal).findAll('input[type="checkbox"]')
      .filter(b => b.element.checked)
      .map(b => b.element.value)
    expect(checked).toEqual(['reg_1', 'reg_2'])
  })

  it('row shows joined region names', async () => {
    const w = await mountUsers()
    expect(w.text()).toContain('渝北区、江北区')
  })

  // Fix 1：区域富化（GET /employees）失败不得拖垮主列表——降级为无区域列（口径同 loadRegions）
  it('list still renders when region enrichment fails', async () => {
    http.get.mockImplementation((url) => {
      if (url === '/users') return Promise.resolve(USERS)
      if (url === '/employees') return Promise.reject(new Error('boom'))
      if (url === '/regions') return Promise.resolve(REGIONS)
      return Promise.resolve([])
    })
    const w = await mountUsers()
    expect(w.text()).toContain('张三')
    expect(w.text()).not.toContain('渝北区')
  })

  // Fix 2：跨部门兼任（R7）提交前本地拦截——不发起任何请求，避免「建档成功、补角色 422」半成品
  it('cross-department roles blocked locally without any request', async () => {
    const w = await mountUsers()
    await openCreateModal(w)
    const modal = createModal(w)
    await modal.find('input[placeholder="真实姓名"]').setValue('王五')
    await modal.find('input[placeholder="11 位手机号"]').setValue('13912345679')
    await modal.find('input[value="MAINT_TECH"]').setValue(true)
    await modal.find('input[value="INSTALLER"]').setValue(true)
    const ok = modal.findAll('button').find(b => b.text().includes('确认开通'))
    await ok.trigger('click')
    await flushPromises()
    expect(http.post).not.toHaveBeenCalled()
    expect(w.text()).toContain('跨部门')
  })

  it('resign posts heirId and toast uses backend migration count', async () => {
    http.post.mockImplementation((url) => {
      if (url === '/users/emp_1/resign') return Promise.resolve({ orders: 3, faults: 2, total: 5 })
      return Promise.resolve({})
    })
    const w = await mountUsers()
    const ui = useUiStore()
    await openRowAction(w, '离职转交')

    const drawer = w.find('.drawer')
    expect(drawer.exists(), '应打开离职转交抽屉').toBe(true)
    await drawer.find('select').setValue('emp_2')
    const confirm = drawer.findAll('button').find(b => b.text().includes('确认离职转交'))
    expect(confirm, '抽屉应有「确认离职转交」').toBeTruthy()
    await confirm.trigger('click')
    await flushPromises()

    expect(http.post).toHaveBeenCalledWith('/users/emp_1/resign', { heirId: 'emp_2' })
    const toastText = ui.toasts.map(t => t.msg).join(' | ')
    expect(toastText, '成功提示须使用后端返回的迁移数量').toContain('迁移工单 3 张')
    expect(toastText).toContain('急修单 2 条')
  })

  it('更多菜单按视口定位，避免被表格滚动容器裁切', async () => {
    const w = await mountUsers()
    await w.find('.more-menu button').trigger('click')
    await flushPromises()
    const panel = w.find('.more-panel')
    expect(panel.exists(), '应打开更多菜单').toBe(true)
    const style = panel.attributes('style') || ''
    expect(style, '面板应带视口坐标（fixed 定位）').toMatch(/top:\s*\d+px/)
    expect(style, '面板应带视口坐标（fixed 定位）').toMatch(/left:\s*\d+px/)
  })

  it('plain disable flow does not claim orders are transferred', async () => {
    const w = await mountUsers()
    await openRowAction(w, '停用账号')
    const modal = w.findAll('.modal').find(m => m.text().includes('停用账号'))
    expect(modal, '应打开停用账号弹窗').toBeTruthy()
    expect(modal.text()).not.toContain('转交给接手人')
    expect(modal.text()).not.toContain('转交主管')
    expect(modal.text()).toContain('离职转交')
  })

  async function openRowAction(w, actionText) {
    const more = w.find('.more-menu button')
    expect(more, '行操作应有「更多」菜单').toBeTruthy()
    await more.trigger('click')
    await flushPromises()
    const action = w.findAll('.more-panel button').find(b => b.text().includes(actionText))
    expect(action, `更多菜单应有「${actionText}」`).toBeTruthy()
    await action.trigger('click')
    await flushPromises()
  }
})

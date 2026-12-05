import { createRouter, createWebHashHistory } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import { resolveRoute } from './guard'
import AppShell from '../ui/AppShell.vue'

const LoginView = () => import('../views/LoginView.vue')
const DashboardView = () => import('../views/DashboardView.vue')
const ForbiddenView = () => import('../views/ForbiddenView.vue')
const NotFoundView = () => import('../views/NotFoundView.vue')
const OrgView = () => import('../views/OrgView.vue')
const UsersView = () => import('../views/UsersView.vue')
const RolesView = () => import('../views/RolesView.vue')
const ProjectsView = () => import('../views/ProjectsView.vue')
const UseUnitsView = () => import('../views/UseUnitsView.vue')
const ElevatorsView = () => import('../views/ElevatorsView.vue')
const ElevatorDetailView = () => import('../views/ElevatorDetailView.vue')
const HandoversView = () => import('../views/HandoversView.vue')
const PlansView = () => import('../views/PlansView.vue')
const RecordsView = () => import('../views/RecordsView.vue')
const DispatchView = () => import('../views/DispatchView.vue')
const OrderDetailView = () => import('../views/OrderDetailView.vue')
const StatsView = () => import('../views/StatsView.vue')
const ContractBillingView = () => import('../views/ContractBillingView.vue')
const AuditView = () => import('../views/AuditView.vue')
const MigrationIssuesView = () => import('../views/MigrationIssuesView.vue')
const SettingsView = () => import('../views/SettingsView.vue')
const ReadinessView = () => import('../views/ReadinessView.vue')
const FileGovernanceView = () => import('../views/FileGovernanceView.vue')
const FailedRecordsView = () => import('../views/FailedRecordsView.vue')
const UploadLogsView = () => import('../views/UploadLogsView.vue')
const RegisterWorkersView = () => import('../views/RegisterWorkersView.vue')
// 二期：监管与运营（数据来自 /admin/records、/reg/* 等真实接口）
const SyncView = () => import('../views/SyncView.vue')
const MsgTemplatesView = () => import('../views/MsgTemplatesView.vue')
const ReviewsView = () => import('../views/ReviewsView.vue')
const BoardView = () => import('../views/BoardView.vue')

export const routes = [
  { path: '/login', component: LoginView, meta: { public: true, title: '登录' } },
  { path: '/', component: AppShell, redirect: '/dashboard', children: [
    { path: 'dashboard', component: DashboardView, meta: { title: '工作台', group: '概览' } },
    { path: 'org', component: OrgView, meta: { title: '组织架构', group: '公司管理', perm: 'user:view' } },
    { path: 'users', component: UsersView, meta: { title: '账号管理', group: '公司管理', perm: 'user:view' } },
    { path: 'roles', component: RolesView, meta: { title: '角色权限', group: '公司管理', perm: 'role:assign' } },
    { path: 'grants', redirect: '/roles' },
    { path: 'projects', component: ProjectsView, meta: { title: '项目管理', group: '项目管理', perm: 'project:view', permByTab: { contracts: 'contract:view' } } },
    { path: 'contracts', redirect: '/projects?tab=contracts' },
    { path: 'billing', component: ContractBillingView, meta: { title: '收费账本', group: '项目管理', perm: 'contract:billing_view' } },
    { path: 'use-units', component: UseUnitsView, meta: { title: '使用单位档案', group: '公司管理', perm: 'client:edit' } },
    { path: 'elevators', component: ElevatorsView, meta: { title: '电梯台账', group: '电梯管理', perm: 'elevator:view' } },
    { path: 'elevator/:id', component: ElevatorDetailView, meta: { title: '电梯档案', group: '电梯管理', perm: 'elevator:view' } },
    { path: 'handovers', component: HandoversView, meta: { title: '移交管理', group: '维保管理', perm: 'handover:view' } },
    { path: 'plans', component: PlansView, meta: { title: '维保计划', group: '维保管理', perm: 'plan:view' } },
    { path: 'records', component: RecordsView, meta: { title: '记录单复核', group: '维保管理', perm: 'record:view' } },
    { path: 'dispatch', component: DispatchView, meta: { title: '工单调度', group: '维保管理', perm: 'order:view_pool' } },
    { path: 'order/:id', component: OrderDetailView, meta: { title: '工单详情', group: '急修报修', perm: 'order:view_pool' } },
    { path: 'stats', component: StatsView, meta: { title: '统计报表', group: '系统', perm: 'stats:view' } },
    { path: 'audit', component: AuditView, meta: { title: '审计日志', group: '系统', perm: 'audit:view' } },
    { path: 'migration-issues', component: MigrationIssuesView, meta: { title: '迁移核对', group: '系统', perm: 'audit:view' } },
    { path: 'settings', component: SettingsView, meta: { title: '系统配置', group: '系统', perm: 'config:manage', permByTab: { regions: 'region:view', templates: 'template:view' } } },
    { path: 'readiness', component: ReadinessView, meta: { title: '系统就绪', group: '系统', perm: 'config:manage' } },
    { path: 'file-governance', component: FileGovernanceView, meta: { title: '文件治理', group: '系统', perm: 'config:manage' } },
    { path: 'reports/failed', component: FailedRecordsView, meta: { title: '上报异常清单', group: '数据对接', perm: 'report:view' } },
    { path: 'reports/logs', component: UploadLogsView, meta: { title: '上报日志', group: '数据对接', perm: 'report:view' } },
    { path: 'regions', redirect: '/settings?tab=regions' },
    { path: 'templates', redirect: '/settings?tab=templates' },
    { path: 'register/workers', component: RegisterWorkersView, meta: { title: '平台登记人员', group: '数据对接', perm: 'platform:worker_view' } },
    { path: 'sync', component: SyncView, meta: { title: '监管平台同步', group: '数据对接', perm: 'report:view' } },
    { path: 'msg-templates', component: MsgTemplatesView, meta: { title: '消息模板', group: '监管与运营', perm: 'config:manage' } },
    { path: 'reviews', component: ReviewsView, meta: { title: '服务评价', group: '监管与运营', perm: 'stats:view' } }
  ] },
  // 大屏调度：独立全屏（原型 Views.board 不渲染侧栏/顶栏）
  { path: '/board', component: BoardView, meta: { title: '大屏调度', group: '监管与运营', perm: 'order:view_pool' } },
  { path: '/403', component: ForbiddenView, meta: { public: true, title: '无权限' } },
  { path: '/:pathMatch(.*)*', component: NotFoundView, meta: { public: true, title: '页面不存在' } }
]
// 开发态工具路由（仅 DEV，不进生产导航）
if (import.meta.env.DEV) {
  routes.splice(2, 0,
    { path: '/dev/components', component: () => import('../views/dev/ComponentsGallery.vue'), meta: { public: true, title: '组件廊' } }
  )
}
const router = createRouter({ history: createWebHashHistory(), routes })
router.beforeEach((to) => {
  const auth = useAuthStore()
  return resolveRoute(to, { token: auth.token, role: auth.role, roles: auth.roles })
})
router.afterEach((to) => {
  document.title = to.meta && to.meta.title ? `${to.meta.title} · 博威无纸化管理端` : '博威无纸化管理端'
})
export default router
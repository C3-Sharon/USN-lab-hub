import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import Layout from '@/layout/Index.vue'
import Login from '@/views/Login.vue'
import Dashboard from '@/views/Dashboard.vue'
import MemberManage from '@/views/admin/MemberManage.vue'
import AttendanceRecord from '@/views/admin/AttendanceRecord.vue'
import IotOverview from '@/views/iot/Overview.vue'
import IotDeviceList from '@/views/iot/DeviceList.vue'
import IotDeviceDetail from '@/views/iot/DeviceDetail.vue'
import IotAlertCenter from '@/views/iot/AlertCenter.vue'
import IotCommandConsole from '@/views/iot/CommandConsole.vue'
import IotProjects from '@/views/iot/Projects.vue'
import IotProjectDetail from '@/views/iot/ProjectDetail.vue'
import ProjectList from '@/views/projects/ProjectList.vue'
import ProjectDetail from '@/views/projects/ProjectDetail.vue'
import LearningList from '@/views/learning/LearningList.vue'
import LearningDetail from '@/views/learning/LearningDetail.vue'
import TemplateList from '@/views/experiment/TemplateList.vue'
import TemplateDetail from '@/views/experiment/TemplateDetail.vue'
import TemplateEditor from '@/views/experiment/TemplateEditor.vue'
import ExperimentRecordList from '@/views/experiment/RecordList.vue'
import ExperimentRecordEditor from '@/views/experiment/RecordEditor.vue'
import ExperimentRecordDetail from '@/views/experiment/RecordDetail.vue'
import CollectionPlanList from '@/views/collection/CollectionPlanList.vue'
import CollectionPlanDetail from '@/views/collection/CollectionPlanDetail.vue'
import CollectionBatchDetail from '@/views/collection/CollectionBatchDetail.vue'
import DataImportDetail from '@/views/collection/DataImportDetail.vue'
import ComponentList from '@/views/components/ComponentList.vue'
import ComponentDetail from '@/views/components/ComponentDetail.vue'
import ComponentEditor from '@/views/components/ComponentEditor.vue'
import SpecCandidates from '@/views/components/SpecCandidates.vue'
import CategoryManage from '@/views/components/CategoryManage.vue'
import ManufacturerManage from '@/views/components/ManufacturerManage.vue'
import ProcurementList from '@/views/procurement/ProcurementList.vue'
import ProcurementEditor from '@/views/procurement/ProcurementEditor.vue'
import ProcurementDetail from '@/views/procurement/ProcurementDetail.vue'
import ProcurementReceiptEditor from '@/views/procurement/ProcurementReceiptEditor.vue'
import ProcurementReceiptDetail from '@/views/procurement/ProcurementReceiptDetail.vue'
import ProcurementSettings from '@/views/procurement/ProcurementSettings.vue'
import InventoryIssueList from '@/views/inventory/InventoryIssueList.vue'
import InventoryIssueEditor from '@/views/inventory/InventoryIssueEditor.vue'
import InventoryIssueDetail from '@/views/inventory/InventoryIssueDetail.vue'
import InventoryIssueApprovals from '@/views/inventory/InventoryIssueApprovals.vue'
import InventoryFulfillments from '@/views/inventory/InventoryFulfillments.vue'
import InventoryMovements from '@/views/inventory/InventoryMovements.vue'
import InventoryIssueSettings from '@/views/inventory/InventoryIssueSettings.vue'
import AssetList from '@/views/assets/AssetList.vue'
import AssetDetail from '@/views/assets/AssetDetail.vue'
import AssetEditor from '@/views/assets/AssetEditor.vue'
import AssetLoanList from '@/views/assets/AssetLoanList.vue'
import AssetLoanDetail from '@/views/assets/AssetLoanDetail.vue'
import AssetLoanReturn from '@/views/assets/AssetLoanReturn.vue'
import AssetMaintenanceList from '@/views/assets/AssetMaintenanceList.vue'
import AssetMaintenanceDetail from '@/views/assets/AssetMaintenanceDetail.vue'
import AssetCategoryManage from '@/views/assets/AssetCategoryManage.vue'
import HardwareProductList from '@/views/hardware/HardwareProductList.vue'
import HardwareProductDetail from '@/views/hardware/HardwareProductDetail.vue'
import HardwareProductEditor from '@/views/hardware/HardwareProductEditor.vue'
import HardwareVersionDetail from '@/views/hardware/HardwareVersionDetail.vue'
import HardwareVersionEditor from '@/views/hardware/HardwareVersionEditor.vue'
import IotOperationLogs from '@/views/iot/OperationLogs.vue'
import IotPublic from '@/views/iot/PublicDisplay.vue'
import Pm001Live from '@/views/iot/Pm001Live.vue'
import Forbidden from '@/views/errors/Forbidden.vue'
import NotFound from '@/views/errors/NotFound.vue'
import { hasLogin, hasAnyRole, userStore } from '@/store/user'
import { ROLE } from '@/utils/permission'

const routes = [
  {
    path: '/login',
    name: 'Login',
    component: Login,
    meta: { public: true, title: '登录' }
  },
  {
    path: '/forbidden',
    name: 'Forbidden',
    component: Forbidden,
    meta: { public: true, title: '无权访问' }
  },
  {
    path: '/',
    component: Layout,
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'Dashboard',
        component: Dashboard,
        meta: { title: '个人工作台', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'members',
        name: 'MemberManage',
        component: MemberManage,
        meta: { title: '实验室成员管理', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER] }
      },
      {
        path: 'attendance',
        name: 'AttendanceRecord',
        component: AttendanceRecord,
        meta: { title: '考勤检查与导出', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER] }
      },
      {
        path: 'iot/overview',
        name: 'IotOverview',
        component: IotOverview,
        meta: { title: 'IoT 总览', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'iot/devices',
        name: 'IotDeviceList',
        component: IotDeviceList,
        meta: { title: '设备列表', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'iot/devices/:id',
        name: 'IotDeviceDetail',
        component: IotDeviceDetail,
        meta: { title: '设备详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'iot/alerts',
        name: 'IotAlertCenter',
        component: IotAlertCenter,
        meta: { title: '告警中心', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER] }
      },
      {
        path: 'iot/commands',
        name: 'IotCommandConsole',
        component: IotCommandConsole,
        meta: { title: '指令控制台', roles: [ROLE.SYSTEM_ADMIN] }
      },
      {
        path: 'iot/projects',
        name: 'IotProjects',
        component: IotProjects,
        meta: { title: '项目列表', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'iot/projects/:id',
        name: 'IotProjectDetail',
        component: IotProjectDetail,
        meta: { title: '项目详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'iot/logs',
        name: 'IotOperationLogs',
        component: IotOperationLogs,
        meta: { title: '操作日志', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER] }
      },
      {
        path: 'iot/pm001',
        name: 'Pm001Live',
        component: Pm001Live,
        meta: { title: 'PM-001 实时数据', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'projects',
        name: 'ProjectList',
        component: ProjectList,
        meta: { title: '项目工作台', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'projects/:id',
        name: 'ProjectDetail',
        component: ProjectDetail,
        meta: { title: '项目详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'learning',
        name: 'LearningList',
        component: LearningList,
        meta: { title: '学习实验台', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'learning/:id',
        name: 'LearningDetail',
        component: LearningDetail,
        meta: { title: '学习路线详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'experiment/templates',
        name: 'ExperimentTemplateList',
        component: TemplateList,
        meta: { title: '实验模板', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'experiment/templates/:id/editor/:versionId',
        name: 'ExperimentTemplateEditor',
        component: TemplateEditor,
        meta: { title: '模板编辑器', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'experiment/templates/:id',
        name: 'ExperimentTemplateDetail',
        component: TemplateDetail,
        meta: { title: '模板详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'experiment/records',
        name: 'ExperimentRecordList',
        component: ExperimentRecordList,
        meta: { title: '实验记录', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'experiment/records/new',
        name: 'ExperimentRecordCreate',
        component: ExperimentRecordEditor,
        meta: { title: '新建实验记录', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'experiment/records/:id/edit/:revisionId',
        name: 'ExperimentRecordEditor',
        component: ExperimentRecordEditor,
        meta: { title: '编辑实验记录', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'experiment/records/:id',
        name: 'ExperimentRecordDetail',
        component: ExperimentRecordDetail,
        meta: { title: '实验记录详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'projects/:id/collection',
        name: 'ProjectCollection',
        component: CollectionPlanList,
        meta: { title: '数据采集', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'collection/plans/:id',
        name: 'CollectionPlanDetail',
        component: CollectionPlanDetail,
        meta: { title: '采集计划详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'collection/batches/:id',
        name: 'CollectionBatchDetail',
        component: CollectionBatchDetail,
        meta: { title: '采集批次详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'collection/imports/:id',
        name: 'DataImportDetail',
        component: DataImportDetail,
        meta: { title: 'CSV 导入', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'components',
        name: 'ComponentList',
        component: ComponentList,
        meta: { title: '元器件目录', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'components/new',
        name: 'ComponentCreate',
        component: ComponentEditor,
        meta: { title: '新建元器件型号', roles: [ROLE.SYSTEM_ADMIN, ROLE.STOCK_KEEPER] }
      },
      {
        path: 'components/:id/edit',
        name: 'ComponentEdit',
        component: ComponentEditor,
        meta: { title: '编辑元器件型号', roles: [ROLE.SYSTEM_ADMIN, ROLE.STOCK_KEEPER] }
      },
      {
        path: 'components/:id/spec-candidates',
        name: 'ComponentSpecCandidates',
        component: SpecCandidates,
        meta: { title: '规格候选与确认', roles: [ROLE.SYSTEM_ADMIN, ROLE.STOCK_KEEPER, ROLE.TEACHER] }
      },
      {
        path: 'components/:id',
        name: 'ComponentDetail',
        component: ComponentDetail,
        meta: { title: '元器件详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'component-categories',
        name: 'ComponentCategories',
        component: CategoryManage,
        meta: { title: '元器件分类树', roles: [ROLE.SYSTEM_ADMIN, ROLE.STOCK_KEEPER, ROLE.TEACHER] }
      },
      {
        path: 'component-manufacturers',
        name: 'ComponentManufacturers',
        component: ManufacturerManage,
        meta: { title: '制造商管理', roles: [ROLE.SYSTEM_ADMIN, ROLE.STOCK_KEEPER, ROLE.TEACHER] }
      },
      {
        path: 'procurements',
        name: 'ProcurementList',
        component: ProcurementList,
        meta: { title: '采购单', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'procurements/new',
        name: 'ProcurementCreate',
        component: ProcurementEditor,
        meta: { title: '新建采购单', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'procurements/:id/edit',
        name: 'ProcurementEdit',
        component: ProcurementEditor,
        meta: { title: '编辑采购草稿', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'procurements/:id/approval',
        name: 'ProcurementApproval',
        component: ProcurementDetail,
        meta: { title: '采购审批', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'procurements/:id/receipts/new',
        name: 'ProcurementReceiptCreate',
        component: ProcurementReceiptEditor,
        meta: { title: '新建到货草稿', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'procurements/:id',
        name: 'ProcurementDetail',
        component: ProcurementDetail,
        meta: { title: '采购单详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'procurement-receipts/:id',
        name: 'ProcurementReceiptDetail',
        component: ProcurementReceiptDetail,
        meta: { title: '到货记录详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'procurement/settings',
        name: 'ProcurementSettings',
        component: ProcurementSettings,
        meta: { title: '采购审批策略', roles: [ROLE.SYSTEM_ADMIN] }
      },
      {
        path: 'inventory/issues',
        name: 'InventoryIssueList',
        component: InventoryIssueList,
        meta: { title: '库存领用', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'inventory/issues/new',
        name: 'InventoryIssueCreate',
        component: InventoryIssueEditor,
        meta: { title: '新建领用申请', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'inventory/issues/:id/edit',
        name: 'InventoryIssueEdit',
        component: InventoryIssueEditor,
        meta: { title: '编辑领用草稿', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'inventory/issues/:id',
        name: 'InventoryIssueDetail',
        component: InventoryIssueDetail,
        meta: { title: '领用申请详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'inventory/issue-approvals',
        name: 'InventoryIssueApprovals',
        component: InventoryIssueApprovals,
        meta: { title: '领用待审批', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER] }
      },
      {
        path: 'inventory/fulfillments',
        name: 'InventoryFulfillments',
        component: InventoryFulfillments,
        meta: { title: '领用发放队列', roles: [ROLE.SYSTEM_ADMIN, ROLE.STOCK_KEEPER] }
      },
      {
        path: 'inventory/movements',
        name: 'InventoryMovements',
        component: InventoryMovements,
        meta: { title: '库存流水', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'inventory/issue-settings',
        name: 'InventoryIssueSettings',
        component: InventoryIssueSettings,
        meta: { title: '领用审批策略', roles: [ROLE.SYSTEM_ADMIN] }
      },
      {
        path: 'assets',
        name: 'AssetList',
        component: AssetList,
        meta: { title: '实验室资产', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'assets/new',
        name: 'AssetCreate',
        component: AssetEditor,
        meta: { title: '新建资产', roles: [ROLE.SYSTEM_ADMIN, ROLE.STOCK_KEEPER] }
      },
      {
        path: 'assets/:id/edit',
        name: 'AssetEdit',
        component: AssetEditor,
        meta: { title: '编辑资产', roles: [ROLE.SYSTEM_ADMIN, ROLE.STOCK_KEEPER] }
      },
      {
        path: 'assets/:id',
        name: 'AssetDetail',
        component: AssetDetail,
        meta: { title: '资产详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'asset-loans',
        name: 'AssetLoanList',
        component: AssetLoanList,
        meta: { title: '借用队列', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'asset-loans/:id/return',
        name: 'AssetLoanReturn',
        component: AssetLoanReturn,
        meta: { title: '归还验收', roles: [ROLE.SYSTEM_ADMIN, ROLE.STOCK_KEEPER] }
      },
      {
        path: 'asset-loans/:id',
        name: 'AssetLoanDetail',
        component: AssetLoanDetail,
        meta: { title: '借用详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'asset-maintenances',
        name: 'AssetMaintenanceList',
        component: AssetMaintenanceList,
        meta: { title: '维护记录', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'asset-maintenances/:id',
        name: 'AssetMaintenanceDetail',
        component: AssetMaintenanceDetail,
        meta: { title: '维护详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'asset-categories',
        name: 'AssetCategoryManage',
        component: AssetCategoryManage,
        meta: { title: '资产分类', roles: [ROLE.SYSTEM_ADMIN, ROLE.STOCK_KEEPER] }
      },
      {
        path: 'hardware/products',
        name: 'HardwareProductList',
        component: HardwareProductList,
        meta: { title: '自研硬件产品', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'hardware/products/new',
        name: 'HardwareProductCreate',
        component: HardwareProductEditor,
        meta: { title: '新建硬件产品', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER] }
      },
      {
        path: 'hardware/products/:id/edit',
        name: 'HardwareProductEdit',
        component: HardwareProductEditor,
        meta: { title: '编辑硬件产品', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER] }
      },
      {
        path: 'hardware/products/:id',
        name: 'HardwareProductDetail',
        component: HardwareProductDetail,
        meta: { title: '硬件产品详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      },
      {
        path: 'hardware/products/:productId/versions/new',
        name: 'HardwareVersionCreate',
        component: HardwareVersionEditor,
        meta: { title: '新建硬件版本', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER] }
      },
      {
        path: 'hardware/versions/:id/edit',
        name: 'HardwareVersionEdit',
        component: HardwareVersionEditor,
        meta: { title: '编辑硬件版本', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER] }
      },
      {
        path: 'hardware/versions/:id',
        name: 'HardwareVersionDetail',
        component: HardwareVersionDetail,
        meta: { title: '硬件版本详情', roles: [ROLE.SYSTEM_ADMIN, ROLE.TEACHER, ROLE.STOCK_KEEPER, ROLE.MEMBER] }
      }
    ]
  },
  {
    path: '/iot/public',
    name: 'IotPublic',
    component: IotPublic,
    meta: { public: true, title: '公开项目展示' }
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'NotFound',
    component: NotFound,
    meta: { public: true, title: '页面未找到' }
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach((to) => {
  if (to.meta.public) return true
  if (!hasLogin()) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (Array.isArray(to.meta.roles) && to.meta.roles.length) {
    if (!hasAnyRole(to.meta.roles)) {
      ElMessage.warning('当前账号无权访问该页面')
      return { path: '/dashboard', query: { denied: to.fullPath } }
    }
  }
  return true
})

export default router

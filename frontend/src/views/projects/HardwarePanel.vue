<template>
  <div class="hardware-panel">
    <div class="hardware-panel__toolbar">
      <span class="muted text-help">共 {{ products.length }} 个硬件产品</span>
      <el-button v-if="canManage" type="primary" :icon="Plus" @click="openCreate">
        新建产品
      </el-button>
    </div>

    <RegionState :state="state" variant="table" :error-message="error" @retry="loadProducts">
      <el-table :data="products" size="small" empty-text="暂无硬件产品" @row-click="openDetail">
        <el-table-column label="编号" prop="code" width="140" />
        <el-table-column label="名称" prop="name" min-width="180" />
        <el-table-column label="分类" prop="category" width="140" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="productStatusMeta(row.status).tagType" size="small" effect="light">
              {{ productStatusMeta(row.status).label }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="版本" prop="version" width="80" />
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click.stop="openDetail(row)">详情</el-button>
            <el-button v-if="canManage && row.status === PRODUCT_STATUS.ACTIVE" link type="primary" size="small" @click.stop="openEdit(row)">编辑</el-button>
            <el-button v-if="canDecide && row.status === PRODUCT_STATUS.ACTIVE" link type="danger" size="small" @click.stop="archiveProduct(row)">归档</el-button>
          </template>
        </el-table-column>
      </el-table>
    </RegionState>

    <el-drawer
      v-model="detailVisible"
      :title="detailProduct?.name || '硬件产品'"
      size="720px"
      destroy-on-close
    >
      <div v-if="detailProduct" class="product-detail">
        <div class="product-detail__head">
          <div>
            <span class="code">{{ detailProduct.code }}</span>
            <el-tag :type="productStatusMeta(detailProduct.status).tagType" size="small" effect="light">
              {{ productStatusMeta(detailProduct.status).label }}
            </el-tag>
          </div>
          <span class="muted text-help">分类：{{ detailProduct.category || '--' }} · 团队：{{ detailProduct.teamName || '--' }}</span>
        </div>
        <p class="product-detail__summary">{{ detailProduct.summary || '暂无简介' }}</p>

        <el-divider content-position="left">产品图片</el-divider>
        <div class="image-strip">
          <div v-for="img in detailProduct.images" :key="img.mediaId" class="image-item">
            <img v-if="imageUrls[img.mediaId]" :src="imageUrls[img.mediaId]" :alt="img.originalFileName || ''" />
            <div v-else class="image-placeholder"><el-icon><Picture /></el-icon></div>
            <el-tag size="small" effect="plain">{{ img.role === 'PRIMARY' ? '主图' : '图集' }}</el-tag>
            <el-button
              v-if="canManage && detailProduct.status === PRODUCT_STATUS.ACTIVE"
              link
              type="danger"
              size="small"
              @click="removeProductImage(img)"
            >删除</el-button>
          </div>
          <el-upload
            v-if="canManage && detailProduct.status === PRODUCT_STATUS.ACTIVE"
            :show-file-list="false"
            :auto-upload="false"
            accept=".jpg,.jpeg,.png"
            :on-change="onProductImageChange"
          >
            <el-button :icon="Upload">上传图片</el-button>
          </el-upload>
        </div>

        <el-divider content-position="left">版本</el-divider>
        <div class="versions-toolbar">
          <el-button v-if="canManage && detailProduct.status === PRODUCT_STATUS.ACTIVE" type="primary" plain :icon="Plus" @click="openCreateVersion">新建版本</el-button>
        </div>
        <el-table :data="detailVersions" size="small" empty-text="暂无版本" @row-click="selectVersion">
          <el-table-column label="版本号" prop="versionNo" width="120" />
          <el-table-column label="代号" prop="codename" width="140">
            <template #default="{ row }">{{ row.codename || '--' }}</template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="versionStatusMeta(row.status).tagType" size="small" effect="light">
                {{ versionStatusMeta(row.status).label }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="版本" prop="version" width="70" />
          <el-table-column label="操作" width="220" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" size="small" @click.stop="openTrace(row)">追溯</el-button>
              <el-button v-if="canDecide && row.status === VERSION_STATUS.DRAFT" link type="primary" size="small" @click.stop="publishVersion(row)">发布</el-button>
              <el-button v-if="canDecide && row.status === VERSION_STATUS.PUBLISHED" link type="warning" size="small" @click.stop="deprecateVersion(row)">废弃</el-button>
            </template>
          </el-table-column>
        </el-table>

        <template v-if="selectedVersion">
          <el-divider content-position="left">版本附件 · {{ selectedVersion.versionNo }}</el-divider>
          <div class="attachment-toolbar">
            <el-select v-model="attachmentKind" size="small" style="width: 140px">
              <el-option v-for="(meta, kind) in ATTACHMENT_KIND_META" :key="kind" :label="meta.label" :value="kind" />
            </el-select>
            <el-upload
              v-if="canManage && detailProduct.status === PRODUCT_STATUS.ACTIVE && selectedVersion.status === VERSION_STATUS.DRAFT"
              :show-file-list="false"
              :auto-upload="false"
              :on-change="onAttachmentChange"
            >
              <el-button :icon="Upload">上传附件</el-button>
            </el-upload>
          </div>
          <el-table :data="selectedVersion.attachments || []" size="small" empty-text="暂无附件">
            <el-table-column label="类型" width="120">
              <template #default="{ row }">{{ attachmentKindMeta(row.kind).label }}</template>
            </el-table-column>
            <el-table-column label="文件名" prop="fileName" min-width="180" />
            <el-table-column label="大小" width="100">
              <template #default="{ row }">{{ formatBytes(row.sizeBytes) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="140" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click.stop="downloadAttachment(row)">下载</el-button>
                <el-button
                  v-if="canManage && detailProduct.status === PRODUCT_STATUS.ACTIVE && selectedVersion.status === VERSION_STATUS.DRAFT"
                  link
                  type="danger"
                  size="small"
                  @click.stop="removeAttachment(row)"
                >删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </template>

        <el-divider content-position="left">项目选用版本</el-divider>
        <div class="links-toolbar">
          <span class="muted text-help">已选用 {{ detailLinks.length }} 个版本</span>
          <el-button v-if="canDecide" type="primary" plain :icon="Plus" @click="openLinkDialog">选用版本</el-button>
        </div>
        <el-table :data="detailLinks" size="small" empty-text="尚未选用任何版本">
          <el-table-column label="版本号" prop="versionNo" width="140" />
          <el-table-column label="代号" prop="codename" width="140">
            <template #default="{ row }">{{ row.codename || '--' }}</template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="versionStatusMeta(row.status).tagType" size="small" effect="light">
                {{ versionStatusMeta(row.status).label }}
              </el-tag>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </el-drawer>

    <el-dialog v-model="productDialogVisible" :title="editingProduct ? '编辑产品' : '新建产品'" width="520px">
      <el-form :model="productForm" label-width="80px">
        <el-form-item v-if="!editingProduct" label="编号" required>
          <el-input v-model="productForm.code" placeholder="如 CTRL-1" />
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="productForm.name" />
        </el-form-item>
        <el-form-item label="分类" required>
          <el-input v-model="productForm.category" placeholder="如 控制板" />
        </el-form-item>
        <el-form-item label="负责人" required>
          <el-select v-model="productForm.ownerId" placeholder="选择项目成员" style="width: 100%">
            <el-option v-for="m in members" :key="m.userId" :label="m.name" :value="m.userId" />
          </el-select>
        </el-form-item>
        <el-form-item label="团队">
          <el-input v-model="productForm.teamName" />
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="productForm.summary" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="productDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveProduct">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="versionDialogVisible" title="新建版本" width="420px">
      <el-form :model="versionForm" label-width="80px">
        <el-form-item label="版本号" required>
          <el-input v-model="versionForm.versionNo" placeholder="如 V1.0" />
        </el-form-item>
        <el-form-item label="代号">
          <el-input v-model="versionForm.codename" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="versionDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveVersion">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="linkDialogVisible" title="选用版本" width="480px">
      <el-select v-model="linkVersionId" placeholder="选择已发布版本" style="width: 100%">
        <el-option v-for="v in publishedVersions" :key="v.id" :label="versionLabel(v)" :value="v.id" />
      </el-select>
      <template #footer>
        <el-button @click="linkDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveLink">选用</el-button>
      </template>
    </el-dialog>

    <FabricationTracePanel
      v-model="traceVisible"
      :project-id="project.id"
      :product-id="detailProduct?.id || ''"
      :version-id="traceVersion?.id || ''"
      :version-no="traceVersion?.versionNo || ''"
      :version-status="traceVersion?.status || ''"
      :project-role="myRole"
      :product-status="detailProduct?.status || 'ACTIVE'"
      :project-status="project.status || ''"
      :version-linked="isVersionLinked(traceVersion)"
      :attachments="traceVersion?.attachments || []"
    />
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Picture, Upload } from '@element-plus/icons-vue'
import RegionState from '@/components/RegionState.vue'
import FabricationTracePanel from './FabricationTracePanel.vue'
import {
  listHardwareProducts,
  createHardwareProduct,
  getHardwareProduct,
  updateHardwareProduct,
  archiveHardwareProduct,
  listHardwareVersions,
  createHardwareVersion,
  publishHardwareVersion,
  deprecateHardwareVersion,
  listHardwareLinks,
  createHardwareLink,
  uploadProductImage,
  deleteProductImage,
  getProductImageContent,
  uploadVersionAttachment,
  deleteVersionAttachment,
  downloadVersionAttachment,
  canManageHardware,
  canDecideHardware,
  productStatusMeta,
  versionStatusMeta,
  attachmentKindMeta,
  PRODUCT_STATUS,
  VERSION_STATUS,
  ATTACHMENT_KIND_META
} from '@/api/hardwareProduct'
import { createIdempotencyKey } from '@/utils/idempotency'
import { notifyApiError } from '@/utils/apiError'

const props = defineProps({
  project: { type: Object, required: true }
})

const myRole = computed(() => props.project?.myRole)
const canManage = computed(() => canManageHardware(myRole.value))
const canDecide = computed(() => canDecideHardware(myRole.value))
const members = computed(() => props.project?.members || [])

const products = ref([])
const loading = ref(false)
const error = ref('')
const saving = ref(false)

const detailVisible = ref(false)
const detailProduct = ref(null)
const detailVersions = ref([])
const detailLinks = ref([])
const selectedVersion = ref(null)
const imageUrls = reactive({})
const attachmentKind = ref('PCB')

// W51 追溯：从版本行进入 BOM / 打板单 / 规则 / 裸板批次
const traceVisible = ref(false)
const traceVersion = ref(null)

const productDialogVisible = ref(false)
const editingProduct = ref(null)
const productForm = reactive({ code: '', name: '', category: '', ownerId: null, teamName: '', summary: '' })

const versionDialogVisible = ref(false)
const versionForm = reactive({ versionNo: '', codename: '' })

const linkDialogVisible = ref(false)
const linkVersionId = ref(null)
const publishedVersions = ref([])

const state = computed(() => {
  if (error.value) return 'error'
  if (loading.value && !products.value.length) return 'loading'
  if (!loading.value && !products.value.length) return 'empty'
  return 'success'
})

function formatBytes(n) {
  if (n == null) return '--'
  if (n < 1024) return `${n} B`
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KiB`
  return `${(n / 1024 / 1024).toFixed(1)} MiB`
}

function versionLabel(v) {
  return `${v.versionNo}${v.codename ? ` · ${v.codename}` : ''}`
}

async function loadProducts() {
  loading.value = true
  error.value = ''
  try {
    products.value = await listHardwareProducts(props.project.id)
  } catch (err) {
    error.value = err?.msg || err?.message || '硬件产品加载失败'
  } finally {
    loading.value = false
  }
}

async function loadDetail(productId) {
  try {
    detailProduct.value = await getHardwareProduct(props.project.id, productId)
    detailVersions.value = await listHardwareVersions(props.project.id, productId)
    detailLinks.value = await listHardwareLinks(props.project.id)
    selectedVersion.value = null
    await loadImageUrls(detailProduct.value.images || [])
  } catch (err) {
    notifyApiError(err)
  }
}

async function loadImageUrls(images) {
  Object.keys(imageUrls).forEach((key) => {
    if (imageUrls[key]) URL.revokeObjectURL(imageUrls[key])
    delete imageUrls[key]
  })
  for (const img of images || []) {
    try {
      imageUrls[img.mediaId] = await getProductImageContent(props.project.id, detailProduct.value.id, img.mediaId)
    } catch {
      imageUrls[img.mediaId] = ''
    }
  }
}

function openDetail(row) {
  detailVisible.value = true
  loadDetail(row.id)
}

function openCreate() {
  editingProduct.value = null
  Object.assign(productForm, { code: '', name: '', category: '', ownerId: null, teamName: '', summary: '' })
  productDialogVisible.value = true
}

function openEdit(row) {
  editingProduct.value = row
  Object.assign(productForm, {
    code: row.code,
    name: row.name,
    category: row.category,
    ownerId: row.ownerId,
    teamName: row.teamName || '',
    summary: row.summary || ''
  })
  productDialogVisible.value = true
}

async function saveProduct() {
  saving.value = true
  try {
    const key = createIdempotencyKey('hw-product')
    if (editingProduct.value) {
      const updated = await updateHardwareProduct(
        props.project.id,
        editingProduct.value.id,
        {
          name: productForm.name,
          category: productForm.category,
          ownerId: productForm.ownerId,
          teamName: productForm.teamName || null,
          summary: productForm.summary || null
        },
        key,
        editingProduct.value.version
      )
      ElMessage.success('产品已更新')
      if (detailVisible.value && detailProduct.value?.id === editingProduct.value.id) {
        await loadDetail(editingProduct.value.id)
      } else {
        await loadProducts()
      }
      editingProduct.value = updated
    } else {
      await createHardwareProduct(props.project.id, {
        code: productForm.code,
        name: productForm.name,
        category: productForm.category,
        ownerId: productForm.ownerId,
        teamName: productForm.teamName || null,
        summary: productForm.summary || null
      }, key)
      ElMessage.success('产品已创建')
      await loadProducts()
    }
    productDialogVisible.value = false
  } catch (err) {
    notifyApiError(err)
  } finally {
    saving.value = false
  }
}

async function archiveProduct(row) {
  try {
    await ElMessageBox.confirm(`归档后「${row.name}」将不可新增版本或选用，且不可恢复。`, '归档产品', {
      confirmButtonText: '归档',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  try {
    await archiveHardwareProduct(props.project.id, row.id, createIdempotencyKey('hw-archive'), row.version)
    ElMessage.success('产品已归档')
    await loadProducts()
    if (detailProduct.value?.id === row.id) await loadDetail(row.id)
  } catch (err) {
    notifyApiError(err)
  }
}

function openCreateVersion() {
  Object.assign(versionForm, { versionNo: '', codename: '' })
  versionDialogVisible.value = true
}

async function saveVersion() {
  saving.value = true
  try {
    await createHardwareVersion(props.project.id, detailProduct.value.id, {
      versionNo: versionForm.versionNo,
      codename: versionForm.codename || null
    }, createIdempotencyKey('hw-version'))
    ElMessage.success('版本已创建')
    versionDialogVisible.value = false
    await loadDetail(detailProduct.value.id)
  } catch (err) {
    notifyApiError(err)
  } finally {
    saving.value = false
  }
}

function selectVersion(row) {
  selectedVersion.value = row
}

function openTrace(row) {
  traceVersion.value = row
  traceVisible.value = true
}

// 版本是否已显式关联本项目（W49 选用清单，HardwareLinkVO.hardwareVersionId）
function isVersionLinked(version) {
  if (!version) return false
  return detailLinks.value.some((l) => Number(l.hardwareVersionId) === Number(version.id))
}

async function publishVersion(row) {
  try {
    await publishHardwareVersion(props.project.id, detailProduct.value.id, row.id, createIdempotencyKey('hw-publish'), row.version)
    ElMessage.success('版本已发布')
    await loadDetail(detailProduct.value.id)
  } catch (err) {
    notifyApiError(err)
  }
}

async function deprecateVersion(row) {
  try {
    await ElMessageBox.confirm(`废弃后「${row.versionNo}」将保留关联供回查，但不可再被新项目选用。`, '废弃版本', {
      confirmButtonText: '废弃',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  try {
    await deprecateHardwareVersion(props.project.id, detailProduct.value.id, row.id, createIdempotencyKey('hw-deprecate'), row.version)
    ElMessage.success('版本已废弃')
    await loadDetail(detailProduct.value.id)
  } catch (err) {
    notifyApiError(err)
  }
}

async function onProductImageChange(uploadFile) {
  const file = uploadFile?.raw
  if (!file) return
  try {
    await uploadProductImage(props.project.id, detailProduct.value.id, file, createIdempotencyKey('hw-image'), detailProduct.value.version)
    ElMessage.success('图片已上传')
    await loadDetail(detailProduct.value.id)
  } catch (err) {
    notifyApiError(err)
  }
}

async function removeProductImage(img) {
  try {
    await deleteProductImage(props.project.id, detailProduct.value.id, img.mediaId, createIdempotencyKey('hw-image-del'), detailProduct.value.version)
    ElMessage.success('图片已删除')
    await loadDetail(detailProduct.value.id)
  } catch (err) {
    notifyApiError(err)
  }
}

async function onAttachmentChange(uploadFile) {
  const file = uploadFile?.raw
  if (!file) return
  try {
    await uploadVersionAttachment(
      props.project.id,
      detailProduct.value.id,
      selectedVersion.value.id,
      file,
      attachmentKind.value,
      createIdempotencyKey('hw-attachment'),
      selectedVersion.value.version
    )
    ElMessage.success('附件已上传')
    await loadDetail(detailProduct.value.id)
  } catch (err) {
    notifyApiError(err)
  }
}

async function removeAttachment(row) {
  try {
    await deleteVersionAttachment(
      props.project.id,
      detailProduct.value.id,
      selectedVersion.value.id,
      row.mediaId,
      createIdempotencyKey('hw-attachment-del'),
      selectedVersion.value.version
    )
    ElMessage.success('附件已删除')
    await loadDetail(detailProduct.value.id)
  } catch (err) {
    notifyApiError(err)
  }
}

async function downloadAttachment(row) {
  try {
    const { blob, fileName } = await downloadVersionAttachment(props.project.id, detailProduct.value.id, selectedVersion.value.id, row.mediaId)
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = fileName
    link.click()
    URL.revokeObjectURL(url)
  } catch (err) {
    notifyApiError(err)
  }
}

async function openLinkDialog() {
  linkVersionId.value = null
  publishedVersions.value = []
  linkDialogVisible.value = true
  try {
    const all = await Promise.all(products.value.map((p) => listHardwareVersions(props.project.id, p.id)))
    publishedVersions.value = all
      .flat()
      .filter((v) => v.status === VERSION_STATUS.PUBLISHED)
      .map((v) => ({ ...v, productCode: products.value.find((p) => p.id === v.productId)?.code }))
  } catch (err) {
    notifyApiError(err)
  }
}

async function saveLink() {
  if (!linkVersionId.value) return
  saving.value = true
  try {
    await createHardwareLink(props.project.id, linkVersionId.value, createIdempotencyKey('hw-link'))
    ElMessage.success('已选用版本')
    linkDialogVisible.value = false
    await loadDetail(detailProduct.value.id)
  } catch (err) {
    notifyApiError(err)
  } finally {
    saving.value = false
  }
}

onMounted(() => loadProducts())

onBeforeUnmount(() => {
  Object.values(imageUrls).forEach((url) => {
    if (url) URL.revokeObjectURL(url)
  })
})
</script>

<style scoped>
.hardware-panel {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-4);
}

.hardware-panel__toolbar,
.versions-toolbar,
.attachment-toolbar,
.links-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--usn-space-3);
  flex-wrap: wrap;
}

.product-detail {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}

.product-detail__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--usn-space-3);
  flex-wrap: wrap;
}

.product-detail__head > div {
  display: flex;
  align-items: center;
  gap: var(--usn-space-2);
}

.code {
  font-family: 'Courier New', monospace;
  font-size: 14px;
  font-weight: 600;
  color: var(--usn-ink-700);
}

.product-detail__summary {
  margin: 0;
  font-size: var(--usn-font-size-help);
  color: var(--usn-ink-500);
  line-height: 1.5;
}

.image-strip {
  display: flex;
  align-items: center;
  gap: var(--usn-space-3);
  flex-wrap: wrap;
}

.image-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}

.image-item img,
.image-placeholder {
  width: 96px;
  height: 72px;
  object-fit: cover;
  border-radius: var(--usn-radius-sm);
  border: 1px solid var(--usn-line);
}

.image-placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--usn-ink-400);
  background: var(--usn-surface);
}
</style>

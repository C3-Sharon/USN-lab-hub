<template>
  <div class="category-page">
    <header class="page-header">
      <div>
        <h1 class="page-title">资产分类</h1>
        <p class="text-help muted">资产使用独立分类，不复用元器件分类；编码创建后不可修改，存在在库/借出/维护资产时不能停用。</p>
      </div>
      <div class="page-header__actions">
        <el-button plain :icon="Back" @click="router.push('/assets')">返回资产</el-button>
        <el-button v-if="canManageAssets()" type="primary" :icon="Plus" @click="openCreate">新建分类</el-button>
      </div>
    </header>

    <MockStateBanner />

    <RegionState v-if="!canManageAssets()" state="permission" variant="section" description="当前账号无权维护资产分类" sub-title="仅系统管理员与库存管理员可维护分类" />

    <RegionState v-else-if="loading" state="loading" variant="section" description="正在加载资产分类" />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="资产分类加载失败"
      :error-message="loadError"
      @retry="load"
    />

    <section v-else class="data-panel">
      <header class="list-panel__header">
        <div>
          <h2 class="section-title">分类列表</h2>
          <p class="text-help muted">共 {{ categories.length }} 个分类 · 最多 2 级</p>
        </div>
      </header>

      <div v-if="!categories.length" class="empty-block">
        <el-empty description="暂无资产分类">
          <el-button type="primary" @click="openCreate">新建分类</el-button>
        </el-empty>
      </div>

      <el-table v-else :data="categories" row-key="id" stripe size="small">
        <el-table-column label="编码" min-width="160">
          <template #default="{ row }"><code>{{ row.code }}</code></template>
        </el-table-column>
        <el-table-column label="名称" min-width="160">
          <template #default="{ row }">
            <span :style="{ paddingLeft: row.parentId ? '16px' : '0' }">{{ row.name }}</span>
          </template>
        </el-table-column>
        <el-table-column label="上级" width="140">
          <template #default="{ row }">{{ parentName(row.parentId) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="categoryStatusMeta(row.status).tagType" size="small">{{ categoryStatusMeta(row.status).label }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="排序" width="90" align="center" prop="sortOrder" />
        <el-table-column label="version" width="90" align="center">
          <template #default="{ row }">v{{ row.version }}</template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button text type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button
              v-if="row.status === 'ACTIVE'"
              text
              type="warning"
              size="small"
              @click="deactivate(row)"
            >停用</el-button>
            <el-button v-else text type="success" size="small" @click="restore(row)">恢复</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="dialogVisible" :title="editing ? '编辑分类' : '新建分类'" width="480px">
      <el-form :model="form" label-width="90px">
        <el-form-item label="编码" required>
          <el-input v-model="form.code" :disabled="editing" maxlength="32" placeholder="如 OSCILLOSCOPE" />
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="form.name" maxlength="60" />
        </el-form-item>
        <el-form-item label="上级分类">
          <el-select v-model="form.parentId" clearable placeholder="可留空" style="width: 100%">
            <el-option
              v-for="category in parentOptions"
              :key="category.id"
              :label="category.name"
              :value="category.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sortOrder" :min="0" :max="9999" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Back, Plus } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import {
  canManageAssets,
  categoryStatusMeta,
  createAssetCategory,
  deactivateAssetCategory,
  listAssetCategories,
  restoreAssetCategory,
  updateAssetCategory
} from '@/api/assetLoanMaintenance'
import { promptVersionConflict, normalizeApiError, notifyApiError, isAssetVersionConflict } from '@/utils/apiError'
import { createIdempotencyKey } from '@/utils/idempotency'

const router = useRouter()

const loading = ref(false)
const loadError = ref('')
const saving = ref(false)
const categories = ref([])
const dialogVisible = ref(false)
const editing = ref(null)

const form = reactive({
  code: '',
  name: '',
  parentId: '',
  sortOrder: 100
})

const parentOptions = computed(() => categories.value.filter(
  (item) => item.parentId == null && (!editing.value || item.id !== editing.value.id)
))

function parentName(parentId) {
  if (!parentId) return '—'
  const parent = categories.value.find((item) => item.id === Number(parentId))
  return parent ? parent.name : `#${parentId}`
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const response = await listAssetCategories()
    categories.value = response?.items || []
  } catch (error) {
    loadError.value = normalizeApiError(error).msg
    notifyApiError(error)
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editing.value = null
  form.code = ''
  form.name = ''
  form.parentId = ''
  form.sortOrder = 100
  dialogVisible.value = true
}

function openEdit(row) {
  editing.value = row
  form.code = row.code
  form.name = row.name
  form.parentId = row.parentId ?? ''
  form.sortOrder = row.sortOrder
  dialogVisible.value = true
}

async function save() {
  if (!editing.value && !/^[A-Z][A-Z0-9_]{1,31}$/.test(form.code)) {
    ElMessage.warning('编码需符合 [A-Z][A-Z0-9_]{1,31}')
    return
  }
  if (!form.name || form.name.trim().length < 2) {
    ElMessage.warning('名称至少 2 个字符')
    return
  }
  saving.value = true
  try {
    if (editing.value) {
      await updateAssetCategory(editing.value.id, {
        version: editing.value.version,
        name: form.name,
        sortOrder: form.sortOrder
      }, createIdempotencyKey('w47-category-update'))
    } else {
      await createAssetCategory({
        code: form.code,
        name: form.name,
        parentId: form.parentId === '' ? null : form.parentId,
        sortOrder: form.sortOrder
      }, createIdempotencyKey('w47-category-create'))
    }
    dialogVisible.value = false
    ElMessage.success('分类已保存')
    load()
  } catch (error) {
    if (isAssetVersionConflict(error)) {
      promptVersionConflict(load)
    } else {
      notifyApiError(error)
    }
  } finally {
    saving.value = false
  }
}

async function deactivate(row) {
  try {
    await ElMessageBox.confirm(`确认停用分类「${row.name}」？存在在库/借出/维护资产时会被拒绝。`, '停用分类', {
      type: 'warning',
      confirmButtonText: '确认停用',
      cancelButtonText: '取消'
    })
    await deactivateAssetCategory(row.id, { version: row.version }, createIdempotencyKey('w47-category-deactivate'))
    ElMessage.success('分类已停用')
    load()
  } catch (error) {
    if (error === 'cancel' || error === 'close') return
    if (isAssetVersionConflict(error)) {
      promptVersionConflict(load)
    } else {
      notifyApiError(error)
    }
  }
}

async function restore(row) {
  try {
    await restoreAssetCategory(row.id, { version: row.version }, createIdempotencyKey('w47-category-restore'))
    ElMessage.success('分类已恢复')
    load()
  } catch (error) {
    if (isAssetVersionConflict(error)) {
      promptVersionConflict(load)
    } else {
      notifyApiError(error)
    }
  }
}

onMounted(load)
</script>

<style scoped>
.category-page {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}
</style>

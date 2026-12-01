<template>
  <div class="asset-editor-page">
    <header class="page-header">
      <div>
        <h1 class="page-title">{{ isEdit ? '编辑资产' : '新建资产' }}</h1>
        <p class="text-help muted">资产编号由后端生成且不可修改；已有借还/维护/审计记录不可物理删除。</p>
      </div>
      <div class="page-header__actions">
        <el-button plain @click="router.back()">返回</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </div>
    </header>

    <MockStateBanner />

    <RegionState v-if="!canManageAssets()" state="permission" variant="section" description="当前账号无权创建或编辑资产" sub-title="仅系统管理员与库存管理员可维护资产档案" />

    <RegionState v-else-if="loading" state="loading" variant="section" description="正在加载资产" />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="资产加载失败"
      :error-message="loadError"
      @retry="load"
    />

    <section v-else class="data-panel editor-panel">
      <el-form :model="form" label-width="120px" class="editor-form">
        <div class="editor-grid">
          <el-form-item label="资产名称" required>
            <el-input v-model="form.name" maxlength="120" show-word-limit placeholder="2-120 字符" />
          </el-form-item>
          <el-form-item label="资产分类" required>
            <el-select v-model="form.categoryId" placeholder="选择启用中的分类" style="width: 100%">
              <el-option v-for="category in activeCategories" :key="category.id" :label="`${category.name}（${category.code}）`" :value="category.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="型号">
            <el-input v-model="form.model" maxlength="120" placeholder="未知可留空" />
          </el-form-item>
          <el-form-item label="序列号">
            <el-input v-model="form.serialNo" maxlength="120" placeholder="非空值唯一，可留空" />
          </el-form-item>
          <el-form-item label="存放位置" required>
            <el-input v-model="form.location" maxlength="200" placeholder="如 A201-仪器柜-03" />
          </el-form-item>
          <el-form-item label="责任人" required>
            <el-input v-model="form.responsibleUserId" placeholder="有效用户 ID" />
          </el-form-item>
          <el-form-item label="资产来源" required>
            <el-select v-model="form.purchaseSource" style="width: 100%">
              <el-option v-for="(meta, value) in PURCHASE_SOURCE_META" :key="value" :label="meta.label" :value="value" />
            </el-select>
          </el-form-item>
          <el-form-item label="采购日期">
            <el-date-picker v-model="form.purchaseDate" type="date" value-format="YYYY-MM-DD" placeholder="不得晚于今天" style="width: 100%" />
          </el-form-item>
          <el-form-item label="采购价 (CNY)">
            <el-input v-model="form.purchasePrice" placeholder="仅管理员/老师/库管可见" />
          </el-form-item>
          <el-form-item label="关联项目">
            <el-input v-model="form.projectId" placeholder="可选，项目 ID；只扩展可见范围" />
          </el-form-item>
        </div>

        <el-form-item v-if="form.purchaseSource !== 'PURCHASE'" label="来源说明" required>
          <el-input v-model="form.purchaseSourceNote" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="捐赠/调拨/自制/其他来源需说明" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.notes" type="textarea" :rows="3" maxlength="2000" show-word-limit />
        </el-form-item>

        <el-alert type="info" :closable="false" show-icon title="资产状态不能通过编辑修改，只能通过借用、交接、归还、维护、退役、遗失等命令流转。" />
      </el-form>
    </section>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import MockStateBanner from '@/components/MockStateBanner.vue'
import RegionState from '@/components/RegionState.vue'
import {
  PURCHASE_SOURCE_META,
  canManageAssets,
  createAsset,
  getAsset,
  listAssetCategories,
  updateAsset
} from '@/api/assetLoanMaintenance'
import { normalizeApiError, notifyApiError, promptVersionConflict, isAssetVersionConflict } from '@/utils/apiError'
import { createIdempotencyKey } from '@/utils/idempotency'

const route = useRoute()
const router = useRouter()

const isEdit = computed(() => Boolean(route.params.id))
const loading = ref(false)
const loadError = ref('')
const saving = ref(false)
const categories = ref([])
const assetVersion = ref(null)

const form = reactive({
  name: '',
  categoryId: '',
  model: '',
  serialNo: '',
  location: '',
  responsibleUserId: '',
  purchaseSource: 'PURCHASE',
  purchaseSourceNote: '',
  purchaseDate: '',
  purchasePrice: '',
  projectId: '',
  notes: ''
})

const activeCategories = computed(() => categories.value.filter((item) => item.status === 'ACTIVE'))

async function loadCategories() {
  try {
    const response = await listAssetCategories()
    categories.value = response?.items || []
  } catch {
    categories.value = []
  }
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const asset = await getAsset(route.params.id)
    assetVersion.value = asset.version
    Object.assign(form, {
      name: asset.name,
      categoryId: asset.categoryId,
      model: asset.model || '',
      serialNo: asset.serialNo || '',
      location: asset.location || '',
      responsibleUserId: asset.responsibleUserId ?? '',
      purchaseSource: asset.purchaseSource || 'PURCHASE',
      purchaseSourceNote: asset.purchaseSourceNote || '',
      purchaseDate: asset.purchaseDate || '',
      purchasePrice: asset.purchasePrice ?? '',
      projectId: asset.projectId ?? '',
      notes: asset.notes || ''
    })
  } catch (error) {
    loadError.value = normalizeApiError(error).msg
    notifyApiError(error)
  } finally {
    loading.value = false
  }
}

function buildPayload() {
  return {
    name: form.name,
    categoryId: form.categoryId ? Number(form.categoryId) : null,
    model: form.model || null,
    serialNo: form.serialNo || null,
    location: form.location,
    responsibleUserId: form.responsibleUserId ? Number(form.responsibleUserId) : null,
    purchaseSource: form.purchaseSource,
    purchaseSourceNote: form.purchaseSourceNote || null,
    purchaseDate: form.purchaseDate || null,
    purchasePrice: form.purchasePrice === '' ? null : Number(form.purchasePrice),
    projectId: form.projectId ? Number(form.projectId) : null,
    notes: form.notes || null
  }
}

function validate() {
  if (!form.name || form.name.trim().length < 2) return '资产名称至少 2 个字符'
  if (!form.categoryId) return '请选择资产分类'
  if (!form.location) return '请填写存放位置'
  if (!form.responsibleUserId) return '请填写责任人'
  if (form.purchaseSource !== 'PURCHASE' && !form.purchaseSourceNote) return '非采购来源必须填写来源说明'
  return ''
}

async function doSave() {
  saving.value = true
  try {
    const payload = buildPayload()
    if (isEdit.value) {
      await updateAsset(route.params.id, { ...payload, assetVersion: assetVersion.value }, createIdempotencyKey('w47-asset-update'))
      ElMessage.success('资产已更新')
      router.push(`/assets/${route.params.id}`)
    } else {
      const asset = await createAsset(payload, createIdempotencyKey('w47-asset-create'))
      ElMessage.success('资产已创建')
      router.push(`/assets/${asset.id}`)
    }
  } catch (error) {
    if (isAssetVersionConflict(error)) {
      promptVersionConflict(async () => {
        await load()
        return doSave()
      })
    } else {
      notifyApiError(error)
    }
  } finally {
    saving.value = false
  }
}

async function save() {
  const message = validate()
  if (message) {
    ElMessage.warning(message)
    return
  }
  await doSave()
}

onMounted(async () => {
  await loadCategories()
  if (isEdit.value) load()
})
</script>

<style scoped>
.asset-editor-page {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}

.editor-panel {
  padding: var(--usn-space-4);
}

.editor-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
  column-gap: var(--usn-space-4);
}
</style>

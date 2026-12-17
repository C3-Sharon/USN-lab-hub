<template>
  <div class="hardware-product-editor-page">
    <header class="page-header">
      <div>
        <el-button plain :icon="ArrowLeft" class="back-button" @click="goBack">返回</el-button>
        <h1 class="page-title">{{ isEdit ? '编辑硬件产品' : '新建硬件产品' }}</h1>
        <p class="text-help muted">字段对齐路线语义；产品契约 FROZEN 前以本页草案为准。</p>
      </div>
    </header>

    <RegionState
      v-if="!canManageHardware()"
      state="permission"
      variant="section"
      description="当前账号无硬件产品维护权限"
      sub-title="请使用老师、库存管理员或系统管理员账号"
    />

    <RegionState
      v-else-if="isEdit && loading"
      state="loading"
      variant="section"
      description="正在加载产品"
    />

    <RegionState
      v-else-if="isEdit && notFound"
      state="error"
      variant="section"
      description="硬件产品不存在"
      @retry="load"
    />

    <RegionState
      v-else-if="isEdit && loadError"
      state="error"
      variant="section"
      description="产品加载失败"
      :error-message="loadError"
      @retry="load"
    />

    <section v-else class="data-panel editor-panel">
      <el-form :model="form" label-width="100px" class="editor-form">
        <el-form-item label="产品编码" required>
          <el-input v-model="form.productCode" :disabled="isEdit" placeholder="如 HW-PM" maxlength="40" />
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="form.name" placeholder="硬件产品名称" maxlength="120" />
        </el-form-item>
        <el-form-item label="分类">
          <el-select v-model="form.category" style="width: 100%">
            <el-option v-for="(meta, value) in PRODUCT_CATEGORY_META" :key="value" :label="meta.label" :value="value" />
          </el-select>
        </el-form-item>
        <el-form-item label="关联项目">
          <el-select v-model="form.projectId" clearable placeholder="暂不关联项目" style="width: 100%">
            <el-option label="智能气象站" :value="10" />
          </el-select>
          <div class="text-help muted">第 13 周验收「项目关联硬件版本」；可在此关联到项目。</div>
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="form.description" type="textarea" :rows="3" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>

      <div class="editor-actions">
        <el-button @click="goBack">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">{{ isEdit ? '保存修改' : '创建产品' }}</el-button>
      </div>
    </section>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import RegionState from '@/components/RegionState.vue'
import {
  PRODUCT_CATEGORY_META,
  canManageHardware,
  getHardwareProduct,
  createHardwareProduct,
  updateHardwareProduct
} from '@/api/hardwareProduct'
import { normalizeApiError, notifyApiError } from '@/utils/apiError'
import { createIdempotencyKey } from '@/utils/idempotency'

const route = useRoute()
const router = useRouter()
const productId = route.params.id
const isEdit = Boolean(productId)

const loading = ref(false)
const loadError = ref('')
const notFound = ref(false)
const submitting = ref(false)
const productVersion = ref(null)

const form = reactive({
  productCode: '',
  name: '',
  category: 'OTHER',
  projectId: null,
  description: ''
})

function goBack() {
  if (isEdit) router.push(`/hardware/products/${productId}`)
  else router.push('/hardware/products')
}

async function load() {
  loading.value = true
  loadError.value = ''
  notFound.value = false
  try {
    const product = await getHardwareProduct(productId)
    form.productCode = product.productCode
    form.name = product.name
    form.category = product.category
    form.projectId = product.projectId
    form.description = product.description || ''
    productVersion.value = product.version
  } catch (error) {
    if (normalizeApiError(error).code === 404) notFound.value = true
    else loadError.value = normalizeApiError(error).msg
    notifyApiError(error)
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (!form.name.trim() || !form.productCode.trim()) {
    ElMessage.warning('产品编码与名称为必填')
    return
  }
  submitting.value = true
  try {
    if (isEdit) {
      await updateHardwareProduct(productId, {
        productVersion: productVersion.value,
        name: form.name,
        category: form.category,
        projectId: form.projectId,
        description: form.description
      }, createIdempotencyKey('w49-product'))
      ElMessage.success('产品已更新')
      router.push(`/hardware/products/${productId}`)
    } else {
      const created = await createHardwareProduct({
        productCode: form.productCode,
        name: form.name,
        category: form.category,
        projectId: form.projectId,
        description: form.description
      }, createIdempotencyKey('w49-product'))
      ElMessage.success('产品已创建')
      router.push(`/hardware/products/${created.id}`)
    }
  } catch (error) {
    notifyApiError(error)
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  if (isEdit) load()
})
</script>

<style scoped>
.hardware-product-editor-page {
  display: flex;
  flex-direction: column;
  gap: var(--usn-space-3);
}

.back-button {
  margin-bottom: var(--usn-space-2);
}

.editor-panel {
  max-width: 720px;
}

.editor-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--usn-space-2);
  margin-top: var(--usn-space-3);
}
</style>

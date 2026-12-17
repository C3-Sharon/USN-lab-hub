<template>
  <div class="hardware-version-editor-page">
    <header class="page-header">
      <div>
        <el-button plain :icon="ArrowLeft" class="back-button" @click="goBack">返回</el-button>
        <h1 class="page-title">{{ isEdit ? '编辑版本（草稿）' : '新建版本' }}</h1>
        <p class="text-help muted">已发布/已废弃版本内容不可修改；草稿版本发布前可反复编辑。</p>
      </div>
    </header>

    <RegionState
      v-if="!canManageHardware()"
      state="permission"
      variant="section"
      description="当前账号无版本维护权限"
    />

    <RegionState
      v-else-if="loading"
      state="loading"
      variant="section"
      description="正在加载"
    />

    <RegionState
      v-else-if="notFound"
      state="error"
      variant="section"
      description="版本或所属产品不存在"
      @retry="load"
    />

    <RegionState
      v-else-if="loadError"
      state="error"
      variant="section"
      description="加载失败"
      :error-message="loadError"
      @retry="load"
    />

    <section v-else class="data-panel editor-panel">
      <el-form :model="form" label-width="100px" class="editor-form">
        <el-form-item label="所属产品">
          <el-input v-model="productName" disabled />
        </el-form-item>
        <el-form-item label="版本号" required>
          <el-input v-model="form.versionNo" :disabled="isEdit" placeholder="如 v1.2" maxlength="40" />
        </el-form-item>
        <el-form-item label="发布说明">
          <el-input v-model="form.releaseNote" type="textarea" :rows="4" maxlength="500" show-word-limit placeholder="该版本的硬件变更、采样能力、已知限制等" />
        </el-form-item>
      </el-form>

      <div class="editor-actions">
        <el-button @click="goBack">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submit">{{ isEdit ? '保存草稿' : '创建版本草稿' }}</el-button>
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
  canManageHardware,
  getHardwareVersion,
  getHardwareProduct,
  createHardwareVersion,
  updateHardwareVersion
} from '@/api/hardwareProduct'
import { normalizeApiError, notifyApiError } from '@/utils/apiError'
import { createIdempotencyKey } from '@/utils/idempotency'

const route = useRoute()
const router = useRouter()
const versionId = route.params.id
const productId = route.params.productId
const isEdit = Boolean(versionId)

const loading = ref(false)
const loadError = ref('')
const notFound = ref(false)
const submitting = ref(false)
const productName = ref('')
const versionVersion = ref(null)

const form = reactive({
  versionNo: '',
  releaseNote: ''
})

function goBack() {
  if (isEdit && versionVersion.value != null) {
    router.push(`/hardware/versions/${versionId}`)
  } else if (productId) {
    router.push(`/hardware/products/${productId}`)
  } else {
    router.push('/hardware/products')
  }
}

async function load() {
  loading.value = true
  loadError.value = ''
  notFound.value = false
  try {
    const version = await getHardwareVersion(versionId)
    if (version.status !== 'DRAFT') {
      ElMessage.warning('仅草稿版本可编辑')
      router.replace(`/hardware/versions/${versionId}`)
      return
    }
    form.versionNo = version.versionNo
    form.releaseNote = version.releaseNote || ''
    productName.value = version.productName
    versionVersion.value = version.version
  } catch (error) {
    if (normalizeApiError(error).code === 404) notFound.value = true
    else loadError.value = normalizeApiError(error).msg
    notifyApiError(error)
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (!form.versionNo.trim()) {
    ElMessage.warning('版本号为必填')
    return
  }
  submitting.value = true
  try {
    if (isEdit) {
      await updateHardwareVersion(versionId, {
        version: versionVersion.value,
        releaseNote: form.releaseNote
      }, createIdempotencyKey('w49-ver'))
      ElMessage.success('草稿已保存')
      router.push(`/hardware/versions/${versionId}`)
    } else {
      const created = await createHardwareVersion({
        productId: Number(productId),
        versionNo: form.versionNo,
        releaseNote: form.releaseNote
      }, createIdempotencyKey('w49-ver'))
      ElMessage.success('版本草稿已创建')
      router.push(`/hardware/products/${productId}`)
    }
  } catch (error) {
    notifyApiError(error)
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  if (isEdit) {
    await load()
  } else {
    try {
      const product = await getHardwareProduct(productId)
      productName.value = product.name
    } catch {
      notFound.value = true
    }
  }
})
</script>

<style scoped>
.hardware-version-editor-page {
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

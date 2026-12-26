import request from '@/utils/request'
import { currentRoles } from '@/store/user'
import { ROLE } from '@/utils/permission'
import { idempotencyHeaders } from '@/utils/idempotency'

/**
 * 自研硬件产品与版本 API（W49 / M04-W02）
 *
 * 契约来源：docs/contracts/HARDWARE_PRODUCT_VERSION_API.md（FROZEN）
 *
 * 全部端点为项目作用域 /api/projects/{projectId}：
 *   GET/POST P/hardware-products
 *   GET/PATCH H
 *   POST H/archive
 *   GET/POST H/versions
 *   GET V，POST V/publish | V/deprecate
 *   GET/POST P/hardware-versions
 *   POST/DELETE/GET H/images 与 V/attachments
 *
 * 写请求必带 Idempotency-Key；修改已有对象和媒体另带 If-Match（带双引号的 version）。
 */

const base = (projectId) => `/api/projects/${projectId}`

function writeHeaders(idempotencyKey, ifMatch) {
  const headers = idempotencyHeaders(idempotencyKey)
  if (ifMatch != null && ifMatch !== '') headers['If-Match'] = `"${ifMatch}"`
  return headers
}

// ========== 枚举与元数据 ==========

export const PRODUCT_STATUS = Object.freeze({
  ACTIVE: 'ACTIVE',
  ARCHIVED: 'ARCHIVED'
})

export const PRODUCT_STATUS_META = Object.freeze({
  [PRODUCT_STATUS.ACTIVE]: { label: '启用', tagType: 'success', desc: '可新增版本与项目选用' },
  [PRODUCT_STATUS.ARCHIVED]: { label: '已归档', tagType: 'info', desc: '终态，保留历史' }
})

export const VERSION_STATUS = Object.freeze({
  DRAFT: 'DRAFT',
  PUBLISHED: 'PUBLISHED',
  DEPRECATED: 'DEPRECATED'
})

export const VERSION_STATUS_META = Object.freeze({
  [VERSION_STATUS.DRAFT]: { label: '草稿', tagType: 'info', desc: '可编辑，未发布前不可被项目选用' },
  [VERSION_STATUS.PUBLISHED]: { label: '已发布', tagType: 'success', desc: '可被项目选用；内容不可改' },
  [VERSION_STATUS.DEPRECATED]: { label: '已废弃', tagType: 'warning', desc: '保留关联供回查，禁止新选' }
})

export const ATTACHMENT_KIND = Object.freeze({
  SCHEMATIC: 'SCHEMATIC',
  PCB: 'PCB',
  FIRMWARE: 'FIRMWARE',
  PLACEMENT: 'PLACEMENT',
  IMAGE: 'IMAGE',
  // W51（BOM_FABRICATION_API §3/§4）：仅版本草稿可上传，发布清单不可变
  GERBER: 'GERBER',
  STENCIL: 'STENCIL'
})

export const ATTACHMENT_KIND_META = Object.freeze({
  [ATTACHMENT_KIND.SCHEMATIC]: { label: '原理图', accept: '.pdf' },
  [ATTACHMENT_KIND.PCB]: { label: 'PCB', accept: '.pdf' },
  [ATTACHMENT_KIND.FIRMWARE]: { label: '固件', accept: '.bin' },
  [ATTACHMENT_KIND.PLACEMENT]: { label: '坐标文件', accept: '.csv' },
  [ATTACHMENT_KIND.IMAGE]: { label: '图片', accept: '.jpg,.jpeg,.png' },
  [ATTACHMENT_KIND.GERBER]: { label: 'Gerber', accept: '.gbr' },
  [ATTACHMENT_KIND.STENCIL]: { label: '钢网', accept: '.gbr' }
})

export function productStatusMeta(status) {
  return PRODUCT_STATUS_META[status] || { label: status || '--', tagType: 'info', desc: '' }
}

export function versionStatusMeta(status) {
  return VERSION_STATUS_META[status] || { label: status || '--', tagType: 'info', desc: '' }
}

export function attachmentKindMeta(kind) {
  return ATTACHMENT_KIND_META[kind] || { label: kind || '--' }
}

export function isImmutableVersion(status) {
  return status === VERSION_STATUS.PUBLISHED || status === VERSION_STATUS.DEPRECATED
}

// ========== 权限（前端仅收敛 UI，鉴权以后端为准） ==========

function globalRoles() {
  return currentRoles()
}

/** 读含下载：SYSTEM_ADMIN、项目 OWNER/MAINTAINER/MEMBER/OBSERVER、全局 TEACHER */
export function canReadHardware(projectRole) {
  if (globalRoles().includes(ROLE.SYSTEM_ADMIN) || globalRoles().includes(ROLE.TEACHER)) return true
  return ['OWNER', 'MAINTAINER', 'MEMBER', 'OBSERVER'].includes(projectRole)
}

/** 管理产品、草稿与媒体：SYSTEM_ADMIN、项目 OWNER/MAINTAINER */
export function canManageHardware(projectRole) {
  if (globalRoles().includes(ROLE.SYSTEM_ADMIN)) return true
  return ['OWNER', 'MAINTAINER'].includes(projectRole)
}

/** 发布、废弃、归档、关联：SYSTEM_ADMIN、项目 OWNER */
export function canDecideHardware(projectRole) {
  if (globalRoles().includes(ROLE.SYSTEM_ADMIN)) return true
  return projectRole === 'OWNER'
}

// ========== 产品 ==========

export function listHardwareProducts(projectId) {
  return request.get(`${base(projectId)}/hardware-products`)
}

export function createHardwareProduct(projectId, payload, idempotencyKey) {
  return request.post(`${base(projectId)}/hardware-products`, payload, {
    headers: writeHeaders(idempotencyKey)
  })
}

export function getHardwareProduct(projectId, productId) {
  return request.get(`${base(projectId)}/hardware-products/${productId}`)
}

export function updateHardwareProduct(projectId, productId, payload, idempotencyKey, ifMatch) {
  return request.patch(`${base(projectId)}/hardware-products/${productId}`, payload, {
    headers: writeHeaders(idempotencyKey, ifMatch)
  })
}

export function archiveHardwareProduct(projectId, productId, idempotencyKey, ifMatch) {
  return request.post(`${base(projectId)}/hardware-products/${productId}/archive`, null, {
    headers: writeHeaders(idempotencyKey, ifMatch)
  })
}

// ========== 版本 ==========

export function listHardwareVersions(projectId, productId) {
  return request.get(`${base(projectId)}/hardware-products/${productId}/versions`)
}

export function createHardwareVersion(projectId, productId, payload, idempotencyKey) {
  return request.post(`${base(projectId)}/hardware-products/${productId}/versions`, payload, {
    headers: writeHeaders(idempotencyKey)
  })
}

export function getHardwareVersion(projectId, productId, versionId) {
  return request.get(`${base(projectId)}/hardware-products/${productId}/versions/${versionId}`)
}

export function publishHardwareVersion(projectId, productId, versionId, idempotencyKey, ifMatch) {
  return request.post(
    `${base(projectId)}/hardware-products/${productId}/versions/${versionId}/publish`,
    null,
    { headers: writeHeaders(idempotencyKey, ifMatch) }
  )
}

export function deprecateHardwareVersion(projectId, productId, versionId, idempotencyKey, ifMatch) {
  return request.post(
    `${base(projectId)}/hardware-products/${productId}/versions/${versionId}/deprecate`,
    null,
    { headers: writeHeaders(idempotencyKey, ifMatch) }
  )
}

// ========== 项目选用关联 ==========

export function listHardwareLinks(projectId) {
  return request.get(`${base(projectId)}/hardware-versions`)
}

export function createHardwareLink(projectId, hardwareVersionId, idempotencyKey) {
  return request.post(`${base(projectId)}/hardware-versions`, { hardwareVersionId }, {
    headers: writeHeaders(idempotencyKey)
  })
}

// ========== 产品图片 ==========

export function uploadProductImage(projectId, productId, file, idempotencyKey, ifMatch) {
  const form = new FormData()
  form.append('file', file)
  return request.post(`${base(projectId)}/hardware-products/${productId}/images`, form, {
    headers: writeHeaders(idempotencyKey, ifMatch)
  })
}

export function deleteProductImage(projectId, productId, mediaId, idempotencyKey, ifMatch) {
  return request.delete(`${base(projectId)}/hardware-products/${productId}/images/${mediaId}`, {
    headers: writeHeaders(idempotencyKey, ifMatch)
  })
}

export function getProductImageContent(projectId, productId, mediaId) {
  return request.get(`${base(projectId)}/hardware-products/${productId}/images/${mediaId}`, {
    responseType: 'blob',
    silentError: true
  }).then((res) => {
    const blob = res?.data
    if (!blob) throw { code: 404, msg: '媒体不存在或不可见', reason: 'MEDIA_NOT_FOUND', data: null }
    return typeof URL !== 'undefined' && URL.createObjectURL ? URL.createObjectURL(blob) : ''
  })
}

// ========== 版本附件 ==========

export function uploadVersionAttachment(projectId, productId, versionId, file, kind, idempotencyKey, ifMatch) {
  const form = new FormData()
  form.append('file', file)
  return request.post(
    `${base(projectId)}/hardware-products/${productId}/versions/${versionId}/attachments`,
    form,
    { params: { kind }, headers: writeHeaders(idempotencyKey, ifMatch) }
  )
}

export function deleteVersionAttachment(projectId, productId, versionId, mediaId, idempotencyKey, ifMatch) {
  return request.delete(
    `${base(projectId)}/hardware-products/${productId}/versions/${versionId}/attachments/${mediaId}`,
    { headers: writeHeaders(idempotencyKey, ifMatch) }
  )
}

export function downloadVersionAttachment(projectId, productId, versionId, mediaId) {
  return request.get(
    `${base(projectId)}/hardware-products/${productId}/versions/${versionId}/attachments/${mediaId}`,
    { responseType: 'blob', silentError: true }
  ).then((res) => {
    const blob = res?.data
    const fileName = decodeURIComponent(
      String(res?.headers?.['content-disposition'] || '').match(/filename\*?=(?:UTF-8'')?["']?([^"';]+)/i)?.[1] || 'attachment'
    )
    return { blob, fileName }
  })
}

import request from '@/utils/request'

// 贷后管理 API
// 列表接口统一为服务端分页：page / pageSize / 各类筛选参数
// 返回 PageResult：{ list, total, pageNum, pageSize }

// 贷后总览（押品覆盖、检查进度、五级分类、逾期、年审待办）
export function getPostLoanSummary() {
  return request({ url: '/postloan/summary', method: 'get' })
}

// ---------------- 押品/担保 ----------------
export function getCollateralList(params) {
  return request({ url: '/postloan/collaterals', method: 'get', params })
}

export function getCollateralById(collateralId) {
  return request({ url: `/postloan/collaterals/${collateralId}`, method: 'get' })
}

export function createCollateral(data) {
  return request({ url: '/postloan/collaterals', method: 'post', data })
}

export function updateCollateral(collateralId, data) {
  return request({ url: `/postloan/collaterals/${collateralId}`, method: 'put', data })
}

export function deleteCollateral(collateralId) {
  return request({ url: `/postloan/collaterals/${collateralId}`, method: 'delete' })
}

// ---------------- 贷后检查 ----------------
export function getInspectionList(params) {
  return request({ url: '/postloan/inspections', method: 'get', params })
}

export function getInspectionById(inspectionId) {
  return request({ url: `/postloan/inspections/${inspectionId}`, method: 'get' })
}

export function createInspection(data) {
  return request({ url: '/postloan/inspections', method: 'post', data })
}

export function updateInspection(inspectionId, data) {
  return request({ url: `/postloan/inspections/${inspectionId}`, method: 'put', data })
}

export function completeInspection(inspectionId, data) {
  return request({ url: `/postloan/inspections/${inspectionId}/complete`, method: 'put', data })
}

export function deleteInspection(inspectionId) {
  return request({ url: `/postloan/inspections/${inspectionId}`, method: 'delete' })
}

// ---------------- 五级分类 ----------------
export function getClassificationList(params) {
  return request({ url: '/postloan/classifications', method: 'get', params })
}

export function getClassificationById(classificationId) {
  return request({ url: `/postloan/classifications/${classificationId}`, method: 'get' })
}

export function createClassification(data) {
  return request({ url: '/postloan/classifications', method: 'post', data })
}

export function updateClassification(classificationId, data) {
  return request({ url: `/postloan/classifications/${classificationId}`, method: 'put', data })
}

export function confirmClassification(classificationId) {
  return request({ url: `/postloan/classifications/${classificationId}/confirm`, method: 'put' })
}

export function deleteClassification(classificationId) {
  return request({ url: `/postloan/classifications/${classificationId}`, method: 'delete' })
}

// ---------------- 逾期催收 ----------------
export function getOverdueList(params) {
  return request({ url: '/postloan/overdues', method: 'get', params })
}

export function getOverdueById(overdueId) {
  return request({ url: `/postloan/overdues/${overdueId}`, method: 'get' })
}

export function createOverdue(data) {
  return request({ url: '/postloan/overdues', method: 'post', data })
}

export function updateOverdue(overdueId, data) {
  return request({ url: `/postloan/overdues/${overdueId}`, method: 'put', data })
}

export function deleteOverdue(overdueId) {
  return request({ url: `/postloan/overdues/${overdueId}`, method: 'delete' })
}

export function getCollectionList(overdueId) {
  return request({ url: `/postloan/overdues/${overdueId}/collections`, method: 'get' })
}

export function addCollection(overdueId, data) {
  return request({ url: `/postloan/overdues/${overdueId}/collections`, method: 'post', data })
}

// ---------------- 额度年审 ----------------
export function getReviewList(params) {
  return request({ url: '/postloan/reviews', method: 'get', params })
}

export function getReviewById(reviewId) {
  return request({ url: `/postloan/reviews/${reviewId}`, method: 'get' })
}

export function createReview(data) {
  return request({ url: '/postloan/reviews', method: 'post', data })
}

export function updateReview(reviewId, data) {
  return request({ url: `/postloan/reviews/${reviewId}`, method: 'put', data })
}

export function submitReview(reviewId) {
  return request({ url: `/postloan/reviews/${reviewId}/submit`, method: 'put' })
}

export function approveReview(reviewId, data) {
  return request({ url: `/postloan/reviews/${reviewId}/approve`, method: 'put', data })
}

export function rejectReview(reviewId, data) {
  return request({ url: `/postloan/reviews/${reviewId}/reject`, method: 'put', data })
}

export function deleteReview(reviewId) {
  return request({ url: `/postloan/reviews/${reviewId}`, method: 'delete' })
}

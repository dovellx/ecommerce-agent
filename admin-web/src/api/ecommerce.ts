import { http } from '@/utils/http/axios'

export interface EcProductSkuData {
  uuid: string
  productUuid: string
  skuCode: string
  skuName: string
  specValues?: Record<string, any>
  price: number
  originalPrice: number
  stock: number
  imageUrl?: string
  status: string
}

export interface EcProductData {
  uuid: string
  spuCode: string
  title: string
  category: string
  brand: string
  price: number
  originalPrice: number
  stock: number
  specs?: Record<string, any>
  highlights?: string
  afterSalePolicy?: {
    support_7day_return?: boolean
    warranty_months?: number
    return_condition?: string
    notes?: string
  }
  support7dayReturn?: boolean
  warrantyMonths?: number
  imageUrl?: string
  status: string
  skus: EcProductSkuData[]
  createTime?: string
  updateTime?: string
}

export interface EcOrderItemData {
  uuid: string
  orderUuid: string
  orderNo: string
  productUuid: string
  skuUuid: string
  productTitle: string
  skuName: string
  skuSpecs?: Record<string, any>
  imageUrl?: string
  unitPrice: number
  quantity: number
  subtotalAmount: number
  support7dayReturn: boolean
}

export interface EcLogisticsTrackItem {
  time: string
  location: string
  status: string
  description: string
}

export interface EcLogisticsData {
  uuid: string
  orderUuid: string
  orderNo: string
  carrierCode: string
  carrierName: string
  trackingNo: string
  status: string
  tracks: EcLogisticsTrackItem[]
  estimatedDelivery?: string
  exceptionReason?: string
  createTime?: string
  updateTime?: string
}

export interface EcAfterSaleData {
  uuid: string
  afterSaleNo: string
  orderUuid: string
  orderNo: string
  buyerId: string
  type: string
  reason: string
  refundAmount: number
  evidenceImages: string[]
  status: string
  returnTrackingNo?: string
  auditRemark?: string
  auditedBy?: string
  auditedAt?: string
  createTime?: string
  updateTime?: string
}

export interface EcOrderData {
  uuid: string
  orderNo: string
  buyerId: string
  status: string
  totalAmount: number
  payAmount: number
  receiverName: string
  receiverPhone: string
  shippingAddress: string
  buyerRemark?: string
  cancelReason?: string
  paidAt?: string
  shippedAt?: string
  deliveredAt?: string
  completedAt?: string
  cancelledAt?: string
  createTime?: string
  updateTime?: string
  items: EcOrderItemData[]
  logistics?: EcLogisticsData
  afterSales?: EcAfterSaleData[]
}

function searchProducts(data: Record<string, any>, params: { current: number; size: number }) {
  return http.request({
    url: `/admin/ec/products/search?currentPage=${params.current}&pageSize=${params.size}`,
    method: 'post',
    data,
  })
}

function getProductDetail(uuid: string) {
  return http.request({
    url: `/admin/ec/products/${uuid}`,
    method: 'get',
  })
}

function saveProduct(data: Record<string, any>) {
  return http.request({
    url: '/admin/ec/products/save',
    method: 'post',
    data,
  })
}

function updateProductInventory(uuid: string, data: Record<string, any>) {
  return http.request({
    url: `/admin/ec/products/${uuid}/inventory`,
    method: 'post',
    data,
  })
}

function deleteProduct(uuid: string) {
  return http.request({
    url: `/admin/ec/products/del/${uuid}`,
    method: 'post',
  })
}

function searchOrders(data: Record<string, any>, params: { current: number; size: number }) {
  return http.request({
    url: `/admin/ec/orders/search?currentPage=${params.current}&pageSize=${params.size}`,
    method: 'post',
    data,
  })
}

function getOrderDetail(uuid: string) {
  return http.request({
    url: `/admin/ec/orders/${uuid}`,
    method: 'get',
  })
}

function updateOrderStatus(uuid: string, data: Record<string, any>) {
  return http.request({
    url: `/admin/ec/orders/${uuid}/status`,
    method: 'post',
    data,
  })
}

function advanceOrderLogistics(uuid: string, data: Record<string, any>) {
  return http.request({
    url: `/admin/ec/orders/${uuid}/logistics/advance`,
    method: 'post',
    data,
  })
}

function searchAfterSales(data: Record<string, any>, params: { current: number; size: number }) {
  return http.request({
    url: `/admin/ec/after-sales/search?currentPage=${params.current}&pageSize=${params.size}`,
    method: 'post',
    data,
  })
}

function getAfterSaleDetail(uuid: string) {
  return http.request({
    url: `/admin/ec/after-sales/${uuid}`,
    method: 'get',
  })
}

function auditAfterSale(uuid: string, data: Record<string, any>) {
  return http.request({
    url: `/admin/ec/after-sales/${uuid}/audit`,
    method: 'post',
    data,
  })
}

export default {
  searchProducts,
  getProductDetail,
  saveProduct,
  updateProductInventory,
  deleteProduct,
  searchOrders,
  getOrderDetail,
  updateOrderStatus,
  advanceOrderLogistics,
  searchAfterSales,
  getAfterSaleDetail,
  auditAfterSale,
}

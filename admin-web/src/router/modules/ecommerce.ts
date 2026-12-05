import { RouteRecordRaw } from 'vue-router'
import { Layout } from '@/router/constant'
import { StorefrontOutline } from '@vicons/ionicons5'
import { renderIconWithProps } from '@/utils/index'
import { RoleEnum } from '@/enums/roleEnum'

const routes: Array<RouteRecordRaw> = [
  {
    path: '/ecommerce',
    name: 'Ecommerce',
    redirect: '/ecommerce/products',
    component: Layout,
    meta: {
      title: 'route.ecommerceManagement',
      icon: renderIconWithProps(StorefrontOutline, { size: 20 }),
      sort: 2,
      roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
    },
    children: [
      {
        path: 'products',
        name: 'EcommerceProducts',
        meta: {
          title: 'route.ecommerceProducts',
        },
        component: () => import('@/views/ecommerce/products/index.vue'),
      },
      {
        path: 'orders',
        name: 'EcommerceOrders',
        meta: {
          title: 'route.ecommerceOrders',
        },
        component: () => import('@/views/ecommerce/orders/index.vue'),
      },
      {
        path: 'after-sales',
        name: 'EcommerceAfterSales',
        meta: {
          title: 'route.ecommerceAfterSales',
        },
        component: () => import('@/views/ecommerce/after-sales/index.vue'),
      },
    ],
  },
]

export default routes

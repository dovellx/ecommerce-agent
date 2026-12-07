import { RouteRecordRaw } from 'vue-router'
import { Layout } from '@/router/constant'
import { SafetyCertificateOutlined } from '@vicons/antd'
import { renderIconWithProps } from '@/utils/index'
import { RoleEnum } from '@/enums/roleEnum'

const routes: Array<RouteRecordRaw> = [
  {
    path: '/cs-quality',
    name: 'CsQualityRoot',
    redirect: '/cs-quality/inspection',
    component: Layout,
    meta: {
      title: 'route.csQualityCenter',
      icon: renderIconWithProps(SafetyCertificateOutlined, { size: 20 }),
      sort: 2,
      roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
    },
    children: [
      {
        path: 'inspection',
        name: 'CsQualityInspection',
        meta: {
          title: 'route.csQualityCenter',
          roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
        },
        component: () => import('@/views/cs-quality/index.vue'),
      },
    ],
  },
]

export default routes

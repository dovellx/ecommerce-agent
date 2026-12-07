import { RouteRecordRaw } from 'vue-router'
import { Layout } from '@/router/constant'
import { FileProtectOutlined } from '@vicons/antd'
import { renderIconWithProps } from '@/utils/index'
import { RoleEnum } from '@/enums/roleEnum'

const routes: Array<RouteRecordRaw> = [
  {
    path: '/cs-tickets',
    name: 'CsTicketRoot',
    redirect: '/cs-tickets/list',
    component: Layout,
    meta: {
      title: 'route.csTicketCenter',
      icon: renderIconWithProps(FileProtectOutlined, { size: 20 }),
      sort: 1,
      roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR, RoleEnum.AGENT],
    },
    children: [
      {
        path: 'list',
        name: 'CsTicketList',
        meta: {
          title: 'route.csTicketCenter',
          roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR, RoleEnum.AGENT],
        },
        component: () => import('@/views/cs-ticket/index.vue'),
      },
    ],
  },
]

export default routes

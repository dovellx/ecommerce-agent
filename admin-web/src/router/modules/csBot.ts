import { RouteRecordRaw } from 'vue-router'
import { Layout } from '@/router/constant'
import { RobotOutlined } from '@vicons/antd'
import { renderIconWithProps } from '@/utils/index'
import { RoleEnum } from '@/enums/roleEnum'

const routes: Array<RouteRecordRaw> = [
  {
    path: '/cs-bot',
    name: 'CsBot',
    redirect: '/cs-bot/config',
    component: Layout,
    meta: {
      title: 'route.csBotCenter',
      icon: renderIconWithProps(RobotOutlined, { size: 20 }),
      sort: 1,
      roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
    },
    children: [
      {
        path: 'config',
        name: 'CsBotConfig',
        meta: {
          title: 'route.csBotCenter',
          roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
        },
        component: () => import('@/views/cs-bot/index.vue'),
      },
    ],
  },
]

export default routes

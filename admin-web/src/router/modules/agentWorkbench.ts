import { RouteRecordRaw } from 'vue-router'
import { Layout } from '@/router/constant'
import { CustomerServiceOutlined } from '@vicons/antd'
import { renderIconWithProps } from '@/utils/index'
import { RoleEnum } from '@/enums/roleEnum'

const routes: Array<RouteRecordRaw> = [
  {
    path: '/agent',
    name: 'AgentWorkbenchRoot',
    redirect: '/agent/workbench',
    component: Layout,
    meta: {
      title: 'route.agentWorkbench',
      icon: renderIconWithProps(CustomerServiceOutlined, { size: 20 }),
      sort: 0,
      roles: [RoleEnum.ADMIN, RoleEnum.AGENT],
    },
    children: [
      {
        path: 'workbench',
        name: 'AgentWorkbench',
        meta: {
          title: 'route.agentWorkbench',
          roles: [RoleEnum.ADMIN, RoleEnum.AGENT],
          keepAlive: true,
        },
        component: () => import('@/views/agent-workbench/index.vue'),
      },
    ],
  },
]

export default routes

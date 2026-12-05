import { RouteRecordRaw } from 'vue-router'
import { Layout } from '@/router/constant'
import Tools from '@vicons/carbon/es/Tools'
import { renderIcon } from '@/utils/index'
import { RoleEnum } from '@/enums/roleEnum'

const routes: Array<RouteRecordRaw> = [
  {
    path: '/mcp',
    name: 'Mcp',
    redirect: '/mcp/servers',
    component: Layout,
    meta: {
      title: 'route.toolsAndMcp',
      icon: renderIcon(Tools),
      sort: 5,
      roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
    },
    children: [
      {
        path: 'servers',
        name: 'McpServers',
        meta: {
          title: 'route.toolsAndMcp',
          roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
        },
        component: () => import('@/views/mcp/index.vue'),
      },
    ],
  },
]

export default routes

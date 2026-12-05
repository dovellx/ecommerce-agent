import { RouteRecordRaw } from 'vue-router'
import { Layout } from '@/router/constant'
import Flow from '@vicons/carbon/es/Flow'
import { renderIcon } from '@/utils/index'
import { RoleEnum } from '@/enums/roleEnum'

const routes: Array<RouteRecordRaw> = [
  {
    path: '/workflow',
    name: 'Workflow',
    redirect: '/workflow/list',
    component: Layout,
    meta: {
      title: 'route.workflow',
      icon: renderIcon(Flow),
      sort: 4,
      roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
    },
    children: [
      {
        path: 'list',
        name: 'Workflows',
        meta: {
          title: 'route.workflowList',
          roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
        },
        component: () => import('@/views/workflow/index.vue'),
      },
      {
        path: 'designer/:uuid',
        name: 'WorkflowDesigner',
        meta: {
          title: 'route.workflowDesigner',
          hidden: true,
          activeMenu: 'Workflows',
          roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
        },
        component: () => import('@/views/workflow/designer.vue'),
      },
      {
        path: 'component',
        name: 'Components',
        meta: {
          title: 'route.workflowComponent',
          roles: [RoleEnum.ADMIN],
        },
        component: () => import('@/views/workflow/wf-component/index.vue'),
      },
    ],
  },
]

export default routes
